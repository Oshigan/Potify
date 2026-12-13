package com.music.spotui.ui.components

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.music.spotui.di.SongPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * One Canvas player for the whole app: closing and reopening the player screen keeps the
 * clip loaded (and its last frame), instead of building a new player that starts from nothing.
 */
@OptIn(UnstableApi::class)
object CanvasPlayer {
    private const val TAG = "CanvasPlayer"
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val FAIL_RETRY_COOLDOWN_MS = 60_000L

    private var exo: ExoPlayer? = null
    private var httpFactory: DefaultHttpDataSource.Factory? = null
    private var hlsFactory: HlsMediaSource.Factory? = null
    private var progressiveFactory: DefaultMediaSourceFactory? = null
    private var uncachedFactory: DefaultMediaSourceFactory? = null
    private var appContext: Context? = null
    private var url: String? = null
    private var framed: String? = null
    private val failedAtMs = ConcurrentHashMap<String, Long>()
    private val retriedUncached = ConcurrentHashMap.newKeySet<String>()
    private val firstFrame = mutableListOf<(String?) -> Unit>()
    private val errors = mutableListOf<(String?) -> Unit>()

    private fun http(): DefaultHttpDataSource.Factory = httpFactory ?: DefaultHttpDataSource.Factory()
        .setAllowCrossProtocolRedirects(true)
        .setUserAgent(UA)
        .setConnectTimeoutMs(10_000)
        .setReadTimeoutMs(10_000)
        .also { httpFactory = it }

    private fun hlsSource(): HlsMediaSource.Factory = hlsFactory ?: HlsMediaSource.Factory(http())
        .setAllowChunklessPreparation(true)
        .also { hlsFactory = it }

