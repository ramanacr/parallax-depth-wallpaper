package com.ramanacr.parallaxdepth

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Layers the user made by marking things in the photo (a pole, a second person,
 * a boat), each with its own depth. They are cut out together with the subject,
 * and then the cut-out is divided between them here.
 *
 * Pure Kotlin on ARGB/byte arrays, so it is unit-tested.
 */
object OwnLayers {

    const val MAX = 3
    /** Where the subject sits; a layer can be a little nearer than it. */
    const val SUBJECT_DEPTH = 1f
    const val NEAREST = 1.2f
    const val NEW_DEPTH = 0.5f

    /** What the user marked, one byte a pixel (255 = in the layer), and the layer's depth (0 far … [NEAREST]). */
    class Mask(val alpha: ByteArray, val depth: Float) {
        val isEmpty get() = alpha.all { it.toInt() == 0 }
    }

    /**
     * Moves pixels into ([add]) or out of layer [target], or the subject's [edits] if it is -1, in the editor.
     * The other layers are hidden there, so what is in them stays as it is.
     */
    class Marker(private val edits: ByteArray, private val alphas: Array<ByteArray>, private val target: Int, private val add: Boolean) {

        /** Moves pixel [i] by [s] (0..1). */
        fun mark(i: Int, s: Float) {
            var free = 255
            for (k in alphas.indices) if (k != target) free -= alphas[k][i].toInt() and 0xFF
            if (free <= 0 && (add || target < 0)) return
            if (target < 0) edits[i] = towards(edits[i], if (add) 255 else 0, s * free / 255f).toByte()
            else {
                val a = alphas[target]
                a[i] = (if (add) max(a[i].toInt() and 0xFF, min(free, towards(a[i], 255, s))) else towards(a[i], 0, s)).toByte()
            }
        }

        private fun towards(b: Byte, to: Int, s: Float): Int {
            val v = b.toInt() and 0xFF
            return (v + (to - v) * s).roundToInt()
        }
    }

    /** How far (fraction of width) a layer continues behind a nearer one, so no gap opens when they move. */
    private const val UNDER = 0.05f

    /** Leftovers thinner than twice this (fraction of width) beside a layer are its soft rim, not the subject. */
    private const val RIM = 0.008f

    /**
     * Place in the drawing order: behind the clock, a layer still goes in front of all of the
     * background (whose planes end at 0.65), however far away it moves.
     */
    fun order(depth: Float): Float =
        if (depth < ParallaxRenderer.CLOCK_DEPTH) 0.655f + 0.04f * depth / ParallaxRenderer.CLOCK_DEPTH else max(depth, ParallaxRenderer.CLOCK_DEPTH + 0.001f)

    /** [edits] with everything in a layer forced to be cut out. */
    fun withEdits(own: List<Mask>, edits: ByteArray?): ByteArray? {
        if (own.isEmpty()) return edits
        val out = edits?.copyOf() ?: CutEdits.blank(own[0].alpha.size)
        for (m in own) for (i in out.indices) {
            val a = m.alpha[i].toInt() and 0xFF
            if (a == 0) continue
            val e = out[i].toInt() and 0xFF
            out[i] = (e + (255 - e) * a / 255).toByte()
        }
        return out
    }

    /**
     * Divides the cut-out between the own layers and the subject.
     *
     * @param photo opaque ARGB
     * @param front the whole cut-out, unpremultiplied ARGB
     * @param matte the automatic matte, which with [edits] says what the subject is
     * @param out gets each layer's index and unpremultiplied ARGB pixels; the subject comes with index own.size
     */
    fun split(
        photo: IntArray, front: IntArray, matte: FloatArray, edits: ByteArray?,
        own: List<Mask>, w: Int, h: Int, out: (Int, IntArray) -> Unit,
    ) {
        val n = w * h
        fun whole(i: Int) = (front[i] ushr 24) / 255f
        fun marked(k: Int, i: Int) = (own[k].alpha[i].toInt() and 0xFF) / 255f
        val subject = FloatArray(n) { i ->
            var left = 1f
            for (k in own.indices) left -= marked(k, i)
            min(whole(i), (if (edits == null) matte[i] else CutEdits.apply(matte[i], edits[i])) * max(0f, left))
        }
        val rim = rims(subject, own, w, h)
        // Each one's own part of the cut-out.
        fun part(k: Int) = FloatArray(n) { i ->
            if (k == own.size) { if (rim[i] >= 0) 0f else subject[i] }
            else if (rim[i].toInt() == k) whole(i) else min(whole(i), marked(k, i))
        }
        fun depth(k: Int) = if (k < own.size) own[k].depth else SUBJECT_DEPTH
        // Nearest first, so that [cover] is what lies in front of the one being made.
        val cover = FloatArray(n)
        val reach = max(2, (w * UNDER).roundToInt())
        for (k in (0..own.size).sortedByDescending { depth(it) }) {
            val mine = part(k)
            val around = MatteRefine.dilate(BooleanArray(n) { mine[it] > 0.5f }, w, h, reach)
            val under = BooleanArray(n) { around[it] && cover[it] > 0f && mine[it] < 1f }
            val fill = if (under.any { it }) MatteRefine.plate(photo, BooleanArray(n) { mine[it] < 0.95f }, w, h) else null
            out(k, IntArray(n) { i ->
                var a = mine[i]
                var colour = front[i]
                if (fill != null && under[i]) {
                    // At a shared edge the two add up to solid; at the nearer one's outer edge nothing shows through.
                    a = max(if (a > 0.02f) min(1f, a + cover[i]) else 0f, ((cover[i] - 0.8f) / 0.2f).coerceIn(0f, 1f))
                    if (mine[i] < 0.5f) colour = fill[i]
                }
                ((a * 255f).roundToInt() shl 24) or (colour and 0xFFFFFF)
            })
            for (i in 0 until n) cover[i] = min(1f, cover[i] + mine[i])
        }
    }

    /**
     * What the user marks ends a little inside or outside of the cut-out's soft edge. The slivers this
     * leaves would stay behind when the layer moves: for each such pixel, the layer it goes to (else -1).
     */
    private fun rims(subject: FloatArray, own: List<Mask>, w: Int, h: Int): ByteArray {
        val n = w * h
        val r = max(2, (w * RIM).roundToInt())
        // The subject without anything thinner than 2r: shrunk, then grown back (and a little over, for its own soft edge).
        val inner = MatteRefine.dilate(BooleanArray(n) { subject[it] < 0.5f }, w, h, r)
        val solid = MatteRefine.dilate(BooleanArray(n) { !inner[it] }, w, h, r + 2)
        val out = ByteArray(n) { -1 }
        for (k in own.indices) {
            val beside = MatteRefine.dilate(BooleanArray(n) { own[k].alpha[it] < 0 }, w, h, 3 * r) // alpha of 128 or more
            for (i in 0 until n) if (out[i] < 0 && beside[i] && !solid[i] && subject[i] > 0f) out[i] = k.toByte()
        }
        return out
    }
}
