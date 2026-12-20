@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.music.ortol.android.onboarding

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.music.ortol.android.R
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.onboarding_restore_backup
import com.music.ortol.shared.generated.resources.onboarding_settings_hint
import com.music.ortol.shared.ui.components.ContainedLoadingIndicator
import com.music.ortol.shared.ui.icons.OrtolIcons
import com.music.ortol.shared.ui.onboarding.OnboardingPage
import com.music.ortol.shared.ui.onboarding.OnboardingPageContent
import org.jetbrains.compose.resources.stringResource
import com.music.ortol.shared.ui.onboarding.OnboardingContent as SharedOnboardingContent

@Composable
internal fun OnboardingContent(
    content: OnboardingPageContent,
    preferences: @Composable (OnboardingPage) -> Unit,
    onRestore: () -> Unit,
    previousContent: OnboardingPageContent? = null,
) {
    SharedOnboardingContent(
        content = content,
        previousContent = previousContent,
        preferredActionModifier = Modifier,
        welcomeContent = { modifier ->
            Image(
                painter = painterResource(R.drawable.ortol_logo),
                contentDescription = null,
                modifier = modifier,
            )
        },
        featureContent = { page ->
            if (page == OnboardingPage.DOWNLOADS || page == OnboardingPage.LANGUAGE_LYRICS || page == OnboardingPage.PLAYBACK) {
                preferences(page)
            }
            if (page == OnboardingPage.FINISH) FinishActions(onRestore)
            if (content.isWorking) {
                ContainedLoadingIndicator(Modifier.padding(top = 28.dp).size(48.dp))
            }
        },
    )
}

@Composable
private fun FinishActions(onRestore: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedButton(
            onClick = onRestore,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            shapes = ButtonDefaults.shapes(),
        ) {
            Icon(OrtolIcons.Outlined.SettingsBackupRestore, contentDescription = null)
            Text(stringResource(Res.string.onboarding_restore_backup), modifier = Modifier.padding(start = 10.dp))
        }
        Text(
            stringResource(Res.string.onboarding_settings_hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}
