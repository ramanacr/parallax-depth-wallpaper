package com.ramanacr.parallaxdepth

import android.content.Context
import android.content.SharedPreferences

/**
 * User settings shared by the wallpaper service and the settings screen.
 * Both run in the same process, so a plain SharedPreferences file is enough.
 *
 * Settings that depend on the picture (clock position, size, style, depth
 * intensity…) are kept per scene: switching scenes saves them into the old
 * scene's file and loads the new scene's.
 */
class WallpaperSettings(context: Context) {

    private val appContext = context.applicationContext
    val prefs: SharedPreferences = appContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    val store = SceneStore(appContext)

    // --- Per-scene settings ------------------------------------------------------------

    /** 0..100: how far the layers move. */
    var intensity: Int
        get() = prefs.getInt(KEY_INTENSITY, 60)
        set(value) = prefs.edit().putInt(KEY_INTENSITY, value.coerceIn(0, 100)).apply()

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

    /** 0..100: clock left–right position, 50 = centred. */
    var clockX: Int
        get() = prefs.getInt(KEY_CLOCK_X, 50)
        set(value) = prefs.edit().putInt(KEY_CLOCK_X, value.coerceIn(0, 100)).apply()

    /** 0..100: clock size, 50 = normal. */
    var clockSize: Int
        get() = prefs.getInt(KEY_CLOCK_SIZE, 50)
        set(value) = prefs.edit().putInt(KEY_CLOCK_SIZE, value.coerceIn(0, 100)).apply()

    /** The picture is bright behind the clock (for Auto colours). Set by the scene builder. */
    val brightBackground: Boolean get() = prefs.getBoolean(KEY_BRIGHT, false)

    // --- Global settings ---------------------------------------------------------------

    /** 0..100: higher = slower, softer motion. */
    var smoothing: Int
        get() = prefs.getInt(KEY_SMOOTHING, 75)
        set(value) = prefs.edit().putInt(KEY_SMOOTHING, value.coerceIn(0, 100)).apply()

    /** Pan the scene sideways when swiping between home screen pages. */
    var pageScroll: Boolean
        get() = prefs.getBoolean(KEY_PAGE_SCROLL, true)
        set(value) = prefs.edit().putBoolean(KEY_PAGE_SCROLL, value).apply()

    /** Build a per-pixel depth map for chosen photos (needs the downloaded model). */
    var use3dDepth: Boolean
        get() = prefs.getBoolean(KEY_USE_3D, true)
        set(value) = prefs.edit().putBoolean(KEY_USE_3D, value).apply()

    /** Where the clock shows: see [CLOCK_HOME_ONLY] etc. Android draws its own lock-screen clock. */
    var clockWhere: Int
        get() = prefs.getInt(KEY_CLOCK_WHERE, CLOCK_HOME_ONLY)
        set(value) = prefs.edit().putInt(KEY_CLOCK_WHERE, value).apply()

    /** Gentle zoom-in of the scene when the phone is unlocked. */
    var unlockZoom: Boolean
        get() = prefs.getBoolean(KEY_UNLOCK_ZOOM, true)
        set(value) = prefs.edit().putBoolean(KEY_UNLOCK_ZOOM, value).apply()

    /** See [FPS_AUTO] etc. */
    var frameRate: Int
        get() = prefs.getInt(KEY_FRAME_RATE, FPS_AUTO)
        set(value) = prefs.edit().putInt(KEY_FRAME_RATE, value).apply()

    // --- Scenes ------------------------------------------------------------------------

    val currentScene: String
        get() = prefs.getString(KEY_SCENE, SceneStore.SAMPLE)?.takeIf { store.get(it) != null } ?: SceneStore.SAMPLE

    /** Makes a newly built scene current, starting from the values the builder picked. */
    fun useNewScene(scene: SceneBuilder.Scene) {
        sceneFile(scene.id).edit()
            .putInt(KEY_CLOCK_POSITION, baselineToPosition(scene.clockBaseline))
            .putInt(KEY_CLOCK_X, 50)
            .putBoolean(KEY_BRIGHT, scene.brightBehindClock)
            .putBoolean(KEY_SUBJECT_IN_FRONT, scene.hasSubject)
            // Keep the look the user already chose for the clock.
            .putInt(KEY_CLOCK_TYPE, clockType)
            .putInt(KEY_CLOCK_FONT, clockFont)
            .putInt(KEY_CLOCK_COLOR, clockColor)
            .putInt(KEY_CLOCK_SIZE, clockSize)
            .putInt(KEY_INTENSITY, intensity)
            .putBoolean(KEY_SHOW_CLOCK, showClock)
            .commit()
        switchTo(scene.id)
    }

