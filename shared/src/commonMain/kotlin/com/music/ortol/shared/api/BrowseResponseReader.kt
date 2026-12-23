package com.music.ortol.shared.api

import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.models.response.BrowseResponse
import com.music.ortol.shared.youtube.logging.YtLogger
import io.ktor.client.statement.HttpResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

internal suspend fun HttpResponse.readBrowseResponse(
    innerTube: InnerTube,
    session: InnerTube.SessionSnapshot,
    authenticated: Boolean = true,
    allowVisitorBootstrap: Boolean = false,
    onAuthenticationRejected: suspend (InnerTube.SessionSnapshot) -> Unit,
): BrowseResponse =
    withContext(responseDecodeDispatcher) {
        val raw = bodyLimited<JsonObject>(FEED_RESPONSE_LIMIT)
        val responseSession = innerTube.sessionSnapshot()
        if (responseSession != session && !(allowVisitorBootstrap && innerTube.acceptsHomeVisitorBootstrap(session))) {
            throw CancellationException("YouTube session changed")
        }
        if (authenticated && innerTube.hasSapCookieAuth(session)) {
            if (raw.isYouTubeLoggedOut()) {
                YtLogger.w("YouTubeRepository", "Authenticated browse returned a signed-out response status=${status.value}")
                onAuthenticationRejected(responseSession)
                throw YouTubeSessionExpiredException()
            }
        }
        repositoryJson.decodeFromJsonElement<BrowseResponse>(raw)
    }

internal fun InnerTube.acceptsHomeVisitorBootstrap(session: InnerTube.SessionSnapshot): Boolean {
    if (!session.regionOverrideActive || session.visitorData != null) return false
    val visitor = sessionSnapshot().visitorData ?: return false
    return sessionSnapshotWithVisitorData(session, visitor) != null
}
