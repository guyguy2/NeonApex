package com.happypuppy.neonapex.sim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sign

class GameplayMechanicsTest {

    @Test
    fun tuningKeepPinsRemainBalancedAndUnchanged() {
        // Vehicle speed envelope Keep pins (GAME_BRIEF.md Section 3)
        assertEquals(42f, Tuning.BASE_CRUISE_SPEED, 0f)
        assertEquals(66f, Tuning.MAX_NORMAL_SPEED, 0f)
        assertEquals(98f, Tuning.MAX_BOOST_SPEED, 0f)
        assertEquals(18f, Tuning.ACCEL_RATE, 0f)
        assertEquals(46f, Tuning.BOOST_ACCEL_RATE, 0f)
        assertEquals(44f, Tuning.BRAKE_DECEL_RATE, 0f)

        // Responsive drift-boost feel Keep pins
        assertEquals(42f, Tuning.STEER_ACCEL, 0f)
        assertEquals(14.5f, Tuning.STEER_MAX_LATERAL_SPEED, 0f)
        assertEquals(9.5f, Tuning.STEER_DAMPING, 0f)
        assertEquals(1.38f, Tuning.DRIFT_STEER_MULTIPLIER, 0f)
        assertEquals(0.24f, Tuning.CENTRIFUGAL_FORCE, 0f)
        assertEquals(28f, Tuning.NITRO_DRAIN_PER_SEC, 0f)
        assertEquals(14f, Tuning.NITRO_DRIFT_BONUS_PER_SEC, 0f)
        assertEquals(34f, Tuning.BOOST_PAD_NITRO_GAIN, 0f)
        assertEquals(1.15f, Tuning.BOOST_PAD_DURATION, 0f)
        assertEquals(0.62f, Tuning.COLLISION_SPEED_FACTOR, 0f)

        // Phase 3A additive constants match Game Brief balance
        assertEquals(2.4f, Tuning.COUNTDOWN_DURATION_SEC, 0f)
        assertEquals(-0.20f, Tuning.LAUNCH_WINDOW_EARLY, 0f)
        assertEquals(0.25f, Tuning.LAUNCH_WINDOW_LATE, 0f)
        assertEquals(16f, Tuning.LAUNCH_SPEED_IMPULSE, 0f)
        assertEquals(20f, Tuning.LAUNCH_NITRO_BONUS, 0f)
        assertEquals(5.2f, Tuning.NEAR_MISS_LONG_RANGE, 0f)
        assertEquals(2.15f, Tuning.NEAR_MISS_LAT_MIN, 0f)
        assertEquals(3.95f, Tuning.NEAR_MISS_LAT_MAX, 0f)
        assertEquals(52f, Tuning.NEAR_MISS_MIN_SPEED, 0f)
        assertEquals(200, Tuning.SCORE_NEAR_MISS)
        assertEquals(4.5f, Tuning.COMBO_DECAY_SEC, 0f)
        assertEquals(5, Tuning.COMBO_MAX_MULT)
        assertEquals(6f, Tuning.DRAFT_MIN_DIST, 0f)
        assertEquals(32f, Tuning.DRAFT_MAX_DIST, 0f)
        assertEquals(1.85f, Tuning.DRAFT_LAT_TOLERANCE, 0f)
        assertEquals(6.5f, Tuning.DRAFT_SPEED_BONUS, 0f)
        assertEquals(9.5f, Tuning.DRAFT_NITRO_PER_SEC, 0f)
        assertEquals(500, Tuning.SCORE_CLEAN_LAP)
        assertEquals(0.95f, Tuning.RECOVERY_INVULN_SEC, 0f)
        assertEquals(0.65f, Tuning.RIVAL_TELEGRAPH_SEC, 0f)
    }

    @Test
    fun countdownLaunchBoostPerfectTapBeforeGoGrantsImpulseAndNitro() {
        val sim = RacingSimulation()
        sim.startCountdown()
        sim.drainEvents()

        val initialSpeed = sim.speed
        val initialNitro = sim.nitro
        val initialDistance = sim.playerDistance

        // Advance until ~0.12s before GO (inside [-0.20s, 0s] launch window)
        while (sim.countdownRemaining > 0.14f) {
            sim.step(RacingSimulation.FIXED_STEP, ControlInput())
        }
        assertEquals(GamePhase.COUNTDOWN, sim.phase)

        // Tap boost for 2 frames then release BEFORE GO
        repeat(2) {
            sim.step(RacingSimulation.FIXED_STEP, ControlInput(steer = 1f, boost = true))
        }
        // Car must remain stationary and unmodified while still in COUNTDOWN
        assertEquals(GamePhase.COUNTDOWN, sim.phase)
        assertEquals(initialDistance, sim.playerDistance, 0f)
        assertEquals(initialSpeed, sim.speed, 0f)
        assertEquals(initialNitro, sim.nitro, 0f)

        // Finish countdown with neutral input
        val goEvents = mutableListOf<GameEvent>()
        while (sim.phase == GamePhase.COUNTDOWN) {
            sim.step(RacingSimulation.FIXED_STEP, ControlInput())
            goEvents.addAll(sim.drainEvents())
        }

        assertEquals(GamePhase.PLAYING, sim.phase)
        assertEquals(LaunchOutcome.PERFECT, sim.launchOutcome)
        assertEquals(1, sim.perfectLaunchCount)
        assertEquals(initialSpeed + Tuning.LAUNCH_SPEED_IMPULSE, sim.speed, 1e-3f)
        assertEquals(
            (initialNitro + Tuning.LAUNCH_NITRO_BONUS).coerceAtMost(Tuning.NITRO_MAX),
            sim.nitro,
            1e-3f,
        )
        assertEquals("APEX LAUNCH!", sim.bannerText)
        assertTrue(
            "Expected LaunchBoost event on GO",
            goEvents.any { it is GameEvent.LaunchBoost && it.speedBonus == Tuning.LAUNCH_SPEED_IMPULSE },
        )
        assertTrue(
            "Expected APEX_LAUNCH popup",
            goEvents.any { it is GameEvent.FloatingPopup && it.kind == PopupKind.APEX_LAUNCH },
        )
    }

