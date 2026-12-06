package com.music.spotui.ui.screens

import com.music.spotui.ui.theme.tone
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppAccent

import com.music.spotui.ui.components.SkeletonKind
import com.music.spotui.ui.components.pressable

import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.border
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Share
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.lerp
import com.music.spotui.di.SongPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.platform.LocalContext
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Extension
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.bumptech.glide.integration.compose.placeholder
import app.myspoti.engine.R
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.HomeFeedModel
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.homeShortcuts
import com.music.spotui.data.entity.withoutDj
import com.music.spotui.data.entity.withoutPodcastShows
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.ui.components.Loader
import com.music.spotui.ui.components.onHomeItemClick
import com.music.spotui.ui.components.prefetchHomeItem
import com.music.spotui.ui.components.prefetchHomeShortcuts
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.theme.GridBackground
import com.music.spotui.ui.viewmodel.HomeViewModel


@RequiresApi(Build.VERSION_CODES.O)
@Composable
fun HomeScreen(navController: NavController){

    val homeViewModel : HomeViewModel = viewModel()
    // An old feed is read again when Home shows again (see HomeViewModel.refreshIfStale).
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { homeViewModel.refreshIfStale() }
    val home by homeViewModel.home.collectAsState()

    Surface(
        color = com.music.spotui.ui.theme.PageFill,
        modifier = Modifier
            .fillMaxSize()
            .background(com.music.spotui.ui.theme.PageFill)
    ) {
        val feed = (home as? Response.Success)?.data
        val hasFeed = feed != null && feed.sections.isNotEmpty()
        // The feed fades in over the placeholder instead of replacing it in one frame.
        com.music.spotui.ui.components.LoadedFade(!hasFeed) { waiting ->
        when {
            // Preferred: the real personalized Spotify home feed.
            !waiting && feed != null -> {
                HomeFeedContent(navController, feed, homeViewModel.facet.value) { homeViewModel.selectFacet(it) }
            }

            // No feed to show (loading, empty chip, error): keep the chips on screen
            // so the user can always switch back to "Tout".
            else -> androidx.compose.foundation.layout.Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
                HomeHeaderRow(navController, homeViewModel.facet.value) { homeViewModel.selectFacet(it) }
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when {
                        // Fading out as the feed fades in: still the placeholder.
                        home is Response.Loading || hasFeed -> Loader(SkeletonKind.Home)
                        else -> androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = if (home is Response.Error) stringResource(R.string.home_error) else stringResource(R.string.home_empty),
                                color = AppText,
                                textAlign = TextAlign.Center,
                            )
                            if (home is Response.Error) androidx.compose.material3.TextButton(onClick = { homeViewModel.retry() }) {
                                Text(stringResource(R.string.home_retry), color = AppAccent)
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.O)
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun HomeFeedContent(navController: NavController, feed: HomeFeedModel, facet: String = "", onFacet: (String) -> Unit = {}) {
    // Mirror open.spotify.com exactly: sections render in the order the feed
    // returns them. The 2-column "shortcuts" grid is only used for the UNTITLED
    // section the web home starts with — if the feed leads with a titled section
    // ("Jump back in", "Made For …"), it renders as a titled carousel first,
    // not force-squeezed into the grid.
    // With podcasts off, their shows and episodes leave the feed (and a section left empty goes).
    // Kept between recompositions: a new list for every one of them would restart the rows below.
    val hideDj = com.music.spotui.data.preferences.HideDjPref.hidden
    val audiobooksShown = !com.music.spotui.data.preferences.HideAudiobooksPref.on
    val podcastsShown = com.music.spotui.data.api.Features.PODCASTS
    androidx.compose.runtime.LaunchedEffect(podcastsShown, audiobooksShown, facet) {
        val parent = com.music.spotui.data.entity.HomeSubChips.parentOf(facet) ?: facet
        if ((!podcastsShown && parent == "podcasts-chip") || (!audiobooksShown && parent == "audiobooks-chip")) {
            onFacet("")
        }
    }
    val sections = remember(feed, hideDj, podcastsShown, audiobooksShown) {
        val all = feed.sections.withoutPodcastShows()
        if (hideDj && feed.provider == "spotify") all.withoutDj() else all
    }
        val untitled = remember(sections) {
            sections.takeWhile { it.title.isBlank() && it.headerTitle.isBlank() && it.headerImageUrl.isBlank() }
        }
        val gridItems = remember(untitled) { untitled.flatMap { it.items }.takeIf { it.isNotEmpty() } }
        val carousels = remember(sections, untitled) { sections.drop(untitled.size) }
        val carouselKeys = remember(carousels) {
            uniqueKeys(carousels.map { it.sectionUri.ifBlank { it.title + "|" + it.headerTitle + "|" + it.subtitle } })
        }
        // Liked Songs leads the shortcuts when Spotify's grid does not carry it.
        val likedName = stringResource(R.string.collection_liked_songs_title)
        val shortcuts = remember(gridItems, sections, facet, likedName) { homeShortcuts(gridItems, sections.isEmpty(), facet, likedName) }
    // The shortcuts at the top load in the background, ready before a tap.
    androidx.compose.runtime.LaunchedEffect(shortcuts) { prefetchHomeShortcuts(shortcuts) }

    // Re-tapping the Home tab while on Home scrolls this list back to its top (official
    // behaviour): an animation over the existing items, so nothing is fetched again.
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    androidx.compose.runtime.LaunchedEffect(Unit) {
        com.music.spotui.ui.navigation.TabReselect.home.collect {
            if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0) {
                listState.animateScrollToItem(0)
            }
        }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(bottom = com.music.spotui.ui.components.bottomBarsSpace()),
        modifier = Modifier
            .fillMaxSize()
            .background(com.music.spotui.ui.theme.PageFill)
    ) {
        // Sticky filter row: content scrolls underneath it, like the official app.
        stickyHeader {
            // Fade (not a solid band): opaque under the status bar, transparent at the bottom.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0f to Color(AppBackground.toArgb()),
                            0.55f to Color(AppBackground.toArgb()).copy(alpha = 0.85f),
                            1f to Color.Transparent,
                        )
                    )
                    .statusBarsPadding()
                    .padding(bottom = 10.dp)
            ) {
                HomeHeaderRow(navController, facet, feed.facets, onFacet)
            }
        }
        shortcuts?.let { tiles ->
            item {
                HomeShortcutGrid(navController, tiles)
            }
        }
        items(carousels.size, key = { carouselKeys[it] }) { i ->
            HomeFeedSection(navController, carousels[i])
        }
        // Sections from extensions (home.sections), after Spotify's own, each under its extension's name.
        item { com.music.spotui.extensions.ExtensionBlocks(app.myspoti.extensions.Hook.HOME, app.myspoti.extensions.Surface.HOME, "{}") }
    }
}

