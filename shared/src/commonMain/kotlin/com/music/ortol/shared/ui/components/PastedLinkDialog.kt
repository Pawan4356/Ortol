@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.music.ortol.shared.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.music.ortol.shared.api.musicvideo.MusicVideoResolver
import com.music.ortol.shared.download.PastedLinkRequests
import com.music.ortol.shared.download.PastedSong
import com.music.ortol.shared.download.resolvePastedSong
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.action_download
import com.music.ortol.shared.generated.resources.downloaded
import com.music.ortol.shared.generated.resources.paste_link_failed
import com.music.ortol.shared.generated.resources.paste_link_matched
import com.music.ortol.shared.generated.resources.paste_link_title
import com.music.ortol.shared.generated.resources.play
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.ui.icons.OrtolIcons
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.stringResource

private sealed interface PastedLinkUi {
    data object Loading : PastedLinkUi

    data object Failed : PastedLinkUi

    data class Ready(
        val pasted: PastedSong,
    ) : PastedLinkUi
}

/**
 * "Download from link": shows the song a pasted/shared YouTube link points to, with Play and
 * Download. Hosted once at each app's root; opened through [PastedLinkRequests].
 */
@Composable
fun PastedLinkHost(
    musicVideoResolver: MusicVideoResolver?,
    onPlay: (SongItem) -> Unit,
) {
    val videoId by PastedLinkRequests.pendingVideoId.collectAsState()
    val id = videoId ?: return
    var ui by remember(id) { mutableStateOf<PastedLinkUi>(PastedLinkUi.Loading) }
    LaunchedEffect(id) {
        ui =
            try {
                resolvePastedSong(id, musicVideoResolver)?.let(PastedLinkUi::Ready) ?: PastedLinkUi.Failed
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                PastedLinkUi.Failed
            }
    }
    val download = LocalSongDownloader.current
    val song = (ui as? PastedLinkUi.Ready)?.pasted?.song
    val downloaded = song != null && song.id in LocalDownloadedSongIds.current

    AlertDialog(
        onDismissRequest = PastedLinkRequests::clear,
        icon = { Icon(OrtolIcons.Outlined.Download, contentDescription = null) },
        title = { Text(stringResource(Res.string.paste_link_title)) },
        text = {
            when (val state = ui) {
                PastedLinkUi.Loading -> {
                    Box(Modifier.fillMaxWidth().heightIn(min = 72.dp), contentAlignment = Alignment.Center) {
                        ContainedLoadingIndicator()
                    }
                }

                PastedLinkUi.Failed -> {
                    Text(stringResource(Res.string.paste_link_failed))
                }

                is PastedLinkUi.Ready -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        YTListItem(
                            item = state.pasted.song,
                            onClick = {},
                            clickableMetadata = false,
                            contentPadding = PaddingValues(0.dp),
                        )
                        if (state.pasted.matchedFromVideo != null) {
                            Text(
                                stringResource(Res.string.paste_link_matched),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (song != null) download?.invoke(song)
                    PastedLinkRequests.clear()
                },
                enabled = song != null && download != null && !downloaded,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(if (downloaded) Res.string.downloaded else Res.string.action_download))
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    if (song != null) onPlay(song)
                    PastedLinkRequests.clear()
                },
                enabled = song != null,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(Res.string.play))
            }
        },
    )
}
