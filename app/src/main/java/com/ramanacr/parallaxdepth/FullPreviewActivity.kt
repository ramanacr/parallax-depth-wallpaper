package com.ramanacr.parallaxdepth

import android.app.Activity
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController

/** The wallpaper full screen, exactly as it will look. Tap anywhere to close. */
class FullPreviewActivity : Activity() {

    private lateinit var view: GLSurfaceView
    private lateinit var tilt: TiltSensor
    private lateinit var driver: FrameDriver
    private lateinit var settings: WallpaperSettings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = WallpaperSettings(this)
        tilt = TiltSensor(this)
        val renderer = ParallaxRenderer(this, tilt, settings.layers()).apply { alwaysShowClock = true }
        settings.applyTo(renderer)
        view = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            preserveEGLContextOnPause = true
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
            contentDescription = "Full-screen wallpaper preview. Tap to close."
            setOnClickListener { finish() }
        }
        driver = FrameDriver(renderer::wantsFrame) { view.requestRender() }
        setContentView(view)
        hideSystemBars()
    }

    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    override fun onResume() {
        super.onResume()
        val saver = getSystemService(PowerManager::class.java).isPowerSaveMode
        driver.maxFps = settings.maxFps(saver)
        tilt.start(lowPower = saver)
        view.onResume()
        driver.start()
    }

    override fun onPause() {
        driver.stop()
        view.onPause()
        tilt.stop()
        super.onPause()
    }
}
