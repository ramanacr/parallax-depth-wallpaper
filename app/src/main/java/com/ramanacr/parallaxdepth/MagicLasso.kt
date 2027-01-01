package com.ramanacr.parallaxdepth

import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The magic lasso: the user draws a loose loop around something and this finds
 * the thing inside it. What lies outside the loop shows what the surroundings
 * look like; inside, a graph cut (as in GrabCut) separates what differs from
 * them, with the boundary pulled to edges in the picture. It is worked out on a
 * small copy first, and then again along the boundary on a larger one.
 *
 * Pure Kotlin on ARGB int arrays, so it is unit-tested on the JVM.
 */
object MagicLasso {

    /** @param mask one byte a pixel of [box] (255 = selected, soft at the edge)
     *  @param snapped false when nothing stood out, so the loop itself was used */
    class Selection(val box: CutEdits.Box, val mask: ByteArray, val snapped: Boolean)

    /** A loop's points along one side: those that all but reach the edge of the picture ([size] long) go past it. */
    fun reachEdges(p: FloatArray, size: Int): FloatArray {
        val near = size * 0.025f
        return FloatArray(p.size) { if (p[it] < near) min(p[it], -1f) else if (p[it] > size - near) max(p[it], size + 1f) else p[it] }
    }

    /** The part of the picture needed to work out a loop: its bounds and some surroundings. */
    fun area(xs: FloatArray, ys: FloatArray, w: Int, h: Int): CutEdits.Box {
        val x0 = xs.min(); val x1 = xs.max(); val y0 = ys.min(); val y1 = ys.max()
        val m = max(16f, 0.15f * max(x1 - x0, y1 - y0))
        return CutEdits.Box(
            floor(x0 - m).toInt().coerceIn(0, w), floor(y0 - m).toInt().coerceIn(0, h),
            ceil(x1 + m).toInt().coerceIn(0, w), ceil(y1 + m).toInt().coerceIn(0, h),
        )
    }

    /**
     * @param px opaque ARGB pixels of [box]
     * @param hint what the thing is likely to be part of, one byte a pixel of [box] (255 = likely), if known
     * @param xs the loop's points in picture coordinates (it is closed automatically), with [ys]
     */
    fun select(px: IntArray, box: CutEdits.Box, xs: FloatArray, ys: FloatArray, hint: ByteArray? = null): Selection {
        val w = box.right - box.left
        val h = box.bottom - box.top
        require(px.size == w * h && xs.size == ys.size)
        val lx = FloatArray(xs.size) { xs[it] - box.left }
        val ly = FloatArray(ys.size) { ys[it] - box.top }

        val small = Grid.of(px, w, h, COARSE)
        val coarse = coarseCut(small, lx, ly, hint?.let { h0 -> BooleanArray(small.w * small.h) {
            val x = min(w - 1, ((it % small.w + 0.5f) * w / small.w).toInt()); val y = min(h - 1, ((it / small.w + 0.5f) * h / small.h).toInt())
            (h0[y * w + x].toInt() and 0xFF) > 127
        } })
            ?: return Selection(box, enlarge(loop(Grid.of(px, w, h, FINE), lx, ly), Grid.of(px, w, h, FINE), w, h), false)
        val fine = Grid.of(px, w, h, FINE)
        val cut = fineCut(fine, small, coarse, loop(fine, lx, ly))
        return Selection(box, enlarge(cut, fine, w, h), true)
    }

    /** The loop itself as a selection, with a soft edge, for a line that already follows the edges. */
    fun asDrawn(xs: FloatArray, ys: FloatArray, w: Int, h: Int): Selection {
        val box = area(xs, ys, w, h)
        val bw = box.right - box.left
        val bh = box.bottom - box.top
        val inside = loop(bw, bh, 1f, FloatArray(xs.size) { xs[it] - box.left }, FloatArray(ys.size) { ys[it] - box.top })
        val a = FloatArray(inside.size) { if (inside[it]) 1f else 0f }
        MatteRefine.boxBlur(a, bw, bh, 1)
        return Selection(box, ByteArray(a.size) { (a[it] * 255f).roundToInt().toByte() }, true)
    }

