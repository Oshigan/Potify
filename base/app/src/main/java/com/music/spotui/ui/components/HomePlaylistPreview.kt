package com.music.spotui.ui.components

import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import app.myspoti.api.Episode
import app.myspoti.api.Track
import app.myspoti.host.android.MyspotiRuntime
import com.music.spotui.data.DataSaver
import com.music.spotui.data.api.LyricsApi
import com.music.spotui.data.api.LyricsMatch
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.SongPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Plays isolated audio previews inside Home cards (15-second track snippets for playlists,
 * sample clips or time-bounded audio previews for podcasts & audiobooks) without altering or
 * interrupting the user's queue, Now Playing state, History, or Recents.
 */
@OptIn(UnstableApi::class)
object HomePlaylistPreview {
    private const val TAG = "HomePlaylistPreview"
    private const val SNIPPET_DURATION_MS = 15_000L
    private const val MAX_SHOW_CLIP_MS = 240_000L
    private const val FALLBACK_SHOW_PREVIEW_MS = 120_000L
    private const val TIMER_POLL_MS = 250L
    private const val FETCH_TIMEOUT_MS = 4_500
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    data class PreviewState(
        val cardKey: String? = null,
        val playlistUri: String? = null,
        val endedCardKey: String? = null,
        val playing: Boolean = false,
        val loading: Boolean = false,
        val trackIndex: Int = 0,
        val totalTracks: Int = 0,
        val label: String = "",
        val positionMs: Long = 0L,
        val durationMs: Long = 0L,
        val isPodcastOrBook: Boolean = false,
    )

    internal data class CachedPlaylist(
        val totalCount: Int,
        val artistsSummary: String,
        val tracks: List<Track>,
    )

    internal data class CachedShowMeta(
        val uri: String,
        val publisherOrAuthor: String = "",
        val description: String = "",
        val releaseDate: String = "",
        val durationMs: Long = 0L,
        val previewUrl: String? = null,
        val playableUri: String = uri,
        val isAudiobook: Boolean = false,
        val episodeSong: SongsModel? = null,
    )

    private val scope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    private val _state = MutableStateFlow(PreviewState())
    val state: StateFlow<PreviewState> = _state

