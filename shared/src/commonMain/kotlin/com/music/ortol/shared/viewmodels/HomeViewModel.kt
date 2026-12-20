package com.music.ortol.shared.viewmodels

import androidx.compose.runtime.snapshotFlow
import com.metrolist.innertubex.InnerTube
import com.music.ortol.shared.auth.AuthManager
import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.db.entities.Song
import com.music.ortol.shared.db.entities.toSongItem
import com.music.ortol.shared.db.entities.withoutHistoryArtistPlaceholder
import com.music.ortol.shared.deviceconnect.DeviceCrypto
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.library_top_songs
import com.music.ortol.shared.generated.resources.recently_added
import com.music.ortol.shared.model.AlbumItem
import com.music.ortol.shared.model.ArtistItem
import com.music.ortol.shared.model.ArtistTiny
import com.music.ortol.shared.model.BrowseItem
import com.music.ortol.shared.model.Chip
import com.music.ortol.shared.model.EpisodeItem
import com.music.ortol.shared.model.HomeSection
import com.music.ortol.shared.model.PlaylistItem
import com.music.ortol.shared.model.PodcastItem
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.model.UserPlaylist
import com.music.ortol.shared.model.YTItem
import com.music.ortol.shared.model.YouTubeRequestError
import com.music.ortol.shared.model.artworkExplicitness
import com.music.ortol.shared.model.canonicalHomeItemId
import com.music.ortol.shared.model.filterPodcastChips
import com.music.ortol.shared.model.isNonMusicalVideo
import com.music.ortol.shared.model.isPodcast
import com.music.ortol.shared.model.isPodcastChip
import com.music.ortol.shared.model.isQuickPicksSection
import com.music.ortol.shared.model.toSongItem
import com.music.ortol.shared.settings.BlockedContent
import com.music.ortol.shared.settings.HiddenHomeItems
import com.music.ortol.shared.settings.HomeContentFilter
import com.music.ortol.shared.settings.Settings
import com.music.ortol.shared.ui.screens.HomeShelfCache
import com.music.ortol.shared.utils.Logger
import com.music.ortol.shared.utils.getCurrentTimeMillis
import com.music.ortol.shared.utils.withArtworkCacheRevision
import kotlin.io.encoding.Base64
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.getString

private const val HOME_CHIP_FRESHNESS_MS = 120_000L
private const val HOME_CHIP_CACHE_SIZE = 6
private const val HOME_LOG_TAG = "HomeViewModel"

private const val HOME_SNAPSHOT_SECTIONS = 8
private const val HOME_SNAPSHOT_ITEMS = 24

private const val LOCAL_SHELF_SIZE = 20
private const val KEEP_LISTENING_WINDOW_MS = 14L * 24 * 60 * 60 * 1000

internal data class HomeUserPlaylistSnapshot(
    val revision: Long,
    val playlists: List<UserPlaylist>,
)

internal fun HomeViewModel.HomeUiState.startupSnapshot(): HomeViewModel.HomeUiState {
    fun List<HomeSection>.bounded() = take(HOME_SNAPSHOT_SECTIONS).map { it.copy(items = it.items.take(HOME_SNAPSHOT_ITEMS)) }
    return copy(
        data = data?.bounded(),
        discoverySections = discoverySections.bounded(),
        sections = sections.ifEmpty { uncategorizedHomeSections(data.orEmpty()) }.bounded(),
        // A continuation from the full feed would skip shelves omitted from this startup snapshot.
        continuation = null,
        requestedHomeContinuations = emptySet(),
        trending = trending.take(HOME_SNAPSHOT_ITEMS),
        albumCharts = albumCharts.take(HOME_SNAPSHOT_ITEMS),
        quickPicks = quickPicks.take(HOME_SNAPSHOT_ITEMS),
        speedDialItems =
            speedDialItems.filter { it.id in speedDialPinnedIds } +
                speedDialItems.filterNot { it.id in speedDialPinnedIds }.take(HOME_SNAPSHOT_ITEMS),
        newReleases = newReleases.take(HOME_SNAPSHOT_ITEMS),
        keepListening = keepListening.take(HOME_SNAPSHOT_ITEMS),
        forgottenFavorites = forgottenFavorites.take(HOME_SNAPSHOT_ITEMS),
        communityPlaylist = communityPlaylist.take(HOME_SNAPSHOT_ITEMS),
        moodsAndGenres = moodsAndGenres.take(HOME_SNAPSHOT_ITEMS),
        recentlyPlayed = recentlyPlayed.take(HOME_SNAPSHOT_ITEMS),
        recapPlaylists = recapPlaylists.take(HOME_SNAPSHOT_ITEMS),
        podcasts = podcasts.take(HOME_SNAPSHOT_ITEMS),
        similarRecommendations =
            similarRecommendations.take(HOME_SNAPSHOT_SECTIONS).map {
                it.copy(items = it.items.take(HOME_SNAPSHOT_ITEMS))
            },
    )
}

