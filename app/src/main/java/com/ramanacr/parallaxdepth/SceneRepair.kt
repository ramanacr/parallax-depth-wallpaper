package com.ramanacr.parallaxdepth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import java.io.File

/**
 * Brings saved scenes up to date. Scenes made in 2.1 or later keep their
 * original photo, so their cut is simply redone when [SceneBuilder.CUT_VERSION]
 * goes up (the user's edits are kept).
 *
 * Older scenes get a one-time repair if made before 2.0.1. Their gap fill could leave
 * black areas behind a large subject, which showed up when the subject moved.
 * The saved cut-out tells exactly where the gap is, so the background is
 * refilled with [BackgroundFill] (and the thumbnail and depth map remade).
 */
object SceneRepair {

    private const val TAG = "SceneRepair"

    /** Blocking; call off the main thread. Returns how many scenes were repaired. */
    fun run(context: Context, depth: DepthEstimator?, use3d: Boolean = false): Int {
        val store = SceneStore(context)
        var repaired = 0
        var builder: SceneBuilder? = null
        for (entry in store.list()) {
            if (entry.isSample) continue
            // Scenes with a kept original: redo the cut once whenever the cut has improved.
            if (entry.canEditCut) {
                val dir = entry.folder!!
                if (File(dir, SceneStore.cutMarker(SceneBuilder.CUT_VERSION)).exists()) continue
                // A scene that has 3D depth waits until the depth model is there, so it keeps its depth.
                val wantsDepth = entry.depth != null || use3d
                if (entry.depth != null && depth?.isModelReady != true) continue
                runCatching {
                    val photo = SceneBuilder.decodeOriginal(dir) ?: return@runCatching
                    val b = builder ?: SceneBuilder(context).also { builder = it }
                    b.recutBlocking(dir, photo, depth?.takeIf { it.isModelReady && wantsDepth })
                    repaired++
                }.onFailure { Log.w(TAG, "Couldn't redo the cut of ${entry.id}", it) }
                continue
            }
            val back = entry.back ?: continue
            val dir = back.parentFile ?: continue
            val marker = File(dir, SceneStore.FILL_V2)
            if (marker.exists()) continue
            val front = entry.front
            if (front == null) { // no subject, so no gap to fill
                marker.createNewFile()
                continue
            }
            runCatching {
                val photo = BitmapFactory.decodeFile(back.path) ?: return@runCatching
                val subject = BitmapFactory.decodeFile(front.path) ?: return@runCatching
                val fixed = BackgroundFill.behind(photo, subject, growScale = 2)

                val tmp = File(dir, "back.tmp")
                tmp.outputStream().use { fixed.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                File(dir, SceneStore.THUMB).outputStream().use {
                    SceneStore.thumbnail(fixed, subject).compress(Bitmap.CompressFormat.JPEG, 85, it)
                }
                if (depth != null && depth.isModelReady && entry.depth != null) {
                    val map = depth.estimate(fixed)
                    File(dir, SceneStore.DEPTH).outputStream().use { map.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
                tmp.renameTo(back)
                marker.createNewFile()
                repaired++
            }.onFailure { Log.w(TAG, "Couldn't repair scene ${entry.id}", it) }
        }
        return repaired
    }
}
