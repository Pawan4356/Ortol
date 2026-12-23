package com.music.ortol.shared.state

import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.db.syncRemoteLibraryItems
import com.music.ortol.shared.db.withDatabaseTransaction
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.playlist.LibraryBookmarkMutations
import com.music.ortol.shared.youtube.logging.YtLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.koin.mp.KoinPlatform
import kotlin.time.Clock

object SongLibraryState {
    private const val TAG = "SongLibraryState"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val inFlight = MutableStateFlow<Set<String>>(emptySet())

    fun canToggle(song: SongItem): Boolean = !song.isLocal && !song.isUploaded && song.podcastId == null

    fun isInLibrary(song: SongItem): Boolean = LibraryBookmarkMutations.choice("song:${song.id}") ?: SongMetadataState.isInLibrary(song)

    fun toggle(song: SongItem) {
        setInLibrary(song, !isInLibrary(song))
    }

    private fun setInLibrary(
        song: SongItem,
        saved: Boolean,
    ) {
        while (true) {
            val current = inFlight.value
            if (song.id in current) return
            if (inFlight.compareAndSet(current, current + song.id)) break
        }
        scope.launch {
            try {
                LibraryBookmarkMutations.withLock {
                    val database = KoinPlatform.getKoin().get<MusicDatabase>()
                    database.withDatabaseTransaction {
                        database.setSongInLibrary(song, saved, Clock.System.now().toLocalDateTime(TimeZone.UTC))
                    }
                    LibraryBookmarkMutations.record("song:${song.id}", saved)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                YtLogger.e(TAG, "Could not update the library", e)
            } finally {
                inFlight.update { it - song.id }
            }
        }
    }
}

internal suspend fun MusicDatabase.setSongInLibrary(
    song: SongItem,
    saved: Boolean,
    now: LocalDateTime,
) {
    if (saved) syncRemoteLibraryItems(listOf(song), now) else dao().inLibrary(song.id, null)
}
