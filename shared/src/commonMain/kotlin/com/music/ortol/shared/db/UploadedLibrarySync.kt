package com.music.ortol.shared.db

import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.playlist.LibraryDeletionTracker
import kotlinx.coroutines.flow.first
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

suspend fun MusicDatabase.synchronizeUploadedSongs(songs: List<SongItem>) {
    val current = songs.filterNot { LibraryDeletionTracker.isDeleted(it) }
    val currentIds = current.mapTo(mutableSetOf()) { it.id }
    withDatabaseTransaction {
        syncRemoteLibraryItems(current, Clock.System.now().toLocalDateTime(TimeZone.UTC))
        dao().uploadedSongsByNameAsc().first().forEach { stored ->
            if (!stored.song.isLocal && stored.id !in currentIds) {
                dao().inLibrary(stored.id, null)
            }
        }
    }
}
