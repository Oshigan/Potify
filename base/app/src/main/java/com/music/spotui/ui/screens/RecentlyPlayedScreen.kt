package com.music.spotui.ui.screens

import com.music.spotui.ui.components.wideClickable
import com.music.spotui.ui.theme.tone
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.AppMuted

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import app.myspoti.api.MediaKind
import app.myspoti.api.RecentEntry
import app.myspoti.api.RecentGroup
import app.myspoti.api.RecentItem
import app.myspoti.api.RecentSection
import app.myspoti.api.best
import app.myspoti.api.groupRecents
import app.myspoti.engine.R
import app.myspoti.host.android.MyspotiRuntime
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.countLabel
import com.music.spotui.ui.components.dayLabel
import com.music.spotui.ui.components.groupSubtitle
import com.music.spotui.ui.components.openContext
import com.music.spotui.ui.components.playUri

private val Background: Color get() = com.music.spotui.ui.theme.PageFill
private val Subtle: androidx.compose.ui.graphics.Color get() = AppMuted
/** The pill and chevron greys of Spotify's own page. */
private val ChipIdle: androidx.compose.ui.graphics.Color get() = tone(0xFF282828)
private val ChevronRing = Color(0xFF8A8A8A)

/** Rows per request: what the Web Player asks for its own list page. */
private const val PAGE = 50
private const val PAGE_TIMEOUT_MS = 8_000L
private const val MAX_EMPTY_FILTERED_PAGES = 2

/** The Liked Songs collection's uri, the row Spotify badges with a heart. */
private const val LIKED_URI = "spotify:collection:tracks"

/** The saved-episodes collection: a podcast context whose page is the app's own Episodes screen. */
private const val YOUR_EPISODES_URI = "spotify:collection:your-episodes"

/**
 * "Récents", from Spotify's own list for the account (see [app.myspoti.api.Recents]): the plays of
 * every device, grouped by context the way the official page groups them — one row per album,
 * playlist, artist or show, dated, with the plays behind an expand chevron.
 */
