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

internal data class SyncRunReport(
    val addedToYtm: Int = 0,
    val addedToSpotify: Int = 0,
    val unmatchedSpotify: Int = 0,
    val unmatchedYtm: Int = 0,
    val checkedSpotify: Int = 0,
    val checkedYtm: Int = 0,
    val error: String? = null,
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
    suspend fun ytmResolveDurationMs(videoId: String): Long = 0L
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
    private val spotifyMissCounts = ConcurrentHashMap<String, Int>()
    private val ytmMissCounts = ConcurrentHashMap<String, Int>()

    companion object {
        private const val MAX_AUTO_MISS_RETRIES = 3
    }

    suspend fun enableWithBaseline(): Result<Unit> = syncMutex.withLock {
        if (!gateway.isOnline || !gateway.isSpotifyReady || !gateway.isYtmSignedIn()) {
            return@withLock Result.failure(IllegalStateException("Both Spotify and YouTube Music must be connected online"))
        }
        return@withLock runCatching {
            val (spTracks, _) = gateway.spotifyLikedTracks()
            val (ytmTracks, _) = gateway.ytmLikedTracks()
            spotifyMissCounts.clear()
            ytmMissCounts.clear()
            store.enableWithBaseline(
                spotifyIds = spTracks.mapTo(LinkedHashSet()) { it.id },
                ytmIds = ytmTracks.mapTo(LinkedHashSet()) { it.id },
                enabledAtMs = nowMs(),
            )
            Unit
        }
    }

    fun disable() {
        spotifyMissCounts.clear()
        ytmMissCounts.clear()
        store.disable()
    }

    suspend fun onSpotifyTap(trackId: String, liked: Boolean): Boolean = syncMutex.withLock {
        val snap = store.snapshot
        if (!snap.enabled || trackId.isBlank()) return@withLock false
        if (!liked) {
            spotifyMissCounts.remove(trackId)
            store.recordSpotifyUnlike(trackId)
            return@withLock false
        }
        if (trackId in snap.baselineSpotifyIds ||
            trackId in snap.processedSpotifyIds ||
            trackId in snap.unlikedSpotifyIds
        ) {
            return@withLock false
        }
        if (!gateway.isOnline || !gateway.isYtmSignedIn()) return@withLock false
        val spTrack = gateway.spotifyTrackById(trackId) ?: return@withLock false
        syncSpotifyTrackToYtm(spTrack, existingYtmIds = store.snapshot.knownYtmIds)
    }

    suspend fun syncNow(retryUnmatched: Boolean = false): SyncRunReport? = syncMutex.withLock {
        val initial = store.snapshot
        if (!initial.enabled || !gateway.isOnline || !gateway.isSpotifyReady || !gateway.isYtmSignedIn()) {
            return@withLock null
        }
        if (retryUnmatched) {
            spotifyMissCounts.clear()
            ytmMissCounts.clear()
        }
        val (spTracks, spComplete) = runCatching { gateway.spotifyLikedTracks() }
            .getOrElse { e -> return@withLock SyncRunReport(error = "Spotify read failed: ${e.message}") }
        val (ytmTracks, ytmComplete) = runCatching { gateway.ytmLikedTracks() }
            .getOrElse { e -> return@withLock SyncRunReport(error = "YouTube Music read failed: ${e.message}") }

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

        var addedToYtm = 0
        var unmatchedSpotify = 0
        var addedToSpotify = 0
        var unmatchedYtm = 0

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
            if (!retryUnmatched && (spotifyMissCounts[spTrack.id] ?: 0) >= MAX_AUTO_MISS_RETRIES) {
                continue
            }
            if (syncSpotifyTrackToYtm(spTrack, existingYtmIds = currentYtmIds + store.snapshot.knownYtmIds)) {
                spotifyMissCounts.remove(spTrack.id)
                addedToYtm++
            } else if (spTrack.id !in store.snapshot.processedSpotifyIds) {
                spotifyMissCounts[spTrack.id] = (spotifyMissCounts[spTrack.id] ?: 0) + 1
                unmatchedSpotify++
            }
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
            if (!retryUnmatched && (ytmMissCounts[ytmTrack.id] ?: 0) >= MAX_AUTO_MISS_RETRIES) {
                continue
            }
            if (syncYtmTrackToSpotify(ytmTrack, existingSpotifyIds = currentSpotifyIds + store.snapshot.knownSpotifyIds)) {
                ytmMissCounts.remove(ytmTrack.id)
                addedToSpotify++
            } else if (ytmTrack.id !in store.snapshot.processedYtmIds) {
                ytmMissCounts[ytmTrack.id] = (ytmMissCounts[ytmTrack.id] ?: 0) + 1
                unmatchedYtm++
            }
        }

        // Step 4: Refresh known ID sets ONLY for handled (baseline/processed/paired) tracks,
        // so unmatched tracks can retry instead of being silently forgotten forever.
        store.update { s ->
            val spTracked = currentSpotifyIds.filterTo(LinkedHashSet()) { id ->
                id in s.baselineSpotifyIds || id in s.processedSpotifyIds || id in s.unlikedSpotifyIds || id in s.spotifyToYtm || id in s.ytmToSpotify.values
            }
            val ytmTracked = currentYtmIds.filterTo(LinkedHashSet()) { id ->
                id in s.baselineYtmIds || id in s.processedYtmIds || id in s.unlikedYtmIds || id in s.ytmToSpotify || id in s.spotifyToYtm.values
            }
            val spFinal = if (spComplete) spTracked + s.ytmToSpotify.values.filter { it !in s.unlikedSpotifyIds } else s.knownSpotifyIds + spTracked
            val ytmFinal = if (ytmComplete) ytmTracked + s.spotifyToYtm.values.filter { it !in s.unlikedYtmIds } else s.knownYtmIds + ytmTracked
            s.copy(knownSpotifyIds = spFinal, knownYtmIds = ytmFinal)
        }

        return@withLock SyncRunReport(
            addedToYtm = addedToYtm,
            addedToSpotify = addedToSpotify,
            unmatchedSpotify = unmatchedSpotify,
            unmatchedYtm = unmatchedYtm,
            checkedSpotify = spTracks.size,
            checkedYtm = ytmTracks.size,
        )
    }

    private suspend fun syncSpotifyTrackToYtm(track: SpotifySyncTrack, existingYtmIds: Set<String>): Boolean {
        val queries = LikedTrackMatcher.searchQueries(track.title, track.artist)
        var matched: LikedTrackMatcher.SyncTrackCandidate? = null
        for (query in queries) {
            val rawCandidates = runCatching { gateway.ytmSearch(query) }.getOrDefault(emptyList())
            if (rawCandidates.isEmpty()) continue
            val hydrated = rawCandidates.mapIndexed { index, cand ->
                if (track.durationMs > 0L && cand.durationMs <= 0L && index < 3) {
                    val resolved = runCatching { gateway.ytmResolveDurationMs(cand.id) }.getOrDefault(0L)
                    if (resolved > 0L) cand.copy(durationMs = resolved) else cand
                } else {
                    cand
                }
            }
            matched = LikedTrackMatcher.match(track.title, track.artist, track.durationMs, hydrated)
            if (matched != null) break
        }
        if (matched == null) return false

        val snap = store.snapshot
        if (matched.id in snap.unlikedYtmIds) {
            store.markSpotifyProcessed(track.id, null)
            return false
        }
        if (matched.id in snap.baselineYtmIds || matched.id in existingYtmIds || matched.id in snap.processedYtmIds) {
            store.markSpotifyProcessed(track.id, matched.id)
            return false
        }
        val likedOk = runCatching { gateway.ytmLikeTrack(matched.id) }
            .onFailure { AppLog.d("liked sync ytmLike failed for ${matched.id}: ${it.message}") }
            .isSuccess
        if (likedOk) {
            store.markSpotifyProcessed(track.id, matched.id)
        }
        return likedOk
    }

    private suspend fun syncYtmTrackToSpotify(track: YtMusicSyncClient.LikedTrack, existingSpotifyIds: Set<String>): Boolean {
        val queries = LikedTrackMatcher.searchQueries(track.title, track.artist)
        var matched: LikedTrackMatcher.SyncTrackCandidate? = null
        for (query in queries) {
            val candidates = runCatching { gateway.spotifySearch(query) }.getOrDefault(emptyList())
            if (candidates.isEmpty()) continue
            matched = LikedTrackMatcher.match(track.title, track.artist, track.durationMs, candidates)
            if (matched != null) break
        }
        if (matched == null) return false

        val snap = store.snapshot
        if (matched.id in snap.unlikedSpotifyIds) {
            store.markYtmProcessed(track.id, null)
            return false
        }
        if (matched.id in snap.baselineSpotifyIds || matched.id in existingSpotifyIds || matched.id in snap.processedSpotifyIds) {
            store.markYtmProcessed(track.id, matched.id)
            return false
        }
        val addedOk = runCatching { gateway.spotifyLikeTrack(matched.id) }
            .onFailure { AppLog.d("liked sync spotifyLike failed for ${matched.id}: ${it.message}") }
            .isSuccess
        if (addedOk) {
            gateway.onSpotifyTrackSavedLocally(matched.id)
            store.markYtmProcessed(track.id, matched.id)
        }
        return addedOk
    }
}

