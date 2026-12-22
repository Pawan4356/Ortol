/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.sync

import com.music.ortol.shared.deviceconnect.DeviceCrypto
import com.music.ortol.shared.deviceconnect.isDeviceConnectAllowedClientAddress
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.header
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondOutputStream
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

internal object SyncRoutes {
    const val MANIFEST = "/sync/v1/manifest"
    const val REQUEST = "/sync/v1/request"
    private const val TRACK_PREFIX = "/sync/v1/track/"

    fun track(videoId: String) = TRACK_PREFIX + videoId
}

private class AuthorizedPeer(
    val deviceId: String,
    val key: ByteArray,
    val nonce: String,
)

/** Library sync endpoints, served by the DeviceConnect server on the same port. */
fun Routing.librarySyncRoutes() {
    get(SyncRoutes.MANIFEST) {
        val peer = call.authorizeSyncPeer("GET") ?: return@get
        val manifest =
            try {
                LibrarySync.buildManifest()
            } catch (_: Exception) {
                call.respond(HttpStatusCode.ServiceUnavailable)
                return@get
            }
        val sealed =
            DeviceCrypto.aesGcmEncrypt(
                SyncAuth.manifestKey(peer.key),
                manifest.encode().encodeToByteArray(),
                peer.nonce.encodeToByteArray(),
            )
        call.respondBytes(sealed, ContentType.Application.OctetStream)
    }
    get("/sync/v1/track/{videoId}") {
        call.authorizeSyncPeer("GET") ?: return@get
        val videoId = call.parameters["videoId"].orEmpty()
        val download =
            LibrarySync.servedDownload(videoId) ?: run {
                call.respond(HttpStatusCode.NotFound)
                return@get
            }
        val start =
            call.request
                .header(HttpHeaders.Range)
                ?.removePrefix("bytes=")
                ?.substringBefore('-')
                ?.toLongOrNull()
                ?.takeIf { it in 0 until download.size } ?: 0L
        val input =
            withContext(Dispatchers.IO) { runCatching { LibrarySync.openServed(videoId, start) }.getOrNull() } ?: run {
                call.respond(HttpStatusCode.NotFound)
                return@get
            }
        call.response.header(HttpHeaders.AcceptRanges, "bytes")
        if (start > 0) call.response.header(HttpHeaders.ContentRange, "bytes $start-${download.size - 1}/${download.size}")
        call.respondOutputStream(
            contentType = ContentType.Application.OctetStream,
            status = if (start > 0) HttpStatusCode.PartialContent else HttpStatusCode.OK,
        ) {
            input.use { it.copyTo(this, 64 * 1024) }
        }
    }
    post(SyncRoutes.REQUEST) {
        val peer = call.authorizeSyncPeer("POST") ?: return@post
        // Paired devices are trusted, so their requests are accepted without a prompt.
        LibrarySync.syncRequestedBy(peer.deviceId)
        call.respond(HttpStatusCode.Accepted)
    }
}

private suspend fun ApplicationCall.authorizeSyncPeer(method: String): AuthorizedPeer? {
    suspend fun refuse(status: HttpStatusCode): AuthorizedPeer? {
        respond(status)
        return null
    }
    if (!isDeviceConnectAllowedClientAddress(request.local.remoteAddress)) return refuse(HttpStatusCode.Forbidden)
    val manager = LibrarySync.localManager ?: return refuse(HttpStatusCode.ServiceUnavailable)
    val deviceId = request.header(SyncAuth.HEADER_DEVICE).orEmpty()
    val time = request.header(SyncAuth.HEADER_TIME)?.toLongOrNull() ?: return refuse(HttpStatusCode.Unauthorized)
    val nonce = request.header(SyncAuth.HEADER_NONCE).orEmpty()
    val signature = request.header(SyncAuth.HEADER_SIGNATURE).orEmpty()
    val now = System.currentTimeMillis()
    if (deviceId.isBlank() || abs(now - time) > SyncAuth.MAX_CLOCK_SKEW_MS) return refuse(HttpStatusCode.Unauthorized)
    val secret = manager.librarySyncSecret(deviceId) ?: return refuse(HttpStatusCode.Forbidden)
    val key = SyncAuth.syncKey(secret)
    val expected = SyncAuth.signature(key, method, request.path(), deviceId, time, nonce)
    if (!SyncAuth.matches(expected, signature)) return refuse(HttpStatusCode.Unauthorized)
    if (!LibrarySync.nonces.accept(nonce, now)) return refuse(HttpStatusCode.Unauthorized)
    return AuthorizedPeer(deviceId, key, nonce)
}
