package com.ramanacr.parallaxdepth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import java.io.File
import kotlin.math.roundToInt

/**
 * Saved scenes on disk: one folder per photo the user turned into a wallpaper,
 *   scenes/<id>/back.jpg   background (subject removed and filled in)
 *   scenes/<id>/front.png  cut-out subject (optional)
 *   scenes/<id>/depth.png  depth map of the background (optional)
 *   scenes/<id>/thumb.jpg  gallery thumbnail
 *   scenes/<id>/original.jpg, seg.png  the photo and the segmenter's matte (2.1+), so the cut can be redone
 *   scenes/<id>/matte.png  automatic matte before the user's edits; edits.png  the user's brush strokes
 *   scenes/<id>/own{k}.png, own{k}_mask.png, own.txt  layers the user made (2.7+), what they marked, and their depths
 * The built-in sample is the scene [SAMPLE] and lives in the APK's assets.
 */
class SceneStore(context: Context) {

    private val root = File(context.applicationContext.filesDir, "scenes")

    class Entry(val id: String, private val dir: File?) {
        val isSample get() = dir == null
        val back get() = dir?.let { File(it, BACK) }
        val front get() = dir?.let { File(it, FRONT) }?.takeIf { it.exists() }
        val depth get() = dir?.let { File(it, DEPTH) }?.takeIf { it.exists() }
        val thumb get() = dir?.let { File(it, THUMB) }?.takeIf { it.exists() }
        val folder get() = dir
        /** Made in 2.1 or later: the original photo is kept, so the cut-out can be edited and redone. */
        val canEditCut get() = dir?.let { File(it, ORIGINAL).exists() && File(it, SEG).exists() } == true
    }

    /** Newest first, with the sample last. */
    fun list(): List<Entry> {
        val saved = root.listFiles { f -> f.isDirectory && File(f, BACK).exists() }
            ?.sortedByDescending { it.name }
            ?.map { Entry(it.name, it) }
            .orEmpty()
        return saved + Entry(SAMPLE, null)
    }

    fun get(id: String): Entry? =
        if (id == SAMPLE) Entry(SAMPLE, null)
        else File(root, id).takeIf { File(it, BACK).exists() }?.let { Entry(id, it) }

    /** A fresh, empty folder for a scene being built. */
    fun newSceneDir(): File = File(root, System.currentTimeMillis().toString()).apply { mkdirs() }

    fun delete(id: String) {
        if (id != SAMPLE) File(root, id).deleteRecursively()
    }

    fun layers(id: String): List<Layer> {
        val entry = get(id)
        if (entry == null || entry.isSample) return ParallaxRenderer.SAMPLE_LAYERS
        return buildList {
            // The file times are part of the layer, so a repaired picture reloads.
            val back = entry.back!!
            add(Layer(back.absolutePath, 0.0f, isFile = true, depthMapPath = entry.depth?.absolutePath, version = back.lastModified()))
            // Nearer background planes (2.3+), each with its own depth map.
            val dir = back.parentFile!!
            readPlaneOrder(dir).forEachIndexed { k, order ->
                if (k == 0) return@forEachIndexed
                val img = File(dir, planeImage(k))
                val dep = File(dir, planeDepth(k))
                if (img.exists() && dep.exists()) {
                    add(Layer(img.absolutePath, order, isFile = true, depthMapPath = dep.absolutePath, version = img.lastModified()))
                }
            }
            readOwnDepths(dir).forEachIndexed { k, depth ->
                val img = File(dir, ownImage(k))
                if (img.exists()) {
                    add(Layer(img.absolutePath, OwnLayers.order(depth), isFile = true, version = img.lastModified(), move = depth))
                }
            }
            entry.front?.let { add(Layer(it.absolutePath, 1.0f, isFile = true, version = it.lastModified())) }
        }
    }

    companion object {
        const val SAMPLE = "sample"
        const val BACK = "back.jpg"
        const val FRONT = "front.png"
        const val DEPTH = "depth.png"
        const val THUMB = "thumb.jpg"
        /** Marks a background made (or repaired) with the gap fill that can't leave black areas. */
        const val FILL_V2 = "fill_v2"
        const val ORIGINAL = "original.jpg"
        const val SEG = "seg.png"
        const val MATTE = "matte.png"
        const val EDITS = "edits.png"
        /** Depth plane k (k ≥ 1) of the background, and plane k's depth map (plane 0's is depth.png). */
        fun planeImage(k: Int) = "plane$k.png"
        fun planeDepth(k: Int) = if (k == 0) DEPTH else "plane${k}_depth.png"
        private const val PLANES = "planes.txt"

        fun writePlaneOrder(dir: File, orders: List<Float>) {
            File(dir, PLANES).writeText(orders.joinToString(","))
        }

        fun readPlaneOrder(dir: File): List<Float> =
            File(dir, PLANES).takeIf { it.exists() }?.readText()?.split(',')?.mapNotNull { it.trim().toFloatOrNull() } ?: emptyList()

        /** Removes the nearer planes (not depth.png), e.g. before they are made again. */
        fun clearPlanes(dir: File) {
            File(dir, PLANES).delete()
            for (k in 1..4) { File(dir, planeImage(k)).delete(); File(dir, planeDepth(k)).delete() }
        }

        /** The user's own layer k (k ≥ 0): its picture and what the user marked. */
        fun ownImage(k: Int) = "own$k.png"
        fun ownMask(k: Int) = "own${k}_mask.png"
        private const val OWN = "own.txt"

        fun writeOwnDepths(dir: File, depths: List<Float>) {
            if (depths.isEmpty()) File(dir, OWN).delete() else File(dir, OWN).writeText(depths.joinToString(","))
        }

        fun readOwnDepths(dir: File): List<Float> =
            File(dir, OWN).takeIf { it.exists() }?.readText()?.split(',')?.mapNotNull { it.trim().toFloatOrNull() } ?: emptyList()

        /** Marks a cut made with the current [SceneBuilder.CUT_VERSION]; older ones are redone. */
        fun cutMarker(version: Int) = "cut_v$version"

        /** Small picture for the gallery: background with the subject on top. */
        fun thumbnail(back: Bitmap, front: Bitmap?): Bitmap {
            val w = 270
            val h = (w * back.height.toFloat() / back.width).roundToInt()
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            val dst = Rect(0, 0, w, h)
            canvas.drawBitmap(back, null, dst, paint)
            front?.let { canvas.drawBitmap(it, null, dst, paint) }
            return out
        }
    }
}
