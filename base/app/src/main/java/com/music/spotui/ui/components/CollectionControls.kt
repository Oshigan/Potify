package com.music.spotui.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone
import java.text.Collator

internal val CollectionUnfoldIn = expandVertically(tween(280, easing = FastOutSlowInEasing)) +
    fadeIn(tween(220, delayMillis = 60))

internal val CollectionFoldOut = shrinkVertically(tween(220)) +
    fadeOut(tween(120))

/**
 * Swipe-down pull connection at the top of a local collection (Cached / Downloads)
 * that reveals the in-list search field, matching playlist and Liked Songs pages.
 */
internal class CollectionExtrasReveal : NestedScrollConnection {
    var enabled = false
    var onReveal: () -> Unit = {}
    private var swallowing = false

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
        if (enabled && !swallowing) {
            swallowing = true
            onReveal()
        }
        return if (swallowing) available else Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (!swallowing) return Velocity.Zero
        swallowing = false
        return available
    }
}

private val collectionCollator = ThreadLocal.withInitial {
    Collator.getInstance().apply { strength = Collator.PRIMARY }
}

internal fun compareCollectionText(a: String, b: String): Int = collectionCollator.get().compare(a, b)

internal enum class CollectionSort(val label: Int) {
    ADDED(R.string.track_sort_added),
    TITLE(R.string.track_sort_title),
    ARTIST(R.string.track_sort_artist),
    SIZE(R.string.track_sort_size),
}

internal data class CollectionSortOrder(
    val sort: CollectionSort = CollectionSort.ADDED,
    val reversed: Boolean = false,
) {
    val isDefault get() = sort == CollectionSort.ADDED && !reversed
}

@Composable
internal fun CollectionSortButton(
    order: CollectionSortOrder,
    onOrder: (CollectionSortOrder) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Icon(
            painter = painterResource(R.drawable.ic_playlist_sort),
            contentDescription = stringResource(R.string.filter_and_sort_sort_section_title),
            tint = if (order.isDefault) AppText.copy(alpha = 0.8f) else AppAccent,
            modifier = Modifier
                .size(MinTouch)
                .pressable(0.9f) { open = true }
                .wrapContentSize()
                .size(24.dp),
        )
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = tone(0xFF1F1F1F),
        ) {
            Text(
                stringResource(R.string.filter_and_sort_sort_section_title),
                color = AppMuted,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            CollectionSort.entries.forEach { option ->
                val selected = option == order.sort
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(option.label),
                            color = if (selected) AppAccent else AppText,
                        )
                    },
                    trailingIcon = if (selected) {
                        {
                            Icon(
                                if (order.reversed) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                                contentDescription = null,
                                tint = AppAccent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else null,
                    onClick = {
                        open = false
                        onOrder(
                            if (selected) order.copy(reversed = !order.reversed)
                            else CollectionSortOrder(option),
                        )
                    },
                )
            }
        }
    }
}
