package com.music.ortol.android.data

import com.music.ortol.shared.api.lastfm.LastFmListen
import com.music.ortol.shared.db.HistoryCursor
import com.music.ortol.shared.db.HistoryStatGroup
import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.db.RemoteHistoryDate
import com.music.ortol.shared.db.daos.DatabaseDao
import com.music.ortol.shared.db.deleteHistoryEntries
import com.music.ortol.shared.db.entities.Event
import com.music.ortol.shared.db.entities.RelatedSongMap
import com.music.ortol.shared.db.historyArtistStatistics
import com.music.ortol.shared.db.historySongStatistics
import com.music.ortol.shared.db.historyStatisticsSnapshot
import com.music.ortol.shared.db.localUtcOffsetMinutes
import com.music.ortol.shared.db.parseHistoryDate
import com.music.ortol.shared.db.recentVisibleHistory
import com.music.ortol.shared.db.refreshYouTubeHistory
import com.music.ortol.shared.db.statisticsSongs
import com.music.ortol.shared.db.syncYouTubeHistory
import com.music.ortol.shared.db.updateHistoryEntry
import com.music.ortol.shared.db.upsertHistorySong
import com.music.ortol.shared.db.visibleHistoryIds
import com.music.ortol.shared.db.visibleHistoryPage
import com.music.ortol.shared.db.withDatabaseTransaction
import com.music.ortol.shared.model.HistorySortMode
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.model.SortDirection
import com.music.ortol.shared.model.isNonMusicalVideo
import com.music.ortol.shared.model.isPodcast
import com.music.ortol.shared.settings.Settings
import com.music.ortol.shared.state.GlobalYouTubeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import timber.log.Timber
import java.util.Locale
import kotlin.time.Instant

private const val HISTORY_LOG_TAG = "PlayHistory"
private const val RELATED_SONGS_LIMIT = 20

data class HistoryEntry(
    val id: Long,
    val songId: String,
    val title: String,
    val artists: String,
    val album: String?,
    val duration: Long?,
    val playTimeMs: Long?,
    val thumbnailUrl: String?,
    val playedAt: Long,
    val source: String,
    val remoteFeedbackToken: String?,
    val remoteDateLabel: String? = null,
    val remoteOrder: Int = 0,
)

data class HistorySongStat(
    val songId: String,
    val title: String,
    val artists: String,
    val album: String?,
    val thumbnailUrl: String?,
    val playCount: Int,
    val totalPlayTimeMs: Long,
    val lastPlayedAt: Long,
)

data class HistoryArtistStat(
    val name: String,
    val playCount: Int,
    val totalPlayTimeMs: Long,
    val thumbnailUrl: String?,
)

