package com.music.ortol.shared.playlist

import com.music.ortol.shared.model.YTItem
import com.music.ortol.shared.model.librarySearchKey
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class LibraryBookmarkSnapshot(
    val revision: Long,
)

/** Library save and remove choices made since a library read, so a slower read cannot undo them. */
internal object LibraryBookmarkMutations {
    private data class Choice(
        val revision: Long,
        val bookmarked: Boolean,
    )

    private val lock = SynchronizedObject()
    private val mutationMutex = Mutex()
    private var revision = 0L
    private val choices = mutableMapOf<String, Choice>()

    fun capture(): LibraryBookmarkSnapshot = synchronized(lock) { LibraryBookmarkSnapshot(revision) }

    fun choice(key: String): Boolean? = synchronized(lock) { choices[key]?.bookmarked }

    fun record(
        key: String,
        bookmarked: Boolean,
    ) = synchronized(lock) {
        choices[key] = Choice(++revision, bookmarked)
    }

    fun newerChoices(snapshot: LibraryBookmarkSnapshot): Map<String, Boolean> =
        synchronized(lock) {
            choices.filterValues { it.revision > snapshot.revision }.mapValues { it.value.bookmarked }
        }

    fun filterRemoved(
        items: List<YTItem>,
        snapshot: LibraryBookmarkSnapshot,
    ): List<YTItem> {
        val newer = newerChoices(snapshot)
        return items.filterNot { newer[it.librarySearchKey()] == false }
    }

    suspend fun <T> withLock(block: suspend () -> T): T = mutationMutex.withLock { block() }
}
