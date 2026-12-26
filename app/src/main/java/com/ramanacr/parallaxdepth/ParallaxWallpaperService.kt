package com.ramanacr.parallaxdepth

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder

/**
 * The live wallpaper. Each Engine (home screen, lock screen, picker preview)
 * gets its own GL surface, renderer and tilt sensor. Nothing runs while the
 * wallpaper is hidden, and while visible a frame is drawn only when something
 * moved or changed (see [FrameDriver]).
 */
class ParallaxWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = ParallaxEngine()

    inner class ParallaxEngine : Engine() {

        private lateinit var glView: WallpaperGLSurfaceView
        private lateinit var tilt: TiltSensor
        private lateinit var renderer: ParallaxRenderer
        private lateinit var settings: WallpaperSettings
        private lateinit var driver: FrameDriver
        private lateinit var keyguard: KeyguardManager
        private lateinit var power: PowerManager
        private var visible = false
        private val main = Handler(Looper.getMainLooper())
        private val recheckLock = Runnable { updateLockState() }

        // Kept as a field: SharedPreferences holds listeners only weakly.
        private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            settings.applyTo(renderer)
            driver.maxFps = settings.maxFps(power.isPowerSaveMode)
        }

        /** Screen on/off, unlock and battery saver changes. */
        private val systemReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> updatePowerMode()
                    // The user just unlocked. Don't ask the keyguard here: while its
                    // dismiss animation runs it can still report "locked".
                    Intent.ACTION_USER_PRESENT -> {
                        renderer.setLocked(false)
                        autoRotate(unlocked = true)
                    }
                    Intent.ACTION_SCREEN_OFF -> {
                        renderer.setLocked(!isPreview)
                        if (!isPreview) settings.noteLocked(System.currentTimeMillis())
                    }
                    else -> updateLockState()
                }
                scheduleLockRecheck()
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            val ctx = this@ParallaxWallpaperService
            settings = WallpaperSettings(ctx)
            keyguard = ctx.getSystemService(KeyguardManager::class.java)
            power = ctx.getSystemService(PowerManager::class.java)
            tilt = TiltSensor(ctx)
            renderer = ParallaxRenderer(ctx, tilt, settings.layers())
            settings.applyTo(renderer)

            glView = WallpaperGLSurfaceView(ctx).apply {
                setEGLContextClientVersion(2)
                preserveEGLContextOnPause = true
                setRenderer(renderer)
                renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
            }
            driver = FrameDriver(renderer::wantsFrame) { glView.requestRender() }
            settings.prefs.registerOnSharedPreferenceChangeListener(prefsListener)

            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            }
            if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(systemReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else ctx.registerReceiver(systemReceiver, filter)

            // Live wallpapers get page offsets from the launcher.
            setOffsetNotificationsEnabled(true)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            this.visible = visible
            if (visible) {
                updateLockState()
                scheduleLockRecheck()
                updatePowerMode()
                glView.onResume()
                driver.start()
            } else {
                // Hidden because the screen went off: the phone is locking.
                if (!isPreview && !power.isInteractive) settings.noteLocked(System.currentTimeMillis())
                driver.stop()
                glView.onPause()
                tilt.stop()
            }
        }

        private fun updateLockState() {
            // The picker's preview behaves like the home screen.
            val locked = keyguard.isKeyguardLocked
            renderer.setLocked(!isPreview && locked)
            // Auto wallpaper doesn't rely on the unlock broadcast alone (some phones
            // deliver it late or not to wallpapers): every lock check counts.
            if (!isPreview && locked) settings.noteLocked(System.currentTimeMillis())
            autoRotate(unlocked = !locked && power.isInteractive)
        }

        private fun autoRotate(unlocked: Boolean) {
            if (!isPreview) settings.maybeAutoRotate(System.currentTimeMillis(), unlocked)
        }

        /** Asks the keyguard again once its animations have settled. */
        private fun scheduleLockRecheck() {
            main.removeCallbacks(recheckLock)
            main.postDelayed(recheckLock, 700)
            main.postDelayed(recheckLock, 2000)
        }

        /** Battery saver: fewer frames and a slower sensor. */
        private fun updatePowerMode() {
            val saver = power.isPowerSaveMode
            driver.maxFps = settings.maxFps(saver)
            renderer.effectsPaused = saver // effects stay on screen but don't animate
            if (visible) {
                tilt.stop()
                tilt.start(lowPower = saver)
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
            main.removeCallbacksAndMessages(null)
            runCatching { unregisterReceiver(systemReceiver) }
            driver.stop()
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
