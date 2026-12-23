/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.storage

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile

/**
 * Writes lyrics into a downloaded song's file without touching the audio: a `LYRICS` comment in Ogg Opus and
 * a `©lyr` atom in M4A, which is where other music players look for them. Any lyrics already there are replaced.
 */
object AudioLyricsTags {
    /** Copies [source] to [target] with [lyrics] in its tags. False when the format is not Ogg Opus or plain M4A. */
    fun write(
        source: File,
        target: File,
        lyrics: String,
    ): Boolean {
        val magic = ByteArray(12)
        RandomAccessFile(source, "r").use { file ->
            if (file.length() < magic.size) return false
            file.readFully(magic)
        }
        val written =
            try {
                when {
                    magic.matches(0, "OggS") -> OggOpusLyrics.write(source, target, lyrics)
                    magic.matches(4, "ftyp") -> Mp4Lyrics.write(source, target, lyrics)
                    else -> false
                }
            } catch (e: Exception) {
                target.delete()
                throw e
            }
        if (!written) target.delete()
        return written
    }
}

private fun ByteArray.matches(
    offset: Int,
    text: String,
): Boolean = size >= offset + text.length && text.indices.all { this[offset + it] == text[it].code.toByte() }

internal object OggOpusLyrics {
    private const val LYRICS_KEY = "LYRICS"
    private val replacedKeys = setOf("LYRICS", "UNSYNCEDLYRICS")

    fun write(
        source: File,
        target: File,
        lyrics: String,
    ): Boolean {
        DataInputStream(BufferedInputStream(source.inputStream(), 64 * 1024)).use { input ->
            val head = readPage(input) ?: return false
            if (head.flags and 0x02 == 0 || !head.body.matches(0, "OpusHead") || head.lacing.lastOrNull() == 255) return false
            val serial = head.serial

            // The comment header may span several pages, and audio always starts on a fresh page after it.
            val tags = ByteArrayOutputStream()
            var complete = false
            while (!complete) {
                val page = readPage(input) ?: return false
                if (page.serial != serial) return false
                var offset = 0
                page.lacing.forEachIndexed { index, segment ->
                    tags.write(page.body, offset, segment)
                    offset += segment
                    if (segment < 255) {
                        // Audio in the same page as the comment header is not allowed, so it is not handled.
                        if (index != page.lacing.lastIndex) return false
                        complete = true
                    }
                }
            }
            val packet = rewriteComments(tags.toByteArray(), lyrics) ?: return false

            BufferedOutputStream(target.outputStream(), 64 * 1024).use { output ->
                output.write(head.header)
                output.write(head.body)
                var sequence = writePacket(output, packet, serial, sequence = 1)
                while (true) {
                    val page = readPage(input) ?: break
                    if (page.serial != serial) return false
                    page.header.putLittleEndian(18, sequence++)
                    page.header.putLittleEndian(22, 0)
                    page.header.putLittleEndian(22, pageCrc(page.header, page.body, 0, page.body.size))
                    output.write(page.header)
                    output.write(page.body)
                }
            }
        }
        return true
    }

    /** Rebuilds an OpusTags packet with [lyrics] in place of any lyrics comment. Null when it is not one. */
    internal fun rewriteComments(
        packet: ByteArray,
        lyrics: String,
    ): ByteArray? {
        if (!packet.matches(0, "OpusTags") || packet.size < 16) return null
        var offset = 8
        fun readLength(): Int? {
            if (offset + 4 > packet.size) return null
            val value = packet.littleEndianInt(offset)
            offset += 4
            return value.takeIf { it >= 0 && it <= packet.size - offset }
        }
        val vendorLength = readLength() ?: return null
        val vendor = packet.copyOfRange(offset, offset + vendorLength)
        offset += vendorLength
        val count = readLength() ?: return null
        val comments = ArrayList<ByteArray>(count + 1)
        repeat(count) {
            val length = readLength() ?: return null
            comments += packet.copyOfRange(offset, offset + length)
            offset += length
        }
        // Binary data after the comments is kept as it was (RFC 7845 §5.2).
        val trailing = packet.copyOfRange(offset, packet.size)
        val kept =
            comments.filterNot { comment ->
                val key = comment.decodeToString().substringBefore('=', "").uppercase()
                key in replacedKeys
            } + "$LYRICS_KEY=$lyrics".encodeToByteArray()
        return ByteArrayOutputStream()
            .apply {
                write("OpusTags".encodeToByteArray())
                writeLittleEndian(vendor.size)
                write(vendor)
                writeLittleEndian(kept.size)
                kept.forEach { comment ->
                    writeLittleEndian(comment.size)
                    write(comment)
                }
                write(trailing)
            }.toByteArray()
    }

