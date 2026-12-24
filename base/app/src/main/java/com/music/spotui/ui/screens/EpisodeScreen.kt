package com.music.spotui.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.bumptech.glide.integration.compose.placeholder
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.EpisodeDownloadButton
import com.music.spotui.ui.components.EpisodeOptionsSheet
import com.music.spotui.ui.components.EpisodeProgressBar
import com.music.spotui.ui.components.Loader
import com.music.spotui.ui.components.PlayPauseIcon
import com.music.spotui.ui.components.bottomBarsSpace
import com.music.spotui.ui.components.episodeClock
import com.music.spotui.ui.components.episodeDateLabel
import com.music.spotui.ui.components.episodeMinutes
import com.music.spotui.ui.components.pressable
import com.music.spotui.ui.components.rememberLinkedText
import com.music.spotui.ui.components.shareEpisode
import com.music.spotui.ui.components.spotifyUri
import com.music.spotui.ui.components.wideClickable
import com.music.spotui.ui.navigation.showRoute
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.PageFade
import com.music.spotui.ui.theme.PageFill
import com.music.spotui.ui.theme.headerTint
import com.music.spotui.ui.theme.tone
import com.music.spotui.ui.viewmodel.EpisodeViewModel

/**
 * Redesigned podcast episode (or book chapter) page matching the Spotify mobile reference:
 * centered cover, bold title, clickable show chip, date/duration/progress, clean action row
 * (save, download, share, menu, green Play pill), and expandable description.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun EpisodeScreen(navController: NavController, episodeId: String, fallbackName: String = "") {
    val vm: EpisodeViewModel = viewModel()
    val context = LocalContext.current
    LaunchedEffect(episodeId) { vm.load(episodeId) }

    val episode by vm.episode.collectAsState()
    val finished = vm.finished.value
    var menuOpen by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    val np by SongPlayer.nowPlaying
    val uri = if (episodeId.startsWith("spotify:")) episodeId else "spotify:episode:$episodeId"
    val playing = np.uri == uri && SongPlayer.isPlaying()
    val saved = SongPlayer.library[uri] == true
    val listState = rememberLazyListState()
    val barAlpha by remember(listState) {
        derivedStateOf {
            when {
                listState.firstVisibleItemIndex > 0 -> 1f
                else -> (listState.firstVisibleItemScrollOffset / 220f).coerceIn(0f, 1f)
            }
        }
    }
    val titleText = episode?.title?.takeIf { it.isNotBlank() } ?: fallbackName

    fun play() {
        val ep = episode ?: return
        SongPlayer.playSong(ep.url, context, songs = listOf(ep))
        com.music.spotui.di.Graph.currentSongState.updateSongState(ep.coverUri, ep.title, ep.singer, true, ep.id, 0, ep.album)
    }

    episode?.let { ep ->
        if (menuOpen) EpisodeOptionsSheet(
            song = ep,
            finished = finished,
            onPlay = ::play,
            onMarkFinished = { vm.setFinished(ep, it) },
            onDismiss = { menuOpen = false },
        )
    }

    val topTint = Color(0xFF2F3136)

    Box(Modifier.fillMaxSize().background(PageFill)) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = bottomBarsSpace() + 20.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "header") {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(headerTint(topTint, 0.1f), PageFade)))
                        .statusBarsPadding()
                        .padding(top = 56.dp, start = 20.dp, end = 20.dp, bottom = 12.dp),
                ) {
                    GlideImage(
                        model = episode?.coverUri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        failure = placeholder(R.drawable.placeholder),
                        modifier = Modifier
                            .fillMaxWidth(0.60f)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(8.dp)),
                    )
                    Spacer(Modifier.height(20.dp))
                    Text(
                        text = titleText,
                        color = AppText,
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val showId = episode?.showId.orEmpty()
                    if (showId.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(tone(0xFF232323))
                                .clickable {
                                    navController.navigate(
                                        showRoute(if (episode?.isChapter == true) "spotify:audiobook:$showId" else showId, episode?.singer.orEmpty()),
                                    )
                                }
                                .padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                        ) {
                            GlideImage(
                                model = episode?.coverUri,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(22.dp).clip(CircleShape),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = episode?.singer.orEmpty(),
                                color = AppText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = AppMuted,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    val date = episodeDateLabel(episode?.releaseDate.orEmpty())
                    val minutes = episodeMinutes(episode?.durationMs ?: 0)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (date.isBlank()) minutes else "$date • $minutes",
                        color = AppMuted,
                        fontSize = 12.5.sp,
                    )
                    episode?.let { ep ->
                        if (ep.playedPositionMs > 0 && !finished) {
                            Spacer(Modifier.height(8.dp))
                            Column(Modifier.fillMaxWidth()) {
                                EpisodeProgressBar(ep.playedPositionMs, ep.durationMs, AppAccent, AppText.copy(alpha = 0.14f))
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    stringResource(R.string.episode_remaining, episodeClock(ep.durationMs - ep.playedPositionMs)),
                                    color = AppAccent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        SaveEpisodeButton(saved) {
                            val ep = episode ?: return@SaveEpisodeButton
                            SongPlayer.setSaved(ep.spotifyUri, !saved)
                        }
                        Spacer(Modifier.width(10.dp))
                        episode?.let { EpisodeDownloadButton(it, size = 24.dp) }
                        Spacer(Modifier.width(10.dp))
                        Icon(
                            Icons.Outlined.Share,
                            contentDescription = stringResource(R.string.a11y_share),
                            tint = AppText.copy(alpha = 0.85f),
                            modifier = Modifier.size(24.dp).pressable(0.9f) { episode?.let { shareEpisode(context, it) } },
                        )
                        Spacer(Modifier.width(18.dp))
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = stringResource(R.string.episode_options),
                            tint = AppText.copy(alpha = 0.85f),
                            modifier = Modifier.size(24.dp).pressable(0.9f) { menuOpen = true },
                        )
                        Spacer(Modifier.weight(1f))
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .height(44.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .background(AppAccent)
                                .pressable(0.94f) { if (playing) SongPlayer.pause() else play() }
                                .padding(horizontal = 24.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                PlayPauseIcon(
                                    playing = playing,
                                    contentDescription = null,
                                    tint = Color.Black,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    stringResource(if (playing) R.string.notif_action_pause else R.string.episode_play),
                                    color = Color.Black,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
            if (vm.loading.value) item(key = "loader") { Loader() }
            if (vm.failed.value) item(key = "error") {
                Text(
                    stringResource(R.string.episode_not_found),
                    color = AppMuted,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(20.dp),
                )
            }
            episode?.let { ep ->
                if (ep.description.isNotBlank()) item(key = "desc") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .animateContentSize(tween(240))
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                    ) {
                        Text(
                            text = rememberLinkedText(ep.description, AppAccent),
                            color = AppText.copy(alpha = 0.82f),
                            fontSize = 14.5.sp,
                            lineHeight = 22.sp,
                            maxLines = if (expanded) Int.MAX_VALUE else 5,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (ep.description.length > 220) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = stringResource(if (expanded) R.string.episode_show_less else R.string.episode_show_more),
                                color = AppText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable { expanded = !expanded },
                            )
                        }
                    }
                }
            }
        }

        // Translucent top bar fading in as you scroll.
        Box(modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter)) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = barAlpha }
                    .background(headerTint(topTint, 0.55f)),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .wideClickable { navController.navigateUp() }
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.35f * (1f - barAlpha))),
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.accessibility_navigate_back), tint = Color.White)
                }
                Text(
                    text = titleText,
                    color = AppText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp).graphicsLayer { alpha = barAlpha },
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .wideClickable { menuOpen = true }
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.35f * (1f - barAlpha))),
                ) {
                    Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.episode_options), tint = Color.White)
                }
            }
        }
    }
}

@Composable
private fun SaveEpisodeButton(saved: Boolean, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(if (saved) AppAccent else Color.Transparent)
            .border(if (saved) 0.dp else 1.5.dp, AppText.copy(alpha = 0.65f), CircleShape)
            .pressable(0.9f, onClick = onClick),
    ) {
        Icon(
            if (saved) Icons.Default.Check else Icons.Outlined.Add,
            contentDescription = stringResource(if (saved) R.string.episode_unsave else R.string.episode_save),
            tint = if (saved) Color.Black else AppText,
            modifier = Modifier.size(18.dp),
        )
    }
}
