package com.music.spotui.data.sync

import android.content.Context
import app.myspoti.host.android.AppLog
import app.myspoti.host.android.MyspotiRuntime
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.data.preferences.LikedSyncStore
import com.music.spotui.di.Graph
import com.music.spotui.di.SongPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

internal data class SpotifySyncTrack(
    val id: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val addedAtMs: Long? = null,
)

internal interface LikedSyncGateway {
    val isOnline: Boolean
    val isSpotifyReady: Boolean
    suspend fun isYtmSignedIn(): Boolean
    suspend fun spotifyLikedTracks(): Pair<List<SpotifySyncTrack>, Boolean>
    suspend fun spotifyTrackById(id: String): SpotifySyncTrack?
    suspend fun spotifySearch(query: String): List<LikedTrackMatcher.SyncTrackCandidate>
    suspend fun spotifyLikeTrack(id: String)
    suspend fun ytmLikedTracks(): Pair<List<YtMusicSyncClient.LikedTrack>, Boolean>
    suspend fun ytmSearch(query: String): List<LikedTrackMatcher.SyncTrackCandidate>
    suspend fun ytmLikeTrack(videoId: String)
    fun onSpotifyTrackSavedLocally(spotifyId: String)
}

/**
 * Core state machine for future-only two-way Spotify <-> YouTube Music Liked Music sync.
 * Separated from Android singletons so baseline capture, forward diffing, live taps,
 * deduplication, and unlike suppression are straightforward to test on the JVM.
 */