/** Spotify-style top row: profile avatar on the left (opens Settings, like the
 *  official app's profile drawer), then the filter pills — one single row. */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun HomeHeaderRow(navController: NavController, facet: String, facets: List<com.music.spotui.data.entity.HomeFacet> = emptyList(), onFacet: (String) -> Unit) {
    var showProfile by remember { androidx.compose.runtime.mutableStateOf(false) }
    if (showProfile) ProfileSheet(onOpen = { route -> showProfile = false; navController.navigate(route) }) { showProfile = false }
    val sidebar = com.music.spotui.ui.components.LocalSidebarController.current
    val context = androidx.compose.ui.platform.LocalContext.current
    remember { com.music.spotui.data.api.ProfileCache.seed(context); true }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        com.music.spotui.data.api.ProfileCache.ensure(context)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        // The row's 10 dp above and below sit in each child instead, so the avatar's tap area
        // takes them in (and the margin up to the separator) without moving anything.
        modifier = Modifier.fillMaxWidth(),
    ) {
        val avatarUrl = com.music.spotui.data.api.ProfileCache.imageUrl
        val profileName = com.music.spotui.data.api.ProfileCache.name
        Box(
            modifier = Modifier
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    if (sidebar != null) sidebar.open() else showProfile = true
                }
                .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        ) {
            com.music.spotui.ui.components.ProfileAvatar(
                url = avatarUrl,
                name = profileName,
                size = 34.dp,
                fallbackColor = Color(0xFFE8622C),
            )
        }
        // Scrolls sideways if the pills don't fit, like Spotify's.
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(androidx.compose.foundation.rememberScrollState())
                .padding(start = 6.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        ) {
            // Spotify's home chips. Once one is picked, as in Spotify: a close chip, the picked one,
            // and joined to it the chips it opens (Following: only what the user follows).
            val labels = mapOf(
                "music-chip" to stringResource(R.string.recents_content_filter_music),
                "podcasts-chip" to stringResource(R.string.ad_category_title_podcasts),
                "audiobooks-chip" to stringResource(R.string.audiobooks_title),
            )
            if (facet.isEmpty()) {
                HomePill(stringResource(R.string.filter_chip_all_label), selected = true) {}
                HomePill(labels.getValue("music-chip")) { onFacet("music-chip") }
                if (com.music.spotui.data.api.Features.PODCASTS) {
                    HomePill(labels.getValue("podcasts-chip")) { onFacet("podcasts-chip") }
                }
                if (!com.music.spotui.data.preferences.HideAudiobooksPref.on) {
                    HomePill(labels.getValue("audiobooks-chip")) { onFacet("audiobooks-chip") }
                }
            } else {
                val parent = com.music.spotui.data.entity.HomeSubChips.parentOf(facet) ?: facet
                val subs = com.music.spotui.data.entity.HomeSubChips.byParent[parent].orEmpty()
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.clip(CircleShape).background(tone(0xFF2A2A2A)).clickable { onFacet("") }.padding(8.dp),
                ) {
                    Icon(androidx.compose.material.icons.Icons.Filled.Close, contentDescription = stringResource(R.string.filter_chip_all_label),
                        tint = AppText, modifier = Modifier.size(18.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    HomePill(labels[parent].orEmpty(), selected = true, shape = if (subs.isEmpty()) RoundedCornerShape(50) else JoinedStart) { onFacet(parent) }
                    subs.forEachIndexed { i, (id, label) ->
                        val shown = remember(id) { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
                        androidx.compose.animation.AnimatedVisibility(
                            visibleState = shown,
                            enter = androidx.compose.animation.expandHorizontally(expandFrom = Alignment.Start) + androidx.compose.animation.fadeIn(),
                        ) {
                            HomePill(label, selected = facet == id, shape = if (i == subs.lastIndex) JoinedEnd else RoundedCornerShape(4.dp)) { onFacet(id) }
                        }
                    }
                }
            }
        }
        // Friend activity, out of the tab bar: at the end of the header, as Spotify has it.
        IconButton(onClick = { navController.navigate(com.music.spotui.ui.navigation.Routes.Friends.route) }) {
            Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_friends_big), contentDescription = stringResource(R.string.friends_title),
                tint = AppText, modifier = Modifier.size(24.dp))
        }
    }
}

