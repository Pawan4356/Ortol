package com.music.ortol.shared.auth

import com.music.ortol.shared.settings.Settings
import com.music.ortol.shared.state.GlobalInnerTube
import com.music.ortol.shared.state.GlobalYouTube
import com.music.ortol.shared.youtube.logging.YtLogger
import kotlinx.coroutines.CancellationException

/** Ortol has no sign-in: InnerTube runs on visitor data only. */
object AnonymousYouTubeSession {
    /** Drops credentials left by an older install, then installs the stored visitor data. */
    fun applyStored() {
        if (Settings.shared.credentialsPending) return
        if (Settings.shared.innerTubeCookie.isNotBlank()) invalidateYouTubeSession(GlobalInnerTube.instance)
        GlobalYouTube.updateSession(
            cookie = null,
            visitorData = Settings.shared.visitorData.ifEmpty { null },
            dataSyncId = null,
            authUser = "0",
            useLoginForBrowse = false,
        )
    }

    /** Like [applyStored], and fetches visitor data first when none is stored. */
    suspend fun restore() {
        applyStored()
        if (Settings.shared.credentialsPending || Settings.shared.visitorData.isNotBlank()) return
        val fresh =
            try {
                GlobalInnerTube.instance.fetchFreshVisitorData()
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                YtLogger.w("YouTubeAuth", "Visitor refresh failed type=${error::class.simpleName}")
                null
            }
        if (fresh.isNullOrBlank() || Settings.shared.credentialsPending || Settings.shared.visitorData.isNotBlank()) return
        Settings.shared.visitorData = fresh
        applyStored()
    }
}
