package com.happypuppy.neonapex.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeSteerGuideStateTest {

    @Test
    fun firstRunStartsSemiTransparentAndFadesOnlyAfterLeftAndRightSteers() {
        val state = EdgeSteerGuideState(initialSeen = false)
        assertFalse(state.active)
        assertEquals(0f, state.guideAlpha, 0f)

        state.onEnterPlaying(isNewRace = true)
        assertTrue(state.active)
        assertFalse(state.fading)
        assertEquals(EdgeSteerGuideState.INITIAL_ALPHA, state.guideAlpha, 1e-4f)
        assertTrue("Initial alpha should be semi-transparent (< 0.5)", state.guideAlpha in 0.1f..0.49f)

        // Two left-only taps do not trigger fade even after MIN_LEARN_SEC
        state.update(0.05f, leftHeld = true, rightHeld = false, reducedMotion = false)
        state.update(0.05f, leftHeld = false, rightHeld = false, reducedMotion = false)
        state.update(0.05f, leftHeld = true, rightHeld = false, reducedMotion = false)
        state.update(0.05f, leftHeld = false, rightHeld = false, reducedMotion = false)
        repeat(60) {
            state.update(0.05f, leftHeld = false, rightHeld = false, reducedMotion = false)
        }
        assertEquals(2, state.leftPressCount)
        assertEquals(0, state.rightPressCount)
        assertFalse("Left-only steering must not fade out the guide", state.fading)
        assertEquals(EdgeSteerGuideState.INITIAL_ALPHA, state.guideAlpha, 1e-4f)

        // Completing two right taps now triggers smooth fade-out
        state.update(0.05f, leftHeld = false, rightHeld = true, reducedMotion = false)
        state.update(0.05f, leftHeld = false, rightHeld = false, reducedMotion = false)
        state.update(0.05f, leftHeld = false, rightHeld = true, reducedMotion = false)
        state.update(0.05f, leftHeld = false, rightHeld = false, reducedMotion = false)
        assertEquals(2, state.rightPressCount)
        assertTrue("Left + Right steering after MIN_LEARN_SEC must start fading", state.fading)
        assertTrue(state.seen)

        val midFadeAlpha = state.guideAlpha
        assertTrue("Mid-fade alpha should be strictly between 0 and INITIAL_ALPHA", midFadeAlpha > 0f && midFadeAlpha < EdgeSteerGuideState.INITIAL_ALPHA)

        // Advance past FADE_DURATION_SEC -> reaches 0f and deactivates
        repeat(30) {
            state.update(0.05f, leftHeld = false, rightHeld = false, reducedMotion = false)
        }
        assertFalse(state.active)
        assertFalse(state.fading)
        assertEquals(0f, state.guideAlpha, 0f)

        // Active rim glow remains responsive even after idle guide hits 0f
        assertTrue(state.pressedGlowAlpha(held = true, reducedMotion = false) > 0f)
        assertEquals(0f, state.pressedGlowAlpha(held = false, reducedMotion = false), 0f)
    }

    @Test
    fun timeoutAndSustainedHoldsTriggerFadeAndReducedMotionStepsCrisply() {
        // Timeout path on normal motion fades smoothly
        val timeoutState = EdgeSteerGuideState(initialSeen = false)
        timeoutState.onEnterPlaying(isNewRace = true)
        val stepsToTimeout = (EdgeSteerGuideState.TIMEOUT_SEC / 0.05f).toInt() + 1
        repeat(stepsToTimeout) {
            timeoutState.update(0.05f, leftHeld = false, rightHeld = false, reducedMotion = false)
        }
        assertTrue("Should be fading after timeout", timeoutState.fading)
        assertTrue(timeoutState.seen)

        // Reduced motion steps directly to 0f with zero slow fade
        val rmState = EdgeSteerGuideState(initialSeen = false)
        rmState.onEnterPlaying(isNewRace = true)
        repeat(stepsToTimeout) {
            rmState.update(0.05f, leftHeld = false, rightHeld = false, reducedMotion = true)
        }
        assertFalse("Reduced motion must skip fade transition", rmState.fading)
        assertFalse(rmState.active)
        assertEquals(0f, rmState.guideAlpha, 0f)
        assertTrue(rmState.seen)

        // Sustained holds on left & right (even single press each) also count as learned
        val holdState = EdgeSteerGuideState(initialSeen = false)
        holdState.onEnterPlaying(isNewRace = true)
        repeat(10) { holdState.update(0.05f, leftHeld = true, rightHeld = false, reducedMotion = false) }
        repeat(10) { holdState.update(0.05f, leftHeld = false, rightHeld = true, reducedMotion = false) }
        repeat(45) { holdState.update(0.05f, leftHeld = false, rightHeld = false, reducedMotion = false) }
        assertTrue("Sustained left+right holds must trigger fade-out", holdState.fading || !holdState.active)
    }

    @Test
    fun newSessionReminderShowsOnceThenStaysHiddenUntilHelpOrReset() {
        // Returning player on a new app launch gets one brief reminder
        val returning = EdgeSteerGuideState(initialSeen = true)
        returning.onEnterPlaying(isNewRace = true)
        assertTrue(returning.active)
        assertEquals(EdgeSteerGuideState.SESSION_REMINDER_ALPHA, returning.guideAlpha, 1e-4f)

        // Complete brief reminder via left+right tap past MIN_REMINDER_LEARN_SEC
        returning.update(0.05f, leftHeld = true, rightHeld = false, reducedMotion = true)
        repeat(24) { returning.update(0.05f, leftHeld = false, rightHeld = false, reducedMotion = true) }
        returning.update(0.05f, leftHeld = false, rightHeld = true, reducedMotion = true)
        assertFalse(returning.active)
        assertEquals(0f, returning.guideAlpha, 0f)

        // Subsequent retry / new race in same session stays hidden
        returning.onEnterPlaying(isNewRace = true)
        assertFalse("Same-session retry should keep guides invisible", returning.active)
        assertEquals(0f, returning.guideAlpha, 0f)

        // PAUSED -> HELP / CONTROLS re-opens full guide and waits for timeout (not early taps)
        returning.reopenFromHelp()
        assertTrue(returning.active)
        assertEquals(EdgeSteerGuideState.INITIAL_ALPHA, returning.guideAlpha, 1e-4f)
        repeat(4) {
            returning.update(0.05f, leftHeld = true, rightHeld = false, reducedMotion = false)
            returning.update(0.05f, leftHeld = false, rightHeld = true, reducedMotion = false)
        }
        repeat(60) {
            returning.update(0.05f, leftHeld = false, rightHeld = false, reducedMotion = false)
        }
        assertFalse("Help reopen stays visible past min learn window until timeout", returning.fading)
        assertEquals(EdgeSteerGuideState.INITIAL_ALPHA, returning.guideAlpha, 1e-4f)

        // Resume from pause while active keeps guide visible without resetting counters
        returning.onEnterPlaying(isNewRace = false)
        assertTrue(returning.active)
        assertTrue(returning.elapsedSec > 3.0f)

        // Reset progress clears seen flag and restores full first-run onboarding
        returning.dismissImmediate()
        returning.markSeen(false)
        returning.onEnterPlaying(isNewRace = true)
        assertTrue(returning.active)
        assertEquals(EdgeSteerGuideState.INITIAL_ALPHA, returning.guideAlpha, 1e-4f)
    }
}
