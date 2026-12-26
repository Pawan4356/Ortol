/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:Suppress("ktlint:standard:no-wildcard-imports")

package com.music.ortol.shared.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.deviceconnect.DcSyncState
import com.music.ortol.shared.deviceconnect.DeviceConnectDirectConnection
import com.music.ortol.shared.deviceconnect.DeviceConnectManager
import com.music.ortol.shared.deviceconnect.DeviceConnectPlaybackStatus
import com.music.ortol.shared.deviceconnect.DeviceConnectQrCode
import com.music.ortol.shared.deviceconnect.deviceConnectDeviceMetadata
import com.music.ortol.shared.deviceconnect.deviceConnectPeerStatus
import com.music.ortol.shared.deviceconnect.deviceConnectQrPayload
import com.music.ortol.shared.generated.resources.*
import com.music.ortol.shared.settings.Settings
import com.music.ortol.shared.sync.LibrarySyncStatus
import com.music.ortol.shared.sync.LibrarySyncStatusStore
import com.music.ortol.shared.sync.SyncDeletions
import com.music.ortol.shared.sync.SyncPlaylistChoice
import com.music.ortol.shared.sync.isSyncable
import com.music.ortol.shared.ui.icons.OrtolIcons
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

data class DeviceConnectSettingsHost(
    val state: StateFlow<DeviceConnectManager.State>,
    val playbackState: StateFlow<DcSyncState>,
    val permissionRequired: Boolean = false,
    val onEnabledChange: (Boolean) -> Unit,
    val onRequestPermission: () -> Unit = {},
    val onUpdateName: (String) -> Unit,
    val onUpdateServerPort: (Int) -> Unit,
    val onRescan: () -> Unit,
    val onConnectDirect: (String) -> Unit,
    val onPair: (String) -> Unit,
    val onCancelPairing: (String) -> Unit,
    val onForget: (String) -> Unit,
    /** Starts a library sync with a paired device; null hides the Library sync group. */
    val onSyncLibrary: ((String) -> Unit)? = null,
    /** Opens the camera to scan another device's sync QR code; null where there is no camera scanner. */
    val onScanQr: (() -> Unit)? = null,
)

private fun parseServerPort(input: String): Int? {
    val text = input.trim()
    if (text.isEmpty() || text == "0") return 0
    if (text.any { it !in '0'..'9' }) return null
    return text.toIntOrNull()?.takeIf { it in DeviceConnectManager.FIXED_SERVER_PORTS }
}

