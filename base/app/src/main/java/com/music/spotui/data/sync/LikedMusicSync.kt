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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
    val removedFromYtm: Int = 0,
    val removedFromSpotify: Int = 0,
    val unmatchedSpotify: Int = 0,
    val unmatchedYtm: Int = 0,
    val unmatchedSpotifyTracks: List<LikedSyncStore.UnmatchedTrack> = emptyList(),
    val unmatchedYtmTracks: List<LikedSyncStore.UnmatchedTrack> = emptyList(),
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
    suspend fun spotifyUnlikeTrack(id: String)
    suspend fun ytmLikedTracks(): Pair<List<YtMusicSyncClient.LikedTrack>, Boolean>
    suspend fun ytmSearch(query: String, songsOnly: Boolean = true): List<LikedTrackMatcher.SyncTrackCandidate>
    suspend fun ytmResolveDurationMs(videoId: String): Long = 0L
    suspend fun ytmLikeTrack(videoId: String)
    suspend fun ytmUnlikeTrack(videoId: String)
    fun onSpotifyTrackSavedLocally(spotifyId: String)
    fun onSpotifyTrackRemovedLocally(spotifyId: String)
}

/**
 * Core state machine for future-only two-way Spotify <-> YouTube Music Liked Music sync.
 * Separated from Android singletons so baseline capture, forward diffing, live taps,
 * audio-only YTM matching, two-way unlikes, and deduplication are straightforward to test on JVM.
 */
