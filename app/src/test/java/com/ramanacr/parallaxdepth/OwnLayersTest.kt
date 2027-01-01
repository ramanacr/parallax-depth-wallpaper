package com.ramanacr.parallaxdepth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnLayersTest {
    private val w = 100
    private val h = 40
    private val n = w * h
    private val red = 0xFFC02020.toInt()
    private val blue = 0xFF2020C0.toInt()
    private val green = 0xFF208020.toInt()

    // Green wall; the subject (red) is columns 20-59, a pole (blue) is columns 60-69.
    private val photo = IntArray(n) { when (it % w) { in 20..59 -> red; in 60..69 -> blue; else -> green } }
    private val front = IntArray(n) { if (it % w in 20..69) photo[it] else 0 }
    private val matte = FloatArray(n) { if (it % w in 20..69) 1f else 0f }
    private val pole = ByteArray(n) { if (it % w in 60..69) -1 else 0 }

    private fun split(depth: Float): List<IntArray> {
        val out = arrayOfNulls<IntArray>(2)
        OwnLayers.split(photo, front, matte, null, listOf(OwnLayers.Mask(pole, depth)), w, h) { k, px -> out[k] = px }
        return out.map { it!! }
    }

    private fun alpha(px: IntArray, x: Int) = px[20 * w + x] ushr 24

    @Test
    fun `a farther layer keeps its pixels and continues a little behind the subject`() {
        val (own, subject) = split(0.5f)
        assertEquals(255, alpha(own, 65))
        assertEquals(255, alpha(own, 57)) // 5% of the width, hidden by the subject
        assertEquals(0, alpha(own, 40))
        assertEquals(0, alpha(own, 75))   // but not over the background
        assertEquals("filled with its own colour", blue and 0xFFFFFF, own[20 * w + 57] and 0xFFFFFF)
        assertEquals(255, alpha(subject, 40))
        assertEquals(0, alpha(subject, 65))
    }

    @Test
    fun `a layer nearer than the subject has the subject continue behind it`() {
        val (own, subject) = split(1.1f)
        assertEquals(0, alpha(own, 57))
        assertEquals(255, alpha(subject, 62))
        assertEquals(0, alpha(subject, 69))
    }

    @Test
    fun `a sliver of the pole that was not marked goes with the pole`() {
        val narrow = ByteArray(n) { if (it % w in 60..67) -1 else 0 }
        val out = arrayOfNulls<IntArray>(2)
        OwnLayers.split(photo, front, matte, null, listOf(OwnLayers.Mask(narrow, 0.5f)), w, h) { k, px -> out[k] = px }
        assertEquals(255, alpha(out[0]!!, 69))
        assertEquals(0, alpha(out[1]!!, 69))
        assertEquals("the subject keeps its edge", 255, alpha(out[1]!!, 59))
    }

    @Test
    fun `layers behind the clock are drawn over the background planes and in depth order`() {
        val far = OwnLayers.order(0f); val mid = OwnLayers.order(0.69f); val near = OwnLayers.order(0.7f)
        assertTrue(far > 0.65f && mid > far && mid < ParallaxRenderer.CLOCK_DEPTH && near > ParallaxRenderer.CLOCK_DEPTH)
    }

    @Test
    fun `marked pixels are cut out even where the user erased the subject`() {
        val edits = OwnLayers.withEdits(listOf(OwnLayers.Mask(pole, 0.5f)), ByteArray(n))!!
        assertEquals(255, edits[65].toInt() and 0xFF)
        assertEquals(0, edits[40].toInt() and 0xFF)
    }

    @Test
    fun markingLeavesTheOtherLayersAlone() {
        val edits = CutEdits.blank(3)
        // In the first layer: all of pixel 0, a quarter of pixel 1, nothing of pixel 2.
        val one = byteArrayOf(-1, 64, 0)
        val two = ByteArray(3)
        fun mark(target: Int, add: Boolean) = OwnLayers.Marker(edits, arrayOf(one, two), target, add).let { for (i in 0..2) it.mark(i, 1f) }
        fun values(a: ByteArray) = a.map { it.toInt() and 0xFF }

        mark(1, true)
        assertEquals(listOf(0, 191, 255), values(two))
        assertEquals(listOf(255, 64, 0), values(one))
        mark(-1, false)
        assertEquals("under a layer the subject is left as it is", CutEdits.NEUTRAL, values(edits)[0])
        mark(1, false)
        assertEquals(listOf(0, 0, 0), values(two))
        assertEquals(listOf(255, 64, 0), values(one))
        mark(-1, false)
        assertEquals(0, values(edits)[2])
    }
}
