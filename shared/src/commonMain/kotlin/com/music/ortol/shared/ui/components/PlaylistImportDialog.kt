package com.music.ortol.shared.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.cancel
import com.music.ortol.shared.generated.resources.close
import com.music.ortol.shared.generated.resources.import_csv_background
import com.music.ortol.shared.generated.resources.import_csv_done
import com.music.ortol.shared.generated.resources.import_csv_empty
import com.music.ortol.shared.generated.resources.import_csv_failed
import com.music.ortol.shared.generated.resources.import_csv_offline
import com.music.ortol.shared.generated.resources.import_csv_open
import com.music.ortol.shared.generated.resources.import_csv_progress
import com.music.ortol.shared.generated.resources.import_csv_title
import com.music.ortol.shared.generated.resources.import_csv_unmatched
import com.music.ortol.shared.playlist.PlaylistImportError
import com.music.ortol.shared.playlist.PlaylistImporter
import org.jetbrains.compose.resources.stringResource

/**
 * Progress and results of a CSV playlist import. "Run in background" hides it while the import
 * keeps going; it shows again when the import finishes.
 */
@Composable
fun PlaylistImportDialog(onOpenPlaylist: (String) -> Unit) {
    val state by PlaylistImporter.state.collectAsState()
    var hiddenWhileRunning by remember { mutableStateOf(false) }
    val current = state
    LaunchedEffect(current?.finished) { if (current?.finished == true) hiddenWhileRunning = false }
    PopupVisibility(visible = current != null && !hiddenWhileRunning) {
        val progress = current ?: return@PopupVisibility
        AlertDialog(
            onDismissRequest = { if (progress.finished) PlaylistImporter.dismiss() else hiddenWhileRunning = true },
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

                        !progress.finished -> {
                            Text(stringResource(Res.string.import_csv_progress, progress.processed, progress.total))
                            LinearProgressIndicator(
                                progress = { if (progress.total == 0) 0f else progress.processed.toFloat() / progress.total },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        else -> {
                            Text(stringResource(Res.string.import_csv_done, progress.matched, progress.total, progress.playlistName))
                        }
                    }
                    if (progress.unmatched.isNotEmpty()) {
                        Text(
                            stringResource(Res.string.import_csv_unmatched, progress.unmatched.size),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 220.dp)) {
                            items(progress.unmatched) { track ->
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
                }
            },
            confirmButton = {
                when {
                    !progress.finished -> {
                        TextButton(onClick = { hiddenWhileRunning = true }) { Text(stringResource(Res.string.import_csv_background)) }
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
                when {
                    !progress.finished -> {
                        TextButton(onClick = PlaylistImporter::cancel) { Text(stringResource(Res.string.cancel)) }
                    }

                    progress.playlistId != null -> {
                        TextButton(onClick = PlaylistImporter::dismiss) { Text(stringResource(Res.string.close)) }
                    }
                }
            },
        )
    }
}