class PlayHistoryRepository(
    private val database: MusicDatabase,
    private val dao: DatabaseDao,
) {
    private val relatedSongsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun getRecentHistory(
        limit: Int = 500,
        before: HistoryCursor? = null,
    ): List<HistoryEntry> =
        withContext(Dispatchers.Default) {
            database.recentVisibleHistory(limit, before = before, catalogArtistIds = true).map {
                HistoryEntry(
                    it.id,
                    it.songId,
                    it.title,
                    it.artists,
                    it.album,
                    it.duration,
                    it.playTimeMs,
                    it.thumbnailUrl,
                    it.playedAt,
                    it.source,
                    it.remoteFeedbackToken,
                    remoteDateLabel = it.remoteDateLabel,
                    remoteOrder = it.remoteOrder,
                )
            }
        }

    suspend fun getHistoryPage(
        limit: Int,
        offset: Int,
        query: String,
        sortMode: HistorySortMode,
        direction: SortDirection,
    ): List<HistoryEntry> =
        database.visibleHistoryPage(limit, offset, query, sortMode, direction, catalogArtistIds = true).map {
            HistoryEntry(
                it.id,
                it.songId,
                it.title,
                it.artists,
                it.album,
                it.duration,
                it.playTimeMs,
                it.thumbnailUrl,
                it.playedAt,
                it.source,
                it.remoteFeedbackToken,
                remoteDateLabel = it.remoteDateLabel,
                remoteOrder = it.remoteOrder,
            )
        }

    suspend fun getHistoryIds(query: String): Set<Long> = database.visibleHistoryIds(query, catalogArtistIds = true)

    suspend fun getStatisticsSongs(groups: List<HistoryStatGroup>): List<SongItem> = database.statisticsSongs(groups)

    suspend fun getStatisticsSnapshot(
        sinceMs: Long,
        untilMs: Long,
        lastFm: List<LastFmListen> = emptyList(),
    ) = database.historyStatisticsSnapshot(sinceMs, untilMs, catalogArtistIds = true, lastFm = lastFm)

    suspend fun getMostPlayed(
        limit: Int = 20,
        sinceMs: Long = 0L,
        untilMs: Long = Long.MAX_VALUE,
    ): List<HistorySongStat> =
        withContext(Dispatchers.IO) {
            database.historySongStatistics(sinceMs, untilMs, catalogArtistIds = true).take(limit).map {
                HistorySongStat(it.songId, it.title, it.artists, it.album, it.thumbnailUrl, it.playCount, it.playTimeMs, it.lastPlayedAt)
            }
        }

    suspend fun getArtistStats(
        limit: Int = 20,
        sinceMs: Long = 0L,
        untilMs: Long = Long.MAX_VALUE,
    ): List<HistoryArtistStat> =
        withContext(Dispatchers.IO) {
            database.historyArtistStatistics(sinceMs, untilMs, catalogArtistIds = true).take(limit).map {
                HistoryArtistStat(it.name, it.playCount, it.playTimeMs, it.thumbnailUrl)
            }
        }

    suspend fun recordLocalPlay(
        song: SongItem,
        playTimeMs: Long,
    ) = withContext(Dispatchers.IO) {
        if (song.id.isBlank()) return@withContext
        val playedAt = System.currentTimeMillis()
        val utcOffsetMinutes = localUtcOffsetMinutes(playedAt)
        database.withDatabaseTransaction {
            dao.upsertHistorySong(song)
            dao.incrementTotalPlayTime(song.id, playTimeMs)
            dao.insert(
                Event(
                    songId = song.id,
                    timestamp = Instant.fromEpochMilliseconds(playedAt).toLocalDateTime(TimeZone.UTC),
                    playTime = playTimeMs,
                    source = "LOCAL",
                    utcOffsetMinutes = utcOffsetMinutes,
                    playlistId = song.queuePlaylistId,
                ),
            )
        }
        Timber.tag(HISTORY_LOG_TAG).d(
            "local play recorded songId=%s playTimeMs=%d artists=%d",
            song.id,
            playTimeMs,
            song.artists.size,
        )
        // Keep the optional network fetch out of the ordered history writes.
        if (Settings.shared.useLocalHomeRecommendations) {
            relatedSongsScope.launch { recordRelatedSongs(song.id) }
        }
    }

    /** Stores the songs YouTube relates to [songId] for history-based Quick picks. */
    private suspend fun recordRelatedSongs(songId: String) {
        // Local files have no YouTube watch id, so their relations cannot be fetched.
        if (songId.startsWith("local_")) return
        try {
            if (dao.hasRelatedSongs(songId)) return
            val related =
                GlobalYouTubeRepository.instance
                    .startRadio(songId)
                    .filter { it.id.isNotBlank() && it.id != songId && !it.isNonMusicalVideo && !it.isPodcast }
                    .distinctBy { it.id }
                    .take(RELATED_SONGS_LIMIT)
            if (related.isEmpty()) return
            database.withDatabaseTransaction {
                // Recheck inside the transaction: overlapping qualified plays of the
                // same seed could both pass the check above before either write.
                if (dao.hasRelatedSongs(songId)) return@withDatabaseTransaction
                related.forEach { relatedSong ->
                    dao.upsertHistorySong(relatedSong)
                    dao.insert(RelatedSongMap(songId = songId, relatedSongId = relatedSong.id))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(HISTORY_LOG_TAG).w("related songs fetch failed type=%s", e::class.simpleName)
        }
    }

    suspend fun deleteHistoryEntries(
        ids: Set<Long>,
        deleteRemote: Boolean = false,
    ) = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        database.deleteHistoryEntries(
            ids,
            removeRemote =
                if (deleteRemote) {
                    { tokens -> GlobalYouTubeRepository.instance.removeHistoryItems(tokens) }
                } else {
                    null
                },
        )
    }

    suspend fun updateHistoryEntry(
        id: Long,
        title: String,
        artists: String,
        album: String?,
    ) = withContext(Dispatchers.IO) {
        database.updateHistoryEntry(id, title, artists, album)
    }

    suspend fun syncFromYouTubeHistory() = withContext(Dispatchers.IO) { database.syncYouTubeHistory(::parseRemoteDate) }

    suspend fun refreshFromYouTubeHistory() = withContext(Dispatchers.IO) { database.refreshYouTubeHistory(::parseRemoteDate) }

    private fun parseRemoteDate(
        playedText: String,
        now: Long,
        contentLanguage: String,
    ): RemoteHistoryDate? = parseHistoryDate(playedText, now, Locale.forLanguageTag(contentLanguage))
}
