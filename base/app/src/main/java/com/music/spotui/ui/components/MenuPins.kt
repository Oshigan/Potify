package com.music.spotui.ui.components

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.music.spotui.di.Graph
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone

internal const val MAX_MENU_PINS = 6

internal sealed interface MenuPinResult {
    data class Updated(val pins: List<String>, val added: Boolean) : MenuPinResult
    data object LimitReached : MenuPinResult
}

internal fun toggleMenuPin(current: List<String>, id: String, max: Int = MAX_MENU_PINS): MenuPinResult {
    if (id in current) return MenuPinResult.Updated(current - id, added = false)
    if (current.size >= max) return MenuPinResult.LimitReached
    return MenuPinResult.Updated(current + id, added = true)
}

/**
 * Persists user-customized pinned actions (up to 6, displayed as a 2x3 grid of rounded-rectangle
 * tiles matching QueueSheet's Shuffle / Repeat / Sleep timer buttons) for Song and Playlist menus.
 */
internal object MenuPins {
    private const val PREFS = "menu_pins"
    private const val KEY_SONG = "song_pins"
    private const val KEY_PLAYLIST = "playlist_pins"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun read(context: Context, key: String): List<String> =
        prefs(context).getString(key, null)
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?.take(MAX_MENU_PINS)
            .orEmpty()

    private fun write(context: Context, key: String, pins: List<String>) {
        prefs(context).edit().putString(key, pins.joinToString(",")).apply()
    }

    var songPins by mutableStateOf(runCatching { read(Graph.app, KEY_SONG) }.getOrDefault(emptyList()))
        private set

    var playlistPins by mutableStateOf(runCatching { read(Graph.app, KEY_PLAYLIST) }.getOrDefault(emptyList()))
        private set

    fun toggleSong(context: Context, id: String) {
        when (val result = toggleMenuPin(songPins, id)) {
            is MenuPinResult.Updated -> {
                songPins = result.pins
                write(context, KEY_SONG, result.pins)
            }
            MenuPinResult.LimitReached -> {
                Toast.makeText(context, R.string.menu_pin_limit_reached, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun togglePlaylist(context: Context, id: String) {
        when (val result = toggleMenuPin(playlistPins, id)) {
            is MenuPinResult.Updated -> {
                playlistPins = result.pins
                write(context, KEY_PLAYLIST, result.pins)
            }
            MenuPinResult.LimitReached -> {
                Toast.makeText(context, R.string.menu_pin_limit_reached, Toast.LENGTH_SHORT).show()
            }
        }
    }
}

internal data class PinnableMenuItem(
    val id: String,
    val icon: ImageVector? = null,
    val label: String,
    val enabled: Boolean = true,
    val tint: Color? = null,
    val leading: (@Composable () -> Unit)? = null,
    val iconRes: Int = 0,
    val onClick: () -> Unit,
)

/**
 * 2x3 max pinned action grid styled to match QueueSheet's Shuffle / Repeat / Sleep timer boxes.
 * Long-press any box to unpin it back to the regular list below.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PinnedMenuGrid(
    items: List<PinnableMenuItem>,
    onUnpin: (String) -> Unit,
    horizontalPadding: Dp = 16.dp,
) {
    if (items.isEmpty()) return
    val haptic = LocalHapticFeedback.current
    val rows = items.take(MAX_MENU_PINS).chunked(3)
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
            .padding(horizontal = horizontalPadding, vertical = 10.dp),
    ) {
        rows.forEach { rowItems ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                rowItems.forEach { item ->
                    val alpha = if (item.enabled) 1f else 0.4f
                    val iconTint = (item.tint ?: AppText).copy(alpha = alpha)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .height(68.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(tone(0xFF2E2E2E))
                            .combinedClickable(
                                onClick = { if (item.enabled) item.onClick() },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onUnpin(item.id)
                                },
                            )
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                    ) {
                        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            when {
                                item.leading != null -> item.leading.invoke()
                                item.iconRes != 0 -> Icon(painterResource(item.iconRes), contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
                                item.icon != null -> Icon(item.icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(24.dp))
                            }
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(
                            text = item.label,
                            color = AppText.copy(alpha = alpha),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                repeat(3 - rowItems.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PinnableMenuRow(
    item: PinnableMenuItem,
    defaultIconTint: Color,
    horizontalPadding: Dp = 16.dp,
    rowHeight: Dp = 56.dp,
    onLongPressPin: (String) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val alpha = if (item.enabled) 1f else 0.4f
    val iconTint = (item.tint ?: defaultIconTint).copy(alpha = alpha)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHeight)
            .combinedClickable(
                onClick = { if (item.enabled) item.onClick() },
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongPressPin(item.id)
                },
            )
            .padding(horizontal = horizontalPadding),
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            when {
                item.leading != null -> Box(Modifier.alpha(alpha)) { item.leading.invoke() }
                item.iconRes != 0 -> Icon(painterResource(item.iconRes), contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
                item.icon != null -> Icon(item.icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(24.dp))
            }
        }
        Spacer(modifier = Modifier.width(16.dp))
        Text(item.label, color = AppText.copy(alpha = alpha), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
