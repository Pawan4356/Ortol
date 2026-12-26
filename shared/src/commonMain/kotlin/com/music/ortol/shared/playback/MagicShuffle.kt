package com.music.ortol.shared.playback

import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.settings.Settings
import com.music.ortol.shared.state.GlobalYouTubeRepository
import com.music.ortol.shared.youtube.logging.YtLogger
import com.music.ortol.shared.youtube.playback.PlaybackNetworkStateStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The three states the shuffle button cycles through. */
enum class ShuffleMode {
    OFF,

    /** Shuffles the songs already in the queue. */
    SHUFFLE,

    /** Shuffles the queue and mixes in online recommendations based on it. */
    MAGIC,
}

/** What magic shuffle needs from a platform player. */
interface MagicShuffleHost {
    val isShuffleOn: Boolean

    /** Turns plain queue shuffle on or off. */
    fun setShuffleOn(enabled: Boolean)

    fun queueState(): MusicQueueState

    fun addSongs(
        songs: List<SongItem>,
        playNext: Boolean,
    )

    /** Removes the upcoming queue entries at these indices of [queueState]. */
    fun removeUpcoming(indices: Set<Int>)

    /** Puts the whole queue in this order of entry keys; returns false when the queue cannot be reordered. */
    fun reorderQueue(entryKeys: List<Long>): Boolean
}

/**
 * Magic shuffle: plain shuffle plus online recommendations seeded from the queue,
 * mixed in at random. It needs the network, so it is skipped in offline mode.
 */
object MagicShuffle {
    private const val TAG = "MagicShuffle"
    private const val SEED_COUNT = 3
    private const val RECOMMENDATION_COUNT = 12

    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active.asStateFlow()

    private val addedSongIds = mutableSetOf<String>()
    private var loadJob: Job? = null

    fun isAvailable(): Boolean = !Settings.shared.offlineMode && PlaybackNetworkStateStore.current.connected

    fun mode(isShuffleOn: Boolean): ShuffleMode =
        when {
            !isShuffleOn -> ShuffleMode.OFF
            _active.value -> ShuffleMode.MAGIC
            else -> ShuffleMode.SHUFFLE
        }

    /** Moves to the next mode: off, shuffle, magic (online only), then off again. */
    fun cycle(
        host: MagicShuffleHost,
        scope: CoroutineScope,
    ) {
        when (mode(host.isShuffleOn)) {
            ShuffleMode.OFF -> {
                _active.value = false
                host.setShuffleOn(true)
            }

            ShuffleMode.SHUFFLE -> {
                if (isAvailable()) start(host, scope) else host.setShuffleOn(false)
            }

            ShuffleMode.MAGIC -> {
                stop(host)
                host.setShuffleOn(false)
            }
        }
    }

    /** Sets plain shuffle directly, leaving magic shuffle and taking its songs back out. */
    fun setShuffle(
        host: MagicShuffleHost,
        enabled: Boolean,
    ) {
        if (_active.value) stop(host)
        if (host.isShuffleOn != enabled) host.setShuffleOn(enabled)
    }

    private fun start(
        host: MagicShuffleHost,
        scope: CoroutineScope,
    ) {
        _active.value = true
        loadJob?.cancel()
        loadJob =
            scope.launch {
                try {
                    val songs = recommendations(host.queueState())
                    if (!_active.value || songs.isEmpty()) return@launch
                    addedSongIds += songs.map { it.id }
                    val existingKeys = host.queueState().entries.mapTo(mutableSetOf()) { it.key }
                    host.addSongs(songs, playNext = false)
                    // Spread them between the queued songs instead of leaving them in one block.
                    val state = host.queueState()
                    val addedKeys = state.entries.mapNotNullTo(mutableSetOf()) { it.key.takeIf { key -> key !in existingKeys } }
                    interleavedOrder(state, addedKeys)?.let(host::reorderQueue)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    YtLogger.e(TAG, "Could not load recommendations type=${e::class.simpleName}")
                }
            }
    }

