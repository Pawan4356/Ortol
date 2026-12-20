package com.music.ortol.shared.utils

import com.music.ortol.shared.BuildConfig

// Ortol ships without crash reporting, so the opt-in UI stays hidden on every build.
@Suppress("UNUSED_PARAMETER")
fun isCrashReportingAvailable(appVersion: String = BuildConfig.APP_VERSION): Boolean = false
