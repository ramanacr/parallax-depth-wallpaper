package com.ramanacr.parallaxdepth

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Improves the subject cut-out from ML Kit before the scene is saved.
 *
 * The segmenter returns a silhouette. For solid subjects that is fine, but for
 * thin or glowing ones (a neon outline, a lamp, a wire, a halo of light) it
 * marks the whole outline as subject, including the wall seen *through* it, and
 * leaves the glow behind on the background. When the layers move, that shows
 * as a smeared patch of wall riding with the subject and a ghost glow left on
 * the wall.
 *
 * Fix ("difference matting"): estimate the empty wall around the subject (a
 * clean plate, filled with [HoleFill] from well outside the subject), then keep
 * as subject only what actually differs from that wall. The see-through inside
 * drops out, the glow joins the subject with partial alpha, and the glow's true
 * colour is recovered from I = a·F + (1−a)·B. The background gets the clean
 * plate wherever the subject or its glow reached, so nothing of it is left behind.
 *
 * Pure Kotlin on ARGB int arrays, so it is unit-tested on the JVM.
 */
object MatteRefine {

    class Result(
        /** Unpremultiplied ARGB cut-out: alpha = refined matte, colour = recovered subject colour. */
        val front: IntArray,
        /** Opaque ARGB background with the subject and its glow replaced by the clean plate. */
        val back: IntArray,
        /** True when the background was too busy to trust the difference, so the segmenter's matte was kept. */
        val keptOriginal: Boolean,
    )

    /** How far (fraction of width) around the subject the wall is re-estimated; wide enough to drop the glow. */
    private const val MARGIN = 0.07f
    /** Size the plate is filled at (it is smooth anyway). */
    private const val WORK_SCALE = 4
    /** Difference (0..1) below which a pixel counts as plain wall, and above which as fully subject. */
    private const val T0 = 0.06f
    private const val SPAN = 0.16f
    /** Above this noise level the background is too busy for difference matting. */
    private const val BUSY = 0.12f