    private const val COARSE = 30_000
    private const val FINE = 400_000
    private const val ROUNDS = 4
    private const val GAMMA = 50f
    private const val SURE = 1e9f
    /** The most that one pixel's colour can say, against [MIDDLE] and [HINT]. */
    private const val COLOUR = 12f
    private const val MIDDLE = 2f
    private const val HINT = 5f
    /** Width of the strip around the loop that shows the surroundings, against the loop's size. */
    private const val BESIDE = 0.06f

    /** The picture averaged down to at most about [of]'s limit of pixels, as brightness and two colour differences. */
    private class Grid(val w: Int, val h: Int, val step: Float, val c: Array<FloatArray>) {
        companion object {
            fun of(px: IntArray, w: Int, h: Int, limit: Int): Grid {
                val step = max(1f, sqrt(w.toFloat() * h / limit))
                val gw = max(1, (w / step).toInt()); val gh = max(1, (h / step).toInt())
                val c = Array(3) { FloatArray(gw * gh) }
                for (y in 0 until gh) for (x in 0 until gw) {
                    val x0 = (x * w.toLong() / gw).toInt(); val x1 = max(x0 + 1, ((x + 1) * w.toLong() / gw).toInt())
                    val y0 = (y * h.toLong() / gh).toInt(); val y1 = max(y0 + 1, ((y + 1) * h.toLong() / gh).toInt())
                    var r = 0; var g = 0; var b = 0
                    for (yy in y0 until y1) for (xx in x0 until x1) {
                        val p = px[yy * w + xx]
                        r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
                    }
                    val n = ((x1 - x0) * (y1 - y0)).toFloat()
                    val i = y * gw + x
                    c[0][i] = (r + g + b) / (3 * n)
                    c[1][i] = (r - g) / n
                    c[2][i] = (b - (r + g) / 2f) / n
                }
                return Grid(gw, gh, step, c)
            }
        }
    }

    /** Which grid pixels are inside the loop (even-odd rule, closed from last point to first). */
    private fun loop(g: Grid, lx: FloatArray, ly: FloatArray) = loop(g.w, g.h, g.step, lx, ly)

    private fun loop(w: Int, h: Int, step: Float, lx: FloatArray, ly: FloatArray): BooleanArray {
        val out = BooleanArray(w * h)
        val cross = FloatArray(lx.size)
        for (y in 0 until h) {
            val py = (y + 0.5f) * step
            var n = 0
            var j = lx.size - 1
            for (i in lx.indices) {
                if ((ly[i] > py) != (ly[j] > py)) cross[n++] = lx[i] + (py - ly[i]) * (lx[j] - lx[i]) / (ly[j] - ly[i])
                j = i
            }
            cross.sort(0, n)
            var k = 0
            while (k + 1 < n) {
                val a = max(0, ceil(cross[k] / step - 0.5f).toInt())
                val b = min(w - 1, floor(cross[k + 1] / step - 0.5f).toInt())
                for (x in a..b) out[y * w + x] = true
                k += 2
            }
        }
        return out
    }

    /**
     * How much a pixel looks like the thing rather than its surroundings. With a hint, a pixel that is
     * likely part of it is only compared with surroundings that are too: dark hair is then not taken for
     * the dark trees around the loop, while a pole behind a hand is still told from the hand.
     */
    private class Looks(g: Grid, sel: BooleanArray, not: BooleanArray, private val hint: BooleanArray?) {
        private val fg = Colours.fit(g.c, sel)
        private val bg = if (hint == null) Colours.fit(g.c, not) else Colours.fit(g.c, BooleanArray(sel.size) { not[it] && !hint[it] })
        private val bgHinted = hint?.let { h -> Colours.fit(g.c, BooleanArray(sel.size) { not[it] && h[it] }) }

        /** @param from the pixel's place on the grid this was made with */
        fun lean(g: Grid, i: Int, from: Int): Float {
            val b = if (bgHinted != null && hint!![from]) bgHinted.cost(g.c, i) else bg.cost(g.c, i)
            val v = (b - fg.cost(g.c, i)).coerceIn(-COLOUR, COLOUR)
            return if (hint != null && !hint[from]) v - HINT else v
        }

        fun odd(g: Grid, i: Int) = if (bgHinted != null && hint!![i]) bgHinted.cost(g.c, i) else bg.cost(g.c, i)
    }

    private class Coarse(val sel: BooleanArray, val looks: Looks)

