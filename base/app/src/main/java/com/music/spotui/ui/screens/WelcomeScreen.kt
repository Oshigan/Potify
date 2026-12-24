package com.music.spotui.ui.screens

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import com.music.spotui.ui.theme.tone
import com.music.spotui.ui.theme.AppText

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.bumptech.glide.Glide
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.ui.components.pressable
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppSans
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val WelcomeBg = Color(0xFF080A08)

/**
 * First screen of an app with no account in place: shows Potify over a dynamic angled album
 * wall, a concentric Jitter-style ripple emblem around [R.drawable.glass_logo], rotating value
 * highlights, and smooth spring entrance into onboarding ([onLogin]).
 */
@Composable
fun WelcomeScreen(onLogin: () -> Unit) {
    val reduce = com.music.spotui.ui.look.rememberReduceMotion()
    val active = rememberWelcomeActive()
    val logoAnim = remember { Animatable(if (reduce) 1f else 0f) }
    val copyAnim = remember { Animatable(if (reduce) 1f else 0f) }
    val ctaAnim = remember { Animatable(if (reduce) 1f else 0f) }
    val ripplePhase = if (reduce || !active) {
        0.32f
    } else {
        rememberInfiniteTransition(label = "welcomeRipple").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            // 3 waves at 13.5 s = one calm wave every 4.5 s (further delayed from 3.3 s).
            animationSpec = infiniteRepeatable(tween(13_500, easing = LinearEasing), RepeatMode.Restart),
            label = "ripplePhase",
        ).value
    }
    var emblemCenterInRoot by remember { mutableStateOf<Offset?>(null) }

    LaunchedEffect(reduce) {
        if (reduce) {
            logoAnim.snapTo(1f)
            copyAnim.snapTo(1f)
            ctaAnim.snapTo(1f)
            return@LaunchedEffect
        }
        launch {
            delay(40L)
            logoAnim.animateTo(1f, spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMediumLow))
        }
        launch {
            delay(130L)
            copyAnim.animateTo(1f, spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow))
        }
        launch {
            delay(200L)
            ctaAnim.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow))
        }
    }

    Box(Modifier.fillMaxSize().background(WelcomeBg)) {
        WelcomeMosaicBackdrop(
            ripplePhase = ripplePhase,
            rippleActive = !reduce && active,
            rippleCenterInRoot = emblemCenterInRoot,
            modifier = Modifier.fillMaxSize(),
        )
        Box(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp, vertical = 24.dp)) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxWidth().align(Alignment.Center).padding(bottom = 128.dp),
            ) {
                WelcomeRippleEmblem(
                    entrance = logoAnim.value,
                    modifier = Modifier
                        .size(136.dp)
                        .onGloballyPositioned { coords ->
                            emblemCenterInRoot = coords.boundsInRoot().center
                        },
                )
                Spacer(Modifier.height(6.dp))
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.graphicsLayer {
                        val v = copyAnim.value
                        alpha = v
                        translationY = (1f - v) * 14.dp.toPx()
                    },
                ) {
                    Text(
                        stringResource(R.string.brand_name),
                        color = AppText,
                        fontFamily = AppSans,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 38.sp,
                        letterSpacing = (-0.8).sp,
                    )
                    Spacer(Modifier.height(18.dp))
                    Features()
                }
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .graphicsLayer {
                        val v = ctaAnim.value
                        alpha = v
                        translationY = (1f - v) * 18.dp.toPx()
                    },
            ) {
                val ctx = LocalContext.current
                val tv = remember { com.music.spotui.ui.tv.Tv.isTv(ctx) }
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
                    Text(
                        stringResource(if (choosesAccount) R.string.welcome_start else R.string.welcome_login),
                        color = Color.Black,
                        fontFamily = AppSans,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                    )
                }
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
                if (!choosesAccount) {
                    Text(
                        stringResource(R.string.welcome_privacy),
                        color = AppMuted,
                        fontFamily = AppSans,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 14.dp),
                    )
                }
            }
        }
    }
}

/**
 * Potify glass waves emblem ([R.drawable.glass_logo]) over a soft contrast spotlight.
 */
@Composable
private fun WelcomeRippleEmblem(
    entrance: Float,
    modifier: Modifier = Modifier,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.graphicsLayer {
            alpha = entrance
            val scale = 0.90f + 0.10f * entrance
            scaleX = scale
            scaleY = scale
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            // Soft ambient contrast behind the glass mark without any concentric ring strokes.
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(WelcomeBg.copy(alpha = 0.45f), Color.Transparent),
                    center = center,
                    radius = size.minDimension * 0.48f,
                ),
                radius = size.minDimension * 0.48f,
                center = center,
            )
        }
        Image(
            painter = painterResource(R.drawable.glass_logo),
            contentDescription = stringResource(R.string.brand_name),
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(96.dp),
        )
    }
}