internal val homeCacheJson =
    Json {
        ignoreUnknownKeys = true
        classDiscriminator = "_type"
    }

internal fun HomeViewModel.HomeUiState.asOfflineSnapshot(): HomeViewModel.HomeUiState =
    copy(
        isLoading = false,
        isRefreshing = false,
        isRevalidating = false,
        isContentLoading = false,
        isLoadingMore = false,
        isAllContentPending = false,
        error = null,
    )

internal fun HomeViewModel.HomeUiState.loadingChip(chip: Chip): HomeViewModel.HomeUiState =
    pendingHomeChipContent(this, chip).copy(isLoading = true)

internal fun HomeViewModel.HomeUiState.primaryHomeContentLoaded(
    sections: List<HomeSection>,
    chips: List<Chip>,
    userPlaylists: List<UserPlaylist>,
): HomeViewModel.HomeUiState =
    copy(
        data = sections,
        userPlaylists = userPlaylists,
        discoverySections = emptyList(),
        isLoading = false,
        isRefreshing = false,
        isRevalidating = false,
        isContentLoading = false,
        isLoadingMore = false,
        error = null,
        isAllContentPending = selectedChip == null,
        chips = chips,
        continuation = null,
        requestedHomeContinuations = emptySet(),
    )

internal fun List<ArtistTiny>.withFallbackMetadata(fallback: List<ArtistTiny>): List<ArtistTiny> {
    val fallbackArtists = fallback.associateBy { it.name }
    return ifEmpty { fallback }.map { artist ->
        val fallbackArtist = fallbackArtists[artist.name]
        artist.copy(
            id = artist.id.withoutHistoryArtistPlaceholder() ?: fallbackArtist?.id.withoutHistoryArtistPlaceholder(),
            thumbnail = artist.thumbnail ?: fallbackArtist?.thumbnail,
        )
    }
}

internal fun SongItem.withFallbackMetadata(fallback: SongItem?): SongItem {
    val mergedArtists = artists.withFallbackMetadata(fallback?.artists.orEmpty())
    if (fallback == null) return if (mergedArtists == artists) this else copy(artists = mergedArtists)
    val mergedAlbum =
        album?.let { current ->
            fallback.album?.let { stored ->
                val sameAlbum = current.name.isBlank() || current.name == stored.name
                current.copy(
                    id = current.id?.takeIf { it.isNotBlank() } ?: stored.id.takeIf { sameAlbum },
                    name = current.name.ifBlank { stored.name },
                )
            } ?: current
        } ?: fallback.album
    return copy(
        thumbnail = thumbnail?.takeIf { it.isNotBlank() } ?: fallback.thumbnail,
        artists = mergedArtists,
        album = mergedAlbum,
        duration = duration?.takeIf { it > 0 } ?: fallback.duration,
        isExplicit = isExplicit || fallback.isExplicit,
        endpointParams = endpointParams ?: fallback.endpointParams,
        libraryAddToken = libraryAddToken ?: fallback.libraryAddToken,
        libraryRemoveToken = libraryRemoveToken ?: fallback.libraryRemoveToken,
        musicVideoType = musicVideoType ?: fallback.musicVideoType,
        isUploaded = isUploaded || fallback.isUploaded,
        isLocal = isLocal || fallback.isLocal,
        uploadEntityId = uploadEntityId ?: fallback.uploadEntityId,
        playlistSetVideoId = playlistSetVideoId ?: fallback.playlistSetVideoId,
        podcastId = podcastId ?: fallback.podcastId,
        year = year ?: fallback.year,
        customTitle = customTitle ?: fallback.customTitle,
        customArtist = customArtist ?: fallback.customArtist,
        canonicalTitle = canonicalTitle ?: fallback.canonicalTitle,
        canonicalArtists = canonicalArtists ?: fallback.canonicalArtists,
        explicitness = if (isExplicit || fallback.isExplicit) true else artworkExplicitness ?: fallback.artworkExplicitness,
    )
}

internal suspend fun <T> homeRequestResult(request: suspend () -> T): Result<T> = homeRequestResult("browse", request)

internal suspend fun <T> homeRequestResult(
    requestName: String,
    request: suspend () -> T,
): Result<T> {
    val startedAt = TimeSource.Monotonic.markNow()
    return withContext(Dispatchers.Default) {
        try {
            Result.success(request())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        } finally {
            Logger.d(HOME_LOG_TAG, "$requestName completed elapsedMs=${startedAt.elapsedNow().inWholeMilliseconds}")
        }
    }
}

