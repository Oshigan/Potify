package com.music.spotui.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LikedTrackMatcherTest {

    @Test fun cleanTitleStripsFeatureRemasterAndOfficialTags() {
        assertEquals("Blinding Lights", LikedTrackMatcher.cleanTitle("Blinding Lights (Official Audio)"))
        assertEquals("Lose Yourself", LikedTrackMatcher.cleanTitle("Lose Yourself - From \"8 Mile\" (Explicit)"))
        assertEquals("Bohemian Rhapsody", LikedTrackMatcher.cleanTitle("Bohemian Rhapsody - Remastered 2011"))
        assertEquals("Stay", LikedTrackMatcher.cleanTitle("Stay (with Justin Bieber) [Official Video]"))
        assertEquals("Levitating", LikedTrackMatcher.cleanTitle("Levitating (feat. DaBaby)"))
    }

    @Test fun matchPrioritizesOfficialAudioOverMusicVideoAndCover() {
        val candidates = listOf(
            LikedTrackMatcher.SyncTrackCandidate(
                id = "cover111111",
                title = "Believer (Acoustic Cover)",
                artist = "Someone",
                durationMs = 204_000L,
                isCoverOrVariant = true,
            ),
            LikedTrackMatcher.SyncTrackCandidate(
                id = "video111111",
                title = "Believer (Official Music Video)",
                artist = "Imagine Dragons",
                durationMs = 204_000L,
                isMusicVideo = true,
            ),
            LikedTrackMatcher.SyncTrackCandidate(
                id = "audio111111",
                title = "Believer",
                artist = "Imagine Dragons",
                durationMs = 204_200L,
                isOfficialAudio = true,
            ),
        )
        val matched = LikedTrackMatcher.match(
            sourceTitle = "Believer - Remastered",
            sourceArtist = "Imagine Dragons",
            sourceDurationMs = 204_000L,
            candidates = candidates,
        )
        assertEquals("audio111111", matched?.id)
    }

    @Test fun matchEnforcesTenSecondDurationTolerance() {
        val withinBoundary = LikedTrackMatcher.SyncTrackCandidate(
            id = "ok111111111",
            title = "Dreams",
            artist = "Fleetwood Mac",
            durationMs = 260_000L,
            isOfficialAudio = true,
        )
        val outsideBoundary = LikedTrackMatcher.SyncTrackCandidate(
            id = "bad11111111",
            title = "Dreams",
            artist = "Fleetwood Mac",
            durationMs = 260_001L,
            isOfficialAudio = true,
        )
        val missingDuration = LikedTrackMatcher.SyncTrackCandidate(
            id = "nodur111111",
            title = "Dreams",
            artist = "Fleetwood Mac",
            durationMs = 0L,
            isOfficialAudio = true,
        )
        assertEquals(
            "ok111111111",
            LikedTrackMatcher.match("Dreams", "Fleetwood Mac", 250_000L, listOf(outsideBoundary, missingDuration, withinBoundary))?.id,
        )
        assertNull(
            LikedTrackMatcher.match("Dreams", "Fleetwood Mac", 250_000L, listOf(outsideBoundary, missingDuration)),
        )
    }

    @Test fun matchRejectsLiveOrCoverUnlessSourceRequestedIt() {
        val liveCand = LikedTrackMatcher.SyncTrackCandidate(
            id = "live1111111",
            title = "Hotel California (Live at the Forum)",
            artist = "Eagles",
            durationMs = 391_000L,
            isOfficialAudio = true,
        )
        assertNull(
            LikedTrackMatcher.match("Hotel California", "Eagles", 391_000L, listOf(liveCand)),
        )
        assertEquals(
            "live1111111",
            LikedTrackMatcher.match("Hotel California (Live)", "Eagles", 391_000L, listOf(liveCand))?.id,
        )
    }

    @Test fun matchHandlesAmpersandAndApostrophesAndMultiArtistQueries() {
        val cand = LikedTrackMatcher.SyncTrackCandidate(
            id = "ab111111111",
            title = "Don’t Leave",
            artist = "Above & Beyond",
            durationMs = 240_000L,
            isOfficialAudio = true,
        )
        val matched = LikedTrackMatcher.match("Don't Leave", "Above and Beyond", 240_000L, listOf(cand))
        assertEquals("ab111111111", matched?.id)

        val queries = LikedTrackMatcher.searchQueries("Life Is Good (feat. Drake)", "Future, Drake")
        assertEquals(listOf("Life Is Good Future", "Life Is Good Future Drake", "Life Is Good"), queries)
    }
}
