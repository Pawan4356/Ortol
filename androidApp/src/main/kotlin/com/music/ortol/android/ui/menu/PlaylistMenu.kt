package com.music.ortol.android.ui.menu

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import com.music.ortol.android.playback.SongDownloadManager
import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.stop_downloading
import com.music.ortol.shared.model.PlaylistItem
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.ui.components.PlayerMenuAction
import com.music.ortol.shared.ui.components.localizedBuiltinPlaylist
import com.music.ortol.shared.ui.icons.OrtolIcons
import com.music.ortol.shared.ui.menu.MediaDownloadState
import com.music.ortol.shared.ui.menu.MediaMenuSheetContent
import com.music.ortol.shared.ui.menu.loadMediaItemSongs
import com.music.ortol.shared.ui.menu.playlistMediaMenuModel
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

@Composable
fun PlaylistMenu(
    playlist: PlaylistItem,
    onDismiss: () -> Unit,
    isFavorite: Boolean = false,
    onFavorite: (() -> Unit)? = null,
    onPlay: (() -> Unit)? = null,
    onShuffle: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
    onPlayNext: (() -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null,
    onRename: (() -> Unit)? = null,
    additionalActions: List<PlayerMenuAction> = emptyList(),
    onDelete: (() -> Unit)? = null,
    onHideFromLibrary: (() -> Unit)? = null,
    onExport: (() -> Unit)? = null,
    fallbackIcon: ImageVector? = null,
    loadSongs: suspend () -> List<SongItem> = { loadMediaItemSongs(playlist) },
    showSpeedDialAction: Boolean = true,
    hideFromLibraryLabel: String? = null,
) {
    val playlist = localizedBuiltinPlaylist(playlist)
    val download = rememberMediaDownloadAction(playlist, onDismiss, onDownload, loadSongs)
    val downloadManager: SongDownloadManager = koinInject()
    val stopDownload =
        if (!download.isDownloaded && downloadManager.isTrackingPlaylist(playlist.id)) {
            PlayerMenuAction(OrtolIcons.Default.Close, stringResource(Res.string.stop_downloading)) {
                downloadManager.stopTrackingPlaylist(playlist.id)
                onDismiss()
            }
        } else {
            null
        }
    val pin = rememberSpeedDialToggle(playlist)
    val database: MusicDatabase = koinInject()
    val downloadRemaining by remember(playlist.id) {
        database.dao().playlistDownloadRemaining(playlist.id.removePrefix("VL"))
    }.collectAsState(initial = 0)
    val model =
        playlistMediaMenuModel(
            playlist = playlist,
            isFavorite = isFavorite,
            onFavorite = onFavorite,
            onDismiss = { if (!download.isConfirming()) onDismiss() },
            fallbackIcon = fallbackIcon,
            isPinned = pin.isPinned,
            showPinAction = showSpeedDialAction,
            downloadState = if (download.isDownloaded) MediaDownloadState.DOWNLOADED else MediaDownloadState.NOT_DOWNLOADED,
            downloadRemaining = if (download.isDownloaded) 0 else downloadRemaining ?: 0,
            onPlay = onPlay,
            onShuffle = onShuffle,
            onShare = onShare.takeUnless { playlist.isLocal || playlist.id.startsWith("auto:") },
            onPlayNext = onPlayNext,
            onAddToQueue = onAddToQueue,
            onTogglePin = pin.toggle,
            pinMoves = pin.moves,
            onDownload = download.invoke,
            onHideFromLibrary = onHideFromLibrary,
            hideFromLibraryLabel = hideFromLibraryLabel,
            onExport = onExport,
            onRename = onRename,
            additionalActions = listOfNotNull(stopDownload) + additionalActions,
            onDelete = onDelete,
        )
    MediaMenuBottomSheet(model = model, onDismissRequest = onDismiss, canDismiss = { !download.isConfirming() }) {
        MediaMenuSheetContent(model)
    }
    download.confirmationDialog(onDismiss)
}