class HomeViewModel(
    private val database: MusicDatabase,
    private val scope: CoroutineScope,
    var likedSongsName: String,
) {
    val shelfCache = HomeShelfCache()

    // Ortol: Home is built only from the local database (no YouTube home feed, chips or speed dial).
    private val _uiState = MutableStateFlow(HomeUiState(isLoading = true))
    val uiState: StateFlow<HomeUiState> =
        combine(
            _uiState,
            snapshotFlow { Settings.shared.hiddenHomeItemsJson }.map { HomeContentFilter(HiddenHomeItems.all()) },
        ) { state, homeFilter ->
            state.withoutHiddenHomeItems(homeFilter)
        }.stateIn(scope, SharingStarted.Eagerly, _uiState.value)

    private var artworkCacheRevision = 0L

    init {
        AuthManager().restorePersistedSession()
        scope.launch {
            val recentlyAddedTitle = getString(Res.string.recently_added)
            val mostPlayedTitle = getString(Res.string.library_top_songs)
            val now = getCurrentTimeMillis()
            val dao = database.dao()
            combine(
                dao.mostPlayedSongs(fromTimeStamp = now - KEEP_LISTENING_WINDOW_MS, limit = LOCAL_SHELF_SIZE, toTimeStamp = Long.MAX_VALUE),
                dao.quickPicks(now),
                dao.recentlyAddedSongs(LOCAL_SHELF_SIZE),
                dao.mostPlayedSongs(fromTimeStamp = 0L, limit = LOCAL_SHELF_SIZE, toTimeStamp = Long.MAX_VALUE),
                dao.forgottenFavorites(now),
            ) { keepListening, quickPicks, recentlyAdded, mostPlayed, forgotten ->
                fun List<Song>.items() = map { it.toSongItem() }.filterNot { it.isPodcast }
                HomeUiState(
                    keepListening = keepListening.items(),
                    quickPicks = quickPicks.items().take(LOCAL_SHELF_SIZE),
                    forgottenFavorites = forgotten.items().take(LOCAL_SHELF_SIZE),
                    sections =
                        listOf(
                            HomeSection(title = recentlyAddedTitle, items = recentlyAdded.items(), numItemsPerColumn = 4),
                            HomeSection(title = mostPlayedTitle, items = mostPlayed.items(), numItemsPerColumn = 4),
                        ).filter { it.items.isNotEmpty() },
                )
            }.collect { local ->
                _uiState.value = local.withoutBlockedContent()
            }
        }
    }

    fun loadMoreSections() = Unit

    // The local feed is live (Room flows), so there is nothing to refetch.
    fun refresh(onComplete: () -> Unit) = onComplete()

    fun invalidateCacheForLocaleChange() = Unit

    @Suppress("UNUSED_PARAMETER")
    fun toggleChip(chip: Chip?) = Unit

    @Suppress("UNUSED_PARAMETER")
    fun pinSpeedDialItem(item: YTItem) = Unit

    @Suppress("UNUSED_PARAMETER")
    fun unpinSpeedDialItem(id: String) = Unit

    @Suppress("UNUSED_PARAMETER")
    fun moveSpeedDialItemEarlier(id: String) = Unit

    @Suppress("UNUSED_PARAMETER")
    fun moveSpeedDialItemLater(id: String) = Unit

    @Suppress("UNUSED_PARAMETER")
    fun setSpeedDialSurprisePinned(pinned: Boolean) = Unit

    fun updateSongMetadata(song: SongItem) {
        val updated = song.copy(thumbnail = song.thumbnail.withArtworkCacheRevision(++artworkCacheRevision))
        _uiState.update { it.withUpdatedSongMetadata(updated) }
    }

    @Serializable
    data class HomeUiState(
        @Transient val isRestoringCache: Boolean = false,
        val data: List<HomeSection>? = null,
        val discoverySections: List<HomeSection> = emptyList(),
        val contentLocaleSignature: String? = null,
        val sessionKey: String? = null,
        val isLoading: Boolean = false,
        val isRefreshing: Boolean = false,
        val isRevalidating: Boolean = false,
        val isContentLoading: Boolean = false,
        val isAllContentPending: Boolean = false,
        val isLoadingMore: Boolean = false,
        val loadMoreError: Boolean = false,
        @Transient val error: YouTubeRequestError? = null,
        val selectedFilter: String? = null,
        val selectedChip: Chip? = null,
        val chips: List<Chip> = emptyList(),
        val continuation: String? = null,
        @Transient val chipFeeds: List<HomeChipFeed> = emptyList(),
        @Transient val usedHomeChips: List<Chip> = emptyList(),
        @Transient val chipFeedGeneration: Long = 0,
        val trending: List<SongItem> = emptyList(),
        val albumCharts: List<AlbumItem> = emptyList(),
        val quickPicks: List<SongItem> = emptyList(),
        val speedDialItems: List<YTItem> = emptyList(),
        val speedDialPinnedIds: List<String> = emptyList(),
        val speedDialSurprisePinned: Boolean = false,
        val newReleases: List<AlbumItem> = emptyList(),
        val keepListening: List<SongItem> = emptyList(),
        val forgottenFavorites: List<SongItem> = emptyList(),
        val communityPlaylist: List<PlaylistItem> = emptyList(),
        val moodsAndGenres: List<Genre> = emptyList(),
        val recentlyPlayed: List<SongItem> = emptyList(),
        val recapPlaylists: List<PlaylistItem> = emptyList(),
        val podcasts: List<PodcastItem> = emptyList(),
        val similarRecommendations: List<SimilarRecommendation> = emptyList(),
        val userPlaylists: List<UserPlaylist> = emptyList(),
        val sections: List<HomeSection> = emptyList(),
        @Transient val requestedHomeContinuations: Set<String> = emptySet(),
    ) {
        fun loadedHomeSongs(): List<SongItem> =
            buildList {
                addAll(quickPicks)
                addAll(trending)
                addAll(keepListening)
                addAll(forgottenFavorites)
                addAll(sections.flatMap(HomeSection::items))
                addAll(data.orEmpty().flatMap(HomeSection::items))
                addAll(speedDialItems)
                addAll(chipFeeds.flatMap { feed -> feed.sections.flatMap(HomeSection::items) })
            }.mapNotNull { item ->
                when (item) {
                    is SongItem -> item
                    is EpisodeItem -> item.toSongItem()
                    else -> null
                }
            }.filterNot { it.isNonMusicalVideo || it.isPodcast }
                .distinctBy(SongItem::id)

        val showLoadingPlaceholder: Boolean
            get() =
                (isRestoringCache || isLoading || isRefreshing || isContentLoading || isAllContentPending) &&
                    !hasHomeFeedContent()

        fun hasNoHomeContent(): Boolean = !hasHomeFeedContent()

        fun hasHomeFeedContent(): Boolean =
            trending.isNotEmpty() || albumCharts.isNotEmpty() ||
                data.orEmpty().any { it.items.isNotEmpty() } || discoverySections.any { it.items.isNotEmpty() } ||
                quickPicks.isNotEmpty() || speedDialItems.isNotEmpty() || newReleases.isNotEmpty() ||
                keepListening.isNotEmpty() || forgottenFavorites.isNotEmpty() || communityPlaylist.isNotEmpty() ||
                moodsAndGenres.isNotEmpty() || recapPlaylists.isNotEmpty() || podcasts.isNotEmpty() ||
                similarRecommendations.any { it.items.isNotEmpty() } || sections.any { it.items.isNotEmpty() } ||
                chipFeeds.any { feed -> feed.sections.any { it.items.isNotEmpty() } }
    }

    @Serializable
    data class Genre(
        val name: String,
        val id: String,
        val thumbnail: String? = null,
        val params: String? = null,
    )

    @Serializable
    data class SimilarRecommendation(
        val artist: ArtistItem,
        val items: List<YTItem>,
        val browseId: String? = null,
        val params: String? = null,
        val label: String? = null,
    )
}