    @Test
    fun countdownLaunchBoostHoldInWindowAndPostGoLateWindowWork() {
        // Case 1: Holding boost starting at ~0.12s before GO through GO grants Perfect Launch
        val holdSim = RacingSimulation()
        holdSim.startCountdown()
        while (holdSim.countdownRemaining > 0.14f) {
            holdSim.step(RacingSimulation.FIXED_STEP, ControlInput())
        }
        holdSim.drainEvents()
        val holdEvents = mutableListOf<GameEvent>()
        while (holdSim.phase == GamePhase.COUNTDOWN) {
            holdSim.step(RacingSimulation.FIXED_STEP, ControlInput(boost = true))
            holdEvents.addAll(holdSim.drainEvents())
        }
        assertEquals(LaunchOutcome.PERFECT, holdSim.launchOutcome)
        assertEquals(1, holdEvents.count { it is GameEvent.LaunchBoost })

        // Case 2: Tapping boost 0.15s AFTER GO (within +0.25s late window) grants Perfect Launch
        val lateSim = RacingSimulation()
        lateSim.startCountdown()
        while (lateSim.phase == GamePhase.COUNTDOWN) {
            lateSim.step(RacingSimulation.FIXED_STEP, ControlInput())
        }
        lateSim.drainEvents()
        assertEquals(LaunchOutcome.NONE, lateSim.launchOutcome)
        assertTrue(lateSim.launchWindowRemaining > 0.20f)

        repeat(9) { // 0.15s after GO
            lateSim.step(RacingSimulation.FIXED_STEP, ControlInput())
        }
        val speedBeforeTap = lateSim.speed
        lateSim.step(RacingSimulation.FIXED_STEP, ControlInput(boost = true))
        val lateEvents = lateSim.drainEvents()
        assertEquals(LaunchOutcome.PERFECT, lateSim.launchOutcome)
        assertTrue("Late window tap should grant launch impulse", lateSim.speed > speedBeforeTap + 14f)
        assertTrue(lateEvents.any { it is GameEvent.LaunchBoost })

        // Case 3: Pressing boost 0.35s after GO (outside +0.25s window) gives normal launch, no bonus
        val missedSim = RacingSimulation()
        missedSim.startCountdown()
        while (missedSim.phase == GamePhase.COUNTDOWN) {
            missedSim.step(RacingSimulation.FIXED_STEP, ControlInput())
        }
        missedSim.drainEvents()
        repeat(21) { // 0.35s after GO
            missedSim.step(RacingSimulation.FIXED_STEP, ControlInput())
        }
        assertEquals(LaunchOutcome.NORMAL, missedSim.launchOutcome)
        missedSim.step(RacingSimulation.FIXED_STEP, ControlInput(boost = true))
        val missedEvents = missedSim.drainEvents()
        assertFalse("Late tap after window must not trigger LaunchBoost", missedEvents.any { it is GameEvent.LaunchBoost })
    }

    @Test
    fun countdownEarlyMashCausesBriefWheelSpinWithoutHarshStall() {
        val spinSim = RacingSimulation()
        val normalSim = RacingSimulation()
        spinSim.startCountdown()
        normalSim.startCountdown()

        // Advance to 1.2s remaining (> 0.35s early mash threshold)
        while (spinSim.countdownRemaining > 1.2f) {
            spinSim.step(RacingSimulation.FIXED_STEP, ControlInput())
            normalSim.step(RacingSimulation.FIXED_STEP, ControlInput())
        }
        spinSim.drainEvents()
        normalSim.drainEvents()

        // Hold boost continuously from 1.2s before GO all the way through GO
        val spinEvents = mutableListOf<GameEvent>()
        while (spinSim.phase == GamePhase.COUNTDOWN) {
            spinSim.step(RacingSimulation.FIXED_STEP, ControlInput(boost = true))
            normalSim.step(RacingSimulation.FIXED_STEP, ControlInput())
            spinEvents.addAll(spinSim.drainEvents())
        }

        assertEquals(GamePhase.PLAYING, spinSim.phase)
        assertEquals(LaunchOutcome.WHEEL_SPIN, spinSim.launchOutcome)
        assertEquals(Tuning.LAUNCH_WHEELSPIN_DURATION_SEC, spinSim.wheelSpinTimer, 1e-4f)
        assertTrue(spinEvents.any { it is GameEvent.LaunchWheelSpin })
        assertFalse("Early mash must not award LaunchBoost", spinEvents.any { it is GameEvent.LaunchBoost })

        // Step for 0.25s with neutral input and compare initial ramp vs normal launch
        repeat(15) {
            spinSim.step(RacingSimulation.FIXED_STEP, ControlInput())
            normalSim.step(RacingSimulation.FIXED_STEP, ControlInput())
        }
        assertEquals(0f, spinSim.wheelSpinTimer, 1e-4f)
        assertTrue(
            "Wheel spin should never stall below BASE_CRUISE_SPEED, was ${spinSim.speed}",
            spinSim.speed > Tuning.BASE_CRUISE_SPEED,
        )
        assertTrue(
            "Wheel spin should have a slight ramp delay vs normal launch (${spinSim.speed} vs ${normalSim.speed})",
            spinSim.speed < normalSim.speed - 1.5f,
        )
    }

