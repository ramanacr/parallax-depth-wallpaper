package com.ramanacr.parallaxdepth

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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
        fun union(o: Box?): Box = if (o == null || o.isEmpty) this else if (isEmpty) o
            else Box(min(left, o.left), min(top, o.top), max(right, o.right), max(bottom, o.bottom))
    }

    /**
     * One dab of the brush at ([cx], [cy]) with [radius] in pixels: solid in the
     * middle, fading over the outer third. Restore pushes pixels towards subject,
     * erase towards background; a full-strength dab overrides an earlier opposite one.
     * Returns the pixels touched.
     */
    fun dab(edits: ByteArray, w: Int, h: Int, cx: Float, cy: Float, radius: Float, restore: Boolean): Box {
        val r = max(radius, 0.5f)
        val x0 = max(0, floor(cx - r).toInt()); val x1 = min(w, ceil(cx + r).toInt() + 1)
        val y0 = max(0, floor(cy - r).toInt()); val y1 = min(h, ceil(cy + r).toInt() + 1)
        val solid = r * 0.66f
        for (y in y0 until y1) for (x in x0 until x1) {
            val d = hypot(x + 0.5f - cx, y + 0.5f - cy)
            if (d > r) continue
            val f = if (d <= solid) 1f else 1f - (d - solid) / (r - solid)
            val i = y * w + x
            val e = edits[i].toInt() and 0xFF
            val target = if (restore) 255 else 0
            // Move towards the target by f, but never back past what an earlier dab did.
            val v = (e + (target - e) * f).roundToInt()
            val next = if (restore) max(e, v) else min(e, v)
            edits[i] = next.coerceIn(0, 255).toByte()
        }
        return Box(x0, y0, x1, y1)
    }

    /** Dabs along a line, close enough together that the stroke is smooth. */
    fun line(edits: ByteArray, w: Int, h: Int, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float, restore: Boolean): Box {
        val len = hypot(x1 - x0, y1 - y0)
        val steps = max(1, ceil(len / max(1f, radius / 3f)).toInt())
        var box = Box(0, 0, 0, 0)
        for (k in 1..steps) {
            val t = k / steps.toFloat()
            box = box.union(dab(edits, w, h, x0 + (x1 - x0) * t, y0 + (y1 - y0) * t, radius, restore))
        }
        return box
    }
}
