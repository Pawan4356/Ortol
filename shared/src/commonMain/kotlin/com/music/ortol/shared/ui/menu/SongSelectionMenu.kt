package com.music.ortol.shared.ui.menu

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.add_to_playlist
import com.music.ortol.shared.generated.resources.cancel
import com.music.ortol.shared.generated.resources.deselect_all
import com.music.ortol.shared.generated.resources.dislike_all
import com.music.ortol.shared.generated.resources.like_all
import com.music.ortol.shared.generated.resources.n_selected
import com.music.ortol.shared.generated.resources.play
import com.music.ortol.shared.generated.resources.remove_from_playlist
import com.music.ortol.shared.generated.resources.select_all
import com.music.ortol.shared.generated.resources.shuffle
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.state.SongLikeState
import com.music.ortol.shared.ui.components.PlayerMenuAction
import com.music.ortol.shared.ui.icons.OrtolIcons
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Menu for a multi-selection of songs. Mirrors the Android `SelectionSongMenu` layout:
 * header toggle + play, primary grid (shuffle / add to playlist), then grouped actions.
 * Every action is optional; a null callback hides the entry.
 */
@Composable
fun songSelectionMenuModel(
    songs: List<SongItem>,
    onDismiss: () -> Unit,
    isGuest: Boolean = false,
    downloadState: MediaDownloadState = MediaDownloadState.NOT_DOWNLOADED,
    onPlay: (() -> Unit)? = null,
    onShuffle: (() -> Unit)? = null,
    onPlayNext: (() -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    removeLabel: String? = null,
    onLikeAll: (() -> Unit)? = null,
    additionalActions: List<PlayerMenuAction> = emptyList(),
): MediaMenuModel {
    val playLabel = stringResource(Res.string.play)
    val shuffleLabel = stringResource(Res.string.shuffle)
    val addToPlaylistLabel = stringResource(Res.string.add_to_playlist)
    val likeAllLabel = stringResource(Res.string.like_all)
    val dislikeAllLabel = stringResource(Res.string.dislike_all)
    val removeFromPlaylistLabel = stringResource(Res.string.remove_from_playlist)
    val title = pluralStringResource(Res.plurals.n_selected, songs.size, songs.size)
    val likedSongIds by SongLikeState.likedSongIdsForDisplay.collectAsState(
        remember {
            SongLikeState.likedSongsForDisplay.mapTo(hashSetOf()) { it.id }
        },
    )
    val allLiked = songs.isNotEmpty() && songs.all { it.id.isNotBlank() && it.id in likedSongIds }

    val headerActions =
        listOfNotNull(
            onLikeAll?.let {
                PlayerMenuAction(
                    icon = if (allLiked) OrtolIcons.Filled.Favorite else OrtolIcons.Outlined.FavoriteBorder,
                    title = if (allLiked) dislikeAllLabel else likeAllLabel,
                    selected = allLiked,
                    onClick = it,
                )
            },
            onPlay?.takeUnless { isGuest }?.let {
                action(OrtolIcons.Rounded.PlayArrow, playLabel, onDismiss, it, prominent = true)
            },
        )

    val primaryActions =
        listOfNotNull(
            onShuffle?.takeUnless { isGuest }?.let {
                action(OrtolIcons.Outlined.Shuffle, shuffleLabel, onDismiss, it)
            },
            onAddToPlaylist?.let {
                PlayerMenuAction(OrtolIcons.AutoMirrored.Outlined.PlaylistAdd, addToPlaylistLabel, onClick = it)
            },
        )

    val actionGroups =
        listOf(
            if (isGuest) emptyList() else queueActions(onDismiss, onPlayNext, onAddToQueue),
            listOfNotNull(
                downloadAction(downloadState, 0, false, onDismiss, onDownload),
                onRemove?.let {
                    action(OrtolIcons.Outlined.Delete, removeLabel ?: removeFromPlaylistLabel, onDismiss, it)
                },
            ),
            additionalActions,
        )

    return MediaMenuModel(
        title = title,
        subtitle = null,
        thumbnail = songs.firstOrNull()?.previewThumbnailUrlOrNull(),
        fallbackIcon = OrtolIcons.AutoMirrored.Outlined.QueueMusic,
        headerActions = headerActions,
        primaryActions = primaryActions,
        actionGroups = actionGroups,
    )
}

private fun SongItem.previewThumbnailUrlOrNull(): String? = thumbnail?.takeIf { it.isNotBlank() }

/**
 * Separate menu for the history screen: history entries are not [SongItem]s and only support
 * deletion, so they get their own short menu instead of the song selection menu.
 */
@Composable
fun historySelectionMenuModel(
    count: Int,
    deleteLabel: String,
    allDisplayedSelected: Boolean,
    onDismiss: () -> Unit,
    onToggleDisplayedSelection: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
): MediaMenuModel {
    val toggleSelectionLabel = stringResource(if (allDisplayedSelected) Res.string.deselect_all else Res.string.select_all)
    val cancelLabel = stringResource(Res.string.cancel)
    return MediaMenuModel(
        title = pluralStringResource(Res.plurals.n_selected, count, count),
        subtitle = null,
        thumbnail = null,
        fallbackIcon = OrtolIcons.Outlined.Delete,
        actionGroups =
            listOf(
                listOfNotNull(
                    action(
                        if (allDisplayedSelected) OrtolIcons.Outlined.Close else OrtolIcons.Filled.Check,
                        toggleSelectionLabel,
                        onDismiss,
                        onToggleDisplayedSelection,
                    ),
                    action(OrtolIcons.Outlined.Close, cancelLabel, onDismiss, onCancel),
                    if (count > 0) action(OrtolIcons.Outlined.Delete, deleteLabel, onDismiss, onDelete) else null,
                ),
            ),
    )
}