    /** Saves the current scene's settings and loads [id]'s. */
    fun switchTo(id: String) {
        saveSceneSettings()
        val from = sceneFile(id).all
        val edit = prefs.edit()
        for (key in PER_SCENE_KEYS) {
            when (val v = from[key]) {
                is Int -> edit.putInt(key, v)
                is Boolean -> edit.putBoolean(key, v)
                null -> if (key in SCENE_DEFAULTS_RESET) edit.remove(key)
            }
        }
        edit.putString(KEY_SCENE, id).commit()
    }

    /** Copies the per-scene values into the current scene's own file. */
    fun saveSceneSettings() {
        val now = prefs.all
        val to = sceneFile(currentScene).edit()
        for (key in PER_SCENE_KEYS) {
            when (val v = now[key]) {
                is Int -> to.putInt(key, v)
                is Boolean -> to.putBoolean(key, v)
            }
        }
        to.apply()
    }

    fun deleteScene(id: String) {
        if (id == SceneStore.SAMPLE) return
        if (id == currentScene) switchTo(SceneStore.SAMPLE)
        store.delete(id)
        appContext.deleteSharedPreferences(sceneFileName(id))
    }

    private fun sceneFileName(id: String) = "scene_$id"
    private fun sceneFile(id: String) = appContext.getSharedPreferences(sceneFileName(id), Context.MODE_PRIVATE)

    fun layers(): List<Layer> = store.layers(currentScene)

    fun clockStyle() = ClockStyle(
        visible = showClock,
        onTop = !subjectInFront,
        fontIndex = clockFont,
        colorIndex = clockColor,
        baseline = positionToBaseline(clockPosition),
        brightBackground = brightBackground,
        splitFlap = clockType == 1,
        size = 0.6f + 0.8f * clockSize / 100f,
        centerX = clockX / 100f,
    )

    /** Pushes the current values into a renderer. */
    fun applyTo(renderer: ParallaxRenderer) {
        renderer.intensity = intensity / 100f
        renderer.smoothing = smoothing / 100f
        renderer.pageScrollEnabled = pageScroll
        renderer.unlockZoomEnabled = unlockZoom
        renderer.clockWhere = clockWhere
        renderer.setLayers(layers())
        renderer.setClockStyle(clockStyle())
        renderer.invalidate()
    }

    /** Frames per second to draw at, given the setting and battery saver. */
    fun maxFps(powerSave: Boolean): Int = when (frameRate) {
        FPS_60 -> 60
        FPS_30 -> 30
        else -> if (powerSave) 30 else 60
    }

    companion object {
        private const val FILE = "wallpaper_settings"
        const val KEY_SCENE = "scene"
        const val KEY_INTENSITY = "intensity"
        const val KEY_SMOOTHING = "smoothing"
        const val KEY_PAGE_SCROLL = "page_scroll"
        const val KEY_SHOW_CLOCK = "show_clock"
        const val KEY_SUBJECT_IN_FRONT = "subject_in_front"
        const val KEY_CLOCK_TYPE = "clock_type"
        const val KEY_CLOCK_FONT = "clock_font"
        const val KEY_CLOCK_COLOR = "clock_color"
        const val KEY_CLOCK_POSITION = "clock_position"
        const val KEY_CLOCK_SIZE = "clock_size"
        const val KEY_CLOCK_X = "clock_x"
        const val KEY_BRIGHT = "bright_background"
        const val KEY_USE_3D = "use_3d_depth"
        const val KEY_CLOCK_WHERE = "clock_where"
        const val KEY_UNLOCK_ZOOM = "unlock_zoom"
        const val KEY_FRAME_RATE = "frame_rate"

        const val CLOCK_EVERYWHERE = 0
        const val CLOCK_HOME_ONLY = 1
        const val CLOCK_LOCK_ONLY = 2

        const val FPS_AUTO = 0
        const val FPS_60 = 1
        const val FPS_30 = 2

        private val PER_SCENE_KEYS = listOf(
            KEY_INTENSITY, KEY_SHOW_CLOCK, KEY_SUBJECT_IN_FRONT, KEY_CLOCK_TYPE, KEY_CLOCK_FONT,
            KEY_CLOCK_COLOR, KEY_CLOCK_POSITION, KEY_CLOCK_X, KEY_CLOCK_SIZE, KEY_BRIGHT,
        )

        /** Picture-specific values that fall back to defaults when a scene has none saved. */
        private val SCENE_DEFAULTS_RESET = setOf(KEY_CLOCK_POSITION, KEY_BRIGHT, KEY_SUBJECT_IN_FRONT)

        private const val SPAN = ClockOverlay.MAX_BASELINE - ClockOverlay.MIN_BASELINE

        fun positionToBaseline(position: Int) = ClockOverlay.MIN_BASELINE + SPAN * position / 100f
        fun baselineToPosition(baseline: Float) =
            ((baseline - ClockOverlay.MIN_BASELINE) / SPAN * 100f).toInt().coerceIn(0, 100)
    }
}
