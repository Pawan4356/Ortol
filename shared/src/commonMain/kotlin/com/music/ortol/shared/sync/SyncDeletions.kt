/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.sync

import com.music.ortol.shared.settings.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The private "don't re-sync" list: songs and playlists deleted on this device. It never leaves the
 * device; it only stops the next sync from bringing them straight back.
 */
object SyncDeletions {
    @Serializable
    private data class Stored(
        val tracks: List<String> = emptyList(),
        val playlists: List<String> = emptyList(),
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow(load())
    val state: StateFlow<DoNotResync> = _state.asStateFlow()

    val count: Int get() = state.value.trackIds.size + state.value.playlistIds.size

    fun recordTracks(ids: Collection<String>) = change { it.copy(trackIds = it.trackIds + ids.filter(String::isNotBlank)) }

    /** Called when a song is downloaded again: the user wants it back. */
    fun forgetTracks(ids: Collection<String>) = change { it.copy(trackIds = it.trackIds - ids.toSet()) }

    fun recordPlaylists(ids: Collection<String>) = change { it.copy(playlistIds = it.playlistIds + ids.filter(String::isNotBlank)) }

    fun clear() = change { DoNotResync.EMPTY }

    private fun change(block: (DoNotResync) -> DoNotResync) {
        var changed = false
        _state.update { current -> block(current).also { changed = it != current } }
        if (changed) save(_state.value)
    }

    private fun load(): DoNotResync =
        runCatching {
            val text = Settings.shared.syncDoNotResync
            if (text.isBlank()) return DoNotResync.EMPTY
            val stored = json.decodeFromString(Stored.serializer(), text)
            DoNotResync(stored.tracks.toSet(), stored.playlists.toSet())
        }.getOrDefault(DoNotResync.EMPTY)

    private fun save(value: DoNotResync) {
        runCatching {
            Settings.shared.syncDoNotResync =
                json.encodeToString(Stored.serializer(), Stored(value.trackIds.sorted(), value.playlistIds.sorted()))
        }
    }
}
