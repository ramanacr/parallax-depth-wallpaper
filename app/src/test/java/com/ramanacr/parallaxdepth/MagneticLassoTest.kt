package com.ramanacr.parallaxdepth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class MagneticLassoTest {

    private val w = 300
    private val h = 300
    private fun grey(v: Int) = (0xFF shl 24) or (v shl 16) or (v shl 8) or v

    /** A disc of radius 80 in the middle, only a little lighter than what is around it. */
    private val disc = IntArray(w * h) { grey(if (hypot(it % w + 0.5f - 150, it / w + 0.5f - 150) < 80) 140 else 110) }

    /** Goes round the disc with a finger that wavers by [waver] pixels, from [from] to [to] (in turns). */
    private fun MagneticLasso.around(from: Float, to: Float, waver: Float) {
        val n = (abs(to - from) * 90).toInt()
        for (i in 0..n) {
            val t = (from + (to - from) * i / n) * 2 * Math.PI.toFloat()
            val r = 80 + waver * sin(9 * t)
            val x = 150 + r * cos(t); val y = 150 + r * sin(t)
            if (i == 0) start(x, y, 12f) else moveTo(x, y, 12f)
        }
        stop()
    }

    private fun farthest(line: FloatArray) = (0 until line.size / 2).maxOf { abs(hypot(line[2 * it] - 150, line[2 * it + 1] - 150) - 80) }

    @Test
    fun wobblyTraceSticksToTheEdge() {
        val l = MagneticLasso(disc, w, h)
        l.around(0f, 1f, 7f)
        assertTrue("off by ${farthest(l.line())}", farthest(l.line()) < 3f)
        assertTrue(l.closes(20f))
        val s = l.select(12f)!!
        val area = s.mask.count { it < 0 }
        assertEquals(Math.PI * 80 * 80, area.toDouble(), 800.0)
    }

    @Test
    fun aStrokeCanBeContinuedAndTakenBack() {
        val l = MagneticLasso(disc, w, h)
        l.around(0f, 0.5f, 3f)
        val half = l.line()
        assertTrue(!l.closes(20f))
        l.around(0.5f, 0.8f, 3f)
        assertTrue(l.line().size > half.size)
        l.back()
        assertEquals(half.size, l.line().size)
        l.around(0.5f, 1f, 3f)
        assertTrue(l.closes(20f))
        assertTrue(farthest(l.line()) < 3f)
        l.clear()
        assertTrue(l.isEmpty && l.line().isEmpty())
        l.back() // nothing left: no harm
    }

    @Test
    fun withoutAnEdgeItFollowsTheFinger() {
        val l = MagneticLasso(IntArray(w * h) { grey(90) }, w, h)
        l.around(0f, 1f, 0f)
        assertTrue("off by ${farthest(l.line())}", farthest(l.line()) < 4f)
    }

    @Test
    fun tapsAndPointsOutsideThePictureAreSafe() {
        val l = MagneticLasso(disc, w, h)
        assertNull(l.select(12f))
        l.start(-50f, -50f, 12f)
        l.stop()
        assertTrue(!l.closes(20f))
        assertNull(l.select(12f))
        l.start(900f, 20f, 500f); l.moveTo(20f, 900f, 0f); l.stop()
        assertTrue(l.line().all { it in 0f..300f })
    }
}