private const val WELCOME_COVERS_PREF = "welcome_covers_cache"
private const val WELCOME_COVERS_KEY = "urls"
private const val WELCOME_COVERS_DAY_KEY = "updated_day"
private const val WELCOME_COVER_COUNT = 28
private val WELCOME_STOREFRONTS = listOf("us", "gb", "in", "ca", "au")

@Volatile private var cachedWelcomeCovers: List<String> = emptyList()
@Volatile private var cachedWelcomeDay: Long = -1L

private fun currentDayBucket(): Long = System.currentTimeMillis() / 86_400_000L

@Composable
private fun rememberTopMusicAlbumCovers(): List<String> {
    val context = LocalContext.current.applicationContext
    val today = remember { currentDayBucket() }
    val covers by produceState(
        initialValue = cachedWelcomeCovers.ifEmpty {
            runCatching {
                val prefs = context.getSharedPreferences(WELCOME_COVERS_PREF, android.content.Context.MODE_PRIVATE)
                cachedWelcomeDay = prefs.getLong(WELCOME_COVERS_DAY_KEY, -1L)
                prefs.getString(WELCOME_COVERS_KEY, null)
                    ?.split('\n')
                    ?.map(::shrinkCoverUrl)
                    ?.filter { it.isNotBlank() }
                    .orEmpty()
                    .also { if (it.isNotEmpty()) cachedWelcomeCovers = it }
            }.getOrDefault(emptyList())
        },
        key1 = today,
    ) {
        val prefs = context.getSharedPreferences(WELCOME_COVERS_PREF, android.content.Context.MODE_PRIVATE)
        // 1. Seed immediately from disk prefs / local home cache (0 network wait).
        val localSeed = withContext(Dispatchers.IO) {
            if (cachedWelcomeCovers.isNotEmpty()) return@withContext cachedWelcomeCovers
            cachedWelcomeDay = prefs.getLong(WELCOME_COVERS_DAY_KEY, -1L)
            val prefsUrls = prefs.getString(WELCOME_COVERS_KEY, null)
                ?.split('\n')
                ?.map(::shrinkCoverUrl)
                ?.filter { it.isNotBlank() }
                .orEmpty()
            val homeUrls = if (prefsUrls.size >= WELCOME_COVER_COUNT) emptyList() else runCatching {
                com.music.spotui.data.api.ScreenCache.home.read()?.sections
                    ?.flatMap { it.items }
                    ?.mapNotNull { it.imageUrl.takeIf { url -> url.isNotBlank() }?.let(::shrinkCoverUrl) }
                    .orEmpty()
            }.getOrDefault(emptyList())
            (prefsUrls + homeUrls).distinct().take(WELCOME_COVER_COUNT).also {
                if (it.isNotEmpty()) cachedWelcomeCovers = it
            }
        }
        if (localSeed.isNotEmpty()) {
            value = localSeed
            localSeed.forEach { url ->
                runCatching { Glide.with(context).load(url).override(200, 200).preload() }
            }
        }
        // Refresh once per day so the wall stays dynamic without unnecessary network churn.
        val isFreshToday = cachedWelcomeDay == today && localSeed.size >= 24
        if (isFreshToday) return@produceState

        // 2. Fetch fresh daily chart albums from Deezer + a daily-rotating iTunes storefront.
        withContext(Dispatchers.IO) {
            val storefront = WELCOME_STOREFRONTS[((today % WELCOME_STOREFRONTS.size) + WELCOME_STOREFRONTS.size).toInt() % WELCOME_STOREFRONTS.size]
            val fetched = ArrayList<String>()
            val ch = kotlinx.coroutines.channels.Channel<List<String>>(2)
            coroutineScope {
                launch { ch.send(fetchDeezerTopAlbumCovers()) }
                launch { ch.send(fetchItunesTopAlbumCovers(storefront)) }
                repeat(2) {
                    val part = ch.receive()
                    if (part.isNotEmpty()) {
                        fetched.addAll(part)
                        val mixed = fetched.distinct()
                            .shuffled(java.util.Random(today))
                            .take(WELCOME_COVER_COUNT)
                        if (mixed.isNotEmpty() && mixed != value) {
                            cachedWelcomeCovers = mixed
                            withContext(Dispatchers.Main) {
                                value = mixed
                                mixed.forEach { url ->
                                    runCatching { Glide.with(context).load(url).override(200, 200).preload() }
                                }
                            }
                        }
                    }
                }
            }
            if (fetched.isNotEmpty()) {
                val finalList = fetched.distinct()
                    .shuffled(java.util.Random(today))
                    .take(WELCOME_COVER_COUNT)
                cachedWelcomeCovers = finalList
                cachedWelcomeDay = today
                prefs.edit()
                    .putString(WELCOME_COVERS_KEY, finalList.joinToString("\n"))
                    .putLong(WELCOME_COVERS_DAY_KEY, today)
                    .apply()
            }
        }
    }
    return covers
}