internal fun cachedHomeStateForSession(
    state: HomeViewModel.HomeUiState,
    contentLocaleSignature: String,
    sessionKey: String,
): HomeViewModel.HomeUiState? = state.takeIf { it.contentLocaleSignature == contentLocaleSignature && it.sessionKey == sessionKey }

internal fun homeContentForCurrentSelection(
    currentState: HomeViewModel.HomeUiState,
    cachedAllContent: HomeViewModel.HomeUiState?,
    cachedSelectedChipContent: HomeViewModel.HomeUiState?,
): HomeViewModel.HomeUiState =
    when {
        currentState.isLoading || currentState.isRefreshing || currentState.isRevalidating ||
            currentState.isContentLoading || currentState.isAllContentPending -> currentState

        currentState.selectedChip == null -> cachedAllContent

        else -> cachedSelectedChipContent?.takeIf { it.selectedChip == currentState.selectedChip }
    } ?: currentState

internal fun pendingHomeChipContent(
    currentState: HomeViewModel.HomeUiState,
    chip: Chip,
): HomeViewModel.HomeUiState =
    HomeViewModel.HomeUiState(
        selectedChip = chip,
        chips = homeChipsForSelection(currentState.chips, chip),
        contentLocaleSignature = currentState.contentLocaleSignature,
        userPlaylists = currentState.userPlaylists,
        isContentLoading = true,
    )

internal fun homeContentForAllSelection(
    currentState: HomeViewModel.HomeUiState,
    cachedAllContent: HomeViewModel.HomeUiState?,
): HomeViewModel.HomeUiState =
    cachedAllContent?.copy(selectedChip = null, isAllContentPending = false)
        ?: currentState.copy(
            data = null,
            discoverySections = emptyList(),
            trending = emptyList(),
            albumCharts = emptyList(),
            quickPicks = emptyList(),
            newReleases = emptyList(),
            keepListening = emptyList(),
            forgottenFavorites = emptyList(),
            communityPlaylist = emptyList(),
            moodsAndGenres = emptyList(),
            recentlyPlayed = emptyList(),
            recapPlaylists = emptyList(),
            podcasts = emptyList(),
            similarRecommendations = emptyList(),
            continuation = null,
            requestedHomeContinuations = emptySet(),
            sections = emptyList(),
            chipFeeds = emptyList(),
            selectedChip = null,
            isContentLoading = true,
            isLoadingMore = false,
            isAllContentPending = true,
        )

