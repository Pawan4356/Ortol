package com.music.ortol.shared.playback

import coil3.BitmapImage
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.metrolist.innertubex.extraction.ContentHints
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.ui.components.clearLiquidBackgroundArtCache
import com.music.ortol.shared.ui.player.clearFullscreenArtworkBleedCache
import com.music.ortol.shared.ui.settings.IosNativeFiles
import com.music.ortol.shared.ui.theme.ThemeColorExtractor
import com.music.ortol.shared.ui.theme.getGradientColors
import com.music.ortol.shared.utils.artworkColors
import com.music.ortol.shared.viewmodels.PlayerArtworkColors
import com.music.ortol.shared.viewmodels.PlayerPlatformServices
import com.music.ortol.shared.youtube.extraction.models.toContentHints
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.Foundation.NSURLCache
import platform.UIKit.UIPasteboard
import platform.UIKit.UIViewController
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi

internal object IosMemoryPressure {
    private var playerTrim: (() -> Unit)? = null

    fun registerPlayerTrim(trim: () -> Unit): () -> Unit {
        playerTrim = trim
        return {
            if (playerTrim === trim) playerTrim = null
        }
    }

    @OptIn(NativeRuntimeApi::class)
    fun onMemoryWarning() {
        SingletonImageLoader.get(PlatformContext.INSTANCE).memoryCache?.clear()
        clearFullscreenArtworkBleedCache()
        clearLiquidBackgroundArtCache()
        playerTrim?.invoke()
        NSURLCache.sharedURLCache.removeAllCachedResponses()
        GC.collect()
    }
}

internal class IosPlayerPlatformServices(
    private val presenter: UIViewController,
) : PlayerPlatformServices {
    private var unregisterMemoryPressure: (() -> Unit)? = null

    override fun onMemoryPressure(trim: () -> Unit) {
        unregisterMemoryPressure?.invoke()
        unregisterMemoryPressure = IosMemoryPressure.registerPlayerTrim(trim)
    }

    fun release() {
        unregisterMemoryPressure?.invoke()
        unregisterMemoryPressure = null
    }

    override suspend fun extractArtworkColors(
        songId: String,
        thumbnailUrl: String,
    ): PlayerArtworkColors? {
        val context = PlatformContext.INSTANCE
        val request =
            ImageRequest
                .Builder(context)
                .artworkColors(thumbnailUrl)
                .build()
        val bitmap = ((SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image as? BitmapImage)?.bitmap ?: return null
        val seed = withContext(Dispatchers.Default) { ThemeColorExtractor().extractSeedColor(bitmap) }
        return PlayerArtworkColors(dominant = seed, gradient = getGradientColors(seed))
    }

    override fun shareText(text: String) {
        IosNativeFiles.shareText(presenter, text)
    }

    override fun copyText(text: String): Boolean {
        UIPasteboard.generalPasteboard.string = text
        return true
    }

    override suspend fun spotifyCanvas(
        title: String,
        artist: String,
        album: String?,
        durationMs: Long?,
        primaryArtist: String?,
    ): String? = null

    override fun musicVideoCanvasHints(song: SongItem): ContentHints = song.toContentHints()
}
