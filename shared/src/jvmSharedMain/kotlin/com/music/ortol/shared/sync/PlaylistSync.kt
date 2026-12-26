/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.sync

import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.db.entities.PlaylistEntity
import com.music.ortol.shared.db.entities.PlaylistSongMap
import com.music.ortol.shared.db.entities.toSongItem
import com.music.ortol.shared.db.upsertHistorySongs
import com.music.ortol.shared.db.withDatabaseTransaction
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.state.SongLikeState
import kotlinx.coroutines.flow.first
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

/** This device's playlists that library sync sends, with the songs in them. */
internal suspend fun MusicDatabase.localSyncPlaylists(deviceId: String): Pair<List<SyncPlaylist>, List<SongItem>> {
    val songs = LinkedHashMap<String, SongItem>()
    val playlists =
        dao().allPlaylists().first().filter { it.isSyncable() && SyncPlaylistChoice.isIncluded(it.id) }.map { entity ->
            val members = dao().playlistSongs(entity.id).first()
            members.forEach { songs.putIfAbsent(it.song.id, it.song.toSongItem()) }
            SyncPlaylist(
                id = entity.id,
                name = entity.name,
                trackIds = members.map { it.song.id },
                updatedAt = (entity.lastUpdateTime ?: entity.createdAt)?.toInstant(TimeZone.UTC)?.toEpochMilliseconds() ?: 0L,
                originDeviceId = deviceId,
            )
        }
    return playlists to songs.values.toList()
}

/**
 * This device's liked songs for the manifest, most recently liked first. Likes live in [SongLikeState] (the
 * database's liked column is only a legacy copy), the same list the Liked screen shows.
 */
internal fun localLikedSongs(): List<SongItem> {
    val songs = SongLikeState.likedSongs.value.associateBy { it.id }
    val recency = SongLikeState.likedSongRecency.value
    return (recency.mapNotNull(songs::get) + songs.values).distinctBy { it.id }
}

/** This device's copy of a playlist sync keeps outside the manifest (a "Liked on …" list), to compare with a peer's. */
internal suspend fun MusicDatabase.localPlaylistSnapshot(id: String): SyncPlaylist? {
    val entity = dao().findPlaylistEntity(id)?.takeIf { it.id == id } ?: return null
    return SyncPlaylist(id = entity.id, name = entity.name, trackIds = dao().playlistSongs(id).first().map { it.song.id }, updatedAt = 0L)
}

/**
 * Creates or replaces a playlist with a peer's copy. Songs this device has no record of are added from
 * [knownSongs]; songs with no metadata anywhere are left out.
 */
internal suspend fun MusicDatabase.applySyncPlaylist(
    playlist: SyncPlaylist,
    knownSongs: Map<String, SongItem>,
) {
    val updated = Instant.fromEpochMilliseconds(playlist.updatedAt).toLocalDateTime(TimeZone.UTC)
    withDatabaseTransaction {
        val dao = dao()
        val missing = playlist.trackIds.distinct().filter { dao.getSongById(it) == null }
        dao.upsertHistorySongs(missing.mapNotNull(knownSongs::get))
        val present = playlist.trackIds.filter { it !in missing || it in knownSongs }
        val existing = dao.findPlaylistEntity(playlist.id)?.takeIf { it.id == playlist.id }
        dao.upsert(
            existing?.copy(name = playlist.name, lastUpdateTime = updated)
                ?: PlaylistEntity(
                    id = playlist.id,
                    name = playlist.name,
                    createdAt = updated,
                    lastUpdateTime = updated,
                    bookmarkedAt = Clock.System.now().toLocalDateTime(TimeZone.UTC),
                    isLocal = true,
                ),
        )
        dao.clearPlaylist(playlist.id)
        present.forEachIndexed { index, songId ->
            dao.insert(PlaylistSongMap(playlistId = playlist.id, songId = songId, position = index))
        }
    }
}