internal fun isCacheableAllContent(
    state: HomeViewModel.HomeUiState,
    reloadRequired: Boolean = false,
): Boolean =
    !reloadRequired &&
        !state.isAllContentPending &&
        !isFilteredHome(state.selectedChip?.params, state.selectedChip?.browseId ?: "FEmusic_home")

internal fun shouldReloadIncompleteAllContent(
    reloadRequired: Boolean,
    state: HomeViewModel.HomeUiState,
): Boolean = state.isAllContentPending || reloadRequired

internal fun shouldKeepIncompleteAllContentPendingAfterFailure(
    primaryContentPublished: Boolean,
    cachedAllContent: HomeViewModel.HomeUiState?,
    hadIncompleteAllContent: Boolean,
): Boolean = !primaryContentPublished && (cachedAllContent == null || hadIncompleteAllContent || cachedAllContent.isAllContentPending)

internal fun HomeViewModel.HomeUiState.withLatestLibraryAndSpeedDialState(
    latestState: HomeViewModel.HomeUiState,
): HomeViewModel.HomeUiState =
    copy(
        userPlaylists = latestState.userPlaylists,
        speedDialItems = latestState.speedDialItems,
        speedDialPinnedIds = latestState.speedDialPinnedIds,
        speedDialSurprisePinned = latestState.speedDialSurprisePinned,
    )

internal fun HomeViewModel.HomeUiState.withLatestSongMetadataFrom(latestState: HomeViewModel.HomeUiState): HomeViewModel.HomeUiState =
    latestState.loadedHomeSongs().fold(this) { snapshot, song ->
        snapshot.withUpdatedSongMetadata(song)
    }

internal fun isCurrentHomeLibraryRevision(
    snapshotRevision: Long,
    publishedRevision: Long,
): Boolean = snapshotRevision == publishedRevision

internal fun shouldLoadMoreHomeContent(state: HomeViewModel.HomeUiState): Boolean =
    !state.isLoading &&
        !state.isRefreshing &&
        !state.isRestoringCache &&
        !state.isAllContentPending &&
        !state.isRevalidating &&
        !state.isContentLoading

internal fun cacheableAllContentSnapshot(
    state: HomeViewModel.HomeUiState,
    reloadRequired: Boolean = false,
): HomeViewModel.HomeUiState? =
    if (!isCacheableAllContent(state, reloadRequired)) {
        null
    } else {
        state.copy(
            isLoading = false,
            isRefreshing = false,
            isRevalidating = false,
            isContentLoading = false,
            isLoadingMore = false,
            error = null,
            selectedChip = null,
        )
    }

internal fun homeCacheAfterAssemblyFailure(
    cachedAllContent: HomeViewModel.HomeUiState?,
    failedState: HomeViewModel.HomeUiState,
    primaryContentPublished: Boolean,
): HomeViewModel.HomeUiState? =
    if (primaryContentPublished) cacheableAllContentSnapshot(failedState) ?: cachedAllContent else cachedAllContent

internal fun homeCacheAfterOfflineCancellation(
    cachedAllContent: HomeViewModel.HomeUiState?,
    primaryContent: HomeViewModel.HomeUiState,
    publishedGeneration: Long,
    cancelledGeneration: Long,
): HomeViewModel.HomeUiState? =
    if (publishedGeneration == cancelledGeneration) {
        cacheableAllContentSnapshot(primaryContent.copy(isAllContentPending = false)) ?: cachedAllContent
    } else {
        cachedAllContent
    }

internal fun homeSelectedChipCacheAfterAssemblyFailure(
    cachedSelectedChipContent: HomeViewModel.HomeUiState?,
    primaryContentSnapshot: HomeViewModel.HomeUiState?,
    failedState: HomeViewModel.HomeUiState,
    primaryContentPublished: Boolean,
): HomeViewModel.HomeUiState? =
    if (primaryContentPublished) {
        (primaryContentSnapshot ?: failedState).copy(
            userPlaylists = failedState.userPlaylists,
            isLoading = false,
            isRefreshing = false,
            isRevalidating = false,
            isContentLoading = false,
            isLoadingMore = false,
        )
    } else {
        cachedSelectedChipContent
    }

internal fun homeChipSnapshotWithRecoveredContinuation(
    selectedChipSnapshot: HomeViewModel.HomeUiState,
    primaryFailureSnapshot: HomeViewModel.HomeUiState?,
): HomeViewModel.HomeUiState =
    if (primaryFailureSnapshot ==
        null
    ) {
        selectedChipSnapshot
    } else {
        selectedChipSnapshot.copy(continuation = primaryFailureSnapshot.continuation)
    }

