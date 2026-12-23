package com.music.ortol.shared.playlist

import com.music.ortol.shared.settings.Settings
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.delay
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform
import kotlin.math.abs

/** One row of an imported playlist file. */
@Serializable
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
    /** Searched successfully, but nothing on YouTube Music matched confidently. */
    val unmatched: List<ImportTrack> = emptyList(),
    /** Couldn't be searched even after retries, usually because YouTube was throttling. */
    val failed: List<ImportTrack> = emptyList(),
    val playlistId: String? = null,
    val paused: Boolean = false,
    /** Resuming was asked for while offline. */
    val waitingForNetwork: Boolean = false,
    val finished: Boolean = false,
    val error: PlaylistImportError? = null,
) {
    val progress: Float get() = if (total == 0) 0f else processed.toFloat() / total
}

enum class PlaylistImportError {
    EMPTY_FILE,
    OFFLINE,
    FAILED,
}

private sealed interface TrackLookup {
    data class Found(
        val song: SongItem,
    ) : TrackLookup

    data object NotFound : TrackLookup

    data object Failed : TrackLookup
}

/** The songs of the run in progress; saved once when it starts. */
@Serializable
private data class SavedImportTracks(
    val playlistName: String,
    val playlistId: String,
    val total: Int,
    /** Songs counted before this run, which is more than zero when retrying failed songs. */
    val processedBefore: Int,
    val matchedBefore: Int,
    val unmatchedBefore: List<ImportTrack>,
    val tracks: List<ImportTrack>,
)

/** How far the run got; saved as songs are added. Everything before [done] is in the playlist. */
@Serializable
private data class SavedImportProgress(
    val done: Int = 0,
    val matched: Int = 0,
    val unmatched: List<Int> = emptyList(),
    val failed: List<Int> = emptyList(),
    val addedIds: List<String> = emptyList(),
)

/**
 * Turns a playlist CSV into a local Ortol playlist. Each row is looked up on YouTube Music and the
 * best match is kept. It runs on its own scope, so it keeps going when the screen that started it
 * closes.
 *
 * The playlist is created when the import starts and songs are added as they are matched, in the
 * file's order, so cancelling keeps what was found. Progress is saved as it goes; when the app is
 * closed mid-import, it comes back paused and can be resumed.
 *
 * YouTube throttles long runs of searches. A failed search is retried with growing pauses that every
 * worker waits out together; a song that still can't be searched is listed as failed, not as
 * missing, and can be retried at the end.
 */
object PlaylistImporter {
    private const val TAG = "PlaylistImporter"
    private const val PARALLEL_SEARCHES = 2
    private const val SAVE_INTERVAL_MS = 3_000L
    private val retryDelaysMs = listOf(2_000L, 5_000L, 15_000L, 30_000L, 60_000L)
    private val json = Json { ignoreUnknownKeys = true }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow<PlaylistImportState?>(null)
    val state: StateFlow<PlaylistImportState?> = _state.asStateFlow()

    private val _backgrounded = MutableStateFlow(false)

    /** True while an unfinished import is hidden behind the title-bar progress ring. */
    val backgrounded: StateFlow<Boolean> = _backgrounded.asStateFlow()

    private val pausedFlow = MutableStateFlow(false)
    private var job: Job? = null
    private var restoreChecked = false

    // The run being worked on.
    private var run: SavedImportTracks? = null
    private var progress = SavedImportProgress()
    private val results = mutableMapOf<Int, TrackLookup>()
    private var cursor = 0
    private val progressLock = Mutex()
    private var lastSaveMs = 0L

