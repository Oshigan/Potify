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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class LyricsAppearance(val percent: Int, val argb: Int = 0) {
    val scale: Float get() = percent / 100f
    fun color(default: Color): Color = default
}

@Composable
fun rememberLyricsAppearance(): LyricsAppearance {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("settings_prefs", 0) }
    fun read() = LyricsAppearance(prefs.getInt("lyrics_text_percent", 100).coerceIn(70, 140), 0)
    var appearance by remember(prefs) { mutableStateOf(read()) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "lyrics_text_percent") appearance = read()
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
    }
}
