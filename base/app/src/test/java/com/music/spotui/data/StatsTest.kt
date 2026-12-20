package com.music.spotui.data

import app.myspoti.api.Image
import app.myspoti.api.MediaKind
import app.myspoti.api.Page
import app.myspoti.api.RecentEntry
import app.myspoti.api.RecentItem
import app.myspoti.api.TimeRange
import com.music.spotui.data.api.TopStats
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.ui.screens.SpotifyRemoteCache
import com.music.spotui.ui.screens.collectRecentRemotePlays
import com.music.spotui.ui.screens.rangeLabels
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** The "your top artist" badge rule and the minutes-per-week chart of the stats screen. */
class StatsTest {
    @Test fun rankPrefersShortestWindowInTopTen() {
        val ranked = mapOf(
            TimeRange.SHORT_TERM to listOf("a", "b", "c"),
            TimeRange.MEDIUM_TERM to listOf("c", "a"),
            TimeRange.LONG_TERM to listOf("c"),
        )
        assertEquals(TimeRange.SHORT_TERM to 3, TopStats.rankOf("c", ranked))
        assertEquals(TimeRange.SHORT_TERM to 1, TopStats.rankOf("a", ranked))
        assertNull(TopStats.rankOf("z", ranked))
    }

    @Test fun rankOutsideTopTenTakesTheBestRank() {
        val filler = (1..30).map { "x$it" }
        val ranked = mapOf(
            TimeRange.SHORT_TERM to filler.take(20) + "a",
            TimeRange.MEDIUM_TERM to filler.take(14) + "a",
            TimeRange.LONG_TERM to filler.take(25) + "a",
        )
        assertEquals(TimeRange.MEDIUM_TERM to 15, TopStats.rankOf("a", ranked))
        assertEquals(TimeRange.LONG_TERM to 1, TopStats.rankOf("b", mapOf(TimeRange.LONG_TERM to listOf("b"))))
    }

    private val utc = TimeZone.getTimeZone("UTC")
    private fun at(y: Int, m: Int, d: Int, h: Int = 12) = Calendar.getInstance(utc).apply {
        clear(); set(y, m - 1, d, h, 0)
    }.timeInMillis
    private fun listen(atMs: Long, minutes: Long) =
        ListenHistory.Listen(atMs, "k", "t", "a", "al", "", minutes * 60_000, ListenHistory.Source.SPOTIFY)

    @Test fun weeklyGroupsByCalendarWeekOldestFirst() {
        // Thursday 2026-10-22; weeks start on Monday: 19 Oct, 12 Oct, 5 Oct.
        val now = at(2026, 10, 22)
        val listens = listOf(
            listen(at(2026, 10, 19, 0), 10),   // Monday 00:00, this week
            listen(at(2026, 10, 21), 5),       // this week
            listen(at(2026, 10, 18, 23), 7),   // Sunday, last week
            listen(at(2026, 10, 5), 3),        // two weeks ago
            listen(at(2026, 9, 1), 99),        // too old
            listen(at(2026, 10, 23), 50),      // after now
        )
        val w = ListenHistory.weekly(listens, 3, now, utc, Calendar.MONDAY)
        assertEquals(listOf(at(2026, 10, 5, 0), at(2026, 10, 12, 0), at(2026, 10, 19, 0)), w.map { it.startMs })
        assertEquals(listOf(3L, 7L, 15L), w.map { it.minutes })
    }

    @Test fun weeklyFollowsTheLocaleFirstDay() {
        val now = at(2026, 10, 22)
        val w = ListenHistory.weekly(listOf(listen(at(2026, 10, 18, 9), 4)), 1, now, utc, Calendar.SUNDAY)
        assertEquals(at(2026, 10, 18, 0), w.single().startMs)
        assertEquals(4L, w.single().minutes)
    }

    @Test fun currentWeekStartAlignsToWeekStartMidnight() {
        val now = at(2026, 10, 22, 15)
        assertEquals(at(2026, 10, 19, 0), ListenHistory.currentWeekStart(now, utc, Calendar.MONDAY))
        assertEquals(at(2026, 10, 18, 0), ListenHistory.currentWeekStart(now, utc, Calendar.SUNDAY))
    }

    @Test fun onSpotifyRangeLabelsExposeVerifiedRankings() {
        assertEquals(
            listOf(TimeRange.SHORT_TERM, TimeRange.MEDIUM_TERM, TimeRange.LONG_TERM),
            rangeLabels.map { it.first },
        )
    }

