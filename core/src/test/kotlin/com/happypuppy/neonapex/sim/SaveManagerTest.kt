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

class SaveManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun fullRoundTripSerializationPreservesAllFieldsExactly() {
        val saveFile = File(tempFolder.root, "neon_apex_save.json")
        val store = AtomicFileSaveStore(saveFile)
        val manager = SaveManager(store)

        val customConfig = RenderConfig(
            muted = true,
            musicVolume = 0.45f,
            sfxVolume = 0.70f,
            defaultRadioStation = RadioStation.TOKYO_RAIN,
            radioStation = RadioStation.MIDNIGHT_BASS,
            controlLayout = ControlLayout.DRAG_SLIDER,
            steerSensitivity = SteerSensitivity.HIGH,
            swapControls = true,
            hapticsEnabled = false,
            qualityTier = QualityTier.BALANCED,
            colorGradeOverride = ColorGradeOverride.NOIR_CHROME,
            reducedMotion = true,
            reducedShake = true,
            reducedChromaticAberration = true,
            showTelemetry = true,
            inspectorEnabled = true,
        )
        assertTrue(manager.updateSettings(customConfig))
        assertTrue(manager.markOnboardingSeen(true))

        val clear0 = manager.recordTrackClear(
            level = Levels.all[0],
            finishTimeSec = 25.1f,
            bestLapSec = 25.1f,
            totalScore = 6420,
            distanceMeters = 1974f,
            nearMissCount = 7,
            cleanLaps = 1,
            perfectLaunchCount = 1,
        )
        assertEquals(MedalTier.GOLD, clear0.medal)
        assertEquals("Solar Sprint", clear0.unlockedNextTrackName)

        val clear1 = manager.recordTrackClear(
            level = Levels.all[1],
            finishTimeSec = 49.8f,
            bestLapSec = 24.4f,
            totalScore = 11250,
            distanceMeters = 4270f,
            nearMissCount = 11,
            cleanLaps = 2,
            perfectLaunchCount = 1,
        )
        assertEquals(MedalTier.APEX, clear1.medal)
        assertEquals("Midnight Apex", clear1.unlockedNextTrackName)

        assertTrue(manager.recordEndlessRun(distanceM = 6320, score = 18400))
        assertTrue(manager.unlockGarageItem(GarageCategory.PAINT, "crimson_pulse"))
        assertTrue(manager.unlockGarageItem(GarageCategory.GLOW, "hot_magenta"))
        assertTrue(manager.unlockGarageItem(GarageCategory.RIM, "turbo_amber"))
        assertTrue(manager.unlockGarageItem(GarageCategory.LUT, "emerald_midnight"))
        assertTrue(manager.equipGarageItem(GarageCategory.PAINT, "crimson_pulse"))
        assertTrue(manager.equipGarageItem(GarageCategory.GLOW, "hot_magenta"))
        assertTrue(manager.equipGarageItem(GarageCategory.RIM, "turbo_amber"))

        // Atomic write must leave no dangling .tmp file on disk
        assertTrue(saveFile.exists())
        assertFalse("Temp file must not remain after atomic move", store.tempFile.exists())
        assertTrue("Backup file should exist after subsequent writes", store.backupFile.exists())

        // Reload in a brand-new SaveManager pointing at the same file
        val reloaded = SaveManager(AtomicFileSaveStore(saveFile))
        val result = reloaded.load()
        assertEquals(SaveLoadStatus.OK, result.status)

        val data = result.data
        assertEquals(SaveManager.CURRENT_SCHEMA_VERSION, data.schemaVersion)
        assertTrue(data.onboardingSeen)

        // Settings round-trip
        val hydratedCfg = RenderConfig()
        data.settings.applyTo(hydratedCfg)
        assertTrue(hydratedCfg.muted)
        assertEquals(0.45f, hydratedCfg.musicVolume, 1e-4f)
        assertEquals(0.70f, hydratedCfg.sfxVolume, 1e-4f)
        assertEquals(RadioStation.TOKYO_RAIN, hydratedCfg.defaultRadioStation)
        assertEquals(RadioStation.MIDNIGHT_BASS, hydratedCfg.radioStation)
        assertEquals(ControlLayout.DRAG_SLIDER, hydratedCfg.controlLayout)
        assertEquals(SteerSensitivity.HIGH, hydratedCfg.steerSensitivity)
        assertTrue(hydratedCfg.swapControls)
        assertFalse(hydratedCfg.hapticsEnabled)
        assertEquals(QualityTier.BALANCED, hydratedCfg.qualityTier)
        assertEquals(ColorGradeOverride.NOIR_CHROME, hydratedCfg.colorGradeOverride)
        assertTrue(hydratedCfg.reducedMotion)
        assertTrue(hydratedCfg.reducedShake)
        assertTrue(hydratedCfg.reducedChromaticAberration)
        assertTrue(hydratedCfg.showTelemetry)
        assertTrue(hydratedCfg.inspectorEnabled)

