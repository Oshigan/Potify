package com.music.spotui.ui.components

import com.music.spotui.ui.theme.tone
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppAccent

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.music.spotui.data.preferences.DownloadQuality
import com.music.spotui.data.preferences.StreamingQuality
import com.music.spotui.data.preferences.getDownloadQuality
import com.music.spotui.data.preferences.getStreamingQuality
import com.music.spotui.data.preferences.setDownloadQuality
import com.music.spotui.data.preferences.setStreamingQuality

/** The streaming levels of the Web Player, one choice; saved and applied at once. */
@Composable
fun StreamingQualityPicker(modifier: Modifier = Modifier, cellular: Boolean = false, title: Int = R.string.quality_streaming_title, cardContainer: Boolean = false) {
    val ctx = LocalContext.current
    var current by remember(cellular) { mutableStateOf(getStreamingQuality(ctx, cellular)) }
    // Very high (256 kbit/s) is the Web Player's level for Premium accounts: offered once the plan
    // read says Premium (reported: no higher quality with a Premium account), and kept in the
    // list while chosen (another account of the phone may be the free one).
    val premium by app.myspoti.spotify.AccountPlan.premium.collectAsState()
    val saverActive = com.music.spotui.data.DataSaver.active && cellular
    QualityGroup(
        title = stringResource(title),
        detail = stringResource(if (saverActive) R.string.data_saver_disabled_note else R.string.quality_streaming_detail),
        options = listOfNotNull(
            Option(StreamingQuality.AUTO, R.string.quality_streaming_auto, R.string.quality_streaming_auto_detail),
            Option(StreamingQuality.LOW, R.string.quality_streaming_low, R.string.quality_streaming_low_detail),
            Option(StreamingQuality.NORMAL, R.string.quality_streaming_normal, R.string.quality_streaming_normal_detail),
            Option(StreamingQuality.HIGH, R.string.quality_streaming_high, R.string.quality_streaming_high_detail),
            Option(StreamingQuality.VERY_HIGH, R.string.quality_streaming_very_high, R.string.quality_streaming_very_high_detail)
                .takeIf { premium == true || current == StreamingQuality.VERY_HIGH },
        ),
        selected = if (saverActive) StreamingQuality.LOW else current,
        isOptionEnabled = { !saverActive || it == StreamingQuality.LOW || it == StreamingQuality.AUTO },
        onSelect = { current = it; setStreamingQuality(ctx, it, cellular) },
        cardContainer = cardContainer,
        highlightSelectedDetail = false,
        modifier = modifier,
    )
}

/** Downloads: off, FLAC CD quality or FLAC hi-res; saved at once. */
@Composable
fun DownloadQualityPicker(modifier: Modifier = Modifier, cardContainer: Boolean = false) {
    val ctx = LocalContext.current
    var current by remember { mutableStateOf(getDownloadQuality(ctx)) }
    val saverActive = com.music.spotui.data.DataSaver.active
    QualityGroup(
        title = stringResource(R.string.quality_download_title),
        detail = stringResource(if (saverActive) R.string.data_saver_disabled_note else R.string.quality_download_detail),
        options = listOf(
            Option(DownloadQuality.OFF, R.string.quality_download_off, R.string.quality_download_off_detail),
            Option(DownloadQuality.SMALL, R.string.quality_download_small, R.string.quality_download_small_detail),
            Option(DownloadQuality.CD, R.string.quality_download_cd, R.string.quality_download_cd_detail),
            Option(DownloadQuality.HI_RES, R.string.quality_download_hires, R.string.quality_download_hires_detail),
            Option(DownloadQuality.ASK, R.string.quality_download_ask, R.string.quality_download_ask_detail),
        ),
        selected = current,
        isOptionEnabled = { !saverActive || (it != DownloadQuality.CD && it != DownloadQuality.HI_RES) },
        onSelect = { current = it; setDownloadQuality(ctx, it) },
        cardContainer = cardContainer,
        highlightSelectedDetail = true,
        modifier = modifier,
    )
}

private class Option<T>(val value: T, val label: Int, val detail: Int)

