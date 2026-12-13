package com.music.spotui.ui.screens

import com.music.spotui.ui.theme.tone
import com.music.spotui.ui.theme.AppText

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.ui.components.pressable
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppSans
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.border
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * First screen of an app with no account in place: what Myspoti is, then the music account to use
 * ([AccountChoiceScreen]; on a TV, Spotify's own login page, shown by the engine), once [onLogin] is tapped. The logo, the name, what the app adds and
 * the button rise into place one after the other, over a soft green light that drifts.
 */
@Composable
fun WelcomeScreen(onLogin: () -> Unit) {
    // One entrance per part, a beat apart: logo, name, features, button.
    val parts = remember { List(4) { Animatable(0f) } }
    LaunchedEffect(Unit) {
        parts.forEachIndexed { i, a -> launch { delay(150L + i * 180L); a.animateTo(1f, tween(650, easing = FastOutSlowInEasing)) } }
    }
    fun Modifier.rise(i: Int) = graphicsLayer {
        val v = parts[i].value
        alpha = v
        translationY = (1f - v) * 24.dp.toPx()
    }
    Box(Modifier.fillMaxSize().background(Color(0xFF090C09))) {
        WelcomeMosaicBackdrop(Modifier.fillMaxSize())
        Glow(Modifier.fillMaxSize(), alpha = 0.36f)
        Box(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp, vertical = 24.dp)) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxWidth().align(Alignment.Center).padding(bottom = 128.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(144.dp)
                        .graphicsLayer {
                            val v = parts[0].value
                            alpha = v
                            val s = 0.85f + 0.15f * v
                            scaleX = s; scaleY = s
                        },
                ) {
                    Canvas(Modifier.matchParentSize()) {
                        val c = Offset(size.width / 2f, size.height / 2f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(AppAccent.copy(alpha = 0.30f), Color.Transparent),
                                center = c,
                                radius = size.minDimension * 0.56f,
                            ),
                            radius = size.minDimension * 0.56f,
                            center = c,
                        )
                        for (ring in 1..4) {
                            drawCircle(
                                color = AppAccent.copy(alpha = 0.12f - ring * 0.02f),
                                radius = size.minDimension * (0.28f + ring * 0.055f),
                                center = c,
                                style = Stroke(width = 1.dp.toPx()),
                            )
                        }
                    }
                    Image(
                        painter = painterResource(R.drawable.ic_potify_widget_logo),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(AppAccent),
                        modifier = Modifier.size(104.dp),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    stringResource(R.string.brand_name),
                    color = AppText,
                    fontFamily = AppSans,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 38.sp,
                    modifier = Modifier.rise(1),
                )
                Spacer(Modifier.height(24.dp))
                Box(Modifier.rise(2)) { Features() }
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter).rise(3),
            ) {
                // A TV remote: the button takes the focus at once and shows it (a white ring); a
                // focus with no look left nothing on screen to say what OK would do.
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val tv = remember { com.music.spotui.ui.tv.Tv.isTv(ctx) }
                // The account is chosen before any sign-in: Spotify's is no longer the first thing asked.
                val choosesAccount = Onboarding.welcomeChoosesAccount(tv)
                val focus = remember { androidx.compose.ui.focus.FocusRequester() }
                var focused by remember { mutableStateOf(false) }
                if (tv) LaunchedEffect(Unit) { delay(300); runCatching { focus.requestFocus() } }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .then(if (tv) Modifier.focusRequester(focus).onFocusChanged { focused = it.isFocused } else Modifier)
                        .pressable(0.96f, onClick = onLogin)
                        .clip(RoundedCornerShape(50))
                        .then(if (focused) Modifier.border(3.dp, Color.White, RoundedCornerShape(50)) else Modifier)
                        .background(AppAccent),
                ) {
                    Text(stringResource(if (choosesAccount) R.string.welcome_start else R.string.welcome_login), color = Color.Black, fontFamily = AppSans,
                        fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
                // Or the whole setup of another device of the user's, by its QR code (same Wi-Fi).
                var passing by remember { mutableStateOf(false) }
                var passFocused by remember { mutableStateOf(false) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .padding(top = 12.dp)
                        .fillMaxWidth()
                        .height(52.dp)
                        .onFocusChanged { passFocused = it.isFocused }
                        .pressable(0.96f, onClick = { passing = true })
                        .clip(RoundedCornerShape(50))
                        .background(tone(0xFF131513))
                        .border(
                            width = if (passFocused) 2.dp else 1.dp,
                            color = if (passFocused) Color.White else tone(0xFF2F342F),
                            shape = RoundedCornerShape(50),
                        )
                        .padding(horizontal = 20.dp),
                ) {
                    Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, tint = AppText, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        stringResource(R.string.pass_sign_in_with_device),
                        color = AppText,
                        fontFamily = AppSans,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                    )
                }
                if (passing) com.music.spotui.pass.PassReceiveDialog(onDismiss = { passing = false })
                // Spotify's sign-in is the account choice's to explain when it is not the next page.
                if (!choosesAccount) Text(
                    stringResource(R.string.welcome_privacy),
                    color = AppMuted, fontFamily = AppSans, fontSize = 13.sp, lineHeight = 18.sp,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(top = 14.dp),
                )
            }
        }
    }
}

