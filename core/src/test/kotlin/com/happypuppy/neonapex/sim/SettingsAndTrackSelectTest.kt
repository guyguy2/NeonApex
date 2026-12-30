package com.happypuppy.neonapex.sim

import com.happypuppy.neonapex.ui.MedalTier
import com.happypuppy.neonapex.ui.SessionRecords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

class SettingsAndTrackSelectTest {

    @Test
    fun settingsDefaultsAndVolumeBoundsMatchSpecification() {
        val cfg = RenderConfig()

        // Audio defaults
        assertFalse(cfg.muted)
        assertEquals(SettingsBounds.DEFAULT_MUSIC_VOLUME, cfg.musicVolume, 1e-4f)
        assertEquals(SettingsBounds.DEFAULT_SFX_VOLUME, cfg.sfxVolume, 1e-4f)
        assertEquals(RadioStation.SYNTHWAVE_DRIVE, cfg.defaultRadioStation)
        assertEquals(RadioStation.SYNTHWAVE_DRIVE, cfg.radioStation)

        // Controls defaults
        assertEquals(ControlLayout.TOUCH_BUTTONS, cfg.controlLayout)
        assertEquals(SteerSensitivity.MEDIUM, cfg.steerSensitivity)
        assertEquals(1.0f, cfg.steerSensitivity.multiplier, 1e-4f)
        assertFalse(cfg.swapControls)
        assertTrue(cfg.hapticsEnabled)

        // Graphics & Comfort defaults (mid-tier BALANCED by default; debug/telemetry off)
        assertEquals(QualityTier.BALANCED, cfg.qualityTier)
        assertEquals(ColorGradeOverride.TRACK_DEFAULT, cfg.colorGradeOverride)
        assertFalse(cfg.reducedMotion)
        assertFalse(cfg.reducedShake)
        assertFalse(cfg.reducedChromaticAberration)
        assertFalse(cfg.showTelemetry)
        assertFalse(cfg.inspectorEnabled)
        assertFalse(cfg.showDebugChrome)

        // Volume clamping and stepping bounds
        assertEquals(0f, SettingsBounds.clampVolume(-0.5f), 0f)
        assertEquals(1f, SettingsBounds.clampVolume(1.8f), 0f)
        assertEquals(SettingsBounds.DEFAULT_MUSIC_VOLUME, SettingsBounds.clampVolume(Float.NaN), 1e-4f)
        assertEquals(0.95f, SettingsBounds.stepVolume(0.85f, 2), 1e-4f)
        assertEquals(1.0f, SettingsBounds.stepVolume(0.95f, 2), 1e-4f)
        assertEquals(0.0f, SettingsBounds.stepVolume(0.05f, -4), 1e-4f)
        assertEquals(85, SettingsBounds.volumePercent(0.85f))
        assertEquals(0, SettingsBounds.volumePercent(-1f))
        assertEquals(100, SettingsBounds.volumePercent(2f))
    }