    private val playlistCache = ConcurrentHashMap<String, CachedPlaylist>()
    private val showMetaCache = ConcurrentHashMap<String, CachedShowMeta>()
    private val snippetUrlCache = ConcurrentHashMap<String, String>()
    private val embedAudioRegex = Regex(""""(?:audioPreview|previewPlayback)"\s*:\s*\{.{0,400}?"(?:url|cdnUrl)"\s*:\s*"(https?:[^"]+)"""", RegexOption.DOT_MATCHES_ALL)

    private var exo: ExoPlayer? = null
    private var previewJob: Job? = null
    private var snippetTimerJob: Job? = null
    private var currentCardKey: String? = null
    private var currentTracks: List<Track> = emptyList()
    private var currentIndex: Int = 0
    private var playedAnyInSession: Boolean = false

    internal fun formatTrackLabel(track: Track): String {
        val artist = track.artists.joinToString(", ") { it.name.trim() }.trim()
        val title = track.name.trim()
        return when {
            artist.isNotBlank() && title.isNotBlank() -> "$artist - $title"
            title.isNotBlank() -> title
            else -> artist
        }
    }

    internal fun formatCountdown(positionMs: Long, durationMs: Long): String {
        val displayMs = if (durationMs > 0L) (durationMs - positionMs).coerceAtLeast(0L) else positionMs.coerceAtLeast(0L)
        val totalSeconds = ((displayMs + 500L) / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val mins = (totalSeconds % 3600L) / 60L
        val secs = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    internal suspend fun loadLeadInfo(playlistUri: String): CachedPlaylist? {
        playlistCache[playlistUri]?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val page = MyspotiRuntime.api.playlists.tracks(playlistUri, 0, 12)
                val playable = page.items.filter { it.playable && it.uri.startsWith("spotify:track:") }
                val artists = page.items.flatMap { t -> t.artists.map { it.name } }.distinct().take(5).joinToString(", ")
                CachedPlaylist(page.total, artists, playable).also {
                    playlistCache[playlistUri] = it
                }
            }.getOrNull()
        }
    }

    internal suspend fun loadShowMeta(
        uri: String,
        isEpisode: Boolean,
        fallbackSubtitle: String = "",
        fallbackDescription: String = "",
        fallbackReleaseDate: String = "",
        fallbackDurationMs: Long = 0L,
        fallbackPreviewUrl: String = "",
        fallbackTitle: String = "",
        isAudiobookHint: Boolean = false,
        requirePreview: Boolean = false,
    ): CachedShowMeta? {
        if (uri.isBlank()) return null
        showMetaCache[uri]?.let { cached ->
            val hasUsefulMeta = !cached.previewUrl.isNullOrBlank() || cached.durationMs > 0L || cached.description.isNotBlank()
            if (hasUsefulMeta && (!requirePreview || !cached.previewUrl.isNullOrBlank())) {
                return cached
            }
        }
        return withContext(Dispatchers.IO) {
            runCatching {
                val rawId = uri.substringAfterLast(':')
                val isBookUri = uri.startsWith("spotify:audiobook:")
                val isChapterOrEpisode = isEpisode || uri.startsWith("spotify:episode:") || uri.startsWith("spotify:chapter:")
                val meta = when {
                    isChapterOrEpisode -> {
                        val ep = runCatching { MyspotiRuntime.api.podcasts.episode(uri) }.getOrNull()
                        val directPreview = fallbackPreviewUrl.takeIf { it.startsWith("http") }
                            ?: ep?.previewUrl?.takeIf { it.startsWith("http") }
                            ?: fetchSpotifyEmbedPreviewUrl(uri)
                            ?: runCatching { MyspotiRuntime.api.podcasts.audioUrl(uri).url?.takeIf { it.startsWith("http") } }.getOrNull()
                        val pub = ep?.show?.name?.takeIf { it.isNotBlank() } ?: fallbackSubtitle
                        val desc = cleanDescription(ep?.description).ifBlank { fallbackDescription }
                        val rel = ep?.releaseDate?.takeIf { it.isNotBlank() } ?: fallbackReleaseDate
                        val dur = ep?.durationMs?.takeIf { it > 0L } ?: fallbackDurationMs
                        val song = ep?.let { episodeToSongsModel(it, pub) }
                        CachedShowMeta(
                            uri = uri,
                            publisherOrAuthor = pub,
                            description = desc,
                            releaseDate = rel,
                            durationMs = dur,
                            previewUrl = directPreview,
                            playableUri = ep?.uri ?: uri,
                            isAudiobook = uri.startsWith("spotify:chapter:"),
                            episodeSong = song,
                        )
                    }
                    isBookUri || isAudiobookHint -> resolveAudiobookMeta(
                        uri = uri,
                        rawId = rawId,
                        fallbackTitle = fallbackTitle,
                        fallbackSubtitle = fallbackSubtitle,
                        fallbackDescription = fallbackDescription,
                        fallbackReleaseDate = fallbackReleaseDate,
                        fallbackDurationMs = fallbackDurationMs,
                        fallbackPreviewUrl = fallbackPreviewUrl,
                    )
                    else -> {
                        val show = runCatching { MyspotiRuntime.api.podcasts.show(uri) }.getOrNull()
                        val episodes = runCatching { MyspotiRuntime.api.podcasts.episodes(uri, 0, 5).items }.getOrDefault(emptyList())
                        if (episodes.isEmpty()) {
                            // Home audiobooks often arrive with spotify:show:<id> URIs (see Api.kt).
                            val asBook = resolveAudiobookMeta(
                                uri = uri,
                                rawId = rawId,
                                fallbackTitle = fallbackTitle.ifBlank { show?.name.orEmpty() },
                                fallbackSubtitle = fallbackSubtitle.ifBlank { show?.publisher.orEmpty() },
                                fallbackDescription = fallbackDescription.ifBlank { cleanDescription(show?.description) },
                                fallbackReleaseDate = fallbackReleaseDate,
                                fallbackDurationMs = fallbackDurationMs,
                                fallbackPreviewUrl = fallbackPreviewUrl,
                            )
                            if (asBook.previewUrl != null || asBook.durationMs > 0L || asBook.playableUri != uri) {
                                asBook
                            } else {
                                val embedOnly = fetchSpotifyEmbedPreviewUrl(uri)
                                CachedShowMeta(
                                    uri = uri,
                                    publisherOrAuthor = show?.publisher?.takeIf { it.isNotBlank() } ?: fallbackSubtitle,
                                    description = cleanDescription(show?.description).ifBlank { fallbackDescription },
                                    releaseDate = fallbackReleaseDate,
                                    durationMs = fallbackDurationMs,
                                    previewUrl = embedOnly,
                                    playableUri = uri,
                                    isAudiobook = false,
                                )
                            }
                        } else {
                            val latest = episodes.firstOrNull { it.playable } ?: episodes.firstOrNull()
                            val preview = fallbackPreviewUrl.takeIf { it.startsWith("http") }
                                ?: latest?.previewUrl?.takeIf { it.startsWith("http") }
                                ?: latest?.let { fetchSpotifyEmbedPreviewUrl(it.uri) }
                                ?: fetchSpotifyEmbedPreviewUrl(uri)
                                ?: latest?.let { ep -> runCatching { MyspotiRuntime.api.podcasts.audioUrl(ep.uri).url?.takeIf { it.startsWith("http") } }.getOrNull() }
                            val pub = show?.publisher?.takeIf { it.isNotBlank() }
                                ?: latest?.show?.name?.takeIf { it.isNotBlank() }
                                ?: fallbackSubtitle
                            val desc = cleanDescription(latest?.description ?: show?.description).ifBlank { fallbackDescription }
                            val rel = latest?.releaseDate?.takeIf { it.isNotBlank() } ?: fallbackReleaseDate
                            val dur = latest?.durationMs?.takeIf { it > 0L } ?: fallbackDurationMs
                            CachedShowMeta(
                                uri = uri,
                                publisherOrAuthor = pub,
                                description = desc,
                                releaseDate = rel,
                                durationMs = dur,
                                previewUrl = preview,
                                playableUri = latest?.uri ?: uri,
                                isAudiobook = false,
                                episodeSong = latest?.let { episodeToSongsModel(it, show?.name ?: pub) },
                            )
                        }
                    }
                }
                showMetaCache[uri] = meta
                meta
            }.getOrNull()
        }
    }

    private suspend fun resolveAudiobookMeta(
        uri: String,
        rawId: String,
        fallbackTitle: String,
        fallbackSubtitle: String,
        fallbackDescription: String,
        fallbackReleaseDate: String,
        fallbackDurationMs: Long,
        fallbackPreviewUrl: String,
    ): CachedShowMeta {
        val bookUri = "spotify:audiobook:$rawId"
        val showUri = "spotify:show:$rawId"
        val candidates = if (uri.startsWith("spotify:audiobook:")) listOf(bookUri, showUri) else listOf(showUri, bookUri)
        var book: app.myspoti.api.Audiobook? = null
        var chapters: List<Episode> = emptyList()
        for (cand in candidates) {
            if (book == null) {
                book = runCatching { MyspotiRuntime.api.podcasts.audiobook(cand) }.getOrNull()
                    ?.takeIf { it.name.isNotBlank() || it.authors.isNotEmpty() || it.description != null }
            }
            if (chapters.isEmpty()) {
                chapters = runCatching { MyspotiRuntime.api.podcasts.chapters(cand, 0, 50).items }
                    .getOrDefault(emptyList())
                if (chapters.isEmpty()) {
                    chapters = runCatching { MyspotiRuntime.api.podcasts.episodes(cand, 0, 50).items }
                        .getOrDefault(emptyList())
                }
            }
            if (book != null && chapters.isNotEmpty()) break
        }
        val firstChapter = chapters.firstOrNull { it.playable } ?: chapters.firstOrNull()
        val resolvedTitle = book?.name?.takeIf { it.isNotBlank() } ?: fallbackTitle
        val pub = book?.authors?.joinToString(", ")?.takeIf { it.isNotBlank() } ?: fallbackSubtitle
        val preview = fallbackPreviewUrl.takeIf { it.startsWith("http") }
            ?: chapters.firstNotNullOfOrNull { it.previewUrl?.takeIf { u -> u.startsWith("http") } }
            ?: fetchSpotifyEmbedPreviewUrl(showUri)
            ?: fetchSpotifyEmbedPreviewUrl(bookUri)
            ?: firstChapter?.let { fetchSpotifyEmbedPreviewUrl(it.uri) }
            ?: chapters.take(3).firstNotNullOfOrNull { ch ->
                runCatching { MyspotiRuntime.api.podcasts.audioUrl(ch.uri).url?.takeIf { it.startsWith("http") } }.getOrNull()
            }
            ?: fetchItunesAudiobookPreviewUrl(resolvedTitle, pub)
        val desc = cleanDescription(book?.description).ifBlank { fallbackDescription }
        val rel = firstChapter?.releaseDate?.takeIf { it.isNotBlank() } ?: fallbackReleaseDate
        val totalDur = chapters.sumOf { it.durationMs.coerceAtLeast(0L) }.takeIf { it > 0L } ?: fallbackDurationMs
        return CachedShowMeta(
            uri = uri,
            publisherOrAuthor = pub,
            description = desc,
            releaseDate = rel,
            durationMs = totalDur,
            previewUrl = preview,
            playableUri = firstChapter?.uri ?: book?.uri ?: uri,
            isAudiobook = true,
            episodeSong = firstChapter?.let { episodeToSongsModel(it, resolvedTitle.ifBlank { pub }) },
        )
    }

    private fun cleanDescription(raw: String?): String =
        raw.orEmpty().replace(Regex("<[^>]+>"), "").trim()

    private fun episodeToSongsModel(e: Episode, fallbackShow: String): SongsModel {
        val rawId = e.uri.substringAfterLast(':')
        val key = if (e.uri.startsWith("spotify:chapter:")) "chapter:$rawId" else "episode:$rawId"
        val showName = e.show?.name?.takeIf { it.isNotBlank() } ?: fallbackShow
        val img = e.images.firstOrNull()?.url ?: e.show?.images?.firstOrNull()?.url.orEmpty()
        return SongsModel(
            id = key.hashCode(),
            title = e.name,
            album = showName,
            singer = showName,
            coverUri = img,
            url = key,
            durationMs = e.durationMs.toInt(),
            playable = e.playable,
            description = e.description.orEmpty(),
            releaseDate = e.releaseDate.orEmpty(),
            played = e.played,
            playedPositionMs = e.playedPositionMs,
            showId = e.show?.uri?.substringAfterLast(':').orEmpty(),
        )
    }

    fun cachedLeadLabel(playlistUri: String): String? =
        playlistCache[playlistUri]?.tracks?.firstOrNull()?.let(::formatTrackLabel)?.takeIf { it.isNotBlank() }

    fun toggle(context: Context, playlistUri: String) =
        togglePlaylist(context, cardKey = playlistUri, playlistUri = playlistUri)

    fun togglePlaylist(context: Context, cardKey: String, playlistUri: String) {
        val cur = _state.value
        if (cur.cardKey == cardKey && (cur.playing || cur.loading)) {
            stop()
            return
        }
        startPlaylist(context.applicationContext, cardKey, playlistUri)
    }

    fun toggleShow(
        context: Context,
        cardKey: String,
        uri: String,
        isEpisode: Boolean,
        fallbackSubtitle: String = "",
        fallbackDescription: String = "",
        fallbackReleaseDate: String = "",
        fallbackDurationMs: Long = 0L,
        fallbackPreviewUrl: String = "",
        fallbackTitle: String = "",
        isAudiobookHint: Boolean = false,
    ) {
        val cur = _state.value
        if (cur.cardKey == cardKey && (cur.playing || cur.loading)) {
            stop()
            return
        }
        startShow(
            context = context.applicationContext,
            cardKey = cardKey,
            uri = uri,
            isEpisode = isEpisode,
            fallbackSubtitle = fallbackSubtitle,
            fallbackDescription = fallbackDescription,
            fallbackReleaseDate = fallbackReleaseDate,
            fallbackDurationMs = fallbackDurationMs,
            fallbackPreviewUrl = fallbackPreviewUrl,
            fallbackTitle = fallbackTitle,
            isAudiobookHint = isAudiobookHint,
        )
    }

    fun start(context: Context, playlistUri: String) =
        startPlaylist(context, cardKey = playlistUri, playlistUri = playlistUri)

    fun startPlaylist(context: Context, cardKey: String, playlistUri: String) {
        stopInternal()
        if (SongPlayer.isPlaying()) SongPlayer.pause(by = SongPlayer.PREVIEW_BY)
        currentCardKey = cardKey
        playedAnyInSession = false
        _state.value = PreviewState(
            cardKey = cardKey,
            playlistUri = playlistUri,
            endedCardKey = null,
            playing = false,
            loading = true,
            label = "",
            isPodcastOrBook = false,
        )
        val appCtx = context.applicationContext
        previewJob = scope.launch {
            val cached = loadLeadInfo(playlistUri)
            val tracks = cached?.tracks.orEmpty()
            if (!isActive || _state.value.cardKey != cardKey) return@launch
            if (tracks.isEmpty()) {
                _state.value = PreviewState()
                return@launch
            }
            currentTracks = tracks
            currentIndex = 0
            playFromIndex(appCtx, cardKey, playlistUri, startIndex = 0)
        }
    }

    private fun startShow(
        context: Context,
        cardKey: String,
        uri: String,
        isEpisode: Boolean,
        fallbackSubtitle: String,
        fallbackDescription: String,
        fallbackReleaseDate: String,
        fallbackDurationMs: Long,
        fallbackPreviewUrl: String,
        fallbackTitle: String,
        isAudiobookHint: Boolean,
    ) {
        stopInternal()
        if (SongPlayer.isPlaying()) SongPlayer.pause(by = SongPlayer.PREVIEW_BY)
        currentCardKey = cardKey
        playedAnyInSession = false
        _state.value = PreviewState(
            cardKey = cardKey,
            playlistUri = uri,
            endedCardKey = null,
            playing = false,
            loading = true,
            label = "",
            positionMs = 0L,
            durationMs = 0L,
            isPodcastOrBook = true,
        )
        val appCtx = context.applicationContext
        previewJob = scope.launch {
            val cachedPreview = showMetaCache[uri]?.previewUrl?.takeIf { it.startsWith("http") }
                ?: fallbackPreviewUrl.takeIf { it.startsWith("http") }
            val clipUrl = cachedPreview ?: loadShowMeta(
                uri = uri,
                isEpisode = isEpisode,
                fallbackSubtitle = fallbackSubtitle,
                fallbackDescription = fallbackDescription,
                fallbackReleaseDate = fallbackReleaseDate,
                fallbackDurationMs = fallbackDurationMs,
                fallbackPreviewUrl = fallbackPreviewUrl,
                fallbackTitle = fallbackTitle,
                isAudiobookHint = isAudiobookHint,
                requirePreview = true,
            )?.previewUrl
            if (!isActive || _state.value.cardKey != cardKey) return@launch
            if (clipUrl.isNullOrBlank()) {
                _state.value = PreviewState()
                android.widget.Toast.makeText(
                    appCtx,
                    appCtx.getString(app.myspoti.engine.R.string.home_preview_unavailable),
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
                return@launch
            }
            beginShowPlayback(appCtx, cardKey, uri, clipUrl)
        }
    }

    fun stop() {
        stopInternal()
        _state.value = PreviewState()
    }

    fun stopIfMatch(cardKey: String) {
        if (_state.value.cardKey == cardKey) {
            stop()
        }
    }

    private fun markEnded(cardKey: String, uri: String?, isPodcastOrBook: Boolean) {
        stopInternal()
        _state.value = PreviewState(
            cardKey = null,
            playlistUri = uri,
            endedCardKey = cardKey,
            playing = false,
            loading = false,
            isPodcastOrBook = isPodcastOrBook,
        )
    }

    private fun stopInternal() {
        previewJob?.cancel()
        previewJob = null
        snippetTimerJob?.cancel()
        snippetTimerJob = null
        currentCardKey = null
        currentTracks = emptyList()
        currentIndex = 0
        playedAnyInSession = false
        exo?.let { p ->
            p.playWhenReady = false
            p.stop()
            p.clearMediaItems()
        }
    }

    private suspend fun playFromIndex(context: Context, cardKey: String, playlistUri: String, startIndex: Int) {
        val total = currentTracks.size
        if (total == 0 || startIndex >= total) {
            if (playedAnyInSession) markEnded(cardKey, playlistUri, isPodcastOrBook = false) else stop()
            return
        }
        for (idx in startIndex until total) {
            if (_state.value.cardKey != cardKey) return
            val track = currentTracks[idx]
            val label = formatTrackLabel(track)
            _state.value = PreviewState(
                cardKey = cardKey,
                playlistUri = playlistUri,
                endedCardKey = null,
                playing = false,
                loading = true,
                trackIndex = idx,
                totalTracks = total,
                label = label,
                isPodcastOrBook = false,
            )
            val clipUrl = withContext(Dispatchers.IO) { resolveTrackPreviewUrl(track) }
            if (_state.value.cardKey != cardKey) return
            if (!clipUrl.isNullOrBlank()) {
                currentIndex = idx
                playedAnyInSession = true
                beginPlaylistPlayback(context, cardKey, playlistUri, idx, label, clipUrl)
                return
            }
        }
        Log.d(TAG, "No more playable snippets for $playlistUri")
        if (playedAnyInSession) markEnded(cardKey, playlistUri, isPodcastOrBook = false) else stop()
    }

    private fun beginPlaylistPlayback(
        context: Context,
        cardKey: String,
        playlistUri: String,
        idx: Int,
        label: String,
        clipUrl: String,
    ) {
        val player = ensurePlayer(context)
        player.setMediaItem(MediaItem.fromUri(clipUrl))
        player.prepare()
        player.playWhenReady = true
        _state.value = PreviewState(
            cardKey = cardKey,
            playlistUri = playlistUri,
            endedCardKey = null,
            playing = player.isPlaying,
            loading = !player.isPlaying,
            trackIndex = idx,
            totalTracks = currentTracks.size,
            label = label,
            isPodcastOrBook = false,
        )
        var elapsedMs = 0L
        snippetTimerJob?.cancel()
        snippetTimerJob = scope.launch {
            while (isActive && _state.value.cardKey == cardKey && elapsedMs < SNIPPET_DURATION_MS) {
                val p = exo
                if (p != null) {
                    val nowPlaying = p.isPlaying
                    val nowLoading = p.playbackState == Player.STATE_BUFFERING && !nowPlaying
                    val cur = _state.value
                    if (cur.playing != nowPlaying || cur.loading != nowLoading) {
                        _state.value = cur.copy(playing = nowPlaying, loading = nowLoading)
                    }
                }
                delay(TIMER_POLL_MS)
                elapsedMs += TIMER_POLL_MS
            }
            if (_state.value.cardKey == cardKey) {
                val nextIndex = currentIndex + 1
                if (nextIndex < currentTracks.size) {
                    playFromIndex(context, cardKey, playlistUri, nextIndex)
                } else {
                    markEnded(cardKey, playlistUri, isPodcastOrBook = false)
                }
            }
        }
    }

    private fun beginShowPlayback(
        context: Context,
        cardKey: String,
        uri: String,
        clipUrl: String,
    ) {
        val player = ensurePlayer(context)
        player.setMediaItem(MediaItem.fromUri(clipUrl))
        player.prepare()
        player.playWhenReady = true
        playedAnyInSession = true
        _state.value = PreviewState(
            cardKey = cardKey,
            playlistUri = uri,
            endedCardKey = null,
            playing = player.isPlaying,
            loading = !player.isPlaying,
            positionMs = 0L,
            durationMs = 0L,
            isPodcastOrBook = true,
        )
        snippetTimerJob?.cancel()
        snippetTimerJob = scope.launch {
            while (isActive && _state.value.cardKey == cardKey) {
                val p = exo
                if (p != null) {
                    val rawDuration = p.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
                    val capDuration = when {
                        rawDuration in 1L..MAX_SHOW_CLIP_MS -> rawDuration
                        else -> FALLBACK_SHOW_PREVIEW_MS
                    }
                    val pos = p.currentPosition.coerceAtLeast(0L)
                    if (rawDuration > MAX_SHOW_CLIP_MS && pos >= capDuration) {
                        markEnded(cardKey, uri, isPodcastOrBook = true)
                        return@launch
                    }
                    val isBuf = p.playbackState == Player.STATE_BUFFERING
                    _state.value = _state.value.copy(
                        playing = p.isPlaying,
                        loading = isBuf && !p.isPlaying,
                        positionMs = pos.coerceAtMost(capDuration),
                        durationMs = if (rawDuration > 0L) capDuration else 0L,
                    )
                }
                delay(TIMER_POLL_MS)
            }
        }
    }

    private fun ensurePlayer(context: Context): ExoPlayer {
        exo?.let { return it }
        val appCtx = context.applicationContext
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent(UA)
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        return ExoPlayer.Builder(appCtx)
            .setMediaSourceFactory(DefaultMediaSourceFactory(http))
            .setAudioAttributes(audioAttrs, false)
            .build().apply {
                repeatMode = Player.REPEAT_MODE_OFF
                addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        val cur = _state.value
                        if (cur.cardKey != null && (isPlaying != cur.playing || (isPlaying && cur.loading))) {
                            _state.value = cur.copy(
                                playing = isPlaying,
                                loading = if (isPlaying) false else playbackState == Player.STATE_BUFFERING,
                            )
                        }
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        val cur = _state.value
                        val key = cur.cardKey ?: return
                        if (playbackState == Player.STATE_ENDED) {
                            previewJob?.cancel()
                            if (cur.isPodcastOrBook) {
                                markEnded(key, cur.playlistUri, isPodcastOrBook = true)
                            } else if (this@HomePlaylistPreview.currentTracks.isNotEmpty()) {
                                val nextIndex = currentIndex + 1
                                if (nextIndex < this@HomePlaylistPreview.currentTracks.size) {
                                    previewJob = scope.launch {
                                        playFromIndex(appCtx, key, cur.playlistUri.orEmpty(), nextIndex)
                                    }
                                } else {
                                    markEnded(key, cur.playlistUri, isPodcastOrBook = false)
                                }
                            }
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        val cur = _state.value
                        val key = cur.cardKey ?: return
                        Log.w(TAG, "Snippet playback error: ${error.message}")
                        previewJob?.cancel()
                        if (cur.isPodcastOrBook) {
                            stop()
                        } else if (this@HomePlaylistPreview.currentTracks.isNotEmpty()) {
                            val nextIndex = currentIndex + 1
                            if (nextIndex < this@HomePlaylistPreview.currentTracks.size) {
                                previewJob = scope.launch {
                                    playFromIndex(appCtx, key, cur.playlistUri.orEmpty(), nextIndex)
                                }
                            } else if (playedAnyInSession) {
                                markEnded(key, cur.playlistUri, isPodcastOrBook = false)
                            } else {
                                stop()
                            }
                        } else {
                            stop()
                        }
                    }
                })
            }.also { exo = it }
    }

