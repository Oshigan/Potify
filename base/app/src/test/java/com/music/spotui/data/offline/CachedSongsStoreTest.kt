package com.music.spotui.data.offline

import org.junit.Assert.assertEquals
import org.junit.Test

class CachedSongsStoreTest {
    @Test fun roundTripsMetadataJson() {
        val input = listOf(
            CachedTrack("abc", "Song A", "Artist A", "Album A", "https://example.com/a.jpg", 210_000L, 1000L),
            CachedTrack("def", "Song B", "Artist B", "Album B", "https://example.com/b.jpg", 180_000L, 2000L),
        )
        val raw = CachedSongsStore.serialize(input)
        val restored = CachedSongsStore.deserialize(raw)
        assertEquals(2, restored.size)
        assertEquals("Song B", restored["def"]?.title)
        assertEquals("Artist A", restored["abc"]?.artist)
        assertEquals(210_000L, restored["abc"]?.durationMs)
    }
}
