package com.music.ortol.desktop.deviceconnect

import com.music.ortol.desktop.state.playback.ListenTogetherState
import com.music.ortol.shared.deviceconnect.DeviceConnectDeviceType
import com.music.ortol.shared.deviceconnect.DeviceConnectManager

object DesktopDeviceConnect {
    val manager: DeviceConnectManager =
        DeviceConnectManager(localDeviceType = DeviceConnectDeviceType.DESKTOP).also {
            it.remote.transferBlocked = { ListenTogetherState.listenTogetherManager.hasActiveOrPendingRoom }
        }
}
