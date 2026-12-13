package com.music.spotui.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.music.spotui.data.preferences.WallpaperPref
import com.music.spotui.extensions.ExtensionLook
import com.music.spotui.ui.components.WallpaperDimSlider
import com.music.spotui.ui.components.WallpaperLinkField
import com.music.spotui.ui.components.rememberWallpaperPicker
import com.music.spotui.ui.components.wallpaperHiddenNote
import com.music.spotui.ui.components.wallpaperValue
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppDestructive
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone

/*
 * Wallpaper in the Classic settings: a row in the Appearance tab (like Transitions in Playback)
 * that opens a page of its own, built from the same rows, chips and section titles as the rest of
 * Settings. The Immersive look has its own page (ImmersiveWallpaperPage).
 */

/** The row in the Appearance tab: what is set, one line; the choices on their own page. */
@Composable
internal fun WallpaperLink(onOpen: () -> Unit) {
    SettingsNavRow(
        title = stringResource(R.string.wallpaper_title),
        detail = stringResource(R.string.wallpaper_detail),
        value = wallpaperValue(),
        onClick = onOpen,
    )
}

/** The page: where the wallpaper comes from, the dimming, and removing it. */
@Composable
internal fun WallpaperPage() {
    val ctx = LocalContext.current
    val pick = rememberWallpaperPicker()
    val chosen = WallpaperPref.chosen
    val hidden = wallpaperHiddenNote()
    val packs = ExtensionLook.wallpapers
    if (hidden != null) Text(hidden, color = AppAccent, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))

    Section(R.string.wallpaper_section_source)
    SettingsCard {
        SettingsNavRow(
            title = stringResource(R.string.wallpaper_phone),
            detail = stringResource(R.string.wallpaper_phone_detail),
            onClick = pick,
        )
        SettingsCardDivider()
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(stringResource(R.string.wallpaper_link_title), color = AppText, fontSize = 15.5.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            Text(stringResource(R.string.wallpaper_link_detail), color = AppMuted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp))
            WallpaperLinkField(text = AppText, muted = AppMuted, accent = AppAccent, border = tone(0xFF3E3E3E)) { label, onClick ->
                Text(
                    label, color = AppText, fontSize = 14.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(tone(0xFF262626)).clickable(onClick = onClick)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }

    Section(R.string.wallpaper_section_packs)
    SettingsCard {
        if (packs.isEmpty()) {
            Text(stringResource(R.string.wallpaper_packs_none), color = AppMuted, fontSize = 12.5.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp))
        } else {
            packs.forEachIndexed { idx, w ->
                val selected = chosen != null && chosen.from == w.extensionId && chosen.source == w.url
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { WallpaperPref.setPack(ctx, w) }.padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(w.title, color = AppText, fontSize = 15.5.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                        Text(stringResource(if (w.video) R.string.wallpaper_video_badge else R.string.wallpaper_picture_badge), color = AppMuted, fontSize = 12.5.sp)
                    }
                    if (selected) Icon(Icons.Default.Check, contentDescription = null, tint = AppAccent)
                }
                if (idx < packs.lastIndex) SettingsCardDivider()
            }
        }
    }

    if (chosen != null) {
        Section(R.string.wallpaper_section_dim)
        SettingsCard {
            WallpaperDimSlider(AppAccent, AppText, AppMuted, Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            SettingsCardDivider()
            SettingsNavRow(
                title = stringResource(R.string.wallpaper_remove),
                detail = null,
                destructive = true,
                onClick = { WallpaperPref.clear(ctx) },
            )
        }
    }
    Text(stringResource(R.string.wallpaper_note), color = AppMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
}
