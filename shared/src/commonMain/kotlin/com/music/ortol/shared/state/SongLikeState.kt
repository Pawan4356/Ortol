/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.db.entities.toSongItem
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.model.moveSelection
import com.music.ortol.shared.settings.BlockedContent
import com.music.ortol.shared.settings.ContentUndoHints
import com.music.ortol.shared.settings.ContentUndoPage
import com.music.ortol.shared.settings.Settings
import com.music.ortol.shared.youtube.logging.YtLogger
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.locks.ReentrantLock
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.atomicfu.locks.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

object SongLikeState {
    private const val TAG = "SongLikeState"
    private const val OFFLINE_ACCOUNT = "signed-out|account|"

    private val scope =
        CoroutineScope(
            Dispatchers.Default + SupervisorJob() +
                CoroutineExceptionHandler { _, error -> YtLogger.e(TAG, "Background like sync failed", error) },
        )
    private val _newLikes = MutableSharedFlow<SongItem>(extraBufferCapacity = 16)
    private val _likedSongsFlow = MutableStateFlow(loadLikedSongs())
    private val _likedSongRecency = MutableStateFlow<List<String>>(loadLikedSongRecency())
    val likedSongRecency: StateFlow<List<String>> = _likedSongRecency.asStateFlow()
    val likedSongsForDisplay: List<SongItem> get() = likedSongs.value
    private var importOwner = Any()
    private val remoteSyncGate = ReentrantLock()
    private val persistenceGate = ReentrantLock()
    private val persistenceRevision = atomic(0L)
    private var customOrdersSettings: Settings? = null
    private var customOrdersCache: Map<String, List<String>>? = null
    private var customOrderUpdates = emptyMap<String, List<SongItem>?>()
    private var pendingWrite = CompletableDeferred(Unit)
    private val snapshotWriter = SongLikeSnapshotWriter(scope, ::persistSnapshot)
    val newLikes = _newLikes.asSharedFlow()
    val likedSongsFlow: StateFlow<List<SongItem>> = _likedSongsFlow.asStateFlow()

    val likedSongs: StateFlow<List<SongItem>> = likedSongsFlow

    private val _likedSongIds = MutableStateFlow<Set<String>>(_likedSongsFlow.value.mapTo(hashSetOf(), SongItem::id))
    val likedSongIds: StateFlow<Set<String>> = _likedSongIds.asStateFlow()
    internal var likedSongIdsState by mutableStateOf(_likedSongIds.value)
        private set

    val likedSongIdsForDisplay: Flow<Set<String>> = likedSongIds

    private val _dislikedSongIds = MutableStateFlow<Set<String>>(loadDislikedSongIds())
    val dislikedSongIds: StateFlow<Set<String>> = _dislikedSongIds.asStateFlow()
    internal var dislikedSongIdsState by mutableStateOf(_dislikedSongIds.value)
        private set

    private val dislikedSongIdsLock = SynchronizedObject()

    private fun setLikedSongIds(ids: Set<String>) {
        _likedSongIds.value = ids
        Snapshot.withMutableSnapshot { likedSongIdsState = ids }
    }

    private fun updateDislikedSongIds(transform: (Set<String>) -> Set<String>) {
        synchronized(dislikedSongIdsLock) {
            val updated = transform(_dislikedSongIds.value)
            _dislikedSongIds.value = updated
            Snapshot.withMutableSnapshot { dislikedSongIdsState = updated }
        }
    }

    fun initialize() = Unit

