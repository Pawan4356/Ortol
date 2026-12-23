package com.music.ortol.shared.playlist

import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.model.SearchFilter
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.state.GlobalYouTubeRepository
import com.music.ortol.shared.youtube.logging.YtLogger
import com.music.ortol.shared.youtube.playback.PlaybackNetworkStateStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.koin.mp.KoinPlatform
import kotlin.math.abs

/** One row of an imported playlist file. */
data class ImportTrack(
    val title: String,
    val artists: List<String>,
    val album: String? = null,
    val durationSeconds: Long? = null,
) {
    val label: String get() = if (artists.isEmpty()) title else "$title — ${artists.joinToString(", ")}"
}

/**
 * Reads playlist CSVs: Exportify exports of Spotify playlists and Liked Songs, and simple
 * title/artist sheets. Columns are found by their header; without one, the first column is the
 * title and the second the artist.
 */
object PlaylistCsv {
    private val titleHeaders = listOf("track name", "title", "song", "song name", "name", "track")
    private val artistHeaders = listOf("artist name(s)", "artist names", "artist name", "artists", "artist")
    private val albumHeaders = listOf("album name", "album")
    private val durationMsHeaders = listOf("duration (ms)", "duration_ms", "duration ms")
    private val durationHeaders = listOf("duration", "length", "time")

    fun parse(text: String): List<ImportTrack> {
        val rows = parseRows(text.removePrefix("﻿")).filter { row -> row.any { it.isNotBlank() } }
        if (rows.isEmpty()) return emptyList()
        val header = rows.first().map { it.trim().lowercase() }

        fun column(names: List<String>): Int = names.firstNotNullOfOrNull { name -> header.indexOf(name).takeIf { it >= 0 } } ?: -1
        val titleColumn = column(titleHeaders)
        val hasHeader = titleColumn >= 0
        val title = if (hasHeader) titleColumn else 0
        val artist = if (hasHeader) column(artistHeaders) else 1
        val album = if (hasHeader) column(albumHeaders) else -1
        val durationMs = if (hasHeader) column(durationMsHeaders) else -1
        val duration = if (hasHeader) column(durationHeaders) else -1
        return rows.drop(if (hasHeader) 1 else 0).mapNotNull { row ->
            val name = row.getOrNull(title)?.trim().orEmpty()
            if (name.isEmpty()) return@mapNotNull null
            ImportTrack(
                title = name,
                artists = row.getOrNull(artist)?.let(::splitArtists).orEmpty(),
                album = row.getOrNull(album)?.trim()?.takeIf { it.isNotEmpty() },
                durationSeconds =
                    row.getOrNull(durationMs)?.trim()?.toLongOrNull()?.let { it / 1000 }
                        ?: row.getOrNull(duration)?.let(::parseDuration),
            )
        }
    }

    // Exportify separates artists with commas; other tools use semicolons or "&".
    private fun splitArtists(value: String): List<String> =
        value
            .split(';', ',')
            .flatMap { it.split(" & ") }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    private fun parseDuration(value: String): Long? {
        val text = value.trim()
        if (text.isEmpty()) return null
        if (':' in text) {
            val parts = text.split(':').map { it.trim().toLongOrNull() ?: return null }
            return parts.fold(0L) { total, part -> total * 60 + part }
        }
        val number = text.toLongOrNull() ?: return null
        // A bare number above an hour is almost certainly milliseconds.
        return if (number > 3600) number / 1000 else number
    }

    /** RFC 4180 rows: quoted fields may hold commas, doubled quotes and line breaks. */
    internal fun parseRows(text: String): List<List<String>> {
        val delimiter = detectDelimiter(text)
        val rows = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> {
                    field.append('"')
                    i++
                }

                c == '"' && (quoted || field.isEmpty()) -> {
                    quoted = !quoted
                }

                !quoted && c == delimiter -> {
                    row += field.toString()
                    field.clear()
                }

                !quoted && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                    row += field.toString()
                    field.clear()
                    rows += row.toList()
                    row.clear()
                }

