package com.music.ortol.shared.db

import com.music.ortol.shared.db.daos.HistoryRow
import com.music.ortol.shared.db.entities.Event
import com.music.ortol.shared.db.entities.HistoryProvenance
import com.music.ortol.shared.db.entities.HistorySnapshot
import com.music.ortol.shared.model.AlbumTiny
import com.music.ortol.shared.model.ArtistTiny
import com.music.ortol.shared.model.SongItem
import kotlinx.datetime.TimeZone
import kotlinx.datetime.offsetAt
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.time.Instant

data class StoredHistoryPlay(
    val legacyId: Long,
    val songId: String,
    val title: String,
    val artists: String,
    val album: String?,
    val duration: Long?,
    val thumbnailUrl: String?,
    val playedAt: Long,
    val source: String,
    val remoteFeedbackToken: String?,
    val remoteSynced: Boolean,
)

data class StoredHistoryRow(
    val id: Long,
    val songId: String,
    val title: String,
    val artists: String,
    val album: String?,
    val duration: Long?,
    val thumbnailUrl: String?,
    val playedAt: Long,
    val source: String,
    val remoteFeedbackToken: String?,
    val playTimeMs: Long?,
    val artistNames: List<String>? = null,
    val albumId: String? = null,
    val remoteDateLabel: String? = null,
    val remoteOrder: Int = 0,
)

data class HistoryTotals(
    val playCount: Int,
    val playTimeMs: Long,
)

private fun Long.historyTimestamp() = Instant.fromEpochMilliseconds(this).toLocalDateTime(TimeZone.UTC)

/** The device's current UTC offset at [epochMs], stored with a local play so statistics keep its local hour and day. */
fun localUtcOffsetMinutes(epochMs: Long): Int =
    TimeZone
        .currentSystemDefault()
        .offsetAt(Instant.fromEpochMilliseconds(epochMs))
        .totalSeconds / 60

const val HISTORY_SNAPSHOT_ARTIST_MATCH_SQL =
    "((blocked_snapshot.artistNamesJson IS NOT NULL AND instr(lower(blocked_snapshot.artistNamesJson), lower(?)) > 0) " +
        "OR (blocked_snapshot.artistNamesJson IS NULL AND lower(trim(blocked_snapshot.artists)) = lower(trim(?))))"

data class HistorySyncRow(
    val id: Long,
    val songId: String,
    val playedAt: Long,
    val source: String,
    val remoteFeedbackToken: String?,
    val playTimeMs: Long?,
    val remoteSynced: Boolean,
    val remoteAccountKey: String? = null,
    val remoteDateLabel: String? = null,
    val remoteOrder: Int = 0,
)

suspend fun MusicDatabase.importHistorySources(
    sources: List<Pair<String, List<StoredHistoryPlay>>>,
    afterInsert: (suspend (Int) -> Unit)? = null,
) {
    withDatabaseTransaction {
        val dao = dao()
        check(dao.historyImportEnabled() != false) { "Legacy history import is disabled for this restored backup" }
        var index = 0
        sources.forEach { (source, plays) ->
            plays.forEach { play ->
                if (dao.historyProvenance(source, play.legacyId) != null) return@forEach
                val copied = dao.copiedHistoryProvenance(source, play.legacyId, play.songId, play.playedAt, play.remoteFeedbackToken)
                val eventId =
                    if (copied != null) {
                        copied.eventId?.let {
                            dao.updateCopiedHistoryEvent(it, play.playedAt.historyTimestamp(), play.source, play.remoteSynced)
                            dao.insert(
                                HistorySnapshot(
                                    it,
                                    play.title,
                                    play.artists,
                                    play.album,
                                    play.duration,
                                    play.thumbnailUrl,
                                    play.remoteFeedbackToken,
                                    Json.encodeToString(listOf(play.artists.trim()).filter(String::isNotBlank)),
                                ),
                            )
                        }
                        copied.eventId
                    } else {
                        if (dao.getSongById(play.songId) == null) {
                            dao.upsertHistorySong(
                                SongItem(
                                    id = play.songId,
                                    title = play.title,
                                    thumbnail = play.thumbnailUrl,
                                    artists =
                                        play.artists
                                            .takeIf(String::isNotBlank)
                                            ?.let { listOf(ArtistTiny(null, it)) }
                                            .orEmpty(),
                                    album = play.album?.let { AlbumTiny(null, it) },
                                    duration = play.duration,
                                ),
                            )
                        }
                        val token = play.remoteFeedbackToken?.takeIf { dao.eventIdForToken(it) == null }
                        val inserted =
                            dao.insert(
                                Event(
                                    songId = play.songId,
                                    timestamp = play.playedAt.historyTimestamp(),
                                    playTime = 0,
                                    playTimeKnown = false,
                                    source = play.source,
                                    remoteFeedbackToken = token,
                                    remoteSynced = play.remoteSynced,
                                ),
                            )
                        check(inserted > 0) { "Failed to import history event" }
                        dao.insert(
                            HistorySnapshot(
                                inserted,
                                play.title,
                                play.artists,
                                play.album,
                                play.duration,
                                play.thumbnailUrl,
                                play.remoteFeedbackToken,
                                Json.encodeToString(listOf(play.artists.trim()).filter(String::isNotBlank)),
                            ),
                        )
                        inserted
                    }
                dao.insert(HistoryProvenance(source, play.legacyId, play.songId, play.playedAt, play.remoteFeedbackToken, eventId))
                afterInsert?.invoke(index++)
            }
        }
    }
}

