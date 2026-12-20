package com.music.ortol.desktop.state.content

import com.music.ortol.shared.db.entities.PlaylistEntity
import com.music.ortol.shared.db.hasCompleteStoredSongs
import com.music.ortol.shared.model.SongItem
import kotlinx.coroutines.Job

internal fun hasCompleteStoredPlaylist(
    playlist: PlaylistEntity,
    songs: List<SongItem>,
): Boolean = playlist.hasCompleteStoredSongs(songs)

internal suspend fun awaitCompletePlaylist(
    loadJob: Job?,
    hasMore: () -> Boolean,
): Boolean {
    if (hasMore()) loadJob?.join()
    return !hasMore()
}