    private fun coarseCut(g: Grid, lx: FloatArray, ly: FloatArray, hinted: BooleanArray?): Coarse? {
        val n = g.w * g.h
        val inside = loop(g, lx, ly)
        val total = inside.count { it }
        // Nothing to compare: a tiny loop, or one around the whole picture.
        if (total < 12 || n - total < 12) return null
        // A hint that nothing in the loop is likely says nothing.
        val hint = hinted?.takeIf { h -> inside.indices.count { inside[it] && h[it] } > total / 20 }

        // Without a hint, only what is right beside the loop shows the surroundings: a cliff a little
        // farther off must not count against the rock in the loop. With one, all of it does: dark
        // trees beside dark hair would otherwise weigh more than the hint.
        val beside = MatteRefine.dilate(inside, g.w, g.h, max(2, (sqrt(total.toFloat()) * BESIDE).roundToInt()))
        val outside = BooleanArray(n) { !inside[it] && (hint != null || beside[it]) }
        val middle = middle(g, inside)
        // Start from what the hint points at, else from the half of the inside that looks least like the outside.
        val first = Looks(g, inside, outside, hint)
        val odd = FloatArray(n) { if (inside[it]) first.odd(g, it) - (if (hint != null && !hint[it]) HINT else 0f) else 0f }
        val sorted = FloatArray(total).also { var k = 0; for (i in 0 until n) if (inside[i]) it[k++] = odd[i] }.apply { sort() }
        val median = sorted[total / 2]
        var looks = Looks(g, BooleanArray(n) { inside[it] && if (hint != null) hint[it] else odd[it] >= median }, outside, hint)
        var sel = BooleanArray(n)
        for (round in 0 until ROUNDS) {
            val next = cut(g, FloatArray(n) { if (inside[it]) looks.lean(g, it, it) + middle[it] else -SURE })
            if (next.count { it } < max(6, total / 33)) return null
            val same = next.contentEquals(sel)
            sel = next
            // With a hint, only what is outside the loop for certain teaches the surroundings: parts of the
            // thing that a round missed must not count against it.
            looks = Looks(g, sel, if (hint != null) outside else BooleanArray(n) { !sel[it] }, hint)
            if (same) break
        }
        dropSpecks(sel, g.w, g.h)
        return Coarse(sel, looks)
    }

    /** What is likely before looking at colours: the thing fills the middle of the loop rather than its rim. */
    private fun middle(g: Grid, inside: BooleanArray): FloatArray {
        // Steps to the outside of the loop. The picture's own border doesn't count as outside.
        val d = IntArray(inside.size) { if (inside[it]) Int.MAX_VALUE / 2 else 0 }
        for (i in d.indices) { if (i % g.w > 0) d[i] = min(d[i], d[i - 1] + 1); if (i >= g.w) d[i] = min(d[i], d[i - g.w] + 1) }
        for (i in d.indices.reversed()) { if (i % g.w < g.w - 1) d[i] = min(d[i], d[i + 1] + 1); if (i + g.w < d.size) d[i] = min(d[i], d[i + g.w] + 1) }
        val deepest = max(1, d.max()).toFloat()
        return FloatArray(d.size) { MIDDLE * (min(1f, 2f * d[it] / deepest) - 0.5f) }
    }

    /** Redoes the boundary on the larger grid; pixels away from it keep the coarse answer. */
    private fun fineCut(g: Grid, from: Grid, coarse: Coarse, inside: BooleanArray): BooleanArray {
        val n = g.w * g.h
        fun under(i: Int) = min(from.h - 1, (i / g.w) * from.h / g.h) * from.w + min(from.w - 1, (i % g.w) * from.w / g.w)
        val up = BooleanArray(n) { coarse.sel[under(it)] }
        if (g.w == from.w && g.h == from.h) return up
        val r = ceil(1.5f * g.w / from.w).toInt() + 1
        val near = MatteRefine.dilate(up, g.w, g.h, r)
        val away = MatteRefine.dilate(BooleanArray(n) { !up[it] }, g.w, g.h, r)
        return cut(g, FloatArray(n) {
            when {
                !inside[it] || !near[it] -> -SURE
                !away[it] -> SURE
                else -> coarse.looks.lean(g, it, under(it))
            }
        })
    }

