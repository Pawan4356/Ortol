package com.music.ortol.desktop.state.content

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.music.ortol.desktop.state.app.AppState
import com.music.ortol.desktop.state.app.DesktopNavigation
import com.music.ortol.desktop.state.playback.PlayerState
import com.metrolist.innertubex.InnerTube
import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.error_occurred
import com.music.ortol.shared.generated.resources.unable_to_load_podcast
import com.music.ortol.shared.model.EpisodeItem
import com.music.ortol.shared.model.PodcastPage
import com.music.ortol.shared.model.toSongItem
import com.music.ortol.shared.model.withPlayedUpdate
import com.music.ortol.shared.model.withSavedUpdate
import com.music.ortol.shared.state.GlobalYouTube
import com.music.ortol.shared.state.GlobalYouTubeRepository
import com.music.ortol.shared.state.PodcastLibrary
import com.music.ortol.shared.ui.navigation.Screen
import com.music.ortol.shared.utils.Logger
import com.music.ortol.shared.viewmodels.PodcastPager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.koin.core.context.GlobalContext

object PodcastState {
    private var loadJob: Job? = null
    private var pager: PodcastPager? = null
    private var pagerSession: InnerTube.SessionSnapshot? = null
    var selectedPodcastId by mutableStateOf<String?>(null)
    var page by mutableStateOf<PodcastPage?>(null)
    var isLoading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    fun fetch(
        podcastId: String,
        addToHistory: Boolean = true,
    ) {
        if (addToHistory) DesktopNavigation.navigate(Screen.Podcast(podcastId))
        PlayerState.exitExpanded()
        selectedPodcastId = podcastId
        ArtistState.selectedArtistId = null
        PlaylistAlbumState.selectedPlaylistId = null
        PlaylistAlbumState.selectedAlbumId = null
        BrowseState.clear()
        loadJob?.cancel()
        pager?.cancel()
        pagerSession = GlobalYouTube.innerTube.sessionSnapshot()
        val loader = PodcastPager(AppState.scope, GlobalYouTubeRepository.instance.podcastPageLoader(podcastId)).also { pager = it }
        page = null
        isLoading = true
        error = null
        loadJob =
            AppState.scope.launch {
                launch {
                    try {
                        val database = GlobalContext.get().get<MusicDatabase>()
                        database.dao().savedPodcastEpisodesByCreateDateAsc().collect { songs ->
                            loader.updateSavedEpisodes(
                                songs.map {
                                    EpisodeItem(id = it.id, title = it.title, thumbnail = it.thumbnailUrl, saved = true)
                                },
                            )
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        Logger.w("PodcastState", "Saved episode membership loading failed", failure)
                    }
                }
                loader.state.collect { state ->
                    page = state.page
                    isLoading = state.isLoading
                    error = state.error?.let { getString(Res.string.unable_to_load_podcast) }
                }
            }
        loader.loadMore()
    }

    fun loadMore() {
        pager?.loadMore()
    }

    fun retry() {
        pager?.retry()
    }

    fun playAll() {
        val current = page ?: return
        val loadedSession = pagerSession
        val generation = PlayerState.reserveExplicitPlaybackGeneration()
        AppState.scope.launch {
            val complete =
                loadPodcastForPlayback(current) { loaded ->
                    withContext(Dispatchers.IO) {
                        val initial = loaded.takeIf { loadedSession == GlobalYouTube.innerTube.sessionSnapshot() }
                        GlobalYouTubeRepository.instance.getPodcast(loaded.podcast.id, initial)
                    }
                }
            if (PlayerState.explicitPlaybackGeneration != generation) return@launch
            val songs = complete?.episodes?.map { it.toSongItem(current.podcast.title) }.orEmpty()
            val replacementGeneration = PlayerState.playbackReplacementGeneration
            songs.firstOrNull()?.let {
                PlayerState.playTrack(it, songs, advanceGeneration = false, expectedReplacementGeneration = replacementGeneration)
            }
        }
    }

    fun togglePodcastSaved() {
        val current = page ?: return
        AppState.scope.launch {
            val saved = !current.saved
            val database = GlobalContext.get().get<MusicDatabase>()
            PodcastLibrary.setPodcastSaved(database, current.podcast, saved).onSuccess {
                val latest = page?.takeIf { it.podcast.id == current.podcast.id } ?: return@launch
                pager?.updatePage { latest.copy(saved = saved) }
            }
        }
    }

    fun toggleEpisodeSaved(episode: EpisodeItem) {
        val current = page ?: return
        AppState.scope.launch {
            val database = GlobalContext.get().get<MusicDatabase>()
            PodcastLibrary.setEpisodeSaved(database, episode, !episode.saved).onSuccess { updated ->
                val latest = page?.takeIf { it.podcast.id == current.podcast.id } ?: return@onSuccess
                pager?.updatePage {
                    latest.copy(
                        episodes =
                            latest.episodes.map { currentEpisode ->
                                if (currentEpisode.id == updated.id) currentEpisode.withSavedUpdate(updated) else currentEpisode
                            },
                    )
                }
            }
        }
    }

    fun setEpisodePlayed(
        episode: EpisodeItem,
        played: Boolean,
    ) {
        val current = page ?: return
        AppState.scope.launch {
            val database = GlobalContext.get().get<MusicDatabase>()
            PodcastLibrary
                .setEpisodePlayed(database, episode, played)
                .onSuccess { updated ->
                    val latest = page?.takeIf { it.podcast.id == current.podcast.id } ?: return@onSuccess
                    pager?.updatePage {
                        latest.copy(
                            episodes =
                                latest.episodes.map { currentEpisode ->
                                    if (currentEpisode.id == updated.id) currentEpisode.withPlayedUpdate(updated) else currentEpisode
                                },
                        )
                    }
                }.onFailure {
                    AppState.snackbarHostState.showSnackbar(getString(Res.string.error_occurred))
                }
        }
    }

    fun clear() {
        loadJob?.cancel()
        loadJob = null
        pager?.cancel()
        pager = null
        pagerSession = null
        isLoading = false
        selectedPodcastId = null
        page = null
        error = null
    }
}

internal suspend fun loadPodcastForPlayback(
    page: PodcastPage,
    loadRemaining: suspend (PodcastPage) -> PodcastPage?,
): PodcastPage? = if (page.continuation == null) page else loadRemaining(page)