    private fun stop(host: MagicShuffleHost) {
        _active.value = false
        loadJob?.cancel()
        loadJob = null
        if (addedSongIds.isEmpty()) return
        val state = host.queueState()
        val indices =
            state.entries.indices
                .filter { it > state.currentIndex && state.entries[it].song.id in addedSongIds }
                .toSet()
        addedSongIds.clear()
        if (indices.isNotEmpty()) host.removeUpcoming(indices)
    }

    /**
     * The queue's entry keys with the [addedKeys] entries spread evenly between the other upcoming entries,
     * never directly after the current song; null when there is nothing to spread.
     */
    internal fun interleavedOrder(
        state: MusicQueueState,
        addedKeys: Set<Long>,
    ): List<Long>? {
        if (addedKeys.isEmpty()) return null
        val splitAt = (state.currentIndex + 1).coerceIn(0, state.entries.size)
        val played = state.entries.subList(0, splitAt).map { it.key }
        val (added, queued) = state.entries.subList(splitAt, state.entries.size).map { it.key }.partition { it in addedKeys }
        if (added.isEmpty() || queued.isEmpty()) return null
        val result = ArrayList<Long>(state.entries.size)
        result += played
        var next = 0
        queued.forEachIndexed { index, key ->
            result += key
            // Recommendation i follows the first max(1, (i + 1) * n / m) queued songs, so the gaps stay even.
            while (next < added.size && maxOf(1, (next + 1) * queued.size / added.size) <= index + 1) result += added[next++]
        }
        while (next < added.size) result += added[next++]
        return result
    }

    private suspend fun recommendations(state: MusicQueueState): List<SongItem> {
        val queued = state.entries.map { it.song }
        val queuedIds = queued.mapTo(mutableSetOf()) { it.id }
        val seeds =
            queued
                .filter { !it.isLocal && !it.isUploaded && it.podcastId == null && !it.isUnavailable }
                .shuffled()
                .take(SEED_COUNT)
        if (seeds.isEmpty()) return emptyList()
        val repository = GlobalYouTubeRepository.instance
        val found = LinkedHashMap<String, SongItem>()
        for (seed in seeds) {
            val radio =
                try {
                    repository.startRadio(seed.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    YtLogger.w(TAG, "Radio for a seed failed type=${e::class.simpleName}")
                    continue
                }
            radio
                .filter { it.id !in queuedIds && !it.isUnavailable }
                .forEach { found.putIfAbsent(it.id, it) }
        }
        return found.values.shuffled().take(RECOMMENDATION_COUNT)
    }
}

/** Magic shuffle on top of any [PlayerSession]. */
class PlayerSessionMagicShuffleHost(
    private val session: PlayerSession,
) : MagicShuffleHost {
    override val isShuffleOn: Boolean get() = session.shuffleModeEnabled.value

    override fun setShuffleOn(enabled: Boolean) {
        if (session.shuffleModeEnabled.value != enabled) session.toggleShuffle()
    }

    override fun queueState(): MusicQueueState = session.queueState.value

    override fun addSongs(
        songs: List<SongItem>,
        playNext: Boolean,
    ) {
        // Playing next inserts each song in front of the last, so go in reverse to keep their order.
        (if (playNext) songs.asReversed() else songs).forEach { session.addToQueue(it, playNext) }
    }

    override fun removeUpcoming(indices: Set<Int>) {
        val entries = session.queueState.value.entries
        val keys = indices.mapNotNullTo(mutableSetOf()) { entries.getOrNull(it)?.key }
        if (keys.isEmpty()) return
        session.removeQueueEntries(keys)?.let { session.discardQueueUndo(listOf(it)) }
    }

    override fun reorderQueue(entryKeys: List<Long>): Boolean = session.reorderQueueEntries(entryKeys)
}
