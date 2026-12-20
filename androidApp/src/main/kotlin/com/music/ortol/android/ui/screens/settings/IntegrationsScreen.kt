/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.android.ui.screens.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.music.ortol.android.LocalMiniPlayerBottomInset
import com.music.ortol.android.deviceconnect.AndroidDeviceConnect
import com.music.ortol.android.ui.screens.rememberDeviceConnectSettingsHost
import com.music.ortol.android.utils.copyToClipboard
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.copied
import com.music.ortol.shared.ui.settings.SettingsPageId
import com.music.ortol.shared.ui.settings.SettingsPlatform
import com.music.ortol.shared.ui.settings.SharedIntegrationsHost
import com.music.ortol.shared.ui.settings.SharedIntegrationsScreen
import org.jetbrains.compose.resources.stringResource

@Composable
fun IntegrationsScreen(
    onNavigateBack: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onNavigateToListenTogether: () -> Unit = {},
    initialPage: SettingsPageId? = null,
) {
    val copiedMessage = stringResource(Res.string.copied)
    val context = LocalContext.current
    // From API 36 other devices cannot reach this one until the local network permission is granted.
    val localNetworkPermission = AndroidDeviceConnect.requiredLocalNetworkPermission()
    var localNetworkResult by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val localNetworkLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            localNetworkResult?.invoke(granted)
            localNetworkResult = null
        }

    SharedIntegrationsScreen(
        host =
            SharedIntegrationsHost(
                platform = SettingsPlatform.ANDROID,
                onClose = onNavigateBack,
                bottomContentPadding = LocalMiniPlayerBottomInset.current,
                initialPage = initialPage,
                deviceConnect = rememberDeviceConnectSettingsHost(),
                onRequestLocalNetworkAccess =
                    localNetworkPermission?.let { permission ->
                        { onResult ->
                            if (AndroidDeviceConnect.canUseLocalNetwork(context)) {
                                onResult(true)
                            } else {
                                localNetworkResult = onResult
                                localNetworkLauncher.launch(permission)
                            }
                        }
                    },
                onCopyText = { label, text -> context.copyToClipboard(label, text, copiedMessage) },
                onCopySensitiveText = { label, text -> context.copyToClipboard(label, text, copiedMessage, sensitive = true) },
                onMessage = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() },
            ),
    )
}
