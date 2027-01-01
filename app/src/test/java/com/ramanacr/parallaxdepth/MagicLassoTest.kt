package com.ramanacr.parallaxdepth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

class MagicLassoTest {
    private val w = 400
    private val h = 300

    private fun noisy(r: Int, g: Int, b: Int, rnd: Random): Int {
        fun c(v: Int) = (v + rnd.nextInt(-12, 13)).coerceIn(0, 255)
        return (0xFF shl 24) or (c(r) shl 16) or (c(g) shl 8) or c(b)
    }

    private fun circle(cx: Float, cy: Float, r: Float) =
        FloatArray(60) { cx + r * cos(it * 0.10472f) } to FloatArray(60) { cy + r * sin(it * 0.10472f) }

    private fun select(photo: IntArray, xs: FloatArray, ys: FloatArray, hint: ((Int) -> Boolean)? = null): MagicLasso.Selection {
        val b = MagicLasso.area(xs, ys, w, h)
        val bw = b.right - b.left
        val px = IntArray(bw * (b.bottom - b.top)) { photo[(b.top + it / bw) * w + b.left + it % bw] }
        val likely = hint?.let { f -> ByteArray(px.size) { if (f((b.top + it / bw) * w + b.left + it % bw)) -1 else 0 } }
        return MagicLasso.select(px, b, xs, ys, likely)
    }

    @Test
    fun `a loose loop snaps to the thing inside it`() {
        val rnd = Random(1)
        fun ball(x: Int, y: Int) = hypot(x - 200f, y - 150f) < 60
        val photo = IntArray(w * h) { if (ball(it % w, it / w)) noisy(200, 90, 40, rnd) else noisy(60, 110, 70, rnd) }
        val (xs, ys) = circle(205f, 148f, 95f)
        val sel = select(photo, xs, ys)
        assertTrue(sel.snapped)
        val mask = ByteArray(w * h)
        CutEdits.forSelected(w, sel) { i, s -> if (s > 0.5f) mask[i] = 1 }
        val wrong = mask.indices.count { (mask[it].toInt() == 1) != ball(it % w, it / w) }
        assertTrue("$wrong pixels wrong", wrong < 200)
    }

    @Test
    fun `with nothing to snap to, the loop itself is used`() {
        val photo = IntArray(w * h) { 0xFF808080.toInt() }
        val (xs, ys) = circle(200f, 150f, 50f)
        val sel = select(photo, xs, ys)
        assertFalse(sel.snapped)
        var area = 0f
        CutEdits.forSelected(w, sel) { _, s -> area += s }
        assertEquals(Math.PI * 50 * 50, area.toDouble(), 250.0)
    }

    @Test
    fun `a loop past the edge of the picture works`() {
        val rnd = Random(2)
        val photo = IntArray(w * h) { if (it % w in 180..219) noisy(200, 120, 40, rnd) else noisy(40, 60, 90, rnd) }
        val sel = select(photo, floatArrayOf(160f, 240f, 240f, 160f), floatArrayOf(-20f, -20f, 320f, 320f))
        assertTrue(sel.snapped)
        var area = 0f
        CutEdits.forSelected(w, sel) { _, s -> area += s }
        assertEquals(40f * h, area, 400f)
    }

    @Test
    fun `a loop that stops just short of the edge reaches it`() {
        val p = MagicLasso.reachEdges(floatArrayOf(-30f, 3f, 11f, 200f, 395f, 420f), 400)
        assertEquals(listOf(-30f, -1f, 11f, 200f, 401f, 420f), p.toList())
    }

    @Test
    fun `something like it farther off does not count against it`() {
        val rnd = Random(5)
        fun rock(x: Int, y: Int) = hypot(x - 120f, y - 150f) < 40
        // The loop's box reaches the cliff, which looks just like the rock, but the loop does not.
        val photo = IntArray(w * h) { if (rock(it % w, it / w) || it % w - it / w > 60) noisy(150, 110, 70, rnd) else noisy(50, 90, 110, rnd) }
        val (xs, ys) = circle(120f, 150f, 58f)
        val sel = select(photo, xs, ys)
        val mask = BooleanArray(w * h)
        CutEdits.forSelected(w, sel) { i, s -> if (s > 0.5f) mask[i] = true }
        val wrong = mask.indices.count { mask[it] != rock(it % w, it / w) }
        assertTrue("$wrong pixels wrong", sel.snapped && wrong < 250)
    }

    /** A dark-haired head on a bright body before dark trees, beside a pole that is in the cut-out as well. */
    @Test
    fun `the cut-out helps where the thing looks like its surroundings`() {
        val rnd = Random(4)
        fun head(x: Int, y: Int) = hypot(x - 180f, y - 100f) < 30
        fun body(x: Int, y: Int) = x in 140..220 && y in 120..240
        fun pole(x: Int) = x in 250..280
        val photo = IntArray(w * h) {
            val x = it % w; val y = it / w
            if (pole(x)) noisy(210, 130, 40, rnd) else if (body(x, y)) noisy(230, 180, 220, rnd) else noisy(40, 45, 40, rnd)
        }
        val sel = select(photo, floatArrayOf(120f, 240f, 240f, 120f), floatArrayOf(50f, 50f, 260f, 260f)) {
            val x = it % w; val y = it / w
            head(x, y) || body(x, y) || pole(x)
        }
        val mask = BooleanArray(w * h)
        CutEdits.forSelected(w, sel) { i, s -> if (s > 0.5f) mask[i] = true }
        val wrong = mask.indices.count { mask[it] != (head(it % w, it / w) || body(it % w, it / w)) }
        assertTrue("$wrong pixels wrong", wrong < 400)
    }

    /** Compared with trying every possible cut. */
    @Test
    fun `max flow finds the cheapest cut`() {
        val rnd = Random(3)
        val dx = intArrayOf(1, 0, 1, 1); val dy = intArrayOf(0, 1, 1, -1)
        repeat(300) {
            val gw = 4; val gh = 3
            val lean = FloatArray(gw * gh) { rnd.nextInt(-20, 21).toFloat() }
            val flow = MagicLasso.MaxFlow(gw, gh)
            val edges = ArrayList<Triple<Int, Int, Float>>()
            for (y in 0 until gh) for (x in 0 until gw) for (k in 0..3) {
                val xx = x + dx[k]; val yy = y + dy[k]
                if (xx >= gw || yy !in 0 until gh) continue
                val v = rnd.nextInt(0, 9).toFloat()
                edges += Triple(y * gw + x, yy * gw + xx, v)
                flow.edge(y * gw + x, k, v)
            }
            lean.forEachIndexed { i, v -> flow.terminal(i, v) }
            fun cost(sel: (Int) -> Boolean): Float {
                var c = 0f
                for (i in lean.indices) if (sel(i)) c += maxOf(0f, -lean[i]) else c += maxOf(0f, lean[i])
                for ((a, b, v) in edges) if (sel(a) != sel(b)) c += v
                return c
            }
            val best = (0 until (1 shl (gw * gh))).minOf { bits -> cost { (bits shr it) and 1 == 1 } }
            val got = flow.solve()
            assertEquals(best, cost { got[it] }, 0.001f)
        }
    }
}
