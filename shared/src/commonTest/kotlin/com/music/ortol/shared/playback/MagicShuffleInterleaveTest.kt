package com.music.ortol.shared.playback

import com.music.ortol.shared.model.SongItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MagicShuffleInterleaveTest {
    private fun state(
        keys: List<Long>,
        currentIndex: Int,
    ) = MusicQueueState(
        entries = keys.map { MusicQueueEntry(it, SongItem("s$it", "Song $it", null, emptyList(), null)) },
        currentIndex = currentIndex,
    )

    @Test
    fun recommendationsAreSpreadBetweenQueuedSongs() {
        // Current song 0, queued songs 1..6, recommendations 101..103 appended at the end.
        val order = MagicShuffle.interleavedOrder(state(listOf(0L, 1, 2, 3, 4, 5, 6, 101, 102, 103), 0), setOf(101L, 102, 103))
        assertEquals(listOf(0L, 1, 2, 101, 3, 4, 102, 5, 6, 103), order)
    }

    @Test
    fun recommendationNeverPlaysRightAfterTheCurrentSong() {
        val order = MagicShuffle.interleavedOrder(state(listOf(7L, 0, 1, 2, 101, 102, 103, 104), 1), setOf(101L, 102, 103, 104))!!
        assertEquals(listOf(7L, 0, 1), order.take(3))
        assertEquals(setOf(101L, 102, 103, 104), order.drop(3).filter { it > 100 }.toSet())
        assertEquals(8, order.size)
    }

    @Test
    fun nothingToSpreadKeepsTheQueue() {
        assertNull(MagicShuffle.interleavedOrder(state(listOf(0L, 101, 102), 0), setOf(101L, 102)))
        assertNull(MagicShuffle.interleavedOrder(state(listOf(0L, 1, 2), 0), emptySet()))
    }
}
