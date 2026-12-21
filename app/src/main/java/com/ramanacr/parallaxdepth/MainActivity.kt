package com.ramanacr.parallaxdepth

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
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

/** Settings screen with a live preview, photo picker and a button to apply the wallpaper. */
class MainActivity : Activity() {

    private lateinit var preview: GLSurfaceView
    private lateinit var tilt: TiltSensor
    private lateinit var renderer: ParallaxRenderer
    private lateinit var settings: WallpaperSettings
    private lateinit var sceneBuilder: SceneBuilder
    private lateinit var depthEstimator: DepthEstimator
    private val downloader = Executors.newSingleThreadExecutor()

    private lateinit var chooseButton: Button
    private lateinit var subjectSwitch: Switch
    private lateinit var positionBar: SeekBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        settings = WallpaperSettings(this)
        sceneBuilder = SceneBuilder(this)
        depthEstimator = DepthEstimator(this)
        tilt = TiltSensor(this)
        renderer = ParallaxRenderer(this, tilt, settings.layers())
        settings.applyTo(renderer)

        preview = findViewById<GLSurfaceView>(R.id.preview).apply {
            setEGLContextClientVersion(2)
            preserveEGLContextOnPause = true
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }

        if (!tilt.isAvailable) {
            findViewById<TextView>(R.id.sensorWarning).visibility = View.VISIBLE
        }

        chooseButton = findViewById(R.id.choosePhoto)
        chooseButton.setOnClickListener { pickPhoto() }
        findViewById<Button>(R.id.useSample).setOnClickListener {
            settings.useSample()
            refreshControls()
            settings.applyTo(renderer)
        }

        bindSeekBar(R.id.intensity, settings.intensity) { settings.intensity = it }
        bindSeekBar(R.id.smoothing, settings.smoothing) { settings.smoothing = it }
        positionBar = bindSeekBar(R.id.clockPosition, settings.clockPosition) { settings.clockPosition = it }
        bindSeekBar(R.id.clockSize, settings.clockSize) { settings.clockSize = it }
        bindSwitch(R.id.use3d, settings.use3dDepth) { settings.use3dDepth = it }
        enableClockDrag()

        bindSwitch(R.id.pageScroll, settings.pageScroll) { settings.pageScroll = it }
        subjectSwitch = bindSwitch(R.id.subjectInFront, settings.subjectInFront) { settings.subjectInFront = it }

        val clockOptions = findViewById<View>(R.id.clockOptions)
        clockOptions.visibility = if (settings.showClock) View.VISIBLE else View.GONE
        bindSwitch(R.id.showClock, settings.showClock) { checked ->
            settings.showClock = checked
            clockOptions.visibility = if (checked) View.VISIBLE else View.GONE
        }

        val fontSpinner = bindSpinner(
            R.id.clockFont,
            ClockOverlay.fontOptions(this).map { "Font: ${it.label}" },
            settings.clockFont,
        ) { settings.clockFont = it }

        val colorSpinner = bindSpinner(
            R.id.clockColor,
            ClockOverlay.COLORS.map { it.label },
            settings.clockColor,
        ) { settings.clockColor = it }

        // The split-flap board has its own fixed look, so font and colours don't apply.
        fun syncStyleControls() {
            val digital = settings.clockType == 0
            fontSpinner.isEnabled = digital
            colorSpinner.isEnabled = digital
        }
        bindSpinner(
            R.id.clockType,
            listOf("Style: Digital", "Style: Split-flap"),
            settings.clockType,
        ) { settings.clockType = it; syncStyleControls() }
        syncStyleControls()

        findViewById<Button>(R.id.setWallpaper).setOnClickListener { openWallpaperPicker() }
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

    private fun downloadModelThenBuild(uri: android.net.Uri) {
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

    private fun buildScene(uri: android.net.Uri) {
        setBusy(true)
        val metrics = resources.displayMetrics
        val aspect = minOf(metrics.widthPixels, metrics.heightPixels).toFloat() /
            maxOf(metrics.widthPixels, metrics.heightPixels)
        val depth = depthEstimator.takeIf { settings.use3dDepth && it.isModelReady }
        sceneBuilder.build(uri, aspect, depth) { result ->
            if (isDestroyed) return@build
            setBusy(false)
            result.onSuccess { scene ->
                settings.useScene(scene)
                refreshControls()
                settings.applyTo(renderer)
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

    /** Dragging up and down on the preview moves the clock. */
    @SuppressLint("ClickableViewAccessibility")
    private fun enableClockDrag() {
        preview.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    val baseline = event.y / view.height.coerceAtLeast(1)
                    settings.clockPosition = WallpaperSettings.baselineToPosition(baseline)
                    positionBar.progress = settings.clockPosition
                    settings.applyTo(renderer)
                    true
                }
                else -> true
            }
        }
    }

    /** Controls that a new picture changes automatically. */
    private fun refreshControls() {
        positionBar.progress = settings.clockPosition
        subjectSwitch.isChecked = settings.subjectInFront
    }

    // --- Control helpers -------------------------------------------------------------

    private fun bindSeekBar(id: Int, initial: Int, save: (Int) -> Unit): SeekBar =
        findViewById<SeekBar>(id).apply {
            progress = initial
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    save(value)
                    settings.applyTo(renderer)
                }
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }

    private fun bindSwitch(id: Int, initial: Boolean, save: (Boolean) -> Unit): Switch =
        findViewById<Switch>(id).apply {
            isChecked = initial
            setOnCheckedChangeListener { _, checked ->
                save(checked)
                settings.applyTo(renderer)
            }
        }

    private fun bindSpinner(id: Int, labels: List<String>, initial: Int, save: (Int) -> Unit): Spinner =
        findViewById<Spinner>(id).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, labels)
            setSelection(initial.coerceIn(labels.indices), false)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>, view: View?, position: Int, rowId: Long) {
                    save(position)
                    settings.applyTo(renderer)
                }
                override fun onNothingSelected(parent: AdapterView<*>) = Unit
            }
        }

    /** Opens the system preview for this wallpaper; falls back to the general picker. */
    private fun openWallpaperPicker() {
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
        tilt.start()
        preview.onResume()
    }

    override fun onPause() {
        preview.onPause()
        tilt.stop()
        super.onPause()
    }

    private companion object {
        const val REQUEST_PHOTO = 1
    }
}
