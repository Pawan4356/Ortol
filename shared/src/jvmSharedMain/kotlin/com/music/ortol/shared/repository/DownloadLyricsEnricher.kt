package com.music.ortol.shared.repository

import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.utils.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

/**
 * Saves lyrics for downloaded songs so they show offline. A song whose lookup could not finish, for example
 * because the device was offline, is retried with backoff while it stays downloaded.
 */
class DownloadLyricsEnricher(
    private val scope: CoroutineScope,
    private val cachedIds: suspend (List<String>) -> Set<String>,
    private val fetch: suspend (SongItem) -> Unit,
    private val isDownloaded: suspend (String) -> Boolean,
    /** Songs whose lyrics are saved, found now or already there at [restore]. */
    private val onSaved: (List<String>) -> Unit = {},
) {
    private val jobs = ConcurrentHashMap<String, Job>()

    private val semaphore = Semaphore(1)

    suspend fun restore(songs: List<SongItem>) {
        songs.chunked(500).forEach { batch ->
            val completed = cachedIds(batch.map { it.id })
            batch.filter { it.id !in completed }.forEach(::enqueue)
            onSaved(batch.map { it.id }.filter { it in completed })
        }
    }

    fun enqueue(song: SongItem) {
        val job =
            scope.launch(start = CoroutineStart.LAZY) {
                var retryDelay = 60_000L
                try {
                    while (isDownloaded(song.id)) {
                        val completed =
                            try {
                                semaphore.withPermit {
                                    if (song.id in cachedIds(listOf(song.id))) {
                                        true
                                    } else {
                                        fetch(song)
                                        song.id in cachedIds(listOf(song.id))
                                    }
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Logger.e(TAG, "Lyrics remain pending for ${song.id}", e)
                                false
                            }
                        if (completed) {
                            onSaved(listOf(song.id))
                            break
                        }
                        delay(retryDelay)
                        retryDelay = (retryDelay * 2).coerceAtMost(3_600_000L)
                    }
                } finally {
                    jobs.remove(song.id, coroutineContext[Job])
                }
            }
        if (jobs.putIfAbsent(song.id, job) == null) job.start() else job.cancel()
    }

    fun cancel(ids: Set<String>) {
        ids.forEach { jobs.remove(it)?.cancel() }
    }

    private companion object {
        const val TAG = "DownloadLyrics"
    }
}
