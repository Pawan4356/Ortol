/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:OptIn(ExperimentalMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class, ExperimentalMaterial3ExpressiveApi::class)

package com.music.ortol.desktop.ui.layouts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.music.ortol.desktop.deviceconnect.DesktopDeviceConnect
import com.music.ortol.desktop.state.app.AppState
import com.music.ortol.desktop.state.app.UiState
import com.music.ortol.desktop.state.content.ArtistState
import com.music.ortol.desktop.state.content.BrowseState
import com.music.ortol.desktop.state.content.LibraryContentState
import com.music.ortol.desktop.state.content.PlaylistAlbumState
import com.music.ortol.desktop.state.content.PodcastState
import com.music.ortol.desktop.state.content.SearchState
import com.music.ortol.desktop.state.playback.LyricsState
import com.music.ortol.desktop.state.playback.PlayerState
import com.music.ortol.desktop.ui.screens.AboutArtistScreenHost
import com.music.ortol.desktop.ui.screens.AlbumScreen
import com.music.ortol.desktop.ui.screens.ArtistScreenHost
import com.music.ortol.desktop.ui.screens.BrowseScreen
import com.music.ortol.desktop.ui.screens.HistoryScreen
import com.music.ortol.desktop.ui.screens.HomeScreen
import com.music.ortol.desktop.ui.screens.LibraryScreen
import com.music.ortol.desktop.ui.screens.LocalPlaylistScreen
import com.music.ortol.desktop.ui.screens.PlaylistScreen
import com.music.ortol.desktop.ui.screens.PodcastScreen
import com.music.ortol.desktop.ui.screens.SearchResultsList
import com.music.ortol.desktop.ui.screens.StatsScreen
import com.music.ortol.shared.db.isHistoryPlaylistId
import com.music.ortol.shared.deviceconnect.DeviceConnectPairingHost
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.library_sync_removed_here_only
import com.music.ortol.shared.generated.resources.linux_audio_legacy_fallback
import com.music.ortol.shared.playback.ffmpeg.LinuxAudioOutput
import com.music.ortol.shared.ui.components.CollectionHeaderNavigation
import com.music.ortol.shared.ui.components.LoadingScreen
import com.music.ortol.shared.ui.components.UnavailableSongSnackbar
import com.music.ortol.shared.ui.components.lyrics.LyricsTranslationSnackbar
import com.music.ortol.shared.ui.menu.ContentUndoHintsSnackbar
import com.music.ortol.shared.ui.menu.HiddenHomeItemsSnackbar
import com.music.ortol.shared.ui.menu.settingsPage
import com.music.ortol.shared.ui.navigation.ContentMaxWidth
import com.music.ortol.shared.ui.navigation.LocalNavigator
import com.music.ortol.shared.ui.navigation.NavigationTransition
import com.music.ortol.shared.ui.navigation.Screen
import org.jetbrains.compose.resources.getString

