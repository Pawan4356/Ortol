/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.playback

import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.StreamResolveException
import com.music.ortol.shared.settings.Settings

/** Container a download is saved in. YouTube serves both for nearly every song, so neither needs transcoding. */
enum class DownloadAudioFormat {
    /** itag 251, saved as `.opus`. */
    OPUS,

    /** itag 140, saved as `.m4a`. */
    AAC,
    ;

    companion object {
        fun fromSetting(value: String): DownloadAudioFormat = entries.firstOrNull { it.name == value } ?: OPUS
    }
}

/** The extractor quality that picks the preferred download format; Opus follows the playback quality setting. */
fun downloadAudioQuality(
    format: DownloadAudioFormat = DownloadAudioFormat.fromSetting(Settings.shared.downloadFormat),
    playbackQuality: String = Settings.shared.audioQuality,
): AudioQuality =
    when (format) {
        DownloadAudioFormat.AAC -> AudioQuality.MP4
        DownloadAudioFormat.OPUS ->
            runCatching { AudioQuality.valueOf(playbackQuality) }
                .getOrDefault(AudioQuality.AUTO)
                .takeUnless { it == AudioQuality.MP4 } ?: AudioQuality.AUTO
    }

/**
 * Resolves a download in the preferred format, falling back to the other one when YouTube has no stream for it.
 */
suspend fun <T : Any> resolveInPreferredDownloadFormat(
    quality: AudioQuality = downloadAudioQuality(),
    resolve: suspend (AudioQuality) -> T?,
): T? {
    val fallback = if (quality == AudioQuality.MP4) AudioQuality.AUTO else AudioQuality.MP4
    return try {
        resolve(quality) ?: resolve(fallback)
    } catch (error: StreamResolveException) {
        if (error.reason != StreamResolveException.Reason.NO_PLAYABLE_STREAM) throw error
        resolve(fallback)
    }
}

/** Whether [mimeType]/[codecs] already match [format]; unknown containers count as a match. */
fun matchesDownloadFormat(
    mimeType: String?,
    codecs: String?,
    format: DownloadAudioFormat = DownloadAudioFormat.fromSetting(Settings.shared.downloadFormat),
): Boolean {
    val container = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
    val codec = codecs?.trim()?.lowercase().orEmpty()
    val isOpus = codec.contains("opus") || container.endsWith("/webm") || container.endsWith("/ogg")
    val isAac = codec.startsWith("mp4a") || container.endsWith("/mp4") || container.endsWith("/aac")
    return when (format) {
        DownloadAudioFormat.OPUS -> isOpus || !isAac
        DownloadAudioFormat.AAC -> isAac || !isOpus
    }
}