    /** Reusable cached 30-second preview lookup (iTunes -> Deezer -> cleaned retry -> Spotify Embed) for Clips discovery. */
    internal fun resolveSongPreviewUrl(uri: String, title: String, artist: String): String? {
        snippetUrlCache[uri]?.let { return it }
        val cleanTitle = title.trim()
        val cleanArtist = artist.substringBefore(',').trim()
        if (cleanTitle.isBlank()) return null
        val stripped = cleanTitle
            .replace(Regex("""\s*[\(\[].*?[\)\]]\s*"""), " ")
            .replace(Regex("""\s*-\s*(remaster|radio edit|single version|album version|explicit|clean|bonus|deluxe|from\b).*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+\b(?:feat|ft)\.?\s+.*$""", RegexOption.IGNORE_CASE), "")
            .trim()
        val url = fetchItunesPreviewUrl(cleanTitle, cleanArtist)
            ?: fetchDeezerPreviewUrl(cleanTitle, cleanArtist)
            ?: (if (stripped.isNotBlank() && !stripped.equals(cleanTitle, ignoreCase = true)) {
                fetchItunesPreviewUrl(stripped, cleanArtist)
                    ?: fetchDeezerPreviewUrl(stripped, cleanArtist)
            } else null)
            ?: fetchDeezerLoosePreviewUrl(stripped.ifBlank { cleanTitle }, cleanArtist)
            ?: fetchSpotifyEmbedPreviewUrl(uri)
        if (!url.isNullOrBlank()) snippetUrlCache[uri] = url
        return url
    }

