/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.playback.sponsorblock

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SponsorBlockSavedSegmentsTest {
    @Test
    fun savedSegmentsRoundTripInOrder() {
        val saved =
            linkedMapOf(
                "episodeB" to listOf(SponsorBlockSegment(0, 30_000), SponsorBlockSegment(600_000, 660_000)),
                "episodeA" to emptyList(),
            )
        val decoded = SponsorBlockSavedSegments.decodeSavedSegments(SponsorBlockSavedSegments.encodeSavedSegments(saved))
        assertEquals(saved, decoded)
        assertEquals(listOf("episodeB", "episodeA"), decoded.keys.toList())
    }

    @Test
    fun invalidRangesAndTextAreDropped() {
        val decoded = SponsorBlockSavedSegments.decodeSavedSegments("""{"a":[[5,1],[-1,4],[2],[10,20]]}""")
        assertEquals(listOf(SponsorBlockSegment(10, 20)), decoded["a"])
        assertTrue(SponsorBlockSavedSegments.decodeSavedSegments("not json").isEmpty())
        assertTrue(SponsorBlockSavedSegments.decodeSavedSegments("").isEmpty())
    }
}
