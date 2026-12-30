package com.happypuppy.neonapex.sim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameStateMachineTest {

    @Test
    fun allElevenPhasesExistAndDefaultToSplash() {
        val expected = setOf(
            GamePhase.SPLASH,
            GamePhase.TITLE,
            GamePhase.TRACK_SELECT,
            GamePhase.GARAGE,
            GamePhase.SETTINGS,
            GamePhase.ABOUT,
            GamePhase.COUNTDOWN,
            GamePhase.PLAYING,
            GamePhase.PAUSED,
            GamePhase.LEVEL_CLEAR,
            GamePhase.TIME_UP,
        )
        assertEquals(expected, GamePhase.entries.toSet())
        assertEquals(11, GamePhase.entries.size)

        val sm = GameStateMachine()
        assertEquals(GamePhase.SPLASH, sm.phase)
        assertNull(sm.returnTarget)
        assertNull(sm.pausedFrom)
    }

    @Test
    fun everyValidTransitionSucceedsAndInvalidTransitionsAreRejected() {
        val validEdges: Map<GamePhase, Set<GamePhase>> = mapOf(
            GamePhase.SPLASH to setOf(GamePhase.TITLE),
            GamePhase.TITLE to setOf(
                GamePhase.COUNTDOWN,
                GamePhase.TRACK_SELECT,
                GamePhase.GARAGE,
                GamePhase.SETTINGS,
                GamePhase.ABOUT,
            ),
            GamePhase.TRACK_SELECT to setOf(GamePhase.TITLE, GamePhase.PAUSED, GamePhase.COUNTDOWN),
            GamePhase.GARAGE to setOf(GamePhase.TITLE),
            GamePhase.SETTINGS to setOf(GamePhase.TITLE, GamePhase.PAUSED),
            GamePhase.ABOUT to setOf(GamePhase.TITLE),
            GamePhase.COUNTDOWN to setOf(
                GamePhase.PLAYING,
                GamePhase.PAUSED,
                GamePhase.TITLE,
                GamePhase.TRACK_SELECT,
            ),
            GamePhase.PLAYING to setOf(
                GamePhase.PAUSED,
                GamePhase.LEVEL_CLEAR,
                GamePhase.TIME_UP,
                GamePhase.COUNTDOWN,
                GamePhase.TITLE,
                GamePhase.TRACK_SELECT,
            ),
            GamePhase.PAUSED to setOf(
                GamePhase.PLAYING,
                GamePhase.COUNTDOWN,
                GamePhase.SETTINGS,
                GamePhase.TRACK_SELECT,
                GamePhase.TITLE,
            ),
            GamePhase.LEVEL_CLEAR to setOf(GamePhase.COUNTDOWN, GamePhase.TRACK_SELECT, GamePhase.TITLE),
            GamePhase.TIME_UP to setOf(GamePhase.COUNTDOWN, GamePhase.TRACK_SELECT, GamePhase.TITLE),
        )

        for (from in GamePhase.entries) {
            for (to in GamePhase.entries) {
                val sm = GameStateMachine(initialPhase = from)
                val shouldSucceed = validEdges[from]?.contains(to) == true
                val actual = sm.transitionTo(to)
                assertEquals("Transition $from -> $to", shouldSucceed, actual)
                assertEquals("Phase after $from -> $to", if (shouldSucceed) to else from, sm.phase)
            }
        }
    }

    @Test
    fun settingsAndTrackSelectRouteBackToTheirOpener() {
        // SETTINGS opened from TITLE -> Back returns to TITLE
        val fromTitle = GameStateMachine(GamePhase.TITLE)
        assertTrue(fromTitle.transitionTo(GamePhase.SETTINGS))
        assertEquals(GamePhase.TITLE, fromTitle.returnTarget)
        assertEquals(BackResult.Transitioned(GamePhase.TITLE), fromTitle.handleBack())
        assertEquals(BackResult.ExitApp, fromTitle.handleBack())

        // SETTINGS opened from PAUSED during PLAYING -> Back returns to PAUSED -> Back resumes PLAYING
        val fromPaused = GameStateMachine(GamePhase.PLAYING)
        assertTrue(fromPaused.onSystemPause())
        assertEquals(GamePhase.PAUSED, fromPaused.phase)
        assertEquals(GamePhase.PLAYING, fromPaused.pausedFrom)
        assertTrue(fromPaused.transitionTo(GamePhase.SETTINGS))
        assertEquals(GamePhase.PAUSED, fromPaused.returnTarget)
        assertEquals(BackResult.Transitioned(GamePhase.PAUSED), fromPaused.handleBack())
        assertEquals(GamePhase.PLAYING, fromPaused.pausedFrom)
        assertEquals(BackResult.Transitioned(GamePhase.PLAYING), fromPaused.handleBack())
        assertNull(fromPaused.pausedFrom)

        // TRACK_SELECT opened from PAUSED during COUNTDOWN -> Back returns to PAUSED -> Back resumes COUNTDOWN
        val fromCountdownPaused = GameStateMachine(GamePhase.COUNTDOWN)
        assertTrue(fromCountdownPaused.onSystemPause())
        assertTrue(fromCountdownPaused.transitionTo(GamePhase.TRACK_SELECT))
        assertEquals(GamePhase.PAUSED, fromCountdownPaused.returnTarget)
        assertEquals(BackResult.Transitioned(GamePhase.PAUSED), fromCountdownPaused.handleBack())
        assertEquals(BackResult.Transitioned(GamePhase.COUNTDOWN), fromCountdownPaused.handleBack())

        // TRACK_SELECT opened from TITLE -> Back returns to TITLE
        val trackFromTitle = GameStateMachine(GamePhase.TITLE)
        assertTrue(trackFromTitle.transitionTo(GamePhase.TRACK_SELECT))
        assertEquals(GamePhase.TITLE, trackFromTitle.returnTarget)
        assertEquals(BackResult.Transitioned(GamePhase.TITLE), trackFromTitle.handleBack())
        assertEquals(BackResult.ExitApp, trackFromTitle.handleBack())
    }

    @Test
    fun backKeyRoutingFromEveryPhaseNeverExitsMidRun() {
        // SPLASH consumes Back without exiting
        val splash = GameStateMachine(GamePhase.SPLASH)
        assertEquals(BackResult.Consumed, splash.handleBack())
        assertEquals(GamePhase.SPLASH, splash.phase)

        // TITLE exits cleanly
        val title = GameStateMachine(GamePhase.TITLE)
        assertEquals(BackResult.ExitApp, title.handleBack())
        assertEquals(GamePhase.TITLE, title.phase)

        // GARAGE and ABOUT return to TITLE
        for (sub in listOf(GamePhase.GARAGE, GamePhase.ABOUT, GamePhase.SETTINGS, GamePhase.TRACK_SELECT)) {
            val sm = GameStateMachine(GamePhase.TITLE)
            assertTrue(sm.transitionTo(sub))
            assertEquals(BackResult.Transitioned(GamePhase.TITLE), sm.handleBack())
        }

        // COUNTDOWN enters PAUSED, Back resumes COUNTDOWN
        val countdown = GameStateMachine(GamePhase.COUNTDOWN)
        assertEquals(BackResult.Transitioned(GamePhase.PAUSED), countdown.handleBack())
        assertEquals(BackResult.Transitioned(GamePhase.COUNTDOWN), countdown.handleBack())

        // PLAYING enters PAUSED, Back resumes PLAYING
        val playing = GameStateMachine(GamePhase.PLAYING)
        assertEquals(BackResult.Transitioned(GamePhase.PAUSED), playing.handleBack())
        assertEquals(BackResult.Transitioned(GamePhase.PLAYING), playing.handleBack())

        // PAUSED entered directly defaults resume to PLAYING
        val directPaused = GameStateMachine(GamePhase.PAUSED)
        assertEquals(BackResult.Transitioned(GamePhase.PLAYING), directPaused.handleBack())

        // LEVEL_CLEAR and TIME_UP return to TRACK_SELECT, then TITLE, then ExitApp
        for (endPhase in listOf(GamePhase.LEVEL_CLEAR, GamePhase.TIME_UP)) {
            val sm = GameStateMachine(endPhase)
            assertEquals(BackResult.Transitioned(GamePhase.TRACK_SELECT), sm.handleBack())
            assertEquals(BackResult.Transitioned(GamePhase.TITLE), sm.handleBack())
            assertEquals(BackResult.ExitApp, sm.handleBack())
        }
    }

    @Test
    fun onSystemPauseAutoPausesOnlyPlayingAndCountdown() {
        for (phase in GamePhase.entries) {
            val sm = GameStateMachine(phase)
            val paused = sm.onSystemPause()
            if (phase == GamePhase.PLAYING || phase == GamePhase.COUNTDOWN) {
                assertTrue("Expected auto-pause from $phase", paused)
                assertEquals(GamePhase.PAUSED, sm.phase)
                assertEquals(phase, sm.pausedFrom)
            } else {
                assertFalse("Did not expect auto-pause from $phase", paused)
                assertEquals(phase, sm.phase)
            }
        }
    }

    @Test
    fun modalInputIsolationKeepsDrivingControlInputNeutralForAllNonPlayingPhases() {
        val aggressiveInput = ControlInput(steer = -1f, boost = true, brake = true)

        for (phase in GamePhase.entries) {
            val sm = GameStateMachine(phase)
            val filtered = sm.filterDrivingInput(aggressiveInput)
            if (phase == GamePhase.PLAYING) {
                assertTrue(sm.canAcceptDrivingInput)
                assertFalse(sm.isModalOrNonPlaying)
                assertEquals(aggressiveInput, filtered)
            } else {
                assertFalse("Phase $phase must reject driving input", sm.canAcceptDrivingInput)
                assertTrue("Phase $phase must be treated as modal/non-playing", sm.isModalOrNonPlaying)
                assertEquals("Phase $phase must output neutral ControlInput", ControlInput(), filtered)
            }

            // Verify simulation itself also ignores driving input on every non-PLAYING phase
            if (phase != GamePhase.PLAYING) {
                val sim = RacingSimulation()
                if (phase == GamePhase.COUNTDOWN) {
                    sim.startCountdown()
                } else {
                    sim.setPhase(phase)
                }
                val startDist = sim.playerDistance
                val startLat = sim.playerLateral
                val startSpeed = sim.speed
                val startNitro = sim.nitro
                repeat(10) {
                    sim.step(RacingSimulation.FIXED_STEP, aggressiveInput, autopilot = true)
                }
                assertEquals("Distance moved during $phase", startDist, sim.playerDistance, 0f)
                assertEquals("Lateral moved during $phase", startLat, sim.playerLateral, 0f)
                assertEquals("Speed changed during $phase", startSpeed, sim.speed, 0f)
                assertEquals("Nitro changed during $phase", startNitro, sim.nitro, 0f)
                assertFalse("Boosting leaked during $phase", sim.isBoosting)
                assertFalse("Braking leaked during $phase", sim.isBraking)
            }
        }
    }

    @Test
    fun fixedTimestepAccumulatorIsDeterministicAndClampsLargeFrames() {
        val input = ControlInput(steer = 0.7f, boost = true)

        val sim60 = RacingSimulation()
        repeat(60) { sim60.step(1f / 60f, input) }

        val sim120 = RacingSimulation()
        repeat(120) { sim120.step(1f / 120f, input) }

        val sim30 = RacingSimulation()
        repeat(30) { sim30.step(1f / 30f, input) }

        val simClamped50ms = RacingSimulation()
        repeat(20) { simClamped50ms.step(0.05f, input) }

        assertEquals(1.0f, sim60.elapsedTime, 1e-4f)
        assertEquals(sim60.elapsedTime, sim120.elapsedTime, 1e-4f)
        assertEquals(sim60.elapsedTime, sim30.elapsedTime, 1e-4f)
        assertEquals(sim60.elapsedTime, simClamped50ms.elapsedTime, 1e-4f)

        assertEquals(sim60.playerDistance, sim120.playerDistance, 0f)
        assertEquals(sim60.playerDistance, sim30.playerDistance, 0f)
        assertEquals(sim60.playerDistance, simClamped50ms.playerDistance, 0f)

        assertEquals(sim60.playerLateral, sim120.playerLateral, 0f)
        assertEquals(sim60.playerLateral, sim30.playerLateral, 0f)
        assertEquals(sim60.playerLateral, simClamped50ms.playerLateral, 0f)

        assertEquals(sim60.speed, sim120.speed, 0f)
        assertEquals(sim60.nitro, sim120.nitro, 0f)
        assertEquals(sim60.score, sim120.score)

        // Frame delta larger than 0.05s is clamped to 0.05s (3 fixed steps of 1/60s)
        val simSpike = RacingSimulation()
        simSpike.step(5.0f, input)
        assertEquals(3, simSpike.fixedSubstepsLastFrame)
        assertEquals(3 * RacingSimulation.FIXED_STEP, simSpike.elapsedTime, 1e-5f)

        // Leftover sub-frame dt + max 0.05s frame hits at most MAX_SUBSTEPS (4)
        val simCap = RacingSimulation()
        simCap.step(0.016f, input) // accumulated < 1/60
        simCap.step(0.05f, input)  // total 0.066s -> 3 steps (leaves ~0.016s)
        assertTrue(simCap.fixedSubstepsLastFrame <= RacingSimulation.MAX_SUBSTEPS)
        simCap.step(0.05f, input)
        assertTrue(simCap.fixedSubstepsLastFrame <= RacingSimulation.MAX_SUBSTEPS)

        // Zero, negative, and NaN dt are safely ignored
        val beforeElapsed = simSpike.elapsedTime
        simSpike.step(0f, input)
        simSpike.step(-0.2f, input)
        simSpike.step(Float.NaN, input)
        assertEquals(beforeElapsed, simSpike.elapsedTime, 0f)
        assertEquals(0, simSpike.fixedSubstepsLastFrame)
    }

    @Test
    fun countdownTicksToPlayingAndPauseHaltsCountdownAndGameplay() {
        val sim = RacingSimulation()
        sim.startCountdown(newScore = 250)
        assertEquals(GamePhase.COUNTDOWN, sim.phase)
        assertEquals(250, sim.score)
        assertEquals("3", sim.bannerText)

        val beats = mutableListOf<Int>()
        for (e in sim.drainEvents()) {
            if (e is GameEvent.CountdownTick) beats.add(e.secondsLeft)
        }
        assertEquals(listOf(3), beats)

        // Advance 0.5s, pause, step with huge dt, verify countdown & physics stay frozen
        repeat(30) { sim.step(RacingSimulation.FIXED_STEP, ControlInput(steer = 1f, boost = true)) }
        val midCountdown = sim.countdownRemaining
        assertTrue(midCountdown in 1.8f..2.0f)

        sim.pause()
        assertEquals(GamePhase.PAUSED, sim.phase)
        repeat(120) { sim.step(0.05f, ControlInput(steer = -1f, boost = true)) }
        assertEquals(midCountdown, sim.countdownRemaining, 0f)
        assertEquals(0f, sim.elapsedTime, 0f)
        assertEquals(24f, sim.playerDistance, 0f)

        sim.resumeFromPause()
        assertEquals(GamePhase.COUNTDOWN, sim.phase)

        var steps = 0
        while (sim.phase == GamePhase.COUNTDOWN && steps < 200) {
            sim.step(RacingSimulation.FIXED_STEP, ControlInput())
            for (e in sim.drainEvents()) {
                if (e is GameEvent.CountdownTick) beats.add(e.secondsLeft)
            }
            steps++
        }
        assertEquals(GamePhase.PLAYING, sim.phase)
        assertEquals("GO!", sim.bannerText)
        assertEquals(listOf(3, 2, 1, 0), beats)

        // Pause mid-race halts elapsed time, timer, distance, and score
        repeat(30) { sim.step(RacingSimulation.FIXED_STEP, ControlInput(boost = true)) }
        val elapsedAtPause = sim.elapsedTime
        val timerAtPause = sim.timeRemaining
        val distAtPause = sim.playerDistance
        val scoreAtPause = sim.score

        sim.pause()
        repeat(60) { sim.step(0.05f, ControlInput(steer = 1f, boost = true)) }
        assertEquals(elapsedAtPause, sim.elapsedTime, 0f)
        assertEquals(timerAtPause, sim.timeRemaining, 0f)
        assertEquals(distAtPause, sim.playerDistance, 0f)
        assertEquals(scoreAtPause, sim.score)

        sim.resumeFromPause()
        assertEquals(GamePhase.PLAYING, sim.phase)
        sim.step(RacingSimulation.FIXED_STEP, ControlInput(boost = true))
        assertTrue(sim.elapsedTime > elapsedAtPause)
        assertTrue(sim.playerDistance > distAtPause)
    }

    @Test
    fun safeAreaInsetsPropagateCleanlyFor16By9And20By9CutoutDisplays() {
        // Standard 16:9 1280x720, zero insets
        val m720 = HudViewportMetrics.compute(1280, 720, SafeAreaInsets.ZERO)
        assertEquals(1.0f, m720.scalePxPerUnit, 1e-4f)
        assertEquals(1280f, m720.worldWidth, 1e-4f)
        assertEquals(720f, m720.worldHeight, 1e-4f)
        assertEquals(0f, m720.safeLeft, 1e-4f)
        assertEquals(1280f, m720.safeRight, 1e-4f)
        assertEquals(0f, m720.safeBottom, 1e-4f)
        assertEquals(720f, m720.safeTop, 1e-4f)

        // Full-HD 16:9 1920x1080, zero insets
        val m1080 = HudViewportMetrics.compute(1920, 1080, SafeAreaInsets.ZERO)
        assertEquals(1.5f, m1080.scalePxPerUnit, 1e-4f)
        assertEquals(1280f, m1080.worldWidth, 1e-4f)
        assertEquals(720f, m1080.worldHeight, 1e-4f)

        // Landscape 20:9 Pixel_10-like display (2400x1080) with left camera cutout + bottom gesture bar
        val cutoutLeft = SafeAreaInsets(leftPx = 120, topPx = 0, rightPx = 0, bottomPx = 48)
        val m20x9Left = HudViewportMetrics.compute(2400, 1080, cutoutLeft)
        assertEquals(1.5f, m20x9Left.scalePxPerUnit, 1e-4f)
        assertEquals(1600f, m20x9Left.worldWidth, 1e-4f) // unstretched extended width
        assertEquals(720f, m20x9Left.worldHeight, 1e-4f)
        assertEquals(80f, m20x9Left.safeLeft, 1e-4f)     // 120 / 1.5
        assertEquals(1600f, m20x9Left.safeRight, 1e-4f)
        assertEquals(32f, m20x9Left.safeBottom, 1e-4f)   // 48 / 1.5
        assertEquals(720f, m20x9Left.safeTop, 1e-4f)
        assertEquals(1520f, m20x9Left.safeWidth, 1e-4f)
        assertEquals(688f, m20x9Left.safeHeight, 1e-4f)
        assertEquals(840f, m20x9Left.safeCenterX, 1e-4f)

        // Reversed sensorLandscape (cutout on right)
        val cutoutRight = SafeAreaInsets(leftPx = 0, topPx = 0, rightPx = 120, bottomPx = 48)
        val m20x9Right = HudViewportMetrics.compute(2400, 1080, cutoutRight)
        assertEquals(0f, m20x9Right.safeLeft, 1e-4f)
        assertEquals(1520f, m20x9Right.safeRight, 1e-4f)
        assertEquals(32f, m20x9Right.safeBottom, 1e-4f)
        assertEquals(760f, m20x9Right.safeCenterX, 1e-4f)

        // Negative and absurd insets are sanitized safely and never invert safe rect
        val extreme = SafeAreaInsets(leftPx = -40, topPx = 9999, rightPx = 9999, bottomPx = -10)
        val mExtreme = HudViewportMetrics.compute(2400, 1080, extreme)
        assertEquals(0f, mExtreme.safeLeft, 1e-4f)
        assertEquals(0f, mExtreme.safeBottom, 1e-4f)
        assertTrue(mExtreme.safeRight >= mExtreme.safeLeft)
        assertTrue(mExtreme.safeTop >= mExtreme.safeBottom)
        assertTrue(mExtreme.safeWidth > 0f)
        assertTrue(mExtreme.safeHeight > 0f)
    }

    @Test
    fun syncFromSimulationTracksCountdownAndRaceOutcomes() {
        val sm = GameStateMachine(GamePhase.COUNTDOWN)
        assertFalse(sm.syncFromSimulation(GamePhase.COUNTDOWN))
        assertTrue(sm.syncFromSimulation(GamePhase.PLAYING))
        assertEquals(GamePhase.PLAYING, sm.phase)

        assertTrue(sm.syncFromSimulation(GamePhase.LEVEL_CLEAR))
        assertEquals(GamePhase.LEVEL_CLEAR, sm.phase)

        // Cannot jump straight from LEVEL_CLEAR to PLAYING via sync
        assertFalse(sm.syncFromSimulation(GamePhase.PLAYING))
        assertEquals(GamePhase.LEVEL_CLEAR, sm.phase)
    }

    @Test
    fun attractModeAdvancesAutopilotOnlyInTitleWithoutMutatingScoreOrTimer() {
        val sim = RacingSimulation()
        sim.setPhase(GamePhase.TITLE)

        val startDist = sim.playerDistance
        val startTime = sim.timeRemaining
        val startScore = sim.score
        val startLap = sim.lap
        val startRivalDist = sim.rivals.first().distance

        repeat(120) {
            sim.stepAttractMode(RacingSimulation.FIXED_STEP)
        }

        assertEquals(GamePhase.TITLE, sim.phase)
        assertTrue("Attract mode should advance player along track", sim.playerDistance != startDist)
        assertTrue("Attract mode should advance elapsedTime for orbit camera", sim.elapsedTime > 1.9f)
        assertTrue("Attract mode should advance rival traffic", sim.rivals.first().distance != startRivalDist)
        assertEquals("Attract mode must not decrement race timer", startTime, sim.timeRemaining, 0f)
        assertEquals("Attract mode must not alter score", startScore, sim.score)
        assertEquals("Attract mode must not alter lap", startLap, sim.lap)
        assertTrue("Attract mode must not queue race events", sim.drainEvents().isEmpty())

        // Calling stepAttractMode in any non-TITLE phase is a strict no-op
        sim.setPhase(GamePhase.SPLASH)
        val splashDist = sim.playerDistance
        val splashElapsed = sim.elapsedTime
        sim.stepAttractMode(0.05f)
        assertEquals(splashDist, sim.playerDistance, 0f)
        assertEquals(splashElapsed, sim.elapsedTime, 0f)
    }
}
