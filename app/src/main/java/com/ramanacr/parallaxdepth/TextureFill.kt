package com.ramanacr.parallaxdepth

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Fills the hole a subject leaves with picture that looks like its surroundings
 * (waves, leaves, bricks), not with a smooth blur like [HoleFill]. Plain surroundings keep the smooth fill.
 *
 * For every small patch in the hole it finds the most similar patch of the real
 * picture and copies from there, from coarse to fine ("PatchMatch" search with
 * patch voting). The search runs on a small copy; the copying itself is done at
 * full size, so the detail is as sharp as the photo.
 *
 * Pure Kotlin on ARGB int arrays, with a fixed random seed, so the same photo
 * always gives the same result and it can be unit-tested.
 */
object TextureFill {

    /** Patch radius (7×7 patches) and longest side of the copy the search runs on. */
    private const val R = 3
    private const val SEARCH_SIDE = 700
    private const val COARSEST = 24
    private const val SEARCHES = 4
    private const val NEARBY = 16

    /**
     * @param photo ARGB, w×h (alpha ignored)
     * @param unknown the hole
     * @param smooth the photo with the hole filled smoothly ([MatteRefine.plate]): the starting
     *   point, and the result when the picture has too little left to copy from
     * @return opaque ARGB; pixels outside the hole are the photo's
     */
    fun fill(photo: IntArray, unknown: BooleanArray, smooth: IntArray, w: Int, h: Int): IntArray {
        require(photo.size == w * h && unknown.size == w * h && smooth.size == w * h)
        if (unknown.none { it }) return smooth
        val step = max(1, (max(w, h) + SEARCH_SIDE - 1) / SEARCH_SIDE)

        val levels = ArrayList<Level>()
        levels += Level.shrink(smooth, unknown, w, h, step)
        // A plain wall or an out-of-focus background: the smooth fill is right, and has no seams.
        if (levels[0].roughness() < PLAIN) return smooth
        while (min(levels.last().w, levels.last().h) / 2 >= COARSEST) levels += levels.last().half()
        // Coarse levels where the hole leaves nothing to copy are of no use.
        while (levels.isNotEmpty() && levels.last().sources.size < MIN_SOURCES) levels.removeAt(levels.lastIndex)
        if (levels.isEmpty()) return smooth

        val rnd = Rnd()
        var map: IntArray? = null
        for (k in levels.lastIndex downTo 0) {
            val level = levels[k]
            map = if (map == null) level.randomMap(rnd) else level.enlargeMap(levels[k + 1], map, rnd)
            if (k < levels.lastIndex) level.vote(map)
            // The coarse levels decide what goes where; the fine ones only adjust it nearby.
            val coarse = k > levels.lastIndex - 2
            repeat(if (k == 0) 1 else if (coarse) 8 else 3) {
                level.search(map, rnd, if (coarse) max(level.w, level.h) else NEARBY)
                level.vote(map)
            }
        }
        return copyFull(photo, unknown, smooth, w, h, step, levels[0], map!!)
    }