@Composable
private fun <T> QualityGroup(
    title: String,
    detail: String,
    options: List<Option<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    isOptionEnabled: (T) -> Boolean = { true },
    cardContainer: Boolean = false,
    highlightSelectedDetail: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().selectableGroup()) {
        Text(
            text = title,
            color = AppText,
            fontSize = if (cardContainer) 18.sp else 17.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = if (cardContainer) 20.dp else 4.dp, bottom = 2.dp),
        )
        Text(
            text = detail,
            color = AppMuted,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
        )
        for (o in options) {
            val on = o.value == selected
            val enabled = isOptionEnabled(o.value)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .selectable(selected = on, enabled = enabled, role = Role.RadioButton, onClick = { onSelect(o.value) })
                    .padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
            ) {
                RadioButton(
                    selected = on,
                    enabled = enabled,
                    onClick = null,
                    modifier = Modifier.padding(horizontal = 8.dp),
                    colors = RadioButtonDefaults.colors(selectedColor = AppAccent, unselectedColor = AppMuted),
                )
                Column(Modifier.weight(1f).padding(end = 4.dp)) {
                    Text(stringResource(o.label), color = if (enabled) AppText else AppMuted.copy(alpha = 0.55f), fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        stringResource(o.detail),
                        color = when {
                            !enabled -> AppMuted.copy(alpha = 0.45f)
                            highlightSelectedDetail && on -> AppAccent
                            else -> AppMuted
                        },
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                    )
                }
            }
        }
    }
}

/**
 * "Ask each time": a download asks its quality first, once for a whole list. The
 * question is drawn by [DownloadAskHost], at the root, so it outlives the menu that
 * started the download.
 */
object DownloadAsk {
    internal var pending by mutableStateOf<((DownloadQuality) -> Unit)?>(null)
    /** No download extension is installed: the pointer to the Extensions store is shown instead of a download that cannot run. */
    internal var needSource by mutableStateOf(false)
    /** Route the pointer's button asks the app to open (taken by [com.music.spotui.App]). */
    val openRoute = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 1)

    /** Runs [start] now with the Settings quality (null), or after the user picked one. */
    fun start(context: android.content.Context, start: (DownloadQuality?) -> Unit) {
        if (com.music.spotui.data.preferences.isDownloadsEnabled(context) && !com.music.spotui.extensions.Extensions.hasDownloadSource()) {
            needSource = true
            return
        }
        if (getDownloadQuality(context) == DownloadQuality.ASK) pending = { start(it) } else start(null)
    }
}

@Composable
fun DownloadAskHost() {
    // A download extension was installed meanwhile: the pointer to the store has done its job.
    val hasSource = com.music.spotui.extensions.Extensions.hasDownloadSource()
    LaunchedEffect(hasSource) { if (hasSource) DownloadAsk.needSource = false }
    if (DownloadAsk.needSource) NeedSourceDialog()
    val action = DownloadAsk.pending ?: return
    val choices = listOf(
        Option(DownloadQuality.SMALL, R.string.quality_download_small, R.string.quality_download_small_detail),
        Option(DownloadQuality.CD, R.string.quality_download_cd, R.string.quality_download_cd_detail),
        Option(DownloadQuality.HI_RES, R.string.quality_download_hires, R.string.quality_download_hires_detail),
    )
    LookAlertDialog(
        onDismissRequest = { DownloadAsk.pending = null },
        containerColor = tone(0xFF282828),
        title = { Text(stringResource(R.string.quality_download_title), color = AppText) },
        text = {
            Column {
                for (o in choices) {
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp)
                            .selectable(selected = false, role = Role.Button, onClick = {
                                DownloadAsk.pending = null
                                action(o.value)
                            })
                            .padding(vertical = 8.dp),
                    ) {
                        Text(stringResource(o.label), color = AppText, fontSize = 16.sp)
                        Text(stringResource(o.detail), color = AppMuted, fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = { DownloadAsk.pending = null }) {
                Text(stringResource(R.string.add_to_playlist_button_cancel), color = AppText)
            }
        },
    )
}

/** Downloads come from extensions: say so where the tap happened, and lead to the store. */
@Composable
private fun NeedSourceDialog() {
    val close = { DownloadAsk.needSource = false }
    LookAlertDialog(
        onDismissRequest = close,
        containerColor = tone(0xFF282828),
        title = { Text(stringResource(R.string.downloads_need_source_title), color = AppText) },
        text = { Text(stringResource(R.string.downloads_need_source_detail), color = AppMuted, fontSize = 14.sp) },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                close()
                DownloadAsk.openRoute.tryEmit(com.music.spotui.ui.navigation.Routes.Extensions.route)
            }) { Text(stringResource(R.string.setup_ext_browse), color = AppAccent, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = close) { Text(stringResource(R.string.add_to_playlist_button_cancel), color = AppText) }
        },
    )
}