    @Test
    fun qualityTierAndColorGradeOverrideApplyCleanly() {
        val cfg = RenderConfig()

        cfg.applyQualityTier(QualityTier.BATTERY)
        assertEquals(QualityTier.BATTERY, cfg.qualityTier)
        assertEquals(0, cfg.qualityTier.reflectionScaleDivisor)
        assertFalse(cfg.planarReflections)
        assertTrue(cfg.emissiveBloom)
        assertFalse(cfg.qualityTier.dualBloom)
        assertEquals(0, cfg.qualityTier.wideBloomBlurPairs)
        assertTrue(cfg.volumetricLight)
        assertTrue(cfg.qualityTier.headlightConesEnabled)
        assertFalse(cfg.qualityTier.streetlampConesEnabled)
        assertFalse(cfg.qualityTier.godRaysEnabled)
        assertEquals(0, cfg.qualityTier.volumetricSamples)

        cfg.applyQualityTier(QualityTier.BALANCED)
        assertEquals(QualityTier.BALANCED, cfg.qualityTier)
        assertEquals(4, cfg.qualityTier.reflectionScaleDivisor)
        assertTrue(cfg.planarReflections)
        assertTrue(cfg.emissiveBloom)
        assertTrue(cfg.qualityTier.dualBloom)
        assertEquals(1, cfg.qualityTier.wideBloomBlurPairs)
        assertTrue(cfg.volumetricLight)
        assertTrue(cfg.qualityTier.headlightConesEnabled)
        assertFalse(cfg.qualityTier.streetlampConesEnabled)
        assertTrue(cfg.qualityTier.godRaysEnabled)
        assertEquals(16, cfg.qualityTier.volumetricSamples)

        cfg.applyQualityTier(QualityTier.ULTRA)
        assertEquals(QualityTier.ULTRA, cfg.qualityTier)
        assertEquals(2, cfg.qualityTier.reflectionScaleDivisor)
        assertTrue(cfg.planarReflections)
        assertTrue(cfg.emissiveBloom)
        assertTrue(cfg.qualityTier.dualBloom)
        assertEquals(2, cfg.qualityTier.wideBloomBlurPairs)
        assertTrue(cfg.volumetricLight)
        assertTrue(cfg.qualityTier.headlightConesEnabled)
        assertTrue(cfg.qualityTier.streetlampConesEnabled)
        assertTrue(cfg.qualityTier.godRaysEnabled)
        assertEquals(32, cfg.qualityTier.volumetricSamples)

        // Color grade override resolution
        assertNull(ColorGradeOverride.TRACK_DEFAULT.toPresetOrNull())
        assertEquals(ColorGradePreset.AMBER_HORIZON, ColorGradeOverride.TRACK_DEFAULT.resolveFor(ColorGradePreset.AMBER_HORIZON))
        cfg.colorGradeOverride = ColorGradeOverride.NOIR_CHROME
        assertEquals(ColorGradePreset.NOIR_CHROME, cfg.effectiveGradePreset(ColorGradePreset.AMBER_HORIZON))
    }

    @Test
    fun controlLayoutMappingHandlesDeadzoneClampingAndSensitivity() {
        // Button mapping
        assertEquals(0f, SteerInputMapper.mapButtons(leftHeld = false, rightHeld = false), 0f)
        assertEquals(-1f, SteerInputMapper.mapButtons(leftHeld = true, rightHeld = false), 0f)
        assertEquals(1f, SteerInputMapper.mapButtons(leftHeld = false, rightHeld = true), 0f)
        assertEquals(0f, SteerInputMapper.mapButtons(leftHeld = true, rightHeld = true), 0f)

        // Drag slider center + deadzone
        val left = 100f
        val width = 240f
        val center = left + width * 0.5f
        assertEquals(0f, SteerInputMapper.mapDragSlider(center, left, width), 0f)
        assertEquals(0f, SteerInputMapper.mapDragSlider(center + 10f, left, width), 0f)
        assertEquals(0f, SteerInputMapper.mapDragSlider(center - 14f, left, width), 0f)

        // Full left & right clamping (even past track edges)
        assertEquals(-1f, SteerInputMapper.mapDragSlider(left, left, width), 1e-4f)
        assertEquals(-1f, SteerInputMapper.mapDragSlider(left - 50f, left, width), 1e-4f)
        assertEquals(1f, SteerInputMapper.mapDragSlider(left + width, left, width), 1e-4f)
        assertEquals(1f, SteerInputMapper.mapDragSlider(left + width + 50f, left, width), 1e-4f)

        // Symmetric proportional mid-range response outside deadzone
        val midRight = SteerInputMapper.mapDragSlider(center + 67.2f, left, width) // norm = 0.56 -> (0.56-0.12)/0.88 = 0.5
        val midLeft = SteerInputMapper.mapDragSlider(center - 67.2f, left, width)
        assertEquals(0.5f, midRight, 1e-3f)
        assertEquals(-0.5f, midLeft, 1e-3f)

        // Sensitivity scaling
        assertTrue(SteerSensitivity.LOW.multiplier < SteerSensitivity.MEDIUM.multiplier)
        assertTrue(SteerSensitivity.MEDIUM.multiplier < SteerSensitivity.HIGH.multiplier)
        assertEquals(0.75f, SteerInputMapper.applySensitivity(1f, SteerSensitivity.LOW), 1e-4f)
        assertEquals(1.0f, SteerInputMapper.applySensitivity(1f, SteerSensitivity.MEDIUM), 1e-4f)
        assertEquals(1.30f, SteerInputMapper.applySensitivity(1f, SteerSensitivity.HIGH), 1e-4f)

        // Safe invalid slider width / NaN
        assertEquals(0f, SteerInputMapper.mapDragSlider(center + 40f, left, 0f), 0f)
        assertEquals(0f, SteerInputMapper.mapDragSlider(Float.NaN, left, width), 0f)

        // Verify simulation physics responds distinctly to LOW vs MEDIUM vs HIGH sensitivity
        val simLow = RacingSimulation()
        val simMed = RacingSimulation()
        val simHigh = RacingSimulation()
        repeat(20) {
            simLow.step(RacingSimulation.FIXED_STEP, ControlInput(steer = 1f), steerSensitivity = SteerSensitivity.LOW.multiplier)
            simMed.step(RacingSimulation.FIXED_STEP, ControlInput(steer = 1f), steerSensitivity = SteerSensitivity.MEDIUM.multiplier)
            simHigh.step(RacingSimulation.FIXED_STEP, ControlInput(steer = 1f), steerSensitivity = SteerSensitivity.HIGH.multiplier)
        }
        assertTrue("Expected LOW < MEDIUM lateral movement", simLow.playerLateral < simMed.playerLateral)
        assertTrue("Expected MEDIUM < HIGH lateral movement", simMed.playerLateral < simHigh.playerLateral)
    }

