package com.happypuppy.neonapex.sim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class RacingSimulationTest {

    @Test
    fun trackSplineFormsSmoothClosedLoop() {
        val spline = TrackSpline()
        assertTrue("Track length should exceed 1200m, was ${spline.totalLength}", spline.totalLength > 1200f)

        val pStart = spline.sample(0f)
        val pEnd = spline.sample(spline.totalLength - 0.01f)
        val gap = hypot(pStart.x - pEnd.x, pStart.z - pEnd.z)
        assertTrue("Closed loop start/end gap too large: $gap", gap < 0.2f)

        // Tangent and right vectors must be orthonormal everywhere
        for (i in 0 until 32) {
            val p = spline.sample((i / 32f) * spline.totalLength)
            val tLen = hypot(p.tangentX, p.tangentZ)
            val rLen = hypot(p.rightX, p.rightZ)
            val dot = p.tangentX * p.rightX + p.tangentZ * p.rightZ
            assertEquals(1f, tLen, 0.01f)
            assertEquals(1f, rLen, 0.01f)
            assertEquals(0f, dot, 0.01f)
        }
    }

    @Test
    fun allLevelsFormSmoothNonIntersectingClosedLoops() {
        assertEquals(6, Levels.all.size)
        for (level in Levels.all) {
            val spline = TrackSpline(level.controlPoints)
            assertTrue(
                "Level ${level.name} length should exceed 1200m, was ${spline.totalLength}",
                spline.totalLength > 1200f,
            )

            val pStart = spline.sample(0f)
            val pEnd = spline.sample(spline.totalLength - 0.01f)
            val gap = hypot(pStart.x - pEnd.x, pStart.z - pEnd.z)
            assertTrue("Level ${level.name} closed loop gap too large: $gap", gap < 0.2f)

            val samples = 144
            val pts = Array(samples) { i -> spline.sample((i.toFloat() / samples) * spline.totalLength) }
            for (p in pts) {
                assertEquals(1f, hypot(p.tangentX, p.tangentZ), 0.01f)
                assertEquals(1f, hypot(p.rightX, p.rightZ), 0.01f)
                assertEquals(0f, p.tangentX * p.rightX + p.tangentZ * p.rightZ, 0.01f)
            }

            // Ensure no non-adjacent segments intersect and non-adjacent legs keep >= 70m clearance
            val minArcSepMeters = 100f
            val stepMeters = spline.totalLength / samples
            val minSampleGap = (minArcSepMeters / stepMeters).toInt().coerceAtLeast(3)
            var minNonAdjacentClearance = Float.POSITIVE_INFINITY

            for (i in 0 until samples) {
                val a1 = pts[i]
                val a2 = pts[(i + 1) % samples]
                for (j in i + 2 until samples) {
                    if (i == 0 && j == samples - 1) continue
                    val b1 = pts[j]
                    val b2 = pts[(j + 1) % samples]
                    assertFalse(
                        "Level ${level.name} self-intersects between segments $i and $j",
                        segmentsIntersect(a1.x, a1.z, a2.x, a2.z, b1.x, b1.z, b2.x, b2.z),
                    )
                    val idxDiff = minOf(j - i, samples - (j - i))
                    if (idxDiff >= minSampleGap) {
                        val d = hypot(a1.x - b1.x, a1.z - b1.z)
                        if (d < minNonAdjacentClearance) minNonAdjacentClearance = d
                    }
                }
            }
            assertTrue(
                "Level ${level.name} non-adjacent segment clearance $minNonAdjacentClearance m < 70m",
                minNonAdjacentClearance >= 70f,
            )
        }
    }

    @Test
    fun playerAcceleratesSteersWithinRoadAndCompletesLap() {
        val sim = RacingSimulation()
        val initialSpeed = sim.speed

        // Steer hard right and boost for 2 seconds
        repeat(120) {
            sim.step(1f / 60f, ControlInput(steer = 1f, boost = true))
        }
        assertTrue("Boost should increase speed above initial", sim.speed > initialSpeed + 20f)
        assertTrue("Player lateral must stay clamped to road", abs(sim.playerLateral) <= Tuning.PLAYER_MAX_LATERAL + 1e-4f)
        assertTrue("Boost should consume nitro", sim.nitro < Tuning.NITRO_START)

        // Level 1 has targetLaps = 1, so finishing lap 1 transitions to LEVEL_CLEAR
        var steps = 0
        while (sim.phase == GamePhase.PLAYING && steps < 4000) {
            sim.step(1f / 60f, ControlInput(), autopilot = true)
            steps++
        }
        assertEquals(GamePhase.LEVEL_CLEAR, sim.phase)
        assertEquals(1, sim.lap)
        assertTrue("Best lap time should be recorded", sim.bestLapTime > 5f)
        assertTrue("All checkpoints should have been hit", sim.checkpointsHit == sim.level.checkpointCount)
        assertEquals("LEVEL CLEAR!", sim.bannerText)
        assertTrue("Score should include distance, checkpoints, and time bonus", sim.score > 1000)

        val events = sim.drainEvents()
        assertTrue("Should emit LapCompleted", events.any { it is GameEvent.LapCompleted && it.lapJustFinished == 1 })
        assertTrue("Should emit LevelCleared", events.any { it is GameEvent.LevelCleared && it.levelNumber == 1 })
        assertTrue("Draining again should return empty list", sim.drainEvents().isEmpty())
    }

    @Test
    fun boostPadIncreasesSpeedAndNitro() {
        val sim = RacingSimulation()
        val pad = sim.boostPads.first()
        var hit = false
        for (i in 0 until 800) {
            val steer = ((pad.lateral - sim.playerLateral) * 0.6f).coerceIn(-1f, 1f)
            sim.step(1f / 60f, ControlInput(steer = steer, boost = false))
            if (sim.padBoostTimer > 0f) {
                hit = true
                break
            }
        }
        assertTrue("Player steering toward first boost pad should trigger pad boost", hit)
        assertTrue("Should emit BoostPadHit", sim.drainEvents().any { it is GameEvent.BoostPadHit })
        assertTrue("Score should include boost pad bonus", sim.score >= Tuning.SCORE_BOOST_PAD)
    }

    @Test
    fun timeUpAndLowTimeTicksFireWhenTimerExpires() {
        val noGateLevel = Levels.all.first().copy(initialTimeSec = 12f, checkpointCount = 0)
        val sim = RacingSimulation(level = noGateLevel)
        val ticks = mutableListOf<Int>()
        var gotTimeUp = false
        repeat(1000) {
            sim.step(1f / 60f, ControlInput(brake = true))
            for (e in sim.drainEvents()) {
                when (e) {
                    is GameEvent.LowTimeTick -> ticks.add(e.secondsLeft)
                    GameEvent.TimeUp -> gotTimeUp = true
                    else -> Unit
                }
            }
            if (gotTimeUp) return@repeat
        }
        assertEquals(GamePhase.TIME_UP, sim.phase)
        assertEquals(0f, sim.timeRemaining, 1e-5f)
        assertEquals("TIME UP", sim.bannerText)
        assertEquals((10 downTo 1).toList(), ticks)
        assertTrue("Should emit TimeUp", gotTimeUp)

        // Stepping after TIME_UP must not drain score or change phase
        val scoreAtEnd = sim.score
        sim.step(1f / 60f, ControlInput())
        assertEquals(GamePhase.TIME_UP, sim.phase)
        assertEquals(scoreAtEnd, sim.score)
    }

    @Test
    fun lowTimeWarningResetsAfterCheckpointExtension() {
        val sim = RacingSimulation()
        val ticks = mutableListOf<Int>()
        var extended = false
        var gotTimeUp = false
        // Braking steadily crosses gate 0 just before 0s, extending back above 10s
        repeat(2600) {
            sim.step(1f / 60f, ControlInput(brake = true))
            for (e in sim.drainEvents()) {
                when (e) {
                    is GameEvent.LowTimeTick -> ticks.add(e.secondsLeft)
                    is GameEvent.CheckpointExtended -> extended = true
                    GameEvent.TimeUp -> gotTimeUp = true
                    else -> Unit
                }
            }
            if (gotTimeUp) return@repeat
        }
        assertTrue("Braking player should still cross first checkpoint and extend time", extended)
        assertEquals(GamePhase.TIME_UP, sim.phase)
        assertTrue("LowTimeTick should re-fire after extending past 10s", ticks.count { it == 10 } >= 2)
    }

    @Test
    fun checkpointExtendsTimeOncePerLapAndMultiLapProgressionWorks() {
        val level2 = Levels.all[1]
        val sim = RacingSimulation(level = level2)
        assertEquals(2, sim.levelNumber())
        assertTrue(sim.hasNextLevel())
        assertEquals(level2.checkpointCount, sim.checkpointGates.size)

        var lap2Seen = false
        var checkpointEvents = 0
        var steps = 0
        while (sim.phase == GamePhase.PLAYING && steps < 8000) {
            sim.step(1f / 60f, ControlInput(), autopilot = true)
            for (e in sim.drainEvents()) {
                when (e) {
                    is GameEvent.CheckpointExtended -> checkpointEvents++
                    is GameEvent.LapCompleted -> if (e.lapJustFinished == 1) lap2Seen = true
                    else -> Unit
                }
            }
            steps++
        }
        assertTrue("Level 2 should complete lap 1 and advance to lap 2", lap2Seen)
        assertEquals(GamePhase.LEVEL_CLEAR, sim.phase)
        assertEquals(2, sim.lap)
        assertEquals(level2.checkpointCount * level2.targetLaps, checkpointEvents)
        assertEquals(checkpointEvents, sim.checkpointsHit)

        val carryScore = sim.score
        sim.reset(newScore = carryScore)
        assertEquals(GamePhase.PLAYING, sim.phase)
        assertEquals(carryScore, sim.score)
        assertEquals(1, sim.lap)
        assertEquals(0, sim.checkpointsHit)
        assertEquals(level2.initialTimeSec, sim.timeRemaining, 1e-4f)
        assertTrue("All checkpoint gates reset to lap 1", sim.checkpointGates.all { it.activeLap == 1 })
    }

    @Test
    fun allSixLevelsAreClearableByAutopilotWithPositiveTimeMargin() {
        assertEquals(6, Levels.all.size)
        for (level in Levels.all) {
            val sim = RacingSimulation(level = level)
            assertEquals(level.index + 1, sim.levelNumber())
            assertEquals(level.index < Levels.all.lastIndex, sim.hasNextLevel())
            assertEquals(level.rivalCount, sim.rivals.size)
            assertEquals(level.boostPadCount, sim.boostPads.size)
            assertEquals(level.checkpointCount, sim.checkpointGates.size)

            var steps = 0
            while (sim.phase == GamePhase.PLAYING && steps < 15_000) {
                sim.step(1f / 60f, ControlInput(), autopilot = true)
                steps++
            }
            assertEquals(
                "Autopilot failed to clear ${level.name} (elapsed=${sim.elapsedTime}, lap=${sim.lap}/${level.targetLaps})",
                GamePhase.LEVEL_CLEAR,
                sim.phase,
            )
            assertTrue(
                "Autopilot cleared ${level.name} without positive time margin: ${sim.timeRemaining}s",
                sim.timeRemaining > 0f,
            )
            assertTrue(
                "Autopilot should finish ${level.name} within Bronze threshold (${level.medalThresholds.bronzeSec}s), elapsed=${sim.elapsedTime}s",
                sim.elapsedTime <= level.medalThresholds.bronzeSec,
            )
        }
    }

    @Test
    fun renderConfigTogglesAllSixDesignPrinciples() {
        val cfg = RenderConfig()
        assertEquals(6, cfg.enabledPillarCount())
        cfg.planarReflections = false
        cfg.volumetricLight = false
        assertEquals(4, cfg.enabledPillarCount())
        assertEquals(ColorGradePreset.TOKYO_RAIN, cfg.gradePreset.next())
        assertEquals(CameraMode.BUMPER, cfg.cameraMode.next())
        assertEquals(false, cfg.daytime)
        assertEquals(false, cfg.muted)
        cfg.daytime = true
        cfg.muted = true
        assertTrue(cfg.daytime)
        assertTrue(cfg.muted)
    }

    private fun segmentsIntersect(
        ax: Float, az: Float, bx: Float, bz: Float,
        cx: Float, cz: Float, dx: Float, dz: Float,
    ): Boolean {
        val d1 = cross(cx, cz, dx, dz, ax, az)
        val d2 = cross(cx, cz, dx, dz, bx, bz)
        val d3 = cross(ax, az, bx, bz, cx, cz)
        val d4 = cross(ax, az, bx, bz, dx, dz)
        return ((d1 > 0f && d2 < 0f) || (d1 < 0f && d2 > 0f)) &&
            ((d3 > 0f && d4 < 0f) || (d3 < 0f && d4 > 0f))
    }

    private fun cross(ax: Float, az: Float, bx: Float, bz: Float, px: Float, pz: Float): Float =
        (bx - ax) * (pz - az) - (bz - az) * (px - ax)
}
