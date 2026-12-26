@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.music.ortol.shared.ui.menu

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.action_download
import com.music.ortol.shared.generated.resources.action_like
import com.music.ortol.shared.generated.resources.add_to_library
import com.music.ortol.shared.generated.resources.add_to_playlist
import com.music.ortol.shared.generated.resources.add_to_queue
import com.music.ortol.shared.generated.resources.artists
import com.music.ortol.shared.generated.resources.block_artist
import com.music.ortol.shared.generated.resources.cancel
import com.music.ortol.shared.generated.resources.delete_downloaded_episodes
import com.music.ortol.shared.generated.resources.delete_playlist
import com.music.ortol.shared.generated.resources.details
import com.music.ortol.shared.generated.resources.download_desc
import com.music.ortol.shared.generated.resources.download_remaining_songs
import com.music.ortol.shared.generated.resources.downloading_percent
import com.music.ortol.shared.generated.resources.edit
import com.music.ortol.shared.generated.resources.edit_artist
import com.music.ortol.shared.generated.resources.edit_song_description
import com.music.ortol.shared.generated.resources.export_album
import com.music.ortol.shared.generated.resources.export_playlist
import com.music.ortol.shared.generated.resources.hide_from_home
import com.music.ortol.shared.generated.resources.hide_from_library
import com.music.ortol.shared.generated.resources.hide_from_library_local
import com.music.ortol.shared.generated.resources.monthly_audience_short
import com.music.ortol.shared.generated.resources.move_down
import com.music.ortol.shared.generated.resources.move_up
import com.music.ortol.shared.generated.resources.partly_downloaded
import com.music.ortol.shared.generated.resources.percent_symbol
import com.music.ortol.shared.generated.resources.pin_to_speed_dial
import com.music.ortol.shared.generated.resources.play
import com.music.ortol.shared.generated.resources.play_next
import com.music.ortol.shared.generated.resources.play_oldest_first
import com.music.ortol.shared.generated.resources.remove_all_downloads
import com.music.ortol.shared.generated.resources.remove_download
import com.music.ortol.shared.generated.resources.remove_from_library
import com.music.ortol.shared.generated.resources.remove_from_playlist
import com.music.ortol.shared.generated.resources.remove_from_saved_podcasts
import com.music.ortol.shared.generated.resources.rename
import com.music.ortol.shared.generated.resources.rename_playlist_description
import com.music.ortol.shared.generated.resources.save_podcast
import com.music.ortol.shared.generated.resources.select_songs
import com.music.ortol.shared.generated.resources.share
import com.music.ortol.shared.generated.resources.shuffle
import com.music.ortol.shared.generated.resources.song_details
import com.music.ortol.shared.generated.resources.speed_dial_move_earlier
import com.music.ortol.shared.generated.resources.speed_dial_move_later
import com.music.ortol.shared.generated.resources.subscribe
import com.music.ortol.shared.generated.resources.subscribers
import com.music.ortol.shared.generated.resources.unblock
import com.music.ortol.shared.generated.resources.unlike
import com.music.ortol.shared.generated.resources.unpin_from_speed_dial
import com.music.ortol.shared.generated.resources.unsubscribe
import com.music.ortol.shared.generated.resources.view_artist
import com.music.ortol.shared.generated.resources.view_artists
import com.music.ortol.shared.generated.resources.you
import com.music.ortol.shared.model.AlbumItem
import com.music.ortol.shared.model.ArtistItem
import com.music.ortol.shared.model.ArtistTiny
import com.music.ortol.shared.model.PlaylistItem
import com.music.ortol.shared.model.PodcastItem
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.model.previewAspectRatio
import com.music.ortol.shared.model.previewThumbnailUrl
import com.music.ortol.shared.settings.ArtistNameAliases
import com.music.ortol.shared.settings.HiddenHomeItems
import com.music.ortol.shared.settings.displayName
import com.music.ortol.shared.settings.displayNames
import com.music.ortol.shared.settings.displayTitle
import com.music.ortol.shared.state.SongLibraryState
import com.music.ortol.shared.ui.components.AlertDialog
import com.music.ortol.shared.ui.components.CollectionPreviews
import com.music.ortol.shared.ui.components.Material3MenuGroup
import com.music.ortol.shared.ui.components.Material3MenuItemData
import com.music.ortol.shared.ui.components.PlayerMenuAction
import com.music.ortol.shared.ui.components.PopupVisibility
import com.music.ortol.shared.ui.components.isInLibraryAsState
import com.music.ortol.shared.ui.icons.OrtolIcons
import com.music.ortol.shared.ui.utils.verticalScrollWithDrag
import com.music.ortol.shared.utils.monthlyAudienceText
import com.music.ortol.shared.utils.parseAudienceCount
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

