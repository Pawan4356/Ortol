package com.music.ortol.shared.sync

import com.music.ortol.shared.deviceconnect.DeviceCrypto
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LibrarySyncTransportTest {
    private val secret = ByteArray(32) { it.toByte() }

    @Test
    fun signatureCoversEveryField() {
        val key = SyncAuth.syncKey(secret)
        val base = SyncAuth.signature(key, "GET", "/sync/v1/manifest", "device-a", 1_000L, "nonce")
        assertEquals(base, SyncAuth.signature(key, "get", "/sync/v1/manifest", "device-a", 1_000L, "nonce"))
        assertNotEquals(base, SyncAuth.signature(key, "POST", "/sync/v1/manifest", "device-a", 1_000L, "nonce"))
        assertNotEquals(base, SyncAuth.signature(key, "GET", "/sync/v1/track/x", "device-a", 1_000L, "nonce"))
        assertNotEquals(base, SyncAuth.signature(key, "GET", "/sync/v1/manifest", "device-b", 1_000L, "nonce"))
        assertNotEquals(base, SyncAuth.signature(key, "GET", "/sync/v1/manifest", "device-a", 1_001L, "nonce"))
        assertNotEquals(base, SyncAuth.signature(key, "GET", "/sync/v1/manifest", "device-a", 1_000L, "other"))
        assertNotEquals(base, SyncAuth.signature(SyncAuth.syncKey(ByteArray(32)), "GET", "/sync/v1/manifest", "device-a", 1_000L, "nonce"))
    }

    @Test
    fun headersVerifyWithTheSameKey() {
        val key = SyncAuth.syncKey(secret)
        val headers = SyncAuth.headers(key, "GET", "/sync/v1/manifest", "device-a", nonce = "n1", time = 42L)
        val expected = SyncAuth.signature(key, "GET", "/sync/v1/manifest", "device-a", 42L, "n1")
        assertTrue(SyncAuth.matches(expected, headers.getValue(SyncAuth.HEADER_SIGNATURE)))
        assertEquals("device-a", headers[SyncAuth.HEADER_DEVICE])
    }

    @Test
    fun manifestEncryptionIsBoundToTheRequestNonce() {
        val key = SyncAuth.manifestKey(SyncAuth.syncKey(secret))
        val sealed = DeviceCrypto.aesGcmEncrypt(key, "manifest".encodeToByteArray(), "n1".encodeToByteArray())
        assertEquals("manifest", DeviceCrypto.aesGcmDecrypt(key, sealed, "n1".encodeToByteArray()).decodeToString())
        assertTrue(runCatching { DeviceCrypto.aesGcmDecrypt(key, sealed, "n2".encodeToByteArray()) }.isFailure)
    }

    @Test
    fun noncesCannotBeReplayed() {
        val cache = SyncNonceCache(capacity = 2)
        assertTrue(cache.accept("a", 0L))
        assertFalse(cache.accept("a", 1L))
        assertFalse(cache.accept("", 1L))
        assertTrue(cache.accept("b", 1L))
        assertTrue(cache.accept("c", 2L))
        // Old entries expire once they are outside twice the clock-skew window.
        assertTrue(cache.accept("a", 3 * SyncAuth.MAX_CLOCK_SKEW_MS))
    }

    @Test
    fun hashStoreForgetsChangedFiles() {
        val dir = Files.createTempDirectory("sync-hashes").toFile()
        try {
            val file = File(dir, "hashes.json")
            val store = SyncHashStore(file)
            store.put("x", SyncHashStore.Entry("path|1", 10, "a".repeat(64)))
            store.save()
            val reloaded = SyncHashStore(file)
            assertEquals("a".repeat(64), reloaded.get("x", "path|1", 10))
            assertNull(reloaded.get("x", "path|2", 10))
            assertNull(reloaded.get("x", "path|1", 11))
            reloaded.retain(emptySet())
            assertNull(reloaded.get("x", "path|1", 10))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun sha256MatchesKnownValue() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            sha256Hex(ByteArrayInputStream("abc".encodeToByteArray())),
        )
    }

    @Test
    fun skipFullyPositionsTheStream() {
        val input = ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)).skipFully(2)
        assertEquals(3, input.read())
    }
}
