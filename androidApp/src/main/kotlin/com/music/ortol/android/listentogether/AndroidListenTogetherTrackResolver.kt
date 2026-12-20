package com.music.ortol.android.listentogether

import com.music.ortol.shared.listentogether.ListenTogetherTrackResolver
import com.music.ortol.shared.listentogether.toSongItem
import com.music.ortol.shared.model.SongItem

internal fun androidListenTogetherTrackResolver(
    metadata: suspend (String) -> SongItem?,
    fallbackArtist: suspend () -> String,
): ListenTogetherTrackResolver =
    ListenTogetherTrackResolver { track ->
        metadata(track.id) ?: track.toSongItem(
            fallbackArtist = fallbackArtist(),
            omitNonPositiveDuration = true,
        )
    }