    private val throttleLock = Mutex()
    private var resumeAtMs = 0L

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
        _backgrounded.value = false
        // One import at a time: picking another file while one is unfinished just shows that one.
        if (isRunning || _state.value?.let { !it.finished } == true) return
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
                    val database = KoinPlatform.getKoin().get<MusicDatabase>()
                    val playlist = createStoredLocalPlaylist(database, playlistName).getOrThrow()
                    PlaylistChanges.notifyChanged(playlist.id)
                    begin(
                        SavedImportTracks(playlistName, playlist.id, tracks.size, 0, 0, emptyList(), tracks),
                        SavedImportProgress(),
                    )
                    work()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    fail(e)
                }
            }
    }

    /** Searches the songs that failed again and adds the matches to the same playlist. */
    fun retryFailed() {
        val current = _state.value ?: return
        val playlistId = current.playlistId ?: return
        if (isRunning || !current.finished || current.failed.isEmpty()) return
        val retry =
            SavedImportTracks(
                playlistName = current.playlistName,
                playlistId = playlistId,
                total = current.total,
                processedBefore = current.processed - current.failed.size,
                matchedBefore = current.matched,
                unmatchedBefore = current.unmatched,
                tracks = current.failed,
            )
        _state.value = current.copy(processed = retry.processedBefore, failed = emptyList(), finished = false, error = null)
        job =
            scope.launch {
                try {
                    begin(retry, SavedImportProgress(addedIds = progress.addedIds))
                    work()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    fail(e)
                }
            }
    }

    /** Stops searching after the songs in flight; matches so far stay in the playlist. */
    fun pause() {
        if (!isRunning || pausedFlow.value) return
        pausedFlow.value = true
        _state.update { it?.copy(paused = true) }
        scope.launch { progressLock.withLock { save(force = true) } }
    }

    fun resume() {
        val current = _state.value ?: return
        if (current.finished || !current.paused) return
        if (!PlaybackNetworkStateStore.current.connected) {
            _state.update { it?.copy(waitingForNetwork = true) }
            return
        }
        _state.update { it?.copy(paused = false, waitingForNetwork = false) }
        pausedFlow.value = false
        if (!isRunning) {
            // Restored after the app was closed: pick the saved run back up.
            job =
                scope.launch {
                    try {
                        work()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        fail(e)
                    }
                }
        }
    }

    /** Stops for good. The playlist keeps every song added so far. */
    fun cancel() {
        val current = _state.value ?: return
        if (current.finished) return
        job?.cancel()
        job = null
        pausedFlow.value = false
        clearSaved()
        _state.value = current.copy(paused = false, finished = true)
        _backgrounded.value = false
    }

    fun sendToBackground() {
        if (_state.value?.finished == false) _backgrounded.value = true
    }

    /** Brings the dialog back from the title-bar progress ring. */
    fun show() {
        _backgrounded.value = false
    }

    /** Forgets a finished import so its dialog goes away. */
    fun dismiss() {
        if (_state.value?.finished == true) _state.value = null
    }

    /** The songs to copy: missing ones first, then the ones that couldn't be checked. */
    fun missingSongsText(): String {
        val current = _state.value ?: return ""
        return (current.unmatched + current.failed).joinToString("\n") { it.label }
    }

    /**
     * Brings back an import the app was closed in the middle of, paused. Call it once the UI is up;
     * later calls do nothing.
     */
    fun restore() {
        if (restoreChecked) return
        restoreChecked = true
        if (_state.value != null) return
        val saved =
            runCatching {
                val tracks = Settings.shared.playlistImportTracksJson.takeIf { it.isNotBlank() } ?: return
                val savedRun = json.decodeFromString<SavedImportTracks>(tracks)
                val savedProgress =
                    Settings.shared.playlistImportProgressJson
                        .takeIf { it.isNotBlank() }
                        ?.let { json.decodeFromString<SavedImportProgress>(it) }
                        ?: SavedImportProgress()
                savedRun to savedProgress
            }.getOrNull()
        if (saved == null) {
            clearSaved()
            return
        }
        val (savedRun, savedProgress) = saved
        run = savedRun
        progress = savedProgress
        results.clear()
        cursor = savedProgress.done
        pausedFlow.value = true
        publish(paused = true)
    }

    private suspend fun begin(
        newRun: SavedImportTracks,
        startProgress: SavedImportProgress,
    ) {
        progressLock.withLock {
            run = newRun
            progress = startProgress
            results.clear()
            cursor = 0
            Settings.shared.playlistImportTracksJson = json.encodeToString(newRun)
            save(force = true)
            publish(paused = false)
        }
    }

    private suspend fun work() {
        coroutineScope {
            repeat(PARALLEL_SEARCHES) {
                launch {
                    while (true) {
                        pausedFlow.first { !it }
                        val (index, track) = progressLock.withLock { nextTrack() } ?: break
                        val lookup = lookUp(track)
                        progressLock.withLock { record(index, lookup) }
                    }
                }
            }
        }
        finish()
    }

    private fun nextTrack(): Pair<Int, ImportTrack>? {
        val tracks = run?.tracks ?: return null
        if (cursor >= tracks.size) return null
        val index = cursor++
        return index to tracks[index]
    }

    /** Stores a result, then adds every finished song at the front of the list to the playlist, in order. */
    private suspend fun record(
        index: Int,
        lookup: TrackLookup,
    ) {
        val currentRun = run ?: return
        results[index] = lookup
        val toAdd = mutableListOf<SongItem>()
        var next = progress
        val added = next.addedIds.toMutableSet()
        while (true) {
            val result = results.remove(next.done) ?: break
            next =
                when (result) {
                    is TrackLookup.Found -> {
                        if (added.add(result.song.id)) toAdd += result.song
                        next.copy(done = next.done + 1, matched = next.matched + 1)
                    }

                    TrackLookup.NotFound -> {
                        next.copy(done = next.done + 1, unmatched = next.unmatched + next.done)
                    }

                    TrackLookup.Failed -> {
                        next.copy(done = next.done + 1, failed = next.failed + next.done)
                    }
                }
        }
        if (toAdd.isNotEmpty()) {
            val database = KoinPlatform.getKoin().get<MusicDatabase>()
            appendPlaylistSongs(database, currentRun.playlistId, toAdd, pendingAccountKey = null)
            PlaylistChanges.notifyChanged(currentRun.playlistId)
        }
        progress = next.copy(addedIds = added.toList())
        save(force = false)
        publish(paused = pausedFlow.value)
    }

    private suspend fun finish() {
        progressLock.withLock {
            clearSaved()
            publish(paused = false, finished = true)
        }
        _backgrounded.value = false
    }

    private fun fail(e: Exception) {
        YtLogger.e(TAG, "Import failed type=${e::class.simpleName}")
        // Keep the saved run, so the import can still be resumed after the app restarts.
        _state.update { it?.copy(finished = true, error = PlaylistImportError.FAILED) }
        _backgrounded.value = false
    }

    // Results that came in ahead of the list's front still count toward the progress shown.
    private fun publish(
        paused: Boolean,
        finished: Boolean = false,
    ) {
        val currentRun = run ?: return
        val pending = results.values
        _state.value =
            PlaylistImportState(
                playlistName = currentRun.playlistName,
                total = currentRun.total,
                processed = currentRun.processedBefore + progress.done + pending.size,
                matched = currentRun.matchedBefore + progress.matched + pending.count { it is TrackLookup.Found },
                unmatched = currentRun.unmatchedBefore + progress.unmatched.map { currentRun.tracks[it] },
                failed = progress.failed.map { currentRun.tracks[it] },
                playlistId = currentRun.playlistId,
                paused = paused,
                finished = finished,
            )
    }

    private fun save(force: Boolean) {
        val now = nowMs()
        if (!force && now - lastSaveMs < SAVE_INTERVAL_MS) return
        lastSaveMs = now
        runCatching { Settings.shared.playlistImportProgressJson = json.encodeToString(progress) }
    }

    private fun clearSaved() {
        runCatching {
            Settings.shared.playlistImportTracksJson = ""
            Settings.shared.playlistImportProgressJson = ""
        }
    }

    private suspend fun lookUp(track: ImportTrack): TrackLookup {
        val query = listOfNotNull(track.title, track.artists.firstOrNull()).joinToString(" ")
        var best: Pair<SongItem, Double>? = null
        for (filter in listOf(SearchFilter.SONG, SearchFilter.VIDEO)) {
            val results = search(query, filter) ?: return TrackLookup.Failed
            val candidate = TrackMatcher.best(track, results)
            if (candidate != null && (best == null || candidate.second > best.second)) best = candidate
            // Songs come first: only fall back to videos when no song is a confident match.
            if (best != null && best.second >= TrackMatcher.ACCEPT_SCORE) break
        }
        return best?.takeIf { it.second >= TrackMatcher.ACCEPT_SCORE }?.let { TrackLookup.Found(it.first) } ?: TrackLookup.NotFound
    }

    /** One search with retries; null when every attempt failed. */
    private suspend fun search(
        query: String,
        filter: SearchFilter,
    ): List<SongItem>? {
        for (attempt in 0..retryDelaysMs.size) {
            waitOutThrottle()
            try {
                return GlobalYouTubeRepository.instance
                    .searchFiltered(query, filter, allowOfflineFallback = false, applyContentFilters = false)
                    .items
                    .filterIsInstance<SongItem>()
                    .take(8)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                YtLogger.w(TAG, "Search failed attempt=$attempt type=${e::class.simpleName}")
                val pause = retryDelaysMs.getOrNull(attempt) ?: return null
                throttle(pause)
            }
        }
        return null
    }

    private fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()

    // Every worker waits for the same pause, so the importer as a whole backs off.
    private suspend fun throttle(pauseMs: Long) {
        throttleLock.withLock { resumeAtMs = maxOf(resumeAtMs, nowMs() + pauseMs) }
    }

    private suspend fun waitOutThrottle() {
        while (true) {
            val waitMs = throttleLock.withLock { resumeAtMs } - nowMs()
            if (waitMs <= 0) return
            delay(waitMs)
        }
    }
}
