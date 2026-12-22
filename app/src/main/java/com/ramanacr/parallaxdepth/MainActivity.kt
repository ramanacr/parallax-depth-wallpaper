package com.ramanacr.parallaxdepth

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.MediaStore
import android.view.MotionEvent
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

/** Settings screen with a live preview, photo picker, gallery and a button to apply the wallpaper. */
class MainActivity : Activity() {

    private lateinit var preview: GLSurfaceView
    private lateinit var tilt: TiltSensor
    private lateinit var renderer: ParallaxRenderer
    private lateinit var driver: FrameDriver
    private lateinit var settings: WallpaperSettings
    private lateinit var sceneBuilder: SceneBuilder
    private lateinit var depthEstimator: DepthEstimator
    private val downloader = Executors.newSingleThreadExecutor()

    private lateinit var chooseButton: Button

    /** Re-reads every control from the settings (after switching scenes). */
    private val refreshers = mutableListOf<() -> Unit>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        settings = WallpaperSettings(this)
        sceneBuilder = SceneBuilder(this)
        depthEstimator = DepthEstimator(this)
        tilt = TiltSensor(this)
        renderer = ParallaxRenderer(this, tilt, settings.layers()).apply { alwaysShowClock = true }
        settings.applyTo(renderer)

        preview = findViewById<GLSurfaceView>(R.id.preview).apply {
            setEGLContextClientVersion(2)
            preserveEGLContextOnPause = true
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        }
        driver = FrameDriver(renderer::wantsFrame) { preview.requestRender() }

        if (!tilt.isAvailable) {
            findViewById<TextView>(R.id.sensorWarning).visibility = View.VISIBLE
        }

        chooseButton = findViewById(R.id.choosePhoto)
        chooseButton.setOnClickListener { pickPhoto() }
        findViewById<Button>(R.id.openGallery).setOnClickListener {
            settings.saveSceneSettings()
            startActivity(Intent(this, GalleryActivity::class.java))
        }
        bindSwitch(R.id.use3d, { settings.use3dDepth }) { settings.use3dDepth = it }

        // Per-scene
        bindSeekBar(R.id.intensity, { settings.intensity }) { settings.intensity = it }
        val clockOptions = findViewById<View>(R.id.clockOptions)
        bindSwitch(R.id.showClock, { settings.showClock }) { settings.showClock = it }
        refreshers += { clockOptions.visibility = if (settings.showClock) View.VISIBLE else View.GONE }
        bindSwitch(R.id.subjectInFront, { settings.subjectInFront }) { settings.subjectInFront = it }
        bindSeekBar(R.id.clockPosition, { settings.clockPosition }) { settings.clockPosition = it }
        bindSeekBar(R.id.clockX, { settings.clockX }) { settings.clockX = it }
        bindSeekBar(R.id.clockSize, { settings.clockSize }) { settings.clockSize = it }
        val fontSpinner = bindSpinner(
            R.id.clockFont, FontCatalog.all(this).map { "Font: ${it.label}" }, { settings.clockFont },
        ) { settings.clockFont = it }
        val colorSpinner = bindSpinner(
            R.id.clockColor, listOf("Auto colours", "White", "Black", "Green + black", "Amber + white", "Sky + white"), { settings.clockColor },
        ) { settings.clockColor = it }
        bindSpinner(
            R.id.clockType, listOf("Style: Digital", "Style: Split-flap"), { settings.clockType },
        ) { settings.clockType = it }
        // The split-flap board has its own fixed look, so font and colours don't apply.
        refreshers += {
            val digital = settings.clockType == 0
            fontSpinner.isEnabled = digital
            colorSpinner.isEnabled = digital
        }
        enableClockDrag()

        // Lock screen, battery and motion (all pictures)
        bindSpinner(
            R.id.clockWhere,
            listOf("Clock on: home and lock screen", "Clock on: home screen only", "Clock on: lock screen only"),
            { settings.clockWhere },
        ) { settings.clockWhere = it }
        bindSwitch(R.id.unlockZoom, { settings.unlockZoom }) { settings.unlockZoom = it }
        bindSpinner(
            R.id.frameRate,
            listOf("Frame rate: auto (30 on battery saver)", "Frame rate: 60 fps", "Frame rate: 30 fps"),
            { settings.frameRate },
        ) { settings.frameRate = it }
        bindSeekBar(R.id.smoothing, { settings.smoothing }) { settings.smoothing = it }
        bindSwitch(R.id.pageScroll, { settings.pageScroll }) { settings.pageScroll = it }

