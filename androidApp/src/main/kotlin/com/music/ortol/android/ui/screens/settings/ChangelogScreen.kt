@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.music.ortol.android.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.music.ortol.android.ui.component.AdaptiveModalBottomSheet
import com.music.ortol.android.update.GitHubRelease
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.close
import com.music.ortol.shared.generated.resources.updates_release_notes_title
import com.music.ortol.shared.ui.components.SheetHeader
import com.music.ortol.shared.ui.update.GitHubMarkdown
import com.music.ortol.shared.ui.update.rememberReleaseNotesState
import com.mikepenz.markdown.model.State
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReleaseNotesSheet(
    release: GitHubRelease,
    onDismiss: () -> Unit,
) {
    val markdownState = rememberReleaseNotesState(release.body.orEmpty())
    if (markdownState is State.Loading) return

    AdaptiveModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                SheetHeader(stringResource(Res.string.updates_release_notes_title, release.version))
            }
            item { GitHubMarkdown(markdownState) }
            item {
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth(), shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(Res.string.close))
                }
            }
        }
    }
}
