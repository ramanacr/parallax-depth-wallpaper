package com.ramanacr.parallaxdepth

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TextureFillTest {

    private val w = 160
    private val h = 240
    private val hole = BooleanArray(w * h) { (it % w) in 60 until 100 && (it / w) in 90 until 150 }

    private fun grey(v: Int) = (0xFF shl 24) or (v shl 16) or (v shl 8) or v

    /** Stripes 8 px wide: a pattern a smooth fill turns into flat grey. */
    private val stripes = IntArray(w * h) { grey(if ((it / w) / 8 % 2 == 0) 60 else 180) }

    private fun fill(photo: IntArray, unknown: BooleanArray = hole): IntArray {
        val holed = IntArray(photo.size) { if (unknown[it]) grey(255) else photo[it] }
        return TextureFill.fill(holed, unknown, MatteRefine.plate(holed, unknown, w, h), w, h)
    }

    @Test
    fun patternContinuesThroughTheHole() {
        val out = fill(stripes)
        val inside = out.indices.filter { hole[it] }
        val good = inside.count { abs((out[it] and 0xFF) - (stripes[it] and 0xFF)) < 40 }
        assertTrue("$good of ${inside.size}", good > inside.size * 0.8)
        assertTrue(out.all { (it ushr 24) == 0xFF })
    }

    @Test
    fun outsideTheHoleNothingChangesAndResultIsRepeatable() {
        val out = fill(stripes)
        for (i in out.indices) if (!hole[i]) assertEquals(stripes[i], out[i])
        assertArrayEquals(out, fill(stripes))
    }

    @Test
    fun plainWallKeepsTheSmoothFill() {
        val wall = IntArray(w * h) { grey(100 + (it / w) / 4) }
        assertArrayEquals(MatteRefine.plate(wall, hole, w, h), TextureFill.fill(wall, hole, MatteRefine.plate(wall, hole, w, h), w, h))
    }

    @Test
    fun hugeOrFullHolesStillGiveAnOpaquePicture() {
        assertTrue(fill(stripes, BooleanArray(w * h) { true }).all { (it ushr 24) == 0xFF })
        assertTrue(fill(stripes, BooleanArray(w * h) { it % w > 3 }).all { (it ushr 24) == 0xFF })
    }
}
