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

    /**
     * 0..100: the pivot (point of view) depth that stays still while tilting, 0 = farthest,
     * 100 = nearest. Nearer layers move one way, farther ones the other.
     */
    var focus: Int
        get() = prefs.getInt(KEY_FOCUS, DEFAULT_FOCUS)
        set(value) = prefs.edit().putInt(KEY_FOCUS, value.coerceIn(0, 100)).apply()

    /** The current scene's live effect (snow, rain, fireflies…). */
    var effect: EffectSpec
        get() = EffectSpec.fromJson(prefs.getString(KEY_EFFECT, null))
        set(value) = prefs.edit().putString(KEY_EFFECT, value.toJson()).apply()

    /**
     * Everything the Studio edits about the clock and date, for the current scene.
     * Scenes saved by 1.0.0 have separate keys instead; they are converted on read.
     */
    var clockSpec: ClockSpec
        get() {
            prefs.getString(KEY_CLOCK_SPEC, null)?.let { return ClockSpec.fromJson(it) }
            val all = prefs.all
            return if (LegacyClock.hasLegacyKeys(all)) LegacyClock.toSpec(all) else ClockSpec()
        }
        set(value) = prefs.edit().putString(KEY_CLOCK_SPEC, value.toJson()).apply()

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

    /** 0 = follow the phone, 1 = 12-hour, 2 = 24-hour. */
    var hourMode: Int
        get() = prefs.getInt(KEY_HOUR_MODE, 0)
        set(value) = prefs.edit().putInt(KEY_HOUR_MODE, value).apply()

    var leadingZero: Boolean
        get() = prefs.getBoolean(KEY_LEADING_ZERO, true)
        set(value) = prefs.edit().putBoolean(KEY_LEADING_ZERO, value).apply()

    fun timeOptions() = TimeOptions(hourMode, leadingZero)

    /** See [FPS_AUTO] etc. */
    var frameRate: Int
        get() = prefs.getInt(KEY_FRAME_RATE, FPS_AUTO)
        set(value) = prefs.edit().putInt(KEY_FRAME_RATE, value).apply()

    // --- Favourites and auto wallpaper --------------------------------------------------

    /** Scene ids marked as favourites in the Library. */
    val favourites: Set<String>
        get() = prefs.getStringSet(KEY_FAVOURITES, emptySet()).orEmpty()

    fun setFavourite(id: String, on: Boolean) {
        val next = favourites.toMutableSet().apply { if (on) add(id) else remove(id) }
        prefs.edit().putStringSet(KEY_FAVOURITES, next).apply()
    }

    /** Change to the next favourite on a timer or on unlock. */
    var autoWallpaper: Boolean
        get() = prefs.getBoolean(KEY_AUTO, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTO, value).putLong(KEY_AUTO_LAST, System.currentTimeMillis()).apply()

    /** Minutes between changes; 0 = every unlock. See [AutoWallpaper.INTERVALS]. */
    var autoInterval: Int
        get() = prefs.getInt(KEY_AUTO_INTERVAL, 60)
        set(value) = prefs.edit().putInt(KEY_AUTO_INTERVAL, value).putLong(KEY_AUTO_LAST, System.currentTimeMillis()).apply()

    val autoLastChange: Long get() = prefs.getLong(KEY_AUTO_LAST, 0L)

    /** When the phone was last seen locked (screen off or lock screen showing). */
    val autoLockedAt: Long get() = prefs.getLong(KEY_AUTO_LOCKED_AT, 0L)

    /**
     * Notes that the phone is locked, so the next unlock counts. Written once per
     * lock (not on every check), and shared by the home and lock-screen copies.
     */
    fun noteLocked(nowMs: Long) {
        if (autoWallpaper && autoLockedAt <= autoLastChange) prefs.edit().putLong(KEY_AUTO_LOCKED_AT, nowMs).apply()
    }

    /** Favourites that still exist. */
    fun liveFavourites(): List<String> = favourites.filter { store.get(it) != null }

    /**
     * Switches to the next favourite if auto wallpaper is on and it's time.
     * Called by the wallpaper whenever it checks the lock state; [unlocked] is
     * true when the phone is on and not locked. "Every unlock" changes once per
     * lock-unlock, however many times (and by however many copies) it is asked.
     * Returns true when the scene changed.
     */
    fun maybeAutoRotate(nowMs: Long, unlocked: Boolean): Boolean {
        if (!autoWallpaper) return false
        if (!AutoWallpaper.isDue(autoInterval, autoLastChange, nowMs, unlocked, autoLockedAt)) return false
        prefs.edit().putLong(KEY_AUTO_LAST, nowMs).commit()
        val next = AutoWallpaper.next(liveFavourites(), currentScene) ?: return false
        if (next == currentScene) return false
        switchTo(next)
        return true
    }

    // --- Scenes ------------------------------------------------------------------------

    val currentScene: String
        get() = prefs.getString(KEY_SCENE, SceneStore.SAMPLE)?.takeIf { store.get(it) != null } ?: SceneStore.SAMPLE

    /** Makes a newly built scene current, starting from the values the builder picked. */
    fun useNewScene(scene: SceneBuilder.Scene) {
        val cur = clockSpec
        val y = (scene.clockBaseline - cur.size / 2f).coerceIn(0.08f, 0.9f)
        val spec = cur.copy(
            x = 0.5f,
            y = y,
            dateX = 0.5f,
            dateY = (y - cur.size / 2f - 0.04f).coerceAtLeast(0.04f),
            // No subject found: nothing can cover the clock, so draw it on top.
            layering = when {
                !scene.hasSubject -> Layering.ON_TOP
                cur.layering == Layering.ON_TOP -> Layering.STANDARD
                else -> cur.layering
            },
        )
        sceneFile(scene.id).edit()
            .putString(KEY_CLOCK_SPEC, spec.toJson())
            .putBoolean(KEY_BRIGHT, scene.brightBehindClock)
            .putInt(KEY_INTENSITY, intensity)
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
                is String -> edit.putString(key, v)
                // Nothing saved for this scene: fall back to defaults (but keep the depth intensity).
                null -> if (key != KEY_INTENSITY) edit.remove(key)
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
                is String -> to.putString(key, v)
            }
        }
        to.apply()
    }

    fun deleteScene(id: String) {
        if (id == SceneStore.SAMPLE) return
        if (id == currentScene) switchTo(SceneStore.SAMPLE)
        setFavourite(id, false)
        store.delete(id)
        appContext.deleteSharedPreferences(sceneFileName(id))
    }

    private fun sceneFileName(id: String) = "scene_$id"
    private fun sceneFile(id: String) = appContext.getSharedPreferences(sceneFileName(id), Context.MODE_PRIVATE)

    fun layers(): List<Layer> = store.layers(currentScene)


    /** Pushes the current values into a renderer. */
    fun applyTo(renderer: ParallaxRenderer) {
        renderer.intensity = intensity / 100f
        renderer.focus = focus / 100f
        renderer.setEffect(effect)
        renderer.smoothing = smoothing / 100f
        renderer.pageScrollEnabled = pageScroll
        renderer.unlockZoomEnabled = unlockZoom
        renderer.clockWhere = clockWhere
        renderer.setLayers(layers())
        renderer.setClock(clockSpec, timeOptions())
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
        const val KEY_FOCUS = "focus"
        const val KEY_EFFECT = "effect"
        const val DEFAULT_FOCUS = 40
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
        const val KEY_CLOCK_SPEC = "clock_spec"
        const val KEY_FAVOURITES = "favourites"
        const val KEY_SCENES_REPAIRED = "scenes_repaired"
        const val KEY_AUTO = "auto_wallpaper"
        const val KEY_AUTO_INTERVAL = "auto_interval"
        const val KEY_AUTO_LAST = "auto_last_change"
        const val KEY_AUTO_LOCKED_AT = "auto_locked_at"
        const val KEY_HOUR_MODE = "hour_mode"
        const val KEY_LEADING_ZERO = "leading_zero"

        const val CLOCK_EVERYWHERE = 0
        const val CLOCK_HOME_ONLY = 1
        const val CLOCK_LOCK_ONLY = 2

        const val FPS_AUTO = 0
        const val FPS_60 = 1
        const val FPS_30 = 2

        /** Saved per scene. The 1.0.0 clock keys are listed so old scenes still convert. */
        private val PER_SCENE_KEYS = listOf(
            KEY_INTENSITY, KEY_FOCUS, KEY_EFFECT, KEY_CLOCK_SPEC, KEY_BRIGHT,
            KEY_SHOW_CLOCK, KEY_SUBJECT_IN_FRONT, KEY_CLOCK_TYPE, KEY_CLOCK_FONT, KEY_CLOCK_COLOR,
            KEY_CLOCK_POSITION, KEY_CLOCK_X, KEY_CLOCK_SIZE,
        )

        private const val MIN_BASELINE = 0.22f
        private const val MAX_BASELINE = 0.70f
        private const val SPAN = MAX_BASELINE - MIN_BASELINE

        fun positionToBaseline(position: Int) = MIN_BASELINE + SPAN * position / 100f
        fun baselineToPosition(baseline: Float) =
            ((baseline - MIN_BASELINE) / SPAN * 100f).toInt().coerceIn(0, 100)
    }
}

