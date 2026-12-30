package com.happypuppy.neonapex.sim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.abs

class GhostReplayTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun recorderIsDeterministicAndRespectsTenHertzCadenceAndCompactSizeBounds() {
        fun runSampleRecording(): GhostReplay {
            val rec = GhostRecorder()
            rec.start(
                trackId = "harbor_dusk",
                initialDistance = 24f,
                initialLateral = 0f,
                initialYawDeg = 0f,
                initialBoosting = false,
                initialTotalDistance = 0f,
            )
            val dt = 1f / 60f
            var dist = 24f
            var total = 0f
            // Simulate a 30-second run at ~60 m/s with steering & boost pulses
            for (frame in 1..1800) {
                val t = frame * dt
                val speed = if (t in 10f..18f) 88f else 62f
                dist = (dist + speed * dt) % 1974f
                total += speed * dt
                val lat = kotlin.math.sin(t * 0.9f) * 5.2f
                val yaw = kotlin.math.cos(t * 0.9f) * 9.5f
                val boosting = t in 10f..18f
                rec.update(dt, dist, lat, yaw, boosting, total)
            }
            return requireNotNull(rec.finish(30f, dist, 0f, 0f, false, total))
        }

        val runA = runSampleRecording()
        val runB = runSampleRecording()

        assertEquals("Recording must be deterministic", runA.encodeCompact(), runB.encodeCompact())
        // 30s at 10 Hz => ~301 samples (start + 300 intervals)
        assertTrue("Expected ~300 samples, got ${runA.sampleCount}", runA.sampleCount in 299..302)
        // Compact delta encoding should stay well under 28 bytes/sample
        val sizeBytes = runA.estimatedByteSize()
        assertTrue("Ghost payload too large: $sizeBytes bytes for ${runA.sampleCount} samples", sizeBytes < runA.sampleCount * 28)