        findViewById<Button>(R.id.setWallpaper).setOnClickListener { openWallpaperPicker() }
        findViewById<TextView>(R.id.privacyLink).setOnClickListener {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_URL))) }
        }

        refreshAll()
    }

    /** Saves a change for the current picture and shows it in the preview. */
    private fun changed() {
        settings.saveSceneSettings()
        settings.applyTo(renderer)
        refreshers.forEach { it() }
    }

    private fun refreshAll() {
        refreshers.forEach { it() }
        settings.applyTo(renderer)
    }

    // --- Photo picking ---------------------------------------------------------------

    private fun pickPhoto() {
        val intent = if (Build.VERSION.SDK_INT >= 33) {
            Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*")
        } else {
            Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_PHOTO)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "No photo picker on this device", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != REQUEST_PHOTO || resultCode != RESULT_OK || uri == null) return

        when {
            !settings.use3dDepth || depthEstimator.isModelReady -> buildScene(uri)
            else -> AlertDialog.Builder(this)
                .setTitle("Download 3D depth model?")
                .setMessage(
                    "For full 3D, the app needs a depth model (MiDaS, 66 MB, downloaded once from GitHub). " +
                        "Without it, your photo still gets the subject-in-front effect."
                )
                .setPositiveButton("Download") { _, _ -> downloadModelThenBuild(uri) }
                .setNegativeButton("Not now") { _, _ -> buildScene(uri) }
                .show()
        }
    }

    private fun downloadModelThenBuild(uri: Uri) {
        chooseButton.isEnabled = false
        downloader.execute {
            val result = runCatching {
                depthEstimator.download { pct ->
                    runOnUiThread { chooseButton.text = "Downloading model… $pct%" }
                }
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                result.onFailure {
                    Toast.makeText(this, "Model download failed; using the photo without 3D depth.", Toast.LENGTH_LONG).show()
                }
                buildScene(uri)
            }
        }
    }

    private fun buildScene(uri: Uri) {
        setBusy(true)
        val metrics = resources.displayMetrics
        val aspect = minOf(metrics.widthPixels, metrics.heightPixels).toFloat() /
            maxOf(metrics.widthPixels, metrics.heightPixels)
        val depth = depthEstimator.takeIf { settings.use3dDepth && it.isModelReady }
        sceneBuilder.build(uri, aspect, depth) { result ->
            if (isDestroyed) return@build
            setBusy(false)
            result.onSuccess { scene ->
                settings.useNewScene(scene)
                refreshAll()
                scene.note?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
            }.onFailure {
                Toast.makeText(this, "Couldn't open that photo", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun setBusy(busy: Boolean) {
        chooseButton.isEnabled = !busy
        chooseButton.setText(if (busy) R.string.working else R.string.choose_photo)
    }

    // --- Control helpers -------------------------------------------------------------

    /** Dragging on the preview moves the clock, up–down and left–right. */
    @SuppressLint("ClickableViewAccessibility")
    private fun enableClockDrag() {
        preview.setOnTouchListener { view, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_MOVE) {
                val baseline = event.y / view.height.coerceAtLeast(1)
                settings.clockPosition = WallpaperSettings.baselineToPosition(baseline)
                settings.clockX = (event.x / view.width.coerceAtLeast(1) * 100f).toInt()
                changed()
            }
            true
        }
    }

    private fun bindSeekBar(id: Int, read: () -> Int, save: (Int) -> Unit) {
        val bar = findViewById<SeekBar>(id)
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                if (fromUser) { save(value); changed() }
            }
            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
        refreshers += { if (bar.progress != read()) bar.progress = read() }
    }

    private fun bindSwitch(id: Int, read: () -> Boolean, save: (Boolean) -> Unit) {
        val sw = findViewById<Switch>(id)
        sw.isChecked = read()
        sw.setOnCheckedChangeListener { _, checked ->
            if (checked != read()) { save(checked); changed() }
        }
        refreshers += { if (sw.isChecked != read()) sw.isChecked = read() }
    }

    private fun bindSpinner(id: Int, labels: List<String>, read: () -> Int, save: (Int) -> Unit): Spinner {
        val spinner = findViewById<Spinner>(id)
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, labels)
        spinner.setSelection(read().coerceIn(labels.indices), false)
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>, view: View?, position: Int, rowId: Long) {
                if (position != read()) { save(position); changed() }
            }
            override fun onNothingSelected(parent: AdapterView<*>) = Unit
        }
        refreshers += {
            val want = read().coerceIn(labels.indices)
            if (spinner.selectedItemPosition != want) spinner.setSelection(want, false)
        }
        return spinner
    }

    /** Opens the system preview for this wallpaper; falls back to the general picker. */
    private fun openWallpaperPicker() {
        settings.saveSceneSettings()
        val direct = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
            WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
            ComponentName(this, ParallaxWallpaperService::class.java),
        )
        try {
            startActivity(direct)
        } catch (e: ActivityNotFoundException) {
            try {
                startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
            } catch (e2: ActivityNotFoundException) {
                Toast.makeText(this, "No live wallpaper picker on this device", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshAll() // the gallery may have switched scenes
        val saver = getSystemService(PowerManager::class.java).isPowerSaveMode
        driver.maxFps = settings.maxFps(saver)
        tilt.start(lowPower = saver)
        preview.onResume()
        driver.start()
    }

    override fun onPause() {
        settings.saveSceneSettings()
        driver.stop()
        preview.onPause()
        tilt.stop()
        super.onPause()
    }

    private companion object {
        const val REQUEST_PHOTO = 1
        const val PRIVACY_URL = "https://github.com/ramanacr/parallax-depth-wallpaper/blob/main/PRIVACY.md"
    }
}