    suspend fun recoverDatabaseLikes(database: MusicDatabase) {
        val settings = Settings.shared
        if (settings.databaseLikesRecoveryVersion >= DATABASE_LIKES_RECOVERY_VERSION) return
        // Runs at startup in unguarded app scopes; a malformed setting must not crash every launch.
        try {
            val account = remoteSyncGate.withLock { currentOrderAccount(settings) }
            val songs =
                database
                    .dao()
                    .likedSongsByCreateDateAsc()
                    .first()
                    .map { it.toSongItem() }
            remoteSyncGate.withLock {
                if (Settings.shared !== settings || currentOrderAccount(settings) != account) return
                persistenceGate.withLock {
                    if (settings.recoverDatabaseLikes(songs, likedSongs.value, likedSongRecency.value)) {
                        persistenceRevision.incrementAndGet()
                        _likedSongRecency.value = loadLikedSongRecency()
                        updateLikedSongs(loadLikedSongs())
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            YtLogger.e(TAG, "Database like recovery failed", e)
        }
    }

    fun refreshFromSettings() =
        remoteSyncGate.withLock {
            persistenceGate.withLock {
                persistenceRevision.incrementAndGet()
                customOrdersSettings = null
                customOrdersCache = null
                customOrderUpdates = emptyMap()
                _likedSongRecency.value = loadLikedSongRecency()
                updateLikedSongs(loadLikedSongs())
                updateDislikedSongIds { loadDislikedSongIds() }
            }
        }

    private fun loadLikedSongs(): List<SongItem> {
        val jsonString = Settings.shared.likedSongsJson
        return try {
            Json.decodeFromString<List<SongItem>>(jsonString)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun loadLikedSongRecency(): List<String> =
        runCatching { Json.decodeFromString<List<String>>(Settings.shared.likedSongsRecencyJson) }
            .getOrDefault(emptyList())
            .ifEmpty { loadLikedSongs().map(SongItem::id) }

    private fun updateLikedSongRecency(songs: List<SongItem>) {
        val ids = songs.mapTo(linkedSetOf(), SongItem::id)
        _likedSongRecency.update { recency ->
            val retained = recency.filter { it in ids }
            val retainedIds = retained.toHashSet()
            ids.filterNot { it in retainedIds } + retained
        }
    }

    private fun loadCustomOrders(): Map<String, List<String>> {
        val settings = Settings.shared
        if (customOrdersSettings !== settings) {
            persistenceRevision.incrementAndGet()
            customOrdersSettings = settings
            customOrdersCache = null
            customOrderUpdates = emptyMap()
        }
        return customOrdersCache ?: runCatching {
            Json.decodeFromString<Map<String, List<String>>>(settings.likedSongsCustomOrdersJson)
        }.getOrDefault(emptyMap()).also { customOrdersCache = it }
    }

    private fun savedCustomOrder(account: String): List<String>? =
        if (account in customOrderUpdates) customOrderUpdates[account]?.map(SongItem::id) else loadCustomOrders()[account]

    // Likes are kept per order account. Without sign-in it is the signed-out library, and an install
    // that was signed in before accounts were removed moves to the offline copy of that account.
    private fun currentOrderAccount(settings: Settings = Settings.shared): String {
        val previous = settings.likedSongsOrderAccount
        return when {
            previous.isBlank() -> "signed-out|${settings.innerTubeAuthUser}"
            previous.startsWith("signed-out|") -> previous
            else -> OFFLINE_ACCOUNT + previous
        }
    }

    fun activateCurrentAccount(): String =
        remoteSyncGate.withLock {
            activateOrderAccount()
            Settings.shared.likedSongsOrderAccount
        }

    private fun activateOrderAccount(): Boolean {
        val settings = Settings.shared
        val current = currentOrderAccount(settings)
        val previous = settings.likedSongsOrderAccount
        loadCustomOrders()
        if (previous.isBlank()) {
            importOwner = Any()
            settings.likedSongsOrderAccount = current
            if (settings.likedSongsOrderCustomized && savedCustomOrder(current) == null) {
                saveLikedSongs()
            }
            return false
        }
        if (previous == current) return false
        // Leaving a signed-in account keeps only the songs that are also saved on this device.
        val retained =
            _likedSongsFlow.value.filter { it.isLocal || it.libraryAddedAt != null || SongMetadataState.isInLibrary(it) }
        customOrdersCache = null
        updateLikedSongs(retained)
        persistenceGate.withLock {
            persistenceRevision.incrementAndGet()
            settings.likedSongsJson = Json.encodeToString(_likedSongsFlow.value)
            settings.likedSongsRecencyJson = Json.encodeToString(likedSongRecency.value)
            settings.likedSongIds = _likedSongsFlow.value.joinToString(",", transform = SongItem::id)
            settings.likedSongsOrderCustomized = false
            settings.likedSongsOrderAccount = current
        }
        enqueueSnapshot()
        return true
    }

    private fun saveLikedSongs() {
        val account = Settings.shared.likedSongsOrderAccount
        customOrderUpdates = customOrderUpdates + (account to _likedSongsFlow.value.takeIf { Settings.shared.likedSongsOrderCustomized })
        enqueueSnapshot()
    }

    private fun enqueueSnapshot() {
        val orders = loadCustomOrders()
        pendingWrite =
            snapshotWriter.submit(
                SongLikeSnapshot(
                    Settings.shared,
                    Settings.shared.likedSongsOrderAccount,
                    persistenceRevision.incrementAndGet(),
                    _likedSongsFlow.value,
                    orders,
                    customOrderUpdates,
                    likedSongRecency.value,
                ),
            )
    }

    private fun persistSnapshot(snapshot: SongLikeSnapshot) {
        try {
            if (persistenceRevision.value != snapshot.revision) return
            val songsJson = Json.encodeToString(snapshot.songs)
            val recencyJson = Json.encodeToString(snapshot.recency)
            val songIds = snapshot.songs.joinToString(",", transform = SongItem::id)
            val orders = snapshot.customOrders.toMutableMap()
            snapshot.customOrderUpdates.forEach { (account, songs) ->
                if (songs == null) orders.remove(account) else orders[account] = songs.map(SongItem::id)
            }
            val ordersJson = Json.encodeToString(orders)
            persistenceGate.withLock {
                val accountMatches = currentOrderAccount(snapshot.settings) == snapshot.account
                if (persistenceRevision.value != snapshot.revision || Settings.shared !== snapshot.settings ||
                    snapshot.settings.likedSongsOrderAccount != snapshot.account ||
                    !accountMatches
                ) {
                    return
                }
                snapshot.settings.likedSongsJson = songsJson
                snapshot.settings.likedSongsRecencyJson = recencyJson
                snapshot.settings.likedSongIds = songIds
                snapshot.settings.likedSongsCustomOrdersJson = ordersJson
            }
            remoteSyncGate.withLock {
                if (persistenceRevision.value == snapshot.revision && Settings.shared === snapshot.settings) {
                    customOrdersCache = orders
                    customOrderUpdates = emptyMap()
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun updateLikedSongs(
        songs: List<SongItem>,
        ids: Set<String> = songs.mapTo(hashSetOf(), SongItem::id),
    ) {
        val librarySongs = songs.map { it.copy(originalQueueItemId = null, queuePlaylistId = null) }
        updateLikedSongRecency(librarySongs)
        _likedSongsFlow.value = librarySongs
        setLikedSongIds(ids)
    }

    private fun loadDislikedSongIds(): Set<String> =
        Settings.shared.dislikedSongIds
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()

    private fun saveDislikedSongIds() {
        Settings.shared.dislikedSongIds = dislikedSongIds.value.joinToString(",")
    }

    fun isLiked(songId: String): Boolean =
        songId.isNotBlank() && songId in likedSongIds.value

    fun isDisliked(songId: String): Boolean = songId.isNotBlank() && songId in dislikedSongIds.value

    fun replaceLikesLocally(
        songs: List<SongItem>,
        orderCustomized: Boolean? = null,
    ) = remoteSyncGate.withLock {
        activateOrderAccount()
        Settings.shared.likedSongsOrderCustomized = orderCustomized ?: Settings.shared.likedSongsOrderCustomized
        updateLikedSongs(songs.distinctBy(SongItem::id))
        saveLikedSongs()
    }

    fun moveLike(
        songId: String,
        targetSongId: String,
        selectedSongIds: Set<String> = emptySet(),
    ) = remoteSyncGate.withLock {
        activateOrderAccount()
        val reordered = moveLikedSong(_likedSongsFlow.value, songId, targetSongId, selectedSongIds)
        if (reordered != _likedSongsFlow.value) {
            Settings.shared.likedSongsOrderCustomized = true
            updateLikedSongs(reordered, likedSongIds.value)
            saveLikedSongs()
        }
    }

    // Likes are local, so the list is always complete.
    suspend fun awaitCompleteLikes(): List<SongItem>? = likedSongs.value

    fun toggleLike(song: SongItem): Boolean =
        remoteSyncGate.withLock {
            activateOrderAccount()
            val currentList = _likedSongsFlow.value.toMutableList()
            val index = currentList.indexOfFirst { it.id == song.id }
            val liked = !isLiked(song.id)

            val likedSong = song.copy(originalQueueItemId = null, queuePlaylistId = null)
            if (liked) {
                currentList.add(0, likedSong)
                removeDislike(song.id, sync = false)
            } else if (index >= 0) {
                currentList.removeAt(index)
            }

            updateLikedSongs(currentList)
            saveLikedSongs()
            if (liked) _newLikes.tryEmit(likedSong)
            return liked
        }

    fun addLike(song: SongItem): Boolean = addLikes(listOf(song)) > 0

    fun addLikes(songs: List<SongItem>): Int =
        remoteSyncGate.withLock {
            activateOrderAccount()
            val ids = _likedSongsFlow.value.mapTo(hashSetOf(), SongItem::id)
            val added =
                songs.map { it.copy(originalQueueItemId = null, queuePlaylistId = null) }.filter { it.id.isNotBlank() && ids.add(it.id) }
            if (added.isEmpty()) return 0
            updateLikedSongs(added.asReversed() + _likedSongsFlow.value, ids)
            added.forEach { removeDislike(it.id, sync = false) }
            saveLikedSongs()
            scope.launch { added.forEach { _newLikes.emit(it) } }
            added.size
        }

    internal fun captureLikeImporter(): (List<SongItem>) -> Unit {
        val owner =
            remoteSyncGate.withLock {
                activateOrderAccount()
                importOwner
            }
        return { songs -> appendLikes(songs, owner) }
    }

    private fun appendLikes(
        songs: List<SongItem>,
        owner: Any,
    ) = remoteSyncGate.withLock {
        activateOrderAccount()
        if (owner !== importOwner) return@withLock
        val currentList = _likedSongsFlow.value.toMutableList()
        val existingIds = currentList.mapTo(HashSet()) { it.id }
        val toAdd = songs.filter { existingIds.add(it.id) }
        if (toAdd.isNotEmpty()) {
            currentList.addAll(toAdd)
            updateLikedSongs(currentList, existingIds)
            toAdd.forEach { removeDislike(it.id, sync = false) }
            saveLikedSongs()
        }
    }

    fun removeLike(songId: String): Boolean = removeLikes(listOf(songId)) > 0

    fun removeLikes(songIds: Collection<String>): Int =
        remoteSyncGate.withLock {
            activateOrderAccount()
            val ids = songIds.toHashSet()
            val removed = likedSongsForDisplay.filter { it.id in ids }
            if (removed.isEmpty()) return 0
            updateLikedSongs(_likedSongsFlow.value.filterNot { it.id in ids })
            saveLikedSongs()
            removed.size
        }

    fun dislike(song: SongItem): Boolean =
        remoteSyncGate.withLock {
            activateOrderAccount()
            if (song.id.isBlank()) return false
            if (isDisliked(song.id)) return false

            updateLikedSongs(_likedSongsFlow.value.filterNot { it.id == song.id })
            saveLikedSongs()

            updateDislikedSongIds { it + song.id }
            saveDislikedSongIds()
            BlockedContent.rememberDislikedSong(song)
            ContentUndoHints.request(ContentUndoPage.BLOCKED_SONGS)
            return true
        }

    fun toggleDislike(song: SongItem): Boolean {
        if (isDisliked(song.id)) {
            removeDislike(song.id)
            return false
        }
        return dislike(song)
    }

    fun removeDislike(
        songId: String,
        sync: Boolean = true,
    ): Boolean =
        remoteSyncGate.withLock {
            if (sync) activateOrderAccount()
            if (songId.isBlank() || !isDisliked(songId)) return@withLock false
            updateDislikedSongIds { it - songId }
            saveDislikedSongIds()
            BlockedContent.unblockSong(songId)
            true
        }
}

internal data class SongLikeSnapshot(
    val settings: Settings,
    val account: String,
    val revision: Long,
    val songs: List<SongItem>,
    val customOrders: Map<String, List<String>>,
    val customOrderUpdates: Map<String, List<SongItem>?>,
    val recency: List<String> = songs.map(SongItem::id),
)

internal class SongLikeSnapshotWriter(
    scope: CoroutineScope,
    write: suspend (SongLikeSnapshot) -> Unit,
) {
    private data class PendingWrite(
        val snapshot: SongLikeSnapshot,
        val completion: CompletableDeferred<Unit> = CompletableDeferred(),
    )

    private val pending = Channel<PendingWrite>(Channel.CONFLATED, onUndeliveredElement = { it.completion.complete(Unit) })

    init {
        scope.launch {
            for (request in pending) {
                try {
                    write(request.snapshot)
                } finally {
                    request.completion.complete(Unit)
                }
            }
        }
    }

    fun submit(snapshot: SongLikeSnapshot): CompletableDeferred<Unit> =
        PendingWrite(snapshot).also { pending.trySend(it).getOrThrow() }.completion
}

fun moveLikedSong(
    songs: List<SongItem>,
    songId: String,
    targetSongId: String,
    selectedSongIds: Set<String> = emptySet(),
): List<SongItem> {
    val fromIndex = songs.indexOfFirst { it.id == songId }
    val toIndex = songs.indexOfFirst { it.id == targetSongId }
    if (fromIndex < 0 || toIndex < 0 || fromIndex == toIndex) return songs
    return songs.moveSelection(fromIndex, toIndex, songs.indices.filterTo(mutableSetOf()) { songs[it].id in selectedSongIds })
}
