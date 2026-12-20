package com.music.ortol.shared.widget

import androidx.compose.runtime.snapshotFlow
import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.db.entities.KIND_CACHE
import com.music.ortol.shared.db.entities.toSongItem
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.downloaded_songs
import com.music.ortol.shared.generated.resources.error_unknown
import com.music.ortol.shared.generated.resources.liked_songs
import com.music.ortol.shared.generated.resources.my_top
import com.music.ortol.shared.generated.resources.playlist_unavailable
import com.music.ortol.shared.generated.resources.widget_play_item
import com.music.ortol.shared.model.BuiltinPlaylist
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.playback.IosPlaybackController
import com.music.ortol.shared.playback.PlaybackSnackbarEvents
import com.music.ortol.shared.playback.fromPlaylist
import com.music.ortol.shared.settings.BlockedContent
import com.music.ortol.shared.settings.Settings
import com.music.ortol.shared.state.GlobalYouTubeRepository
import com.music.ortol.shared.ui.settings.iosAppResourceEnvironment
import com.music.ortol.shared.utils.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.getString
import kotlin.time.Duration.Companion.milliseconds

private const val PLAYLISTS_KEY = "OrtolWidgetPlaylists"
private const val PICK_PREFIX = "pick-"
private const val PICK_ARTWORK_SIZE = 240
private const val LOG_TAG = "IosPlaylistWidget"

// Decoded by PlaylistsSnapshot in iosApp/OrtolWidget/PlaylistsWidget.swift.
@Serializable
private data class WidgetPlaylistPick(
    val key: String,
    val type: String,
    val id: String,
    val title: String,
    val playLabel: String,
    val artwork: String?,
    val openUrl: String,
    val isLiked: Boolean,
)

@Serializable
private data class WidgetPlaylistsSnapshot(
    val picks: List<WidgetPlaylistPick>,
)

object IosPlaylistWidget {
    private var controller: IosPlaybackController? = null
    private var database: MusicDatabase? = null
    private var scope: CoroutineScope? = null
    private var job: Job? = null
    private var playJob: Job? = null

    // Called on the main actor by PlayPlaylistIntent, which iOS runs in the app process.
    fun play(
        type: String,
        id: String,
        title: String,
    ) {
        val controller = controller ?: return
        val database = database ?: return
        val scope = scope ?: return
        // A later tap, or anything the user starts in the app meanwhile, wins over this one.
        val generation = controller.reserveExplicitPlaybackGeneration()
        playJob?.cancel()
        playJob =
            scope.launch {
                val songs =
                    try {
                        withContext(Dispatchers.Default) {
                            if (type == WidgetPlaylistTargetType.ONLINE && BuiltinPlaylist.fromId(id) == null) {
                                GlobalYouTubeRepository.instance.run {
                                    completePlaylistPage(getPlaylistPlaybackPage(id), applyContentFilters = false).songs.fromPlaylist(id)
                                }
                            } else {
                                database.widgetTargetSongs(type, id) { database.cachedSongs() }
                            }
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        Logger.w(LOG_TAG, "Widget playlist could not be loaded", error)
                        PlaybackSnackbarEvents.emit(Res.string.error_unknown)
                        return@launch
                    }
                val playable = BlockedContent.filterPlayableSongs(songs)
                if (playable.isEmpty()) {
                    PlaybackSnackbarEvents.emit(Res.string.playlist_unavailable)
                } else {
                    controller.playQueueAtGeneration(generation, playable, startIndex = 0, queueTitle = title)
                }
            }
    }

    @OptIn(FlowPreview::class)
    internal fun bind(
        controller: IosPlaybackController,
        database: MusicDatabase,
        scope: CoroutineScope,
    ) {
        unbind()
        this.controller = controller
        this.database = database
        this.scope = scope
        job =
            scope.launch {
                combine(
                    database
                        .widgetQuickPickSource(flowOf(WIDGET_QUICK_PICK_LIMIT)) { precedingPicks, capacity -> precedingPicks < capacity }
                        .debounce(500L.milliseconds),
                    snapshotFlow { Settings.shared.appLanguage },
                ) { source, _ -> source }
                    .collectLatest { write(it) }
            }
    }

    internal fun unbind() {
        job?.cancel()
        job = null
        playJob?.cancel()
        playJob = null
        controller = null
        database = null
        scope = null
    }

    private suspend fun write(source: WidgetQuickPickSource) {
        val environment = iosAppResourceEnvironment()
        val titles =
            WidgetQuickPickTitles(
                liked = getString(environment, Res.string.liked_songs),
                downloaded = getString(environment, Res.string.downloaded_songs),
                top = getString(environment, Res.string.my_top),
            )
        val quickPicks = source.quickPicks(titles)
        val picks =
            quickPicks.map { pick ->
                WidgetPlaylistPick(
                    key = pick.key,
                    type = pick.targetType,
                    id = pick.targetId,
                    title = pick.title,
                    playLabel = getString(environment, Res.string.widget_play_item, pick.title),
                    artwork = pick.artworkName()?.let(IosWidgets::storedImage),
                    openUrl = pick.openUrl(),
                    isLiked = pick.targetType == WidgetPlaylistTargetType.LIKED,
                )
            }
        // Picks show at once with the artwork already stored; the rest follows as it loads.
        IosWidgets.write(PLAYLISTS_KEY, Json.encodeToString(WidgetPlaylistsSnapshot(picks)))
        val loaded =
            picks.zip(quickPicks) { pick, quickPick ->
                val url = quickPick.thumbnailUrl
                val name = quickPick.artworkName()
                if (pick.artwork != null || url == null || name == null) {
                    pick
                } else {
                    pick.copy(artwork = IosWidgets.storeImage(name) { widgetImageBytes(url, PICK_ARTWORK_SIZE) })
                }
            }
        if (loaded != picks) IosWidgets.write(PLAYLISTS_KEY, Json.encodeToString(WidgetPlaylistsSnapshot(loaded)))
        IosWidgets.pruneImages(PICK_PREFIX, loaded.mapNotNullTo(mutableSetOf()) { it.artwork })
    }
}

private fun WidgetQuickPick.artworkName(): String? = thumbnailUrl?.let { widgetImageName(PICK_PREFIX, it, PICK_ARTWORK_SIZE) }

// Resolved by resolveMobileDeepLink in shared/src/commonMain/kotlin/com/music/ortol/shared/ui/mobile/MobileRoutes.kt.
private fun WidgetQuickPick.openUrl(): String {
    val builtin = widgetBuiltinPlaylist(targetType, targetId)
    return when {
        builtin == BuiltinPlaylist.HISTORY -> "ortol://history"
        builtin?.collectionType != null -> "ortol://auto-playlist/${builtin.collectionType}"
        targetType == WidgetPlaylistTargetType.LOCAL || builtin != null -> "ortol://local-playlist/$targetId"
        else -> "ortol://playlist/${targetId.removePrefix("VL")}"
    }
}

private suspend fun MusicDatabase.cachedSongs(): List<SongItem> {
    val entries = dao().cachedAudioByKind(KIND_CACHE).first()
    val stored = dao().getSongsByIds(entries.map { it.songId }).associateBy { it.id }
    return entries.map { it.toSongItem(stored[it.songId]) }
}
