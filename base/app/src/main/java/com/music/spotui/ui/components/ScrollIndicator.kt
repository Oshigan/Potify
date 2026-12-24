package com.music.spotui.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.spotui.ui.theme.AppText

/** Draws a subtle persistent vertical scrollbar thumb whenever [state] can scroll. */
fun Modifier.verticalScrollbar(
    state: ScrollState,
    color: Color = Color.White.copy(alpha = 0.42f),
    width: Dp = 3.5.dp,
    endPadding: Dp = 2.dp,
    minThumbHeight: Dp = 28.dp,
): Modifier = drawWithContent {
    drawContent()
    val max = state.maxValue
    if (max <= 0) return@drawWithContent
    val viewportH = size.height
    val contentH = viewportH + max.toFloat()
    val thumbH = ((viewportH / contentH) * viewportH).coerceIn(minThumbHeight.toPx(), viewportH * 0.72f)
    val trackH = (viewportH - thumbH).coerceAtLeast(1f)
    val thumbTop = (state.value.toFloat() / max.toFloat()).coerceIn(0f, 1f) * trackH
    val w = width.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(size.width - w - endPadding.toPx(), thumbTop),
        size = Size(w, thumbH),
        cornerRadius = CornerRadius(w / 2f, w / 2f),
    )
}

/** Draws a subtle persistent vertical scrollbar thumb for a [LazyListState]. */
fun Modifier.verticalScrollbar(
    state: LazyListState,
    color: Color = Color.White.copy(alpha = 0.42f),
    width: Dp = 3.5.dp,
    endPadding: Dp = 2.dp,
    minThumbHeight: Dp = 28.dp,
): Modifier = drawWithContent {
    drawContent()
    val info = state.layoutInfo
    val total = info.totalItemsCount
    val visible = info.visibleItemsInfo
    if (total <= 0 || visible.isEmpty()) return@drawWithContent
    val canScroll = state.canScrollForward || state.canScrollBackward
    if (!canScroll) return@drawWithContent
    val viewportH = size.height
    val avgItemH = visible.map { it.size }.average().toFloat().coerceAtLeast(1f)
    val estTotalH = (total * avgItemH).coerceAtLeast(viewportH + 1f)
    val firstPos = state.firstVisibleItemIndex * avgItemH + state.firstVisibleItemScrollOffset
    val maxScroll = (estTotalH - viewportH).coerceAtLeast(1f)
    val thumbH = ((viewportH / estTotalH) * viewportH).coerceIn(minThumbHeight.toPx(), viewportH * 0.7f)
    val thumbTop = (firstPos / maxScroll).coerceIn(0f, 1f) * (viewportH - thumbH)
    val w = width.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(size.width - w - endPadding.toPx(), thumbTop),
        size = Size(w, thumbH),
        cornerRadius = CornerRadius(w / 2f, w / 2f),
    )
}

/**
 * Wraps a scrollable container with a soft bottom fade and optional subtle chevron cue
 * whenever more content sits below the viewport.
 */
@Composable
fun ScrollCueOverlay(
    state: ScrollState,
    fadeColor: Color,
    hint: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Column(modifier = modifier) {
        Box(modifier = Modifier.fillMaxWidth()) {
            content()
            if (state.canScrollBackward) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(18.dp)
                        .align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(fadeColor, Color.Transparent))),
                )
            }
            if (state.canScrollForward) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, fadeColor))),
                )
            }
        }
        if (state.canScrollForward && !hint.isNullOrBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 4.dp),
            ) {
                Text(hint, color = AppText.copy(alpha = 0.62f), fontSize = 11.5.sp)
                Icon(
                    Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = AppText.copy(alpha = 0.62f),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
