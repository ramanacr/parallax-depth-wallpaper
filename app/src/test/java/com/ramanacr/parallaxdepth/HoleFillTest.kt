package com.ramanacr.parallaxdepth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HoleFillTest {

    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun red(c: Int) = (c shr 16) and 0xFF
    private fun green(c: Int) = (c shr 8) and 0xFF
    private fun blue(c: Int) = c and 0xFF

    /** The bug from 2.0.0: a hole much bigger than the coarsest level came out black. */
    @Test
    fun hugeHoleInWhiteFillsWhiteNotBlack() {
        val w = 270
        val h = 600
        val px = IntArray(w * h) { rgb(255, 255, 255) }
        // Hole covering most of the picture (like a big subject), leaving a thin white frame.
        for (y in 20 until h - 20) for (x in 20 until w - 20) px[y * w + x] = 0
        val out = HoleFill.fill(px, w, h)
        for (c in out) {
            assertEquals(0xFF, c ushr 24)
            assertTrue("pixel ${Integer.toHexString(c)} is not white", red(c) > 250 && green(c) > 250 && blue(c) > 250)
        }
    }

    @Test
    fun knownPixelsAreUntouched() {
        val w = 40
        val h = 30
        val px = IntArray(w * h) { i -> rgb(i % 256, (i * 7) % 256, (i * 13) % 256) }
        for (y in 10 until 20) for (x in 10 until 30) px[y * w + x] = 0
        val out = HoleFill.fill(px, w, h)
        for (i in px.indices) if (px[i] != 0) assertEquals(px[i], out[i])
    }

    @Test
    fun holeBetweenTwoColoursBlendsThem() {
        val w = 64
        val h = 16
        // Left half red, right half blue, a hole across the middle.
        val px = IntArray(w * h) { i -> if (i % w < w / 2) rgb(255, 0, 0) else rgb(0, 0, 255) }
        for (y in 0 until h) for (x in 24 until 40) px[y * w + x] = 0
        val out = HoleFill.fill(px, w, h)
        val leftEdge = out[8 * w + 25]
        val rightEdge = out[8 * w + 38]
        assertTrue("near the red side should be reddish", red(leftEdge) > blue(leftEdge))
        assertTrue("near the blue side should be bluish", blue(rightEdge) > red(rightEdge))
        for (c in out) assertTrue("no black", red(c) + blue(c) > 100)
    }

    @Test
    fun partlyTransparentEdgesKeepTheirColour() {
        val w = 8
        val h = 8
        val px = IntArray(w * h) { rgb(10, 200, 30) }
        px[3 * w + 3] = (0x40 shl 24) or (10 shl 16) or (200 shl 8) or 30 // a quarter known
        px[4 * w + 4] = 0
        val out = HoleFill.fill(px, w, h)
        assertEquals(rgb(10, 200, 30), out[3 * w + 3])
        assertEquals(rgb(10, 200, 30), out[4 * w + 4])
    }

    @Test
    fun nothingKnownGivesOpaqueBlackWithoutCrashing() {
        val out = HoleFill.fill(IntArray(9), 3, 3)
        assertTrue(out.all { it == rgb(0, 0, 0) })
    }

    @Test
    fun oddSizesWork() {
        val px = IntArray(7 * 5) { rgb(100, 100, 100) }
        px[2 * 7 + 3] = 0
        val out = HoleFill.fill(px, 7, 5)
        assertEquals(rgb(100, 100, 100), out[2 * 7 + 3])
    }
}
