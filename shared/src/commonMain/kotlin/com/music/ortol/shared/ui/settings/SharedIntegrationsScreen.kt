/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:Suppress("ktlint:standard:no-wildcard-imports")

package com.music.ortol.shared.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.music.ortol.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

// Ortol keeps only device-to-device connections here; they become library sync.
data class SharedIntegrationsHost(
    val platform: SettingsPlatform,
    val onClose: () -> Unit,
    val bottomContentPadding: Dp = 0.dp,
    val initialPage: SettingsPageId? = null,
    val deviceConnect: DeviceConnectSettingsHost? = null,
    val onCopyText: (String, String) -> Unit = { _, _ -> },
    /** Copies a secret. Hosts that can mark clipboard content as sensitive do so; others copy it as normal text. */
    val onCopySensitiveText: (String, String) -> Unit = onCopyText,
    /** Asks for the permission other devices need to reach this one, then reports whether it was granted. Null when none is needed. */
    val onRequestLocalNetworkAccess: (((Boolean) -> Unit) -> Unit)? = null,
    val onMessage: (String) -> Unit = {},
)

@Composable
fun SharedIntegrationsScreen(
    host: SharedIntegrationsHost,
    modifier: Modifier = Modifier,
) {
    val settingsHost =
        SharedSettingsHost(
            platform = host.platform,
            onClose = host.onClose,
            title = stringResource(Res.string.device_connect_title),
            bottomContentPadding = host.bottomContentPadding,
            // Device Connect is the only page here, so open it directly and close instead of showing a one-item list.
            initialPage = host.initialPage ?: SettingsPageId.DEVICE_CONNECT.takeIf { host.deviceConnect != null },
            singlePane = true,
            closeFromInitialPage = true,
        )

    SharedSettingsRegistryScreen(
        host = settingsHost,
        modifier = modifier,
    ) { _ ->
        buildIntegrationsRegistry(host)
    }
}

@Composable
private fun buildIntegrationsRegistry(host: SharedIntegrationsHost): SettingsUiRegistry {
    val builder = SettingsUiRegistryBuilder()
    host.deviceConnect?.let { builder.deviceConnectPage(it) }
    builder.rootGroup(
        stringResource(Res.string.integrations),
        *listOfNotNull(
            SettingsPageId.DEVICE_CONNECT.takeIf { host.deviceConnect != null },
        ).toTypedArray(),
    )
    return builder.build()
}

@Composable
internal fun integrationStatus(
    enabled: Boolean,
    account: String? = null,
    requiresAccount: Boolean = false,
): String =
    when {
        !enabled -> stringResource(Res.string.integration_off)
        !account.isNullOrBlank() -> stringResource(Res.string.integration_on_account, account)
        requiresAccount -> stringResource(Res.string.integration_on_signed_out)
        else -> stringResource(Res.string.integration_on)
    }
