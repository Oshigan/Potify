package com.music.spotui.radio.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.bumptech.glide.integration.compose.placeholder
import com.music.spotui.radio.RADIO_REGIONS
import com.music.spotui.radio.RadioFavoritesStore
import com.music.spotui.radio.RadioPlayer
import com.music.spotui.radio.RadioStation
import com.music.spotui.radio.radioRegionByCode
import com.music.spotui.ui.components.CollectionExtrasReveal
import com.music.spotui.ui.components.CollectionFoldOut
import com.music.spotui.ui.components.CollectionUnfoldIn
import com.music.spotui.ui.components.FindInListField
import com.music.spotui.ui.components.LookSheet
import com.music.spotui.ui.components.SkeletonList
import com.music.spotui.ui.components.pressable
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.headerTint

/**
 * The Live Radio screen: search the radio-browser.info directory, browse a handful of popular
 * genres, and keep favorites (see [LiveRadioState]). Deliberately its own small screen rather than
 * reusing Library's list/grid machinery — stations have no album, no artist, no duration, so little
 * of that machinery would apply.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun LiveRadioScreen(navController: NavController) {
    val state = rememberLiveRadioState()
    val favorites = RadioFavoritesStore.list()
    val listState = rememberLazyListState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    // "Move": a handle on each favorite, to put them in another order (again: done), as on a playlist.
    var moving by remember { mutableStateOf(false) }
    var showRegionSheet by remember { mutableStateOf(false) }
    var extrasShown by remember { mutableStateOf(false) }
    var searchFocused by remember { mutableStateOf(false) }
    val revealPull = remember { CollectionExtrasReveal() }
    revealPull.enabled = !extrasShown && state.query.isEmpty()
    revealPull.onReveal = { extrasShown = true }
    val selectedRegion = radioRegionByCode(state.region)
    val reordering = moving && favorites.size > 1 && state.browsing
    val drag = rememberRadioFavoriteDrag(listState) { "fav-$it" }
    drag.ids = favorites.map { it.stationUuid }
    LaunchedEffect(favorites, reordering) { drag.settle() }
    val shownFavorites = drag.order?.takeIf { reordering }?.mapNotNull { id -> favorites.firstOrNull { it.stationUuid == id } } ?: favorites

    Box(Modifier.fillMaxSize().background(com.music.spotui.ui.theme.PageFill)) {
        PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = { state.refresh() }, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().nestedScroll(revealPull), state = listState, contentPadding = androidx.compose.foundation.layout.PaddingValues(
            bottom = com.music.spotui.ui.components.bottomBarsSpace())) {
            item {
                Column(
                    Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(headerTint(Color(0xFF0B4033), 0f), com.music.spotui.ui.theme.PageFade)))
                        .statusBarsPadding().padding(horizontal = 16.dp),
                ) {
                    Spacer(Modifier.height(64.dp))
                    Text(stringResource(R.string.live_radio_title), color = AppText, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.live_radio_subtitle), color = AppMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                    Spacer(Modifier.height(14.dp))
                    AnimatedVisibility(
                        visible = extrasShown || state.query.isNotEmpty() || searchFocused,
                        enter = CollectionUnfoldIn,
                        exit = CollectionFoldOut,
                    ) {
                        FindInListField(
                            query = state.query,
                            onQuery = { state.query = it },
                            hint = stringResource(R.string.live_radio_search_hint),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                            onFocused = { searchFocused = it },
                        )
                    }
                    ShuffleButton(RadioPlayer.shuffling.value) {
                        scope.launch { announceShuffle(context, RadioPlayer.shuffle()) }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }

            if (favorites.isNotEmpty() && state.browsing) {
                item(key = "fav-header") {
                    Column(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(end = 4.dp)) {
                            Box(Modifier.weight(1f)) { SectionTitle(stringResource(R.string.live_radio_favorites)) }
                            if (favorites.size > 1) Icon(
                                Icons.Default.DragHandle,
                                contentDescription = stringResource(if (moving) R.string.done else R.string.edit_playlist_items_move_chip),
                                tint = if (moving) AppAccent else AppText.copy(alpha = 0.8f),
                                modifier = Modifier.size(com.music.spotui.ui.components.MinTouch).pressable(0.9f) { moving = !moving }.wrapContentSize().size(26.dp),
                            )
                        }
                        AnimatedVisibility(visible = reordering) {
                            Text(
                                stringResource(R.string.live_radio_reorder_hint),
                                color = AppMuted,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
                itemsIndexed(shownFavorites, key = { _, s -> "fav-${s.stationUuid}" }) { _, s ->
                    StationRow(
                        s,
                        rowModifier = movableFavorite(drag, s.stationUuid, com.music.spotui.ui.theme.tone(0xFF2A2A2A)),
                        handle = if (reordering) drag.handle(s.stationUuid) else null,
                    )
                }
                item { Spacer(Modifier.height(8.dp)) }
            }

            item(key = "filter-chips") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    val regionOn = state.region.isNotBlank()
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (regionOn) AppAccent else com.music.spotui.ui.theme.tone(0xFF2A2A2A))
                            .pressable(0.95f) { showRegionSheet = true }
                            .padding(start = 14.dp, end = 10.dp, top = 7.dp, bottom = 7.dp),
                    ) {
                        Text(
                            if (regionOn) selectedRegion.label else stringResource(R.string.live_radio_region),
                            color = if (regionOn) Color.Black else AppText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                        Icon(
                            Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = if (regionOn) Color.Black else AppText,
                            modifier = Modifier.size(16.dp).padding(start = 2.dp),
                        )
                    }
                    for (g in state.genres) {
                        val on = g == state.genre
                        Text(
                            g.replaceFirstChar { it.uppercase() },
                            color = if (on) Color.Black else AppText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (on) AppAccent else com.music.spotui.ui.theme.tone(0xFF2A2A2A))
                                .pressable(0.95f) { state.pick(g) }
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                        )
                    }
                }
            }

            item(key = "section-title") {
                val regionLabel = selectedRegion.label.takeIf { state.region.isNotBlank() }
                val genreLabel = state.genre.takeIf { it.isNotBlank() }?.replaceFirstChar { it.uppercase() }
                SectionTitle(
                    when {
                        state.query.isNotBlank() -> stringResource(R.string.live_radio_search_results)
                        genreLabel != null && regionLabel != null -> "$genreLabel · $regionLabel"
                        genreLabel != null -> genreLabel
                        regionLabel != null -> regionLabel
                        else -> stringResource(R.string.live_radio_popular)
                    },
                )
            }

            // Said even over the curated picks: what follows them is missing.
            if (state.error) item(key = "error") {
                Text(stringResource(R.string.live_radio_error), color = AppMuted, fontSize = 14.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 16.dp))
            }
            val results = state.results
            when {
                results == null && !state.error -> item(key = "loading-skeleton") {
                    SkeletonList(count = 7, modifier = Modifier.animateItem())
                }
                results?.isEmpty() == true && !state.error && state.unplayable == 0 -> item(key = "empty") {
                    Text(stringResource(R.string.live_radio_no_results), color = AppMuted, fontSize = 14.sp,
                        modifier = Modifier.fillMaxWidth().padding(32.dp).animateItem(), textAlign = TextAlign.Center)
                }
                else -> itemsIndexed(results.orEmpty(), key = { _, s -> s.stationUuid }) { _, s ->
                    StationRow(s, rowModifier = Modifier.animateItem())
                }
            }
            if (state.unplayable > 0) item {
                Text(pluralStringResource(R.plurals.lib_radio_unplayable, state.unplayable, state.unplayable), color = AppMuted,
                    fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 16.dp))
            }
        }
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.statusBarsPadding().padding(12.dp).size(40.dp).clip(CircleShape)
                .background(AppBackground.copy(alpha = 0.4f)).pressable { navController.navigateUp() },
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.accessibility_navigate_back), tint = AppText)
        }
    }

    if (showRegionSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        LookSheet(
            onDismissRequest = { showRegionSheet = false },
            sheetState = sheetState,
            containerColor = com.music.spotui.ui.theme.tone(0xFF1F1F1F),
        ) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)) {
                Text(
                    stringResource(R.string.live_radio_region_title),
                    color = AppText,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    items(RADIO_REGIONS, key = { it.code.ifEmpty { "ALL" } }) { region ->
                        val selected = region.code == state.region
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    state.pickRegion(region.code)
                                    showRegionSheet = false
                                }
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                        ) {
                            Text(
                                if (region.code.isBlank()) stringResource(R.string.live_radio_region_all) else region.label,
                                color = if (selected) AppAccent else AppText,
                                fontSize = 15.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.weight(1f),
                            )
                            if (selected) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = AppAccent, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The pill under the search field: plays a random station of the whole directory; a spinner while one is looked for. */
