package com.music.spotui.data

import org.junit.Assert.assertEquals
import org.junit.Test

class AppStorageTest {
    @Test fun dynamicCacheBudgetScalesWithFreeSpace() {
        val gb = 1024L * 1024L * 1024L
        assertEquals(256, dynamicMediaCacheMb(1L * gb))
        assertEquals(512, dynamicMediaCacheMb(3L * gb))
        assertEquals(1024, dynamicMediaCacheMb(8L * gb))
        assertEquals(2048, dynamicMediaCacheMb(16L * gb))
        assertEquals(5120, dynamicMediaCacheMb(40L * gb))
    }
}
