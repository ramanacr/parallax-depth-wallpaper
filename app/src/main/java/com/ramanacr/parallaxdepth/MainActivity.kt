package com.ramanacr.parallaxdepth

import android.app.Activity
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Settings screen with a live preview and a button to apply the wallpaper. */
class MainActivity : Activity() {

    private lateinit var preview: GLSurfaceView
    private lateinit var tilt: TiltSensor
    private lateinit var renderer: ParallaxRenderer
    private lateinit var settings: WallpaperSettings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        settings = WallpaperSettings(this)
        tilt = TiltSensor(this)
        renderer = ParallaxRenderer(this, tilt)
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

        bindSeekBar(R.id.intensity, settings.intensity) { settings.intensity = it }
        bindSeekBar(R.id.smoothing, settings.smoothing) { settings.smoothing = it }

        findViewById<Switch>(R.id.pageScroll).apply {
            isChecked = settings.pageScroll
            setOnCheckedChangeListener { _, checked ->
                settings.pageScroll = checked
                settings.applyTo(renderer)
            }
        }

        val clockOptions = findViewById<View>(R.id.clockOptions)
        findViewById<Switch>(R.id.showClock).apply {
            isChecked = settings.showClock
            clockOptions.visibility = if (isChecked) View.VISIBLE else View.GONE
            setOnCheckedChangeListener { _, checked ->
                settings.showClock = checked
                clockOptions.visibility = if (checked) View.VISIBLE else View.GONE
                settings.applyTo(renderer)
            }
        }

        bindSpinner(
            R.id.clockFont,
            ClockOverlay.fontOptions(this).map { "Font: ${it.label}" },
            settings.clockFont,
        ) { settings.clockFont = it }

        bindSpinner(
            R.id.clockColor,
            ClockOverlay.COLORS.map { it.label },
            settings.clockColor,
        ) { settings.clockColor = it }

        findViewById<Button>(R.id.setWallpaper).setOnClickListener { openWallpaperPicker() }
    }

    private fun bindSpinner(id: Int, labels: List<String>, initial: Int, save: (Int) -> Unit) {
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
    }

    private fun bindSeekBar(id: Int, initial: Int, save: (Int) -> Unit) {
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
}
