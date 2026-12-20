package com.music.ortol.shared.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.empty_state_cat
import com.music.ortol.shared.ui.theme.rememberReducedMotion
import org.jetbrains.compose.resources.imageResource
import kotlin.math.roundToInt

// empty_state_cat.webp is assets/animations/empty.gif cut into a horizontal strip of equal frames.
private const val EMPTY_CAT_FRAMES = 12
private const val EMPTY_CAT_FRAME_MS = 100L

/** The sleeping-cat animation shown on empty pages, drawn [size] tall and kept to its own aspect ratio. */
@Composable
fun EmptyStateAnimation(
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val strip = imageResource(Res.drawable.empty_state_cat)
    val frameWidth = strip.width / EMPTY_CAT_FRAMES
    val aspect = frameWidth.toFloat() / strip.height
    val reducedMotion = rememberReducedMotion()
    var frame by remember { mutableIntStateOf(0) }
    if (!reducedMotion) {
        LaunchedEffect(Unit) {
            val start = withFrameMillis { it }
            while (true) {
                withFrameMillis { now -> frame = (((now - start) / EMPTY_CAT_FRAME_MS) % EMPTY_CAT_FRAMES).toInt() }
            }
        }
    }
    Canvas(modifier.size(width = size * aspect, height = size)) {
        drawImage(
            image = strip,
            srcOffset = IntOffset(frame * frameWidth, 0),
            srcSize = IntSize(frameWidth, strip.height),
            dstSize = IntSize(this.size.width.roundToInt(), this.size.height.roundToInt()),
        )
    }
}

/**
 * A page with nothing to show: the [EmptyStateAnimation] with a [title], an optional [hint] and [actions].
 *
 * It fills the space it is given and centres itself in it. The animation scales with that space, so it suits
 * phones, tablets and desktop windows in either orientation; when the space is short and wide (a phone in
 * landscape) the animation sits beside the text instead of above it. Inside a scrolling list, where the height
 * is unbounded, it sizes from the width alone.
 */
@Composable
fun EmptyPage(
    title: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    actions: (@Composable ColumnScope.() -> Unit)? = null,
) {
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val boundedHeight = constraints.hasBoundedHeight
        val sideBySide = boundedHeight && maxWidth > maxHeight && maxHeight < 480.dp
        val artSize =
            when {
                sideBySide -> maxHeight * 0.55f
                boundedHeight -> min(maxWidth * 0.5f, maxHeight * 0.3f)
                else -> maxWidth * 0.4f
            }.coerceIn(96.dp, 260.dp)
        val text: @Composable ColumnScope.() -> Unit = {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = if (sideBySide) TextAlign.Start else TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (!hint.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    hint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = if (sideBySide) TextAlign.Start else TextAlign.Center,
                    modifier = Modifier.widthIn(max = 360.dp),
                )
            }
            if (actions != null) {
                Spacer(Modifier.height(12.dp))
                actions()
            }
        }
        if (sideBySide) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(32.dp),
                modifier = Modifier.padding(horizontal = 32.dp, vertical = 16.dp),
            ) {
                EmptyStateAnimation(artSize)
                Column(Modifier.widthIn(max = 360.dp), content = text)
            }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 24.dp),
            ) {
                EmptyStateAnimation(artSize)
                Spacer(Modifier.height(20.dp))
                text()
            }
        }
    }
}
