package com.music.spotui.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.sin

/**
 * Generates a fresh visit ID each time LibraryScreen enters composition so cover animations
 * replay cleanly every time the user re-opens Library, without re-triggering while scrolling.
 */
internal object LibraryCoverIntro {
    private val counter = AtomicInteger(0)
    @Volatile private var activeVisit = 0
    private val playedInVisit = HashSet<String>()

    fun nextVisit(): Int {
        val id = counter.incrementAndGet()
        synchronized(playedInVisit) {
            activeVisit = id
            playedInVisit.clear()
        }
        return id
    }

    fun markIfNew(visit: Int, key: String): Boolean = synchronized(playedInVisit) {
        if (visit != activeVisit) false else playedInVisit.add(key)
    }
}

internal val LocalLibraryCoverVisit = compositionLocalOf { 0 }

private val SmoothClockEase = CubicBezierEasing(0.35f, 0.0f, 0.2f, 1.0f)
private val SoftOutBack = CubicBezierEasing(0.22f, 1.18f, 0.36f, 1.0f)
private val SoftDropIn = CubicBezierEasing(0.55f, 0.0f, 1.0f, 0.45f)

// Exact vector paths from live_radio_cover.xml (zero approximation).
private val RadioOuterLeftPath by lazy {
    PathParser().parsePathString("M516,472 A390,390 0 0 0 516,1064").toPath()
}
private val RadioOuterRightPath by lazy {
    PathParser().parsePathString("M1020,472 A390,390 0 0 1 1020,1064").toPath()
}
private val RadioInnerLeftPath by lazy {
    PathParser().parsePathString("M632,596 A215,215 0 0 0 632,940").toPath()
}
private val RadioInnerRightPath by lazy {
    PathParser().parsePathString("M904,596 A215,215 0 0 1 904,940").toPath()
}

// Exact folder path from local_files_cover.xml.
private val LocalFolderExactPath by lazy {
    PathParser().parsePathString(
        "M12,30 C12,24 16,20 22,20 H44 C50,20 55,23 58,29 L63,37 H106 C112,37 116,41 116,47 V103 C116,109 112,113 106,113 H22 C16,113 12,109 12,103 Z",
    ).toPath()
}

// Exact bookmark path from episodes_cover.xml.
private val EpisodesExactPath by lazy {
    PathParser().parsePathString(
        "M207,194 C207,184 213,180 222,180 H287 C296,180 302,184 302,194 V300 C302,312 295,316 286,309 L254.5,285 L223,309 C214,316 207,312 207,300 Z",
    ).toPath()
}

internal enum class LibraryFolderKind(val key: String, val delayMs: Long, val durationMs: Int) {
    DOWNLOADS("downloads", delayMs = 90L, durationMs = 1_450),
    CACHED("cached", delayMs = 180L, durationMs = 1_550),
    RADIO("radio", delayMs = 260L, durationMs = 1_750),
    LOCAL_FILES("local_files", delayMs = 340L, durationMs = 1_700),
    EPISODES("episodes", delayMs = 420L, durationMs = 1_400),
}

/**
 * Replays Potify's built-in Library folder animations every time the user opens Library,
 * settling at `t = 1f` into 100% pixel-identical parity with the original SVG covers.
 */
@Composable
internal fun AnimatedLibraryFolderCover(
    kind: LibraryFolderKind,
    modifier: Modifier,
) {
    val reduceMotion = com.music.spotui.ui.look.rememberReduceMotion()
    val visitKey = LocalLibraryCoverVisit.current
    val shouldPlay = remember(kind, visitKey, reduceMotion) {
        !reduceMotion && LibraryCoverIntro.markIfNew(visitKey, kind.key)
    }
    val p = remember(kind, visitKey) { Animatable(if (shouldPlay) 0f else 1f) }

    LaunchedEffect(kind, visitKey, shouldPlay) {
        if (!shouldPlay) return@LaunchedEffect
        delay(kind.delayMs)
        p.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = kind.durationMs, easing = LinearEasing),
        )
    }

    Box(modifier) {
        val t = p.value
        Canvas(Modifier.fillMaxSize()) {
            when (kind) {
                LibraryFolderKind.CACHED -> drawCachedCover(t)
                LibraryFolderKind.DOWNLOADS -> drawDownloadsCover(t)
                LibraryFolderKind.RADIO -> drawLiveRadioCover(t)
                LibraryFolderKind.LOCAL_FILES -> drawLocalFilesCover(t)
                LibraryFolderKind.EPISODES -> drawEpisodesCover(t)
            }
        }
    }
}