    @Test
    fun nearMissTriggersEscalatingComboNitroAndPerRivalCooldown() {
        val sim = RacingSimulation()
        // Move rivals out of the way first, then build speed above NEAR_MISS_MIN_SPEED (52 m/s)
        for (rival in sim.rivals) {
            rival.distance = sim.track.wrapDistance(sim.playerDistance + 900f)
            rival.laneTimer = 99f
        }
        while (sim.speed < 60f) {
            sim.step(RacingSimulation.FIXED_STEP, ControlInput(boost = false))
        }
        // Keep nitro below max so we can observe +6 nitro gain per near-miss
        while (sim.nitro > 40f) {
            sim.step(RacingSimulation.FIXED_STEP, ControlInput(boost = true))
        }
        sim.drainEvents()

        val nearMissEvents = mutableListOf<GameEvent.NearMiss>()
        val popupEvents = mutableListOf<GameEvent.FloatingPopup>()

        // Place 6 rivals sequentially at lateral clearance 3.0m (inside 2.15..3.95m) ahead of player
        val passCount = sim.rivals.size.coerceAtMost(6)
        assertEquals(6, passCount)
        for (i in 0 until passCount) {
            val rival = sim.rivals[i]
            val targetLat = (sim.playerLateral + 3.0f).coerceAtMost(Tuning.PLAYER_MAX_LATERAL)
            val safeLat = if (abs(targetLat - sim.playerLateral) in 2.5f..3.6f) {
                targetLat
            } else {
                sim.playerLateral - 3.0f
            }
            rival.lateral = safeLat
            rival.targetLateral = safeLat
            rival.pendingTargetLateral = safeLat
            rival.laneTimer = 99f
            rival.distance = sim.track.wrapDistance(sim.playerDistance + 6.5f)

            val nitroBefore = sim.nitro
            val scoreBefore = sim.score
            // Step 15 frames (0.25s) to pass cleanly across rival's longitudinal window
            val passEvents = mutableListOf<GameEvent>()
            repeat(15) {
                sim.step(RacingSimulation.FIXED_STEP, ControlInput())
                passEvents.addAll(sim.drainEvents())
            }
            val nm = passEvents.filterIsInstance<GameEvent.NearMiss>()
            assertEquals("Pass $i should emit exactly one NearMiss (cooldown prevents spam)", 1, nm.size)
            nearMissEvents.add(nm.first())
            popupEvents.addAll(passEvents.filterIsInstance<GameEvent.FloatingPopup>().filter { it.kind == PopupKind.NEAR_MISS })

            val expectedMult = (i + 1).coerceAtMost(Tuning.COMBO_MAX_MULT)
            assertEquals(expectedMult, nm.first().multiplier)
            assertEquals(Tuning.SCORE_NEAR_MISS * expectedMult, nm.first().points)
            assertEquals(expectedMult, sim.comboMultiplier)
            assertTrue("Score should include scaled near-miss bonus", sim.score >= scoreBefore + nm.first().points)
            assertTrue("Nitro should increase by at least NEAR_MISS_NITRO_BONUS", sim.nitro >= nitroBefore + Tuning.NEAR_MISS_NITRO_BONUS - 0.5f)

            // Park passed rival far behind
            rival.distance = sim.track.wrapDistance(sim.playerDistance - 200f)
        }

        assertEquals(listOf(1, 2, 3, 4, 5, 5), nearMissEvents.map { it.multiplier })
        assertEquals(6, sim.nearMissCount)
        assertEquals(5, sim.bestComboMultiplier)
        assertEquals(6, popupEvents.size)
        assertTrue("Combo decay timer should be active", sim.comboTimer > 4.0f)
        assertTrue("Combo decay fraction should be in (0, 1]", sim.comboDecayFraction in 0.85f..1.0f)

        // Verify wide lateral clearance (> 3.95m) does NOT trigger near-miss
        val wideRival = sim.rivals[0]
        wideRival.nearMissCooldown = 0f
        wideRival.lateral = sim.playerLateral + 5.0f
        wideRival.targetLateral = wideRival.lateral
        wideRival.distance = sim.track.wrapDistance(sim.playerDistance + 6.5f)
        val wideEvents = mutableListOf<GameEvent>()
        repeat(15) {
            sim.step(RacingSimulation.FIXED_STEP, ControlInput())
            wideEvents.addAll(sim.drainEvents())
        }
        assertTrue("Wide pass > 3.95m must not trigger NearMiss", wideEvents.none { it is GameEvent.NearMiss })
    }