internal fun homeSelectedChipCacheAfterOfflineCancellation(
    cachedSelectedChipContent: HomeViewModel.HomeUiState?,
    interruptedState: HomeViewModel.HomeUiState,
): HomeViewModel.HomeUiState? {
    val selectedChip = interruptedState.selectedChip ?: return null
    val publishedContent =
        cachedSelectedChipContent?.takeIf { it.selectedChip == selectedChip }
            ?: interruptedState.takeIf { it.hasHomeFeedContent() }
    return publishedContent?.asOfflineSnapshot()
}

internal fun homeContinuationAfterAssemblyFailure(
    currentContinuation: String?,
    primaryContinuation: String?,
    primaryContentPublished: Boolean,
): String? = if (primaryContentPublished) primaryContinuation else currentContinuation

internal fun homeContentAfterBlockedContentChange(
    currentState: HomeViewModel.HomeUiState,
    cachedAllContent: HomeViewModel.HomeUiState?,
    cachedSelectedChipContent: HomeViewModel.HomeUiState?,
    pendingAllContent: HomeViewModel.HomeUiState? = null,
    pendingChipContent: HomeViewModel.HomeUiState? = null,
): HomeViewModel.HomeUiState =
    (
        when {
            currentState.selectedChip != null && pendingChipContent?.selectedChip == currentState.selectedChip -> {
                pendingChipContent.withCurrentHomeLoadState(currentState).copy(continuation = null)
            }

            currentState.selectedChip == null && pendingAllContent != null -> {
                pendingAllContent.withCurrentHomeLoadState(currentState)
            }

            currentState.selectedChip == null && currentState.isAllContentPending -> {
                pendingAllContent ?: currentState
            }

            currentState.selectedChip == null &&
                (currentState.isLoading || currentState.isRefreshing || currentState.isContentLoading || currentState.isRevalidating) -> {
                (cachedAllContent ?: currentState).withCurrentHomeLoadState(currentState)
            }

            else -> {
                homeContentForCurrentSelection(currentState, cachedAllContent, cachedSelectedChipContent)
                    .withCurrentHomeLoadState(currentState)
            }
        }
    ).withoutBlockedContent()

internal fun HomeViewModel.HomeUiState.withCurrentHomeLoadState(currentState: HomeViewModel.HomeUiState): HomeViewModel.HomeUiState =
    copy(
        isLoading = currentState.isLoading,
        isRefreshing = currentState.isRefreshing,
        isRevalidating = currentState.isRevalidating,
        isContentLoading = currentState.isContentLoading,
        isLoadingMore = currentState.isLoadingMore,
        isAllContentPending = currentState.isAllContentPending,
    )

internal fun HomeViewModel.HomeUiState.withoutBlockedContent(): HomeViewModel.HomeUiState {
    val snapshot = BlockedContent.feedSnapshot()
    return copy(
        data = data?.let { BlockedContent.filterSections(it, snapshot) },
        discoverySections = BlockedContent.filterSections(discoverySections, snapshot),
        chips = chips.filterPodcastChips(Settings.shared.hidePodcasts),
        trending = BlockedContent.filterSongs(trending, snapshot),
        albumCharts = BlockedContent.filterItems(albumCharts, snapshot).filterIsInstance<AlbumItem>(),
        quickPicks = BlockedContent.filterSongs(quickPicks, snapshot),
        speedDialItems = BlockedContent.filterItems(speedDialItems, snapshot),
        newReleases = BlockedContent.filterItems(newReleases, snapshot).filterIsInstance<AlbumItem>(),
        keepListening = BlockedContent.filterSongs(keepListening, snapshot),
        forgottenFavorites = BlockedContent.filterSongs(forgottenFavorites, snapshot),
        communityPlaylist = BlockedContent.filterItems(communityPlaylist, snapshot).filterIsInstance<PlaylistItem>(),
        recapPlaylists = BlockedContent.filterItems(recapPlaylists, snapshot).filterIsInstance<PlaylistItem>(),
        podcasts = BlockedContent.filterItems(podcasts, snapshot).filterIsInstance<PodcastItem>(),
        similarRecommendations =
            similarRecommendations.mapNotNull { recommendation ->
                val items = BlockedContent.filterItems(recommendation.items, snapshot)
                if (BlockedContent.isBlocked(recommendation.artist, snapshot) || items.isEmpty()) {
                    null
                } else {
                    recommendation.copy(items = items)
                }
            },
        sections = BlockedContent.filterSections(sections.withLibraryMusicAlbumsOnly(), snapshot),
        chipFeeds =
            chipFeeds.map { feed ->
                if (Settings.shared.hidePodcasts && feed.chip.isPodcastChip) {
                    feed.copy(sections = emptyList(), continuation = null)
                } else {
                    feed.copy(sections = BlockedContent.filterSections(feed.sections.withLibraryMusicAlbumsOnly(), snapshot))
                }
            },
    )
}

