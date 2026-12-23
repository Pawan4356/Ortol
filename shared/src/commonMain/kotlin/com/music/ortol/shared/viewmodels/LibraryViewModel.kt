package com.music.ortol.shared.viewmodels

import androidx.compose.runtime.snapshotFlow
import com.music.ortol.shared.api.YouTubeRepository
import com.music.ortol.shared.constants.AlbumFilter
import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.db.daos.DatabaseDao
import com.music.ortol.shared.db.daos.SongSearchRow
import com.music.ortol.shared.db.daos.matchesNormalizedQuery
import com.music.ortol.shared.db.entities.Album
import com.music.ortol.shared.db.entities.PlaylistEntity
import com.music.ortol.shared.db.entities.Song
import com.music.ortol.shared.db.entities.toSongItem
import com.music.ortol.shared.db.refreshHistoryPlaylists
import com.music.ortol.shared.db.repairRemotePlaylistMembership
import com.music.ortol.shared.model.AlbumItem
import com.music.ortol.shared.model.ArtistItem
import com.music.ortol.shared.model.ArtistTiny
import com.music.ortol.shared.model.EpisodeItem
import com.music.ortol.shared.model.PlaylistItem
import com.music.ortol.shared.model.PodcastItem
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.model.YTItem
import com.music.ortol.shared.model.albumLibraryKey
import com.music.ortol.shared.model.isPodcast
import com.music.ortol.shared.model.librarySearchKey
import com.music.ortol.shared.model.playlistLibraryKey
import com.music.ortol.shared.model.withDownloadsPlayable
import com.music.ortol.shared.playlist.LibraryBookmarkMutations
import com.music.ortol.shared.playlist.LibraryBookmarkSnapshot
import com.music.ortol.shared.playlist.LibraryDeletionTracker
import com.music.ortol.shared.settings.Settings
import com.music.ortol.shared.state.GlobalYouTube
import com.music.ortol.shared.state.GlobalYouTubeRepository
import com.music.ortol.shared.state.PodcastLibrary
import com.music.ortol.shared.state.SongLikeState
import com.music.ortol.shared.utils.normalizeForSearch
import com.music.ortol.shared.youtube.logging.YtLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds

const val LIBRARY_REFRESH_TTL_MILLIS = 5 * 60 * 1000L
const val LIBRARY_SEARCH_DEBOUNCE_MILLIS = 300L
internal const val LIBRARY_SEARCH_PAGE_SIZE = 200

internal enum class LocalLibraryCollection(
    val tables: Set<String>,
) {
    PLAYLISTS(setOf("playlist", "playlist_song_map", "song", "album", "song_album_map", "cached_audio")),
    SONGS(setOf("song", "artist", "song_artist_map", "album", "song_album_map", "format", "playlist", "playlist_song_map", "cached_audio")),
    EPISODES(setOf("song", "artist", "song_artist_map", "album", "song_album_map", "format")),
    ARTISTS(setOf("artist", "song_artist_map", "song")),
    ALBUMS(setOf("album", "album_artist_map", "artist", "song", "song_album_map", "playlist", "playlist_song_map", "cached_audio")),
    PODCASTS(setOf("podcast")),
}

fun shouldRefreshLibrary(
    nowEpochMillis: Long,
    lastRefreshEpochMillis: Long,
): Boolean = lastRefreshEpochMillis <= 0L || nowEpochMillis - lastRefreshEpochMillis >= LIBRARY_REFRESH_TTL_MILLIS