/** Application-scoped coordinator for future-only Spotify <-> YouTube Music Liked Music sync. */
object LikedMusicSync {
    private const val PAGE_SIZE = 50
    private const val MAX_SPOTIFY_PAGES = 100
    private const val MAX_YTM_PAGES = 60
    private const val MIN_SYNC_GAP_MS = 3_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pendingTapJobs = ConcurrentHashMap<String, Job>()
    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy
    private val _status = MutableStateFlow<String?>(null)
    val status: StateFlow<String?> = _status
    @Volatile private var started = false
    @Volatile private var lastSyncAtMs = 0L

    private val gateway = object : LikedSyncGateway {
        override val isOnline: Boolean
            get() = OfflineStore.isOnline(Graph.app)

        override val isSpotifyReady: Boolean
            get() = MyspotiRuntime.isStarted && MyspotiRuntime.spotify.ready.value

        override suspend fun isYtmSignedIn(): Boolean =
            YtMusicSyncClient.isSignedIn(Graph.app)

        override suspend fun spotifyLikedTracks(): Pair<List<SpotifySyncTrack>, Boolean> {
            val out = ArrayList<SpotifySyncTrack>()
            val first = MyspotiRuntime.spotify.library.likedTracks(offset = 0, limit = PAGE_SIZE)
            fun append(page: app.myspoti.api.Page<app.myspoti.api.SavedTrack>) {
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
            }
            append(first)
            var offset: Int? = first.nextOffset
            var pages = 1
            while (offset != null && pages < MAX_SPOTIFY_PAGES) {
                val page = runCatching {
                    MyspotiRuntime.spotify.library.likedTracks(offset = offset, limit = PAGE_SIZE)
                }.getOrNull() ?: return out to false
                append(page)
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
            val t = runCatching { MyspotiRuntime.spotify.catalog.track("spotify:track:$id") }.getOrNull() ?: return null
            return SpotifySyncTrack(
                id = id,
                title = t.name,
                artist = t.artists.joinToString(", ") { it.name },
                durationMs = t.durationMs,
            )
        }

        override suspend fun spotifySearch(query: String): List<LikedTrackMatcher.SyncTrackCandidate> {
            if (query.isBlank()) return emptyList()
            // Query Spotify directly so external MetadataProviders (iTunes/Deezer) cannot mask Spotify URIs.
            val page = MyspotiRuntime.spotify.search.tracks(query, offset = 0, limit = 20)
            return page.items.mapNotNull { t ->
                if (!t.uri.startsWith("spotify:track:")) return@mapNotNull null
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
            MyspotiRuntime.spotify.library.add(listOf("spotify:track:$id"))
        }

        override suspend fun ytmLikedTracks(): Pair<List<YtMusicSyncClient.LikedTrack>, Boolean> =
            YtMusicSyncClient.likedTracks(Graph.app, maxPages = MAX_YTM_PAGES)

        override suspend fun ytmSearch(query: String): List<LikedTrackMatcher.SyncTrackCandidate> =
            YtMusicSyncClient.searchTracks(Graph.app, query)

        override suspend fun ytmResolveDurationMs(videoId: String): Long =
            YtMusicSyncClient.resolveDurationMs(Graph.app, videoId)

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
                        delay(800L)
                        if (SongPlayer.library["spotify:track:$trackId"] == false) return@launch
                        val added = runCatching { engine(Graph.app).onSpotifyTap(trackId, liked = true) }
                            .onFailure { AppLog.d("liked sync live tap failed for $trackId: ${it.message}") }
                            .getOrDefault(false)
                        if (added) _status.value = "Synced 1 track to YouTube Music"
                    }
                }
            }
        }
        scope.launch {
            if (!MyspotiRuntime.isStarted) return@launch
            MyspotiRuntime.spotify.ready.collect { ready ->
                if (ready && store.snapshot.enabled) scheduleSync(force = false)
            }
        }
    }

    suspend fun enableWithBaseline(context: Context): Result<Unit> {
        val store = LikedSyncStore.forContext(context)
        _busy.value = true
        return try {
            engine(context).enableWithBaseline().also { res ->
                val snap = store.snapshot
                _enabled.value = snap.enabled
                if (res.isSuccess) {
                    lastSyncAtMs = 0L
                    _status.value = "Baseline saved (${snap.baselineSpotifyIds.size} Spotify, ${snap.baselineYtmIds.size} YTM)"
                } else {
                    _status.value = res.exceptionOrNull()?.message
                }
            }
        } finally {
            _busy.value = false
        }
    }

    fun disable(context: Context) {
        engine(context).disable()
        _enabled.value = false
        _status.value = null
        lastSyncAtMs = 0L
    }

    fun scheduleSync(force: Boolean = false) {
        val snap = LikedSyncStore.forContext(Graph.app).snapshot
        if (!snap.enabled) return
        val now = System.currentTimeMillis()
        if (!force && now - lastSyncAtMs < MIN_SYNC_GAP_MS) return
        scope.launch {
            if (force) _busy.value = true
            try {
                val report = engine(Graph.app).syncNow(retryUnmatched = force)
                if (report != null) {
                    lastSyncAtMs = System.currentTimeMillis()
                    _status.value = formatReport(report)
                    AppLog.d("liked sync: ${_status.value}")
                } else if (force) {
                    _status.value = when {
                        !OfflineStore.isOnline(Graph.app) -> "Offline: connect to internet to sync"
                        !MyspotiRuntime.isStarted || !MyspotiRuntime.spotify.ready.value -> "Waiting for Spotify session..."
                        !YtMusicSyncClient.isSignedIn(Graph.app) -> "YouTube Music sign-in required"
                        else -> _status.value
                    }
                }
            } catch (e: Exception) {
                _status.value = "Sync failed: ${e.message}"
                AppLog.d("liked sync cycle failed: ${e.message}")
            } finally {
                if (force) _busy.value = false
            }
        }
    }

    private fun formatReport(r: SyncRunReport): String {
        if (r.error != null) return r.error
        val parts = buildList {
            if (r.addedToYtm > 0) add("+${r.addedToYtm} to YTM")
            if (r.addedToSpotify > 0) add("+${r.addedToSpotify} to Spotify")
        }
        val missNote = if (r.unmatchedSpotify + r.unmatchedYtm > 0) {
            " · ${r.unmatchedSpotify + r.unmatchedYtm} unmatched"
        } else ""
        return if (parts.isNotEmpty()) {
            "Synced ${parts.joinToString(", ")}$missNote"
        } else {
            "Up to date (${r.checkedSpotify} Spotify, ${r.checkedYtm} YTM$missNote)"
        }
    }

    internal fun parseIsoMs(iso: String?): Long? =
        iso?.takeIf { it.isNotBlank() }?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
}
