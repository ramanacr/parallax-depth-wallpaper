package com.ramanacr.parallaxdepth

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class SubjectFinderTest {

    @Test
    fun `unsure answers are pushed to background or subject`() {
        assertEquals(0, SubjectFinder.alpha(0f))
        assertEquals(0, SubjectFinder.alpha(0.25f))
        assertEquals(127.5f, SubjectFinder.alpha(0.5f).toFloat(), 0.51f)
        assertEquals(255, SubjectFinder.alpha(0.75f))
        assertEquals(255, SubjectFinder.alpha(1f))
    }

    @Test
    fun `pixels become red green blue floats scaled by the brightest value`() {
        val out = SubjectFinder.normalise(intArrayOf(0xFF640032.toInt()))
        assertArrayEquals(
            floatArrayOf((1f - 0.485f) / 0.229f, (0f - 0.456f) / 0.224f, (0.5f - 0.406f) / 0.225f), out, 1e-4f,
        )
    }

    @Test
    fun `a black picture gives finite values`() {
        assertEquals(true, SubjectFinder.normalise(intArrayOf(0xFF000000.toInt())).all { it.isFinite() })
    }
}
