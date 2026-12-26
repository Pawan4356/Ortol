/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.ui.menu

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.db.entities.toSongItem
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.library_sync_like_all
import com.music.ortol.shared.generated.resources.library_sync_playlist_exclude
import com.music.ortol.shared.generated.resources.library_sync_playlist_include
import com.music.ortol.shared.model.PlaylistItem
import com.music.ortol.shared.state.SongLikeState
import com.music.ortol.shared.sync.SyncPlaylistChoice
import com.music.ortol.shared.sync.isSyncedLikesPlaylist
import com.music.ortol.shared.ui.components.PlayerMenuAction
import com.music.ortol.shared.ui.icons.OrtolIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** A playlist made on this device that library sync can send (mirrors PlaylistEntity.isSyncable). */
fun PlaylistItem.isLibrarySyncable(): Boolean = isLocal && id.startsWith("LP") && '_' !in id

/**
 * Library sync actions for a playlist's menu: switch a playlist you made in or out of sync, or like every
 * song of a "Liked on …" playlist that another device sent.
 */
@Composable
internal fun rememberLibrarySyncPlaylistActions(
    playlist: PlaylistItem,
    onDismiss: () -> Unit,
): List<PlayerMenuAction> {
    val scope = rememberCoroutineScope()
    if (isSyncedLikesPlaylist(playlist.id)) {
        return listOf(
            action(OrtolIcons.Filled.Favorite, stringResource(Res.string.library_sync_like_all), onDismiss, {
                scope.launch {
                    val database = KoinPlatform.getKoinOrNull()?.getOrNull<MusicDatabase>() ?: return@launch
                    val songs = withContext(Dispatchers.Default) { database.dao().playlistSongs(playlist.id).first().map { it.toSongItem() } }
                    SongLikeState.addLikes(songs)
                }
            }),
        )
    }
    if (!playlist.isLibrarySyncable()) return emptyList()
    val excluded by SyncPlaylistChoice.excluded.collectAsState()
    val included = playlist.id !in excluded
    return listOf(
        action(
            OrtolIcons.Outlined.Sync,
            stringResource(if (included) Res.string.library_sync_playlist_exclude else Res.string.library_sync_playlist_include),
            onDismiss,
            { SyncPlaylistChoice.setIncluded(playlist.id, !included) },
        ),
    )
}
