/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/player/PlayerQueue.kt at edc1e6f.
 * Modified for Myspoti / Potify, 2026-10.
 */
package com.music.spotui.ui.tv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.spotui.ui.components.GlyphSwap
import com.music.spotui.ui.components.secondaryClick
import com.music.spotui.ui.look.rememberReduceMotion

/**
 * Swallows whatever scroll the list itself didn't use, so a sheet or pager around it never
 * reads the leftover as a drag on itself. A downward fling has to be caught before they see
 * it, but only at the top of the list: otherwise the list could never fling.
 */
internal fun keepScrollInList(listState: LazyListState) = object : NestedScrollConnection {
    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset = available

    override suspend fun onPreFling(available: Velocity): Velocity =
        if (available.y > 0f && !listState.canScrollBackward) available else Velocity.Zero

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = available
}

/** Softens the list where it meets the header and the controls. */
internal fun Modifier.fadingEdges(): Modifier = this
    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    .drawWithContent {
        drawContent()
        val fade = 28.dp.toPx()
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, Color.Black),
                startY = 0f,
                endY = fade,
            ),
            blendMode = BlendMode.DstIn,
        )
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Black, Color.Transparent),
                startY = size.height - fade,
                endY = size.height,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

/** Shared tokens and chrome for TV's Now Playing lyrics and queue panels. */
internal object TvPanels {
    val Raised = Color(0xFF1C1C1E)
    val Text = Color.White
    val TextSecondary = Color.White.copy(alpha = 0.60f)
    val Accent: Color get() = TvAccent
    val GlassFill = Color(0xFF2C2C34).copy(alpha = 0.88f)
    val GlassEdge = Color.White.copy(alpha = 0.12f)

    val CoverSmall: Shape = RoundedCornerShape(6.dp)
    val CoverMedium: Shape = RoundedCornerShape(10.dp)
    val ButtonShape: Shape = RoundedCornerShape(14.dp)

    val Title: TextStyle get() = TextStyle(fontFamily = com.music.spotui.ui.theme.AppSans, fontSize = 22.sp, lineHeight = 26.sp, letterSpacing = (-0.4).sp, fontWeight = FontWeight.Bold, color = Text)
    val Headline: TextStyle get() = TextStyle(fontFamily = com.music.spotui.ui.theme.AppSans, fontSize = 20.sp, lineHeight = 24.sp, letterSpacing = (-0.3).sp, fontWeight = FontWeight.SemiBold, color = Text)
    val Body: TextStyle get() = TextStyle(fontFamily = com.music.spotui.ui.theme.AppSans, fontSize = 16.sp, lineHeight = 21.sp, color = Text)
    val BodyStrong: TextStyle get() = Body.copy(fontWeight = FontWeight.SemiBold)
    val Subhead: TextStyle get() = TextStyle(fontFamily = com.music.spotui.ui.theme.AppSans, fontSize = 14.sp, lineHeight = 19.sp, color = TextSecondary)
    val Caption: TextStyle get() = TextStyle(fontFamily = com.music.spotui.ui.theme.AppSans, fontSize = 12.sp, lineHeight = 16.sp, color = TextSecondary)
    val Lyric: TextStyle get() = TextStyle(fontFamily = com.music.spotui.ui.theme.AppSans, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, color = Text)

    val Gutter = 20.dp
    val RowHeight = 60.dp
}

internal fun Modifier.tvPanelGlass(shape: Shape = CircleShape): Modifier =
    this.background(TvPanels.GlassFill, shape).border(1.dp, TvPanels.GlassEdge, shape)

@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.tvPanelClickable(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    pressedScale: Float = 0.97f,
    enabled: Boolean = true,
    role: Role? = Role.Button,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(stiffness = 900f),
        label = "tvPanelClickableScale",
    )
    val haptics = LocalHapticFeedback.current
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .secondaryClick(if (enabled) onLongClick else null)
        .combinedClickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            role = role,
            onClick = onClick,
            onLongClick = onLongClick?.let { long ->
                {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    long()
                }
            },
        )
}

@Composable
internal fun TvPanelButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    filled: Boolean = false,
    shape: Shape = TvPanels.ButtonShape,
    enabled: Boolean = true,
) {
    val reduce = rememberReduceMotion()
    val spec = if (reduce) snap<Color>() else tween<Color>(150)
    val content by animateColorAsState(if (filled) Color.White else TvPanels.Accent, spec, label = "tvButtonContent")
    val fill by animateColorAsState(if (filled) TvPanels.Accent else TvPanels.Raised, spec, label = "tvButtonFill")
    Row(
        modifier = modifier
            .tvPanelClickable(onClick = onClick, enabled = enabled)
            .height(50.dp)
            .clip(shape)
            .background(fill)
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            GlyphSwap(icon) { Icon(it, contentDescription = null, tint = content, modifier = Modifier.size(22.dp)) }
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = TvPanels.BodyStrong.copy(color = content, fontWeight = FontWeight.SemiBold),
            maxLines = 1,
        )
    }
}
