package com.ramanacr.parallaxdepth

import org.junit.Assert.assertEquals
import org.junit.Test

/** Proves the unit-test setup runs in CI; real tests live next to it. */
class SanityTest {
    @Test
    fun positionMappingRoundTrips() {
        for (p in listOf(0, 25, 50, 75, 100)) {
            val back = WallpaperSettings.baselineToPosition(WallpaperSettings.positionToBaseline(p))
            assertEquals(p.toDouble(), back.toDouble(), 1.0)
        }
    }
}
