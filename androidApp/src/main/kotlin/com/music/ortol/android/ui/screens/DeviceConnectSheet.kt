/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Device Connect controls and paired devices.
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.music.ortol.android.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import com.music.ortol.android.deviceconnect.AndroidDeviceConnect
import com.music.ortol.android.playback.LocalPlayerConnection
import com.music.ortol.android.ui.component.AdaptiveModalBottomSheet
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.music.ortol.shared.cast.CastState
import com.music.ortol.shared.deviceconnect.parseDeviceConnectQr
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.library_sync_scan_qr_invalid
import com.music.ortol.shared.generated.resources.library_sync_scan_qr_prompt
import com.music.ortol.shared.settings.Settings
import com.music.ortol.shared.sync.LibrarySync
import com.music.ortol.shared.ui.components.ConnectedDevicesContent
import com.music.ortol.shared.ui.components.rememberModalSheetState
import com.music.ortol.shared.ui.settings.DeviceConnectSettingsHost
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerDeviceConnectSheet(
    onDismissRequest: () -> Unit,
    onNavigateToIntegrations: () -> Unit,
) {
    val playerConnection = LocalPlayerConnection.current
    val castState = playerConnection?.castState?.collectAsState()?.value ?: CastState()
    val castDevices =
        playerConnection
            ?.castDevices
            ?.collectAsState()
            ?.value
            .orEmpty()
    LifecycleStartEffect(playerConnection, Settings.shared.castEnabled) {
        if (Settings.shared.castEnabled) playerConnection?.startCastDiscovery()
        onStopOrDispose { playerConnection?.stopCastDiscovery() }
    }
    val context = LocalContext.current
    val manager = AndroidDeviceConnect.manager
    val state by manager.state.collectAsState()
    val playbackState by manager.remote.state.collectAsState()
    val scope = rememberCoroutineScope()
    val requiredPermission = AndroidDeviceConnect.requiredLocalNetworkPermission()
    var permissionGranted by remember { mutableStateOf(AndroidDeviceConnect.canUseLocalNetwork(context)) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            permissionGranted = granted
            if (granted) scope.launch { manager.enable(context.applicationContext) }
        }

    LaunchedEffect(Unit) {
        manager.refreshPairingState()
        if (Settings.shared.deviceConnectEnabled && permissionGranted && !manager.state.value.enabled) {
            manager.restoreIfEnabled(context.applicationContext)
        }
    }

    AdaptiveModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState =
            rememberModalSheetState(
                initialValue = SheetValue.Hidden,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            ),
    ) {
        ConnectedDevicesContent(
            modifier = Modifier.fillMaxHeight(),
            devices = castDevices,
            castState = castState,
            onDeviceClick = { playerConnection?.castTo(it) },
            onDisconnectCast = { playerConnection?.disconnectCast() },
            deviceState = state,
            syncState = playbackState,
            onEnableDeviceConnect = {
                if (permissionGranted || requiredPermission == null) {
                    scope.launch { manager.enable(context.applicationContext) }
                } else {
                    launcher.launch(requiredPermission)
                }
            },
            onTransferTo = manager.remote::transferTo,
            onClose = onDismissRequest,
            permissionRequired = !permissionGranted && requiredPermission != null,
            onOpenIntegrations = onNavigateToIntegrations,
        )
    }
}

@Composable
fun rememberDeviceConnectSettingsHost(): DeviceConnectSettingsHost {
    val context = LocalContext.current
    val manager = AndroidDeviceConnect.manager
    val scope = rememberCoroutineScope()
    val requiredPermission = AndroidDeviceConnect.requiredLocalNetworkPermission()
    var permissionGranted by remember { mutableStateOf(AndroidDeviceConnect.canUseLocalNetwork(context)) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            permissionGranted = granted
            if (granted && !manager.state.value.enabled) scope.launch { manager.enable(context.applicationContext) }
        }
    LaunchedEffect(Settings.shared.deviceConnectEnabled) {
        if (Settings.shared.deviceConnectEnabled) manager.refreshPairingState()
    }
    val scanPrompt = stringResource(Res.string.library_sync_scan_qr_prompt)
    val scanInvalid = stringResource(Res.string.library_sync_scan_qr_invalid)
    // The scanner asks for the camera permission itself.
    val scanner =
        rememberLauncherForActivityResult(ScanContract()) { result ->
            val contents = result.contents ?: return@rememberLauncherForActivityResult
            val address = parseDeviceConnectQr(contents)
            if (address != null) {
                manager.connectDirect(address)
            } else {
                Toast.makeText(context, scanInvalid, Toast.LENGTH_SHORT).show()
            }
        }
    return DeviceConnectSettingsHost(
        state = manager.state,
        playbackState = manager.remote.state,
        permissionRequired = !permissionGranted && requiredPermission != null,
        onEnabledChange = { enabled ->
            if (!enabled) {
                manager.disable()
            } else if (AndroidDeviceConnect.canUseLocalNetwork(context) || requiredPermission == null) {
                scope.launch { manager.enable(context.applicationContext) }
            } else {
                launcher.launch(requiredPermission)
            }
        },
        onRequestPermission = { requiredPermission?.let(launcher::launch) },
        onUpdateName = manager::updateDeviceName,
        onUpdateServerPort = manager::updateServerPort,
        onRescan = manager::rescan,
        onConnectDirect = manager::connectDirect,
        onPair = manager::pair,
        onCancelPairing = manager::rejectPairing,
        onForget = { id -> scope.launch { manager.forget(id) } },
        onSyncLibrary = LibrarySync::syncWith,
        onScanQr = {
            scanner.launch(
                ScanOptions()
                    .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                    .setPrompt(scanPrompt)
                    .setBeepEnabled(false)
                    .setOrientationLocked(false),
            )
        },
    )
}
