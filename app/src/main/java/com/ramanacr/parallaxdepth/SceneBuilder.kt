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
            val back = if (hasSubject) fillBehind(photo, foreground!!) else photo
            val bright = brightness(back, baseline) > 150

            val dir = store.newSceneDir()
            if (hasSubject) {
                File(dir, SceneStore.FRONT).outputStream().use { foreground!!.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            depth?.let { estimator ->
                runCatching {
                    val map = estimator.estimate(back)
                    File(dir, SceneStore.DEPTH).outputStream().use { map.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }.onFailure { Log.w(TAG, "Depth estimate failed", it) }
            }
            File(dir, SceneStore.THUMB).outputStream().use {
                thumbnail(back, if (hasSubject) foreground else null).compress(Bitmap.CompressFormat.JPEG, 85, it)
            }
            // Written last: a folder counts as a scene once back.jpg exists.
            File(dir, SceneStore.BACK).outputStream().use { back.compress(Bitmap.CompressFormat.JPEG, 92, it) }

            val note = failNote ?: if (!hasSubject) "No clear subject in this picture, so the clock is drawn on top." else null
            Scene(dir.name, hasSubject, baseline, bright, note)
        }
        main.post { done(result) }
    }

    /** Small picture for the gallery: background with the subject on top. */
    private fun thumbnail(back: Bitmap, front: Bitmap?): Bitmap {
        val w = THUMB_WIDTH
        val h = (w * back.height.toFloat() / back.width).roundToInt()
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val dst = Rect(0, 0, w, h)
        canvas.drawBitmap(back, null, dst, paint)
        front?.let { canvas.drawBitmap(it, null, dst, paint) }
        return out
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

    /**
     * Removes the subject (slightly enlarged) from the photo and fills the hole
     * from the surrounding colours with a push-pull pyramid.
     */
    private fun fillBehind(photo: Bitmap, fg: Bitmap): Bitmap {
        val holes = photo.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(holes)
        val erase = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
        val r = max(2, photo.width / 120).toFloat()
        for (dx in floatArrayOf(-r, 0f, r)) for (dy in floatArrayOf(-r, 0f, r)) {
            canvas.drawBitmap(fg, dx, dy, erase)
        }
        return pushPullFill(holes)
    }

    private fun pushPullFill(src: Bitmap): Bitmap {
        // Push: halve repeatedly. Filtered scaling averages premultiplied pixels,
        // so transparent holes take on the colour of their surroundings.
        val levels = arrayListOf(src)
        var cur = src
        while (cur.width > 8 && cur.height > 8) {
            cur = Bitmap.createScaledBitmap(cur, cur.width / 2, cur.height / 2, true)
            levels.add(cur)
        }
        // Pull: from coarse to fine, draw each finer level over the enlarged coarser one.
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        var acc = levels.last()
        for (i in levels.size - 2 downTo 0) {
            val lvl = levels[i]
            val up = Bitmap.createBitmap(lvl.width, lvl.height, Bitmap.Config.ARGB_8888)
            Canvas(up).apply {
                drawBitmap(acc, null, Rect(0, 0, lvl.width, lvl.height), paint)
                drawBitmap(lvl, 0f, 0f, null)
            }
            acc = up
        }
        // getPixels returns un-premultiplied colours: make every pixel opaque.
        val w = acc.width
        val h = acc.height
        val px = IntArray(w * h)
        acc.getPixels(px, 0, w, 0, 0, w, h)
        for (i in px.indices) px[i] = px[i] or OPAQUE
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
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
        const val THUMB_WIDTH = 270
        const val MIN_COVERAGE = 0.01f
        const val MAX_COVERAGE = 0.85f
        const val OPAQUE = 0xFF000000.toInt()
    }
}
