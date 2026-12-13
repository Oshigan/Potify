package com.music.spotui.data.sync

import com.music.spotui.data.preferences.LikedSyncStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LikedMusicSyncTest {

    private class FakeBackend : LikedSyncStore.Backend {
        private var raw: String? = null
        override fun read(): String? = raw
        override fun write(value: String) {
            raw = value
        }
    }

    private class FakeGateway : LikedSyncGateway {
        override var isOnline: Boolean = true
        override var isSpotifyReady: Boolean = true
        var ytmSignedIn: Boolean = true
        var simulateYtmVllmLag: Boolean = false

        val spotifyLiked = mutableListOf<SpotifySyncTrack>()
        val ytmLiked = mutableListOf<YtMusicSyncClient.LikedTrack>()
        val ytmCatalog = mutableMapOf<String, List<LikedTrackMatcher.SyncTrackCandidate>>()
        val ytmAllCatalog = mutableMapOf<String, List<LikedTrackMatcher.SyncTrackCandidate>>()
        val spotifyCatalog = mutableMapOf<String, List<LikedTrackMatcher.SyncTrackCandidate>>()
        val trackDetails = mutableMapOf<String, SpotifySyncTrack>()
        val ytmDurations = mutableMapOf<String, Long>()

        val spotifyLikedAdditions = mutableListOf<String>()
        val spotifyLikedRemovals = mutableListOf<String>()
        val ytmLikedAdditions = mutableListOf<String>()
        val ytmLikedRemovals = mutableListOf<String>()
        val locallyMarked = mutableListOf<String>()
        val locallyRemoved = mutableListOf<String>()

        override suspend fun isYtmSignedIn(): Boolean = ytmSignedIn

        override suspend fun spotifyLikedTracks(): Pair<List<SpotifySyncTrack>, Boolean> =
            spotifyLiked.toList() to true

        override suspend fun spotifyTrackById(id: String): SpotifySyncTrack? =
            trackDetails[id] ?: spotifyLiked.firstOrNull { it.id == id }

        override suspend fun spotifySearch(query: String): List<LikedTrackMatcher.SyncTrackCandidate> =
            spotifyCatalog[query].orEmpty()

        override suspend fun spotifyLikeTrack(id: String) {
            spotifyLikedAdditions += id
            val cand = spotifyCatalog.values.flatten().firstOrNull { it.id == id }
            if (spotifyLiked.none { it.id == id }) {
                spotifyLiked.add(0, SpotifySyncTrack(id, cand?.title ?: id, cand?.artist ?: "Artist", cand?.durationMs ?: 200_000L))
            }
        }

        override suspend fun spotifyUnlikeTrack(id: String) {
            spotifyLikedRemovals += id
            spotifyLiked.removeAll { it.id == id }
        }

        override suspend fun ytmLikedTracks(): Pair<List<YtMusicSyncClient.LikedTrack>, Boolean> =
            ytmLiked.toList() to true

        override suspend fun ytmSearch(query: String, songsOnly: Boolean): List<LikedTrackMatcher.SyncTrackCandidate> =
            if (songsOnly) ytmCatalog[query].orEmpty() else ytmAllCatalog[query] ?: ytmCatalog[query].orEmpty()

        override suspend fun ytmResolveDurationMs(videoId: String): Long =
            ytmDurations[videoId] ?: 0L

        override suspend fun ytmLikeTrack(videoId: String) {
            ytmLikedAdditions += videoId
            if (simulateYtmVllmLag) return
            val cand = (ytmCatalog.values + ytmAllCatalog.values).flatten().firstOrNull { it.id == videoId }
            if (ytmLiked.none { it.id == videoId }) {
                ytmLiked.add(0, YtMusicSyncClient.LikedTrack(videoId, cand?.title ?: videoId, cand?.artist ?: "Artist", cand?.durationMs ?: 200_000L))
            }
        }

        override suspend fun ytmUnlikeTrack(videoId: String) {
            ytmLikedRemovals += videoId
            ytmLiked.removeAll { it.id == videoId }
        }

        override fun onSpotifyTrackSavedLocally(spotifyId: String) {
            locallyMarked += spotifyId
        }

        override fun onSpotifyTrackRemovedLocally(spotifyId: String) {
            locallyRemoved += spotifyId
        }
    }

    @Test fun enableCapturesBaselineWithoutHistoricalSync() = runBlocking {
        val store = LikedSyncStore.Store(FakeBackend())
        val gw = FakeGateway().apply {
            spotifyLiked += SpotifySyncTrack("sp_old", "Old Song", "Old Artist", 200_000L, addedAtMs = 1_000L)
            ytmLiked += YtMusicSyncClient.LikedTrack("ytm_old_111", "Old YTM", "Old Artist", 210_000L)
        }
        val engine = LikedSyncEngine(store, gw, nowMs = { 5_000L })

        val result = engine.enableWithBaseline()
        assertTrue(result.isSuccess)
        assertTrue(gw.ytmLikedAdditions.isEmpty())
        assertTrue(gw.spotifyLikedAdditions.isEmpty())

        // Subsequent sync cycle does not push historical songs either.
        engine.syncNow()
        assertTrue(gw.ytmLikedAdditions.isEmpty())
        assertTrue(gw.spotifyLikedAdditions.isEmpty())
    }

    @Test fun liveTapAndTwoWayForwardSyncAvoidDuplicatesAndBounce() = runBlocking {
        val store = LikedSyncStore.Store(FakeBackend())
        val gw = FakeGateway().apply {
            spotifyLiked += SpotifySyncTrack("sp_base", "Base Song", "Artist", 200_000L, addedAtMs = 1_000L)
            ytmLiked += YtMusicSyncClient.LikedTrack("ytm_base_11", "Base YTM", "Artist", 200_000L)

            val track1 = SpotifySyncTrack("sp_new1", "Midnight City (Remastered)", "M83", 243_000L, addedAtMs = 10_000L)
            trackDetails["sp_new1"] = track1
            ytmCatalog["Midnight City M83"] = listOf(
                LikedTrackMatcher.SyncTrackCandidate("ytm_vid_111", "Midnight City (Official Video)", "M83", 244_000L, isMusicVideo = true),
                LikedTrackMatcher.SyncTrackCandidate("ytm_aud_111", "Midnight City", "M83", 243_500L, isOfficialAudio = true),
            )

            spotifyCatalog["Starlight Muse"] = listOf(
                LikedTrackMatcher.SyncTrackCandidate("sp_star", "Starlight", "Muse", 240_000L, isOfficialAudio = true),
            )
        }
        val engine = LikedSyncEngine(store, gw, nowMs = { 5_000L })
        engine.enableWithBaseline()

        // 1. Live Spotify tap likes -> matches YTM official audio cleanly (not MV), synced once.
        gw.spotifyLiked.add(0, gw.trackDetails["sp_new1"]!!)
        engine.onSpotifyTap("sp_new1", liked = true)
        engine.onSpotifyTap("sp_new1", liked = true) // duplicate call ignored
        assertEquals(listOf("ytm_aud_111"), gw.ytmLikedAdditions)

        // 2. New addition appears in YTM -> synced to Spotify once.
        gw.ytmLiked.add(0, YtMusicSyncClient.LikedTrack("ytm_star111", "Starlight (Official Audio)", "Muse", 239_000L))
        engine.syncNow()
        assertEquals(listOf("sp_star"), gw.spotifyLikedAdditions)
        assertEquals(listOf("sp_star"), gw.locallyMarked)

        // 3. Re-running syncNow never re-writes either direction.
        engine.syncNow()
        assertEquals(listOf("ytm_aud_111"), gw.ytmLikedAdditions)
        assertEquals(listOf("sp_star"), gw.spotifyLikedAdditions)
    }

    @Test fun spotifyToYtmRejectsMusicVideoOnlyResults() = runBlocking {
        val store = LikedSyncStore.Store(FakeBackend())
        val gw = FakeGateway().apply {
            trackDetails["sp_mv"] = SpotifySyncTrack("sp_mv", "Hysteria", "Muse", 227_000L)
            ytmCatalog["Hysteria Muse"] = listOf(
                LikedTrackMatcher.SyncTrackCandidate("ytm_mv_only", "Hysteria", "Muse", 227_000L, isMusicVideo = true),
            )
        }
        val engine = LikedSyncEngine(store, gw, nowMs = { 5_000L })
        engine.enableWithBaseline()

        gw.spotifyLiked += gw.trackDetails["sp_mv"]!!
        engine.onSpotifyTap("sp_mv", liked = true)
        assertTrue(gw.ytmLikedAdditions.isEmpty())
    }

    @Test fun twoWayUnlikeRemovesMatchedTrackAndNeverRelikes() = runBlocking {
        val store = LikedSyncStore.Store(FakeBackend())
        val gw = FakeGateway().apply {
            spotifyLiked += SpotifySyncTrack("sp_base_shared", "Shared Song", "Band", 180_000L)
            ytmLiked += YtMusicSyncClient.LikedTrack("ytm_base_sh", "Shared Song", "Band", 180_000L)

            trackDetails["sp_song"] = SpotifySyncTrack("sp_song", "Time", "Pink Floyd", 413_000L, addedAtMs = 10_000L)
            ytmCatalog["Time Pink Floyd"] = listOf(
                LikedTrackMatcher.SyncTrackCandidate("ytm_time_11", "Time", "Pink Floyd", 413_000L, isOfficialAudio = true),
            )
            spotifyCatalog["Starlight Muse"] = listOf(
                LikedTrackMatcher.SyncTrackCandidate("sp_star", "Starlight", "Muse", 240_000L, isOfficialAudio = true),
            )
        }
        val engine = LikedSyncEngine(store, gw, nowMs = { 5_000L })
        engine.enableWithBaseline()

        // 1. Like on Spotify -> synced to YTM
        gw.spotifyLiked += gw.trackDetails["sp_song"]!!
        engine.onSpotifyTap("sp_song", liked = true)
        assertEquals(listOf("ytm_time_11"), gw.ytmLikedAdditions)

        // 2. Unlike on Spotify -> removes paired YTM track and suppresses future re-likes.
        gw.spotifyLiked.removeAll { it.id == "sp_song" }
        engine.onSpotifyTap("sp_song", liked = false)
        assertEquals(listOf("ytm_time_11"), gw.ytmLikedRemovals)
        assertTrue(gw.ytmLiked.none { it.id == "ytm_time_11" })

        // Re-syncing never re-likes either side.
        engine.syncNow()
        assertTrue(gw.spotifyLikedAdditions.isEmpty())
        engine.onSpotifyTap("sp_song", liked = true)
        assertEquals(listOf("ytm_time_11"), gw.ytmLikedAdditions)

        // 3. YTM addition synced to Spotify, then externally unliked on YTM -> removes from Spotify.
        gw.ytmLiked += YtMusicSyncClient.LikedTrack("ytm_star111", "Starlight", "Muse", 240_000L)
        engine.syncNow()
        assertEquals(listOf("sp_star"), gw.spotifyLikedAdditions)

        gw.ytmLiked.removeAll { it.id == "ytm_star111" }
        val r = engine.syncNow()
        assertEquals(1, r?.removedFromSpotify)
        assertEquals(listOf("sp_star"), gw.spotifyLikedRemovals)
        assertEquals(listOf("sp_star"), gw.locallyRemoved)

        // 4. Unliking a baseline song externally on Spotify also unlikes matching baseline track on YTM.
        gw.spotifyLiked.removeAll { it.id == "sp_base_shared" }
        val baseRemove = engine.syncNow()
        assertEquals(1, baseRemove?.removedFromYtm)
        assertTrue("ytm_base_sh" in gw.ytmLikedRemovals)
    }

    @Test fun syncRetriesTransientMissAndHydratesTopResultDuration() = runBlocking {
        val store = LikedSyncStore.Store(FakeBackend())
        val gw = FakeGateway()
        val engine = LikedSyncEngine(store, gw, nowMs = { 5_000L })
        engine.enableWithBaseline()

        // Newly liked uncommon Spotify song added after baseline; search initially returns empty.
        gw.spotifyLiked += SpotifySyncTrack("sp_rare", "Obscure Echoes", "Indie Maker", 225_000L, addedAtMs = 4_000L)
        val firstRun = engine.syncNow()
        assertEquals(0, firstRun?.addedToYtm)
        assertEquals(1, firstRun?.unmatchedSpotify)

        // Now YTM returns Top Result without duration in subtitle; engine resolves duration via next().
        gw.ytmCatalog["Obscure Echoes Indie Maker"] = listOf(
            LikedTrackMatcher.SyncTrackCandidate(
                id = "rareVid1234",
                title = "Obscure Echoes",
                artist = "Indie Maker",
                durationMs = 0L,
                isOfficialAudio = true,
            ),
        )
        gw.ytmDurations["rareVid1234"] = 225_000L

        val retryRun = engine.syncNow()
        assertEquals(1, retryRun?.addedToYtm)
        assertEquals(listOf("rareVid1234"), gw.ytmLikedAdditions)
    }

    @Test fun newlySyncedSpotifyToYtmWithYtmVllmLagNeverRemovesFromSpotify() = runBlocking {
        val store = LikedSyncStore.Store(FakeBackend())
        val gw = FakeGateway().apply {
            simulateYtmVllmLag = true
            spotifyLiked += SpotifySyncTrack("sp_base1", "Old Hit", "Artist", 200_000L)
            ytmLiked += YtMusicSyncClient.LikedTrack("ytm_base1", "Old Hit", "Artist", 200_000L)
            ytmCatalog["Insta Track Pop Star"] = listOf(
                LikedTrackMatcher.SyncTrackCandidate("ytm_insta11", "Insta Track", "Pop Star", 195_000L, isOfficialAudio = true),
            )
        }
        val engine = LikedSyncEngine(store, gw, nowMs = { 5_000L })
        engine.enableWithBaseline()

        // User saves song externally (e.g. Instagram -> Spotify). Cycle 1 likes it on YTM.
        gw.spotifyLiked += SpotifySyncTrack("sp_insta", "Insta Track", "Pop Star", 195_000L, addedAtMs = 9_000L)
        val first = engine.syncNow()
        assertEquals(1, first?.addedToYtm)
        assertEquals(listOf("ytm_insta11"), gw.ytmLikedAdditions)

        // Cycles 2 & 3: YTM VLLM still omits ytm_insta11 due to indexing lag -> MUST NOT unlike Spotify!
        val second = engine.syncNow()
        val third = engine.syncNow()
        assertEquals(0, second?.removedFromSpotify)
        assertEquals(0, third?.removedFromSpotify)
        assertTrue(gw.spotifyLikedRemovals.isEmpty())
        assertTrue(gw.spotifyLiked.any { it.id == "sp_insta" })

        // Once YTM VLLM finally observes ytm_insta11, subsequent removal from YTM DOES unlike Spotify cleanly.
        gw.ytmLiked += YtMusicSyncClient.LikedTrack("ytm_insta11", "Insta Track", "Pop Star", 195_000L)
        engine.syncNow()
        assertTrue(gw.spotifyLikedRemovals.isEmpty())

        gw.ytmLiked.removeAll { it.id == "ytm_insta11" }
        val realUnlike = engine.syncNow()
        assertEquals(1, realUnlike?.removedFromSpotify)
        assertEquals(listOf("sp_insta"), gw.spotifyLikedRemovals)
    }

    @Test fun emptyYtmSnapshotDoesNotWipeObservedTracks() = runBlocking {
        val store = LikedSyncStore.Store(FakeBackend())
        val gw = FakeGateway().apply {
            spotifyLiked += listOf(
                SpotifySyncTrack("sp_obs1", "Observed Song 1", "Singer", 210_000L),
                SpotifySyncTrack("sp_obs2", "Observed Song 2", "Singer", 211_000L),
                SpotifySyncTrack("sp_obs3", "Observed Song 3", "Singer", 212_000L),
            )
            ytmLiked += listOf(
                YtMusicSyncClient.LikedTrack("ytm_obs_111", "Observed Song 1", "Singer", 210_000L),
                YtMusicSyncClient.LikedTrack("ytm_obs_222", "Observed Song 2", "Singer", 211_000L),
                YtMusicSyncClient.LikedTrack("ytm_obs_333", "Observed Song 3", "Singer", 212_000L),
            )
        }
        val engine = LikedSyncEngine(store, gw, nowMs = { 5_000L })
        engine.enableWithBaseline()

        gw.ytmLiked.clear()
        val glitch = engine.syncNow()
        assertEquals(0, glitch?.removedFromSpotify)
        assertTrue(gw.spotifyLikedRemovals.isEmpty())
    }
}