internal class LikedSyncEngine(
    private val store: LikedSyncStore.Store,
    private val gateway: LikedSyncGateway,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private data class MissInfo(val count: Int, val atMs: Long)

    private val syncMutex = Mutex()
    private val spotifyMissCounts = ConcurrentHashMap<String, MissInfo>()
    private val ytmMissCounts = ConcurrentHashMap<String, MissInfo>()

    companion object {
        private const val MAX_AUTO_MISS_RETRIES = 3
        private const val MISS_COOLDOWN_MS = 15 * 60_000L
        private const val YTM_DURATION_HYDRATE_LIMIT = 8
        private const val SYNC_CONCURRENCY = 4
        private const val MIN_BULK_EMPTY_GUARD = 3
    }

    suspend fun enableWithBaseline(): Result<Unit> = syncMutex.withLock {
        if (!gateway.isOnline || !gateway.isSpotifyReady || !gateway.isYtmSignedIn()) {
            return@withLock Result.failure(IllegalStateException("Both Spotify and YouTube Music must be connected online"))
        }
        return@withLock runCatching {
            val (spPair, ytmPair) = coroutineScope {
                val sp = async { gateway.spotifyLikedTracks() }
                val ytm = async { gateway.ytmLikedTracks() }
                sp.await() to ytm.await()
            }
            val spTracks = spPair.first
            val ytmTracks = ytmPair.first
            spotifyMissCounts.clear()
            ytmMissCounts.clear()
            val meta = buildTrackMeta(spTracks, ytmTracks)
            store.enableWithBaseline(
                spotifyIds = spTracks.mapTo(LinkedHashSet()) { it.id },
                ytmIds = ytmTracks.mapTo(LinkedHashSet()) { it.id },
                enabledAtMs = nowMs(),
                trackMeta = meta,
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
            val linkedYtm = snap.spotifyToYtm[trackId]
            val canReachYtm = gateway.isOnline && gateway.isYtmSignedIn()
            if (!canReachYtm) {
                // Keep pending so syncNow() removes it from YouTube Music once back online/connected.
                store.recordSpotifyUnlike(trackId, pendingYtm = true)
                return@withLock false
            }
            var ytmConfirmed = false
            val targetYtm = linkedYtm ?: run {
                val meta = snap.trackMeta["sp:$trackId"]?.let {
                    SpotifySyncTrack(trackId, it.title, it.artist, it.durationMs)
                } ?: gateway.spotifyTrackById(trackId)
                meta?.let { m ->
                    val currentYtm = runCatching { gateway.ytmLikedTracks() }.getOrNull()
                    if (currentYtm != null) {
                        ytmConfirmed = currentYtm.second
                        matchYtmLiked(m.title, m.artist, m.durationMs, currentYtm.first)
                    } else null
                }
            }
            if (targetYtm != null) {
                val removedOk = runCatching { gateway.ytmUnlikeTrack(targetYtm) }
                    .onFailure { AppLog.d("liked sync ytmUnlike failed for $targetYtm: ${it.message}") }
                    .isSuccess
                if (removedOk) {
                    store.recordSpotifyUnlike(trackId, pendingYtm = false)
                    store.recordYtmUnlike(targetYtm, pendingSpotify = false)
                    return@withLock true
                }
                store.recordSpotifyUnlike(trackId, pendingYtm = true)
                return@withLock false
            }
            store.recordSpotifyUnlike(trackId, pendingYtm = !ytmConfirmed)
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
        val (spResult, ytmResult) = coroutineScope {
            val sp = async { runCatching { gateway.spotifyLikedTracks() } }
            val ytm = async { runCatching { gateway.ytmLikedTracks() } }
            sp.await() to ytm.await()
        }
        val (spTracks, rawSpComplete) = spResult
            .getOrElse { e -> return@withLock SyncRunReport(error = "Spotify read failed: ${e.message}") }
        val (ytmTracks, rawYtmComplete) = ytmResult
            .getOrElse { e -> return@withLock SyncRunReport(error = "YouTube Music read failed: ${e.message}") }
        // Guard against an unexpected empty snapshot wiping a multi-track library while allowing explicit unlikes of small test/1-2 track sets.
        val spComplete = rawSpComplete && !(initial.knownSpotifyIds.size >= MIN_BULK_EMPTY_GUARD && spTracks.isEmpty())
        val ytmComplete = rawYtmComplete && !(initial.knownYtmIds.size >= MIN_BULK_EMPTY_GUARD && ytmTracks.isEmpty())

        val currentSpotifyIds = spTracks.mapTo(LinkedHashSet()) { it.id }
        val currentYtmIds = ytmTracks.mapTo(LinkedHashSet()) { it.id }
        val removedFromYtmSet = HashSet<String>()
        val removedFromSpotifySet = HashSet<String>()
        var removedFromYtm = 0
        var removedFromSpotify = 0

        // Step 1: Detect external un-likes on complete snapshots and remove from the counterpart playlist too.
        if (spComplete) {
            val snapBefore = store.snapshot
            for (prevId in snapBefore.knownSpotifyIds) {
                if (prevId in currentSpotifyIds) continue
                val pairedYtm = snapBefore.spotifyToYtm[prevId]
                    ?: snapBefore.trackMeta["sp:$prevId"]?.let { m ->
                        matchYtmLiked(m.title, m.artist, m.durationMs, ytmTracks)
                    }
                if (prevId !in snapBefore.unlikedSpotifyIds && pairedYtm != null && pairedYtm in currentYtmIds) {
                    val unlikedOk = runCatching { gateway.ytmUnlikeTrack(pairedYtm) }
                        .onFailure { AppLog.d("liked sync ytmUnlike failed for $pairedYtm: ${it.message}") }
                        .isSuccess
                    if (unlikedOk) {
                        removedFromYtm++
                        removedFromYtmSet += pairedYtm
                        store.recordYtmUnlike(pairedYtm, pendingSpotify = false)
                        store.recordSpotifyUnlike(prevId, pendingYtm = false)
                    } else {
                        store.recordSpotifyUnlike(prevId, pendingYtm = true)
                    }
                } else {
                    store.recordSpotifyUnlike(prevId, pendingYtm = false)
                }
            }
        }
        // Step 1.5: Drain pending unlikes that failed or happened while offline.
        if (ytmComplete) {
            val snapPending = store.snapshot
            for (spId in snapPending.pendingYtmUnlikes) {
                if (spId in currentSpotifyIds) {
                    store.clearPendingYtmUnlike(spId)
                    continue
                }
                val pairedYtm = snapPending.spotifyToYtm[spId]
                    ?: snapPending.trackMeta["sp:$spId"]?.let { m ->
                        matchYtmLiked(m.title, m.artist, m.durationMs, ytmTracks)
                    }
                if (pairedYtm == null || pairedYtm !in currentYtmIds) {
                    store.clearPendingYtmUnlike(spId)
                    continue
                }
                val removedOk = runCatching { gateway.ytmUnlikeTrack(pairedYtm) }
                    .onFailure { AppLog.d("liked sync retry ytmUnlike failed for $pairedYtm: ${it.message}") }
                    .isSuccess
                if (removedOk) {
                    removedFromYtm++
                    removedFromYtmSet += pairedYtm
                    store.recordYtmUnlike(pairedYtm, pendingSpotify = false)
                    store.clearPendingYtmUnlike(spId)
                }
            }
        }
        if (ytmComplete) {
            val snapBefore = store.snapshot
            for (prevYtmId in snapBefore.knownYtmIds) {
                if (prevYtmId in currentYtmIds) continue
                val pairedSp = snapBefore.ytmToSpotify[prevYtmId]
                    ?: snapBefore.trackMeta["ytm:$prevYtmId"]?.let { m ->
                        matchSpotifyLiked(m.title, m.artist, m.durationMs, spTracks)
                    }
                if (prevYtmId !in snapBefore.unlikedYtmIds && pairedSp != null && pairedSp in currentSpotifyIds) {
                    val unlikedOk = runCatching { gateway.spotifyUnlikeTrack(pairedSp) }
                        .onFailure { AppLog.d("liked sync spotifyUnlike failed for $pairedSp: ${it.message}") }
                        .isSuccess
                    if (unlikedOk) {
                        gateway.onSpotifyTrackRemovedLocally(pairedSp)
                        removedFromSpotify++
                        removedFromSpotifySet += pairedSp
                        store.recordSpotifyUnlike(pairedSp, pendingYtm = false)
                        store.recordYtmUnlike(prevYtmId, pendingSpotify = false)
                    } else {
                        store.recordYtmUnlike(prevYtmId, pendingSpotify = true)
                    }
                } else {
                    store.recordYtmUnlike(prevYtmId, pendingSpotify = false)
                }
            }
        }
        if (spComplete) {
            val snapPending = store.snapshot
            for (ytmId in snapPending.pendingSpotifyUnlikes) {
                if (ytmId in currentYtmIds) {
                    store.clearPendingSpotifyUnlike(ytmId)
                    continue
                }
                val pairedSp = snapPending.ytmToSpotify[ytmId]
                    ?: snapPending.trackMeta["ytm:$ytmId"]?.let { m ->
                        matchSpotifyLiked(m.title, m.artist, m.durationMs, spTracks)
                    }
                if (pairedSp == null || pairedSp !in currentSpotifyIds) {
                    store.clearPendingSpotifyUnlike(ytmId)
                    continue
                }
                val removedOk = runCatching { gateway.spotifyUnlikeTrack(pairedSp) }
                    .onFailure { AppLog.d("liked sync retry spotifyUnlike failed for $pairedSp: ${it.message}") }
                    .isSuccess
                if (removedOk) {
                    gateway.onSpotifyTrackRemovedLocally(pairedSp)
                    removedFromSpotify++
                    removedFromSpotifySet += pairedSp
                    store.recordSpotifyUnlike(pairedSp, pendingYtm = false)
                    store.clearPendingSpotifyUnlike(ytmId)
                }
            }
        }

        val activeSpotifyIds = currentSpotifyIds - removedFromSpotifySet
        val activeYtmIds = currentYtmIds - removedFromYtmSet
        var addedToYtm = 0
        var addedToSpotify = 0
        val unmatchedSpList = LinkedHashMap<String, LikedSyncStore.UnmatchedTrack>()
        val unmatchedYtmList = LinkedHashMap<String, LikedSyncStore.UnmatchedTrack>()
        if (!retryUnmatched) {
            val snapNow = store.snapshot
            for (u in snapNow.unmatchedSpotify) {
                if (u.id in activeSpotifyIds && u.id !in snapNow.processedSpotifyIds && u.id !in snapNow.unlikedSpotifyIds) {
                    unmatchedSpList[u.id] = u
                }
            }
            for (u in snapNow.unmatchedYtm) {
                if (u.id in activeYtmIds && u.id !in snapNow.processedYtmIds && u.id !in snapNow.unlikedYtmIds) {
                    unmatchedYtmList[u.id] = u
                }
            }
        }

        // Step 2 & Step 3: Resolve candidate matches concurrently across platforms, then apply deterministically.
        val pendingSp = spTracks.filter { spTrack ->
            val snap = store.snapshot
            spTrack.id !in removedFromSpotifySet &&
                spTrack.id !in snap.knownSpotifyIds &&
                spTrack.id !in snap.baselineSpotifyIds &&
                spTrack.id !in snap.processedSpotifyIds &&
                spTrack.id !in snap.unlikedSpotifyIds &&
                (retryUnmatched || !shouldSkipMiss(spotifyMissCounts, spTrack.id))
        }
        val pendingYtm = ytmTracks.filter { ytmTrack ->
            val snap = store.snapshot
            ytmTrack.id !in removedFromYtmSet &&
                ytmTrack.id !in snap.knownYtmIds &&
                ytmTrack.id !in snap.baselineYtmIds &&
                ytmTrack.id !in snap.processedYtmIds &&
                ytmTrack.id !in snap.unlikedYtmIds &&
                (retryUnmatched || !shouldSkipMiss(ytmMissCounts, ytmTrack.id))
        }

        val (resolvedSp, resolvedYtm) = coroutineScope {
            val gate = Semaphore(SYNC_CONCURRENCY)
            val spJob = async {
                pendingSp.map { track ->
                    async { gate.withPermit { track to findBestYtmAudioMatch(track) } }
                }.awaitAll()
            }
            val ytmJob = async {
                pendingYtm.map { track ->
                    async { gate.withPermit { track to findBestSpotifyMatch(track) } }
                }.awaitAll()
            }
            spJob.await() to ytmJob.await()
        }

        val observedOrClaimedYtm = LinkedHashSet<String>(activeYtmIds + store.snapshot.knownYtmIds)
        for ((spTrack, matched) in resolvedSp) {
            if (commitSpotifyToYtm(spTrack, matched, existingYtmIds = observedOrClaimedYtm, observedYtmIds = activeYtmIds)) {
                matched?.id?.let { observedOrClaimedYtm += it }
                spotifyMissCounts.remove(spTrack.id)
                unmatchedSpList.remove(spTrack.id)
                addedToYtm++
            } else if (spTrack.id !in store.snapshot.processedSpotifyIds) {
                recordMiss(spotifyMissCounts, spTrack.id)
                unmatchedSpList[spTrack.id] = LikedSyncStore.UnmatchedTrack(spTrack.id, spTrack.title, spTrack.artist)
            } else {
                unmatchedSpList.remove(spTrack.id)
            }
        }

        val observedOrClaimedSpotify = LinkedHashSet<String>(activeSpotifyIds + store.snapshot.knownSpotifyIds)
        for ((ytmTrack, resolved) in resolvedYtm) {
            val (matched, durMs) = resolved
            if (commitYtmToSpotify(ytmTrack, matched, durMs, existingSpotifyIds = observedOrClaimedSpotify, observedSpotifyIds = activeSpotifyIds)) {
                matched?.id?.let { observedOrClaimedSpotify += it }
                ytmMissCounts.remove(ytmTrack.id)
                unmatchedYtmList.remove(ytmTrack.id)
                addedToSpotify++
            } else if (ytmTrack.id !in store.snapshot.processedYtmIds) {
                recordMiss(ytmMissCounts, ytmTrack.id)
                unmatchedYtmList[ytmTrack.id] = LikedSyncStore.UnmatchedTrack(ytmTrack.id, ytmTrack.title, ytmTrack.artist)
            } else {
                unmatchedYtmList.remove(ytmTrack.id)
            }
        }

        val finalUnmatchedSp = unmatchedSpList.values.toList()
        val finalUnmatchedYtm = unmatchedYtmList.values.toList()

        // Step 4: Refresh known ID sets & compact metadata cache for handled tracks.
        val liveMeta = buildTrackMeta(
            spTracks.filter { it.id !in removedFromSpotifySet },
            ytmTracks.filter { it.id !in removedFromYtmSet },
        )
        store.update { s ->
            val spTracked = activeSpotifyIds.filterTo(LinkedHashSet()) { id ->
                id in s.baselineSpotifyIds || id in s.processedSpotifyIds || id in s.unlikedSpotifyIds || id in s.spotifyToYtm || id in s.ytmToSpotify.values
            }
            val ytmTracked = activeYtmIds.filterTo(LinkedHashSet()) { id ->
                id in s.baselineYtmIds || id in s.processedYtmIds || id in s.unlikedYtmIds || id in s.ytmToSpotify || id in s.spotifyToYtm.values
            }
            val spFinal = (if (spComplete) spTracked else s.knownSpotifyIds + spTracked) - removedFromSpotifySet
            val ytmFinal = (if (ytmComplete) ytmTracked else s.knownYtmIds + ytmTracked) - removedFromYtmSet
            val mergedMeta = LinkedHashMap<String, LikedSyncStore.TrackMeta>(s.trackMeta.size + liveMeta.size)
            for ((k, v) in s.trackMeta) {
                val keep = if (k.startsWith("sp:")) k.removePrefix("sp:") in spFinal else k.removePrefix("ytm:") in ytmFinal
                if (keep) mergedMeta[k] = v
            }
            mergedMeta.putAll(liveMeta)
            s.copy(
                knownSpotifyIds = spFinal,
                knownYtmIds = ytmFinal,
                trackMeta = mergedMeta,
                unmatchedSpotify = finalUnmatchedSp,
                unmatchedYtm = finalUnmatchedYtm,
            )
        }

        return@withLock SyncRunReport(
            addedToYtm = addedToYtm,
            addedToSpotify = addedToSpotify,
            removedFromYtm = removedFromYtm,
            removedFromSpotify = removedFromSpotify,
            unmatchedSpotify = finalUnmatchedSp.size,
            unmatchedYtm = finalUnmatchedYtm.size,
            unmatchedSpotifyTracks = finalUnmatchedSp,
            unmatchedYtmTracks = finalUnmatchedYtm,
            checkedSpotify = spTracks.size,
            checkedYtm = ytmTracks.size,
        )
    }

    private fun shouldSkipMiss(map: ConcurrentHashMap<String, MissInfo>, id: String): Boolean {
        val info = map[id] ?: return false
        if (nowMs() - info.atMs >= MISS_COOLDOWN_MS) {
            map.remove(id)
            return false
        }
        return info.count >= MAX_AUTO_MISS_RETRIES
    }

    private fun recordMiss(map: ConcurrentHashMap<String, MissInfo>, id: String) {
        val prev = map[id]?.count ?: 0
        map[id] = MissInfo(prev + 1, nowMs())
    }

    private fun buildTrackMeta(
        spTracks: List<SpotifySyncTrack>,
        ytmTracks: List<YtMusicSyncClient.LikedTrack>,
    ): Map<String, LikedSyncStore.TrackMeta> {
        val out = LinkedHashMap<String, LikedSyncStore.TrackMeta>(spTracks.size + ytmTracks.size)
        for (t in spTracks) {
            if (t.id.isNotBlank() && t.title.isNotBlank()) {
                out["sp:${t.id}"] = LikedSyncStore.TrackMeta(t.title, t.artist, t.durationMs)
            }
        }
        for (t in ytmTracks) {
            if (t.id.isNotBlank() && t.title.isNotBlank()) {
                out["ytm:${t.id}"] = LikedSyncStore.TrackMeta(t.title, t.artist, t.durationMs)
            }
        }
        return out
    }

    private fun matchYtmLiked(
        title: String,
        artist: String,
        durationMs: Long,
        ytmTracks: List<YtMusicSyncClient.LikedTrack>,
    ): String? {
        val cands = ytmTracks.map {
            LikedTrackMatcher.SyncTrackCandidate(it.id, it.title, it.artist, it.durationMs, isOfficialAudio = true)
        }
        return LikedTrackMatcher.match(title, artist, durationMs, cands, requireAudioOnly = false)?.id
    }

    private fun matchSpotifyLiked(
        title: String,
        artist: String,
        durationMs: Long,
        spTracks: List<SpotifySyncTrack>,
    ): String? {
        val cands = spTracks.map {
            LikedTrackMatcher.SyncTrackCandidate(it.id, it.title, it.artist, it.durationMs, isOfficialAudio = true)
        }
        return LikedTrackMatcher.match(title, artist, durationMs, cands, requireAudioOnly = false)?.id
    }

    private suspend fun searchAndMatchYtmAudio(
        track: SpotifySyncTrack,
        songsOnly: Boolean,
    ): LikedTrackMatcher.SyncTrackCandidate? {
        val queries = LikedTrackMatcher.searchQueries(track.title, track.artist)
        for (query in queries) {
            val rawCandidates = runCatching { gateway.ytmSearch(query, songsOnly = songsOnly) }.getOrDefault(emptyList())
            if (rawCandidates.isEmpty()) continue
            val plausible = rawCandidates.filter { cand ->
                !cand.isMusicVideo && !cand.isCoverOrVariant &&
                    LikedTrackMatcher.isCandidatePlausible(track.title, track.artist, cand, requireAudioOnly = true)
            }
            if (plausible.isEmpty()) continue
            if (track.durationMs > 0L) {
                val directMatch = LikedTrackMatcher.match(
                    track.title,
                    track.artist,
                    track.durationMs,
                    plausible.filter { it.durationMs > 0L },
                    requireAudioOnly = true,
                )
                val needsTopHydration = plausible.any { it.durationMs <= 0L && it.isOfficialAudio }
                if (directMatch != null && !needsTopHydration) return directMatch
            }
            val toHydrate = if (track.durationMs > 0L) {
                plausible.filter { it.durationMs <= 0L }.take(YTM_DURATION_HYDRATE_LIMIT)
            } else emptyList()
            val resolvedDurations = if (toHydrate.isNotEmpty()) {
                coroutineScope {
                    toHydrate.map { cand ->
                        async { cand.id to runCatching { gateway.ytmResolveDurationMs(cand.id) }.getOrDefault(0L) }
                    }.awaitAll().toMap()
                }
            } else emptyMap()
            val hydrated = plausible.map { cand ->
                val d = resolvedDurations[cand.id] ?: 0L
                if (d > 0L) cand.copy(durationMs = d) else cand
            }
            val matched = LikedTrackMatcher.match(
                track.title,
                track.artist,
                track.durationMs,
                hydrated,
                requireAudioOnly = true,
            )
            if (matched != null) return matched
        }
        return null
    }

    private suspend fun findBestYtmAudioMatch(track: SpotifySyncTrack): LikedTrackMatcher.SyncTrackCandidate? =
        searchAndMatchYtmAudio(track, songsOnly = true)
            ?: searchAndMatchYtmAudio(track, songsOnly = false)

    private suspend fun syncSpotifyTrackToYtm(track: SpotifySyncTrack, existingYtmIds: Set<String>): Boolean =
        commitSpotifyToYtm(
            track = track,
            matched = findBestYtmAudioMatch(track),
            existingYtmIds = existingYtmIds,
            observedYtmIds = existingYtmIds,
        )

    private suspend fun commitSpotifyToYtm(
        track: SpotifySyncTrack,
        matched: LikedTrackMatcher.SyncTrackCandidate?,
        existingYtmIds: Set<String>,
        observedYtmIds: Set<String>,
    ): Boolean {
        if (matched == null) return false
        val snap = store.snapshot
        if (matched.id in snap.unlikedYtmIds) {
            store.markSpotifyProcessed(track.id, null)
            return false
        }
        if (matched.id in snap.baselineYtmIds || matched.id in existingYtmIds || matched.id in snap.processedYtmIds) {
            store.markSpotifyProcessed(track.id, matched.id, targetObserved = matched.id in observedYtmIds)
            return false
        }
        val likedOk = runCatching { gateway.ytmLikeTrack(matched.id) }
            .onFailure { AppLog.d("liked sync ytmLike failed for ${matched.id}: ${it.message}") }
            .isSuccess
        if (likedOk) {
            store.markSpotifyProcessed(track.id, matched.id, targetObserved = false)
            store.update { s ->
                s.copy(trackMeta = s.trackMeta + ("sp:${track.id}" to LikedSyncStore.TrackMeta(track.title, track.artist, track.durationMs)))
            }
        }
        return likedOk
    }

    private suspend fun findBestSpotifyMatch(
        track: YtMusicSyncClient.LikedTrack,
    ): Pair<LikedTrackMatcher.SyncTrackCandidate?, Long> {
        val durationMs = if (track.durationMs > 0L) track.durationMs else {
            runCatching { gateway.ytmResolveDurationMs(track.id) }.getOrDefault(0L)
        }
        val queries = LikedTrackMatcher.searchQueries(track.title, track.artist)
        for (query in queries) {
            val candidates = runCatching { gateway.spotifySearch(query) }.getOrDefault(emptyList())
            if (candidates.isEmpty()) continue
            val matched = LikedTrackMatcher.match(track.title, track.artist, durationMs, candidates)
            if (matched != null) return matched to durationMs
        }
        return null to durationMs
    }

    private suspend fun commitYtmToSpotify(
        track: YtMusicSyncClient.LikedTrack,
        matched: LikedTrackMatcher.SyncTrackCandidate?,
        durationMs: Long,
        existingSpotifyIds: Set<String>,
        observedSpotifyIds: Set<String>,
    ): Boolean {
        if (matched == null) return false
        val snap = store.snapshot
        if (matched.id in snap.unlikedSpotifyIds) {
            store.markYtmProcessed(track.id, null)
            return false
        }
        if (matched.id in snap.baselineSpotifyIds || matched.id in existingSpotifyIds || matched.id in snap.processedSpotifyIds) {
            store.markYtmProcessed(track.id, matched.id, targetObserved = matched.id in observedSpotifyIds)
            return false
        }
        val addedOk = runCatching { gateway.spotifyLikeTrack(matched.id) }
            .onFailure { AppLog.d("liked sync spotifyLike failed for ${matched.id}: ${it.message}") }
            .isSuccess
        if (addedOk) {
            gateway.onSpotifyTrackSavedLocally(matched.id)
            store.markYtmProcessed(track.id, matched.id, targetObserved = false)
            store.update { s ->
                s.copy(trackMeta = s.trackMeta + ("ytm:${track.id}" to LikedSyncStore.TrackMeta(track.title, track.artist, durationMs)))
            }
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
    private const val FOREGROUND_POLL_MS = 45_000L
    private const val BG_TOKEN_WAIT_MS = 25_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pendingTapJobs = ConcurrentHashMap<String, Job>()
    @Volatile private var activeSyncJob: Job? = null
    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy
    private val _status = MutableStateFlow<String?>(null)
    val status: StateFlow<String?> = _status
    private val _unmatchedSpotify = MutableStateFlow<List<LikedSyncStore.UnmatchedTrack>>(emptyList())
    val unmatchedSpotify: StateFlow<List<LikedSyncStore.UnmatchedTrack>> = _unmatchedSpotify
    private val _unmatchedYtm = MutableStateFlow<List<LikedSyncStore.UnmatchedTrack>>(emptyList())
    val unmatchedYtm: StateFlow<List<LikedSyncStore.UnmatchedTrack>> = _unmatchedYtm
    @Volatile private var started = false
    @Volatile private var lastSyncAtMs = 0L

    private fun refreshUnmatched(context: Context) {
        val snap = LikedSyncStore.forContext(context).snapshot
        _unmatchedSpotify.value = snap.unmatchedSpotify
        _unmatchedYtm.value = snap.unmatchedYtm
    }

    private val gateway = object : LikedSyncGateway {
        override val isOnline: Boolean
            get() = OfflineStore.isOnline(Graph.app)

        override val isSpotifyReady: Boolean
            get() = MyspotiRuntime.isStarted && (MyspotiRuntime.spotify.ready.value || MyspotiRuntime.spotify.http.hasToken())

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

        override suspend fun spotifyUnlikeTrack(id: String) {
            MyspotiRuntime.spotify.library.remove(listOf("spotify:track:$id"))
        }

        override suspend fun ytmLikedTracks(): Pair<List<YtMusicSyncClient.LikedTrack>, Boolean> =
            YtMusicSyncClient.likedTracks(Graph.app, maxPages = MAX_YTM_PAGES)

        override suspend fun ytmSearch(query: String, songsOnly: Boolean): List<LikedTrackMatcher.SyncTrackCandidate> =
            YtMusicSyncClient.searchTracks(Graph.app, query, songsOnly = songsOnly)

        override suspend fun ytmResolveDurationMs(videoId: String): Long =
            YtMusicSyncClient.resolveDurationMs(Graph.app, videoId)

        override suspend fun ytmLikeTrack(videoId: String) {
            YtMusicSyncClient.likeTrack(Graph.app, videoId)
        }

        override suspend fun ytmUnlikeTrack(videoId: String) {
            YtMusicSyncClient.unlikeTrack(Graph.app, videoId)
        }

        override fun onSpotifyTrackSavedLocally(spotifyId: String) {
            SongPlayer.markExternallySaved(spotifyId)
        }

        override fun onSpotifyTrackRemovedLocally(spotifyId: String) {
            SongPlayer.markExternallyRemoved(spotifyId)
        }
    }

    private fun engine(context: Context): LikedSyncEngine =
        LikedSyncEngine(LikedSyncStore.forContext(context), gateway)

    fun start(context: Context) {
        val app = context.applicationContext
        val store = LikedSyncStore.forContext(app)
        _enabled.value = store.snapshot.enabled
        refreshUnmatched(app)
        if (store.snapshot.enabled) LikedSyncJobService.schedulePeriodic(app)
        if (started) return
        started = true
        scope.launch {
            SongPlayer.likedTaps.collect { (trackId, liked) ->
                if (!store.snapshot.enabled || trackId.isBlank()) return@collect
                pendingTapJobs.remove(trackId)?.cancel()
                pendingTapJobs[trackId] = launch {
                    delay(350L)
                    val currentlyLiked = SongPlayer.library["spotify:track:$trackId"]
                    if (liked && currentlyLiked == false) return@launch
                    if (!liked && currentlyLiked == true) return@launch
                    val changed = runCatching { engine(app).onSpotifyTap(trackId, liked = liked) }
                        .onFailure {
                            AppLog.d("liked sync live tap failed for $trackId: ${it.message}")
                            LikedSyncJobService.scheduleRetry(app)
                        }
                        .getOrDefault(false)
                    if (!changed && (!OfflineStore.isOnline(app) || !YtMusicSyncClient.isSignedIn(app))) {
                        LikedSyncJobService.scheduleRetry(app)
                    } else if (changed) {
                        _status.value = if (liked) "Synced 1 track to YouTube Music" else "Removed 1 track from YouTube Music"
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
        scope.launch {
            while (true) {
                delay(FOREGROUND_POLL_MS)
                if (store.snapshot.enabled && gateway.isOnline) {
                    runBackgroundSync(app, force = false)
                }
            }
        }
    }

    private suspend fun ensureSpotifySessionForSync(context: Context): Boolean {
        val app = context.applicationContext
        if (!app.getSharedPreferences("myspoti_prefs", Context.MODE_PRIVATE).getBoolean("LoggedIn", false)) return false
        if (!MyspotiRuntime.isStarted) {
            withContext(Dispatchers.Main) { MyspotiRuntime.start(app, loadPage = true) }
        }
        if (MyspotiRuntime.spotify.http.hasToken() || MyspotiRuntime.spotify.ready.value) return true
        withContext(Dispatchers.Main) { MyspotiRuntime.host.load() }
        return withTimeoutOrNull(BG_TOKEN_WAIT_MS) {
            while (!MyspotiRuntime.spotify.http.hasToken() && !MyspotiRuntime.spotify.ready.value) {
                delay(400L)
            }
            true
        } ?: false
    }

    internal suspend fun runBackgroundSync(context: Context, force: Boolean = false): SyncRunReport? {
        val app = context.applicationContext
        start(app)
        val snap = LikedSyncStore.forContext(app).snapshot
        if (!snap.enabled || !OfflineStore.isOnline(app)) return null
        if (!ensureSpotifySessionForSync(app)) return null
        if (!YtMusicSyncClient.isSignedIn(app)) return null
        val report = engine(app).syncNow(retryUnmatched = force)
        if (report != null) {
            lastSyncAtMs = System.currentTimeMillis()
            refreshUnmatched(app)
            _status.value = formatReport(report)
            AppLog.d("liked sync: ${_status.value}")
        }
        return report
    }

    suspend fun enableWithBaseline(context: Context): Result<Unit> {
        val app = context.applicationContext
        val store = LikedSyncStore.forContext(app)
        _busy.value = true
        return try {
            ensureSpotifySessionForSync(app)
            engine(app).enableWithBaseline().also { res ->
                val snap = store.snapshot
                _enabled.value = snap.enabled
                if (res.isSuccess) {
                    lastSyncAtMs = 0L
                    refreshUnmatched(app)
                    LikedSyncJobService.schedulePeriodic(app)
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
        val app = context.applicationContext
        activeSyncJob?.cancel()
        activeSyncJob = null
        pendingTapJobs.values.forEach { it.cancel() }
        pendingTapJobs.clear()
        engine(app).disable()
        LikedSyncJobService.cancelAll(app)
        _enabled.value = false
        _busy.value = false
        _status.value = null
        _unmatchedSpotify.value = emptyList()
        _unmatchedYtm.value = emptyList()
        lastSyncAtMs = 0L
    }

    fun scheduleSync(force: Boolean = false) {
        val snap = LikedSyncStore.forContext(Graph.app).snapshot
        if (!snap.enabled) return
        val now = System.currentTimeMillis()
        if (!force && now - lastSyncAtMs < MIN_SYNC_GAP_MS) return
        if (force) activeSyncJob?.cancel()
        activeSyncJob = scope.launch {
            if (force) _busy.value = true
            try {
                if (force) ensureSpotifySessionForSync(Graph.app)
                val report = engine(Graph.app).syncNow(retryUnmatched = force)
                if (report != null) {
                    lastSyncAtMs = System.currentTimeMillis()
                    refreshUnmatched(Graph.app)
                    _status.value = formatReport(report)
                    AppLog.d("liked sync: ${_status.value}")
                } else if (force) {
                    _status.value = when {
                        !OfflineStore.isOnline(Graph.app) -> "Offline: connect to internet to sync"
                        !gateway.isSpotifyReady -> "Waiting for Spotify session..."
                        !YtMusicSyncClient.isSignedIn(Graph.app) -> "YouTube Music sign-in required"
                        else -> _status.value
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                _status.value = "Sync failed: ${e.message}"
                AppLog.d("liked sync cycle failed: ${e.message}")
                LikedSyncJobService.scheduleRetry(Graph.app)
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
            if (r.removedFromYtm > 0) add("-${r.removedFromYtm} from YTM")
            if (r.removedFromSpotify > 0) add("-${r.removedFromSpotify} from Spotify")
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
