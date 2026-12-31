package com.ramanacr.parallaxdepth

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Improves the subject cut-out from [SubjectFinder] before the scene is saved.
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
        /** The automatic matte (0..1) before the user's edits; the editor paints on top of it. */
        val matte: FloatArray,
    )

    /** How far (fraction of width) around the subject the wall is re-estimated; wide enough to drop the glow. */
    private const val MARGIN = 0.07f
    /** Size the plate is filled at (it is smooth anyway). */
    private const val WORK_SCALE = 4
    /** Difference (0..1) above the wall's own noise where the subject starts, and over which it fades in. */
    private const val T0 = 0.04f
    private const val ABOVE_NOISE = 0.02f
    private const val SPAN = 0.20f
    /** Above this start level the background is too busy for difference matting. */
    private const val BUSY = 0.12f
    /** Rounds of growing the cut along the subject, and the fewest new pixels worth another round. */
    private const val MAX_GROW = 16
    private const val MIN_GROWTH = 20

    /**
     * @param photo opaque ARGB photo, w×h
     * @param subject unpremultiplied ARGB cut-out from the segmenter, same size (only its alpha is used)
     * @param edits the user's brush strokes, one byte per pixel or null: [CutEdits.NEUTRAL] leaves the
     *   pixel to the automatic cut, higher values force it towards subject, lower towards background
     */
    fun refine(photo: IntArray, subject: IntArray, w: Int, h: Int, edits: ByteArray? = null): Result {
        require(photo.size == w * h && subject.size == w * h && w > 0 && h > 0)
        require(edits == null || edits.size == w * h)
        val n = w * h
        val alpha = FloatArray(n) { ((subject[it] ushr 24) and 0xFF) / 255f }
        val g = max(2, w / 120)
        val auto = autoMatte(photo, alpha, w, h)
        val matte = auto?.first ?: alpha
        val plate = auto?.second

        // The user's strokes have the last word.
        val a2 = if (edits == null) matte else FloatArray(n) { CutEdits.apply(matte[it], edits[it]) }

        // Front: photo colour where solid; in soft pixels (glow) the colour without the wall
        // behind it, F = (I − (1−a)·B) / a. Never the segmenter's own colours.
        val front = IntArray(n)
        for (i in 0 until n) {
            val a = a2[i]
            if (a <= 0.004f) continue
            val p = photo[i]
            val col = if (a > 0.9f || plate == null) p and 0xFFFFFF else {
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

        // Back: refill wherever the subject or its glow reaches, from the real wall right
        // around it (so it matches the light there, e.g. inside an outline), and keep the
        // real wall, with its texture, everywhere else.
        val reach = dilate(BooleanArray(n) { a2[it] > 0.01f }, w, h, g)
        return Result(front, texturedPlate(photo, reach, w, h), auto == null, matte)
    }

    /**
     * The automatic matte by difference against a clean plate, and that plate; null when the
     * background is too busy (or the subject too big) to trust it, so the segmenter's matte is used.
     *
     * The segmenter sometimes finds only part of a thin subject (the top of a neon outline, say).
     * So the cut then grows: anything clearly different from the wall that touches the subject,
     * has colours the subject already has, and is not just a shadow, joins it, and the wall is
     * re-estimated around the larger subject. This repeats until nothing more joins.
     */
    private fun autoMatte(photo: IntArray, alpha: FloatArray, w: Int, h: Int): Pair<FloatArray, IntArray>? {
        val n = w * h
        var seed = BooleanArray(n) { alpha[it] > 0.02f }
        if (seed.none { it }) return FloatArray(n) to IntArray(n) { photo[it] or OPAQUE }
        var pass = pass(photo, alpha, seed, w, h, null) ?: return null
        // Busy background (foliage, a street...): the difference can't tell subject from background.
        if (pass.t0 > BUSY) return null

        val colours = subjectColours(photo, seed, pass.matte)
        var count = seed.count { it }
        for (round in 0 until MAX_GROW) {
            val grow = seed.copyOf()
            for (i in 0 until n) {
                if (!grow[i] && pass.matte[i] > 0.5f && colours[colourKey(photo[i])] && !isShadow(photo[i], pass.plate[i])) grow[i] = true
            }
            val grown = grow.count { it }
            if (grown - count < MIN_GROWTH) break
            val next = pass(photo, alpha, grow, w, h, pass.t0) ?: break
            seed = grow
            count = grown
            pass = next
        }
        return pass.matte to pass.plate
    }

    private class Pass(val matte: FloatArray, val plate: IntArray, val t0: Float)

    /** One estimate of wall and matte around [seed]; null if the band would cover almost everything. */
    private fun pass(photo: IntArray, alpha: FloatArray, seed: BooleanArray, w: Int, h: Int, fixedT0: Float?): Pass? {
        val n = w * h
        // 1. Clean plate: everything within MARGIN of the subject is treated as unknown.
        val r = max(4, (w * MARGIN).roundToInt())
        val band = dilate(seed, w, h, r)
        // A subject filling almost the whole picture leaves too little wall to estimate.
        if (band.count { it } > n * 0.9f) return null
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

        // 3. Noise level (first pass only): how well the plate predicts the real background in
        //    the outer part of the band, where the subject's glow has mostly faded.
        val t0 = fixedT0 ?: run {
            val inner = dilate(seed, w, h, (r * 0.6f).roundToInt())
            val noise = percentile(diff, 0.75f) { band[it] && !inner[it] }
            max(T0, noise + ABOVE_NOISE)
        }

        // 4. Matte: solid where the segmenter is sure, plus whatever differs from the wall.
        val a2 = FloatArray(n)
        for (i in 0 until n) {
            if (!band[i]) continue
            val x = ((diff[i] - t0) / SPAN).coerceIn(0f, 1f)
            val da = x * x * (3 - 2 * x) // smooth fade, so the glow has no hard outer edge
            a2[i] = max(if (alpha[i] > 0.9f) alpha[i] else 0f, da)
        }
        return Pass(a2, plate, t0)
    }

    /** Colour bins (16 levels a channel) found in the subject, widened by one bin each way. */
    private fun subjectColours(photo: IntArray, seed: BooleanArray, matte: FloatArray): BooleanArray {
        val counts = IntArray(4096)
        var total = 0
        for (i in photo.indices) if (seed[i] && matte[i] > 0.5f) { counts[colourKey(photo[i])]++; total++ }
        val min = max(5, (total * 0.0005f).toInt())
        val out = BooleanArray(4096)
        for (k in 0 until 4096) {
            if (counts[k] < min) continue
            val r = k shr 8; val g = (k shr 4) and 15; val b = k and 15
            for (dr in -1..1) for (dg in -1..1) for (db in -1..1) {
                val rr = r + dr; val gg = g + dg; val bb = b + db
                if (rr in 0..15 && gg in 0..15 && bb in 0..15) out[(rr shl 8) or (gg shl 4) or bb] = true
            }
        }
        return out
    }

    internal fun colourKey(c: Int) = (((c shr 20) and 15) shl 8) or (((c shr 12) and 15) shl 4) or ((c shr 4) and 15)

    /** Darker than the wall with the same colour balance: a shadow, which shouldn't pull the cut along. */
    internal fun isShadow(pixel: Int, wall: Int): Boolean {
        val pr = (pixel shr 16) and 0xFF; val pg = (pixel shr 8) and 0xFF; val pb = pixel and 0xFF
        val wr = (wall shr 16) and 0xFF; val wg = (wall shr 8) and 0xFF; val wb = wall and 0xFF
        if (pr + pg + pb >= 0.9f * (wr + wg + wb + 3)) return false
        val r1 = (pr + 1f) / (wr + 1f); val r2 = (pg + 1f) / (wg + 1f); val r3 = (pb + 1f) / (wb + 1f)
        return max(r1, max(r2, r3)) - min(r1, min(r2, r3)) < 0.15f
    }

    /** The photo with [unknown] pixels filled with picture like that around them; opaque. */
    internal fun texturedPlate(photo: IntArray, unknown: BooleanArray, w: Int, h: Int): IntArray =
        TextureFill.fill(photo, unknown, plate(photo, unknown, w, h), w, h)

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