@Composable
private fun ShuffleButton(busy: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth().height(44.dp)
            .clip(RoundedCornerShape(50))
            .background(AppAccent)
            .pressable(0.97f) { if (!busy) onClick() }.padding(horizontal = 16.dp),
    ) {
        if (busy) CircularProgressIndicator(
            Modifier.size(18.dp),
            color = Color.Black,
            trackColor = Color.Black.copy(alpha = 0.2f),
            strokeWidth = 2.2.dp,
            strokeCap = StrokeCap.Round,
        )
        else Icon(painterResource(R.drawable.ic_shuffle), null, tint = Color.Black, modifier = Modifier.size(20.dp))
        Text(stringResource(R.string.live_radio_shuffle), color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = AppText, fontSize = 17.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun StationRow(station: RadioStation, rowModifier: Modifier = Modifier, handle: Modifier? = null) {
    // The station currently loaded in LocalPlayer (playing or paused on), by its synthetic song
    // id — the same signal the mini player, full player and notification already show.
    val currentId by com.music.spotui.di.Graph.currentSongState.songId
    val current = currentId == RadioPlayer.songIdFor(station)
    // Bars only while it is actually playing (not merely loaded/paused), same as any other row.
    val playing = current && com.music.spotui.di.Graph.currentSongState.playingState.value
    val fav = RadioFavoritesStore.favorites.containsKey(station.stationUuid)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = rowModifier.fillMaxWidth().pressable(0.97f) { RadioPlayer.play(station) }
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Box(Modifier.size(48.dp)) {
            GlideImage(
                model = station.favicon, contentDescription = null, contentScale = ContentScale.Crop,
                loading = placeholder(R.drawable.live_radio_cover), failure = placeholder(R.drawable.live_radio_cover),
                modifier = Modifier.matchParentSize().clip(RoundedCornerShape(4.dp)),
            )
            // The same three dancing bars a playing song shows over its cover elsewhere in the app.
            if (playing) com.music.spotui.ui.components.PlayingBars(Modifier.align(Alignment.Center))
        }
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(station.name, color = if (current) AppAccent else AppText, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val subtitle = stationSubtitle(station)
            if (subtitle.isNotBlank()) Text(subtitle, color = AppMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (handle != null) Icon(
            Icons.Default.DragHandle,
            contentDescription = stringResource(R.string.edit_playlist_items_move_chip),
            tint = AppText.copy(alpha = 0.7f),
            modifier = handle.size(28.dp),
        ) else Icon(
            painterResource(if (fav) R.drawable.ic_radio_heart_filled else R.drawable.ic_radio_heart),
            contentDescription = stringResource(if (fav) R.string.live_radio_unfavorite else R.string.live_radio_favorite),
            tint = if (fav) AppAccent else AppText,
            modifier = Modifier.size(24.dp).pressable(0.9f) { RadioFavoritesStore.toggle(station) },
        )
    }
}