    /** Each hole pixel, from the photo at the offsets found for the four nearest search pixels, blended. */
    private fun copyFull(photo: IntArray, unknown: BooleanArray, smooth: IntArray, w: Int, h: Int, step: Int, l: Level, map: IntArray): IntArray {
        val out = smooth.copyOf()
        val tone = l.toneShift(map)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (!unknown[i]) continue
            val u = ((x + 0.5f) / step - 0.5f).coerceIn(0f, (l.w - 1).toFloat())
            val v = ((y + 0.5f) / step - 0.5f).coerceIn(0f, (l.h - 1).toFloat())
            val x0 = u.toInt(); val y0 = v.toInt()
            var r = 0f; var g = 0f; var b = 0f; var sum = 0f
            for (dy in 0..1) for (dx in 0..1) {
                val cx = min(x0 + dx, l.w - 1); val cy = min(y0 + dy, l.h - 1)
                val wx = if (dx == 0) 1 - (u - x0) else u - x0
                val wy = if (dy == 0) 1 - (v - y0) else v - y0
                val k = wx * wy
                if (k <= 0f) continue
                val from = map[cy * l.w + cx]
                val sx = x + (if (from < 0) 0 else from % l.w - cx) * step
                val sy = y + (if (from < 0) 0 else from / l.w - cy) * step
                if (sx !in 0 until w || sy !in 0 until h || unknown[sy * w + sx]) continue
                val c = photo[sy * w + sx]
                val s = tone[cy * l.w + cx]
                r += k * (((c shr 16) and 0xFF) + shift(s, 16))
                g += k * (((c shr 8) and 0xFF) + shift(s, 8))
                b += k * ((c and 0xFF) + shift(s, 0))
                sum += k
            }
            if (sum > 0f) out[i] = OPAQUE or (to8(r / sum) shl 16) or (to8(g / sum) shl 8) or to8(b / sum)
        }
        return out
    }

    private fun shift(tone: Int, s: Int) = ((tone shr s) and 0xFF) - 128
    private fun to8(v: Float) = v.roundToInt().coerceIn(0, 255)

    /** One size of the picture. [c] holds r, g, b per pixel; [hole] what is being filled. */
    private class Level(val w: Int, val h: Int, val c: FloatArray, val hole: BooleanArray) {
        /** Pixels whose patch touches the hole: they get a match. */
        val targets: IntArray
        /** Pixels whose whole patch is real picture: they can be copied from. */
        val sources: IntArray
        private val isSource = BooleanArray(w * h)
        private val cost = FloatArray(w * h)

        init {
            val near = MatteRefine.dilate(hole, w, h, R)
            targets = near.indices.filter { near[it] }.toIntArray()
            for (y in R until h - R) for (x in R until w - R) if (!near[y * w + x]) isSource[y * w + x] = true
            sources = isSource.indices.filter { isSource[it] }.toIntArray()
        }

        fun half(): Level {
            val nw = (w + 1) / 2; val nh = (h + 1) / 2
            val nc = FloatArray(nw * nh * 3); val nHole = BooleanArray(nw * nh)
            for (y in 0 until nh) for (x in 0 until nw) {
                var n = 0; val o = y * nw + x
                for (dy in 0..1) for (dx in 0..1) {
                    val sx = x * 2 + dx; val sy = y * 2 + dy
                    if (sx >= w || sy >= h) continue
                    val i = sy * w + sx
                    for (k in 0..2) nc[o * 3 + k] += c[i * 3 + k]
                    if (hole[i]) nHole[o] = true
                    n++
                }
                for (k in 0..2) nc[o * 3 + k] /= n.toFloat()
            }
            return Level(nw, nh, nc, nHole)
        }

        /** How much the real picture near the hole varies from pixel patch to pixel patch (0..255). */
        fun roughness(): Float {
            val around = MatteRefine.dilate(hole, w, h, max(2 * R + 1, w / 8))
            var sum = 0f; var n = 0
            for (s in sources) {
                if (!around[s]) continue
                for (k in 0..2) {
                    var mean = 0f; var sq = 0f
                    for (dy in -1..1) for (dx in -1..1) { val v = c[(s + dy * w + dx) * 3 + k]; mean += v / 9; sq += v * v / 9 }
                    sum += sqrt(max(0f, sq - mean * mean)); n++
                }
            }
            return if (n == 0) 0f else sum / n
        }

        fun randomMap(rnd: Rnd): IntArray {
            val map = IntArray(w * h) { -1 }
            for (t in targets) map[t] = sources[rnd.next(sources.size)]
            return map
        }

        fun enlargeMap(small: Level, m: IntArray, rnd: Rnd): IntArray {
            val map = IntArray(w * h) { -1 }
            for (t in targets) {
                val x = t % w; val y = t / w
                val s = m[(y / 2) * small.w + x / 2]
                if (s >= 0) {
                    val sx = (s % small.w) * 2 + (x and 1); val sy = (s / small.w) * 2 + (y and 1)
                    if (sx < w && sy < h && isSource[sy * w + sx]) map[t] = sy * w + sx
                }
                if (map[t] < 0) map[t] = sources[rnd.next(sources.size)]
            }
            return map
        }

        private fun distance(t: Int, s: Int, limit: Float): Float {
            val tx = t % w; val ty = t / w
            // Nearby picture fits better than a lookalike from far off (sky for sea, say).
            val far = FAR * (abs(tx - s % w) + abs(ty - s / w)) / max(w, h)
            if (far > limit) return Float.MAX_VALUE
            var sum = 0f; var n = 0
            for (dy in -R..R) {
                val y = ty + dy
                if (y < 0 || y >= h) continue
                for (dx in -R..R) {
                    val x = tx + dx
                    if (x < 0 || x >= w) continue
                    val a = (y * w + x) * 3; val b = (s + dy * w + dx) * 3
                    val r = c[a] - c[b]; val g = c[a + 1] - c[b + 1]; val bl = c[a + 2] - c[b + 2]
                    // What is real counts more than what was filled in so far.
                    sum += (r * r + g * g + bl * bl) * if (hole[y * w + x]) 1f else 3f
                    n++
                }
                if (sum > limit * PATCH) return Float.MAX_VALUE
            }
            return sum / n + far
        }

        /** PatchMatch: takes over neighbours' matches, then tries random places ever closer to the best one. */
        fun search(map: IntArray, rnd: Rnd, reach: Int) {
            for (t in targets) cost[t] = distance(t, map[t], Float.MAX_VALUE)
            for (round in 0 until SEARCHES) {
                val forward = round % 2 == 0
                val d = if (forward) -1 else 1
                for (q in targets.indices) {
                    val t = targets[if (forward) q else targets.lastIndex - q]
                    val x = t % w; val y = t / w
                    fun attempt(s: Int) {
                        if (s < 0 || s >= isSource.size || !isSource[s] || s == map[t]) return
                        val e = distance(t, s, cost[t])
                        if (e < cost[t]) { cost[t] = e; map[t] = s }
                    }
                    if (x + d in 0 until w) map[t + d].let { if (it >= 0) attempt(it - d) }
                    if (y + d in 0 until h) map[t + d * w].let { if (it >= 0) attempt(it - d * w) }
                    var span = reach
                    while (span >= 1) {
                        val sx = map[t] % w + rnd.next(2 * span + 1) - span
                        val sy = map[t] / w + rnd.next(2 * span + 1) - span
                        if (sx in 0 until w && sy in 0 until h) attempt(sy * w + sx)
                        span /= 2
                    }
                }
            }
        }

        /** Each hole pixel becomes the average of what the patches over it say, good matches counting most. */
        fun vote(map: IntArray) {
            for (t in targets) cost[t] = distance(t, map[t], Float.MAX_VALUE)
            var typical = 0f
            for (t in targets) typical += cost[t]
            typical = typical / targets.size + 1f
            val next = c.copyOf()
            for (t in targets) {
                if (!hole[t]) continue
                val tx = t % w; val ty = t / w
                var r = 0f; var g = 0f; var b = 0f; var sum = 1e-20f
                for (dy in -R..R) for (dx in -R..R) {
                    val x = tx + dx; val y = ty + dy
                    if (x < 0 || y < 0 || x >= w || y >= h) continue
                    val i = y * w + x
                    val s = (map[i] - dy * w - dx) * 3
                    val k = exp(-3f * cost[i] / typical)
                    r += k * c[s]; g += k * c[s + 1]; b += k * c[s + 2]; sum += k
                }
                next[t * 3] = r / sum; next[t * 3 + 1] = g / sum; next[t * 3 + 2] = b / sum
            }
            next.copyInto(c)
        }

        /**
         * How much lighter or darker the real picture along the hole's edge is than what gets
         * copied there, spread into the hole and fading out there, so that no seam shows. Per pixel, 128 = same.
         */
        fun toneShift(map: IntArray): IntArray {
            val px = IntArray(w * h)
            for (t in targets) {
                if (hole[t]) continue
                val tx = t % w; val ty = t / w
                var r = 0f; var g = 0f; var b = 0f; var n = 0
                for (dy in -R..R) for (dx in -R..R) {
                    val x = tx + dx; val y = ty + dy
                    if (x < 0 || y < 0 || x >= w || y >= h || hole[y * w + x]) continue
                    val a = (y * w + x) * 3; val s = (map[t] + dy * w + dx) * 3
                    r += c[a] - c[s]; g += c[a + 1] - c[s + 1]; b += c[a + 2] - c[s + 2]; n++
                }
                fun e(v: Float) = 128 + (v / n).coerceIn(-MAX_TONE, MAX_TONE).roundToInt()
                px[t] = OPAQUE or (e(r) shl 16) or (e(g) shl 8) or e(b)
            }
            val spread = HoleFill.fill(px, w, h)
            // Distance (in pixels, roughly) from the edge, by one sweep each way.
            val dist = FloatArray(w * h) { if (hole[it]) 1e6f else 0f }
            for (i in dist.indices) {
                if (i % w > 0) dist[i] = min(dist[i], dist[i - 1] + 1)
                if (i >= w) dist[i] = min(dist[i], dist[i - w] + 1)
            }
            for (i in dist.indices.reversed()) {
                if (i % w < w - 1) dist[i] = min(dist[i], dist[i + 1] + 1)
                if (i + w < w * h) dist[i] = min(dist[i], dist[i + w] + 1)
            }
            val fade = max(4f, w * TONE_FADE)
            return IntArray(w * h) { i ->
                val k = exp(-dist[i] / fade)
                fun e(s: Int) = 128 + (shift(spread[i], s) * k).roundToInt()
                (e(16) shl 16) or (e(8) shl 8) or e(0)
            }
        }

        companion object {
            fun shrink(px: IntArray, unknown: BooleanArray, w: Int, h: Int, step: Int): Level {
                val sw = (w + step - 1) / step; val sh = (h + step - 1) / step
                val c = FloatArray(sw * sh * 3); val hole = BooleanArray(sw * sh); val n = IntArray(sw * sh)
                for (y in 0 until h) for (x in 0 until w) {
                    val i = y * w + x; val o = (y / step) * sw + x / step
                    c[o * 3] += ((px[i] shr 16) and 0xFF).toFloat()
                    c[o * 3 + 1] += ((px[i] shr 8) and 0xFF).toFloat()
                    c[o * 3 + 2] += (px[i] and 0xFF).toFloat()
                    if (unknown[i]) hole[o] = true
                    n[o]++
                }
                for (o in n.indices) for (k in 0..2) c[o * 3 + k] /= n[o].toFloat()
                return Level(sw, sh, c, hole)
            }
        }
    }

    /** Small fast random numbers, the same every time. */
    private class Rnd {
        private var s = 0x2545F491
        fun next(n: Int): Int {
            s = s xor (s shl 13); s = s xor (s ushr 17); s = s xor (s shl 5)
            return (s ushr 1) % n
        }
    }

    private const val PATCH = (2 * R + 1) * (2 * R + 1)
    private const val MIN_SOURCES = 60
    private const val MAX_TONE = 30f
    private const val TONE_FADE = 0.05f
    /** Below this [Level.roughness] a background counts as plain. */
    internal const val PLAIN = 2.5f
    private const val FAR = 1500f
    private const val OPAQUE = 0xFF000000.toInt()
}
