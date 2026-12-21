package com.ramanacr.parallaxdepth

import android.content.Context
import android.content.SharedPreferences
import java.io.File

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

    /** Draw the date and time. */
    var showClock: Boolean
        get() = prefs.getBoolean(KEY_SHOW_CLOCK, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_CLOCK, value).apply()

    /** The subject covers the clock (depth effect); off = clock on top of everything. */
    var subjectInFront: Boolean
        get() = prefs.getBoolean(KEY_SUBJECT_IN_FRONT, true)
        set(value) = prefs.edit().putBoolean(KEY_SUBJECT_IN_FRONT, value).apply()

    /** 0 = digital, 1 = airport split-flap board. */
    var clockType: Int
        get() = prefs.getInt(KEY_CLOCK_TYPE, 0)
        set(value) = prefs.edit().putInt(KEY_CLOCK_TYPE, value).apply()

    /** Index into [ClockOverlay.fontOptions]. */
    var clockFont: Int
        get() = prefs.getInt(KEY_CLOCK_FONT, 0)
        set(value) = prefs.edit().putInt(KEY_CLOCK_FONT, value).apply()

    /** Index into [ClockOverlay.COLORS]; 0 = Auto. */
    var clockColor: Int
        get() = prefs.getInt(KEY_CLOCK_COLOR, 0)
        set(value) = prefs.edit().putInt(KEY_CLOCK_COLOR, value).apply()

    /** 0..100: clock height on screen, top to bottom. */
    var clockPosition: Int
        get() = prefs.getInt(KEY_CLOCK_POSITION, baselineToPosition(0.40f))
        set(value) = prefs.edit().putInt(KEY_CLOCK_POSITION, value.coerceIn(0, 100)).apply()

    /** The current picture is bright behind the clock (for Auto colours). */
    var brightBackground: Boolean
        get() = prefs.getBoolean(KEY_BRIGHT, false)
        set(value) = prefs.edit().putBoolean(KEY_BRIGHT, value).apply()

    /** Layer files of the user's own photo, or empty for the built-in sample. */
    var customBack: String
        get() = prefs.getString(KEY_CUSTOM_BACK, "") ?: ""
        private set(value) = prefs.edit().putString(KEY_CUSTOM_BACK, value).apply()

    var customFront: String
        get() = prefs.getString(KEY_CUSTOM_FRONT, "") ?: ""
        private set(value) = prefs.edit().putString(KEY_CUSTOM_FRONT, value).apply()

    val customDepth: String get() = prefs.getString(KEY_CUSTOM_DEPTH, "") ?: ""

    /** Build a per-pixel depth map for chosen photos (needs the downloaded model). */
    var use3dDepth: Boolean
        get() = prefs.getBoolean(KEY_USE_3D, true)
        set(value) = prefs.edit().putBoolean(KEY_USE_3D, value).apply()

    /** 0..100: clock size, 50 = normal. */
    var clockSize: Int
        get() = prefs.getInt(KEY_CLOCK_SIZE, 50)
        set(value) = prefs.edit().putInt(KEY_CLOCK_SIZE, value.coerceIn(0, 100)).apply()

    /** Makes a built [SceneBuilder.Scene] the current wallpaper picture. */
    fun useScene(scene: SceneBuilder.Scene) {
        prefs.edit()
            .putString(KEY_CUSTOM_BACK, scene.backPath)
            .putString(KEY_CUSTOM_FRONT, scene.frontPath ?: "")
            .putString(KEY_CUSTOM_DEPTH, scene.depthPath ?: "")
            .putInt(KEY_CLOCK_POSITION, baselineToPosition(scene.clockBaseline))
            .putBoolean(KEY_BRIGHT, scene.brightBehindClock)
            .putBoolean(KEY_SUBJECT_IN_FRONT, scene.frontPath != null)
            .apply()
    }

    fun useSample() {
        prefs.edit()
            .putString(KEY_CUSTOM_BACK, "")
            .putString(KEY_CUSTOM_FRONT, "")
            .putString(KEY_CUSTOM_DEPTH, "")
            .putInt(KEY_CLOCK_POSITION, baselineToPosition(0.40f))
            .putBoolean(KEY_BRIGHT, false)
            .putBoolean(KEY_SUBJECT_IN_FRONT, true)
            .apply()
    }

    fun layers(): List<Layer> {
        val back = customBack
        if (back.isEmpty() || !File(back).exists()) return ParallaxRenderer.SAMPLE_LAYERS
        val front = customFront
        return buildList {
            val depthMap = customDepth.takeIf { it.isNotEmpty() && File(it).exists() }
            add(Layer(back, 0.0f, isFile = true, depthMapPath = depthMap))
            if (front.isNotEmpty() && File(front).exists()) add(Layer(front, 1.0f, isFile = true))
        }
    }

    fun clockStyle() = ClockStyle(
        visible = showClock,
        onTop = !subjectInFront,
        fontIndex = clockFont,
        colorIndex = clockColor,
        baseline = positionToBaseline(clockPosition),
        brightBackground = brightBackground,
        splitFlap = clockType == 1,
        size = 0.6f + 0.8f * clockSize / 100f,
    )

    /** Pushes the current values into a renderer. */
    fun applyTo(renderer: ParallaxRenderer) {
        renderer.intensity = intensity / 100f
        renderer.smoothing = smoothing / 100f
        renderer.pageScrollEnabled = pageScroll
        renderer.setLayers(layers())
        renderer.setClockStyle(clockStyle())
    }

    companion object {
        private const val FILE = "wallpaper_settings"
        const val KEY_INTENSITY = "intensity"
        const val KEY_SMOOTHING = "smoothing"
        const val KEY_PAGE_SCROLL = "page_scroll"
        const val KEY_SHOW_CLOCK = "show_clock"
        const val KEY_SUBJECT_IN_FRONT = "subject_in_front"
        const val KEY_CLOCK_TYPE = "clock_type"
        const val KEY_CLOCK_FONT = "clock_font"
        const val KEY_CLOCK_COLOR = "clock_color"
        const val KEY_CLOCK_POSITION = "clock_position"
        const val KEY_BRIGHT = "bright_background"
        const val KEY_CUSTOM_BACK = "custom_back"
        const val KEY_CUSTOM_FRONT = "custom_front"
        const val KEY_CUSTOM_DEPTH = "custom_depth"
        const val KEY_USE_3D = "use_3d_depth"
        const val KEY_CLOCK_SIZE = "clock_size"

        private const val SPAN = ClockOverlay.MAX_BASELINE - ClockOverlay.MIN_BASELINE

        fun positionToBaseline(position: Int) = ClockOverlay.MIN_BASELINE + SPAN * position / 100f
        fun baselineToPosition(baseline: Float) =
            ((baseline - ClockOverlay.MIN_BASELINE) / SPAN * 100f).toInt().coerceIn(0, 100)
    }
}
