package com.music.spotui.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastExtrasParserTest {
    @Test fun parsesWordSyncedTranscriptAndActiveWordRange() {
        val json = """
            {
              "timeSyncedStatus": "SYLLABLE_SYNCED",
              "section": [
                {
                  "startMs": 1000,
                  "text": {
                    "sentence": {
                      "startMs": 1000,
                      "text": "In 1772 the economist",
                      "highlight": [
                        {"startMs": 1000, "numChars": 3},
                        {"startMs": 1400, "numChars": 5},
                        {"startMs": 2000, "numChars": 4}
                      ]
                    }
                  }
                }
              ]
            }
        """.trimIndent()
        val tr = PodcastExtrasLoader.parseTranscript(json)
        assertNotNull(tr)
        assertTrue(tr!!.wordSynced)
        assertEquals(0, tr.activeIndex(1500L))
        assertEquals(3 until 7, tr.activeWordRange(0, 1500L))
    }

    @Test fun splitsLongTranscriptIntoShortParagraphs() {
        val lines = listOf(
            EpTranscriptLine(0L, "In 1772, the economist Richard Price imagined a penny earning compound interest from the birth of civilization."),
            EpTranscriptLine(5_000L, "That single thought experiment kept growing until it filled entire volumes of modern financial history and sparked endless debate."),
            EpTranscriptLine(12_000L, "Today we still feel its influence in every bank, pension fund, and mortgage across the world."),
        )
        val paragraphs = groupIntoParagraphs(EpTranscript(lines, wordSynced = false), maxChars = 110, maxWords = 20)
        assertTrue("Expected multiple short paragraphs, got ${paragraphs.size}", paragraphs.size >= 3)
        paragraphs.forEach { p ->
            assertTrue("Paragraph too long: ${p.text.length}", p.text.length <= 115)
            assertTrue("Expected mapped word spans", p.wordSpans.isNotEmpty())
            p.wordSpans.forEach { s ->
                assertTrue(s.range.first >= 0 && s.range.last < p.text.length)
            }
        }
        assertEquals(0, activeParagraphIndex(paragraphs, 100L))
        assertTrue(activeParagraphIndex(paragraphs, 12_100L) >= 2)
    }

    @Test fun wordHighlightMovesStrictlyForwardUnlessExplicitSeekBack() {
        val spans = listOf(
            EpWordSpan(1_000L, 1_400L, 0..1),
            EpWordSpan(1_400L, 1_900L, 3..6),
            EpWordSpan(1_900L, 2_400L, 8..10),
        )
        // Small backwards jitter (300 ms) must never move highlight backwards.
        assertEquals(2, monotonicWordIndex(spans, posMs = 1_600L, lastIdx = 2, lastPosMs = 1_950L))
        // Forward progression advances cleanly.
        assertEquals(1, monotonicWordIndex(spans, posMs = 1_450L, lastIdx = 0, lastPosMs = 1_100L))
        // Explicit seek backwards (> 1.2 s) resets to target word.
        assertEquals(0, monotonicWordIndex(spans, posMs = 1_050L, lastIdx = 2, lastPosMs = 2_400L))
    }
}