@Composable
fun RecentlyPlayedScreen(navController: NavController) {
    var entries by remember { mutableStateOf<List<RecentEntry>?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    // Spotify's list holds thousands of rows: the next pages load as the end comes into view.
    var nextOffset by remember { mutableStateOf<Int?>(null) }
    var loadingMore by remember { mutableStateOf(false) }
    var loadMoreError by remember { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableStateOf(0) }
    var emptyFilteredStreak by remember { mutableStateOf(0) }
    var podcasts by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    val listState = rememberLazyListState()
    val pageScope = rememberCoroutineScope()
    val podcastsShown = com.music.spotui.data.api.Features.PODCASTS
    val effectivePodcasts = podcasts && podcastsShown

    LaunchedEffect(Unit) {
        try {
            val page = withTimeout(PAGE_TIMEOUT_MS) { MyspotiRuntime.api.recents.recentEntries(0, PAGE) }
            entries = page.items
            nextOffset = if (page.items.isEmpty()) null else page.nextOffset
        } catch (e: TimeoutCancellationException) {
            failure = "Timed out"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e.message ?: e.toString()
        }
    }

    LaunchedEffect(effectivePodcasts) {
        emptyFilteredStreak = 0
    }

    fun loadNextPage() {
        val offset = nextOffset ?: return
        if (loadingMore || loadMoreError != null) return
        loadingMore = true
        loadMoreError = null
        val prevVisible = groupRecents(entries.orEmpty()).sumOf { s -> s.groups.count { it.music != effectivePodcasts } }
        pageScope.launch {
            try {
                val page = withTimeout(PAGE_TIMEOUT_MS) { MyspotiRuntime.api.recents.recentEntries(offset, PAGE) }
                val updated = entries.orEmpty() + page.items
                entries = updated
                nextOffset = if (page.items.isEmpty() || page.nextOffset == offset) null else page.nextOffset
                val nextVisible = groupRecents(updated).sumOf { s -> s.groups.count { it.music != effectivePodcasts } }
                emptyFilteredStreak = if (nextVisible > prevVisible) 0 else emptyFilteredStreak + 1
            } catch (e: TimeoutCancellationException) {
                loadMoreError = "Timed out"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loadMoreError = e.message ?: e.toString()
            } finally {
                loadingMore = false
            }
        }
    }

    val atEnd by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf false
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 3
        }
    }
    LaunchedEffect(atEnd, nextOffset, loadingMore, loadMoreError, emptyFilteredStreak, retryTick) {
        if (atEnd && nextOffset != null && !loadingMore && loadMoreError == null && emptyFilteredStreak < MAX_EMPTY_FILTERED_PAGES) {
            loadNextPage()
        }
    }

    // Grouping runs on the raw rows, then the pill drops what the tab does not show: a heading
    // whose rows are all gone disappears with them.
    val sections = remember(entries, effectivePodcasts) {
        groupRecents(entries.orEmpty()).mapNotNull { section ->
            val groups = section.groups.filter { it.music != effectivePodcasts }
            if (groups.isEmpty()) null else RecentSection(section.dayMs, groups)
        }
    }

    Column(Modifier.fillMaxSize().background(Background).statusBarsPadding()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 8.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.accessibility_navigate_back),
                tint = AppText,
                modifier = Modifier.wideClickable(horizontal = 8.dp, vertical = 10.dp) { navController.popBackStack() }
                    .size(40.dp).padding(8.dp),
            )
            Text(
                stringResource(R.string.recents_title),
                fontWeight = FontWeight.Bold, color = AppText, fontSize = 24.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp),
            )
        }
        if (podcastsShown) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Pill(stringResource(R.string.recents_filter_music), selected = !podcasts) { podcasts = false }
                Pill(stringResource(R.string.recents_filter_podcasts), selected = podcasts) { podcasts = true }
            }
        }
        when {
            entries == null && failure != null -> Text(
                stringResource(R.string.recently_played_failed, failure.orEmpty()),
                color = Subtle, fontSize = 14.sp, modifier = Modifier.padding(20.dp),
            )
            entries == null -> com.music.spotui.ui.components.SkeletonList(count = 9)
            sections.isEmpty() -> Text(
                stringResource(R.string.recently_played_empty),
                color = Subtle, fontSize = 14.sp, modifier = Modifier.padding(20.dp),
            )
            else -> LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = com.music.spotui.ui.components.bottomBarsSpace()),
            ) {
                sections.forEach { section ->
                    item(key = "day:${section.dayMs}") { DayHeader(section.dayMs) }
                    section.groups.forEach { group ->
                        val key = group.context.uri
                        val rowKey = "${section.dayMs}:${if (group.saved) "s" else "p"}:$key"
                        item(key = "row:$rowKey") {
                            GroupRow(
                                modifier = Modifier.animateItem(),
                                group = group,
                                expanded = rowKey in expanded,
                                onToggle = {
                                    expanded = if (rowKey in expanded) expanded - rowKey else expanded + rowKey
                                },
                                onOpen = { openContext(group.context, navController) },
                            )
                        }
                        if (rowKey in expanded) {
                            itemsIndexed(
                                group.plays,
                                key = { index, play -> "play:$rowKey:$index:${play.uri}" },
                            ) { _, play ->
                                // Unfolded plays fade in and push the rows below down, as in the official app.
                                PlayRow(play, Modifier.animateItem()) {
                                    SongPlayer.playSong(playUri(play), contextUri = group.context.uri)
                                }
                            }
                        }
                    }
                }
                if ((nextOffset != null && emptyFilteredStreak < MAX_EMPTY_FILTERED_PAGES) || loadMoreError != null || loadingMore) {
                    item(key = "recents-footer") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            androidx.compose.animation.AnimatedVisibility(
                                visible = loadingMore,
                                enter = fadeIn(tween(180)),
                                exit = fadeOut(tween(160)),
                            ) {
                                CircularProgressIndicator(
                                    color = com.music.spotui.ui.theme.AppAccent,
                                    trackColor = AppText.copy(alpha = 0.14f),
                                    strokeWidth = 2.5.dp,
                                    strokeCap = StrokeCap.Round,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            androidx.compose.animation.AnimatedVisibility(
                                visible = !loadingMore && loadMoreError != null && nextOffset != null,
                                enter = fadeIn(tween(180)),
                                exit = fadeOut(tween(140)),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            loadMoreError = null
                                            emptyFilteredStreak = 0
                                            retryTick++
                                        },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(loadMoreError.orEmpty(), color = Subtle, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        stringResource(R.string.retry_button),
                                        color = com.music.spotui.ui.theme.AppAccent,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayHeader(dayMs: Long?) {
    Text(
        dayLabel(dayMs),
        color = AppText, fontSize = 18.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp),
    )
}

@Composable
private fun Pill(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50))
            .background(if (selected) AppText else ChipIdle)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            label,
            color = if (selected) Color.Black else AppText,
            fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1,
        )
    }
}