@OptIn(FlowPreview::class)
class LibraryViewModel(
    private val scope: CoroutineScope,
    private val database: MusicDatabase? = null,
    private val downloadedSongIds: Flow<Set<String>>? = null,
    private val repository: YouTubeRepository = GlobalYouTubeRepository.instance,
    private val downloadedSongDates: Flow<Map<String, Long>>? = null,
) {
    private val _uiState = MutableStateFlow(LibraryUiState(isLoading = database != null))
    private var downloadedKeys: Set<String> = emptySet()
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()
    val presentation = LibraryPresentation()
    private val localActive = MutableStateFlow(false)
    private val localReloads = Channel<Unit>(Channel.CONFLATED)
    private val pendingLocalCollections = MutableStateFlow(LocalLibraryCollection.entries.toSet())

    @Volatile private var localReloadNeeded = true
    private var hasLoadedLocal = false
    private var localItems = emptyMap<LocalLibraryCollection, List<YTItem>>()
    private var localCollectionSongs = emptyList<SongItem>()
    private var localDownloadedSongs = emptyList<SongItem>()
    private var localDownloadedAlbums = emptyList<AlbumItem>()
    private var localDownloadedAlbumSongIds = emptyMap<String, List<String>>()
    private var localDownloadedPlaylistSongIds = emptyMap<String, List<String>>()
    private var localItemsAccountKey: String? = null
    private var localItemsPageId: String? = null
    private var localItemsDeletionVersion = -1L
    private var localItemsBookmarkSnapshot: LibraryBookmarkSnapshot? = null
    private var lastLoadedAlbumFilter: AlbumFilter? = null
    private var cachedAlbumPageItems = emptyList<AlbumItem>()

    private fun markLocalDirty(collections: Set<LocalLibraryCollection> = LocalLibraryCollection.entries.toSet()) {
        if (LocalLibraryCollection.SONGS in collections) {
            songsInvalidationGeneration++
            preparedSearchIds = null
        }
        if (collections.isNotEmpty()) {
            pendingLocalCollections.update { it + collections }
        }
        localReloadNeeded = true
        if (localActive.value) localReloads.trySend(Unit)
    }

    private fun requestLocalReload(collections: Set<LocalLibraryCollection> = LocalLibraryCollection.entries.toSet()) {
        markLocalDirty(collections)
    }

    private fun needsLocalReload(): Boolean =
        !hasLoadedLocal ||
            localReloadNeeded ||
            pendingLocalCollections.value.isNotEmpty() ||
            localItemsAccountKey != currentLibraryAccountKey() ||
            localItemsPageId != currentLibraryPageId() ||
            localItemsDeletionVersion != playlistDeletionVersion ||
            localItemsBookmarkSnapshot != LibraryBookmarkMutations.capture() ||
            lastLoadedAlbumFilter != Settings.shared.albumFilter

    private data class SearchRequest(
        val query: String = "",
        val descending: Boolean = false,
        val revision: Long = 0L,
    )

    private val searchRequest = MutableStateFlow(SearchRequest())
    private var loadedSearchRequest: SearchRequest? = null
    private var preparedSearchIds: List<String>? = null
    private var preparedSearchSongsGeneration = -1L
    private var songsInvalidationGeneration = 0L
    private var searchPageJob: Job? = null
    private val _contentSearchHasMore = MutableStateFlow(false)
    val contentSearchHasMore = _contentSearchHasMore.asStateFlow()
    private val _contentMatchedSongs = MutableStateFlow<List<SongItem>>(emptyList())
    val contentMatchedSongs: StateFlow<List<SongItem>> = _contentMatchedSongs.asStateFlow()
    private var hasRefreshedAfterHomeLoaded = false
    private var repairJob: Job? = null
    private var playlistDeletionVersion = 0L

    fun setActive(active: Boolean) {
        localActive.value = active
        if (!active) {
            searchPageJob?.cancel()
            loadedSearchRequest = null
            preparedSearchIds = null
        }
    }

    fun setSearchQuery(query: String) {
        updateSearchRequest(searchRequest.value.copy(query = query))
    }

    fun setSearchDescending(descending: Boolean) {
        updateSearchRequest(searchRequest.value.copy(descending = descending))
    }

    private fun updateSearchRequest(request: SearchRequest) {
        if (searchRequest.value == request) return
        searchPageJob?.cancel()
        loadedSearchRequest = null
        preparedSearchIds = null
        _contentMatchedSongs.value = emptyList()
        _contentSearchHasMore.value = false
        searchRequest.value = request.copy(revision = request.revision + 1L)
    }

    // Desktop keeps download dates outside Room, so search pages need the same hydration as library rows.
    private suspend fun List<SongItem>.withDownloadDates(): List<SongItem> {
        val dates = downloadedSongDates?.first() ?: return this
        return map { it.copy(downloadedAt = dates[it.id]) }
    }

    fun loadMoreContentMatches() {
        val request = loadedSearchRequest ?: return
        if (!localActive.value || !_contentSearchHasMore.value || searchPageJob?.isActive == true) return
        searchPageJob =
            scope.launch {
                val offset = _contentMatchedSongs.value.size
                val currentSongsGeneration = songsInvalidationGeneration
                val allIds =
                    preparedSearchIds
                        ?.takeIf { preparedSearchSongsGeneration == currentSongsGeneration }
                        ?: database
                            ?.let { contentMatchedSongIds(it, request.query, descending = request.descending) }
                            .orEmpty()
                            .also { ids ->
                                if (loadedSearchRequest == request &&
                                    searchRequest.value == request &&
                                    songsInvalidationGeneration == currentSongsGeneration
                                ) {
                                    preparedSearchIds = ids
                                    preparedSearchSongsGeneration = currentSongsGeneration
                                }
                            }
                val pageIds = allIds.drop(offset).take(LIBRARY_SEARCH_PAGE_SIZE)
                val page =
                    database
                        ?.let { hydrateContentMatchedSongs(it, pageIds) }
                        .orEmpty()
                        .withDownloadDates()
                if (loadedSearchRequest == request && searchRequest.value == request) {
                    _contentMatchedSongs.value += page
                    _contentSearchHasMore.value = offset + pageIds.size < allIds.size
                }
            }
    }

    fun onItemDeleted(item: YTItem) {
        if (item is PlaylistItem) {
            onPlaylistDeleted(item.id)
            return
        }
        if (item is SongItem) {
            preparedSearchIds = preparedSearchIds?.filterNot { it == item.id }
        }
        val key = libraryItemKey(item)
        _uiState.update { current ->
            current.copy(
                items = current.items.filterNot { libraryItemKey(it) == key },
                albums = current.albums.filterNot { libraryItemKey(it) == key },
            )
        }
    }

    fun onPlaylistDeleted(id: String) {
        playlistDeletionVersion++
        val normalizedId = id.removePrefix("VL")
        _uiState.update { current ->
            current.copy(
                items =
                    current.items.filterNot {
                        it is PlaylistItem && it.id.removePrefix("VL") == normalizedId
                    },
            )
        }
    }

    init {
        startInvalidationObservers()
        scope.launch {
            localActive.collectLatest { active ->
                if (active) observeLocal()
            }
        }
        scope.launch {
            var initialSession = true
            GlobalYouTube.innerTube.sessionFlow
                .map { it.delegatedSessionId }
                .distinctUntilChanged()
                .collect { pageId ->
                    refresh(force = !initialSession || pageId != null)
                    initialSession = false
                }
        }
    }

    // Track changes while inactive without running database queries until the Library screen opens.
    private fun startInvalidationObservers() {
        scope.launch {
            PodcastLibrary.libraryChanges.collect {
                markLocalDirty(setOf(LocalLibraryCollection.PODCASTS, LocalLibraryCollection.EPISODES))
            }
        }
        database?.let { db ->
            scope.launch {
                db.invalidationTracker
                    .createFlow(
                        *LocalLibraryCollection.entries
                            .flatMap { it.tables }
                            .distinct()
                            .toTypedArray(),
                        emitInitialState = false,
                    ).collect { tables ->
                        markLocalDirty(
                            LocalLibraryCollection.entries.filterTo(mutableSetOf()) { collection ->
                                collection.tables.any { it in tables }
                            },
                        )
                    }
            }
        }
        downloadedSongIds?.let { flow ->
            scope.launch {
                flow.distinctUntilChanged().drop(1).collect {
                    markLocalDirty(setOf(LocalLibraryCollection.PLAYLISTS, LocalLibraryCollection.ALBUMS, LocalLibraryCollection.SONGS))
                }
            }
        }
        downloadedSongDates?.let { flow ->
            scope.launch {
                flow.distinctUntilChanged().drop(1).collect {
                    markLocalDirty(setOf(LocalLibraryCollection.SONGS))
                }
            }
        }
        scope.launch {
            SongLikeState.likedSongsFlow.drop(1).collect {
                markLocalDirty(setOf(LocalLibraryCollection.SONGS))
            }
        }
        scope.launch {
            snapshotFlow { Settings.shared.historyPlaylistsEnabled }
                .drop(1)
                .collect { markLocalDirty(setOf(LocalLibraryCollection.PLAYLISTS)) }
        }
        scope.launch {
            snapshotFlow { Settings.shared.albumFilter }
                .drop(1)
                .collect { markLocalDirty(emptySet()) }
        }
    }

    private suspend fun observeLocal() =
        coroutineScope {
            launch {
                localReloads.receiveAsFlow().debounce(100.milliseconds).collect {
                    localReloadNeeded = false
                    loadLocal(pendingLocalCollections.getAndUpdate { emptySet() })
                }
            }
            launch {
                searchRequest
                    .debounce(LIBRARY_SEARCH_DEBOUNCE_MILLIS.milliseconds)
                    .distinctUntilChanged()
                    .collectLatest { request ->
                        val currentSongsGeneration = songsInvalidationGeneration
                        if (request.query.trim().length < 2) {
                            if (searchRequest.value == request) {
                                loadedSearchRequest = request
                                preparedSearchIds = emptyList()
                                preparedSearchSongsGeneration = currentSongsGeneration
                                _contentMatchedSongs.value = emptyList()
                                _contentSearchHasMore.value = false
                            }
                            return@collectLatest
                        }
                        val allIds =
                            database
                                ?.let { contentMatchedSongIds(it, request.query, descending = request.descending) }
                                .orEmpty()
                        val pageIds = allIds.take(LIBRARY_SEARCH_PAGE_SIZE)
                        val page =
                            database
                                ?.let { hydrateContentMatchedSongs(it, pageIds) }
                                .orEmpty()
                                .withDownloadDates()
                        if (searchRequest.value == request) {
                            loadedSearchRequest = request
                            if (songsInvalidationGeneration == currentSongsGeneration) {
                                preparedSearchIds = allIds
                                preparedSearchSongsGeneration = currentSongsGeneration
                            } else {
                                preparedSearchIds = null
                            }
                            _contentMatchedSongs.value = page
                            _contentSearchHasMore.value = allIds.size > pageIds.size
                        }
                    }
            }
            if (needsLocalReload()) localReloads.trySend(Unit)
        }

    // Without a YouTube account the library lives on the device. A refresh reloads it and fills in
    // the songs of saved public YouTube playlists, which needs no account.
    fun refresh(force: Boolean = true) {
        _uiState.update { it.copy(isLoading = false, isRefreshing = false, error = false) }
        requestLocalReload()
        val now = Clock.System.now().toEpochMilliseconds()
        if (!force && !shouldRefreshLibrary(now, Settings.shared.lastLibraryRefreshEpoch)) return
        if (repairJob?.isActive == true) return
        val db = database ?: return
        Settings.shared.lastLibraryRefreshEpoch = now
        repairJob =
            scope.launch {
                try {
                    val savedPlaylists =
                        loadLocalItems(db, setOf(LocalLibraryCollection.PLAYLISTS), groupDownloads = false)
                            .filterIsInstance<PlaylistItem>()
                    db.repairRemotePlaylistMembership(repository, savedPlaylists) { isActive }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    YtLogger.e("LibrarySync", "Playlist refresh failed type=${e::class.simpleName}")
                }
            }
    }

    fun refreshAfterHomeLoaded() {
        if (!hasRefreshedAfterHomeLoaded) {
            hasRefreshedAfterHomeLoaded = true
            refresh(force = false)
        }
    }

    private class LocalLoadResult(
        val localItems: Map<LocalLibraryCollection, List<YTItem>>,
        val items: List<YTItem>,
        val albums: List<AlbumItem>,
        val rawAlbums: List<AlbumItem>,
        val downloadedSongs: List<SongItem>,
        val downloadedAlbums: List<AlbumItem>,
        val downloadedCollectionSongIds: Map<String, List<String>>,
    )

    private suspend fun loadLocal(requested: Set<LocalLibraryCollection>) {
        val deletionVersion = playlistDeletionVersion
        val accountKey = currentLibraryAccountKey()
        val pageId = currentLibraryPageId()
        val albumFilter = Settings.shared.albumFilter

        fun isCurrentRead() =
            deletionVersion == playlistDeletionVersion && currentLibraryAccountKey() == accountKey && currentLibraryPageId() == pageId

        // Some collections depend on the account, so a partial reload must not keep another account's cache.
        val collections =
            if (hasLoadedLocal && accountKey == localItemsAccountKey && pageId == localItemsPageId) {
                requested
            } else {
                LocalLibraryCollection.entries.toSet()
            }
        val localReadSnapshot = LibraryBookmarkMutations.capture()
        val previousLocalItems = localItems
        val needAlbumReload =
            database != null &&
                (
                    !hasLoadedLocal ||
                        LocalLibraryCollection.ALBUMS in collections ||
                        LocalLibraryCollection.SONGS in collections ||
                        albumFilter != lastLoadedAlbumFilter ||
                        accountKey != localItemsAccountKey ||
                        pageId != localItemsPageId ||
                        localReadSnapshot != localItemsBookmarkSnapshot
                )
        val previousAlbumPageItems = cachedAlbumPageItems
        val result =
            try {
                withContext(Dispatchers.Default) {
                    val updatedLocalItems =
                        if (database != null && collections.isNotEmpty()) {
                            if (LocalLibraryCollection.PLAYLISTS in collections) database.refreshHistoryPlaylists()
                            val loaded = loadLocalItems(database, collections)
                            val grouped =
                                loaded.groupBy { item ->
                                    when (item) {
                                        is PlaylistItem -> LocalLibraryCollection.PLAYLISTS
                                        is SongItem -> LocalLibraryCollection.SONGS
                                        is EpisodeItem -> LocalLibraryCollection.EPISODES
                                        is ArtistItem -> LocalLibraryCollection.ARTISTS
                                        is AlbumItem -> LocalLibraryCollection.ALBUMS
                                        is PodcastItem -> LocalLibraryCollection.PODCASTS
                                        else -> error("Unexpected local library item")
                                    }
                                }
                            previousLocalItems + collections.associateWith { grouped[it].orEmpty() }
                        } else {
                            previousLocalItems
                        }
                    val loadedLocal =
                        LocalLibraryCollection.entries
                            .flatMap { updatedLocalItems[it].orEmpty() }
                            .let(LibraryDeletionTracker::filterDeleted)
                    val mergedItems = LibraryBookmarkMutations.filterRemoved(loadedLocal, localReadSnapshot)
                    val rawAlbums =
                        if (needAlbumReload) {
                            database?.let { loadAlbumPageItems(it, mergedItems, albumFilter) }.orEmpty()
                        } else {
                            previousAlbumPageItems
                        }
                    LocalLoadResult(
                        localItems = updatedLocalItems,
                        // Likes and playlist membership survive removal of an individual song save.
                        items = (LibraryDeletionTracker.filterDeleted(mergedItems) + localCollectionSongs).distinctBy(::libraryItemKey),
                        albums = LibraryDeletionTracker.filterDeleted(rawAlbums).filterIsInstance<AlbumItem>(),
                        rawAlbums = rawAlbums,
                        downloadedSongs = localDownloadedSongs,
                        downloadedAlbums = LibraryDeletionTracker.filterDeleted(localDownloadedAlbums).filterIsInstance<AlbumItem>(),
                        downloadedCollectionSongIds = localDownloadedAlbumSongIds + localDownloadedPlaylistSongIds,
                    )
                }
            } catch (e: CancellationException) {
                if (requested.isNotEmpty()) pendingLocalCollections.update { it + requested }
                localReloadNeeded = true
                throw e
            }
        if (!isCurrentRead()) {
            // The discarded read consumed these requests; queue them again so the cached collections do not stay stale.
            markLocalDirty(collections)
            return
        }
        localItems = result.localItems
        localItemsAccountKey = accountKey
        localItemsPageId = pageId
        localItemsDeletionVersion = deletionVersion
        localItemsBookmarkSnapshot = localReadSnapshot
        lastLoadedAlbumFilter = albumFilter
        cachedAlbumPageItems = result.rawAlbums
        hasLoadedLocal = true
        _uiState.update {
            it.copy(
                items = result.items,
                albums = result.albums,
                downloadedSongs = result.downloadedSongs,
                downloadedAlbums = result.downloadedAlbums,
                downloadedCollectionSongIds = result.downloadedCollectionSongIds,
                isLoading = false,
            )
        }
    }

    // The unfiltered Library keeps signed-out saved albums, so the Albums page selects its own list.
    private suspend fun loadAlbumPageItems(
        database: MusicDatabase,
        items: List<YTItem>,
        albumFilter: AlbumFilter,
    ): List<AlbumItem> {
        val dao = database.dao()
        return when (albumFilter) {
            AlbumFilter.LIKED -> {
                val likedIds = dao.bookmarkedAlbumIds().first().toSet()
                items.filterIsInstance<AlbumItem>().filter { it.id in likedIds }
            }

            AlbumFilter.LIBRARY -> {
                // Built from the reconciled songs because saved songs often have no stored album row.
                val songsByAlbum =
                    items
                        .filterIsInstance<SongItem>()
                        .filterNot { it.isPodcast }
                        .mapNotNull { song ->
                            song.album
                                ?.id
                                ?.takeIf(String::isNotBlank)
                                ?.let { it to song }
                        }.groupBy({ it.first }, { it.second })
                val stored = dao.albumsByCreateDateAsc().first().associateBy { it.album.id }
                val savedAlbums =
                    songsByAlbum.mapNotNull { (id, songs) -> stored[id]?.toLibraryAlbumItem() ?: songs.toSongAlbumItem(id) }
                val legacyAlbums =
                    stored.values
                        .filter { it.album.inLibrary != null && it.album.id !in songsByAlbum }
                        .map { it.toLibraryAlbumItem() }
                savedAlbums + legacyAlbums
            }
        }
    }

    internal suspend fun loadLocalItems(
        database: MusicDatabase,
        collections: Set<LocalLibraryCollection> = LocalLibraryCollection.entries.toSet(),
        groupDownloads: Boolean = true,
    ): List<YTItem> {
        val dao = database.dao()
        if (LocalLibraryCollection.PLAYLISTS in collections || LocalLibraryCollection.ALBUMS in collections) {
            downloadedKeys =
                (
                    downloadedSongIds?.first()?.let { dao.downloadedCollectionKeys(it.toList()) }
                        ?: dao.downloadedCollectionKeys()
                ).first().toSet()
        }
        val playlists =
            if (LocalLibraryCollection.PLAYLISTS in collections) {
                val autoPlaylistIds =
                    buildSet {
                        add(PlaylistEntity.LIKED_PLAYLIST_ID)
                        add(PlaylistEntity.DOWNLOADED_PLAYLIST_ID)
                        if (!Settings.shared.historyPlaylistsEnabled) {
                            add(PlaylistEntity.WEEKLY_MOST_PLAYLIST_ID)
                            add(PlaylistEntity.MONTHLY_MOST_PLAYLIST_ID)
                        }
                    }
                val storedPlaylists = dao.allPlaylists().first().filterNot { it.id in autoPlaylistIds }
                if (groupDownloads) localDownloadedPlaylistSongIds = downloadedPlaylistSongs(dao, storedPlaylists)
                val playlistEntities = storedPlaylists.filter { it.bookmarkedAt != null || it.isLocal }
                val playlistStats =
                    playlistEntities
                        .takeIf { it.isNotEmpty() }
                        ?.let { dao.playlistLibraryStats(it.map(PlaylistEntity::id)) }
                        .orEmpty()
                        .associateBy { it.playlistId }
                playlistEntities.map { entity ->
                    val stats = playlistStats[entity.id]
                    PlaylistItem(
                        id = entity.browseId ?: entity.id,
                        isDownloaded = "playlist:${entity.browseId ?: entity.id}" in downloadedKeys,
                        title = entity.name,
                        thumbnail = entity.customThumbnailUrl ?: entity.thumbnailUrl,
                        songCount =
                            if (entity.isLocal || entity.browseId == null) {
                                stats?.songCount?.toString()
                            } else {
                                (
                                    entity.remoteSongCount?.takeIf { it > 0 }
                                        ?: stats?.songCount?.takeIf { it > 0 }
                                        ?: entity.remoteSongCount
                                )?.toString()
                            },
                        playtime = stats?.playtime,
                        libraryAddedAt = (entity.bookmarkedAt ?: entity.createdAt).toEpochMilliseconds(),
                        libraryUpdatedAt = entity.lastUpdateTime.toEpochMilliseconds(),
                        playEndpointParams = entity.playEndpointParams,
                        radioEndpointParams = entity.radioEndpointParams,
                        isEditable = entity.isEditable,
                        description = entity.description,
                        isLocal = entity.isLocal || entity.browseId == null,
                        customThumbnail = entity.customThumbnailUrl,
                    )
                }
            } else {
                emptyList()
            }
        val songs =
            if (LocalLibraryCollection.SONGS in collections) {
                val downloadDates = downloadedSongDates?.first()

                fun Song.toLibrarySongItem(): SongItem {
                    val item = toSongItem()
                    return item.copy(
                        downloadedAt = if (downloadDates != null) downloadDates[id] else item.downloadedAt,
                        libraryAddedAt = song.inLibrary.toEpochMilliseconds(),
                        libraryUpdatedAt = song.inLibrary.toEpochMilliseconds(),
                    )
                }
                val downloads =
                    (downloadedSongIds?.first()?.let { dao.getSongsByIds(it.toList()) } ?: dao.storedDownloadSongs())
                        .filterNot { it.song.isEpisode }
                localDownloadedSongs =
                    downloads.map { it.toLibrarySongItem() }.withDownloadsPlayable(downloads.mapTo(mutableSetOf(), Song::id))
                val playlistSongs =
                    dao
                        .songsFromSavedPlaylists(
                            listOf(
                                PlaylistEntity.LIKED_PLAYLIST_ID,
                                PlaylistEntity.DOWNLOADED_PLAYLIST_ID,
                                PlaylistEntity.WEEKLY_MOST_PLAYLIST_ID,
                                PlaylistEntity.MONTHLY_MOST_PLAYLIST_ID,
                            ),
                        ).first()
                        .map { it.toLibrarySongItem() }
                val likes = SongLikeState.likedSongsFlow.value
                val storedLikes = dao.getSongsByIds(likes.map(SongItem::id)).associateBy { it.id }
                localCollectionSongs =
                    (playlistSongs + likes.map { storedLikes[it.id]?.toLibrarySongItem() ?: it })
                        .filterNot { it.isPodcast }
                        .distinctBy(SongItem::id)
                        .withDownloadDates()
                dao
                    .songsByCreateDateAsc()
                    .first()
                    .filterNot { it.song.isEpisode }
                    .map { it.toLibrarySongItem() }
            } else {
                emptyList()
            }
        val episodes =
            if (LocalLibraryCollection.EPISODES in collections) {
                dao.savedPodcastEpisodesByCreateDateAsc().first().asReversed().map { song ->
                    EpisodeItem(
                        id = song.song.id,
                        title = song.song.title,
                        thumbnail = song.song.thumbnailUrl,
                        author = song.orderedArtists.firstOrNull()?.let { ArtistTiny(it.id, it.name, it.thumbnailUrl) },
                        duration =
                            song.song.duration
                                .takeIf { it > 0 }
                                ?.toLong(),
                        podcastId = song.song.albumId,
                        saved = true,
                        libraryAddedAt = song.song.inLibrary.toEpochMilliseconds(),
                        libraryUpdatedAt = song.song.inLibrary.toEpochMilliseconds(),
                    )
                }
            } else {
                emptyList()
            }
        val artists =
            if (LocalLibraryCollection.ARTISTS in collections) {
                dao.artistsBookmarkedByCreateDateAsc().first().map {
                    ArtistItem(
                        id = it.artist.id,
                        title = it.artist.name,
                        channelId = it.artist.channelId,
                        thumbnail = it.artist.thumbnailUrl,
                        isSubscribed = true,
                        songCount = it.songCount,
                        playtime = it.timeListened,
                        libraryAddedAt = it.artist.bookmarkedAt.toEpochMilliseconds(),
                        libraryUpdatedAt = it.artist.lastUpdateTime.toEpochMilliseconds(),
                    )
                }
            } else {
                emptyList()
            }
        val albums =
            if (LocalLibraryCollection.ALBUMS in collections) {
                dao.albumsLikedByCreateDateAsc(includeSaved = true).first().map { it.toLibraryAlbumItem() }
            } else {
                emptyList()
            }
        if (LocalLibraryCollection.ALBUMS in collections || LocalLibraryCollection.SONGS in collections) loadDownloadedAlbums(dao)
        val podcasts =
            if (LocalLibraryCollection.PODCASTS in collections) {
                dao.subscribedPodcasts().first().map {
                    PodcastItem(
                        it.id,
                        it.title,
                        it.thumbnailUrl,
                        author = it.author,
                        channelId = it.channelId,
                        libraryAddedAt = it.bookmarkedAt.toEpochMilliseconds(),
                        libraryUpdatedAt = it.lastUpdateTime.toEpochMilliseconds(),
                    )
                }
            } else {
                emptyList()
            }
        return (playlists + songs + episodes + artists + albums + podcasts).distinctBy(::libraryItemKey)
    }

    private suspend fun downloadedPlaylistSongs(
        dao: DatabaseDao,
        playlists: List<PlaylistEntity>,
    ): Map<String, List<String>> =
        try {
            val keysByStoredId = mutableMapOf<String, String>()
            playlists.groupBy { (it.browseId ?: it.id).removePrefix("VL") }.forEach { (id, rows) ->
                if (rows.none { "playlist:${it.browseId ?: it.id}" in downloadedKeys }) return@forEach
                // Older local copies can share a browse ID. Resolve those as the playlist screen does.
                val stored = rows.singleOrNull() ?: dao.findPlaylistEntity(id) ?: return@forEach
                keysByStoredId[stored.id] = playlistLibraryKey(id)
            }
            dao
                .playlistMembersByIds(keysByStoredId.keys.toList())
                .groupBy({ keysByStoredId.getValue(it.playlistId) }, { it.songId })
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            YtLogger.w("Library", "Could not group downloaded playlist songs: ${error::class.simpleName}")
            emptyMap()
        }

    private suspend fun loadDownloadedAlbums(dao: DatabaseDao) {
        val completeIds = downloadedKeys.filter { it.startsWith("album:") }.mapTo(linkedSetOf()) { it.removePrefix("album:") }
        val completeSongIds = dao.getAlbumSongMapsByIds(completeIds.toList()).groupBy({ it.albumId }, { it.songId })
        val coveredSongIds = completeSongIds.values.flatten().toSet()
        // Two or more downloaded tracks of one album collapse into its card even when the album is incomplete.
        val partialSongs =
            localDownloadedSongs
                .filter { it.id !in coveredSongIds }
                .mapNotNull { song ->
                    song.album
                        ?.id
                        ?.takeIf { it.isNotBlank() && it !in completeIds }
                        ?.let { it to song }
                }.groupBy({ it.first }, { it.second })
                .filterValues { it.size > 1 }
        val stored = dao.getAlbumsByIds((completeIds + partialSongs.keys).toList()).associateBy { it.album.id }
        localDownloadedAlbums =
            completeIds.mapNotNull { stored[it]?.toLibraryAlbumItem() } +
            partialSongs.mapNotNull { (id, songs) -> stored[id]?.toLibraryAlbumItem() ?: songs.toSongAlbumItem(id) }
        localDownloadedAlbumSongIds =
            (completeSongIds + partialSongs.mapValues { (_, songs) -> songs.map(SongItem::id) }).mapKeys { albumLibraryKey(it.key) }
    }

    private fun List<SongItem>.toSongAlbumItem(id: String): AlbumItem? {
        val first = minBy { it.libraryAddedAt ?: Long.MAX_VALUE }
        val title =
            first.album?.name?.takeIf(String::isNotBlank)
                ?: firstNotNullOfOrNull { it.album?.name?.takeIf(String::isNotBlank) }
                ?: return null
        return AlbumItem(
            id = id,
            isDownloaded = "album:$id" in downloadedKeys,
            title = title,
            thumbnail = first.thumbnail,
            artists = first.artists,
            year = first.year?.toString(),
            isExplicit = any { it.isExplicit },
            libraryAddedAt = mapNotNull { it.libraryAddedAt }.minOrNull(),
            libraryUpdatedAt = mapNotNull { it.libraryUpdatedAt }.maxOrNull(),
        )
    }

    private fun Album.toLibraryAlbumItem() =
        AlbumItem(
            id = album.id,
            isDownloaded = "album:${album.id}" in downloadedKeys,
            title = album.title,
            thumbnail = album.thumbnailUrl,
            artists =
                artists.map { artist ->
                    ArtistTiny(artist.id.takeUnless { artist.isLocal }, artist.name, artist.thumbnailUrl)
                },
            year = album.year?.toString(),
            playlistId = album.playlistId,
            isExplicit = album.explicit,
            songCount = album.songCount.takeIf { count -> count > 0 },
            duration =
                album.duration
                    .takeIf { duration -> duration > 0 }
                    ?.toLong(),
            playtime = timeListened,
            libraryAddedAt = libraryAddedAt.toEpochMilliseconds(),
            libraryUpdatedAt = album.lastUpdateTime.toEpochMilliseconds(),
        )

    data class LibraryUiState(
        val items: List<YTItem> = emptyList(),
        val albums: List<AlbumItem> = emptyList(),
        val downloadedSongs: List<SongItem> = emptyList(),
        val downloadedAlbums: List<AlbumItem> = emptyList(),
        val downloadedCollectionSongIds: Map<String, List<String>> = emptyMap(),
        val isLoading: Boolean = false,
        val isRefreshing: Boolean = false,
        val error: Boolean = false,
    )
}

