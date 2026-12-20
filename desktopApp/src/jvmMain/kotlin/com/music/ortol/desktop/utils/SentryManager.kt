/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.desktop.utils

import com.music.ortol.shared.playback.PlaybackClientStats
import com.music.ortol.shared.settings.Settings

// Ortol ships without crash reporting. This no-op keeps the existing call sites compiling
// until the crash-report settings and onboarding page are removed.
object SentryManager {
    val isEnabled: Boolean = false

    fun initialize() = Unit

    fun setEnabled(enabled: Boolean) {
        Settings.shared.sentryEnabled = enabled
    }

    // Keeps the launch counter and stored counts bounded; nothing is sent.
    suspend fun reportPlaybackClientStats() {
        PlaybackClientStats.takeReportOnLaunch()
    }

    internal fun reportPreviousExit(previous: PreviousDesktopExit): Boolean = false

    fun shutdown() = Unit
}
