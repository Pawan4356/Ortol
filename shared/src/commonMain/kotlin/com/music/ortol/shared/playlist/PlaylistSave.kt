package com.music.ortol.shared.playlist

import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.utils.redactDiagnosticText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

data class PlaylistDestination(
    val id: String,
    val name: String,
    val local: Boolean,
)

enum class DuplicateChoice { Add, Skip, SkipAll }

private class Addition(
    val song: SongItem,
    val duplicate: Boolean,
)

private class DestinationSave(
    val destination: PlaylistDestination,
    val additions: List<Addition>,
) {
    var next = 0
    var added = 0
}

internal class PlaylistSaveNotice(
    val name: String,
    val added: Int = 0,
    val error: String? = null,
    val stopped: Boolean = false,
    val progress: PlaylistSaveProgress? = null,
    val retry: ((PlaylistSaveNotice) -> Unit)? = null,
)

internal class PlaylistSaveProgress(
    val total: Int,
) {
    val completed = MutableStateFlow(0)
    val cancelled = MutableStateFlow(false)

    fun checkCancelled() {
        if (cancelled.value) throw CancellationException("Playlist save stopped")
    }
}

internal object PlaylistSaves {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val notices = MutableStateFlow<List<PlaylistSaveNotice>>(emptyList())
}

/** Adds songs to local playlists. Playlists that live on YouTube are read-only without an account. */
class PlaylistSave(
    private val database: MusicDatabase,
) {
    suspend fun prepare(
        destinations: List<PlaylistDestination>,
        songs: List<SongItem>,
        choose: suspend (SongItem, String) -> DuplicateChoice,
    ): () -> Unit {
        val jobs = mutableListOf<DestinationSave>()
        var skipAll = false
        val ids = songs.map { it.id }.distinct()
        for (destination in destinations.distinctBy { it.id }) {
            val entity = database.dao().findPlaylistEntity(destination.id)
            val known = mutableSetOf<String>()
            if (entity != null) database.dao().playlistSongMembership(listOf(entity.id), ids).mapTo(known) { it.songId }
            val additions = mutableListOf<Addition>()
            for (song in songs) {
                val duplicate = !known.add(song.id)
                if (duplicate) {
                    if (skipAll) continue
                    when (choose(song, destination.name)) {
                        DuplicateChoice.SkipAll -> {
                            skipAll = true
                            continue
                        }

                        DuplicateChoice.Skip -> {
                            continue
                        }

                        DuplicateChoice.Add -> {
                            Unit
                        }
                    }
                }
                additions += Addition(song, duplicate)
            }
            jobs += DestinationSave(destination, additions)
        }
        return { submit(jobs) }
    }

    private fun submit(
        jobs: List<DestinationSave>,
        retry: PlaylistSaveNotice? = null,
    ) {
        PlaylistSaves.scope.launch {
            val progress = PlaylistSaveProgress(jobs.sumOf { it.additions.size - it.next })
            val failed = mutableListOf<DestinationSave>()
            val running = PlaylistSaveNotice(jobs.joinToString { it.destination.name }, progress = progress)
            if (retry == null) {
                PlaylistSaves.notices.update { it + running }
            } else {
                val previous = PlaylistSaves.notices.getAndUpdate { if (retry in it) it - retry + running else it }
                if (retry !in previous) return@launch
            }
            val errors = mutableListOf<String>()
            val notices = mutableListOf<PlaylistSaveNotice>()
            for (job in jobs) {
                try {
                    progress.checkCancelled()
                    while (job.next < job.additions.size) {
                        val start = job.next
                        playlistAddMutex.withLock {
                            progress.checkCancelled()
                            saveChunk(job)
                        }
                        progress.completed.value += job.next - start
                    }
                    notices += PlaylistSaveNotice(job.destination.name, job.added)
                } catch (error: Exception) {
                    currentCoroutineContext().ensureActive()
                    failed += job
                    errors += redactDiagnosticText("${job.destination.name}: $error")
                }
            }
            if (failed.isNotEmpty()) {
                notices.add(
                    0,
                    PlaylistSaveNotice(
                        name = failed.joinToString { it.destination.name },
                        error = errors.joinToString("\n"),
                        stopped = progress.cancelled.value,
                        retry = { submit(failed, it) },
                    ),
                )
            }
            PlaylistSaves.notices.update { it - running + notices }
        }
    }

    private suspend fun saveChunk(job: DestinationSave) {
        val target = job.destination
        val dao = database.dao()
        val entity = checkNotNull(dao.findPlaylistEntity(target.id))
        check(entity.isEditable)
        if (remotePlaylistId(entity, target.id) != null) throw ReadOnlyYouTubePlaylistException()
        val end = minOf(job.next + 100, job.additions.size)
        val chunk = job.additions.subList(job.next, end)
        val stored = dao.playlistSongMembership(listOf(entity.id), chunk.map { it.song.id }).mapTo(mutableSetOf()) { it.songId }
        val songs = chunk.filter { it.duplicate || it.song.id !in stored }.map { it.song }
        try {
            if (songs.isNotEmpty()) appendPlaylistSongs(database, entity.id, songs, pendingAccountKey = null)
            job.next = end
            job.added += songs.size
        } finally {
            PlaylistChanges.notifyChanged(target.id)
        }
    }
}
