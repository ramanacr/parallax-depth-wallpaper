package com.ramanacr.parallaxdepth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CutEditsTest {

    private fun v(b: Byte) = b.toInt() and 0xFF

    @Test
    fun neutralLeavesTheAutomaticAlpha() {
        assertEquals(0.37f, CutEdits.apply(0.37f, CutEdits.NEUTRAL.toByte()), 1e-6f)
    }

    @Test
    fun fullStrokesOverride() {
        assertEquals(1f, CutEdits.apply(0f, 255.toByte()), 1e-6f)
        assertEquals(0f, CutEdits.apply(1f, 0.toByte()), 1e-6f)
        // Restore never lowers, erase never raises.
        assertEquals(0.9f, CutEdits.apply(0.9f, 160.toByte()), 1e-6f)
        assertEquals(0.1f, CutEdits.apply(0.1f, 100.toByte()), 1e-6f)
    }

    @Test
    fun dabIsSolidInTheMiddleAndSoftAtTheEdge() {
        val w = 40; val h = 40
        val e = CutEdits.blank(w * h)
        val box = CutEdits.dab(e, w, h, 20f, 20f, 9f, restore = true)
        assertEquals(255, v(e[20 * w + 20]))
        val edge = v(e[20 * w + 27]) // 7.5 px out: in the fade
        assertTrue(edge in (CutEdits.NEUTRAL + 1)..254)
        assertEquals(CutEdits.NEUTRAL, v(e[20 * w + 35])) // outside
        assertTrue(box.left <= 11 && box.right >= 30 && box.top <= 11 && box.bottom >= 30)
    }

    @Test
    fun oppositeFullDabOverrides() {
        val w = 30; val h = 30
        val e = CutEdits.blank(w * h)
        CutEdits.dab(e, w, h, 15f, 15f, 6f, restore = false)
        assertEquals(0, v(e[15 * w + 15]))
        CutEdits.dab(e, w, h, 15f, 15f, 6f, restore = true)
        assertEquals(255, v(e[15 * w + 15]))
    }

    @Test
    fun repeatedSoftDabsDoNotWalkBack() {
        val w = 30; val h = 30
        val e = CutEdits.blank(w * h)
        CutEdits.dab(e, w, h, 15f, 15f, 6f, restore = true)
        val once = v(e[15 * w + 20])
        CutEdits.dab(e, w, h, 15f, 15f, 6f, restore = true)
        assertTrue(v(e[15 * w + 20]) >= once)
    }

    @Test
    fun lineCoversTheWholeStrokeAndStaysInside() {
        val w = 50; val h = 20
        val e = CutEdits.blank(w * h)
        val box = CutEdits.line(e, w, h, 2f, 10f, 47f, 10f, 3f, restore = false)
        for (x in 3..46) assertEquals("x=$x", 0, v(e[10 * w + x]))
        assertTrue(box.left >= 0 && box.right <= w && box.top >= 0 && box.bottom <= h)
        assertFalse(CutEdits.isBlank(e))
        assertTrue(CutEdits.isBlank(CutEdits.blank(10)))
    }

    @Test
    fun dabAtTheBorderIsClipped() {
        val w = 10; val h = 10
        val e = CutEdits.blank(w * h)
        val box = CutEdits.dab(e, w, h, 0f, 0f, 5f, restore = true)
        assertEquals(0, box.left); assertEquals(0, box.top)
        assertEquals(255, v(e[0]))
    }
}
