package com.music.ortol.android.playback

import com.metrolist.innertubex.extraction.AudioQuality
import com.music.ortol.shared.settings.Settings

internal fun playbackAudioQuality(): AudioQuality =
    try {
        AudioQuality.valueOf(Settings.shared.audioQuality)
    } catch (_: IllegalArgumentException) {
        AudioQuality.AUTO
    }
