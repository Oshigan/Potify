package com.music.spotui.ui.screens

import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import com.music.spotui.data.AppStorage
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.offline.CachedSongsStore
import com.music.spotui.data.offline.CachedTrack
import com.music.spotui.data.offline.OfflineDownloader
import com.music.spotui.data.offline.OfflineStatus
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.di.LocalPlayer
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.AddSongsToPlaylistSheet
import com.music.spotui.ui.components.CollectionExtrasReveal
import com.music.spotui.ui.components.CollectionFoldOut
import com.music.spotui.ui.components.CollectionSort
import com.music.spotui.ui.components.CollectionSortButton
import com.music.spotui.ui.components.CollectionSortOrder
import com.music.spotui.ui.components.CollectionUnfoldIn
import com.music.spotui.ui.components.DownloadBadge
import com.music.spotui.ui.components.FindInListEmpty
import com.music.spotui.ui.components.FindInListField
import com.music.spotui.ui.components.FitText
import com.music.spotui.ui.components.LookAlertDialog
import com.music.spotui.ui.components.LookSheet
import com.music.spotui.ui.components.PlayPauseIcon
import com.music.spotui.ui.components.SongOptionsSheet
import com.music.spotui.ui.components.SwipeToRemove
import com.music.spotui.ui.components.bottomBarsSpace
import com.music.spotui.ui.components.compareCollectionText
import com.music.spotui.ui.components.pressable
import com.music.spotui.ui.components.widePressable
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppDestructive
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.PageFade
import com.music.spotui.ui.theme.PageFill
import com.music.spotui.ui.theme.headerTint
import com.music.spotui.ui.theme.tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "Cached": songs streamed or prefetched into the media cache, styled like Liked Songs. */
@OptIn(ExperimentalGlideComposeApi::class, ExperimentalMaterial3Api::class)
@Composable
fun CachedScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val title = stringResource(R.string.collection_cached)
    val version = CachedSongsStore.version
    val rawTracks by produceState(initialValue = emptyList<CachedTrack>(), version) {
        value = withContext(Dispatchers.IO) { CachedSongsStore.snapshot(context) }
    }
    var sortOrder by remember { mutableStateOf(CollectionSortOrder()) }
    val tracks = remember(rawTracks, sortOrder) {
        val sorted = when (sortOrder.sort) {
            CollectionSort.ADDED -> rawTracks.sortedByDescending { it.cachedAt }
            CollectionSort.TITLE -> rawTracks.sortedWith { a, b -> compareCollectionText(a.title, b.title) }
            CollectionSort.ARTIST -> rawTracks.sortedWith { a, b ->
                compareCollectionText(a.artist, b.artist).takeIf { it != 0 } ?: compareCollectionText(a.title, b.title)
            }
            CollectionSort.SIZE -> rawTracks.sortedByDescending { it.cachedBytes }
        }
        if (sortOrder.reversed) sorted.asReversed() else sorted
    }
    val np by SongPlayer.nowPlaying
    val playingHere = LocalPlayer.active.value && LocalPlayer.contextName == title
    var menuSong by remember { mutableStateOf<SongsModel?>(null) }
    var topMenuOpen by remember { mutableStateOf(false) }
    var addToPlaylistOpen by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var extrasShown by remember { mutableStateOf(false) }
    var searchFocused by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val revealPull = remember { CollectionExtrasReveal() }
    revealPull.enabled = !extrasShown && tracks.isNotEmpty()
    revealPull.onReveal = { extrasShown = true }
    val needle = searchQuery.trim().lowercase()
    val shownTracks = remember(tracks, needle) {
        if (needle.isEmpty()) tracks else tracks.filter {
            it.title.lowercase().contains(needle) || it.artist.lowercase().contains(needle) || it.album.lowercase().contains(needle)
        }
    }
    val totalBytes = remember(tracks) { tracks.sumOf { it.cachedBytes } }
    val barAlpha = remember(listState) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) 1f else {
                val h = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.size?.toFloat() ?: return@derivedStateOf 0f
                ((listState.firstVisibleItemScrollOffset - h * 0.55f) / (h * 0.25f)).coerceIn(0f, 1f)
            }
        }
    }
    val barBgTint = headerTint(Color(0xFF154E5A), 0.45f)

    menuSong?.let { sel ->
        SongOptionsSheet(song = sel, navController = navController, context = context, onDismiss = { menuSong = null })
    }
    if (addToPlaylistOpen) {
        AddSongsToPlaylistSheet(
            songs = tracks.map(CachedSongsStore::toSong),
            context = context,
            onDismiss = { addToPlaylistOpen = false },
        )
    }
    if (confirmClear) {
        val size = Formatter.formatShortFileSize(context, totalBytes)
        LookAlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = tone(0xFF282828),
            title = { Text(stringResource(R.string.cached_clear_dialog_title), color = AppText) },
            text = { Text(stringResource(R.string.settings_storage_clear_cache_detail, size), color = AppMuted) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    scope.launch {
                        AppStorage.clearCaches(context)
                        Toast.makeText(context, context.getString(R.string.settings_storage_cleared), Toast.LENGTH_SHORT).show()
                    }
                }) { Text(stringResource(R.string.settings_storage_clear_cache), color = AppDestructive) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text(stringResource(R.string.cancel), color = AppText)
                }
            },
        )
    }

    if (topMenuOpen) {
        val size = Formatter.formatShortFileSize(context, totalBytes)
        LookSheet(
            onDismissRequest = { topMenuOpen = false },
            containerColor = tone(0xFF1F1F1F),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    Image(
                        painterResource(R.drawable.cached_cover),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)),
                    )
                    Column(Modifier.padding(start = 14.dp).weight(1f)) {
                        Text(title, color = AppText, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            pluralStringResource(R.plurals.local_files_count, tracks.size, tracks.size) + " · $size",
                            color = AppMuted,
                            fontSize = 13.sp,
                            maxLines = 1,
                        )
                    }
                }
                HorizontalDivider(color = AppText.copy(alpha = 0.08f), modifier = Modifier.padding(vertical = 6.dp))
                SheetActionRow(
                    icon = null,
                    iconRes = R.drawable.ic_download,
                    label = stringResource(R.string.cached_download_all),
                    tint = AppText,
                ) {
                    topMenuOpen = false
                    val pendingSongs = tracks.filterNot { OfflineStore.isDownloaded(it.trackId) }.map(CachedSongsStore::toSong)
                    if (pendingSongs.isNotEmpty()) {
                        OfflineDownloader.enqueueCached(pendingSongs)
                        Toast.makeText(context, context.getString(R.string.cached_download_all_started, pendingSongs.size), Toast.LENGTH_SHORT).show()
                    }
                }
                SheetActionRow(
                    icon = Icons.AutoMirrored.Outlined.QueueMusic,
                    label = stringResource(R.string.context_menu_add_to_queue),
                    tint = AppText,
                ) {
                    topMenuOpen = false
                    val app = context.applicationContext
                    SongPlayer.queueSongs(tracks.map(CachedSongsStore::toSong), next = false) { count ->
                        val msg = if (count == 0) app.getString(R.string.queue_list_none)
                        else app.resources.getQuantityString(R.plurals.queue_list_added, count, count)
                        Toast.makeText(app, msg, Toast.LENGTH_SHORT).show()
                    }
                }
                SheetActionRow(
                    icon = Icons.Outlined.AddCircleOutline,
                    label = stringResource(R.string.context_menu_add_to_another_playlist),
                    tint = AppText,
                ) {
                    topMenuOpen = false
                    addToPlaylistOpen = true
                }
                HorizontalDivider(color = AppText.copy(alpha = 0.08f), modifier = Modifier.padding(vertical = 6.dp))
                SheetActionRow(
                    icon = Icons.Outlined.DeleteOutline,
                    label = stringResource(R.string.settings_storage_clear_cache),
                    tint = AppDestructive,
                ) {
                    topMenuOpen = false
                    confirmClear = true
                }
            }
        }
    }

    fun play(index: Int, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        LocalPlayer.play(tracks.map(CachedSongsStore::toLocalTrack), index, shuffle = shuffle, context = title)
    }

    Box(Modifier.fillMaxSize().background(PageFill)) {
        if (tracks.isEmpty()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
            ) {
                androidx.compose.foundation.Image(
                    painterResource(R.drawable.cached_cover),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(120.dp).clip(RoundedCornerShape(6.dp)),
                )
                Text(
                    stringResource(R.string.cached_empty_title),
                    color = AppText,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 24.dp),
                )
                Text(
                    stringResource(R.string.cached_empty_subtitle),
                    color = AppMuted,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        } else {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize().nestedScroll(revealPull)) {
                item(key = "header") {
                    Column(
                        Modifier.fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(headerTint(Color(0xFF154E5A), 0.25f), PageFade)))
                            .statusBarsPadding(),
                    ) {
                        Spacer(Modifier.height(64.dp))
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            FitText(title, fontSize = 26.sp, minSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                            Spacer(Modifier.height(8.dp))
                            val size = Formatter.formatShortFileSize(context, totalBytes)
                            val effectiveMb = AppStorage.effectiveMediaCacheMb()
                            val limit = if (effectiveMb >= 1024) {
                                stringResource(R.string.settings_storage_gb, effectiveMb / 1024)
                            } else {
                                stringResource(R.string.settings_storage_mb, effectiveMb)
                            }
                            Text(
                                pluralStringResource(R.plurals.local_files_count, tracks.size, tracks.size) + " · $size / $limit",
                                color = AppText.copy(alpha = 0.7f),
                                fontSize = 13.sp,
                            )
                            Text(
                                stringResource(R.string.cached_subtitle),
                                color = AppMuted,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 16.dp, top = 12.dp, bottom = 14.dp),
                        ) {
                            CollectionSortButton(order = sortOrder, onOrder = { sortOrder = it })
                            Spacer(Modifier.weight(1f))
                            Icon(
                                painterResource(R.drawable.ic_player_shuffle),
                                stringResource(R.string.play_mode_item_shuffle_title),
                                tint = AppText.copy(alpha = 0.8f),
                                modifier = Modifier.size(32.dp).pressable { play(tracks.indices.random(), shuffle = true) },
                            )
                            Spacer(Modifier.width(12.dp))
                            val buffering = playingHere && SongPlayer.isBuffering && !SongPlayer.adPlaying
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(56.dp)
                                    .pressable(0.92f) {
                                        when {
                                            playingHere && (SongPlayer.isPlaying() || buffering) -> SongPlayer.pause()
                                            playingHere -> SongPlayer.play()
                                            else -> play(0)
                                        }
                                    }
                                    .clip(CircleShape).background(AppAccent),
                            ) {
                                PlayPauseIcon(
                                    playingHere && SongPlayer.isPlaying(),
                                    stringResource(R.string.content_description_play_button),
                                    tint = Color.Black,
                                    modifier = Modifier.size(24.dp),
                                    loading = buffering,
                                )
                            }
                        }
                    }
                }
                item(key = "find") {
                    AnimatedVisibility(
                        visible = extrasShown || searchQuery.isNotEmpty() || searchFocused,
                        enter = CollectionUnfoldIn,
                        exit = CollectionFoldOut,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                        ) {
                            FindInListField(
                                query = searchQuery,
                                onQuery = { searchQuery = it },
                                hint = stringResource(R.string.find_in_context_edit_text_playlist_hint),
                                modifier = Modifier.weight(1f),
                                onFocused = { searchFocused = it },
                            )
                        }
                    }
                }
                if (shownTracks.isEmpty() && searchQuery.isNotBlank()) {
                    item(key = "find-empty") {
                        FindInListEmpty(stringResource(R.string.assisted_curation_search_empty_view_no_result_title, searchQuery.trim()))
                    }
                }
                itemsIndexed(shownTracks, key = { _, t -> t.trackId }) { _, t ->
                    val realIdx = tracks.indexOf(t).coerceAtLeast(0)
                    val current = LocalPlayer.active.value && np.uri == "spotify:track:${t.trackId}"
                    SwipeToRemove(
                        t.trackId,
                        onRemove = {
                            scope.launch(Dispatchers.IO) { CachedSongsStore.remove(context, t.trackId) }
                        },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                                .pressable(0.97f) { play(realIdx) }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            GlideImage(
                                model = t.coverUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                loading = placeholder(R.drawable.placeholder),
                                failure = placeholder(R.drawable.cached_cover),
                                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)),
                            )
                            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                                Text(
                                    t.title,
                                    color = if (current) AppAccent else AppText,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    listOfNotNull(
                                        t.artist.takeIf { it.isNotBlank() },
                                        Formatter.formatShortFileSize(context, t.cachedBytes).takeIf { t.cachedBytes > 0 },
                                    ).joinToString(" · "),
                                    color = AppMuted,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val dlStatus = OfflineStore.status[t.trackId]
                            val downloaded = OfflineStore.isDownloaded(t.trackId)
                            if (downloaded || dlStatus != null) {
                                Box(Modifier.padding(end = 12.dp)) {
                                    DownloadBadge(if (downloaded) OfflineStatus.Done else dlStatus, size = 20.dp)
                                }
                            } else {
                                Icon(
                                    painter = androidx.compose.ui.res.painterResource(R.drawable.ic_download),
                                    contentDescription = stringResource(R.string.cached_download_action),
                                    tint = AppText.copy(alpha = 0.72f),
                                    modifier = Modifier
                                        .padding(end = 12.dp)
                                        .size(22.dp)
                                        .pressable(0.92f) {
                                            OfflineDownloader.enqueueCached(listOf(CachedSongsStore.toSong(t)))
                                            Toast.makeText(context, context.getString(R.string.cached_download_started), Toast.LENGTH_SHORT).show()
                                        },
                                )
                            }
                            Icon(
                                Icons.Default.MoreVert,
                                stringResource(R.string.content_description_context_menu),
                                tint = AppText.copy(alpha = 0.7f),
                                modifier = Modifier.size(24.dp).pressable(0.96f) { menuSong = CachedSongsStore.toSong(t) },
                            )
                        }
                    }
                }
                item(key = "bottom-space") { Spacer(Modifier.height(bottomBarsSpace())) }
            }
        }
        // Top bar: translucent back + 3-dot buttons over the header, solidifying cleanly on scroll.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
        ) {
            if (tracks.isNotEmpty()) {
                Box(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer { alpha = barAlpha.value }
                        .background(barBgTint),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 8.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 8.dp).widePressable { navController.navigateUp() }
                        .size(40.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f * (1f - barAlpha.value))),
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.accessibility_navigate_back), tint = AppText)
                }
                if (tracks.isNotEmpty()) {
                    Text(
                        title,
                        color = AppText,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).graphicsLayer { alpha = barAlpha.value },
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 8.dp).widePressable { topMenuOpen = true }
                            .size(40.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f * (1f - barAlpha.value))),
                    ) {
                        Icon(Icons.Default.MoreVert, stringResource(R.string.content_description_context_menu), tint = AppText)
                    }
                }
            }
        }
    }
}

@Composable
internal fun SheetActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    label: String,
    tint: Color,
    enabled: Boolean = true,
    iconRes: Int = 0,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .let { if (enabled) it.pressable(0.98f, onClick = onClick) else it }
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        val iconTint = if (enabled) tint else AppMuted
        if (iconRes != 0) Icon(androidx.compose.ui.res.painterResource(iconRes), contentDescription = null, tint = iconTint, modifier = Modifier.size(24.dp))
        else if (icon != null) Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Text(
            label,
            color = if (enabled) tint else AppMuted,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
