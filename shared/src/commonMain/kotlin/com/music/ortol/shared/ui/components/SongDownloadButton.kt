@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.music.ortol.shared.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.action_download
import com.music.ortol.shared.generated.resources.downloaded
import com.music.ortol.shared.generated.resources.downloading
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.model.isPodcast
import com.music.ortol.shared.playback.LocalPlayerSession
import com.music.ortol.shared.ui.icons.OrtolIcons
import com.music.ortol.shared.youtube.playback.PlaybackNetworkStateStore
import org.jetbrains.compose.resources.stringResource

/** Starts a download with the platform's download manager; provided at each app's root. */
val LocalSongDownloader = staticCompositionLocalOf<((SongItem) -> Unit)?> { null }

/**
 * Ortol's one-tap download button for streamed songs (search results, player).
 * Hidden once the song is downloaded: the downloaded badge takes over.
 */
@Composable
fun SongDownloadButton(
    song: SongItem,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    val download = LocalSongDownloader.current ?: return
    if (song.isLocal || song.isUnavailable || song.isPodcast) return
    val network by PlaybackNetworkStateStore.state.collectAsState()
    if (!network.connected || song.id in LocalDownloadedSongIds.current) return
    var requested by remember(song.id) { mutableStateOf(false) }
    IconButton(
        onClick = {
            requested = true
            download(song)
        },
        enabled = !requested,
        modifier = modifier,
        shapes = IconButtonDefaults.shapes(),
    ) {
        if (requested) {
            LoadingIndicator(Modifier.size(24.dp))
        } else {
            Icon(OrtolIcons.Outlined.Download, contentDescription = stringResource(Res.string.action_download), tint = tint)
        }
    }
}

/**
 * The player's download toggle for the current song, styled like the other
 * connected player buttons. Null when nothing can be downloaded.
 */
@Composable
fun rememberCurrentSongDownloadAction(): PlayerControlAction? {
    val session = LocalPlayerSession.current ?: return null
    val song by session.currentSong.collectAsState()
    return rememberSongDownloadAction(song)
}

@Composable
fun rememberSongDownloadAction(song: SongItem?): PlayerControlAction? {
    val download = LocalSongDownloader.current ?: return null
    val current = song ?: return null
    if (current.isLocal || current.isUnavailable || current.isPodcast) return null
    val network by PlaybackNetworkStateStore.state.collectAsState()
    var requestedId by remember { mutableStateOf<String?>(null) }
    val downloaded = current.id in LocalDownloadedSongIds.current
    return when {
        downloaded -> {
            PlayerControlAction(
                icon = OrtolIcons.Outlined.OfflinePin,
                contentDescription = stringResource(Res.string.downloaded),
                onClick = {},
                checked = true,
            )
        }

        requestedId == current.id -> {
            PlayerControlAction(
                icon = OrtolIcons.Outlined.Download,
                contentDescription = stringResource(Res.string.downloading),
                onClick = {},
                checked = false,
                enabled = false,
            )
        }

        else -> {
            PlayerControlAction(
                icon = OrtolIcons.Outlined.Download,
                contentDescription = stringResource(Res.string.action_download),
                onClick = {
                    requestedId = current.id
                    download(current)
                },
                checked = false,
                enabled = network.connected,
            )
        }
    }
}
