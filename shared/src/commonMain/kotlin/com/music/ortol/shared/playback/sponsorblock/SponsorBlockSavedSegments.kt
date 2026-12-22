/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.playback.sponsorblock

import com.music.ortol.shared.settings.Settings
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

/** SponsorBlock segments of downloaded podcast episodes, kept on the device so skipping works offline. */
internal object SponsorBlockSavedSegments {
    private const val MAX_EPISODES = 500

    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    // Insertion order is age order, so the oldest episode is dropped first once the list is full.
    private var saved: LinkedHashMap<String, List<SponsorBlockSegment>>? = null

    suspend fun get(videoId: String): List<SponsorBlockSegment>? = mutex.withLock { loaded()[videoId] }

    suspend fun put(
        videoId: String,
        segments: List<SponsorBlockSegment>,
    ) = mutex.withLock {
        val map = loaded()
        map.remove(videoId)
        map[videoId] = segments
        while (map.size > MAX_EPISODES) map.remove(map.keys.first())
        runCatching { Settings.shared.sponsorBlockSavedSegments = encodeSavedSegments(map) }
        Unit
    }

    private fun loaded(): LinkedHashMap<String, List<SponsorBlockSegment>> =
        saved ?: decodeSavedSegments(runCatching { Settings.shared.sponsorBlockSavedSegments }.getOrDefault("")).also { saved = it }

    internal fun encodeSavedSegments(map: Map<String, List<SponsorBlockSegment>>): String =
        json.encodeToString(map.mapValues { (_, segments) -> segments.map { listOf(it.startMs, it.endMs) } })

    internal fun decodeSavedSegments(text: String): LinkedHashMap<String, List<SponsorBlockSegment>> {
        val result = LinkedHashMap<String, List<SponsorBlockSegment>>()
        if (text.isBlank()) return result
        runCatching {
            json.decodeFromString<Map<String, List<List<Long>>>>(text).forEach { (videoId, ranges) ->
                result[videoId] =
                    ranges.mapNotNull { range ->
                        range.takeIf { it.size == 2 && it[0] >= 0 && it[1] > it[0] }?.let { SponsorBlockSegment(it[0], it[1]) }
                    }
            }
        }
        return result
    }
}