@Composable
@NonRestartableComposable
internal fun SettingsUiRegistryBuilder.deviceConnectPage(host: DeviceConnectSettingsHost) {
    // State changes must rebuild the registry that owns these rows.
    val state by host.state.collectAsState()
    val playbackState by host.playbackState.collectAsState()
    val enabled = Settings.shared.deviceConnectEnabled
    val pairedIds = state.pairedDevices.mapTo(mutableSetOf()) { it.deviceId }
    val visiblePeerIds = state.peers.mapTo(mutableSetOf()) { it.id }
    val offlinePairedDevices = state.pairedDevices.filterNot { it.deviceId in visiblePeerIds }

    page(
        id = SettingsPageId.DEVICE_CONNECT,
        title = stringResource(Res.string.device_connect_title),
        subtitle = settingsPageSubtitle(stringResource(Res.string.settings_device_connect_overview), integrationStatus(enabled)),
        icon = OrtolIcons.Outlined.AccountTree,
        tone = SettingsTone.BLUE,
    ) {
        group("deviceConnectMaster", "") {
            mainSwitch(
                id = "deviceConnectEnabled",
                title = stringResource(Res.string.device_connect_enable),
                checked = enabled,
                description = stringResource(Res.string.device_connect_summary),
                onCheckedChange = host.onEnabledChange,
            )
        }
        group("deviceConnectSettings", stringResource(Res.string.settings), enabled = enabled) {
            text(
                id = "deviceConnectName",
                title = stringResource(Res.string.device_connect_name_label),
                description = Settings.shared.deviceConnectDeviceName.ifBlank { state.localDeviceName },
                value = Settings.shared.deviceConnectDeviceName,
                placeholder = stringResource(Res.string.device_connect_name_hint),
            ) { host.onUpdateName(it.trim()) }
            val fixedPort =
                Settings.shared.deviceConnectServerPort
                    .takeIf { it in DeviceConnectManager.FIXED_SERVER_PORTS }
                    ?.toString()
            val portHint = stringResource(Res.string.device_connect_server_port_hint)
            text(
                id = "deviceConnectServerPort",
                title = stringResource(Res.string.device_connect_server_port_label),
                description =
                    fixedPort ?: if (state.serverRunning) {
                        stringResource(Res.string.device_connect_server_port_auto_active, state.serverPort)
                    } else {
                        stringResource(Res.string.device_connect_server_port_auto)
                    },
                value = fixedPort.orEmpty(),
                placeholder = portHint,
                textError = { if (parseServerPort(it) == null) portHint else null },
            ) { parseServerPort(it)?.let(host.onUpdateServerPort) }
            if (state.serverRunning) {
                action(
                    id = "deviceConnectThisDevice",
                    title = stringResource(Res.string.device_connect_this_device_label),
                    description = deviceConnectDeviceMetadata(state.localDeviceType),
                    enabled = false,
                ) {}
            }
            if (host.permissionRequired) {
                action(
                    id = "deviceConnectPermission",
                    title = stringResource(Res.string.device_connect_grant_permission),
                    description = stringResource(Res.string.device_connect_permission_needed),
                    onClick = host.onRequestPermission,
                )
            }
            if (state.serverFailed) {
                action(
                    id = "deviceConnectRetry",
                    title = stringResource(Res.string.retry),
                    description = stringResource(Res.string.device_connect_server_failed),
                ) { host.onEnabledChange(true) }
            }
            action(
                id = "deviceConnectRescan",
                title = stringResource(Res.string.device_connect_rescan),
                description = if (state.discoveryFailed) stringResource(Res.string.device_connect_discovery_failed) else null,
                enabled = state.serverRunning,
                onClick = host.onRescan,
            )
            if (playbackState.error != null || (playbackState.sessionId != null && !playbackState.playbackAvailable)) {
                custom("deviceConnectPlaybackStatus", stringResource(Res.string.device_connect_title)) {
                    Column(Modifier.padding(16.dp)) { DeviceConnectPlaybackStatus(playbackState) }
                }
            }
            if (state.peers.isEmpty() && offlinePairedDevices.isEmpty() && !state.serverFailed && !state.discoveryFailed) {
                action(
                    id = "deviceConnectNoDevices",
                    title = stringResource(Res.string.device_connect_no_devices),
                    enabled = false,
                ) {}
            }
            state.peers.forEach { peer ->
                val paired = peer.id in pairedIds
                val pairingRequest = state.pairingRequests.firstOrNull { it.deviceId == peer.id }
                val status =
                    deviceConnectPeerStatus(
                        peer,
                        paired,
                        pairingRequest,
                        showConnected = true,
                        showAvailable =
                            peer.state != DeviceConnectManager.PeerState.DISCONNECTED,
                    )
                action(
                    id = "deviceConnectPeer:${peer.id}",
                    title = peer.name.ifBlank { peer.id },
                    description =
                        stringResource(
                            Res.string.device_connect_peer_details,
                            deviceConnectDeviceMetadata(peer.deviceType, peer.model),
                            status,
                        ),
                    valueLabel = stringResource(if (paired) Res.string.device_connect_forget else Res.string.device_connect_pair),
                    enabled =
                        paired || (
                            pairingRequest == null && peer.state != DeviceConnectManager.PeerState.CONNECTING &&
                                peer.state != DeviceConnectManager.PeerState.HANDSHAKING &&
                                peer.state != DeviceConnectManager.PeerState.CONNECTED &&
                                peer.state != DeviceConnectManager.PeerState.DISCONNECTED &&
                                peer.state != DeviceConnectManager.PeerState.ACCOUNT_MISMATCH
                        ),
                    confirmationMessage = if (paired) stringResource(Res.string.device_connect_forget_message) else null,
                ) {
                    if (paired) host.onForget(peer.id) else host.onPair(peer.id)
                }
                if (pairingRequest != null) {
                    action(
                        id = "deviceConnectCancel:${peer.id}",
                        title = stringResource(Res.string.cancel),
                        description = peer.name.ifBlank { peer.id },
                    ) { host.onCancelPairing(pairingRequest.requestId) }
                }
            }
            offlinePairedDevices.forEach { device ->
                action(
                    id = "deviceConnectOffline:${device.deviceId}",
                    title = device.deviceName.ifBlank { device.deviceId },
                    description =
                        stringResource(
                            Res.string.device_connect_peer_details,
                            deviceConnectDeviceMetadata(device.deviceType, device.model),
                            stringResource(Res.string.device_connect_offline),
                        ),
                    valueLabel = stringResource(Res.string.device_connect_forget),
                    confirmationMessage = stringResource(Res.string.device_connect_forget_message),
                ) { host.onForget(device.deviceId) }
            }
        }
        host.onSyncLibrary?.let { onSync -> librarySyncGroup(state, enabled, pairedIds, onSync, host.onScanQr) }
        group("deviceConnectAdvanced", stringResource(Res.string.advanced), enabled = enabled) {
            custom("deviceConnectDirect", stringResource(Res.string.device_connect_direct_title), enabled = state.serverRunning) {
                if (enabled) {
                    Column(Modifier.padding(16.dp)) {
                        if (state.serverRunning) {
                            DeviceConnectDirectConnection(state, host.onConnectDirect)
                        } else {
                            Text(stringResource(Res.string.device_connect_direct_title))
                        }
                    }
                }
            }
            action(
                id = "deviceConnectInfo",
                title = stringResource(Res.string.device_connect_beta),
                description = if (state.anonymous) stringResource(Res.string.device_connect_signed_out_pairing) else null,
                enabled = false,
            ) {}
        }
    }
}

