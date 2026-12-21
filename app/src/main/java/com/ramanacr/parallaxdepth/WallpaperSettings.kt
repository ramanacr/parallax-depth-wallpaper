package com.ramanacr.parallaxdepth

import android.content.Context
import android.content.SharedPreferences

/**
 * User settings shared by the wallpaper service and the settings screen.
 * Both run in the same process, so a plain SharedPreferences file is enough.
 */
class WallpaperSettings(context: Context) {

    val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** 0..100: how far the layers move. */
    var intensity: Int
        get() = prefs.getInt(KEY_INTENSITY, 60)
        set(value) = prefs.edit().putInt(KEY_INTENSITY, value.coerceIn(0, 100)).apply()

    /** 0..100: higher = slower, softer motion. */
    var smoothing: Int
        get() = prefs.getInt(KEY_SMOOTHING, 75)
        set(value) = prefs.edit().putInt(KEY_SMOOTHING, value.coerceIn(0, 100)).apply()

    /** Pan the scene sideways when swiping between home screen pages. */
    var pageScroll: Boolean
        get() = prefs.getBoolean(KEY_PAGE_SCROLL, true)
        set(value) = prefs.edit().putBoolean(KEY_PAGE_SCROLL, value).apply()

    /** Draw the date and time between the layers. */
    var showClock: Boolean
        get() = prefs.getBoolean(KEY_SHOW_CLOCK, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_CLOCK, value).apply()

    /** Index into [ClockOverlay.fontOptions]. */
    var clockFont: Int
        get() = prefs.getInt(KEY_CLOCK_FONT, 0)
        set(value) = prefs.edit().putInt(KEY_CLOCK_FONT, value).apply()

    /** Index into [ClockOverlay.COLORS]. */
    var clockColor: Int
        get() = prefs.getInt(KEY_CLOCK_COLOR, 3)
        set(value) = prefs.edit().putInt(KEY_CLOCK_COLOR, value).apply()

    /** Pushes the current values into a renderer. */
    fun applyTo(renderer: ParallaxRenderer) {
        renderer.intensity = intensity / 100f
        renderer.smoothing = smoothing / 100f
        renderer.pageScrollEnabled = pageScroll
        renderer.setClockStyle(showClock, clockFont, clockColor)
    }

    companion object {
        private const val FILE = "wallpaper_settings"
        const val KEY_INTENSITY = "intensity"
        const val KEY_SMOOTHING = "smoothing"
        const val KEY_PAGE_SCROLL = "page_scroll"
        const val KEY_SHOW_CLOCK = "show_clock"
        const val KEY_CLOCK_FONT = "clock_font"
        const val KEY_CLOCK_COLOR = "clock_color"
    }
}