    /** Best split for the given leaning of each pixel (positive = selected), cheapest along edges in the picture. */
    private fun cut(g: Grid, lean: FloatArray): BooleanArray {
        val dx = intArrayOf(1, 0, 1, 1)
        val dy = intArrayOf(0, 1, 1, -1)
        fun diff(i: Int, j: Int): Float { var s = 0f; for (c in g.c) { val d = c[i] - c[j]; s += d * d }; return s }
        var sum = 0.0
        var count = 0
        fun each(f: (Int, Int, Int) -> Unit) {
            for (y in 0 until g.h) for (x in 0 until g.w) for (k in 0..3) {
                val xx = x + dx[k]; val yy = y + dy[k]
                if (xx < g.w && yy in 0 until g.h) f(y * g.w + x, yy * g.w + xx, k)
            }
        }
        each { i, j, _ -> sum += diff(i, j); count++ }
        val beta = if (sum <= 0.0) 0f else (count / (2 * sum)).toFloat()
        val flow = MaxFlow(g.w, g.h)
        each { i, j, k ->
            // Two pixels that are both decided, the same way, need no edge.
            if (lean[i] * lean[j] < SURE * SURE * 0.5f) {
                val v = GAMMA * exp(-beta * diff(i, j)) / (if (k < 2) 1f else 1.41421f)
                flow.edge(i, k, v)
            }
        }
        for (i in lean.indices) flow.terminal(i, lean[i])
        return flow.solve()
    }

    /** Removes selected islands much smaller than the largest one. */
    internal fun dropSpecks(sel: BooleanArray, w: Int, h: Int) {
        val label = IntArray(w * h)
        val sizes = arrayListOf(0)
        val stack = IntArray(w * h)
        for (s in sel.indices) {
            if (!sel[s] || label[s] != 0) continue
            val id = sizes.size
            var n = 0; var size = 0
            stack[n++] = s; label[s] = id
            while (n > 0) {
                val i = stack[--n]; size++
                val x = i % w; val y = i / w
                for (d in 0..3) {
                    val xx = x + intArrayOf(1, -1, 0, 0)[d]; val yy = y + intArrayOf(0, 0, 1, -1)[d]
                    if (xx !in 0 until w || yy !in 0 until h) continue
                    val j = yy * w + xx
                    if (sel[j] && label[j] == 0) { label[j] = id; stack[n++] = j }
                }
            }
            sizes += size
        }
        val largest = sizes.max()
        for (i in sel.indices) if (sel[i] && sizes[label[i]] < largest * 0.008f) sel[i] = false
    }

    /** The grid's answer at full size, with a soft edge. */
    private fun enlarge(sel: BooleanArray, g: Grid, w: Int, h: Int): ByteArray {
        val a = FloatArray(sel.size) { if (sel[it]) 1f else 0f }
        MatteRefine.boxBlur(a, g.w, g.h, 1)
        val sx = g.w.toFloat() / w; val sy = g.h.toFloat() / h
        return ByteArray(w * h) {
            val u = ((it % w + 0.5f) * sx - 0.5f).coerceIn(0f, g.w - 1f)
            val v = ((it / w + 0.5f) * sy - 0.5f).coerceIn(0f, g.h - 1f)
            val x0 = u.toInt(); val y0 = v.toInt()
            val x1 = min(x0 + 1, g.w - 1); val y1 = min(y0 + 1, g.h - 1)
            val fx = u - x0; val fy = v - y0
            val top = a[y0 * g.w + x0] * (1 - fx) + a[y0 * g.w + x1] * fx
            val bot = a[y1 * g.w + x0] * (1 - fx) + a[y1 * g.w + x1] * fx
            ((top * (1 - fy) + bot * fy) * 255f).roundToInt().coerceIn(0, 255).toByte()
        }
    }

    /** What a group of pixels looks like: a mix of up to five colours, each with its own spread. */
    private class Colours(private val mean: Array<FloatArray>, private val inv: Array<FloatArray>, private val base: FloatArray) {

        /** How unlikely pixel [i] is in this group (negative log likelihood). */
        fun cost(c: Array<FloatArray>, i: Int): Float {
            var best = Float.MAX_VALUE
            for (k in base.indices) {
                var s = base[k]
                for (d in 0..2) { val e = c[d][i] - mean[k][d]; s += e * e * inv[k][d] }
                if (s < best) best = s
            }
            return min(best, 60f)
        }