suspend fun MusicDatabase.recordHistoryPlay(
    song: SongItem,
    playedAt: Long,
    source: String = "LOCAL",
    token: String? = null,
    remoteSynced: Boolean = false,
    playTimeMs: Long? = null,
    remoteDateLabel: String? = null,
    remoteOrder: Int = 0,
    remoteAccountKey: String? = null,
    utcOffsetMinutes: Int? = null,
): Long? {
    if (song.id.isBlank()) return null
    return withDatabaseTransaction {
        val dao = dao()
        if (token != null && (dao.eventIdForToken(token) != null || dao.snapshotEventIdForToken(token) != null)) {
            return@withDatabaseTransaction null
        }
        dao.upsertHistorySong(song)
        val id =
            dao.insert(
                Event(
                    songId = song.id,
                    timestamp = playedAt.historyTimestamp(),
                    playTime = playTimeMs ?: 0,
                    playTimeKnown =
                        playTimeMs != null,
                    source = source,
                    remoteFeedbackToken = token,
                    remoteSynced = remoteSynced,
                    remoteDateLabel = remoteDateLabel,
                    remoteAccountKey = remoteAccountKey,
                    remoteOrder = remoteOrder,
                    utcOffsetMinutes = utcOffsetMinutes,
                    playlistId = song.queuePlaylistId.takeIf { source == "LOCAL" },
                ),
            )
        if (id > 0) {
            if (source == "LOCAL" && playTimeMs != null && playTimeMs > 0) {
                dao.incrementTotalPlayTime(song.id, playTimeMs)
            }
            dao.insert(
                HistorySnapshot(
                    id,
                    song.title,
                    song.artists.joinToString(", ") {
                        it.name
                    },
                    song.album?.name,
                    song.duration,
                    song.thumbnail,
                    token,
                    Json.encodeToString(song.artists.map { it.name.trim() }),
                    song.album?.id?.takeIf(String::isNotBlank),
                ),
            )
        }
        id.takeIf { it > 0 }
    }
}

suspend fun MusicDatabase.history(): List<StoredHistoryRow> = dao().historyRows().map { it.toStoredHistoryRow() }

internal fun HistoryRow.toStoredHistoryRow(): StoredHistoryRow {
    val row = this
    val event = row.event
    val hasSnapshot = row.snapshotEventId != null
    return StoredHistoryRow(
        id = event.id,
        songId = event.songId,
        title = row.snapshotTitle ?: row.title,
        artists = row.snapshotArtists ?: row.artists.orEmpty(),
        album = if (hasSnapshot) row.snapshotAlbum else row.album,
        duration = if (hasSnapshot) row.snapshotDuration else row.duration?.takeIf { it > 0 },
        thumbnailUrl = if (hasSnapshot) row.snapshotThumbnailUrl else row.thumbnailUrl,
        playedAt = event.timestamp.toInstant(TimeZone.UTC).toEpochMilliseconds(),
        source = event.source,
        remoteDateLabel = event.remoteDateLabel,
        remoteOrder = event.remoteOrder,
        remoteFeedbackToken = row.snapshotToken ?: event.remoteFeedbackToken,
        playTimeMs = event.playTime.takeIf { event.playTimeKnown },
        artistNames =
            if (hasSnapshot) {
                row.snapshotArtistNamesJson?.let { Json.decodeFromString<List<String>>(it) }
                    ?: listOfNotNull(row.snapshotArtists?.takeIf(String::isNotBlank))
            } else {
                null
            },
        albumId = if (hasSnapshot) row.snapshotAlbumId else row.catalogAlbumId,
    )
}

data class HistoryCursor(
    val playedAt: Long,
    val id: Long,
    val remoteOrder: Int = 0,
)

suspend fun MusicDatabase.recentVisibleHistory(
    limit: Int,
    sinceMs: Long? = null,
    untilMs: Long? = null,
    before: HistoryCursor? = null,
    catalogArtistIds: Boolean = false,
): List<StoredHistoryRow> = visibleHistoryRows(limit, sinceMs, untilMs, before, catalogArtistIds)

suspend fun MusicDatabase.deleteHistoryEntries(ids: Set<Long>) {
    if (ids.isEmpty()) return
    val chunks = ids.toList().chunked(500)
    withDatabaseTransaction {
        chunks.forEach { dao().deleteHistoryIds(it) }
    }
}