/**
 * One context of the list: its cover, its count, its type and creators, and the round chevron
 * that expands it in place. The row itself opens the context, as in the official app.
 */
@Composable
private fun GroupRow(group: RecentGroup, expanded: Boolean, onToggle: () -> Unit, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val artist = group.context.kind == MediaKind.ARTIST
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, label = "recentChevron")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().clickable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        RecentCover(group, 56.dp)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            // A context the server could not name (a withdrawn album) still reads: its count is
            // the only thing left to title the row with, and Spotify then drops the subtitle
            // line instead of repeating the count there.
            val count = countLabel(group.count, group.saved)
            Text(
                group.context.title.ifBlank { count },
                color = AppText, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (group.context.title.isNotBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (group.saved) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = com.music.spotui.ui.theme.AppAccent,
                            modifier = Modifier.padding(end = 5.dp).size(14.dp),
                        )
                    }
                    Text(
                        groupSubtitle(group),
                        color = Subtle, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Box(
            Modifier.padding(start = 8.dp).size(28.dp).clip(CircleShape)
                .border(1.dp, ChevronRing, CircleShape)
                .clickable(onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = stringResource(
                    if (expanded) R.string.recents_collapse else R.string.recents_expand,
                ),
                tint = AppText,
                modifier = Modifier.size(18.dp).rotate(rotation),
            )
        }
    }
}

/** A play of an expanded context: tapping it plays that track with the context as its queue. */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun PlayRow(item: RecentItem, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick)
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
    ) {
        GlideImage(
            model = item.images.best(300)?.url.orEmpty(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(3.dp)),
        )
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(item.title, color = AppText, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            item.subtitle?.let {
                Text(it, color = Subtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * The context's artwork. Artists are round, everything else is a square with rounded corners.
 * When songs were added ([RecentGroup.saved]), renders Spotify's stacked song covers with the
 * small playlist/Liked Songs badge overlapping the bottom-left corner.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun RecentCover(group: RecentGroup, size: Dp) {
    val context = group.context
    val isLiked = context.uri == LIKED_URI || context.kind == MediaKind.COLLECTION
    val stackedCovers = if (group.saved) {
        group.plays.mapNotNull { it.images.best(240)?.url?.takeIf(String::isNotBlank) }.distinct().take(3)
    } else emptyList()

    if (group.saved && stackedCovers.isNotEmpty()) {
        val frontSize = size - 6.dp
        Box(Modifier.size(size)) {
            // Back peeking card(s), right-shifted like Spotify's "songs added" stack.
            if (stackedCovers.size >= 3) {
                GlideImage(
                    model = stackedCovers[2],
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 6.dp)
                        .size(frontSize - 8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(tone(0xFF2B2B2B)),
                )
            }
            if (stackedCovers.size >= 2) {
                GlideImage(
                    model = stackedCovers[1],
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 4.dp, end = if (stackedCovers.size >= 3) 2.dp else 0.dp)
                        .size(frontSize - 4.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .border(1.dp, Background, RoundedCornerShape(6.dp))
                        .background(tone(0xFF333333)),
                )
            }
            // Main front cover of the most recently added song.
            GlideImage(
                model = stackedCovers[0],
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 4.dp, top = 1.dp)
                    .size(frontSize - 2.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(6.dp)),
            )
            // Small playlist / Liked Songs badge overlapping the bottom-left corner (actual cover artwork).
            val badgeUrl = context.images.best(160)?.url?.takeIf(String::isNotBlank)
                ?: if (isLiked) com.music.spotui.data.api.Api.LIKED_COVER else ""
            if (badgeUrl.isNotBlank()) {
                GlideImage(
                    model = badgeUrl,
                    contentDescription = if (isLiked) stringResource(R.string.collection_liked_songs_title) else null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .size(23.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Background)
                        .padding(1.5.dp)
                        .clip(RoundedCornerShape(5.dp)),
                )
            }
        }
        return
    }

    val coverUrl = context.images.best(300)?.url?.takeIf(String::isNotBlank)
        ?: if (isLiked) com.music.spotui.data.api.Api.LIKED_COVER else ""
    Box(Modifier.size(size)) {
        GlideImage(
            model = coverUrl,
            contentDescription = if (isLiked) stringResource(R.string.collection_liked_songs_title) else null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(
                if (context.kind == MediaKind.ARTIST) CircleShape else RoundedCornerShape(4.dp),
            ),
        )
    }
}
