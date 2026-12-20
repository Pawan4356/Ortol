/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.desktop.state.playback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.music.ortol.desktop.listentogether.DesktopListenTogetherPlayback
import com.music.ortol.desktop.state.app.AppState
import com.music.ortol.desktop.utils.AppLogger
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.listen_together_became_host
import com.music.ortol.shared.generated.resources.listen_together_blocked_by_host
import com.music.ortol.shared.generated.resources.listen_together_log_host_changed
import com.music.ortol.shared.generated.resources.listen_together_log_join_rejected
import com.music.ortol.shared.generated.resources.listen_together_log_joined_room
import com.music.ortol.shared.generated.resources.listen_together_log_kicked_from_room
import com.music.ortol.shared.generated.resources.listen_together_log_reconnected_to_room
import com.music.ortol.shared.generated.resources.listen_together_log_room_created
import com.music.ortol.shared.generated.resources.listen_together_log_server_error
import com.music.ortol.shared.generated.resources.listen_together_log_suggestion_received
import com.music.ortol.shared.generated.resources.listen_together_log_user_joined
import com.music.ortol.shared.generated.resources.listen_together_log_user_left
import com.music.ortol.shared.generated.resources.listen_together_log_waiting_for_buffers
import com.music.ortol.shared.generated.resources.listen_together_queue_too_large
import com.music.ortol.shared.generated.resources.listen_together_suggestion_approved
import com.music.ortol.shared.generated.resources.listen_together_suggestion_rejected
import com.music.ortol.shared.generated.resources.listen_together_suggestion_submitted
import com.music.ortol.shared.generated.resources.listen_together_track_load_failed
import com.music.ortol.shared.generated.resources.scrobble_connection_failed
import com.music.ortol.shared.listentogether.ListenTogetherLogLevel
import com.music.ortol.shared.listentogether.ListenTogetherLogger
import com.music.ortol.shared.listentogether.ListenTogetherManager
import com.music.ortol.shared.listentogether.ListenTogetherPresentationText
import com.music.ortol.shared.listentogether.ListenTogetherRoomRole
import com.music.ortol.shared.listentogether.ListenTogetherText
import com.music.ortol.shared.listentogether.ListenTogetherTrackResolver
import com.music.ortol.shared.listentogether.network.isAllowedListenTogetherServerUrl
import com.music.ortol.shared.listentogether.toSongItem
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.network.HttpFailureLog
import com.music.ortol.shared.network.WindowsTrustStore
import com.music.ortol.shared.settings.Settings
import com.music.ortol.shared.state.GlobalYouTubeRepository
import com.music.ortol.shared.utils.XdgUtils
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.websocket.WebSockets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap

