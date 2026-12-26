/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.sync

import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.deviceconnect.DeviceConnectManager
import com.music.ortol.shared.deviceconnect.DeviceCrypto
import com.music.ortol.shared.deviceconnect.createDeviceConnectHttpClient
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.library_sync_liked_on
import com.music.ortol.shared.model.AlbumTiny
import com.music.ortol.shared.model.ArtistTiny
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.settings.Settings
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.readRawBytes
import io.ktor.http.isSuccess
import io.ktor.utils.io.jvm.javaio.toInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration.Companion.seconds

/**
 * Two-way library sync between paired devices over the local network (same router or a phone hotspot).
 *
 * The device that starts a sync fetches the peer's manifest, pulls what it is missing and then asks the
 * peer to do the same in the other direction, so both end up with the union of both libraries. Pairing
 * comes from DeviceConnect: a paired device is trusted and its sync requests are accepted automatically.
 */
object LibrarySync {
    private const val PARALLEL_TRANSFERS = 3
    private const val MAX_TRACK_BYTES = 512L * 1024 * 1024

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val manifestMutex = Mutex()
    private val runMutex = Mutex()
    internal val nonces = SyncNonceCache()

    @Volatile private var library: SyncLocalLibrary? = null

    @Volatile private var manager: DeviceConnectManager? = null

    @Volatile private var database: MusicDatabase? = null

    @Volatile private var hashes: SyncHashStore? = null

    @Volatile private var served: Map<String, SyncLocalDownload> = emptyMap()

    private val httpClient: HttpClient by lazy { createDeviceConnectHttpClient() }
    private var runningJob: Job? = null

    /** Called once at startup by each platform. Warms the hash cache so the first sync starts quickly. */
    fun install(
        library: SyncLocalLibrary,
        manager: DeviceConnectManager,
        database: MusicDatabase,
    ) {
        this.library = library
        this.manager = manager
        this.database = database
        hashes = SyncHashStore(File(library.stateDirectory, "hashes.json"))
        scope.launch {
            delay(30.seconds)
            runCatching { buildManifest() }
        }
    }

    internal val localManager: DeviceConnectManager? get() = manager

    val isSyncing: Boolean get() = runningJob?.isActive == true

    /** Starts a sync with a paired device that is currently visible on the network. */
    fun syncWith(peerDeviceId: String) {
        start(peerDeviceId, askPeerToSyncBack = true)
    }

    internal fun syncRequestedBy(peerDeviceId: String) {
        start(peerDeviceId, askPeerToSyncBack = false)
    }

    @Synchronized
    private fun start(
        peerDeviceId: String,
        askPeerToSyncBack: Boolean,
    ) {
        if (runningJob?.isActive == true) return
        runningJob =
            scope.launch {
                runMutex.withLock { runSync(peerDeviceId, askPeerToSyncBack) }
            }
    }

    internal suspend fun buildManifest(): LibraryManifest =
        manifestMutex.withLock {
            val library = checkNotNull(library) { "Library sync is not ready" }
            val manager = checkNotNull(manager) { "Library sync is not ready" }
            val database = checkNotNull(database) { "Library sync is not ready" }
            val hashes = checkNotNull(hashes)
            val downloads = library.downloads().filter { it.size > 0L && it.song.id.isNotBlank() }.distinctBy { it.song.id }
            val tracks =
                downloads.mapNotNull { download ->
                    val id = download.song.id
                    val sha =
                        hashes.get(id, download.fileKey, download.size)
                            ?: runCatching { library.openDownload(id)?.let(::sha256Hex) }.getOrNull()?.also {
                                hashes.put(id, SyncHashStore.Entry(download.fileKey, download.size, it))
                            }
                            ?: return@mapNotNull null
                    SyncTrack(
                        videoId = id,
                        sha256 = sha,
                        size = download.size,
                        format = download.mimeType,
                        title = download.song.title,
                        artist = download.song.artists.joinToString(", ") { it.name },
                        album = download.song.album?.name,
                        durationSec = download.song.duration?.toInt(),
                        thumbnailUrl = download.song.shareableThumbnail(),
                        addedAt = download.addedAt,
                        song = download.song.forSync(),
                    )
                }
            hashes.retain(tracks.mapTo(HashSet()) { it.videoId })
            hashes.save()
            served = downloads.associateBy { it.song.id }
            val state = manager.state.value
            val (playlists, playlistSongs) = database.localSyncPlaylists(state.localDeviceId)
            val likedSongs = if (Settings.shared.syncLikedSongs) localLikedSongs() else emptyList()
            val trackIds = tracks.mapTo(HashSet()) { it.videoId }
            val extraSongs = LinkedHashMap<String, SongItem>()
            (playlistSongs + likedSongs).forEach { song -> if (song.id !in trackIds) extraSongs.putIfAbsent(song.id, song) }
            LibraryManifest(
                deviceId = state.localDeviceId,
                deviceName = state.localDeviceName,
                updatedAt = System.currentTimeMillis(),
                tracks = tracks,
                playlists = playlists,
                extraSongs = extraSongs.values.map { it.forSync() },
                likedTrackIds = likedSongs.map { it.id },
            )
        }

