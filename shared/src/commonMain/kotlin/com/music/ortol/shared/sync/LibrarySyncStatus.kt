/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.sync

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What library sync is doing, for the settings page. */
sealed interface LibrarySyncStatus {
    data object Idle : LibrarySyncStatus

    data class Running(
        val peerName: String,
        val songsDone: Int = 0,
        val songsTotal: Int = 0,
        val bytesDone: Long = 0L,
        val bytesTotal: Long = 0L,
    ) : LibrarySyncStatus

    data class Finished(
        val peerName: String,
        val songsReceived: Int,
        val playlistsChanged: Int,
        val songsFailed: Int,
    ) : LibrarySyncStatus

    data class Failed(
        val peerName: String,
        val message: String,
    ) : LibrarySyncStatus
}

object LibrarySyncStatusStore {
    internal val mutable = MutableStateFlow<LibrarySyncStatus>(LibrarySyncStatus.Idle)
    val state: StateFlow<LibrarySyncStatus> = mutable.asStateFlow()
}
