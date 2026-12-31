package com.ramanacr.parallaxdepth

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Splits the background into up to three planes by depth (far, middle, near),
 * the way a layered-depth wallpaper does, so that when a nearer plane slides
 * aside it uncovers real-looking picture behind it instead of a smear.
 *
 * Each plane holds its own pixels and everything nearer than it, with what the
 * nearer planes hide filled in from around; the far plane is opaque. Each plane
 * also gets its own depth map, with the hidden part filled from the depth
 * around it, so the filled-in picture moves like the far scene and not like
 * the object that covered it.
 *
 * Where to cut is found from the depth histogram (Otsu's method for two or three
 * classes); a picture without clear depth steps stays one plane. Pure Kotlin on
 * ARGB/byte arrays, so it is unit-tested.
 */
object DepthLayers {

    class Plane(
        /** Unpremultiplied ARGB; opaque for the far plane. */
        val argb: IntArray,
        /** Depth map for this plane, one byte a pixel (255 = nearest). */
        val depth: ByteArray,
        /** Where the plane sits for drawing order (0 far … below the clock's 0.7). */
        val order: Float,
    )

    /** Half-width (in depth, 0..1) of the soft edge between planes. */
    private const val EDGE = 0.02f
    /** Smallest share of the picture a plane may have. */
    private const val MIN_SHARE = 0.06f
    /** How much better (0..1 of the variance) a split must explain the depth to be used. */
    private const val MIN_GAIN_2 = 0.55f
    private const val MIN_GAIN_3 = 0.06f
    private const val BINS = 64

    /**
     * @param back opaque ARGB background (subject already removed), w×h
     * @param depth one byte a pixel, 255 = nearest, same size
     * @return the planes, farthest first; a single plane is just the inputs
     */
    fun split(back: IntArray, depth: ByteArray, w: Int, h: Int, maxPlanes: Int = 3): List<Plane> {
        require(back.size == w * h && depth.size == w * h)
        val cuts = thresholds(depth, maxPlanes)
        if (cuts.isEmpty()) return listOf(Plane(back.copyOf(), depth.copyOf(), 0f))
        val n = w * h
        val d = FloatArray(n) { (depth[it].toInt() and 0xFF) / 255f }
        // cover[k][i]: how much pixel i belongs to plane k or anything nearer (soft at the cut).
        val cover = Array(cuts.size + 1) { k ->
            if (k == 0) FloatArray(n) { 1f } else {
                val t = cuts[k - 1]
                FloatArray(n) { smoothstep(t - EDGE, t + EDGE, d[it]) }
            }
        }
        val margin = max(1, w / 400)
        val planes = ArrayList<Plane>()
        for (k in cover.indices) {
            val nearest = k == cover.lastIndex
            val alpha = cover[k]
            val argb: IntArray
            val dep: ByteArray
            if (nearest) {
                argb = IntArray(n) { (to8(alpha[it]) shl 24) or (back[it] and 0xFFFFFF) }
                dep = depth.copyOf()
            } else {
                // What the nearer planes hide: fill picture and depth from around it.
                val hidden = MatteRefine.dilate(BooleanArray(n) { cover[k + 1][it] > 0.3f }, w, h, margin)
                val plate = MatteRefine.texturedPlate(back, hidden, w, h)
                val grey = IntArray(n) { val v = depth[it].toInt() and 0xFF; OPAQUE or (v shl 16) or (v shl 8) or v }
                val depthPlate = MatteRefine.plate(grey, hidden, w, h)
                argb = IntArray(n) { (to8(alpha[it]) shl 24) or (plate[it] and 0xFFFFFF) }
                dep = ByteArray(n) { (depthPlate[it] and 0xFF).toByte() }
            }
            planes += Plane(argb, dep, order(k, cuts))
        }
        return planes
    }

    /** Depth values (0..1) to cut at, nearest last; empty for a single plane. */
    internal fun thresholds(depth: ByteArray, maxPlanes: Int): List<Float> {
        val hist = DoubleArray(BINS)
        for (b in depth) hist[(b.toInt() and 0xFF) * BINS / 256]++
        val total = depth.size.toDouble()
        for (i in hist.indices) hist[i] /= total
        val mean = hist.indices.sumOf { it * hist[it] }
        val variance = hist.indices.sumOf { (it - mean) * (it - mean) * hist[it] }
        if (variance < 1.0) return emptyList() // flat depth: nothing to split

        // Prefix sums for class weight and mean.
        val p = DoubleArray(BINS + 1); val m = DoubleArray(BINS + 1)
        for (i in 0 until BINS) { p[i + 1] = p[i] + hist[i]; m[i + 1] = m[i] + i * hist[i] }
        fun between(vararg edges: Int): Double? {
            // edges: class boundaries in bins, ascending, between 1 and BINS-1
            var prev = 0; var sum = 0.0
            for (e in edges.toList() + BINS) {
                val wgt = p[e] - p[prev]
                if (wgt < MIN_SHARE) return null
                val mu = (m[e] - m[prev]) / wgt
                sum += wgt * (mu - mean) * (mu - mean)
                prev = e
            }
            return sum / variance
        }
        var best2 = -1.0; var t2 = 0
        for (a in 1 until BINS) between(a)?.let { if (it > best2) { best2 = it; t2 = a } }
        if (best2 < MIN_GAIN_2) return emptyList()
        if (maxPlanes >= 3) {
            var best3 = -1.0; var ta = 0; var tb = 0
            for (a in 1 until BINS - 1) for (b in a + 1 until BINS) between(a, b)?.let { if (it > best3) { best3 = it; ta = a; tb = b } }
            if (best3 - best2 >= MIN_GAIN_3) return listOf(cutAt(hist, ta), cutAt(hist, tb))
        }
        return listOf(cutAt(hist, t2))
    }

    /**
     * The depth to cut at for a class boundary before bin [edge]: halfway between the
     * nearest used bins on either side, so a cut never lands on a crowded depth.
     */
    private fun cutAt(hist: DoubleArray, edge: Int): Float {
        var lo = edge - 1
        while (lo > 0 && hist[lo] == 0.0) lo--
        var hi = edge
        while (hi < BINS - 1 && hist[hi] == 0.0) hi++
        return ((lo + 0.5f) + (hi + 0.5f)) / 2f / BINS
    }

    /** Drawing order of plane k: its depth spread below the clock, which stays in front of the background. */
    private fun order(k: Int, cuts: List<Float>): Float {
        if (k == 0) return 0f
        val lo = cuts[k - 1]
        val hi = if (k < cuts.size) cuts[k] else 1f
        return (0.6f * (lo + hi) / 2f).coerceIn(0.05f, 0.65f)
    }

    private fun smoothstep(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    private fun to8(a: Float) = (a * 255f).roundToInt().coerceIn(0, 255)

    private const val OPAQUE = 0xFF000000.toInt()

}
