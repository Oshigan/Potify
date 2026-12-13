package com.music.spotui.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R

/**
 * UI typeface: Plus Jakarta Sans (SIL Open Font License 1.1, licenses/PlusJakartaSans-OFL.txt),
 * a geometric sans aligned with Spotify's Mix UI look. One variable font file (`wght` 200 to 800;
 * 900 clamps cleanly to 800 ExtraBold). Tighter tracking and compact line heights compensate for
 * its slightly wider horizontal glyph metrics.
 */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun sans(weight: Int) = Font(
    R.font.app_sans,
    weight = FontWeight(weight),
    variationSettings = androidx.compose.ui.text.font.FontVariation.Settings(
        androidx.compose.ui.text.font.FontVariation.weight(weight.coerceIn(200, 800)),
    ),
)

private val ownSans = FontFamily(sans(400), sans(500), sans(600), sans(700), sans(800), sans(900))

/** The app's font: Plus Jakarta Sans, or the phone's system font when chosen in settings (AppFontPref). */
val AppSans: FontFamily get() = if (com.music.spotui.data.preferences.AppFontPref.system) FontFamily.Default else ownSans

// Kept as an alias so existing references (Theme.kt etc.) don't break.
val Montserrat: FontFamily get() = AppSans

private fun typography(family: FontFamily): Typography {
    val base = TextStyle(fontFamily = family)
    val display = base.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp)
    val heading = base.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)
    return Typography(
        displayLarge = display.copy(fontSize = 32.sp, lineHeight = 35.sp),
        displayMedium = display.copy(fontSize = 28.sp, lineHeight = 31.sp),
        displaySmall = display.copy(fontSize = 24.sp, lineHeight = 27.sp),
        headlineLarge = heading.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
        headlineMedium = heading.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.45).sp),
        headlineSmall = heading,
        titleLarge = heading,
        titleMedium = base.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.25).sp),
        titleSmall = base.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
        bodyLarge = base.copy(fontSize = 15.5.sp, lineHeight = 22.sp, letterSpacing = (-0.1).sp),
        bodyMedium = base.copy(fontSize = 14.sp, lineHeight = 19.sp, letterSpacing = 0.sp),
        bodySmall = base.copy(fontSize = 13.sp, lineHeight = 17.sp, letterSpacing = 0.sp),
        labelLarge = base.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        labelMedium = base.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.15.sp),
        labelSmall = base.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
    )
}

private val ownTypography by lazy { typography(ownSans) }
private val systemTypography by lazy { typography(FontFamily.Default) }

val Typography: Typography get() = if (com.music.spotui.data.preferences.AppFontPref.system) systemTypography else ownTypography
