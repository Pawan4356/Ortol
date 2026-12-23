/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */
@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.music.ortol.desktop.ui.screens

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.music.ortol.desktop.utils.pickDesktopFile
import com.music.ortol.shared.ui.components.PlaylistImportDialog
import com.music.ortol.shared.playlist.PlaylistImporter
import com.music.ortol.shared.generated.resources.import_csv
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.clickable
import androidx.compose.foundation.defaultScrollbarStyle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.metrolist.innertubex.utils.YouTubeUrlParser
import com.music.ortol.desktop.state.app.AppState
import com.music.ortol.desktop.state.app.UiState
import com.music.ortol.desktop.state.content.ArtistState
import com.music.ortol.desktop.state.content.HomeState
import com.music.ortol.desktop.state.content.LibraryContentState
import com.music.ortol.desktop.state.content.LibraryState
import com.music.ortol.desktop.state.content.PlaylistAlbumState
import com.music.ortol.desktop.state.content.PodcastState
import com.music.ortol.desktop.state.playback.PlayerState
import com.music.ortol.desktop.ui.components.AlbumContextMenu
import com.music.ortol.desktop.ui.components.ArtistContextMenu
import com.music.ortol.desktop.ui.components.EpisodeContextMenu
import com.music.ortol.desktop.ui.components.LibraryItemContextMenu
import com.music.ortol.desktop.ui.components.PlaylistContextMenu
import com.music.ortol.desktop.ui.components.PodcastContextMenu
import com.music.ortol.desktop.ui.components.SongContextMenu
import com.music.ortol.shared.db.isHistoryPlaylistId
import com.music.ortol.shared.download.PastedLinkRequests
import com.music.ortol.shared.download.findYouTubeLink
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.action_cannot_be_undone
import com.music.ortol.shared.generated.resources.artist
import com.music.ortol.shared.generated.resources.artists
import com.music.ortol.shared.generated.resources.cancel
import com.music.ortol.shared.generated.resources.close
import com.music.ortol.shared.generated.resources.create_playlist
import com.music.ortol.shared.generated.resources.create_playlist_dialog_title
import com.music.ortol.shared.generated.resources.delete
import com.music.ortol.shared.generated.resources.delete_playlist_confirm
import com.music.ortol.shared.generated.resources.error_occurred
import com.music.ortol.shared.generated.resources.grid_view
import com.music.ortol.shared.generated.resources.hidden_items_count
import com.music.ortol.shared.generated.resources.hidden_library_items
import com.music.ortol.shared.generated.resources.import_playlist
import com.music.ortol.shared.generated.resources.library_empty
import com.music.ortol.shared.generated.resources.library_sort_updated
import com.music.ortol.shared.generated.resources.list_view
import com.music.ortol.shared.generated.resources.loading
import com.music.ortol.shared.generated.resources.new_playlist
import com.music.ortol.shared.generated.resources.paste_link
import com.music.ortol.shared.generated.resources.paste_link_none
import com.music.ortol.shared.generated.resources.playlist_create_action
import com.music.ortol.shared.generated.resources.playlist_name
import com.music.ortol.shared.generated.resources.playlist_rename_action
import com.music.ortol.shared.generated.resources.remove_from_library
import com.music.ortol.shared.generated.resources.rename_playlist_dialog_title
import com.music.ortol.shared.generated.resources.restore
import com.music.ortol.shared.generated.resources.sort_options
import com.music.ortol.shared.model.AlbumItem
import com.music.ortol.shared.model.ArtistItem
import com.music.ortol.shared.model.EpisodeItem
import com.music.ortol.shared.model.PlaylistItem
import com.music.ortol.shared.model.PodcastItem
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.model.UserPlaylist
import com.music.ortol.shared.model.YTItem
import com.music.ortol.shared.model.toSongItem
import com.music.ortol.shared.settings.HiddenLibraryItems
import com.music.ortol.shared.settings.LibraryFilterType
import com.music.ortol.shared.settings.LibraryViewType
import com.music.ortol.shared.settings.Settings
import com.music.ortol.shared.settings.initialLibraryFilter
import com.music.ortol.shared.state.AlbumLikeState
import com.music.ortol.shared.ui.components.AlertDialog
import com.music.ortol.shared.ui.components.FabMenuPopup
import com.music.ortol.shared.ui.components.LibraryItemContainer
import com.music.ortol.shared.ui.components.PlaylistDeleteConfirmation
import com.music.ortol.shared.ui.components.PopupContent
import com.music.ortol.shared.ui.components.PopupVisibility
import com.music.ortol.shared.ui.components.ScrollingAddButton
import com.music.ortol.shared.ui.components.images.AsyncImage
import com.music.ortol.shared.ui.components.rememberScrollingFabState
import com.music.ortol.shared.ui.icons.OrtolIcons
import com.music.ortol.shared.ui.menu.cursorContextMenu
import com.music.ortol.shared.ui.menu.groupedMenuItemShapes
import com.music.ortol.shared.ui.menu.rememberCursorContextMenuState
import com.music.ortol.shared.ui.menu.toggleAlbumInLibrary
import com.music.ortol.shared.ui.navigation.navigationPopupSource
import com.music.ortol.shared.ui.screens.LibraryAutoPlaylist
import com.music.ortol.shared.ui.screens.LibraryContent
import com.music.ortol.shared.ui.screens.LibraryContentText
import com.music.ortol.shared.ui.screens.LibraryFilter
import com.music.ortol.shared.ui.screens.libraryAutoPlaylists
import com.music.ortol.shared.ui.screens.libraryContentText
import com.music.ortol.shared.ui.screens.localizedHiddenLibraryItem
import com.music.ortol.shared.ui.screens.rememberLibrarySearchScrollState
import com.music.ortol.shared.ui.theme.MdSpacing
import com.music.ortol.shared.ui.utils.verticalScrollWithDrag
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor

