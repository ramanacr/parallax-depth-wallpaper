package com.ramanacr.parallaxdepth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveEffectTest {

    @Test
    fun specSurvivesJson() {
        val s = EffectSpec(EffectKind.FIREFLIES, 0.3f, 0.8f, 0.2f, EffectPlace.BEHIND, 0xFF112233.toInt())
        assertEquals(s, EffectSpec.fromJson(s.toJson()))
        assertEquals(EffectSpec(), EffectSpec.fromJson(null))
        assertEquals(EffectSpec(), EffectSpec.fromJson("not json"))
        assertEquals(EffectKind.NONE, EffectSpec.fromJson("{\"kind\":\"LASERS\"}").kind)
    }

    @Test
    fun countFollowsAmountAndNoneHasNoParticles() {
        val f = ParticleField()
        f.configure(EffectSpec(EffectKind.SNOW, amount = 1f))
        assertEquals(ParticleField.maxFor(EffectKind.SNOW), f.count)
        f.configure(EffectSpec(EffectKind.SNOW, amount = 0.5f))
        assertEquals(ParticleField.maxFor(EffectKind.SNOW) / 2, f.count)
        f.configure(EffectSpec(EffectKind.NONE))
        assertEquals(0, f.count)
    }

    @Test
    fun particlesStayInTheirDepthRange() {
        for (place in EffectPlace.entries) {
            val f = ParticleField()
            f.configure(EffectSpec(EffectKind.SNOW, amount = 1f, place = place))
            for (i in 0 until f.count) assertTrue("$place ${f.z[i]}", f.z[i] >= place.near && f.z[i] <= place.far)
        }
        // "Behind subject" never reaches the subject (depth 1) or the clock's front.
        assertTrue(EffectPlace.BEHIND.far < 1f)
        assertTrue(EffectPlace.FRONT.near > 1f)
    }

    @Test
    fun particlesKeepFlowingOnScreenForever() {
        for (kind in EffectKind.entries.filter { it != EffectKind.NONE }) {
            val f = ParticleField()
            f.configure(EffectSpec(kind, amount = 1f, speed = 1f))
            repeat(3000) { f.step(1f / 30f, wind = if (it % 600 < 300) 1f else -1f) }
            for (i in 0 until f.count) {
                assertTrue("$kind x ${f.x[i]}", f.x[i] in -0.2f..1.2f)
                assertTrue("$kind y ${f.y[i]}", f.y[i] in -0.2f..1.2f)
                assertTrue(f.alpha(i) in 0f..1f)
            }
        }
    }

    @Test
    fun snowAndRainFall() {
        val f = ParticleField()
        f.configure(EffectSpec(EffectKind.RAIN, amount = 0.1f))
        val y0 = f.y[0]
        f.step(0.02f, 0f)
        assertTrue(f.y[0] > y0 || f.y[0] < 0f) // fell, or wrapped to the top
    }

    @Test
    fun nearerParticlesAreBigger() {
        val s = EffectSpec(EffectKind.SNOW)
        assertTrue(ParticleField.sizeAt(s, 1f, 1f) > ParticleField.sizeAt(s, 0.1f, 1f))
    }
}
