package com.music.spotui.ui.components

import com.music.spotui.ui.theme.AppText

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.data.offline.OfflineStatus

private val Green: Color get() = com.music.spotui.ui.theme.AppAccent
private val PopEase = CubicBezierEasing(0.22f, 1.24f, 0.36f, 1.0f)

// Single unified kind (2) for ALL downloading states prevents AnimatedContent restarts/stuttering
// when progress switches from indeterminate (-1f) to real byte progress (0f..1f).
private fun OfflineStatus?.badgeKind(): Int = when (this) {
    null -> 0
    OfflineStatus.Queued -> 1
    is OfflineStatus.Downloading -> 2
    OfflineStatus.Done -> 3
    OfflineStatus.Failed, OfflineStatus.Unavailable -> 4
}

/** Smooth continuous ring + centered `||` pause bars that never stalls or freezes mid-download. */
@Composable
private fun SmoothDownloadRing(
    progress: Float,
    color: Color,
    trackColor: Color,
    size: Dp,
    reduceMotion: Boolean,
) {
    val determinate = progress >= 0f
    val clamped = if (determinate) progress.coerceIn(0f, 1f) else 0f
    val smoothProgress by animateFloatAsState(
        targetValue = clamped,
        animationSpec = if (reduceMotion) snap() else tween(220, easing = LinearEasing),
        label = "dlArcProgress",
    )
    val spin = if (reduceMotion) 0f else {
        val inf = rememberInfiniteTransition(label = "dlRingSpin")
        inf.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(1_150, easing = LinearEasing), RepeatMode.Restart),
            label = "dlRingAngle",
        ).value
    }

    Canvas(Modifier.size(size)) {
        val strokePx = (this.size.minDimension * 0.13f).coerceAtLeast(1.8f)
        val inset = strokePx / 2f
        val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
        drawArc(
            color = trackColor,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = strokePx, cap = StrokeCap.Round),
        )
        if (!determinate || smoothProgress < 0.03f) {
            // Live rotating sweep whenever indeterminate or right at 0% so the icon never looks stuck.
            drawArc(
                color = color,
                startAngle = spin - 90f,
                sweepAngle = 92f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
        } else {
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = (smoothProgress * 360f).coerceAtLeast(24f),
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
        }
        // Centered crisp `||` pause bars.
        val barW = (this.size.width * 0.13f).coerceAtLeast(1.3f)
        val barH = this.size.height * 0.36f
        val gap = this.size.width * 0.13f
        val top = (this.size.height - barH) / 2f
        val r = CornerRadius(barW / 2f, barW / 2f)
        drawRoundRect(color, Offset(this.size.width / 2f - gap / 2f - barW, top), Size(barW, barH), r)
        drawRoundRect(color, Offset(this.size.width / 2f + gap / 2f, top), Size(barW, barH), r)
    }
}

/** Solid green circle with black down-arrow (Spotify completed download badge). */
@Composable
private fun CompletedDownloadDisc(
    size: Dp,
    reduceMotion: Boolean,
    desc: String,
) {
    val pop = remember { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (reduceMotion) return@LaunchedEffect
        pop.animateTo(1f, tween(durationMillis = 280, easing = PopEase))
    }
    val scale = if (reduceMotion) 1f else 0.78f + 0.22f * pop.value
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(Green),
    ) {
        Icon(
            Icons.Default.ArrowDownward,
            contentDescription = desc,
            tint = Color.Black,
            modifier = Modifier.size(size * 0.70f),
        )
    }
}

/**
 * Track / playlist download status badge:
 * - Queued: subtle breathing download outline.
 * - Downloading: smooth circular ring with centered `||` pause bars (never restarts or freezes).
 * - Done: green circle with black down-arrow inside.
 */
