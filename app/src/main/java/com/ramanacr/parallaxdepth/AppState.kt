package com.ramanacr.parallaxdepth

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * The app's state and actions, shared by every screen. The screens only show
 * this state and call these functions; saving to [WallpaperSettings] and
 * updating the live preview happen here.
 */
class AppState(context: Context) {

    private val appContext = context.applicationContext
    val settings = WallpaperSettings(appContext)
    val tilt = TiltSensor(appContext)
    val renderer = ParallaxRenderer(appContext, tilt, settings.layers()).apply { alwaysShowClock = true }
    val depth = DepthEstimator(appContext)
    private val sceneBuilder = SceneBuilder(appContext)
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    var spec by mutableStateOf(settings.clockSpec)
        private set
    var intensity by mutableIntStateOf(settings.intensity)
        private set
    var focus by mutableIntStateOf(settings.focus)
        private set
    var effect by mutableStateOf(settings.effect)
        private set
    var currentScene by mutableStateOf(settings.currentScene)
        private set
    /** Bumped whenever scenes or favourites change, so lists reload. */
    var scenesVersion by mutableIntStateOf(0)
        private set
    /** Text of a running task (building a scene, downloading the model), or null. */
    var busy by mutableStateOf<String?>(null)
        private set

    init {
        settings.applyTo(renderer)
        // Scenes made before 2.0.1 may have black areas behind the subject: refill them once.
        worker.execute { repairScenes() }
    }

    /** Brings saved scenes up to date (worker thread); tells the wallpaper if any changed. */
    private fun repairScenes() {
        val repaired = SceneRepair.run(appContext, depth, settings.use3dDepth)
        if (repaired > 0) main.post {
            // Tell the running wallpaper too (it listens to settings changes).
            settings.prefs.edit().putLong(WallpaperSettings.KEY_SCENES_REPAIRED, System.currentTimeMillis()).apply()
            reload()
        }
    }

    // --- Clock editing ------------------------------------------------------------------

    fun updateSpec(change: (ClockSpec) -> ClockSpec) {
        val next = change(spec)
        if (next == spec) return
        spec = next
        settings.clockSpec = next
        settings.saveSceneSettings()
        settings.applyTo(renderer)
    }

    fun updateEffect(change: (EffectSpec) -> EffectSpec) {
        val next = change(effect)
        if (next == effect) return
        effect = next
        settings.effect = next
        settings.saveSceneSettings()
        settings.applyTo(renderer)
    }

    fun updateFocus(value: Int) {
        focus = value
        settings.focus = value
        settings.saveSceneSettings()
        settings.applyTo(renderer)
    }

    fun updateIntensity(value: Int) {
        intensity = value
        settings.intensity = value
        settings.saveSceneSettings()
        settings.applyTo(renderer)
    }

    /** Back to the default look, keeping where the time and date sit on this picture. */
    fun resetStyle() = updateSpec { cur ->
        ClockSpec().copy(x = cur.x, y = cur.y, dateX = cur.dateX, dateY = cur.dateY, layering = cur.layering)
    }

    // --- Dragging on the preview --------------------------------------------------------

    private enum class Drag { TIME, DATE }
    private var drag: Drag? = null
    private var grabX = 0f
    private var grabY = 0f

    /** Moves whichever of the time and the date is nearer the finger. */
    fun onPreviewTouch(e: MotionEvent, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val fx = e.x / width
        val fy = e.y / height
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val s = spec
                val dateOk = s.dateVisible && s.kind == ClockKind.DIGITAL
                val dTime = abs(fx - s.x) * 0.5f + abs(fy - s.y)
                val dDate = if (dateOk) abs(fx - s.dateX) * 0.5f + abs(fy - s.dateY) else Float.MAX_VALUE
                drag = if (dDate < dTime) Drag.DATE else Drag.TIME
                grabX = fx - (if (drag == Drag.DATE) s.dateX else s.x)
                grabY = fy - (if (drag == Drag.DATE) s.dateY else s.y)
            }
            MotionEvent.ACTION_MOVE -> {
                val nx = (fx - grabX).coerceIn(0f, 1f)
                val ny = (fy - grabY).coerceIn(0f, 1f)
                when (drag) {
                    Drag.TIME -> updateSpec { it.copy(x = nx, y = ny) }
                    Drag.DATE -> updateSpec { it.copy(dateX = nx, dateY = ny) }
                    null -> Unit
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> drag = null
        }
    }

    // --- Scenes -------------------------------------------------------------------------

    /** Re-reads everything after the current scene changed. */
    fun reload() {
        spec = settings.clockSpec
        intensity = settings.intensity
        focus = settings.focus
        effect = settings.effect
        currentScene = settings.currentScene
        scenesVersion++
        settings.applyTo(renderer)
    }

    fun useScene(id: String) {
        settings.switchTo(id)
        reload()
    }

    fun deleteScene(id: String) {
        settings.deleteScene(id)
        reload()
    }

    fun toggleFavourite(id: String) {
        settings.setFavourite(id, id !in settings.favourites)
        scenesVersion++
    }

    /** Builds a scene from a photo, with or without the 3D depth map. [done] gets a message to show, if any. */
    fun buildScene(uri: Uri, screenAspect: Float, done: (String?) -> Unit) {
        busy = "Finding the subject…"
        val estimator = depth.takeIf { settings.use3dDepth && it.isModelReady }
        sceneBuilder.build(uri, screenAspect, estimator) { result ->
            busy = null
            result.onSuccess { scene ->
                settings.useNewScene(scene)
                reload()
                done(scene.note)
            }.onFailure { done("Couldn't open that photo.") }
        }
    }

    /** Downloads the depth model, then calls [then] (with an error message on failure) on the main thread. */
    fun downloadModel(then: (String?) -> Unit) {
        busy = "Downloading 3D model…"
        worker.execute {
            val result = runCatching {
                depth.download { pct -> main.post { busy = "Downloading 3D model… $pct%" } }
            }
            // Redo the depth of saved scenes with the new model.
            if (result.isSuccess) {
                main.post { busy = "Updating 3D of your wallpapers…" }
                runCatching { repairScenes() }
            }
            main.post {
                busy = null
                then(result.exceptionOrNull()?.let { "Model download failed; continuing without 3D depth." })
            }
        }
    }

    fun deleteModel() {
        depth.delete()
        scenesVersion++
    }
}
