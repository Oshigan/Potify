package com.music.spotui.ui.components

import com.music.spotui.ui.theme.AppText

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.data.offline.OfflineStatus

private val Green: Color get() = com.music.spotui.ui.theme.AppAccent

private fun OfflineStatus?.badgeKind(): Int = when (this) {
    null -> 0
    OfflineStatus.Queued -> 1
    is OfflineStatus.Downloading -> if (progress < 0f) 2 else 3
    OfflineStatus.Done -> 4
    OfflineStatus.Failed, OfflineStatus.Unavailable -> 5
}

/** A track's download state, as the official app draws it next to the title. Nothing when not downloaded. */
@Composable
fun DownloadBadge(status: OfflineStatus?, size: Dp = 16.dp, modifier: Modifier = Modifier) {
    val reduce = com.music.spotui.ui.look.rememberReduceMotion()
    val rawProgress = (status as? OfflineStatus.Downloading)?.progress?.takeIf { it >= 0f }?.coerceIn(0f, 1f) ?: 0f
    val smoothProgress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = if (reduce) androidx.compose.animation.core.snap() else tween(260, easing = FastOutSlowInEasing),
        label = "downloadProgress",
    )
    AnimatedContent(
        targetState = status.badgeKind(),
        transitionSpec = {
            if (reduce) EnterTransition.None togetherWith ExitTransition.None
            else (fadeIn(tween(180, easing = FastOutSlowInEasing)) + scaleIn(tween(220, easing = FastOutSlowInEasing), 0.78f)) togetherWith
                (fadeOut(tween(130, easing = FastOutSlowInEasing)) + scaleOut(tween(130, easing = FastOutSlowInEasing), 0.85f))
        },
        contentAlignment = Alignment.Center,
        modifier = modifier,
        label = "downloadBadge",
    ) { kind ->
        when (kind) {
            0 -> Unit
            4 -> Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(size).clip(CircleShape).background(com.music.spotui.ui.theme.AppAccent),
            ) {
                Icon(
                    Icons.Default.ArrowDownward,
                    stringResource(R.string.download_badge_downloaded_content_description),
                    tint = Color.Black,
                    modifier = Modifier.size(size * 0.7f),
                )
            }
            1 -> Icon(
                painterResource(R.drawable.ic_download),
                stringResource(R.string.download_badge_downloading_content_description),
                tint = AppText.copy(alpha = 0.5f),
                modifier = Modifier.size(size),
            )
            2 -> CircularProgressIndicator(
                color = Green,
                trackColor = AppText.copy(alpha = 0.16f),
                strokeWidth = 2.dp,
                strokeCap = StrokeCap.Round,
                modifier = Modifier.size(size),
            )
            3 -> CircularProgressIndicator(
                progress = { smoothProgress },
                color = Green,
                trackColor = AppText.copy(alpha = 0.2f),
                strokeWidth = 2.dp,
                strokeCap = StrokeCap.Round,
                modifier = Modifier.size(size),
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
 * The download button of an album / playlist: outlined arrow, smooth progress ring while songs
 * download, then a bin once all of them are on the phone (tap = remove the downloads).
 */
@Composable
fun DownloadListButton(
    downloaded: Int, total: Int, busy: Boolean, kept: Boolean, modifier: Modifier = Modifier,
    /** The square that answers the finger, the 24 dp glyph centred in it. */
    touch: Dp = 24.dp,
    onClick: () -> Unit,
) {
    val reduce = com.music.spotui.ui.look.rememberReduceMotion()
    // A downloaded list shows the bin (tap = stop keeping it); its progress while songs arrive.
    val all = kept && !busy
    val rawProgress = if (busy && total > 0) (downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f
    val smoothProgress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = if (reduce) androidx.compose.animation.core.snap() else tween(280, easing = FastOutSlowInEasing),
        label = "downloadListProgress",
    )
    val state = when {
        all -> 2
        busy -> if (total > 0) 1 else 3
        else -> 0
    }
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
                else (fadeIn(tween(180, easing = FastOutSlowInEasing)) + scaleIn(tween(220, easing = FastOutSlowInEasing), 0.80f)) togetherWith
                    (fadeOut(tween(130, easing = FastOutSlowInEasing)) + scaleOut(tween(130, easing = FastOutSlowInEasing), 0.85f))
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
                1 -> CircularProgressIndicator(
                    progress = { smoothProgress },
                    color = Green,
                    trackColor = AppText.copy(alpha = 0.2f),
                    strokeWidth = 2.dp,
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier.size(20.dp),
                )
                3 -> CircularProgressIndicator(
                    color = Green,
                    trackColor = AppText.copy(alpha = 0.16f),
                    strokeWidth = 2.dp,
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier.size(20.dp),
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
