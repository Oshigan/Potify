package com.music.spotui.ui.vibes

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.data.entity.Lyrics

/**
 * Picks a clean synced lyric start timestamp near ~28%–35% of the track so Clips
 * starts right on a memorable verse/chorus line when using a full audio stream.
 */
internal fun pickLyricStartOffsetMs(lyrics: Lyrics, durationMs: Long): Long {
    if (!lyrics.synced || durationMs <= 40_000L) return 0L
    val lines = lyrics.lines.filter { it.text.isNotBlank() && it.text.trim() != "♪" }
    if (lines.isEmpty()) return (durationMs * 0.30f).toLong()
    val target = (durationMs * 0.30f).toLong()
    val nearest = lines.firstOrNull { it.timeMs >= target && it.timeMs < durationMs - 20_000L }
        ?: lines.minByOrNull { kotlin.math.abs(it.timeMs - target) }
    return (nearest?.timeMs ?: target).coerceAtLeast(0L)
}

/**
 * Clean, boxless 4:5 scrolling Lyrics overlay over a softly blurred album cover background:
 * - Zero color box, zero card border, zero header chrome.
 * - Current & previously sung lines are crisp white; upcoming lines are soft translucent white.
 * - Strictly non-controllable (`userScrollEnabled = false`, controlled only via bottom progress bar).
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
internal fun ClipsLyricsView(
    lyrics: Lyrics,
    coverUri: String,
    trackId: String,
    positionMsState: State<Long>,
    progressState: State<Float>,
    isFullStream: Boolean,
    snippetDurationMs: Long,
    modifier: Modifier = Modifier,
) {
    val lines = remember(lyrics) {
        lyrics.lines.filter { it.text.isNotBlank() && it.text.trim() != "♪" }
    }
    if (lines.isEmpty()) return

    val posMs = positionMsState.value
    val activeIdx = remember(lines, lyrics.synced, isFullStream, posMs, progressState.value) {
        when {
            lyrics.synced && isFullStream && posMs > 0L -> {
                var found = 0
                for (i in lines.indices) {
                    if (lines[i].timeMs <= posMs + 120L) found = i else break
                }
                found
            }
            !lyrics.synced -> {
                val p = progressState.value.coerceIn(0f, 1f)
                (p * (lines.size - 1).coerceAtLeast(1)).toInt().coerceIn(0, lines.lastIndex)
            }
            else -> {
                val p = progressState.value.coerceIn(0f, 1f)
                val base = (lines.size * 0.25f).toInt().coerceIn(0, lines.lastIndex)
                val span = minOf(6, lines.size - base).coerceAtLeast(1)
                (base + (p * span).toInt()).coerceIn(0, lines.lastIndex)
            }
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(activeIdx) {
        val scrollTarget = (activeIdx - 1).coerceAtLeast(0)
        runCatching { listState.animateScrollToItem(scrollTarget) }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        // Minimal blurred cover backdrop — single soft scrim, leaving VibeCardPage's edge gradient to frame text.
        GlideImage(
            model = coverUri,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(10.dp) else Modifier)
                .alpha(0.72f),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.24f)),
        )

        // Centered boxless 4:5 lyrics area — soft fade edges, zero card chrome.
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp)
                .padding(bottom = 80.dp),
        ) {
            LazyColumn(
                state = listState,
                userScrollEnabled = false,
                contentPadding = PaddingValues(top = 28.dp, bottom = 44.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 5f)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.12f to Color.Black,
                                0.82f to Color.Black,
                                1f to Color.Transparent,
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    },
            ) {
                itemsIndexed(lines, key = { idx, line -> "$idx:${line.timeMs}" }) { idx, line ->
                    val lit = idx <= activeIdx
                    val textColor by animateColorAsState(
                        targetValue = if (lit) Color.White else Color.White.copy(alpha = 0.36f),
                        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                        label = "clipLyricColor",
                    )
                    Text(
                        text = line.text,
                        color = textColor,
                        fontSize = 24.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