internal fun libraryAccountKey(
    dataSyncId: String,
    accountEmail: String,
    authUser: String,
): String = "${dataSyncId.ifBlank { accountEmail.ifBlank { "signed-out" } }}|$authUser"

internal fun currentLibraryAccountKey(): String =
    libraryAccountKey(
        Settings.shared.dataSyncId,
        Settings.shared.accountEmail,
        Settings.shared.innerTubeAuthUser,
    )

private fun currentLibraryPageId(): String? = GlobalYouTube.innerTube.sessionSnapshot().delegatedSessionId

private fun libraryItemKey(item: YTItem): String = item.librarySearchKey()

private fun LocalDateTime?.toEpochMilliseconds(): Long? = this?.toInstant(TimeZone.UTC)?.toEpochMilliseconds()

internal suspend fun contentMatchedSongIds(
    database: MusicDatabase,
    query: String,
    descending: Boolean = false,
): List<String> =
    withContext(Dispatchers.Default) {
        val term = query.trim()
        if (term.length < 2) return@withContext emptyList()
        val normalized = term.normalizeForSearch()
        if (normalized.isEmpty()) return@withContext emptyList()
        val comparator =
            compareBy<SongSearchRow> { (it.customTitle ?: it.title).lowercase() }
                .let { if (descending) it.reversed() else it }
                .thenBy { it.id }
        database
            .dao()
            .librarySongSearchRows()
            .filter { it.matchesNormalizedQuery(normalized) }
            .sortedWith(comparator)
            .map { it.id }
    }

internal suspend fun hydrateContentMatchedSongs(
    database: MusicDatabase,
    songIds: List<String>,
): List<SongItem> =
    if (songIds.isEmpty()) {
        emptyList()
    } else {
        withContext(Dispatchers.Default) {
            val byId = database.dao().getSongsByIds(songIds).associateBy { it.id }
            songIds.mapNotNull { byId[it]?.toSongItem() }
        }
    }

internal suspend fun contentMatchedSongs(
    database: MusicDatabase,
    query: String,
    offset: Int = 0,
    descending: Boolean = false,
): List<SongItem> =
    hydrateContentMatchedSongs(
        database,
        contentMatchedSongIds(database, query, descending).drop(offset).take(LIBRARY_SEARCH_PAGE_SIZE),
    )
