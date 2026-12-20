package com.music.spotui.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import app.myspoti.engine.R
import com.bumptech.glide.Glide
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.di.Palette
import com.music.spotui.ui.theme.AppSans
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class StatsShareArtist(
    val rank: Int,
    val name: String,
    val imageUrl: String,
)

data class StatsShareSong(
    val rank: Int,
    val title: String,
    val imageUrl: String,
    val playCount: Int? = null,
)

data class StatsSharePayload(
    val dateLabel: String,
    val artists: List<StatsShareArtist>,
    val songs: List<StatsShareSong>,
    val summaryText: String,
)

private val SummaryCardBg = Color(0xFF282828)
private val DefaultSongsCardBg = Color(0xFF4A231E)
private val DefaultArtistsCardBg = Color(0xFF1A1B1C)

/**
 * Swipeable 3-card Listening Stats share sheet matching Spotify's mobile recap cards:
 * 0 = Summary card (charcoal, #1 artist circle + Top artists, bold date, Top songs + tilted #1 cover)
 * 1 = Top songs card (dominant #1 cover tint, big #1 hero + rows 2..5 with square covers)
 * 2 = Top artists card (dark tint, big #1 hero + rows 2..5 with circular avatars)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsShareSheet(
    payload: StatsSharePayload,
    initialPage: Int = 0,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val pagerState = rememberPagerState(initialPage = initialPage.coerceIn(0, 2), pageCount = { 3 })
    val dateUpper = remember(payload.dateLabel) { payload.dateLabel.uppercase(Locale.getDefault()) }
    val topSongCover = payload.songs.firstOrNull()?.imageUrl.orEmpty()
    val topArtistCover = payload.artists.firstOrNull()?.imageUrl.orEmpty()
    var songCardBg by remember(topSongCover) {
        mutableStateOf(Palette.cachedFirst(topSongCover)?.let { darkenTint(it, 0.56f) } ?: DefaultSongsCardBg)
    }
    var artistCardBg by remember(topArtistCover) {
        mutableStateOf(DefaultArtistsCardBg)
    }
    LaunchedEffect(topSongCover) {
        if (topSongCover.isBlank()) return@LaunchedEffect
        val (first, _) = Palette.warm(context, topSongCover)
        if (first != null) songCardBg = darkenTint(first, 0.56f)
    }
    LaunchedEffect(topArtistCover) {
        if (topArtistCover.isBlank()) return@LaunchedEffect
        val (first, _) = Palette.warm(context, topArtistCover)
        if (first != null) artistCardBg = darkenTint(first, 0.24f)
    }

    val footerText = stringResource(R.string.stats_share_my_stats)
    val chooserTitle = stringResource(R.string.a11y_share)
    val copiedToast = stringResource(R.string.stats_copied)
    var busy by remember { mutableStateOf(false) }

    LookSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tone(0xFF1F1F1F),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HorizontalPager(
                state = pagerState,
                contentPadding = PaddingValues(horizontal = 42.dp),
                pageSpacing = 14.dp,
                modifier = Modifier.fillMaxWidth(),
            ) { page ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when (page) {
                        0 -> StatsSummaryCard(dateUpper, payload.artists.take(5), payload.songs.take(5), footerText)
                        1 -> StatsTopSongsCard(dateUpper, payload.songs.take(5), songCardBg, footerText)
                        else -> StatsTopArtistsCard(dateUpper, payload.artists.take(5), artistCardBg, footerText)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Subtle page indicator dots.
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(3) { idx ->
                    val active = pagerState.currentPage == idx
                    Box(
                        Modifier
                            .size(width = if (active) 16.dp else 6.dp, height = 6.dp)
                            .clip(CircleShape)
                            .background(if (active) Color.White else Color.White.copy(alpha = 0.28f)),
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            ) {
                StatsShareAction(Icons.Outlined.ContentCopy, stringResource(R.string.stats_share_copy)) {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("Listening stats", payload.summaryText.ifBlank { payload.dateLabel }))
                    Toast.makeText(context, copiedToast, Toast.LENGTH_SHORT).show()
                }
                StatsShareAction(Icons.Outlined.Image, stringResource(R.string.stats_share_image)) {
                    if (busy) return@StatsShareAction
                    busy = true
                    val currentPage = pagerState.currentPage
                    val bgArgb = (if (currentPage == 1) songCardBg else if (currentPage == 2) artistCardBg else SummaryCardBg).toArgb()
                    scope.launch {
                        try {
                            shareStatsCardPng(context, payload, currentPage, dateUpper, bgArgb, footerText, chooserTitle)
                        } finally {
                            busy = false
                        }
                    }
                }
                StatsShareAction(Icons.Outlined.Share, stringResource(R.string.stats_share_text)) {
                    val send = Intent(Intent.ACTION_SEND)
                        .setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, payload.summaryText.ifBlank { payload.dateLabel })
                    context.startActivity(Intent.createChooser(send, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
    }
}

private fun darkenTint(color: Color, factor: Float): Color = Color(
    red = (color.red * factor).coerceIn(0f, 1f),
    green = (color.green * factor).coerceIn(0f, 1f),
    blue = (color.blue * factor).coerceIn(0f, 1f),
    alpha = 1f,
)

@Composable
private fun StatsShareAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(50.dp).clip(CircleShape).background(tone(0xFF2D2D2D)),
        ) {
            Icon(icon, contentDescription = label, tint = AppText, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = label,
            color = AppText,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
private fun StatsCardFooter(label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Image(
            painter = painterResource(R.drawable.ic_potify_widget_logo),
            contentDescription = null,
            colorFilter = ColorFilter.tint(Color.White),
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.92f),
            fontFamily = AppSans,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 9.5.sp,
            letterSpacing = 0.3.sp,
        )
    }
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun StatsSummaryCard(
    dateUpper: String,
    artists: List<StatsShareArtist>,
    songs: List<StatsShareSong>,
    footerText: String,
) {
    val leadArtist = artists.firstOrNull()
    val leadSong = songs.firstOrNull()
    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(9f / 14.5f)
            .clip(RoundedCornerShape(16.dp))
            .background(SummaryCardBg)
            .padding(horizontal = 16.dp, vertical = 18.dp),
    ) {
        // Top half: circular #1 artist avatar left + Top artists 1..5 right
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(104.dp)
                    .graphicsLayer { translationX = -22.dp.toPx() }
                    .clip(CircleShape)
                    .background(Color(0xFF3A3A3A)),
            ) {
                if (!leadArtist?.imageUrl.isNullOrBlank()) {
                    GlideImage(
                        model = leadArtist!!.imageUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Column(Modifier.weight(1f).graphicsLayer { translationX = -8.dp.toPx() }) {
                Text(
                    stringResource(R.string.stats_top_artists_screen),
                    color = Color.White,
                    fontFamily = AppSans,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                )
                Spacer(Modifier.height(4.dp))
                artists.forEachIndexed { idx, a ->
                    Text(
                        text = "${idx + 1}  ${a.name}",
                        color = if (idx == 0) Color.White else Color.White.copy(alpha = 0.85f),
                        fontFamily = AppSans,
                        fontWeight = if (idx == 0) FontWeight.ExtraBold else FontWeight.Medium,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Middle bold date header
        Text(
            text = dateUpper,
            color = Color.White,
            fontFamily = AppSans,
            fontWeight = FontWeight.Black,
            fontSize = 31.sp,
            letterSpacing = (-0.8).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        // Bottom half: Top songs 1..5 left + tilted square #1 cover right
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.weight(1f).padding(end = 6.dp)) {
                Text(
                    stringResource(R.string.stats_top_songs_screen),
                    color = Color.White,
                    fontFamily = AppSans,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                )
                Spacer(Modifier.height(4.dp))
                songs.forEachIndexed { idx, s ->
                    Text(
                        text = "${idx + 1}  ${s.title}",
                        color = if (idx == 0) Color.White else Color.White.copy(alpha = 0.85f),
                        fontFamily = AppSans,
                        fontWeight = if (idx == 0) FontWeight.ExtraBold else FontWeight.Medium,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(92.dp)
                    .graphicsLayer {
                        rotationZ = 6f
                        translationX = 14.dp.toPx()
                    }
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFF3A3A3A)),
            ) {
                if (!leadSong?.imageUrl.isNullOrBlank()) {
                    GlideImage(
                        model = leadSong!!.imageUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        StatsCardFooter(footerText)
    }
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun StatsTopSongsCard(
    dateUpper: String,
    songs: List<StatsShareSong>,
    bgColor: Color,
    footerText: String,
) {
    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(9f / 14.5f)
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .padding(horizontal = 16.dp, vertical = 18.dp),
    ) {
        Text(
            text = "$dateUpper · ${stringResource(R.string.stats_top_songs_screen)}",
            color = Color.White,
            fontFamily = AppSans,
            fontWeight = FontWeight.Black,
            fontSize = 18.sp,
            letterSpacing = (-0.4).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            songs.forEachIndexed { idx, s ->
                if (idx == 0) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "1",
                            color = Color.White.copy(alpha = 0.9f),
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            modifier = Modifier.width(14.dp),
                        )
                        Column(Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                s.title,
                                color = Color.White,
                                fontFamily = AppSans,
                                fontWeight = FontWeight.Black,
                                fontSize = 23.sp,
                                lineHeight = 26.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            s.playCount?.takeIf { it > 0 }?.let { c ->
                                Text(
                                    stringResource(R.string.recap_plays, c),
                                    color = Color.White.copy(alpha = 0.78f),
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(top = 3.dp),
                                )
                            }
                        }
                        Box(
                            Modifier
                                .size(78.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.Black.copy(alpha = 0.25f)),
                        ) {
                            if (s.imageUrl.isNotBlank()) {
                                GlideImage(
                                    model = s.imageUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "${idx + 1}",
                            color = Color.White.copy(alpha = 0.9f),
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            modifier = Modifier.width(16.dp),
                        )
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                s.title,
                                color = Color.White,
                                fontFamily = AppSans,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            s.playCount?.takeIf { it > 0 }?.let { c ->
                                Text(
                                    stringResource(R.string.recap_plays, c),
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = 10.5.sp,
                                )
                            }
                        }
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color.Black.copy(alpha = 0.25f)),
                        ) {
                            if (s.imageUrl.isNotBlank()) {
                                GlideImage(
                                    model = s.imageUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            }
        }

        StatsCardFooter(footerText)
    }
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun StatsTopArtistsCard(
    dateUpper: String,
    artists: List<StatsShareArtist>,
    bgColor: Color,
    footerText: String,
) {
    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(9f / 14.5f)
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .padding(horizontal = 16.dp, vertical = 18.dp),
    ) {
        Text(
            text = "$dateUpper · ${stringResource(R.string.stats_top_artists_screen)}",
            color = Color.White,
            fontFamily = AppSans,
            fontWeight = FontWeight.Black,
            fontSize = 18.sp,
            letterSpacing = (-0.4).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            artists.forEachIndexed { idx, a ->
                if (idx == 0) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "1",
                            color = Color.White.copy(alpha = 0.9f),
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            modifier = Modifier.width(14.dp),
                        )
                        Text(
                            a.name,
                            color = Color.White,
                            fontFamily = AppSans,
                            fontWeight = FontWeight.Black,
                            fontSize = 23.sp,
                            lineHeight = 26.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 10.dp),
                        )
                        Box(
                            Modifier
                                .size(82.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.12f)),
                        ) {
                            if (a.imageUrl.isNotBlank()) {
                                GlideImage(
                                    model = a.imageUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "${idx + 1}",
                            color = Color.White.copy(alpha = 0.9f),
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            modifier = Modifier.width(16.dp),
                        )
                        Text(
                            a.name,
                            color = Color.White,
                            fontFamily = AppSans,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.12f)),
                        ) {
                            if (a.imageUrl.isNotBlank()) {
                                GlideImage(
                                    model = a.imageUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            }
        }

        StatsCardFooter(footerText)
    }
}

private suspend fun loadBitmap(context: Context, url: String, sizePx: Int): Bitmap? {
    if (url.isBlank()) return null
    return runCatching {
        val raw = Glide.with(context.applicationContext).asBitmap().load(url).submit(sizePx, sizePx).get()
        if (raw.config == Bitmap.Config.HARDWARE) raw.copy(Bitmap.Config.ARGB_8888, false) else raw
    }.getOrNull()
}

private fun drawRoundedBitmap(canvas: Canvas, bmp: Bitmap, dst: RectF, radius: Float) {
    val path = Path().apply { addRoundRect(dst, radius, radius, Path.Direction.CW) }
    canvas.save()
    canvas.clipPath(path)
    canvas.drawBitmap(bmp, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    canvas.restore()
}

private fun drawCircleBitmap(canvas: Canvas, bmp: Bitmap, cx: Float, cy: Float, radius: Float) {
    val scaled = Bitmap.createScaledBitmap(bmp, (radius * 2).toInt().coerceAtLeast(1), (radius * 2).toInt().coerceAtLeast(1), true)
    val shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    val matrix = android.graphics.Matrix().apply { setTranslate(cx - radius, cy - radius) }
    shader.setLocalMatrix(matrix)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader }
    canvas.drawCircle(cx, cy, radius, paint)
}

private fun drawFooterOnCanvas(canvas: Canvas, context: Context, w: Int, h: Int, pad: Float, footerText: String) {
    val logoSize = 64f
    val footerY = h - pad - logoSize / 2f
    ContextCompat.getDrawable(context, R.drawable.ic_potify_widget_logo)?.let { d ->
        d.setTint(android.graphics.Color.WHITE)
        d.setBounds(pad.toInt(), (footerY - logoSize / 2f).toInt(), (pad + logoSize).toInt(), (footerY + logoSize / 2f).toInt())
        d.draw(canvas)
    }
    val fp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(235, 255, 255, 255)
        textSize = 36f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.RIGHT
        letterSpacing = 0.04f
    }
    canvas.drawText(footerText, w - pad, footerY + 13f, fp)
}

private suspend fun shareStatsCardPng(
    context: Context,
    payload: StatsSharePayload,
    page: Int,
    dateUpper: String,
    bgArgb: Int,
    footerText: String,
    chooserTitle: String,
) {
    val file = withContext(Dispatchers.IO) {
        runCatching {
            val w = 1080
            val h = 1740
            val pad = 74f
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgArgb }
            c.drawRoundRect(rect, 60f, 60f, bgPaint)

            val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            val normal = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            val artists = payload.artists.take(5)
            val songs = payload.songs.take(5)
            val topArtistsTitle = context.getString(R.string.stats_top_artists_screen)
            val topSongsTitle = context.getString(R.string.stats_top_songs_screen)

            when (page) {
                0 -> {
                    val artistBmp = artists.firstOrNull()?.imageUrl?.let { loadBitmap(context, it, 520) }
                    val songBmp = songs.firstOrNull()?.imageUrl?.let { loadBitmap(context, it, 520) }
                    // Top artist avatar + list
                    val circleR = 205f
                    if (artistBmp != null) drawCircleBitmap(c, artistBmp, 110f, 360f, circleR)
                    else c.drawCircle(110f, 360f, circleR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3A3A3A.toInt() })

                    val listX = 360f
                    c.drawText(topArtistsTitle, listX, 230f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.WHITE; textSize = 54f; typeface = bold
                    })
                    artists.forEachIndexed { i, a ->
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = if (i == 0) android.graphics.Color.WHITE else 0xFFDADADA.toInt()
                            textSize = 40f
                            typeface = if (i == 0) bold else normal
                        }
                        val ell = TextPaint(p)
                        val line = android.text.TextUtils.ellipsize("${i + 1}  ${a.name}", ell, w - pad - listX, android.text.TextUtils.TruncateAt.END).toString()
                        c.drawText(line, listX, 295f + i * 56f, p)
                    }

                    // Bold middle date header
                    val dp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.WHITE; textSize = 112f; typeface = bold; letterSpacing = -0.02f
                    }
                    val dateLine = android.text.TextUtils.ellipsize(dateUpper, dp, w - pad * 2, android.text.TextUtils.TruncateAt.END).toString()
                    c.drawText(dateLine, pad, 860f, dp)

                    // Top songs list + tilted square cover
                    c.drawText(topSongsTitle, pad, 1110f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.WHITE; textSize = 54f; typeface = bold
                    })
                    songs.forEachIndexed { i, s ->
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = if (i == 0) android.graphics.Color.WHITE else 0xFFDADADA.toInt()
                            textSize = 40f
                            typeface = if (i == 0) bold else normal
                        }
                        val line = android.text.TextUtils.ellipsize("${i + 1}  ${s.title}", TextPaint(p), 580f, android.text.TextUtils.TruncateAt.END).toString()
                        c.drawText(line, pad, 1175f + i * 56f, p)
                    }
                    c.save()
                    val coverRect = RectF(690f, 1085f, 1050f, 1445f)
                    c.rotate(6f, coverRect.centerX(), coverRect.centerY())
                    if (songBmp != null) drawRoundedBitmap(c, songBmp, coverRect, 24f)
                    else c.drawRoundRect(coverRect, 24f, 24f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3A3A3A.toInt() })
                    c.restore()
                }
                1 -> {
                    val header = "$dateUpper · $topSongsTitle"
                    val hp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.WHITE; textSize = 68f; typeface = bold; letterSpacing = -0.02f
                    }
                    c.drawText(android.text.TextUtils.ellipsize(header, hp, w - pad * 2, android.text.TextUtils.TruncateAt.END).toString(), pad, 160f, hp)
                    var y = 320f
                    songs.forEachIndexed { i, s ->
                        val bmp = loadBitmap(context, s.imageUrl, if (i == 0) 360 else 180)
                        if (i == 0) {
                            c.drawText("1", pad, y + 60f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; textSize = 46f; typeface = bold })
                            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; textSize = 82f; typeface = bold }
                            val layout = StaticLayout.Builder.obtain(s.title, 0, s.title.length, tp, 520)
                                .setMaxLines(2).setEllipsize(android.text.TextUtils.TruncateAt.END)
                                .setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
                            c.save()
                            c.translate(pad + 60f, y)
                            layout.draw(c)
                            c.restore()
                            s.playCount?.takeIf { it > 0 }?.let { cnt ->
                                c.drawText(context.getString(R.string.recap_plays, cnt), pad + 60f, y + layout.height + 50f,
                                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD0D0D0.toInt(); textSize = 38f; typeface = normal })
                            }
                            val dst = RectF(w - pad - 300f, y - 10f, w - pad, y + 290f)
                            if (bmp != null) drawRoundedBitmap(c, bmp, dst, 22f)
                            else c.drawRoundRect(dst, 22f, 22f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x44000000 })
                            y += 380f
                        } else {
                            c.drawText("${i + 1}", pad, y + 92f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; textSize = 46f; typeface = bold })
                            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; textSize = 52f; typeface = bold }
                            val titleLine = android.text.TextUtils.ellipsize(s.title, tp, 660f, android.text.TextUtils.TruncateAt.END).toString()
                            c.drawText(titleLine, pad + 65f, y + 72f, tp)
                            s.playCount?.takeIf { it > 0 }?.let { cnt ->
                                c.drawText(context.getString(R.string.recap_plays, cnt), pad + 65f, y + 124f,
                                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD0D0D0.toInt(); textSize = 38f; typeface = normal })
                            }
                            val dst = RectF(w - pad - 156f, y, w - pad, y + 156f)
                            if (bmp != null) drawRoundedBitmap(c, bmp, dst, 16f)
                            else c.drawRoundRect(dst, 16f, 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x44000000 })
                            y += 206f
                        }
                    }
                }
                else -> {
                    val header = "$dateUpper · $topArtistsTitle"
                    val hp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.WHITE; textSize = 68f; typeface = bold; letterSpacing = -0.02f
                    }
                    c.drawText(android.text.TextUtils.ellipsize(header, hp, w - pad * 2, android.text.TextUtils.TruncateAt.END).toString(), pad, 160f, hp)
                    var y = 320f
                    artists.forEachIndexed { i, a ->
                        val bmp = loadBitmap(context, a.imageUrl, if (i == 0) 360 else 180)
                        if (i == 0) {
                            c.drawText("1", pad, y + 60f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; textSize = 46f; typeface = bold })
                            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; textSize = 84f; typeface = bold }
                            val layout = StaticLayout.Builder.obtain(a.name, 0, a.name.length, tp, 520)
                                .setMaxLines(2).setEllipsize(android.text.TextUtils.TruncateAt.END)
                                .setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
                            c.save()
                            c.translate(pad + 60f, y)
                            layout.draw(c)
                            c.restore()
                            val cx = w - pad - 150f
                            val cy = y + 140f
                            if (bmp != null) drawCircleBitmap(c, bmp, cx, cy, 150f)
                            else c.drawCircle(cx, cy, 150f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x22FFFFFF })
                            y += 380f
                        } else {
                            c.drawText("${i + 1}", pad, y + 92f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; textSize = 46f; typeface = bold })
                            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; textSize = 54f; typeface = bold }
                            val nameLine = android.text.TextUtils.ellipsize(a.name, tp, 660f, android.text.TextUtils.TruncateAt.END).toString()
                            c.drawText(nameLine, pad + 65f, y + 96f, tp)
                            val cx = w - pad - 78f
                            val cy = y + 78f
                            if (bmp != null) drawCircleBitmap(c, bmp, cx, cy, 78f)
                            else c.drawCircle(cx, cy, 78f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x22FFFFFF })
                            y += 206f
                        }
                    }
                }
            }

            drawFooterOnCanvas(c, context, w, h, pad, footerText)

            val dir = File(context.cacheDir, "shared").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            File(dir, "listening_stats_$page.png").also { f ->
                f.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }.getOrNull()
    } ?: return
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_TEXT, payload.summaryText.ifBlank { payload.dateLabel })
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