    @Test fun collectRecentRemotePlaysPaginatesPastFirst100EntriesAcrossMonth() = runBlocking {
        // Thursday 2026-10-22; past week 1 starts Oct 12 (previous week), week 2 starts Oct 5.
        val now = at(2026, 10, 22)
        val pages = mapOf(
            0 to Page(
                items = (1..50).map { i ->
                    RecentEntry(
                        item = RecentItem(
                            uri = "spotify:track:w0_$i",
                            kind = MediaKind.TRACK,
                            title = "Recent $i",
                            subtitle = "Artist",
                            images = listOf(Image("https://img/$i", 300, 300)),
                            durationMs = 180_000L,
                            playedAtMs = at(2026, 10, 21, 0),
                        ),
                    )
                },
                offset = 0,
                total = 120,
                nextOffset = 50,
            ),
            50 to Page(
                items = (1..50).map { i ->
                    RecentEntry(
                        item = RecentItem(
                            uri = "spotify:track:w1_$i",
                            kind = MediaKind.TRACK,
                            title = "CurrentWeek $i",
                            subtitle = "Artist",
                            images = emptyList(),
                            durationMs = 180_000L,
                            playedAtMs = at(2026, 10, 19, 0),
                        ),
                    )
                },
                offset = 50,
                total = 120,
                nextOffset = 100,
            ),
            100 to Page(
                items = listOf(
                    RecentEntry(
                        item = RecentItem(
                            uri = "spotify:playlist:ctx1",
                            kind = MediaKind.PLAYLIST,
                            title = "Mix",
                            subtitle = null,
                            images = emptyList(),
                            playedAtMs = at(2026, 10, 7, 0),
                        ),
                        childrenGroup = "g1",
                    ),
                    RecentEntry(
                        item = RecentItem(
                            uri = "spotify:track:earlier_in_month",
                            kind = MediaKind.TRACK,
                            title = "October First Week Song",
                            subtitle = "Old Artist",
                            images = emptyList(),
                            durationMs = 0L,
                            playedAtMs = null,
                        ),
                        group = "g1",
                    ),
                ),
                offset = 100,
                total = 102,
                nextOffset = null,
            ),
        )
        val res = collectRecentRemotePlays(now, retryDelayMs = 0L, zone = utc) { offset ->
            pages[offset] ?: Page(emptyList(), offset, 0, null)
        }
        assertTrue(res.complete)
        assertEquals(101, res.plays.size)
        val merged = ListenHistory.mergeWithRemote(emptyList(), res.plays, now, utc)
        val weeks = ListenHistory.pastWeekSummariesFor(merged, 4, now, utc)
        val targetDay = at(2026, 10, 7, 0)
        val weekOct = weeks.first { targetDay in it.startMs..it.endMs }
        assertEquals(1, weekOct.listens)
        assertEquals("October First Week Song", weekOct.topTrack?.name)
    }

    @Test fun collectRecentRemotePlaysRetriesTransientFailuresAndMarksIncompleteOnHardFailure() = runBlocking {
        val now = at(2026, 10, 22)
        var offset50Attempts = 0
        val recovered = collectRecentRemotePlays(now, retriesPerPage = 3, retryDelayMs = 0L, zone = utc) { offset ->
            if (offset == 50 && offset50Attempts++ == 0) error("transient 502")
            val day = if (offset == 0) at(2026, 10, 21, 0) else at(2026, 10, 10, 0)
            Page(
                items = listOf(
                    RecentEntry(
                        item = RecentItem(
                            uri = "spotify:track:t_$offset",
                            kind = MediaKind.TRACK,
                            title = "Song $offset",
                            subtitle = "Artist",
                            images = emptyList(),
                            durationMs = 180_000L,
                            playedAtMs = day,
                        ),
                    ),
                ),
                offset = offset,
                total = 100,
                nextOffset = if (offset == 0) 50 else null,
            )
        }
        assertTrue(recovered.complete)
        assertEquals(2, offset50Attempts)
        assertEquals(2, recovered.plays.size)

        val broken = collectRecentRemotePlays(now, retriesPerPage = 2, retryDelayMs = 0L, zone = utc) { offset ->
            if (offset == 50) error("persistent failure")
            Page(
                items = listOf(
                    RecentEntry(
                        item = RecentItem(
                            uri = "spotify:track:today",
                            kind = MediaKind.TRACK,
                            title = "Today Song",
                            subtitle = "Artist",
                            images = emptyList(),
                            durationMs = 180_000L,
                            playedAtMs = at(2026, 10, 21, 0),
                        ),
                    ),
                ),
                offset = 0,
                total = 100,
                nextOffset = 50,
            )
        }
        assertFalse(broken.complete)
        assertEquals(1, broken.plays.size)
    }

    @Test fun mergePartialRemotePlaysPreservesPastWeekDataWithoutDowngrading() {
        val previous = listOf(
            ListenHistory.RemotePlay(at(2026, 10, 21, 0), "spotify:track:new", "Today", "A", "", 180_000L),
            ListenHistory.RemotePlay(at(2026, 10, 10, 0), "spotify:track:old1", "Past Week 1", "A", "", 200_000L),
            ListenHistory.RemotePlay(at(2026, 10, 10, 0), "spotify:track:old2", "Past Week 2", "A", "", 200_000L),
        )
        val partialNewerOnly = listOf(
            ListenHistory.RemotePlay(at(2026, 10, 21, 0), "spotify:track:new2", "Updated Today", "A", "", 180_000L),
        )
        val merged = SpotifyRemoteCache.mergePartialRemotePlays(previous, partialNewerOnly, utc)
        assertEquals(listOf("Updated Today", "Past Week 1", "Past Week 2"), merged.map { it.title })
    }

