package com.music.spotui.audiobook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudiobookMatchTest {
    @Test fun matchesClassicBookIgnoringSubtitleAndEditionWords() {
        val candidates = listOf(
            LibriVoxBook("10", "Frankenstein; or, The Modern Prometheus", listOf(LibriVoxAuthor("Mary", "Shelley")), "", "English", 28000, "", "", ""),
            LibriVoxBook("11", "Frankenstein Dramatized", listOf(LibriVoxAuthor("Mary", "Shelley")), "", "English", 20000, "", "", ""),
            LibriVoxBook("12", "Frankenstein in Space", listOf(LibriVoxAuthor("John", "Doe")), "", "English", 10000, "", "", ""),
        )
        val ranked = AudiobookMatch.rank("Frankenstein (Unabridged)", listOf("Mary Shelley"), candidates, "English")
        assertEquals(2, ranked.size)
        assertEquals("10", ranked.first().id)
    }

    @Test fun extractsArchiveItemFromVariousUrls() {
        assertEquals("pride_prejudice_librivox", LibriVox.archiveItem("https://archive.org/details/pride_prejudice_librivox"))
        assertEquals("art_of_war_0909", LibriVox.archiveItem("https://www.archive.org/compress/art_of_war_0909/formats=64KBPS%20MP3"))
        assertEquals("", LibriVox.archiveItem("https://example.com/other"))
    }
}
