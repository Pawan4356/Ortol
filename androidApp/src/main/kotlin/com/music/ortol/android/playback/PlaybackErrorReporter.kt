package com.music.ortol.android.playback

import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.playback.PlaybackErrorContext
import com.music.ortol.shared.youtube.playback.PlaybackResource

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
}
