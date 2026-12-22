/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.desktop.deviceconnect

import com.music.ortol.desktop.storage.DownloadManager
import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.db.entities.toSongItem
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.sync.SyncLocalDownload
import com.music.ortol.shared.sync.SyncLocalLibrary
import com.music.ortol.shared.utils.XdgUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/** Library sync's view of desktop downloads. */
internal class DesktopSyncLibrary(
    private val database: MusicDatabase,
) : SyncLocalLibrary {
    override val stateDirectory: File = File(XdgUtils.getXdgDataHome(), "ortol/library-sync").also { it.mkdirs() }

    private val files = ConcurrentHashMap<String, File>()

    override suspend fun downloads(): List<SyncLocalDownload> =
        withContext(Dispatchers.IO) {
            val entries = DownloadManager.syncDownloads()
            val songs =
                database
                    .dao()
                    .getSongsByIds(entries.map { it.first.songId })
                    .associateBy({ it.id }, { it.toSongItem() })
            files.clear()
            entries.map { (entry, file) ->
                files[entry.songId] = file
                SyncLocalDownload(
                    song = songs[entry.songId] ?: entry.toSongItem(),
                    mimeType = entry.mimeType ?: mimeForExtension(file.extension),
                    size = file.length(),
                    fileKey = "${file.absolutePath}|${file.lastModified()}",
                    addedAt = entry.downloadDate,
                )
            }
        }

    override fun openDownload(
        videoId: String,
        offset: Long,
    ): InputStream? {
        val file = files[videoId]?.takeIf(File::isFile) ?: return null
        return file.inputStream().also { input ->
            var remaining = offset
            while (remaining > 0) {
                val skipped = input.skip(remaining)
                if (skipped <= 0) {
                    input.close()
                    return null
                }
                remaining -= skipped
            }
        }
    }

    override suspend fun importDownload(
        song: SongItem,
        file: File,
        mimeType: String,
    ): Boolean = DownloadManager.importSyncedDownload(song, file, mimeType)

    private fun mimeForExtension(extension: String): String =
        when (extension.lowercase()) {
            "opus", "ogg" -> "audio/ogg"
            "m4a", "mp4" -> "audio/mp4"
            "webm" -> "audio/webm"
            "mp3" -> "audio/mpeg"
            "flac" -> "audio/flac"
            else -> "application/octet-stream"
        }
}