    private class Page(
        val header: ByteArray,
        val body: ByteArray,
    ) {
        val flags: Int get() = header[5].toInt() and 0xff
        val serial: Int get() = header.littleEndianInt(14)
        val lacing: IntArray get() = IntArray(header[26].toInt() and 0xff) { header[27 + it].toInt() and 0xff }
    }

    private fun readPage(input: DataInputStream): Page? {
        val first = input.read()
        if (first < 0) return null
        val fixed = ByteArray(27)
        fixed[0] = first.toByte()
        try {
            input.readFully(fixed, 1, fixed.size - 1)
            check(fixed.matches(0, "OggS") && fixed[4].toInt() == 0) { "Not an Ogg page" }
            val segments = fixed[26].toInt() and 0xff
            val header = fixed.copyOf(27 + segments)
            input.readFully(header, 27, segments)
            var bodySize = 0
            for (index in 0 until segments) bodySize += header[27 + index].toInt() and 0xff
            val body = ByteArray(bodySize)
            input.readFully(body)
            return Page(header, body)
        } catch (e: EOFException) {
            throw IllegalStateException("Truncated Ogg page", e)
        }
    }

    /** Writes one packet across as many pages as it needs and returns the next page sequence number. */
    private fun writePacket(
        output: OutputStream,
        packet: ByteArray,
        serial: Int,
        sequence: Int,
    ): Int {
        var next = sequence
        val totalSegments = packet.size / 255 + 1
        var segmentOffset = 0
        var packetOffset = 0
        while (segmentOffset < totalSegments) {
            val segmentCount = minOf(255, totalSegments - segmentOffset)
            val lastPage = segmentOffset + segmentCount == totalSegments
            val payloadSize = if (lastPage) packet.size - packetOffset else segmentCount * 255
            val header = ByteArray(27 + segmentCount)
            "OggS".forEachIndexed { index, char -> header[index] = char.code.toByte() }
            header[5] = (if (segmentOffset > 0) 1 else 0).toByte()
            // Granule position 0 for header packets; continued pages that end no packet use -1.
            val granule = if (lastPage) 0L else -1L
            for (index in 0 until 8) header[6 + index] = (granule ushr (index * 8)).toByte()
            header.putLittleEndian(14, serial)
            header.putLittleEndian(18, next++)
            header[26] = segmentCount.toByte()
            for (index in 0 until segmentCount) {
                header[27 + index] = (if (lastPage && index == segmentCount - 1) packet.size % 255 else 255).toByte()
            }
            header.putLittleEndian(22, pageCrc(header, packet, packetOffset, payloadSize))
            output.write(header)
            output.write(packet, packetOffset, payloadSize)
            segmentOffset += segmentCount
            packetOffset += payloadSize
        }
        return next
    }

    private val crcTable =
        IntArray(256) { index ->
            var crc = index shl 24
            repeat(8) { crc = if (crc < 0) (crc shl 1) xor 0x04c11db7 else crc shl 1 }
            crc
        }

    /** Ogg page CRC: the header, with its CRC field zeroed, followed by the body. */
    internal fun pageCrc(
        header: ByteArray,
        body: ByteArray,
        bodyOffset: Int,
        bodyLength: Int,
    ): Int = crcOf(body, bodyOffset, bodyLength, crcOf(header, 0, header.size, 0))

    internal fun crcOf(
        bytes: ByteArray,
        offset: Int,
        length: Int,
        initial: Int,
    ): Int {
        var crc = initial
        for (index in offset until offset + length) {
            crc = (crc shl 8) xor crcTable[((crc ushr 24) xor (bytes[index].toInt() and 0xff)) and 0xff]
        }
        return crc
    }
}

