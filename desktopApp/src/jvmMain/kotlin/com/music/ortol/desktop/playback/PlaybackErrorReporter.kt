package com.music.ortol.desktop.playback

import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.playback.PlaybackErrorContext
import com.music.ortol.shared.playback.PlaybackFailure
import com.music.ortol.shared.youtube.playback.PlaybackResource

// Ortol ships without crash reporting; playback errors stay in the local playback log.
internal object PlaybackErrorReporter {
    fun setActivePlayback(
        song: SongItem,
        resource: PlaybackResource?,
    ) = Unit

    fun clearActivePlayback() = Unit

    fun report(
        error: Throwable,
        context: PlaybackErrorContext,
    ) = Unit

    fun report(
        failure: PlaybackFailure,
        context: PlaybackErrorContext,
    ) = Unit
}