    private fun progressiveSource(appCtx: Context): DefaultMediaSourceFactory = progressiveFactory ?: DefaultMediaSourceFactory(
        CacheDataSource.Factory()
            .setCache(SongPlayer.mediaCache(appCtx))
            .setUpstreamDataSourceFactory(http())
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR),
    ).also { progressiveFactory = it }

    private fun uncachedSource(): DefaultMediaSourceFactory = uncachedFactory ?: DefaultMediaSourceFactory(http())
        .also { uncachedFactory = it }

    private fun buildMediaSource(appCtx: Context, clipUrl: String, bypassCache: Boolean) =
        MediaItem.Builder()
            .setUri(clipUrl)
            .apply { if (clipUrl.contains(".m3u8", ignoreCase = true)) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .build()
            .let { item ->
                when {
                    clipUrl.contains(".m3u8", ignoreCase = true) -> hlsSource().createMediaSource(item)
                    bypassCache -> uncachedSource().createMediaSource(item)
                    else -> progressiveSource(appCtx).createMediaSource(item)
                }
            }

    /**
     * [url] is loaded and ready to draw: its first frame shows as soon as a view is attached,
     * so the player screen opens on the clip instead of the cover.
     */
    fun isReady(url: String) = this.url == url && framed == url

    fun isFailed(url: String): Boolean {
        val at = failedAtMs[url] ?: return false
        if (System.currentTimeMillis() - at > FAIL_RETRY_COOLDOWN_MS) {
            failedAtMs.remove(url)
            retriedUncached.remove(url)
            return false
        }
        return true
    }

    /**
     * Loads the clip of the song now playing before the player screen opens (called while
     * the mini player is on screen, so only when the app is in use). Main thread.
     */
    fun preload(context: Context, url: String) {
        // An address looked up while the app was being left: loaded when the app is back.
        if (!com.music.spotui.di.AppForeground.inForeground || isFailed(url)) return
        get(context, url)
    }

    /**
     * The app left the screen: the clip's decoder is given back, the clip's address kept, and the
     * clip prepared again at the next [get]. Paused, a prepared player still held its video decoder
     * (a hardware one), which the phone counts and powers as video playing for as long as the app
     * stays in the background: the clip of the last song seen, for the whole background listen.
     * Main thread.
     */
    fun onBackground() {
        val player = exo ?: return
        player.playWhenReady = false
        if (player.playbackState != Player.STATE_IDLE) player.stop()
        framed = null
    }

    /** The app is on screen again: the clip given back in the background is loaded again, ready to be shown. Main thread. */
    fun onForeground() {
        val player = exo ?: return
        val current = url
        if (current != null && !isFailed(current) && player.playbackState == Player.STATE_IDLE) {
            framed = null
            player.prepare()
        }
    }

    /**
     * Downloads the clip [url] to the media cache on storage, without a player and without
     * keeping anything in memory: the next song's Canvas, so it starts from storage when that
     * song comes (the player still loads it then, but from the phone, not the network).
     */
    suspend fun warm(context: Context, url: String) = withContext(Dispatchers.IO) {
        try {
            if (url.contains(".m3u8", ignoreCase = true) || isFailed(url)) return@withContext
            val source = CacheDataSource.Factory()
                .setCache(SongPlayer.mediaCache(context.applicationContext))
                .setUpstreamDataSourceFactory(http())
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSource()
            CacheWriter(source, DataSpec(Uri.parse(url)), null, null).cache()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
        }
    }

    fun get(context: Context, url: String): ExoPlayer {
        val appCtx = context.applicationContext
        appContext = appCtx
        val progressive = progressiveSource(appCtx)
        val player = exo ?: run {
            ExoPlayer.Builder(appCtx)
                .setMediaSourceFactory(progressive)
                .build().apply {
                    repeatMode = Player.REPEAT_MODE_ALL
                    volume = 0f
                    playWhenReady = false
                    addListener(object : Player.Listener {
                        override fun onRenderedFirstFrame() {
                            val current = this@CanvasPlayer.url
                            if (current != null) {
                                failedAtMs.remove(current)
                                retriedUncached.remove(current)
                            }
                            framed = current
                            firstFrame.toList().forEach { it(current) }
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            val current = this@CanvasPlayer.url
                            Log.w(TAG, "canvas video error ($current): ${error.errorCodeName}: ${error.message}")
                            framed = null
                            if (current != null && retriedUncached.add(current)) {
                                // Evict a potentially partial/corrupt cache entry and retry once directly over HTTP.
                                val ctx = appContext ?: appCtx
                                runCatching { SongPlayer.mediaCache(ctx).removeResource(current) }
                                setMediaSource(buildMediaSource(ctx, current, bypassCache = true))
                                prepare()
                                return
                            }
                            if (current != null) failedAtMs[current] = System.currentTimeMillis()
                            errors.toList().forEach { it(current) }
                        }
                    })
                }.also { exo = it }
        }
        // Portrait Canvas loops can be 720x1280 or 1080x1920; keep high headroom normally and respect the saver cap below that.
        val policyMax = app.myspoti.power.EnergySettings.state.value.policy.videoMaxHeight
        val maxHeight = if (policyMax >= 1080) CANVAS_MAX_HEIGHT else policyMax
        if (player.trackSelectionParameters.maxVideoHeight != maxHeight) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setMaxVideoSize(Int.MAX_VALUE, maxHeight)
                .setPreferredVideoMimeType(MimeTypes.VIDEO_H264)
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .build()
        }
        if (url != this.url) {
            this.url = url
            framed = null
            failedAtMs.remove(url)
            retriedUncached.remove(url)
            player.setMediaSource(buildMediaSource(appCtx, url, bypassCache = false))
            player.prepare()
        } else if (player.playbackState == Player.STATE_IDLE && !isFailed(url)) {
            // Given back in the background (see onBackground), or stopped by an error: loaded again.
            player.prepare()
        }
        return player
    }

    /** Tests: [player] stands for the shared player, with [url] loaded in it. */
    internal fun attach(player: ExoPlayer, url: String) {
        exo = player
        this.url = url
        framed = null
    }

    fun onFirstFrame(url: String, listener: () -> Unit): () -> Unit {
        val wrapper: (String?) -> Unit = { if (it == url) listener() }
        firstFrame += wrapper
        return { firstFrame -= wrapper }
    }

    fun onError(url: String, listener: () -> Unit): () -> Unit {
        val wrapper: (String?) -> Unit = { if (it == url) listener() }
        errors += wrapper
        return { errors -= wrapper }
    }
}

/** The Canvas's tallest video (see CanvasPlayer.get). */
private const val CANVAS_MAX_HEIGHT = 1920
