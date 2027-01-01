package com.ramanacr.parallaxdepth

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The magnetic lasso: the user traces roughly along an edge and the line sticks
 * to it ("intelligent scissors"). Between the last fixed point and the finger it
 * is the path that costs least, where strong edges are cheap and straying from
 * where the finger went is dear. As the finger moves on, the first part of the
 * path is fixed. The finger may be lifted: the next stroke goes on from the end.
 *
 * Coordinates are in picture pixels. Pure Kotlin on ARGB int arrays, so it is
 * unit-tested on the JVM.
 */
class MagneticLasso(px: IntArray, private val w: Int, private val h: Int) {

    private val step = max(1, ceil(sqrt(w.toFloat() * h / CELLS)).toInt())
    private val gw = (w + step - 1) / step
    private val gh = (h + step - 1) / step
    /** How strong an edge runs through each cell. */
    private val edge = edges(px)

    private var fixed = ArrayList<Int>()
    private var live = intArrayOf()
    /** Where the finger went since the last fixed point, in cells. */
    private var trail = ArrayList<FloatArray>()
    /** Number of fixed points at the end of each stroke, to take strokes back. */
    private val strokes = ArrayList<Int>()

    val isEmpty get() = fixed.isEmpty()

    /** Begins a stroke at ([x], [y]), going on from the end of the last one if there is one. */
    fun start(x: Float, y: Float, reach: Float) {
        if (fixed.isEmpty()) {
            val c = strongest(cellX(x), cellY(y), cells(reach))
            fixed += c
            trail = arrayListOf(floatArrayOf((c % gw).toFloat(), (c / gw).toFloat()))
            strokes += 0
        } else {
            strokes += fixed.size
            moveTo(x, y, reach)
        }
    }

    /** @param reach how far from the finger the line may go to find an edge, in picture pixels */
    fun moveTo(x: Float, y: Float, reach: Float) {
        if (fixed.isEmpty()) return
        val r = cells(reach)
        val fx = cellX(x); val fy = cellY(y)
        val from = trail.last()
        if (hypot(fx - from[0], fy - from[1]) < 1f) return
        trail += floatArrayOf(fx, fy)
        live = wire(fixed.last(), strongest(fx, fy, r), r)
        while (settle(r)) live = wire(fixed.last(), strongest(fx, fy, r), r)
    }

    /**
     * Once the finger is far enough on, fixes the line up to halfway along where it went. Going by the
     * finger's way and not by the line's length keeps the line from cutting off corners and thin parts.
     */
    private fun settle(r: Int): Boolean {
        var length = 0f
        for (i in 1 until trail.size) length += hypot(trail[i][0] - trail[i - 1][0], trail[i][1] - trail[i - 1][1])
        if (length < 3 * r) return false
        // The point halfway; a long straight jump is split there.
        var left = length / 2
        var k = 1
        while (true) {
            val d = hypot(trail[k][0] - trail[k - 1][0], trail[k][1] - trail[k - 1][1])
            if (d >= left || k == trail.lastIndex) {
                val f = if (d == 0f) 0f else min(1f, left / d)
                trail.add(k, floatArrayOf(trail[k - 1][0] + f * (trail[k][0] - trail[k - 1][0]), trail[k - 1][1] + f * (trail[k][1] - trail[k - 1][1])))
                break
            }
            left -= d; k++
        }
        val mx = trail[k][0]; val my = trail[k][1]
        fun away(c: Int) = hypot(c % gw - mx, c / gw - my)
        val on = live.indices.minBy { away(live[it]) }
        val after = trail.subList(k + 1, trail.size).toList()
        val part = if (away(live[on]) < 0.6f * r) live.copyOfRange(0, on + 1) else {
            trail = ArrayList(trail.subList(0, k + 1))
            wire(fixed.last(), strongest(mx, my, r), r)
        }
        for (i in 1 until part.size) fixed += part[i]
        trail = ArrayList<FloatArray>().apply { add(floatArrayOf(mx, my)); addAll(after) }
        return true
    }

    /** Ends a stroke: all of the line is settled. */
    fun stop() {
        for (i in 1 until live.size) fixed += live[i]
        live = intArrayOf()
        if (fixed.isNotEmpty()) trail = arrayListOf(floatArrayOf((fixed.last() % gw).toFloat(), (fixed.last() / gw).toFloat()))
    }

    /** Takes the last stroke back. */
    fun back() {
        if (strokes.isEmpty()) return
        val n = strokes.removeAt(strokes.lastIndex)
        live = intArrayOf()
        while (fixed.size > n) fixed.removeAt(fixed.lastIndex)
        stop()
    }

    fun clear() {
        fixed.clear(); trail.clear(); strokes.clear()
        live = intArrayOf()
    }

