package com.music.ortol.android.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.music.ortol.android.extensions.findActivity
import com.music.ortol.android.locale.AppLocale
import com.music.ortol.android.locale.rememberAppLanguageChoices
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.back
import com.music.ortol.shared.generated.resources.continue_action
import com.music.ortol.shared.generated.resources.finish
import com.music.ortol.shared.generated.resources.no
import com.music.ortol.shared.generated.resources.onboarding_begin_setup
import com.music.ortol.shared.generated.resources.onboarding_downloads_description
import com.music.ortol.shared.generated.resources.onboarding_downloads_title
import com.music.ortol.shared.generated.resources.onboarding_finish_description
import com.music.ortol.shared.generated.resources.onboarding_finish_title
import com.music.ortol.shared.generated.resources.onboarding_language_lyrics_description
import com.music.ortol.shared.generated.resources.onboarding_notifications_denied
import com.music.ortol.shared.generated.resources.onboarding_notifications_description
import com.music.ortol.shared.generated.resources.onboarding_notifications_title
import com.music.ortol.shared.generated.resources.onboarding_playback_description
import com.music.ortol.shared.generated.resources.onboarding_welcome_description
import com.music.ortol.shared.generated.resources.settings_localization
import com.music.ortol.shared.generated.resources.settings_playback
import com.music.ortol.shared.generated.resources.side_menu_welcome
import com.music.ortol.shared.generated.resources.yes
import com.music.ortol.shared.settings.Settings
import com.music.ortol.shared.ui.icons.OrtolIcons
import com.music.ortol.shared.ui.onboarding.OnboardingPage
import com.music.ortol.shared.ui.onboarding.OnboardingPageContent
import com.music.ortol.shared.ui.onboarding.OnboardingPreferences
import com.music.ortol.shared.ui.settings.SettingsChangeEffect
import com.music.ortol.shared.ui.settings.SettingsHostChoice
import com.music.ortol.shared.ui.settings.SettingsPageId
import com.music.ortol.shared.ui.settings.SettingsPlatform
import com.music.ortol.shared.ui.settings.SharedSettingsHost
import org.jetbrains.compose.resources.stringResource

private val onboardingPages = OnboardingPage.entries