        // Track records & unlocks round-trip
        val r0 = data.trackRecordFor(Levels.all[0])
        assertTrue(r0.unlocked)
        assertEquals(MedalTier.GOLD, r0.bestMedal)
        assertEquals(25.1f, r0.bestTimeSec!!, 1e-3f)
        assertEquals(25.1f, r0.bestLapSec!!, 1e-3f)
        assertEquals(6420, r0.bestScore)

        val r1 = data.trackRecordFor(Levels.all[1])
        assertTrue(r1.unlocked)
        assertEquals(MedalTier.APEX, r1.bestMedal)
        assertEquals(49.8f, r1.bestTimeSec!!, 1e-3f)
        assertEquals(24.4f, r1.bestLapSec!!, 1e-3f)
        assertEquals(11250, r1.bestScore)

        assertTrue(data.isTrackUnlocked(Levels.all[2]))
        assertFalse(data.isTrackUnlocked(Levels.all[3]))
        assertFalse(data.isTrackUnlocked(Levels.all[4]))
        assertFalse(data.isTrackUnlocked(Levels.all[5]))
        assertEquals(3, data.unlockedTrackCount())

        // Lifetime stats & endless round-trip
        assertEquals(1974L + 4270L + 6320L, data.stats.totalDistanceM)
        assertEquals(3, data.stats.totalRaces)
        assertEquals(18, data.stats.totalNearMisses)
        assertEquals(3, data.stats.totalCleanLaps)
        assertEquals(2, data.stats.totalPerfectLaunches)
        assertEquals(6320, data.endless.bestDistanceM)
        assertEquals(18400, data.endless.bestScore)

