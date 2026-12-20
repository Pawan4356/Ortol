/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.desktop.state.content

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.music.ortol.desktop.state.app.AppState
import com.music.ortol.desktop.utils.DesktopImageLoader
import com.music.ortol.shared.api.musicvideo.MusicVideoResolver
import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.liked_songs
import com.music.ortol.shared.model.Chip
import com.music.ortol.shared.model.HomePageData
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.model.YTItem
import com.music.ortol.shared.model.YouTubeRequestError
import com.music.ortol.shared.ui.menu.SpeedDialPinMoves
import com.music.ortol.shared.viewmodels.HomeViewModel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.getString
import org.koin.core.context.GlobalContext
import com.music.ortol.shared.model.refetchSongMetadata as refetchSongMetadataFromYouTube

object HomeState {
    private const val MAX_SCROLL_STATES = 32
    private val database: MusicDatabase by lazy { GlobalContext.get().get() }
    private val musicVideoResolver: MusicVideoResolver by lazy { GlobalContext.get().get() }
    private val homeViewModel = HomeViewModel(database, AppState.scope, likedSongsName = runBlocking { getString(Res.string.liked_songs) })
    var uiState by mutableStateOf(homeViewModel.uiState.value)
        private set
    var isHomeLoading by mutableStateOf(false)
    var isLoadingMore by mutableStateOf(false)
    var homeError by mutableStateOf<YouTubeRequestError?>(null)
    var homePageData by mutableStateOf(HomePageData())
    var selectedChip by mutableStateOf<Chip?>(null)

    private val listScrollPositions = boundedStateCache<Pair<Int, Int>>()

    init {
        AppState.scope.launch {
            homeViewModel.uiState.collect { state ->
                uiState = state
                homePageData =
                    HomePageData(
                        chips = uiState.chips,
                        sections = uiState.data.orEmpty(),
                        continuation = uiState.continuation,
                    )
                selectedChip = uiState.selectedChip
                isHomeLoading = state.isLoading || state.isRefreshing
                isLoadingMore = state.isLoadingMore
                homeError = state.error
            }
        }
    }

    fun saveListScroll(
        key: String,
        index: Int,
        offset: Int,
    ) {
        listScrollPositions[key] = index to offset
    }

    fun restoreListScroll(key: String): Pair<Int, Int> = listScrollPositions.getOrPut(key) { 0 to 0 }

    @Composable
    fun rememberListState(key: String): LazyListState {
        val (savedIndex, savedOffset) = restoreListScroll(key)
        val state = remember(key) { LazyListState(savedIndex, savedOffset) }

        LaunchedEffect(state) {
            snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
                .collect { (index, offset) ->
                    saveListScroll(key, index, offset)
                }
        }

        DisposableEffect(key) {
            onDispose {
                saveListScroll(key, state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
            }
        }

        return state
    }

    private fun <T> boundedStateCache() =
        object : LinkedHashMap<String, T>(MAX_SCROLL_STATES, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, T>?): Boolean = size > MAX_SCROLL_STATES
        }

    fun fetchHomeData(
        params: String? = null,
        onComplete: () -> Unit = {},
    ) {
        val chip = params?.let { value -> uiState.chips.firstOrNull { it.params == value } }
        if (chip != null) {
            homeViewModel.toggleChip(chip)
            onComplete()
        } else {
            homeViewModel.refresh(onComplete)
        }
    }

    fun loadMoreSections() = homeViewModel.loadMoreSections()

    fun refresh() = homeViewModel.refresh {}

    fun toggleChip(chip: Chip?) {
        homeViewModel.toggleChip(chip)
    }

    fun pinSpeedDialItem(item: YTItem) = homeViewModel.pinSpeedDialItem(item)

    fun unpinSpeedDialItem(id: String) = homeViewModel.unpinSpeedDialItem(id)

    fun moveSpeedDialItemEarlier(id: String) = homeViewModel.moveSpeedDialItemEarlier(id)

    fun moveSpeedDialItemLater(id: String) = homeViewModel.moveSpeedDialItemLater(id)

    fun speedDialPinMoves(id: String) =
        SpeedDialPinMoves.of(uiState.speedDialPinnedIds, id, ::moveSpeedDialItemEarlier, ::moveSpeedDialItemLater)

    fun setSpeedDialSurprisePinned(pinned: Boolean) = homeViewModel.setSpeedDialSurprisePinned(pinned)

    fun refetchSongMetadata(song: SongItem) {
        AppState.scope.launch {
            val refreshed = refetchSongMetadataFromYouTube(database, musicVideoResolver, song) ?: return@launch
            DesktopImageLoader.evictArtwork(song.thumbnail)
            DesktopImageLoader.evictArtwork(refreshed.thumbnail)
            homeViewModel.updateSongMetadata(refreshed)
        }
    }
}