        companion object {
            private const val K = 5
            /** Cost in a group without pixels: unlikely, but not certain. */
            private const val NONE = 30f

            fun fit(c: Array<FloatArray>, where: BooleanArray): Colours {
                val all = where.indices.filter { where[it] }
                if (all.isEmpty()) return Colours(arrayOf(FloatArray(3)), arrayOf(FloatArray(3)), floatArrayOf(NONE))
                val step = max(1, all.size / 6000)
                val ids = all.filterIndexed { i, _ -> i % step == 0 }.sortedBy { c[0][it] }
                val k = min(K, max(1, ids.size))
                val mean = Array(k) { m -> val i = ids[min(ids.lastIndex, (2 * m + 1) * ids.size / (2 * k))]; FloatArray(3) { c[it][i] } }
                val owner = IntArray(ids.size)
                for (round in 0 until 8) {
                    val sum = Array(k) { FloatArray(3) }; val n = IntArray(k)
                    ids.forEachIndexed { t, i ->
                        var best = Float.MAX_VALUE
                        for (m in 0 until k) {
                            var s = 0f
                            for (d in 0..2) { val e = c[d][i] - mean[m][d]; s += e * e }
                            if (s < best) { best = s; owner[t] = m }
                        }
                        n[owner[t]]++
                        for (d in 0..2) sum[owner[t]][d] += c[d][i]
                    }
                    for (m in 0 until k) if (n[m] > 0) for (d in 0..2) mean[m][d] = sum[m][d] / n[m]
                }
                val v = Array(k) { FloatArray(3) }; val n = IntArray(k)
                ids.forEachIndexed { t, i ->
                    val m = owner[t]; n[m]++
                    for (d in 0..2) { val e = c[d][i] - mean[m][d]; v[m][d] += e * e }
                }
                val inv = Array(k) { m -> FloatArray(3) { 0.5f / (v[m][it] / max(1, n[m]) + 16f) } }
                val base = FloatArray(k) { m ->
                    if (n[m] == 0) 1e6f else {
                        var s = -ln(n[m] / ids.size.toFloat())
                        for (d in 0..2) s -= 0.5f * ln(2f * inv[m][d])
                        s
                    }
                }
                return Colours(mean, inv, base)
            }
        }
    }

    /**
     * Smallest cut between "selected" and "not selected" on a grid where each pixel is linked to its
     * eight neighbours (Boykov and Kolmogorov's algorithm, which is quick on pictures).
     */
    internal class MaxFlow(private val w: Int, private val h: Int) {
        // One unused pixel all around, so neighbours never need a bounds check.
        private val s = w + 2
        private val n = s * (h + 2)
        // Directions in opposite pairs: d and d xor 1.
        private val off = intArrayOf(1, -1, s, -s, s + 1, -s - 1, -s + 1, s - 1)
        private val cap = Array(8) { FloatArray(n) }
        private val tr = FloatArray(n)
        private val parent = ByteArray(n) { FREE }
        private val sink = BooleanArray(n)
        private val stamp = IntArray(n)
        private val dist = IntArray(n)
        private val queue = IntArray(n + 1)
        private val queued = BooleanArray(n)
        private var head = 0
        private var tail = 0
        private val orphans = ArrayDeque<Int>()
        private var time = 0

        private fun at(i: Int) = (i / w + 1) * s + i % w + 1

        /** A two-way link from pixel [i] in direction [k]: 0 right, 1 down, 2 down-right, 3 up-right. */
        fun edge(i: Int, k: Int, v: Float) {
            val a = at(i)
            cap[2 * k][a] = v
            cap[2 * k + 1][a + off[2 * k]] = v
        }

        fun terminal(i: Int, lean: Float) { tr[at(i)] = lean }

        private fun activate(i: Int) {
            if (queued[i]) return
            queued[i] = true
            queue[tail] = i
            tail = if (tail == n) 0 else tail + 1
        }