    internal fun servedDownload(videoId: String): SyncLocalDownload? = served[videoId]

    internal fun openServed(
        videoId: String,
        offset: Long,
    ) = library?.openDownload(videoId, offset)

    private suspend fun runSync(
        peerDeviceId: String,
        askPeerToSyncBack: Boolean,
    ) {
        val manager = manager
        val peer = manager?.state?.value?.peers?.firstOrNull { it.id == peerDeviceId }
        val peerName = peer?.name?.ifBlank { null } ?: peerDeviceId
        val status = LibrarySyncStatusStore.mutable
        status.value = LibrarySyncStatus.Running(peerName)
        try {
            checkNotNull(manager) { "Library sync is not ready" }
            checkNotNull(peer) { "$peerName is not on this network" }
            check(peer.host.isNotBlank() && peer.port > 0) { "$peerName has no address yet" }
            val secret = manager.librarySyncSecret(peerDeviceId) ?: error("Pair with $peerName first")
            val endpoint = Endpoint(peer.host, peer.port, SyncAuth.syncKey(secret), manager.state.value.localDeviceId)

            val local = buildManifest()
            val remote = fetchManifest(endpoint)
            check(remote.deviceId == peerDeviceId) { "$peerName answered with another device's library" }
            SyncDeletions.rememberPeerItems(remote.tracks.map { it.videoId } + remote.playlists.map { it.id })
            // The peer's likes arrive as their own "Liked on …" playlist, never as this device's likes.
            val likes =
                if (Settings.shared.syncLikedSongs) {
                    syncedLikesPlaylist(remote, getString(Res.string.library_sync_liked_on, remote.deviceName.ifBlank { peerName }))
                } else {
                    null
                }
            val remoteWithLikes = if (likes == null) remote else remote.copy(playlists = remote.playlists + likes)
            val ourLikesCopy = likes?.let { checkNotNull(database).localPlaylistSnapshot(it.id) }
            val localWithLikes = if (ourLikesCopy == null) local else local.copy(playlists = local.playlists + ourLikesCopy)
            val plan =
                planSync(localWithLikes, remoteWithLikes, SyncDeletions.state.value, pullAllTracks = Settings.shared.syncAllDownloads) {
                    SyncPlaylistChoice.isIncluded(it.id)
                }
            status.value = LibrarySyncStatus.Running(peerName, songsTotal = plan.tracksToPull.size, bytesTotal = plan.bytesToPull)

            val received = AtomicInteger()
            val failed = AtomicInteger()
            val bytesDone = AtomicLong()
            val permits = Semaphore(PARALLEL_TRANSFERS)
            coroutineScope {
                plan.tracksToPull
                    .map { track ->
                        async {
                            permits.withPermit {
                                val ok =
                                    try {
                                        pullTrack(endpoint, track) { bytesDone.addAndGet(it) }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        false
                                    }
                                if (ok) received.incrementAndGet() else failed.incrementAndGet()
                                status.value =
                                    LibrarySyncStatus.Running(
                                        peerName,
                                        songsDone = received.get() + failed.get(),
                                        songsTotal = plan.tracksToPull.size,
                                        bytesDone = bytesDone.get(),
                                        bytesTotal = plan.bytesToPull,
                                    )
                            }
                        }
                    }.awaitAll()
            }

            val knownSongs = HashMap<String, SongItem>()
            remote.extraSongs.forEach { knownSongs[it.id] = it }
            remote.tracks.forEach { track -> track.song?.let { knownSongs[track.videoId] = it } }
            val database = checkNotNull(database)
            (plan.playlistsToCreate + plan.playlistsToReplace).forEach { database.applySyncPlaylist(it, knownSongs) }

            if (askPeerToSyncBack) runCatching { requestSyncBack(endpoint) }
            Settings.shared.librarySyncUsed = true
            status.value =
                LibrarySyncStatus.Finished(
                    peerName,
                    songsReceived = received.get(),
                    playlistsChanged = plan.playlistsToCreate.size + plan.playlistsToReplace.size,
                    songsFailed = failed.get(),
                )
        } catch (e: CancellationException) {
            status.value = LibrarySyncStatus.Idle
            throw e
        } catch (e: Exception) {
            status.value = LibrarySyncStatus.Failed(peerName, e.message ?: e::class.simpleName.orEmpty())
        }
    }

