package com.music.ortol.shared.ui.theme

import androidx.compose.ui.graphics.Color
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.theme_color_gold
import com.music.ortol.shared.generated.resources.theme_color_green
import com.music.ortol.shared.generated.resources.theme_color_purple
import com.music.ortol.shared.generated.resources.theme_color_red
import com.music.ortol.shared.generated.resources.theme_color_rose
import com.music.ortol.shared.generated.resources.theme_color_teal
import org.jetbrains.compose.resources.StringResource

/** The theme color presets offered in Appearance settings; generated playlist covers draw from the same set. */
val ThemeSeedPresets: List<Pair<Color, StringResource>> =
    listOf(
        Color(0xFF6750A4) to Res.string.theme_color_purple,
        Color(0xFF006A6A) to Res.string.theme_color_teal,
        Color(0xFF386A20) to Res.string.theme_color_green,
        Color(0xFF8C4A60) to Res.string.theme_color_rose,
        Color(0xFF9C4146) to Res.string.theme_color_red,
        Color(0xFF765A00) to Res.string.theme_color_gold,
    )
