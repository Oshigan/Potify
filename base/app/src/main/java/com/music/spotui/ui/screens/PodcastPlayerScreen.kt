package com.music.spotui.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RotateLeft
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.bumptech.glide.integration.compose.placeholder
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.Graph
import com.music.spotui.di.LocalPlayer
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.DevicesSheet
import com.music.spotui.ui.components.EpisodeOptionsSheet
import com.music.spotui.ui.components.PodcastSpeedSheet
import com.music.spotui.ui.components.QueueSheet
import com.music.spotui.ui.components.SleepTimerSheet
import com.music.spotui.ui.components.activeDeviceIcon
import com.music.spotui.ui.components.episodeClock
import com.music.spotui.ui.components.pressable
import com.music.spotui.ui.components.pullToDismiss
import com.music.spotui.ui.components.speedLabel
import com.music.spotui.ui.components.titleMarquee
import com.music.spotui.ui.navigation.PlayerSheet
import com.music.spotui.ui.navigation.episodeRoute
import com.music.spotui.ui.navigation.showRoute
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Podcast / Audiobook player:
 * - Rich cover-tinted vertical gradient
 * - Short-paragraph live read-along captions with square forward-only word highlight
 *   (falls back cleanly to cover art)
 * - Captions/Cover toggle pill when transcript is available
 * - Compact mini-bar with thumbnail, marquee episode title & show name, and circular save button
 * - Clean continuous progress bar with elapsed left and total/remaining right
 * - Transport: bold 1×, −15s, large white circular play button, +15s, sleep timer
 * - Scrollable About the podcast (with Follow) and About the episode cards.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun PodcastPlayerScreen(navController: NavController) {
    val context = LocalContext.current
    val state = Graph.currentSongState
    val np by SongPlayer.nowPlaying
    val uri = np.uri
    val epId = uri.substringAfterLast(':')
    val title = state.title.value
    val showName = state.singer.value.ifBlank { np.contextName }
    val cover = state.coverUri.value
    val playing = state.playingState.value
    val isFreeBook = LocalPlayer.active.value && LocalPlayer.current()?.speech == true && np.contextUri.startsWith("spotify:audiobook:")
    val saved = SongPlayer.library[uri] == true
    LaunchedEffect(uri) { if (!isFreeBook) SongPlayer.requestSaved(uri) }

    var showSpeed by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var showDevices by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showShare by remember { mutableStateOf(false) }
    var captionsEnabled by remember(uri) { mutableStateOf(true) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    val duration = SongPlayer.getDuration()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var positionMs by remember(uri) { mutableLongStateOf(SongPlayer.getCurrentPosition().coerceAtLeast(0L)) }
    LaunchedEffect(playing, uri, lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                positionMs = SongPlayer.getCurrentPosition().coerceAtLeast(0L)
                if (!playing) break
                delay(120L)
            }
        }
    }

    var extras by remember(uri) { mutableStateOf<EpPlayerExtras?>(null) }
    LaunchedEffect(uri) {
        extras = null
        if (!isFreeBook && (uri.startsWith("spotify:episode:") || uri.startsWith("spotify:chapter:"))) {
            val loaded = PodcastExtrasLoader.load(uri, duration)
            if (loaded?.episodeId == epId) extras = loaded
        }
    }
    // Strictly guard against displaying stale metadata from a previous episode.
    val validExtras = extras?.takeIf { it.episodeId == epId }

    val effectiveDuration = validExtras?.durationMs?.takeIf { it > 0L } ?: duration
    val effectiveTitle = validExtras?.title?.takeIf { it.isNotBlank() } ?: title
    val effectiveShowName = validExtras?.showName?.takeIf { it.isNotBlank() } ?: showName
    val effectiveCover = cover.ifBlank { validExtras?.showCover.orEmpty() }
    val effectiveShowId = validExtras?.showId?.takeIf { it.isNotBlank() } ?: episodeShowId(np.contextUri)
    val effectiveShowUri = if (effectiveShowId.isNotBlank()) "spotify:show:$effectiveShowId" else np.contextUri
    val showFollowed = SongPlayer.library[effectiveShowUri] == true

    LaunchedEffect(effectiveShowUri) {
        if (effectiveShowUri.startsWith("spotify:show:")) SongPlayer.requestSaved(effectiveShowUri)
    }

    val song = SongsModel(
        id = ("uri:$uri").hashCode() and 0x7fffffff,
        title = effectiveTitle,
        album = effectiveShowName,
        singer = effectiveShowName,
        coverUri = effectiveCover,
        url = uri.removePrefix("spotify:"),
        durationMs = effectiveDuration.toInt(),
    )

    // Vibrant cover-tinted background + word highlight rectangle color.
    var coverColor by remember(uri) {
        mutableStateOf(
            if (effectiveCover.isNotBlank()) com.music.spotui.di.Palette.cachedSecond(effectiveCover) ?: Color(0xFF4B1E2E)
            else Color(0xFF3A1E2B),
        )
    }
    LaunchedEffect(effectiveCover) {
        if (effectiveCover.isNotBlank()) {
            com.music.spotui.di.Palette.firstColor(context, effectiveCover).let { coverColor = it }
        }
    }
    val topTint by animateColorAsState(lerp(coverColor, Color.Black, 0.25f), tween(450), label = "pt")
    val highlightBox by animateColorAsState(lerp(coverColor, Color(0xFFE94B7A), 0.42f), tween(450), label = "hb")

    if (showSpeed) PodcastSpeedSheet { showSpeed = false }
    if (showSleep) SleepTimerSheet { showSleep = false }
    if (showDevices) DevicesSheet { showDevices = false }
    if (showQueue) QueueSheet(contextName = effectiveShowName) { showQueue = false }
    if (showShare) {
        EpisodeShareSheet(
            context = context,
            episodeUri = uri,
            title = effectiveTitle,
            showName = effectiveShowName,
            coverUrl = effectiveCover,
            durationMs = effectiveDuration,
            positionMs = positionMs,
            tintColor = topTint,
            onDismiss = { showShare = false },
        )
    }
    if (showMenu) EpisodeOptionsSheet(
        song = song,
        finished = false,
        onPlay = { SongPlayer.play() },
        onMarkFinished = { played ->
            scope.launch {
                withContext(Dispatchers.IO) { runCatching { Graph.api.setEpisodePlayed(uri, played) } }
            }
        },
        onOpen = {
            if (!isFreeBook) navController.navigate(episodeRoute(uri, effectiveTitle))
        },
        onDismiss = { showMenu = false },
    )

    val scrollState = rememberScrollState()
    val pullToClose = com.music.spotui.ui.components.rememberPullToDismiss(
        PlayerSheet.open.value && scrollState.value == 0,
    ) { PlayerSheet.close() }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .pullToDismiss(pullToClose)
            .graphicsLayer { translationY = pullToClose.offset }
            .background(Brush.verticalGradient(listOf(topTint, lerp(topTint, AppBackground, 0.7f), AppBackground))),
    ) {
        val heroHeight = (maxHeight - 86.dp).coerceAtLeast(520.dp)
        val hasTranscript = validExtras?.transcript != null

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // ── Primary player viewport (sized so bottom card peeks above fold as scroll cue) ──
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(heroHeight),
            ) {
                // Top bar: chevron, "Playing from Podcast" + show name, overflow menu.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_down),
                        contentDescription = stringResource(R.string.a11y_close_player),
                        tint = Color.White,
                        modifier = Modifier.size(26.dp).clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { PlayerSheet.close() },
                    )
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                openEpisodeShow(navController, effectiveShowUri, uri, effectiveShowName)
                            },
                    ) {
                        Text(
                            if (isFreeBook) "Playing Audiobook" else "Playing from Podcast",
                            color = Color.White.copy(alpha = 0.75f),
                            fontSize = 11.5.sp,
                            maxLines = 1,
                        )
                        Text(
                            effectiveShowName,
                            color = Color.White,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.titleMarquee(iterations = 3),
                        )
                    }
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = stringResource(R.string.episode_options),
                        tint = Color.White,
                        modifier = Modifier.size(24.dp).pressable(0.9f) { showMenu = true },
                    )
                }

                // Center hero: focused short-paragraph live captions OR large episode cover artwork.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    if (hasTranscript && captionsEnabled) {
                        LiveCaptionsView(
                            transcript = validExtras!!.transcript!!,
                            positionMs = positionMs,
                            backgroundColor = topTint,
                            highlightColor = highlightBox,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        GlideImage(
                            model = effectiveCover,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            failure = placeholder(R.drawable.placeholder),
                            modifier = Modifier
                                .fillMaxWidth(0.80f)
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(10.dp)),
                        )
                    }
                }

                // Action pills row: Captions/Cover toggle when transcript is available.
                if (hasTranscript) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                    ) {
                        PlayerChipPill(
                            icon = Icons.Outlined.Subtitles,
                            label = if (captionsEnabled) "Captions" else "Show captions",
                            active = captionsEnabled,
                        ) { captionsEnabled = !captionsEnabled }
                    }
                }

                // Mini episode bar: cover thumbnail + marquee title / show name + save button.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                ) {
                    GlideImage(
                        model = effectiveCover,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        failure = placeholder(R.drawable.placeholder),
                        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)),
                    )
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(
                            effectiveTitle,
                            color = Color.White,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier.titleMarquee(iterations = 4),
                        )
                        Text(
                            effectiveShowName,
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { openEpisodeShow(navController, effectiveShowUri, uri, effectiveShowName) },
                        )
                    }
                    if (!isFreeBook) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(if (saved) AppAccent else Color.Transparent)
                                .border(if (saved) 0.dp else 1.6.dp, Color.White.copy(alpha = 0.7f), CircleShape)
                                .pressable(0.9f) { SongPlayer.setSaved(uri, !saved) },
                        ) {
                            Icon(
                                if (saved) Icons.Default.Check else Icons.Outlined.Add,
                                contentDescription = stringResource(if (saved) R.string.episode_unsave else R.string.episode_save),
                                tint = if (saved) Color.Black else Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                // Clean continuous progress bar with elapsed and total/remaining clocks.
                EpisodeProgressBar(
                    positionMs = positionMs,
                    durationMs = effectiveDuration,
                    onSeek = { target ->
                        positionMs = target
                        SongPlayer.seekTo(target)
                    },
                )

                // Podcast transport: bold 1×, −15s, Play/Pause, +15s, Sleep timer.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp).height(68.dp),
                ) {
                    Text(
                        stringResource(R.string.player_speed_chip, speedLabel(SongPlayer.speed.value)),
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .pressable(0.9f) { showSpeed = true }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                    SkipIcon(back = true)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .pressable(0.92f) {
                                if (playing) SongPlayer.pause() else SongPlayer.play()
                            },
                    ) {
                        com.music.spotui.ui.components.PlayPauseIcon(
                            playing = playing,
                            contentDescription = stringResource(if (playing) R.string.notif_action_pause else R.string.notif_action_play),
                            tint = Color.Black,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                    SkipIcon(back = false)
                    Icon(
                        Icons.Outlined.Timer,
                        contentDescription = stringResource(R.string.player_sleep_timer),
                        tint = if (SongPlayer.sleepEndsAt.value != null) AppAccent else Color.White,
                        modifier = Modifier.size(26.dp).pressable(0.9f) { showSleep = true },
                    )
                }

                // Bottom utility bar: Devices (left), Share + Queue (right).
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                ) {
                    Icon(
                        activeDeviceIcon(),
                        contentDescription = "Devices",
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(24.dp).pressable(0.9f) { showDevices = true },
                    )
                    Spacer(Modifier.weight(1f))
                    Icon(
                        Icons.Outlined.Share,
                        contentDescription = stringResource(R.string.a11y_share),
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(22.dp).pressable(0.9f) { showShare = true },
                    )
                    Spacer(Modifier.width(22.dp))
                    Icon(
                        Icons.AutoMirrored.Filled.FormatListBulleted,
                        contentDescription = "Queue",
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(24.dp).pressable(0.9f) { showQueue = true },
                    )
                }
            }

            // ── Below-the-fold scrollable cards (peeking visibly above bottom edge) ──
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                DarkPlayerCard {
                    Text("About the podcast", color = AppText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GlideImage(
                            model = validExtras?.showCover?.ifBlank { effectiveCover } ?: effectiveCover,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            failure = placeholder(R.drawable.placeholder),
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { openEpisodeShow(navController, effectiveShowUri, uri, effectiveShowName) },
                        )
                        Column(
                            Modifier
                                .weight(1f)
                                .padding(horizontal = 12.dp)
                                .clickable { openEpisodeShow(navController, effectiveShowUri, uri, effectiveShowName) },
                        ) {
                            Text(effectiveShowName, color = AppText, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (!validExtras?.showPublisher.isNullOrBlank()) {
                                Text(validExtras!!.showPublisher, color = AppMuted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (effectiveShowUri.startsWith("spotify:show:")) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .border(1.dp, if (showFollowed) Color.Transparent else Color.White.copy(alpha = 0.6f), RoundedCornerShape(50))
                                    .background(if (showFollowed) Color.White.copy(alpha = 0.14f) else Color.Transparent)
                                    .clickable { SongPlayer.setSaved(effectiveShowUri, !showFollowed) }
                                    .padding(horizontal = 16.dp, vertical = 7.dp),
                            ) {
                                Text(
                                    stringResource(if (showFollowed) R.string.show_following else R.string.show_follow),
                                    color = AppText,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                    val showDesc = validExtras?.showDescription.orEmpty()
                    if (showDesc.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        ExpandableCardText(showDesc, collapsedLines = 3)
                    }
                }

                DarkPlayerCard {
                    Text("About the episode", color = AppText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(effectiveTitle, color = AppText, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val dateStr = formatEpisodeReleaseDate(validExtras?.releaseIso.orEmpty())
                            if (dateStr.isNotBlank()) {
                                Text(dateStr, color = AppMuted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 2.dp))
                            }
                        }
                        if (!isFreeBook) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .padding(start = 10.dp)
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(if (saved) AppAccent else Color.Transparent)
                                    .border(if (saved) 0.dp else 1.4.dp, Color.White.copy(alpha = 0.65f), CircleShape)
                                    .clickable { SongPlayer.setSaved(uri, !saved) },
                            ) {
                                Icon(
                                    if (saved) Icons.Default.Check else Icons.Outlined.Add,
                                    contentDescription = null,
                                    tint = if (saved) Color.Black else AppText,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                    val epDesc = validExtras?.description.orEmpty()
                    if (epDesc.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        ExpandableCardText(epDesc, collapsedLines = 4)
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun DarkPlayerCard(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF1A1A1A))
            .padding(16.dp),
        content = content,
    )
}

@Composable
private fun ExpandableCardText(text: String, collapsedLines: Int) {
    var expanded by remember(text) { mutableStateOf(false) }
    var overflows by remember(text) { mutableStateOf(false) }
    Column(Modifier.animateContentSize(tween(200))) {
        Text(
            text = com.music.spotui.ui.components.rememberLinkedText(text, AppAccent),
            color = AppMuted,
            fontSize = 13.5.sp,
            lineHeight = 19.sp,
            maxLines = if (expanded) Int.MAX_VALUE else collapsedLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
        )
        if (overflows || expanded) {
            Text(
                stringResource(if (expanded) R.string.episode_show_less else R.string.episode_show_more),
                color = AppText,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 6.dp).clickable { expanded = !expanded },
            )
        }
    }
}

@Composable
private fun PlayerChipPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    dimmed: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) Color.White.copy(alpha = 0.24f) else Color.Black.copy(alpha = if (dimmed) 0.22f else 0.4f))
            .clickable(enabled = !dimmed, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = Color.White.copy(alpha = if (dimmed) 0.42f else 0.92f),
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            color = Color.White.copy(alpha = if (dimmed) 0.42f else 0.95f),
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun EpisodeProgressBar(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
) {
    var showRemaining by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val fraction = dragFraction ?: if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val shownMs = dragFraction?.let { (it * durationMs).toLong() } ?: positionMs

    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .pointerInput(durationMs) {
                    detectTapGestures { offset ->
                        if (durationMs > 0L) {
                            val f = (offset.x / size.width).coerceIn(0f, 1f)
                            onSeek((f * durationMs).toLong())
                        }
                    }
                }
                .pointerInput(durationMs) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            dragFraction = (offset.x / size.width).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            val f = dragFraction
                            dragFraction = null
                            if (f != null && durationMs > 0L) onSeek((f * durationMs).toLong())
                        },
                        onDragCancel = { dragFraction = null },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            dragFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxWidth().height(14.dp)) {
                val trackY = size.height / 2f
                val trackH = 3.dp.toPx()
                val thumbX = fraction * size.width
                drawLine(Color.White.copy(alpha = 0.25f), Offset(0f, trackY), Offset(size.width, trackY), strokeWidth = trackH, cap = StrokeCap.Round)
                drawLine(Color.White, Offset(0f, trackY), Offset(thumbX, trackY), strokeWidth = trackH, cap = StrokeCap.Round)
                drawCircle(Color.White, radius = 5.5.dp.toPx(), center = Offset(thumbX, trackY))
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(episodeClock(shownMs), color = Color.White.copy(alpha = 0.7f), fontSize = 11.5.sp)
            Text(
                if (showRemaining) "-" + episodeClock((durationMs - shownMs).coerceAtLeast(0L)) else episodeClock(durationMs),
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 11.5.sp,
                modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { showRemaining = !showRemaining },
            )
        }
    }
}

@Composable
private fun SkipIcon(back: Boolean) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(44.dp).pressable(0.9f) {
            SongPlayer.skipBy(if (back) -15_000L else 15_000L)
        },
    ) {
        Icon(
            imageVector = if (back) Icons.Default.RotateLeft else Icons.Default.RotateRight,
            contentDescription = stringResource(if (back) R.string.player_back_15 else R.string.player_forward_15),
            tint = Color.White,
            modifier = Modifier.size(36.dp),
        )
        Text(
            text = "15",
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
    }
}

internal fun episodeShowId(contextUri: String): String = when {
    contextUri.startsWith("spotify:show:") -> contextUri.removePrefix("spotify:show:")
    contextUri.startsWith("spotify:audiobook:") -> contextUri.removePrefix("spotify:audiobook:")
    else -> ""
}

internal fun openEpisodeShow(navController: NavController, contextUri: String, episodeUri: String, showName: String) {
    val known = episodeShowId(contextUri)
    if (known.isNotBlank()) {
        navController.navigate(showRoute(contextUri, showName))
        return
    }
    if (!episodeUri.startsWith("spotify:episode:") && !episodeUri.startsWith("spotify:chapter:")) return
    kotlinx.coroutines.MainScope().launch {
        val show = withContext(Dispatchers.IO) {
            runCatching { app.myspoti.host.android.MyspotiRuntime.api.podcasts.episode(episodeUri).show }.getOrNull()
        } ?: return@launch
        if (show.uri.substringAfterLast(':').isBlank()) return@launch
        runCatching { navController.navigate(showRoute(show.uri, show.name.ifBlank { showName })) }
    }
}
