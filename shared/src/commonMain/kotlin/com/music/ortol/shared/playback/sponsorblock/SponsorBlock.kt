package com.music.ortol.shared.playback.sponsorblock

import com.music.ortol.shared.deviceconnect.DeviceCrypto
import com.music.ortol.shared.model.MusicVideoType
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.model.parseMusicVideoType
import com.music.ortol.shared.network.ExpectedHttpFailureStatusCodes
import com.music.ortol.shared.network.createHttpClient
import com.music.ortol.shared.network.readTextLimited
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.parameter
import io.ktor.client.request.prepareGet
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal val sponsorBlockCategories = setOf("sponsor", "selfpromo", "interaction")
private const val MAX_RESPONSE_BYTES = 1024 * 1024
private const val MAX_SEGMENTS_PER_VIDEO = 1000

internal fun canSkipPodcastSegments(
    song: SongItem?,
    enabled: Boolean,
): Boolean =
    enabled && song != null && !song.isLocal && !song.isUploaded && !song.id.startsWith("local_") &&
        parseMusicVideoType(song.musicVideoType) == MusicVideoType.PODCAST_EPISODE

internal data class SponsorBlockSegment(
    val startMs: Long,
    val endMs: Long,
)

internal fun parseSponsorBlockSegments(
    body: String,
    videoId: String,
): List<SponsorBlockSegment> {
    if (body.length > MAX_RESPONSE_BYTES) return emptyList()
    val videos = Json.parseToJsonElement(body) as? JsonArray ?: return emptyList()
    val video = videos.filterIsInstance<JsonObject>().firstOrNull { (it["videoID"] as? JsonPrimitive)?.contentOrNull == videoId }
    val segments = video?.get("segments") as? JsonArray ?: return emptyList()
    if (segments.size > MAX_SEGMENTS_PER_VIDEO) return emptyList()
    val valid =
        segments
            .mapNotNull { element ->
                val segment = element as? JsonObject ?: return@mapNotNull null
                if ((segment["category"] as? JsonPrimitive)?.contentOrNull !in sponsorBlockCategories ||
                    (segment["actionType"] as? JsonPrimitive)?.contentOrNull != "skip"
                ) {
                    return@mapNotNull null
                }
                val range = segment["segment"] as? JsonArray ?: return@mapNotNull null
                if (range.size != 2) return@mapNotNull null
                val start = (range[0] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                val end = (range[1] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                if (!start.isFinite() || !end.isFinite() || start < 0 || end <= start || end * 1000 >= Long.MAX_VALUE.toDouble()) {
                    return@mapNotNull null
                }
                SponsorBlockSegment((start * 1000).toLong(), (end * 1000).toLong()).takeIf { it.endMs > it.startMs }
            }.sortedBy { it.startMs }
    val merged = mutableListOf<SponsorBlockSegment>()
    for (segment in valid) {
        val previous = merged.lastOrNull()
        if (previous != null && segment.startMs <= previous.endMs) {
            merged[merged.lastIndex] = previous.copy(endMs = maxOf(previous.endMs, segment.endMs))
        } else {
            merged += segment
        }
    }
    return merged
}

internal fun List<SponsorBlockSegment>.skipTarget(
    positionMs: Long,
    durationMs: Long,
): Long? = firstOrNull { positionMs >= it.startMs && positionMs < it.endMs && (durationMs <= 0 || it.endMs <= durationMs) }?.endMs

class SponsorBlockClient internal constructor(
    private val httpClient: HttpClient,
) {
    private data class CachedSegments(
        val segments: List<SponsorBlockSegment>,
        val fetchedAt: TimeMark,
    )

    private val cache = mutableMapOf<String, CachedSegments>()
    private val mutex = Mutex()

    internal suspend fun segments(
        song: SongItem?,
        enabled: Boolean,
    ): List<SponsorBlockSegment> {
        if (!canSkipPodcastSegments(song, enabled)) return emptyList()
        val videoId = requireNotNull(song).id
        // Segments saved when the episode was downloaded skip offline too, without asking the server.
        SponsorBlockSavedSegments.get(videoId)?.let { return it }
        return mutex.withLock {
            cache[videoId]?.let {
                val lifetime = if (it.segments.isEmpty()) 5.minutes else 1.hours
                if (it.fetchedAt.elapsedNow() < lifetime) return@withLock it.segments
                cache.remove(videoId)
            }
            val segments = fetch(videoId).orEmpty()
            if (cache.size >= 64) cache.remove(cache.keys.first())
            cache[videoId] = CachedSegments(segments, TimeSource.Monotonic.markNow())
            segments
        }
    }

    /**
     * Saves a downloaded podcast episode's segments, so playback skips them with no connection. They are saved
     * even while skipping is off, so turning it on later still works offline.
     */
    suspend fun saveForDownload(song: SongItem) {
        if (!canSkipPodcastSegments(song, enabled = true)) return
        val segments = fetch(song.id) ?: return
        SponsorBlockSavedSegments.put(song.id, segments)
    }

    /** The server's segments for [videoId]; empty when it has none, null when it could not be asked. */
    private suspend fun fetch(videoId: String): List<SponsorBlockSegment>? =
        try {
            val prefix =
                DeviceCrypto.sha256(videoId.encodeToByteArray()).take(2).joinToString("") {
                    (it.toInt() and 0xff).toString(16).padStart(2, '0')
                }
            val response =
                httpClient
                    .prepareGet("https://sponsor.ajay.app/api/skipSegments/$prefix") {
                        attributes.put(ExpectedHttpFailureStatusCodes, setOf(HttpStatusCode.NotFound.value))
                        sponsorBlockCategories.forEach { parameter("category", it) }
                        parameter("actionType", "skip")
                        timeout { requestTimeoutMillis = 5_000 }
                    }.readTextLimited(MAX_RESPONSE_BYTES)
            when (response.status) {
                HttpStatusCode.OK -> response.body?.let { parseSponsorBlockSegments(it, videoId) }
                HttpStatusCode.NotFound -> emptyList()
                else -> null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    companion object {
        val shared: SponsorBlockClient by lazy { SponsorBlockClient(createHttpClient()) }
    }
}
