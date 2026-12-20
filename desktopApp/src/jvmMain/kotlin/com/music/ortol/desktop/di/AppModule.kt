/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.desktop.di

import com.music.ortol.desktop.state.playback.PlayerState
import com.music.ortol.desktop.storage.DownloadManager
import com.music.ortol.desktop.storage.SongCacheManager
import com.music.ortol.desktop.storage.desktopSongOfflineAvailability
import com.music.ortol.desktop.utils.ComposeTrayManager
import com.music.ortol.desktop.youtube.DesktopPageBoundTokenRuntime
import com.metrolist.innertubex.extraction.TokenProvider
import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.db.OfflineSongAvailability
import com.music.ortol.shared.db.daos.DatabaseDao
import com.music.ortol.shared.db.getDatabaseBuilder
import com.music.ortol.shared.utils.OsUtil
import com.music.ortol.shared.youtube.playback.DesktopTokenProvider
import com.music.ortol.shared.youtube.playback.LocalAudioSource
import org.koin.dsl.module

val composeStateModule =
    module {
        single<MusicDatabase> { getDatabaseBuilder().build() }
        single<LocalAudioSource> {
            LocalAudioSource { id, song ->
                DownloadManager.getLocalPlaybackResource(id, song) ?: SongCacheManager.getCachedPlaybackResource(id, song)
            }
        }
        single<DatabaseDao> { get<MusicDatabase>().dao() }
        single<OfflineSongAvailability> { desktopSongOfflineAvailability(get()) }
        single {
            // Outside Windows the token WebView lives in the main window, which composes nothing while a --minimized
            // launch keeps it hidden, so token requests use the sidecar until the window is first shown.
            DesktopPageBoundTokenRuntime(isHostAvailable = { OsUtil.isWindows || !ComposeTrayManager.isHiddenAtStart })
        }
        single<TokenProvider> {
            DesktopTokenProvider(get<DesktopPageBoundTokenRuntime>()) {
                val queue = PlayerState.queue.snapshots.value
                queue.displayedItems
                    .asSequence()
                    .drop(queue.currentIndex + 1)
                    .take(2)
                    .map { it.id }
                    .toList()
            }
        }
    }