    /** The line so far as x, y pairs, smoothed a little. */
    fun line(): FloatArray {
        val all = fixed + live.drop(1)
        return FloatArray(all.size * 2) {
            val i = it / 2
            // The ends stay where they are.
            val r = min(2, min(i, all.lastIndex - i))
            var s = 0
            for (k in i - r..i + r) s += if (it % 2 == 0) all[k] % gw else all[k] / gw
            (s / (2f * r + 1) + 0.5f) * step
        }
    }

    /** Whether the line has come round: its end is within [near] of its start, after having been farther away. */
    fun closes(near: Float): Boolean {
        val p = line()
        if (p.size < 8) return false
        fun far(i: Int) = hypot(p[2 * i] - p[0], p[2 * i + 1] - p[1])
        return far(p.size / 2 - 1) <= near && (0 until p.size / 2).any { far(it) > 2 * near }
    }

    /** What the line goes round; the gap between its ends is closed along the edge if it is short, else straight. */
    fun select(reach: Float): MagicLasso.Selection? {
        stop()
        if (fixed.size < 8) return null
        val a = fixed.last(); val b = fixed.first()
        val gap = hypot((a % gw - b % gw).toFloat(), (a / gw - b / gw).toFloat())
        val r = cells(reach)
        if (gap > 1.5f && gap < 8 * r) {
            trail = arrayListOf(floatArrayOf((a % gw).toFloat(), (a / gw).toFloat()), floatArrayOf((b % gw).toFloat(), (b / gw).toFloat()))
            live = wire(a, b, r)
            stop()
        }
        val p = line()
        val xs = MagicLasso.reachEdges(FloatArray(p.size / 2) { p[2 * it] }, w)
        val ys = MagicLasso.reachEdges(FloatArray(p.size / 2) { p[2 * it + 1] }, h)
        return MagicLasso.asDrawn(xs, ys, w, h)
    }

    private fun cellX(x: Float) = (x / step - 0.5f).coerceIn(0f, gw - 1f)
    private fun cellY(y: Float) = (y / step - 0.5f).coerceIn(0f, gh - 1f)
    private fun cells(reach: Float) = (reach / step).roundToInt().coerceIn(MIN_REACH, MAX_REACH)

    /** The cell close to ([x], [y]) that is best on an edge. */
    private fun strongest(x: Float, y: Float, reach: Int): Int {
        val r = max(1, reach / 2)
        val cx = x.roundToInt(); val cy = y.roundToInt()
        var top = FAINT
        each(cx - r, cy - r, cx + r, cy + r) { top = max(top, edge[it]) }
        var best = cy * gw + cx; var score = -1f
        each(cx - r, cy - r, cx + r, cy + r) {
            val s = edge[it] / top - 0.6f * hypot(it % gw - x, it / gw - y) / r
            if (s > score) { score = s; best = it }
        }
        return best
    }

    private inline fun each(x0: Int, y0: Int, x1: Int, y1: Int, f: (Int) -> Unit) {
        for (y in max(0, y0)..min(gh - 1, y1)) for (x in max(0, x0)..min(gw - 1, x1)) f(y * gw + x)
    }