    private fun resolveTrackPreviewUrl(track: Track): String? =
        resolveSongPreviewUrl(track.uri, track.name, track.artists.firstOrNull()?.name.orEmpty())

    private fun fetchItunesPreviewUrl(title: String, artist: String): String? {
        val term = URLEncoder.encode(listOf(artist, title).filter { it.isNotBlank() }.joinToString(" "), "UTF-8")
        val body = httpGet("https://itunes.apple.com/search?term=$term&entity=song&limit=8") ?: return null
        return parseItunesPreviewUrl(body, title, artist)
    }

    private fun fetchDeezerPreviewUrl(title: String, artist: String): String? {
        val q = if (artist.isNotBlank()) """artist:"$artist" track:"$title"""" else title
        val encoded = URLEncoder.encode(q, "UTF-8")
        val body = httpGet("https://api.deezer.com/search?q=$encoded&limit=8") ?: return null
        return parseDeezerPreviewUrl(body, title, artist)
    }

    private fun fetchDeezerLoosePreviewUrl(title: String, artist: String): String? {
        val q = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (q.isBlank()) return null
        val encoded = URLEncoder.encode(q, "UTF-8")
        val body = httpGet("https://api.deezer.com/search?q=$encoded&limit=8") ?: return null
        return parseDeezerPreviewUrl(body, title, artist)
    }