    @Test
    fun brakingWhileHoldingBoostDoesNotDrainNitro() {
        val noPadLevel = Levels.all.first().copy(boostPadCount = 0, initialTimeSec = 60f)
        val sim = RacingSimulation(level = noPadLevel)
        for (r in sim.rivals) {
            r.distance = sim.track.wrapDistance(sim.playerDistance + 900f)
            r.laneTimer = 99f
        }
        // Drain nitro partway so we can verify it does not drop further while braking + boosting
        repeat(40) {
            sim.step(RacingSimulation.FIXED_STEP, ControlInput(boost = true))
        }
        val nitroBefore = sim.nitro
        val speedBefore = sim.speed
        repeat(20) {
            sim.step(RacingSimulation.FIXED_STEP, ControlInput(boost = true, brake = true))
        }
        assertTrue("Braking must decelerate even if boost is held", sim.speed < speedBefore)
        assertTrue("Nitro must not drain while braking (before=$nitroBefore after=${sim.nitro})", sim.nitro >= nitroBefore)
    }

    @Test
    fun comboDecaysAfterTimerAndResetsImmediatelyOnCollision() {
        val sim = RacingSimulation()
        for (r in sim.rivals) {
            r.distance = sim.track.wrapDistance(sim.playerDistance + 900f)
            r.laneTimer = 99f
        }
        while (sim.speed < 60f) {
            sim.step(RacingSimulation.FIXED_STEP, ControlInput())
        }
        sim.drainEvents()

        fun triggerOneNearMiss(rivalIndex: Int) {
            val r = sim.rivals[rivalIndex]
            r.nearMissCooldown = 0f
            r.lateral = sim.playerLateral + 3.0f
            r.targetLateral = r.lateral
            r.distance = sim.track.wrapDistance(sim.playerDistance + 2.0f)
            sim.step(RacingSimulation.FIXED_STEP, ControlInput())
            r.distance = sim.track.wrapDistance(sim.playerDistance + 900f)
            sim.drainEvents()
        }

        // Build x2 combo then let COMBO_DECAY_SEC (4.5s) expire
        triggerOneNearMiss(0)
        triggerOneNearMiss(1)
        assertEquals(2, sim.comboMultiplier)

        val decayEvents = mutableListOf<GameEvent>()
        repeat(280) { // 4.67s > 4.5s
            sim.step(RacingSimulation.FIXED_STEP, ControlInput())
            decayEvents.addAll(sim.drainEvents())
        }
        assertEquals(1, sim.comboMultiplier)
        assertEquals(0f, sim.comboTimer, 1e-5f)
        assertTrue(
            "Expected ComboReset(DECAYED, previousMultiplier=2, previousCount=2) event",
            decayEvents.any {
                it is GameEvent.ComboReset &&
                    it.reason == ComboResetReason.DECAYED &&
                    it.previousMultiplier == 2 &&
                    it.previousCount == 2
            },
        )

        // Build x2 combo again, then collide with a rival -> immediate reset to x1
        triggerOneNearMiss(2)
        triggerOneNearMiss(3)
        assertEquals(2, sim.comboMultiplier)
        assertTrue(sim.comboTimer > 4.0f)

        val blocker = sim.rivals[4]
        blocker.lateral = sim.playerLateral
        blocker.targetLateral = sim.playerLateral
        blocker.distance = sim.track.wrapDistance(sim.playerDistance + 1.5f)
        sim.step(RacingSimulation.FIXED_STEP, ControlInput())
        val impactEvents = sim.drainEvents()

        assertTrue("Expected Collision event", impactEvents.any { it is GameEvent.Collision })
        assertTrue(
            "Expected ComboReset(COLLISION, previousMultiplier=2) event",
            impactEvents.any {
                it is GameEvent.ComboReset &&
                    it.reason == ComboResetReason.COLLISION &&
                    it.previousMultiplier == 2
            },
        )
        assertEquals(1, sim.comboMultiplier)
        assertEquals(0f, sim.comboTimer, 1e-5f)
    }

