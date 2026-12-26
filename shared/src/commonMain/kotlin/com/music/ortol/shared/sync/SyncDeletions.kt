/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.sync

import com.music.ortol.shared.settings.Settings
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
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

    private val _removedHere = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /**
     * Fires when something a paired device also has is deleted on this device, so the app can say the other
     * device keeps its copy. Fires at most once per deletion, however many songs it removes.
     */
    val removedHere: SharedFlow<Unit> = _removedHere.asSharedFlow()

    @Volatile private var peerKnownIds: Set<String>? = null

    /** Remembers what a paired device had at the last sync, so only deletions of shared items get the notice. */
    fun rememberPeerItems(ids: Collection<String>) {
        val updated = knownIds() + ids.filter(String::isNotBlank)
        if (updated.size == knownIds().size) return
        peerKnownIds = updated
        runCatching { Settings.shared.syncPeerKnownIds = json.encodeToString(peerIdsSerializer, updated.sorted()) }
    }

    private fun knownIds(): Set<String> =
        peerKnownIds ?: runCatching {
            val text = Settings.shared.syncPeerKnownIds
            if (text.isBlank()) emptySet() else json.decodeFromString(peerIdsSerializer, text).toSet()
        }.getOrDefault(emptySet()).also { peerKnownIds = it }

    private val peerIdsSerializer = ListSerializer(String.serializer())

    fun recordTracks(ids: Collection<String>) =
        change(notifyFor = ids) { it.copy(trackIds = it.trackIds + ids.filter(String::isNotBlank)) }

    /** Called when a song is downloaded again: the user wants it back. */
    fun forgetTracks(ids: Collection<String>) = change { it.copy(trackIds = it.trackIds - ids.toSet()) }

    fun recordPlaylists(ids: Collection<String>) =
        change(notifyFor = ids) { it.copy(playlistIds = it.playlistIds + ids.filter(String::isNotBlank)) }

    fun clear() = change { DoNotResync.EMPTY }

    private fun change(
        notifyFor: Collection<String> = emptyList(),
        block: (DoNotResync) -> DoNotResync,
    ) {
        var changed = false
        _state.update { current -> block(current).also { changed = it != current } }
        if (changed) {
            save(_state.value)
            if (notifyFor.isNotEmpty()) {
                val known = knownIds()
                if (notifyFor.any { it in known }) _removedHere.tryEmit(Unit)
            }
        }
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
