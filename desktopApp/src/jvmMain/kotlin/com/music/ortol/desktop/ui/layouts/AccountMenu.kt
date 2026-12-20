/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.music.ortol.desktop.ui.layouts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.music.ortol.desktop.state.app.AppState
import com.music.ortol.desktop.state.app.UiState
import com.music.ortol.desktop.state.playback.PlayerState
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.account_downloading_nightly_update
import com.music.ortol.shared.generated.resources.account_downloading_update
import com.music.ortol.shared.generated.resources.account_nightly_update_available
import com.music.ortol.shared.generated.resources.account_update_available
import com.music.ortol.shared.ui.icons.OrtolIcons
import org.jetbrains.compose.resources.stringResource
import com.music.ortol.shared.ui.components.AccountMenu as SharedAccountMenu

@Composable
fun AccountMenu(onDismiss: () -> Unit) {
    val colorScheme = MaterialTheme.colorScheme

    SharedAccountMenu(
        onDismiss = onDismiss,
        showStatistics = false,
        onNavigateToIntegrations = {
            UiState.showIntegrationsSettings = true
            UiState.showSettings = false
            PlayerState.exitExpanded()
        },
        onNavigateToSettings = {
            UiState.showSettings = true
            PlayerState.exitExpanded()
        },
        menuMaxWidth = 432.dp,
        afterMenuContent = { dismiss ->
            UiState.availableUpdate?.let { pendingUpdate ->
                Surface(shape = RoundedCornerShape(12.dp), color = colorScheme.surfaceContainer) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    dismiss { AppState.installUpdate() }
                                }.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            OrtolIcons.Outlined.Upgrade,
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            when {
                                UiState.isDownloadingUpdate && pendingUpdate.isNightly -> {
                                    stringResource(Res.string.account_downloading_nightly_update)
                                }

                                UiState.isDownloadingUpdate -> {
                                    stringResource(Res.string.account_downloading_update, pendingUpdate.version)
                                }

                                pendingUpdate.isNightly -> {
                                    stringResource(Res.string.account_nightly_update_available)
                                }

                                else -> {
                                    stringResource(Res.string.account_update_available, pendingUpdate.version)
                                }
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        },
    )
}