@Volatile private var cachedWelcomeCovers: List<String> = emptyList()

@Composable
private fun rememberTopMusicAlbumCovers(): List<String> {
    val covers by produceState(initialValue = cachedWelcomeCovers) {
        val loaded = withContext(Dispatchers.IO) {
            if (cachedWelcomeCovers.size >= 16) return@withContext cachedWelcomeCovers
            val fromNetwork = fetchItunesTopAlbumCovers().ifEmpty { fetchDeezerTopAlbumCovers() }
            val fromCache = runCatching {
                com.music.spotui.data.api.ScreenCache.home.read()?.sections
                    ?.flatMap { it.items }
                    ?.mapNotNull { it.imageUrl.takeIf { url -> url.isNotBlank() } }
                    .orEmpty()
            }.getOrDefault(emptyList())
            (fromNetwork + fromCache).distinct().take(24).also {
                if (it.isNotEmpty()) cachedWelcomeCovers = it
            }
        }
        if (loaded.isNotEmpty()) value = loaded
    }
    return covers
}

private fun httpGetWelcomeJson(url: String): String? = runCatching {
    val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
        connectTimeout = 4_000
        readTimeout = 4_000
        setRequestProperty("Accept", "application/json")
    }
    try {
        if (conn.responseCode in 200..299) conn.inputStream.bufferedReader().use { it.readText() } else null
    } finally {
        conn.disconnect()
    }
}.getOrNull()

private fun fetchItunesTopAlbumCovers(): List<String> {
    val body = httpGetWelcomeJson("https://itunes.apple.com/us/rss/topalbums/limit=25/json") ?: return emptyList()
    return runCatching {
        val entries = org.json.JSONObject(body).optJSONObject("feed")?.optJSONArray("entry") ?: return emptyList()
        buildList {
            for (i in 0 until entries.length()) {
                val imgs = entries.optJSONObject(i)?.optJSONArray("im:image") ?: continue
                val url = imgs.optJSONObject(imgs.length() - 1)?.optString("label").orEmpty()
                if (url.isNotBlank()) add(url.replace("170x170bb", "300x300bb"))
            }
        }
    }.getOrDefault(emptyList())
}

private fun fetchDeezerTopAlbumCovers(): List<String> {
    val body = httpGetWelcomeJson("https://api.deezer.com/chart/0/albums?limit=25") ?: return emptyList()
    return runCatching {
        val data = org.json.JSONObject(body).optJSONArray("data") ?: return emptyList()
        buildList {
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val url = item.optString("cover_medium").ifBlank { item.optString("cover_big") }
                if (url.isNotBlank()) add(url)
            }
        }
    }.getOrDefault(emptyList())
}

/** Faint top-half tile grid showing top music album artwork behind the Welcome glow. */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun WelcomeMosaicBackdrop(modifier: Modifier = Modifier) {
    val covers = rememberTopMusicAlbumCovers()
    val tints = remember {
        listOf(
            Color(0xFF1A2920), Color(0xFF1C232A), Color(0xFF21241B), Color(0xFF182423),
            Color(0xFF221E26), Color(0xFF182B1E), Color(0xFF1D2227), Color(0xFF24231C),
        )
    }
    BoxWithConstraints(modifier) {
        val cols = 4
        val gap = 10.dp
        val tile = (maxWidth - gap * (cols + 1)) / cols
        val rows = ((maxHeight * 0.56f) / (tile + gap)).toInt().coerceAtLeast(3)
        Column(
            verticalArrangement = Arrangement.spacedBy(gap),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = gap)
                .graphicsLayer { translationY = gap.toPx() - tile.toPx() * 0.25f },
        ) {
            for (r in 0 until rows) {
                val fade = (1f - (r.toFloat() / rows)).coerceIn(0.18f, 1f)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    for (c in 0 until cols) {
                        val idx = r * cols + c
                        val coverUrl = if (covers.isNotEmpty()) covers[idx % covers.size] else null
                        Box(
                            modifier = Modifier
                                .size(tile)
                                .clip(RoundedCornerShape(12.dp))
                                .background(tints[idx % tints.size].copy(alpha = 0.65f * fade)),
                        ) {
                            if (coverUrl != null) {
                                GlideImage(
                                    model = coverUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .alpha(0.56f * fade),
                                )
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .background(Color(0xFF0A1D12).copy(alpha = 0.26f)),
                                )
                            }
                        }
                    }
                }
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color(0xFF090C09).copy(alpha = 0.28f),
                        0.48f to Color(0xFF090C09).copy(alpha = 0.86f),
                        0.70f to Color(0xFF090C09),
                        1f to Color(0xFF090C09),
                    ),
                ),
        )
    }
}