        // Verify a 3-minute endurance ghost stays under 60 KB
        val longRec = GhostRecorder()
        longRec.start("apex_grand_circuit", 0f, 0f, 0f, false, 0f)
        for (tick in 1..1800) {
            longRec.update(
                dt = 0.1f,
                distance = (tick * 7.5f) % 3273f,
                lateral = kotlin.math.sin(tick * 0.2f) * 4.5f,
                yawDeg = kotlin.math.cos(tick * 0.2f) * 6.0f,
                isBoosting = tick % 20 < 8,
                totalDistance = tick * 7.5f,
            )
        }
        val longGhost = requireNotNull(longRec.finish(180f, 100f, 0f, 0f, false, 13500f))
        assertTrue(
            "3-minute ghost exceeded compact size bound: ${longGhost.estimatedByteSize()} bytes",
            longGhost.estimatedByteSize() < 60_000,
        )
    }

    @Test
    fun playerInterpolationIsAccurateAcrossNormalSegmentsAndSplineWrapAround() {
        val trackLen = 1000f
        val rec = GhostRecorder()
        rec.start("wrap_test", initialDistance = 995f, initialLateral = -2f, initialYawDeg = -4f, initialBoosting = false, initialTotalDistance = 0f)
        rec.update(0.1f, distance = 5f, lateral = 2f, yawDeg = 6f, isBoosting = true, totalDistance = 10f)
        rec.update(0.1f, distance = 15f, lateral = 4f, yawDeg = 10f, isBoosting = true, totalDistance = 20f)
        val ghost = requireNotNull(rec.finish(0.2f, 15f, 4f, 10f, true, 20f))

        val player = GhostPlayer(ghost)
        val pose = GhostPose()

        // Midpoint between 995m and 5m across seam of 1000m track => 0m (NOT 500m!)
        assertTrue(player.sampleInto(0.05f, trackLen, pose))
        assertTrue(pose.active)
        val seamError = abs(pose.distance - 0f).coerceAtMost(abs(pose.distance - trackLen))
        assertTrue("Seam interpolation failed: got ${pose.distance}", seamError < 0.2f)
        assertEquals(0f, pose.lateral, 0.05f)
        assertEquals(1f, pose.yawDeg, 0.15f)

        // Midpoint between 0.1s and 0.2s
        assertTrue(player.sampleInto(0.15f, trackLen, pose))
        assertEquals(10f, pose.distance, 0.2f)
        assertEquals(3f, pose.lateral, 0.05f)
        assertEquals(8f, pose.yawDeg, 0.15f)
        assertTrue(pose.isBoosting)

        // After totalTimeSec -> inactive
        assertFalse(player.sampleInto(0.25f, trackLen, pose))
        assertFalse(pose.active)

        // Live split delta: player reaches 10m at 0.08s vs ghost 0.10s => -0.02s ahead
        val ahead = player.computeSplitDeltaSec(playerElapsedSec = 0.08f, playerTotalDistance = 10f)
        assertNotNull(ahead)
        assertEquals(-0.02f, ahead!!, 0.005f)

        // Player reaches 10m at 0.25s vs ghost 0.10s => +0.15s behind
        val behind = player.computeSplitDeltaSec(playerElapsedSec = 0.25f, playerTotalDistance = 10f)
        assertNotNull(behind)
        assertEquals(0.15f, behind!!, 0.005f)
    }

    @Test
    fun ghostSaveLoadRoundTripAndCorruptGhostRecoveryWorkCleanly() {
        val saveFile = File(tempFolder.root, "ghost_save.json")
        val mgr = SaveManager(AtomicFileSaveStore(saveFile))

        val rec = GhostRecorder()
        rec.start("harbor_dusk", 24f, 0f, 0f, false, 0f)
        for (i in 1..40) {
            rec.update(0.1f, (24f + i * 7f) % 1974f, (i % 5 - 2) * 1.1f, (i % 3 - 1) * 4.2f, i % 4 == 0, i * 7f)
        }
        val ghost = requireNotNull(rec.finish(4.0f, 304f, 0f, 0f, false, 280f))

        val ttOutcome = mgr.recordTimeTrialFinish(
            level = Levels.all[0],
            finishTimeSec = 26.4f,
            bestLapSec = 26.4f,
            ghostReplay = ghost,
            distanceMeters = 1974f,
        )
        assertTrue(ttOutcome.isNewBestTime)
        assertTrue(ttOutcome.ghostSaved)
        // Setting a Time Trial record unlocks the neon_magenta rim glow
        assertTrue(ttOutcome.newlyUnlockedGarageItems.contains("Neon Magenta"))

        // Reload in fresh SaveManager
        val reloaded = SaveManager(AtomicFileSaveStore(saveFile))
        val res = reloaded.load()
        assertEquals(SaveLoadStatus.OK, res.status)
        val loadedGhost = res.data.ghostFor(Levels.all[0])
        assertNotNull(loadedGhost)
        assertEquals(ghost.sampleCount, loadedGhost!!.sampleCount)
        assertEquals(ghost.totalTimeSec, loadedGhost.totalTimeSec, 1e-3f)
        assertEquals(ghost.encodeCompact(), loadedGhost.encodeCompact())
        assertEquals(26.4f, res.data.timeTrialBestTimeFor(Levels.all[0])!!, 1e-3f)
        assertTrue(res.data.garage.unlockedRimIds.contains("neon_magenta"))

        // Slower run must NOT overwrite personal best or ghost
        val slower = reloaded.recordTimeTrialFinish(
            level = Levels.all[0],
            finishTimeSec = 31.0f,
            bestLapSec = 31.0f,
            ghostReplay = ghost,
            distanceMeters = 1974f,
        )
        assertFalse(slower.isNewBestTime)
        assertFalse(slower.ghostSaved)
        assertEquals(26.4f, reloaded.current.timeTrialBestTimeFor(Levels.all[0])!!, 1e-3f)

        // Corrupt ghost string is ignored safely without wiping valid save settings
        val badDecode = GhostReplay.decodeCompact("harbor_dusk", 10f, 0.1f, "abc,def;1,2")
        assertNull(badDecode)
        val badJson = """
            {"schemaVersion":1,"onboardingSeen":true,"ghosts":{"harbor_dusk":{"totalTimeSec":10.0,"intervalSec":0.1,"data":"corrupt!!!"}}}
        """.trimIndent()
        val safeMgr = SaveManager(InMemorySaveStore(initialPayload = badJson))
        val safeRes = safeMgr.load()
        assertEquals(SaveLoadStatus.OK, safeRes.status)
        assertTrue(safeRes.data.onboardingSeen)
        assertNull(safeRes.data.ghostFor(Levels.all[0]))
    }

    @Test
    fun timeTrialSimulationHasNoCountdownGameOverAndProducesGhostReplay() {
        val level = Levels.all[0]
        val sim = RacingSimulation(level = level, gameMode = GameMode.TIME_TRIAL)
        sim.reset()
        assertEquals(0, sim.rivals.size)

        // Run autopilot for 60 simulated seconds; must finish via LEVEL_CLEAR, never TIME_UP
        var steps = 0
        while (sim.phase == GamePhase.PLAYING && steps < 3600) {
            sim.step(1f / 60f, ControlInput(), autopilot = true)
            steps++
        }
        assertEquals(GamePhase.LEVEL_CLEAR, sim.phase)
        val completed = sim.completedGhostReplay
        assertNotNull("Time Trial clear must produce a GhostReplay", completed)
        assertTrue(completed!!.isValid)
        assertTrue(completed.sampleCount >= 100)

        // Attach completed ghost to a fresh run and verify live ghost pose playback
        val sim2 = RacingSimulation(level = level, gameMode = GameMode.TIME_TRIAL)
        sim2.setGhostReplay(completed)
        sim2.reset()
        repeat(120) {
            sim2.step(1f / 60f, ControlInput(), autopilot = true)
        }
        assertTrue("Ghost pose should be active during playback", sim2.ghostPose.active)
        assertNotNull("Split delta should be computed against personal best", sim2.ghostSplitDeltaSec)
    }

    @Test
    fun ghostReplayHasNoAndroidOrGdxImports() {
        val coreRoot = listOf(File("src/main/kotlin"), File("core/src/main/kotlin"))
            .firstOrNull { it.isDirectory }
            ?: error("Could not locate core/src/main/kotlin")
        val text = File(coreRoot, "com/happypuppy/neonapex/sim/GhostReplay.kt").readText()
        assertFalse(text.contains("import android."))
        assertFalse(text.contains("import com.badlogic.gdx."))
        assertFalse(text.contains('\u2014'))
    }
}