    /**
     * @param photo opaque ARGB photo, w×h
     * @param subject unpremultiplied ARGB cut-out from the segmenter, same size (only its alpha is used)
     */
    fun refine(photo: IntArray, subject: IntArray, w: Int, h: Int): Result {
        require(photo.size == w * h && subject.size == w * h && w > 0 && h > 0)
        val n = w * h
        val alpha = FloatArray(n) { ((subject[it] ushr 24) and 0xFF) / 255f }

        // 1. Clean plate: everything within MARGIN of the subject is treated as unknown.
        val r = max(4, (w * MARGIN).roundToInt())
        val seed = BooleanArray(n) { alpha[it] > 0.02f }
        val band = dilate(seed, w, h, r)
        val g = max(2, w / 120)
        // A subject filling almost the whole picture leaves too little wall to estimate.
        if (band.count { it } > n * 0.9f) return plain(photo, alpha, subject, w, h, g)
        val plate = plate(photo, band, w, h)

        // 2. How much each pixel differs from the wall (max channel), smoothed against noise.
        val diff = FloatArray(n)
        for (i in 0 until n) {
            val a = photo[i]; val b = plate[i]
            val d = max(
                abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)),
                max(abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)), abs((a and 0xFF) - (b and 0xFF))),
            )
            diff[i] = d / 255f
        }
        val br = max(2, (2f * w / 540f).roundToInt())
        boxBlur(diff, w, h, br)
        boxBlur(diff, w, h, br)

        // 3. Noise level: how well the plate predicts the real background in the outer
        //    part of the band, where the subject's glow has mostly faded.
        val inner = dilate(seed, w, h, (r * 0.6f).roundToInt())
        val noise = percentile(diff, 0.75f) { band[it] && !inner[it] }
        val t0 = max(T0, noise + 0.03f)
        // Busy background (foliage, a street...): the difference can't tell subject from
        // background, so keep the segmenter's matte and fill only a narrow gap, as before.
        if (t0 > BUSY) return plain(photo, alpha, subject, w, h, g)

        // 4. Refined matte.
        val a2 = FloatArray(n)
        for (i in 0 until n) {
            if (!band[i]) continue
            val da = ((diff[i] - t0) / SPAN).coerceIn(0f, 1f)
            a2[i] = max(if (alpha[i] > 0.9f) alpha[i] else 0f, da)
        }

        // 5. Front: recovered colour of soft pixels, F = (I − (1−a)·B) / a.
        val front = IntArray(n)
        for (i in 0 until n) {
            val a = a2[i]
            if (a <= 0.004f) continue
            val p = photo[i]
            val col = if (a > 0.9f) p and 0xFFFFFF else {
                val q = plate[i]
                val k = max(a, 0.05f)
                fun ch(s: Int): Int {
                    val iv = (p shr s) and 0xFF
                    val bv = (q shr s) and 0xFF
                    return ((iv - (1 - a) * bv) / k).roundToInt().coerceIn(0, 255)
                }
                (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
            }
            front[i] = ((a * 255f).roundToInt().coerceIn(0, 255) shl 24) or col
        }

        // 6. Back: the wall is smooth here (low noise), so the plate is used over the whole
        //    band; that also removes the faint outer glow, too weak to join the subject.
        return Result(front, blend(photo, plate, band, w, h, g), false)
    }

    /** The segmenter's matte as it is, and the old narrow fill behind it. */
    private fun plain(photo: IntArray, alpha: FloatArray, subject: IntArray, w: Int, h: Int, g: Int): Result {
        val n = w * h
        val gap = dilate(BooleanArray(n) { alpha[it] > 0.01f }, w, h, g)
        val plate = plate(photo, gap, w, h)
        return Result(subject.copyOf(), blend(photo, plate, gap, w, h, g), true)
    }

    /** Photo with [plate] over [where], edges feathered. */
    private fun blend(photo: IntArray, plate: IntArray, where: BooleanArray, w: Int, h: Int, g: Int): IntArray {
        val n = w * h
        val mix = FloatArray(n) { if (where[it]) 1f else 0f }
        val fr = max(1, (g * 0.7f).roundToInt())
        boxBlur(mix, w, h, fr)
        boxBlur(mix, w, h, fr)
        // Never let feathering show the subject: inside [where] stays fully plate.
        for (i in 0 until n) if (where[i]) mix[i] = 1f
        val back = IntArray(n)
        for (i in 0 until n) {
            val m = mix[i]
            val p = photo[i]
            back[i] = if (m <= 0f) p or OPAQUE else {
                val q = plate[i]
                fun ch(s: Int) = (((p shr s) and 0xFF) * (1 - m) + ((q shr s) and 0xFF) * m).roundToInt().coerceIn(0, 255)
                OPAQUE or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
            }
        }
        return back
    }

    /** The photo with [unknown] pixels filled smoothly from the rest; opaque. */
    internal fun plate(photo: IntArray, unknown: BooleanArray, w: Int, h: Int): IntArray {
        val sw = max(1, (w + WORK_SCALE - 1) / WORK_SCALE)
        val sh = max(1, (h + WORK_SCALE - 1) / WORK_SCALE)
        val small = IntArray(sw * sh)
        for (y in 0 until sh) for (x in 0 until sw) {
            var sr = 0; var sg = 0; var sb = 0; var known = 0; var total = 0
            for (dy in 0 until WORK_SCALE) for (dx in 0 until WORK_SCALE) {
                val px = x * WORK_SCALE + dx
                val py = y * WORK_SCALE + dy
                if (px >= w || py >= h) continue
                total++
                val i = py * w + px
                if (unknown[i]) continue
                val c = photo[i]
                sr += (c shr 16) and 0xFF; sg += (c shr 8) and 0xFF; sb += c and 0xFF; known++
            }
            small[y * sw + x] = if (known == 0) 0 else
                ((known * 255 / total) shl 24) or ((sr / known) shl 16) or ((sg / known) shl 8) or (sb / known)
        }
        val filled = HoleFill.fill(small, sw, sh)
        val out = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (!unknown[i]) { out[i] = photo[i] or OPAQUE; continue }
            // Bilinear sample of the small fill at this pixel's centre.
            val u = ((x + 0.5f) / WORK_SCALE - 0.5f).coerceIn(0f, (sw - 1).toFloat())
            val v = ((y + 0.5f) / WORK_SCALE - 0.5f).coerceIn(0f, (sh - 1).toFloat())
            val x0 = u.toInt(); val y0 = v.toInt()
            val x1 = min(x0 + 1, sw - 1); val y1 = min(y0 + 1, sh - 1)
            val fx = u - x0; val fy = v - y0
            fun ch(s: Int): Int {
                fun at(xx: Int, yy: Int) = (filled[yy * sw + xx] shr s) and 0xFF
                val top = at(x0, y0) * (1 - fx) + at(x1, y0) * fx
                val bot = at(x0, y1) * (1 - fx) + at(x1, y1) * fx
                return (top * (1 - fy) + bot * fy).roundToInt().coerceIn(0, 255)
            }
            out[i] = OPAQUE or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
        return out
    }

    /** Square dilation of radius [r] (a pixel is set if any pixel within r in x and y is). */
    internal fun dilate(mask: BooleanArray, w: Int, h: Int, r: Int): BooleanArray {
        if (r <= 0) return mask.copyOf()
        val rows = BooleanArray(w * h)
        val pre = IntArray(max(w, h) + 1)
        for (y in 0 until h) {
            for (x in 0 until w) pre[x + 1] = pre[x] + if (mask[y * w + x]) 1 else 0
            for (x in 0 until w) rows[y * w + x] = pre[min(w, x + r + 1)] - pre[max(0, x - r)] > 0
        }
        val out = BooleanArray(w * h)
        for (x in 0 until w) {
            for (y in 0 until h) pre[y + 1] = pre[y] + if (rows[y * w + x]) 1 else 0
            for (y in 0 until h) out[y * w + x] = pre[min(h, y + r + 1)] - pre[max(0, y - r)] > 0
        }
        return out
    }

    /** In-place box blur of radius [r] (edges average over the pixels that exist). */
    internal fun boxBlur(a: FloatArray, w: Int, h: Int, r: Int) {
        val pre = DoubleArray(max(w, h) + 1)
        for (y in 0 until h) {
            for (x in 0 until w) pre[x + 1] = pre[x] + a[y * w + x]
            for (x in 0 until w) {
                val lo = max(0, x - r); val hi = min(w, x + r + 1)
                a[y * w + x] = ((pre[hi] - pre[lo]) / (hi - lo)).toFloat()
            }
        }
        for (x in 0 until w) {
            for (y in 0 until h) pre[y + 1] = pre[y] + a[y * w + x]
            for (y in 0 until h) {
                val lo = max(0, y - r); val hi = min(h, y + r + 1)
                a[y * w + x] = ((pre[hi] - pre[lo]) / (hi - lo)).toFloat()
            }
        }
    }

    /** The [q] quantile of [values] over the pixels [where] is true; 0 if none. */
    private inline fun percentile(values: FloatArray, q: Float, where: (Int) -> Boolean): Float {
        val hist = IntArray(256)
        var count = 0
        for (i in values.indices) if (where(i)) {
            hist[(values[i] * 255f).roundToInt().coerceIn(0, 255)]++
            count++
        }
        if (count == 0) return 0f
        val target = (count * q).toInt()
        var acc = 0
        for (b in 0 until 256) {
            acc += hist[b]
            if (acc > target) return b / 255f
        }
        return 1f
    }

    private const val OPAQUE = 0xFF000000.toInt()
}
