package com.ramanacr.parallaxdepth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.os.SystemClock
import android.util.Log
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
 * @param depth 0 = far background, 1 = nearest foreground.
 */
data class Layer(val assetPath: String, val depth: Float)

/**
 * Draws a stack of image layers, shifting each one by an amount that depends on
 * its depth and the current phone tilt. Layers in front of the focus plane move
 * one way and layers behind it move the other, which reads as 3D depth.
 *
 * Used both by the live wallpaper and by the preview in the settings screen.
 */
class ParallaxRenderer(
    private val context: Context,
    private val tilt: TiltSensor,
    private val layers: List<Layer> = DEFAULT_LAYERS,
    /** Where the clock sits in the stack; layers nearer than this overlap it. */
    private val clockDepth: Float = DEFAULT_CLOCK_DEPTH,
) : GLSurfaceView.Renderer {

    private val clock = ClockOverlay(context)

    // Settings, written from the UI thread and read on the GL thread.
    @Volatile var intensity = 0.6f
    @Volatile var smoothing = 0.75f
    @Volatile var pageScrollEnabled = true

    /** Home-screen page position from the launcher, 0..1. */
    @Volatile var pageOffset = 0.5f

    // Clock style, written from the UI thread; the version tells the GL thread to redraw it.
    @Volatile private var showClock = true
    @Volatile private var clockFont = 0
    @Volatile private var clockColor = 0
    @Volatile private var clockStyleVersion = 0

    fun setClockStyle(show: Boolean, font: Int, color: Int) {
        showClock = show
        clockFont = font
        clockColor = color
        clockStyleVersion++
    }

    private class LayerGl(val depth: Float, var texture: Int, var aspect: Float, val isClock: Boolean = false)

    private var glLayers = emptyList<LayerGl>()
    private var clockLayer: LayerGl? = null
    private var clockDrawnMinute = -1L
    private var clockDrawnVersion = -1
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var program = 0
    private var aPos = 0
    private var aUv = 0
    private var uScale = 0
    private var uOffset = 0
    private var uTex = 0
    private var screenAspect = 1f

    private var smoothX = 0f
    private var smoothY = 0f
    private var smoothPage = 0.5f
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
        aPos = GLES20.glGetAttribLocation(program, "aPos")
        aUv = GLES20.glGetAttribLocation(program, "aUv")
        uScale = GLES20.glGetUniformLocation(program, "uScale")
        uOffset = GLES20.glGetUniformLocation(program, "uOffset")
        uTex = GLES20.glGetUniformLocation(program, "uTex")

        val maxSize = IntArray(1).also { GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, it, 0) }[0]
        val images = layers.mapNotNull { layer -> loadTexture(layer, minOf(maxSize, MAX_TEXTURE_SIDE)) }
        val clockGl = LayerGl(clockDepth, newTexture(), 1f, isClock = true)
        clockLayer = clockGl
        clockDrawnMinute = -1L // force a redraw into the new texture
        glLayers = (images + clockGl).sortedBy { it.depth } // draw far to near

        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glEnable(GLES20.GL_BLEND)
        // Android bitmaps are premultiplied, so blend accordingly.
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        lastFrameMs = 0L
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        screenAspect = width.toFloat() / max(height, 1)
        surfaceWidth = width
        surfaceHeight = height
        clockDrawnMinute = -1L // size changed: redraw the clock
    }

    override fun onDrawFrame(gl: GL10?) {
        updateMotion()
        updateClockIfNeeded()

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)

        quad.position(0)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, STRIDE, quad)
        GLES20.glEnableVertexAttribArray(aPos)
        quad.position(2)
        GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, STRIDE, quad)
        GLES20.glEnableVertexAttribArray(aUv)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glUniform1i(uTex, 0)

        val page = if (pageScrollEnabled) (smoothPage - 0.5f) else 0f

        for (l in glLayers) {
            if (l.isClock && (!showClock || clockDrawnMinute < 0)) continue

            // Signed distance from the focus plane decides direction and amount.
            val parallax = l.depth - FOCUS_DEPTH
            val reach = abs(parallax) * (MAX_SHIFT + PAGE_SHIFT / 2f)

            // Cover the screen, then zoom just enough that edges never show.
            var sx: Float
            var sy: Float
            if (l.aspect > screenAspect) {
                sx = l.aspect / screenAspect; sy = 1f
            } else {
                sx = 1f; sy = screenAspect / l.aspect
            }
            val zoom = 1f + reach
            sx *= zoom
            sy *= zoom

            val ox = -smoothX * parallax * MAX_SHIFT * intensity - page * parallax * PAGE_SHIFT
            val oy = smoothY * parallax * MAX_SHIFT * intensity

            GLES20.glUniform2f(uScale, sx, sy)
            GLES20.glUniform2f(uOffset, ox, oy)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, l.texture)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }
    }

    /** Eases the displayed tilt towards the sensor value, independent of frame rate. */
    private fun updateMotion() {
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrameMs == 0L) 0.016f else ((now - lastFrameMs) / 1000f).coerceIn(0f, 0.1f)
        lastFrameMs = now

        val timeConstant = 0.03f + smoothing * 0.35f // seconds
        val a = 1f - exp(-dt / timeConstant)
        smoothX += (tilt.tiltX - smoothX) * a
        smoothY += (tilt.tiltY - smoothY) * a
        smoothPage += (pageOffset - smoothPage) * a
    }

    /** Redraws the clock texture when the minute or the clock style changes. */
    private fun updateClockIfNeeded() {
        val target = clockLayer ?: return
        if (!showClock || surfaceWidth == 0) return
        val minute = System.currentTimeMillis() / 60_000L
        val version = clockStyleVersion
        if (minute == clockDrawnMinute && version == clockDrawnVersion) return

        // Draw at most ~1080 px wide; it is scaled to the screen anyway.
        val scale = minOf(1f, CLOCK_MAX_WIDTH.toFloat() / surfaceWidth)
        val w = (surfaceWidth * scale).toInt().coerceAtLeast(1)
        val h = (surfaceHeight * scale).toInt().coerceAtLeast(1)
        val bitmap = clock.render(w, h, clockFont, clockColor)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, target.texture)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        target.aspect = w.toFloat() / h
        bitmap.recycle()

        clockDrawnMinute = minute
        clockDrawnVersion = version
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
        val bitmap = decodeAsset(layer.assetPath, maxSide) ?: return null
        val texture = newTexture()
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        val aspect = bitmap.width.toFloat() / bitmap.height
        bitmap.recycle()
        return LayerGl(layer.depth, texture, aspect)
    }

    private fun decodeAsset(path: String, maxSide: Int): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.assets.open(path).use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        context.assets.open(path).use { BitmapFactory.decodeStream(it, null, opts) }
    } catch (e: Exception) {
        Log.e(TAG, "Could not load layer $path", e)
        null
    }

    private fun buildProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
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
        val DEFAULT_LAYERS = listOf(
            Layer("layers/sample/back.png", 0.0f),
            Layer("layers/sample/mid.png", 0.45f),
            Layer("layers/sample/front.png", 1.0f),
        )

        /** Clock sits behind the trees but in front of the mountains in the sample. */
        const val DEFAULT_CLOCK_DEPTH = 0.7f

        private const val CLOCK_MAX_WIDTH = 1080

        /** Depth that stays still; nearer layers move one way, farther the other. */
        private const val FOCUS_DEPTH = 0.4f

        /** Largest tilt shift for a layer 1.0 away from the focus, in clip units (2 = screen width). */
        private const val MAX_SHIFT = 0.12f

        /** Extra sideways shift across all home-screen pages. */
        private const val PAGE_SHIFT = 0.10f

        /** Cap texture size to keep memory reasonable on big-screen phones. */
        private const val MAX_TEXTURE_SIDE = 2048

        private const val STRIDE = 4 * 4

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

        private fun floatBufferOf(vararg values: Float): FloatBuffer =
            ByteBuffer.allocateDirect(values.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply { put(values); position(0) }
    }
}
