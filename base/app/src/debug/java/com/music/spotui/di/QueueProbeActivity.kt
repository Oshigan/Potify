package com.music.spotui.di

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.ui.components.QueueSheet
import com.music.spotui.ui.theme.SpotuiTheme

/**
 * Debug builds only: the player's queue sheet over a made-up queue of [ROWS] songs of an extension
 * (the local player's rows), to drag rows on an emulator:
 * adb shell am start -n <package>/com.music.spotui.di.QueueProbeActivity [--ei queued <n>]
 */
class QueueProbeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val queuedCount = intent.getIntExtra("queued", 0)
        val items = (1..ROWS).map { i ->
            val song = SongsModel(i, "Song %02d".format(i), "Album", "Artist $i", "", "", spotifyTrackId = "")
            SongPlayer.QueueItem(song, "local:-$i", (i - 1).toString(), SongPlayer.LOCAL)
        }
        SongPlayer.showProbeQueue(SongPlayer.EngineQueue(
            current = SongsModel(0, "Now playing", "Album", "Artist", "", "", spotifyTrackId = ""),
            queued = items.take(queuedCount),
            nextUp = items.drop(queuedCount),
        ))
        setContent {
            SpotuiTheme { QueueSheet(contextName = "Probe playlist", onDismiss = ::finish) }
        }
    }

    private companion object { const val ROWS = 30 }
}