@Composable
internal fun OnboardingScreen(onComplete: (destination: OnboardingDestination) -> Unit) {
    val languages = rememberAppLanguageChoices()
    val context = LocalContext.current
    var currentPageName by rememberSaveable { mutableStateOf(OnboardingPage.WELCOME.name) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    fun nextPage() {
        error = null
        val currentIndex = onboardingPages.indexOfFirst { it.name == currentPageName }.coerceAtLeast(0)
        if (currentIndex < onboardingPages.lastIndex) {
            currentPageName = onboardingPages[currentIndex + 1].name
        } else {
            onComplete(OnboardingDestination.HOME)
        }
    }

    val notificationsDenied = stringResource(Res.string.onboarding_notifications_denied)
    val notificationsLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            Settings.shared.updateNotifications = granted
            if (granted) nextPage() else error = notificationsDenied
        }
    val safePageIndex = onboardingPages.indexOfFirst { it.name == currentPageName }.coerceAtLeast(0)

    @Composable
    fun pageContent(index: Int): OnboardingPageContent {
        val page = onboardingPages[index]
        return OnboardingPageContent(
            page = page,
            title = page.title(),
            description = page.description(),
            icon =
                when (page) {
                    OnboardingPage.WELCOME -> OrtolIcons.Outlined.MusicNote
                    OnboardingPage.NOTIFICATIONS -> OrtolIcons.Outlined.NotificationsNone
                    OnboardingPage.DOWNLOADS -> OrtolIcons.Outlined.Download
                    OnboardingPage.LANGUAGE_LYRICS -> OrtolIcons.Outlined.Language
                    OnboardingPage.PLAYBACK -> OrtolIcons.Outlined.PlayArrow
                    OnboardingPage.FINISH -> OrtolIcons.Filled.Check
                },
            step = index + 1,
            stepCount = onboardingPages.size,
            primaryLabel =
                stringResource(
                    when (page) {
                        OnboardingPage.WELCOME -> Res.string.onboarding_begin_setup
                        OnboardingPage.NOTIFICATIONS -> Res.string.yes
                        OnboardingPage.FINISH -> Res.string.finish
                        OnboardingPage.DOWNLOADS,
                        OnboardingPage.LANGUAGE_LYRICS,
                        OnboardingPage.PLAYBACK,
                        -> Res.string.continue_action
                    },
                ),
            secondaryLabel = if (page == OnboardingPage.NOTIFICATIONS) stringResource(Res.string.no) else null,
            isWorking = false,
            error = error.takeIf { index == safePageIndex },
            backLabel = stringResource(Res.string.back),
            onPrimary = {
                when (page) {
                    OnboardingPage.NOTIFICATIONS -> {
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                            Settings.shared.updateNotifications = true
                            nextPage()
                        } else {
                            notificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }

                    OnboardingPage.FINISH -> {
                        onComplete(OnboardingDestination.HOME)
                    }

                    OnboardingPage.WELCOME,
                    OnboardingPage.DOWNLOADS,
                    OnboardingPage.LANGUAGE_LYRICS,
                    OnboardingPage.PLAYBACK,
                    -> {
                        nextPage()
                    }
                }
            },
            onSecondary =
                if (page == OnboardingPage.NOTIFICATIONS) {
                    {
                        Settings.shared.updateNotifications = false
                        nextPage()
                    }
                } else {
                    null
                },
            onBack =
                if (index > 0) {
                    {
                        error = null
                        currentPageName = onboardingPages[index - 1].name
                    }
                } else {
                    null
                },
        )
    }
    val content = pageContent(safePageIndex)
    val previousContent = if (safePageIndex > 0) pageContent(safePageIndex - 1) else null

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        OnboardingContent(
            content = content,
            previousContent = previousContent,
            preferences = { targetPage ->
                OnboardingPreferences(
                    page = targetPage,
                    host =
                        SharedSettingsHost(
                            platform = SettingsPlatform.ANDROID,
                            onClose = {},
                            availablePages = setOf(SettingsPageId.LYRICS_ROMANIZATION),
                            hostChoices = mapOf(SettingsHostChoice.APP_LANGUAGE to languages),
                            onHostChoiceSelected = { _, selected ->
                                Settings.shared.appLanguage = selected
                                AppLocale.applySelection(context, selected)
                                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) context.findActivity()?.recreate()
                            },
                            // No player runs during setup, so only the stored choice needs updating.
                            onSettingChanged = { effect, value ->
                                if (effect == SettingsChangeEffect.AUTO_DOWNLOAD_ON_LIKE) {
                                    Settings.shared.autoDownloadOnLike = value == true
                                }
                            },
                        ),
                )
            },
            onRestore = { onComplete(OnboardingDestination.BACKUP_RESTORE) },
        )
    }
}

@Composable
private fun OnboardingPage.title(): String =
    stringResource(
        when (this) {
            OnboardingPage.WELCOME -> Res.string.side_menu_welcome
            OnboardingPage.NOTIFICATIONS -> Res.string.onboarding_notifications_title
            OnboardingPage.DOWNLOADS -> Res.string.onboarding_downloads_title
            OnboardingPage.LANGUAGE_LYRICS -> Res.string.settings_localization
            OnboardingPage.PLAYBACK -> Res.string.settings_playback
            OnboardingPage.FINISH -> Res.string.onboarding_finish_title
        },
    )

@Composable
private fun OnboardingPage.description(): String =
    stringResource(
        when (this) {
            OnboardingPage.WELCOME -> Res.string.onboarding_welcome_description
            OnboardingPage.NOTIFICATIONS -> Res.string.onboarding_notifications_description
            OnboardingPage.DOWNLOADS -> Res.string.onboarding_downloads_description
            OnboardingPage.LANGUAGE_LYRICS -> Res.string.onboarding_language_lyrics_description
            OnboardingPage.PLAYBACK -> Res.string.onboarding_playback_description
            OnboardingPage.FINISH -> Res.string.onboarding_finish_description
        },
    )
