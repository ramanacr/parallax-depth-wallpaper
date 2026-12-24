package com.ramanacr.parallaxdepth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockSpecTest {

    private val custom = ClockSpec(
        visible = false, kind = ClockKind.SPLIT_FLAP, size = 0.21f, x = 0.3f, y = 0.44f,
        format = TimeFormat.COLON_SS, layering = Layering.HOURS_FORWARD, font = "asset:SixCaps.ttf",
        letterSpacing = -0.05f, lineSpacing = 0.85f, autoColor = false, color = 0xFF077D4B.toInt(), secondaryColor = 0xFF010205.toInt(),
        gradient = true, gradientAngle = 135f, gradientScale = 1.7f, gradientOffset = -0.25f,
        opacity = 0.8f, atmosphere = true, atmosphereOpacity = 0.94f, atmosphereAmount = 1f, atmosphereLuma = 1.8f,
        edge = true, edgeWidth = 10f, edgeGlow = 3f, edgeLuma = 3f,
        shadow = true, shadowX = -4f, shadowY = 9f, shadowBlur = 20f, shadowColor = 0xFF112233.toInt(), shadowOpacity = 0.5f,
        stroke = true, strokeWidth = 2.5f, strokeColor = 0xFFFFFF00.toInt(), strokeTarget = StrokeTarget.MINUTES,
        fillAndStroke = false,
        rotation = -12f, stretch = 1.4f, skewX = 0.2f, skewY = -0.1f, bottomSkew = 0.15f, leftSkew = -0.05f,
        dateVisible = false, dateStyle = DateStyle.DMY, dateFont = "asset:Orbitron.ttf", dateSize = 0.034f,
        dateX = 0.51f, dateY = 0.14f, dateRotation = 7f, dateAutoColor = false, dateColor = 0xFF010205.toInt(),
        dateAllCaps = false,
    )

    @Test
    fun jsonRoundTripKeepsEveryField() {
        assertEquals(custom, ClockSpec.fromJson(custom.toJson()))
    }

    @Test
    fun defaultsRoundTrip() {
        assertEquals(ClockSpec(), ClockSpec.fromJson(ClockSpec().toJson()))
    }

    @Test
    fun missingOrBrokenJsonGivesDefaults() {
        assertEquals(ClockSpec(), ClockSpec.fromJson(null))
        assertEquals(ClockSpec(), ClockSpec.fromJson(""))
        assertEquals(ClockSpec(), ClockSpec.fromJson("{not json"))
    }

    @Test
    fun unknownEnumNamesFallBack() {
        val spec = ClockSpec.fromJson("""{"format":"NOPE","layering":"???","kind":"X","size":0.2}""")
        assertEquals(TimeFormat.HHMM, spec.format)
        assertEquals(Layering.STANDARD, spec.layering)
        assertEquals(ClockKind.DIGITAL, spec.kind)
        assertEquals(0.2f, spec.size, 1e-6f)
    }

    @Test
    fun clearedSecondaryColourStaysCleared() {
        assertNull(ClockSpec.fromJson(custom.copy(secondaryColor = null).toJson()).secondaryColor)
    }

    // --- Time text ---

    @Test
    fun hoursFollow12And24HourRules() {
        assertEquals("00", TimeText.hours(0, is24 = true, leadingZero = true))
        assertEquals("12", TimeText.hours(0, is24 = false, leadingZero = true))
        assertEquals("09", TimeText.hours(21, is24 = false, leadingZero = true))
        assertEquals("9", TimeText.hours(21, is24 = false, leadingZero = false))
        assertEquals("21", TimeText.hours(21, is24 = true, leadingZero = false))
        assertEquals("12", TimeText.hours(12, is24 = false, leadingZero = true))
    }

    @Test
    fun everyFormatBuildsTheRightText() {
        val expected = mapOf(
            TimeFormat.HHMM to listOf("0931"),
            TimeFormat.COLON to listOf("09:31"),
            TimeFormat.DOT to listOf("09.31"),
            TimeFormat.SPACE to listOf("09 31"),
            TimeFormat.SLASH to listOf("09/31"),
            TimeFormat.COLON_SS to listOf("09:31:07"),
            TimeFormat.SLASH_SS to listOf("09/31/07"),
            TimeFormat.STACKED to listOf("09", "31"),
            TimeFormat.STACKED_SS to listOf("09", "31", "07"),
        )
        for (format in TimeFormat.values()) {
            val lines = TimeText.lines(format, "09", "31", "07").map { line -> line.joinToString("") { it.text } }
            assertEquals(format.name, expected[format], lines)
        }
    }

    @Test
    fun layeringPutsTheRightDigitsInFront() {
        assertTrue(TimeText.inFront(Layering.HOURS_FORWARD, TimeRole.HOURS))
        assertFalse(TimeText.inFront(Layering.HOURS_FORWARD, TimeRole.MINUTES))
        assertTrue(TimeText.inFront(Layering.MINUTES_FORWARD, TimeRole.MINUTES))
        assertFalse(TimeText.inFront(Layering.MINUTES_FORWARD, TimeRole.SEPARATOR))
        assertFalse(TimeText.inFront(Layering.STANDARD, TimeRole.HOURS))
        assertTrue(TimeText.inFront(Layering.ON_TOP, TimeRole.SEPARATOR))
    }

    // --- Migration from 1.0.0 ---

    @Test
    fun legacySplitFlapAndPresetColoursConvert() {
        val spec = LegacyClock.toSpec(
            mapOf(
                "clock_type" to 1, "clock_font" to 4, "clock_color" to 3, "clock_position" to 50,
                "clock_x" to 30, "clock_size" to 50, "show_clock" to true, "subject_in_front" to false,
            )
        )
        assertEquals(ClockKind.SPLIT_FLAP, spec.kind)
        assertEquals("sys:mono", spec.font)
        assertFalse(spec.autoColor)
        assertEquals(0xFF0B8048.toInt(), spec.color)
        assertEquals(0xFF000000.toInt(), spec.secondaryColor)
        assertEquals(Layering.ON_TOP, spec.layering)
        assertEquals(0.30f, spec.x, 1e-6f)
        // Baseline 46 % minus half of a 16 % digit.
        assertEquals(0.46f - 0.08f, spec.y, 1e-4f)
        assertTrue(spec.dateY < spec.y)
    }

    @Test
    fun legacyAutoColourAndHiddenClockConvert() {
        val spec = LegacyClock.toSpec(mapOf("clock_color" to 0, "show_clock" to false, "clock_size" to 100))
        assertTrue(spec.autoColor)
        assertFalse(spec.visible)
        assertFalse(spec.dateVisible)
        assertEquals(0.16f * 1.4f, spec.size, 1e-5f)
        assertTrue(LegacyClock.hasLegacyKeys(mapOf("clock_size" to 100)))
        assertFalse(LegacyClock.hasLegacyKeys(mapOf("intensity" to 60)))
    }
}
