package com.ramanacr.parallaxdepth

import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Kinds of live effect drawn between the picture's depth layers. */
enum class EffectKind(val label: String, val defaultColor: Int) {
    NONE("None", 0),
    SNOW("Snow", 0xFFFFFFFF.toInt()),
    RAIN("Rain", 0xFFB8D4F0.toInt()),
    FIREFLIES("Fireflies", 0xFFFFE27A.toInt()),
    DUST("Light dust", 0xFFFFF1D6.toInt()),
    PETALS("Petals", 0xFFFFB7C9.toInt()),
}

/** Which depths the particles fill, from far (0) to past the subject (1+). */
enum class EffectPlace(val label: String, val near: Float, val far: Float) {
    BEHIND("Behind subject", 0.05f, 0.92f),
    AROUND("Around subject", 0.05f, 1.15f),
    FRONT("In front", 1.02f, 1.2f),
}

/** A picture's live effect; saved per scene as JSON. */
data class EffectSpec(
    val kind: EffectKind = EffectKind.NONE,
    /** 0..1: how many particles. */
    val amount: Float = 0.5f,
    /** 0..1: how fast they move. */
    val speed: Float = 0.5f,
    /** 0..1: how big they are. */
    val size: Float = 0.5f,
    val place: EffectPlace = EffectPlace.AROUND,
    /** Null = the kind's own colour. */
    val color: Int? = null,
) {
    val active get() = kind != EffectKind.NONE && amount > 0f
    val tint get() = color ?: kind.defaultColor

    fun toJson(): String = JSONObject().apply {
        put("kind", kind.name); put("amount", amount.toDouble()); put("speed", speed.toDouble())
        put("size", size.toDouble()); put("place", place.name)
        color?.let { put("color", it) }
    }.toString()

    companion object {
        fun fromJson(json: String?): EffectSpec {
            if (json.isNullOrBlank()) return EffectSpec()
            return runCatching {
                val o = JSONObject(json)
                val d = EffectSpec()
                EffectSpec(
                    kind = runCatching { EffectKind.valueOf(o.optString("kind")) }.getOrDefault(d.kind),
                    amount = o.optDouble("amount", d.amount.toDouble()).toFloat().coerceIn(0f, 1f),
                    speed = o.optDouble("speed", d.speed.toDouble()).toFloat().coerceIn(0f, 1f),
                    size = o.optDouble("size", d.size.toDouble()).toFloat().coerceIn(0f, 1f),
                    place = runCatching { EffectPlace.valueOf(o.optString("place")) }.getOrDefault(d.place),
                    color = if (o.has("color")) o.getInt("color") else null,
                )
            }.getOrDefault(EffectSpec())
        }
    }
}

/**
 * The particles of a live effect, simulated in screen units: x 0..1 left to
 * right, y 0..1 top to bottom, z the depth they are drawn at (0 far, 1 the
 * subject). Nearer particles are bigger and faster, as they would be. Pure
 * Kotlin with a fixed seed, so it is unit-tested; the renderer only draws it.
 */
class ParticleField(seed: Int = 7) {

    private val rnd = Random(seed)
    var spec = EffectSpec()
        private set

    var count = 0
        private set
    val x = FloatArray(MAX)
    val y = FloatArray(MAX)
    val z = FloatArray(MAX)
    /** Per-particle phase 0..2π for flicker, sway and spin. */
    val phase = FloatArray(MAX)
    /** Per-particle size variation, around 1. */
    val scale = FloatArray(MAX)
    private var time = 0f

    fun configure(next: EffectSpec) {
        val placeChanged = next.place != spec.place || next.kind != spec.kind
        spec = next
        val wanted = if (!next.active) 0 else (maxFor(next.kind) * next.amount).roundToInt().coerceIn(1, MAX)
        if (placeChanged) count = 0
        while (count < wanted) { spawn(count, anywhere = true); count++ }
        count = wanted
    }