    private class Endpoint(
        host: String,
        port: Int,
        val key: ByteArray,
        val localDeviceId: String,
    ) {
        val base: String =
            if (':' in host) {
                "http://[${host.replace("%", "%25")}]:$port"
            } else {
                "http://$host:$port"
            }
    }

    private suspend fun fetchManifest(endpoint: Endpoint): LibraryManifest {
        val path = SyncRoutes.MANIFEST
        val nonce = SyncAuth.newNonce()
        val response =
            httpClient.get(endpoint.base + path) {
                SyncAuth.headers(endpoint.key, "GET", path, endpoint.localDeviceId, nonce).forEach { (k, v) -> header(k, v) }
                // The peer may need to hash new downloads before it can answer.
                timeout { socketTimeoutMillis = 10 * 60 * 1000L }
            }
        if (!response.status.isSuccess()) throw IOException("The other device refused the sync (HTTP ${response.status.value})")
        val plain = DeviceCrypto.aesGcmDecrypt(SyncAuth.manifestKey(endpoint.key), response.readRawBytes(), nonce.encodeToByteArray())
        return LibraryManifest.decode(plain.decodeToString())
    }

    private suspend fun requestSyncBack(endpoint: Endpoint) {
        val path = SyncRoutes.REQUEST
        httpClient.post(endpoint.base + path) {
            SyncAuth.headers(endpoint.key, "POST", path, endpoint.localDeviceId).forEach { (k, v) -> header(k, v) }
        }
    }

    /** Downloads one song, resuming a partial file, verifies its sha256 and stores it as a download. */
    private suspend fun pullTrack(
        endpoint: Endpoint,
        track: SyncTrack,
        onBytes: (Long) -> Unit,
    ): Boolean {
        val library = library ?: return false
        if (track.size > MAX_TRACK_BYTES) return false
        val incoming = File(library.stateDirectory, "incoming").also { it.mkdirs() }
        val part = File(incoming, "${track.videoId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }}.part")
        if (part.length() > track.size) part.delete()
        val path = SyncRoutes.track(track.videoId)
        withContext(Dispatchers.IO) {
            val offset = part.length()
            if (offset < track.size) {
                httpClient
                    .prepareGet(endpoint.base + path) {
                        SyncAuth.headers(endpoint.key, "GET", path, endpoint.localDeviceId).forEach { (k, v) -> header(k, v) }
                        if (offset > 0) header("Range", "bytes=$offset-")
                    }.execute { response ->
                        val append = offset > 0 && response.status.value == 206
                        if (!response.status.isSuccess()) throw IOException("HTTP ${response.status.value}")
                        if (!append && offset > 0) onBytes(-offset)
                        FileOutputStream(part, append).use { output ->
                            response.bodyAsChannel().toInputStream().use { input ->
                                val buffer = ByteArray(64 * 1024)
                                var written = if (append) offset else 0L
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    written += count
                                    if (written > track.size) throw IOException("More data than expected")
                                    output.write(buffer, 0, count)
                                    onBytes(count.toLong())
                                }
                            }
                        }
                    }
            } else {
                onBytes(offset)
            }
        }
        val actual = withContext(Dispatchers.IO) { if (part.length() == track.size) sha256Hex(part.inputStream()) else null }
        if (actual == null || !MessageDigest.isEqual(actual.encodeToByteArray(), track.sha256.lowercase().encodeToByteArray())) {
            part.delete()
            return false
        }
        val song = track.song?.takeIf { it.id == track.videoId } ?: track.fallbackSong()
        val stored = library.importDownload(song, part, track.format)
        part.delete()
        return stored
    }
}

private fun SyncTrack.fallbackSong(): SongItem =
    SongItem(
        id = videoId,
        title = title,
        artists = artist.takeIf(String::isNotBlank)?.let { listOf(ArtistTiny(id = null, name = it)) }.orEmpty(),
        thumbnail = thumbnailUrl ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
        duration = durationSec?.toLong(),
        album = album?.let { AlbumTiny(id = null, name = it) },
    )

/** Local file and content URIs mean nothing on another device. */
private fun SongItem.shareableThumbnail(): String =
    thumbnail?.takeIf { it.startsWith("https://") || it.startsWith("http://") } ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"

private fun SongItem.forSync(): SongItem = copy(thumbnail = shareableThumbnail())
