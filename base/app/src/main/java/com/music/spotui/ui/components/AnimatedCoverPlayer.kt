package com.music.spotui.ui.components

import android.content.Context
import android.util.Log
import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import app.myspoti.engine.R
import app.myspoti.power.EnergySettings
import com.music.spotui.di.SongPlayer
import java.util.concurrent.ConcurrentHashMap

/**
 * Shared muted looping video player dedicated to square animated album artwork (Apple Editorial Video),
 * isolated from full-screen Spotify [CanvasPlayer] so their decoders and URLs never collide.
 */
@OptIn(UnstableApi::class)
object AnimatedCoverPlayer {
    private const val TAG = "AnimatedCoverPlayer"
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val FAIL_RETRY_COOLDOWN_MS = 60_000L

    private var exo: ExoPlayer? = null
    private var httpFactory: DefaultHttpDataSource.Factory? = null
    private var hlsFactory: HlsMediaSource.Factory? = null
    private var progressiveFactory: DefaultMediaSourceFactory? = null
    private var url: String? = null
    private var framed: String? = null
    private val failedAtMs = ConcurrentHashMap<String, Long>()
    private val firstFrame = mutableListOf<(String?) -> Unit>()
    private val errors = mutableListOf<(String?) -> Unit>()

    fun isReady(url: String): Boolean =
        this.url == url && (framed == url || exo?.playbackState == Player.STATE_READY)

    fun isFailed(url: String): Boolean {
        val at = failedAtMs[url] ?: return false
        if (System.currentTimeMillis() - at > FAIL_RETRY_COOLDOWN_MS) {
            failedAtMs.remove(url)
            return false
        }
        return true
    }

    fun onBackground() {
        val player = exo ?: return
        player.playWhenReady = false
        if (player.playbackState != Player.STATE_IDLE) player.stop()
        framed = null
    }

    fun onForeground() {
        val player = exo ?: return
        val current = url
        if (current != null && !isFailed(current) && player.playbackState == Player.STATE_IDLE) {
            player.prepare()
        }
    }

    fun get(context: Context, url: String): ExoPlayer {
        val appCtx = context.applicationContext
        val http = httpFactory ?: DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent(UA)
            .setDefaultRequestProperties(
                mapOf(
                    "Origin" to "https://music.apple.com",
                    "Referer" to "https://music.apple.com/",
                ),
            )
            .also { httpFactory = it }
        val hls = hlsFactory ?: HlsMediaSource.Factory(http)
            .setAllowChunklessPreparation(true)
            .also { hlsFactory = it }
        val progressive = progressiveFactory ?: DefaultMediaSourceFactory(
            CacheDataSource.Factory()
                .setCache(SongPlayer.mediaCache(appCtx))
                .setUpstreamDataSourceFactory(http),
        ).also { progressiveFactory = it }

        val player = exo ?: ExoPlayer.Builder(appCtx)
            .setMediaSourceFactory(progressive)
            .build().apply {
                repeatMode = Player.REPEAT_MODE_ALL
                volume = 0f
                playWhenReady = false
                addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() {
                        val current = this@AnimatedCoverPlayer.url
                        if (current != null) failedAtMs.remove(current)
                        framed = current
                        firstFrame.toList().forEach { it(current) }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        val current = this@AnimatedCoverPlayer.url
                        Log.w(TAG, "cover video error ($current): ${error.errorCodeName}: ${error.message}")
                        if (current != null) failedAtMs[current] = System.currentTimeMillis()
                        framed = null
                        errors.toList().forEach { it(current) }
                    }
                })
            }.also { exo = it }

        val maxHeight = minOf(MAX_COVER_VIDEO_HEIGHT, EnergySettings.state.value.policy.videoMaxHeight)
        if (player.trackSelectionParameters.maxVideoHeight != maxHeight) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setMaxVideoSize(maxHeight, maxHeight)
                .setMaxVideoBitrate(3_000_000)
                // Prefer AVC/H.264 over HEVC/Dolby Vision HLS tiers that can fail hardware decoding in a TextureView.
                .setPreferredVideoMimeType(MimeTypes.VIDEO_H264)
                .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, true)
                .build()
        }
        if (url != this.url) {
            this.url = url
            framed = null
            failedAtMs.remove(url)
            val isHls = url.contains(".m3u8", ignoreCase = true)
            val item = MediaItem.Builder()
                .setUri(url)
                .apply { if (isHls) setMimeType(MimeTypes.APPLICATION_M3U8) }
                .build()
            player.setMediaSource(if (isHls) hls.createMediaSource(item) else progressive.createMediaSource(item))
            player.prepare()
        } else if (player.playbackState == Player.STATE_IDLE && !isFailed(url)) {
            player.prepare()
        }
        return player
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

    private const val MAX_COVER_VIDEO_HEIGHT = 720
}

/**
 * Muted looping video square for album artwork, rendered via [R.layout.canvas_player_view] (`TextureView`
 * with center zoom crop) so there is no black surface flash before [onFirstFrame].
 */
@OptIn(UnstableApi::class)
@Composable
internal fun AnimatedCoverVideo(
    url: String,
    playing: Boolean,
    onFirstFrame: () -> Unit,
    onError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    if (android.os.Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) return
    val exo = remember(url) { AnimatedCoverPlayer.get(context, url) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val requested by rememberUpdatedState(playing)
    val shown by rememberUpdatedState(onFirstFrame)
    val failed by rememberUpdatedState(onError)

    LaunchedEffect(exo, url, playing, lifecycle) {
        exo.playWhenReady = playing && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    }

    DisposableEffect(exo, url, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) AnimatedCoverPlayer.get(context, url)
            exo.playWhenReady = requested && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycle.addObserver(observer)
        val removeFrame = AnimatedCoverPlayer.onFirstFrame(url) { shown() }
        val removeErr = AnimatedCoverPlayer.onError(url) { failed() }
        if (AnimatedCoverPlayer.isReady(url)) shown()
        exo.playWhenReady = requested && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        onDispose {
            lifecycle.removeObserver(observer)
            removeFrame()
            removeErr()
            exo.playWhenReady = false
        }
    }

    AndroidView(
        modifier = modifier,
        update = { it.player = exo },
        factory = { ctx ->
            (LayoutInflater.from(ctx).inflate(R.layout.canvas_player_view, null) as PlayerView).apply {
                setArtworkDisplayMode(PlayerView.ARTWORK_DISPLAY_MODE_OFF)
                setDefaultArtwork(null)
                player = exo
            }
        },
    )
}