@Composable
fun LibraryScreen(
    items: List<YTItem>,
    colorScheme: ColorScheme,
    libraryGridState: LazyGridState,
    onScrollStateChange: (LazyGridState) -> Unit,
) {
    var selectedFilter by
        remember {
            mutableStateOf(
                when (Settings.shared.initialLibraryFilter()) {
                    LibraryFilterType.DEFAULT,
                    LibraryFilterType.ALL,
                    -> null

                    LibraryFilterType.TRACKS -> LibraryFilter.TRACKS

                    LibraryFilterType.PLAYLISTS -> LibraryFilter.PLAYLISTS

                    LibraryFilterType.ARTISTS -> LibraryFilter.ARTISTS

                    LibraryFilterType.ALBUMS -> LibraryFilter.ALBUMS

                    LibraryFilterType.PODCASTS -> LibraryFilter.PODCASTS

                    LibraryFilterType.DOWNLOADED -> LibraryFilter.DOWNLOADED

                    LibraryFilterType.LIKED -> LibraryFilter.LIKED
                },
            )
        }
    val gridFilter = selectedFilter?.let { LibraryFilterType.valueOf(it.name) } ?: LibraryFilterType.ALL
    val isGridView = Settings.shared.libraryGridView(gridFilter, LibraryState.libraryViewType == LibraryViewType.GRID)
    var manualOrder by remember { mutableStateOf(Settings.shared.libraryManualOrder) }
    var searchQuery by remember { mutableStateOf("") }
    val activeLibraryGridState = rememberLibrarySearchScrollState(searchQuery, libraryGridState)
    SideEffect { onScrollStateChange(activeLibraryGridState) }
    var isSearchOpen by remember { mutableStateOf(false) }
    val hiddenItemVersion by HiddenLibraryItems.version.collectAsState()
    var showCreateDialog by remember { mutableStateOf(false) }
    LaunchedEffect(UiState.createPlaylistRequested) {
        if (UiState.createPlaylistRequested) {
            showCreateDialog = true
            UiState.createPlaylistRequested = false
        }
    }
    var showNewPlaylistMenu by remember { mutableStateOf(false) }
    var createName by remember { mutableStateOf("") }
    var createDraftRevision by remember { mutableLongStateOf(0L) }
    val renameDialog = remember { PlaylistRenameDialogState() }
    val deleteConfirmationScope = rememberCoroutineScope()
    val deleteConfirmation = remember { PlaylistDeleteConfirmation(deleteConfirmationScope) }
    var showHiddenItems by remember { mutableStateOf(false) }
    val hiddenItemKeys = remember(hiddenItemVersion) { HiddenLibraryItems.keys() }
    val hiddenItems = remember(hiddenItemVersion) { HiddenLibraryItems.all() }
    val autoPlaylists = libraryAutoPlaylists()

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            LibraryContent(
                presentation = LibraryContentState.presentation,
                text = libraryContentText(),
                items = items,
                albumItems = LibraryContentState.libraryAlbums,
                downloadedItems = LibraryContentState.downloadedSongs,
                downloadedAlbums = LibraryContentState.downloadedAlbums,
                downloadedCollectionSongIds = LibraryContentState.downloadedCollectionSongIds,
                autoPlaylists = autoPlaylists,
                hiddenItemKeys = hiddenItemKeys,
                isLoading = LibraryContentState.isLibraryLoading,
                error = LibraryContentState.libraryError,
                onRetry = { LibraryContentState.fetchLibraryData(force = true) },
                isGridView = isGridView,
                selectedFilter = selectedFilter,
                manualOrder = manualOrder,
                topPadding = MdSpacing.sm,
                useGridItemSize = false,
                onFilterChange = {
                    selectedFilter = it
                    Settings.shared.libraryFilter =
                        when (it) {
                            null -> LibraryFilterType.ALL
                            LibraryFilter.TRACKS -> LibraryFilterType.TRACKS
                            LibraryFilter.PLAYLISTS -> LibraryFilterType.PLAYLISTS
                            LibraryFilter.ARTISTS -> LibraryFilterType.ARTISTS
                            LibraryFilter.ALBUMS -> LibraryFilterType.ALBUMS
                            LibraryFilter.PODCASTS -> LibraryFilterType.PODCASTS
                            LibraryFilter.DOWNLOADED -> LibraryFilterType.DOWNLOADED
                            LibraryFilter.LIKED -> LibraryFilterType.LIKED
                        }
                },
                onGridViewChange = {
                    Settings.shared.setLibraryGridView(gridFilter, it)
                },
                onManualOrderChange = {
                    manualOrder = it
                    Settings.shared.libraryManualOrder = it
                },
                onItemClick = ::openLibraryItem,
                onPlaySongs = { songs, index -> PlayerState.playTrack(songs[index], songs) },
                currentSongId = PlayerState.currentTrack?.id,
                isPlaying = PlayerState.isPlaying,
                onAutoPlaylistClick = LibraryState::navigateToAutoPlaylist,
                onPlayAlbum = { album -> PlaylistAlbumState.playAlbum(album.id) },
                searchQuery = searchQuery,
                isSearchOpen = isSearchOpen,
                onSearchQueryChange = {
                    searchQuery = it
                    LibraryContentState.updateLibrarySearchQuery(it)
                },
                onSearchToggle = {
                    isSearchOpen = !isSearchOpen
                    if (!isSearchOpen) {
                        searchQuery = ""
                        LibraryContentState.updateLibrarySearchQuery("")
                    }
                },
                contentMatchedSongs = LibraryContentState.contentMatchedSongs,
                contentSearchHasMore = LibraryContentState.contentSearchHasMore.collectAsState().value,
                onLoadMoreContentMatches = LibraryContentState::loadMoreContentMatches,
                onSearchDescendingChange = LibraryContentState::setSearchDescending,
                scrollState = activeLibraryGridState,
                itemContainer = { hiddenItem, item, isGridView, onClick, itemContent ->
                    val playlist = item as? PlaylistItem
                    val contextMenu = rememberCursorContextMenuState()
                    val menuMount = remember(hiddenItem.key) { LibraryItemMenuMount() }
                    val pinnedId = playlist?.id ?: "auto:${hiddenItem.id}"
                    LibraryItemContainer(
                        isGridView = isGridView,
                        onMenuClick = contextMenu::open,
                        modifier = Modifier.cursorContextMenu(contextMenu).clickable(onClick = onClick),
                    ) {
                        itemContent()
                    }
                    if (contextMenu.expanded) menuMount.mounted = true
                    if (menuMount.mounted) {
                        val hideFromLibrary = {
                            HiddenLibraryItems.hide(hiddenItem)
                            Unit
                        }
                        when (item) {
                            null -> {
                                val autoPlaylist = autoPlaylists.firstOrNull { it.type == hiddenItem.id }
                                if (autoPlaylist != null) {
                                    PlaylistContextMenu(
                                        playlist =
                                            PlaylistItem(
                                                id = "auto:${autoPlaylist.type}",
                                                title = autoPlaylist.title,
                                                thumbnail = null,
                                                author = autoPlaylist.subtitle,
                                            ),
                                        fallbackIcon = autoPlaylist.icon,
                                        expanded = contextMenu.expanded,
                                        offset = contextMenu.offset,
                                        onHideFromLibrary = hideFromLibrary,
                                        onDismiss = contextMenu::dismiss,
                                    )
                                }
                            }

                            is SongItem -> {
                                SongContextMenu(
                                    song = item,
                                    expanded = contextMenu.expanded,
                                    offset = contextMenu.offset,
                                    onHideFromLibrary = hideFromLibrary,
                                    onDismiss = contextMenu::dismiss,
                                )
                            }

                            is EpisodeItem -> {
                                EpisodeContextMenu(
                                    episode = item,
                                    expanded = contextMenu.expanded,
                                    offset = contextMenu.offset,
                                    onHideFromLibrary = hideFromLibrary,
                                    onDismiss = contextMenu::dismiss,
                                )
                            }

                            is AlbumItem -> {
                                val isFavorite by remember(item.id) { AlbumLikeState.albumLiked(item.id) }.collectAsState(false)
                                AlbumContextMenu(
                                    album = item,
                                    expanded = contextMenu.expanded,
                                    offset = contextMenu.offset,
                                    isFavorite = isFavorite,
                                    onFavorite = {
                                        AppState.scope.launch {
                                            toggleAlbumInLibrary(item, isFavorite) {
                                                AppState.scope.launch {
                                                    AppState.snackbarHostState.showSnackbar(getString(Res.string.error_occurred))
                                                }
                                            }
                                        }
                                    },
                                    onHideFromLibrary = hideFromLibrary,
                                    pinnedId = pinnedId,
                                    onDismiss = contextMenu::dismiss,
                                )
                            }

                            is ArtistItem -> {
                                ArtistContextMenu(
                                    artist = item,
                                    expanded = contextMenu.expanded,
                                    offset = contextMenu.offset,
                                    onHideFromLibrary = hideFromLibrary,
                                    pinnedId = pinnedId,
                                    onDismiss = contextMenu::dismiss,
                                )
                            }

                            is PlaylistItem -> {
                                val isHistoryPlaylist = isHistoryPlaylistId(item.id)
                                PlaylistContextMenu(
                                    playlist = item,
                                    expanded = contextMenu.expanded,
                                    offset = contextMenu.offset,
                                    onHideFromLibrary = hideFromLibrary.takeUnless { isHistoryPlaylist },
                                    pinnedId = pinnedId,
                                    onRename =
                                        item.takeIf { it.isEditable }?.let {
                                            {
                                                renameDialog.open(it)
                                            }
                                        },
                                    onDelete =
                                        {
                                            deleteConfirmation.open(item)
                                        }.takeUnless { isHistoryPlaylist },
                                    onDismiss = contextMenu::dismiss,
                                )
                            }

                            is PodcastItem -> {
                                PodcastContextMenu(
                                    podcast = item,
                                    expanded = contextMenu.expanded,
                                    offset = contextMenu.offset,
                                    onRemoveFromLibrary = hideFromLibrary,
                                    pinnedId = pinnedId,
                                    onDismiss = contextMenu::dismiss,
                                )
                            }

                            else -> {
                                LibraryItemContextMenu(
                                    playlist = playlist,
                                    pinnedId = pinnedId,
                                    expanded = contextMenu.expanded,
                                    offset = contextMenu.offset,
                                    onDismiss = contextMenu::dismiss,
                                    onHide = hideFromLibrary,
                                )
                            }
                        }
                    }
                },
            )
        }
        VerticalScrollbar(
            adapter = rememberScrollbarAdapter(activeLibraryGridState),
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 8.dp, horizontal = 4.dp),
            style =
                defaultScrollbarStyle().copy(
                    minimalHeight = 32.dp,
                    unhoverColor = colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    hoverColor = colorScheme.onSurfaceVariant,
                ),
        )
        val pasteLinkNoneText = stringResource(Res.string.paste_link_none)
        val importCsvTitle = stringResource(Res.string.import_csv)
        ScrollingAddButton(
            label = stringResource(Res.string.new_playlist),
            onClick = { showNewPlaylistMenu = true },
            state = rememberScrollingFabState(activeLibraryGridState),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 16.dp),
        ) {
            FabMenuPopup(
                expanded = showNewPlaylistMenu,
                onDismissRequest = { showNewPlaylistMenu = false },
            ) {
                DropdownMenuGroup(shapes = MenuDefaults.groupShape(0, 1)) {
                    DropdownMenuItem(
                        modifier = Modifier.navigationPopupSource(),
                        text = { Text(stringResource(Res.string.paste_link)) },
                        shape = groupedMenuItemShapes(0, 3).shape,
                        onClick = {
                            showNewPlaylistMenu = false
                            openPastedLink(readDesktopClipboardText(), pasteLinkNoneText)
                        },
                    )
                    DropdownMenuItem(
                        modifier = Modifier.navigationPopupSource(),
                        text = { Text(stringResource(Res.string.create_playlist)) },
                        shape = groupedMenuItemShapes(1, 3).shape,
                        onClick = {
                            showNewPlaylistMenu = false
                            showCreateDialog = true
                        },
                    )
                    DropdownMenuItem(
                        modifier = Modifier.navigationPopupSource(),
                        text = { Text(stringResource(Res.string.import_csv)) },
                        shape = groupedMenuItemShapes(2, 3).shape,
                        onClick = {
                            showNewPlaylistMenu = false
                            AppState.scope.launch {
                                val file = pickDesktopFile(importCsvTitle, listOf("csv", "txt")) ?: return@launch
                                val text = withContext(Dispatchers.IO) { runCatching { file.readText() }.getOrNull() } ?: return@launch
                                PlaylistImporter.start(text, PlaylistImporter.playlistNameFor(file.name))
                            }
                        },
                    )
                }
            }
        }
        if (hiddenItems.isNotEmpty()) {
            FilledTonalButton(
                onClick = { showHiddenItems = true },
                modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(Res.string.hidden_items_count, hiddenItems.size))
            }
        }
    }

    PlaylistImportDialog(onOpenPlaylist = { PlaylistAlbumState.fetchPlaylistData(it) })

    PopupVisibility(visible = showHiddenItems) {
        AlertDialog(
            onDismissRequest = { showHiddenItems = false },
            title = { Text(stringResource(Res.string.hidden_library_items)) },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScrollWithDrag(rememberScrollState())) {
                    hiddenItems.forEach { item ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(localizedHiddenLibraryItem(item).title, modifier = Modifier.weight(1f))
                            TextButton(
                                onClick = {
                                    HiddenLibraryItems.restore(item.key)
                                    if (hiddenItems.size == 1) showHiddenItems = false
                                },
                                shapes = ButtonDefaults.shapes(),
                            ) { Text(stringResource(Res.string.restore)) }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showHiddenItems = false },
                    shapes = ButtonDefaults.shapes(),
                ) { Text(stringResource(Res.string.close)) }
            },
        )
    }

    PopupVisibility(visible = showCreateDialog) {
        PlaylistNameDialog(
            title = stringResource(Res.string.create_playlist_dialog_title),
            confirmActionLabel = stringResource(Res.string.playlist_create_action),
            value = createName,
            onValueChange = {
                createName = it
                createDraftRevision++
            },
            onDismiss = { showCreateDialog = false },
        ) {
            val name = createName
            val revision = ++createDraftRevision
            showCreateDialog = false
            createName = ""
            LibraryContentState.createPlaylist(name) { result ->
                result
                    .onSuccess { PlaylistAlbumState.fetchPlaylistData(it) }
                    .onFailure {
                        if (createDraftRevision == revision) createName = name
                        AppState.scope.launch {
                            AppState.snackbarHostState.showSnackbar(getString(Res.string.error_occurred))
                        }
                    }
            }
        }
    }
    PopupContent(renameDialog.playlist) {
        PlaylistNameDialog(
            title = stringResource(Res.string.rename_playlist_dialog_title),
            confirmActionLabel = stringResource(Res.string.playlist_rename_action),
            value = renameDialog.name,
            onValueChange = { renameDialog.name = it },
            onDismiss = renameDialog::dismiss,
            isSaving = renameDialog.isSaving,
            error = if (renameDialog.failed) stringResource(Res.string.error_occurred) else null,
        ) {
            renameDialog.submit(LibraryContentState::renamePlaylist)
        }
    }
    deleteConfirmation.request?.let { request ->
        val playlist = request.playlist
        val deletesPlaylist = playlist.isLocal || playlist.isEditable
        val cancelFocusRequester = remember { FocusRequester() }
        LaunchedEffect(playlist.id) { cancelFocusRequester.requestFocus() }
        AlertDialog(
            onDismissRequest = { deleteConfirmation.dismiss(request) },
            title = {
                Text(
                    if (deletesPlaylist) stringResource(Res.string.delete_playlist_confirm) else playlist.title,
                )
            },
            text = {
                Column {
                    Text(
                        stringResource(
                            if (deletesPlaylist) Res.string.action_cannot_be_undone else Res.string.remove_from_library,
                        ),
                    )
                    if (deleteConfirmation.failed) {
                        Text(stringResource(Res.string.error_occurred), color = colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !deleteConfirmation.isSubmitting(request),
                    onClick = { deleteConfirmation.confirm(request, LibraryContentState::deletePlaylist) },
                    colors = ButtonDefaults.buttonColors(containerColor = colorScheme.error),
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(if (deletesPlaylist) Res.string.delete else Res.string.remove_from_library))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { deleteConfirmation.dismiss(request) },
                    modifier = Modifier.focusRequester(cancelFocusRequester),
                    shapes = ButtonDefaults.shapes(),
                ) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }
}

private class LibraryItemMenuMount {
    var mounted = false
}

private fun openLibraryItem(item: YTItem) {
    when (item) {
        is SongItem -> {
            PlayerState.playTrack(item)
        }

        is EpisodeItem -> {
            PlayerState.playTrack(item.toSongItem())
        }

        is PlaylistItem -> {
            PlaylistAlbumState.fetchPlaylistData(item.id, item.thumbnail)
        }

        is AlbumItem -> {
            val id = item.id
            PlaylistAlbumState.selectedAlbumIdSetter = id
            PlaylistAlbumState.fetchAlbumData(id)
        }

        is ArtistItem -> {
            ArtistState.fetchArtistData(item)
        }

        is PodcastItem -> {
            PodcastState.fetch(item.id)
        }

        else -> {}
    }
}

@Composable
internal fun PlaylistNameDialog(
    title: String,
    confirmActionLabel: String,
    value: String,
    onValueChange: (String) -> Unit,
    onDismiss: () -> Unit,
    isSaving: Boolean = false,
    error: String? = null,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value,
                onValueChange,
                enabled = !isSaving,
                label = { Text(stringResource(Res.string.playlist_name)) },
                singleLine = true,
                isError = error != null,
                supportingText = if (error != null) ({ Text(error) }) else null,
            )
        },
        confirmButton = {
            TextButton(enabled = !isSaving && value.isNotBlank(), onClick = onConfirm, shapes = ButtonDefaults.shapes()) {
                Text(confirmActionLabel)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.cancel)) } },
    )
}

private fun readDesktopClipboardText(): String? =
    runCatching {
        Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String
    }.getOrNull()?.takeIf(String::isNotBlank)

// Ortol paste → download: song links open "Download from link"; collections open their pages.
private fun openPastedLink(
    text: String?,
    noLinkMessage: String,
) {
    when (val link = text?.let(::findYouTubeLink)) {
        is YouTubeUrlParser.ParsedUrl.Video -> PastedLinkRequests.openVideo(link.id)
        is YouTubeUrlParser.ParsedUrl.Album -> PlaylistAlbumState.fetchAlbumData(link.id)
        is YouTubeUrlParser.ParsedUrl.Playlist -> PlaylistAlbumState.fetchPlaylistData(link.id)
        is YouTubeUrlParser.ParsedUrl.Artist -> ArtistState.fetchArtistData(link.id)
        null -> AppState.scope.launch { AppState.snackbarHostState.showSnackbar(noLinkMessage) }
    }
}
