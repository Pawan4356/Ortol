package com.music.ortol.shared.youtube.playback

import com.music.ortol.shared.settings.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class PlaybackNetworkState(
    val scope: String,
    val connected: Boolean = true,
    val isCellular: Boolean = false,
) {
    init {
        require(scope.length <= 128) { "Network scope is too long" }
        require(scope.none { it.isWhitespace() }) { "Network scope must be normalized" }
    }
}

object PlaybackNetworkStateStore {
    // What the platform network monitor last reported.
    private val _networkState = MutableStateFlow(PlaybackNetworkState(scope = "", connected = true))

    // Ortol offline mode: when forced, the app behaves exactly as if the network were gone,
    // so every existing offline path (cached-only playback, local Home, offline lists) applies.
    private val _forcedOffline = MutableStateFlow(runCatching { Settings.shared.offlineMode }.getOrDefault(false))
    val forcedOffline: StateFlow<Boolean> = _forcedOffline.asStateFlow()

    private val _state = MutableStateFlow(effective(_networkState.value, _forcedOffline.value))
    val state: StateFlow<PlaybackNetworkState> = _state.asStateFlow()

    val current: PlaybackNetworkState
        get() = _state.value

    /** The real network state, ignoring offline mode. */
    val networkState: StateFlow<PlaybackNetworkState> = _networkState.asStateFlow()

    fun publish(state: PlaybackNetworkState) {
        _networkState.value = state
        recompute()
    }

    fun setForcedOffline(forced: Boolean) {
        _forcedOffline.value = forced
        recompute()
    }

    private fun recompute() {
        val next = effective(_networkState.value, _forcedOffline.value)
        // Each transition gets a distinct instance, even when a publisher restores an earlier snapshot.
        _state.update { current -> if (current == next) current else next.copy() }
    }

    private fun effective(
        network: PlaybackNetworkState,
        forcedOffline: Boolean,
    ): PlaybackNetworkState = if (forcedOffline) network.copy(connected = false) else network
}
