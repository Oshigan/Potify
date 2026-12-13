package com.music.spotui.widget

import android.content.Context
import android.widget.FrameLayout
import android.widget.RemoteViews
import app.myspoti.engine.R
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NowPlayingWidgetTest {
    @Test
    fun allWidgetLayoutsInflateViaRemoteViewsFilter() {
        val ctx: Context = RuntimeEnvironment.getApplication()
        val host = FrameLayout(ctx)
        val layouts = listOf(
            R.layout.widget_spotify_tiny,
            R.layout.widget_spotify_small,
            R.layout.widget_spotify_strip,
            R.layout.widget_spotify_square,
            R.layout.widget_spotify_compact_card,
            R.layout.widget_spotify_expanded,
            R.layout.widget_spotify_full,
        )
        for (layout in layouts) {
            val views = RemoteViews(ctx.packageName, layout)
            val inflated = views.apply(ctx, host)
            assertNotNull(inflated)
        }
    }
}
