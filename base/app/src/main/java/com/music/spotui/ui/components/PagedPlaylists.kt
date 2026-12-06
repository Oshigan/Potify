package com.music.spotui.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.ui.unit.dp
import com.music.spotui.data.api.EditablePlaylist
import com.music.spotui.data.api.EditablePlaylists
import com.music.spotui.ui.theme.AppAccent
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
