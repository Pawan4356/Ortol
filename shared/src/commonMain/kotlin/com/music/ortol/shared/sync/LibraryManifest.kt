/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What one device holds: its downloaded songs and its playlists. Devices exchange manifests and then
 * move only the files the other side is missing. Likes, history, stats and settings never sync.
 */
@Serializable
data class LibraryManifest(
    val version: Int = VERSION,
    val deviceId: String,
    val deviceName: String = "",
    val updatedAt: Long,
    val tracks: List<SyncTrack> = emptyList(),
    val playlists: List<SyncPlaylist> = emptyList(),
) {
    companion object {
        const val VERSION = 1

        val json =
            Json {
                ignoreUnknownKeys = true
                explicitNulls = false
                encodeDefaults = true
            }

        fun decode(text: String): LibraryManifest = json.decodeFromString(serializer(), text)
    }

    fun encode(): String = json.encodeToString(serializer(), this)
}

/** A downloaded song. [videoId] identifies the song across devices; [sha256] verifies the transferred file. */
@Serializable
data class SyncTrack(
    val videoId: String,
    val sha256: String,
    val size: Long,
    val format: String,
    val title: String,
    val artist: String = "",
    val album: String? = null,
    val durationSec: Int? = null,
    val thumbnailUrl: String? = null,
    val addedAt: Long = 0L,
)

/** A local playlist, matched across devices by the [id] it was given on the device that created it. */
@Serializable
data class SyncPlaylist(
    val id: String,
    val name: String,
    val trackIds: List<String>,
    val updatedAt: Long,
    val originDeviceId: String = "",
)
