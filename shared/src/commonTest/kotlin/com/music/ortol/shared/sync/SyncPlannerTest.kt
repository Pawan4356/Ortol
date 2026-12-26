package com.music.ortol.shared.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SyncPlannerTest {
    private fun track(
        id: String,
        addedAt: Long = 0L,
        size: Long = 1_000L,
    ) = SyncTrack(id, id.padEnd(64, '0').take(64), size, "opus", "Song $id", addedAt = addedAt)

    private fun manifest(
        device: String,
        tracks: List<SyncTrack> = emptyList(),
        playlists: List<SyncPlaylist> = emptyList(),
    ) = LibraryManifest(deviceId = device, updatedAt = 1L, tracks = tracks, playlists = playlists)

    @Test
    fun pullsOnlyMissingTracksNewestFirst() {
        val local = manifest("a", listOf(track("x")))
        val remote = manifest("b", listOf(track("x"), track("old", addedAt = 1), track("new", addedAt = 5)))
        val plan = planSync(local, remote)
        assertEquals(listOf("new", "old"), plan.tracksToPull.map { it.videoId })
        assertEquals(2_000L, plan.bytesToPull)
    }

    @Test
    fun bothSidesEndWithTheUnion() {
        val a = manifest("a", listOf(track("1"), track("2")))
        val b = manifest("b", listOf(track("2"), track("3")))
        assertEquals(listOf("3"), planSync(a, b).tracksToPull.map { it.videoId })
        assertEquals(listOf("1"), planSync(b, a).tracksToPull.map { it.videoId })
    }

    @Test
    fun deletedItemsAreNotSentBack() {
        val local = manifest("a")
        val remote =
            manifest(
                "b",
                listOf(track("gone"), track("keep")),
                listOf(SyncPlaylist("LPdeleted", "Old", listOf("keep"), 10)),
            )
        val plan = planSync(local, remote, DoNotResync(trackIds = setOf("gone"), playlistIds = setOf("LPdeleted")))
        assertEquals(listOf("keep"), plan.tracksToPull.map { it.videoId })
        assertTrue(plan.playlistsToCreate.isEmpty())
    }

    @Test
    fun newPlaylistIsCopiedAndItsSongsComeFirst() {
        val local = manifest("a")
        val remote =
            manifest(
                "b",
                listOf(track("loose", addedAt = 9), track("p1"), track("p2")),
                listOf(SyncPlaylist("LPnew", "Road trip", listOf("p2", "p1"), 10)),
            )
        val plan = planSync(local, remote)
        assertEquals(listOf("LPnew"), plan.playlistsToCreate.map { it.id })
        assertEquals(listOf("p2", "p1", "loose"), plan.tracksToPull.map { it.videoId })
    }

    @Test
    fun newerPlaylistWinsAndTiesConverge() {
        val older = SyncPlaylist("LP1", "Mix", listOf("1"), 10)
        val newer = older.copy(name = "Mix v2", trackIds = listOf("1", "2"), updatedAt = 20)
        val aOlder = manifest("a", playlists = listOf(older))
        val bNewer = manifest("b", playlists = listOf(newer))
        assertEquals(listOf(newer), planSync(aOlder, bNewer).playlistsToReplace)
        assertTrue(planSync(bNewer, aOlder).playlistsToReplace.isEmpty())

        val tieA = older.copy(name = "A")
        val tieB = older.copy(name = "B")
        val aTakes = planSync(manifest("a", playlists = listOf(tieA)), manifest("b", playlists = listOf(tieB))).playlistsToReplace
        val bTakes = planSync(manifest("b", playlists = listOf(tieB)), manifest("a", playlists = listOf(tieA))).playlistsToReplace
        assertEquals(listOf(tieB), aTakes)
        assertTrue(bTakes.isEmpty())
    }

    @Test
    fun identicalPlaylistsAreLeftAlone() {
        val p = SyncPlaylist("LP1", "Mix", listOf("1"), 10)
        val plan = planSync(manifest("a", playlists = listOf(p)), manifest("b", playlists = listOf(p.copy(updatedAt = 99))))
        assertTrue(plan.isEmpty)
    }

    @Test
    fun filteredPlaylistsAndInvalidTracksAreSkipped() {
        val remote =
            manifest(
                "b",
                listOf(track("ok"), SyncTrack("bad", "short", 10, "opus", "Bad"), track("empty", size = 0)),
                listOf(SyncPlaylist("LPskip", "Private", listOf("ok"), 1)),
            )
        val plan = planSync(manifest("a"), remote) { it.id != "LPskip" }
        assertEquals(listOf("ok"), plan.tracksToPull.map { it.videoId })
        assertTrue(plan.playlistsToCreate.isEmpty())
    }

    @Test
    fun manifestRoundTripsAndToleratesNewFields() {
        val m = manifest("a", listOf(track("1")), listOf(SyncPlaylist("LP1", "Mix", listOf("1"), 3)))
        assertEquals(m, LibraryManifest.decode(m.encode()))
        val future = m.encode().replaceFirst("{", "{\"futureField\":true,")
        assertEquals(m, LibraryManifest.decode(future))
    }

    @Test
    fun refusesToSyncWithItself() {
        assertFailsWith<IllegalArgumentException> { planSync(manifest("a"), manifest("a")) }
    }

    @Test
    fun withoutAllDownloadsOnlyPlaylistSongsArePulled() {
        val local = manifest("a", playlists = listOf(SyncPlaylist("LPkept", "Kept", listOf("k1"), 5)))
        val remote =
            manifest(
                "b",
                listOf(track("loose"), track("k1"), track("n1")),
                listOf(SyncPlaylist("LPkept", "Kept", listOf("k1"), 5), SyncPlaylist("LPnew", "New", listOf("n1"), 5)),
            )
        val plan = planSync(local, remote, pullAllTracks = false)
        assertEquals(listOf("n1", "k1"), plan.tracksToPull.map { it.videoId })
    }

    @Test
    fun peerLikesBecomeASeparatePlaylistThatIsNeverSentBack() {
        val remote = manifest("peer-1").copy(likedTrackIds = listOf("x", "y", "x"), deviceName = "Pixel")
        val likes = syncedLikesPlaylist(remote, "Liked on Pixel")!!
        assertEquals(listOf("x", "y"), likes.trackIds)
        assertTrue(isSyncedLikesPlaylist(likes.id))
        assertTrue('_' in likes.id)
        assertEquals(null, syncedLikesPlaylist(manifest("peer-1"), "Liked on Pixel"))
    }
}