internal fun SongItem.withUpdatedMetadata(updated: SongItem): SongItem =
    if (id != updated.id) {
        this
    } else {
        copy(
            title = updated.title.ifBlank { title },
            thumbnail = updated.thumbnail ?: thumbnail,
            artists = updated.artists.ifEmpty { artists },
            album = updated.album ?: album,
            duration = updated.duration?.takeIf { it > 0 } ?: duration,
            isExplicit = updated.isExplicit,
            endpointParams = updated.endpointParams ?: endpointParams,
            libraryAddToken = updated.libraryAddToken ?: libraryAddToken,
            libraryRemoveToken = updated.libraryRemoveToken ?: libraryRemoveToken,
            musicVideoType = updated.musicVideoType ?: musicVideoType,
            year = updated.year ?: year,
            trackNumber = updated.trackNumber ?: trackNumber,
            totalTrackCount = updated.totalTrackCount ?: totalTrackCount,
            genre = updated.genre ?: genre,
            customTitle = updated.customTitle,
            customArtist = updated.customArtist,
            canonicalTitle = updated.canonicalTitle,
            canonicalArtists = updated.canonicalArtists,
            explicitness = updated.artworkExplicitness,
        )
    }

private fun List<YTItem>.withUpdatedSongItems(updated: SongItem): List<YTItem> =
    map { item -> if (item is SongItem) item.withUpdatedMetadata(updated) else item }

private fun List<HomeSection>.withUpdatedSongSections(updated: SongItem): List<HomeSection> =
    map { section -> section.copy(items = section.items.withUpdatedSongItems(updated)) }

internal fun HomeViewModel.HomeUiState.withUpdatedSongMetadata(updated: SongItem): HomeViewModel.HomeUiState =
    copy(
        data = data?.withUpdatedSongSections(updated),
        discoverySections = discoverySections.withUpdatedSongSections(updated),
        trending = trending.map { it.withUpdatedMetadata(updated) },
        quickPicks = quickPicks.map { it.withUpdatedMetadata(updated) },
        speedDialItems = speedDialItems.withUpdatedSongItems(updated),
        keepListening = keepListening.map { it.withUpdatedMetadata(updated) },
        forgottenFavorites = forgottenFavorites.map { it.withUpdatedMetadata(updated) },
        recentlyPlayed = recentlyPlayed.map { it.withUpdatedMetadata(updated) },
        similarRecommendations =
            similarRecommendations.map { recommendation ->
                recommendation.copy(items = recommendation.items.withUpdatedSongItems(updated))
            },
        sections = sections.withUpdatedSongSections(updated),
        chipFeeds = chipFeeds.map { it.copy(sections = it.sections.withUpdatedSongSections(updated)) },
    )

internal data class HomeSessionIdentity(
    val cookie: String?,
    val visitorData: String?,
    val dataSyncId: String?,
    val delegatedSessionId: String?,
    val authUser: String,
    val useLoginForBrowse: Boolean,
    val regionOverrideActive: Boolean,
)

internal fun InnerTube.SessionSnapshot.homeSessionIdentity(): HomeSessionIdentity =
    HomeSessionIdentity(
        cookie = cookie,
        visitorData = visitorData.takeUnless { regionOverrideActive },
        dataSyncId = dataSyncId,
        delegatedSessionId = delegatedSessionId,
        authUser = authUser,
        useLoginForBrowse = useLoginForBrowse,
        regionOverrideActive = regionOverrideActive,
    )

internal fun shouldApplyGlobalSpeedDialPins(selectedChip: Chip?): Boolean = selectedChip == null

internal fun homeChipsForSelection(
    chips: List<Chip>,
    selectedChip: Chip?,
): List<Chip> =
    chips.map { chip ->
        if (chip.title == selectedChip?.title) selectedChip else chip
    }

internal fun isFilteredHome(
    params: String?,
    browseId: String,
): Boolean = params != null || browseId != "FEmusic_home"

internal fun HomeSection.isMoodAndGenresSection(): Boolean =
    browseId?.startsWith("FEmusic_moods_and_genres") == true && items.any { it is BrowseItem }

internal fun List<HomeSection>.withLibraryMusicAlbumsOnly(savedAlbumIds: Set<String>? = null): List<HomeSection> =
    mapNotNull { section ->
        if (section.browseId?.startsWith("FEmusic_library") == true) {
            val isPodcastShelf =
                section.browseId.startsWith("FEmusic_library_non_music_audio") || section.browseId.startsWith("FEmusic_library_podcast")
            val items =
                section.items.filter {
                    if (isPodcastShelf) it.isPodcast else it is AlbumItem && (savedAlbumIds == null || it.id in savedAlbumIds)
                }
            section.copy(items = items).takeIf { items.isNotEmpty() }
        } else {
            section
        }
    }