@Composable
@NonRestartableComposable
private fun SettingsPageRegistryBuilder.librarySyncGroup(
    state: DeviceConnectManager.State,
    enabled: Boolean,
    pairedIds: Set<String>,
    onSync: (String) -> Unit,
    onScanQr: (() -> Unit)?,
) {
    val status by LibrarySyncStatusStore.state.collectAsState()
    val deleted by SyncDeletions.state.collectAsState()
    val running = status is LibrarySyncStatus.Running
    val syncPeers = state.peers.filter { it.id in pairedIds && it.host.isNotBlank() && it.port > 0 }
    group(
        "librarySync",
        stringResource(Res.string.library_sync_title),
        description = stringResource(Res.string.library_sync_description),
        enabled = enabled,
    ) {
        val statusText =
            when (val current = status) {
                LibrarySyncStatus.Idle -> {
                    null
                }

                is LibrarySyncStatus.Running -> {
                    if (current.songsTotal == 0) {
                        stringResource(Res.string.library_sync_preparing, current.peerName)
                    } else {
                        stringResource(
                            Res.string.library_sync_progress,
                            current.peerName,
                            current.songsDone,
                            current.songsTotal,
                            (current.bytesDone / MEGABYTE).toInt(),
                            (current.bytesTotal / MEGABYTE).toInt(),
                        )
                    }
                }

                is LibrarySyncStatus.Finished -> {
                    stringResource(
                        Res.string.library_sync_finished,
                        current.peerName,
                        current.songsReceived,
                        current.playlistsChanged,
                        current.songsFailed,
                    )
                }

                is LibrarySyncStatus.Failed -> {
                    stringResource(Res.string.library_sync_failed, current.peerName, current.message)
                }
            }
        if (statusText != null) {
            action(id = "librarySyncStatus", title = statusText, enabled = false) {}
        }
        if (syncPeers.isEmpty()) {
            action(id = "librarySyncNoDevices", title = stringResource(Res.string.library_sync_no_devices), enabled = false) {}
        }
        syncPeers.forEach { peer ->
            action(
                id = "librarySyncPeer:${peer.id}",
                title = stringResource(Res.string.library_sync_with, peer.name.ifBlank { peer.id }),
                description = deviceConnectDeviceMetadata(peer.deviceType, peer.model),
                enabled = state.serverRunning && !running,
            ) { onSync(peer.id) }
        }
        if (state.serverRunning && state.localAddress.isNotBlank()) {
            val payload = deviceConnectQrPayload(state.localAddress, state.serverPort)
            custom(
                id = "librarySyncThisDevice",
                title = stringResource(Res.string.library_sync_this_device, "${state.localAddress}:${state.serverPort}"),
                description = stringResource(Res.string.library_sync_this_device_hint),
            ) {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    DeviceConnectQrCode(payload)
                }
            }
        }
        if (onScanQr != null) {
            action(
                id = "librarySyncScanQr",
                title = stringResource(Res.string.library_sync_scan_qr),
                description = stringResource(Res.string.library_sync_scan_qr_description),
                enabled = state.serverRunning && !running,
                onClick = onScanQr,
            )
        }
        switch(
            id = "librarySyncLiked",
            title = stringResource(Res.string.library_sync_liked_title),
            description = stringResource(Res.string.library_sync_liked_description),
            checked = Settings.shared.syncLikedSongs,
        ) { Settings.shared.syncLikedSongs = it }
        switch(
            id = "librarySyncAllDownloads",
            title = stringResource(Res.string.library_sync_all_downloads_title),
            description = stringResource(Res.string.library_sync_all_downloads_description),
            checked = Settings.shared.syncAllDownloads,
        ) { Settings.shared.syncAllDownloads = it }
        action(
            id = "librarySyncDeleted",
            title = stringResource(Res.string.library_sync_deleted_items, deleted.trackIds.size + deleted.playlistIds.size),
            description = stringResource(Res.string.library_sync_deleted_items_description),
            valueLabel = stringResource(Res.string.library_sync_deleted_items_clear),
            confirmationMessage = stringResource(Res.string.library_sync_deleted_items_clear_message),
            enabled = deleted != com.music.ortol.shared.sync.DoNotResync.EMPTY,
        ) { SyncDeletions.clear() }
    }
    val database = remember { KoinPlatform.getKoinOrNull()?.getOrNull<MusicDatabase>() }
    val playlists by remember(database) {
        database?.dao()?.allPlaylists()?.map { all -> all.filter { it.isSyncable() } } ?: flowOf(emptyList())
    }.collectAsState(emptyList())
    val excluded by SyncPlaylistChoice.excluded.collectAsState()
    if (playlists.isNotEmpty()) {
        group(
            "librarySyncPlaylists",
            stringResource(Res.string.library_sync_playlists_title),
            description = stringResource(Res.string.library_sync_playlists_description),
            enabled = enabled,
        ) {
            playlists.forEach { playlist ->
                switch(
                    id = "librarySyncPlaylist:${playlist.id}",
                    title = playlist.name,
                    checked = playlist.id !in excluded,
                ) { included -> SyncPlaylistChoice.setIncluded(playlist.id, included) }
            }
        }
    }
}

private const val MEGABYTE = 1024L * 1024L
