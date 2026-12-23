package com.music.ortol.shared.ui.components

import com.music.ortol.shared.generated.resources.import_csv_cancelled
import com.music.ortol.shared.generated.resources.import_csv_waiting_network
import com.music.ortol.shared.generated.resources.import_csv_paused
import com.music.ortol.shared.generated.resources.import_csv_resume
import com.music.ortol.shared.generated.resources.pause
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.cancel
import com.music.ortol.shared.generated.resources.close
import com.music.ortol.shared.generated.resources.import_csv_background
import com.music.ortol.shared.generated.resources.import_csv_copied
import com.music.ortol.shared.generated.resources.import_csv_copy
import com.music.ortol.shared.generated.resources.import_csv_done
import com.music.ortol.shared.generated.resources.import_csv_empty
import com.music.ortol.shared.generated.resources.import_csv_failed
import com.music.ortol.shared.generated.resources.import_csv_failed_hint
import com.music.ortol.shared.generated.resources.import_csv_failed_list
import com.music.ortol.shared.generated.resources.import_csv_indicator
import com.music.ortol.shared.generated.resources.import_csv_offline
import com.music.ortol.shared.generated.resources.import_csv_open
import com.music.ortol.shared.generated.resources.import_csv_progress
import com.music.ortol.shared.generated.resources.import_csv_retry
import com.music.ortol.shared.generated.resources.import_csv_title
import com.music.ortol.shared.generated.resources.import_csv_unmatched
import com.music.ortol.shared.playlist.ImportTrack
import com.music.ortol.shared.playlist.PlaylistImportError
import com.music.ortol.shared.playlist.PlaylistImporter
import com.music.ortol.shared.ui.icons.OrtolIcons
import com.music.ortol.shared.ui.utils.setText
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Progress and results of a CSV playlist import. "Run in background" hands it to the title-bar
 * [PlaylistImportIndicator]; it opens again when the import finishes.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlaylistImportDialog(onOpenPlaylist: (String) -> Unit) {
    val state by PlaylistImporter.state.collectAsState()
    val backgrounded by PlaylistImporter.backgrounded.collectAsState()
    val current = state
    LaunchedEffect(Unit) { PlaylistImporter.restore() }
    PopupVisibility(visible = current != null && !backgrounded) {
        val progress = current ?: return@PopupVisibility
        val clipboard = LocalClipboard.current
        val scope = rememberCoroutineScope()
        var copied by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (progress.finished) PlaylistImporter.dismiss() else PlaylistImporter.sendToBackground() },
            modifier = Modifier.widthIn(max = 560.dp),
            title = { Text(stringResource(Res.string.import_csv_title, progress.playlistName)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when {
                        progress.error == PlaylistImportError.EMPTY_FILE -> {
                            Text(stringResource(Res.string.import_csv_empty))
                        }

                        progress.error == PlaylistImportError.OFFLINE -> {
                            Text(stringResource(Res.string.import_csv_offline))
                        }

                        progress.error == PlaylistImportError.FAILED -> {
                            Text(stringResource(Res.string.import_csv_failed))
                        }

                        progress.paused -> {
                            Text(stringResource(Res.string.import_csv_paused, progress.processed, progress.total))
                            LinearWavyProgressIndicator(
                                progress = { progress.progress },
                                modifier = Modifier.fillMaxWidth(),
                                amplitude = { 0f },
                            )
                            if (progress.waitingForNetwork) {
                                Text(
                                    stringResource(Res.string.import_csv_waiting_network),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }

                        !progress.finished -> {
                            Text(stringResource(Res.string.import_csv_progress, progress.processed, progress.total))
                            LinearWavyProgressIndicator(progress = { progress.progress }, modifier = Modifier.fillMaxWidth())
                        }

                        progress.processed < progress.total && progress.failed.isEmpty() -> {
                            Text(
                                stringResource(
                                    Res.string.import_csv_cancelled,
                                    progress.processed,
                                    progress.total,
                                    progress.matched,
                                    progress.playlistName,
                                ),
                            )
                        }

                        else -> {
                            Text(stringResource(Res.string.import_csv_done, progress.matched, progress.total, progress.playlistName))
                        }
                    }
                    if (progress.unmatched.isNotEmpty()) {
                        TrackSection(stringResource(Res.string.import_csv_unmatched, progress.unmatched.size), progress.unmatched)
                    }
                    if (progress.failed.isNotEmpty()) {
                        TrackSection(stringResource(Res.string.import_csv_failed_list, progress.failed.size), progress.failed)
                        if (progress.finished) {
                            Text(
                                stringResource(Res.string.import_csv_failed_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (progress.unmatched.isNotEmpty() || progress.failed.isNotEmpty()) {
                        TextButton(onClick = {
                            scope.launch {
                                clipboard.setText(PlaylistImporter.missingSongsText())
                                copied = true
                            }
                        }) {
                            Icon(OrtolIcons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                stringResource(if (copied) Res.string.import_csv_copied else Res.string.import_csv_copy),
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                when {
                    !progress.finished -> {
                        Row {
                            if (progress.paused) {
                                TextButton(onClick = PlaylistImporter::resume) { Text(stringResource(Res.string.import_csv_resume)) }
                            } else {
                                TextButton(onClick = PlaylistImporter::pause) { Text(stringResource(Res.string.pause)) }
                            }
                            TextButton(onClick = PlaylistImporter::sendToBackground) {
                                Text(stringResource(Res.string.import_csv_background))
                            }
                        }
                    }

                    progress.playlistId != null -> {
                        TextButton(onClick = {
                            val id = progress.playlistId
                            PlaylistImporter.dismiss()
                            onOpenPlaylist(id)
                        }) { Text(stringResource(Res.string.import_csv_open)) }
                    }

                    else -> {
                        TextButton(onClick = PlaylistImporter::dismiss) { Text(stringResource(Res.string.close)) }
                    }
                }
            },
            dismissButton = {
                Row {
                    if (progress.finished && progress.failed.isNotEmpty()) {
                        TextButton(onClick = PlaylistImporter::retryFailed) {
                            Text(stringResource(Res.string.import_csv_retry, progress.failed.size))
                        }
                    }
                    when {
                        !progress.finished -> {
                            TextButton(onClick = PlaylistImporter::cancel) { Text(stringResource(Res.string.cancel)) }
                        }

                        progress.playlistId != null -> {
                            TextButton(onClick = PlaylistImporter::dismiss) { Text(stringResource(Res.string.close)) }
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun TrackSection(
    title: String,
    tracks: List<ImportTrack>,
) {
    Text(title, style = MaterialTheme.typography.titleSmall)
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 180.dp)) {
        items(tracks) { track ->
            Text(
                track.label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Title-bar button for an import running in the background: a wavy ring fills around a playlist
 * icon as songs are matched. Clicking it opens the import dialog again. Shows nothing otherwise.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlaylistImportIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
) {
    val state by PlaylistImporter.state.collectAsState()
    val backgrounded by PlaylistImporter.backgrounded.collectAsState()
    val progress = state?.takeIf { backgrounded && !it.finished } ?: return
    val label = stringResource(Res.string.import_csv_indicator, progress.playlistName, progress.processed, progress.total)
    IconButton(
        onClick = PlaylistImporter::show,
        modifier = modifier.size(size).focusOutline(CircleShape).semantics { contentDescription = label },
        shapes = IconButtonDefaults.shapes(),
    ) {
        Box(contentAlignment = Alignment.Center) {
            WavyCircularProgressIndicator(
                progress = { progress.progress },
                modifier = Modifier.size(size - 6.dp),
                color = if (progress.paused) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary,
                animate = !progress.paused,
            )
            Icon(
                if (progress.paused) OrtolIcons.Rounded.Pause else OrtolIcons.AutoMirrored.Filled.PlaylistAdd,
                contentDescription = null,
                tint = if (progress.paused) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(size * 0.45f),
            )
        }
    }
}