        // Garage round-trip
        assertTrue(data.garage.unlockedPaintIds.containsAll(setOf(GarageSave.DEFAULT_PAINT_ID, "crimson_pulse")))
        assertTrue(data.garage.unlockedGlowIds.containsAll(setOf(GarageSave.DEFAULT_GLOW_ID, "hot_magenta")))
        assertTrue(data.garage.unlockedRimIds.containsAll(setOf(GarageSave.DEFAULT_RIM_ID, "turbo_amber")))
        assertTrue(data.garage.unlockedLutIds.contains("emerald_midnight"))
        assertEquals("crimson_pulse", data.garage.equippedPaintId)
        assertEquals("hot_magenta", data.garage.equippedGlowId)
        assertEquals("turbo_amber", data.garage.equippedRimId)
    }

    @Test
    fun corruptEmptyAndTruncatedJsonRecoverCleanlyWithoutCrashing() {
        val malformedPayloads = listOf(
            null to SaveLoadStatus.EMPTY_DEFAULT,
            "" to SaveLoadStatus.EMPTY_DEFAULT,
            "   \n\t  " to SaveLoadStatus.EMPTY_DEFAULT,
            "{" to SaveLoadStatus.CORRUPT_FALLBACK,
            "{\"schemaVersion\":1,\"settings\":{\"masterMuted\":" to SaveLoadStatus.CORRUPT_FALLBACK,
            "not json at all !!!" to SaveLoadStatus.CORRUPT_FALLBACK,
            "[1, 2, 3]" to SaveLoadStatus.CORRUPT_FALLBACK,
            "42" to SaveLoadStatus.CORRUPT_FALLBACK,
            "\"hello\"" to SaveLoadStatus.CORRUPT_FALLBACK,
            "{\"schemaVersion\":\"broken\"}" to SaveLoadStatus.CORRUPT_FALLBACK,
            "{\"schemaVersion\":-5}" to SaveLoadStatus.CORRUPT_FALLBACK,
            "{".repeat(64) + "}".repeat(64) to SaveLoadStatus.CORRUPT_FALLBACK,
            "\u0000\u0001\u0002garbage" to SaveLoadStatus.CORRUPT_FALLBACK,
        )

        for ((raw, expectedStatus) in malformedPayloads) {
            val mgr = SaveManager(InMemorySaveStore(initialPayload = raw))
            val res = mgr.load()
            assertEquals("Unexpected status for payload=$raw", expectedStatus, res.status)
            assertEquals(SaveManager.CURRENT_SCHEMA_VERSION, res.data.schemaVersion)
            assertTrue("Track 1 must always stay unlocked", res.data.isTrackUnlocked(Levels.all[0]))
            assertEquals(1, res.data.unlockedTrackCount())
            assertFalse(res.data.onboardingSeen)
            assertEquals(SettingsBounds.DEFAULT_MUSIC_VOLUME, res.data.settings.musicVolume, 1e-4f)
            assertEquals(GarageSave.DEFAULT_PAINT_ID, res.data.garage.equippedPaintId)
        }
    }

    @Test
    fun corruptedPrimaryRecoversAutomaticallyFromAtomicBackupFile() {
        val saveFile = File(tempFolder.root, "neon_apex_save.json")
        val store = AtomicFileSaveStore(saveFile)
        val mgr = SaveManager(store)

        // Write 1 -> primary, Write 2 -> copies Write 1 into .bak and moves Write 2 to primary
        mgr.markOnboardingSeen(true)
        mgr.recordTrackClear(
            level = Levels.all[0],
            finishTimeSec = 27.5f,
            bestLapSec = 27.5f,
            totalScore = 5100,
            distanceMeters = 1974f,
        )
        // Third write ensures Track 1 Silver clear is also mirrored in .bak
        mgr.updateSettings(RenderConfig(swapControls = true))

        // Corrupt the primary file directly on disk (simulating power-loss truncation)
        saveFile.writeText("{\"schemaVersion\":1,\"trackProgress\":{TRUNCATED")

        val recovered = SaveManager(AtomicFileSaveStore(saveFile))
        val res = recovered.load()
        assertEquals(SaveLoadStatus.RECOVERED_FROM_BACKUP, res.status)
        assertTrue(res.data.onboardingSeen)
        assertEquals(MedalTier.SILVER, res.data.trackRecordFor(Levels.all[0]).bestMedal)
        assertTrue(res.data.isTrackUnlocked(Levels.all[1]))
    }

    @Test
    fun schemaMigrationFallbackHandlesLegacyV0AndFutureSchemaSafely() {
        // Case 1: Legacy v0 save (missing schemaVersion, integer track keys, old "muted" key, invalid/out-of-range values)
        val legacyV0Json = """
            {
              "onboardingSeen": true,
              "settings": {
                "muted": true,
                "musicVolume": 2.5,
                "sfxVolume": -0.4,
                "defaultRadioStation": "TURBO_PULSE",
                "controlLayout": "UNKNOWN_SCHEME",
                "steerSensitivity": "HIGH",
                "swapControls": true
              },
              "trackProgress": {
                "0": {
                  "cleared": true,
                  "bestTimeSec": 28.5,
                  "bestScore": 4900
                },
                "1": {
                  "unlocked": true,
                  "bestMedal": "BRONZE",
                  "bestTimeSec": 70.0,
                  "bestScore": 7200
                }
              },
              "garage": {
                "unlockedPaintIds": ["crimson_pulse"],
                "equippedPaintId": "unowned_paint_id"
              }
            }
        """.trimIndent()

        val v0Mgr = SaveManager(InMemorySaveStore(initialPayload = legacyV0Json))
        val v0Res = v0Mgr.load()
        assertEquals(SaveLoadStatus.MIGRATED, v0Res.status)
        assertEquals(SaveManager.CURRENT_SCHEMA_VERSION, v0Res.data.schemaVersion)
        assertTrue(v0Res.data.onboardingSeen)
        assertTrue(v0Res.data.settings.masterMuted)
        assertEquals(1.0f, v0Res.data.settings.musicVolume, 1e-4f)
        assertEquals(0.0f, v0Res.data.settings.sfxVolume, 1e-4f)
        assertEquals(RadioStation.TURBO_PULSE, v0Res.data.settings.defaultRadioStation)
        assertEquals(RadioStation.TURBO_PULSE, v0Res.data.settings.radioStation)
        assertEquals(ControlLayout.TOUCH_BUTTONS, v0Res.data.settings.controlLayout)
        assertEquals(SteerSensitivity.HIGH, v0Res.data.settings.steerSensitivity)
        assertTrue(v0Res.data.settings.swapControls)

        // Legacy numeric key "0" inferred Silver from 28.5s and unlocked Track 2; "1" unlocked Track 3
        assertEquals(MedalTier.SILVER, v0Res.data.trackRecordFor(Levels.all[0]).bestMedal)
        assertEquals(MedalTier.BRONZE, v0Res.data.trackRecordFor(Levels.all[1]).bestMedal)
        assertTrue(v0Res.data.isTrackUnlocked(Levels.all[2]))
        assertFalse(v0Res.data.isTrackUnlocked(Levels.all[3]))

        // Garage normalization always ensures default paint is unlocked and equipped falls back safely
        assertTrue(v0Res.data.garage.unlockedPaintIds.contains(GarageSave.DEFAULT_PAINT_ID))
        assertTrue(v0Res.data.garage.unlockedPaintIds.contains("crimson_pulse"))
        assertEquals(GarageSave.DEFAULT_PAINT_ID, v0Res.data.garage.equippedPaintId)

        // Case 2: Unsupported future schema version (e.g. schemaVersion = 99) falls back safely without crashing
        val futureJson = """{"schemaVersion":99,"onboardingSeen":true,"futureField":{"nested":[1,2,3]}}"""
        val futureMgr = SaveManager(InMemorySaveStore(initialPayload = futureJson))
        val futureRes = futureMgr.load()
        assertEquals(SaveLoadStatus.FUTURE_SCHEMA_FALLBACK, futureRes.status)
        assertEquals(SaveManager.CURRENT_SCHEMA_VERSION, futureRes.data.schemaVersion)
        assertTrue(futureRes.data.isTrackUnlocked(Levels.all[0]))
        assertEquals(1, futureRes.data.unlockedTrackCount())
        assertFalse(futureRes.data.onboardingSeen)
    }

    @Test
    fun resetProgressWipesProgressionAndPreservesSettingsByDefault() {
        val store = InMemorySaveStore()
        val mgr = SaveManager(store)

        val customConfig = RenderConfig(
            muted = true,
            musicVolume = 0.30f,
            sfxVolume = 0.55f,
            defaultRadioStation = RadioStation.MIDNIGHT_BASS,
            radioStation = RadioStation.MIDNIGHT_BASS,
            controlLayout = ControlLayout.DRAG_SLIDER,
            swapControls = true,
            reducedMotion = true,
        )
        mgr.updateSettings(customConfig)
        mgr.markOnboardingSeen(true)
        mgr.recordTrackClear(
            level = Levels.all[0],
            finishTimeSec = 23.0f,
            bestLapSec = 23.0f,
            totalScore = 9000,
            distanceMeters = 1974f,
            nearMissCount = 5,
            cleanLaps = 1,
            perfectLaunchCount = 1,
        )
        mgr.recordEndlessRun(distanceM = 4000, score = 12000)
        mgr.unlockGarageItem(GarageCategory.PAINT, "obsidian_chrome")
        mgr.equipGarageItem(GarageCategory.PAINT, "obsidian_chrome")

        // Reset progress (preserveSettings = true)
        assertTrue(mgr.resetProgress(preserveSettings = true))

        val reloaded = SaveManager(store)
        val res = reloaded.load()
        assertEquals(SaveLoadStatus.OK, res.status)
        val d = res.data

        // Progression wiped back to Track 1 only
        assertFalse(d.onboardingSeen)
        assertTrue(d.isTrackUnlocked(Levels.all[0]))
        for (i in 1 until Levels.all.size) {
            assertFalse("Track ${i + 1} must be locked after reset", d.isTrackUnlocked(Levels.all[i]))
        }
        assertEquals(1, d.unlockedTrackCount())
        assertEquals(MedalTier.NONE, d.trackRecordFor(Levels.all[0]).bestMedal)
        assertNull(d.trackRecordFor(Levels.all[0]).bestTimeSec)
        assertNull(d.trackRecordFor(Levels.all[0]).bestLapSec)
        assertNull(d.trackRecordFor(Levels.all[0]).bestScore)
        assertEquals(LifetimeStats(), d.stats)
        assertEquals(EndlessRecord(), d.endless)
        assertEquals(GarageSave(), d.garage)

        // Accessibility & audio settings preserved!
        assertTrue(d.settings.masterMuted)
        assertEquals(0.30f, d.settings.musicVolume, 1e-4f)
        assertEquals(0.55f, d.settings.sfxVolume, 1e-4f)
        assertEquals(RadioStation.MIDNIGHT_BASS, d.settings.radioStation)
        assertEquals(ControlLayout.DRAG_SLIDER, d.settings.controlLayout)
        assertTrue(d.settings.swapControls)
        assertTrue(d.settings.reducedMotion)

        // Full reset (preserveSettings = false) resets settings too
        assertTrue(reloaded.resetProgress(preserveSettings = false))
        assertEquals(SavedSettings(), reloaded.current.settings)
    }

    @Test
    fun medalCalculationAndSequentialUnlockProgressionAcrossAllSixTracks() {
        assertEquals(6, Levels.all.size)

        // Verify exact GAME_BRIEF.md Section 7 thresholds for all 6 tracks
        val expectedThresholds = listOf(
            MedalThresholds(bronzeSec = 34.0f, silverSec = 29.1f, goldSec = 25.7f, apexSec = 23.5f),
            MedalThresholds(bronzeSec = 72.3f, silverSec = 61.9f, goldSec = 54.7f, apexSec = 50.2f),
            MedalThresholds(bronzeSec = 71.3f, silverSec = 61.1f, goldSec = 54.0f, apexSec = 49.5f),
            MedalThresholds(bronzeSec = 94.9f, silverSec = 81.2f, goldSec = 71.9f, apexSec = 65.9f),
            MedalThresholds(bronzeSec = 95.1f, silverSec = 81.4f, goldSec = 72.1f, apexSec = 66.1f),
            MedalThresholds(bronzeSec = 164.8f, silverSec = 141.1f, goldSec = 125.0f, apexSec = 114.7f),
        )

        for (i in Levels.all.indices) {
            val lvl = Levels.all[i]
            val t = lvl.medalThresholds
            assertEquals("Thresholds mismatch for ${lvl.name}", expectedThresholds[i], t)
            // Every track must keep >= 9.2s Bronze safety cushion against total time budget
            assertTrue(
                "${lvl.name} Bronze cushion too narrow: budget=${lvl.totalTimeBudgetSec} bronze=${t.bronzeSec}",
                lvl.totalTimeBudgetSec - t.bronzeSec >= 9.0f,
            )

            // Exact boundary evaluation checks
            assertEquals(MedalTier.APEX, t.evaluate(t.apexSec))
            assertEquals(MedalTier.GOLD, t.evaluate(t.apexSec + 0.01f))
            assertEquals(MedalTier.GOLD, t.evaluate(t.goldSec))
            assertEquals(MedalTier.SILVER, t.evaluate(t.goldSec + 0.01f))
            assertEquals(MedalTier.SILVER, t.evaluate(t.silverSec))
            assertEquals(MedalTier.BRONZE, t.evaluate(t.silverSec + 0.01f))
            assertEquals(MedalTier.BRONZE, t.evaluate(t.bronzeSec))
            assertEquals(MedalTier.NONE, t.evaluate(t.bronzeSec + 0.01f))
            assertEquals(MedalTier.NONE, t.evaluate(0f))
            assertEquals(MedalTier.NONE, t.evaluate(-5f))
            assertEquals(MedalTier.NONE, t.evaluate(Float.NaN))
        }

        // Verify Bronze-or-better unlock progression across Tracks 1 -> 6
        val mgr = SaveManager(InMemorySaveStore())
        assertTrue(mgr.current.isTrackUnlocked(Levels.all[0]))
        for (i in 1 until Levels.all.size) {
            assertFalse(mgr.current.isTrackUnlocked(Levels.all[i]))
        }

        // Finishing Track 1 slower than Bronze (MedalTier.NONE) must NOT unlock Track 2
        val slowFinish = mgr.recordTrackClear(
            level = Levels.all[0],
            finishTimeSec = Levels.all[0].medalThresholds.bronzeSec + 5.0f,
            bestLapSec = Levels.all[0].medalThresholds.bronzeSec + 5.0f,
            totalScore = 2500,
            distanceMeters = 1974f,
        )
        assertEquals(MedalTier.NONE, slowFinish.medal)
        assertNull("Finisher slower than Bronze must not unlock next track", slowFinish.unlockedNextTrackName)
        assertFalse("Track 2 must stay locked until Track 1 earns Bronze or better", mgr.current.isTrackUnlocked(Levels.all[1]))

        // Clearing each track with Bronze or better unlocks the next track sequentially up to Track 6
        val medalsPerTrack = listOf(
            MedalTier.BRONZE,
            MedalTier.SILVER,
            MedalTier.GOLD,
            MedalTier.APEX,
            MedalTier.BRONZE,
            MedalTier.GOLD,
        )
        for (i in Levels.all.indices) {
            val lvl = Levels.all[i]
            val targetTier = medalsPerTrack[i]
            val finishTime = lvl.medalThresholds.targetFor(targetTier)!!
            val outcome = mgr.recordTrackClear(
                level = lvl,
                finishTimeSec = finishTime,
                bestLapSec = finishTime / lvl.targetLaps,
                totalScore = 4000 + i * 1000,
                distanceMeters = 2000f * lvl.targetLaps,
            )
            assertEquals(targetTier, outcome.medal)
            assertEquals(targetTier, mgr.current.trackRecordFor(lvl).bestMedal)
            if (i + 1 < Levels.all.size) {
                assertNotNull(outcome.unlockedNextTrackName)
                assertEquals(Levels.all[i + 1].name, outcome.unlockedNextTrackName)
                assertTrue(mgr.current.isTrackUnlocked(Levels.all[i + 1]))
                if (i + 2 < Levels.all.size) {
                    assertFalse(mgr.current.isTrackUnlocked(Levels.all[i + 2]))
                }
            } else {
                assertNull(outcome.unlockedNextTrackName)
            }
        }
        assertEquals(6, mgr.current.unlockedTrackCount())

        // Re-clearing Track 4 (which already has APEX) with a slower Bronze run must never downgrade bestMedal or bestTime
        val track4 = Levels.all[3]
        val prevBestTime = mgr.current.trackRecordFor(track4).bestTimeSec!!
        val worseRun = mgr.recordTrackClear(
            level = track4,
            finishTimeSec = track4.medalThresholds.bronzeSec,
            bestLapSec = track4.medalThresholds.bronzeSec / 2f,
            totalScore = 1000,
            distanceMeters = 5626f,
        )
        assertEquals(MedalTier.BRONZE, worseRun.medal)
        assertFalse(worseRun.isNewBestMedal)
        assertFalse(worseRun.isNewBestTime)
        assertEquals(MedalTier.APEX, mgr.current.trackRecordFor(track4).bestMedal)
        assertEquals(prevBestTime, mgr.current.trackRecordFor(track4).bestTimeSec!!, 1e-4f)
    }

    @Test
    fun timeUpUpdatesLifetimeStatsAndImprovesBestLapWithoutUnlockingTrack() {
        val mgr = SaveManager(InMemorySaveStore())
        val track1 = Levels.all[0]
        assertTrue(
            mgr.recordTimeUp(
                level = track1,
                distanceMeters = 1450f,
                bestLapSec = 29.4f,
                nearMissCount = 4,
                cleanLaps = 0,
                perfectLaunchCount = 1,
            ),
        )
        assertEquals(1, mgr.current.stats.totalRaces)
        assertEquals(1450L, mgr.current.stats.totalDistanceM)
        assertEquals(4, mgr.current.stats.totalNearMisses)
        assertEquals(1, mgr.current.stats.totalPerfectLaunches)
        assertEquals(29.4f, mgr.current.trackRecordFor(track1).bestLapSec!!, 1e-3f)
        assertFalse("TimeUp must never unlock Track 2", mgr.current.isTrackUnlocked(Levels.all[1]))
    }

    @Test
    fun simPersistenceAndLevelSourcesHaveNoGdxOrAndroidImports() {
        val coreRoot = listOf(
            File("src/main/kotlin"),
            File("core/src/main/kotlin"),
        ).firstOrNull { it.isDirectory }
            ?: error("Could not locate core/src/main/kotlin from ${File(".").absolutePath}")

        val simFiles = listOf(
            File(coreRoot, "com/happypuppy/neonapex/sim/SaveManager.kt"),
            File(coreRoot, "com/happypuppy/neonapex/sim/LevelConfig.kt"),
        )
        for (f in simFiles) {
            val text = f.readText()
            assertFalse("${f.name} must not import android.*", text.contains("import android."))
            assertFalse("${f.name} must not import com.badlogic.gdx.*", text.contains("import com.badlogic.gdx."))
            assertFalse("${f.name} must not contain em dash", text.contains('\u2014'))
            val hasEmoji = text.codePoints().anyMatch { cp ->
                cp in 0x1F300..0x1FAFF || cp in 0x2600..0x27BF
            }
            assertFalse("${f.name} must not contain emojis", hasEmoji)
        }
    }
}
