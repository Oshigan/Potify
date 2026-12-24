package com.music.spotui.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import app.myspoti.engine.R
import app.myspoti.host.android.Covers as HostCovers
import app.myspoti.host.android.MyspotiRuntime
import com.bumptech.glide.Glide
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.bumptech.glide.integration.compose.placeholder
import com.music.spotui.data.api.LyricsApi
import com.music.spotui.data.entity.LyricLine
import com.music.spotui.di.Palette
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ShareTarget(
    val uri: String,
    val title: String,
    val subtitle: String = "",
    val coverUri: String = "",
    val openToLyrics: Boolean = false,
    val initialLyricRange: IntRange? = null,
    val initialLyricLines: List<LyricLine> = emptyList(),
    val initialLyricsTopColor: Int? = null,
) {
    val link: String get() {
        val parts = uri.split(':')
        if (parts.size >= 3 && parts[0] == "spotify") {
            return "https://open.spotify.com/${parts[1]}/${parts[2]}"
        }
        if (parts.size >= 3 && parts[0] == "ytmusic") {
            val id = parts.drop(2).joinToString(":")
            return when (parts[1]) {
                "playlist" -> "https://music.youtube.com/playlist?list=${id.removePrefix("VL")}"
                "track" -> "https://music.youtube.com/watch?v=$id"
                else -> "https://music.youtube.com/browse/$id"
            }
        }
        return uri
    }
}

/**
 * Spotify-style Share sheet: swipeable Song card (cover blur / color / gradient / custom photo)
 * and Lyrics quote card (with inline lyric range picker), plus Copy link / Share card / Share link / Code.
 */
object SpotifyCode {
    val request = MutableStateFlow<ShareTarget?>(null)

    fun show(target: ShareTarget) { request.value = target }

    fun copyLink(context: Context, uri: String) = copy(context, ShareTarget(uri, "").link)

    fun imageUrl(uri: String, background: Color, bars: String): String {
        val hex = String.format("%06X", background.toArgb() and 0xFFFFFF)
        return "https://scannables.scdn.co/uri/plain/png/$hex/$bars/640/$uri"
    }

    fun barsOn(background: Color) = if (background.luminance() > 0.45f) "black" else "white"

