/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.sync

import com.music.ortol.shared.deviceconnect.DeviceCrypto
import java.security.MessageDigest
import java.util.Base64

/**
 * Request signing for library sync. Both devices derive [syncKey] from the pair secret DeviceConnect
 * agreed on when they were paired, so only paired devices can read each other's library. Every request
 * carries the sender's device id, a timestamp and a fresh nonce, signed with HMAC-SHA256.
 */
internal object SyncAuth {
    const val HEADER_DEVICE = "X-Ortol-Sync-Device"
    const val HEADER_TIME = "X-Ortol-Sync-Time"
    const val HEADER_NONCE = "X-Ortol-Sync-Nonce"
    const val HEADER_SIGNATURE = "X-Ortol-Sync-Signature"
    const val MAX_CLOCK_SKEW_MS = 5 * 60 * 1000L

    fun syncKey(pairSecret: ByteArray): ByteArray = DeviceCrypto.hmacSha256(pairSecret, "ortol-sync-v1/key".encodeToByteArray())

    /** Key the manifest is encrypted with; the request nonce is the associated data. */
    fun manifestKey(syncKey: ByteArray): ByteArray =
        DeviceCrypto.hkdfSha256(syncKey, null, "ortol-sync-v1/manifest".encodeToByteArray())

    fun signature(
        syncKey: ByteArray,
        method: String,
        path: String,
        deviceId: String,
        time: Long,
        nonce: String,
    ): String =
        encode(DeviceCrypto.hmacSha256(syncKey, "v1\n${method.uppercase()}\n$path\n$deviceId\n$time\n$nonce".encodeToByteArray()))

    fun newNonce(): String = encode(DeviceCrypto.secureRandomBytes(16))

    fun headers(
        syncKey: ByteArray,
        method: String,
        path: String,
        deviceId: String,
        nonce: String = newNonce(),
        time: Long = System.currentTimeMillis(),
    ): Map<String, String> =
        mapOf(
            HEADER_DEVICE to deviceId,
            HEADER_TIME to time.toString(),
            HEADER_NONCE to nonce,
            HEADER_SIGNATURE to signature(syncKey, method, path, deviceId, time, nonce),
        )

    fun matches(
        expected: String,
        actual: String,
    ): Boolean = MessageDigest.isEqual(expected.encodeToByteArray(), actual.encodeToByteArray())

    private fun encode(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}

/** Remembers recent nonces so a captured request cannot be replayed inside the clock-skew window. */
internal class SyncNonceCache(
    private val capacity: Int = 4096,
) {
    private val seen = LinkedHashMap<String, Long>()

    @Synchronized
    fun accept(
        nonce: String,
        now: Long,
    ): Boolean {
        val iterator = seen.entries.iterator()
        while (iterator.hasNext()) {
            if (now - iterator.next().value > 2 * SyncAuth.MAX_CLOCK_SKEW_MS) iterator.remove() else break
        }
        if (nonce.isBlank() || nonce.length > 64 || seen.containsKey(nonce)) return false
        if (seen.size >= capacity) seen.remove(seen.keys.first())
        seen[nonce] = now
        return true
    }
}
