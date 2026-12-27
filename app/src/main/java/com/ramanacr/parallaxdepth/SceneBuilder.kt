package com.ramanacr.parallaxdepth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Turns one of the user's photos into wallpaper layers:
 *  - finds the main subject on-device ([SubjectFinder]: ML Kit in the Play build, U²-Net-P in the F-Droid build),
 *  - fills the hole it leaves in the background, so nothing doubles when the layers move,
 *  - places the clock so the subject overlaps the digits, and picks light or dark text.
 */
class SceneBuilder(context: Context) {

    private val context: Context = context.applicationContext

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
    private val finder = SubjectFinder(appContext)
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

            finder.find(photo, worker) { foreground, error ->
                if (error != null) Log.w(TAG, "Subject segmentation failed", error)
                finish(photo, foreground, depth, if (error != null) SubjectFinder.FAILED_NOTE else null, done)
            }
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
            val baseline = if (hasSubject) (stats!!.topFraction + 0.08f).coerceIn(0.27f, 0.55f) else 0.40f

            val w = photo.width
            val h = photo.height
            // The segmenter's matte, or nothing when it found no usable subject (the user can still paint one in).
            val seg = if (hasSubject) alphaOf(foreground!!, w, h) else ByteArray(w * h)

            val dir = store.newSceneDir()
            // Kept so the cut can be edited, and redone when the cut gets better.
            File(dir, SceneStore.ORIGINAL).outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            saveGrey(File(dir, SceneStore.SEG), seg, w, h)
            val back = cut(dir, photo, seg, null, depth)
            val bright = brightness(back, baseline) > 150