        fun solve(): BooleanArray {
            for (i in 0 until n) if (tr[i] != 0f) {
                sink[i] = tr[i] < 0
                parent[i] = ROOT
                dist[i] = 1
                activate(i)
            }
            while (head != tail) {
                val i = queue[head]
                if (parent[i] != FREE) {
                    val d = grow(i)
                    if (d >= 0) {
                        time++
                        if (sink[i]) augment(i + off[d], d xor 1) else augment(i, d)
                        while (orphans.isNotEmpty()) adopt(orphans.removeFirst())
                        continue // the same pixel may have more paths
                    }
                }
                queued[i] = false
                head = if (head == n) 0 else head + 1
            }
            return BooleanArray(w * h) { val a = at(it); parent[a] != FREE && !sink[a] }
        }

        /** Extends the tree from [i]; returns the direction in which it met the other tree, or -1. */
        private fun grow(i: Int): Int {
            for (d in 0..7) {
                val j = i + off[d]
                val c = if (sink[i]) cap[d xor 1][j] else cap[d][i]
                if (c <= 0f) continue
                if (parent[j] == FREE) {
                    sink[j] = sink[i]
                    parent[j] = (d xor 1).toByte()
                    stamp[j] = stamp[i]; dist[j] = dist[i] + 1
                    activate(j)
                } else if (sink[j] != sink[i]) return d
                else if (stamp[j] <= stamp[i] && dist[j] > dist[i]) {
                    parent[j] = (d xor 1).toByte()
                    stamp[j] = stamp[i]; dist[j] = dist[i] + 1
                }
            }
            return -1
        }

        /** Sends as much as fits along the path through the link from [a] (selected side) in direction [d]. */
        private fun augment(a: Int, d: Int) {
            var room = cap[d][a]
            var x = a
            while (parent[x] != ROOT) {
                val p = parent[x].toInt(); val y = x + off[p]
                room = min(room, cap[p xor 1][y]); x = y
            }
            room = min(room, tr[x])
            x = a + off[d]
            while (parent[x] != ROOT) {
                val p = parent[x].toInt()
                room = min(room, cap[p][x]); x += off[p]
            }
            room = min(room, -tr[x])

            val b = a + off[d]
            cap[d][a] -= room; cap[d xor 1][b] += room
            x = a
            while (parent[x] != ROOT) {
                val p = parent[x].toInt(); val y = x + off[p]
                cap[p][x] += room; cap[p xor 1][y] -= room
                if (cap[p xor 1][y] <= 0f) orphan(x)
                x = y
            }
            tr[x] -= room
            if (tr[x] <= 0f) orphan(x)
            x = b
            while (parent[x] != ROOT) {
                val p = parent[x].toInt(); val y = x + off[p]
                cap[p][x] -= room; cap[p xor 1][y] += room
                if (cap[p][x] <= 0f) orphan(x)
                x = y
            }
            tr[x] += room
            if (tr[x] >= 0f) orphan(x)
        }

        private fun orphan(i: Int) { parent[i] = LOST; orphans.addLast(i) }

        private fun adopt(i: Int) {
            var best = -1
            var bestDist = Int.MAX_VALUE
            for (d in 0..7) {
                val j = i + off[d]
                val c = if (sink[i]) cap[d][i] else cap[d xor 1][j]
                if (c <= 0f || parent[j] == FREE || sink[j] != sink[i]) continue
                // Does j still lead to a root?
                var x = j
                var len = 0
                while (true) {
                    if (stamp[x] == time) { len += dist[x]; break }
                    val p = parent[x]
                    len++
                    if (p == ROOT) { stamp[x] = time; dist[x] = 1; break }
                    if (p == LOST || p == FREE) { len = Int.MAX_VALUE; break }
                    x += off[p.toInt()]
                }
                if (len == Int.MAX_VALUE) continue
                if (len < bestDist) { best = d; bestDist = len }
                x = j
                while (stamp[x] != time) { stamp[x] = time; dist[x] = len--; x += off[parent[x].toInt()] }
            }
            if (best >= 0) {
                parent[i] = best.toByte(); stamp[i] = time; dist[i] = bestDist + 1
                return
            }
            for (d in 0..7) {
                val j = i + off[d]
                if (parent[j] == FREE || sink[j] != sink[i]) continue
                if ((if (sink[i]) cap[d][i] else cap[d xor 1][j]) > 0f) activate(j)
                if (parent[j] == (d xor 1).toByte()) { parent[j] = LOST; orphans.addLast(j) }
            }
            parent[i] = FREE
        }

        private companion object {
            const val FREE: Byte = -1
            const val ROOT: Byte = 8
            const val LOST: Byte = 9
        }
    }
}
