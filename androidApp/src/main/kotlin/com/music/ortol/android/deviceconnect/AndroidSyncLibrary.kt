/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.android.deviceconnect

import android.content.Context
import com.music.ortol.android.playback.AudioCacheManager
import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.db.entities.toSongItem
import com.music.ortol.shared.model.AlbumTiny
import com.music.ortol.shared.model.ArtistTiny
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.sync.SyncLocalDownload
import com.music.ortol.shared.sync.SyncLocalLibrary
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/** Library sync's view of Android downloads (MediaStore, custom folder or app storage). */
internal class AndroidSyncLibrary(
    context: Context,
    private val audioCacheManager: AudioCacheManager,
    private val database: MusicDatabase,
    /** Runs after a received song is stored, so its lyrics are saved like a finished download's. */
    private val onImported: (SongItem) -> Unit = {},
) : SyncLocalLibrary {
    override val stateDirectory: File = File(context.filesDir, "library-sync").also { it.mkdirs() }

    private val paths = ConcurrentHashMap<String, String>()

    override suspend fun downloads(): List<SyncLocalDownload> {
        val entries = audioCacheManager.syncDownloads()
        val songs =
            database
                .dao()
                .getSongsByIds(entries.map { it.songId })
                .associateBy({ it.id }, { it.toSongItem() })
        paths.clear()
        return entries.map { entry ->
            paths[entry.songId] = entry.filePath
            SyncLocalDownload(
                song =
                    songs[entry.songId] ?: SongItem(
                        id = entry.songId,
                        title = entry.title,
                        thumbnail = entry.thumbnailUrl,
                        artists = listOf(ArtistTiny(id = null, name = entry.artist)),
                        album = entry.album?.let { AlbumTiny(id = null, name = it) },
                    ),
                mimeType = entry.mimeType ?: "application/octet-stream",
                size = entry.fileSize,
                fileKey = "${entry.filePath}|${entry.cachedAt}",
                addedAt = entry.cachedAt,
            )
        }
    }

    override fun openDownload(
        videoId: String,
        offset: Long,
    ): InputStream? = paths[videoId]?.let { audioCacheManager.openDownloadForSync(it, offset) }

    override suspend fun importDownload(
        song: SongItem,
        file: File,
        mimeType: String,
    ): Boolean = audioCacheManager.importSyncedDownload(song, file, mimeType).also { if (it) onImported(song) }
}