                else -> {
                    field.append(c)
                }
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row += field.toString()
            rows += row.toList()
        }
        return rows
    }

    private fun detectDelimiter(text: String): Char {
        val firstLine = text.lineSequence().firstOrNull().orEmpty()
        return listOf(',', ';', '\t').maxBy { delimiter -> firstLine.count { it == delimiter } }
    }
}

/** Scores YouTube Music results against an imported track. */
internal object TrackMatcher {
    const val ACCEPT_SCORE = 0.62

    private val noiseWords =
        setOf("live", "cover", "karaoke", "instrumental", "remix", "sped", "slowed", "reverb", "nightcore", "8d", "acoustic", "lyrics")

    fun normalize(text: String): String =
        text
            .lowercase()
            .replace('’', '\'')
            .replace(Regex("[^\\p{L}\\p{N}' ]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    /** The title without "(feat. …)", "[Remastered]" and " - Radio Edit"-style suffixes. */
    fun baseTitle(title: String): String =
        normalize(
            title
                .replace(Regex("\\([^)]*\\)|\\[[^]]*]"), " ")
                .substringBefore(" - ")
                .replace(Regex("(?i)\\b(feat|ft|featuring|with)\\b.*$"), " "),
        )

    private fun tokens(text: String): Set<String> = text.split(' ').filter { it.isNotEmpty() }.toSet()

    private fun similarity(
        a: String,
        b: String,
    ): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        val ta = tokens(a)
        val tb = tokens(b)
        val shared = ta.intersect(tb).size.toDouble()
        return shared / (ta.size + tb.size - shared)
    }

    fun score(
        track: ImportTrack,
        song: SongItem,
    ): Double {
        val fullTitleScore = similarity(normalize(track.title), normalize(song.title))
        val titleScore = maxOf(fullTitleScore, similarity(baseTitle(track.title), baseTitle(song.title)))
        if (titleScore < 0.5) return 0.0
        val songArtists = song.artists.map { normalize(it.name) }
        val wanted = track.artists.map(::normalize)
        val artistScore =
            when {
                wanted.isEmpty() -> 0.6
                wanted.any { want -> songArtists.any { it == want || it.contains(want) || want.contains(it) } } -> 1.0
                else -> similarity(wanted.joinToString(" "), songArtists.joinToString(" "))
            }
        val durationScore =
            if (track.durationSeconds != null && song.duration != null) {
                val diff = abs(track.durationSeconds - song.duration)
                when {
                    diff <= 3 -> 1.0
                    diff <= 10 -> 0.7
                    diff <= 30 -> 0.3
                    else -> 0.0
                }
            } else {
                null
            }
        var total =
            if (durationScore != null) {
                0.5 * titleScore + 0.3 * artistScore + 0.2 * durationScore
            } else {
                0.6 * titleScore + 0.4 * artistScore
            }
        // An exact title wins ties, so "Love Story (Taylor's Version)" beats the original recording.
        if (fullTitleScore == 1.0) total += 0.05
        // Prefer the original over live takes, covers and remixes the source didn't ask for.
        val sourceWords = tokens(normalize(track.title))
        if (tokens(normalize(song.title)).any { it in noiseWords && it !in sourceWords }) total -= 0.2
        return total
    }

    fun best(
        track: ImportTrack,
        candidates: List<SongItem>,
    ): Pair<SongItem, Double>? =
        candidates
            .filter { !it.isUnavailable }
            .map { it to score(track, it) }
            .maxByOrNull { it.second }
}

data class PlaylistImportState(
    val playlistName: String,
    val total: Int,
    val processed: Int = 0,
    val matched: Int = 0,
    val unmatched: List<ImportTrack> = emptyList(),
    val playlistId: String? = null,
    val finished: Boolean = false,
    val error: PlaylistImportError? = null,
)

enum class PlaylistImportError {
    EMPTY_FILE,
    OFFLINE,
    FAILED,
}

/**
 * Turns a playlist CSV into a local Ortol playlist: each row is looked up on YouTube Music, the best
 * match is kept, and rows without a confident match are listed for the user. It runs on its own
 * scope, so it keeps going when the screen that started it closes.
 */
object PlaylistImporter {
    private const val TAG = "PlaylistImporter"
    private const val PARALLEL_SEARCHES = 3

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow<PlaylistImportState?>(null)
    val state: StateFlow<PlaylistImportState?> = _state.asStateFlow()
    private var job: Job? = null

