package com.music.spotui.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import app.myspoti.engine.R
import com.music.spotui.data.api.Api
import com.music.spotui.data.api.ScreenCache
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.providerUri
import com.music.spotui.di.SongPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Spotify-style responsive Home screen widget supporting 4 adaptable sizes:
 * 1) Mini bar (cover, title/artist, play/pause, logo)
 * 2) Wide strip (cover, title/artist, prev/play/next, logo)
 * 3) Compact 3x2 card (cover, title/artist, play/next, logo + 3 quick shortcuts)
 * 4) Expanded 4x2 card (large cover, title/artist, prev/play/next, logo + 4 quick shortcuts)
 */
class NowPlayingWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        loadShortcutsAsync(context.applicationContext)
        render(context.applicationContext, manager, ids)
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        render(context.applicationContext, appWidgetManager, intArrayOf(appWidgetId))
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_PREVIOUS -> SongPlayer.previous()
            ACTION_TOGGLE -> if (SongPlayer.isPlaying()) SongPlayer.pause(by = "widget") else SongPlayer.play(by = "widget")
            ACTION_NEXT -> SongPlayer.next()
            else -> super.onReceive(context, intent)
        }
    }

    companion object {
        private const val ACTION_PREVIOUS = "app.myspoti.widget.PREVIOUS"
        private const val ACTION_TOGGLE = "app.myspoti.widget.TOGGLE"
        private const val ACTION_NEXT = "app.myspoti.widget.NEXT"
        const val EXTRA_WIDGET_URI = "app.myspoti.widget.ROUTE_URI"
        const val LIKED_SONGS_URI = "spotify:collection:tracks"

        private const val DEFAULT_BG_COLOR = 0xFF282828.toInt()
        private const val FALLBACK_TILE_COUNT = 3

        private data class Shown(val title: String, val artist: String, val coverUrl: String?, val playing: Boolean)
        private data class ShortcutItem(val uri: String, val coverUrl: String)

        @Volatile private var shown = Shown("", "", null, false)
        @Volatile private var cover: Bitmap? = null
        @Volatile private var coverColor: Int = DEFAULT_BG_COLOR
        @Volatile private var coverUrl: String? = null
        @Volatile private var shortcuts: List<ShortcutItem> = emptyList()
        private val tileBitmaps = ConcurrentHashMap<String, Bitmap>()
        private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val http by lazy { OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build() }

        /** The track on screen changed (or its play state): redraw the widgets, if any. */
        fun show(context: Context, title: String, artist: String, coverUrl: String?, playing: Boolean) {
            val next = Shown(title, artist, coverUrl, playing)
            if (next == shown) return
            shown = next
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(ComponentName(app, NowPlayingWidget::class.java))
            if (ids.isEmpty()) return
            if (coverUrl.isNullOrBlank()) {
                cover = null
                this.coverUrl = null
                coverColor = DEFAULT_BG_COLOR
            }
            if (shortcuts.isEmpty()) loadShortcutsAsync(app)
            render(app, manager, ids)
            if (!coverUrl.isNullOrBlank() && coverUrl != this.coverUrl) {
                io.launch {
                    val raw = fetchBitmap(coverUrl) ?: return@launch
                    val rounded = roundSquareBitmap(raw, 128, 14f)
                    val extracted = extractCardTint(raw)
                    if (raw !== rounded) raw.recycle()
                    if (shown.coverUrl != coverUrl) {
                        rounded.recycle()
                        return@launch
                    }
                    cover = rounded
                    coverColor = extracted
                    this@Companion.coverUrl = coverUrl
                    render(app, manager, ids)
                }
            }
        }

        /** Updates cached recent playlist/album tiles when Home or Library refreshes. */
        fun refreshShortcuts(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(ComponentName(app, NowPlayingWidget::class.java))
            if (ids.isEmpty()) return
            loadShortcutsAsync(app)
        }

        private fun loadShortcutsAsync(app: Context) {
            io.launch {
                val resolved = readShortcutItems()
                if (resolved == shortcuts && resolved.all { it.coverUrl.isBlank() || tileBitmaps.containsKey(it.coverUrl) }) {
                    return@launch
                }
                shortcuts = resolved
                for (item in resolved) {
                    if (item.coverUrl.isNotBlank() && !tileBitmaps.containsKey(item.coverUrl)) {
                        fetchBitmap(item.coverUrl)?.let { raw ->
                            tileBitmaps[item.coverUrl] = roundSquareBitmap(raw, 96, 12f)
                            raw.recycle()
                        }
                    }
                }
                val manager = AppWidgetManager.getInstance(app)
                val ids = manager.getAppWidgetIds(ComponentName(app, NowPlayingWidget::class.java))
                if (ids.isNotEmpty()) render(app, manager, ids)
            }
        }

        private fun readShortcutItems(): List<ShortcutItem> {
            val out = ArrayList<ShortcutItem>(FALLBACK_TILE_COUNT)
            val seen = HashSet<String>()
            fun push(uri: String, coverUrl: String) {
                if (out.size >= FALLBACK_TILE_COUNT) return
                if (uri.isBlank() || coverUrl.isBlank()) return
                if ("liked" in uri.lowercase()) return
                val validType = uri.startsWith("spotify:playlist:") || uri.startsWith("spotify:album:") || uri.startsWith("spotify:artist:")
                if (!validType || !seen.add(uri)) return
                out += ShortcutItem(uri, coverUrl)
            }
            val home = Api.HomeCache.home ?: runCatching { ScreenCache.home.read() }.getOrNull()
            if (home != null) {
                for (section in home.sections) {
                    for (item in section.items) {
                        when (item) {
                            is HomeItem.Playlist -> push(item.providerUri(), item.imageUrl)
                            is HomeItem.Album -> push(item.providerUri(), item.imageUrl)
                            else -> Unit
                        }
                        if (out.size >= FALLBACK_TILE_COUNT) break
                    }
                    if (out.size >= FALLBACK_TILE_COUNT) break
                }
            }
            if (out.size < FALLBACK_TILE_COUNT) {
                val lib = Api.HomeCache.libraryRoot ?: runCatching { ScreenCache.libraryRoot.read() }.getOrNull().orEmpty()
                for (entry in lib) {
                    if (entry.isFolder) continue
                    val u = entry.uri.ifBlank {
                        if (entry.isPlaylist) "spotify:playlist:${entry.spotifyId}" else "spotify:album:${entry.spotifyId}"
                    }
                    push(u, entry.coverUri)
                    if (out.size >= FALLBACK_TILE_COUNT) break
                }
            }
            return out
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            if (ids.isEmpty()) return
            if (Build.VERSION.SDK_INT >= 31) {
                val responsive = RemoteViews(
                    mapOf(
                        SizeF(140f, 52f) to buildViews(context, R.layout.widget_spotify_small, tileSlots = 0),
                        SizeF(240f, 52f) to buildViews(context, R.layout.widget_spotify_strip, tileSlots = 0),
                        SizeF(165f, 125f) to buildViews(context, R.layout.widget_spotify_compact_card, tileSlots = 2),
                        SizeF(240f, 125f) to buildViews(context, R.layout.widget_spotify_expanded, tileSlots = 3),
                    ),
                )
                manager.updateAppWidget(ids, responsive)
            } else {
                for (id in ids) {
                    val opts = manager.getAppWidgetOptions(id)
                    val minW = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 260)
                    val minH = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 64)
                    val (layout, slots) = when {
                        minH >= 110 && minW >= 250 -> R.layout.widget_spotify_expanded to 3
                        minH >= 110 -> R.layout.widget_spotify_compact_card to 2
                        minW >= 250 -> R.layout.widget_spotify_strip to 0
                        else -> R.layout.widget_spotify_small to 0
                    }
                    manager.updateAppWidget(id, buildViews(context, layout, slots))
                }
            }
        }

        private fun buildViews(context: Context, layoutId: Int, tileSlots: Int): RemoteViews {
            val s = shown
            val activeCover = cover.takeIf { coverUrl == s.coverUrl }
            val bgTint = if (activeCover != null) coverColor else DEFAULT_BG_COLOR
            val iconTint = ColorUtils.blendARGB(bgTint, 0xFF000000.toInt(), 0.25f)

            return RemoteViews(context.packageName, layoutId).apply {
                setInt(R.id.widget_bg, "setColorFilter", bgTint)
                setTextViewText(R.id.widget_title, s.title.ifBlank { context.getString(R.string.app_name) })
                setTextViewText(R.id.widget_artist, s.artist.ifBlank { context.getString(R.string.brand_name) })

                if (activeCover != null) {
                    setImageViewBitmap(R.id.widget_cover, activeCover)
                } else {
                    setImageViewResource(R.id.widget_cover, R.drawable.widget_cover_default)
                }

                setImageViewResource(
                    R.id.widget_play,
                    if (s.playing) app.myspoti.host.android.R.drawable.msp_ic_pause else app.myspoti.host.android.R.drawable.msp_ic_play,
                )
                setInt(R.id.widget_play, "setColorFilter", iconTint)

                setOnClickPendingIntent(R.id.widget_play, action(context, ACTION_TOGGLE, 2))
                if (layoutId == R.layout.widget_spotify_strip || layoutId == R.layout.widget_spotify_expanded) {
                    setOnClickPendingIntent(R.id.widget_previous, action(context, ACTION_PREVIOUS, 1))
                }
                if (layoutId != R.layout.widget_spotify_small) {
                    setOnClickPendingIntent(R.id.widget_next, action(context, ACTION_NEXT, 3))
                }

                val openApp = context.packageManager.getLaunchIntentForPackage(context.packageName)
                    ?: Intent(Intent.ACTION_MAIN).setClassName(context, "app.myspoti.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val launchPi = PendingIntent.getActivity(
                    context, 4, openApp, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                setOnClickPendingIntent(R.id.widget_root, launchPi)
                setOnClickPendingIntent(R.id.widget_logo, launchPi)

                if (tileSlots > 0) {
                    setOnClickPendingIntent(R.id.widget_tile_1, routeIntent(context, LIKED_SONGS_URI, 10))
                    val tilePairs = listOf(
                        R.id.widget_tile_2 to R.id.widget_tile_img_2,
                        R.id.widget_tile_3 to R.id.widget_tile_img_3,
                        R.id.widget_tile_4 to R.id.widget_tile_img_4,
                    ).take(tileSlots)
                    val list = shortcuts
                    tilePairs.forEachIndexed { idx, (tileId, imgId) ->
                        val item = list.getOrNull(idx)
                        if (item != null) {
                            setViewVisibility(tileId, View.VISIBLE)
                            val bmp = tileBitmaps[item.coverUrl]
                            if (bmp != null) {
                                setImageViewBitmap(imgId, bmp)
                            } else {
                                setImageViewResource(imgId, R.drawable.ic_potify_widget_logo)
                            }
                            setOnClickPendingIntent(tileId, routeIntent(context, item.uri, 11 + idx))
                        } else {
                            setViewVisibility(tileId, View.INVISIBLE)
                        }
                    }
                }
            }
        }

        private fun fetchBitmap(url: String): Bitmap? = runCatching {
            http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) null else BitmapFactory.decodeStream(r.body.byteStream())
            }
        }.getOrNull()

        private fun roundSquareBitmap(src: Bitmap, sizePx: Int, radiusPx: Float): Bitmap {
            val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val side = minOf(src.width, src.height)
            val left = (src.width - side) / 2
            val top = (src.height - side) / 2
            val srcRect = Rect(left, top, left + side, top + side)
            val dstRect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
            val path = android.graphics.Path().apply {
                addRoundRect(dstRect, radiusPx, radiusPx, android.graphics.Path.Direction.CW)
            }
            canvas.clipPath(path)
            canvas.drawBitmap(src, srcRect, dstRect, paint)
            return out
        }

        private fun extractCardTint(src: Bitmap): Int {
            val scaled = if (src.width > 64 || src.height > 64) Bitmap.createScaledBitmap(src, 64, 64, true) else src
            return try {
                val p = Palette.from(scaled).generate()
                val rgb = p.mutedSwatch?.rgb
                    ?: p.dominantSwatch?.rgb
                    ?: p.darkMutedSwatch?.rgb
                    ?: p.vibrantSwatch?.rgb
                    ?: return DEFAULT_BG_COLOR
                var tinted = ColorUtils.blendARGB(rgb, 0xFF1E1E1E.toInt(), 0.25f)
                if (ColorUtils.calculateLuminance(tinted) > 0.36) {
                    tinted = ColorUtils.blendARGB(tinted, 0xFF000000.toInt(), 0.30f)
                }
                tinted
            } finally {
                if (scaled !== src) scaled.recycle()
            }
        }

        private fun action(context: Context, action: String, code: Int) = PendingIntent.getBroadcast(
            context, code, Intent(context, NowPlayingWidget::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        private fun routeIntent(context: Context, uri: String, code: Int): PendingIntent {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("potify://widget/$code"))
                .setClassName(context, "app.myspoti.MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_WIDGET_URI, uri)
            return PendingIntent.getActivity(
                context, code, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
    }
}