/** Cached songs (#164F59 / #48CECA): smooth, unhurried single clockwise revolution of the minute hand. */
private fun DrawScope.drawCachedCover(t: Float) {
    val s = size.minDimension / 262f
    drawRoundRect(
        color = Color(0xFF164F59),
        size = size,
        cornerRadius = CornerRadius(22f * s, 22f * s),
    )
    val cx = 131f * s
    val cy = 131f * s
    val teal = Color(0xFF48CECA)
    drawCircle(
        color = teal,
        radius = 56f * s,
        center = Offset(cx, cy),
        style = Stroke(width = 15f * s),
    )
    val sweepDeg = 360f * SmoothClockEase.transform(t.coerceIn(0f, 1f))
    rotate(degrees = sweepDeg, pivot = Offset(cx, cy)) {
        drawLine(
            color = teal,
            start = Offset(cx, cy),
            end = Offset(131f * s, 103f * s),
            strokeWidth = 14f * s,
            cap = StrokeCap.Round,
        )
    }
    drawLine(
        color = teal,
        start = Offset(cx, cy),
        end = Offset(153f * s, 144f * s),
        strokeWidth = 14f * s,
        cap = StrokeCap.Round,
    )
}

/** Downloads (#252F7E / #00E65C): arrow drops smoothly out bottom of disc, wraps from top, settles dead center. */
private fun DrawScope.drawDownloadsCover(t: Float) {
    val s = size.minDimension / 262f
    val navy = Color(0xFF252F7E)
    drawRoundRect(
        color = navy,
        size = size,
        cornerRadius = CornerRadius(22f * s, 22f * s),
    )
    val disc = Path().apply {
        addOval(Rect(59f * s, 59f * s, 203f * s, 203f * s))
    }
    drawCircle(
        color = Color(0xFF00E65C),
        radius = 72f * s,
        center = Offset(131f * s, 131f * s),
    )
    // t in [0..0.44]: exit downward; t in [0.44..1.0]: enter from top and settle softly at center.
    val dy = when {
        t >= 0.999f -> 0f
        t < 0.44f -> {
            val u = SoftDropIn.transform((t / 0.44f).coerceIn(0f, 1f))
            u * 118f * s
        }
        else -> {
            val u = SoftOutBack.transform(((t - 0.44f) / 0.56f).coerceIn(0f, 1f))
            -118f * s * (1f - u)
        }
    }
    val arrow = Path().apply {
        moveTo(131f * s, 102f * s)
        lineTo(131f * s, 156f * s)
        moveTo(108f * s, 137f * s)
        lineTo(131f * s, 160f * s)
        lineTo(154f * s, 137f * s)
    }
    clipPath(disc) {
        translate(left = 0f, top = dy) {
            drawPath(
                path = arrow,
                color = navy,
                // Matches Cached clock hand thickness (14 on 262x262 viewBox).
                style = Stroke(width = 14f * s, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

/** Smooth staggered broadcast pulse used by Live Radio's exact circular arcs. */
private fun radioWaveAlpha(t: Float, offset: Float): Float {
    if (t >= 0.999f) return 1f
    // Two gentle outward ripples (dim -> bright -> soft dip -> full rest brightness).
    val u = (t - offset).coerceIn(0f, 1f)
    if (u <= 0f) return 0.16f
    return when {
        u < 0.30f -> 0.16f + 0.84f * FastOutSlowInEasing.transform(u / 0.30f)
        u < 0.56f -> 1.0f - 0.72f * FastOutSlowInEasing.transform((u - 0.30f) / 0.26f)
        u < 0.84f -> 0.28f + 0.72f * FastOutSlowInEasing.transform((u - 0.56f) / 0.28f)
        else -> 1.0f
    }
}

/** Live Radio (#0B4033 / #22D35F): exact SVG paths, radiating broadcast pulse from dot -> inner -> outer. */
private fun DrawScope.drawLiveRadioCover(t: Float) {
    val s = size.minDimension / 1536f
    val green = Color(0xFF22D35F)
    drawRect(color = Color(0xFF0B4033), size = size)

    val scaleMatrix = Matrix().apply { scale(s, s) }
    val stroke = Stroke(width = 72f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)

    val dotPulse = if (t >= 0.999f) 1f else 1f + 0.12f * sin(t * PI * 2.0).toFloat().coerceAtLeast(0f)
    drawCircle(
        color = green,
        radius = 77f * s * dotPulse,
        center = Offset(768f * s, 768f * s),
    )

    val innerAlpha = radioWaveAlpha(t, offset = 0.04f)
    val outerAlpha = radioWaveAlpha(t, offset = 0.18f)

    val innerL = Path().apply { addPath(RadioInnerLeftPath); transform(scaleMatrix) }
    val innerR = Path().apply { addPath(RadioInnerRightPath); transform(scaleMatrix) }
    val outerL = Path().apply { addPath(RadioOuterLeftPath); transform(scaleMatrix) }
    val outerR = Path().apply { addPath(RadioOuterRightPath); transform(scaleMatrix) }

    drawPath(innerL, green.copy(alpha = innerAlpha), style = stroke)
    drawPath(innerR, green.copy(alpha = innerAlpha), style = stroke)
    drawPath(outerL, green.copy(alpha = outerAlpha), style = stroke)
    drawPath(outerR, green.copy(alpha = outerAlpha), style = stroke)
}

/** Local Files (#202F72 / #1ED760): front flap tilts open, white file card peeks out then tucks back inside, flap closes flush. */
private fun DrawScope.drawLocalFilesCover(t: Float) {
    val s = size.minDimension / 64f
    val navy = Color(0xFF202F72)
    val green = Color(0xFF1ED760)
    val backGreen = Color(0xFF14A84A)
    drawRect(color = navy, size = size)

    val f = 0.35f * s
    val folderMatrix = Matrix().apply { scale(f, f) }
    val backFolder = Path().apply { addPath(LocalFolderExactPath); transform(folderMatrix) }

    translate(left = 9.6f * s, top = 8.725f * s) {
        if (t >= 0.995f) {
            // Exact static SVG silhouette at rest.
            drawPath(backFolder, color = green)
            return@translate
        }

        // Flap open amount (0 closed -> 1 open -> 0 closed).
        val flapOpen = when {
            t < 0.24f -> FastOutSlowInEasing.transform(t / 0.24f)
            t < 0.72f -> 1f
            else -> 1f - FastOutSlowInEasing.transform((t - 0.72f) / 0.28f)
        }
        // White sheet peek height (0 hidden -> 1 peeking high -> brief pause -> 0 tucked back).
        val sheetLift = when {
            t < 0.14f -> 0f
            t < 0.44f -> FastOutSlowInEasing.transform((t - 0.14f) / 0.30f)
            t < 0.58f -> 1f
            t < 0.84f -> 1f - FastOutSlowInEasing.transform((t - 0.58f) / 0.26f)
            else -> 0f
        }

        // Back folder plate darkens gently while flap is open for realistic depth.
        drawPath(backFolder, color = lerp(green, backGreen, flapOpen * 0.9f))

        // Clean single file card rising from inside the pocket (clipped so it never pokes below the folder).
        if (sheetLift > 0.01f) {
            val pocketClip = Path().apply {
                addRect(Rect(0f, -20f * f, 128f * f, 108f * f))
            }
            clipPath(pocketClip) {
                val topY = 44f * f - sheetLift * 36f * f
                drawRoundRect(
                    color = Color(0xFFF3FFF7),
                    topLeft = Offset(24f * f, topY),
                    size = Size(80f * f, 66f * f),
                    cornerRadius = CornerRadius(6f * f, 6f * f),
                )
            }
        }

        // Front pocket flap tilts forward with smooth rounded top and bottom corners.
        val flapTopY = 39f * f + flapOpen * 16f * f
        val skewX = flapOpen * 11f * f
        val topLeftX = 12f * f - skewX
        val topRightX = 116f * f + skewX
        val botLeftX = 12f * f
        val botRightX = 116f * f
        val botY = 113f * f
        val topR = 9f * f
        val botR = 10f * f
        val flap = Path().apply {
            moveTo(topLeftX + topR, flapTopY)
            lineTo(topRightX - topR, flapTopY)
            quadraticTo(topRightX, flapTopY, topRightX - (skewX * 0.14f), flapTopY + topR)
            lineTo(botRightX + (skewX * 0.10f), botY - botR)
            quadraticTo(botRightX, botY, botRightX - botR, botY)
            lineTo(botLeftX + botR, botY)
            quadraticTo(botLeftX, botY, botLeftX - (skewX * 0.10f), botY - botR)
            lineTo(topLeftX + (skewX * 0.14f), flapTopY + topR)
            quadraticTo(topLeftX, flapTopY, topLeftX + topR, flapTopY)
            close()
        }
        drawPath(flap, color = green)
    }
}

/** Your Episodes (#08705B / #18D866): squashes as top pill, unfurls down like a ribbon with gentle flare, settles to exact SVG. */
private fun DrawScope.drawEpisodesCover(t: Float) {
    val s = size.minDimension / 512f
    val emerald = Color(0xFF18D866)
    drawRoundRect(
        color = Color(0xFF08705B),
        size = size,
        cornerRadius = CornerRadius(14f * s, 14f * s),
    )

    if (t >= 0.995f) {
        val exact = Path().apply { addPath(EpisodesExactPath) }
        val m = Matrix().apply {
            translate(254.5f * s, 248f * s)
            scale(1.5f * s, 1.5f * s)
            translate(-254.5f, -248f)
        }
        exact.transform(m)
        drawPath(exact, color = emerald)
        return
    }

    // Exact SVG proportions at rest (scaled by 1.5 around 254.5, 248):
    // top = 146, x = [183.25 .. 325.75], bottom lobe tip ~= 344, notch center = 303.5, corner radius = 15..22.
    val centerX = 254.5f * s
    val topY = 146f * s
    val halfW = 71.25f * s
    val fullBottomY = 342f * s
    val notchFullDepth = 38.5f * s
    val topR = 21f * s

    when {
        t < 0.24f -> {
            val u = FastOutSlowInEasing.transform(t / 0.24f)
            val h = 42f * s + u * 24f * s
            val w = halfW * 2f * (1.06f - u * 0.06f)
            drawRoundRect(
                color = emerald,
                topLeft = Offset(centerX - w / 2f, topY + (1f - u) * 14f * s),
                size = Size(w, h),
                cornerRadius = CornerRadius(topR, topR),
            )
        }
        else -> {
            // Smoothly morph rounded pill into the exact rounded-bottom bookmark ribbon (zero snap at t=1).
            val u = ((t - 0.24f) / 0.76f).coerceIn(0f, 1f)
            val drop = SoftOutBack.transform(u)
            val startBottom = topY + 66f * s
            val curBottom = startBottom + (fullBottomY - startBottom) * drop
            val notchDepth = notchFullDepth * FastOutSlowInEasing.transform(((u - 0.05f) / 0.70f).coerceIn(0f, 1f))
            // Gentle mid-unfurl width flare that returns smoothly to 0 by t = 1.
            val flare = sin(u * PI).toFloat() * 11f * s
            val left = centerX - halfW - flare
            val right = centerX + halfW + flare
            // Bottom corners stay softly rounded matching episodes_cover.xml's C302,312 295,316 286,309 curves.
            val lobeR = (15f * s + 3f * s * (1f - u)).coerceAtMost((curBottom - topY - topR).coerceAtLeast(6f * s))
            val sideBottomY = (curBottom - lobeR).coerceAtLeast(topY + topR)
            val tipInsetX = 24f * s * (notchDepth / notchFullDepth).coerceIn(0f, 1f)
            val tipRiseY = 4f * s * (notchDepth / notchFullDepth).coerceIn(0f, 1f)
            val ribbon = Path().apply {
                moveTo(centerX - halfW, topY + topR)
                cubicTo(centerX - halfW, topY + topR * 0.4f, centerX - halfW + topR * 0.4f, topY, centerX - halfW + topR, topY)
                lineTo(centerX + halfW - topR, topY)
                cubicTo(centerX + halfW - topR * 0.4f, topY, centerX + halfW, topY + topR * 0.4f, centerX + halfW, topY + topR)
                lineTo(right, sideBottomY)
                // Smooth rounded bottom-right lobe matching the SVG arc.
                cubicTo(right, curBottom + 2f * s, right - 10.5f * s, curBottom + 7.5f * s, right - tipInsetX, curBottom - tipRiseY)
                lineTo(centerX, curBottom - notchDepth)
                lineTo(left + tipInsetX, curBottom - tipRiseY)
                // Smooth rounded bottom-left lobe matching the SVG arc.
                cubicTo(left + 10.5f * s, curBottom + 7.5f * s, left, curBottom + 2f * s, left, sideBottomY)
                close()
            }
            drawPath(ribbon, color = emerald)
        }
    }
}
