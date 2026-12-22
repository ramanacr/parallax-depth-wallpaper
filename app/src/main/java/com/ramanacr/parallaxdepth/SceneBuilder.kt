package com.ramanacr.parallaxdepth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Turns one of the user's photos into wallpaper layers:
 *  - finds the main subject on-device (ML Kit subject segmentation),
 *  - fills the hole it leaves in the background, so nothing doubles when the layers move,
 *  - places the clock so the subject overlaps the digits, and picks light or dark text.
 */
class SceneBuilder(context: Context) {

    /** A built scene, saved in [SceneStore] under [id]. */
    data class Scene(
        val id: String,
        /** A clear subject was found and cut out (it can cover the clock). */
        val hasSubject: Boolean,
        val clockBaseline: Float,
        val brightBehindClock: Boolean,
        /** Something to tell the user, e.g. why no subject was used. */
        val note: String? = null,
    )

    private val appContext = context.applicationContext
    private val store = SceneStore(appContext)
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** @param depth when given (model ready), the background also gets a per-pixel depth map. */
    fun build(uri: Uri, screenAspect: Float, depth: DepthEstimator?, done: (Result<Scene>) -> Unit) {
        worker.execute {
            val photo = try {
                cropToAspect(decode(uri), screenAspect)
            } catch (e: Exception) {
                Log.e(TAG, "Could not open photo", e)
                main.post { done(Result.failure(e)) }
                return@execute
            }

            val segmenter = SubjectSegmentation.getClient(
                SubjectSegmenterOptions.Builder().enableForegroundBitmap().build()
            )
            segmenter.process(InputImage.fromBitmap(photo, 0))
                .addOnSuccessListener(worker) { result ->
                    finish(photo, result.foregroundBitmap, depth, null, done)
                }
                .addOnFailureListener(worker) { e ->
                    // Usually the model is still downloading on first use.
                    Log.w(TAG, "Subject segmentation failed", e)
                    finish(photo, null, depth, "Couldn't find the subject yet (the model may still be downloading). Showing the clock on top; try again in a minute.", done)
                }
                .addOnCompleteListener(worker) { segmenter.close() }
        }
    }

