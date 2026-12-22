package com.music.ortol.shared.playback

import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.StreamResolveException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DownloadAudioFormatTest {
    @Test
    fun unknownSettingFallsBackToOpus() {
        assertEquals(DownloadAudioFormat.OPUS, DownloadAudioFormat.fromSetting(""))
        assertEquals(DownloadAudioFormat.OPUS, DownloadAudioFormat.fromSetting("MP3"))
        assertEquals(DownloadAudioFormat.AAC, DownloadAudioFormat.fromSetting("AAC"))
    }

    @Test
    fun aacRequestsTheMp4StreamAndOpusFollowsPlaybackQuality() {
        assertEquals(AudioQuality.MP4, downloadAudioQuality(DownloadAudioFormat.AAC, "HIGH"))
        assertEquals(AudioQuality.HIGH, downloadAudioQuality(DownloadAudioFormat.OPUS, "HIGH"))
        assertEquals(AudioQuality.AUTO, downloadAudioQuality(DownloadAudioFormat.OPUS, "bogus"))
        assertEquals(AudioQuality.AUTO, downloadAudioQuality(DownloadAudioFormat.OPUS, "MP4"))
    }

    @Test
    fun missingPreferredStreamFallsBackToTheOtherFormat() =
        runTest {
            val asked = mutableListOf<AudioQuality>()
            val result =
                resolveInPreferredDownloadFormat(AudioQuality.MP4) { quality ->
                    asked += quality
                    if (quality == AudioQuality.MP4) {
                        throw StreamResolveException(StreamResolveException.Reason.NO_PLAYABLE_STREAM, "no aac")
                    }
                    "opus"
                }
            assertEquals("opus", result)
            assertEquals(listOf(AudioQuality.MP4, AudioQuality.AUTO), asked)
        }

    @Test
    fun otherResolveFailuresAreNotRetried() =
        runTest {
            var calls = 0
            assertFailsWith<IllegalStateException> {
                resolveInPreferredDownloadFormat<String>(AudioQuality.AUTO) {
                    calls++
                    error("network")
                }
            }
            assertEquals(1, calls)
        }

    @Test
    fun cachedStreamsMatchByContainerAndCodec() {
        assertTrue(matchesDownloadFormat("audio/webm; codecs=\"opus\"", "opus", DownloadAudioFormat.OPUS))
        assertFalse(matchesDownloadFormat("audio/webm", "opus", DownloadAudioFormat.AAC))
        assertTrue(matchesDownloadFormat("audio/mp4", "mp4a.40.2", DownloadAudioFormat.AAC))
        assertFalse(matchesDownloadFormat("audio/mp4", "mp4a.40.2", DownloadAudioFormat.OPUS))
        assertTrue(matchesDownloadFormat(null, null, DownloadAudioFormat.AAC))
    }
}
