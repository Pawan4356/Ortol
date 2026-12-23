package com.music.ortol.shared.storage

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AudioLyricsTagsTest {
    private val dir: File = Files.createTempDirectory("lyrics-tags").toFile()

    @Test
    fun oggOpusGetsOneLyricsCommentAndKeepsItsAudioPages() {
        val audio = listOf(ByteArray(300) { 1 }, ByteArray(510) { 2 }, ByteArray(40) { 3 })
        val source = file("song.opus", oggOpus(listOf("TITLE=Song", "lyrics=old", "UNSYNCEDLYRICS=older"), audio))
        val first = File(dir, "first.opus")
        val second = File(dir, "second.opus")

        assertTrue(AudioLyricsTags.write(source, first, "[00:01.00]Hello"))
        assertTrue(AudioLyricsTags.write(first, second, "[00:02.00]Again"))

        val pages = readOggPages(second.readBytes())
        assertEquals(listOf(0, 1, 2, 3, 4), pages.map { it.sequence })
        assertTrue(pages.all { it.crcValid })
        assertEquals(listOf("TITLE=Song", "LYRICS=[00:02.00]Again"), opusComments(pages[1].body))
        assertContentEquals(audio[0], pages[2].body)
        assertContentEquals(audio[1], pages[3].body)
        assertContentEquals(audio[2], pages[4].body)
    }

    @Test
    fun lyricsLongerThanOneOggPageSpanSeveralPages() {
        val source = file("long.opus", oggOpus(listOf("TITLE=Song"), listOf(ByteArray(100) { 7 })))
        val target = File(dir, "long-out.opus")
        val lyrics = "x".repeat(200_000)

        assertTrue(AudioLyricsTags.write(source, target, lyrics))

        val pages = readOggPages(target.readBytes())
        assertTrue(pages.size > 3)
        assertTrue(pages.all { it.crcValid })
        assertEquals(pages.indices.toList(), pages.map { it.sequence })
        val tags = ByteArrayOutputStream().apply { pages.subList(1, pages.size - 1).forEach { write(it.body) } }.toByteArray()
        assertEquals(listOf("TITLE=Song", "LYRICS=$lyrics"), opusComments(tags))
        assertContentEquals(ByteArray(100) { 7 }, pages.last().body)
    }

    @Test
    fun m4aWithMovieAfterMediaIsTaggedInPlace() {
        val media = ByteArray(1000) { (it % 251).toByte() }
        val source = file("end.m4a", box("ftyp", "M4A ".encodeToByteArray() + ByteArray(4)) + box("mdat", media) + box("moov", box("mvhd", ByteArray(100))))

        val first = File(dir, "end-1.m4a")
        val second = File(dir, "end-2.m4a")
        assertTrue(AudioLyricsTags.write(source, first, "first"))
        assertTrue(AudioLyricsTags.write(first, second, "second"))

        val bytes = second.readBytes()
        val top = topLevelTypes(bytes)
        assertEquals(listOf("ftyp", "mdat", "moov"), top.map { it.first })
        assertContentEquals(media, bytes.copyOfRange(top[1].second + 8, top[1].second + 8 + media.size))
        assertEquals(listOf("second"), lyricsItems(bytes))
    }

    @Test
    fun m4aWithMovieFirstKeepsMediaOffsets() {
        val media = ByteArray(1000) { (it % 13).toByte() }
        val existingTags =
            box("udta", box("meta", ByteArray(4) + box("hdlr", ByteArray(25)) + box("ilst", box("©nam", box("data", ByteArray(8) + "Song".encodeToByteArray())))))
        val source = file("start.m4a", box("ftyp", "M4A ".encodeToByteArray() + ByteArray(4)) + box("moov", box("mvhd", ByteArray(100)) + existingTags) + box("mdat", media))
        val mediaOffset = topLevelTypes(source.readBytes()).first { it.first == "mdat" }.second
        val target = File(dir, "start-out.m4a")

        assertTrue(AudioLyricsTags.write(source, target, "words"))

        val bytes = target.readBytes()
        val top = topLevelTypes(bytes)
        assertEquals(listOf("ftyp", "free", "mdat", "moov"), top.map { it.first })
        assertEquals(mediaOffset, top.first { it.first == "mdat" }.second)
        assertEquals(listOf("words"), lyricsItems(bytes))
        assertTrue(String(bytes, Charsets.ISO_8859_1).substringAfter("ilst").contains("©nam"))
    }

    @Test
    fun otherFormatsAreLeftAlone() {
        val source = file("song.webm", byteArrayOf(0x1a, 0x45, 0xdf.toByte(), 0xa3.toByte()) + ByteArray(100))
        val target = File(dir, "song-out.webm")
        assertFalse(AudioLyricsTags.write(source, target, "words"))
        assertFalse(target.exists())
    }

    private fun file(
        name: String,
        bytes: ByteArray,
    ): File = File(dir, name).apply { writeBytes(bytes) }

    private class OggPage(
        val sequence: Int,
        val body: ByteArray,
        val crcValid: Boolean,
    )

    private fun oggOpus(
        comments: List<String>,
        audio: List<ByteArray>,
    ): ByteArray {
        val head = "OpusHead".encodeToByteArray() + byteArrayOf(1, 2, 0x38, 1, 0x80.toByte(), 0xbb.toByte(), 0, 0, 0, 0, 0)
        val tags =
            ByteArrayOutputStream()
                .apply {
                    write("OpusTags".encodeToByteArray())
                    writeLe(4)
                    write("test".encodeToByteArray())
                    writeLe(comments.size)
                    comments.forEach {
                        val bytes = it.encodeToByteArray()
                        writeLe(bytes.size)
                        write(bytes)
                    }
                }.toByteArray()
        val output = ByteArrayOutputStream()
        output.write(oggPage(head, sequence = 0, flags = 2, granule = 0))
        output.write(oggPage(tags, sequence = 1, flags = 0, granule = 0))
        audio.forEachIndexed { index, packet ->
            output.write(oggPage(packet, sequence = 2 + index, flags = if (index == audio.lastIndex) 4 else 0, granule = 960L * (index + 1)))
        }
        return output.toByteArray()
    }

    private fun oggPage(
        packet: ByteArray,
        sequence: Int,
        flags: Int,
        granule: Long,
    ): ByteArray {
        val segments = packet.size / 255 + 1
        val header = ByteArray(27 + segments)
        "OggS".forEachIndexed { i, c -> header[i] = c.code.toByte() }
        header[5] = flags.toByte()
        for (i in 0 until 8) header[6 + i] = (granule ushr (i * 8)).toByte()
        putLe(header, 14, 0x1234)
        putLe(header, 18, sequence)
        header[26] = segments.toByte()
        for (i in 0 until segments) header[27 + i] = (if (i == segments - 1) packet.size % 255 else 255).toByte()
        putLe(header, 22, OggOpusLyrics.pageCrc(header, packet, 0, packet.size))
        return header + packet
    }

    private fun readOggPages(bytes: ByteArray): List<OggPage> {
        val pages = ArrayList<OggPage>()
        var offset = 0
        while (offset < bytes.size) {
            val segments = bytes[offset + 26].toInt() and 0xff
            val headerSize = 27 + segments
            val bodySize = (0 until segments).sumOf { bytes[offset + 27 + it].toInt() and 0xff }
            val header = bytes.copyOfRange(offset, offset + headerSize)
            val body = bytes.copyOfRange(offset + headerSize, offset + headerSize + bodySize)
            val stored = le(header, 22)
            putLe(header, 22, 0)
            pages += OggPage(le(header, 18), body, OggOpusLyrics.pageCrc(header, body, 0, body.size) == stored)
            offset += headerSize + bodySize
        }
        return pages
    }

    private fun opusComments(packet: ByteArray): List<String> {
        var offset = 8
        val vendor = le(packet, offset)
        offset += 4 + vendor
        val count = le(packet, offset)
        offset += 4
        return List(count) {
            val length = le(packet, offset)
            offset += 4
            String(packet, offset, length, Charsets.UTF_8).also { offset += length }
        }
    }

    private fun box(
        type: String,
        payload: ByteArray,
    ): ByteArray {
        val header = ByteArray(8)
        val size = 8 + payload.size
        for (i in 0 until 4) header[i] = (size ushr ((3 - i) * 8)).toByte()
        type.toByteArray(Charsets.ISO_8859_1).copyInto(header, 4)
        return header + payload
    }

    private fun topLevelTypes(bytes: ByteArray): List<Pair<String, Int>> {
        val result = ArrayList<Pair<String, Int>>()
        var offset = 0
        while (offset < bytes.size) {
            val size = be(bytes, offset)
            result += String(bytes, offset + 4, 4, Charsets.ISO_8859_1) to offset
            offset += size
        }
        return result
    }

    /** Texts of every ©lyr data item in the file. */
    private fun lyricsItems(bytes: ByteArray): List<String> {
        val marker = "©lyr".toByteArray(Charsets.ISO_8859_1)
        val result = ArrayList<String>()
        for (i in 4..bytes.size - 4) {
            if ((0 until 4).all { bytes[i + it] == marker[it] }) {
                val size = be(bytes, i - 4)
                // ©lyr box: header, then a data box with 8 bytes of type and locale before the text.
                result += String(bytes, i + 4 + 16, size - 8 - 16, Charsets.UTF_8)
            }
        }
        return result
    }

    private fun ByteArrayOutputStream.writeLe(value: Int) {
        for (i in 0 until 4) write(value ushr (i * 8))
    }

    private fun putLe(
        bytes: ByteArray,
        offset: Int,
        value: Int,
    ) {
        for (i in 0 until 4) bytes[offset + i] = (value ushr (i * 8)).toByte()
    }

    private fun le(
        bytes: ByteArray,
        offset: Int,
    ): Int = (0 until 4).fold(0) { acc, i -> acc or ((bytes[offset + i].toInt() and 0xff) shl (i * 8)) }

    private fun be(
        bytes: ByteArray,
        offset: Int,
    ): Int = (0 until 4).fold(0) { acc, i -> (acc shl 8) or (bytes[offset + i].toInt() and 0xff) }
}