/** The left half of two pills joined (a picked chip and the one it opened), and the right one. */
private val JoinedStart = RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50, topEndPercent = 15, bottomEndPercent = 15)
private val JoinedEnd = RoundedCornerShape(topStartPercent = 15, bottomStartPercent = 15, topEndPercent = 50, bottomEndPercent = 50)

@Composable
private fun HomePill(label: String, selected: Boolean = false, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(50), onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(shape)
            .background(if (selected) com.music.spotui.ui.theme.AppAccent else tone(0xFF2A2A2A))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(text = label, color = if (selected) Color.Black else AppText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun HomeShortcutGrid(navController: NavController, items: List<HomeItem>) {
    // Large windows: more tiles per row (two on phones).
    val cols = com.music.spotui.ui.components.windowSize().columns(2, 280.dp)
    Column(modifier = Modifier.padding(8.dp, 4.dp)) {
        items.chunked(cols).forEach { rowItems ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp, 4.dp),
            ) {
                rowItems.forEach { item ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.pressable(0.96f, onPressHint = { prefetchHomeItem(item) }) { onHomeItemClick(navController, item) }
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(GridBackground.toArgb()))
                            ,
                    ) {
                        GlideImage(
                            modifier = Modifier.size(48.dp),
                            contentScale = ContentScale.Crop,
                            model = item.imageUrl,
                            loading = placeholder(R.drawable.placeholder),
                            failure = placeholder(R.drawable.placeholder),
                            contentDescription = "",
                        )
                        Text(
                            text = item.name,
                            color = AppText,
                            fontSize = 12.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            // Two balanced lines ("Daily / Mix 2") rather than a lone "2" under the rest.
                            style = androidx.compose.ui.text.TextStyle(lineBreak = androidx.compose.ui.text.style.LineBreak.Heading),
                            modifier = Modifier.padding(8.dp, 4.dp),
                        )
                    }
                }
                repeat(cols - rowItems.size) { Spacer(modifier = Modifier.weight(1f)) }
            }
        }
    }
}

