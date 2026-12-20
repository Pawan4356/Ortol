package com.music.ortol.shared.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.playlist.LibraryBookmarkMutations
import com.music.ortol.shared.state.SongLibraryState
import com.music.ortol.shared.state.SongLikeState
import com.music.ortol.shared.state.SongMetadataState

@Composable
fun SongLikeState.isLikedAsState(songId: String): Boolean {
    if (songId.isBlank()) return false
    return remember(songId) {
        derivedStateOf { songId in likedSongIdsState || remotePreviewState?.containsKey(songId) == true }
    }.value
}

@Composable
fun SongLikeState.isDislikedAsState(songId: String): Boolean {
    if (songId.isBlank()) return false
    return remember(songId) {
        derivedStateOf { songId in dislikedSongIdsState }
    }.value
}

@Composable
fun SongLibraryState.isInLibraryAsState(song: SongItem): Boolean {
    val storedInLibrary = SongMetadataState.isInLibraryAsState(song)
    return LibraryBookmarkMutations.choice("song:${song.id}") ?: storedInLibrary
}
