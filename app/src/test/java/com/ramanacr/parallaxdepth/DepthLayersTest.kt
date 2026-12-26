package com.ramanacr.parallaxdepth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class DepthLayersTest {

    private val w = 120
    private val h = 200
    private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun alpha(c: Int) = (c ushr 24) and 0xFF
    private fun red(c: Int) = (c shr 16) and 0xFF
    private fun green(c: Int) = (c shr 8) and 0xFF
    private fun blue(c: Int) = c and 0xFF
    private fun idx(x: Int, y: Int) = y * w + x
    private fun near(a: Int, b: Int, tol: Int = 20) = abs(a - b) <= tol

    /** Blue sky far away, a green hill in the middle, a red post near the camera on the hill. */
    private fun scene(): Pair<IntArray, ByteArray> {
        val px = IntArray(w * h) { argb(40, 90, 200) }
        val d = ByteArray(w * h) { 25 }
        for (y in 90 until 200) for (x in 0 until w) { px[idx(x, y)] = argb(40, 160, 50); d[idx(x, y)] = 128.toByte() }
        for (y in 120 until 200) for (x in 50 until 70) { px[idx(x, y)] = argb(220, 30, 30); d[idx(x, y)] = 235.toByte() }
        return px to d
    }

    @Test
    fun threeClearDepthsGiveThreePlanes() {
        val (px, d) = scene()
        val planes = DepthLayers.split(px, d, w, h)
        assertEquals(3, planes.size)
        assertTrue(planes[0].order < planes[1].order && planes[1].order < planes[2].order)
        assertTrue("background planes stay behind the clock", planes.all { it.order < 0.7f })
    }

    @Test
    fun farPlaneIsOpaqueAndFillsWhatIsInFront() {
        val (px, d) = scene()
        val far = DepthLayers.split(px, d, w, h)[0]
        assertTrue(far.argb.all { alpha(it) == 255 })
        // Deep inside the hill: hill hidden, sky continued.
        val c = far.argb[idx(10, 180)]
        assertTrue("sky blue, got ${red(c)},${green(c)},${blue(c)}", blue(c) > 150 && green(c) < 130)
        // ...and its depth is the sky's, so it moves like the sky.
        assertTrue((far.depth[idx(10, 180)].toInt() and 0xFF) < 60)
        // The sky itself is untouched.
        assertEquals(px[idx(10, 10)], far.argb[idx(10, 10)])
    }

    @Test
    fun middlePlaneHoldsTheHillAndFillsBehindThePost() {
        val (px, d) = scene()
        val mid = DepthLayers.split(px, d, w, h)[1]
        assertEquals(0, alpha(mid.argb[idx(10, 10)]))          // sky: not in this plane
        assertEquals(255, alpha(mid.argb[idx(10, 150)]))       // hill
        val behindPost = mid.argb[idx(60, 170)]
        assertEquals(255, alpha(behindPost))                   // covers where the post is...
        assertTrue("green behind the post", green(behindPost) > 120 && red(behindPost) < 120)
        assertTrue(near(mid.depth[idx(60, 170)].toInt() and 0xFF, 128, 30))
    }

    @Test
    fun nearPlaneIsJustThePost() {
        val (px, d) = scene()
        val nearest = DepthLayers.split(px, d, w, h)[2]
        assertEquals(255, alpha(nearest.argb[idx(60, 170)]))
        assertEquals(px[idx(60, 170)] and 0xFFFFFF, nearest.argb[idx(60, 170)] and 0xFFFFFF)
        assertEquals(0, alpha(nearest.argb[idx(10, 150)]))
        assertEquals(0, alpha(nearest.argb[idx(10, 10)]))
    }

    @Test
    fun flatDepthStaysOnePlane() {
        val px = IntArray(w * h) { argb(90, 90, 90) }
        val d = ByteArray(w * h) { (100 + (it % 3)).toByte() }
        val planes = DepthLayers.split(px, d, w, h)
        assertEquals(1, planes.size)
        assertEquals(px.toList(), planes[0].argb.toList())
    }

    @Test
    fun twoDepthsGiveTwoPlanes() {
        val px = IntArray(w * h) { argb(40, 90, 200) }
        val d = ByteArray(w * h) { i -> if (i / w >= 100) 200.toByte() else 30 }
        assertEquals(2, DepthLayers.split(px, d, w, h).size)
    }
}