/** Multi-orb flowing green aurora gradient in the background (Gemini-style drift & pulse). */
@Composable
internal fun Glow(modifier: Modifier = Modifier, alpha: Float = 0.30f) {
    // "Remove animations": the light stays where it starts.
    val reduce = com.music.spotui.ui.look.rememberReduceMotion()
    val phase1: Float
    val phase2: Float
    val pulse: Float
    if (reduce) {
        phase1 = 0f
        phase2 = 0f
        pulse = 0f
    } else {
        val t = rememberInfiniteTransition(label = "glow")
        phase1 = t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(9_000, easing = LinearEasing)), label = "phase1").value
        phase2 = t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(13_000, easing = LinearEasing)), label = "phase2").value
        pulse = t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(6_500, easing = LinearEasing)), label = "pulse").value
    }
    Canvas(modifier) {
        val w = size.width
        val h = size.height

        val c1 = Offset(w * (0.50f + 0.28f * sin(phase1)), h * (0.28f + 0.13f * cos(phase1 * 0.9f)))
        val r1 = w * (0.78f + 0.10f * sin(pulse))
        val a1 = (alpha * (0.95f + 0.18f * cos(pulse))).coerceIn(0f, 1f)
        drawCircle(
            Brush.radialGradient(
                listOf(AppAccent.copy(alpha = a1), AppAccent.copy(alpha = a1 * 0.40f), Color.Transparent),
                center = c1,
                radius = r1,
            ),
            radius = r1,
            center = c1,
        )

        val c2 = Offset(w * (0.50f - 0.32f * cos(phase2)), h * (0.22f + 0.16f * sin(phase2 * 0.85f)))
        val r2 = w * (0.72f + 0.08f * cos(pulse * 1.2f))
        val a2 = (alpha * 0.85f).coerceIn(0f, 1f)
        val mint = Color(0xFF00C982)
        drawCircle(
            Brush.radialGradient(
                listOf(mint.copy(alpha = a2), mint.copy(alpha = a2 * 0.38f), Color.Transparent),
                center = c2,
                radius = r2,
            ),
            radius = r2,
            center = c2,
        )

        val c3 = Offset(w * (0.50f + 0.24f * sin(phase2 * 1.3f + 1.2f)), h * (0.40f + 0.10f * cos(phase1)))
        val r3 = w * 0.88f
        val a3 = (alpha * 0.90f).coerceIn(0f, 1f)
        val deep = Color(0xFF0F8F46)
        drawCircle(
            Brush.radialGradient(
                listOf(deep.copy(alpha = a3), deep.copy(alpha = a3 * 0.35f), Color.Transparent),
                center = c3,
                radius = r3,
            ),
            radius = r3,
            center = c3,
        )
    }
}

/** "Your music," then what Myspoti adds to it, one feature after the other. */
@Composable
private fun Features() {
    val features = listOf(
        // What the app is now: a player for the sources the user picks, not an ad blocker; music videos are gone.
        stringResource(R.string.welcome_rotate_sources),
        stringResource(R.string.welcome_rotate_lyrics),
        stringResource(R.string.welcome_rotate_mix),
        stringResource(R.string.welcome_rotate_offline),
    )
    var index by remember { mutableIntStateOf(0) }
    val reduce = com.music.spotui.ui.look.rememberReduceMotion()
    LaunchedEffect(Unit) {
        delay(1_200)
        while (true) { delay(2_400); index = (index + 1) % features.size }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.welcome_lead), color = AppText.copy(alpha = 0.7f), fontFamily = AppSans,
            fontSize = 17.sp, textAlign = TextAlign.Center)
        AnimatedContent(
            targetState = index,
            transitionSpec = {
                if (reduce) EnterTransition.None togetherWith ExitTransition.None
                else (slideInVertically(tween(400, easing = FastOutSlowInEasing)) { it / 2 } + fadeIn(tween(400))) togetherWith
                    (slideOutVertically(tween(400, easing = FastOutSlowInEasing)) { -it / 2 } + fadeOut(tween(250)))
            },
            label = "feature",
        ) { i ->
            Text(features[i], color = AppText, fontFamily = AppSans, fontWeight = FontWeight.Bold, fontSize = 19.sp,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 2.dp))
        }
    }
}