    private fun fetchItunesAudiobookPreviewUrl(title: String, author: String): String? {
        if (title.isBlank()) return null
        val term = URLEncoder.encode(listOf(title, author).filter { it.isNotBlank() }.joinToString(" "), "UTF-8")
        val body = httpGet("https://itunes.apple.com/search?term=$term&media=audiobook&limit=6") ?: return null
        return findMatchingPreview(JSONObject(body).optJSONArray("results"), title, author) { item ->
            PreviewMatchCandidate(
                url = item.optString("previewUrl"),
                title = item.optString("collectionName").ifBlank { item.optString("trackName") },
                artist = item.optString("artistName"),
            )
        }
    }

    private fun fetchSpotifyEmbedPreviewUrl(uri: String): String? {
        val id = uri.substringAfterLast(':').takeIf { it.isNotBlank() } ?: return null
        val kind = when {
            uri.startsWith("spotify:episode:") -> "episode"
            uri.startsWith("spotify:chapter:") -> "episode"
            uri.startsWith("spotify:show:") -> "show"
            uri.startsWith("spotify:audiobook:") -> "audiobook"
            uri.startsWith("spotify:album:") -> "album"
            else -> "track"
        }
        val html = httpGet("https://open.spotify.com/embed/$kind/$id") ?: return null
        return parseSpotifyEmbedPreviewUrl(html)
    }

