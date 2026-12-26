/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.sync

import com.music.ortol.shared.model.SongItem
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What one device holds: its downloaded songs and its playlists. Devices exchange manifests and then
 * move only the files the other side is missing. Liked songs travel as a list of ids (when the user allows
 * it) and arrive as a separate playlist; they never change the other device's own likes. History, stats and
 * settings never sync.
 */
@Serializable
data class LibraryManifest(
    val version: Int = VERSION,
    val deviceId: String,
    val deviceName: String = "",
    val updatedAt: Long,
    val tracks: List<SyncTrack> = emptyList(),
    val playlists: List<SyncPlaylist> = emptyList(),
    /** Metadata for playlist songs this device has not downloaded, so a copied playlist can still list them. */
    val extraSongs: List<SongItem> = emptyList(),
    /** This device's liked songs, newest first. Empty when the user keeps likes out of sync. */
    val likedTrackIds: List<String> = emptyList(),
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
    /** Full metadata, so the receiving device shows the song exactly as the sender does. */
    val song: SongItem? = null,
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