internal class LikedSyncEngine(
    private val store: LikedSyncStore.Store,
    private val gateway: LikedSyncGateway,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val syncMutex = Mutex()

    suspend fun enableWithBaseline(): Result<Unit> = syncMutex.withLock {
        if (!gateway.isOnline || !gateway.isSpotifyReady || !gateway.isYtmSignedIn()) {
            return@withLock Result.failure(IllegalStateException("Both Spotify and YouTube Music must be connected online"))
        }
        return@withLock runCatching {
            val (spTracks, _) = gateway.spotifyLikedTracks()
            val (ytmTracks, _) = gateway.ytmLikedTracks()
            store.enableWithBaseline(
                spotifyIds = spTracks.mapTo(LinkedHashSet()) { it.id },
                ytmIds = ytmTracks.mapTo(LinkedHashSet()) { it.id },
                enabledAtMs = nowMs(),
            )
            Unit
        }
    }

    fun disable() {
        store.disable()
    }

    suspend fun onSpotifyTap(trackId: String, liked: Boolean) = syncMutex.withLock {
        val snap = store.snapshot
        if (!snap.enabled || trackId.isBlank()) return@withLock
        if (!liked) {
            store.recordSpotifyUnlike(trackId)
            return@withLock
        }
        if (trackId in snap.baselineSpotifyIds ||
            trackId in snap.processedSpotifyIds ||
            trackId in snap.unlikedSpotifyIds
        ) {
            return@withLock
        }
        if (!gateway.isOnline || !gateway.isYtmSignedIn()) return@withLock
        val spTrack = gateway.spotifyTrackById(trackId) ?: return@withLock
        syncSpotifyTrackToYtm(spTrack, existingYtmIds = store.snapshot.knownYtmIds)
    }

    suspend fun syncNow() = syncMutex.withLock {
        val initial = store.snapshot
        if (!initial.enabled || !gateway.isOnline || !gateway.isSpotifyReady || !gateway.isYtmSignedIn()) {
            return@withLock
        }
        val (spTracks, spComplete) = runCatching { gateway.spotifyLikedTracks() }.getOrNull() ?: return@withLock
        val (ytmTracks, ytmComplete) = runCatching { gateway.ytmLikedTracks() }.getOrNull() ?: return@withLock

        val currentSpotifyIds = spTracks.mapTo(LinkedHashSet()) { it.id }
        val currentYtmIds = ytmTracks.mapTo(LinkedHashSet()) { it.id }

        // Step 1: Detect external un-likes on complete snapshots BEFORE forward-syncing anything.
        if (spComplete) {
            for (prevId in store.snapshot.knownSpotifyIds) {
                if (prevId !in currentSpotifyIds) store.recordSpotifyUnlike(prevId)
            }
        }
        if (ytmComplete) {
            for (prevId in store.snapshot.knownYtmIds) {
                if (prevId !in currentYtmIds) store.recordYtmUnlike(prevId)
            }
        }

        // Step 2: Spotify -> YouTube Music forward additions.
        for (spTrack in spTracks) {
            val snap = store.snapshot
            if (spTrack.id in snap.knownSpotifyIds ||
                spTrack.id in snap.baselineSpotifyIds ||
                spTrack.id in snap.processedSpotifyIds ||
                spTrack.id in snap.unlikedSpotifyIds
            ) {
                continue
            }
            if (spTrack.addedAtMs != null && snap.enabledAtMs > 0L && spTrack.addedAtMs < snap.enabledAtMs) {
                store.update { it.copy(knownSpotifyIds = it.knownSpotifyIds + spTrack.id) }
                continue
            }
            syncSpotifyTrackToYtm(spTrack, existingYtmIds = currentYtmIds + store.snapshot.knownYtmIds)
        }

        // Step 3: YouTube Music -> Spotify forward additions.
        for (ytmTrack in ytmTracks) {
            val snap = store.snapshot
            if (ytmTrack.id in snap.knownYtmIds ||
                ytmTrack.id in snap.baselineYtmIds ||
                ytmTrack.id in snap.processedYtmIds ||
                ytmTrack.id in snap.unlikedYtmIds
            ) {
                continue
            }
            syncYtmTrackToSpotify(ytmTrack, existingSpotifyIds = currentSpotifyIds + store.snapshot.knownSpotifyIds)
        }

        // Step 4: Refresh known ID sets so subsequent syncs inspect only deltas.
        store.update { s ->
            val spFinal = if (spComplete) currentSpotifyIds + s.ytmToSpotify.values.filter { it !in s.unlikedSpotifyIds } else s.knownSpotifyIds + currentSpotifyIds
            val ytmFinal = if (ytmComplete) currentYtmIds + s.spotifyToYtm.values.filter { it !in s.unlikedYtmIds } else s.knownYtmIds + currentYtmIds
            s.copy(knownSpotifyIds = spFinal, knownYtmIds = ytmFinal)
        }
    }

    private suspend fun syncSpotifyTrackToYtm(track: SpotifySyncTrack, existingYtmIds: Set<String>) {
        val cleanTitle = LikedTrackMatcher.cleanTitle(track.title)
        val cleanArtist = LikedTrackMatcher.cleanArtist(track.artist)
        val primaryQuery = listOf(cleanTitle, cleanArtist).filter { it.isNotBlank() }.joinToString(" ")
        var candidates = runCatching { gateway.ytmSearch(primaryQuery) }.getOrDefault(emptyList())
        var matched = LikedTrackMatcher.match(track.title, track.artist, track.durationMs, candidates)
        if (matched == null && cleanTitle.isNotBlank() && cleanTitle != primaryQuery) {
            candidates = runCatching { gateway.ytmSearch(cleanTitle) }.getOrDefault(emptyList())
            matched = LikedTrackMatcher.match(track.title, track.artist, track.durationMs, candidates)
        }
        if (matched == null) {
            // No matching candidate found right now; leave unprocessed unless baseline/unliked so later retry can match,
            // OR keep track known without throwing.
            store.update { it.copy(knownSpotifyIds = it.knownSpotifyIds + track.id) }
            return
        }
        val snap = store.snapshot
        if (matched.id in snap.unlikedYtmIds) {
            store.markSpotifyProcessed(track.id, null)
            return
        }
        if (matched.id in snap.baselineYtmIds || matched.id in existingYtmIds || matched.id in snap.processedYtmIds) {
            store.markSpotifyProcessed(track.id, matched.id)
            return
        }
        val likedOk = runCatching { gateway.ytmLikeTrack(matched.id) }.isSuccess
        if (likedOk) {
            store.markSpotifyProcessed(track.id, matched.id)
        }
    }

    private suspend fun syncYtmTrackToSpotify(track: YtMusicSyncClient.LikedTrack, existingSpotifyIds: Set<String>) {
        val cleanTitle = LikedTrackMatcher.cleanTitle(track.title)
        val cleanArtist = LikedTrackMatcher.cleanArtist(track.artist)
        val primaryQuery = listOf(cleanTitle, cleanArtist).filter { it.isNotBlank() }.joinToString(" ")
        var candidates = runCatching { gateway.spotifySearch(primaryQuery) }.getOrDefault(emptyList())
        var matched = LikedTrackMatcher.match(track.title, track.artist, track.durationMs, candidates)
        if (matched == null && cleanTitle.isNotBlank() && cleanTitle != primaryQuery) {
            candidates = runCatching { gateway.spotifySearch(cleanTitle) }.getOrDefault(emptyList())
            matched = LikedTrackMatcher.match(track.title, track.artist, track.durationMs, candidates)
        }
        if (matched == null) {
            store.update { it.copy(knownYtmIds = it.knownYtmIds + track.id) }
            return
        }
        val snap = store.snapshot
        if (matched.id in snap.unlikedSpotifyIds) {
            store.markYtmProcessed(track.id, null)
            return
        }
        if (matched.id in snap.baselineSpotifyIds || matched.id in existingSpotifyIds || matched.id in snap.processedSpotifyIds) {
            store.markYtmProcessed(track.id, matched.id)
            return
        }
        val addedOk = runCatching { gateway.spotifyLikeTrack(matched.id) }.isSuccess
        if (addedOk) {
            gateway.onSpotifyTrackSavedLocally(matched.id)
            store.markYtmProcessed(track.id, matched.id)
        }
    }
}

