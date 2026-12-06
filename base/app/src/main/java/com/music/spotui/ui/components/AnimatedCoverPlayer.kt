package com.music.spotui.ui.components

import android.content.Context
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
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import app.myspoti.engine.R
import app.myspoti.power.EnergySettings
import com.music.spotui.di.SongPlayer

/**
 * Shared muted looping video player dedicated to square animated album artwork (Apple Editorial Video),
 * isolated from full-screen Spotify [CanvasPlayer] so their decoders and URLs never collide.
 */
@OptIn(UnstableApi::class)
object AnimatedCoverPlayer {
    private var exo: ExoPlayer? = null
    private var url: String? = null
    private var framed: String? = null
    private val failedUrls = mutableSetOf<String>()
    private val firstFrame = mutableListOf<(String?) -> Unit>()
    private val errors = mutableListOf<(String?) -> Unit>()

    fun isReady(url: String): Boolean =
        this.url == url && (framed == url || exo?.playbackState == Player.STATE_READY)

    fun isFailed(url: String): Boolean = url in failedUrls

    fun onBackground() {
        val player = exo ?: return
        player.playWhenReady = false
        if (player.playbackState != Player.STATE_IDLE) player.stop()
        framed = null
    }

    fun onForeground() {
        val player = exo ?: return
        if (url != null && url !in failedUrls && player.playbackState == Player.STATE_IDLE) {
            player.prepare()
        }
    }

    fun get(context: Context, url: String): ExoPlayer {
        val player = exo ?: run {
            val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
            val cached = CacheDataSource.Factory()
                .setCache(SongPlayer.mediaCache(context.applicationContext))
                .setUpstreamDataSourceFactory(http)
            ExoPlayer.Builder(context.applicationContext)
                .setMediaSourceFactory(DefaultMediaSourceFactory(cached))
                .build().apply {
                    repeatMode = Player.REPEAT_MODE_ALL
                    volume = 0f
                    playWhenReady = false
                    addListener(object : Player.Listener {
                        override fun onRenderedFirstFrame() {
                            val current = this@AnimatedCoverPlayer.url
                            framed = current
                            firstFrame.toList().forEach { it(current) }
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            val current = this@AnimatedCoverPlayer.url
                            if (current != null) failedUrls += current
                            framed = null
                            errors.toList().forEach { it(current) }
                        }
                    })
                }.also { exo = it }
        }
        val maxHeight = minOf(MAX_COVER_VIDEO_HEIGHT, EnergySettings.state.value.policy.videoMaxHeight)
        if (player.trackSelectionParameters.maxVideoHeight != maxHeight) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setMaxVideoSize(Int.MAX_VALUE, maxHeight)
                .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, true)
                .build()
        }
        if (url != this.url) {
            this.url = url
            framed = null
            player.setMediaItem(MediaItem.fromUri(url))
            player.prepare()
        } else if (player.playbackState == Player.STATE_IDLE && url !in failedUrls) {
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
    val exo = remember(url) { AnimatedCoverPlayer.get(context, url) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val requested by rememberUpdatedState(playing)
    val shown by rememberUpdatedState(onFirstFrame)
    val failed by rememberUpdatedState(onError)

    LaunchedEffect(exo, playing, lifecycle) {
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
