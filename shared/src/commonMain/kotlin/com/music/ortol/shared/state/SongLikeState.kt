/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.music.ortol.shared.api.SongVote
import com.music.ortol.shared.auth.supportedYouTubeAuthCredential
import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.db.entities.toSongItem
import com.music.ortol.shared.deviceconnect.DeviceCrypto
import com.music.ortol.shared.deviceconnect.toBase64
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    private val mutableRemotePreview = MutableStateFlow<Map<String, SongItem>?>(null)
    internal val remotePreview: StateFlow<Map<String, SongItem>?> = mutableRemotePreview.asStateFlow()
    internal var remotePreviewState by mutableStateOf<Map<String, SongItem>?>(null)
        private set
    val hasPartialLikes: Boolean get() = remotePreview.value != null
    val likedSongsForDisplay: List<SongItem> get() = currentLikedSongsDisplay.songs
    val currentLikedSongsDisplay: LikedSongsDisplay
        get() {
            // Preview first: a refresh publishes its songs before clearing the preview, so a race yields partial = true.
            val preview = remotePreview.value
            return toLikedSongsDisplay(likedSongs.value, preview)
        }

    private val _isRefreshing = MutableStateFlow<Boolean>(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()
    private val voteSyncMutex = Mutex()
    private var importVoteChanges: MutableSet<String>? = null
    private var importOwner = Any()
    private val voteRevision = atomic(0L)
    private val remoteSyncGate = ReentrantLock()
    private val remoteSyncGeneration = LatestCallGate()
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

    val likedSongIdsForDisplay: Flow<Set<String>> =
        combine(likedSongIds, remotePreview) { ids, preview -> ids + preview.orEmpty().keys }.distinctUntilChanged()
    val likedSongsDisplay: Flow<LikedSongsDisplay> =
        combine(likedSongs, remotePreview, ::toLikedSongsDisplay).distinctUntilChanged()

    private fun toLikedSongsDisplay(
        songs: List<SongItem>,
        preview: Map<String, SongItem>?,
    ) = LikedSongsDisplay(preview?.let { (songs + it.values).distinctBy(SongItem::id) } ?: songs, preview != null)

    private val _dislikedSongIds = MutableStateFlow<Set<String>>(loadDislikedSongIds())
    val dislikedSongIds: StateFlow<Set<String>> = _dislikedSongIds.asStateFlow()
    internal var dislikedSongIdsState by mutableStateOf(_dislikedSongIds.value)
        private set

    private val dislikedSongIdsLock = SynchronizedObject()

    private fun setRemotePreview(preview: Map<String, SongItem>?) {
        mutableRemotePreview.value = preview
        Snapshot.withMutableSnapshot { remotePreviewState = preview }
    }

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
            remoteSyncGeneration.begin()
            setRemotePreview(null)
            voteRevision.incrementAndGet()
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

    private fun cookieOrderAccount(
        cookie: String,
        authUser: String,
    ): String? =
        supportedYouTubeAuthCredential(cookie)?.let { credential ->
            val identity =
                DeviceCrypto
                    .hmacSha256(credential.encodeToByteArray(), LIKED_ORDER_ACCOUNT_LABEL.encodeToByteArray())
                    .toBase64()
            "$identity|$authUser"
        }

    private fun currentOrderAccount(settings: Settings = Settings.shared): String {
        val authUser = settings.innerTubeAuthUser
        val dataSyncId = settings.dataSyncId
        if (dataSyncId.isNotBlank()) return "$dataSyncId|$authUser"
        val previous = settings.likedSongsOrderAccount
        if (settings.credentialsPending && previous.isNotBlank()) return previous
        // A cookie-only login cannot claim the last account's offline edits until discovery identifies the channel.
        if (previous.startsWith(OFFLINE_ACCOUNT)) return previous
        cookieOrderAccount(settings.innerTubeCookie, authUser)?.let { return it }
        return when {
            previous.isBlank() -> "signed-out|$authUser"
            previous.startsWith("signed-out|") -> previous
            else -> OFFLINE_ACCOUNT + previous
        }
    }

    private fun isVerifiedPersonalSession(
        settings: Settings,
        account: String,
    ): Boolean {
        val dataSyncId = settings.dataSyncId
        return dataSyncId.isNotBlank() &&
            settings.delegatedSessionId.isEmpty() &&
            settings.delegatedSessionDataSyncId == dataSyncId &&
            account == "$dataSyncId|${settings.innerTubeAuthUser}"
    }

    private fun isUnverifiedCookieIdentityTransition(
        settings: Settings,
        previous: String,
        current: String,
    ): Boolean {
        val dataSyncId = settings.dataSyncId
        if (dataSyncId.isBlank() || settings.delegatedSessionDataSyncId == dataSyncId) return false
        if (current != "$dataSyncId|${settings.innerTubeAuthUser}") return false
        val oldAccount = cookieOrderAccount(settings.innerTubeCookie, settings.innerTubeAuthUser) ?: return false
        return previous.removePrefix(OFFLINE_ACCOUNT) == oldAccount && previous != current
    }

    private fun migrateCookieOrderState(
        settings: Settings,
        oldAccount: String,
        newAccount: String,
    ) {
        customOrdersCache = null
        val orders = loadCustomOrders().toMutableMap()
        val offlineAccount = OFFLINE_ACCOUNT + oldAccount
        val migratedOrder = savedCustomOrder(oldAccount)
        val existingNewOrder = savedCustomOrder(newAccount)
        val hasFinalOrder =
            when {
                settings.likedSongsOrderAccount == offlineAccount && settings.likedSongsOrderCustomized -> {
                    orders[newAccount] = mergeOfflineOrder(existingNewOrder ?: migratedOrder.orEmpty(), _likedSongsFlow.value)
                    true
                }

                existingNewOrder != null -> {
                    orders[newAccount] = existingNewOrder
                    updateLikedSongs(_likedSongsFlow.value.applyCustomOrder(existingNewOrder))
                    true
                }

                migratedOrder != null -> {
                    orders[newAccount] = migratedOrder
                    true
                }

                settings.likedSongsOrderAccount == oldAccount && settings.likedSongsOrderCustomized -> {
                    orders[newAccount] = _likedSongsFlow.value.map(SongItem::id)
                    true
                }

                else -> {
                    orders.remove(newAccount)
                    false
                }
            }
        // Keep the source identity until the likes snapshot is written so a failed migration can retry.
        val stagedOrdersJson = Json.encodeToString(orders)
        val songsJson = Json.encodeToString(_likedSongsFlow.value)
        val recencyJson = Json.encodeToString(likedSongRecency.value)
        val songIds = _likedSongsFlow.value.joinToString(",", transform = SongItem::id)
        persistenceGate.withLock {
            persistenceRevision.incrementAndGet()
            settings.likedSongsCustomOrdersJson = stagedOrdersJson
            settings.likedSongsJson = songsJson
            settings.likedSongsRecencyJson = recencyJson
            settings.likedSongIds = songIds
            settings.likedSongsOrderCustomized = hasFinalOrder
            settings.likedSongsOrderAccount = newAccount
        }
        val cleanedOrders = orders - oldAccount - offlineAccount
        if (cleanedOrders.size != orders.size) {
            val cleanedOrdersJson = Json.encodeToString(cleanedOrders)
            persistenceGate.withLock {
                persistenceRevision.incrementAndGet()
                settings.likedSongsCustomOrdersJson = cleanedOrdersJson
            }
        }
        customOrdersCache = cleanedOrders
        customOrderUpdates = customOrderUpdates - oldAccount - offlineAccount - newAccount
        enqueueSnapshot()
    }

    private fun pendingCookieOrderSourceAccount(
        settings: Settings,
        previous: String,
        current: String,
    ): String? {
        if (!isVerifiedPersonalSession(settings, current)) return null
        val oldAccount = cookieOrderAccount(settings.innerTubeCookie, settings.innerTubeAuthUser) ?: return null
        if (oldAccount == current) return null
        if (previous.removePrefix(OFFLINE_ACCOUNT) == oldAccount) return oldAccount
        if (previous != current) return null
        val orders = loadCustomOrders()
        return oldAccount.takeIf { it in orders || OFFLINE_ACCOUNT + it in orders }
    }

    private fun tryCompleteCookieOrderMigration(
        settings: Settings,
        previous: String,
        current: String,
    ): Boolean {
        val oldAccount = pendingCookieOrderSourceAccount(settings, previous, current) ?: return false
        migrateCookieOrderState(settings, oldAccount, current)
        return true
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
        if (tryCompleteCookieOrderMigration(settings, previous, current) ||
            previous == current ||
            isUnverifiedCookieIdentityTransition(settings, previous, current)
        ) {
            return false
        }

        val signingOut = current == OFFLINE_ACCOUNT + previous
        val returning = previous == OFFLINE_ACCOUNT + current
        val guest = previous.startsWith("signed-out|") && !previous.startsWith(OFFLINE_ACCOUNT)
        // Imports follow the same library through first login, sign-out and verified account discovery.
        if (!signingOut && !returning && !guest) importOwner = Any()
        val songs = _likedSongsFlow.value
        val retained =
            when {
                signingOut -> songs.filter { it.isLocal || it.libraryAddedAt != null || SongMetadataState.isInLibrary(it) }
                returning || guest -> songs
                else -> songs.filter(SongItem::isLocal)
            }
        val votes =
            when {
                signingOut || returning -> pendingVotes() - songs.filter(SongItem::isLocal).map(SongItem::id).toSet()
                guest -> retained.filterNot(SongItem::isLocal).associate { it.id to SongVote.LIKE }
                else -> emptyMap()
            }
        remoteSyncGeneration.begin()
        setRemotePreview(null)
        savePendingVotes(votes)
        voteRevision.incrementAndGet()
        customOrdersCache = null
        val savedOrder = savedCustomOrder(current)
        val offlineOrder =
            if (returning && settings.likedSongsOrderCustomized) {
                val merged = mergeOfflineOrder(savedOrder.orEmpty(), retained)
                (loadCustomOrders() - previous) + (current to merged)
            } else {
                null
            }
        val customized = !signingOut && (savedOrder != null || ((returning || guest) && settings.likedSongsOrderCustomized))
        updateLikedSongs(retained)
        persistenceGate.withLock {
            persistenceRevision.incrementAndGet()
            settings.likedSongsJson = Json.encodeToString(_likedSongsFlow.value)
            settings.likedSongsRecencyJson = Json.encodeToString(likedSongRecency.value)
            settings.likedSongIds = _likedSongsFlow.value.joinToString(",", transform = SongItem::id)
            if (offlineOrder != null) {
                settings.likedSongsCustomOrdersJson = Json.encodeToString(offlineOrder)
                customOrdersCache = offlineOrder
                customOrderUpdates = customOrderUpdates - previous - current
            }
            settings.likedSongsOrderCustomized = customized
            settings.likedSongsOrderAccount = current
        }
        if (guest && savedOrder == null) saveLikedSongs() else enqueueSnapshot()
        return true
    }

    private fun mergeOfflineOrder(
        saved: List<String>,
        retained: List<SongItem>,
    ): List<String> {
        // Refill the visible slots in their edited order, keeping remote-only songs in place.
        val visible = retained.map(SongItem::id)
        val remaining = visible.toMutableSet()
        val slots = saved.map { id -> if (remaining.remove(id)) null else id }
        var index = remaining.size
        return visible.take(index) + slots.map { it ?: visible[index++] }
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
                val currentAccount = currentOrderAccount(snapshot.settings)
                val accountMatches =
                    currentAccount == snapshot.account ||
                        isUnverifiedCookieIdentityTransition(snapshot.settings, snapshot.account, currentAccount)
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
        songId.isNotBlank() && (songId in likedSongIds.value || remotePreview.value?.containsKey(songId) == true)

    fun isDisliked(songId: String): Boolean = songId.isNotBlank() && songId in dislikedSongIds.value

    fun replaceLikesLocally(
        songs: List<SongItem>,
        orderCustomized: Boolean? = null,
    ) = remoteSyncGate.withLock {
        activateOrderAccount()
        voteRevision.incrementAndGet()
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
            if (!song.isLocal) syncLike(song.id, liked)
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
            queueVotes(added.filterNot(SongItem::isLocal).associate { it.id to SongVote.LIKE })
            scope.launch { added.forEach { _newLikes.emit(it) } }
            added.size
        }

    internal suspend fun <T> withImportVoteSync(block: suspend () -> T): T =
        voteSyncMutex.withLock {
            remoteSyncGate.withLock { importVoteChanges = mutableSetOf() }
            try {
                block()
            } finally {
                remoteSyncGate.withLock { importVoteChanges = null }
            }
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
        val acknowledged = songs.filterNot { importVoteChanges?.contains(it.id) == true }
        val currentList = _likedSongsFlow.value.toMutableList()
        val existingIds = currentList.mapTo(HashSet()) { it.id }
        val toAdd = acknowledged.filter { existingIds.add(it.id) }
        if (toAdd.isNotEmpty()) {
            voteRevision.incrementAndGet()
            currentList.addAll(toAdd)
            updateLikedSongs(currentList, existingIds)
            toAdd.forEach { removeDislike(it.id, sync = false) }
            saveLikedSongs()
        }
        val votes = acknowledged.filterNot(SongItem::isLocal).associate { it.id to SongVote.LIKE }
        if (votes.isNotEmpty()) queueVotes(votes, sync = false)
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
            queueVotes(removed.filterNot(SongItem::isLocal).associate { it.id to SongVote.INDIFFERENT })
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
            if (!song.isLocal) syncDislike(song.id, disliked = true)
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
            if (sync) syncDislike(songId, disliked = false)
            true
        }

    internal fun voteObservationRevision(): Long = voteRevision.value

    internal fun reconcileRemoteVotes(
        votes: Map<String, SongVote>,
        revision: Long,
        dislikedSongs: Map<String, SongItem> = emptyMap(),
    ) = remoteSyncGate.withLock {
        if (votes.isEmpty() || voteRevision.value != revision || currentOrderAccount().startsWith(OFFLINE_ACCOUNT)) return@withLock
        val previousDislikedSongIds = dislikedSongIds.value
        val pending = pendingVotes().toMutableMap()
        votes.forEach { (id, vote) ->
            if (pending[id] != null && pending[id] != vote) return@forEach
            if (pending[id] == SongVote.DISLIKE) pending.remove(id)
            when (vote) {
                SongVote.DISLIKE -> {
                    updateDislikedSongIds { it + id }
                    if (BlockedContent.songs().none { it.id == id && it.title != id }) {
                        (_likedSongsFlow.value.firstOrNull { it.id == id } ?: dislikedSongs[id])
                            ?.let(BlockedContent::rememberDislikedSong)
                    }
                    updateLikedSongs(_likedSongsFlow.value.filterNot { it.id == id })
                }

                SongVote.INDIFFERENT -> {
                    removeDislike(id, sync = false)
                    updateLikedSongs(_likedSongsFlow.value.filterNot { it.id == id })
                }

                SongVote.LIKE -> {
                    removeDislike(id, sync = false)
                }
            }
        }
        savePendingVotes(pending)
        saveLikedSongs()
        saveDislikedSongIds()
        if (dislikedSongIds.value != previousDislikedSongIds) BlockedContent.contentFiltersChanged()
    }

    private fun pendingVotes(): Map<String, SongVote> =
        runCatching { Json.decodeFromString<Map<String, SongVote>>(Settings.shared.pendingSongVotesJson) }.getOrDefault(emptyMap())

    private fun savePendingVotes(votes: Map<String, SongVote>) {
        Settings.shared.pendingSongVotesJson = Json.encodeToString(votes)
    }

    private fun syncLike(
        songId: String,
        liked: Boolean,
    ) = queueVote(songId, if (liked) SongVote.LIKE else SongVote.INDIFFERENT)

    private fun syncDislike(
        songId: String,
        disliked: Boolean,
    ) = queueVote(songId, if (disliked) SongVote.DISLIKE else SongVote.INDIFFERENT)

    private fun queueVote(
        songId: String,
        vote: SongVote,
    ) = queueVotes(mapOf(songId to vote))

    private fun queueVotes(
        votes: Map<String, SongVote>,
        sync: Boolean = true,
    ) {
        if (votes.isEmpty()) return
        remoteSyncGate.withLock {
            importVoteChanges?.addAll(votes.keys)
            voteRevision.incrementAndGet()
            setRemotePreview(
                mutableRemotePreview.value?.filterKeys { votes[it].let { vote -> vote == null || vote == SongVote.LIKE } },
            )
            savePendingVotes(pendingVotes() + votes)
        }
    }
}

data class LikedSongsDisplay(
    val songs: List<SongItem>,
    val partial: Boolean,
)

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

internal class LatestCallGate {
    private val generation = atomic(0L)

    fun begin(): Long = generation.incrementAndGet()

    fun isCurrent(candidate: Long): Boolean = generation.value == candidate
}

private const val LIKED_ORDER_ACCOUNT_LABEL = "ortol-liked-order-v1/account"

private fun List<SongItem>.applyCustomOrder(order: List<String>?): List<SongItem> {
    if (order == null) return distinctBy(SongItem::id)
    val remote = distinctBy(SongItem::id)
    val byId = remote.associateBy(SongItem::id)
    val ordered = order.mapNotNull(byId::get)
    val orderedIds = ordered.mapTo(mutableSetOf(), SongItem::id)
    return remote.filterNot { it.id in orderedIds } + ordered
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
