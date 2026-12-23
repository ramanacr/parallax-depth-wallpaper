package com.ramanacr.parallaxdepth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random

class MatteRefineTest {

    private fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b
    private fun alpha(c: Int) = ((c ushr 24) and 0xFF) / 255f
    private fun red(c: Int) = (c shr 16) and 0xFF
    private fun green(c: Int) = (c shr 8) and 0xFF
    private fun blue(c: Int) = c and 0xFF

    private val w = 200
    private val h = 300
    private val cx = 100f
    private val cy = 150f
    private val radius = 50f
    private val wall = intArrayOf(40, 40, 50)
    private val neon = intArrayOf(255, 120, 0)

    /** Distance of (x, y) from the neon ring's line. */
    private fun ringDist(x: Int, y: Int) = abs(hypot(x + 0.5f - cx, y + 0.5f - cy) - radius)

    /**
     * A neon ring on a plain wall, with glow; the "segmenter" marks the whole
     * disc, the wall inside it half-transparent (as it does for the bulb photo).
     */
    private fun neonScene(): Pair<IntArray, IntArray> {
        val photo = IntArray(w * h)
        val subject = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val d = ringDist(x, y)
            val g = if (d <= 1.5f) 1f else 0.6f * exp(-(d * d) / 72f)
            fun ch(k: Int) = (wall[k] * (1 - g) + neon[k] * g).roundToInt()
            val i = y * w + x
            photo[i] = argb(255, ch(0), ch(1), ch(2))
            val inDisc = hypot(x + 0.5f - cx, y + 0.5f - cy) <= radius + 6
            subject[i] = when {
                d <= 3f -> argb(255, red(photo[i]), green(photo[i]), blue(photo[i]))
                inDisc -> argb(128, red(photo[i]), green(photo[i]), blue(photo[i]))
                else -> 0
            }
        }
        return photo to subject
    }

    private fun idx(x: Int, y: Int) = y * w + x

    @Test
    fun seeThroughWallInsideOutlineIsDropped() {
        val (photo, subject) = neonScene()
        val r = MatteRefine.refine(photo, subject, w, h)
        assertFalse(r.keptOriginal)
        // Centre of the ring: wall seen through it, not subject.
        assertTrue(alpha(r.front[idx(100, 150)]) < 0.05f)
        assertTrue(alpha(r.front[idx(100, 130)]) < 0.05f)
    }

    @Test
    fun neonLineStaysSolid() {
        val (photo, subject) = neonScene()
        val r = MatteRefine.refine(photo, subject, w, h)
        // Points on the ring: right, left, top, bottom.
        for ((x, y) in listOf(150 to 150, 49 to 150, 100 to 99, 100 to 200)) {
            assertTrue("ring at $x,$y", alpha(r.front[idx(x, y)]) > 0.9f)
        }
    }

    @Test
    fun glowJoinsTheSubjectWithItsColour() {
        val (photo, subject) = neonScene()
        val r = MatteRefine.refine(photo, subject, w, h)
        // 6 px outside the ring, glow is 36% neon: it must move with the subject.
        val glow = r.front[idx(156, 150)]
        assertTrue(alpha(glow) > 0.3f)
        // Its colour is the glow's (orange), not the blue-grey wall.
        assertTrue(red(glow) > blue(glow) + 60)
        // Far from the ring nothing is subject.
        assertEquals(0f, alpha(r.front[idx(180, 150)]), 0.01f)
    }

    @Test
    fun backgroundIsCleanWallWhereTheSubjectWas() {
        val (photo, subject) = neonScene()
        val r = MatteRefine.refine(photo, subject, w, h)
        for ((x, y) in listOf(150 to 150, 156 to 150, 100 to 150, 100 to 99)) {
            val c = r.back[idx(x, y)]
            assertEquals("opaque at $x,$y", 255, (c ushr 24) and 0xFF)
            assertTrue("no glow left at $x,$y: ${red(c)},${green(c)},${blue(c)}",
                abs(red(c) - wall[0]) <= 8 && abs(green(c) - wall[1]) <= 8 && abs(blue(c) - wall[2]) <= 8)
        }
        // Far away the photo is untouched.
        assertEquals(photo[idx(5, 5)], r.back[idx(5, 5)])
    }

    @Test
    fun busyBackgroundKeepsTheSegmenterMatte() {
        val rnd = Random(7)
        val photo = IntArray(w * h) { argb(255, rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256)) }
        val subject = IntArray(w * h)
        for (y in 120 until 180) for (x in 70 until 130) subject[idx(x, y)] = argb(255, 200, 30, 30)
        val r = MatteRefine.refine(photo, subject, w, h)
        assertTrue(r.keptOriginal)
        // The segmenter's matte, with the photo's own colours.
        for (i in subject.indices) {
            assertEquals(subject[i] ushr 24, r.front[i] ushr 24)
            if (subject[i] != 0) assertEquals(photo[i] and 0xFFFFFF, r.front[i] and 0xFFFFFF)
        }
        // The square's area is filled (opaque), the rest untouched.
        assertTrue(r.back.all { (it ushr 24) == 0xFF })
        assertEquals(photo[idx(5, 5)], r.back[idx(5, 5)])
    }

    @Test
    fun subjectFillingThePictureFallsBack() {
        val photo = IntArray(w * h) { argb(255, 90, 90, 90) }
        val subject = IntArray(w * h) { argb(255, 200, 200, 200) }
        val r = MatteRefine.refine(photo, subject, w, h)
        assertTrue(r.keptOriginal)
        assertTrue(r.back.all { (it ushr 24) == 0xFF })
    }

    @Test
    fun dilateGrowsBySquareRadius() {
        val m = BooleanArray(11 * 11).also { it[5 * 11 + 5] = true }
        val d = MatteRefine.dilate(m, 11, 11, 2)
        for (y in 0 until 11) for (x in 0 until 11) {
            assertEquals("$x,$y", max(abs(x - 5), abs(y - 5)) <= 2, d[y * 11 + x])
        }
    }

    @Test
    fun boxBlurKeepsFlatAreasFlat() {
        val a = FloatArray(30 * 20) { 0.4f }
        MatteRefine.boxBlur(a, 30, 20, 3)
        assertTrue(a.all { abs(it - 0.4f) < 1e-5f })
    }

    @Test
    fun eraseRemovesAndRestoreAddsWithPhotoColours() {
        val (photo, subject) = neonScene()
        val edits = CutEdits.blank(w * h)
        // Erase the right side of the ring, restore a patch of plain wall at the top left.
        CutEdits.dab(edits, w, h, 150f, 150f, 8f, restore = false)
        CutEdits.dab(edits, w, h, 20f, 20f, 6f, restore = true)
        val r = MatteRefine.refine(photo, subject, w, h, edits)
        assertTrue(alpha(r.front[idx(150, 150)]) < 0.01f)
        assertTrue(alpha(r.front[idx(20, 20)]) > 0.99f)
        assertEquals(photo[idx(20, 20)] and 0xFFFFFF, r.front[idx(20, 20)] and 0xFFFFFF)
        // The erased ring is background again: it stays in the back picture, not filled over.
        assertEquals(photo[idx(150, 150)], r.back[idx(150, 150)])
        // The automatic matte is reported without the edits, for the editor.
        assertTrue(r.matte[idx(150, 150)] > 0.9f)
        assertEquals(0f, r.matte[idx(20, 20)], 0.001f)
    }

    @Test
    fun noSubjectButRestoredAreaBecomesSubject() {
        val photo = IntArray(w * h) { argb(255, 60, 70, 80) }
        val edits = CutEdits.blank(w * h)
        CutEdits.dab(edits, w, h, 100f, 100f, 10f, restore = true)
        val r = MatteRefine.refine(photo, IntArray(w * h), w, h, edits)
        assertTrue(alpha(r.front[idx(100, 100)]) > 0.99f)
        assertEquals(0f, alpha(r.front[idx(150, 250)]), 0.001f)
    }

    @Test
    fun cutGrowsAlongAnOutlineTheSegmenterOnlyHalfFound() {
        val (photo, full) = neonScene()
        // The segmenter only found the top of the ring.
        val subject = IntArray(w * h) { i -> if (i / w < 125 && (full[i] ushr 24) == 255) full[i] else 0 }
        val r = MatteRefine.refine(photo, subject, w, h)
        assertFalse(r.keptOriginal)
        for ((x, y) in listOf(150 to 150, 49 to 150, 100 to 200)) {
            assertTrue("ring at $x,$y", alpha(r.front[idx(x, y)]) > 0.9f)
        }
        // Still not the wall inside it.
        assertTrue(alpha(r.front[idx(100, 160)]) < 0.05f)
    }

    @Test
    fun cutDoesNotGrowIntoADifferentColouredObject() {
        val photo = IntArray(w * h) { argb(255, 40, 40, 50) }
        val subject = IntArray(w * h)
        for (y in 130 until 170) for (x in 60 until 100) {
            photo[idx(x, y)] = argb(255, 230, 120, 20); subject[idx(x, y)] = argb(255, 230, 120, 20)
        }
        // A green bar touching the subject and running far past it.
        for (y in 145 until 155) for (x in 100 until 200) photo[idx(x, y)] = argb(255, 30, 200, 60)
        val r = MatteRefine.refine(photo, subject, w, h)
        assertTrue(alpha(r.front[idx(80, 150)]) > 0.9f)
        assertTrue(alpha(r.front[idx(185, 150)]) < 0.1f)
    }

    @Test
    fun shadowTest() {
        assertTrue(MatteRefine.isShadow(argb(255, 20, 20, 25), argb(255, 40, 40, 50)))
        assertFalse(MatteRefine.isShadow(argb(255, 200, 90, 10), argb(255, 40, 40, 50)))
        assertFalse(MatteRefine.isShadow(argb(255, 10, 30, 10), argb(255, 40, 40, 50)))
    }
}
