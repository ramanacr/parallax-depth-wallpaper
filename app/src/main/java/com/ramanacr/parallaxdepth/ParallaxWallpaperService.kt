package com.ramanacr.parallaxdepth

import android.content.Context
import android.content.SharedPreferences
import android.opengl.GLSurfaceView
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder

/**
 * The live wallpaper. Each Engine (home screen, lock screen, picker preview)
 * gets its own GL surface, renderer and tilt sensor. Rendering and the sensor
 * run only while the wallpaper is visible, to save battery.
 */
class ParallaxWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = ParallaxEngine()

    inner class ParallaxEngine : Engine() {

        private lateinit var glView: WallpaperGLSurfaceView
        private lateinit var tilt: TiltSensor
        private lateinit var renderer: ParallaxRenderer
        private lateinit var settings: WallpaperSettings

        // Kept as a field: SharedPreferences holds listeners only weakly.
        private val prefsListener =
            SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> settings.applyTo(renderer) }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            val ctx = this@ParallaxWallpaperService
            settings = WallpaperSettings(ctx)
            tilt = TiltSensor(ctx)
            renderer = ParallaxRenderer(ctx, tilt, settings.layers())
            settings.applyTo(renderer)
            settings.prefs.registerOnSharedPreferenceChangeListener(prefsListener)

            glView = WallpaperGLSurfaceView(ctx).apply {
                setEGLContextClientVersion(2)
                preserveEGLContextOnPause = true
                setRenderer(renderer)
                renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            }
            // Live wallpapers get page offsets from the launcher.
            setOffsetNotificationsEnabled(true)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            if (visible) {
                tilt.start()
                glView.onResume()
            } else {
                glView.onPause()
                tilt.stop()
            }
        }

        override fun onOffsetsChanged(
            xOffset: Float, yOffset: Float,
            xOffsetStep: Float, yOffsetStep: Float,
            xPixelOffset: Int, yPixelOffset: Int,
        ) {
            renderer.pageOffset = xOffset
        }

        override fun onDestroy() {
            settings.prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
            tilt.stop()
            glView.release()
            super.onDestroy()
        }

        /**
         * GLSurfaceView normally draws into a window. Here it draws into the
         * wallpaper's surface instead, by handing it the engine's holder.
         */
        inner class WallpaperGLSurfaceView(context: Context) : GLSurfaceView(context) {
            override fun getHolder(): SurfaceHolder = surfaceHolder

            /** Stops the GL thread; a wallpaper view is never attached to a window. */
            fun release() = super.onDetachedFromWindow()
        }
    }
}