    internal fun parseItunesPreviewUrl(body: String, title: String, artist: String): String? =
        findMatchingPreview(JSONObject(body).optJSONArray("results"), title, artist) { item ->
            PreviewMatchCandidate(
                url = item.optString("previewUrl"),
                title = item.optString("trackName"),
                artist = item.optString("artistName"),
            )
        }

    internal fun parseDeezerPreviewUrl(body: String, title: String, artist: String): String? =
        findMatchingPreview(JSONObject(body).optJSONArray("data"), title, artist) { item ->
            PreviewMatchCandidate(
                url = item.optString("preview"),
                title = item.optString("title"),
                artist = item.optJSONObject("artist")?.optString("name").orEmpty(),
            )
        }

    private data class PreviewMatchCandidate(val url: String, val title: String, val artist: String)

    private inline fun findMatchingPreview(
        arr: org.json.JSONArray?,
        title: String,
        artist: String,
        extract: (JSONObject) -> PreviewMatchCandidate,
    ): String? {
        if (arr == null) return null
        val wantTitle = LyricsApi.matchKey(title)
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val cand = extract(item)
            val url = cand.url.trim()
            if (!url.startsWith("http")) continue
            if (artist.isNotBlank() && !LyricsMatch.sameArtist(cand.artist, artist)) continue
            val candTitle = LyricsApi.matchKey(cand.title)
            if (wantTitle.isNotEmpty() && candTitle.isNotEmpty() &&
                !(candTitle == wantTitle || candTitle.contains(wantTitle) || wantTitle.contains(candTitle))
            ) continue
            return url
        }
        return null
    }

    internal fun parseSpotifyEmbedPreviewUrl(html: String): String? =
        embedAudioRegex.find(html)?.groupValues?.getOrNull(1)
            ?.replace("\\u0026", "&")
            ?.replace("\\/", "/")
            ?.takeIf { it.startsWith("http") }

    private fun httpGet(spec: String): String? = runCatching {
        DataSaver.check()
        val conn = (URL(spec).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = FETCH_TIMEOUT_MS
            readTimeout = FETCH_TIMEOUT_MS
            setRequestProperty("User-Agent", UA)
        }
        try {
            if (conn.responseCode !in 200..299) return@runCatching null
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}
