package com.ramanacr.parallaxdepth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoWallpaperTest {

    @Test
    fun nextWrapsRoundInAStableOrder() {
        val favs = listOf("300", "100", "200")
        assertEquals("200", AutoWallpaper.next(favs, "100"))
        assertEquals("300", AutoWallpaper.next(favs, "200"))
        assertEquals("100", AutoWallpaper.next(favs, "300"))
    }

    @Test
    fun nextStartsAtTheFirstWhenCurrentIsNotAFavourite() {
        assertEquals("100", AutoWallpaper.next(listOf("200", "100"), "sample"))
    }

    @Test
    fun noFavouritesMeansNoChange() {
        assertNull(AutoWallpaper.next(emptyList(), "sample"))
        assertEquals("100", AutoWallpaper.next(listOf("100"), "100"))
    }

    @Test
    fun everyUnlockIsDueOnlyOnUnlock() {
        assertTrue(AutoWallpaper.isDue(0, lastMs = 0, nowMs = 1, unlock = true))
        assertFalse(AutoWallpaper.isDue(0, lastMs = 0, nowMs = 10_000_000, unlock = false))
    }

    @Test
    fun timersAreDueOnceTheIntervalHasPassed() {
        val hour = 60 * 60_000L
        assertFalse(AutoWallpaper.isDue(60, lastMs = 0, nowMs = hour - 1, unlock = false))
        assertTrue(AutoWallpaper.isDue(60, lastMs = 0, nowMs = hour, unlock = false))
        assertTrue(AutoWallpaper.isDue(60, lastMs = 0, nowMs = hour, unlock = true))
    }

    @Test
    fun nextChangeTextReadsNaturally() {
        val m = 60_000L
        assertEquals("Next change in 1h 24m", AutoWallpaper.nextChangeText(180, lastMs = 0, nowMs = 96 * m))
        assertEquals("Next change in 5m", AutoWallpaper.nextChangeText(15, lastMs = 0, nowMs = 10 * m))
        assertNull(AutoWallpaper.nextChangeText(0, 0, 0))
        assertEquals("Every unlock", AutoWallpaper.label(0))
        assertEquals("3 h", AutoWallpaper.label(180))
    }
}