internal object Mp4Lyrics {
    private const val MAX_MOVIE_BYTES = 64 * 1024 * 1024

    private class Box(
        val offset: Long,
        val size: Long,
        val headerSize: Int,
        val type: String,
        val sizeIsZero: Boolean,
    )

    fun write(
        source: File,
        target: File,
        lyrics: String,
    ): Boolean {
        val boxes = ArrayList<Box>()
        val moviePayload: ByteArray
        RandomAccessFile(source, "r").use { file ->
            val length = file.length()
            var offset = 0L
            while (offset < length) {
                if (length - offset < 8) return false
                file.seek(offset)
                val shortSize = file.readInt().toLong() and 0xffffffffL
                val typeBytes = ByteArray(4).also(file::readFully)
                val headerSize = if (shortSize == 1L) 16 else 8
                if (length - offset < headerSize) return false
                val size =
                    when (shortSize) {
                        0L -> length - offset
                        1L -> file.readLong()
                        else -> shortSize
                    }
                if (size < headerSize || size > length - offset) return false
                boxes += Box(offset, size, headerSize, String(typeBytes, Charsets.ISO_8859_1), shortSize == 0L)
                offset += size
            }
            // Fragmented files keep their sample tables in moof boxes that must follow moov.
            if (boxes.any { it.type == "moof" }) return false
            val movie = boxes.singleOrNull { it.type == "moov" } ?: return false
            val payloadSize = movie.size - movie.headerSize
            if (payloadSize > MAX_MOVIE_BYTES) return false
            moviePayload = ByteArray(payloadSize.toInt())
            file.seek(movie.offset + movie.headerSize)
            file.readFully(moviePayload)
        }
        val movie = boxes.single { it.type == "moov" }
        val tagged = box("moov", withLyrics(moviePayload, lyrics) ?: return false)
        val movieIsLast = movie === boxes.last()
        val last = boxes.last()
        if (!movieIsLast && last.sizeIsZero && last.size > 0xffffffffL) return false

        source.inputStream().use { input ->
            BufferedOutputStream(target.outputStream(), 64 * 1024).use { output ->
                // Media data keeps its offsets, so the chunk offset tables inside moov stay valid.
                val copyLength = if (movieIsLast) movie.offset else source.length()
                input.copyExactly(output, copyLength)
                if (!movieIsLast) output.write(tagged)
            }
        }
        RandomAccessFile(target, "rw").use { file ->
            if (movieIsLast) {
                file.seek(movie.offset)
                file.write(tagged)
            } else {
                // The old movie box becomes free space; a box sized "to end of file" gets its real size first.
                file.seek(movie.offset + 4)
                file.write("free".toByteArray(Charsets.ISO_8859_1))
                if (last.sizeIsZero) {
                    file.seek(last.offset)
                    file.writeInt(last.size.toInt())
                }
            }
        }
        return true
    }

    /** The moov payload with a ©lyr item in udta/meta/ilst, creating the boxes that are missing. */
    internal fun withLyrics(
        moviePayload: ByteArray,
        lyrics: String,
    ): ByteArray? {
        val lyricsItem = box("©lyr", box("data", byteArrayOf(0, 0, 0, 1, 0, 0, 0, 0) + lyrics.encodeToByteArray()))

        fun ilst(existing: ByteArray?): ByteArray? {
            var kept = ByteArray(0)
            if (existing != null) {
                val items = children(existing, 0) ?: return null
                items.filter { it.type != "©lyr" }.forEach { kept += existing.copyOfRange(it.start, it.end) }
            }
            return box("ilst", kept + lyricsItem)
        }

        fun meta(existing: ByteArray?): ByteArray? {
            if (existing == null) {
                val handler = box("hdlr", ByteArray(8) + "mdir".encodeToByteArray() + "appl".encodeToByteArray() + ByteArray(9))
                return box("meta", ByteArray(4) + handler + ilst(null)!!)
            }
            // ISO meta is a full box (4 bytes of version and flags); some QuickTime writers leave them out.
            val start = if (existing.size >= 12 && existing.matches(8, "hdlr")) 4 else 0
            return replaceChild(existing, start, "ilst", ::ilst)?.let { box("meta", it) }
        }

        fun udta(existing: ByteArray?): ByteArray? =
            if (existing == null) {
                meta(null)?.let { box("udta", it) }
            } else {
                replaceChild(existing, 0, "meta", ::meta)?.let { box("udta", it) }
            }

        return replaceChild(moviePayload, 0, "udta", ::udta)
    }

