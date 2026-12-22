package com.ramanacr.parallaxdepth

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Fills transparent holes in a picture from the colours around them
 * ("push-pull"). Pure Kotlin on ARGB int arrays, so it is unit-tested.
 *
 * Push: halve the picture repeatedly, averaging only pixels that have colour
 * (weighted by alpha), until a level has no empty pixel left. Pull: from the
 * coarsest level back up, each empty pixel takes the smoothly enlarged colour
 * of the level above. The result is fully opaque: nothing can come out black
 * because it was never reached, however big the hole.
 */
object HoleFill {

    fun fill(px: IntArray, w: Int, h: Int): IntArray {
        require(px.size == w * h && w > 0 && h > 0)
        // Level 0: colour and weight (alpha) of every pixel.
        val levels = ArrayList<Level>()
        var cur = Level.of(px, w, h)
        levels += cur
        while (cur.hasHoles() && (cur.w > 1 || cur.h > 1)) {
            cur = cur.half()
            levels += cur
        }
        // Nothing known at all: plain black rather than garbage.
        if (cur.hasHoles()) cur.fillHolesWith(0f, 0f, 0f)

        for (i in levels.size - 2 downTo 0) levels[i].fillFrom(levels[i + 1])
        return levels[0].toArgb()
    }

    /** Colours as unpremultiplied 0..255 floats, plus a weight 0..1 (how much of the pixel is known). */
    private class Level(val w: Int, val h: Int, val r: FloatArray, val g: FloatArray, val b: FloatArray, val wt: FloatArray) {

        fun hasHoles(): Boolean = wt.any { it <= 0f }

        /** Half size; each pixel is the weighted average of its (up to) 4 children. */
        fun half(): Level {
            val nw = max(1, (w + 1) / 2)
            val nh = max(1, (h + 1) / 2)
            val out = Level(nw, nh, FloatArray(nw * nh), FloatArray(nw * nh), FloatArray(nw * nh), FloatArray(nw * nh))
            for (y in 0 until nh) for (x in 0 until nw) {
                var sr = 0f; var sg = 0f; var sb = 0f; var sw = 0f; var n = 0
                for (dy in 0..1) for (dx in 0..1) {
                    val sx = x * 2 + dx
                    val sy = y * 2 + dy
                    if (sx >= w || sy >= h) continue
                    val i = sy * w + sx
                    val q = wt[i]
                    sr += r[i] * q; sg += g[i] * q; sb += b[i] * q; sw += q; n++
                }
                val o = y * nw + x
                if (sw > 0f) {
                    out.r[o] = sr / sw; out.g[o] = sg / sw; out.b[o] = sb / sw
                    out.wt[o] = (sw / n).coerceAtMost(1f)
                }
            }
            return out
        }

        fun fillHolesWith(cr: Float, cg: Float, cb: Float) {
            for (i in wt.indices) if (wt[i] <= 0f) { r[i] = cr; g[i] = cg; b[i] = cb; wt[i] = 1f }
        }

        /**
         * Blends each pixel with the enlarged coarser level by how much of it is
         * unknown: empty pixels take the coarse colour, partly known ones mix.
         */
        fun fillFrom(coarse: Level) {
            for (y in 0 until h) for (x in 0 until w) {
                val i = y * w + x
                val known = wt[i]
                if (known >= 1f) continue
                // Bilinear sample of the coarse level at this pixel's centre.
                val u = ((x + 0.5f) / 2f - 0.5f).coerceIn(0f, (coarse.w - 1).toFloat())
                val v = ((y + 0.5f) / 2f - 0.5f).coerceIn(0f, (coarse.h - 1).toFloat())
                val x0 = u.toInt(); val y0 = v.toInt()
                val x1 = minOf(x0 + 1, coarse.w - 1); val y1 = minOf(y0 + 1, coarse.h - 1)
                val fx = u - x0; val fy = v - y0
                fun s(a: FloatArray): Float {
                    val top = a[y0 * coarse.w + x0] * (1 - fx) + a[y0 * coarse.w + x1] * fx
                    val bot = a[y1 * coarse.w + x0] * (1 - fx) + a[y1 * coarse.w + x1] * fx
                    return top * (1 - fy) + bot * fy
                }
                val k = known.coerceIn(0f, 1f)
                r[i] = r[i] * k + s(coarse.r) * (1 - k)
                g[i] = g[i] * k + s(coarse.g) * (1 - k)
                b[i] = b[i] * k + s(coarse.b) * (1 - k)
                wt[i] = 1f
            }
        }

        fun toArgb(): IntArray = IntArray(w * h) { i ->
            (0xFF shl 24) or (c(r[i]) shl 16) or (c(g[i]) shl 8) or c(b[i])
        }

        private fun c(v: Float) = v.roundToInt().coerceIn(0, 255)

        companion object {
            fun of(px: IntArray, w: Int, h: Int): Level {
                val n = w * h
                val l = Level(w, h, FloatArray(n), FloatArray(n), FloatArray(n), FloatArray(n))
                for (i in 0 until n) {
                    val c = px[i]
                    l.r[i] = ((c shr 16) and 0xFF).toFloat()
                    l.g[i] = ((c shr 8) and 0xFF).toFloat()
                    l.b[i] = (c and 0xFF).toFloat()
                    l.wt[i] = ((c ushr 24) and 0xFF) / 255f
                }
                return l
            }
        }
    }
}

/** Android side: removes the subject from a photo and fills the gap with [HoleFill]. */
object BackgroundFill {

    /** Works at a quarter of the size: a filled gap is smooth anyway, and it keeps memory low. */
    private const val WORK_SCALE = 4

    /**
     * Returns [photo] with the area under [subject] (slightly enlarged) refilled
     * from its surroundings. Fully opaque; pixels outside the gap are unchanged.
     * [growScale] widens the gap (repairs use 2, to also replace any dark edge left by JPEG).
     */
    fun behind(photo: Bitmap, subject: Bitmap, growScale: Int = 1): Bitmap {
        // 1. Cut the subject (grown a little) out of a copy of the photo.
        val holes = photo.copy(Bitmap.Config.ARGB_8888, true)
        val erase = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
        val canvas = Canvas(holes)
        val dst = Rect(0, 0, photo.width, photo.height)
        val grow = max(2, photo.width / 120) * growScale
        for (dx in intArrayOf(-grow, 0, grow)) for (dy in intArrayOf(-grow, 0, grow)) {
            canvas.drawBitmap(subject, null, Rect(dst.left + dx, dst.top + dy, dst.right + dx, dst.bottom + dy), erase)
        }

        // 2. Fill the gaps on a small copy. getPixels gives unpremultiplied colours,
        //    which is what HoleFill expects (alpha = how much of the pixel is known).
        val sw = max(1, photo.width / WORK_SCALE)
        val sh = max(1, photo.height / WORK_SCALE)
        val small = Bitmap.createScaledBitmap(holes, sw, sh, true)
        val px = IntArray(sw * sh)
        small.getPixels(px, 0, sw, 0, 0, sw, sh)
        val filled = Bitmap.createBitmap(HoleFill.fill(px, sw, sh), sw, sh, Bitmap.Config.ARGB_8888)

        // 3. Full size: enlarged fill underneath, the untouched photo on top.
        val out = Bitmap.createBitmap(photo.width, photo.height, Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            drawBitmap(filled, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
            drawBitmap(holes, 0f, 0f, null)
        }
        small.recycle()
        filled.recycle()
        holes.recycle()
        return out
    }
}
