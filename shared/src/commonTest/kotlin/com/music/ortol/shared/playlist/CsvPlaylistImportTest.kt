package com.music.ortol.shared.playlist

import com.music.ortol.shared.model.ArtistTiny
import com.music.ortol.shared.model.SongItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CsvPlaylistImportTest {
    @Test
    fun readsExportifyLikedSongs() {
        val csv =
            "﻿\"Track URI\",\"Track Name\",\"Album Name\",\"Artist Name(s)\",\"Duration (ms)\"\r\n" +
                "\"spotify:track:1\",\"Blinding Lights\",\"After Hours\",\"The Weeknd\",\"200040\"\r\n" +
                "\"spotify:track:2\",\"Stay (with Justin Bieber)\",\"F*ck Love 3\",\"The Kid LAROI,Justin Bieber\",\"141805\"\r\n"
        val tracks = PlaylistCsv.parse(csv)
        assertEquals(2, tracks.size)
        assertEquals(ImportTrack("Blinding Lights", listOf("The Weeknd"), "After Hours", 200), tracks[0])
        assertEquals(listOf("The Kid LAROI", "Justin Bieber"), tracks[1].artists)
    }

    @Test
    fun readsHeaderlessSheetsAndQuotedCommas() {
        val tracks = PlaylistCsv.parse("\"Hello, World\",Someone\nSecond Song,Other;Guest\n")
        assertEquals(listOf("Hello, World", "Second Song"), tracks.map { it.title })
        assertEquals(listOf("Other", "Guest"), tracks[1].artists)
    }

    @Test
    fun prefersTheOriginalOverALiveTake() {
        val track = ImportTrack("Blinding Lights", listOf("The Weeknd"), durationSeconds = 200)

        fun song(
            id: String,
            title: String,
            duration: Long,
        ) = SongItem(id, title, null, listOf(ArtistTiny(null, "The Weeknd")), null, duration)
        val best = TrackMatcher.best(track, listOf(song("live", "Blinding Lights (Live)", 230), song("orig", "Blinding Lights", 201)))
        assertEquals("orig", best?.first?.id)
        assertTrue(best!!.second >= TrackMatcher.ACCEPT_SCORE)
    }

    @Test
    fun rejectsADifferentSong() {
        val track = ImportTrack("Blinding Lights", listOf("The Weeknd"))
        val other = SongItem("x", "Save Your Tears", null, listOf(ArtistTiny(null, "The Weeknd")), null, 215)
        assertTrue(TrackMatcher.score(track, other) < TrackMatcher.ACCEPT_SCORE)
    }
}