@Composable
fun DownloadBadge(status: OfflineStatus?, size: Dp = 16.dp, modifier: Modifier = Modifier) {
    val reduce = com.music.spotui.ui.look.rememberReduceMotion()
    val dlProgress = (status as? OfflineStatus.Downloading)?.progress ?: -1f
    AnimatedContent(
        targetState = status.badgeKind(),
        transitionSpec = {
            if (reduce) EnterTransition.None togetherWith ExitTransition.None
            else (fadeIn(tween(160, easing = FastOutSlowInEasing)) + scaleIn(tween(200, easing = FastOutSlowInEasing), 0.82f)) togetherWith
                (fadeOut(tween(120, easing = FastOutSlowInEasing)) + scaleOut(tween(120, easing = FastOutSlowInEasing), 0.86f))
        },
        contentAlignment = Alignment.Center,
        modifier = modifier,
        label = "downloadBadge",
    ) { kind ->
        when (kind) {
            0 -> Unit
            3 -> CompletedDownloadDisc(
                size = size,
                reduceMotion = reduce,
                desc = stringResource(R.string.download_badge_downloaded_content_description),
            )
            1 -> {
                val pulseAlpha = if (reduce) 0.55f else {
                    val inf = rememberInfiniteTransition(label = "dlQueuePulse")
                    inf.animateFloat(
                        initialValue = 0.36f,
                        targetValue = 0.72f,
                        animationSpec = infiniteRepeatable(tween(780, easing = LinearEasing), RepeatMode.Reverse),
                        label = "dlQueueA",
                    ).value
                }
                Icon(
                    painterResource(R.drawable.ic_download),
                    stringResource(R.string.download_badge_downloading_content_description),
                    tint = AppText.copy(alpha = pulseAlpha),
                    modifier = Modifier.size(size),
                )
            }
            2 -> SmoothDownloadRing(
                progress = dlProgress,
                color = Green,
                trackColor = AppText.copy(alpha = 0.18f),
                size = size,
                reduceMotion = reduce,
            )
            else -> Icon(
                Icons.Outlined.ErrorOutline,
                stringResource(R.string.download_badge_error_content_description),
                tint = Color(0xFFE22134),
                modifier = Modifier.size(size),
            )
        }
    }
}

/**
 * The download button of an album / playlist: outlined arrow, smooth ring with centered
 * pause bars while songs download, then a bin once all of them are on the phone (tap = remove).
 */
@Composable
fun DownloadListButton(
    downloaded: Int, total: Int, busy: Boolean, kept: Boolean, modifier: Modifier = Modifier,
    /** The square that answers the finger, the 24 dp glyph centred in it. */
    touch: Dp = 24.dp,
    onClick: () -> Unit,
) {
    val reduce = com.music.spotui.ui.look.rememberReduceMotion()
    val all = kept && !busy
    val state = when {
        all -> 2
        busy -> 1
        else -> 0
    }
    val progress = if (busy && total > 0) (downloaded.toFloat() / total).coerceIn(0f, 1f) else -1f
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(maxOf(touch, 24.dp))
            .pressable(0.92f, onClick = onClick)
            .wrapContentSize()
            .size(24.dp),
    ) {
        AnimatedContent(
            targetState = state,
            transitionSpec = {
                if (reduce) EnterTransition.None togetherWith ExitTransition.None
                else (fadeIn(tween(160, easing = FastOutSlowInEasing)) + scaleIn(tween(200, easing = FastOutSlowInEasing), 0.82f)) togetherWith
                    (fadeOut(tween(120, easing = FastOutSlowInEasing)) + scaleOut(tween(120, easing = FastOutSlowInEasing), 0.86f))
            },
            contentAlignment = Alignment.Center,
            label = "downloadListState",
        ) { s ->
            when (s) {
                2 -> Icon(
                    Icons.Outlined.DeleteOutline,
                    stringResource(R.string.context_menu_undownload),
                    tint = AppText.copy(alpha = 0.8f),
                    modifier = Modifier.size(24.dp),
                )
                1 -> SmoothDownloadRing(
                    progress = progress,
                    color = Green,
                    trackColor = AppText.copy(alpha = 0.2f),
                    size = 22.dp,
                    reduceMotion = reduce,
                )
                else -> Icon(
                    painterResource(R.drawable.ic_download),
                    stringResource(R.string.context_menu_download),
                    tint = AppText.copy(alpha = 0.8f),
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}
