package com.music.ortol.shared.utils

import kotlin.time.Clock

object OrtolClock {
    fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()
}
