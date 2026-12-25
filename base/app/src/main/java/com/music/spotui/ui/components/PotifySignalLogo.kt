package com.music.spotui.ui.components

import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import kotlin.random.Random

private val SmoothSignalEasing = CubicBezierEasing(0.37f, 0f, 0.63f, 1f)

/**
 * Exact 3-wave Potify mark (matching `ic_potify_mark.xml`) with a silky-smooth, organic
 * signal-fade/flicker animation — uneven timing gaps with continuous glow blending and
 * zero hard jumps or harsh strobing.
 */
@Composable
fun PotifySignalLogo(
    modifier: Modifier = Modifier,
    color: Color = Color.White,
) {
    val context = LocalContext.current
    val reduceMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }

    // Exact wave paths from res/drawable/ic_potify_mark.xml (viewport 1690 x 1095, translate -188, -88).
    val waves = remember {
        listOf(
            // 0 = bottom wave
            PathParser().parsePathString(
                "M 442.854 797.45 C 525.326 794.402 593.651 806.383 669.549 839.794 C 800.904 897.616 892.105 994.003 1039.99 1012.88 C 1077.83 1017.66 1116.14 1017.26 1153.87 1011.68 C 1307.86 987.892 1421.42 867.683 1571.64 833.014 C 1646.49 815.132 1724.63 818.129 1796.2 847.653 C 1830.48 861.796 1864.32 874.528 1873.3 916.207 C 1880.86 951.272 1866.01 984.569 1834.28 1001.3 C 1800.89 1018.91 1772.52 1007.16 1741.56 992.337 C 1698.99 973.909 1652.46 972.296 1607.75 981.889 C 1544.76 994.633 1481.98 1033.32 1427.07 1065.44 C 1339.29 1116.8 1259.42 1154.28 1157.78 1166.68 C 1015.3 1184.07 885.118 1140.6 764.482 1068.05 C 668.192 1010.14 585.592 945.897 467.035 948.857 C 421.38 949.996 384.199 957.928 342.511 978.833 C 322.574 988.671 303.286 1004.45 280.85 1007.44 C 239.383 1012.97 197.934 983.478 193.716 940.707 C 191.56 919.338 198.185 898.01 212.067 881.622 C 241.578 846.324 335.741 813.85 380.842 805.537 C 401.508 801.728 421.821 799.251 442.854 797.45 z"
            ).toPath(),
            // 1 = middle wave
            PathParser().parsePathString(
                "M 538.658 444.429 C 554.074 443.168 572.95 444.214 588.376 445.069 C 711.826 451.913 808.843 528.637 911.123 589.681 C 998.489 643.067 1099.5 667.874 1199.24 633.711 C 1311.62 595.218 1398.51 511.209 1515.55 481.361 C 1584.89 463.417 1658.15 468.204 1724.55 495.018 C 1755.59 507.847 1782.81 521.282 1791.51 557.186 C 1796.44 576.713 1793.28 597.4 1782.77 614.575 C 1775.27 626.552 1764.64 636.262 1752.04 642.665 C 1708.49 665.07 1679.34 634.858 1637.86 626.799 C 1608.95 621.183 1581.22 621.93 1552.76 628.504 C 1484.06 646.771 1437.85 682.024 1377.4 717.184 C 1320.89 750.054 1257.06 780.695 1192.75 793.544 C 1159.92 799.906 1126.51 802.753 1093.07 802.039 C 959.268 800.146 864.344 741.814 756.232 671 C 704.949 637.409 647.08 602.553 584.821 597.476 C 538.426 593.693 494.249 599.699 452.525 621.157 C 432.834 631.283 414.022 643.929 391.544 645.562 C 371.065 646.953 350.87 640.169 335.385 626.697 C 320.28 613.665 311.175 595.015 310.19 575.09 C 307.45 527.804 339.752 506.5 376.733 487.736 C 430.643 460.381 478.896 447.807 538.658 444.429 z"
            ).toPath(),
            // 2 = top wave
            PathParser().parsePathString(
                "M 645.54 96.4415 C 756.515 91.6192 837.536 143.741 924.942 204.269 C 981.913 243.722 1026.4 274.862 1096.86 282.651 C 1227.87 297.134 1314.33 188.892 1428.27 146.389 C 1499.36 118.827 1577.51 119.719 1647.87 149.118 C 1690 166.719 1707.21 211.589 1687.81 253.076 C 1681.65 266.004 1671.99 276.942 1659.91 284.64 C 1618.51 311.343 1587.94 282.71 1548.05 277.731 C 1526.14 274.997 1502.89 280.357 1482.36 287.823 C 1473.74 291.346 1460.33 296.115 1452.54 300.574 C 1378.79 342.805 1309.61 395.385 1227.3 420.659 C 1177.04 435.759 1124.15 440.047 1072.11 433.242 C 1026.92 427.374 988.365 416.398 947.528 395.852 C 917.173 380.579 890.409 363.4 861.813 344.701 C 805.732 308.028 745.055 253.833 675.365 248.922 C 647.735 246.976 618.165 249.027 592.914 260.402 C 570.734 270.394 553.096 285.42 527.987 286.84 C 506.186 288.073 487.487 283.119 470.964 268.386 C 455.008 254.191 445.405 234.193 444.305 212.864 C 442.322 171.802 471.253 150.473 503.713 134.154 C 551.691 110.032 592.148 98.2405 645.54 96.4415 z"
            ).toPath(),
        )
    }

    var tBottom by remember { mutableFloatStateOf(0.96f) }
    var tMid by remember { mutableFloatStateOf(0.40f) }
    var tTop by remember { mutableFloatStateOf(0.20f) }
    var animMs by remember { mutableIntStateOf(700) }
    var dashAlphaTarget by remember { mutableFloatStateOf(0.28f) }

    LaunchedEffect(reduceMotion) {
        if (reduceMotion) return@LaunchedEffect
        val rng = Random(System.nanoTime())
        while (true) {
            when (rng.nextInt(10)) {
                0, 1, 2 -> {
                    // Classic resting state: bottom wave glows brightly, mid soft, top faint.
                    tBottom = 0.90f + rng.nextFloat() * 0.10f
                    tMid = 0.34f + rng.nextFloat() * 0.14f
                    tTop = 0.16f + rng.nextFloat() * 0.12f
                    dashAlphaTarget = 0.22f + rng.nextFloat() * 0.22f
                    animMs = rng.nextInt(640, 960)
                    delay(rng.nextLong(900L, 1_650L))
                }
                3, 4 -> {
                    // Smooth handoff up to the middle wave.
                    tBottom = 0.44f + rng.nextFloat() * 0.18f
                    tMid = 0.86f + rng.nextFloat() * 0.14f
                    tTop = 0.30f + rng.nextFloat() * 0.16f
                    dashAlphaTarget = 0.42f + rng.nextFloat() * 0.28f
                    animMs = rng.nextInt(540, 820)
                    delay(rng.nextLong(620L, 1_120L))
                }
                5, 6 -> {
                    // Signal glides up to the top wave.
                    tBottom = 0.28f + rng.nextFloat() * 0.14f
                    tMid = 0.50f + rng.nextFloat() * 0.16f
                    tTop = 0.86f + rng.nextFloat() * 0.14f
                    dashAlphaTarget = 0.52f + rng.nextFloat() * 0.30f
                    animMs = rng.nextInt(580, 880)
                    delay(rng.nextLong(580L, 1_060L))
                }
                7 -> {
                    // Gentle soft dim breath across all waves, then bright bottom recovery.
                    tBottom = 0.36f
                    tMid = 0.22f
                    tTop = 0.14f
                    dashAlphaTarget = 0.14f
                    animMs = rng.nextInt(460, 620)
                    delay(rng.nextLong(480L, 680L))
                    tBottom = 0.96f
                    tMid = 0.46f
                    tTop = 0.22f
                    dashAlphaTarget = 0.36f
                    animMs = rng.nextInt(520, 740)
                    delay(rng.nextLong(760L, 1_320L))
                }
                else -> {
                    // Lower two waves warmly illuminated together.
                    tBottom = 0.88f + rng.nextFloat() * 0.12f
                    tMid = 0.72f + rng.nextFloat() * 0.16f
                    tTop = 0.20f + rng.nextFloat() * 0.12f
                    dashAlphaTarget = 0.18f + rng.nextFloat() * 0.16f
                    animMs = rng.nextInt(680, 980)
                    delay(rng.nextLong(820L, 1_480L))
                }
            }
        }
    }

    val aBottom by animateFloatAsState(tBottom, tween(animMs, easing = SmoothSignalEasing), label = "wave0")
    val aMid by animateFloatAsState(tMid, tween(animMs, easing = SmoothSignalEasing), label = "wave1")
    val aTop by animateFloatAsState(tTop, tween(animMs, easing = SmoothSignalEasing), label = "wave2")
    val dashMaster by animateFloatAsState(dashAlphaTarget, tween(animMs, easing = SmoothSignalEasing), label = "dash")

    // Fixed balanced dash positions that breathe smoothly via `dashMaster` (no jarring popping).
    val dashes = remember {
        listOf(
            Triple(Offset(0.05f, 0.78f), 0.085f, 0.70f),
            Triple(Offset(0.84f, 0.74f), 0.075f, 0.55f),
            Triple(Offset(0.08f, 0.52f), 0.060f, 0.65f),
            Triple(Offset(0.80f, 0.46f), 0.095f, 0.48f),
            Triple(Offset(0.18f, 0.24f), 0.055f, 0.42f),
            Triple(Offset(0.75f, 0.18f), 0.070f, 0.52f),
        )
    }

    Canvas(modifier = modifier) {
        val sx = size.width / 1690f
        val sy = size.height / 1095f
        val scale = minOf(sx, sy)
        val dx = (size.width - 1690f * scale) / 2f
        val dy = (size.height - 1095f * scale) / 2f
        val alphas = listOf(aBottom, aMid, aTop)

        withTransform({
            translate(left = dx - 188f * scale, top = dy - 88f * scale)
            scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
        }) {
            waves.forEachIndexed { idx, path ->
                val a = alphas[idx].coerceIn(0.10f, 1f)
                // Continuous quadratic glow curve — zero threshold popping.
                val g = ((a - 0.18f) / 0.82f).coerceIn(0f, 1f)
                val glow = g * g
                drawPath(
                    path = path,
                    color = color.copy(alpha = glow * 0.10f),
                    style = Stroke(width = 82f, cap = StrokeCap.Round),
                )
                drawPath(
                    path = path,
                    color = color.copy(alpha = glow * 0.16f),
                    style = Stroke(width = 38f, cap = StrokeCap.Round),
                )
                drawPath(path = path, color = color.copy(alpha = a))
                // Subtle continuous rim sheen that smoothly fades out as a wave reaches full brightness.
                val rimAlpha = ((1f - a) * 0.45f).coerceIn(0f, 0.28f)
                if (rimAlpha > 0.01f) {
                    drawPath(
                        path = path,
                        color = color.copy(alpha = rimAlpha),
                        style = Stroke(width = 10f, cap = StrokeCap.Round),
                    )
                }
            }
        }

        val dashH = (size.height * 0.018f).coerceIn(1.5f, 3.0f)
        dashes.forEachIndexed { idx, (pos, wFrac, baseAlpha) ->
            val waveWeight = alphas[idx / 2].coerceIn(0.2f, 1f)
            val alpha = (baseAlpha * dashMaster * waveWeight).coerceIn(0f, 0.48f)
            drawRoundRect(
                color = color.copy(alpha = alpha),
                topLeft = Offset(pos.x * size.width, pos.y * size.height),
                size = Size(wFrac * size.width, dashH),
                cornerRadius = CornerRadius(dashH / 2f, dashH / 2f),
            )
        }
    }
}