    /**
     * Moves the particles on by [dt] seconds; [wind] (-1..1, from tilting the
     * phone sideways) leans rain and blows snow, petals and dust.
     */
    fun step(dt: Float, wind: Float) {
        if (count == 0) return
        time += dt
        val s = 0.25f + spec.speed * 1.5f
        for (i in 0 until count) {
            val near = 0.45f + z[i] * 0.75f // nearer = faster on screen
            when (spec.kind) {
                EffectKind.SNOW -> {
                    y[i] += dt * s * 0.09f * near
                    x[i] += dt * (wind * 0.06f + 0.012f * sin(time * 0.9f + phase[i])) * near
                }
                EffectKind.RAIN -> {
                    y[i] += dt * s * 0.9f * near
                    x[i] += dt * (wind * 0.25f + 0.04f) * near
                }
                EffectKind.PETALS -> {
                    y[i] += dt * s * 0.06f * near
                    x[i] += dt * (wind * 0.07f + 0.025f + 0.02f * sin(time * 0.7f + phase[i])) * near
                }
                EffectKind.FIREFLIES -> {
                    val a = phase[i] + time * 0.35f * s
                    x[i] += dt * 0.018f * s * cos(a)
                    y[i] += dt * 0.014f * s * sin(a * 1.3f)
                }
                EffectKind.DUST -> {
                    x[i] += dt * (0.006f + wind * 0.02f) * s
                    y[i] -= dt * 0.004f * s * (1f + sin(time * 0.3f + phase[i]))
                }
                EffectKind.NONE -> Unit
            }
            // Leaving the screen: come back on the other side at a fresh spot.
            val m = MARGIN
            when {
                y[i] > 1f + m -> { respawnEdge(i); y[i] = -m }
                y[i] < -m -> { respawnEdge(i); y[i] = 1f + m }
                x[i] > 1f + m -> { x[i] = -m; y[i] = rnd.nextFloat() }
                x[i] < -m -> { x[i] = 1f + m; y[i] = rnd.nextFloat() }
            }
        }
    }

    /** 0..1 brightness of particle [i] now (fireflies blink, dust twinkles). */
    fun alpha(i: Int): Float = when (spec.kind) {
        EffectKind.FIREFLIES -> (0.55f + 0.45f * sin(time * 2.2f + phase[i] * 3f)).coerceIn(0f, 1f).let { it * it }
        EffectKind.DUST -> 0.35f + 0.25f * sin(time * 0.8f + phase[i] * 2f)
        EffectKind.RAIN -> 0.55f
        else -> 0.9f
    }

    /** Spin of particle [i] in radians (petals tumble; rain leans with the wind). */
    fun rotation(i: Int, wind: Float): Float = when (spec.kind) {
        EffectKind.PETALS -> phase[i] + time * (0.6f + (i % 5) * 0.15f)
        EffectKind.RAIN -> -(wind * 0.25f + 0.04f) / 0.9f
        else -> 0f
    }

    private fun spawn(i: Int, anywhere: Boolean) {
        x[i] = rnd.nextFloat() * (1f + 2 * MARGIN) - MARGIN
        y[i] = if (anywhere) rnd.nextFloat() * (1f + 2 * MARGIN) - MARGIN else -MARGIN
        z[i] = spec.place.near + rnd.nextFloat() * (spec.place.far - spec.place.near)
        phase[i] = rnd.nextFloat() * (2 * PI).toFloat()
        scale[i] = 0.7f + rnd.nextFloat() * 0.6f
    }

    private fun respawnEdge(i: Int) {
        x[i] = rnd.nextFloat()
        phase[i] = rnd.nextFloat() * (2 * PI).toFloat()
    }

    companion object {
        const val MAX = 480
        private const val MARGIN = 0.06f

        /** Particles at full amount, per kind. */
        fun maxFor(kind: EffectKind): Int = when (kind) {
            EffectKind.RAIN -> 480
            EffectKind.SNOW -> 320
            EffectKind.DUST -> 90
            EffectKind.FIREFLIES -> 60
            EffectKind.PETALS -> 70
            EffectKind.NONE -> 0
        }

        /** Base size of a particle, as a fraction of screen width, before depth and variation. */
        fun baseSize(spec: EffectSpec): Float {
            val k = 0.5f + spec.size
            return k * when (spec.kind) {
                EffectKind.SNOW -> 0.012f
                EffectKind.RAIN -> 0.045f // streak length
                EffectKind.FIREFLIES -> 0.022f
                EffectKind.DUST -> 0.03f
                EffectKind.PETALS -> 0.024f
                EffectKind.NONE -> 0f
            }
        }

        fun sizeAt(spec: EffectSpec, z: Float, scale: Float) = baseSize(spec) * scale * (0.45f + max(0f, z) * 0.9f)
    }
}