enum class MediaDownloadState {
    NOT_DOWNLOADED,
    DOWNLOADING,
    DOWNLOADED,
}

data class MediaMenuModel(
    val title: String,
    val subtitle: String?,
    val thumbnail: String?,
    val thumbnailAspectRatio: Float = 1f,
    val fallbackIcon: ImageVector? = null,
    val isExplicit: Boolean = false,
    val subtitleLinks: AnnotatedString? = null,
    val artistId: String? = null,
    val description: String? = null,
    val headerActions: List<PlayerMenuAction> = emptyList(),
    val primaryActions: List<PlayerMenuAction> = emptyList(),
    val actionGroups: List<List<PlayerMenuAction>> = emptyList(),
)

@Composable
fun artistNavigationMenuAction(
    songArtists: List<ArtistTiny>,
    onGoToArtist: ((String) -> Unit)?,
    onDismiss: () -> Unit,
): PlayerMenuAction? {
    val viewArtistLabel = stringResource(Res.string.view_artist)
    val viewArtistsLabel = stringResource(Res.string.view_artists)
    val artistsLabel = stringResource(Res.string.artists)
    val artists = songArtists.filter { !it.id.isNullOrBlank() }.distinctBy { it.id }
    var choosingArtist by remember(artists) { mutableStateOf(false) }
    PopupVisibility(visible = choosingArtist && onGoToArtist != null) {
        AlertDialog(
            onDismissRequest = { choosingArtist = false },
            title = { Text(artistsLabel) },
            text = {
                Column(Modifier.verticalScrollWithDrag(rememberScrollState())) {
                    Material3MenuGroup(
                        artists.map { artist ->
                            Material3MenuItemData(
                                title = { Text(artist.displayName) },
                                onClick = {
                                    choosingArtist = false
                                    CollectionPreviews.record(artist)
                                    onGoToArtist?.invoke(requireNotNull(artist.id))
                                    onDismiss()
                                },
                            )
                        },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { choosingArtist = false },
                    shapes = ButtonDefaults.shapes(),
                ) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }

    if (onGoToArtist == null || artists.isEmpty()) return null
    return PlayerMenuAction(
        OrtolIcons.Outlined.Person,
        if (artists.size > 1) viewArtistsLabel else viewArtistLabel,
        description = artists.displayNames(),
        onClick = {
            if (artists.size == 1) {
                CollectionPreviews.record(artists.single())
                onGoToArtist(requireNotNull(artists.single().id))
                onDismiss()
            } else {
                choosingArtist = true
            }
        },
    )
}

@Composable
fun songMediaMenuModel(
    song: SongItem,
    onDismiss: () -> Unit,
    isLiked: Boolean = false,
    isDisliked: Boolean = false,
    isPinned: Boolean = false,
    downloadState: MediaDownloadState = MediaDownloadState.NOT_DOWNLOADED,
    downloadProgress: Int = 0,
    onPlay: (() -> Unit)? = null,
    onLike: (() -> Unit)? = null,
    onDislike: (() -> Unit)? = null,
    onStartRadio: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onAltShare: (() -> Unit)? = null,
    onPlayNext: (() -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null,
    onTogglePin: (() -> Unit)? = null,
    pinMoves: SpeedDialPinMoves = SpeedDialPinMoves(),
    onDownload: (() -> Unit)? = null,
    onBlockArtist: (() -> Unit)? = null,
    onHideFromLibrary: (() -> Unit)? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    removeLabel: String? = null,
    onEdit: (() -> Unit)? = null,
    onGoToArtist: ((String) -> Unit)? = null,
    onGoToAlbum: (() -> Unit)? = null,
    additionalActions: List<PlayerMenuAction> = emptyList(),
    onShowDetails: (() -> Unit)? = null,
    isPlayerMenu: Boolean = false,
    entryActions: List<PlayerMenuAction> = emptyList(),
    showLibraryAction: Boolean = true,
    isQueueEntry: Boolean = false,
): MediaMenuModel {
    val unlikeLabel = stringResource(Res.string.unlike)
    val libraryAction =
        if (showLibraryAction && SongLibraryState.canToggle(song)) {
            val inLibrary = SongLibraryState.isInLibraryAsState(song)
            action(
                if (inLibrary) OrtolIcons.Outlined.LibraryMusic else OrtolIcons.Outlined.LibraryAdd,
                stringResource(if (inLibrary) Res.string.remove_from_library else Res.string.add_to_library),
                onDismiss,
                { SongLibraryState.toggle(song) },
            )
        } else {
            null
        }
    val likeLabel = stringResource(Res.string.action_like)
    val playLabel = stringResource(Res.string.play)
    val moveUpLabel = stringResource(Res.string.move_up)
    val moveDownLabel = stringResource(Res.string.move_down)
    val removeFromPlaylistLabel = stringResource(Res.string.remove_from_playlist)
    val editLabel = stringResource(Res.string.edit)
    val editDesc = stringResource(Res.string.edit_song_description)
    val navigation = songMenuNavigation(song)
    val artistAction = artistNavigationMenuAction(navigation.artists, onGoToArtist, onDismiss)
    val download =
        downloadAction(downloadState, downloadProgress, false, onDismiss, onDownload)?.let {
            it.copy(enabled = it.enabled && (!song.isUnavailable || downloadState == MediaDownloadState.DOWNLOADED))
        }

    val headerActions =
        listOfNotNull(
            onLike?.let {
                PlayerMenuAction(
                    icon = if (isLiked) OrtolIcons.Filled.Favorite else OrtolIcons.Outlined.FavoriteBorder,
                    title = if (isLiked) unlikeLabel else likeLabel,
                    selected = isLiked,
                    onClick = it,
                )
            },
            onPlay?.let {
                action(
                    OrtolIcons.Rounded.PlayArrow,
                    playLabel,
                    onDismiss,
                    it,
                    prominent = true,
                ).copy(enabled = !song.isUnavailable)
            },
        )

    val primaryActions =
        songPrimaryActions(
            playbackEnabled = !song.isUnavailable,
            onDismiss = onDismiss,
            onStartRadio = onStartRadio,
            onAddToPlaylist = onAddToPlaylist,
            onShare = onShare,
            onAltShare = onAltShare,
        )

    val detailsAction =
        onShowDetails?.let {
            PlayerMenuAction(
                OrtolIcons.Outlined.Info,
                stringResource(if (isPlayerMenu) Res.string.song_details else Res.string.details),
                onClick = it,
            )
        }
    val actionGroups =
        songMenuActionGroups(
            isPlayerMenu = isPlayerMenu,
            queue =
                // A song already in the queue: "Add to queue" would only add a second copy of it.
                queueActions(onDismiss, onPlayNext, onAddToQueue.takeUnless { isQueueEntry })
                    .map { it.copy(enabled = it.enabled && !song.isUnavailable) },
            removal =
                entryActions +
                    listOfNotNull(
                        onMoveUp?.let {
                            action(OrtolIcons.Outlined.KeyboardArrowUp, moveUpLabel, onDismiss, it)
                        },
                        onMoveDown?.let {
                            action(OrtolIcons.Outlined.KeyboardArrowDown, moveDownLabel, onDismiss, it)
                        },
                        onRemove?.let {
                            action(
                                OrtolIcons.Outlined.Delete,
                                removeLabel ?: removeFromPlaylistLabel,
                                onDismiss,
                                it,
                            )
                        },
                    ),
            library =
                listOfNotNull(
                    // Download leads the group in every song menu, as it does in the player's menu.
                    download,
                    pinAction(isPinned, onDismiss, onTogglePin),
                    *pinMoveActions(onDismiss, pinMoves),
                    libraryAction,
                    // "Hide" only where the song cannot simply be removed from the library.
                    hideAction(onDismiss, onHideFromLibrary.takeIf { libraryAction == null }),
                    dislikeMenuAction(isDisliked, onDismiss, onDislike),
                    blockArtistMenuAction(onDismiss, onBlockArtist),
                    onEdit?.let {
                        PlayerMenuAction(
                            OrtolIcons.Outlined.Edit,
                            editLabel,
                            editDesc,
                            onClick = it,
                        )
                    },
                ),
            navigation =
                buildList {
                    artistAction?.let(::add)
                    albumNavigationMenuAction(
                        onDismiss,
                        onGoToAlbum.takeIf { navigation.albumId != null },
                        isPodcast = song.podcastId != null,
                    )?.let(::add)
                    if (isPlayerMenu) detailsAction?.let(::add)
                },
            additional = listOfNotNull(detailsAction.takeUnless { isPlayerMenu }) + additionalActions,
        )

    return MediaMenuModel(
        title = song.title,
        subtitle = song.artists.displayNames(),
        subtitleLinks =
            artistLinksText(
                song.artists,
                onGoToArtist?.let { go ->
                    { id ->
                        go(id)
                        onDismiss()
                    }
                },
            ),
        thumbnail = song.previewThumbnailUrl,
        thumbnailAspectRatio = song.previewAspectRatio,
        isExplicit = song.isExplicit,
        headerActions = headerActions,
        primaryActions = primaryActions,
        actionGroups = actionGroups,
    )
}

internal data class SongMenuNavigation(
    val artists: List<ArtistTiny>,
    val albumId: String?,
)

internal fun songMenuNavigation(song: SongItem): SongMenuNavigation =
    SongMenuNavigation(
        artists = song.artists.filter { !it.id.isNullOrBlank() }.distinctBy { it.id },
        albumId = song.album?.id?.takeIf(String::isNotBlank),
    )

internal fun <T> songMenuActionGroups(
    queue: List<T>,
    removal: List<T>,
    library: List<T>,
    navigation: List<T>,
    additional: List<T>,
    isPlayerMenu: Boolean,
): List<List<T>> =
    if (isPlayerMenu) listOf(queue, removal, navigation, library, additional) else listOf(queue, removal, library, navigation, additional)

@Composable
fun albumMediaMenuModel(
    album: AlbumItem,
    onDismiss: () -> Unit,
    isFavorite: Boolean = false,
    onFavorite: (() -> Unit)? = null,
    isPinned: Boolean = false,
    downloadState: MediaDownloadState = MediaDownloadState.NOT_DOWNLOADED,
    downloadProgress: Int = 0,
    onPlay: (() -> Unit)? = null,
    onShuffle: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onPlayNext: (() -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onTogglePin: (() -> Unit)? = null,
    pinMoves: SpeedDialPinMoves = SpeedDialPinMoves(),
    onDownload: (() -> Unit)? = null,
    onBlockArtist: (() -> Unit)? = null,
    onHideFromLibrary: (() -> Unit)? = null,
    onExport: (() -> Unit)? = null,
    onGoToArtist: ((String) -> Unit)? = null,
    additionalActions: List<PlayerMenuAction> = emptyList(),
): MediaMenuModel {
    val addToPlaylistLabel = stringResource(Res.string.add_to_playlist)
    val exportAlbumLabel = stringResource(Res.string.export_album)
    val viewArtistLabel = stringResource(Res.string.view_artist)

    return collectionMediaMenuModel(
        title = album.title,
        subtitle = album.artists.displayNames(),
        subtitleLinks =
            artistLinksText(
                album.artists,
                onGoToArtist?.let { go ->
                    { id ->
                        go(id)
                        onDismiss()
                    }
                },
            ),
        thumbnail = album.thumbnail,
        onDismiss = onDismiss,
        isPinned = isPinned,
        downloadState = downloadState,
        downloadProgress = downloadProgress,
        onPlay = onPlay,
        onShuffle = onShuffle,
        onShare = onShare,
        onPlayNext = onPlayNext,
        onAddToQueue = onAddToQueue,
        onTogglePin = onTogglePin,
        pinMoves = pinMoves,
        onDownload = onDownload,
        onHideFromLibrary = onHideFromLibrary,
        downloadIsPodcast = false,
        extraLibraryAction = collectionLibraryAction(isFavorite, onFavorite, onDismiss),
        trailingGroups =
            listOf(
                listOfNotNull(
                    onAddToPlaylist?.let {
                        action(
                            OrtolIcons.AutoMirrored.Outlined.PlaylistAdd,
                            addToPlaylistLabel,
                            onDismiss,
                            it,
                        )
                    },
                ),
                listOfNotNull(
                    onExport?.let {
                        action(OrtolIcons.Outlined.Share, exportAlbumLabel, onDismiss, it)
                    },
                ),
                if (onGoToArtist == null) {
                    emptyList()
                } else {
                    album.artists.mapNotNull { artist ->
                        artist.id?.let { artistId ->
                            action(
                                OrtolIcons.Outlined.Person,
                                viewArtistLabel,
                                onDismiss,
                                description = artist.displayName,
                                onClick = {
                                    CollectionPreviews.record(artist)
                                    onGoToArtist(artistId)
                                },
                            )
                        }
                    }
                },
                additionalActions,
            ),
    )
}

@Composable
fun artistMediaMenuModel(
    artist: ArtistItem,
    onDismiss: () -> Unit,
    isPinned: Boolean = false,
    isBlocked: Boolean = false,
    isSubscribed: Boolean? = null,
    onPlay: (() -> Unit)? = null,
    onShuffle: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onPlayNext: (() -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null,
    onTogglePin: (() -> Unit)? = null,
    pinMoves: SpeedDialPinMoves = SpeedDialPinMoves(),
    onBlock: (() -> Unit)? = null,
    onToggleSubscription: (() -> Unit)? = null,
    onHideFromLibrary: (() -> Unit)? = null,
    additionalActions: List<PlayerMenuAction> = emptyList(),
): MediaMenuModel {
    val unblockLabel = stringResource(Res.string.unblock)
    val blockArtistLabel = stringResource(Res.string.block_artist)
    var editingAlias by remember(artist.id) { mutableStateOf(false) }
    PopupVisibility(visible = editingAlias) {
        ArtistNameAliasDialog(artist, onDismiss = { editingAlias = false })
    }
    val editArtistLabel = stringResource(Res.string.edit_artist)
    val unsubscribeLabel = stringResource(Res.string.unsubscribe)
    val subscribeLabel = stringResource(Res.string.subscribe)

    return MediaMenuModel(
        title = artist.displayTitle,
        subtitle =
            monthlyAudienceText(artist.monthlyListeners, stringResource(Res.string.monthly_audience_short))
                ?: parseAudienceCount(artist.subscribers)?.withLabel { "${stringResource(Res.string.subscribers)}: $it" },
        thumbnail = artist.thumbnail,
        fallbackIcon = OrtolIcons.Outlined.AccountCircle,
        artistId = artist.id,
        description = artist.description,
        primaryActions = primaryActions(onDismiss, onPlay, onShuffle, onShare),
        actionGroups =
            listOf(
                queueActions(onDismiss, onPlayNext, onAddToQueue),
                listOfNotNull(
                    pinAction(isPinned, onDismiss, onTogglePin),
                    *pinMoveActions(onDismiss, pinMoves),
                    onBlock?.let {
                        action(
                            if (isBlocked) OrtolIcons.Filled.Remove else OrtolIcons.Outlined.Block,
                            if (isBlocked) unblockLabel else blockArtistLabel,
                            onDismiss,
                            it,
                        )
                    },
                    PlayerMenuAction(OrtolIcons.Outlined.Edit, editArtistLabel, onClick = { editingAlias = true }),
                    onToggleSubscription?.let {
                        action(
                            if (isSubscribed == true) OrtolIcons.Outlined.NotificationsNone else OrtolIcons.Outlined.AddAlert,
                            if (isSubscribed == true) unsubscribeLabel else subscribeLabel,
                            onDismiss,
                            it,
                        )
                    },
                    hideAction(onDismiss, { HiddenHomeItems.hide(artist) }, stringResource(Res.string.hide_from_home)),
                    hideAction(onDismiss, onHideFromLibrary),
                ),
                additionalActions,
            ),
    )
}

@Composable
fun playlistMediaMenuModel(
    playlist: PlaylistItem,
    onDismiss: () -> Unit,
    isFavorite: Boolean = false,
    onFavorite: (() -> Unit)? = null,
    fallbackIcon: ImageVector? = null,
    isPinned: Boolean = false,
    showPinAction: Boolean = true,
    downloadState: MediaDownloadState = MediaDownloadState.NOT_DOWNLOADED,
    downloadProgress: Int = 0,
    downloadRemaining: Int = 0,
    onPlay: (() -> Unit)? = null,
    onShuffle: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onPlayNext: (() -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null,
    onTogglePin: (() -> Unit)? = null,
    pinMoves: SpeedDialPinMoves = SpeedDialPinMoves(),
    onDownload: (() -> Unit)? = null,
    onHideFromLibrary: (() -> Unit)? = null,
    hideFromLibraryLabel: String? = null,
    onExport: (() -> Unit)? = null,
    onSelect: (() -> Unit)? = null,
    onRename: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    additionalActions: List<PlayerMenuAction> = emptyList(),
): MediaMenuModel {
    val exportPlaylistLabel = stringResource(Res.string.export_playlist)
    val syncPlaylistAction = rememberPlaylistSyncAction(playlist, onDismiss)
    val librarySyncActions = rememberLibrarySyncPlaylistActions(playlist, onDismiss)
    val selectSongsLabel = stringResource(Res.string.select_songs)
    val renameLabel = stringResource(Res.string.rename)
    val renameDesc = stringResource(Res.string.rename_playlist_description)
    val deletePlaylistLabel = stringResource(Res.string.delete_playlist)
    val removeFromLibraryLabel = stringResource(Res.string.remove_from_library)

    return collectionMediaMenuModel(
        title = playlist.title,
        subtitle = if (playlist.isLocal) stringResource(Res.string.you) else playlist.author?.let { ArtistNameAliases.resolve(null, it) },
        thumbnail = playlist.thumbnail,
        fallbackIcon = fallbackIcon,
        onDismiss = onDismiss,
        isPinned = isPinned,
        downloadState = downloadState,
        downloadProgress = downloadProgress,
        onPlay = onPlay,
        onShuffle = onShuffle,
        onShare = onShare,
        onPlayNext = onPlayNext,
        onAddToQueue = onAddToQueue,
        onTogglePin = onTogglePin.takeIf { showPinAction },
        pinMoves = if (showPinAction) pinMoves else SpeedDialPinMoves(),
        onDownload = onDownload,
        onHideFromLibrary = onHideFromLibrary,
        hideFromLibraryLabel = hideFromLibraryLabel ?: stringResource(Res.string.hide_from_library_local),
        removeDownloadLabel =
            if (playlist.id == "auto:downloaded") stringResource(Res.string.remove_all_downloads) else null,
        downloadIsPodcast = false,
        downloadRemaining = downloadRemaining,
        extraLibraryAction = collectionLibraryAction(isFavorite, onFavorite, onDismiss),
        trailingGroups =
            listOf(
                listOfNotNull(
                    onExport?.let {
                        action(OrtolIcons.Outlined.Share, exportPlaylistLabel, onDismiss, it)
                    },
                    syncPlaylistAction,
                ) + librarySyncActions,
                listOfNotNull(
                    onSelect?.let {
                        action(OrtolIcons.Outlined.LibraryMusic, selectSongsLabel, onDismiss, it)
                    },
                    onRename?.let {
                        action(
                            OrtolIcons.Outlined.Edit,
                            renameLabel,
                            onDismiss,
                            it,
                            renameDesc,
                        )
                    },
                    onDelete?.takeIf { onFavorite == null || playlist.isLocal || playlist.isEditable }?.let {
                        action(
                            OrtolIcons.Outlined.Delete,
                            if (playlist.isLocal || playlist.isEditable) {
                                deletePlaylistLabel
                            } else {
                                removeFromLibraryLabel
                            },
                            onDismiss,
                            it,
                        )
                    },
                ),
                additionalActions,
            ),
    )
}

@Composable
fun podcastMediaMenuModel(
    podcast: PodcastItem,
    onDismiss: () -> Unit,
    isPinned: Boolean = false,
    isSaved: Boolean? = null,
    downloadState: MediaDownloadState = MediaDownloadState.NOT_DOWNLOADED,
    downloadProgress: Int = 0,
    onPlay: (() -> Unit)? = null,
    onShuffle: (() -> Unit)? = null,
    onPlayOldestFirst: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onPlayNext: (() -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null,
    onTogglePin: (() -> Unit)? = null,
    pinMoves: SpeedDialPinMoves = SpeedDialPinMoves(),
    onToggleSaved: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
    onRemoveFromLibrary: (() -> Unit)? = null,
    additionalActions: List<PlayerMenuAction> = emptyList(),
): MediaMenuModel {
    val removeFromSavedPodcastsLabel = stringResource(Res.string.remove_from_saved_podcasts)
    val savePodcastLabel = stringResource(Res.string.save_podcast)
    val playOldestFirstLabel = stringResource(Res.string.play_oldest_first)

    return collectionMediaMenuModel(
        title = podcast.title,
        subtitle = podcast.author?.let { ArtistNameAliases.resolve(podcast.channelId, it) },
        thumbnail = podcast.thumbnail,
        onDismiss = onDismiss,
        isPinned = isPinned,
        downloadState = downloadState,
        downloadProgress = downloadProgress,
        onPlay = onPlay,
        onShuffle = onShuffle,
        onShare = onShare,
        onPlayNext = onPlayNext,
        onAddToQueue = onAddToQueue,
        onTogglePin = onTogglePin,
        pinMoves = pinMoves,
        onDownload = onDownload,
        onHideFromLibrary = onRemoveFromLibrary,
        downloadIsPodcast = true,
        extraPrimaryAction = onPlayOldestFirst?.let { action(OrtolIcons.Outlined.History, playOldestFirstLabel, onDismiss, it) },
        extraLibraryAction =
            onToggleSaved?.let {
                action(
                    OrtolIcons.Outlined.LibraryAdd,
                    if (isSaved == true) removeFromSavedPodcastsLabel else savePodcastLabel,
                    onDismiss,
                    it,
                )
            },
        trailingGroups =
            listOf(
                listOfNotNull(hideAction(onDismiss, { HiddenHomeItems.hide(podcast) }, stringResource(Res.string.hide_from_home))),
                additionalActions,
            ),
    )
}

@Composable
private fun collectionMediaMenuModel(
    title: String,
    subtitle: String?,
    thumbnail: String?,
    fallbackIcon: ImageVector? = null,
    subtitleLinks: AnnotatedString? = null,
    onDismiss: () -> Unit,
    isPinned: Boolean,
    downloadState: MediaDownloadState,
    downloadProgress: Int,
    onPlay: (() -> Unit)?,
    onShuffle: (() -> Unit)?,
    onShare: (() -> Unit)?,
    onPlayNext: (() -> Unit)?,
    onAddToQueue: (() -> Unit)?,
    onTogglePin: (() -> Unit)?,
    pinMoves: SpeedDialPinMoves,
    onDownload: (() -> Unit)?,
    onHideFromLibrary: (() -> Unit)?,
    hideFromLibraryLabel: String? = null,
    downloadIsPodcast: Boolean,
    removeDownloadLabel: String? = null,
    downloadRemaining: Int = 0,
    extraPrimaryAction: PlayerMenuAction? = null,
    extraLibraryAction: PlayerMenuAction? = null,
    trailingGroups: List<List<PlayerMenuAction>>,
): MediaMenuModel {
    val playLabel = stringResource(Res.string.play)
    val shuffleLabel = stringResource(Res.string.shuffle)
    val shareLabel = stringResource(Res.string.share)

    return MediaMenuModel(
        title = title,
        subtitle = subtitle,
        subtitleLinks = subtitleLinks,
        thumbnail = thumbnail,
        fallbackIcon = fallbackIcon,
        headerActions =
            listOfNotNull(
                onPlay?.let {
                    action(
                        OrtolIcons.Filled.PlayArrow,
                        playLabel,
                        onDismiss,
                        it,
                        prominent = true,
                    )
                },
            ),
        primaryActions =
            listOfNotNull(
                onShuffle?.let { action(OrtolIcons.Rounded.Shuffle, shuffleLabel, onDismiss, it) },
                extraPrimaryAction,
                onShare?.let { action(OrtolIcons.Outlined.Share, shareLabel, onDismiss, it) },
            ),
        actionGroups =
            listOf(
                queueActions(onDismiss, onPlayNext, onAddToQueue),
                listOfNotNull(
                    pinAction(isPinned, onDismiss, onTogglePin),
                    *pinMoveActions(onDismiss, pinMoves),
                    extraLibraryAction,
                    hideAction(onDismiss, onHideFromLibrary, hideFromLibraryLabel),
                    downloadAction(
                        downloadState,
                        downloadProgress,
                        downloadIsPodcast,
                        onDismiss,
                        onDownload,
                        removeDownloadLabel,
                        downloadRemaining,
                    ),
                ),
            ) + trailingGroups,
    )
}

@Composable
private fun primaryActions(
    onDismiss: () -> Unit,
    onPlay: (() -> Unit)?,
    onShuffle: (() -> Unit)?,
    onShare: (() -> Unit)?,
    onAltShare: (() -> Unit)? = null,
): List<PlayerMenuAction> {
    val playLabel = stringResource(Res.string.play)
    val shuffleLabel = stringResource(Res.string.shuffle)
    val shareLabel = stringResource(Res.string.share)
    return listOfNotNull(
        onPlay?.let { action(OrtolIcons.Rounded.PlayArrow, playLabel, onDismiss, it) },
        onShuffle?.let { action(OrtolIcons.Rounded.Shuffle, shuffleLabel, onDismiss, it) },
        onShare?.let {
            action(
                icon = OrtolIcons.Outlined.Share,
                title = shareLabel,
                onDismiss = onDismiss,
                onClick = it,
                onLongClick = onAltShare,
            )
        },
    )
}

@Composable
internal fun queueActions(
    onDismiss: () -> Unit,
    onPlayNext: (() -> Unit)?,
    onAddToQueue: (() -> Unit)?,
): List<PlayerMenuAction> {
    val playNextLabel = stringResource(Res.string.play_next)
    val addToQueueLabel = stringResource(Res.string.add_to_queue)

    return listOfNotNull(
        onPlayNext?.let {
            action(
                OrtolIcons.AutoMirrored.Filled.PlaylistPlay,
                playNextLabel,
                onDismiss,
                it,
            )
        },
        onAddToQueue?.let {
            action(
                OrtolIcons.AutoMirrored.Outlined.QueueMusic,
                addToQueueLabel,
                onDismiss,
                it,
            )
        },
    )
}

@Composable
internal fun pinAction(
    isPinned: Boolean,
    onDismiss: () -> Unit,
    onTogglePin: (() -> Unit)?,
): PlayerMenuAction? {
    val unpinLabel = stringResource(Res.string.unpin_from_speed_dial)
    val pinLabel = stringResource(Res.string.pin_to_speed_dial)
    return onTogglePin?.let {
        action(
            if (isPinned) OrtolIcons.Outlined.KeepOff else OrtolIcons.Filled.PushPin,
            if (isPinned) unpinLabel else pinLabel,
            onDismiss,
            it,
        )
    }
}

@Composable
private fun pinMoveActions(
    onDismiss: () -> Unit,
    moves: SpeedDialPinMoves,
): Array<PlayerMenuAction> {
    val earlierLabel = stringResource(Res.string.speed_dial_move_earlier)
    val laterLabel = stringResource(Res.string.speed_dial_move_later)
    return listOfNotNull(
        moves.earlier?.let { action(OrtolIcons.AutoMirrored.Filled.ArrowBack, earlierLabel, onDismiss, it) },
        moves.later?.let { action(OrtolIcons.AutoMirrored.Filled.ArrowForward, laterLabel, onDismiss, it) },
    ).toTypedArray()
}

@Composable
private fun hideAction(
    onDismiss: () -> Unit,
    onHide: (() -> Unit)?,
    label: String? = null,
): PlayerMenuAction? {
    val hideLabel = stringResource(Res.string.hide_from_library)
    return onHide?.let {
        action(OrtolIcons.Filled.VisibilityOff, label ?: hideLabel, onDismiss, it)
    }
}

@Composable
internal fun downloadAction(
    state: MediaDownloadState,
    progress: Int,
    isPodcast: Boolean,
    onDismiss: () -> Unit,
    onDownload: (() -> Unit)?,
    removeDownloadLabel: String? = null,
    remaining: Int = 0,
): PlayerMenuAction? {
    val downloadActionLabel =
        if (remaining > 0) {
            pluralStringResource(Res.plurals.download_remaining_songs, remaining, remaining)
        } else {
            stringResource(Res.string.action_download)
        }
    val downloadDescLabel = stringResource(Res.string.download_desc)
    val downloadingPercentLabel =
        stringResource(
            Res.string.downloading_percent,
            progress.coerceIn(0, 100),
            stringResource(Res.string.percent_symbol),
        )
    val removeLabel = removeDownloadLabel ?: stringResource(Res.string.remove_download)
    val deleteEpisodesLabel = stringResource(Res.string.delete_downloaded_episodes)
    val partlyDownloadedLabel = stringResource(Res.string.partly_downloaded)

    return onDownload?.let {
        when (state) {
            MediaDownloadState.NOT_DOWNLOADED -> {
                action(
                    OrtolIcons.Outlined.Download,
                    downloadActionLabel,
                    onDismiss,
                    it,
                    if (remaining > 0) partlyDownloadedLabel else downloadDescLabel,
                )
            }

            MediaDownloadState.DOWNLOADING -> {
                PlayerMenuAction(
                    OrtolIcons.Outlined.Download,
                    downloadingPercentLabel,
                    enabled = false,
                ) {}
            }

            MediaDownloadState.DOWNLOADED -> {
                action(
                    OrtolIcons.Outlined.OfflinePin,
                    removeLabel,
                    onDismiss,
                    it,
                    if (isPodcast) deleteEpisodesLabel else null,
                )
            }
        }
    }
}

internal fun action(
    icon: ImageVector,
    title: String,
    onDismiss: () -> Unit,
    onClick: () -> Unit,
    description: String? = null,
    selected: Boolean? = null,
    prominent: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) = PlayerMenuAction(
    icon = icon,
    title = title,
    description = description,
    selected = selected,
    prominent = prominent,
    onClick = {
        onClick()
        onDismiss()
    },
    onLongClick =
        onLongClick?.let {
            {
                it()
                onDismiss()
            }
        },
)

@Composable
private fun collectionLibraryAction(
    isFavorite: Boolean,
    onFavorite: (() -> Unit)?,
    onDismiss: () -> Unit,
): PlayerMenuAction? {
    val label = stringResource(if (isFavorite) Res.string.remove_from_library else Res.string.action_like)
    return onFavorite?.let {
        action(
            if (isFavorite) OrtolIcons.Filled.Favorite else OrtolIcons.Outlined.FavoriteBorder,
            label,
            onDismiss,
            it,
        )
    }
}
