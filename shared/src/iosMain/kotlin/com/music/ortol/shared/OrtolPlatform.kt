package com.music.ortol.shared

import com.music.ortol.shared.api.artwork.AnimatedArtworkService
import com.music.ortol.shared.api.lastfm.LastFM
import com.music.ortol.shared.auth.AuthManager
import com.music.ortol.shared.backup.IosBackupRestoreManager
import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.db.daos.DatabaseDao
import com.music.ortol.shared.db.getDatabaseBuilder
import com.music.ortol.shared.discord.DiscordRpcManager
import com.music.ortol.shared.playback.MusicPlayer
import com.music.ortol.shared.repository.LyricsRepository
import com.music.ortol.shared.scrobble.ScrobbleSessions
import com.music.ortol.shared.settings.BlockedContent
import com.music.ortol.shared.settings.Settings
import com.music.ortol.shared.state.GlobalYouTube
import com.music.ortol.shared.state.SongLikeState
import com.music.ortol.shared.state.coreModule
import com.music.ortol.shared.youtube.di.sharedModule
import com.music.ortol.shared.youtube.playback.StreamResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.core.context.startKoin
import org.koin.dsl.module
import org.koin.mp.KoinPlatform

object OrtolPlatform {
    private var isInitialized = false

    fun initialize() {
        if (isInitialized) return
        IosBackupRestoreManager().recoverInterruptedRestore()
        isInitialized = true
        startKoin {
            modules(
                coreModule,
                sharedModule,
                module {
                    single<MusicDatabase> { getDatabaseBuilder(null).build() }
                    single<DatabaseDao> { get<MusicDatabase>().dao() }
                    single { AnimatedArtworkService(GlobalYouTube.client) }
                    single { MusicPlayer(animatedArtworkService = get()) }
                },
            )
        }

        LastFM.initialize(
            apiKey = BuildConfig.LASTFM_API_KEY,
            secret = BuildConfig.LASTFM_SECRET,
        )
        LastFM.sessionKey = Settings.shared.lastFmSession.ifBlank { null }
        ScrobbleSessions.restorePersistedAccounts()

        AuthManager().restorePersistedSession()

        val startupScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        startupScope.launch {
            BlockedContent.refreshAiSlopBlocklist()
        }
        startupScope.launch {
            val _ =
                runCatching {
                    KoinPlatform.getKoin().get<StreamResolver>().prewarm()
                }
        }
    }

    suspend fun reopenDatabaseAfterRestore(): MusicDatabase {
        val koin = KoinPlatform.getKoin()
        val database = getDatabaseBuilder(null).build()
        koin.declare(database)
        koin.declare(database.dao())
        koin.declare(MusicPlayer(animatedArtworkService = koin.get()))
        koin.declare(
            LyricsRepository(
                lyricsClient = koin.get(),
                lyricsTranslationClient = koin.get(),
                databaseDao = database.dao(),
                youtubeLyricsApi = koin.get(),
                aiModelCatalog = koin.get(),
            ),
        )
        refreshRestoredSettings()
        return database
    }

    suspend fun refreshRestoredSettings() {
        DiscordRpcManager.reloadAfterRestore(GlobalYouTube.client)
        AuthManager().restorePersistedSession()
        ScrobbleSessions.restorePersistedAccounts()
        SongLikeState.refreshFromSettings()
    }
}