            val note = failNote ?: if (!hasSubject) "No clear subject in this picture, so the clock is drawn on top. You can paint one in with Edit cut-out in the Studio." else null
            Scene(dir.name, hasSubject, baseline, bright, note)
        }
        main.post { done(result) }
    }

    /**
     * Redoes a scene's cut from its kept original, with the user's [edits] (saved
     * with it; null or blank clears them) and their [own] layers. [done] gets true when
     * there is a subject or a layer.
     */
    fun recut(id: String, edits: ByteArray?, own: List<OwnLayers.Mask>, depth: DepthEstimator?, done: (Result<Boolean>) -> Unit) {
        worker.execute {
            val result = runCatching {
                val dir = store.get(id)?.takeIf { it.canEditCut }?.folder ?: error("This wallpaper has no original photo")
                val editsFile = File(dir, SceneStore.EDITS)
                val photo = decodeOriginal(dir) ?: error("Unreadable original")
                if (edits == null || CutEdits.isBlank(edits)) editsFile.delete()
                else saveGrey(editsFile, edits, photo.width, photo.height)
                for (k in 0 until OwnLayers.MAX) File(dir, SceneStore.ownMask(k)).delete()
                val used = own.filterNot { it.isEmpty }
                used.forEachIndexed { k, m -> saveGrey(File(dir, SceneStore.ownMask(k)), m.alpha, photo.width, photo.height) }
                SceneStore.writeOwnDepths(dir, used.map { it.depth })
                recutBlocking(dir, photo, depth)
                File(dir, SceneStore.FRONT).exists() || used.isNotEmpty()
            }
            main.post { done(result) }
        }
    }

    /** What the cut editor needs: the photo, the automatic matte, the saved edits and the user's own layers. */
    class CutSource(val photo: Bitmap, val matte: ByteArray, val edits: ByteArray, val own: List<OwnLayers.Mask>)

    /** Blocking; call off the main thread. */
    fun loadCutSource(id: String): CutSource? {
        val dir = store.get(id)?.takeIf { it.canEditCut }?.folder ?: return null
        val photo = decodeOriginal(dir) ?: return null
        val w = photo.width
        val h = photo.height
        val matteFile = File(dir, SceneStore.MATTE)
        if (!matteFile.exists()) recutBlocking(dir, photo, null)
        val matte = loadGrey(matteFile, w, h) ?: ByteArray(w * h)
        val edits = loadGrey(File(dir, SceneStore.EDITS), w, h) ?: CutEdits.blank(w * h)
        return CutSource(photo, matte, edits, loadOwn(dir, w, h))
    }

    /** Blocking. Rebuilds front, back, matte, thumbnail (and depth when given) from the kept originals. */
    internal fun recutBlocking(dir: File, photo: Bitmap, depth: DepthEstimator?) {
        val w = photo.width
        val h = photo.height
        val seg = loadGrey(File(dir, SceneStore.SEG), w, h) ?: ByteArray(w * h)
        val edits = loadGrey(File(dir, SceneStore.EDITS), w, h)
        cut(dir, photo, seg, edits, depth, loadOwn(dir, w, h))
    }

    private fun loadOwn(dir: File, w: Int, h: Int): List<OwnLayers.Mask> =
        SceneStore.readOwnDepths(dir).mapIndexedNotNull { k, d ->
            loadGrey(File(dir, SceneStore.ownMask(k)), w, h)?.let { OwnLayers.Mask(it, d) }
        }

    /**
     * Makes and saves the layers: refined cut-out ([MatteRefine]) with the user's edits,
     * the user's [own] layers, the background behind them, the thumbnail and (with [depth]) the depth map.
     * Each file is written under a temporary name first, so a running wallpaper never
     * reads half a file. Returns the background.
     */
    private fun cut(dir: File, photo: Bitmap, seg: ByteArray, edits: ByteArray?, depth: DepthEstimator?, own: List<OwnLayers.Mask> = emptyList()): Bitmap {
        val w = photo.width
        val h = photo.height
        val t0 = android.os.SystemClock.uptimeMillis()
        var tCut = 0L
        var tDepth = 0L
        var planeCount = 0
        val img = IntArray(w * h).also { photo.getPixels(it, 0, w, 0, 0, w, h) }
        val sub = IntArray(w * h) { (seg[it].toInt() and 0xFF) shl 24 }
        val refined = try {
            // The own layers count as subject here, so the background is filled in behind them too.
            MatteRefine.refine(img, sub, w, h, OwnLayers.withEdits(own, edits))
        } catch (e: OutOfMemoryError) {
            Diagnostics.error(context, TAG, "Not enough memory to refine the cut; using the plain one", e)
            null
        }
        val front: Bitmap?
        val back: Bitmap
        if (refined != null) {
            if (refined.keptOriginal) Log.i(TAG, "Busy background: kept the segmenter's matte")
            val solid = refined.front.count { (it ushr 24) > 8 }
            front = if (solid > 0) Bitmap.createBitmap(refined.front, w, h, Bitmap.Config.ARGB_8888) else null
            back = Bitmap.createBitmap(refined.back, w, h, Bitmap.Config.ARGB_8888)
            val matte = ByteArray(w * h) { (refined.matte[it] * 255f).roundToInt().coerceIn(0, 255).toByte() }
            saveGrey(File(dir, SceneStore.MATTE), matte, w, h)
        } else {
            val px = IntArray(w * h) { ((seg[it].toInt() and 0xFF) shl 24) or (img[it] and 0xFFFFFF) }
            front = if (seg.any { it.toInt() != 0 }) Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888) else null
            back = if (front != null) BackgroundFill.behind(photo, front) else photo
        }

        for (k in 0 until OwnLayers.MAX) File(dir, SceneStore.ownImage(k)).delete()
        // Without own layers the subject is all of the front; otherwise it is what they leave over.
        val subject = if (own.isEmpty() || refined == null) front else try {
            splitOwn(dir, img, refined, own, edits, w, h)
        } catch (e: OutOfMemoryError) {
            Diagnostics.error(context, TAG, "Not enough memory for the user's layers; keeping one cut-out", e)
            for (k in 0 until OwnLayers.MAX) File(dir, SceneStore.ownImage(k)).delete()
            front
        }
        if (subject != null) writeAtomic(File(dir, SceneStore.FRONT)) { subject.compress(Bitmap.CompressFormat.PNG, 100, it) }
        else File(dir, SceneStore.FRONT).delete()
        writeAtomic(File(dir, SceneStore.THUMB)) { SceneStore.thumbnail(back, front).compress(Bitmap.CompressFormat.JPEG, 85, it) }
        // Depth: a depth map, and the background split into planes by depth when it has clear steps.
        var far: Bitmap = back
        SceneStore.clearPlanes(dir)
        tCut = android.os.SystemClock.uptimeMillis() - t0
        val estimator = depth?.takeIf { it.isModelReady }
        if (estimator == null) File(dir, SceneStore.DEPTH).delete()
        else runCatching {
            val map = Bitmap.createScaledBitmap(estimator.estimate(back), w, h, true)
            val mpx = IntArray(w * h).also { map.getPixels(it, 0, w, 0, 0, w, h) }
            val bytes = ByteArray(w * h) { ((mpx[it] shr 8) and 0xFF).toByte() }
            val bpx = IntArray(w * h).also { back.getPixels(it, 0, w, 0, 0, w, h) }
            val planes = DepthLayers.split(bpx, bytes, w, h)
            planes.forEachIndexed { k, plane ->
                val depthBmp = Bitmap.createBitmap(IntArray(w * h) { val v = plane.depth[it].toInt() and 0xFF; OPAQUE or (v shl 16) or (v shl 8) or v }, w, h, Bitmap.Config.ARGB_8888)
                writeAtomic(File(dir, SceneStore.planeDepth(k))) { depthBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                val img = Bitmap.createBitmap(plane.argb, w, h, Bitmap.Config.ARGB_8888)
                if (k == 0) far = img
                else writeAtomic(File(dir, SceneStore.planeImage(k))) { img.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            SceneStore.writePlaneOrder(dir, planes.map { it.order })
            planeCount = planes.size
            tDepth = android.os.SystemClock.uptimeMillis() - t0 - tCut
        }.onFailure { Diagnostics.error(context, TAG, "Depth estimate failed", it); SceneStore.clearPlanes(dir) }
        Diagnostics.info(
            context, TAG,
            "Cut ${w}x$h: cut-out ${tCut} ms" + (if (refined?.keptOriginal == true) " (busy background)" else "") +
                (if (estimator != null) ", depth + planes ${tDepth} ms, $planeCount plane(s)" else ", no depth") +
                (if (front == null) ", no subject" else ""),
        )
        File(dir, SceneStore.FILL_V2).createNewFile()
        File(dir, SceneStore.cutMarker(CUT_VERSION)).createNewFile()
        // Written last: a folder counts as a scene once back.jpg exists.
        writeAtomic(File(dir, SceneStore.BACK)) { far.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        return back
    }

    /** Saves the picture of each own layer; returns what is left for the subject, or null if nothing is. */
    private fun splitOwn(dir: File, img: IntArray, refined: MatteRefine.Result, own: List<OwnLayers.Mask>, edits: ByteArray?, w: Int, h: Int): Bitmap? {
        var subject: Bitmap? = null
        OwnLayers.split(img, refined.front, refined.matte, edits, own, w, h) { k, px ->
            val bmp = if (px.any { (it ushr 24) > 8 }) Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888) else null
            if (k == own.size) subject = bmp
            else if (bmp != null) writeAtomic(File(dir, SceneStore.ownImage(k))) { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return subject
    }

    /** The alpha channel of [bmp], scaled to w×h, one byte per pixel. */
    private fun alphaOf(bmp: Bitmap, w: Int, h: Int): ByteArray {
        val src = if (bmp.width == w && bmp.height == h) bmp else Bitmap.createScaledBitmap(bmp, w, h, true)
        val px = IntArray(w * h).also { src.getPixels(it, 0, w, 0, 0, w, h) }
        return ByteArray(w * h) { (px[it] ushr 24).toByte() }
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

    companion object {
        /** Bump when the cut gets better: scenes with a kept original are redone once. */
        const val CUT_VERSION = 6

        /** Saves one byte per pixel as a grey PNG. */
        fun saveGrey(file: File, values: ByteArray, w: Int, h: Int) {
            val px = IntArray(w * h) { val v = values[it].toInt() and 0xFF; OPAQUE or (v shl 16) or (v shl 8) or v }
            writeAtomic(file) { Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }

        /** Reads a grey PNG back as one byte per pixel, scaled to w×h; null if missing. */
        fun loadGrey(file: File, w: Int, h: Int): ByteArray? {
            if (!file.exists()) return null
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            var bmp = BitmapFactory.decodeFile(file.path, opts) ?: return null
            if (bmp.width != w || bmp.height != h) bmp = Bitmap.createScaledBitmap(bmp, w, h, true)
            val px = IntArray(w * h).also { bmp.getPixels(it, 0, w, 0, 0, w, h) }
            return ByteArray(w * h) { ((px[it] shr 8) and 0xFF).toByte() }
        }

        fun decodeOriginal(dir: File): Bitmap? = BitmapFactory.decodeFile(
            File(dir, SceneStore.ORIGINAL).path,
            BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 },
        )

        /** Writes under a temporary name, then renames, so readers never see half a file. */
        fun writeAtomic(file: File, write: (java.io.OutputStream) -> Unit) {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.outputStream().use(write)
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }

        private const val TAG = "SceneBuilder"
        private const val MAX_SIDE = 2048
        private const val MIN_COVERAGE = 0.01f
        private const val MAX_COVERAGE = 0.85f
        private const val OPAQUE = 0xFF000000.toInt()
    }
}
