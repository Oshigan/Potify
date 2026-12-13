package com.music.spotui.ui.components

import app.myspoti.api.ArtistRef
import app.myspoti.api.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomePlaylistPreviewTest {

    @Test
    fun formatTrackLabelFormatsArtistDashTitle() {
        val track = Track(
            uri = "spotify:track:abc",
            name = "Babydoll",
            durationMs = 100_000L,
            artists = listOf(ArtistRef("spotify:artist:1", "Dominic Fike")),
            album = null,
            explicit = false,
            playable = true,
        )
        assertEquals("Dominic Fike - Babydoll", HomePlaylistPreview.formatTrackLabel(track))
    }

    @Test
    fun parsesItunesAndDeezerAndSpotifyEmbedPreviewUrls() {
        val itunes = """
            {
              "results": [
                {"artistName": "Wrong Artist", "trackName": "Babydoll", "previewUrl": "https://audio.example/wrong.m4a"},
                {"artistName": "Dominic Fike", "trackName": "Babydoll", "previewUrl": "https://audio.example/babydoll.m4a"}
              ]
            }
        """.trimIndent()
        assertEquals(
            "https://audio.example/babydoll.m4a",
            HomePlaylistPreview.parseItunesPreviewUrl(itunes, "Babydoll", "Dominic Fike"),
        )
        assertNull(HomePlaylistPreview.parseItunesPreviewUrl(itunes, "Nonexistent", "Dominic Fike"))

        val deezer = """
            {
              "data": [
                {"title": "Babydoll", "artist": {"name": "Dominic Fike"}, "preview": "https://cdnt.dzcdn.net/babydoll.mp3"}
              ]
            }
        """.trimIndent()
        assertEquals(
            "https://cdnt.dzcdn.net/babydoll.mp3",
            HomePlaylistPreview.parseDeezerPreviewUrl(deezer, "Babydoll", "Dominic Fike"),
        )

        val embedHtml = """<script>{"audioPreview":{"url":"https://p.scdn.co/mp3-preview/12345\u0026cid=1"}}</script>"""
        assertEquals(
            "https://p.scdn.co/mp3-preview/12345&cid=1",
            HomePlaylistPreview.parseSpotifyEmbedPreviewUrl(embedHtml),
        )

        val nestedEmbedHtml = """<script>{"previewPlayback":{"audioPreview":{"cdnUrl":"https:\/\/p.scdn.co\/mp3-preview\/999\u0026cid=2"}}}</script>"""
        assertEquals(
            "https://p.scdn.co/mp3-preview/999&cid=2",
            HomePlaylistPreview.parseSpotifyEmbedPreviewUrl(nestedEmbedHtml),
        )
    }

    @Test
    fun formatsCountdownMmSs() {
        assertEquals("03:07", HomePlaylistPreview.formatCountdown(positionMs = 0L, durationMs = 187_000L))
        assertEquals("02:55", HomePlaylistPreview.formatCountdown(positionMs = 12_000L, durationMs = 187_000L))
        assertEquals("00:00", HomePlaylistPreview.formatCountdown(positionMs = 200_000L, durationMs = 187_000L))
        assertEquals("00:14", HomePlaylistPreview.formatCountdown(positionMs = 14_000L, durationMs = 0L))
    }
}
