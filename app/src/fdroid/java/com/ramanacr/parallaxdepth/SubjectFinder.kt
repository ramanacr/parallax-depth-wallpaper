package com.ramanacr.parallaxdepth

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Finds the main subject of a photo. This is the F-Droid version, with U²-Net-P (Apache-2.0,
 * bundled, see assets/models/README.md) on LiteRT, so it needs no Google Play services and no
 * download. The Play version (src/play) has the same members and uses ML Kit.
 */
class SubjectFinder(context: Context) {

    private val assets = context.applicationContext.assets

    /**
     * Calls [done] on [executor] with a picture whose alpha is the subject, or with the error
     * that stopped it. The picture is [SIZE]×[SIZE], whatever the shape of the photo.
     */
    fun find(photo: Bitmap, executor: Executor, done: (Bitmap?, Exception?) -> Unit) {
        executor.execute {
            val found = runCatching { segment(photo) }
            done(found.getOrNull(), found.exceptionOrNull()?.let { it as? Exception ?: RuntimeException(it) })
        }
    }

    private fun segment(photo: Bitmap): Bitmap {
        val px = IntArray(SIZE * SIZE)
        Bitmap.createScaledBitmap(photo, SIZE, SIZE, true).getPixels(px, 0, SIZE, 0, 0, SIZE, SIZE)
        val input = floats(px.size * 3)
        normalise(px).forEach { input.putFloat(it) }
        input.rewind()
        val output = floats(px.size)

        val bytes = assets.open(MODEL).use { it.readBytes() }
        val model = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes)
        model.rewind()
        Interpreter(model, Interpreter.Options().setNumThreads(4)).use { it.run(input, output) }

        output.rewind()
        for (i in px.indices) px[i] = alpha(output.float) shl 24
        return Bitmap.createBitmap(px, SIZE, SIZE, Bitmap.Config.ARGB_8888)
    }

    private fun floats(count: Int) = ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder())

    companion object {
        const val FAILED_NOTE =
            "Couldn't look for the subject in this picture. Showing the clock on top; you can paint one in with Edit cut-out in the Studio."
        const val LICENCE = "U²-Net-P subject model: Apache License 2.0, the U²-Net authors."

        private const val MODEL = "models/u2netp_320.tflite"
        private const val SIZE = 320
        private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)

        /** RGB floats the way U²-Net was trained: scaled by the picture's brightest value, then ImageNet-normalised. */
        internal fun normalise(px: IntArray): FloatArray {
            var top = 1
            for (c in px) top = max(top, max((c shr 16) and 0xFF, max((c shr 8) and 0xFF, c and 0xFF)))
            val out = FloatArray(px.size * 3)
            for (i in px.indices) for (ch in 0..2) {
                val v = (px[i] shr (16 - 8 * ch)) and 0xFF
                out[i * 3 + ch] = (v / top.toFloat() - MEAN[ch]) / STD[ch]
            }
            return out
        }

        /**
         * The model's 0..1 answer as alpha 0..255. Unsure areas are pushed to one side, because
         * [MatteRefine] treats even a faint alpha as part of the subject.
         */
        internal fun alpha(v: Float): Int = (((v - 0.3f) / 0.4f).coerceIn(0f, 1f) * 255f).roundToInt()
    }
}