    @Test
    fun slipstreamDraftingBuildsChargeBoostsTopSpeedAndNitroRegen() {
        val noPadLevel = Levels.all.first().copy(boostPadCount = 0, initialTimeSec = 60f)
        val draftSim = RacingSimulation(level = noPadLevel)
        val openSim = RacingSimulation(level = noPadLevel)

        // Park all rivals far away on both sims first
        for (r in openSim.rivals) {
            r.distance = openSim.track.wrapDistance(openSim.playerDistance + 900f)
            r.laneTimer = 99f
        }
        for (r in draftSim.rivals) {
            r.distance = draftSim.track.wrapDistance(draftSim.playerDistance + 900f)
            r.laneTimer = 99f
        }

        // Drain nitro low first so regen delta stays unclipped, then coast cleanly to MAX_NORMAL_SPEED (66 m/s)
        while (draftSim.nitro > 12f) {
            draftSim.step(RacingSimulation.FIXED_STEP, ControlInput(boost = true))
            openSim.step(RacingSimulation.FIXED_STEP, ControlInput(boost = true))
        }
        repeat(160) { // ~2.67s coast: speed settles cleanly at 66 m/s while nitro is ~27
            draftSim.step(RacingSimulation.FIXED_STEP, ControlInput())
            openSim.step(RacingSimulation.FIXED_STEP, ControlInput())
        }
        assertEquals(Tuning.MAX_NORMAL_SPEED, draftSim.speed, 0.25f)
        assertEquals(Tuning.MAX_NORMAL_SPEED, openSim.speed, 0.25f)
        assertTrue("Nitro should remain well below max before measuring draft regen", draftSim.nitro < 50f)
        draftSim.drainEvents()
        openSim.drainEvents()

        val leadRival = draftSim.rivals[0]
        val draftEvents = mutableListOf<GameEvent>()

        // Hold leadRival 18m directly ahead (within 6..32m draft range, 0m lateral offset) for 1.6s
        var nitroAtDraftStart = 0f
        var openNitroAtDraftStart = 0f
        var draftActivated = false
        repeat(96) {
            leadRival.distance = draftSim.track.wrapDistance(draftSim.playerDistance + 18f)
            leadRival.lateral = draftSim.playerLateral
            leadRival.targetLateral = draftSim.playerLateral
            leadRival.laneTimer = 99f

            draftSim.step(RacingSimulation.FIXED_STEP, ControlInput())
            openSim.step(RacingSimulation.FIXED_STEP, ControlInput())
            val evs = draftSim.drainEvents()
            draftEvents.addAll(evs)

            if (!draftActivated && draftSim.isSlipstreaming) {
                draftActivated = true
                nitroAtDraftStart = draftSim.nitro
                openNitroAtDraftStart = openSim.nitro
            }
        }

        assertTrue("Slipstream should activate after 0.45s in rival wake", draftActivated)
        assertTrue("draftCharge should reach 1.0", draftSim.draftCharge >= 0.99f)
        assertTrue(
            "Expected SlipstreamActive(active=true) event",
            draftEvents.any { it is GameEvent.SlipstreamActive && it.active && it.rivalId == leadRival.id },
        )
        assertTrue(
            "Expected SLIPSTREAM popup event",
            draftEvents.any { it is GameEvent.FloatingPopup && it.kind == PopupKind.SLIPSTREAM },
        )
        assertTrue(
            "Slipstream top speed (${draftSim.speed}) should exceed MAX_NORMAL_SPEED (${Tuning.MAX_NORMAL_SPEED})",
            draftSim.speed > Tuning.MAX_NORMAL_SPEED + 4.5f,
        )
        assertTrue(
            "Slipstream top speed must not exceed MAX_NORMAL_SPEED + DRAFT_SPEED_BONUS",
            draftSim.speed <= Tuning.MAX_NORMAL_SPEED + Tuning.DRAFT_SPEED_BONUS + 0.05f,
        )
        val draftNitroGain = draftSim.nitro - nitroAtDraftStart
        val openNitroGain = openSim.nitro - openNitroAtDraftStart
        assertTrue(
            "Slipstream nitro regen ($draftNitroGain) should clearly exceed open-air regen ($openNitroGain)",
            draftNitroGain > openNitroGain + 5f,
        )

        // Pull rival out of wake -> draft decays over 0.35s and emits SlipstreamActive(active=false)
        leadRival.distance = draftSim.track.wrapDistance(draftSim.playerDistance + 250f)
        val exitEvents = mutableListOf<GameEvent>()
        repeat(30) { // 0.50s > 0.35s decay
            draftSim.step(RacingSimulation.FIXED_STEP, ControlInput())
            exitEvents.addAll(draftSim.drainEvents())
        }
        assertFalse("Slipstream should deactivate after leaving wake", draftSim.isSlipstreaming)
        assertEquals(0f, draftSim.draftCharge, 1e-4f)
        assertTrue(
            "Expected SlipstreamActive(active=false) event",
            exitEvents.any { it is GameEvent.SlipstreamActive && !it.active },
        )
    }

    @Test
    fun cleanLapBonusRewardsZeroCollisionLapsAndResetsPerLap() {
        val twoLapLevel = Levels.all[1].copy(initialTimeSec = 90f, checkpointCount = 0)
        val cleanSim = RacingSimulation(level = twoLapLevel)
        // Move rivals out of the way for a guaranteed zero-collision 2-lap run
        for (r in cleanSim.rivals) {
            r.distance = cleanSim.track.wrapDistance(cleanSim.playerDistance + 900f)
            r.laneTimer = 99f
        }
        val cleanEvents = mutableListOf<GameEvent>()
        var steps = 0
        while (cleanSim.phase == GamePhase.PLAYING && steps < 8000) {
            for (r in cleanSim.rivals) {
                r.distance = cleanSim.track.wrapDistance(cleanSim.playerDistance + 900f)
            }
            cleanSim.step(RacingSimulation.FIXED_STEP, ControlInput(boost = true))
            cleanEvents.addAll(cleanSim.drainEvents())
            steps++
        }

        assertEquals(GamePhase.LEVEL_CLEAR, cleanSim.phase)
        assertEquals(2, cleanSim.cleanLaps)
        assertEquals(Tuning.SCORE_CLEAN_LAP * 2, cleanSim.totalCleanLapBonus)

        val cleanLapBonuses = cleanEvents.filterIsInstance<GameEvent.CleanLapBonus>()
        assertEquals(2, cleanLapBonuses.size)
        val lapEvents = cleanEvents.filterIsInstance<GameEvent.LapCompleted>()
        assertEquals(2, lapEvents.size)
        assertTrue("Both laps should be clean", lapEvents.all { it.cleanLap && it.cleanLapBonusScore == Tuning.SCORE_CLEAN_LAP })
        val cleared = cleanEvents.filterIsInstance<GameEvent.LevelCleared>().single()
        assertEquals(2, cleared.cleanLaps)
        assertEquals(Tuning.SCORE_CLEAN_LAP * 2, cleared.cleanLapBonusScore)

        // Now run with one collision on lap 1 and zero collisions on lap 2
        val mixedSim = RacingSimulation(level = twoLapLevel)
        for (r in mixedSim.rivals) {
            r.distance = mixedSim.track.wrapDistance(mixedSim.playerDistance + 900f)
            r.laneTimer = 99f
        }
        // Force one rival collision on lap 1
        val crashRival = mixedSim.rivals[0]
        crashRival.distance = mixedSim.track.wrapDistance(mixedSim.playerDistance + 1.0f)
        crashRival.lateral = mixedSim.playerLateral
        crashRival.targetLateral = mixedSim.playerLateral
        mixedSim.step(RacingSimulation.FIXED_STEP, ControlInput())
        assertEquals(1, mixedSim.lapCollisions)
        assertEquals(1, mixedSim.totalCollisions)

        val mixedEvents = mutableListOf<GameEvent>()
        var mixedSteps = 0
        while (mixedSim.phase == GamePhase.PLAYING && mixedSteps < 8000) {
            for (r in mixedSim.rivals) {
                r.distance = mixedSim.track.wrapDistance(mixedSim.playerDistance + 900f)
            }
            mixedSim.step(RacingSimulation.FIXED_STEP, ControlInput(boost = true))
            mixedEvents.addAll(mixedSim.drainEvents())
            mixedSteps++
        }

        assertEquals(GamePhase.LEVEL_CLEAR, mixedSim.phase)
        assertEquals(1, mixedSim.cleanLaps)
        assertEquals(Tuning.SCORE_CLEAN_LAP, mixedSim.totalCleanLapBonus)

        val mixedLapEvents = mixedEvents.filterIsInstance<GameEvent.LapCompleted>()
        assertEquals(2, mixedLapEvents.size)
        assertFalse("Lap 1 had a collision and must not be clean", mixedLapEvents[0].cleanLap)
        assertEquals(0, mixedLapEvents[0].cleanLapBonusScore)
        assertTrue("Lap 2 had zero collisions and should be clean", mixedLapEvents[1].cleanLap)
        assertEquals(Tuning.SCORE_CLEAN_LAP, mixedLapEvents[1].cleanLapBonusScore)

        val mixedCleared = mixedEvents.filterIsInstance<GameEvent.LevelCleared>().single()
        assertEquals(1, mixedCleared.cleanLaps)
        assertEquals(Tuning.SCORE_CLEAN_LAP, mixedCleared.cleanLapBonusScore)
    }

