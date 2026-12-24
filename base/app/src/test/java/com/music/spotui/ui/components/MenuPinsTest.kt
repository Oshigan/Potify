package com.music.spotui.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuPinsTest {
    @Test fun pinsAndUnpinsUpToSixItems() {
        var pins = emptyList<String>()
        for (i in 1..6) {
            val res = toggleMenuPin(pins, "item_$i") as MenuPinResult.Updated
            assertTrue(res.added)
            pins = res.pins
        }
        assertEquals(6, pins.size)
        // 7th item hits the limit.
        assertEquals(MenuPinResult.LimitReached, toggleMenuPin(pins, "item_7"))
        // Long-pressing an already-pinned item unpins it and frees a slot.
        val unpinned = toggleMenuPin(pins, "item_3") as MenuPinResult.Updated
        assertFalse(unpinned.added)
        assertEquals(listOf("item_1", "item_2", "item_4", "item_5", "item_6"), unpinned.pins)
        val readded = toggleMenuPin(unpinned.pins, "item_7") as MenuPinResult.Updated
        assertTrue(readded.added)
        assertEquals(6, readded.pins.size)
        assertEquals("item_7", readded.pins.last())
    }
}
