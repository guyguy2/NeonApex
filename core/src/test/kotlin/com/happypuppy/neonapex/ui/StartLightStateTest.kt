package com.happypuppy.neonapex.ui

import com.happypuppy.neonapex.sim.ControlInput
import com.happypuppy.neonapex.sim.GameEvent
import com.happypuppy.neonapex.sim.GamePhase
import com.happypuppy.neonapex.sim.RacingSimulation
import com.happypuppy.neonapex.sim.Tuning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartLightStateTest {

    @Test
    fun mapsCountdownThresholdsToRedRedDoubleAmberGreenAndHidden() {
        val dur = Tuning.COUNTDOWN_DURATION_SEC // 2.4f
        val light = Tuning.COUNTDOWN_LIGHT_SEC // 0.8f

        // Beat 3: (1.6f, 2.4f] -> RED (pod 0)
        assertEquals(StartLightStage.RED, StartLightState.stageFor(GamePhase.COUNTDOWN, dur, 0f))
        assertEquals(StartLightStage.RED, StartLightState.stageFor(GamePhase.COUNTDOWN, light * 2f + 0.01f, 0f))

        // Beat 2: (0.8f, 1.6f] -> RED_DOUBLE (pods 0+1)
        assertEquals(StartLightStage.RED_DOUBLE, StartLightState.stageFor(GamePhase.COUNTDOWN, light * 2f, 0f))
        assertEquals(StartLightStage.RED_DOUBLE, StartLightState.stageFor(GamePhase.COUNTDOWN, light + 0.01f, 0f))

        // Beat 1: [0.0f, 0.8f] -> AMBER (pods 0+1+2; green must never fire early during COUNTDOWN)
        assertEquals(StartLightStage.AMBER, StartLightState.stageFor(GamePhase.COUNTDOWN, light, 0f))
        assertEquals(StartLightStage.AMBER, StartLightState.stageFor(GamePhase.COUNTDOWN, 0.01f, 0f))
        assertEquals(StartLightStage.AMBER, StartLightState.stageFor(GamePhase.COUNTDOWN, 0f, 0f))

        // GO hold in PLAYING -> GREEN (pod 3 only)
        assertEquals(StartLightStage.GREEN, StartLightState.stageFor(GamePhase.PLAYING, 0f, StartLightState.GREEN_TOTAL_SEC))
        assertEquals(StartLightStage.GREEN, StartLightState.stageFor(GamePhase.PLAYING, 0f, 0.01f))
        assertEquals(StartLightStage.HIDDEN, StartLightState.stageFor(GamePhase.PLAYING, 0f, 0f))
        assertEquals(StartLightStage.HIDDEN, StartLightState.stageFor(GamePhase.PLAYING, 0f, -0.1f))
        assertEquals(StartLightStage.HIDDEN, StartLightState.stageFor(GamePhase.PLAYING, 0f, Float.NaN))
    }

    @Test
    fun hidesGantryWhenPausedOrInNonRacePhases() {
        val nonActivePhases = listOf(
            GamePhase.SPLASH,
            GamePhase.TITLE,
            GamePhase.TRACK_SELECT,
            GamePhase.GARAGE,
            GamePhase.SETTINGS,
            GamePhase.ABOUT,
            GamePhase.PAUSED,
            GamePhase.LEVEL_CLEAR,
            GamePhase.TIME_UP,
        )
        for (phase in nonActivePhases) {
            val snap = StartLightState.evaluate(
                phase = phase,
                countdownRemaining = 1.8f,
                greenHoldRemaining = 0.6f,
                reducedMotion = false,
            )
            assertEquals("Phase $phase must hide start lights", StartLightStage.HIDDEN, snap.stage)
            assertEquals(0f, snap.alpha, 0f)
            assertFalse(snap.redOneLit || snap.redTwoLit || snap.amberLit || snap.greenLit)
        }
    }

    @Test
    fun evaluateProvidesProgressivePositionalPodFlagsForColorblindClarity() {
        val s1 = StartLightState.evaluate(GamePhase.COUNTDOWN, 2.2f, 0f, reducedMotion = false)
        assertEquals(StartLightStage.RED, s1.stage)
        assertTrue(s1.redOneLit)
        assertFalse(s1.redTwoLit)
        assertFalse(s1.amberLit)
        assertFalse(s1.greenLit)

        val s2 = StartLightState.evaluate(GamePhase.COUNTDOWN, 1.4f, 0f, reducedMotion = false)
        assertEquals(StartLightStage.RED_DOUBLE, s2.stage)
        assertTrue(s2.redOneLit)
        assertTrue(s2.redTwoLit)
        assertFalse(s2.amberLit)
        assertFalse(s2.greenLit)

        val s3 = StartLightState.evaluate(GamePhase.COUNTDOWN, 0.5f, 0f, reducedMotion = false)
        assertEquals(StartLightStage.AMBER, s3.stage)
        assertTrue(s3.redOneLit)
        assertTrue(s3.redTwoLit)
        assertTrue(s3.amberLit)
        assertFalse(s3.greenLit)

        val go = StartLightState.evaluate(GamePhase.PLAYING, 0f, 0.5f, reducedMotion = false)
        assertEquals(StartLightStage.GREEN, go.stage)
        assertFalse(go.redOneLit)
        assertFalse(go.redTwoLit)
        assertFalse(go.amberLit)
        assertTrue(go.greenLit)
        assertEquals(1f, go.alpha, 0f)
    }

    @Test
    fun reducedMotionDisablesBeatPulseAndFadeOut() {
        // Fresh beat start (2.39s remaining): normal motion pulses, reducedMotion stays flat at 0
        val normalBeat = StartLightState.evaluate(GamePhase.COUNTDOWN, 2.39f, 0f, reducedMotion = false)
        val reducedBeat = StartLightState.evaluate(GamePhase.COUNTDOWN, 2.39f, 0f, reducedMotion = true)
        assertTrue("Normal motion should pulse at beat onset", normalBeat.beatPulse > 0.5f)
        assertEquals("Reduced motion must not pulse", 0f, reducedBeat.beatPulse, 0f)
        assertEquals(1f, reducedBeat.alpha, 0f)

        // Tail of green hold (0.10s left < GREEN_FADE_SEC 0.25s): normal fades, reduced stays solid 1f
        val normalFade = StartLightState.evaluate(GamePhase.PLAYING, 0f, 0.10f, reducedMotion = false)
        val reducedHold = StartLightState.evaluate(GamePhase.PLAYING, 0f, 0.10f, reducedMotion = true)
        assertTrue("Normal motion should fade smoothly", normalFade.alpha in 0.35f..0.45f)
        assertEquals("Reduced motion should hold crisp alpha until hidden", 1f, reducedHold.alpha, 0f)
        assertEquals(0f, reducedHold.beatPulse, 0f)
    }

    @Test
    fun handlesNanAndOutOfRangeCountdownGracefully() {
        val nanSnap = StartLightState.evaluate(GamePhase.COUNTDOWN, Float.NaN, 0f, reducedMotion = false)
        assertEquals(StartLightStage.RED, nanSnap.stage)
        assertEquals(0f, nanSnap.beatPulse, 0f)

        val negativeSnap = StartLightState.evaluate(GamePhase.COUNTDOWN, -0.5f, 0f, reducedMotion = false)
        assertEquals(StartLightStage.AMBER, negativeSnap.stage)
        assertEquals(0f, negativeSnap.beatPulse, 0f)
    }

    @Test
    fun simulationCountdownAudioBeatsAlignOneToOneWithLightStages() {
        val sim = RacingSimulation()
        sim.startCountdown()

        val initialBeat = sim.drainEvents().filterIsInstance<GameEvent.CountdownTick>().single().secondsLeft
        assertEquals(3, initialBeat)
        assertEquals(StartLightStage.RED, StartLightState.stageFor(sim.phase, sim.countdownRemaining, 0f))

        val beatToStage = mutableListOf(initialBeat to StartLightState.stageFor(sim.phase, sim.countdownRemaining, 0f))
        var steps = 0
        while (sim.phase == GamePhase.COUNTDOWN && steps < 300) {
            sim.step(RacingSimulation.FIXED_STEP, ControlInput())
            for (ev in sim.drainEvents()) {
                if (ev is GameEvent.CountdownTick) {
                    val greenHold = if (sim.phase == GamePhase.PLAYING) StartLightState.GREEN_TOTAL_SEC else 0f
                    beatToStage.add(ev.secondsLeft to StartLightState.stageFor(sim.phase, sim.countdownRemaining, greenHold))
                }
            }
            steps++
        }

        assertEquals(
            listOf(
                3 to StartLightStage.RED,
                2 to StartLightStage.RED_DOUBLE,
                1 to StartLightStage.AMBER,
                0 to StartLightStage.GREEN,
            ),
            beatToStage,
        )
    }

    @Test
    fun boostRingStageSyncsWithAmberAndGreenOnly() {
        assertEquals(BoostRingStage.NONE, StartLightState.boostRingStageFor(StartLightStage.HIDDEN))
        assertEquals(BoostRingStage.NONE, StartLightState.boostRingStageFor(StartLightStage.RED))
        assertEquals(BoostRingStage.NONE, StartLightState.boostRingStageFor(StartLightStage.RED_DOUBLE))
        assertEquals(BoostRingStage.AMBER, StartLightState.boostRingStageFor(StartLightStage.AMBER))
        assertEquals(BoostRingStage.GREEN, StartLightState.boostRingStageFor(StartLightStage.GREEN))
    }
}
