/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.android.ui.menu

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.music.ortol.android.playback.PlayerConnection
import com.music.ortol.android.ui.component.AdaptiveModalBottomSheet
import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.ui.menu.SongDetailsContent
import com.music.ortol.shared.youtube.playback.PlaybackResource
import org.koin.compose.koinInject

@Composable
fun SongDetailsSheet(
    song: SongItem?,
    playbackResource: PlaybackResource? = null,
    volume: Float? = null,
    onDismiss: () -> Unit,
) {
    val database: MusicDatabase = koinInject()
    val playerConnection: PlayerConnection = koinInject()
    val currentResource by playerConnection.currentPlaybackResource.collectAsState()
    val currentVolume by playerConnection.volume.collectAsState()
    AdaptiveModalBottomSheet(onDismissRequest = onDismiss) {
        SongDetailsContent(song, database, playbackResource ?: currentResource, volume ?: currentVolume)
    }
}
