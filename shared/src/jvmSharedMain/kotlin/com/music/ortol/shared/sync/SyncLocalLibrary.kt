/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.sync

import com.music.ortol.shared.model.SongItem
import java.io.File
import java.io.InputStream

/** A downloaded song as the platform stores it. */
data class SyncLocalDownload(
    val song: SongItem,
    val mimeType: String,
    val size: Long,
    /** Changes whenever the stored file changes (path, URI or modification time), so its hash is recomputed. */
    val fileKey: String,
    val addedAt: Long,
)

/** The platform's download store, as library sync sees it. */
interface SyncLocalLibrary {
    /** Private folder for the hash cache and partly received files. */
    val stateDirectory: File

    suspend fun downloads(): List<SyncLocalDownload>

    /** Opens a downloaded song's file positioned at [offset], or null when it is gone. */
    fun openDownload(
        videoId: String,
        offset: Long = 0L,
    ): InputStream?

    /** Stores a received file as a download, exactly as a finished YouTube download would be stored. */
    suspend fun importDownload(
        song: SongItem,
        file: File,
        mimeType: String,
    ): Boolean
}

internal fun InputStream.skipFully(count: Long): InputStream {
    var remaining = count
    while (remaining > 0) {
        val skipped = skip(remaining)
        if (skipped > 0) {
            remaining -= skipped
        } else if (read() >= 0) {
            remaining--
        } else {
            close()
            throw java.io.EOFException("File is shorter than the requested offset")
        }
    }
    return this
}