/** Pure rules for auto wallpaper, kept apart so they can be unit-tested. */
object AutoWallpaper {

    /** Interval choices in minutes; 0 = every unlock. */
    val INTERVALS = listOf(0, 15, 60, 180, 360, 720, 1440)

    fun label(minutes: Int) = when {
        minutes == 0 -> "Every unlock"
        minutes < 60 -> "$minutes min"
        else -> "${minutes / 60} h"
    }

    /**
     * Interval 0: due when unlocked after having been locked since the last change.
     * Timers: due once the interval has passed (shown the next time the wallpaper is seen).
     */
    fun isDue(intervalMin: Int, lastMs: Long, nowMs: Long, unlocked: Boolean, lockedAtMs: Long): Boolean =
        if (intervalMin == 0) unlocked && lockedAtMs > lastMs else nowMs - lastMs >= intervalMin * 60_000L

    /** The favourite after [current] (in a stable order, wrapping round), or null if there are none. */
    fun next(favourites: List<String>, current: String): String? {
        if (favourites.isEmpty()) return null
        val sorted = favourites.sorted()
        val i = sorted.indexOf(current)
        return sorted[(i + 1) % sorted.size] // i == -1 starts at the first
    }

    /** "Next change in 1h 24m", or null when not on a timer. */
    fun nextChangeText(intervalMin: Int, lastMs: Long, nowMs: Long): String? {
        if (intervalMin == 0) return null
        val left = ((lastMs + intervalMin * 60_000L - nowMs) / 60_000L).coerceAtLeast(0)
        return if (left >= 60) "Next change in ${left / 60}h ${left % 60}m" else "Next change in ${left}m"
    }
}
