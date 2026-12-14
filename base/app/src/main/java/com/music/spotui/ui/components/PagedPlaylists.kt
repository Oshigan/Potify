package com.music.spotui.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import com.music.spotui.data.api.EditablePlaylist
import com.music.spotui.data.api.EditablePlaylists
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.tone
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Shared scroll-paged state for "Add to playlist" sheets: starts with the cached first page (if any),
 * refreshes page 0 (`PAGE_SIZE = 20`), and loads subsequent pages only as the user scrolls near the end
 * or filters with a non-empty search query.
 */
@Stable
internal class PagedPlaylistsState(
    initial: List<EditablePlaylist>?,
) {
    var items by mutableStateOf(initial)
    var nextOffset by mutableStateOf<Int?>(null)
    var loadingMore by mutableStateOf(false)
    var hasMore by mutableStateOf(false)
}

@Composable
internal fun rememberPagedPlaylists(
    folderUri: String? = null,
    flat: Boolean = false,
    listState: LazyListState,
    query: String = "",
    exclude: (EditablePlaylist) -> Boolean = { false },
): Pair<PagedPlaylistsState, List<EditablePlaylist>> {
    val state = remember(folderUri, flat) {
        val cached = if (flat) EditablePlaylists.cachedWithCovers() else EditablePlaylists.cachedLevel(folderUri)
        PagedPlaylistsState(cached)
    }
    val scope = rememberCoroutineScope()

    LaunchedEffect(folderUri, flat) {
        val page0 = EditablePlaylists.loadPage(folderUri = folderUri, flat = flat, offset = 0)
        if (page0.items.isNotEmpty() || state.items == null) {
            state.items = page0.items
        }
        state.nextOffset = page0.nextOffset
        state.hasMore = page0.hasMore
    }

    fun loadNextPage() {
        val cursor = state.nextOffset ?: return
        if (state.loadingMore) return
        state.loadingMore = true
        scope.launch {
            try {
                val page = EditablePlaylists.loadPage(folderUri = folderUri, flat = flat, offset = cursor)
                val existing = state.items.orEmpty()
                val seen = existing.mapTo(HashSet()) { it.folderUri ?: it.id }
                state.items = existing + page.items.filter { seen.add(it.folderUri ?: it.id) }
                state.nextOffset = page.nextOffset
                state.hasMore = page.hasMore
            } finally {
                state.loadingMore = false
            }
        }
    }

    LaunchedEffect(listState, folderUri, flat, state.hasMore) {
        if (!state.hasMore) return@LaunchedEffect
        snapshotFlow {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            lastVisible >= (info.totalItemsCount - 5).coerceAtLeast(0)
        }.distinctUntilChanged().collect { nearEnd ->
            if (nearEnd && state.hasMore) loadNextPage()
        }
    }

    val shown = remember(state.items, query) {
        state.items.orEmpty().filter { !exclude(it) && matchesFind(query, it.name) }
    }

    // When searching with very few loaded matches, fetch the next page incrementally so search finds it.
    LaunchedEffect(query, shown.size, state.nextOffset, state.loadingMore) {
        if (query.isNotBlank() && shown.size < 5 && state.hasMore && !state.loadingMore) {
            loadNextPage()
        }
    }

    return state to shown
}

@Composable
internal fun PagingFooter(visible: Boolean) {
    if (!visible) return
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
    ) {
        CircularProgressIndicator(color = AppAccent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
    }
}

/** Smooth sweeping shimmer skeleton matching playlist picker rows while playlists load. */
@Composable
internal fun PlaylistPickerSkeleton(rows: Int = 5) {
    val transition = rememberInfiniteTransition(label = "playlistPickerShimmer")
    val sweep by transition.animateFloat(
        initialValue = -220f,
        targetValue = 760f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmerX",
    )
    val base = tone(0xFF282828)
    val hi = tone(0xFF3A3A3A)
    val brush = Brush.linearGradient(
        colors = listOf(base, hi, base),
        start = Offset(sweep, 0f),
        end = Offset(sweep + 260f, 120f),
    )
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp)) {
        repeat(rows) { i ->
            val titleWidth = if (i % 2 == 0) 0.56f else 0.42f
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                Box(Modifier.size(50.dp).clip(RoundedCornerShape(6.dp)).background(brush))
                Column(Modifier.weight(1f).padding(start = 14.dp, end = 12.dp)) {
                    Box(Modifier.fillMaxWidth(titleWidth).height(14.dp).clip(RoundedCornerShape(4.dp)).background(brush))
                    Spacer(Modifier.height(7.dp))
                    Box(Modifier.fillMaxWidth(0.28f).height(11.dp).clip(RoundedCornerShape(4.dp)).background(brush))
                }
                Box(Modifier.size(22.dp).clip(CircleShape).background(brush))
            }
        }
    }
}