/** A key per entry that stays with it while the others around it change: [raw], with a counter on repeats. */
private fun uniqueKeys(raw: List<String>): List<String> {
    val seen = HashMap<String, Int>()
    return raw.map { k ->
        val n = (seen[k] ?: 0) + 1
        seen[k] = n
        if (n == 1) k else "$k#$n"
    }
}

private val artistHeaderCache = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>()

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun HomeFeedSection(navController: NavController, section: HomeSection) {
    val explicitHeader = section.headerImageUrl.isNotBlank() || section.headerTitle.isNotBlank()
    val rawTitle = section.title.trim()
    val inferredArtistName = remember(section.title, section.headerTitle) {
        when {
            section.headerTitle.isNotBlank() -> section.headerTitle
            rawTitle.startsWith("More like ", ignoreCase = true) -> rawTitle.substring("More like ".length).trim()
            else -> ""
        }
    }
    val lookForArtist = !explicitHeader &&
        section.items.size > 1 &&
        inferredArtistName.isNotBlank() &&
        section.items.none { it is HomeItem.Playlist && it.name.equals(inferredArtistName, ignoreCase = true) }

    val resolvedArtist by androidx.compose.runtime.produceState<Pair<String, String>?>(
        initialValue = if (explicitHeader) (section.headerUri to section.headerImageUrl) else artistHeaderCache[inferredArtistName],
        section.title,
        section.headerTitle,
        section.headerImageUrl,
        lookForArtist,
    ) {
        if (!lookForArtist) return@produceState
        artistHeaderCache[inferredArtistName]?.let { value = it; return@produceState }
        val hit = withContext(Dispatchers.IO) {
            runCatching {
                app.myspoti.host.android.MyspotiRuntime.api.search.artists(inferredArtistName, limit = 3).items
                    .firstOrNull { it.name.equals(inferredArtistName, ignoreCase = true) }
            }.getOrNull()
        }
        if (hit != null) {
            val img = hit.images.minByOrNull { kotlin.math.abs((it.width ?: 300) - 300) }?.url.orEmpty()
            if (img.isNotBlank()) {
                val pair = hit.uri to img
                artistHeaderCache[inferredArtistName] = pair
                value = pair
            }
        }
    }

    val headerUri = section.headerUri.ifBlank { resolvedArtist?.first.orEmpty() }
    val headerImg = section.headerImageUrl.ifBlank { resolvedArtist?.second.orEmpty() }

    if (headerImg.isNotBlank() || section.headerTitle.isNotBlank()) {
        val displayMain = when {
            section.headerTitle.isNotBlank() -> section.headerTitle
            inferredArtistName.isNotBlank() -> inferredArtistName
            else -> rawTitle
        }
        val eyebrow = section.subtitle.ifBlank {
            if (rawTitle.endsWith(displayMain, ignoreCase = true) && rawTitle.length > displayMain.length) {
                rawTitle.dropLast(displayMain.length).trim()
            } else ""
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = headerUri.startsWith("spotify:artist:")) {
                    navController.navigate(com.music.spotui.ui.navigation.artistRoute(displayMain, headerUri.substringAfterLast(':')))
                }
                .padding(16.dp, 20.dp, 16.dp, 8.dp),
        ) {
            if (headerImg.isNotBlank()) {
                GlideImage(
                    model = headerImg,
                    contentScale = ContentScale.Crop,
                    contentDescription = displayMain,
                    loading = placeholder(R.drawable.placeholder),
                    failure = placeholder(R.drawable.placeholder),
                    modifier = Modifier.size(44.dp).clip(CircleShape),
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                if (eyebrow.isNotBlank()) {
                    Text(
                        text = eyebrow,
                        color = AppMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = displayMain,
                    color = AppText,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
    } else if (rawTitle.isNotBlank()) {
        Column(modifier = Modifier.padding(16.dp, 20.dp, 16.dp, 4.dp)) {
            if (section.subtitle.isNotBlank()) {
                Text(
                    text = section.subtitle,
                    color = AppMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            Text(
                text = rawTitle,
                color = AppText,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }

    val singlePlaylist = section.items.singleOrNull() as? HomeItem.Playlist
    if (singlePlaylist != null) {
        SinglePlaylistSpotlightCard(navController, singlePlaylist)
        return
    }

    val keys = remember(section) { uniqueKeys(section.items.map { it.name + "|" + it.imageUrl }) }
    LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(10.dp, 0.dp)) {
        items(section.items.size, key = { keys[it] }) { i ->
            HomeFeedCard(section.items[i]) { onHomeItemClick(navController, section.items[i]) }
        }
    }
}

@OptIn(ExperimentalGlideComposeApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SinglePlaylistSpotlightCard(navController: NavController, item: HomeItem.Playlist) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val playlistUri = if (item.id.contains(':')) item.id else "spotify:playlist:${item.id}"
    val coverTint by androidx.compose.runtime.produceState(
        initialValue = com.music.spotui.di.Palette.cachedFirst(item.imageUrl) ?: Color(0xFF4A311B),
        item.imageUrl,
    ) {
        if (item.imageUrl.isNotBlank()) {
            value = com.music.spotui.di.Palette.firstColor(context, item.imageUrl)
        }
    }
    val cardBg = remember(coverTint) { lerp(Color(0xFF282018), coverTint, 0.65f) }

    val nowPlaying = SongPlayer.nowPlaying.value
    val isPlayingState = com.music.spotui.di.Graph.currentSongState.playingState.value
    val isThisPlaylist = nowPlaying.contextUri == playlistUri
    val isPlayingThis = isThisPlaylist && isPlayingState
    val saved = SongPlayer.library[playlistUri] == true

    LaunchedEffect(playlistUri) {
        if (item.id.isNotBlank()) {
            SongPlayer.requestSaved(playlistUri)
        }
    }

    // Fetch count & sample artists if the home card omitted description/trackCount.
    var resolvedMeta by remember(playlistUri) { mutableStateOf<Pair<Int, String>?>(null) }
    LaunchedEffect(playlistUri, item.trackCount, item.description) {
        if (item.trackCount > 0 && item.description.isNotBlank()) return@LaunchedEffect
        val info = withContext(Dispatchers.IO) {
            runCatching {
                val page = app.myspoti.host.android.MyspotiRuntime.api.playlists.tracks(playlistUri, 0, 5)
                val artists = page.items.flatMap { t -> t.artists.map { it.name } }.distinct().take(5).joinToString(", ")
                page.total to artists
            }.getOrNull()
        }
        if (info != null) resolvedMeta = info
    }

    val trackCount = item.trackCount.takeIf { it > 0 } ?: (resolvedMeta?.first ?: 0)
    val summaryArtists = item.description.ifBlank { resolvedMeta?.second.orEmpty() }
    val summaryText = when {
        trackCount > 0 && summaryArtists.isNotBlank() ->
            pluralStringResource(R.plurals.liked_songs_header_metadata_text, trackCount, trackCount) + " • $summaryArtists"
        summaryArtists.isNotBlank() -> summaryArtists
        trackCount > 0 -> pluralStringResource(R.plurals.liked_songs_header_metadata_text, trackCount, trackCount)
        else -> item.subtitle
    }

    fun playOrToggle() {
        when {
            isPlayingThis -> SongPlayer.pause()
            isThisPlaylist -> SongPlayer.play()
            else -> scope.launch {
                val firstUri = withContext(Dispatchers.IO) {
                    runCatching { app.myspoti.host.android.MyspotiRuntime.api.playlists.tracks(playlistUri, 0, 1).items.firstOrNull()?.uri }.getOrNull()
                }
                if (firstUri != null) {
                    SongPlayer.registerContextName(playlistUri, item.name)
                    SongPlayer.playSong(firstUri, contextUri = playlistUri)
                } else {
                    withContext(Dispatchers.IO) {
                        runCatching { app.myspoti.host.android.MyspotiRuntime.api.player.play(playlistUri) }
                    }
                }
            }
        }
    }

    var showMenu by remember { mutableStateOf(false) }
    if (showMenu) {
        com.music.spotui.ui.components.LookSheet(onDismissRequest = { showMenu = false }, containerColor = tone(0xFF282828)) {
            Column(Modifier.windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.navigationBars).padding(bottom = 12.dp)) {
                Text(
                    text = item.name,
                    color = AppText,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.padding(20.dp, 0.dp, 20.dp, 8.dp),
                )
                com.music.spotui.ui.components.QueueListRows(playlistUri, null) { showMenu = false }
                com.music.spotui.ui.components.OptionRow(Icons.Outlined.Share, stringResource(R.string.context_menu_share)) {
                    com.music.spotui.ui.components.SpotifyCode.show(
                        com.music.spotui.ui.components.ShareTarget(playlistUri, item.name, item.owner, item.imageUrl),
                    )
                    showMenu = false
                }
                com.music.spotui.ui.components.OptionRow(Icons.Outlined.ContentCopy, stringResource(R.string.copy_link)) {
                    com.music.spotui.ui.components.SpotifyCode.copyLink(context, playlistUri)
                    showMenu = false
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(cardBg)
            .clickable { onHomeItemClick(navController, item) }
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
            GlideImage(
                model = item.imageUrl,
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                loading = placeholder(R.drawable.placeholder),
                failure = placeholder(R.drawable.placeholder),
                modifier = Modifier.size(86.dp).clip(RoundedCornerShape(8.dp)),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 14.dp, end = 6.dp),
            ) {
                Text(
                    text = item.name,
                    color = AppText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                val ownerLabel = item.owner.ifBlank { item.subtitle }
                if (ownerLabel.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = ownerLabel,
                        color = AppText.copy(alpha = 0.72f),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = stringResource(R.string.content_description_context_menu),
                tint = AppText.copy(alpha = 0.85f),
                modifier = Modifier.size(28.dp).pressable(0.92f) { showMenu = true }.padding(2.dp),
            )
        }
        if (summaryText.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = summaryText,
                color = AppText.copy(alpha = 0.88f),
                fontSize = 13.sp,
                lineHeight = 18.sp,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.28f))
                    .pressable(0.94f) { playOrToggle() }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_volume),
                    contentDescription = null,
                    tint = AppText,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(if (isPlayingThis) R.string.home_previewing_playlist else R.string.home_preview_playlist),
                    color = AppText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .border(1.5.dp, if (saved) AppAccent else AppText.copy(alpha = 0.7f), CircleShape)
                        .background(if (saved) AppAccent else Color.Transparent)
                        .pressable(0.9f) { SongPlayer.setSaved(playlistUri, !saved) },
                ) {
                    if (saved) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = Color.Black, modifier = Modifier.size(17.dp))
                    } else {
                        Icon(painterResource(R.drawable.ic_add), contentDescription = null, tint = AppText, modifier = Modifier.size(28.dp))
                    }
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .pressable(0.92f) { playOrToggle() },
                ) {
                    Icon(
                        painter = painterResource(if (isPlayingThis) R.drawable.ic_playing else R.drawable.play_svgrepo_com),
                        contentDescription = stringResource(if (isPlayingThis) R.string.content_description_pause_button else R.string.content_description_play_button),
                        tint = Color.Black,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun HomeFeedCard(item: HomeItem, onClick: () -> Unit) {
    val isArtist = item is HomeItem.Artist
    val subtitle = when (item) {
        is HomeItem.Song -> item.song.singer
        is HomeItem.Album -> item.subtitle
        is HomeItem.Playlist -> item.subtitle
        is HomeItem.Artist -> stringResource(R.string.artist_subtitle)
        is HomeItem.Show -> item.subtitle
    }
    Column(
        horizontalAlignment = if (isArtist) Alignment.CenterHorizontally else Alignment.Start,
        modifier = Modifier.pressable(0.96f, onPressHint = { prefetchHomeItem(item) }) { onClick() }
            .width(150.dp)
            .padding(6.dp)
            ,
    ) {
        Box {
            GlideImage(
                modifier = Modifier
                    .size(150.dp)
                    .clip(if (isArtist) CircleShape else RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Crop,
                model = item.imageUrl,
                loading = placeholder(R.drawable.placeholder),
                failure = placeholder(R.drawable.placeholder),
                contentDescription = "",
            )
            if (item is HomeItem.Show && !item.isEpisode) {
                com.music.spotui.ui.components.NewEpisodeDot(item.id, AppAccent, Modifier.align(Alignment.TopEnd).padding(8.dp))
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = item.name,
            color = AppText,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            textAlign = if (isArtist) TextAlign.Center else TextAlign.Start,
        )
        // Always two lines tall: a long artist mix no longer makes one card taller than its row.
        Text(
            text = subtitle,
            color = AppMuted,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            minLines = 2,
            maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            textAlign = if (isArtist) TextAlign.Center else TextAlign.Start,
        )
    }
}

/** The bell beside the avatar: opens "What's New". */
@Composable
private fun WhatsNewBell(onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(end = 10.dp, top = 10.dp, bottom = 10.dp)
            .size(34.dp),
    ) {
        androidx.compose.material3.Icon(
            androidx.compose.material.icons.Icons.Outlined.Notifications,
            contentDescription = stringResource(R.string.whats_new_title),
            tint = AppText,
            modifier = Modifier.size(24.dp),
        )
    }
}

/** Profile sheet behind the avatar: account name and sign-out (in the Web Player). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, ExperimentalGlideComposeApi::class)
@Composable
private fun ProfileSheet(onOpen: (route: String) -> Unit = {}, onDismiss: () -> Unit) {
    val name = com.music.spotui.data.api.ProfileCache.name.orEmpty()
    val avatar = com.music.spotui.data.api.ProfileCache.imageUrl
    // Opened in full: half-open, the sheet and its list both moved under the finger.
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss, containerColor = tone(0xFF282828),
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        androidx.compose.foundation.layout.Column(
            modifier = Modifier.fillMaxWidth().then(Modifier.windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.navigationBars))
                .verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(bottom = 16.dp),
        ) {
            // Name and picture open your public profile, as in Spotify.
            val myId = com.music.spotui.data.api.ProfileCache.id
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()
                .clickable(enabled = myId != null) { myId?.let { onOpen(com.music.spotui.ui.navigation.profileRoute(it, name)) } }
                .padding(horizontal = 20.dp, vertical = 8.dp)) {
                com.music.spotui.ui.components.ProfileAvatar(url = avatar, name = name, size = 48.dp)
                Text(name.ifBlank { stringResource(R.string.spotify_account) }, color = AppText, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 14.dp).weight(1f, fill = false))
            }
            if (myId != null) Text(stringResource(R.string.view_profile), color = AppMuted, fontSize = 13.sp,
                modifier = Modifier.padding(start = 82.dp, bottom = 4.dp))
            androidx.compose.material3.HorizontalDivider(color = tone(0xFF3E3E3E), modifier = Modifier.padding(vertical = 8.dp))
            // Sound quality, downloads, data, battery, display: one page.
            androidx.compose.foundation.layout.Column(
                Modifier.fillMaxWidth().clickable { onOpen(com.music.spotui.ui.navigation.Routes.Settings.route) }
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Text(stringResource(R.string.settings_title), color = AppText, fontSize = 16.sp)
                Text(stringResource(R.string.settings_detail), color = AppMuted, fontSize = 12.sp)
            }
            // In-app recap: every listen on this phone, Spotify, downloads and local files.
            androidx.compose.foundation.layout.Column(
                Modifier.fillMaxWidth().clickable { onOpen(com.music.spotui.ui.navigation.Routes.Recap.route) }
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Text(stringResource(R.string.recap_title), color = AppText, fontSize = 16.sp)
                Text(stringResource(R.string.recap_detail), color = AppMuted, fontSize = 12.sp)
            }
            // The account's own listening history, as Spotify keeps it: it belongs beside the
            // recap (the local counter) because both answer "what did I listen to".
            androidx.compose.foundation.layout.Column(
                Modifier.fillMaxWidth().clickable { onOpen(com.music.spotui.ui.navigation.Routes.Recent.route) }
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Text(stringResource(R.string.recents_title), color = AppText, fontSize = 16.sp)
                Text(stringResource(R.string.recents_detail), color = AppMuted, fontSize = 12.sp)
            }
            // Third-party extensions (lyrics, audio, scripts): installed, enabled, repositories.
            val extRegistry by com.music.spotui.extensions.Extensions.registry.collectAsState()
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(com.music.spotui.ui.navigation.Routes.Extensions.route) }
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.extensions_title), color = AppText, fontSize = 16.sp)
                    val installed = extRegistry.extensions
                    Text(
                        if (installed.isEmpty()) stringResource(R.string.extensions_row_detail)
                        else stringResource(R.string.extensions_row_count, installed.size, installed.count { it.enabled }),
                        color = AppMuted, fontSize = 12.sp,
                    )
                }
                androidx.compose.material3.Icon(Icons.Filled.Extension, null, tint = AppMuted,
                    modifier = Modifier.padding(start = 12.dp).size(22.dp))
            }
            // The Spotify account page (plan, privacy, devices), in the app's signed-in browser.
            androidx.compose.foundation.layout.Column(
                Modifier.fillMaxWidth().clickable {
                    onDismiss()
                    com.music.spotui.ui.screens.AccountBrowser.open(com.music.spotui.di.Graph.app, com.music.spotui.ui.screens.AccountBrowser.ACCOUNT_URL)
                }.padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Text(stringResource(R.string.account_page_title), color = AppText, fontSize = 16.sp)
                Text(stringResource(R.string.account_page_detail), color = AppMuted, fontSize = 12.sp)
            }
            // About: version and source code.
            var about by remember { androidx.compose.runtime.mutableStateOf(false) }
            if (about) com.music.spotui.ui.components.AboutSheet(onDismiss = { about = false })
            androidx.compose.foundation.layout.Column(
                Modifier.fillMaxWidth().clickable { about = true }.padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Text(stringResource(R.string.creator_biography_section_title), color = AppText, fontSize = 16.sp)
                Text(stringResource(R.string.about_detail), color = AppMuted, fontSize = 12.sp)
            }
            // The other Spotify accounts kept on the phone: switch, add, remove.
            var accounts by remember { androidx.compose.runtime.mutableStateOf(false) }
            if (accounts) com.music.spotui.ui.components.AccountsSheet(onDismiss = { accounts = false }, onLeave = { accounts = false; onDismiss() })
            androidx.compose.foundation.layout.Column(
                Modifier.fillMaxWidth().clickable { accounts = true }.padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Text(stringResource(R.string.accounts_switch_row), color = AppText, fontSize = 16.sp)
                Text(com.music.spotui.ui.components.switchAccountDetail(), color = AppMuted, fontSize = 12.sp)
            }
            Text(
                stringResource(R.string.connect_device_menu_logout),
                color = AppText, fontSize = 16.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onDismiss()
                        com.music.spotui.di.SessionActions.logout(com.music.spotui.di.Graph.app)
                    }
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            )
        }
    }
}


