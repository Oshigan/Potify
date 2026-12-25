package com.music.spotui.data.sync

import com.music.spotui.data.preferences.LikedSyncStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LikedSyncStoreTest {

    private class MemoryBackend : LikedSyncStore.Backend {
        var raw: String? = null
        override fun read(): String? = raw
        override fun write(value: String) {
            raw = value
        }
    }

    @Test fun storePersistsBaselineProcessedAndUnlikeSuppressionAcrossReload() {
        val backend = MemoryBackend()
        val store = LikedSyncStore.Store(backend)
        store.enableWithBaseline(
            spotifyIds = setOf("sp_old_1", "sp_old_2"),
            ytmIds = setOf("ytm_old_1"),
            enabledAtMs = 1_700_000_000_000L,
        )
        store.markSpotifyProcessed("sp_new_1", "ytm_new_1")
        store.recordSpotifyUnlike("sp_new_1")
        store.update {
            it.copy(
                unmatchedSpotify = listOf(LikedSyncStore.UnmatchedTrack("sp_u1", "Rare Track", "Indie Artist")),
                unmatchedYtm = listOf(LikedSyncStore.UnmatchedTrack("ytm_u1", "Live Cut", "Stage Band")),
            )
        }

        val reloaded = LikedSyncStore.Store(backend).snapshot
        assertTrue(reloaded.enabled)
        assertEquals(1_700_000_000_000L, reloaded.enabledAtMs)
        assertEquals(setOf("sp_old_1", "sp_old_2"), reloaded.baselineSpotifyIds)
        assertEquals(setOf("ytm_old_1"), reloaded.baselineYtmIds)
        assertTrue("sp_new_1" in reloaded.processedSpotifyIds)
        assertTrue("sp_new_1" in reloaded.unlikedSpotifyIds)
        assertTrue("ytm_new_1" in reloaded.unlikedYtmIds)
        assertEquals(listOf(LikedSyncStore.UnmatchedTrack("sp_u1", "Rare Track", "Indie Artist")), reloaded.unmatchedSpotify)
        assertEquals(listOf(LikedSyncStore.UnmatchedTrack("ytm_u1", "Live Cut", "Stage Band")), reloaded.unmatchedYtm)

        store.disable()
        val afterDisable = LikedSyncStore.Store(backend).snapshot
        assertFalse(afterDisable.enabled)
    }

    @Test fun persistsPendingUnlikesAndClearsSuppressionOnExplicitRelike() {
        val backend = MemoryBackend()
        val store = LikedSyncStore.Store(backend)
        store.enableWithBaseline(setOf("sp_base"), setOf("ytm_base"), 1_700_000_000_000L)
        store.markSpotifyProcessed("sp_1", "ytm_1")
        store.recordSpotifyUnlike("sp_1", pendingYtm = true)

        val reloaded = LikedSyncStore.Store(backend).snapshot
        assertTrue("sp_1" in reloaded.pendingYtmUnlikes)
        assertTrue("sp_1" in reloaded.unlikedSpotifyIds)

        store.allowSpotifyRelike("sp_1")
        val afterRelike = LikedSyncStore.Store(backend).snapshot
        assertFalse("sp_1" in afterRelike.unlikedSpotifyIds)
        assertFalse("ytm_1" in afterRelike.unlikedYtmIds)
        assertFalse("sp_1" in afterRelike.pendingYtmUnlikes)
        assertFalse("sp_1" in afterRelike.processedSpotifyIds)
    }
}
