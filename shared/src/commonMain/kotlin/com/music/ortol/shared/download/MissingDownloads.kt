/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.download

import com.music.ortol.shared.settings.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlin.concurrent.Volatile

/**
 * Downloaded songs whose files vanished outside the app (a file manager, a wiped SD card, a cleared folder). The
 * library keeps their metadata and videoId, so each one can be downloaded again from YouTube.
 */
object MissingDownloads {
    private val json = Json { ignoreUnknownKeys = true }
    private val _ids = MutableStateFlow(load())
    val ids: StateFlow<Set<String>> = _ids.asStateFlow()

    /** Set by the platform once its download manager runs; queues the songs and returns how many it queued. */
    @Volatile
    var redownloader: (suspend (List<String>) -> Int)? = null

    fun record(ids: Collection<String>) = change { it + ids.filter(String::isNotBlank) }

    /** Called when a song is downloaded again or its download is removed on purpose. */
    fun forget(ids: Collection<String>) = change { it - ids.toSet() }

    /** Queues every missing song; the ones that could not be queued (no longer in the library) are forgotten. */
    suspend fun redownloadAll(): Int {
        val redownload = redownloader ?: return 0
        val missing = ids.value.toList()
        if (missing.isEmpty()) return 0
        val queued = redownload(missing)
        if (queued == 0) forget(missing)
        return queued
    }

    private fun change(block: (Set<String>) -> Set<String>) {
        var changed = false
        _ids.update { current -> block(current).also { changed = it != current } }
        if (changed) runCatching { Settings.shared.missingDownloads = json.encodeToString(_ids.value.sorted()) }
    }

    private fun load(): Set<String> =
        runCatching {
            Settings.shared.missingDownloads
                .takeIf { it.isNotBlank() }
                ?.let { json.decodeFromString<List<String>>(it).toSet() }
                .orEmpty()
        }.getOrDefault(emptySet())
}