object ListenTogetherState {
    private const val MAX_FRAME_SIZE_BYTES = 256L * 1024
    private val timestampFormatter = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())
    private val presentationTextMap = ConcurrentHashMap<ListenTogetherText, String>()

    init {
        migrateLegacySettings()
        AppState.scope.launch(Dispatchers.IO) { preloadPresentationText() }
    }

    private suspend fun preloadPresentationText() {
        presentationTextMap[ListenTogetherText.CONNECTION_FAILED] = getString(Res.string.scrobble_connection_failed)
        presentationTextMap[ListenTogetherText.ROOM_CREATED] = getString(Res.string.listen_together_log_room_created)
        presentationTextMap[ListenTogetherText.JOINED_ROOM] = getString(Res.string.listen_together_log_joined_room)
        presentationTextMap[ListenTogetherText.JOIN_REJECTED] = getString(Res.string.listen_together_log_join_rejected)
        presentationTextMap[ListenTogetherText.KICKED] = getString(Res.string.listen_together_log_kicked_from_room)
        presentationTextMap[ListenTogetherText.SERVER_ERROR] = getString(Res.string.listen_together_log_server_error)
        presentationTextMap[ListenTogetherText.BLOCKED_BY_HOST] = getString(Res.string.listen_together_blocked_by_host)
        presentationTextMap[ListenTogetherText.BUFFER_WAIT] = getString(Res.string.listen_together_log_waiting_for_buffers)
        presentationTextMap[ListenTogetherText.HOST_CHANGED] = getString(Res.string.listen_together_log_host_changed)
        presentationTextMap[ListenTogetherText.USER_JOINED] = getString(Res.string.listen_together_log_user_joined)
        presentationTextMap[ListenTogetherText.USER_LEFT] = getString(Res.string.listen_together_log_user_left)
        presentationTextMap[ListenTogetherText.RECONNECTED] = getString(Res.string.listen_together_log_reconnected_to_room)
        presentationTextMap[ListenTogetherText.SUGGESTION_SUBMITTED] = getString(Res.string.listen_together_suggestion_submitted)
        presentationTextMap[ListenTogetherText.SUGGESTION_APPROVED] = getString(Res.string.listen_together_suggestion_approved)
        presentationTextMap[ListenTogetherText.SUGGESTION_REJECTED] = getString(Res.string.listen_together_suggestion_rejected)
        presentationTextMap[ListenTogetherText.QUEUE_TOO_LARGE] = getString(Res.string.listen_together_queue_too_large)
        presentationTextMap[ListenTogetherText.TRACK_LOAD_FAILED] = getString(Res.string.listen_together_track_load_failed)
        presentationTextMap[ListenTogetherText.BECAME_HOST] = getString(Res.string.listen_together_became_host)
        presentationTextMap[ListenTogetherText.SUGGESTION_RECEIVED] = getString(Res.string.listen_together_log_suggestion_received)
    }

    private val httpClientDelegate =
        lazy {
            HttpClient(CIO) {
                engine {
                    WindowsTrustStore.trustManager?.let { manager -> https { trustManager = manager } }
                }
                install(HttpFailureLog)
                install(WebSockets) {
                    maxFrameSize = MAX_FRAME_SIZE_BYTES
                }
                install(HttpTimeout) {
                    connectTimeoutMillis = 30_000L
                    requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
                    socketTimeoutMillis = 60_000L
                }
            }
        }
    private val httpClient by httpClientDelegate

    val listenTogetherManager =
        ListenTogetherManager(
            callerScope = AppState.scope,
            httpClientProvider = ::httpClient,
            playback = DesktopListenTogetherPlayback(),
            resolver =
                ListenTogetherTrackResolver { track ->
                    GlobalYouTubeRepository.instance.getSongMetadata(track.id) ?: track.toSongItem()
                },
            monotonicClockMs = { System.nanoTime() / 1_000_000L },
            wallClockMs = System::currentTimeMillis,
            timestampFormatter = { timestampFormatter.format(Instant.ofEpochMilli(it)) },
            presentationText = ListenTogetherPresentationText(::presentationText),
            logger =
                ListenTogetherLogger { level, message ->
                    when (level) {
                        ListenTogetherLogLevel.INFO -> {
                            AppLogger.info("ListenTogether", message)
                        }

                        ListenTogetherLogLevel.WARNING -> {
                            AppLogger.warning("ListenTogether", message)
                        }

                        ListenTogetherLogLevel.ERROR -> {
                            AppLogger.error("ListenTogether", message)
                        }

                        ListenTogetherLogLevel.DEBUG -> {
                            AppLogger.debug("ListenTogether", message)
                        }
                    }
                },
        )

    fun suggestTrack(song: SongItem) {
        listenTogetherManager.suggestTrack(song)
    }

    @Composable
    fun isListenTogetherGuest(): Boolean {
        val isInRoom by listenTogetherManager.isInRoom.collectAsState()
        val role by listenTogetherManager.role.collectAsState()
        return isInRoom && role == ListenTogetherRoomRole.GUEST
    }

    fun close() {
        listenTogetherManager.close()
        if (httpClientDelegate.isInitialized()) httpClient.close()
    }

    private fun presentationText(key: ListenTogetherText): String = presentationTextMap[key].orEmpty()

    private fun migrateLegacySettings() {
        val legacyFile = File(XdgUtils.getXdgConfigHome(), "ortol/listen_together.properties")
        val migratedFile = File(legacyFile.parentFile, "${legacyFile.name}.migrated")
        if (!legacyFile.isFile || migratedFile.exists()) return
        val properties = Properties().apply { legacyFile.inputStream().use { load(it) } }
        Settings.shared.listenTogetherUsername = properties.getProperty("username", Settings.shared.listenTogetherUsername)
        Settings.shared.listenTogetherAutoApproveJoinRequests =
            properties
                .getProperty("auto_approve_joins", Settings.shared.listenTogetherAutoApproveJoinRequests.toString())
                .toBoolean()
        Settings.shared.listenTogetherAutoApproveSongSuggestions =
            properties
                .getProperty("auto_approve_suggestions", Settings.shared.listenTogetherAutoApproveSongSuggestions.toString())
                .toBoolean()
        Settings.shared.listenTogetherSyncHostVolume =
            properties.getProperty("sync_volume", Settings.shared.listenTogetherSyncHostVolume.toString()).toBoolean()
        properties
            .getProperty("server_url")
            ?.trim()
            // Legacy settings do not record confirmation for unencrypted servers.
            ?.takeIf { it.startsWith("wss://", ignoreCase = true) && isAllowedListenTogetherServerUrl(it) }
            ?.let { Settings.shared.listenTogetherServerUrl = it }
        Settings.shared.listenTogetherCustomServers =
            properties.getProperty("custom_servers", Settings.shared.listenTogetherCustomServers)
        Settings.shared.listenTogetherBlockedUsers =
            properties
                .getProperty("blocked_users", Settings.shared.listenTogetherBlockedUsers)
                .split(',')
                .joinToString("\n") { it.trim() }
        if (!legacyFile.renameTo(migratedFile)) migratedFile.createNewFile()
    }
}