    private fun finish(
        photo: Bitmap,
        foreground: Bitmap?,
        depth: DepthEstimator?,
        failNote: String?,
        done: (Result<Scene>) -> Unit,
    ) {
        val result = runCatching {
            val stats = foreground?.let { subjectStats(it) }
            val hasSubject = stats != null && stats.coverage in MIN_COVERAGE..MAX_COVERAGE

            val baseline = if (hasSubject) {
                (stats!!.topFraction + 0.08f).coerceIn(0.27f, 0.55f)
            } else {
                0.40f
            }
            // Sharper cut (drops see-through parts, keeps glow) and a clean wall behind it.
            val cut = if (hasSubject) refineCut(photo, foreground!!) else null
            val front = cut?.first
            val back = cut?.second ?: photo
            val bright = brightness(back, baseline) > 150

            val dir = store.newSceneDir()
            if (hasSubject) {
                File(dir, SceneStore.FRONT).outputStream().use { front!!.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            depth?.let { estimator ->
                runCatching {
                    val map = estimator.estimate(back)
                    File(dir, SceneStore.DEPTH).outputStream().use { map.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }.onFailure { Log.w(TAG, "Depth estimate failed", it) }
            }
            File(dir, SceneStore.THUMB).outputStream().use {
                SceneStore.thumbnail(back, front).compress(Bitmap.CompressFormat.JPEG, 85, it)
            }
            File(dir, SceneStore.FILL_V2).createNewFile() // background made with the fixed fill
            // Written last: a folder counts as a scene once back.jpg exists.
            File(dir, SceneStore.BACK).outputStream().use { back.compress(Bitmap.CompressFormat.JPEG, 92, it) }

            val note = failNote ?: if (!hasSubject) "No clear subject in this picture, so the clock is drawn on top." else null
            Scene(dir.name, hasSubject, baseline, bright, note)
        }
        main.post { done(result) }
    }

    /** Refined cut-out and background ([MatteRefine]); falls back to the plain fill if it fails. */
    private fun refineCut(photo: Bitmap, subject: Bitmap): Pair<Bitmap, Bitmap> {
        val w = photo.width
        val h = photo.height
        val fg = if (subject.width == w && subject.height == h) subject else Bitmap.createScaledBitmap(subject, w, h, true)
        return try {
            val img = IntArray(w * h).also { photo.getPixels(it, 0, w, 0, 0, w, h) }
            val sub = IntArray(w * h).also { fg.getPixels(it, 0, w, 0, 0, w, h) }
            val r = MatteRefine.refine(img, sub, w, h)
            if (r.keptOriginal) Log.i(TAG, "Busy background: kept the segmenter's matte")
            Bitmap.createBitmap(r.front, w, h, Bitmap.Config.ARGB_8888) to
                Bitmap.createBitmap(r.back, w, h, Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "Not enough memory to refine the cut; using the plain one", e)
            fg to BackgroundFill.behind(photo, fg)
        }
    }

    private class SubjectStats(val coverage: Float, val topFraction: Float)

    /** How much of the picture the subject covers, and where its top edge is. */
    private fun subjectStats(fg: Bitmap): SubjectStats {
        val w = fg.width
        val h = fg.height
        val row = IntArray(w)
        val x0 = (w * 0.15f).toInt()
        val x1 = (w * 0.85f).toInt()
        var solid = 0L
        var sampled = 0L
        var top = -1
        for (y in 0 until h step 2) {
            fg.getPixels(row, 0, w, 0, y, w, 1)
            var centre = 0
            for (x in 0 until w step 2) {
                val opaque = (row[x] ushr 24) > 128
                if (opaque) {
                    solid++
                    if (x in x0 until x1) centre++
                }
                sampled++
            }
            if (top < 0 && centre > (x1 - x0) / 2 * 0.04f) top = y
        }
        val coverage = if (sampled == 0L) 0f else solid.toFloat() / sampled
        return SubjectStats(coverage, if (top < 0) 1f else top.toFloat() / h)
    }

    /** Mean brightness (0..255) of the area the clock covers. */
    private fun brightness(bmp: Bitmap, baseline: Float): Float {
        val y0 = ((baseline - 0.22f).coerceAtLeast(0f) * bmp.height).toInt()
        val y1 = (baseline * bmp.height).toInt().coerceAtMost(bmp.height)
        val x0 = (bmp.width * 0.1f).toInt()
        val x1 = (bmp.width * 0.9f).toInt()
        var sum = 0.0
        var n = 0
        for (y in y0 until y1 step 6) for (x in x0 until x1 step 6) {
            val c = bmp.getPixel(x, y)
            sum += 0.299 * ((c shr 16) and 0xFF) + 0.587 * ((c shr 8) and 0xFF) + 0.114 * (c and 0xFF)
            n++
        }
        return if (n == 0) 0f else (sum / n).toFloat()
    }

    private fun decode(uri: Uri): Bitmap {
        val bmp = if (Build.VERSION.SDK_INT >= 28) {
            val source = ImageDecoder.createSource(appContext.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val longSide = max(info.size.width, info.size.height)
                if (longSide > MAX_SIDE) {
                    val f = MAX_SIDE.toFloat() / longSide
                    decoder.setTargetSize((info.size.width * f).roundToInt(), (info.size.height * f).roundToInt())
                }
            }
        } else {
            val resolver = appContext.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
            resolver.openInputStream(uri).use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: error("Unreadable image")
        }
        return if (bmp.config == Bitmap.Config.ARGB_8888) bmp else bmp.copy(Bitmap.Config.ARGB_8888, false)
    }

    /** Centre-crops to the screen's shape, so clock and subject positions line up with the screen. */
    private fun cropToAspect(bmp: Bitmap, aspect: Float): Bitmap {
        val current = bmp.width.toFloat() / bmp.height
        return if (current > aspect) {
            val w = (bmp.height * aspect).roundToInt()
            Bitmap.createBitmap(bmp, (bmp.width - w) / 2, 0, w, bmp.height)
        } else {
            val h = (bmp.width / aspect).roundToInt()
            Bitmap.createBitmap(bmp, 0, (bmp.height - h) / 2, bmp.width, h)
        }
    }

    private companion object {
        const val TAG = "SceneBuilder"
        const val MAX_SIDE = 2048
        const val MIN_COVERAGE = 0.01f
        const val MAX_COVERAGE = 0.85f
        const val OPAQUE = 0xFF000000.toInt()
    }
}
