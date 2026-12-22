/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** sha256 of each downloaded file, kept until the file changes, so manifests are cheap to rebuild. */
internal class SyncHashStore(
    private val file: File,
) {
    @Serializable
    data class Entry(
        val key: String,
        val size: Long,
        val sha256: String,
    )

    private val serializer = MapSerializer(String.serializer(), Entry.serializer())
    private val json = Json { ignoreUnknownKeys = true }
    private val entries: MutableMap<String, Entry> =
        runCatching { json.decodeFromString(serializer, file.readText()).toMutableMap() }.getOrDefault(mutableMapOf())
    private var dirty = false

    @Synchronized
    fun get(
        videoId: String,
        key: String,
        size: Long,
    ): String? = entries[videoId]?.takeIf { it.key == key && it.size == size }?.sha256

    @Synchronized
    fun put(
        videoId: String,
        entry: Entry,
    ) {
        if (entries.put(videoId, entry) != entry) dirty = true
    }

    @Synchronized
    fun retain(videoIds: Set<String>) {
        if (entries.keys.retainAll(videoIds)) dirty = true
    }

    @Synchronized
    fun save() {
        if (!dirty) return
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(json.encodeToString(serializer, entries))
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
            dirty = false
        }
    }
}

internal fun sha256Hex(input: InputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    input.use {
        while (true) {
            val count = it.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().toHex()
}

internal fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