    @Test
    fun guardrailScrapeIsGentleAndPostCollisionInvulnerabilityPreventsStunlock() {
        val sim = RacingSimulation()
        for (r in sim.rivals) {
            r.distance = sim.track.wrapDistance(sim.playerDistance + 900f)
            r.laneTimer = 99f
        }

        // Part A: Steer hard right until contacting right guardrail
        val scrapeEvents = mutableListOf<GameEvent>()
        repeat(150) { // 2.5s reaches PLAYER_MAX_LATERAL (7.4m) cleanly
            sim.step(RacingSimulation.FIXED_STEP, ControlInput(steer = 1f))
            scrapeEvents.addAll(sim.drainEvents())
        }
        assertTrue("Expected right guardrail scrape state", sim.isScrapingGuardrail)
        assertEquals(1, sim.guardrailScrapeSide)
        assertEquals(Tuning.PLAYER_MAX_LATERAL, sim.playerLateral, 1e-4f)
        assertTrue(
            "Expected GuardrailScrape(+1) events",
            scrapeEvents.any { it is GameEvent.GuardrailScrape && it.side == 1 },
        )
        assertFalse(
            "Guardrail scrape must not emit rival Collision",
            scrapeEvents.any { it is GameEvent.Collision },
        )
        assertEquals("Guardrail scrape must not forfeit clean lap", 0, sim.lapCollisions)
        assertTrue(
            "Guardrail scrape must scrub gently, never hard-stop (speed=${sim.speed})",
            sim.speed > Tuning.BASE_CRUISE_SPEED,
        )

        // Steer hard left to clear right guardrail, then verify left guardrail scrape (-1) as well
        repeat(60) {
            sim.step(RacingSimulation.FIXED_STEP, ControlInput(steer = -1f))
        }
        assertFalse("Leaving right guardrail clears scrape flag", sim.isScrapingGuardrail)
        assertEquals(0, sim.guardrailScrapeSide)

        val leftScrapeEvents = mutableListOf<GameEvent>()
        repeat(240) {
            sim.step(RacingSimulation.FIXED_STEP, ControlInput(steer = -1f))
            leftScrapeEvents.addAll(sim.drainEvents())
        }
        assertTrue("Expected left guardrail scrape state", sim.isScrapingGuardrail)
        assertEquals(-1, sim.guardrailScrapeSide)
        assertTrue(
            "Expected GuardrailScrape(-1) events",
            leftScrapeEvents.any { it is GameEvent.GuardrailScrape && it.side == -1 },
        )

        // Pull back off the left guardrail before testing rival collision
        val exitScrapeEvents = mutableListOf<GameEvent>()
        repeat(45) {
            sim.step(RacingSimulation.FIXED_STEP, ControlInput(steer = 1f))
            exitScrapeEvents.addAll(sim.drainEvents())
        }
        assertFalse("Leaving left guardrail clears scrape flag", sim.isScrapingGuardrail)
        assertTrue(
            "Leaving guardrail should emit GuardrailScrape(active=false)",
            exitScrapeEvents.any { it is GameEvent.GuardrailScrape && !it.active && it.side == 0 },
        )

        // Part B: Direct rival impact + 0.95s post-collision recovery invulnerability
        val speedBeforeHit = sim.speed
        val rival0 = sim.rivals[0]
        rival0.distance = sim.track.wrapDistance(sim.playerDistance + 1.0f)
        rival0.lateral = sim.playerLateral
        rival0.targetLateral = sim.playerLateral

        sim.step(RacingSimulation.FIXED_STEP, ControlInput())
        val firstImpactEvents = sim.drainEvents()
        assertTrue("Expected Collision event on first rival impact", firstImpactEvents.any { it is GameEvent.Collision })
        assertTrue("Speed should drop by COLLISION_SPEED_FACTOR", sim.speed <= speedBeforeHit * Tuning.COLLISION_SPEED_FACTOR + 1f)
        assertTrue("Should enter recovery invulnerability", sim.isInvulnerable)
        assertEquals(Tuning.RECOVERY_INVULN_SEC, sim.recoveryInvulnTimer, 0.02f)
        assertEquals(1, sim.totalCollisions)

        // Immediately overlap rival 1 for 0.80s (48 steps < 0.95s) -> must NOT stunlock!
        val rival1 = sim.rivals[1]
        val duringInvulnEvents = mutableListOf<GameEvent>()
        repeat(48) {
            rival1.distance = sim.track.wrapDistance(sim.playerDistance + 0.5f)
            rival1.lateral = sim.playerLateral
            rival1.targetLateral = sim.playerLateral
            sim.step(RacingSimulation.FIXED_STEP, ControlInput())
            duringInvulnEvents.addAll(sim.drainEvents())
        }
        assertTrue("Still inside 0.95s recovery invulnerability", sim.isInvulnerable)
        assertFalse(
            "Back-to-back collision must be blocked during recovery invulnerability",
            duringInvulnEvents.any { it is GameEvent.Collision },
        )
        assertEquals(1, sim.totalCollisions)

        // Advance past remaining invulnerability window (~0.25s = 15 steps) -> invuln expires
        rival1.distance = sim.track.wrapDistance(sim.playerDistance + 900f)
        repeat(15) {
            sim.step(RacingSimulation.FIXED_STEP, ControlInput())
        }
        assertFalse("Recovery invulnerability should expire after 0.95s", sim.isInvulnerable)
        sim.drainEvents()

        // Colliding with rival 2 now succeeds normally
        val rival2 = sim.rivals[2]
        rival2.distance = sim.track.wrapDistance(sim.playerDistance + 0.5f)
        rival2.lateral = sim.playerLateral
        rival2.targetLateral = sim.playerLateral
        sim.step(RacingSimulation.FIXED_STEP, ControlInput())
        val afterInvulnEvents = sim.drainEvents()
        assertTrue("Collision must trigger again after invulnerability ends", afterInvulnEvents.any { it is GameEvent.Collision })
        assertEquals(2, sim.totalCollisions)
    }