fun uncategorizedHomeSections(sections: List<HomeSection>): List<HomeSection> =
    sections.withLibraryMusicAlbumsOnly().mapNotNull { section ->
        val remainingItems =
            when {
                section.browseId?.startsWith("FEmusic_charts") == true -> {
                    section.items.filterNot { it is SongItem }
                }

                section.browseId?.startsWith("FEmusic_new_releases") == true -> {
                    section.items.filterNot { it is AlbumItem }
                }

                section.browseId?.startsWith("FEmusic_listening_review") == true -> {
                    section.items.filterNot { it is PlaylistItem }
                }

                section.browseId?.startsWith("FEmusic_immersive") == true -> {
                    section.items.filterNot { it is PodcastItem }
                }

                section.browseId?.startsWith("FEmusic_community") == true -> {
                    section.items.filterNot { it is PlaylistItem }
                }

                section.isMoodAndGenresSection() -> {
                    section.items.filterNot { it is BrowseItem }
                }

                section.isQuickPicksSection() ||
                    section.browseId?.startsWith("FEmusic_listen_again") == true ||
                    section.browseId?.startsWith("FEmusic_forgotten_favorites") == true -> {
                    section.items.filterNot { it is SongItem }
                }

                section.browseId?.startsWith("FEmusic_similar") == true -> {
                    emptyList()
                }

                else -> {
                    section.items
                }
            }
        val uniqueItems = remainingItems.distinctBy(::canonicalHomeItemId)
        section.copy(items = uniqueItems).takeIf { uniqueItems.isNotEmpty() }
    }

internal data class HomeFilterIdentity(
    val songs: Set<String>,
    val artists: Set<String>,
    val settings: List<Boolean>,
    val minimumDuration: Long = 0L,
    val aiArtists: Set<String> = emptySet(),
) {
    fun requiresRefreshAfter(previous: HomeFilterIdentity): Boolean =
        !songs.containsAll(previous.songs) || !artists.containsAll(previous.artists) ||
            settings.zip(previous.settings).any { (current, old) -> old && !current } ||
            minimumDuration < previous.minimumDuration || !aiArtists.containsAll(previous.aiArtists)
}

internal fun <K, T> boundedHomeChipCache(
    cache: Map<K, T>,
    key: K,
    value: T,
): Map<K, T> =
    ((cache - key) + (key to value))
        .entries
        .toList()
        .takeLast(HOME_CHIP_CACHE_SIZE)
        .associate { it.toPair() }

internal fun isFreshHomeChip(
    updatedAt: Long?,
    now: Long,
): Boolean = updatedAt != null && now - updatedAt in 0 until HOME_CHIP_FRESHNESS_MS

internal fun InnerTube.SessionSnapshot.homeCacheSessionKey(): String =
    Base64.encode(
        DeviceCrypto.sha256(
            Json
                .encodeToString(
                    listOf(
                        cookie,
                        visitorData.takeUnless {
                            regionOverrideActive
                        },
                        dataSyncId,
                        delegatedSessionId,
                        authUser,
                        useLoginForBrowse.toString(),
                        regionOverrideActive.toString(),
                    ),
                ).encodeToByteArray(),
        ),
    )

internal fun HomeViewModel.HomeUiState.withoutHiddenHomeItems(filter: HomeContentFilter): HomeViewModel.HomeUiState =
    copy(
        data = data?.let(filter::filterSections),
        discoverySections = filter.filterSections(discoverySections),
        trending = filter.filterItems(trending),
        albumCharts = filter.filterItems(albumCharts),
        quickPicks = filter.filterItems(quickPicks),
        speedDialItems = speedDialItems.filter { it.id in speedDialPinnedIds || !filter.hides(it) },
        newReleases = filter.filterItems(newReleases),
        keepListening = filter.filterItems(keepListening),
        forgottenFavorites = filter.filterItems(forgottenFavorites),
        recentlyPlayed = filter.filterItems(recentlyPlayed),
        communityPlaylist = filter.filterItems(communityPlaylist),
        recapPlaylists = filter.filterItems(recapPlaylists),
        podcasts = filter.filterItems(podcasts),
        similarRecommendations =
            similarRecommendations.mapNotNull { recommendation ->
                val items = filter.filterItems(recommendation.items)
                if (filter.hides(recommendation.artist) || items.isEmpty()) null else recommendation.copy(items = items)
            },
        sections = filter.filterSections(sections),
    )

/**
 * Classic (13.x) Quick picks: songs related to what you played recently plus a few forgotten
 * favourites, all from the local listening history, shuffled.
 */
internal fun classicQuickPicks(
    localQuickPicks: List<SongItem>,
    localForgottenFavorites: List<SongItem>,
    excludedIds: Set<String> = emptySet(),
): List<SongItem> {
    val blocked = BlockedContent.feedSnapshot()

    fun music(songs: List<SongItem>): List<SongItem> =
        BlockedContent
            .filterSongs(songs, blocked)
            .filterNot { it.isPodcast || it.isNonMusicalVideo || canonicalHomeItemId(it) in excludedIds }

    return (music(localQuickPicks) + music(localForgottenFavorites).take(8))
        .distinctBy { it.id }
        .shuffled()
        .take(20)
}
