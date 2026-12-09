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

        val spotifyLiked = mutableListOf<SpotifySyncTrack>()
        val ytmLiked = mutableListOf<YtMusicSyncClient.LikedTrack>()
        val ytmCatalog = mutableMapOf<String, List<LikedTrackMatcher.SyncTrackCandidate>>()
        val spotifyCatalog = mutableMapOf<String, List<LikedTrackMatcher.SyncTrackCandidate>>()
        val trackDetails = mutableMapOf<String, SpotifySyncTrack>()
        val ytmDurations = mutableMapOf<String, Long>()

        val spotifyLikedAdditions = mutableListOf<String>()
        val ytmLikedAdditions = mutableListOf<String>()
        val locallyMarked = mutableListOf<String>()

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

        override suspend fun ytmLikedTracks(): Pair<List<YtMusicSyncClient.LikedTrack>, Boolean> =
            ytmLiked.toList() to true

        override suspend fun ytmSearch(query: String): List<LikedTrackMatcher.SyncTrackCandidate> =
            ytmCatalog[query].orEmpty()

        override suspend fun ytmResolveDurationMs(videoId: String): Long =
            ytmDurations[videoId] ?: 0L

        override suspend fun ytmLikeTrack(videoId: String) {
            ytmLikedAdditions += videoId
            val cand = ytmCatalog.values.flatten().firstOrNull { it.id == videoId }
            if (ytmLiked.none { it.id == videoId }) {
                ytmLiked.add(0, YtMusicSyncClient.LikedTrack(videoId, cand?.title ?: videoId, cand?.artist ?: "Artist", cand?.durationMs ?: 200_000L))
            }
        }

        override fun onSpotifyTrackSavedLocally(spotifyId: String) {
            locallyMarked += spotifyId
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

    @Test fun unlikedSongIsNeverRelikedBySync() = runBlocking {
        val store = LikedSyncStore.Store(FakeBackend())
        val gw = FakeGateway().apply {
            trackDetails["sp_song"] = SpotifySyncTrack("sp_song", "Time", "Pink Floyd", 413_000L, addedAtMs = 10_000L)
            ytmCatalog["Time Pink Floyd"] = listOf(
                LikedTrackMatcher.SyncTrackCandidate("ytm_time_11", "Time", "Pink Floyd", 413_000L, isOfficialAudio = true),
            )
            spotifyCatalog["Time Pink Floyd"] = listOf(
                LikedTrackMatcher.SyncTrackCandidate("sp_song", "Time", "Pink Floyd", 413_000L, isOfficialAudio = true),
            )
        }
        val engine = LikedSyncEngine(store, gw, nowMs = { 5_000L })
        engine.enableWithBaseline()

        // Like on Spotify -> synced to YTM
        gw.spotifyLiked += gw.trackDetails["sp_song"]!!
        engine.onSpotifyTap("sp_song", liked = true)
        assertEquals(listOf("ytm_time_11"), gw.ytmLikedAdditions)

        // Later user un-likes on Spotify (still present on YTM until removed or kept separately)
        gw.spotifyLiked.removeAll { it.id == "sp_song" }
        engine.onSpotifyTap("sp_song", liked = false)

        // Even after re-syncing with ytm_time_11 still on YTM, Spotify track is NEVER re-liked.
        engine.syncNow()
        assertTrue(gw.spotifyLikedAdditions.isEmpty())

        // Even if user removed on YTM and re-liked or another tap fires, un-like stays suppressed.
        engine.onSpotifyTap("sp_song", liked = true)
        assertEquals(listOf("ytm_time_11"), gw.ytmLikedAdditions)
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
}
