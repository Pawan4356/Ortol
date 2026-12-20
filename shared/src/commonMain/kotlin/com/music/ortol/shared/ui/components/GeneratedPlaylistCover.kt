package com.music.ortol.shared.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.luminance
import com.music.ortol.shared.settings.Settings
import com.music.ortol.shared.ui.theme.ThemeSeedPresets
import com.music.ortol.shared.ui.theme.themeColorScheme
import com.music.ortol.shared.ui.utils.toPolygonShape

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val coverPolygons =
    listOf(
        MaterialShapes.Cookie9Sided,
        MaterialShapes.Cookie12Sided,
        MaterialShapes.Cookie7Sided,
        MaterialShapes.Clover8Leaf,
        MaterialShapes.Sunny,
        MaterialShapes.Puffy,
    )

private val coverCorners = listOf(Alignment.BottomEnd, Alignment.TopEnd, Alignment.BottomStart, Alignment.TopStart)

/**
 * Cover for a user playlist without its own image: a two-tone gradient from one of the theme presets with one
 * large expressive shape partly past an edge. Color, shape, rotation and corner all follow [seed], so a playlist
 * keeps its cover across launches and devices.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GeneratedPlaylistCover(
    seed: String,
    modifier: Modifier = Modifier,
) {
    val hash = seed.hashCode() and Int.MAX_VALUE
    val seedColor = ThemeSeedPresets[hash % ThemeSeedPresets.size].first
    val variant = hash / ThemeSeedPresets.size
    val polygon = coverPolygons[variant % coverPolygons.size]
    val rotation = (variant / coverPolygons.size) % 8 * 45
    val corner = coverCorners[(variant / (coverPolygons.size * 8)) % coverCorners.size]
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val paletteStyle = Settings.shared.themePaletteStyle
    val scheme = remember(seedColor, isDark, paletteStyle) { themeColorScheme(seedColor, isDark, paletteStyle) }
    val shape = polygon.toPolygonShape(rotation)
    BoxWithConstraints(
        modifier =
            modifier
                .clipToBounds()
                .background(Brush.linearGradient(listOf(scheme.primaryContainer, scheme.tertiaryContainer))),
    ) {
        val shapeSize = minOf(maxWidth, maxHeight) * 0.9f
        // Push the shape about a third of its size past the chosen corner.
        val shift = shapeSize * 0.32f
        val dx = if (corner == Alignment.BottomEnd || corner == Alignment.TopEnd) shift else -shift
        val dy = if (corner == Alignment.BottomEnd || corner == Alignment.BottomStart) shift else -shift
        Box(
            Modifier
                .align(corner)
                .offset(dx, dy)
                .size(shapeSize)
                .background(scheme.primary.copy(alpha = 0.9f), shape),
        )
    }
}