/** Application-scoped coordinator for future-only Spotify <-> YouTube Music Liked Music sync. */
object LikedMusicSync {
    private const val PAGE_SIZE = 50
    private const val MAX_SPOTIFY_PAGES = 100
    private const val MAX_YTM_PAGES = 60
    private const val MIN_SYNC_GAP_MS = 15_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pendingTapJobs = ConcurrentHashMap<String, Job>()
    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy
    @Volatile private var started = false
    @Volatile private var lastSyncAtMs = 0L

    private val gateway = object : LikedSyncGateway {
        override val isOnline: Boolean
            get() = OfflineStore.isOnline(Graph.app)

        override val isSpotifyReady: Boolean
            get() = MyspotiRuntime.isStarted && MyspotiRuntime.api.ready.value

        override suspend fun isYtmSignedIn(): Boolean =
            YtMusicSyncClient.isSignedIn(Graph.app)

        override suspend fun spotifyLikedTracks(): Pair<List<SpotifySyncTrack>, Boolean> {
            val out = ArrayList<SpotifySyncTrack>()
            var offset: Int? = 0
            var pages = 0
            while (offset != null && pages < MAX_SPOTIFY_PAGES) {
                val page = MyspotiRuntime.api.library.likedTracks(offset = offset, limit = PAGE_SIZE)
                for (saved in page.items) {
                    val id = saved.track.uri.substringAfterLast(':')
                    if (id.isNotBlank()) {
                        out += SpotifySyncTrack(
                            id = id,
                            title = saved.track.name,
                            artist = saved.track.artists.joinToString(", ") { it.name },
                            durationMs = saved.track.durationMs,
                            addedAtMs = parseIsoMs(saved.addedAt),
                        )
                    }
                }
                offset = page.nextOffset
                pages++
            }
            return out to (offset == null)
        }

        override suspend fun spotifyTrackById(id: String): SpotifySyncTrack? {
            val now = SongPlayer.currentLyricsTrack()?.takeIf { it.trackId == id }
            if (now != null && now.title.isNotBlank()) {
                return SpotifySyncTrack(id, now.title, now.artist, now.durationMs)
            }
            val t = runCatching { MyspotiRuntime.api.catalog.track("spotify:track:$id") }.getOrNull() ?: return null
            return SpotifySyncTrack(
                id = id,
                title = t.name,
                artist = t.artists.joinToString(", ") { it.name },
                durationMs = t.durationMs,
            )
        }

        override suspend fun spotifySearch(query: String): List<LikedTrackMatcher.SyncTrackCandidate> {
            if (query.isBlank()) return emptyList()
            val page = MyspotiRuntime.api.search.tracks(query, offset = 0, limit = 20)
            return page.items.mapNotNull { t ->
                val id = t.uri.substringAfterLast(':')
                if (id.isBlank()) null
                else LikedTrackMatcher.SyncTrackCandidate(
                    id = id,
                    title = t.name,
                    artist = t.artists.joinToString(", ") { it.name },
                    durationMs = t.durationMs,
                    isOfficialAudio = true,
                )
            }
        }

        override suspend fun spotifyLikeTrack(id: String) {
            MyspotiRuntime.api.library.add(listOf("spotify:track:$id"))
        }

        override suspend fun ytmLikedTracks(): Pair<List<YtMusicSyncClient.LikedTrack>, Boolean> =
            YtMusicSyncClient.likedTracks(Graph.app, maxPages = MAX_YTM_PAGES)

        override suspend fun ytmSearch(query: String): List<LikedTrackMatcher.SyncTrackCandidate> =
            YtMusicSyncClient.searchTracks(Graph.app, query)

        override suspend fun ytmLikeTrack(videoId: String) {
            YtMusicSyncClient.likeTrack(Graph.app, videoId)
        }

        override fun onSpotifyTrackSavedLocally(spotifyId: String) {
            SongPlayer.markExternallySaved(spotifyId)
        }
    }