    /** The cheapest path between two cells that stays within [reach] of the trail (Dijkstra's algorithm). */
    private fun wire(from: Int, to: Int, reach: Int): IntArray {
        if (from == to) return intArrayOf(from)
        val xs = trail.map { it[0] } + listOf((from % gw).toFloat(), (to % gw).toFloat())
        val ys = trail.map { it[1] } + listOf((from / gw).toFloat(), (to / gw).toFloat())
        val x0 = max(0, floor(xs.min()).toInt() - reach); val x1 = min(gw - 1, ceil(xs.max()).toInt() + reach)
        val y0 = max(0, floor(ys.min()).toInt() - reach); val y1 = min(gh - 1, ceil(ys.max()).toInt() + reach)
        val ww = x1 - x0 + 1; val wh = y1 - y0 + 1

        // How far each cell is from the trail, as a share of the reach; over 1 is out of bounds.
        val off = FloatArray(ww * wh) { 9f }
        fun near(ax: Float, ay: Float, bx: Float, by: Float) {
            val dx = bx - ax; val dy = by - ay
            val len = dx * dx + dy * dy
            for (y in max(y0, floor(min(ay, by)).toInt() - reach)..min(y1, ceil(max(ay, by)).toInt() + reach))
                for (x in max(x0, floor(min(ax, bx)).toInt() - reach)..min(x1, ceil(max(ax, bx)).toInt() + reach)) {
                    val t = if (len == 0f) 0f else (((x - ax) * dx + (y - ay) * dy) / len).coerceIn(0f, 1f)
                    val d = hypot(x - ax - t * dx, y - ay - t * dy) / reach
                    val i = (y - y0) * ww + x - x0
                    if (d < off[i]) off[i] = d
                }
        }
        for (i in 1 until trail.size) near(trail[i - 1][0], trail[i - 1][1], trail[i][0], trail[i][1])
        near(trail.last()[0], trail.last()[1], (to % gw).toFloat(), (to / gw).toFloat())
        near(trail[0][0], trail[0][1], (from % gw).toFloat(), (from / gw).toFloat())

        var top = FAINT
        for (i in off.indices) if (off[i] <= 1f) top = max(top, edge[(i / ww + y0) * gw + i % ww + x0])
        val best = FloatArray(off.size) { Float.MAX_VALUE }
        val prev = IntArray(off.size) { -1 }
        val heap = Heap()
        val start = (from / gw - y0) * ww + from % gw - x0
        val end = (to / gw - y0) * ww + to % gw - x0
        best[start] = 0f
        heap.add(0f, start)
        while (!heap.isEmpty) {
            val cost = heap.topCost()
            val i = heap.pop()
            if (i == end) break
            if (cost > best[i]) continue
            val x = i % ww; val y = i / ww
            for (dy in -1..1) for (dx in -1..1) {
                val xx = x + dx; val yy = y + dy
                if ((dx == 0 && dy == 0) || xx !in 0 until ww || yy !in 0 until wh) continue
                val j = yy * ww + xx
                if (off[j] > 1f) continue
                val g = 1f - min(1f, edge[(yy + y0) * gw + xx + x0] / top)
                val c = cost + (EVERY + g * g + STRAY * off[j] * off[j]) * if (dx != 0 && dy != 0) 1.41421f else 1f
                if (c < best[j]) { best[j] = c; prev[j] = i; heap.add(c, j) }
            }
        }
        if (prev[end] < 0) return intArrayOf(from, to)
        val path = ArrayList<Int>()
        var i = end
        while (i >= 0) { path += (i / ww + y0) * gw + i % ww + x0; i = prev[i] }
        return path.toIntArray().apply { reverse() }
    }

    /** Lowest cost first. Cost and cell share one Long, which sorts by cost (floats from 0 up sort like their bits). */
    private class Heap {
        private var a = LongArray(1024)
        private var n = 0
        val isEmpty get() = n == 0
        fun topCost() = Float.fromBits((a[0] ushr 32).toInt())
        fun add(cost: Float, cell: Int) {
            if (n == a.size) a = a.copyOf(2 * n)
            val v = (cost.toRawBits().toLong() shl 32) or cell.toLong()
            var i = n++
            while (i > 0 && a[(i - 1) / 2] > v) { a[i] = a[(i - 1) / 2]; i = (i - 1) / 2 }
            a[i] = v
        }
        fun pop(): Int {
            val out = a[0].toInt()
            val v = a[--n]
            var i = 0
            while (2 * i + 1 < n) {
                var c = 2 * i + 1
                if (c + 1 < n && a[c + 1] < a[c]) c++
                if (a[c] >= v) break
                a[i] = a[c]; i = c
            }
            a[i] = v
            return out
        }
    }

    private fun edges(px: IntArray): FloatArray {
        val c = Array(3) { FloatArray(gw * gh) }
        val n = IntArray(gw * gh)
        for (y in 0 until h) for (x in 0 until w) {
            val p = px[y * w + x]; val i = (y / step) * gw + x / step
            c[0][i] += ((p shr 16) and 0xFF).toFloat(); c[1][i] += ((p shr 8) and 0xFF).toFloat(); c[2][i] += (p and 0xFF).toFloat()
            n[i]++
        }
        val out = FloatArray(gw * gh)
        for (ch in c) {
            for (i in ch.indices) ch[i] /= n[i].toFloat()
            MatteRefine.boxBlur(ch, gw, gh, 1) // fine grain is no edge
            for (y in 0 until gh) for (x in 0 until gw) {
                val l = y * gw + max(0, x - 1); val r = y * gw + min(gw - 1, x + 1)
                val u = max(0, y - 1) * gw + x; val d = min(gh - 1, y + 1) * gw + x
                out[y * gw + x] = max(out[y * gw + x], abs(ch[r] - ch[l]) + abs(ch[d] - ch[u]))
            }
        }
        return out
    }

    private companion object {
        /** The most cells the edges are worked out on. */
        const val CELLS = 1_000_000f
        const val MIN_REACH = 4
        const val MAX_REACH = 40
        /** Anything fainter than this (of 255) is not treated as a full edge. */
        const val FAINT = 14f
        /** Cost of every cell, which keeps the line short, and of being a full reach from the finger. */
        const val EVERY = 0.06f
        const val STRAY = 0.35f
    }
}
