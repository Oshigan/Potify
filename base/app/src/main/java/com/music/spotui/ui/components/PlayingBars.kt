/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/components/Common.kt
 * (and app/src/main/java/com/music/bitchord/ui/components/CoverPlaceholder.kt) at edc1e6f. Modified for Myspoti, 2026-10.
 */
package com.music.spotui.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.music.spotui.ui.look.rememberReduceMotion

/**
 * Three bars dancing inside the small cover mark. Backed by a single 12 fps frame clock rather
 * than three Compose `infiniteTransition`s — `infiniteTransition` invalidates on every frame and
 * redrew the window at the screen's top rate (120 Hz) for a 24 dp mark whenever its row was shown.
 */
@Composable
fun EqualizerBars(
    active: Boolean,
    tint: Color = Color.White,
    modifier: Modifier = Modifier.height(14.dp),
) {
    val reduceMotion = rememberReduceMotion()
    val animate = active && !reduceMotion
    val clock = rememberFrameClock(running = animate, fps = PLAYING_BARS_FPS)
    val base = listOf(0.82f, 0.42f, 0.68f)
    val mins = listOf(0.38f, 0.78f, 0.52f)
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        for (index in 0..2) {
            Box(
                Modifier
                    .weight(1f)
                    .height(14.dp)
                    .drawBehind {
                        val frac = if (animate) playingBarHeight(index, mins[index], clock.value / 1_000_000L) else base[index]
                        val barHeight = size.height * frac
                        drawRoundRect(
                            color = tint,
                            topLeft = Offset(0f, size.height - barHeight),
                            size = Size(size.width, barHeight),
                            cornerRadius = CornerRadius(1.5.dp.toPx()),
                        )
                    },
            )
        }
    }
}

@Composable
fun PlayingBars(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(24.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black.copy(alpha = 0.52f)),
        contentAlignment = Alignment.Center,
    ) {
        EqualizerBars(
            active = true,
            tint = Color.White,
            modifier = Modifier.width(13.dp).height(14.dp),
        )
    }
}

/** The bars' steps a second: the eye sees no difference on a mark this small. */
private const val PLAYING_BARS_FPS = 12

/**
 * Bar [index]'s height at [nowMs]: up from [minimum] to full and back, each bar at its own pace
 * (the keyframes the infinite animation had, played forth and back).
 */
internal fun playingBarHeight(index: Int, minimum: Float, nowMs: Long): Float {
    val length = 520 + index * 130
    val peakAt = 260 + index * 50
    val cycle = (nowMs % (2L * length)).toInt()
    val t = if (cycle < length) cycle else 2 * length - cycle
    val rise = if (t <= peakAt) t.toFloat() / peakAt else (length - t).toFloat() / (length - peakAt)
    return minimum + (1f - minimum) * rise.coerceIn(0f, 1f)
}