    @Test
    fun rivalTelegraphsLaneChangeForLeadTimeBeforeShiftingTargetLateral() {
        val sim = RacingSimulation()
        val rival = sim.rivals.first()
        val initialTarget = rival.targetLateral

        // Keep player away from rival 0 so no collision interferes
        for (r in sim.rivals) {
            r.distance = sim.track.wrapDistance(sim.playerDistance + 500f + r.id * 40f)
        }

        // Advance until rival 0 enters telegraph state
        var telegraphEvent: GameEvent.RivalTelegraph? = null
        var steps = 0
        while (telegraphEvent == null && steps < 400) {
            sim.step(RacingSimulation.FIXED_STEP, ControlInput())
            for (ev in sim.drainEvents()) {
                if (ev is GameEvent.RivalTelegraph && ev.rivalId == rival.id) {
                    telegraphEvent = ev
                }
            }
            steps++
        }

        val tele = requireNotNull(telegraphEvent) { "Rival 0 should enter telegraph state when laneTimer expires" }
        assertTrue("Telegraph direction must be -1 or +1", tele.laneDir == -1 || tele.laneDir == 1)
        assertEquals(Tuning.RIVAL_TELEGRAPH_SEC, tele.durationSec, 1e-4f)
        assertTrue("Rival should report isTelegraphing", rival.isTelegraphing)
        assertEquals(tele.laneDir, rival.pendingLaneDir)
        assertEquals(
            "targetLateral must NOT change when telegraph begins",
            initialTarget,
            rival.targetLateral,
            0f,
        )

        // Step for 0.60s (36 fixed steps < 0.65s lead time): targetLateral MUST remain unchanged throughout!
        repeat(36) {
            sim.step(RacingSimulation.FIXED_STEP, ControlInput())
            assertTrue("Rival must still be telegraphing before 0.65s elapses", rival.isTelegraphing)
            assertEquals(tele.laneDir, rival.pendingLaneDir)
            assertEquals(
                "targetLateral must remain locked during telegraph lead time",
                initialTarget,
                rival.targetLateral,
                0f,
            )
        }

        // Step past remaining 0.05s (5 steps = 0.083s): targetLateral shifts in exact telegraphed direction!
        repeat(5) {
            sim.step(RacingSimulation.FIXED_STEP, ControlInput())
        }
        assertFalse("Telegraph should clear after 0.65s lead time", rival.isTelegraphing)
        assertEquals(0, rival.pendingLaneDir)
        assertTrue(
            "targetLateral should shift after telegraph expires (was $initialTarget, now ${rival.targetLateral})",
            abs(rival.targetLateral - initialTarget) > 1.0f,
        )
        assertEquals(
            "targetLateral must shift in the exact telegraphed direction",
            tele.laneDir.toFloat(),
            sign(rival.targetLateral - initialTarget),
            0f,
        )
        assertEquals(
            "Rival lateral position should begin moving in telegraphed direction",
            tele.laneDir.toFloat(),
            sign(rival.lateral - initialTarget),
            0f,
        )
    }