private fun shrinkCoverUrl(url: String): String =
    url.trim().replace(Regex("/\\d+x\\d+bb[^/]*$"), "/200x200bb.jpg")

private fun httpGetWelcomeJson(url: String): String? = runCatching {
    val req = okhttp3.Request.Builder()
        .url(url)
        .header("Accept", "application/json")
        .header("User-Agent", "Mozilla/5.0")
        .build()
    com.music.spotui.data.api.AppHttp.client(timeoutMs = 5_000L).newCall(req).execute().use { r ->
        if (r.isSuccessful) r.body.string() else null
    }
}.getOrNull()

private fun fetchItunesTopAlbumCovers(storefront: String = "us"): List<String> {
    val body = httpGetWelcomeJson("https://itunes.apple.com/$storefront/rss/topalbums/limit=40/json") ?: return emptyList()
    return runCatching {
        val entries = org.json.JSONObject(body).optJSONObject("feed")?.optJSONArray("entry") ?: return emptyList()
        buildList {
            for (i in 0 until entries.length()) {
                val imgs = entries.optJSONObject(i)?.optJSONArray("im:image") ?: continue
                val url = imgs.optJSONObject(imgs.length() - 1)?.optString("label")
                    ?.ifBlank { imgs.optJSONObject(0)?.optString("label").orEmpty() }
                    .orEmpty()
                if (url.isNotBlank()) add(shrinkCoverUrl(url))
            }
        }.distinct()
    }.getOrDefault(emptyList())
}

private fun fetchDeezerTopAlbumCovers(): List<String> {
    val body = httpGetWelcomeJson("https://api.deezer.com/chart/0/albums?limit=40") ?: return emptyList()
    return runCatching {
        val data = org.json.JSONObject(body).optJSONArray("data") ?: return emptyList()
        buildList {
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val url = item.optString("cover_medium").ifBlank { item.optString("cover_small") }
                if (url.isNotBlank()) add(url)
            }
        }.distinct()
    }.getOrDefault(emptyList())
}

