package com.ramanacr.parallaxdepth

import android.view.Choreographer

/**
 * Asks the GL view for a frame on display vsync, but only when the renderer
 * has something new to show, and at most [maxFps] times a second. When the
 * phone is still and the clock isn't changing, nothing is drawn at all.
 *
 * Must be started and stopped on the main thread.
 */
class FrameDriver(
    private val wantsFrame: () -> Boolean,
    private val requestRender: () -> Unit,
) : Choreographer.FrameCallback {

    @Volatile var maxFps = 60

    private var running = false
    private var lastFrameNs = 0L

    fun start() {
        if (running) return
        running = true
        lastFrameNs = 0L
        requestRender() // draw once straight away
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun stop() {
        if (!running) return
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        // A little slack so 60 fps on a 60 Hz screen doesn't skip every other vsync.
        val minGapNs = 1_000_000_000L / maxFps.coerceAtLeast(1) - 2_000_000L
        if (frameTimeNanos - lastFrameNs >= minGapNs && wantsFrame()) {
            lastFrameNs = frameTimeNanos
            requestRender()
        }
        Choreographer.getInstance().postFrameCallback(this)
    }
}
