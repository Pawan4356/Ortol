package com.music.ortol.shared.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.magic_shuffle
import com.music.ortol.shared.generated.resources.shuffle
import com.music.ortol.shared.playback.MagicShuffle
import com.music.ortol.shared.ui.icons.OrtolIcons
import org.jetbrains.compose.resources.stringResource

/** The shuffle button's icon: sparkles while magic shuffle is mixing in recommendations. */
@Composable
fun shuffleIcon(isShuffled: Boolean): ImageVector {
    val magic by MagicShuffle.active.collectAsState()
    return if (isShuffled && magic) OrtolIcons.Outlined.AutoAwesome else OrtolIcons.Rounded.Shuffle
}

@Composable
fun shuffleContentDescription(isShuffled: Boolean): String {
    val magic by MagicShuffle.active.collectAsState()
    return stringResource(if (isShuffled && magic) Res.string.magic_shuffle else Res.string.shuffle)
}