@Composable
private fun rememberWelcomeActive(): Boolean {
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    var active by remember(lifecycle) {
        mutableStateOf(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
    }
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, _ ->
            active = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return active
}

private val RADIAL_RIPPLE_AGSL = """
    uniform shader composable;
    uniform float2 iResolution;
    uniform float2 iCenter;
    uniform float iProgress;
    uniform float iStrength;

    half4 main(float2 fragCoord) {
        float2 delta = fragCoord - iCenter;
        float dist = length(delta);
        float2 dir = dist > 0.001 ? (delta / dist) : float2(0.0, 0.0);

        float maxR = max(iResolution.x, iResolution.y) * 0.78;
        float displacement = 0.0;
        float crestHighlight = 0.0;

        for (int i = 0; i < 3; i++) {
            float p = fract(iProgress + float(i) / 3.0);
            float eased = 1.0 - pow(1.0 - p, 2.35);
            float waveR = mix(36.0, maxR, eased);
            float bandW = mix(76.0, 152.0, eased);
            float diff = dist - waveR;

            if (abs(diff) < bandW) {
                float x = diff / bandW;
                float env = cos(x * 1.5707963);
                env = env * env;
                // Sawtooth-smoothed radial step inside the concentric ring creates crisp lens refraction
                float wave = sin(x * 3.14159265) + 0.35 * sin(x * 6.2831853);
                float fade = sin(p * 3.14159265) * (1.0 - 0.48 * p);
                displacement += wave * env * fade * iStrength;
                crestHighlight += pow(max(0.0, env * (1.0 - abs(x))), 2.0) * fade;
            }
        }

        float2 safeMax = max(iResolution - float2(1.0), float2(1.0));
        float2 samplePos = clamp(fragCoord - dir * displacement, float2(1.0), safeMax);
        float chroma = displacement * 0.14;
        float2 redPos = clamp(samplePos + dir * chroma, float2(1.0), safeMax);
        float2 bluePos = clamp(samplePos - dir * chroma, float2(1.0), safeMax);

        half4 mid = composable.eval(samplePos);
        half4 rSample = composable.eval(redPos);
        half4 bSample = composable.eval(bluePos);
        half outA = max(mid.a, max(rSample.a, bSample.a));
        half4 outColor = half4(mix(mid.r, rSample.r, 0.55), mid.g, mix(mid.b, bSample.b, 0.55), outA);
        outColor.rgb += half3(0.14, 0.14, 0.14) * half(crestHighlight * 0.18) * outA;
        outColor.rgb = min(outColor.rgb, half3(outA));
        return outColor;
    }
""".trimIndent()

/**
 * Tilted seamlessly looping album columns warped by concentric Jitter-style radial ripple
 * displacement on API 33+, fading cleanly into solid [WelcomeBg] below.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun WelcomeMosaicBackdrop(
    ripplePhase: Float,
    rippleActive: Boolean,
    rippleCenterInRoot: Offset?,
    modifier: Modifier = Modifier,
) {
    val covers = rememberTopMusicAlbumCovers()
    val reduce = com.music.spotui.ui.look.rememberReduceMotion()
    val active = rememberWelcomeActive()
    val drift = if (reduce || !active) {
        0f
    } else {
        rememberInfiniteTransition(label = "welcomeMosaicDrift").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(18_000, easing = LinearEasing), RepeatMode.Restart),
            label = "mosaicDrift",
        ).value
    }
    val wallAlpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (covers.isEmpty()) 0.85f else 1f,
        animationSpec = tween(520, easing = FastOutSlowInEasing),
        label = "wallAlpha",
    )
    // Quiet, slow luminance breath for placeholder tiles before album art arrives (no borders or harsh stripes).
    val placeholderBreath = if (reduce || !active) {
        0.5f
    } else {
        rememberInfiniteTransition(label = "welcomeTileBreath").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(2_200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "tileBreath",
        ).value
    }
    val rippleShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(RADIAL_RIPPLE_AGSL) }.getOrNull()
        } else null
    }
    val strengthPx = with(LocalDensity.current) { 26.dp.toPx() }
    var mosaicOriginInRoot by remember { mutableStateOf(Offset.Zero) }

    BoxWithConstraints(modifier.alpha(wallAlpha)) {
        val cols = 4
        val gap = 10.dp
        val tile = (maxWidth - gap * (cols + 1)) / cols
        val rowsPerCycle = 4
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(maxHeight * 0.56f)
                .clipToBounds()
                .background(WelcomeBg),
        ) {
            val shaderModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && rippleShader != null && rippleActive) {
                Modifier
                    .onGloballyPositioned { coords ->
                        mosaicOriginInRoot = coords.boundsInRoot().topLeft
                    }
                    .graphicsLayer {
                        if (size.width > 2f && size.height > 2f) {
                            val localCenter = rippleCenterInRoot
                                ?.let { it - mosaicOriginInRoot }
                                ?: Offset(size.width * 0.5f, size.height * 0.65f)
                            rippleShader.setFloatUniform("iResolution", size.width, size.height)
                            rippleShader.setFloatUniform("iCenter", localCenter.x, localCenter.y)
                            rippleShader.setFloatUniform("iProgress", ripplePhase)
                            rippleShader.setFloatUniform("iStrength", strengthPx)
                            renderEffect = AndroidRenderEffect
                                .createRuntimeShaderEffect(rippleShader, "composable")
                                .asComposeRenderEffect()
                        }
                    }
            } else Modifier
            Box(Modifier.fillMaxSize().then(shaderModifier).background(WelcomeBg)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            rotationZ = -8f
                            scaleX = 1.24f
                            scaleY = 1.24f
                        }
                        .padding(horizontal = gap),
                ) {
                    for (c in 0 until cols) {
                        val scrollsUp = (c % 2 == 0)
                        // Disjoint album slice per column so all 4 columns display different albums.
                        val colCovers = remember(covers, c) {
                            covers.filterIndexed { index, _ -> index % cols == c }
                        }
                        val colRows = colCovers.size.coerceAtLeast(rowsPerCycle)
                        val stagger = (c * 0.23f)
                        val colDrift = (drift + stagger) % 1f
                        Column(
                            verticalArrangement = Arrangement.spacedBy(gap),
                            modifier = Modifier
                                .weight(1f)
                                .wrapContentHeight(align = Alignment.Top, unbounded = true)
                                .graphicsLayer {
                                    val stepPx = (tile + gap).toPx()
                                    val cyclePx = stepPx * colRows
                                    // Keep >= 1 cycle above y=0 and >= 2 cycles below y=0 so end-to-start loop never exposes an empty tile.
                                    translationY = if (scrollsUp) -cyclePx - colDrift * cyclePx else -2f * cyclePx + colDrift * cyclePx
                                },
                        ) {
                            // Repeat 4 identical cycles with unbounded height so tiles never clamp or disappear at screen edges.
                            for (r in 0 until colRows * 4) {
                                val cycleRow = r % colRows
                                val coverUrl = if (colCovers.isNotEmpty()) {
                                    colCovers[cycleRow % colCovers.size]
                                } else null
                                val tilePhase = ((sin((placeholderBreath * PI) + c * 0.85 + r * 0.35) + 1.0) * 0.5).toFloat()
                                val tileFill = androidx.compose.ui.graphics.lerp(
                                    Color(0xFF0E110F),
                                    Color(0xFF1A1E1B),
                                    if (coverUrl == null) tilePhase else 0.15f,
                                )
                                Box(
                                    modifier = Modifier
                                        .size(tile)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(tileFill),
                                ) {
                                    if (coverUrl != null) {
                                        GlideImage(
                                            model = coverUrl,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            requestBuilderTransform = {
                                                it.override(200, 200)
                                                    .diskCacheStrategy(com.bumptech.glide.load.engine.DiskCacheStrategy.ALL)
                                                    .transition(com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions.withCrossFade(420))
                                            },
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .alpha(0.88f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            // Smooth vertical fade into solid WelcomeBg down the bottom of the mosaic box.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to WelcomeBg.copy(alpha = 0.14f),
                            0.45f to WelcomeBg.copy(alpha = 0.28f),
                            0.74f to WelcomeBg.copy(alpha = 0.68f),
                            0.90f to WelcomeBg.copy(alpha = 0.94f),
                            1f to WelcomeBg,
                        ),
                    ),
            )
        }
    }
}

/** Soft flowing green aurora glow used on Setup screens. */
@Composable
internal fun Glow(modifier: Modifier = Modifier, alpha: Float = 0.30f) {
    val reduce = com.music.spotui.ui.look.rememberReduceMotion()
    val active = rememberWelcomeActive()
    val phase1: Float
    val phase2: Float
    val pulse: Float
    if (reduce || !active) {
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
        stringResource(R.string.welcome_rotate_sources),
        stringResource(R.string.welcome_rotate_lyrics),
        stringResource(R.string.welcome_rotate_mix),
        stringResource(R.string.welcome_rotate_offline),
    )
    var index by remember { mutableIntStateOf(0) }
    val reduce = com.music.spotui.ui.look.rememberReduceMotion()
    LaunchedEffect(Unit) {
        delay(1_500)
        while (true) { delay(2_900); index = (index + 1) % features.size }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            stringResource(R.string.welcome_lead),
            color = AppText.copy(alpha = 0.72f),
            fontFamily = AppSans,
            fontSize = 17.sp,
            textAlign = TextAlign.Center,
        )
        val easeOut = remember { CubicBezierEasing(0.22f, 1f, 0.36f, 1f) }
        val shiftPx = with(LocalDensity.current) { 10.dp.roundToPx() }
        Box(
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .padding(top = 4.dp),
        ) {
            AnimatedContent(
                targetState = index,
                contentAlignment = Alignment.TopCenter,
                transitionSpec = {
                    if (reduce) {
                        (EnterTransition.None togetherWith ExitTransition.None)
                            .using(SizeTransform(clip = false))
                    } else {
                        val enter = fadeIn(tween(340, delayMillis = 100, easing = easeOut)) +
                            slideInVertically(tween(380, delayMillis = 100, easing = easeOut)) { shiftPx } +
                            scaleIn(initialScale = 0.98f, animationSpec = tween(360, delayMillis = 100, easing = easeOut))
                        val exit = fadeOut(tween(180, easing = FastOutLinearInEasing)) +
                            slideOutVertically(tween(200, easing = FastOutLinearInEasing)) { -shiftPx }
                        (enter togetherWith exit).using(SizeTransform(clip = false))
                    }
                },
                label = "feature",
            ) { i ->
                Text(
                    features[i],
                    color = AppText,
                    fontFamily = AppSans,
                    fontWeight = FontWeight.Bold,
                    fontSize = 19.sp,
                    lineHeight = 24.sp,
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