@Composable
fun AppContentHost(
    requestBackgroundFocus: () -> Unit,
    route: Screen,
    colorScheme: ColorScheme,
    libraryGridState: LazyGridState,
    onLibraryScrollStateChange: (LazyGridState) -> Unit,
    modifier: Modifier = Modifier,
    onSearchChange: (String) -> Unit = {},
) {
    val libraryNeeded = route == Screen.Library || (route is Screen.Playlist && isHistoryPlaylistId(route.id))
    if (libraryNeeded && !PlayerState.isExpanded && !UiState.videoFullscreenObscuresPlayer) {
        LifecycleStartEffect(Unit) {
            LibraryContentState.setActive(true)
            onStopOrDispose { LibraryContentState.setActive(false) }
        }
    }
    val navigator = LocalNavigator.current
    val usingLegacyAudio by LinuxAudioOutput.usingLegacyOutput.collectAsState()
    LaunchedEffect(usingLegacyAudio) {
        if (usingLegacyAudio && LinuxAudioOutput.claimFallbackNotice()) {
            AppState.snackbarHostState.showSnackbar(getString(Res.string.linux_audio_legacy_fallback))
        }
    }
    LaunchedEffect(Unit) {
        com.music.ortol.shared.sync.SyncDeletions.removedHere.collect {
            AppState.snackbarHostState.showSnackbar(getString(Res.string.library_sync_removed_here_only))
        }
    }
    HiddenHomeItemsSnackbar(AppState.snackbarHostState)
    UnavailableSongSnackbar(AppState.snackbarHostState)
    ContentUndoHintsSnackbar(AppState.snackbarHostState) { page ->
        PlayerState.closeFullscreenPlayer()
        UiState.selectedSettingsPage = page.settingsPage
        UiState.showSettings = true
    }
    LyricsTranslationSnackbar(AppState.snackbarHostState, LyricsState.lyricsTranslationFailures)
    val deviceConnectState by DesktopDeviceConnect.manager.state.collectAsState()
    DeviceConnectPairingHost(
        state = deviceConnectState,
        onApprovePairing = DesktopDeviceConnect.manager::approvePairing,
        onRejectPairing = DesktopDeviceConnect.manager::rejectPairing,
    )
    LaunchedEffect(route) { LayoutUtils.syncContentState(route) }
    val contentShape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier.background(colorScheme.surface, contentShape).clip(contentShape),
    ) {
        key(LayoutUtils.contentRefreshKey) {
            NavigationTransition(route = route) { destination ->
                when (destination) {
                    is Screen.Artist -> {
                        if (ArtistState.selectedArtistId == destination.id ||
                            ArtistState.loadedArtistId == destination.id
                        ) {
                            ArtistScreenHost()
                        } else {
                            CollectionHeaderNavigation({ navigator.goBack() }) { LoadingScreen() }
                        }
                    }

                    is Screen.AboutArtist -> {
                        if (ArtistState.selectedArtistId == destination.id) {
                            AboutArtistScreenHost(destination.id, destination.name, destination.artist)
                        } else {
                            LoadingScreen()
                        }
                    }

                    is Screen.Playlist -> {
                        if (PlaylistAlbumState.selectedPlaylistId == destination.id) {
                            PlaylistScreen(colorScheme, destination)
                        } else {
                            CollectionHeaderNavigation({ navigator.goBack() }) { LoadingScreen() }
                        }
                    }

                    is Screen.Album -> {
                        AlbumScreen(destination.id, colorScheme)
                    }

                    is Screen.HomeSection -> {
                        BrowseScreen(colorScheme, destination)
                    }

                    is Screen.Browse -> {
                        if (
                            BrowseState.selectedBrowseId == destination.browseId &&
                            BrowseState.selectedBrowseParams == destination.params &&
                            BrowseState.selectedArtistId == destination.artistId
                        ) {
                            BrowseScreen(colorScheme)
                        } else {
                            CollectionHeaderNavigation({ navigator.goBack() }) { LoadingScreen() }
                        }
                    }

                    is Screen.Podcast -> {
                        if (PodcastState.selectedPodcastId == destination.id) PodcastScreen(colorScheme) else LoadingScreen()
                    }

                    Screen.Search -> {
                        SearchResultsList(
                            requestBackgroundFocus = requestBackgroundFocus,
                            colorScheme = colorScheme,
                            onBack = {
                                SearchState.reset()
                                onSearchChange("")
                                navigator.goBack()
                            },
                        )
                    }

                    is Screen.AutoPlaylist -> {
                        LocalPlaylistScreen(destination.type)
                    }

                    Screen.Library, Screen.Statistics -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                            Box(Modifier.widthIn(max = ContentMaxWidth).fillMaxSize()) {
                                when (destination) {
                                    Screen.Library -> {
                                        LibraryScreen(
                                            LibraryContentState.libraryItems,
                                            colorScheme,
                                            libraryGridState,
                                            onScrollStateChange = onLibraryScrollStateChange,
                                        )
                                    }

                                    else -> {
                                        StatsScreen()
                                    }
                                }
                            }
                        }
                    }

                    Screen.History -> {
                        HistoryScreen()
                    }

                    else -> {
                        HomeScreen()
                    }
                }
            }
        }
    }
}
