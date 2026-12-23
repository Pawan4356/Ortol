/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.repository

import com.music.ortol.shared.api.lyrics.LyricsUtils
import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.db.entities.LyricsEntity
import com.music.ortol.shared.utils.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.MessageDigest

/**
 * Writes the lyrics saved for a downloaded song into its file, so other music players (and another device after
 * a sync) see them too. Lyrics usually arrive after the file is saved, so this runs whenever they are saved or
 * change. It remembers what it wrote to each song in [stateFile], so each version is written once.
 */
class DownloadLyricsEmbedder(
    private val scope: CoroutineScope,
    private val stateFile: File,
    private val lyricsFor: suspend (songId: String) -> String?,
    /**
     * Writes [lyrics] into the song's file: true when written, false when its format cannot hold them (it is
     * not tried again for these lyrics), null when it cannot be written now (gone, busy) and should be retried.
     */
    private val embed: suspend (songId: String, lyrics: String) -> Boolean?,
) {
    private val mutex = Mutex()
    private var written: MutableMap<String, String>? = null

    fun enqueue(songIds: Collection<String>) {
        if (songIds.isEmpty()) return
        val ids = songIds.toList()
        scope.launch {
            mutex.withLock {
                val state = loadState()
                var changed = false
                ids.forEach { id -> if (process(id, state)) changed = true }
                if (changed) saveState(state)
            }
        }
    }

    /** Forgets songs whose downloads were removed, so a new download gets its lyrics written again. */
    fun forget(songIds: Collection<String>) {
        if (songIds.isEmpty()) return
        val ids = songIds.toSet()
        scope.launch {
            mutex.withLock {
                val state = loadState()
                if (state.keys.removeAll(ids)) saveState(state)
            }
        }
    }

    private suspend fun process(
        songId: String,
        state: MutableMap<String, String>,
    ): Boolean {
        val lyrics =
            try {
                lyricsFor(songId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.e(TAG, "Could not read lyrics for $songId", e)
                null
            } ?: return false
        val fingerprint = fingerprint(lyrics)
        if (state[songId] == fingerprint) return false
        val result =
            try {
                embed(songId, lyrics)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.e(TAG, "Could not write lyrics into $songId", e)
                null
            } ?: return false
        if (!result) Logger.d(TAG, "Lyrics not written into $songId: its format has no lyrics tag here")
        state[songId] = fingerprint
        return true
    }

    private fun loadState(): MutableMap<String, String> =
        written ?: runCatching {
            stateFile
                .takeIf(File::isFile)
                ?.readLines()
                ?.mapNotNull { line -> line.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1] } }
                ?.toMap(HashMap())
        }.getOrNull().orEmpty().toMutableMap().also { written = it }

    private fun saveState(state: Map<String, String>) {
        runCatching {
            stateFile.parentFile?.mkdirs()
            val temp = File(stateFile.parentFile, "${stateFile.name}.tmp")
            temp.writeText(state.entries.joinToString("\n") { "${it.key}\t${it.value}" })
            if (!temp.renameTo(stateFile)) {
                stateFile.delete()
                temp.renameTo(stateFile)
            }
        }.onFailure { Logger.e(TAG, "Could not save embedded lyrics state", it) }
    }

    private fun fingerprint(lyrics: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(lyrics.encodeToByteArray())
            .take(12)
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val TAG = "DownloadLyricsEmbed"

        /** The lyrics to write for [songId]: the user's own lyrics first, then the provider's. */
        suspend fun savedLyrics(
            database: MusicDatabase,
            songId: String,
        ): String? {
            val entity = database.dao().cachedLyrics(songId) ?: return null
            val raw =
                entity.userLyrics?.takeIf(String::isNotBlank)
                    ?: entity.lyrics.takeIf { it.isNotBlank() && it != LyricsEntity.LYRICS_NOT_FOUND }
                    ?: return null
            return LyricsUtils.embeddableLyrics(raw)
        }
    }
}
