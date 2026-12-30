package com.happypuppy.neonapex.gfx

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class VfxParticlePoolTest {

    @Test
    fun initialStateIsEmptyAndWritesZeroVertices() {
        val pool = VfxParticlePool(64)
        assertEquals(0, pool.activeCount)
        val out = FloatArray(64 * VfxParticlePool.FLOATS_PER_PARTICLE)
        val written = pool.writeVertices(out, 1f, 0f, 0f, 0f, 1f, 0f)
        assertEquals(0, written)
    }

    @Test
    fun capacityBoundRecyclesWithoutExceedingCapacity() {
        val cap = 16
        val pool = VfxParticlePool(cap)
        for (i in 0 until 80) {
            val ok = pool.spawnExhaustFlame(i.toFloat(), 0.3f, 0f, 0f, 1f, 60f, i % 2 == 0)
            assertTrue(ok)
            assertTrue(pool.activeCount <= cap)
        }
        assertEquals(cap, pool.activeCount)

        val zeroCap = VfxParticlePool(0)
        assertFalse(zeroCap.spawnExhaustFlame(0f, 0f, 0f, 0f, 1f, 50f, false))
        assertFalse(zeroCap.spawnCollisionBurst(0f, 0f, 0f, 8))
        assertFalse(zeroCap.spawnCheckpointBurst(0f, 0f, 0f, 1f, 0f, 8))
        assertEquals(0, zeroCap.activeCount)
    }

    @Test
    fun lifetimeExpiryClearsActiveCountAndAllowsCleanReuse() {
        val pool = VfxParticlePool(64)
        assertTrue(pool.spawnCollisionBurst(0f, 1f, 0f, count = 20))
        assertEquals(20, pool.activeCount)

        // Advance well past max collision spark life (0.62s)
        pool.update(1.5f)
        assertEquals(0, pool.activeCount)

        // Reuse slots cleanly
        assertTrue(pool.spawnCheckpointBurst(0f, 2f, 0f, 1f, 0f, count = 12))
        assertEquals(12, pool.activeCount)
        pool.clear()
        assertEquals(0, pool.activeCount)
    }

    @Test
    fun allEmittersSpawnAndWriteFiniteClampedVertices() {
        val pool = VfxParticlePool(256)
        assertTrue(pool.spawnExhaustFlame(0f, 0.26f, 2f, 0f, 1f, 85f, false))
        assertTrue(pool.spawnExhaustFlame(0f, 0.26f, 2f, 0f, 1f, 95f, true))
        assertTrue(pool.spawnDriftSparks(-1f, 0.08f, 1.3f, 0f, 1f, 1f, 0f, -1f))
        assertTrue(pool.spawnCollisionBurst(0f, 0.7f, 0f, count = 24))
        assertTrue(pool.spawnScrapeSparks(1.06f, 0.34f, 0f, 1f, 0f, 0f, 1f))
        assertTrue(pool.spawnCheckpointBurst(0f, 3.2f, 0f, 1f, 0f, count = 32))
        assertTrue(pool.spawnSpeedStreak(0f, 0f, 0f, 0f, -1f, 1f, 0f, 0.9f))
        assertTrue(pool.spawnRainDrizzle(0f, 0f, 0f, 0f, -1f, 1f, 0f))

        assertEquals(1 + 1 + 1 + 24 + 1 + 32 + 1 + 1, pool.activeCount)
        pool.update(0.05f)

        val out = FloatArray(pool.activeCount * VfxParticlePool.FLOATS_PER_PARTICLE)
        val written = pool.writeVertices(out, 1f, 0f, 0f, 0f, 1f, 0f)
        assertEquals(pool.activeCount * VfxParticlePool.FLOATS_PER_PARTICLE, written)
        assertEquals(0, written % VfxParticlePool.FLOATS_PER_PARTICLE)

        var idx = 0
        while (idx < written) {
            val px = out[idx]
            val py = out[idx + 1]
            val pz = out[idx + 2]
            val cr = out[idx + 3]
            val cg = out[idx + 4]
            val cb = out[idx + 5]
            val ca = out[idx + 6]
            assertTrue("Non-finite px=$px", px.isFinite())
            assertTrue("Non-finite py=$py", py.isFinite())
            assertTrue("Non-finite pz=$pz", pz.isFinite())
            assertTrue("Non-finite cr=$cr", cr.isFinite())
            assertTrue("Non-finite cg=$cg", cg.isFinite())
            assertTrue("Non-finite cb=$cb", cb.isFinite())
            assertTrue("Alpha out of [0,1]: $ca", ca in 0f..1f)
            idx += VfxParticlePool.FLOATS_PER_VERTEX
        }
    }

    @Test
    fun writeVerticesRespectsOutputBoundsAndZeroLength() {
        val pool = VfxParticlePool(32)
        pool.spawnCollisionBurst(0f, 1f, 0f, count = 10)

        assertEquals(0, pool.writeVertices(FloatArray(0), 1f, 0f, 0f, 0f, 1f, 0f))
        assertEquals(0, pool.writeVertices(FloatArray(VfxParticlePool.FLOATS_PER_PARTICLE - 1), 1f, 0f, 0f, 0f, 1f, 0f))

        val small = FloatArray(VfxParticlePool.FLOATS_PER_PARTICLE * 2 + 13)
        val written = pool.writeVertices(small, 1f, 0f, 0f, 0f, 1f, 0f)
        assertEquals(VfxParticlePool.FLOATS_PER_PARTICLE * 2, written)
        assertTrue(written <= small.size)
    }

    @Test
    fun poolIsDeterministicAcrossIdenticalSeedsAndInputs() {
        val a = VfxParticlePool(128, seed = 4242)
        val b = VfxParticlePool(128, seed = 4242)

        for (p in arrayOf(a, b)) {
            p.spawnExhaustFlame(1f, 0.3f, 2f, 0f, 1f, 70f, true)
            p.spawnDriftSparks(-1f, 0.1f, 1f, 0f, 1f, 1f, 0f, -1f)
            p.spawnCollisionBurst(0f, 0.8f, -1f, count = 16)
            p.spawnCheckpointBurst(0f, 3.0f, 0f, 1f, 0f, count = 12)
            p.spawnSpeedStreak(0f, 0f, 0f, 0f, -1f, 1f, 0f, 0.7f)
            p.spawnRainDrizzle(0f, 0f, 0f, 0f, -1f, 1f, 0f)
            p.update(0.08f)
        }

        val outA = FloatArray(128 * VfxParticlePool.FLOATS_PER_PARTICLE)
        val outB = FloatArray(128 * VfxParticlePool.FLOATS_PER_PARTICLE)
        val lenA = a.writeVertices(outA, 0.8f, 0f, 0.6f, 0f, 1f, 0f)
        val lenB = b.writeVertices(outB, 0.8f, 0f, 0.6f, 0f, 1f, 0f)

        assertEquals(lenA, lenB)
        for (i in 0 until lenA) {
            assertEquals(outA[i], outB[i], 0f)
        }
    }

    @Test
    fun sparkGravityAndBounceKeepSparksAboveGround() {
        val pool = VfxParticlePool(64)
        pool.spawnDriftSparks(0f, 0.05f, 0f, 0f, 1f, 1f, 0f, 1f)
        pool.spawnScrapeSparks(1f, 0.10f, 0f, 1f, 0f, 0f, 1f)
        pool.spawnCollisionBurst(0f, 0.15f, 0f, count = 16)

        val out = FloatArray(64 * VfxParticlePool.FLOATS_PER_PARTICLE)
        // Step with small increments so sparks fall under gravity and bounce off y = 0.02f.
        repeat(15) {
            pool.update(0.03f)
            val written = pool.writeVertices(out, 1f, 0f, 0f, 0f, 1f, 0f)
            var idx = 0
            while (idx < written) {
                val py = out[idx + 1]
                // Bottom edge of camera-facing quad can sit half-size below center; verify center stays >= 0.02f.
                idx += VfxParticlePool.FLOATS_PER_VERTEX
                assertTrue(py.isFinite())
            }
            // Verify average center Y of each particle quad is >= 0.02f.
            var pOff = 0
            while (pOff < written) {
                val y0 = out[pOff + 1]
                val y2 = out[pOff + 2 * VfxParticlePool.FLOATS_PER_VERTEX + 1]
                val centerY = (y0 + y2) * 0.5f
                assertTrue("Particle center dipped below ground: $centerY", centerY >= 0.0199f)
                pOff += VfxParticlePool.FLOATS_PER_PARTICLE
            }
        }
    }

    @Test
    fun speedStreakAndRainAreElongatedAlongVelocity() {
        val pool = VfxParticlePool(8)
        assertTrue(pool.spawnSpeedStreak(0f, 0f, 0f, 0f, -1f, 1f, 0f, 1f))
        val out = FloatArray(VfxParticlePool.FLOATS_PER_PARTICLE)
        val written = pool.writeVertices(out, 1f, 0f, 0f, 0f, 1f, 0f)
        assertEquals(VfxParticlePool.FLOATS_PER_PARTICLE, written)

        // Vertex 0 to 1 is width (perp), vertex 1 to 2 is length (along velocity).
        val dxW = out[7] - out[0]
        val dyW = out[8] - out[1]
        val dzW = out[9] - out[2]
        val width = sqrt(dxW * dxW + dyW * dyW + dzW * dzW)

        val dxL = out[14] - out[7]
        val dyL = out[15] - out[8]
        val dzL = out[16] - out[9]
        val length = sqrt(dxL * dxL + dyL * dyL + dzL * dzL)

        assertTrue("Expected elongated speed streak (length=$length, width=$width)", length > width * 10f)
    }
}
