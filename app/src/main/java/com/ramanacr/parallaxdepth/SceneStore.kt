package com.ramanacr.parallaxdepth

import android.content.Context
import java.io.File

/**
 * Saved scenes on disk: one folder per photo the user turned into a wallpaper,
 *   scenes/<id>/back.jpg   background (subject removed and filled in)
 *   scenes/<id>/front.png  cut-out subject (optional)
 *   scenes/<id>/depth.png  depth map of the background (optional)
 *   scenes/<id>/thumb.jpg  gallery thumbnail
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
            add(Layer(entry.back!!.absolutePath, 0.0f, isFile = true, depthMapPath = entry.depth?.absolutePath))
            entry.front?.let { add(Layer(it.absolutePath, 1.0f, isFile = true)) }
        }
    }

    companion object {
        const val SAMPLE = "sample"
        const val BACK = "back.jpg"
        const val FRONT = "front.png"
        const val DEPTH = "depth.png"
        const val THUMB = "thumb.jpg"
    }
}
