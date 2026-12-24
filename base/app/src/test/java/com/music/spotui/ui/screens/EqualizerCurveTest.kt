package com.music.spotui.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EqualizerCurveTest {
    @Test fun roundTripPreservesFlatAndShapedCurves() {
        val flat = FloatArray(10) { 0f }
        val ctrl = tenBandsToControlPoints(flat)
        assertTrue(ctrl.all { it == 0f })
        val back = controlPointsToTenBands(ctrl)
        assertTrue(back.all { it == 0f })

        val vShape = floatArrayOf(6f, 2f, -4f, -2f, 2f, 5f)
        val mapped = controlPointsToTenBands(vShape)
        assertEquals(10, mapped.size)
        assertEquals(6f, mapped.first(), 0.01f)
        assertEquals(5f, mapped.last(), 0.01f)
        assertTrue(mapped[3] < 0f && mapped[4] < 0f)
    }
}