    @Test
    fun trackUnlockGatingAndProgressResetWorkCorrectly() {
        val levels = Levels.all
        assertTrue(levels.size >= 3)

        val records = SessionRecords()
        // Track 1 always unlocked; Tracks 2+ locked initially
        assertTrue(records.isUnlocked(0))
        assertFalse(records.isUnlocked(1))
        assertFalse(records.isUnlocked(2))
        assertEquals(1, records.unlockedCount(levels))
        assertEquals("Clear Harbor Dusk to unlock", TrackUnlockRules.unlockRequirementText(levels[1], levels))
        assertEquals("Clear Solar Sprint to unlock", TrackUnlockRules.unlockRequirementText(levels[2], levels))

        // Clearing Track 1 unlocks Track 2, keeps Track 3 locked
        records.recordClear(
            level = levels[0],
            finishTimeSec = 28.0f,
            bestLapSec = 28.0f,
            timeRemainingSec = 10f,
            timeBonusScore = 1000,
            cleanLapBonusScore = 500,
            cleanLaps = 1,
            nearMissCount = 2,
            bestComboMultiplier = 2,
            totalScore = 4000,
        )
        assertTrue(records.isUnlocked(0))
        assertTrue(records.isUnlocked(1))
        assertFalse(records.isUnlocked(2))
        assertEquals(2, records.unlockedCount(levels))
        assertEquals(MedalTier.SILVER, records.bestMedalFor(0))
        assertNotNull(records.bestTimeFor(0))

        // Persisted record hydration unlocks subsequent track
        val hydrated = SessionRecords()
        hydrated.loadPersistedRecord(levelIndex = 0, cleared = true, bestTimeSec = 25.0f, bestScore = 5000, bestMedal = MedalTier.GOLD)
        hydrated.loadPersistedRecord(levelIndex = 1, cleared = true, bestTimeSec = 55.0f, bestScore = 7000, bestMedal = MedalTier.SILVER)
        assertTrue(hydrated.isUnlocked(2))
        assertEquals(3, hydrated.unlockedCount(levels))
        assertEquals(MedalTier.GOLD, hydrated.bestMedalFor(0))

        // Reset Progress / Best Times wipes everything back to Track 1 only
        hydrated.clearAll()
        assertTrue(hydrated.isUnlocked(0))
        assertFalse(hydrated.isUnlocked(1))
        assertFalse(hydrated.isUnlocked(2))
        assertEquals(1, hydrated.unlockedCount(levels))
        assertNull(hydrated.bestTimeFor(0))
        assertNull(hydrated.bestScoreFor(0))
        assertNull(hydrated.bestMedalFor(0))
    }

