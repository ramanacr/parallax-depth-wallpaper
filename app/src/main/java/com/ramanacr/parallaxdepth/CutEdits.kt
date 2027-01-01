package com.ramanacr.parallaxdepth

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The user's corrections to a cut-out, one byte per pixel of the original photo:
 * [NEUTRAL] (128) leaves the pixel to the automatic cut, 255 makes it fully
 * subject ("Restore"), 0 fully background ("Erase"), and values between blend,
 * which gives brush strokes soft edges. Pure Kotlin, so it is unit-tested.
 */
object CutEdits {

    const val NEUTRAL = 128

    fun blank(size: Int) = ByteArray(size) { NEUTRAL.toByte() }

    fun isBlank(edits: ByteArray) = edits.all { (it.toInt() and 0xFF) == NEUTRAL }

    /** The final alpha of a pixel whose automatic alpha is [auto] and edit byte is [edit]. */
    fun apply(auto: Float, edit: Byte): Float {
        val e = edit.toInt() and 0xFF
        return when {
            e > NEUTRAL -> max(auto, (e - NEUTRAL) / 127f)
            e < NEUTRAL -> min(auto, e / NEUTRAL.toFloat())
            else -> auto
        }
    }

    /** A rectangle of pixels, right and bottom exclusive. */
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val isEmpty get() = right <= left || bottom <= top
    }

    /**
     * One dab of the brush at ([cx], [cy]) with [radius] in pixels: solid in the
     * middle, fading over the outer third. Restore pushes pixels towards subject,
     * erase towards background; a full-strength dab overrides an earlier opposite one.
     * Returns the pixels touched.
     */
    fun dab(edits: ByteArray, w: Int, h: Int, cx: Float, cy: Float, radius: Float, restore: Boolean): Box =
        line(edits, w, h, cx, cy, cx, cy, radius, restore)

    /** Calls [f] with the index in a picture [w] wide and the strength (0..1) of each selected pixel. */
    inline fun forSelected(w: Int, sel: MagicLasso.Selection, f: (Int, Float) -> Unit) {
        val b = sel.box
        val bw = b.right - b.left
        for (y in b.top until b.bottom) for (x in b.left until b.right) {
            val s = sel.mask[(y - b.top) * bw + x - b.left].toInt() and 0xFF
            if (s != 0) f(y * w + x, s / 255f)
        }
    }

    /** The same along a line. */
    fun line(edits: ByteArray, w: Int, h: Int, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float, restore: Boolean): Box {
        val target = if (restore) 255 else 0
        return stroke(w, h, x0, y0, x1, y1, radius) { i, f ->
            val e = edits[i].toInt() and 0xFF
            edits[i] = (e + (target - e) * f).roundToInt().coerceIn(0, 255).toByte()
        }
    }

    /**
     * Calls [f] once for each pixel under a stroke from ([x0], [y0]) to ([x1], [y1]), with the brush's
     * strength there (0..1). One pass over the stroke, so a wide brush stays quick.
     */
    inline fun stroke(w: Int, h: Int, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float, f: (Int, Float) -> Unit): Box {
        val r = max(radius, 0.5f)
        val left = max(0, floor(min(x0, x1) - r).toInt()); val right = min(w, ceil(max(x0, x1) + r).toInt() + 1)
        val top = max(0, floor(min(y0, y1) - r).toInt()); val bottom = min(h, ceil(max(y0, y1) + r).toInt() + 1)
        val solid = r * 0.66f
        val dx = x1 - x0; val dy = y1 - y0
        val len2 = dx * dx + dy * dy
        for (y in top until bottom) for (x in left until right) {
            val px = x + 0.5f - x0; val py = y + 0.5f - y0
            val t = if (len2 == 0f) 0f else min(1f, max(0f, (px * dx + py * dy) / len2))
            val ex = px - t * dx; val ey = py - t * dy
            val d2 = ex * ex + ey * ey
            if (d2 > r * r) continue
            f(y * w + x, if (d2 <= solid * solid) 1f else 1f - (sqrt(d2) - solid) / (r - solid))
        }
        return Box(left, top, right, bottom)
    }
}
