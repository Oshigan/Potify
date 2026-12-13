package com.music.spotui.data.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppleAnimatedArtworkTest {
    @Test
    fun parsesItunesAlbumMatchAndStorefront() {
        val body = """
            {
              "results": [
                {
                  "collectionId": 1440857781,
                  "artistName": "The Weeknd",
                  "collectionName": "After Hours",
                  "trackName": "Blinding Lights",
                  "collectionViewUrl": "https://music.apple.com/gb/album/after-hours/1440857781?uo=4"
                }
              ]
            }
        """.trimIndent()
        val hit = AppleAnimatedArtwork.parseItunesAlbumHit(body, "Blinding Lights", "The Weeknd", "After Hours")
        assertEquals("1440857781" to "gb", hit)

        val mismatch = AppleAnimatedArtwork.parseItunesAlbumHit(body, "Blinding Lights", "Dua Lipa", "Future Nostalgia")
        assertNull(mismatch)
    }

    @Test
    fun parsesEditorialSquareVideoBeforeDetailAndTallVariants() {
        val json = """
            {
              "data": [
                {
                  "attributes": {
                    "editorialVideo": {
                      "motionDetailTall": {"video": "https://mvod.itunes.apple.com/tall.m3u8"},
                      "motionSquareVideo1x1": {"video": "https://mvod.itunes.apple.com/square.m3u8"}
                    }
                  }
                }
              ]
            }
        """.trimIndent()
        assertEquals("https://mvod.itunes.apple.com/square.m3u8", AppleAnimatedArtwork.parseEditorialVideoUrl(json))
        assertNull(AppleAnimatedArtwork.parseEditorialVideoUrl("""{"data":[{"attributes":{}}]}"""))
    }

    @Test
    fun extractsAssetBundleAndJwtFromWebClient() {
        val html = """<script type="module" crossorigin src="/assets/index-Abc12345.js"></script>"""
        assertEquals("assets/index-Abc12345.js", AppleAnimatedArtwork.extractAppleAssetPath(html))
        val js = """const token="eyJhbGciOiJFUzI1NiIsInR5cCI6IkpXVCIsImtpZCI6IldlYlBsYXlLaWQifQ.eyJpc3MiOiJBcHBsZU11c2ljIn0.signaturepart123456";"""
        assertEquals(
            "eyJhbGciOiJFUzI1NiIsInR5cCI6IkpXVCIsImtpZCI6IldlYlBsYXlLaWQifQ.eyJpc3MiOiJBcHBsZU11c2ljIn0.signaturepart123456",
            AppleAnimatedArtwork.extractAppleJwt(js),
        )
    }

    @Test
    fun parsesAmpSearchResultsSkippingBlacklistedPlaylistsAndPickingBestEditorialVideo() {
        val searchJson = """
            {
              "results": {
                "songs": {
                  "data": [
                    {
                      "id": "111",
                      "type": "songs",
                      "attributes": {
                        "name": "Starboy",
                        "artistName": "The Weeknd",
                        "albumName": "Today's Hits Playlist",
                        "editorialVideo": {
                          "motionDetailSquare": {"hlsUrl": "https://bad.example.com/playlist.m3u8"}
                        }
                      }
                    },
                    {
                      "id": "222",
                      "type": "songs",
                      "attributes": {
                        "name": "Starboy",
                        "artistName": "The Weeknd & Daft Punk",
                        "albumName": "Starboy",
                        "editorialVideo": {
                          "motionDetailSquare": {"video": "https://mvod.itunes.apple.com/starboy.m3u8"}
                        }
                      }
                    }
                  ]
                }
              }
            }
        """.trimIndent()
        val url = AppleAnimatedArtwork.searchAmpMotionFromResponse(
            searchBody = searchJson,
            term = "Starboy",
            artist = "The Weeknd",
            album = "Starboy",
            type = "songs",
        )
        assertEquals("https://mvod.itunes.apple.com/starboy.m3u8", url)
    }
}