    private class Child(
        val start: Int,
        val end: Int,
        val headerSize: Int,
        val type: String,
    )

    private fun children(
        payload: ByteArray,
        start: Int,
    ): List<Child>? {
        val result = ArrayList<Child>()
        var offset = start
        while (offset < payload.size) {
            if (payload.size - offset < 8) return null
            val shortSize = payload.bigEndianInt(offset).toLong() and 0xffffffffL
            val type = String(payload, offset + 4, 4, Charsets.ISO_8859_1)
            val headerSize = if (shortSize == 1L) 16 else 8
            if (payload.size - offset < headerSize) return null
            val size =
                when (shortSize) {
                    0L -> (payload.size - offset).toLong()
                    1L -> (0 until 8).fold(0L) { acc, i -> (acc shl 8) or (payload[offset + 8 + i].toLong() and 0xff) }
                    else -> shortSize
                }
            if (size < headerSize || size > payload.size - offset) return null
            result += Child(offset, offset + size.toInt(), headerSize, type)
            offset += size.toInt()
        }
        return result
    }

    /**
     * Rebuilds [payload] with its first child of [type] replaced by [transform] of that child's payload (null
     * when it is missing, in which case the result is appended). Null when the boxes cannot be parsed.
     */
    private fun replaceChild(
        payload: ByteArray,
        start: Int,
        type: String,
        transform: (ByteArray?) -> ByteArray?,
    ): ByteArray? {
        val items = children(payload, start) ?: return null
        val match = items.firstOrNull { it.type == type }
        val replacement = transform(match?.let { payload.copyOfRange(it.start + it.headerSize, it.end) }) ?: return null
        return if (match == null) {
            payload + replacement
        } else {
            payload.copyOfRange(0, match.start) + replacement + payload.copyOfRange(match.end, payload.size)
        }
    }

    private fun box(
        type: String,
        payload: ByteArray,
    ): ByteArray {
        val size = 8 + payload.size
        val header = ByteArray(8)
        header.putBigEndian(0, size)
        type.toByteArray(Charsets.ISO_8859_1).copyInto(header, 4)
        return header + payload
    }
}

private fun java.io.InputStream.copyExactly(
    output: OutputStream,
    count: Long,
) {
    val buffer = ByteArray(64 * 1024)
    var remaining = count
    while (remaining > 0) {
        val read = read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
        if (read < 0) throw EOFException("File is shorter than expected")
        output.write(buffer, 0, read)
        remaining -= read
    }
}

private fun ByteArray.littleEndianInt(offset: Int): Int =
    (this[offset].toInt() and 0xff) or
        ((this[offset + 1].toInt() and 0xff) shl 8) or
        ((this[offset + 2].toInt() and 0xff) shl 16) or
        ((this[offset + 3].toInt() and 0xff) shl 24)

private fun ByteArray.bigEndianInt(offset: Int): Int =
    ((this[offset].toInt() and 0xff) shl 24) or
        ((this[offset + 1].toInt() and 0xff) shl 16) or
        ((this[offset + 2].toInt() and 0xff) shl 8) or
        (this[offset + 3].toInt() and 0xff)

private fun ByteArray.putLittleEndian(
    offset: Int,
    value: Int,
) {
    for (index in 0 until 4) this[offset + index] = (value ushr (index * 8)).toByte()
}

private fun ByteArray.putBigEndian(
    offset: Int,
    value: Int,
) {
    for (index in 0 until 4) this[offset + index] = (value ushr ((3 - index) * 8)).toByte()
}

private fun ByteArrayOutputStream.writeLittleEndian(value: Int) {
    for (index in 0 until 4) write(value ushr (index * 8))
}