    @Test
    fun slipstreamCancelsOnBrakingOrCollisionAndWrapsAcrossStartFinish() {
        val noPadLevel = Levels.all.first().copy(boostPadCount = 0, initialTimeSec = 60f)
        val sim = RacingSimulation(level = noPadLevel)
        for (r in sim.rivals) {
            r.distance = sim.track.wrapDistance(sim.playerDistance + 900f)
            r.laneTimer = 99f
        }
        // Build cruise speed (> rival.baseSpeed)
        repeat(150) { sim.step(RacingSimulation.FIXED_STEP, ControlInput()) }
        val lead = sim.rivals[0]

        // Charge slipstream cleanly to active
        repeat(35) {
            lead.distance = sim.track.wrapDistance(sim.playerDistance + 16f)
            lead.lateral = sim.playerLateral
            lead.targetLateral = sim.playerLateral
            sim.step(RacingSimulation.FIXED_STEP, ControlInput())
        }
        assertTrue("Slipstream should be active", sim.isSlipstreaming)
        sim.drainEvents()

        // Braking immediately cancels slipstream
        sim.step(RacingSimulation.FIXED_STEP, ControlInput(brake = true))
        val brakeEvents = sim.drainEvents()
        assertFalse("Braking must immediately cancel slipstream", sim.isSlipstreaming)
        assertEquals(0f, sim.draftCharge, 0f)
        assertTrue(brakeEvents.any { it is GameEvent.SlipstreamActive && !it.active })

        // Re-charge slipstream across start/finish wraparound and cancel on collision
        repeat(90) { sim.step(RacingSimulation.FIXED_STEP, ControlInput()) }
        repeat(35) {
            // Place rival across track wrap boundary (15m ahead regardless of wrap)
            lead.distance = sim.track.wrapDistance(sim.playerDistance + 15f)
            lead.lateral = sim.playerLateral
            lead.targetLateral = sim.playerLateral
            sim.step(RacingSimulation.FIXED_STEP, ControlInput())
        }
        assertTrue("Slipstream should re-activate", sim.isSlipstreaming)
        sim.drainEvents()

        // Collide with rival -> cancels slipstream immediately
        lead.distance = sim.track.wrapDistance(sim.playerDistance + 1.0f)
        sim.step(RacingSimulation.FIXED_STEP, ControlInput())
        val collisionEvents = sim.drainEvents()
        assertTrue(collisionEvents.any { it is GameEvent.Collision })
        assertFalse("Collision must cancel slipstream immediately", sim.isSlipstreaming)
        assertEquals(0f, sim.draftCharge, 0f)
        assertTrue(collisionEvents.any { it is GameEvent.SlipstreamActive && !it.active })
    }

    @Test
    fun resetClearsAllPhase3AStateAndSimultaneousCollisionSuppressesNearMiss() {
        val sim = RacingSimulation()
        for (r in sim.rivals) {
            r.distance = sim.track.wrapDistance(sim.playerDistance + 900f)
            r.laneTimer = 99f
        }
        while (sim.speed < 60f) {
            sim.step(RacingSimulation.FIXED_STEP, ControlInput())
        }
        sim.drainEvents()

        // Place rival 0 directly in collision path AND rival 1 in near-miss envelope on same tick
        val r0 = sim.rivals[0]
        r0.distance = sim.track.wrapDistance(sim.playerDistance + 1.0f)
        r0.lateral = sim.playerLateral
        r0.targetLateral = sim.playerLateral

        val r1 = sim.rivals[1]
        r1.distance = sim.track.wrapDistance(sim.playerDistance + 1.0f)
        r1.lateral = sim.playerLateral + 3.0f
        r1.targetLateral = r1.lateral

        sim.step(RacingSimulation.FIXED_STEP, ControlInput())
        val evs = sim.drainEvents()
        assertTrue("Expected collision with rival 0", evs.any { it is GameEvent.Collision })
        assertFalse("Simultaneous collision tick must suppress near-miss", evs.any { it is GameEvent.NearMiss })

        // Verify reset() cleanly restores all Phase 3A state
        sim.rivals[2].pendingLaneDir = 1
        sim.rivals[2].telegraphTimer = 0.4f
        sim.reset()

        assertEquals(LaunchOutcome.NONE, sim.launchOutcome)
        assertEquals(0f, sim.launchWindowRemaining, 0f)
        assertEquals(0f, sim.wheelSpinTimer, 0f)
        assertEquals(0, sim.perfectLaunchCount)
        assertEquals(1, sim.comboMultiplier)
        assertEquals(0f, sim.comboTimer, 0f)
        assertEquals(0, sim.comboCount)
        assertEquals(0, sim.nearMissCount)
        assertEquals(0f, sim.draftCharge, 0f)
        assertFalse(sim.isSlipstreaming)
        assertEquals(-1, sim.draftTargetRivalId)
        assertEquals(0, sim.lapCollisions)
        assertEquals(0, sim.totalCollisions)
        assertEquals(0, sim.cleanLaps)
        assertEquals(0, sim.totalCleanLapBonus)
        assertFalse(sim.isInvulnerable)
        assertFalse(sim.isScrapingGuardrail)
        assertEquals(0, sim.guardrailScrapeSide)
        assertTrue("All rivals should clear telegraph state on reset", sim.rivals.none { it.isTelegraphing })
    }
}