    @Test fun spotifyWeeksUseMondayStartAndPreserveNonMidnightTimestamps() {
        // Sunday 2026-12-20 22:00 UTC -> ISO Monday week is 14 – 20 Dec; previous week is 7 – 13 Dec.
        val now = at(2026, 12, 20, 22)
        val mondayStart = ListenHistory.currentWeekStart(now, utc, Calendar.MONDAY)
        assertEquals(at(2026, 12, 14, 0), mondayStart)
        assertEquals("14 – 20 Dec", com.music.spotui.ui.screens.formatStatsDateRange(mondayStart, at(2026, 12, 20, 23), utc, java.util.Locale.ENGLISH))
        assertEquals("30 Nov – 6 Dec", com.music.spotui.ui.screens.formatStatsDateRange(at(2026, 11, 30, 0), at(2026, 12, 6, 23), utc, java.util.Locale.ENGLISH))

        // Late-evening play on Sunday 2026-12-13 21:00 must stay in week 7 – 13 Dec, NOT shift to Monday 14 Dec.
        val lateSunday = ListenHistory.RemotePlay(at(2026, 12, 13, 21), "spotify:track:s1", "Black Betty", "Ram Jam", "", 237_000L)
        val merged = ListenHistory.mergeWithRemote(emptyList(), listOf(lateSunday), now, utc)
        assertEquals(at(2026, 12, 13, 21), merged.single().atMs)
        val pastWeeks = ListenHistory.pastWeekSummariesFor(merged, 2, now, utc, firstDayOfWeek = Calendar.MONDAY)
        assertEquals(1, pastWeeks[0].listens)
        assertEquals("Black Betty", pastWeeks[0].topTrack?.name)
    }

    @Test fun parseSpotifyExportJsonSupportsExtendedAndShortFormatsAndSkipsDuplicates() {
        val extended = """
            [
              {"ts":"2026-12-10T14:23:10Z","ms_played":210000,"master_metadata_track_name":"Starboy","master_metadata_album_artist_name":"The Weeknd","master_metadata_album_album_name":"Starboy","spotify_track_uri":"spotify:track:7MXVkk9YMctZqd1Srtv4MB"},
              {"ts":"2026-12-10T14:26:00Z","ms_played":12000,"master_metadata_track_name":"Skipped","master_metadata_album_artist_name":"X","master_metadata_album_album_name":"Y"},
              {"ts":"2026-12-10T14:30:00Z","ms_played":300000,"master_metadata_track_name":null,"episode_name":"Podcast"}
            ]
        """.trimIndent()
        val extParsed = ListenHistory.parseSpotifyExportJson(extended)
        assertEquals(1, extParsed.size)
        assertEquals("Starboy", extParsed.single().title)
        assertEquals(210_000L, extParsed.single().playedMs)
        assertEquals("spotify:track:7MXVkk9YMctZqd1Srtv4MB", extParsed.single().key)

        val shortFmt = """
            [
              {"endTime":"2026-12-11 08:15","artistName":"Fleetwood Mac","trackName":"Dreams","msPlayed":257000},
              {"endTime":"2026-12-11 08:20","artistName":"Quick","trackName":"Skip","msPlayed":5000}
            ]
        """.trimIndent()
        val shortParsed = ListenHistory.parseSpotifyExportJson(shortFmt)
        assertEquals(1, shortParsed.size)
        assertEquals("Dreams", shortParsed.single().title)
        assertEquals("Fleetwood Mac", shortParsed.single().artist)

        val tmpDir = java.nio.file.Files.createTempDirectory("lh_import_test").toFile()
        val field = ListenHistory::class.java.getDeclaredField("file").apply { isAccessible = true }
        val loadedField = ListenHistory::class.java.getDeclaredField("loaded").apply { isAccessible = true }
        val oldFile = field.get(ListenHistory)
        val testFile = java.io.File(tmpDir, "listen_history.jsonl")
        field.set(ListenHistory, testFile)
        loadedField.set(ListenHistory, null)
        try {
            assertEquals(2, ListenHistory.importListens(extParsed + shortParsed))
            // Re-importing the exact same listens must add 0 duplicates.
            assertEquals(0, ListenHistory.importListens(extParsed + shortParsed))
            assertEquals(2, ListenHistory.all().size)
        } finally {
            field.set(ListenHistory, oldFile)
            loadedField.set(ListenHistory, null)
            tmpDir.deleteRecursively()
        }
    }
}
