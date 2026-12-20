package com.music.ortol.shared.ui.components

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.music.ortol.shared.ui.navigation.LocalUseDesktopUi
import com.music.ortol.shared.ui.navigation.blockInput
import com.music.ortol.shared.ui.theme.currentAppearanceLocals

private val AccountPopupMaxWidth = 480.dp

@Composable
fun AccountPopupDialog(
    onDismiss: () -> Unit,
    onNavigateToStatistics: () -> Unit,
    onNavigateToIntegrations: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToHistory: (() -> Unit)? = null,
    showStatistics: Boolean = true,
    showIntegrations: Boolean = true,
    focusModifier: @Composable (Shape) -> Modifier = { Modifier },
    afterMenuContent: (@Composable ColumnScope.((() -> Unit) -> Unit) -> Unit)? = null,
) {
    if (LocalUseDesktopUi.current) {
        AccountMenu(
            onDismiss = onDismiss,
            onNavigateToStatistics = onNavigateToStatistics,
            onNavigateToIntegrations = onNavigateToIntegrations,
            onNavigateToSettings = onNavigateToSettings,
            onNavigateToHistory = onNavigateToHistory,
            showStatistics = showStatistics,
            showIntegrations = showIntegrations,
            focusModifier = focusModifier,
            afterMenuContent = afterMenuContent,
            alignToAnchorEnd = true,
        )
        return
    }
    val dismissal = remember { AccountMenuDismissal() }
    val dismiss = { dismissal.dismiss() }
    val appearanceLocals = currentAppearanceLocals()
    PopupVisibility(dismissal.visible, onHidden = { dismissal.finish(onDismiss) }) {
        val interactive = checkNotNull(LocalPopupSession.current).state.acceptsInput
        val dismissRequest = { if (interactive) dismiss() }
        if (dismissal.visible) {
            Dialog(
                onDismissRequest = dismissRequest,
                properties =
                    DialogProperties(
                        usePlatformDefaultWidth = false,
                        dismissOnClickOutside = true,
                    ),
            ) {
                CompositionLocalProvider(*appearanceLocals) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .blockInput(!interactive)
                                .pointerInput(dismissRequest) {
                                    detectTapGestures(onTap = { dismissRequest() })
                                },
                        contentAlignment = Alignment.Center,
                    ) {
                        AccountMenuContainer(
                            modifier =
                                Modifier
                                    .padding(16.dp)
                                    .widthIn(max = AccountPopupMaxWidth)
                                    .fillMaxWidth(),
                            shape = RoundedCornerShape(28.dp),
                            color = MaterialTheme.colorScheme.surface,
                        ) {
                            AccountMenuContent(
                                onDismiss = dismissal::dismiss,
                                onNavigateToHistory = onNavigateToHistory,
                                onNavigateToStatistics = onNavigateToStatistics,
                                onNavigateToIntegrations = onNavigateToIntegrations,
                                onNavigateToSettings = onNavigateToSettings,
                                showStatistics = showStatistics,
                                showIntegrations = showIntegrations,
                                modifier = Modifier.padding(14.dp),
                                focusModifier = focusModifier,
                                afterMenuContent = afterMenuContent,
                            )
                        }
                    }
                }
            }
        }
    }
}
