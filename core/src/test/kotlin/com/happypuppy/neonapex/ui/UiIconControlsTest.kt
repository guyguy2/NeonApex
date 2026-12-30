package com.happypuppy.neonapex.ui

import com.happypuppy.neonapex.sim.ControlLayout
import com.happypuppy.neonapex.sim.HudViewportMetrics
import com.happypuppy.neonapex.sim.Levels
import com.happypuppy.neonapex.sim.RenderConfig
import com.happypuppy.neonapex.sim.SafeAreaInsets
import com.happypuppy.neonapex.sim.SteerInputMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UiIconControlsTest {

    private val testViewports = listOf(
        "1280x720_no_insets" to HudViewportMetrics.compute(1280, 720, SafeAreaInsets.ZERO),
        "1920x1080_no_insets" to HudViewportMetrics.compute(1920, 1080, SafeAreaInsets.ZERO),
        "2400x1080_cutout_left" to HudViewportMetrics.compute(2400, 1080, SafeAreaInsets(leftPx = 120, bottomPx = 48)),
        "2400x1080_cutout_right" to HudViewportMetrics.compute(2400, 1080, SafeAreaInsets(rightPx = 120, bottomPx = 48)),
    )

    @Test
    fun allControlIdsAreUniqueAndHaveAccessibleDescriptions() {
        val layout = NeonApexUiControls.computeLayout(testViewports.first().second, showDebugChrome = true)
        val specs = layout.allRegistrySpecs()
        val ids = specs.map { it.id }

        assertEquals("Control IDs must be unique", ids.size, ids.toSet().size)
        assertTrue("Expected a populated control registry", specs.size >= 25)

        for (spec in specs) {
            assertTrue(
                "Control ${spec.id} must have non-blank contentDescription",
                spec.contentDescription.isNotBlank(),
            )
            // Tier 2 and Tier 3 must also carry concise visible label text
            if (spec.tier != ControlTier.ICON_ONLY) {
                assertTrue(
                    "Tier ${spec.tier} control ${spec.id} must have non-blank label",
                    spec.label.isNotBlank(),
                )
            }
        }
    }

    @Test
    fun presentationTiersMatchHappyPuppyThreeTierStandard() {
        val layout = NeonApexUiControls.computeLayout(testViewports.first().second, showDebugChrome = true)
        val byId = layout.allRegistrySpecs().associateBy { it.id }

        // Tier 1: universal utility, directional, and modal close controls (icon-only)
        val tier1Ids = listOf(
            "title_mute", "title_garage", "title_settings", "title_about",
            "hud_pause", "hud_camera", "hud_mute",
            "hud_inspector", "hud_autopilot", "hud_time_of_day",
            "pad_left", "pad_right", "pad_brake", "pad_boost",
            "pause_help", "settings_close", "onboarding_close",
        )
        for (id in tier1Ids) {
            val spec = requireNotNull(byId[id]) { "Missing Tier 1 control: $id" }
            assertEquals("Expected ICON_ONLY for $id", ControlTier.ICON_ONLY, spec.tier)
        }

        // Tier 2: icon + concise label
        val tier2Ids = listOf(
            "title_radio", "title_tracks", "title_modes",
            "hud_radio", "pause_radio", "settings_radio", "settings_help",
        )
        for (id in tier2Ids) {
            val spec = requireNotNull(byId[id]) { "Missing Tier 2 control: $id" }
            assertEquals("Expected ICON_AND_LABEL for $id", ControlTier.ICON_AND_LABEL, spec.tier)
        }

        // Tier 3: primary/secondary flow CTAs and multi-word toggles
        val tier3Ids = listOf(
            "title_play",
            "pause_resume", "pause_restart", "pause_settings", "pause_tracks", "pause_home",
            "clear_next", "clear_retry", "clear_tracks",
            "time_up_retry", "time_up_tracks",
            "settings_inspector", "settings_telemetry", "settings_mute",
            "settings_layout", "settings_sensitivity", "settings_swap", "settings_haptics",
            "settings_quality", "settings_color_grade",
            "settings_reduced_motion", "settings_reduced_shake", "settings_reduced_ca",
            "settings_reset",
            "reset_cancel", "reset_confirm",
            "about_privacy", "about_license", "about_rate",
            "license_dismiss",
            "track_play",
            "insp_lut",
        )
        for (id in tier3Ids) {
            val spec = requireNotNull(byId[id]) { "Missing Tier 3 control: $id" }
            assertEquals("Expected TEXT_CTA for $id", ControlTier.TEXT_CTA, spec.tier)
        }

        // Verify Reset Confirmation places safe default (Cancel) FIRST in traversal order
        val resetSpecs = layout.resetConfirmSpecs()
        assertEquals("reset_cancel", resetSpecs.first().id)
        assertEquals("reset_confirm", resetSpecs.last().id)
        assertTrue(
            "Cancel button must sit to the left of destructive Reset All",
            layout.btnResetCancel.x < layout.btnResetConfirm.x,
        )
    }

    @Test
    fun allTargetsMeetMinimumSizeAndSpacingAcrossViewportsAndCutouts() {
        for (showDebug in listOf(false, true)) {
            for ((name, metrics) in testViewports) {
                val layout = NeonApexUiControls.computeLayout(metrics, showDebugChrome = showDebug)

                // Check every control meets minimum touch target and stays inside safe bounds
                for (spec in layout.allRegistrySpecs()) {
                    assertTrue(
                        "[$name debug=$showDebug] ${spec.id} width ${spec.rect.width} < ${spec.minSize}",
                        spec.rect.width >= spec.minSize,
                    )
                    assertTrue(
                        "[$name debug=$showDebug] ${spec.id} height ${spec.rect.height} < ${spec.minSize}",
                        spec.rect.height >= spec.minSize,
                    )
                    assertTrue(
                        "[$name debug=$showDebug] ${spec.id} ${spec.rect} escapes safeBounds ${layout.safeBounds}",
                        spec.rect.isInside(layout.safeBounds),
                    )
                }

                // Check pairwise non-overlap and >= 8 virtual unit gap inside every screen group
                val screenGroups = listOf(
                    "title_screen" to layout.titleScreenSpecs(),
                    "active_hud" to layout.activeHudSpecs(),
                    "pause_modal" to layout.pauseModalSpecs(),
                    "clear_modal" to layout.clearModalSpecs(),
                    "time_up_modal" to layout.timeUpModalSpecs(),
                    "settings_modal" to layout.settingsModalSpecs(),
                    "reset_confirm" to layout.resetConfirmSpecs(),
                    "about_screen" to layout.aboutScreenSpecs(),
                    "license_modal" to layout.licenseModalSpecs(),
                    "track_select" to layout.trackSelectSpecs(),
                    "garage_screen" to layout.garageScreenSpecs(),
                )
                for ((groupName, controls) in screenGroups) {
                    for (i in controls.indices) {
                        for (j in i + 1 until controls.size) {
                            val a = controls[i]
                            val b = controls[j]
                            assertFalse(
                                "[$name debug=$showDebug $groupName] ${a.id} overlaps ${b.id}",
                                a.rect.overlaps(b.rect),
                            )
                            val gap = a.rect.edgeGapTo(b.rect)
                            assertTrue(
                                "[$name debug=$showDebug $groupName] gap between ${a.id} and ${b.id} is $gap < ${NeonApexUiControls.MIN_CONTROL_GAP}",
                                gap >= NeonApexUiControls.MIN_CONTROL_GAP - 0.01f,
                            )
                        }
                    }
                }

                // Verify Inspector panel never overlaps top-right buttons or bottom driving pads
                if (showDebug) {
                    for (topSpec in layout.hudTopRightSpecs()) {
                        assertTrue(
                            "[$name] inspector panel must keep >= 8 gap from ${topSpec.id}",
                            layout.inspectorPanel.edgeGapTo(topSpec.rect) >= NeonApexUiControls.MIN_CONTROL_GAP - 0.01f,
                        )
                    }
                    for (padSpec in layout.hudBottomPadSpecs()) {
                        assertTrue(
                            "[$name] inspector panel must keep >= 8 gap from ${padSpec.id}",
                            layout.inspectorPanel.edgeGapTo(padSpec.rect) >= NeonApexUiControls.MIN_CONTROL_GAP - 0.01f,
                        )
                    }
                }

                // Verify modal cards stay within HappyPuppyApps width caps
                assertTrue(layout.pauseCard.width <= NeonApexUiControls.MODAL_MAX_WIDTH)
                assertTrue(layout.clearCard.width <= NeonApexUiControls.MODAL_MAX_WIDTH)
                assertTrue(layout.timeUpCard.width <= NeonApexUiControls.MODAL_MAX_WIDTH)
                assertTrue(layout.resetConfirmCard.width <= NeonApexUiControls.MODAL_MAX_WIDTH)
                assertTrue(layout.aboutCard.width <= NeonApexUiControls.WIDE_MODAL_MAX_WIDTH)
                assertTrue(layout.licenseCard.width <= NeonApexUiControls.WIDE_MODAL_MAX_WIDTH)
                assertTrue(layout.settingsCard.width <= NeonApexUiControls.SETTINGS_MAX_WIDTH)

                // Also verify DRAG_SLIDER and swapControls layouts stay inside safeBounds with >= 8 gap
                val sliderSwapped = NeonApexUiControls.computeLayout(
                    metrics,
                    showDebugChrome = showDebug,
                    controlLayout = ControlLayout.DRAG_SLIDER,
                    swapControls = true,
                )
                assertTrue(
                    "[$name] swapped dragSlider must sit on right half",
                    sliderSwapped.dragSlider.centerX > sliderSwapped.safeBounds.centerX,
                )
                assertTrue(
                    "[$name] swapped pedals must sit on left half",
                    sliderSwapped.btnBoost.centerX < sliderSwapped.safeBounds.centerX,
                )
                val swappedPads = sliderSwapped.hudBottomPadSpecs()
                for (spec in swappedPads) {
                    assertTrue(spec.rect.width >= spec.minSize && spec.rect.height >= spec.minSize)
                    assertTrue(spec.rect.isInside(sliderSwapped.safeBounds))
                }
                for (i in swappedPads.indices) {
                    for (j in i + 1 until swappedPads.size) {
                        assertFalse(swappedPads[i].rect.overlaps(swappedPads[j].rect))
                        assertTrue(swappedPads[i].rect.edgeGapTo(swappedPads[j].rect) >= NeonApexUiControls.MIN_CONTROL_GAP - 0.01f)
                    }
                }
            }
        }
    }

    @Test
    fun defaultArcadeHudHidesPocInspectorAndTelemetryChrome() {
        val defaultConfig = RenderConfig()
        assertFalse(defaultConfig.inspectorEnabled)
        assertFalse(defaultConfig.showTelemetry)
        assertFalse(defaultConfig.showcaseMode)
        assertFalse(defaultConfig.showDebugChrome)

        val metrics = testViewports.first().second
        val cleanLayout = NeonApexUiControls.computeLayout(metrics, showDebugChrome = defaultConfig.showDebugChrome)
        val activeIds = cleanLayout.activeHudSpecs().map { it.id }.toSet()

        assertTrue(activeIds.contains("hud_pause"))
        assertTrue(activeIds.contains("hud_camera"))
        assertTrue(activeIds.contains("hud_mute"))
        assertTrue(activeIds.contains("hud_radio"))
        assertFalse(activeIds.contains("hud_inspector"))
        assertFalse(activeIds.contains("hud_autopilot"))
        assertFalse(activeIds.contains("hud_time_of_day"))
        assertFalse(activeIds.contains("insp_pillar_1"))
        assertFalse(activeIds.contains("insp_lut"))

        // Enabling inspector or showcase mode reveals the full 6-pillar controls
        val showcaseConfig = RenderConfig(showcaseMode = true)
        assertTrue(showcaseConfig.showDebugChrome)
        val debugLayout = NeonApexUiControls.computeLayout(metrics, showDebugChrome = showcaseConfig.showDebugChrome)
        val debugIds = debugLayout.activeHudSpecs().map { it.id }.toSet()
        assertTrue(debugIds.contains("hud_inspector"))
        assertTrue(debugIds.contains("hud_autopilot"))
        assertTrue(debugIds.contains("hud_time_of_day"))
        assertTrue(debugIds.contains("insp_pillar_1"))
        assertTrue(debugIds.contains("insp_pillar_6"))
        assertTrue(debugIds.contains("insp_lut"))
    }

    @Test
    fun onboardingCueAutoDismissesDoesNotRepeatAndReopensFromHelp() {
        val cue = OnboardingCueState(initialSeen = false)
        assertFalse(cue.visible)
        assertFalse(cue.seen)

        // First-run enters PLAYING -> shows cue
        cue.onEnterPlaying()
        assertTrue(cue.visible)

        // Partial input does not dismiss prematurely
        cue.update(dt = 0.5f, steered = true, boostedOrBraked = false)
        assertTrue(cue.visible)

        // After steer + boost past min action window -> auto-dismisses & persists seen
        cue.update(dt = 1.5f, steered = false, boostedOrBraked = true)
        assertFalse(cue.visible)
        assertTrue(cue.seen)
        assertTrue(cue.consumeSeenPersistedFlag())
        assertFalse(cue.consumeSeenPersistedFlag())

        // Re-entering PLAYING after seen -> does NOT show again automatically
        cue.onEnterPlaying()
        assertFalse(cue.visible)

        // Manual Help reopen shows cue and auto-dismisses only by timeout (or explicit dismiss)
        cue.reopenFromHelp()
        assertTrue(cue.visible)
        cue.update(dt = 2.0f, steered = true, boostedOrBraked = true)
        assertTrue("Reopened help cue stays visible past min action window until timeout", cue.visible)
        cue.update(dt = OnboardingCueState.AUTO_DISMISS_SEC, steered = false, boostedOrBraked = false)
        assertFalse(cue.visible)

        // Timeout path on fresh first-run also marks seen
        val timeoutCue = OnboardingCueState(initialSeen = false)
        timeoutCue.onEnterPlaying()
        timeoutCue.update(dt = OnboardingCueState.AUTO_DISMISS_SEC + 0.1f, steered = false, boostedOrBraked = false)
        assertFalse(timeoutCue.visible)
        assertTrue(timeoutCue.seen)
    }

    @Test
    fun medalEvaluationAndSessionRecordsDetectNewBest() {
        val harbor = Levels.all.first()
        val thresholds = MedalThresholds.forLevel(harbor)
        assertEquals(MedalTier.APEX, thresholds.evaluate(23.5f))
        assertEquals(MedalTier.GOLD, thresholds.evaluate(25.0f))
        assertEquals(MedalTier.SILVER, thresholds.evaluate(28.5f))
        assertEquals(MedalTier.BRONZE, thresholds.evaluate(32.0f))
        assertEquals(MedalTier.NONE, thresholds.evaluate(38.0f))

        val records = SessionRecords()
        val first = records.recordClear(
            level = harbor,
            finishTimeSec = 30.0f,
            bestLapSec = 30.0f,
            timeRemainingSec = 10.0f,
            timeBonusScore = 1000,
            cleanLapBonusScore = 500,
            cleanLaps = 1,
            nearMissCount = 3,
            bestComboMultiplier = 3,
            totalScore = 4500,
        )
        assertEquals(MedalTier.BRONZE, first.medal)
        assertTrue(first.isNewBest)
        assertTrue(first.isNewBestTime)
        assertTrue(first.isNewBestScore)

        val worse = records.recordClear(
            level = harbor,
            finishTimeSec = 33.0f,
            bestLapSec = 33.0f,
            timeRemainingSec = 5.0f,
            timeBonusScore = 500,
            cleanLapBonusScore = 0,
            cleanLaps = 0,
            nearMissCount = 1,
            bestComboMultiplier = 1,
            totalScore = 3000,
        )
        assertFalse(worse.isNewBest)
        assertFalse(worse.isNewBestTime)
        assertFalse(worse.isNewBestScore)

        val betterTime = records.recordClear(
            level = harbor,
            finishTimeSec = 25.0f,
            bestLapSec = 25.0f,
            timeRemainingSec = 15.0f,
            timeBonusScore = 1500,
            cleanLapBonusScore = 500,
            cleanLaps = 1,
            nearMissCount = 2,
            bestComboMultiplier = 2,
            totalScore = 4400,
        )
        assertEquals(MedalTier.GOLD, betterTime.medal)
        assertTrue(betterTime.isNewBest)
        assertTrue(betterTime.isNewBestTime)
        assertFalse(betterTime.isNewBestScore)
    }

    @Test
    fun renderHotPathsContainNoForbiddenPerFrameAllocations() {
        val coreRoot = listOf(
            File("src/main/kotlin"),
            File("core/src/main/kotlin"),
        ).firstOrNull { it.isDirectory }
            ?: error("Could not locate core/src/main/kotlin from ${File(".").absolutePath}")

        val hudSource = File(coreRoot, "com/happypuppy/neonapex/ui/HudOverlay.kt").readText()
        val rendererSource = File(coreRoot, "com/happypuppy/neonapex/gfx/NeonApexRenderer.kt").readText()

        val hudRenderSection = hudSource.substringAfter("fun render(").substringBefore("companion object")
        assertFalse("HudOverlay render path must not allocate Color(...)", Regex("""\bColor\(""").containsMatchIn(hudRenderSection))
        assertFalse("HudOverlay render path must not allocate booleanArrayOf(...)", Regex("""\bbooleanArrayOf\(""").containsMatchIn(hudRenderSection))
        assertFalse("HudOverlay render path must not allocate arrayOf(...)", Regex("""\barrayOf\(""").containsMatchIn(hudRenderSection))
        assertFalse("HudOverlay render path must not call String.format / .format(", hudRenderSection.contains(".format("))

        val rendererHotSection = rendererSource.substringAfter("fun render(").substringBefore("private fun disposeFrameBuffers")
        assertFalse("NeonApexRenderer render path must not allocate Vector3()", Regex("""\bVector3\(""").containsMatchIn(rendererHotSection))
        assertFalse("NeonApexRenderer render path must not allocate arrayOf(", Regex("""\barrayOf\(""").containsMatchIn(rendererHotSection))
        assertFalse("NeonApexRenderer render path must not allocate floatArrayOf(", Regex("""\bfloatArrayOf\(""").containsMatchIn(rendererHotSection))
    }

    @Test
    fun splashIntroRespectsDurationSkipAndReducedMotion() {
        val normal = SplashIntroState()
        assertEquals(0f, normal.progress, 1e-4f)
        assertFalse(normal.completed)

        // Advance half-way: animates alpha and scale smoothly
        assertFalse(normal.update(0.05f))
        val alphaEarly = normal.visualAlpha(reducedMotion = false)
        val scaleEarly = normal.visualScale(reducedMotion = false)
        assertTrue("Expected normal fade-in < 1.0 early, got $alphaEarly", alphaEarly < 1f)
        assertTrue("Expected normal scale-in < 1.0 early, got $scaleEarly", scaleEarly < 1f)

        // Reduced motion disables scaling and opacity pulsing completely
        assertEquals(1f, normal.visualAlpha(reducedMotion = true), 0f)
        assertEquals(1f, normal.visualScale(reducedMotion = true), 0f)
        val hintRM0 = normal.hintAlpha(reducedMotion = true)
        repeat(10) { normal.update(0.05f) }
        assertEquals(hintRM0, normal.hintAlpha(reducedMotion = true), 0f)
        assertEquals(1f, normal.visualAlpha(reducedMotion = true), 0f)
        assertEquals(1f, normal.visualScale(reducedMotion = true), 0f)

        // Advances cleanly to completion around 1.1s
        var finished = false
        repeat(20) {
            if (normal.update(0.05f)) finished = true
        }
        assertTrue("Splash intro should complete by ~1.1s", finished)
        assertTrue(normal.completed)
        assertEquals(1f, normal.progress, 1e-4f)
        assertFalse("Subsequent updates after completion return false", normal.update(0.05f))

        // Tap-to-skip finishes immediately
        val skipped = SplashIntroState()
        skipped.update(0.05f)
        skipped.skip()
        assertTrue(skipped.completed)
        assertEquals(1f, skipped.progress, 1e-4f)

        // Reset restores initial state
        skipped.reset()
        assertFalse(skipped.completed)
        assertEquals(0f, skipped.elapsedSec, 0f)
    }

    @Test
    fun brandingAndSplashResourcesMatchStandards() {
        val repoRoot = listOf(
            File(".."),
            File("."),
        ).firstOrNull { File(it, "app/src/main/res/values/strings.xml").isFile }
            ?: error("Could not locate repo root from ${File(".").absolutePath}")

        val stringsXml = File(repoRoot, "app/src/main/res/values/strings.xml").readText()
        assertTrue("app_name must be Neon Apex", stringsXml.contains("<string name=\"app_name\">Neon Apex</string>"))
        assertFalse("app_name must not retain POC suffix", stringsXml.contains("Neon Apex 3D POC"))

        val colorsXml = File(repoRoot, "app/src/main/res/values/colors.xml").readText()
        assertTrue("Dark canvas background must be #0B1020", colorsXml.contains("#0B1020"))

        val v31Styles = File(repoRoot, "app/src/main/res/values-v31/styles.xml").readText()
        assertTrue(v31Styles.contains("windowSplashScreenBackground"))
        assertTrue(v31Styles.contains("windowSplashScreenAnimatedIcon"))
        assertTrue(v31Styles.contains("splash_branding_happy_puppy"))

        val v35Styles = File(repoRoot, "app/src/main/res/values-v35/styles.xml").readText()
        assertTrue(v35Styles.contains("windowSplashScreenBackground"))
        assertTrue(v35Styles.contains("windowSplashScreenAnimatedIcon"))
        assertTrue(v35Styles.contains("splash_branding_happy_puppy"))
        assertFalse("values-v35 must not use deprecated statusBarColor", v35Styles.contains("statusBarColor"))
        assertFalse("values-v35 must not use deprecated navigationBarColor", v35Styles.contains("navigationBarColor"))

        assertTrue(
            "Missing splash_branding_happy_puppy.webp in drawable-xxxhdpi",
            File(repoRoot, "app/src/main/res/drawable-xxxhdpi/splash_branding_happy_puppy.webp").isFile,
        )
        assertTrue(
            "Missing happy_puppy_logo.png in app/src/main/assets",
            File(repoRoot, "app/src/main/assets/happy_puppy_logo.png").isFile,
        )
    }

    @Test
    fun daytimeHudPillsMeetWcagContrastOverBrightSky() {
        // Composite #11182C at 0.93f alpha over worst-case bright daytime sky (#FFFFFF).
        val bgR = compositeOverWhite(0.067f, 0.93f)
        val bgG = compositeOverWhite(0.094f, 0.93f)
        val bgB = compositeOverWhite(0.173f, 0.93f)
        val bgLum = relativeLuminance(bgR, bgG, bgB)

        val readouts = listOf(
            "primary_text" to Triple(0.973f, 0.980f, 0.988f),
            "secondary_day_text" to Triple(0.761f, 0.812f, 0.875f),
            "accent_cyan" to Triple(0.133f, 0.827f, 0.933f),
            "accent_emerald" to Triple(0.204f, 0.827f, 0.600f),
            "accent_amber" to Triple(0.961f, 0.620f, 0.043f),
            "accent_danger" to Triple(0.984f, 0.443f, 0.522f),
        )
        for ((name, rgb) in readouts) {
            val fgLum = relativeLuminance(rgb.first, rgb.second, rgb.third)
            val ratio = contrastRatio(fgLum, bgLum)
            assertTrue(
                "Daytime HUD readout '$name' contrast $ratio < 4.5:1 against Solar Sprint backing pill",
                ratio >= 4.5,
            )
        }

        // Active daytime button tint blended over white must also keep text >= 4.5:1.
        val activeBtnR = compositeOverWhite(0.067f * 0.72f + 1.0f * 0.22f, 0.95f)
        val activeBtnG = compositeOverWhite(0.094f * 0.72f + 0.18f * 0.22f, 0.95f)
        val activeBtnB = compositeOverWhite(0.173f * 0.72f + 0.64f * 0.22f, 0.95f)
        val activeBoostRatio = contrastRatio(
            relativeLuminance(0.973f, 0.980f, 0.988f),
            relativeLuminance(activeBtnR, activeBtnG, activeBtnB),
        )
        assertTrue(
            "Daytime active boost button contrast $activeBoostRatio < 4.5:1",
            activeBoostRatio >= 4.5,
        )
    }

    @Test
    fun allVerifiedWcagFixesMeetContrastThresholds() {
        val white = Triple(1f, 1f, 1f)
        val black = Triple(0f, 0f, 0f)
        val splashBg = Triple(0.043f, 0.063f, 0.125f) // #0B1020
        val modalCard = Triple(0.067f, 0.094f, 0.173f) // #11182C
        val surfaceElevated = Triple(0.094f, 0.133f, 0.239f) // #18223D
        val inspectorOnBg = Triple(0.06f, 0.24f, 0.34f) // alpha 0.94f
        val barTrack = Triple(0.12f, 0.16f, 0.28f) // alpha 0.92f
        val toggleOff = Triple(0.32f, 0.35f, 0.45f) // #525973
        val switchOffBorder = Triple(0.392f, 0.455f, 0.545f) // #64748B
        val switchOffThumb = Triple(0.886f, 0.910f, 0.941f) // #E2E8F0
        val borderInteractive = Triple(0.361f, 0.467f, 0.675f) // #5C77AC

        val textPrimary = Triple(0.973f, 0.980f, 0.988f) // #F8FAFC
        val textSecondary = Triple(0.580f, 0.639f, 0.722f) // #94A3B8
        val textSecondaryDay = Triple(0.761f, 0.812f, 0.875f) // #C2CFDF
        val accentCyan = Triple(0.133f, 0.827f, 0.933f) // #22D3EE
        val accentWarn = Triple(0.961f, 0.620f, 0.043f) // #F59E0B
        val accentDanger = Triple(0.984f, 0.443f, 0.522f) // #FB7185

        // 1. Garage & Track Select status hint pill (COL_MODAL_CARD @ 0.93f over white glare)
        val hintPillBg = compositeOver(modalCard, 0.93f, white)
        val hintRatioWhite = contrastRatioRgb(accentWarn, hintPillBg)
        val hintRatioDark = contrastRatioRgb(accentWarn, compositeOver(modalCard, 0.93f, splashBg))
        assertTrue("Garage/Track hint pill vs white $hintRatioWhite < 4.5", hintRatioWhite >= 4.5)
        assertTrue("Garage/Track hint pill vs dark $hintRatioDark < 4.5", hintRatioDark >= 4.5)

        // 2. Splash TAP TO SKIP minimum alpha floor (>= 0.78f -> >= 4.5:1)
        val splashState = SplashIntroState()
        var minHintAlpha = 1f
        repeat(60) {
            splashState.update(0.05f)
            minHintAlpha = minOf(minHintAlpha, splashState.hintAlpha(reducedMotion = false))
        }
        assertTrue("Splash hint alpha floor $minHintAlpha < 0.78f", minHintAlpha >= 0.78f - 1e-4f)
        val skipFg = compositeOver(textSecondary, 0.78f, splashBg)
        val skipRatio = contrastRatioRgb(skipFg, splashBg)
        assertTrue("Splash TAP TO SKIP floor contrast $skipRatio < 4.5", skipRatio >= 4.5)

        // 3. Low-time HUD timer (peak card 0.34, 0.04, 0.08 @ 0.94f + primary numerals + danger border)
        val lowTimePeak = Triple(0.34f, 0.04f, 0.08f)
        val lowTimeOverWhite = compositeOver(lowTimePeak, 0.94f, white)
        val lowTimeOverBlack = compositeOver(lowTimePeak, 0.94f, black)
        assertTrue("Low-time numerals vs white ${contrastRatioRgb(textPrimary, lowTimeOverWhite)} < 4.5", contrastRatioRgb(textPrimary, lowTimeOverWhite) >= 4.5)
        assertTrue("Low-time numerals vs black ${contrastRatioRgb(textPrimary, lowTimeOverBlack)} < 4.5", contrastRatioRgb(textPrimary, lowTimeOverBlack) >= 4.5)
        assertTrue("Low-time border vs peak card ${contrastRatioRgb(accentDanger, lowTimeOverWhite)} < 3.0", contrastRatioRgb(accentDanger, lowTimeOverWhite) >= 3.0)

        // 4. Title lockup subtitle (night @ 0.86f over white glare)
        val lockupNightOverWhite = compositeOver(splashBg, 0.86f, white)
        assertTrue("Title lockup subtitle night ${contrastRatioRgb(accentCyan, lockupNightOverWhite)} < 4.5", contrastRatioRgb(accentCyan, lockupNightOverWhite) >= 4.5)

        // 5. Garage selected-locked item text (COL_TEXT_SECONDARY_DAY on COL_INSPECTOR_ON_BG)
        val garageSelRatioOpaque = contrastRatioRgb(textSecondaryDay, inspectorOnBg)
        val garageSelNested = compositeOver(inspectorOnBg, 0.94f, compositeOver(modalCard, 0.92f, white))
        val garageSelRatioNested = contrastRatioRgb(textSecondaryDay, garageSelNested)
        assertTrue("Garage selected-locked text opaque $garageSelRatioOpaque < 4.5", garageSelRatioOpaque >= 4.5)
        assertTrue("Garage selected-locked text nested $garageSelRatioNested < 4.5", garageSelRatioNested >= 4.5)

        // 6. Settings OFF switch border (#64748B vs #18223D) & OFF thumb (#E2E8F0 vs #525973)
        assertTrue("OFF switch border ${contrastRatioRgb(switchOffBorder, surfaceElevated)} < 3.0", contrastRatioRgb(switchOffBorder, surfaceElevated) >= 3.0)
        assertTrue("OFF switch thumb ${contrastRatioRgb(switchOffThumb, toggleOff)} < 3.0", contrastRatioRgb(switchOffThumb, toggleOff) >= 3.0)

        // 7 & 8. Interactive border #5C77AC across modal, elevated, day surface, and nested bar tracks
        val daySurfaceOverWhite = compositeOver(modalCard, 0.92f, white)
        val barNestedDay = compositeOver(barTrack, 0.92f, daySurfaceOverWhite)
        val barNestedElevated = compositeOver(barTrack, 0.92f, surfaceElevated)
        assertTrue("Interactive border vs modal ${contrastRatioRgb(borderInteractive, modalCard)} < 3.0", contrastRatioRgb(borderInteractive, modalCard) >= 3.0)
        assertTrue("Interactive border vs elevated ${contrastRatioRgb(borderInteractive, surfaceElevated)} < 3.0", contrastRatioRgb(borderInteractive, surfaceElevated) >= 3.0)
        assertTrue("Interactive border vs day surface ${contrastRatioRgb(borderInteractive, daySurfaceOverWhite)} < 3.0", contrastRatioRgb(borderInteractive, daySurfaceOverWhite) >= 3.0)
        assertTrue("Interactive border vs day bar track ${contrastRatioRgb(borderInteractive, barNestedDay)} < 3.0", contrastRatioRgb(borderInteractive, barNestedDay) >= 3.0)
        assertTrue("Interactive border vs elevated bar track ${contrastRatioRgb(borderInteractive, barNestedElevated)} < 3.0", contrastRatioRgb(borderInteractive, barNestedElevated) >= 3.0)

        // 9. Title RADIO: OFF (0.76f) and playing HUD radioButton OFF (0.80f) night glare
        val titleRadioOffNight = compositeOver(modalCard, 0.76f, white)
        val hudRadioOffNight = compositeOver(modalCard, 0.80f, white)
        assertTrue("Title RADIO OFF night glare ${contrastRatioRgb(textSecondaryDay, titleRadioOffNight)} < 4.5", contrastRatioRgb(textSecondaryDay, titleRadioOffNight) >= 4.5)
        assertTrue("HUD RADIO OFF night glare ${contrastRatioRgb(textSecondaryDay, hudRadioOffNight)} < 4.5", contrastRatioRgb(textSecondaryDay, hudRadioOffNight) >= 4.5)
    }

    @Test
    fun pixel10MultiBarMatrixAndCompactCrossViewportLayoutsStaySafe() {
        val matrix = listOf(
            "pixel10_cutout_L120_B72" to HudViewportMetrics.compute(2424, 1080, SafeAreaInsets(leftPx = 120, bottomPx = 72)),
            "pixel10_transient_T72_B72" to HudViewportMetrics.compute(2424, 1080, SafeAreaInsets(topPx = 72, bottomPx = 72)),
            "pixel10_3btn_T96_B96" to HudViewportMetrics.compute(2424, 1080, SafeAreaInsets(topPx = 96, bottomPx = 96)),
            "pixel10_synthetic_safeH580" to HudViewportMetrics.compute(2424, 1080, SafeAreaInsets(leftPx = 120, topPx = 105, rightPx = 0, bottomPx = 105)),
            "1280x720_bars_T48_B48" to HudViewportMetrics.compute(1280, 720, SafeAreaInsets(topPx = 48, bottomPx = 48)),
        )

        for ((name, metrics) in matrix) {
            val layout = NeonApexUiControls.computeLayout(metrics, showDebugChrome = true)

            // Every screen group stays inside safeBounds with >= 48 touch targets and >= 8 gap
            for (spec in layout.allRegistrySpecs()) {
                assertTrue("[$name] ${spec.id} ${spec.rect} escapes ${layout.safeBounds}", spec.rect.isInside(layout.safeBounds))
                assertTrue("[$name] ${spec.id} width ${spec.rect.width} < ${spec.minSize}", spec.rect.width >= spec.minSize)
                assertTrue("[$name] ${spec.id} height ${spec.rect.height} < ${spec.minSize}", spec.rect.height >= spec.minSize)
            }

            // Compact 2-column inspector activates on all constrained heights and never overlaps timerCard or pads
            assertTrue("[$name] expected 2-column compact inspector", layout.inspectorCompact)
            assertEquals("[$name] 2-col row 0 shares Y", layout.pillarRows[0].y, layout.pillarRows[1].y, 0.01f)
            assertTrue("[$name] inspector overlaps timerCard", !layout.inspectorPanel.overlaps(layout.timerCard))
            assertTrue(
                "[$name] inspector gap to timerCard ${layout.inspectorPanel.edgeGapTo(layout.timerCard)} < 8",
                layout.inspectorPanel.edgeGapTo(layout.timerCard) >= NeonApexUiControls.MIN_CONTROL_GAP - 0.01f,
            )
            for (topSpec in layout.hudTopRightSpecs()) {
                assertTrue(
                    "[$name] inspector gap to ${topSpec.id} < 8",
                    layout.inspectorPanel.edgeGapTo(topSpec.rect) >= NeonApexUiControls.MIN_CONTROL_GAP - 0.01f,
                )
            }
            for (padSpec in layout.hudBottomPadSpecs()) {
                assertTrue(
                    "[$name] inspector gap to ${padSpec.id} < 8",
                    layout.inspectorPanel.edgeGapTo(padSpec.rect) >= NeonApexUiControls.MIN_CONTROL_GAP - 0.01f,
                )
            }

            // Garage retains >= 20f clearance between row 6 (index 5) and Equip CTA
            val garageGap = layout.garageItemRows.last().y - layout.btnGarageEquip.top
            assertTrue("[$name] garage clearance $garageGap < 20f", garageGap >= 20f - 0.01f)

            // Settings compact mode keeps all cards strictly inside safeBounds
            if (metrics.safeHeight < 660f) {
                assertTrue("[$name] expected settingsCompact when safeH=${metrics.safeHeight}", layout.settingsCompact)
            }
            assertTrue("[$name] settingsControlsCard escapes safeBounds", layout.settingsControlsCard.isInside(layout.safeBounds))
            assertTrue("[$name] settingsDataCard escapes safeBounds", layout.settingsDataCard.isInside(layout.safeBounds))

            // Track Select retains >= 8f gap to mode tabs and bottom Play CTA
            for (card in layout.trackCards) {
                for (tab in layout.trackModeTabs) {
                    assertTrue(
                        "[$name] track card gap to mode tab ${card.edgeGapTo(tab)} < 8",
                        card.edgeGapTo(tab) >= NeonApexUiControls.MIN_CONTROL_GAP - 0.01f,
                    )
                }
                assertTrue(
                    "[$name] track card gap to Play CTA ${card.edgeGapTo(layout.btnTrackPlay)} < 8",
                    card.edgeGapTo(layout.btnTrackPlay) >= NeonApexUiControls.MIN_CONTROL_GAP - 0.01f,
                )
            }
        }
    }

    @Test
    fun swapControlsSwapsInboardPedalsUnderEdgeSteerWithoutFlippingEdges() {
        val metrics = HudViewportMetrics.compute(2424, 1080, SafeAreaInsets(leftPx = 120, bottomPx = 72))
        val normal = NeonApexUiControls.computeLayout(metrics, controlLayout = ControlLayout.EDGE_STEER, swapControls = false)
        val swapped = NeonApexUiControls.computeLayout(metrics, controlLayout = ControlLayout.EDGE_STEER, swapControls = true)

        // Split-edge steering sits flush on left and right safe edges and keeps >= 55% open center road
        assertEquals(metrics.safeLeft, normal.btnLeft.x, 0.01f)
        assertEquals(metrics.safeRight, normal.btnRight.right, 0.01f)
        val centerGapNormal = normal.btnRight.x - normal.btnLeft.right
        assertTrue(
            "Expected >= 55% open center highway on Pixel_10, got ${centerGapNormal / metrics.safeWidth}",
            centerGapNormal / metrics.safeWidth >= 0.55f,
        )

        // Normal: Brake inboard-left (smaller/quieter with 24 gap), Boost inboard-right (primary with 12 gap)
        assertTrue("Normal EDGE_STEER brake sits left of center", normal.btnBrake.centerX < normal.safeBounds.centerX)
        assertTrue("Normal EDGE_STEER boost sits right of center", normal.btnBoost.centerX > normal.safeBounds.centerX)
        assertEquals(NeonApexUiControls.EDGE_BRAKE_GAP, normal.btnBrake.x - normal.btnLeft.right, 0.01f)
        assertEquals(NeonApexUiControls.EDGE_BOOST_GAP, normal.btnRight.x - normal.btnBoost.right, 0.01f)
        assertTrue("EDGE_STEER btnBrake width must be smaller than btnBoost", normal.btnBrake.width < normal.btnBoost.width)
        assertTrue("EDGE_STEER btnBrake height must be smaller than btnBoost", normal.btnBrake.height < normal.btnBoost.height)
        assertTrue("btnBrake must stay >= 48", normal.btnBrake.width >= 48f && normal.btnBrake.height >= 48f)

        // Swapped: Left/Right screen edges NEVER invert; only inboard Brake/Boost trade sides (keeping 24 gap on Brake)
        assertEquals(normal.btnLeft, swapped.btnLeft)
        assertEquals(normal.btnRight, swapped.btnRight)
        assertTrue("Swapped EDGE_STEER boost sits left of center", swapped.btnBoost.centerX < swapped.safeBounds.centerX)
        assertTrue("Swapped EDGE_STEER brake sits right of center", swapped.btnBrake.centerX > swapped.safeBounds.centerX)
        assertEquals(NeonApexUiControls.EDGE_BOOST_GAP, swapped.btnBoost.x - swapped.btnLeft.right, 0.01f)
        assertEquals(NeonApexUiControls.EDGE_BRAKE_GAP, swapped.btnRight.x - swapped.btnBrake.right, 0.01f)

        // Verify swapped EDGE_STEER keeps >= 8 gap and stays inside safeBounds across viewports
        for ((name, vp) in testViewports) {
            val l = NeonApexUiControls.computeLayout(vp, showDebugChrome = true, controlLayout = ControlLayout.EDGE_STEER, swapControls = true)
            val pads = l.hudBottomPadSpecs()
            for (p in pads) {
                assertTrue("[$name] ${p.id} escapes safeBounds", p.rect.isInside(l.safeBounds))
                assertTrue("[$name] inspector gap to ${p.id} < 8", l.inspectorPanel.edgeGapTo(p.rect) >= NeonApexUiControls.MIN_CONTROL_GAP - 0.01f)
            }
            for (i in pads.indices) {
                for (j in i + 1 until pads.size) {
                    assertFalse("[$name] ${pads[i].id} overlaps ${pads[j].id}", pads[i].rect.overlaps(pads[j].rect))
                    assertTrue("[$name] gap ${pads[i].id}-${pads[j].id} < 8", pads[i].rect.edgeGapTo(pads[j].rect) >= NeonApexUiControls.MIN_CONTROL_GAP - 0.01f)
                }
            }
        }

        // Split-edge steering hit zones (including outer bezel forgiveness)
        val safeB = metrics.safeBottom
        val safeH = metrics.safeHeight
        val midY = safeB + safeH * 0.25f
        assertEquals(-1f, SteerInputMapper.mapEdgeTouchSteer(0f, midY, safeB, safeH, normal.btnLeft.right, normal.btnRight.x), 0f)
        assertEquals(-1f, SteerInputMapper.mapEdgeTouchSteer(normal.btnLeft.centerX, midY, safeB, safeH, normal.btnLeft.right, normal.btnRight.x), 0f)
        assertEquals(0f, SteerInputMapper.mapEdgeTouchSteer(metrics.safeCenterX, midY, safeB, safeH, normal.btnLeft.right, normal.btnRight.x), 0f)
        assertEquals(1f, SteerInputMapper.mapEdgeTouchSteer(normal.btnRight.centerX, midY, safeB, safeH, normal.btnLeft.right, normal.btnRight.x), 0f)
        assertEquals(1f, SteerInputMapper.mapEdgeTouchSteer(metrics.worldWidth, midY, safeB, safeH, normal.btnLeft.right, normal.btnRight.x), 0f)
        assertEquals(0f, SteerInputMapper.mapEdgeTouchSteer(normal.btnLeft.centerX, safeB + safeH * 0.70f, safeB, safeH, normal.btnLeft.right, normal.btnRight.x), 0f)

        // Legacy fallback touch-zone steering symmetry still verified for DRAG_SLIDER safety
        val safeL = metrics.safeLeft
        val safeR = metrics.safeRight
        val safeW = metrics.safeWidth
        assertEquals(-1f, SteerInputMapper.mapFallbackTouchSteer(safeL + safeW * 0.10f, midY, safeL, safeR, safeB, safeH, swapControls = false), 0f)
        assertEquals(1f, SteerInputMapper.mapFallbackTouchSteer(safeL + safeW * 0.33f, midY, safeL, safeR, safeB, safeH, swapControls = false), 0f)
        assertEquals(0f, SteerInputMapper.mapFallbackTouchSteer(safeL + safeW * 0.70f, midY, safeL, safeR, safeB, safeH, swapControls = false), 0f)
        assertEquals(-1f, SteerInputMapper.mapFallbackTouchSteer(safeR - safeW * 0.33f, midY, safeL, safeR, safeB, safeH, swapControls = true), 0f)
        assertEquals(1f, SteerInputMapper.mapFallbackTouchSteer(safeR - safeW * 0.10f, midY, safeL, safeR, safeB, safeH, swapControls = true), 0f)
        assertEquals(0f, SteerInputMapper.mapFallbackTouchSteer(safeL + safeW * 0.10f, midY, safeL, safeR, safeB, safeH, swapControls = true), 0f)
    }

    @Test
    fun edgeSteerGuideChevronMeetsUiContrastOverNightAndDaytimeSurfaces() {
        val white = Triple(1f, 1f, 1f)
        val nightBg = Triple(0.043f, 0.063f, 0.125f) // #0B1020
        val textPrimary = Triple(0.973f, 0.980f, 0.988f) // #F8FAFC
        val accentCyan = Triple(0.133f, 0.827f, 0.933f) // #22D3EE
        val gAlpha = EdgeSteerGuideState.INITIAL_ALPHA

        // Night track backing composite (0.34 * 0.42 = 0.143 fill over dark highway)
        val nightBacking = compositeOver(nightBg, gAlpha * 0.42f, nightBg)
        val nightChev = compositeOver(textPrimary, (gAlpha * 1.75f).coerceAtMost(0.78f), nightBacking)
        assertTrue(
            "Night edge steer chevron contrast ${contrastRatioRgb(nightChev, nightBacking)} < 3.0",
            contrastRatioRgb(nightChev, nightBacking) >= 3.0,
        )

        // Bright daytime Solar Sprint backing composite (0.34 * 2.15 = 0.731 dark navy over white sky)
        val dayBacking = compositeOver(nightBg, (gAlpha * 2.15f).coerceAtMost(0.76f), white)
        val dayChev = compositeOver(textPrimary, (gAlpha * 2.8f).coerceAtMost(0.95f), dayBacking)
        val dayRail = compositeOver(accentCyan, (gAlpha * 2.8f).coerceAtMost(0.95f), dayBacking)
        assertTrue(
            "Daytime edge steer chevron contrast ${contrastRatioRgb(dayChev, dayBacking)} < 3.0",
            contrastRatioRgb(dayChev, dayBacking) >= 3.0,
        )
        assertTrue(
            "Daytime edge steer rail contrast ${contrastRatioRgb(dayRail, dayBacking)} < 3.0",
            contrastRatioRgb(dayRail, dayBacking) >= 3.0,
        )
    }

    @Test
    fun edgeSteerBrakeIsSmallerWith24UnitGapAcrossViewportsIncludingSyntheticSafeH580() {
        val matrix = listOf(
            "1280x720_no_insets" to HudViewportMetrics.compute(1280, 720, SafeAreaInsets.ZERO),
            "pixel10_cutout_L120_B72" to HudViewportMetrics.compute(2424, 1080, SafeAreaInsets(leftPx = 120, bottomPx = 72)),
            "pixel10_synthetic_safeH580" to HudViewportMetrics.compute(2424, 1080, SafeAreaInsets(leftPx = 120, topPx = 105, rightPx = 0, bottomPx = 105)),
        )
        for ((name, vp) in matrix) {
            for (swap in listOf(false, true)) {
                val l = NeonApexUiControls.computeLayout(
                    vp,
                    showDebugChrome = true,
                    controlLayout = ControlLayout.EDGE_STEER,
                    swapControls = swap,
                )
                assertEquals("[$name swap=$swap] btnBrake width", NeonApexUiControls.EDGE_BRAKE_W, l.btnBrake.width, 0.01f)
                assertEquals("[$name swap=$swap] btnBrake height", NeonApexUiControls.EDGE_BRAKE_H, l.btnBrake.height, 0.01f)
                assertTrue("[$name swap=$swap] btnBrake >= 48", l.btnBrake.width >= 48f && l.btnBrake.height >= 48f)
                assertTrue("[$name swap=$swap] btnBrake smaller than btnBoost", l.btnBrake.width < l.btnBoost.width && l.btnBrake.height < l.btnBoost.height)
                val adjacentEdgeGap = if (swap) {
                    l.btnRight.x - l.btnBrake.right
                } else {
                    l.btnBrake.x - l.btnLeft.right
                }
                assertEquals("[$name swap=$swap] btnBrake gap to adjacent edge zone", 24f, adjacentEdgeGap, 0.01f)

                val pads = l.hudBottomPadSpecs()
                for (p in pads) {
                    assertTrue("[$name swap=$swap] ${p.id} escapes safeBounds", p.rect.isInside(l.safeBounds))
                    assertFalse("[$name swap=$swap] ${p.id} overlaps inspectorPanel", p.rect.overlaps(l.inspectorPanel))
                    assertTrue(
                        "[$name swap=$swap] inspector gap to ${p.id} < 8",
                        l.inspectorPanel.edgeGapTo(p.rect) >= NeonApexUiControls.MIN_CONTROL_GAP - 0.01f,
                    )
                }
                for (i in pads.indices) {
                    for (j in i + 1 until pads.size) {
                        assertFalse("[$name swap=$swap] ${pads[i].id} overlaps ${pads[j].id}", pads[i].rect.overlaps(pads[j].rect))
                    }
                }
            }
        }
    }

    @Test
    fun edgeSteerPolishColorsMeetWcagUiContrastOnNightAndDay() {
        val white = Triple(1f, 1f, 1f)
        val nightRoad = Triple(0.043f, 0.063f, 0.125f)
        val surface = Triple(0.067f, 0.094f, 0.173f)
        val barTrack = Triple(0.12f, 0.16f, 0.28f)
        val borderInteractive = Triple(0.361f, 0.467f, 0.675f)
        val nitroAccent = Triple(1.0f, 0.18f, 0.64f)

        // Quiet btnBrake border & icon on night (0.60f) and daytime Solar Sprint white glare (0.88f)
        val brakeBgNight = compositeOver(surface, 0.60f, nightRoad)
        val brakeBgDay = compositeOver(surface, 0.88f, white)
        val brakeQuietBorder = Triple(0.78f, 0.44f, 0.30f)
        val brakeQuietIcon = Triple(0.86f, 0.58f, 0.42f)
        assertTrue("Quiet brake border night >= 3.0", contrastRatioRgb(brakeQuietBorder, brakeBgNight) >= 3.0)
        assertTrue("Quiet brake border day >= 3.0", contrastRatioRgb(brakeQuietBorder, brakeBgDay) >= 3.0)
        assertTrue("Quiet brake icon night >= 3.0", contrastRatioRgb(brakeQuietIcon, brakeBgNight) >= 3.0)
        assertTrue("Quiet brake icon day >= 3.0", contrastRatioRgb(brakeQuietIcon, brakeBgDay) >= 3.0)

        // Boost Nitro meter track border + fills (active / ready / drift / slip / low)
        val boostBgNight = compositeOver(surface, 0.76f, nightRoad)
        val boostBgDay = compositeOver(surface, 0.92f, white)
        val trackNight = compositeOver(barTrack, 0.92f, boostBgNight)
        val trackDay = compositeOver(barTrack, 0.92f, boostBgDay)
        val boostActNight = compositeOver(Triple(nitroAccent.first * 0.36f, nitroAccent.second * 0.36f, nitroAccent.third * 0.36f), 0.86f, nightRoad)
        val boostActDayBase = Triple(surface.first * 0.72f + nitroAccent.first * 0.22f, surface.second * 0.72f + nitroAccent.second * 0.22f, surface.third * 0.72f + nitroAccent.third * 0.22f)
        val boostActDay = compositeOver(boostActDayBase, 0.95f, white)
        val trackActNight = compositeOver(barTrack, 0.92f, boostActNight)
        val trackActDay = compositeOver(barTrack, 0.92f, boostActDay)

        assertTrue("Boost meter track border night >= 3.0", contrastRatioRgb(borderInteractive, trackNight) >= 3.0)
        assertTrue("Boost meter track border day >= 3.0", contrastRatioRgb(borderInteractive, trackDay) >= 3.0)
        assertTrue("Boost meter active fill night >= 3.0", contrastRatioRgb(Triple(1.0f, 0.56f, 0.88f), trackActNight) >= 3.0)
        assertTrue("Boost meter active fill day >= 3.0", contrastRatioRgb(Triple(1.0f, 0.56f, 0.88f), trackActDay) >= 3.0)
        assertTrue("Boost meter ready fill night >= 3.0", contrastRatioRgb(Triple(0.133f, 0.827f, 0.933f), trackNight) >= 3.0)
        assertTrue("Boost meter ready fill day >= 3.0", contrastRatioRgb(Triple(0.133f, 0.827f, 0.933f), trackDay) >= 3.0)
        assertTrue("Boost meter low fill night >= 3.0", contrastRatioRgb(Triple(0.48f, 0.57f, 0.68f), trackNight) >= 3.0)
        assertTrue("Boost meter low fill day >= 3.0", contrastRatioRgb(Triple(0.48f, 0.57f, 0.68f), trackDay) >= 3.0)

        // Start-light Boost outer ring over night road and daytime dark halo backing
        val haloBg = Triple(0.039f, 0.055f, 0.106f) // COL_LIGHT_HOUSING
        assertTrue("Amber start ring vs night >= 3.0", contrastRatioRgb(Triple(0.98f, 0.69f, 0.08f), nightRoad) >= 3.0)
        assertTrue("Amber start ring vs daytime halo >= 3.0", contrastRatioRgb(Triple(0.98f, 0.69f, 0.08f), haloBg) >= 3.0)
        assertTrue("Green start ring vs night >= 3.0", contrastRatioRgb(Triple(0.08f, 0.89f, 0.56f), nightRoad) >= 3.0)
        assertTrue("Green start ring vs daytime halo >= 3.0", contrastRatioRgb(Triple(0.08f, 0.89f, 0.56f), haloBg) >= 3.0)
    }

    private fun compositeOver(fg: Triple<Float, Float, Float>, alpha: Float, bg: Triple<Float, Float, Float>): Triple<Float, Float, Float> =
        Triple(
            fg.first * alpha + bg.first * (1f - alpha),
            fg.second * alpha + bg.second * (1f - alpha),
            fg.third * alpha + bg.third * (1f - alpha),
        )

    private fun contrastRatioRgb(fg: Triple<Float, Float, Float>, bg: Triple<Float, Float, Float>): Double =
        contrastRatio(
            relativeLuminance(fg.first, fg.second, fg.third),
            relativeLuminance(bg.first, bg.second, bg.third),
        )

    private fun compositeOverWhite(fg: Float, alpha: Float): Float = fg * alpha + 1.0f * (1.0f - alpha)

    private fun srgbToLinear(c: Float): Double {
        val v = c.toDouble().coerceIn(0.0, 1.0)
        return if (v <= 0.04045) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
    }

    private fun relativeLuminance(r: Float, g: Float, b: Float): Double =
        0.2126 * srgbToLinear(r) + 0.7152 * srgbToLinear(g) + 0.0722 * srgbToLinear(b)

    private fun contrastRatio(l1: Double, l2: Double): Double {
        val bright = maxOf(l1, l2)
        val dark = minOf(l1, l2)
        return (bright + 0.05) / (dark + 0.05)
    }
}
