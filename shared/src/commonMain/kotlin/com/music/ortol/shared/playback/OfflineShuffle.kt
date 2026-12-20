package com.music.ortol.shared.playback

import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.db.entities.toSongItem
import com.music.ortol.shared.model.SongItem
import kotlinx.coroutines.flow.first

/**
 * Ortol offline mode: radio and autoplay cannot reach YouTube, so the queue keeps going
 * with a shuffle of downloaded songs instead.
 */
object OfflineShuffle {
    const val BATCH_SIZE = 25

    suspend fun nextSongs(
        database: MusicDatabase,
        queuedIds: Set<String>,
        limit: Int = BATCH_SIZE,
    ): List<SongItem> {
        val downloaded = database.dao().downloadedSongsByCreateDateAsc().first()
        if (downloaded.isEmpty()) return emptyList()
        // Prefer songs not already in the queue; once everything has been queued, start over.
        val fresh = downloaded.filterNot { it.id in queuedIds }
        return fresh
            .ifEmpty { downloaded }
            .shuffled()
            .take(limit)
            .map { it.toSongItem().copy(queueSourceTitle = QUEUE_SOURCE_AUTO_MIX) }
    }
}