    private fun engine(context: Context): LikedSyncEngine =
        LikedSyncEngine(LikedSyncStore.forContext(context), gateway)

    fun start(context: Context) {
        val store = LikedSyncStore.forContext(context)
        _enabled.value = store.snapshot.enabled
        if (started) return
        started = true
        scope.launch {
            SongPlayer.likedTaps.collect { (trackId, liked) ->
                if (!store.snapshot.enabled || trackId.isBlank()) return@collect
                pendingTapJobs.remove(trackId)?.cancel()
                if (!liked) {
                    engine(Graph.app).onSpotifyTap(trackId, liked = false)
                } else {
                    pendingTapJobs[trackId] = launch {
                        delay(1_200L)
                        if (SongPlayer.library["spotify:track:$trackId"] == false) return@launch
                        runCatching { engine(Graph.app).onSpotifyTap(trackId, liked = true) }
                            .onFailure { AppLog.d("liked sync live tap failed for $trackId: ${it.message}") }
                    }
                }
            }
        }
        scope.launch {
            if (!MyspotiRuntime.isStarted) return@launch
            MyspotiRuntime.api.ready.collect { ready ->
                if (ready && store.snapshot.enabled) scheduleSync(force = false)
            }
        }
    }

    suspend fun enableWithBaseline(context: Context): Result<Unit> {
        val store = LikedSyncStore.forContext(context)
        _busy.value = true
        return try {
            engine(context).enableWithBaseline().also { res ->
                _enabled.value = store.snapshot.enabled
                if (res.isSuccess) lastSyncAtMs = System.currentTimeMillis()
            }
        } finally {
            _busy.value = false
        }
    }

    fun disable(context: Context) {
        engine(context).disable()
        _enabled.value = false
    }

    fun scheduleSync(force: Boolean = false) {
        val snap = LikedSyncStore.forContext(Graph.app).snapshot
        if (!snap.enabled) return
        val now = System.currentTimeMillis()
        if (!force && now - lastSyncAtMs < MIN_SYNC_GAP_MS) return
        lastSyncAtMs = now
        scope.launch {
            runCatching { engine(Graph.app).syncNow() }
                .onFailure { AppLog.d("liked sync cycle failed: ${it.message}") }
        }
    }

    internal fun parseIsoMs(iso: String?): Long? =
        iso?.takeIf { it.isNotBlank() }?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
}