    @Test
    fun proceduralMinimapsFitAccuratelyWithoutClippingForEveryLevel() {
        val boxX = 120f
        val boxY = 200f
        val boxW = 260f
        val boxH = 166f
        val padding = 18f

        for (level in Levels.all) {
            val geom = TrackMinimapGeometry.fromLevel(level)
            assertEquals(level.index, geom.levelIndex)
            assertEquals(TrackMinimapGeometry.DEFAULT_SAMPLE_COUNT, geom.pointCount)
            assertTrue("Expected finite positive aspect ratio for ${level.name}", geom.worldAspect.isFinite() && geom.worldAspect > 0f)

            val coords = FloatArray(geom.pointCount * 2)
            val tick = FloatArray(4)
            geom.fitInto(boxX, boxY, boxW, boxH, padding, coords, tick)

            var minX = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY

            for (i in 0 until geom.pointCount) {
                val x = coords[i * 2]
                val y = coords[i * 2 + 1]
                assertTrue("${level.name} point $i X=$x clipped below ${boxX + padding}", x >= boxX + padding - 0.01f)
                assertTrue("${level.name} point $i X=$x clipped above ${boxX + boxW - padding}", x <= boxX + boxW - padding + 0.01f)
                assertTrue("${level.name} point $i Y=$y clipped below ${boxY + padding}", y >= boxY + padding - 0.01f)
                assertTrue("${level.name} point $i Y=$y clipped above ${boxY + boxH - padding}", y <= boxY + boxH - padding + 0.01f)
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }

            // Verify minimap isn't collapsed to a point or line
            assertTrue("${level.name} minimap width too small", maxX - minX > 40f)
            assertTrue("${level.name} minimap height too small", maxY - minY > 40f)

            // Verify world aspect ratio is preserved inside fitted box
            val renderedAspect = (maxX - minX) / (maxY - minY)
            assertTrue(
                "${level.name} aspect mismatch: rendered=$renderedAspect vs world=${geom.worldAspect}",
                abs(renderedAspect - geom.worldAspect) < 0.05f,
            )

            // Verify start/finish tick is non-degenerate and inside padded bounds
            val tickLen = hypot(tick[2] - tick[0], tick[3] - tick[1])
            assertTrue("${level.name} start tick too short: $tickLen", tickLen > 5f)
            assertTrue(tick[0] in (boxX + padding - 1f)..(boxX + boxW - padding + 1f))
            assertTrue(tick[2] in (boxX + padding - 1f)..(boxX + boxW - padding + 1f))
            assertTrue(tick[1] in (boxY + padding - 1f)..(boxY + boxH - padding + 1f))
            assertTrue(tick[3] in (boxY + padding - 1f)..(boxY + boxH - padding + 1f))
        }
    }

    @Test
    fun appBuildInfoFormatsDynamicVersionString() {
        val info = AppBuildInfo(versionName = "1.2.3", versionCode = 14L)
        assertEquals("v1.2.3 (14)", info.formattedVersion)
        assertFalse(AppBuildInfo.UNKNOWN.formattedVersion.isBlank())
    }

    @Test
    fun uiAndSettingsSourcesContainNoEmojisOrEmDashes() {
        val coreRoot = listOf(
            File("src/main/kotlin"),
            File("core/src/main/kotlin"),
        ).firstOrNull { it.isDirectory }
            ?: error("Could not locate core/src/main/kotlin from ${File(".").absolutePath}")

        val filesToCheck = listOf(
            File(coreRoot, "com/happypuppy/neonapex/sim/GameSettings.kt"),
            File(coreRoot, "com/happypuppy/neonapex/ui/HudOverlay.kt"),
            File(coreRoot, "com/happypuppy/neonapex/ui/NeonApexUiControls.kt"),
            File(coreRoot, "com/happypuppy/neonapex/ui/UiIcons.kt"),
        )
        for (file in filesToCheck) {
            val content = file.readText()
            assertFalse("${file.name} must not contain em dash (U+2014)", content.contains('\u2014'))
            val hasEmoji = content.codePoints().anyMatch { cp ->
                cp in 0x1F300..0x1FAFF || cp in 0x2600..0x27BF
            }
            assertFalse("${file.name} must not contain emojis", hasEmoji)
        }
    }
}
