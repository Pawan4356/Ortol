package com.music.ortol.shared.ui.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalClipboard
import com.music.ortol.shared.BuildConfig
import com.music.ortol.shared.discord.DiscordTokenStore
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.diagnostics_disabled
import com.music.ortol.shared.generated.resources.diagnostics_enabled
import com.music.ortol.shared.generated.resources.diagnostics_logged_in
import com.music.ortol.shared.generated.resources.diagnostics_logged_out
import com.music.ortol.shared.generated.resources.diagnostics_no_override
import com.music.ortol.shared.generated.resources.diagnostics_not_set_up
import com.music.ortol.shared.generated.resources.diagnostics_override
import com.music.ortol.shared.generated.resources.diagnostics_report
import com.music.ortol.shared.generated.resources.diagnostics_session_expired
import com.music.ortol.shared.generated.resources.diagnostics_signed_in
import com.music.ortol.shared.generated.resources.diagnostics_unavailable
import com.music.ortol.shared.scrobble.ScrobbleProvider
import com.music.ortol.shared.scrobble.ScrobbleSessions
import com.music.ortol.shared.settings.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString

internal data class DiagnosticDeviceInfo(
    val platform: String,
    val version: String,
    val device: String,
    val crashes: Int?,
)

internal expect suspend fun diagnosticDeviceInfo(): DiagnosticDeviceInfo

@Composable
internal fun rememberCopyAppDiagnostics(isSignedIn: Boolean): () -> Unit {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    return {
        scope.launch {
            val settings = Settings.shared
            val account = getString(if (isSignedIn) Res.string.diagnostics_logged_in else Res.string.diagnostics_logged_out)
            val discord =
                getString(
                    if (DiscordTokenStore.retrieve().isNullOrBlank()) {
                        Res.string.diagnostics_not_set_up
                    } else {
                        Res.string.diagnostics_signed_in
                    },
                )
            val lastFm =
                getString(
                    when {
                        ScrobbleSessions.current(ScrobbleProvider.LAST_FM) == null -> Res.string.diagnostics_not_set_up
                        settings.lastFmSessionExpired -> Res.string.diagnostics_session_expired
                        else -> Res.string.diagnostics_signed_in
                    },
                )
            val devtools = getString(if (settings.devtoolsUnlocked) Res.string.diagnostics_enabled else Res.string.diagnostics_disabled)
            val override =
                if (settings.devtoolsPlaybackClient == "AUTO") {
                    getString(Res.string.diagnostics_no_override)
                } else {
                    getString(Res.string.diagnostics_override, settings.devtoolsPlaybackClient)
                }
            val device = withContext(Dispatchers.IO) { diagnosticDeviceInfo() }
            clipboard.setText(
                getString(
                    Res.string.diagnostics_report,
                    BuildConfig.APP_VERSION,
                    device.platform,
                    device.version,
                    device.device,
                    account,
                    discord,
                    lastFm,
                    device.crashes?.toString() ?: getString(Res.string.diagnostics_unavailable),
                    devtools,
                    override,
                ),
            )
        }
    }
}
