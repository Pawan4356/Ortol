/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.sync

import com.music.ortol.shared.db.entities.PlaylistEntity
import com.music.ortol.shared.settings.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** Playlists made on a device (not saved YouTube playlists, not the built-in Liked/Downloaded lists). */
internal fun PlaylistEntity.isSyncable(): Boolean = browseId == null && isEditable && id.startsWith("LP") && '_' !in id

/**
 * Playlists the user keeps out of library sync. Every playlist syncs until it is switched off here. A playlist
 * switched off is neither sent to other devices nor changed by their copies. The choice stays on this device.
 */
object SyncPlaylistChoice {
    private val serializer = ListSerializer(String.serializer())
    private val _excluded = MutableStateFlow(load())
    val excluded: StateFlow<Set<String>> = _excluded.asStateFlow()

    fun isIncluded(playlistId: String): Boolean = playlistId !in _excluded.value

    fun setIncluded(
        playlistId: String,
        included: Boolean,
    ) {
        var changed = false
        _excluded.update { current ->
            (if (included) current - playlistId else current + playlistId).also { changed = it != current }
        }
        if (changed) {
            runCatching { Settings.shared.syncExcludedPlaylists = Json.encodeToString(serializer, _excluded.value.sorted()) }
        }
    }

    private fun load(): Set<String> =
        runCatching {
            val text = Settings.shared.syncExcludedPlaylists
            if (text.isBlank()) emptySet() else Json.decodeFromString(serializer, text).toSet()
        }.getOrDefault(emptySet())
}