    suspend fun shareImage(context: Context, target: ShareTarget, background: Color, chooserTitle: String) {
        val file = withContext(Dispatchers.IO) {
            runCatching {
                val app = context.applicationContext
                val code = Glide.with(app).asBitmap().load(imageUrl(target.uri, background, barsOn(background))).submit().get()
                val cover = target.coverUri.takeIf { it.isNotBlank() }?.let {
                    runCatching { Glide.with(app).asBitmap().load(HostCovers.large(it)).submit(840, 840).get() }.getOrNull()
                }
                val w = 1080; val side = 840; val pad = 120
                val codeH = side * code.height / code.width.coerceAtLeast(1)
                val h = pad + (if (cover != null) side + 60 else 0) + codeH + pad
                val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val c = Canvas(out)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                c.drawColor(background.toArgb())
                var y = pad.toFloat()
                if (cover != null) {
                    val src = if (cover.config == Bitmap.Config.HARDWARE) cover.copy(Bitmap.Config.ARGB_8888, false) else cover
                    c.drawBitmap(src, null, RectF(((w - side) / 2).toFloat(), y, ((w + side) / 2).toFloat(), y + side), paint)
                    y += side + 60
                }
                val codeSrc = if (code.config == Bitmap.Config.HARDWARE) code.copy(Bitmap.Config.ARGB_8888, false) else code
                c.drawBitmap(codeSrc, null, RectF(((w - side) / 2).toFloat(), y, ((w + side) / 2).toFloat(), y + codeH), paint)
                val dir = File(context.cacheDir, "shared").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                File(dir, "spotify_code.png").also { f -> f.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            }.getOrNull()
        } ?: return
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TEXT, target.link)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun shareLink(context: Context, target: ShareTarget) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, target.link)
        context.startActivity(Intent.createChooser(send, context.getString(R.string.action_share_label)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalGlideComposeApi::class)
@Composable
fun SpotifyCodeSheet(target: ShareTarget, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val initialFilteredLyrics = remember(target.initialLyricLines) {
        target.initialLyricLines.filter { it.text.trim().isNotEmpty() && it.text.trim() != "♪" }
    }
    val hasInitialLyrics = initialFilteredLyrics.isNotEmpty()
    val isTrack = target.uri.startsWith("spotify:track:") || hasInitialLyrics || target.openToLyrics
    val coverLarge = remember(target.coverUri) {
        if (target.coverUri.isNotBlank()) HostCovers.large(target.coverUri) else ""
    }

    var primaryBg by remember(target.coverUri) {
        mutableStateOf(Palette.cachedFirst(target.coverUri) ?: Color(0xFF42172E))
    }
    var vibrantBg by remember(target.coverUri) {
        mutableStateOf(Palette.cachedSecond(target.coverUri) ?: Color(0xFFC81E68))
    }
    LaunchedEffect(target.coverUri) {
        if (target.coverUri.isNotBlank()) {
            Palette.firstColor(context, target.coverUri).let { primaryBg = it }
            Palette.secondColor(context, target.coverUri)?.let { vibrantBg = it }
        }
    }

    var bgMode by remember(target.uri) { mutableIntStateOf(0) }
    var customPhotoUri by remember(target.uri) { mutableStateOf<Uri?>(null) }
    var showCodeDialog by remember(target.uri) { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            customPhotoUri = uri
            bgMode = 3
        }
    }

    // Load lyrics automatically when sharing a track so the Lyrics card is ready to swipe to.
    var lyricsLoading by remember(target.uri, hasInitialLyrics) { mutableStateOf(isTrack && !hasInitialLyrics) }
    var lyricLines by remember(target.uri, initialFilteredLyrics) { mutableStateOf(initialFilteredLyrics) }
    val initTop = remember(target.initialLyricsTopColor) {
        target.initialLyricsTopColor?.let { Color(it) } ?: Color(0xFF8C1D48)
    }
    val initBottom = remember(initTop) {
        Color(
            red = (initTop.red * 0.55f).coerceIn(0f, 1f),
            green = (initTop.green * 0.55f).coerceIn(0f, 1f),
            blue = (initTop.blue * 0.55f).coerceIn(0f, 1f),
            alpha = 1f,
        )
    }
    var lyricsTopColor by remember(target.uri, target.initialLyricsTopColor) { mutableStateOf(initTop) }
    var lyricsBottomColor by remember(target.uri, target.initialLyricsTopColor) { mutableStateOf(initBottom) }
    var selectedRange by remember(target.uri, target.initialLyricRange) {
        mutableStateOf(target.initialLyricRange ?: (0..3))
    }
    var editingLyrics by remember(target.uri) { mutableStateOf(false) }

    LaunchedEffect(target.uri, hasInitialLyrics, target.initialLyricRange) {
        if (!isTrack) return@LaunchedEffect
        val trackId = target.uri.substringAfterLast(':')
        if (hasInitialLyrics) {
            if (target.initialLyricRange != null) {
                val s = target.initialLyricRange.first.coerceIn(0, initialFilteredLyrics.lastIndex)
                val e = target.initialLyricRange.last.coerceIn(s, initialFilteredLyrics.lastIndex)
                selectedRange = s..e
            } else {
                val posMs = if (SongPlayer.currentTrackId == trackId) SongPlayer.getCurrentPosition() else 0L
                val activeIdx = if (posMs > 0L) {
                    initialFilteredLyrics.indexOfLast { it.timeMs <= posMs }.coerceAtLeast(0)
                } else 0
                val start = activeIdx.coerceAtMost((initialFilteredLyrics.size - 1).coerceAtLeast(0))
                val end = (start + 3).coerceAtMost(initialFilteredLyrics.lastIndex)
                selectedRange = start..end
            }
            lyricsLoading = false
            return@LaunchedEffect
        }
        lyricsLoading = true
        val currentTrack = SongPlayer.currentLyricsTrack()?.takeIf { it.trackId == trackId }
        val req = currentTrack ?: withContext(Dispatchers.IO) {
            val meta = runCatching { MyspotiRuntime.api.catalog.track(target.uri) }.getOrNull()
            LyricsApi.Track(
                trackId = trackId,
                title = meta?.name?.ifBlank { null } ?: target.title,
                artist = meta?.artists?.joinToString(", ") { it.name }?.ifBlank { null } ?: target.subtitle,
                album = meta?.album?.name.orEmpty(),
                durationMs = meta?.durationMs ?: 0L,
                coverUrl = target.coverUri,
            )
        }
        val fetched = LyricsApi.known(req) ?: LyricsApi.fetch(req)
        val filtered = fetched?.lines.orEmpty().filter { it.text.trim().isNotEmpty() && it.text.trim() != "♪" }
        lyricLines = filtered
        fetched?.colors?.background?.let { bg ->
            val top = Color(bg)
            lyricsTopColor = top
            lyricsBottomColor = Color(
                red = (top.red * 0.55f).coerceIn(0f, 1f),
                green = (top.green * 0.55f).coerceIn(0f, 1f),
                blue = (top.blue * 0.55f).coerceIn(0f, 1f),
                alpha = 1f,
            )
        }
        if (filtered.isNotEmpty()) {
            if (target.initialLyricRange != null) {
                val s = target.initialLyricRange.first.coerceIn(0, filtered.lastIndex)
                val e = target.initialLyricRange.last.coerceIn(s, filtered.lastIndex)
                selectedRange = s..e
            } else {
                val posMs = if (SongPlayer.currentTrackId == trackId) SongPlayer.getCurrentPosition() else 0L
                val activeIdx = if (fetched?.synced == true && posMs > 0L) {
                    filtered.indexOfLast { it.timeMs <= posMs }.coerceAtLeast(0)
                } else {
                    0
                }
                val start = activeIdx.coerceAtMost((filtered.size - 1).coerceAtLeast(0))
                val end = (start + 3).coerceAtMost(filtered.lastIndex)
                selectedRange = start..end
            }
        }
        lyricsLoading = false
    }

    val pagerState = rememberPagerState(
        initialPage = if (isTrack && target.openToLyrics) 1 else 0,
        pageCount = { if (isTrack) 2 else 1 },
    )

    LookSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = tone(0xFF1F1F1F)) {
        if (showCodeDialog) {
            SpotifyCodeSubView(
                target = target,
                coverLarge = coverLarge,
                background = vibrantBg,
                onShareCode = {
                    val chooser = context.getString(R.string.action_share_label)
                    scope.launch { SpotifyCode.shareImage(context, target, vibrantBg, chooser); onDismiss() }
                },
                onBack = { showCodeDialog = false },
            )
            return@LookSheet
        }

        if (editingLyrics && isTrack) {
            LyricLinesPicker(
                lines = lyricLines,
                selectedRange = selectedRange,
                onSelectRange = { selectedRange = it },
                onDone = { editingLyrics = false },
            )
            return@LookSheet
        }

        val activeLyricTexts = remember(lyricLines, selectedRange) {
            if (lyricLines.isEmpty()) emptyList()
            else {
                val safeStart = selectedRange.first.coerceIn(0, lyricLines.lastIndex)
                val safeEnd = selectedRange.last.coerceIn(safeStart, lyricLines.lastIndex)
                lyricLines.subList(safeStart, safeEnd + 1).map { it.text.trim() }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HorizontalPager(
                state = pagerState,
                contentPadding = PaddingValues(horizontal = if (isTrack) 44.dp else 56.dp),
                pageSpacing = 14.dp,
                modifier = Modifier.fillMaxWidth(),
            ) { page ->
                if (page == 0) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        SongSharePreviewCard(
                            title = target.title,
                            subtitle = target.subtitle,
                            coverLarge = coverLarge,
                            bgMode = bgMode,
                            primaryBg = primaryBg,
                            vibrantBg = vibrantBg,
                            customPhotoUri = customPhotoUri,
                        )
                    }
                } else {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        LyricsSharePreviewCard(
                            title = target.title,
                            artist = target.subtitle,
                            coverLarge = coverLarge,
                            lines = activeLyricTexts,
                            loading = lyricsLoading,
                            topColor = lyricsTopColor,
                            bottomColor = lyricsBottomColor,
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            if (isTrack) {
                val shareLabels = listOf(stringResource(R.string.share_tab_song), stringResource(R.string.share_tab_lyrics))
                SlidingSegmentedTabs(
                    selectedIndex = pagerState.currentPage,
                    count = shareLabels.size,
                    onSelect = { idx -> scope.launch { pagerState.animateScrollToPage(idx) } },
                    containerColor = tone(0xFF2B2B2B),
                    indicatorColor = Color.White,
                    innerPadding = 2.dp,
                    equalWidth = true,
                    modifier = Modifier.width(248.dp).height(38.dp),
                ) { i, selected ->
                    val fg by androidx.compose.animation.animateColorAsState(
                        if (selected) Color.Black else Color.White,
                        animationSpec = androidx.compose.animation.core.tween(180),
                        label = "shareTabFg",
                    )
                    Text(
                        text = shareLabels[i],
                        color = fg,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(vertical = 7.dp),
                    )
                }
                Spacer(Modifier.height(14.dp))
            }

            if (!isTrack || pagerState.currentPage == 0) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Swatch 0: Blurred cover artwork
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .then(if (bgMode == 0) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
                            .clickable { bgMode = 0 },
                    ) {
                        if (coverLarge.isNotBlank()) {
                            GlideImage(
                                model = coverLarge,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Box(Modifier.fillMaxSize().background(Color(0xFF3A3A3A)))
                        }
                    }
                    // Swatch 1: Vibrant solid color
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(vibrantBg)
                            .then(if (bgMode == 1) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
                            .clickable { bgMode = 1 },
                    )
                    // Swatch 2: Deep palette gradient
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Brush.verticalGradient(listOf(primaryBg, Color(0xFF1A0E16))))
                            .then(if (bgMode == 2) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
                            .clickable { bgMode = 2 },
                    )
                    // Swatch 3: Custom background photo picker
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(tone(0xFF2B2B2B))
                            .then(if (bgMode == 3) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
                            .clickable {
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                    ) {
                        if (customPhotoUri != null && bgMode == 3) {
                            GlideImage(
                                model = customPhotoUri,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.AddPhotoAlternate,
                                contentDescription = null,
                                tint = AppText,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(tone(0xFF2B2B2B))
                        .clickable(enabled = lyricLines.isNotEmpty()) { editingLyrics = true }
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, tint = AppText, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.share_edit_lyrics),
                        color = AppText,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            val chooserTitle = stringResource(R.string.action_share_label)
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                ShareAction(Icons.Outlined.ContentCopy, stringResource(R.string.copy_link)) {
                    copy(context, target.link)
                    onDismiss()
                }
                ShareAction(Icons.Outlined.Image, stringResource(R.string.share_card_image)) {
                    scope.launch {
                        if (isTrack && pagerState.currentPage == 1 && activeLyricTexts.isNotEmpty()) {
                            ShareCard.shareLyricsCard(
                                context = context,
                                title = target.title,
                                artist = target.subtitle,
                                coverUri = target.coverUri,
                                lines = activeLyricTexts,
                                topArgb = lyricsTopColor.toArgb(),
                                bottomArgb = lyricsBottomColor.toArgb(),
                                chooserTitle = chooserTitle,
                            )
                        } else {
                            ShareCard.shareSongCard(
                                context = context,
                                title = target.title,
                                artist = target.subtitle,
                                coverUri = target.coverUri,
                                bgMode = bgMode,
                                primaryArgb = primaryBg.toArgb(),
                                vibrantArgb = vibrantBg.toArgb(),
                                customPhotoUri = customPhotoUri,
                                chooserTitle = chooserTitle,
                            )
                        }
                        onDismiss()
                    }
                }
                ShareAction(Icons.Outlined.Share, stringResource(R.string.share_link)) {
                    SpotifyCode.shareLink(context, target)
                    onDismiss()
                }
                if (target.uri.startsWith("spotify:")) {
                    ShareAction(Icons.Outlined.QrCode2, stringResource(R.string.share_spotify_code)) {
                        showCodeDialog = true
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun SongSharePreviewCard(
    title: String,
    subtitle: String,
    coverLarge: String,
    bgMode: Int,
    primaryBg: Color,
    vibrantBg: Color,
    customPhotoUri: Uri?,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .width(214.dp)
            .height(332.dp)
            .clip(RoundedCornerShape(16.dp))
            .clipToBounds(),
    ) {
        when (bgMode) {
            1 -> Box(Modifier.fillMaxSize().background(vibrantBg))
            2 -> Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(primaryBg, Color(0xFF141013))),
                ),
            )
            3 if customPhotoUri != null -> {
                GlideImage(
                    model = customPhotoUri,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.22f)))
            }
            else -> {
                Box(Modifier.fillMaxSize().background(Color(0xFF1A1A1A)))
                if (coverLarge.isNotBlank()) {
                    GlideImage(
                        model = coverLarge,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(20.dp) else Modifier),
                    )
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f)))
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth(0.84f)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xDA181818))
                .padding(12.dp),
        ) {
            if (coverLarge.isNotBlank()) {
                GlideImage(
                    model = coverLarge,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    loading = placeholder(R.drawable.placeholder),
                    failure = placeholder(R.drawable.placeholder),
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(4.dp)),
                )
            } else {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(4.dp)).background(tone(0xFF2A2A2A)))
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = title,
                color = Color.White,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 17.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = Color(0xFFB8B8B8),
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            PotifyCardBadge(iconSize = 15)
        }
    }
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun LyricsSharePreviewCard(
    title: String,
    artist: String,
    coverLarge: String,
    lines: List<String>,
    loading: Boolean,
    topColor: Color,
    bottomColor: Color,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(332.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.verticalGradient(listOf(topColor, bottomColor)))
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (coverLarge.isNotBlank()) {
                GlideImage(
                    model = coverLarge,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(36.dp).clip(RoundedCornerShape(6.dp)),
                )
                Spacer(Modifier.width(10.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = if (artist.isNotBlank()) "${stringResource(R.string.share_tab_song)} • $artist"
                else stringResource(R.string.share_tab_song)
                Text(
                    text = meta,
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 10.dp),
        ) {
            when {
                lines.isNotEmpty() -> {
                    val joined = lines.joinToString("\n")
                    val baseSize = remember(joined, lines.size) {
                        val len = joined.length
                        when {
                            lines.size == 1 && len <= 45 -> 30f
                            lines.size <= 2 && len <= 70 -> 26f
                            lines.size <= 3 && len <= 105 -> 23f
                            lines.size <= 4 && len <= 145 -> 20f
                            lines.size <= 6 && len <= 210 -> 17.5f
                            else -> 15.5f
                        }
                    }
                    var fittedSize by remember(joined, lines.size) { mutableStateOf(baseSize) }
                    Text(
                        text = joined,
                        color = Color.White,
                        fontSize = fittedSize.sp,
                        lineHeight = (fittedSize * 1.18f).sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 10,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { res ->
                            if ((res.didOverflowHeight || res.hasVisualOverflow) && fittedSize > 12.5f) {
                                fittedSize = (fittedSize - 1f).coerceAtLeast(12.5f)
                            }
                        },
                    )
                }
                loading -> Text(
                    text = stringResource(R.string.share_lyrics_loading),
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                else -> Text(
                    text = stringResource(R.string.share_lyrics_empty),
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        PotifyCardBadge(iconSize = 16)
    }
}

@Composable
private fun PotifyCardBadge(iconSize: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(
            painter = painterResource(R.drawable.ic_potify_widget_logo),
            contentDescription = null,
            colorFilter = ColorFilter.tint(Color.White),
            modifier = Modifier.size(iconSize.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = stringResource(R.string.brand_name),
            color = Color.White,
            fontSize = (iconSize - 3).sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun LyricLinesPicker(
    lines: List<LyricLine>,
    selectedRange: IntRange,
    onSelectRange: (IntRange) -> Unit,
    onDone: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.share_edit_lyrics), color = AppText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.share_lyrics_pick_hint), color = AppMuted, fontSize = 12.5.sp)
            }
            TextButton(onClick = onDone) {
                Text(stringResource(R.string.share_done), color = AppAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
            items(lines.size) { i ->
                val inRange = i in selectedRange
                Text(
                    text = lines[i].text,
                    color = if (inRange) Color.Black else AppText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (inRange) Color.White else tone(0xFF282828))
                        .clickable {
                            onSelectRange(
                                when {
                                    i in selectedRange && selectedRange.first == selectedRange.last -> i..i
                                    i in selectedRange -> if (i - selectedRange.first <= selectedRange.last - i) i..selectedRange.last else selectedRange.first..i
                                    else -> {
                                        val start = minOf(selectedRange.first, i)
                                        val end = maxOf(selectedRange.last, i)
                                        if (end - start <= 4) start..end else i..(i + 3).coerceAtMost(lines.lastIndex)
                                    }
                                },
                            )
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun SpotifyCodeSubView(
    target: ShareTarget,
    coverLarge: String,
    background: Color,
    onShareCode: () -> Unit,
    onBack: () -> Unit,
) {
    val bars = SpotifyCode.barsOn(background)
    val text = if (bars == "black") Color.Black else AppText
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth(0.82f).clip(RoundedCornerShape(16.dp)).background(background).padding(20.dp),
        ) {
            if (coverLarge.isNotBlank()) GlideImage(
                model = coverLarge, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(6.dp)),
            )
            Text(target.title, color = text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 14.dp))
            if (target.subtitle.isNotBlank()) Text(target.subtitle, color = text.copy(alpha = 0.75f), fontSize = 14.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            GlideImage(
                model = SpotifyCode.imageUrl(target.uri, background, bars),
                contentDescription = stringResource(R.string.spotify_code_description),
                contentScale = ContentScale.Fit,
                modifier = Modifier.padding(top = 14.dp).fillMaxWidth().aspectRatio(4f),
            )
        }
        Text(
            stringResource(R.string.spotify_code_hint),
            color = AppMuted,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp),
        )
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            ShareAction(Icons.Outlined.Image, stringResource(R.string.spotify_code_share_image), onClick = onShareCode)
            ShareAction(Icons.Outlined.Share, stringResource(R.string.accessibility_navigate_back), onClick = onBack)
        }
    }
}

private fun copy(context: Context, link: String) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Spotify", link))
    if (Build.VERSION.SDK_INT < 33) {
        android.widget.Toast.makeText(context, context.getString(R.string.link_copied), android.widget.Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun ShareAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(82.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp).clip(CircleShape).background(tone(0xFF2B2B2B))) {
            Icon(icon, contentDescription = null, tint = AppText, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, color = AppText, fontSize = 11.5.sp, textAlign = TextAlign.Center, maxLines = 2)
    }
}