    val isRunning: Boolean get() = job?.isActive == true

    /** Playlist name from the file name: "Liked_Songs.csv" becomes "Liked Songs". */
    fun playlistNameFor(fileName: String?): String =
        fileName
            ?.substringAfterLast('/')
            ?.substringBeforeLast('.')
            ?.replace('_', ' ')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "Imported playlist"

    fun start(
        csvText: String,
        playlistName: String,
    ) {
        if (isRunning) return
        val tracks = PlaylistCsv.parse(csvText)
        if (tracks.isEmpty()) {
            _state.value = PlaylistImportState(playlistName, total = 0, finished = true, error = PlaylistImportError.EMPTY_FILE)
            return
        }
        if (!PlaybackNetworkStateStore.current.connected) {
            _state.value = PlaylistImportState(playlistName, tracks.size, finished = true, error = PlaylistImportError.OFFLINE)
            return
        }
        _state.value = PlaylistImportState(playlistName, tracks.size)
        job =
            scope.launch {
                try {
                    val matches = matchAll(tracks)
                    val songs = matches.filterNotNull().distinctBy { it.id }
                    val database = KoinPlatform.getKoin().get<MusicDatabase>()
                    val playlist = createStoredLocalPlaylist(database, playlistName).getOrThrow()
                    if (songs.isNotEmpty()) appendPlaylistSongs(database, playlist.id, songs, pendingAccountKey = null)
                    PlaylistChanges.notifyChanged(playlist.id)
                    _state.update { it?.copy(playlistId = playlist.id, finished = true) }
                } catch (e: CancellationException) {
                    _state.update { it?.copy(finished = true) }
                    throw e
                } catch (e: Exception) {
                    YtLogger.e(TAG, "Import failed type=${e::class.simpleName}")
                    _state.update { it?.copy(finished = true, error = PlaylistImportError.FAILED) }
                }
            }
    }

    fun cancel() {
        job?.cancel()
    }

    /** Forgets a finished import so its dialog goes away. */
    fun dismiss() {
        if (!isRunning) _state.value = null
    }

    private suspend fun matchAll(tracks: List<ImportTrack>): List<SongItem?> =
        coroutineScope {
            val permits = Semaphore(PARALLEL_SEARCHES)
            tracks
                .map { track ->
                    async {
                        permits.withPermit {
                            val match = match(track)
                            _state.update { state ->
                                state?.copy(
                                    processed = state.processed + 1,
                                    matched = state.matched + if (match != null) 1 else 0,
                                    unmatched = if (match == null) state.unmatched + track else state.unmatched,
                                )
                            }
                            match
                        }
                    }
                }.awaitAll()
        }

    private suspend fun match(track: ImportTrack): SongItem? {
        val query = listOfNotNull(track.title, track.artists.firstOrNull()).joinToString(" ")
        var best: Pair<SongItem, Double>? = null
        for (filter in listOf(SearchFilter.SONG, SearchFilter.VIDEO)) {
            val results =
                try {
                    GlobalYouTubeRepository.instance
                        .searchFiltered(query, filter, allowOfflineFallback = false, applyContentFilters = false)
                        .items
                        .filterIsInstance<SongItem>()
                        .take(8)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    YtLogger.w(TAG, "Search failed type=${e::class.simpleName}")
                    emptyList()
                }
            val candidate = TrackMatcher.best(track, results)
            if (candidate != null && (best == null || candidate.second > best.second)) best = candidate
            // Songs come first: only fall back to videos when no song is a confident match.
            if (best != null && best.second >= TrackMatcher.ACCEPT_SCORE) break
        }
        return best?.takeIf { it.second >= TrackMatcher.ACCEPT_SCORE }?.first
    }
}
