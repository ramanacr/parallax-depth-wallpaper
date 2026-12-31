package com.ramanacr.parallaxdepth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max

/**
 * One image layer of the scene.
 * @param path an asset path, or an absolute file path when [isFile] is true.
 * @param depth 0 = far background, 1 = nearest foreground.
 * @param depthMapPath optional grey depth map (white = near): the layer is then
 *   drawn with per-pixel parallax instead of moving as one flat sheet.
 */
data class Layer(
    val path: String,
    val depth: Float,
    val isFile: Boolean = false,
    val depthMapPath: String? = null,
    /** Changes when the file is rewritten, so the scene reloads. */
    val version: Long = 0L,
    /** How far it moves (0..1.2), when that differs from its place in the drawing order. */
    val move: Float = depth,
)

/**
 * Draws a stack of image layers plus a clock layer, shifting each one by an
 * amount that depends on its depth and the current phone tilt. Layers in front
 * of the focus plane move one way and layers behind it move the other, which
 * reads as 3D depth.
 *
 * Used both by the live wallpaper and by the preview in the settings screen.
 */
class ParallaxRenderer(
    private val context: Context,
    private val tilt: TiltSensor,
    layers: List<Layer> = SAMPLE_LAYERS,
) : GLSurfaceView.Renderer {

    private val clock = ClockOverlay(context)

    // Settings, written from the UI thread and read on the GL thread.
    @Volatile var intensity = 0.6f
    /** Pivot depth (point of view) that stays still: 0 = farthest, 1 = nearest. */
    @Volatile var focus = DEFAULT_FOCUS
    @Volatile var smoothing = 0.75f
    @Volatile var pageScrollEnabled = true

    /** Home-screen page position from the launcher, 0..1. */
    @Volatile var pageOffset = 0.5f

    // --- Lock screen ---
    /** Where the clock shows, [WallpaperSettings.CLOCK_HOME_ONLY] etc. */
    @Volatile var clockWhere = WallpaperSettings.CLOCK_EVERYWHERE
    /** The settings preview always shows the clock. */
    @Volatile var alwaysShowClock = false
    @Volatile var unlockZoomEnabled = true
    @Volatile private var locked = false
    @Volatile private var revealStartMs = 0L

    /** Call when the keyguard state may have changed; unlocking starts the zoom-in. */
    fun setLocked(isLocked: Boolean) {
        if (locked && !isLocked && unlockZoomEnabled) revealStartMs = SystemClock.uptimeMillis()
        if (isLocked != locked) {
            locked = isLocked
            clockStyleVersion++ // redraw the clock for the new screen
            invalidate()
        }
    }

    private fun clockAllowed(): Boolean = alwaysShowClock || when (clockWhere) {
        WallpaperSettings.CLOCK_HOME_ONLY -> !locked
        WallpaperSettings.CLOCK_LOCK_ONLY -> locked
        else -> true
    }

    // --- Drawing on demand ---
    @Volatile private var dirty = true

    // Live effect (snow, rain…): configured from the UI thread, simulated and drawn on the GL thread.
    private val particles = ParticleField()
    @Volatile private var pendingEffect: EffectSpec? = null
    @Volatile private var effectActive = false
    /** Battery saver: the effect stays on screen but doesn't move, so no frames are needed for it. */
    @Volatile var effectsPaused = false
    private var effectProgram = 0
    private var eColor = 0
    private var eKind = 0
    private var frameDt = 0.016f
    private val effectBuffer: FloatBuffer =
        ByteBuffer.allocateDirect(ParticleField.MAX * EFFECT_FLOATS * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    private var lastEffect: EffectSpec? = null

    fun setEffect(spec: EffectSpec) {
        if (spec == lastEffect) return
        lastEffect = spec
        pendingEffect = spec
        effectActive = spec.active
        dirty = true
    }

    /** Something changed that needs a new frame. */
    fun invalidate() { dirty = true }

    /**
     * True when the next vsync should draw: the picture is still easing towards
     * the phone's tilt, the clock changed or is flipping, or the unlock zoom runs.
     * When everything is still, nothing is drawn and the GPU can sleep.
     */
    fun wantsFrame(): Boolean {
        if (dirty || pendingLayers != null) return true
        if (abs(tilt.tiltX - smoothX) > SETTLE || abs(tilt.tiltY - smoothY) > SETTLE) return true
        if (abs(pageOffset - smoothPage) > SETTLE) return true
        if (revealStartMs != 0L) return true
        if (effectActive && !effectsPaused) return true
        if (clockShown()) {
            val nowMs = System.currentTimeMillis()
            if (nowMs / clock.tickMs(clockSpec) != clockDrawnKey || clockStyleVersion != clockDrawnVersion) return true
            if (clockWasAnimating || clock.isAnimating(nowMs)) return true
        }
        return false
    }

    /** Extra zoom of the whole scene during the unlock zoom-in (1 = none). */
    private var globalZoom = 1f

    private fun updateReveal() {
        val start = revealStartMs
        if (start == 0L) { globalZoom = 1f; return }
        val t = ((SystemClock.uptimeMillis() - start) / REVEAL_MS.toFloat()).coerceIn(0f, 1f)
        val ease = 1f - (1f - t) * (1f - t) * (1f - t) // ease-out cubic
        globalZoom = 1f + REVEAL_ZOOM * (1f - ease)
        if (t >= 1f) revealStartMs = 0L
    }

    /** New layers to load on the GL thread, or null when nothing changed. */
    @Volatile private var pendingLayers: List<Layer>? = layers
    @Volatile private var currentLayers: List<Layer> = emptyList()

    /** Swaps the scene; the textures are reloaded on the GL thread. */
    fun setLayers(layers: List<Layer>, force: Boolean = false) {
        if (force || layers != (pendingLayers ?: currentLayers)) pendingLayers = layers
    }

    // Clock settings, written from the UI thread; the version tells the GL thread to redraw it.
    @Volatile private var clockSpec = ClockSpec()
    @Volatile private var timeOptions = TimeOptions()
    @Volatile private var clockStyleVersion = 0

    fun setClock(spec: ClockSpec, time: TimeOptions) {
        if (spec == clockSpec && time == timeOptions) return
        clockSpec = spec
        timeOptions = time
        clockStyleVersion++
    }

    /** Anything of the clock or date to show here (and the lock screen allows it). */
    private fun clockShown(): Boolean {
        val s = clockSpec
        val any = s.visible || (s.kind == ClockKind.DIGITAL && s.dateVisible)
        return any && clockAllowed()
    }

    private class LayerGl(
        val depth: Float,
        val texture: Int,
        val aspect: Float,
        val depthTexture: Int = 0,
        val colors: ColorGrid? = null,
        val bytes: Long = 0,
        val move: Float = depth,
    )

    /** A coarse colour map of a layer, for picking clock colours and effects. */
    private class ColorGrid(val w: Int, val h: Int, val values: IntArray, val aspect: Float)

    /** Colour map of the farthest layer: what sits behind the clock. */
    @Volatile private var backColors: ColorGrid? = null

    /**
     * Average colour of the backdrop behind a screen rectangle (fractions),
     * following the same cover-fit as drawing.
     */
    private val backdrop = ClockOverlay.Backdrop { left, top, right, bottom ->
        val g = backColors ?: return@Backdrop null
        var sx = 1f
        var sy = 1f
        if (g.aspect > screenAspect) sx = g.aspect / screenAspect else sy = screenAspect / g.aspect
        fun u(x: Float) = (0.5f + (x - 0.5f) / sx).coerceIn(0f, 1f)
        fun v(y: Float) = (0.5f + (y - 0.5f) / sy).coerceIn(0f, 1f)
        val x0 = (u(left) * (g.w - 1)).toInt()
        val x1 = (u(right) * (g.w - 1)).toInt().coerceAtLeast(x0)
        val y0 = (v(top) * (g.h - 1)).toInt()
        val y1 = (v(bottom) * (g.h - 1)).toInt().coerceAtLeast(y0)
        var r = 0L
        var gr = 0L
        var b = 0L
        var n = 0
        for (y in y0..y1) for (x in x0..x1) {
            val c = g.values[y * g.w + x]
            r += (c shr 16) and 0xFF; gr += (c shr 8) and 0xFF; b += c and 0xFF; n++
        }
        if (n == 0) null else (0xFF shl 24) or ((r / n).toInt() shl 16) or ((gr / n).toInt() shl 8) or (b / n).toInt()
    }

    private var imageLayers = emptyList<LayerGl>() // sorted far to near

    /** One clock strip on the GPU: behind or in front of the subject. */
    private class ClockTex(var texture: Int = 0, var top: Float = 0f, var height: Float = 0f, var present: Boolean = false)
    private val clockBack = ClockTex()
    private val clockFront = ClockTex()
    private var clockDrawnKey = -1L
    private var clockDrawnVersion = -1
    private var clockWasAnimating = false

    private var program = 0
    private var uScale = 0
    private var uOffset = 0
    private var uTex = 0

    // Per-pixel depth program.
    private var depthProgram = 0
    private var dScale = 0
    private var dOffset = 0
    private var dTex = 0
    private var dDepth = 0
    private var dShift = 0
    private var dFocus = 0
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var screenAspect = 1f

    // Read from the main thread by wantsFrame(), so volatile.
    @Volatile private var smoothX = 0f
    @Volatile private var smoothY = 0f
    @Volatile private var smoothPage = 0.5f
    private var lastFrameMs = 0L

    private val quad: FloatBuffer = floatBufferOf(
        // x,  y,   u,  v   (triangle strip)
        -1f, -1f, 0f, 1f,
        1f, -1f, 1f, 1f,
        -1f, 1f, 0f, 0f,
        1f, 1f, 1f, 0f,
    )

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // A new GL context: everything from an older one is gone, so rebuild.
        program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        uScale = GLES20.glGetUniformLocation(program, "uScale")
        uOffset = GLES20.glGetUniformLocation(program, "uOffset")
        uTex = GLES20.glGetUniformLocation(program, "uTex")

        depthProgram = buildProgram(VERTEX_SHADER, DEPTH_FRAGMENT_SHADER)
        dScale = GLES20.glGetUniformLocation(depthProgram, "uScale")
        dOffset = GLES20.glGetUniformLocation(depthProgram, "uOffset")
        dTex = GLES20.glGetUniformLocation(depthProgram, "uTex")
        dDepth = GLES20.glGetUniformLocation(depthProgram, "uDepth")
        dShift = GLES20.glGetUniformLocation(depthProgram, "uShift")
        dFocus = GLES20.glGetUniformLocation(depthProgram, "uFocus")

        effectProgram = buildProgram(EFFECT_VERTEX_SHADER, EFFECT_FRAGMENT_SHADER)
        eColor = GLES20.glGetUniformLocation(effectProgram, "uColor")
        eKind = GLES20.glGetUniformLocation(effectProgram, "uKind")

        pendingLayers?.let { currentLayers = it }
        pendingLayers = null
        imageLayers = loadLayers(currentLayers)
        backColors = imageLayers.firstOrNull()?.colors
        clockBack.texture = newTexture()
        clockFront.texture = newTexture()
        clockBack.present = false
        clockFront.present = false
        clockDrawnKey = -1L

        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glEnable(GLES20.GL_BLEND)
        // Android bitmaps are premultiplied, so blend accordingly.
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        lastFrameMs = 0L
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        surfaceWidth = width
        surfaceHeight = height
        screenAspect = width.toFloat() / max(height, 1)
        clockDrawnKey = -1L // size changed: redraw the clock
    }

    override fun onDrawFrame(gl: GL10?) {
        dirty = false
        swapLayersIfNeeded()
        updateMotion()
        updateReveal()
        updateClockIfNeeded()

        pendingEffect?.let { particles.configure(it); pendingEffect = null }
        if (particles.count > 0 && !effectsPaused) particles.step(frameDt, smoothX.coerceIn(-1f, 1f))

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)
        bindQuad()
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glUniform1i(uTex, 0)

        // Back strip tucks behind layers nearer than CLOCK_DEPTH (the subject);
        // front strip goes over everything. Effect particles are drawn in between,
        // each behind the first layer nearer than itself.
        val shown = clockShown() && clockDrawnKey >= 0
        var backDone = !(shown && clockBack.present)
        var drawnTo = Float.NEGATIVE_INFINITY
        fun particlesUpTo(z: Float) {
            if (z > drawnTo) { drawEffect(drawnTo, z); drawnTo = z }
        }
        for (l in imageLayers) {
            if (!backDone && l.depth > CLOCK_DEPTH) {
                particlesUpTo(CLOCK_DEPTH)
                drawClock(clockBack)
                backDone = true
            }
            particlesUpTo(l.depth)
            if (l.depthTexture != 0) drawDepthQuad(l) else drawQuad(l.texture, l.aspect, l.move)
        }
        if (!backDone) { particlesUpTo(CLOCK_DEPTH); drawClock(clockBack) }
        if (shown && clockFront.present) drawClock(clockFront)
        particlesUpTo(Float.POSITIVE_INFINITY)
    }

    /** Both quad programs bind aPos/aUv to the same locations; the effect uses them differently. */
    private fun bindQuad() {
        quad.position(0)
        GLES20.glVertexAttribPointer(A_POS, 2, GLES20.GL_FLOAT, false, STRIDE, quad)
        GLES20.glEnableVertexAttribArray(A_POS)
        quad.position(2)
        GLES20.glVertexAttribPointer(A_UV, 2, GLES20.GL_FLOAT, false, STRIDE, quad)
        GLES20.glEnableVertexAttribArray(A_UV)
    }

    /** Draws the effect's particles with depth in [zFrom, zTo), each moved by its own parallax. */
    private fun drawEffect(zFrom: Float, zTo: Float) {
        val n = particles.count
        if (n == 0 || effectProgram == 0) return
        val spec = particles.spec
        val page = if (pageScrollEnabled) (smoothPage - 0.5f) else 0f
        val wind = smoothX.coerceIn(-1f, 1f)
        effectBuffer.clear()
        var drawn = 0
        for (i in 0 until n) {
            val z = particles.z[i]
            if (z < zFrom || z >= zTo) continue
            val parallax = z - focus
            val ox = -smoothX * parallax * MAX_SHIFT * intensity - page * parallax * PAGE_SHIFT
            val oy = smoothY * parallax * MAX_SHIFT * intensity
            val cx = (particles.x[i] * 2f - 1f) * globalZoom + ox
            val cy = (1f - particles.y[i] * 2f) * globalZoom + oy
            val sizePx = ParticleField.sizeAt(spec, z, particles.scale[i]) * surfaceWidth * globalZoom
            effectBuffer.put(cx).put(cy).put(sizePx.coerceIn(1f, 512f))
                .put(particles.alpha(i)).put(particles.rotation(i, wind))
            drawn++
        }
        if (drawn == 0) return
        effectBuffer.position(0)
        GLES20.glUseProgram(effectProgram)
        val c = spec.tint
        GLES20.glUniform3f(eColor, ((c shr 16) and 0xFF) / 255f, ((c shr 8) and 0xFF) / 255f, (c and 0xFF) / 255f)
        GLES20.glUniform1f(eKind, spec.kind.ordinal.toFloat())
        GLES20.glVertexAttribPointer(A_POS, 2, GLES20.GL_FLOAT, false, EFFECT_FLOATS * 4, effectBuffer)
        effectBuffer.position(2)
        GLES20.glVertexAttribPointer(A_UV, 3, GLES20.GL_FLOAT, false, EFFECT_FLOATS * 4, effectBuffer)
        val glow = spec.kind == EffectKind.FIREFLIES || spec.kind == EffectKind.DUST
        if (glow) GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE) // light adds up
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, drawn)
        if (glow) GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glUseProgram(program)
        bindQuad()
    }

    /**
     * A layer with a depth map: the quad stays put and the fragment shader
     * shifts each pixel by its own depth relative to the focus plane.
     */
    private fun drawDepthQuad(l: LayerGl) {
        var sx: Float
        var sy: Float
        if (l.aspect > screenAspect) {
            sx = l.aspect / screenAspect; sy = 1f
        } else {
            sx = 1f; sy = screenAspect / l.aspect
        }
        val zoom = sceneZoom()
        sx *= zoom
        sy *= zoom

        // Screen-space movement per unit of parallax, as in drawQuad.
        val page = if (pageScrollEnabled) (smoothPage - 0.5f) else 0f
        val cx = -smoothX * MAX_SHIFT * intensity - page * PAGE_SHIFT
        val cy = smoothY * MAX_SHIFT * intensity

        GLES20.glUseProgram(depthProgram)
        GLES20.glUniform2f(dScale, sx, sy)
        GLES20.glUniform2f(dOffset, 0f, 0f)
        // Clip units -> texture units (texture v runs downwards).
        GLES20.glUniform2f(dShift, -cx / (2f * sx), cy / (2f * sy))
        GLES20.glUniform1f(dFocus, focus)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, l.depthTexture)
        GLES20.glUniform1i(dDepth, 1)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, l.texture)
        GLES20.glUniform1i(dTex, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glUseProgram(program)
    }

    /** A clock strip: full width, top..top+height, moving with the clock's depth. */
    private fun drawClock(strip: ClockTex) {
        val parallax = CLOCK_DEPTH - focus
        val zoom = CLOCK_ZOOM * globalZoom
        val page = if (pageScrollEnabled) (smoothPage - 0.5f) else 0f
        val ox = -smoothX * parallax * MAX_SHIFT * intensity - page * parallax * PAGE_SHIFT
        val oy = smoothY * parallax * MAX_SHIFT * intensity
        val centreY = 1f - 2f * (strip.top + strip.height / 2f) // clip space, +1 = top

        GLES20.glUniform2f(uScale, zoom, strip.height * zoom)
        GLES20.glUniform2f(uOffset, ox, centreY * zoom + oy)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, strip.texture)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    /**
     * The zoom that hides the picture's edges however far a layer moves. It is the same for all
     * layers and for every pivot: with a zoom of its own, the subject would shrink away from its
     * place in the background, showing the filled-in gap around it, when the pivot moves towards it.
     */
    private fun sceneZoom(): Float {
        val nearest = max(1f, imageLayers.maxOfOrNull { it.move } ?: 1f)
        val page = if (pageScrollEnabled) PAGE_SHIFT / 2f else 0f
        return (1f + nearest * (MAX_SHIFT * intensity + page)) * globalZoom
    }

    private fun drawQuad(texture: Int, aspect: Float, depth: Float) {
        // Signed distance from the focus plane decides direction and amount.
        val parallax = depth - focus

        // Cover the screen, then zoom so that edges never show.
        var sx: Float
        var sy: Float
        if (aspect > screenAspect) {
            sx = aspect / screenAspect; sy = 1f
        } else {
            sx = 1f; sy = screenAspect / aspect
        }
        val zoom = sceneZoom()
        sx *= zoom
        sy *= zoom

        val page = if (pageScrollEnabled) (smoothPage - 0.5f) else 0f
        val ox = -smoothX * parallax * MAX_SHIFT * intensity - page * parallax * PAGE_SHIFT
        val oy = smoothY * parallax * MAX_SHIFT * intensity

        GLES20.glUniform2f(uScale, sx, sy)
        GLES20.glUniform2f(uOffset, ox, oy)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun swapLayersIfNeeded() {
        val next = pendingLayers ?: return
        pendingLayers = null
        val old = imageLayers
        imageLayers = loadLayers(next)
        backColors = imageLayers.firstOrNull()?.colors
        currentLayers = next
        clockDrawnVersion = -1 // new picture: re-pick the clock colours
        val ids = old.flatMap { listOf(it.texture, it.depthTexture) }.filter { it != 0 }
        if (ids.isNotEmpty()) GLES20.glDeleteTextures(ids.size, ids.toIntArray(), 0)
    }

    /**
     * Loads the layers' textures within a memory budget: a picture with depth planes can
     * have four full-size layers, which older phones can't hold. Each layer is scaled so
     * the total fits; depth maps are smooth and get a small size of their own. A layer that
     * still runs out of memory is retried smaller, and a nearer plane is skipped if it must be.
     */
    private fun loadLayers(layers: List<Layer>): List<LayerGl> {
        val started = SystemClock.uptimeMillis()
        val glMax = IntArray(1).also { GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, it, 0) }[0]
        if (glMax > 0) Diagnostics.noteInt(context, "gl_max_texture", glMax)
        val maxSide = minOf(if (glMax > 0) glMax else MAX_TEXTURE_SIDE, MAX_TEXTURE_SIDE)
        val sorted = layers.sortedBy { it.depth }

        // Full-size pixels if every layer were loaded at maxSide, against the budget.
        val sizes = sorted.map { bounds(it.path, it.isFile) }
        val wanted = sizes.sumOf { (w, h) ->
            val k = minOf(1f, maxSide.toFloat() / max(1, max(w, h)))
            (w * k).toDouble() * (h * k)
        } * 4
        val budget = textureBudgetBytes()
        val fit = if (wanted > budget) kotlin.math.sqrt(budget / wanted).toFloat() else 1f
        val side = (maxSide * fit).toInt().coerceAtLeast(MIN_TEXTURE_SIDE)

        var bytes = 0L
        val loaded = sorted.mapIndexedNotNull { i, layer ->
            val gl = try {
                loadTexture(layer, side)
            } catch (e: OutOfMemoryError) {
                Diagnostics.error(context, TAG, "Out of memory loading layer ${i + 1}; retrying smaller", e)
                try { loadTexture(layer, side / 2) } catch (e2: OutOfMemoryError) {
                    Diagnostics.error(context, TAG, "Skipped layer ${i + 1}: not enough memory", e2)
                    null
                }
            }
            gl?.also { bytes += it.bytes }
        }
        val ms = SystemClock.uptimeMillis() - started
        Diagnostics.note(
            context, "last_load",
            "${loaded.size}/${layers.size} layers, ${bytes / (1 shl 20)} MB textures, max side $side px, ${ms} ms",
        )
        if (fit < 1f) Diagnostics.info(context, TAG, "Layers scaled to $side px to fit ${budget.toLong() / (1 shl 20)} MB")
        return loaded
    }

    /** How much texture memory a scene may use on this phone. */
    private fun textureBudgetBytes(): Double {
        val am = context.getSystemService(android.app.ActivityManager::class.java)
        val mb = when {
            am == null -> 96
            am.isLowRamDevice -> 40
            am.memoryClass < 256 -> 72
            else -> 128
        }
        return mb * 1024.0 * 1024.0
    }

    private fun bounds(path: String, isFile: Boolean): Pair<Int, Int> = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        (if (isFile) File(path).inputStream() else context.assets.open(path)).use { BitmapFactory.decodeStream(it, null, o) }
        max(1, o.outWidth) to max(1, o.outHeight)
    } catch (e: Exception) { 1 to 1 }

    /** Eases the displayed tilt towards the sensor value, independent of frame rate. */
    private fun updateMotion() {
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrameMs == 0L) 0.016f else ((now - lastFrameMs) / 1000f).coerceIn(0f, 0.1f)
        lastFrameMs = now
        frameDt = dt

        val timeConstant = 0.03f + smoothing * 0.35f // seconds
        val a = 1f - exp(-dt / timeConstant)
        smoothX += (tilt.tiltX - smoothX) * a
        smoothY += (tilt.tiltY - smoothY) * a
        smoothPage += (pageOffset - smoothPage) * a
    }

    /**
     * Redraws the clock when its tick (minute, or second for formats with
     * seconds) or its settings change, and every frame while cards flip.
     */
    private fun updateClockIfNeeded() {
        if (!clockShown() || surfaceWidth == 0 || clockBack.texture == 0) return
        val spec = clockSpec
        val nowMs = System.currentTimeMillis()
        val key = nowMs / clock.tickMs(spec)
        val version = clockStyleVersion
        val animating = clock.isAnimating(nowMs)
        // One more draw after the last flip frame, so the cards settle exactly.
        val settling = clockWasAnimating && !animating
        clockWasAnimating = animating
        if (key == clockDrawnKey && version == clockDrawnVersion && !animating && !settling) return

        // Draw at most ~1080 px wide; it is scaled to the screen anyway.
        val scale = minOf(1f, CLOCK_MAX_WIDTH.toFloat() / surfaceWidth)
        val w = (surfaceWidth * scale).toInt().coerceAtLeast(1)
        val h = (surfaceHeight * scale).toInt().coerceAtLeast(1)
        val frame = clock.render(w, h, spec, timeOptions, nowMs, backdrop.takeIf { backColors != null })
        upload(clockBack, frame.back)
        upload(clockFront, frame.front)
        // A new minute starts the flip: keep redrawing from the next frame.
        clockWasAnimating = clock.isAnimating(nowMs)

        clockDrawnKey = key
        clockDrawnVersion = version
    }

    private fun upload(strip: ClockTex, band: ClockBand?) {
        strip.present = band != null
        if (band == null) return
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, strip.texture)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, band.bitmap, 0)
        strip.top = band.top
        strip.height = band.height
        band.bitmap.recycle()
    }

    private fun newTexture(): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return ids[0]
    }

    private fun loadTexture(layer: Layer, maxSide: Int): LayerGl? {
        val bitmap = decode(layer.path, layer.isFile, maxSide) ?: return null
        val texture = newTexture()
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        val aspect = bitmap.width.toFloat() / bitmap.height
        val colors = colorGrid(bitmap)
        var bytes = bitmap.width.toLong() * bitmap.height * 4
        bitmap.recycle()

        var depthTexture = 0
        layer.depthMapPath?.let { path ->
            // Depth is smooth: a small texture is enough and saves a lot of memory.
            decode(path, layer.isFile, minOf(maxSide, DEPTH_TEXTURE_SIDE))?.let { map ->
                depthTexture = newTexture()
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, map, 0)
                bytes += map.width.toLong() * map.height * 4
                map.recycle()
            }
        }
        return LayerGl(layer.depth, texture, aspect, depthTexture, colors, bytes, layer.move)
    }

    private fun colorGrid(bmp: Bitmap): ColorGrid {
        val w = 24
        val h = 48
        val small = Bitmap.createScaledBitmap(bmp, w, h, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== bmp) small.recycle()
        return ColorGrid(w, h, px, bmp.width.toFloat() / bmp.height)
    }

    private fun decode(path: String, isFile: Boolean, maxSide: Int): Bitmap? = try {
        fun open(): InputStream =
            if (isFile) File(path).inputStream() else context.assets.open(path)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        // Sample down by powers of two while that stays at or above the limit, then scale exactly.
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = open().use { BitmapFactory.decodeStream(it, null, opts) }
        // Power-of-two sampling can leave it above the limit: scale down the rest of the way.
        if (bmp != null && max(bmp.width, bmp.height) > maxSide) {
            val k = maxSide.toFloat() / max(bmp.width, bmp.height)
            Bitmap.createScaledBitmap(bmp, max(1, (bmp.width * k).toInt()), max(1, (bmp.height * k).toInt()), true)
                .also { if (it !== bmp) bmp.recycle() }
        } else bmp
    } catch (e: Exception) {
        Diagnostics.error(context, TAG, "Could not load layer ${File(path).name}", e)
        null
    }

    private fun buildProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glBindAttribLocation(prog, A_POS, "aPos")
        GLES20.glBindAttribLocation(prog, A_UV, "aUv")
        GLES20.glLinkProgram(prog)
        val status = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) Log.e(TAG, "Link failed: ${GLES20.glGetProgramInfoLog(prog)}")
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) Log.e(TAG, "Shader compile failed: ${GLES20.glGetShaderInfoLog(shader)}")
        return shader
    }

    companion object {
        private const val TAG = "ParallaxRenderer"

        /** Built-in demo scene, back to front. */
        val SAMPLE_LAYERS = listOf(
            Layer("layers/sample/back.png", 0.0f),
            Layer("layers/sample/mid.png", 0.45f),
            Layer("layers/sample/front.png", 1.0f),
        )

        /** Depth of the clock: layers nearer than this draw in front of it. */
        const val CLOCK_DEPTH = 0.7f

        /** Depth that stays still; nearer layers move one way, farther the other. */
        const val DEFAULT_FOCUS = 0.4f

        /** Largest tilt shift for a layer 1.0 away from the focus, in clip units (2 = screen width). */
        private const val MAX_SHIFT = 0.12f

        /** The clock is drawn slightly larger than its nominal size, whatever the pivot. */
        private const val CLOCK_ZOOM = 1.051f

        /** Extra sideways shift across all home-screen pages. */
        private const val PAGE_SHIFT = 0.10f

        /** Cap texture size to keep memory reasonable on big-screen phones. */
        private const val MAX_TEXTURE_SIDE = 2048
        private const val MIN_TEXTURE_SIDE = 720
        private const val DEPTH_TEXTURE_SIDE = 768

        private const val CLOCK_MAX_WIDTH = 1080

        private const val STRIDE = 4 * 4

        /** Below this, eased motion counts as settled and drawing stops. */
        private const val SETTLE = 0.0015f

        /** Unlock zoom-in: starts 6% larger and eases to normal. */
        private const val REVEAL_MS = 450L
        private const val REVEAL_ZOOM = 0.06f
        private const val A_POS = 0
        private const val A_UV = 1

        private const val EFFECT_FLOATS = 5

        /** One point per particle: aPos = clip position, aUv = (size px, alpha, rotation). */
        private const val EFFECT_VERTEX_SHADER = """
            attribute vec2 aPos;
            attribute vec3 aUv;
            varying float vAlpha;
            varying float vRot;
            void main() {
                gl_Position = vec4(aPos, 0.0, 1.0);
                gl_PointSize = aUv.x;
                vAlpha = aUv.y;
                vRot = aUv.z;
            }
        """

        /** Shapes drawn in the point: 1 snow, 2 rain streak, 3 firefly, 4 light dust, 5 petal. */
        private const val EFFECT_FRAGMENT_SHADER = """
            precision mediump float;
            uniform vec3 uColor;
            uniform float uKind;
            varying float vAlpha;
            varying float vRot;
            void main() {
                vec2 p = gl_PointCoord - vec2(0.5);
                float c = cos(vRot); float s = sin(vRot);
                p = vec2(c * p.x - s * p.y, s * p.x + c * p.y);
                float r = length(p);
                float a = 0.0;
                if (uKind < 1.5) {
                    a = smoothstep(0.5, 0.12, r);
                } else if (uKind < 2.5) {
                    a = smoothstep(0.045, 0.0, abs(p.x)) * smoothstep(0.5, 0.2, abs(p.y));
                } else if (uKind < 3.5) {
                    a = exp(-r * r * 40.0) + 0.35 * exp(-r * r * 9.0);
                    a *= smoothstep(0.5, 0.42, r);
                } else if (uKind < 4.5) {
                    a = smoothstep(0.5, 0.36, r) * 0.55 + smoothstep(0.5, 0.44, r) * smoothstep(0.38, 0.46, r) * 0.25;
                } else {
                    vec2 q = p * vec2(1.0, 2.1);
                    a = smoothstep(0.5, 0.38, length(q));
                }
                a *= vAlpha;
                gl_FragColor = vec4(uColor * a, a);
            }
        """

        private const val VERTEX_SHADER = """
            attribute vec2 aPos;
            attribute vec2 aUv;
            uniform vec2 uScale;
            uniform vec2 uOffset;
            varying vec2 vUv;
            void main() {
                vUv = aUv;
                gl_Position = vec4(aPos * uScale + uOffset, 0.0, 1.0);
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            varying vec2 vUv;
            uniform sampler2D uTex;
            void main() {
                gl_FragColor = texture2D(uTex, vUv);
            }
        """

        /**
         * Per-pixel parallax: each pixel samples the picture shifted by its own
         * depth. A few fixed-point steps find the right source pixel, which keeps
         * edges between near and far parts from smearing.
         */
        private const val DEPTH_FRAGMENT_SHADER = """
            precision mediump float;
            varying vec2 vUv;
            uniform sampler2D uTex;
            uniform sampler2D uDepth;
            uniform vec2 uShift;
            uniform float uFocus;
            void main() {
                vec2 uv = vUv;
                for (int i = 0; i < 4; i++) {
                    float d = texture2D(uDepth, uv).r;
                    uv = vUv + uShift * (d - uFocus);
                }
                gl_FragColor = texture2D(uTex, clamp(uv, 0.0, 1.0));
            }
        """

        private fun floatBufferOf(vararg values: Float): FloatBuffer =
            ByteBuffer.allocateDirect(values.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply { put(values); position(0) }
    }
}
