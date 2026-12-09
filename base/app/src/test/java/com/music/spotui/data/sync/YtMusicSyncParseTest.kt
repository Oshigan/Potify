package com.music.spotui.data.sync

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class YtMusicSyncParseTest {

    @Test fun parseSearchCandidatesReadsTopResultCardAndSkipsSubtitleNoise() {
        val json = JSONObject(
            """
            {
              "contents": {
                "tabbedSearchResultsRenderer": {
                  "tabs": [
                    {
                      "tabRenderer": {
                        "content": {
                          "sectionListRenderer": {
                            "contents": [
                              {
                                "musicCardShelfRenderer": {
                                  "title": {
                                    "runs": [
                                      {
                                        "text": "Rare Uncommon Track",
                                        "navigationEndpoint": {
                                          "watchEndpoint": {
                                            "videoId": "abcDEF12345",
                                            "watchEndpointMusicSupportedConfigs": {
                                              "watchEndpointMusicConfig": {
                                                "musicVideoType": "MUSIC_VIDEO_TYPE_ATV"
                                              }
                                            }
                                          }
                                        }
                                      }
                                    ]
                                  },
                                  "subtitle": {
                                    "runs": [
                                      { "text": "Song" },
                                      { "text": " • " },
                                      { "text": "Indie Maker" }
                                    ]
                                  }
                                }
                              },
                              {
                                "musicShelfRenderer": {
                                  "contents": [
                                    {
                                      "musicResponsiveListItemRenderer": {
                                        "playlistItemData": { "videoId": "xyz98765432" },
                                        "flexColumns": [
                                          {
                                            "musicResponsiveListItemFlexColumnRenderer": {
                                              "text": {
                                                "runs": [{ "text": "Rare Uncommon Track" }]
                                              }
                                            }
                                          },
                                          {
                                            "musicResponsiveListItemFlexColumnRenderer": {
                                              "text": {
                                                "runs": [
                                                  { "text": "Video" },
                                                  { "text": " • " },
                                                  { "text": "42K views" },
                                                  { "text": " • " },
                                                  { "text": "Indie Maker" },
                                                  { "text": " • 3:45" }
                                                ]
                                              }
                                            }
                                          }
                                        ]
                                      }
                                    }
                                  ]
                                }
                              }
                            ]
                          }
                        }
                      }
                    }
                  ]
                }
              }
            }
            """.trimIndent(),
        )

        val candidates = YtMusicSyncClient.parseSearchCandidates(json)
        assertEquals(2, candidates.size)

        val top = candidates[0]
        assertEquals("abcDEF12345", top.id)
        assertEquals("Rare Uncommon Track", top.title)
        assertEquals("Indie Maker", top.artist)
        assertEquals(0L, top.durationMs)
        assertTrue(top.isOfficialAudio)

        val row = candidates[1]
        assertEquals("xyz98765432", row.id)
        assertEquals("Indie Maker", row.artist)
        assertEquals(225_000L, row.durationMs)
        assertTrue(row.isMusicVideo)
    }
}
