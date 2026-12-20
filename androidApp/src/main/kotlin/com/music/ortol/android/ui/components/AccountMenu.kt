package com.music.ortol.android.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.music.ortol.shared.ui.components.AccountPopupDialog
import com.music.ortol.shared.ui.components.focusOutline

@Composable
fun AccountMenu(
    onClose: () -> Unit,
    onNavigateToStatistics: () -> Unit,
    onNavigateToIntegrations: () -> Unit,
    onNavigateToSettings: () -> Unit,
) {
    AccountPopupDialog(
        onDismiss = onClose,
        onNavigateToStatistics = onNavigateToStatistics,
        onNavigateToIntegrations = onNavigateToIntegrations,
        onNavigateToSettings = onNavigateToSettings,
        focusModifier = { shape -> Modifier.focusOutline(shape) },
    )
}
