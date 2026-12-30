package com.happypuppy.neonapex.sim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class EndlessModeTest {

    @Test
    fun difficultyScalingAndCheckpointTighteningAreStrictlyMonotonic() {
        var prevTier = 0
        var prevSpeed = 0f
        var prevRivals = 0
        for (d in 0..18000 step 1500) {
            val tier = EndlessRules.tierForDistance(d.toFloat())
            val spd = EndlessRules.rivalSpeedMultiplierForTier(tier)
            val rivals = EndlessRules.activeRivalCountForTier(tier)
            assertTrue("Tier must never decrease at d=$d", tier >= prevTier)
            assertTrue("Rival speed multiplier must never decrease at tier=$tier", spd >= prevSpeed)
            assertTrue("Active rivals must never decrease at tier=$tier", rivals >= prevRivals)
            assertTrue("Rival speed capped reasonably", spd <= EndlessRules.MAX_RIVAL_SPEED_MULT)
            assertTrue("Active rivals capped at pool size", rivals <= EndlessRules.MAX_ENDLESS_RIVALS)
            prevTier = tier
            prevSpeed = spd
            prevRivals = rivals
        }
        assertTrue("Higher tier must be faster than tier 1", EndlessRules.rivalSpeedMultiplierForTier(4) > EndlessRules.rivalSpeedMultiplierForTier(1))
        assertTrue("Higher tier must spawn more rivals than tier 1", EndlessRules.activeRivalCountForTier(4) > EndlessRules.activeRivalCountForTier(1))

        var prevBonus = Float.MAX_VALUE
        for (lap in 1..20) {
            val bonus = EndlessRules.checkpointBonusForLap(lap)
            assertTrue("Checkpoint bonus must never increase at lap=$lap", bonus <= prevBonus)
            assertTrue("Checkpoint bonus must respect floor", bonus >= EndlessRules.MIN_CHECKPOINT_BONUS_SEC)
            prevBonus = bonus
        }
        assertTrue(EndlessRules.checkpointBonusForLap(5) < EndlessRules.checkpointBonusForLap(1))
        assertEquals(EndlessRules.MIN_CHECKPOINT_BONUS_SEC, EndlessRules.checkpointBonusForLap(20), 1e-4f)
    }

    @Test
    fun lightingCycleTransitionsSmoothlyAcrossAllFourPhases() {
        val seenPhases = HashSet<String>()
        var prev = EndlessRules.dayFactorForTime(0f)
        val period = EndlessRules.LIGHTING_CYCLE_PERIOD_SEC
        val step = 0.25f
        var t = 0f
        while (t <= period) {
            val state = EndlessRules.lightingStateForTime(t)
            assertTrue("dayFactor out of [0,1]: ${state.dayFactor}", state.dayFactor in 0f..1f)
            assertTrue(
                "Lighting transition jumped abruptly at t=$t: $prev -> ${state.dayFactor}",
                abs(state.dayFactor - prev) < 0.05f,
            )
            seenPhases.add(state.phaseLabel)
            prev = state.dayFactor
            t += step
        }
        assertEquals(setOf("DUSK", "NIGHT", "DAWN", "DAY"), seenPhases)
    }

    @Test
    fun endlessSimulationEscalatesTiersSurvivesMultipleLapsAndEndsOnTimeUp() {
        val sim = RacingSimulation(level = Levels.all[0], gameMode = GameMode.ENDLESS)
        sim.reset()
        assertEquals(1, sim.endlessTier)
        assertEquals(EndlessRules.BASE_ACTIVE_RIVALS, sim.activeRivalCount)

        // Drive on autopilot past 1600m (should reach Tier 2 and never trigger LEVEL_CLEAR)
        var reachedTier2 = false
        for (i in 0 until 2400) {
            sim.step(1f / 60f, ControlInput(), autopilot = true)
            if (sim.endlessTier >= 2) {
                reachedTier2 = true
                assertTrue(sim.endlessRivalSpeedMult > 1.0f)
                assertTrue(sim.activeRivalCount > EndlessRules.BASE_ACTIVE_RIVALS)
                break
            }
            assertTrue("Endless mode must never trigger LEVEL_CLEAR", sim.phase != GamePhase.LEVEL_CLEAR)
        }
        assertTrue("Expected autopilot to reach Endless Tier 2 past 1500m", reachedTier2)
        assertTrue("Should cross beyond lap 1 without clearing", sim.lap >= 1)

        // Coast/brake without checkpoints until countdown hits zero -> clean TIME_UP
        var endedCleanly = false
        for (i in 0 until 12000) {
            sim.step(1f / 60f, ControlInput(brake = true), autopilot = false)
            if (sim.phase == GamePhase.TIME_UP) {
                endedCleanly = true
                break
            }
        }
        assertTrue("Endless run must terminate cleanly on TIME_UP when clock expires", endedCleanly)
        assertEquals(0f, sim.timeRemaining, 1e-4f)
        assertTrue(sim.totalDistance > 1500f)
    }

    @Test
    fun saveManagerRecordsEndlessHighScoresAndTriggersPrismChromeUnlock() {
        val mgr = SaveManager(InMemorySaveStore())
        val first = mgr.recordEndlessRunWithOutcome(distanceM = 3200, score = 7400)
        assertNotNull(first)
        assertTrue(first!!.isNewBestDistance)
        assertTrue(first.isNewBestScore)
        assertEquals(3200, mgr.current.endless.bestDistanceM)
        assertEquals(7400, mgr.current.endless.bestScore)
        assertFalse(mgr.current.garage.unlockedRimIds.contains("prism_chrome"))

        // Worse run must NOT downgrade best distance or score
        val worse = mgr.recordEndlessRunWithOutcome(distanceM = 1800, score = 4000)
        assertNotNull(worse)
        assertFalse(worse!!.isNewBestDistance)
        assertFalse(worse.isNewBestScore)
        assertEquals(3200, mgr.current.endless.bestDistanceM)
        assertEquals(7400, mgr.current.endless.bestScore)

        // 5,000m Endless run unlocks Prism Chrome rim style
        val milestone = mgr.recordEndlessRunWithOutcome(distanceM = 5400, score = 14800)
        assertNotNull(milestone)
        assertTrue(milestone!!.isNewBestDistance)
        assertTrue(milestone.isNewBestScore)
        assertEquals(5400, mgr.current.endless.bestDistanceM)
        assertEquals(14800, mgr.current.endless.bestScore)
        assertTrue(milestone.newlyUnlockedGarageItems.contains("Prism Chrome"))
        assertTrue(mgr.current.garage.unlockedRimIds.contains("prism_chrome"))
    }

    @Test
    fun endlessModeHasNoAndroidOrGdxImports() {
        val coreRoot = listOf(File("src/main/kotlin"), File("core/src/main/kotlin"))
            .firstOrNull { it.isDirectory }
            ?: error("Could not locate core/src/main/kotlin")
        val text = File(coreRoot, "com/happypuppy/neonapex/sim/EndlessMode.kt").readText()
        assertFalse(text.contains("import android."))
        assertFalse(text.contains("import com.badlogic.gdx."))
        assertFalse(text.contains('\u2014'))
    }
}
