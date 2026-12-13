package com.music.spotui.ui.components

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R

data class LyricsAppearance(val percent: Int, val argb: Int) {
    val scale: Float get() = percent / 100f
    fun color(default: Color): Color = if (argb == 0) default else Color(argb)
}

@Composable
fun rememberLyricsAppearance(): LyricsAppearance {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("settings_prefs", 0) }
    fun read() = LyricsAppearance(prefs.getInt("lyrics_text_percent", 100).coerceIn(70, 140), prefs.getInt("lyrics_text_color", 0))
    var appearance by remember(prefs) { mutableStateOf(read()) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "lyrics_text_percent" || key == "lyrics_text_color") appearance = read()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        appearance = read()
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return appearance
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LyricsAppearanceControls() {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("settings_prefs", 0) }
    val appearance = rememberLyricsAppearance()
    val accent = MaterialTheme.colorScheme.primary
    val textColor = MaterialTheme.colorScheme.onSurface
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (percent in listOf(70, 85, 100, 120, 140)) {
                val on = appearance.percent == percent
                Text(
                    "$percent%",
                    color = if (on) Color.Black else textColor,
                    fontSize = 13.5.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (on) accent else Color(0xFF181818))
                        .then(if (on) Modifier else Modifier.border(1.dp, Color(0xFF3E3E3E), RoundedCornerShape(50)))
                        .clickable { prefs.edit().putInt("lyrics_text_percent", percent).apply() }
                        .semantics { selected = on }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            stringResource(R.string.supporter_accent),
            color = textColor,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val autoOn = appearance.argb == 0
            Text(
                stringResource(R.string.language_auto),
                color = if (autoOn) Color.Black else textColor,
                fontSize = 13.5.sp,
                fontWeight = if (autoOn) FontWeight.Bold else FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (autoOn) accent else Color(0xFF181818))
                    .then(if (autoOn) Modifier else Modifier.border(1.dp, Color(0xFF3E3E3E), RoundedCornerShape(50)))
                    .clickable { prefs.edit().putInt("lyrics_text_color", 0).apply() }
                    .semantics { selected = autoOn }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
            for ((color, label) in listOf(0xFF80CBC4.toInt() to R.string.color_green, 0xFF90CAF9.toInt() to R.string.color_blue, 0xFFF48FB1.toInt() to R.string.color_pink)) {
                val name = stringResource(label)
                val picked = appearance.argb == color
                androidx.compose.foundation.layout.Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(color))
                        .then(if (picked) Modifier.border(2.5.dp, textColor, CircleShape) else Modifier)
                        .clickable { prefs.edit().putInt("lyrics_text_color", color).apply() }
                        .semantics { contentDescription = name; selected = picked },
                )
            }
        }
    }
}
