package com.ramanacr.parallaxdepth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import org.tensorflow.lite.Interpreter
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Estimates a depth map for a picture on the phone, with Depth Anything V2
 * Small (Apache-2.0; TensorFlow Lite, float16, 364x364 input). It was chosen
 * by benchmark: closest of the phone-sized models to Apple's Depth Pro on
 * measured depth (NYU Depth V2) and on the user's wallpapers. The model
 * (51 MB) is not bundled in the APK: [download] fetches it once from this
 * app's GitHub repository (branch "models"), after the user agrees.
 * Up to 2.3 the app used MiDaS v2.1 small; that file is removed once the new
 * model is in place.
 */
class DepthEstimator(context: Context) {

    private val modelFile = File(context.applicationContext.filesDir, "models/depth_anything_v2_small_364_fp16.tflite")
    private val oldModelFile = File(context.applicationContext.filesDir, "models/midas_v21_small_256.tflite")

    val isModelReady: Boolean get() = modelFile.length() == MODEL_BYTES

    /** The older MiDaS model is downloaded but not the new one: offer the upgrade. */
    val hasOutdatedModel: Boolean get() = !isModelReady && oldModelFile.exists()

    /** Removes the downloaded model to free 66 MB; scenes keep their depth maps. */
    fun delete() {
        modelFile.delete()
        oldModelFile.delete()
    }

    /** Blocking: call off the main thread. [progress] gets 0..100. */
    fun download(progress: (Int) -> Unit) {
        modelFile.parentFile?.mkdirs()
        val part = File(modelFile.path + ".part")
        val conn = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 30_000
        }
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) error("Download failed: HTTP ${conn.responseCode}")
            conn.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastPct = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val pct = (done * 100 / MODEL_BYTES).toInt()
                        if (pct != lastPct) { lastPct = pct; progress(pct.coerceAtMost(100)) }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        if (part.length() != MODEL_BYTES) {
            part.delete()
            error("Download incomplete")
        }
        part.renameTo(modelFile)
        oldModelFile.delete()
    }

    /**
     * Returns a 364x364 grey depth map: white = near, black = far, lightly
     * smoothed so the displacement shader doesn't tear at hard edges.
     */
    fun estimate(picture: Bitmap): Bitmap {
        val small = Bitmap.createScaledBitmap(picture, SIZE, SIZE, true)
        val px = IntArray(SIZE * SIZE)
        small.getPixels(px, 0, SIZE, 0, 0, SIZE, SIZE)

        val input = ByteBuffer.allocateDirect(SIZE * SIZE * 3 * 4).order(ByteOrder.nativeOrder())
        for (c in px) {
            input.putFloat((((c shr 16) and 0xFF) / 255f - MEAN[0]) / STD[0])
            input.putFloat((((c shr 8) and 0xFF) / 255f - MEAN[1]) / STD[1])
            input.putFloat(((c and 0xFF) / 255f - MEAN[2]) / STD[2])
        }
        input.rewind()
        val output = ByteBuffer.allocateDirect(SIZE * SIZE * 4).order(ByteOrder.nativeOrder())

        Interpreter(modelFile, Interpreter.Options().setNumThreads(4)).use { it.run(input, output) }

        output.rewind()
        val depth = FloatArray(SIZE * SIZE) { output.float }
        var lo = Float.MAX_VALUE
        var hi = -Float.MAX_VALUE
        for (d in depth) { if (d < lo) lo = d; if (d > hi) hi = d }
        val range = (hi - lo).coerceAtLeast(1e-6f)
        for (i in depth.indices) depth[i] = (depth[i] - lo) / range // relative inverse depth: larger = nearer

        // A light blur only: this model's edges are good, and they are what makes the layers.
        val smooth = boxBlur(depth)
        for (i in px.indices) {
            val g = (smooth[i] * 255f).toInt().coerceIn(0, 255)
            px[i] = Color.rgb(g, g, g)
        }
        return Bitmap.createBitmap(px, SIZE, SIZE, Bitmap.Config.ARGB_8888)
    }

    private fun boxBlur(src: FloatArray): FloatArray {
        val out = FloatArray(src.size)
        for (y in 0 until SIZE) for (x in 0 until SIZE) {
            var sum = 0f
            var n = 0
            for (dy in -1..1) for (dx in -1..1) {
                val xx = x + dx
                val yy = y + dy
                if (xx in 0 until SIZE && yy in 0 until SIZE) { sum += src[yy * SIZE + xx]; n++ }
            }
            out[y * SIZE + x] = sum / n
        }
        return out
    }

    private companion object {
        const val MODEL_URL =
            "https://raw.githubusercontent.com/ramanacr/parallax-depth-wallpaper/models/depth_anything_v2_small_364_fp16.tflite"
        const val MODEL_BYTES = 51_329_248L
        const val SIZE = 364
        val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        val STD = floatArrayOf(0.229f, 0.224f, 0.225f)
    }
}
