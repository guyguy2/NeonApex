package com.happypuppy.neonapex.ui

import com.happypuppy.neonapex.sim.ControlLayout
import com.happypuppy.neonapex.sim.EndlessRecord
import com.happypuppy.neonapex.sim.GamePhase
import com.happypuppy.neonapex.sim.GarageSave
import com.happypuppy.neonapex.sim.HudViewportMetrics
import com.happypuppy.neonapex.sim.LevelDefinition
import com.happypuppy.neonapex.sim.Levels
import com.happypuppy.neonapex.sim.SaveData
import com.happypuppy.neonapex.sim.TrackUnlockRules
import com.happypuppy.neonapex.sim.Tuning
import kotlin.math.max

/**
 * HappyPuppyApps 3-tier UI control clarity classification.
 * Pure Kotlin (zero android.* or com.badlogic.gdx.* imports) for JVM verification.
 */
enum class ControlTier {
    /** Universal utility, navigation, directional, and modal close controls (drawn vector glyphs). */
    ICON_ONLY,

    /** Domain-specific commands or selectors pairing a vector icon with a concise 1-2 word label. */
    ICON_AND_LABEL,

    /** Primary flow CTAs, secondary text actions, and multi-word toggles. */
    TEXT_CTA,
}

enum class ControlGroup {
    TITLE_SCREEN,
    HUD_TOP_LEFT,
    HUD_TOP_RIGHT,
    HUD_BOTTOM_PADS,
    HUD_INSPECTOR,
    MODAL_PAUSE,
    MODAL_RESULTS_CLEAR,
    MODAL_RESULTS_TIME_UP,
    MODAL_SETTINGS,
    MODAL_RESET_CONFIRM,
    SCREEN_ABOUT,
    MODAL_LICENSE,
    SCREEN_TRACK_SELECT,
    SCREEN_GARAGE,
    ONBOARDING,
}

data class UiRect(
    val x: Float = 0f,
    val y: Float = 0f,
    val width: Float = 0f,
    val height: Float = 0f,
) {
    val right: Float get() = x + width
    val top: Float get() = y + height
    val centerX: Float get() = x + width * 0.5f
    val centerY: Float get() = y + height * 0.5f

    fun contains(px: Float, py: Float): Boolean =
        px >= x && px <= right && py >= y && py <= top

    fun overlaps(other: UiRect): Boolean =
        x < other.right && right > other.x && y < other.top && top > other.y

    /**
     * Shortest axis-aligned gap between two non-overlapping rectangles.
     * Returns a negative value when they overlap.
     */
    fun edgeGapTo(other: UiRect): Float {
        val dx = max(other.x - right, x - other.right)
        val dy = max(other.y - top, y - other.top)
        return max(dx, dy)
    }

    fun isInside(bounds: UiRect): Boolean =
        x >= bounds.x - EPS && y >= bounds.y - EPS && right <= bounds.right + EPS && top <= bounds.top + EPS

    companion object {
        private const val EPS = 0.01f
    }
}

data class UiControlSpec(
    val id: String,
    val group: ControlGroup,
    val tier: ControlTier,
    val contentDescription: String,
    val rect: UiRect,
    val label: String = "",
    val minSize: Float = NeonApexUiControls.MIN_TOUCH_TARGET,
)

data class HudLayout(
    val safeBounds: UiRect,
    // Title / attract-mode screen controls
    val titleRadio: UiRect,
    val titleMute: UiRect,
    val titleGarage: UiRect,
    val titleSettings: UiRect,
    val titleAbout: UiRect,
    val titlePlay: UiRect,
    val titleTracks: UiRect,
    val titleModes: UiRect,
    val speedCard: UiRect,
    val statusPill: UiRect,
    val timerCard: UiRect,
    val comboChip: UiRect,
    val bannerCard: UiRect,
    val radioButton: UiRect,
    // Top-right utility buttons
    val btnPause: UiRect,
    val btnCamera: UiRect,
    val btnMute: UiRect,
    val btnInspector: UiRect,
    val btnAutopilot: UiRect,
    val btnTimeOfDay: UiRect,
    // Bottom driving controls
    val btnLeft: UiRect,
    val btnRight: UiRect,
    val dragSlider: UiRect,
    val btnBrake: UiRect,
    val btnBoost: UiRect,
    // Collapsible 6-pillar pipeline inspector
    val inspectorPanel: UiRect,
    val pillarRows: List<UiRect>,
    val lutRow: UiRect,
    // Pause modal
    val pauseCard: UiRect,
    val btnPauseHelp: UiRect,
    val btnPauseRadio: UiRect,
    val btnPauseResume: UiRect,
    val btnPauseRestart: UiRect,
    val btnPauseSettings: UiRect,
    val btnPauseTracks: UiRect,
    val btnPauseHome: UiRect,
    // Results modals (LEVEL_CLEAR & TIME_UP)
    val clearCard: UiRect,
    val btnClearNext: UiRect,
    val btnClearRetry: UiRect,
    val btnClearTracks: UiRect,
    val timeUpCard: UiRect,
    val btnTimeUpRetry: UiRect,
    val btnTimeUpTracks: UiRect,
    // Full Dark Arcade Settings Screen (Option A grouped cards)
    val settingsCard: UiRect,
    val settingsAudioCard: UiRect,
    val settingsControlsCard: UiRect,
    val settingsGraphicsCard: UiRect,
    val settingsDataCard: UiRect,
    val btnSettingsClose: UiRect,
    val btnSettingsHelp: UiRect,
    // Audio rows
    val btnSettingsMute: UiRect,
    val settingsMusicRow: UiRect,
    val btnSettingsMusicDec: UiRect,
    val btnSettingsMusicInc: UiRect,
    val settingsSfxRow: UiRect,
    val btnSettingsSfxDec: UiRect,
    val btnSettingsSfxInc: UiRect,
    val btnSettingsRadio: UiRect,
    // Controls rows
    val btnSettingsLayout: UiRect,
    val btnSettingsSensitivity: UiRect,
    val btnSettingsSwap: UiRect,
    val btnSettingsHaptics: UiRect,
    // Graphics & Comfort rows
    val btnSettingsQuality: UiRect,
    val btnSettingsColorGrade: UiRect,
    val btnSettingsReducedMotion: UiRect,
    val btnSettingsReducedShake: UiRect,
    val btnSettingsReducedCa: UiRect,
    val btnSettingsTelemetry: UiRect,
    val btnSettingsInspector: UiRect,
    // Data rows
    val btnSettingsReset: UiRect,
    // Two-step Reset Progress confirmation dialog (Cancel FIRST)
    val resetConfirmCard: UiRect,
    val btnResetCancel: UiRect,
    val btnResetConfirm: UiRect,
    // About Screen
    val aboutCard: UiRect,
    val btnAboutClose: UiRect,
    val btnAboutPrivacy: UiRect,
    val btnAboutLicense: UiRect,
    val btnAboutRate: UiRect,
    // License & Credits modal
    val licenseCard: UiRect,
    val btnLicenseClose: UiRect,
    val btnLicenseDismiss: UiRect,
    // Track Select Screen (paginated carousel with minimaps + mode selector)
    val btnTrackBack: UiRect,
    val trackModeTabs: List<UiRect>,
    val btnTrackPagePrev: UiRect,
    val btnTrackPageNext: UiRect,
    val trackCards: List<UiRect>,
    val btnTrackPlay: UiRect,
    // Earnable Garage Screen (live 3D showcase left, cosmetic panel right)
    val btnGarageBack: UiRect,
    val garagePanel: UiRect,
    val garageCategoryTabs: List<UiRect>,
    val garageItemRows: List<UiRect>,
    val btnGarageEquip: UiRect,
    // First-run onboarding cue strip
    val onboardingCard: UiRect,
    val btnOnboardingClose: UiRect,
    // Mode flags
    val showDebugChrome: Boolean,
    val controlLayout: ControlLayout = ControlLayout.EDGE_STEER,
    val swapControls: Boolean = false,
    val inspectorCompact: Boolean = false,
    val settingsCompact: Boolean = false,
) {
    fun titleScreenSpecs(): List<UiControlSpec> = listOf(
        UiControlSpec("title_radio", ControlGroup.TITLE_SCREEN, ControlTier.ICON_AND_LABEL, "Cycle radio station", titleRadio, label = "SYNTH", minSize = 50f),
        UiControlSpec("title_mute", ControlGroup.TITLE_SCREEN, ControlTier.ICON_ONLY, "Toggle audio mute", titleMute, minSize = 50f),
        UiControlSpec("title_garage", ControlGroup.TITLE_SCREEN, ControlTier.ICON_ONLY, "Open garage", titleGarage, minSize = 50f),
        UiControlSpec("title_settings", ControlGroup.TITLE_SCREEN, ControlTier.ICON_ONLY, "Open settings", titleSettings, minSize = 50f),
        UiControlSpec("title_about", ControlGroup.TITLE_SCREEN, ControlTier.ICON_ONLY, "About Neon Apex", titleAbout, minSize = 50f),
        UiControlSpec("title_play", ControlGroup.TITLE_SCREEN, ControlTier.TEXT_CTA, "Start race", titlePlay, label = "PLAY", minSize = 50f),
        UiControlSpec("title_tracks", ControlGroup.TITLE_SCREEN, ControlTier.ICON_AND_LABEL, "Select track", titleTracks, label = "TRACKS", minSize = 50f),
        UiControlSpec("title_modes", ControlGroup.TITLE_SCREEN, ControlTier.ICON_AND_LABEL, "Switch game mode", titleModes, label = "TOUR", minSize = 50f),
    )

    fun hudTopRightSpecs(): List<UiControlSpec> = buildList {
        add(UiControlSpec("hud_pause", ControlGroup.HUD_TOP_RIGHT, ControlTier.ICON_ONLY, "Pause race", btnPause, minSize = 50f))
        add(UiControlSpec("hud_camera", ControlGroup.HUD_TOP_RIGHT, ControlTier.ICON_ONLY, "Cycle camera angle", btnCamera, minSize = 50f))
        add(UiControlSpec("hud_mute", ControlGroup.HUD_TOP_RIGHT, ControlTier.ICON_ONLY, "Toggle audio mute", btnMute, minSize = 50f))
        if (showDebugChrome) {
            add(UiControlSpec("hud_inspector", ControlGroup.HUD_TOP_RIGHT, ControlTier.ICON_ONLY, "Toggle pipeline inspector", btnInspector, minSize = 50f))
            add(UiControlSpec("hud_autopilot", ControlGroup.HUD_TOP_RIGHT, ControlTier.ICON_ONLY, "Toggle autopilot", btnAutopilot, minSize = 50f))
            add(UiControlSpec("hud_time_of_day", ControlGroup.HUD_TOP_RIGHT, ControlTier.ICON_ONLY, "Toggle day or night lighting", btnTimeOfDay, minSize = 50f))
        }
    }

    fun hudTopLeftSpecs(): List<UiControlSpec> = listOf(
        UiControlSpec("hud_radio", ControlGroup.HUD_TOP_LEFT, ControlTier.ICON_AND_LABEL, "Cycle radio station", radioButton, label = "SYNTH"),
    )

    fun hudBottomPadSpecs(): List<UiControlSpec> = buildList {
        if (controlLayout == ControlLayout.DRAG_SLIDER) {
            add(UiControlSpec("pad_drag_slider", ControlGroup.HUD_BOTTOM_PADS, ControlTier.ICON_ONLY, "Analog steering slider", dragSlider))
        } else {
            add(UiControlSpec("pad_left", ControlGroup.HUD_BOTTOM_PADS, ControlTier.ICON_ONLY, "Steer left", btnLeft))
            add(UiControlSpec("pad_right", ControlGroup.HUD_BOTTOM_PADS, ControlTier.ICON_ONLY, "Steer right", btnRight))
        }
        add(UiControlSpec("pad_brake", ControlGroup.HUD_BOTTOM_PADS, ControlTier.ICON_ONLY, "Brake and drift", btnBrake))
        add(UiControlSpec("pad_boost", ControlGroup.HUD_BOTTOM_PADS, ControlTier.ICON_ONLY, "Nitro boost", btnBoost))
    }

    fun inspectorSpecs(): List<UiControlSpec> = buildList {
        val names = arrayOf(
            "Toggle procedural instancing",
            "Toggle PBR textures",
            "Toggle planar reflections",
            "Toggle emissive bloom",
            "Toggle volumetric light",
            "Toggle color grading",
        )
        for (i in pillarRows.indices) {
            add(UiControlSpec("insp_pillar_${i + 1}", ControlGroup.HUD_INSPECTOR, ControlTier.TEXT_CTA, names[i], pillarRows[i], label = "Pillar ${i + 1}"))
        }
        add(UiControlSpec("insp_lut", ControlGroup.HUD_INSPECTOR, ControlTier.TEXT_CTA, "Cycle color grading LUT preset", lutRow, label = "LUT"))
    }

    fun pauseModalSpecs(): List<UiControlSpec> = listOf(
        UiControlSpec("pause_help", ControlGroup.MODAL_PAUSE, ControlTier.ICON_ONLY, "Show controls help", btnPauseHelp),
        UiControlSpec("pause_radio", ControlGroup.MODAL_PAUSE, ControlTier.ICON_AND_LABEL, "Cycle radio station", btnPauseRadio, label = "RADIO"),
        UiControlSpec("pause_resume", ControlGroup.MODAL_PAUSE, ControlTier.TEXT_CTA, "Resume race", btnPauseResume, label = "RESUME"),
        UiControlSpec("pause_restart", ControlGroup.MODAL_PAUSE, ControlTier.TEXT_CTA, "Restart race", btnPauseRestart, label = "RESTART"),
        UiControlSpec("pause_settings", ControlGroup.MODAL_PAUSE, ControlTier.TEXT_CTA, "Open settings", btnPauseSettings, label = "SETTINGS"),
        UiControlSpec("pause_tracks", ControlGroup.MODAL_PAUSE, ControlTier.TEXT_CTA, "Choose track", btnPauseTracks, label = "TRACKS"),
        UiControlSpec("pause_home", ControlGroup.MODAL_PAUSE, ControlTier.TEXT_CTA, "Return to title", btnPauseHome, label = "HOME"),
    )

    fun clearModalSpecs(): List<UiControlSpec> = listOf(
        UiControlSpec("clear_next", ControlGroup.MODAL_RESULTS_CLEAR, ControlTier.TEXT_CTA, "Next track", btnClearNext, label = "NEXT"),
        UiControlSpec("clear_retry", ControlGroup.MODAL_RESULTS_CLEAR, ControlTier.TEXT_CTA, "Retry track", btnClearRetry, label = "RETRY"),
        UiControlSpec("clear_tracks", ControlGroup.MODAL_RESULTS_CLEAR, ControlTier.TEXT_CTA, "Choose track", btnClearTracks, label = "TRACKS"),
    )

    fun timeUpModalSpecs(): List<UiControlSpec> = listOf(
        UiControlSpec("time_up_retry", ControlGroup.MODAL_RESULTS_TIME_UP, ControlTier.TEXT_CTA, "Retry track", btnTimeUpRetry, label = "RETRY"),
        UiControlSpec("time_up_tracks", ControlGroup.MODAL_RESULTS_TIME_UP, ControlTier.TEXT_CTA, "Choose track", btnTimeUpTracks, label = "TRACKS"),
    )

    fun settingsModalSpecs(): List<UiControlSpec> = listOf(
        UiControlSpec("settings_close", ControlGroup.MODAL_SETTINGS, ControlTier.ICON_ONLY, "Close settings", btnSettingsClose),
        UiControlSpec("settings_help", ControlGroup.MODAL_SETTINGS, ControlTier.ICON_AND_LABEL, "Show driving controls help", btnSettingsHelp, label = "HELP"),
        // Audio
        UiControlSpec("settings_mute", ControlGroup.MODAL_SETTINGS, ControlTier.TEXT_CTA, "Toggle master mute", btnSettingsMute, label = "MASTER MUTE"),
        UiControlSpec("settings_music_dec", ControlGroup.MODAL_SETTINGS, ControlTier.ICON_ONLY, "Decrease music volume", btnSettingsMusicDec),
        UiControlSpec("settings_music_inc", ControlGroup.MODAL_SETTINGS, ControlTier.ICON_ONLY, "Increase music volume", btnSettingsMusicInc),
        UiControlSpec("settings_sfx_dec", ControlGroup.MODAL_SETTINGS, ControlTier.ICON_ONLY, "Decrease SFX and engine volume", btnSettingsSfxDec),
        UiControlSpec("settings_sfx_inc", ControlGroup.MODAL_SETTINGS, ControlTier.ICON_ONLY, "Increase SFX and engine volume", btnSettingsSfxInc),
        UiControlSpec("settings_radio", ControlGroup.MODAL_SETTINGS, ControlTier.ICON_AND_LABEL, "Cycle default radio station", btnSettingsRadio, label = "RADIO"),
        // Controls
        UiControlSpec("settings_layout", ControlGroup.MODAL_SETTINGS, ControlTier.TEXT_CTA, "Switch control layout", btnSettingsLayout, label = "CONTROL LAYOUT"),
        UiControlSpec("settings_sensitivity", ControlGroup.MODAL_SETTINGS, ControlTier.TEXT_CTA, "Cycle steering sensitivity", btnSettingsSensitivity, label = "STEER SENSITIVITY"),
        UiControlSpec("settings_swap", ControlGroup.MODAL_SETTINGS, ControlTier.TEXT_CTA, "Swap left and right controls", btnSettingsSwap, label = "SWAP LEFT/RIGHT"),
        UiControlSpec("settings_haptics", ControlGroup.MODAL_SETTINGS, ControlTier.TEXT_CTA, "Toggle haptics", btnSettingsHaptics, label = "HAPTICS"),
        // Graphics & Comfort
        UiControlSpec("settings_quality", ControlGroup.MODAL_SETTINGS, ControlTier.TEXT_CTA, "Cycle graphics quality tier", btnSettingsQuality, label = "QUALITY TIER"),
        UiControlSpec("settings_color_grade", ControlGroup.MODAL_SETTINGS, ControlTier.TEXT_CTA, "Cycle color grade override", btnSettingsColorGrade, label = "COLOR GRADE"),
        UiControlSpec("settings_reduced_motion", ControlGroup.MODAL_SETTINGS, ControlTier.TEXT_CTA, "Toggle reduced motion", btnSettingsReducedMotion, label = "REDUCED MOTION"),
        UiControlSpec("settings_reduced_shake", ControlGroup.MODAL_SETTINGS, ControlTier.TEXT_CTA, "Toggle reduced screen shake", btnSettingsReducedShake, label = "REDUCED SHAKE"),
        UiControlSpec("settings_reduced_ca", ControlGroup.MODAL_SETTINGS, ControlTier.TEXT_CTA, "Toggle reduced chromatic aberration", btnSettingsReducedCa, label = "REDUCED CHROMATIC"),
        UiControlSpec("settings_telemetry", ControlGroup.MODAL_SETTINGS, ControlTier.TEXT_CTA, "Toggle FPS and draw call telemetry", btnSettingsTelemetry, label = "FPS TELEMETRY"),
        UiControlSpec("settings_inspector", ControlGroup.MODAL_SETTINGS, ControlTier.TEXT_CTA, "Toggle 6-pillar pipeline inspector", btnSettingsInspector, label = "PIPELINE INSPECTOR"),
        // Data
        UiControlSpec("settings_reset", ControlGroup.MODAL_SETTINGS, ControlTier.TEXT_CTA, "Reset progress and best times", btnSettingsReset, label = "RESET PROGRESS"),
    )

    fun resetConfirmSpecs(): List<UiControlSpec> = listOf(
        // Safe default (Cancel) is listed FIRST in traversal order.
        UiControlSpec("reset_cancel", ControlGroup.MODAL_RESET_CONFIRM, ControlTier.TEXT_CTA, "Cancel reset", btnResetCancel, label = "CANCEL"),
        UiControlSpec("reset_confirm", ControlGroup.MODAL_RESET_CONFIRM, ControlTier.TEXT_CTA, "Confirm reset all progress", btnResetConfirm, label = "RESET ALL"),
    )

    fun aboutScreenSpecs(): List<UiControlSpec> = listOf(
        UiControlSpec("about_close", ControlGroup.SCREEN_ABOUT, ControlTier.ICON_ONLY, "Close about screen", btnAboutClose),
        UiControlSpec("about_privacy", ControlGroup.SCREEN_ABOUT, ControlTier.TEXT_CTA, "Open privacy policy", btnAboutPrivacy, label = "PRIVACY POLICY"),
        UiControlSpec("about_license", ControlGroup.SCREEN_ABOUT, ControlTier.TEXT_CTA, "View MIT license and credits", btnAboutLicense, label = "LICENSE & CREDITS"),
        UiControlSpec("about_rate", ControlGroup.SCREEN_ABOUT, ControlTier.TEXT_CTA, "Rate Neon Apex on Google Play", btnAboutRate, label = "RATE ON GOOGLE PLAY"),
    )

    fun licenseModalSpecs(): List<UiControlSpec> = listOf(
        UiControlSpec("license_close", ControlGroup.MODAL_LICENSE, ControlTier.ICON_ONLY, "Close license dialog", btnLicenseClose),
        UiControlSpec("license_dismiss", ControlGroup.MODAL_LICENSE, ControlTier.TEXT_CTA, "Close license dialog", btnLicenseDismiss, label = "CLOSE"),
    )

    fun trackSelectSpecs(): List<UiControlSpec> = buildList {
        add(UiControlSpec("track_back", ControlGroup.SCREEN_TRACK_SELECT, ControlTier.ICON_ONLY, "Back from track select", btnTrackBack, minSize = 50f))
        val modeLabels = arrayOf("TOUR", "TIME TRIAL", "ENDLESS")
        for (i in trackModeTabs.indices) {
            add(UiControlSpec("track_mode_${i + 1}", ControlGroup.SCREEN_TRACK_SELECT, ControlTier.TEXT_CTA, "Select ${modeLabels[i]} mode", trackModeTabs[i], label = modeLabels[i]))
        }
        add(UiControlSpec("track_prev", ControlGroup.SCREEN_TRACK_SELECT, ControlTier.ICON_ONLY, "Previous track page", btnTrackPagePrev, minSize = 50f))
        add(UiControlSpec("track_next", ControlGroup.SCREEN_TRACK_SELECT, ControlTier.ICON_ONLY, "Next track page", btnTrackPageNext, minSize = 50f))
        for (i in trackCards.indices) {
            add(UiControlSpec("track_card_${i + 1}", ControlGroup.SCREEN_TRACK_SELECT, ControlTier.TEXT_CTA, "Select track slot ${i + 1}", trackCards[i], label = "TRACK ${i + 1}"))
        }
        add(UiControlSpec("track_play", ControlGroup.SCREEN_TRACK_SELECT, ControlTier.TEXT_CTA, "Start selected track", btnTrackPlay, label = "RACE"))
    }

    fun garageScreenSpecs(): List<UiControlSpec> = buildList {
        add(UiControlSpec("garage_back", ControlGroup.SCREEN_GARAGE, ControlTier.ICON_ONLY, "Back from garage", btnGarageBack, minSize = 50f))
        val catLabels = arrayOf("PAINT", "GLOW", "RIM", "LUT")
        for (i in garageCategoryTabs.indices) {
            add(UiControlSpec("garage_cat_${catLabels[i].lowercase()}", ControlGroup.SCREEN_GARAGE, ControlTier.TEXT_CTA, "Show ${catLabels[i]} cosmetics", garageCategoryTabs[i], label = catLabels[i]))
        }
        for (i in garageItemRows.indices) {
            add(UiControlSpec("garage_item_${i + 1}", ControlGroup.SCREEN_GARAGE, ControlTier.TEXT_CTA, "Select cosmetic slot ${i + 1}", garageItemRows[i], label = "ITEM ${i + 1}"))
        }
        add(UiControlSpec("garage_equip", ControlGroup.SCREEN_GARAGE, ControlTier.TEXT_CTA, "Equip selected cosmetic", btnGarageEquip, label = "EQUIP"))
    }

    fun onboardingSpecs(): List<UiControlSpec> = listOf(
        UiControlSpec("onboarding_close", ControlGroup.ONBOARDING, ControlTier.ICON_ONLY, "Dismiss driving tips", btnOnboardingClose),
    )

    fun activeHudSpecs(): List<UiControlSpec> = buildList {
        addAll(hudTopLeftSpecs())
        addAll(hudTopRightSpecs())
        addAll(hudBottomPadSpecs())
        if (showDebugChrome) {
            addAll(inspectorSpecs())
        }
    }

    fun allRegistrySpecs(): List<UiControlSpec> = buildList {
        addAll(titleScreenSpecs())
        addAll(hudTopLeftSpecs())
        addAll(hudTopRightSpecs())
        addAll(hudBottomPadSpecs())
        addAll(inspectorSpecs())
        addAll(pauseModalSpecs())
        addAll(clearModalSpecs())
        addAll(timeUpModalSpecs())
        addAll(settingsModalSpecs())
        addAll(resetConfirmSpecs())
        addAll(aboutScreenSpecs())
        addAll(licenseModalSpecs())
        addAll(trackSelectSpecs())
        addAll(garageScreenSpecs())
        addAll(onboardingSpecs())
    }
}

object NeonApexUiControls {
    const val MIN_TOUCH_TARGET = 48f
    const val MIN_TOP_ICON_SIZE = 52f
    const val MIN_CONTROL_GAP = 8f
    const val EDGE_BRAKE_W = 84f
    const val EDGE_BRAKE_H = 74f
    const val EDGE_BRAKE_GAP = 24f
    const val EDGE_BOOST_GAP = 12f
    const val MODAL_RADIUS = 16f
    const val MODAL_MAX_WIDTH = 420f
    const val WIDE_MODAL_MAX_WIDTH = 560f
    const val SETTINGS_MAX_WIDTH = 840f
    const val MODAL_BORDER_PX = 2f
    const val TRACK_CARDS_PER_PAGE = 3

    fun computeLayout(
        m: HudViewportMetrics,
        showDebugChrome: Boolean = false,
        controlLayout: ControlLayout = ControlLayout.EDGE_STEER,
        swapControls: Boolean = false,
    ): HudLayout {
        val left = m.safeLeft
        val right = m.safeRight
        val bottom = m.safeBottom
        val top = m.safeTop
        val cx = m.safeCenterX
        val cy = m.safeCenterY
        val safeBounds = UiRect(left, bottom, m.safeWidth, m.safeHeight)

        // Top-left speedometer + nitro card, radio pill, and optional telemetry strip
        val speedW = 304f
        val speedH = 104f
        val speedCard = UiRect(left + 20f, top - 16f - speedH, speedW, speedH)
        val radioButton = UiRect(left + 20f, speedCard.y - 10f - 50f, 174f, 50f)
        val statusPill = UiRect(left + 20f, radioButton.y - 8f - 28f, 304f, 28f)

        // Top-center countdown timer + lap/checkpoint progress + score + combo chip
        val timerW = 286f
        val timerH = 92f
        val timerCard = UiRect(cx - timerW * 0.5f, top - 16f - timerH, timerW, timerH)
        val comboChip = UiRect(cx - 118f, timerCard.y - 8f - 32f, 236f, 32f)
        val bannerCard = UiRect(cx - 186f, comboChip.y - 8f - 46f, 372f, 46f)

        // Top-right Tier 1 icon-only buttons (>= 52x52, 10 gap; Pause outermost right)
        val iconSize = MIN_TOP_ICON_SIZE
        val iconGap = 10f
        val iconStep = iconSize + iconGap
        val topBtnY = top - 16f - iconSize
        val rightAnchor = right - 20f - iconSize

        // Title / attract-mode screen layout (safe-inset top utility rows + lower-center CTAs)
        val titleRadio = UiRect(left + 20f, topBtnY, 174f, iconSize)
        val titleMute = UiRect(titleRadio.right + iconGap, topBtnY, iconSize, iconSize)
        val titleAbout = UiRect(rightAnchor, topBtnY, iconSize, iconSize)
        val titleSettings = UiRect(rightAnchor - iconStep, topBtnY, iconSize, iconSize)
        val titleGarage = UiRect(rightAnchor - iconStep * 2f, topBtnY, iconSize, iconSize)

        val titleCtaTotalW = 372f
        val titleSecondaryGap = 12f
        val titleSecondaryW = (titleCtaTotalW - titleSecondaryGap) * 0.5f
        val titleSecondaryY = bottom + 48f
        val titleTracks = UiRect(cx - titleCtaTotalW * 0.5f, titleSecondaryY, titleSecondaryW, 52f)
        val titleModes = UiRect(titleTracks.right + titleSecondaryGap, titleSecondaryY, titleSecondaryW, 52f)
        val titlePlay = UiRect(cx - titleCtaTotalW * 0.5f, titleTracks.top + 12f, titleCtaTotalW, 64f)

        val btnPause = UiRect(rightAnchor, topBtnY, iconSize, iconSize)
        val btnCamera = UiRect(rightAnchor - iconStep, topBtnY, iconSize, iconSize)
        val btnMute = UiRect(rightAnchor - iconStep * 2f, topBtnY, iconSize, iconSize)
        // Debug/showcase-only toggles placed further left (hidden in clean arcade mode)
        val btnInspector = UiRect(rightAnchor - iconStep * 3f, topBtnY, iconSize, iconSize)
        val btnAutopilot = UiRect(rightAnchor - iconStep * 4f, topBtnY, iconSize, iconSize)
        val btnTimeOfDay = UiRect(rightAnchor - iconStep * 5f, topBtnY, iconSize, iconSize)

        // Bottom driving controls.
        // EDGE_STEER (default): Left/Right thumb zones sit flush along the safe left/right edges
        // (keeping >= 55% open center highway); Brake/Boost sit inboard-bottom with 12 gap.
        // Swap Left/Right swaps inboard Brake/Boost under EDGE_STEER (never flips L/R screen edges),
        // and mirrors slider vs pedal clusters under DRAG_SLIDER.
        val isEdgeSteer = controlLayout == ControlLayout.EDGE_STEER
        val padY = if (isEdgeSteer) bottom + 20f else bottom + 24f
        val padH = if (isEdgeSteer) 92f else 96f
        val steerW = 114f
        val steerGap = 12f
        val steerClusterW = steerW * 2f + steerGap
        val boostW = if (isEdgeSteer) 112f else 118f
        val brakeW = if (isEdgeSteer) EDGE_BRAKE_W else 110f
        val brakeH = if (isEdgeSteer) EDGE_BRAKE_H else padH
        val pedalGap = 12f
        val pedalClusterW = brakeW + pedalGap + boostW

        val steerClusterX = if (swapControls) right - 24f - steerClusterW else left + 24f
        val pedalClusterX = if (swapControls) left + 24f else right - 24f - pedalClusterW

        // Collapsible 6-pillar pipeline inspector (every row >= 48f tall with >= 8f gap!)
        val rowH = MIN_TOUCH_TARGET
        val rowGap = MIN_CONTROL_GAP
        val rowStep = rowH + rowGap
        val panelHeaderH = 34f
        val panelFooterH = 44f
        val singleColPad = 8f
        val singleColPanelH = panelHeaderH + (6 * rowH) + (6 * rowGap) + rowH + panelFooterH + singleColPad * 2f
        val maxPanelTop = if (m.safeWidth < 1400f) minOf(topBtnY - 12f, timerCard.y - 8f) else topBtnY - 12f
        val minPanelBottom = padY + padH + 10f
        val availInspectorH = maxPanelTop - minPanelBottom
        val inspectorCompact = availInspectorH < singleColPanelH

        val panelW = if (inspectorCompact) 560f else 296f
        val panelPadTop = if (inspectorCompact) 6f else singleColPad
        val panelPadBottom = if (inspectorCompact) 6f else singleColPad
        val panelH = if (inspectorCompact) {
            panelHeaderH + (4 * rowH) + (3 * rowGap) + panelFooterH + panelPadTop + panelPadBottom
        } else {
            singleColPanelH
        }
        val panelY = (maxPanelTop - panelH).coerceAtLeast(minPanelBottom)
        val inspectorPanel = UiRect(right - 20f - panelW, panelY, panelW, panelH)

        val btnLeft: UiRect
        val btnRight: UiRect
        val dragSlider = UiRect(steerClusterX, padY, steerClusterW, padH)
        val btnBrake: UiRect
        val btnBoost: UiRect
        if (isEdgeSteer) {
            val edgeW = (m.safeWidth * 0.125f).coerceIn(156f, 196f)
            val baseEdgeH = 220f
            val maxEdgeH = if (showDebugChrome) {
                (inspectorPanel.y - MIN_CONTROL_GAP - bottom).coerceAtLeast(112f)
            } else {
                baseEdgeH
            }
            val edgeH = baseEdgeH.coerceAtMost(maxEdgeH)
            btnLeft = UiRect(left, bottom, edgeW, edgeH)
            btnRight = UiRect(right - edgeW, bottom, edgeW, edgeH)
            if (swapControls) {
                btnBoost = UiRect(btnLeft.right + EDGE_BOOST_GAP, padY, boostW, padH)
                btnBrake = UiRect(btnRight.x - EDGE_BRAKE_GAP - brakeW, padY, brakeW, brakeH)
            } else {
                btnBrake = UiRect(btnLeft.right + EDGE_BRAKE_GAP, padY, brakeW, brakeH)
                btnBoost = UiRect(btnRight.x - EDGE_BOOST_GAP - boostW, padY, boostW, padH)
            }
        } else {
            btnLeft = UiRect(steerClusterX, padY, steerW, padH)
            btnRight = UiRect(steerClusterX + steerW + steerGap, padY, steerW, padH)
            btnBrake = UiRect(pedalClusterX, padY, brakeW, padH)
            btnBoost = UiRect(pedalClusterX + brakeW + pedalGap, padY, boostW, padH)
        }

        val firstRowTop = inspectorPanel.top - panelHeaderH - panelPadTop
        val innerInspW = inspectorPanel.width - 28f
        val pillarRows = ArrayList<UiRect>(6)
        val lutRow: UiRect
        if (inspectorCompact) {
            val colGapInsp = 8f
            val colWInsp = (innerInspW - colGapInsp) * 0.5f
            for (i in 0 until 6) {
                val rIdx = i / 2
                val cIdx = i % 2
                pillarRows.add(
                    UiRect(
                        x = inspectorPanel.x + 14f + cIdx * (colWInsp + colGapInsp),
                        y = firstRowTop - rowH - rIdx * rowStep,
                        width = colWInsp,
                        height = rowH,
                    )
                )
            }
            lutRow = UiRect(
                x = inspectorPanel.x + 14f,
                y = firstRowTop - rowH - 3 * rowStep,
                width = innerInspW,
                height = rowH,
            )
        } else {
            for (i in 0 until 6) {
                pillarRows.add(
                    UiRect(
                        x = inspectorPanel.x + 14f,
                        y = firstRowTop - rowH - i * rowStep,
                        width = innerInspW,
                        height = rowH,
                    )
                )
            }
            lutRow = UiRect(
                x = inspectorPanel.x + 14f,
                y = firstRowTop - rowH - 6 * rowStep,
                width = innerInspW,
                height = rowH,
            )
        }

        // PAUSED modal (420 max width, radius 16, 2px border)
        val pauseW = 420f
        val pauseH = 418f
        val pauseCard = UiRect(cx - pauseW * 0.5f, cy - pauseH * 0.5f, pauseW, pauseH)
        val pauseInnerX = pauseCard.x + 24f
        val pauseInnerW = pauseCard.width - 48f
        val btnPauseHelp = UiRect(pauseCard.right - 16f - 48f, pauseCard.top - 16f - 48f, 48f, 48f)
        val btnPauseRadio = UiRect(pauseInnerX, pauseCard.top - 104f - 48f, pauseInnerW, 48f)
        val btnPauseResume = UiRect(pauseInnerX, btnPauseRadio.y - 12f - 50f, pauseInnerW, 50f)
        val btnPauseRestart = UiRect(pauseInnerX, btnPauseResume.y - 10f - 48f, pauseInnerW, 48f)
        val btnPauseSettings = UiRect(pauseInnerX, btnPauseRestart.y - 10f - 48f, pauseInnerW, 48f)
        val halfPauseW = (pauseInnerW - 12f) * 0.5f
        val btnPauseTracks = UiRect(pauseInnerX, btnPauseSettings.y - 10f - 48f, halfPauseW, 48f)
        val btnPauseHome = UiRect(btnPauseTracks.right + 12f, btnPauseTracks.y, halfPauseW, 48f)

        // LEVEL_CLEAR Results modal (420 max width, medal badge + stat breakdown + 3 CTAs)
        val clearW = 420f
        val clearH = 468f
        val clearCard = UiRect(cx - clearW * 0.5f, cy - clearH * 0.5f, clearW, clearH)
        val clearInnerX = clearCard.x + 24f
        val clearInnerW = clearCard.width - 48f
        val btnClearTracks = UiRect(clearInnerX, clearCard.y + 20f, (clearInnerW - 12f) * 0.5f, 48f)
        val btnClearRetry = UiRect(btnClearTracks.right + 12f, clearCard.y + 20f, (clearInnerW - 12f) * 0.5f, 48f)
        val btnClearNext = UiRect(clearInnerX, btnClearTracks.top + 10f, clearInnerW, 50f)

        // TIME_UP Results modal (420 max width)
        val timeUpW = 420f
        val timeUpH = 344f
        val timeUpCard = UiRect(cx - timeUpW * 0.5f, cy - timeUpH * 0.5f, timeUpW, timeUpH)
        val timeUpInnerX = timeUpCard.x + 24f
        val timeUpInnerW = timeUpCard.width - 48f
        val halfTimeUpW = (timeUpInnerW - 12f) * 0.5f
        val btnTimeUpRetry = UiRect(timeUpInnerX, timeUpCard.y + 24f, halfTimeUpW, 50f)
        val btnTimeUpTracks = UiRect(btnTimeUpRetry.right + 12f, timeUpCard.y + 24f, halfTimeUpW, 50f)

        // Full Dark Arcade Settings Screen (two-column Option A grouped cards, <= 840 wide)
        val setGridW = SETTINGS_MAX_WIDTH.coerceAtMost(m.safeWidth - 32f)
        val colGap = 16f
        val colW = (setGridW - colGap) * 0.5f
        val colLeftX = cx - setGridW * 0.5f
        val colRightX = colLeftX + colW + colGap
        val settingsCompact = m.safeHeight < 660f
        val setTopBarY = if (settingsCompact) top - 6f - 52f else top - 12f - 52f
        val btnSettingsClose = UiRect(colRightX + colW - 52f, setTopBarY, 52f, 52f)
        val btnSettingsHelp = UiRect(colLeftX, setTopBarY, 140f, 52f)

        val setGridTop = if (settingsCompact) setTopBarY - 6f else setTopBarY - 14f
        val sHeaderH = if (settingsCompact) 18f else 22f
        val sHeaderGap = if (settingsCompact) 4f else 6f
        val sPad = if (settingsCompact) 4f else 8f
        val sRowH = MIN_TOUCH_TARGET
        val sRowGap = MIN_CONTROL_GAP
        val sRowStep = sRowH + sRowGap
        val sSectionGap = if (settingsCompact) 10f else 18f

        // Left column: Audio (4 rows) + Controls (4 rows)
        val audioCardH = sPad * 2f + 4f * sRowH + 3f * sRowGap
        val audioCardTop = setGridTop - sHeaderH - sHeaderGap
        val settingsAudioCard = UiRect(colLeftX, audioCardTop - audioCardH, colW, audioCardH)
        val aInnerX = settingsAudioCard.x + 12f
        val aInnerW = settingsAudioCard.width - 24f
        val aRow0Y = settingsAudioCard.top - sPad - sRowH
        val btnSettingsMute = UiRect(aInnerX, aRow0Y, aInnerW, sRowH)
        val settingsMusicRow = UiRect(aInnerX, aRow0Y - sRowStep, aInnerW, sRowH)
        val btnSettingsMusicInc = UiRect(settingsMusicRow.right - 48f, settingsMusicRow.y, 48f, sRowH)
        val btnSettingsMusicDec = UiRect(btnSettingsMusicInc.x - 8f - 48f - 58f, settingsMusicRow.y, 48f, sRowH)
        val settingsSfxRow = UiRect(aInnerX, aRow0Y - sRowStep * 2f, aInnerW, sRowH)
        val btnSettingsSfxInc = UiRect(settingsSfxRow.right - 48f, settingsSfxRow.y, 48f, sRowH)
        val btnSettingsSfxDec = UiRect(btnSettingsSfxInc.x - 8f - 48f - 58f, settingsSfxRow.y, 48f, sRowH)
        val btnSettingsRadio = UiRect(aInnerX, aRow0Y - sRowStep * 3f, aInnerW, sRowH)

        val controlsCardH = sPad * 2f + 4f * sRowH + 3f * sRowGap
        val controlsCardTop = settingsAudioCard.y - sSectionGap - sHeaderH - sHeaderGap
        val settingsControlsCard = UiRect(colLeftX, controlsCardTop - controlsCardH, colW, controlsCardH)
        val cRow0Y = settingsControlsCard.top - sPad - sRowH
        val btnSettingsLayout = UiRect(aInnerX, cRow0Y, aInnerW, sRowH)
        val btnSettingsSensitivity = UiRect(aInnerX, cRow0Y - sRowStep, aInnerW, sRowH)
        val btnSettingsSwap = UiRect(aInnerX, cRow0Y - sRowStep * 2f, aInnerW, sRowH)
        val btnSettingsHaptics = UiRect(aInnerX, cRow0Y - sRowStep * 3f, aInnerW, sRowH)

        // Right column: Graphics & Comfort (7 rows) + Data (1 row)
        val gfxCardH = sPad * 2f + 7f * sRowH + 6f * sRowGap
        val gfxCardTop = setGridTop - sHeaderH - sHeaderGap
        val settingsGraphicsCard = UiRect(colRightX, gfxCardTop - gfxCardH, colW, gfxCardH)
        val gInnerX = settingsGraphicsCard.x + 12f
        val gInnerW = settingsGraphicsCard.width - 24f
        val gRow0Y = settingsGraphicsCard.top - sPad - sRowH
        val btnSettingsQuality = UiRect(gInnerX, gRow0Y, gInnerW, sRowH)
        val btnSettingsColorGrade = UiRect(gInnerX, gRow0Y - sRowStep, gInnerW, sRowH)
        val btnSettingsReducedMotion = UiRect(gInnerX, gRow0Y - sRowStep * 2f, gInnerW, sRowH)
        val btnSettingsReducedShake = UiRect(gInnerX, gRow0Y - sRowStep * 3f, gInnerW, sRowH)
        val btnSettingsReducedCa = UiRect(gInnerX, gRow0Y - sRowStep * 4f, gInnerW, sRowH)
        val btnSettingsTelemetry = UiRect(gInnerX, gRow0Y - sRowStep * 5f, gInnerW, sRowH)
        val btnSettingsInspector = UiRect(gInnerX, gRow0Y - sRowStep * 6f, gInnerW, sRowH)

        val dataCardH = sPad * 2f + sRowH
        val dataCardTop = settingsGraphicsCard.y - sSectionGap - sHeaderH - sHeaderGap
        val settingsDataCard = UiRect(colRightX, dataCardTop - dataCardH, colW, dataCardH)
        val btnSettingsReset = UiRect(gInnerX, settingsDataCard.y + sPad, gInnerW, sRowH)

        val settingsCard = UiRect(colLeftX, settingsControlsCard.y, setGridW, setGridTop - settingsControlsCard.y)

        // Two-step Reset Progress confirmation dialog (Cancel FIRST, Reset All second)
        val rcW = MODAL_MAX_WIDTH
        val rcH = 236f
        val resetConfirmCard = UiRect(cx - rcW * 0.5f, cy - rcH * 0.5f, rcW, rcH)
        val rcBtnW = (rcW - 48f - 12f) * 0.5f
        val btnResetCancel = UiRect(resetConfirmCard.x + 24f, resetConfirmCard.y + 24f, rcBtnW, 50f)
        val btnResetConfirm = UiRect(btnResetCancel.right + 12f, resetConfirmCard.y + 24f, rcBtnW, 50f)

        // About Screen (<= 560 wide, Happy Puppy mark + dynamic version + links + colophon)
        val abW = 520f.coerceAtMost(m.safeWidth - 32f)
        val abH = 564f.coerceAtMost(m.safeHeight - 32f)
        val aboutCard = UiRect(cx - abW * 0.5f, cy - abH * 0.5f, abW, abH)
        val btnAboutClose = UiRect(aboutCard.right - 16f - 48f, aboutCard.top - 16f - 48f, 48f, 48f)
        val abInnerX = aboutCard.x + 28f
        val abInnerW = aboutCard.width - 56f
        val btnAboutRate = UiRect(abInnerX, aboutCard.y + 52f, abInnerW, 48f)
        val btnAboutLicense = UiRect(abInnerX, btnAboutRate.top + 10f, abInnerW, 48f)
        val btnAboutPrivacy = UiRect(abInnerX, btnAboutLicense.top + 10f, abInnerW, 48f)

        // License & Credits overlay
        val licW = WIDE_MODAL_MAX_WIDTH.coerceAtMost(m.safeWidth - 32f)
        val licH = 448f.coerceAtMost(m.safeHeight - 40f)
        val licenseCard = UiRect(cx - licW * 0.5f, cy - licH * 0.5f, licW, licH)
        val btnLicenseClose = UiRect(licenseCard.right - 16f - 48f, licenseCard.top - 16f - 48f, 48f, 48f)
        val btnLicenseDismiss = UiRect(licenseCard.x + 28f, licenseCard.y + 20f, licenseCard.width - 56f, 48f)

        // Track Select Screen (paginated 3-card carousel with procedural minimaps + mode pills)
        val tsTopBarY = top - 12f - 52f
        val btnTrackBack = UiRect(left + 20f, tsTopBarY, 52f, 52f)
        val btnTrackPlay = UiRect(cx - 140f, bottom + 22f, 280f, 54f)

        val modeTabW = 136f
        val modeTabH = MIN_TOUCH_TARGET
        val modeTabGap = 10f
        val modeTotalW = modeTabW * 3f + modeTabGap * 2f
        val modeStartX = cx - modeTotalW * 0.5f
        val modeY = tsTopBarY - 62f
        val trackModeTabs = listOf(
            UiRect(modeStartX, modeY, modeTabW, modeTabH),
            UiRect(modeStartX + modeTabW + modeTabGap, modeY, modeTabW, modeTabH),
            UiRect(modeStartX + (modeTabW + modeTabGap) * 2f, modeY, modeTabW, modeTabH),
        )

        val cardGap = 20f
        val pageBtnSize = 52f
        val pageBtnGap = 16f
        val availCardsW = (m.safeWidth - 40f - 2f * (pageBtnSize + pageBtnGap)).coerceAtLeast(600f)
        val trackCardW = ((availCardsW - cardGap * 2f) / 3f).coerceIn(240f, 320f)
        val totalCardsW = trackCardW * 3f + cardGap * 2f
        val cardsStartX = cx - totalCardsW * 0.5f
        val cardsBottomLimit = btnTrackPlay.top + 48f
        val cardsTopLimit = modeY - 14f
        val trackCardH = (cardsTopLimit - cardsBottomLimit).coerceIn(316f, 430f)
        val cardsCenterY = (cardsBottomLimit + cardsTopLimit) * 0.5f
        val cardsY = cardsCenterY - trackCardH * 0.5f

        val trackCards = listOf(
            UiRect(cardsStartX, cardsY, trackCardW, trackCardH),
            UiRect(cardsStartX + trackCardW + cardGap, cardsY, trackCardW, trackCardH),
            UiRect(cardsStartX + (trackCardW + cardGap) * 2f, cardsY, trackCardW, trackCardH),
        )
        val btnTrackPagePrev = UiRect(cardsStartX - pageBtnGap - pageBtnSize, cardsCenterY - pageBtnSize * 0.5f, pageBtnSize, pageBtnSize)
        val btnTrackPageNext = UiRect(cardsStartX + totalCardsW + pageBtnGap, cardsCenterY - pageBtnSize * 0.5f, pageBtnSize, pageBtnSize)

        // Earnable Garage Screen (live 3D rotating supercar left, cosmetic drawer right)
        val btnGarageBack = UiRect(left + 20f, tsTopBarY, 52f, 52f)
        val garW = 468f.coerceAtMost(m.safeWidth * 0.48f)
        val garH = (m.safeHeight - 40f).coerceAtMost(600f)
        val garagePanel = UiRect(right - 20f - garW, cy - garH * 0.5f, garW, garH)
        val garInnerX = garagePanel.x + 18f
        val garInnerW = garagePanel.width - 36f
        val gTabGap = 8f
        val gTabW = (garInnerW - gTabGap * 3f) / 4f
        val gTabY = garagePanel.top - 68f - MIN_TOUCH_TARGET
        val garageCategoryTabs = listOf(
            UiRect(garInnerX, gTabY, gTabW, MIN_TOUCH_TARGET),
            UiRect(garInnerX + (gTabW + gTabGap), gTabY, gTabW, MIN_TOUCH_TARGET),
            UiRect(garInnerX + (gTabW + gTabGap) * 2f, gTabY, gTabW, MIN_TOUCH_TARGET),
            UiRect(garInnerX + (gTabW + gTabGap) * 3f, gTabY, gTabW, MIN_TOUCH_TARGET),
        )
        val gRowH = 48f
        val gRowGap = MIN_CONTROL_GAP
        val gRowTop = gTabY - 10f
        val garageItemRows = ArrayList<UiRect>(6)
        for (i in 0 until 6) {
            garageItemRows.add(
                UiRect(garInnerX, gRowTop - gRowH - i * (gRowH + gRowGap), garInnerW, gRowH)
            )
        }
        val btnGarageEquip = UiRect(garInnerX, garagePanel.y + 14f, garInnerW, 50f)

        // Non-blocking first-run onboarding cue strip positioned cleanly above bottom driving pads
        val onbW = (m.safeWidth - 320f).coerceIn(500f, 640f)
        val onbH = 92f
        val onboardingCard = UiRect(cx - onbW * 0.5f, padY + padH + 14f, onbW, onbH)
        val btnOnboardingClose = UiRect(onboardingCard.right - 10f - 48f, onboardingCard.centerY - 24f, 48f, 48f)

        return HudLayout(
            safeBounds = safeBounds,
            titleRadio = titleRadio,
            titleMute = titleMute,
            titleGarage = titleGarage,
            titleSettings = titleSettings,
            titleAbout = titleAbout,
            titlePlay = titlePlay,
            titleTracks = titleTracks,
            titleModes = titleModes,
            speedCard = speedCard,
            statusPill = statusPill,
            timerCard = timerCard,
            comboChip = comboChip,
            bannerCard = bannerCard,
            radioButton = radioButton,
            btnPause = btnPause,
            btnCamera = btnCamera,
            btnMute = btnMute,
            btnInspector = btnInspector,
            btnAutopilot = btnAutopilot,
            btnTimeOfDay = btnTimeOfDay,
            btnLeft = btnLeft,
            btnRight = btnRight,
            dragSlider = dragSlider,
            btnBrake = btnBrake,
            btnBoost = btnBoost,
            inspectorPanel = inspectorPanel,
            pillarRows = pillarRows,
            lutRow = lutRow,
            pauseCard = pauseCard,
            btnPauseHelp = btnPauseHelp,
            btnPauseRadio = btnPauseRadio,
            btnPauseResume = btnPauseResume,
            btnPauseRestart = btnPauseRestart,
            btnPauseSettings = btnPauseSettings,
            btnPauseTracks = btnPauseTracks,
            btnPauseHome = btnPauseHome,
            clearCard = clearCard,
            btnClearNext = btnClearNext,
            btnClearRetry = btnClearRetry,
            btnClearTracks = btnClearTracks,
            timeUpCard = timeUpCard,
            btnTimeUpRetry = btnTimeUpRetry,
            btnTimeUpTracks = btnTimeUpTracks,
            settingsCard = settingsCard,
            settingsAudioCard = settingsAudioCard,
            settingsControlsCard = settingsControlsCard,
            settingsGraphicsCard = settingsGraphicsCard,
            settingsDataCard = settingsDataCard,
            btnSettingsClose = btnSettingsClose,
            btnSettingsHelp = btnSettingsHelp,
            btnSettingsMute = btnSettingsMute,
            settingsMusicRow = settingsMusicRow,
            btnSettingsMusicDec = btnSettingsMusicDec,
            btnSettingsMusicInc = btnSettingsMusicInc,
            settingsSfxRow = settingsSfxRow,
            btnSettingsSfxDec = btnSettingsSfxDec,
            btnSettingsSfxInc = btnSettingsSfxInc,
            btnSettingsRadio = btnSettingsRadio,
            btnSettingsLayout = btnSettingsLayout,
            btnSettingsSensitivity = btnSettingsSensitivity,
            btnSettingsSwap = btnSettingsSwap,
            btnSettingsHaptics = btnSettingsHaptics,
            btnSettingsQuality = btnSettingsQuality,
            btnSettingsColorGrade = btnSettingsColorGrade,
            btnSettingsReducedMotion = btnSettingsReducedMotion,
            btnSettingsReducedShake = btnSettingsReducedShake,
            btnSettingsReducedCa = btnSettingsReducedCa,
            btnSettingsTelemetry = btnSettingsTelemetry,
            btnSettingsInspector = btnSettingsInspector,
            btnSettingsReset = btnSettingsReset,
            resetConfirmCard = resetConfirmCard,
            btnResetCancel = btnResetCancel,
            btnResetConfirm = btnResetConfirm,
            aboutCard = aboutCard,
            btnAboutClose = btnAboutClose,
            btnAboutPrivacy = btnAboutPrivacy,
            btnAboutLicense = btnAboutLicense,
            btnAboutRate = btnAboutRate,
            licenseCard = licenseCard,
            btnLicenseClose = btnLicenseClose,
            btnLicenseDismiss = btnLicenseDismiss,
            btnTrackBack = btnTrackBack,
            trackModeTabs = trackModeTabs,
            btnTrackPagePrev = btnTrackPagePrev,
            btnTrackPageNext = btnTrackPageNext,
            trackCards = trackCards,
            btnTrackPlay = btnTrackPlay,
            btnGarageBack = btnGarageBack,
            garagePanel = garagePanel,
            garageCategoryTabs = garageCategoryTabs,
            garageItemRows = garageItemRows,
            btnGarageEquip = btnGarageEquip,
            onboardingCard = onboardingCard,
            btnOnboardingClose = btnOnboardingClose,
            showDebugChrome = showDebugChrome,
            controlLayout = controlLayout,
            swapControls = swapControls,
            inspectorCompact = inspectorCompact,
            settingsCompact = settingsCompact,
        )
    }
}

/**
 * Pure-Kotlin, zero-allocation state controller for the translucent split-edge steering guides.
 *
 * Behavior:
 * - First race before the player learns steering (`initialSeen == false`): starts translucent at
 *   [INITIAL_ALPHA], then fades out smoothly over [FADE_DURATION_SEC] to `0f` once the player
 *   performs >= [REQUIRED_STEER_INPUTS_PER_SIDE] left and right inputs (after [MIN_LEARN_SEC])
 *   or after [TIMEOUT_SEC].
 * - Fresh session reminder (`initialSeen == true` on a new process instance): shows a brief subtle
 *   guide at [SESSION_REMINDER_ALPHA] for [SESSION_REMINDER_SEC] (or until the player steers both
 *   sides) and fades out over [SESSION_FADE_SEC]. Retries within the same session stay invisible.
 * - Brief faint re-peek ([REPEEK_ALPHA] fading out over [REPEEK_FADE_DURATION_SEC] without
 *   resetting [seen]) on `SCRAPE_REPEEK_THRESHOLD` discrete guardrail scrapes within
 *   [SCRAPE_WINDOW_SEC], or on `PAUSED -> PLAYING` resume ([onPauseResume]).
 * - `PAUSED -> HELP / CONTROLS` ([reopenFromHelp]): re-shows full guide until [TIMEOUT_SEC].
 * - Honors `reducedMotion`: transitions directly to `0f` without slow fade on onboarding/reminders,
 *   and holds static [REPEEK_ALPHA] briefly before stepping cleanly to `0f` on re-peeks.
 * - Pressed edge feedback ([pressedGlowAlpha]) remains available even after idle alpha hits `0f`.
 */
class EdgeSteerGuideState(
    initialSeen: Boolean = false,
) {
    var seen: Boolean = initialSeen
        private set
    var leftPressCount: Int = 0
        private set
    var rightPressCount: Int = 0
        private set
    var elapsedSec: Float = 0f
        private set
    var guideAlpha: Float = 0f
        private set
    var active: Boolean = false
        private set
    var fading: Boolean = false
        private set
    var repeekActive: Boolean = false
        private set
    var discreteScrapeCount: Int = 0
        private set

    private var fadeElapsedSec: Float = 0f
    private var fadeStartAlpha: Float = 0f
    private var fadeDurationSec: Float = FADE_DURATION_SEC
    private var activeTimeoutSec: Float = TIMEOUT_SEC
    private var manualReopen: Boolean = false
    private var briefReminderMode: Boolean = false
    private var repeekHoldElapsedSec: Float = 0f
    private var sessionReminderShown: Boolean = false
    private var prevLeftHeld: Boolean = false
    private var prevRightHeld: Boolean = false
    private var leftHoldAccumSec: Float = 0f
    private var rightHoldAccumSec: Float = 0f
    private var scrapeClockSec: Float = 0f
    private var isScrapingGuardrail: Boolean = false
    private var activeScrapeSide: Int = 0
    private var hasRecentScrape: Boolean = false
    private var lastScrapeTimeSec: Float = 0f

    fun onEnterPlaying(isNewRace: Boolean = true) {
        if (!isNewRace) {
            if (active) {
                isScrapingGuardrail = false
                activeScrapeSide = 0
                return
            }
            onPauseResume()
            return
        }
        resetCounters()
        resetScrapeTracking()
        repeekActive = false
        repeekHoldElapsedSec = 0f
        when {
            !seen -> {
                active = true
                fading = false
                manualReopen = false
                briefReminderMode = false
                guideAlpha = INITIAL_ALPHA
                activeTimeoutSec = TIMEOUT_SEC
                fadeDurationSec = FADE_DURATION_SEC
            }
            !sessionReminderShown -> {
                sessionReminderShown = true
                active = true
                fading = false
                manualReopen = false
                briefReminderMode = true
                guideAlpha = SESSION_REMINDER_ALPHA
                activeTimeoutSec = SESSION_REMINDER_SEC
                fadeDurationSec = SESSION_FADE_SEC
            }
            else -> {
                active = false
                fading = false
                manualReopen = false
                briefReminderMode = false
                guideAlpha = 0f
            }
        }
    }

    /**
     * Triggers a brief faint guide re-peek on `PAUSED -> PLAYING` resume without resetting [seen]
     * or interrupting an already-active full onboarding / Help guide.
     */
    fun onPauseResume(): Boolean {
        isScrapingGuardrail = false
        activeScrapeSide = 0
        if (active && !repeekActive) return false
        triggerRepeek()
        return true
    }

    /**
     * Tracks guardrail scrape events so continuous wall-rubbing counts once per discrete contact.
     * Triggers a brief faint re-peek when [SCRAPE_REPEEK_THRESHOLD] discrete scrapes happen within
     * [SCRAPE_WINDOW_SEC], without resetting [seen] or interrupting active full onboarding / Help.
     */
    fun onGuardrailScrape(active: Boolean, side: Int = 0): Boolean {
        if (!active) {
            isScrapingGuardrail = false
            activeScrapeSide = 0
            return false
        }
        val isNewContact = !isScrapingGuardrail || (side != 0 && side != activeScrapeSide)
        isScrapingGuardrail = true
        if (side != 0) activeScrapeSide = side
        if (!isNewContact) return false

        discreteScrapeCount++
        val inWindow = hasRecentScrape && (scrapeClockSec - lastScrapeTimeSec) <= SCRAPE_WINDOW_SEC
        if (!inWindow) {
            hasRecentScrape = true
            lastScrapeTimeSec = scrapeClockSec
            return false
        }

        // Pair completed within rolling window: reset pair tracker so next scrape starts fresh.
        hasRecentScrape = false
        lastScrapeTimeSec = 0f
        if (this.active && !repeekActive) return false
        triggerRepeek()
        return true
    }

    private fun triggerRepeek() {
        repeekActive = true
        active = true
        fading = false
        manualReopen = false
        briefReminderMode = false
        elapsedSec = 0f
        fadeElapsedSec = 0f
        repeekHoldElapsedSec = 0f
        fadeStartAlpha = REPEEK_ALPHA
        fadeDurationSec = REPEEK_FADE_DURATION_SEC
        guideAlpha = REPEEK_ALPHA
    }

    fun reopenFromHelp() {
        resetCounters()
        active = true
        fading = false
        repeekActive = false
        manualReopen = true
        briefReminderMode = false
        repeekHoldElapsedSec = 0f
        guideAlpha = INITIAL_ALPHA
        activeTimeoutSec = TIMEOUT_SEC
        fadeDurationSec = FADE_DURATION_SEC
    }

    fun markSeen(value: Boolean) {
        seen = value
        if (!value) {
            sessionReminderShown = false
        }
    }

    fun dismissImmediate() {
        active = false
        fading = false
        repeekActive = false
        manualReopen = false
        briefReminderMode = false
        guideAlpha = 0f
        fadeElapsedSec = 0f
        repeekHoldElapsedSec = 0f
    }

    fun update(
        dt: Float,
        leftHeld: Boolean,
        rightHeld: Boolean,
        reducedMotion: Boolean,
    ) {
        if (leftHeld && !prevLeftHeld) leftPressCount++
        if (rightHeld && !prevRightHeld) rightPressCount++
        prevLeftHeld = leftHeld
        prevRightHeld = rightHeld

        val step = if (dt.isNaN() || dt <= 0f) 0f else dt.coerceAtMost(MAX_STEP_DT)
        scrapeClockSec += step

        if (!active && !fading) return
        elapsedSec += step
        if (leftHeld) leftHoldAccumSec += step
        if (rightHeld) rightHoldAccumSec += step

        if (repeekActive) {
            if (reducedMotion) {
                fading = false
                repeekHoldElapsedSec += step
                if (repeekHoldElapsedSec >= REDUCED_MOTION_REPEEK_HOLD_SEC) {
                    active = false
                    fading = false
                    repeekActive = false
                    guideAlpha = 0f
                } else {
                    guideAlpha = REPEEK_ALPHA
                }
            } else {
                fading = true
                fadeElapsedSec += step
                val t = (fadeElapsedSec / fadeDurationSec).coerceIn(0f, 1f)
                val eased = t * t * (3f - 2f * t)
                guideAlpha = (fadeStartAlpha * (1f - eased)).coerceIn(0f, MAX_GUIDE_ALPHA)
                if (t >= 1f) {
                    active = false
                    fading = false
                    repeekActive = false
                    guideAlpha = 0f
                }
            }
            return
        }

        if (!fading) {
            val masteredByTaps = leftPressCount >= REQUIRED_STEER_INPUTS_PER_SIDE &&
                rightPressCount >= REQUIRED_STEER_INPUTS_PER_SIDE
            val masteredByHold = leftHoldAccumSec >= MIN_HOLD_PER_SIDE_SEC &&
                rightHoldAccumSec >= MIN_HOLD_PER_SIDE_SEC
            val learnedFull = !manualReopen && !briefReminderMode &&
                (masteredByTaps || masteredByHold) &&
                elapsedSec >= MIN_LEARN_SEC
            val learnedReminder = briefReminderMode &&
                leftPressCount >= 1 && rightPressCount >= 1 &&
                elapsedSec >= MIN_REMINDER_LEARN_SEC
            val timedOut = elapsedSec >= activeTimeoutSec

            if (learnedFull || learnedReminder || timedOut) {
                if (!manualReopen && !seen) {
                    seen = true
                }
                if (reducedMotion) {
                    active = false
                    fading = false
                    guideAlpha = 0f
                } else {
                    fading = true
                    fadeElapsedSec = 0f
                    fadeStartAlpha = guideAlpha
                }
            }
        }

        if (fading) {
            if (reducedMotion) {
                active = false
                fading = false
                guideAlpha = 0f
            } else {
                fadeElapsedSec += step
                val t = (fadeElapsedSec / fadeDurationSec).coerceIn(0f, 1f)
                // Smoothstep ease-out curve for calm fade with zero bounce
                val eased = t * t * (3f - 2f * t)
                guideAlpha = (fadeStartAlpha * (1f - eased)).coerceIn(0f, MAX_GUIDE_ALPHA)
                if (t >= 1f) {
                    active = false
                    fading = false
                    guideAlpha = 0f
                }
            }
        }
    }

    /**
     * Returns subtle edge rim-glow alpha while a thumb presses an edge steering zone.
     * Works even after the idle guide has faded to `0f` so touch confirmation stays clear.
     */
    fun pressedGlowAlpha(held: Boolean, reducedMotion: Boolean): Float {
        if (!held) return 0f
        return if (reducedMotion) PRESSED_GLOW_ALPHA else PRESSED_GLOW_ALPHA
    }

    private fun resetCounters() {
        leftPressCount = 0
        rightPressCount = 0
        elapsedSec = 0f
        fadeElapsedSec = 0f
        fadeStartAlpha = 0f
        leftHoldAccumSec = 0f
        rightHoldAccumSec = 0f
        prevLeftHeld = false
        prevRightHeld = false
    }

    private fun resetScrapeTracking() {
        scrapeClockSec = 0f
        isScrapingGuardrail = false
        activeScrapeSide = 0
        hasRecentScrape = false
        lastScrapeTimeSec = 0f
        discreteScrapeCount = 0
    }

    companion object {
        const val INITIAL_ALPHA = 0.34f
        const val REPEEK_ALPHA = 0.35f
        const val SESSION_REMINDER_ALPHA = 0.26f
        const val PRESSED_GLOW_ALPHA = 0.24f
        const val MIN_LEARN_SEC = 3.0f
        const val MIN_REMINDER_LEARN_SEC = 1.2f
        const val MIN_HOLD_PER_SIDE_SEC = 0.35f
        const val TIMEOUT_SEC = 7.0f
        const val FADE_DURATION_SEC = 1.2f
        const val REPEEK_FADE_DURATION_SEC = 1.8f
        const val REDUCED_MOTION_REPEEK_HOLD_SEC = 0.9f
        const val SCRAPE_REPEEK_THRESHOLD = 2
        const val SCRAPE_WINDOW_SEC = 6.0f
        const val SESSION_REMINDER_SEC = 2.8f
        const val SESSION_FADE_SEC = 0.9f
        const val REQUIRED_STEER_INPUTS_PER_SIDE = 2
        private const val MAX_GUIDE_ALPHA = 0.35f
        private const val MAX_STEP_DT = 0.05f
    }
}

/**
 * Pure-Kotlin controller for the non-blocking first-run onboarding cue strip.
 * Auto-dismisses after [AUTO_DISMISS_SEC] or after the player steers and uses boost/brake.
 * Never repeats automatically once [seen] is true; can always be reopened via Pause/Settings Help.
 */
class OnboardingCueState(
    initialSeen: Boolean = false,
) {
    var seen: Boolean = initialSeen
        private set
    var visible: Boolean = false
        private set
    var elapsedSec: Float = 0f
        private set
    private var didSteer = false
    private var didPedal = false
    private var manualReopen = false
    var seenJustPersisted: Boolean = false
        private set

    fun consumeSeenPersistedFlag(): Boolean {
        val v = seenJustPersisted
        seenJustPersisted = false
        return v
    }

    fun onEnterPlaying() {
        if (!seen && !visible) {
            visible = true
            elapsedSec = 0f
            didSteer = false
            didPedal = false
            manualReopen = false
        }
    }

    fun reopenFromHelp() {
        visible = true
        elapsedSec = 0f
        didSteer = false
        didPedal = false
        manualReopen = true
    }

    fun dismiss() {
        if (!visible) return
        visible = false
        elapsedSec = 0f
        manualReopen = false
        markSeenIfNeeded()
    }

    fun update(dt: Float, steered: Boolean, boostedOrBraked: Boolean) {
        if (!visible) return
        if (dt > 0f) elapsedSec += dt
        if (steered) didSteer = true
        if (boostedOrBraked) didPedal = true

        val timedOut = elapsedSec >= AUTO_DISMISS_SEC
        val demonstrated = !manualReopen && didSteer && didPedal && elapsedSec >= MIN_ACTION_DISMISS_SEC
        if (timedOut || demonstrated) {
            dismiss()
        }
    }

    private fun markSeenIfNeeded() {
        if (!seen) {
            seen = true
            seenJustPersisted = true
        }
    }

    companion object {
        const val AUTO_DISMISS_SEC = 6.5f
        const val MIN_ACTION_DISMISS_SEC = 1.6f
    }
}

/**
 * Pure-Kotlin timing and motion helper for the ~1.1s Happy Puppy Apps studio intro.
 * Strictly respects reduced-motion mode (system ANIMATOR_DURATION_SCALE == 0 or in-app toggle)
 * by clamping opacity and scale to static 1.0f with no pulsing/breathing animation.
 */
class SplashIntroState {
    var elapsedSec: Float = 0f
        private set
    var completed: Boolean = false
        private set

    val progress: Float
        get() = (elapsedSec / DURATION_SEC).coerceIn(0f, 1f)

    fun reset() {
        elapsedSec = 0f
        completed = false
    }

    fun skip() {
        elapsedSec = DURATION_SEC
        completed = true
    }

    /**
     * Advances the intro clock by clamped [dt]. Returns true on the update that finishes the intro.
     */
    fun update(dt: Float): Boolean {
        if (completed) return false
        if (dt.isNaN() || dt <= 0f) return false
        elapsedSec = (elapsedSec + dt.coerceIn(0f, MAX_STEP_DT)).coerceAtMost(DURATION_SEC)
        if (elapsedSec >= DURATION_SEC) {
            completed = true
            return true
        }
        return false
    }

    fun visualAlpha(reducedMotion: Boolean): Float {
        if (reducedMotion) return 1f
        val fadeIn = (elapsedSec / FADE_IN_SEC).coerceIn(0f, 1f)
        return 0.25f + 0.75f * fadeIn
    }

    fun visualScale(reducedMotion: Boolean): Float {
        if (reducedMotion) return 1f
        val t = (elapsedSec / SCALE_IN_SEC).coerceIn(0f, 1f)
        val eased = 1f - (1f - t) * (1f - t)
        return 0.90f + 0.10f * eased
    }

    fun hintAlpha(reducedMotion: Boolean): Float {
        if (reducedMotion) return 0.78f
        val pulse = 0.5f + 0.5f * kotlin.math.sin(elapsedSec * 5.0f)
        return 0.78f + 0.22f * pulse
    }

    companion object {
        const val DURATION_SEC = 1.1f
        private const val FADE_IN_SEC = 0.18f
        private const val SCALE_IN_SEC = 0.30f
        private const val MAX_STEP_DT = 0.05f
    }
}

/**
 * Racing start-light gantry stages synced to [Tuning.COUNTDOWN_DURATION_SEC] (2.4s)
 * and [Tuning.COUNTDOWN_LIGHT_SEC] (0.8s) per countdown beat, plus a brief green hold on GO.
 */
enum class StartLightStage(
    val redOneLit: Boolean,
    val redTwoLit: Boolean,
    val amberLit: Boolean,
    val greenLit: Boolean,
) {
    HIDDEN(false, false, false, false),
    RED(true, false, false, false),
    RED_DOUBLE(true, true, false, false),
    AMBER(true, true, true, false),
    GREEN(false, false, false, true),
}

enum class BoostRingStage {
    NONE,
    AMBER,
    GREEN,
}

data class StartLightSnapshot(
    val stage: StartLightStage,
    val redOneLit: Boolean,
    val redTwoLit: Boolean,
    val amberLit: Boolean,
    val greenLit: Boolean,
    val alpha: Float,
    val beatPulse: Float,
)

/**
 * Zero-allocation pure-Kotlin state evaluator for the 4-pod racing start-light gantry
 * (`[RED] [RED] [AMBER] [GREEN]`).
 */
object StartLightState {
    const val GREEN_HOLD_SEC = 0.55f
    const val GREEN_FADE_SEC = 0.25f
    const val GREEN_TOTAL_SEC = GREEN_HOLD_SEC + GREEN_FADE_SEC
    private const val BEAT_PULSE_SEC = 0.22f

    private val SNAP_HIDDEN = StartLightSnapshot(StartLightStage.HIDDEN, false, false, false, false, 0f, 0f)
    private val SNAP_RED_STATIC = StartLightSnapshot(StartLightStage.RED, true, false, false, false, 1f, 0f)
    private val SNAP_RED2_STATIC = StartLightSnapshot(StartLightStage.RED_DOUBLE, true, true, false, false, 1f, 0f)
    private val SNAP_AMBER_STATIC = StartLightSnapshot(StartLightStage.AMBER, true, true, true, false, 1f, 0f)
    private val SNAP_GREEN_STATIC = StartLightSnapshot(StartLightStage.GREEN, false, false, false, true, 1f, 0f)

    fun boostRingStageFor(lightStage: StartLightStage): BoostRingStage = when (lightStage) {
        StartLightStage.AMBER -> BoostRingStage.AMBER
        StartLightStage.GREEN -> BoostRingStage.GREEN
        StartLightStage.RED, StartLightStage.RED_DOUBLE, StartLightStage.HIDDEN -> BoostRingStage.NONE
    }

    /**
     * Pure mapping from simulation state to gantry lighting stage.
     *
     * Countdown timing (`COUNTDOWN_DURATION_SEC = 2.4s`, `COUNTDOWN_LIGHT_SEC = 0.8s`):
     * - `(1.6f, 2.4f]` (beat 3): [StartLightStage.RED] (pod 1 lit)
     * - `(0.8f, 1.6f]` (beat 2): [StartLightStage.RED_DOUBLE] (pods 1+2 lit)
     * - `[0.0f, 0.8f]` (beat 1): [StartLightStage.AMBER] (pods 1+2+3 lit; red+amber ready)
     * - `PLAYING` with [greenHoldRemaining] > 0: [StartLightStage.GREEN] (pod 4 lit)
     * - All other phases (`PAUSED`, menus, results) or expired hold: [StartLightStage.HIDDEN]
     */
    fun stageFor(
        phase: GamePhase,
        countdownRemaining: Float,
        greenHoldRemaining: Float,
    ): StartLightStage = when (phase) {
        GamePhase.COUNTDOWN -> {
            if (countdownRemaining.isNaN()) {
                StartLightStage.RED
            } else {
                val lightSec = Tuning.COUNTDOWN_LIGHT_SEC
                when {
                    countdownRemaining > lightSec * 2f -> StartLightStage.RED
                    countdownRemaining > lightSec -> StartLightStage.RED_DOUBLE
                    else -> StartLightStage.AMBER
                }
            }
        }
        GamePhase.PLAYING -> {
            if (!greenHoldRemaining.isNaN() && greenHoldRemaining > 0f) {
                StartLightStage.GREEN
            } else {
                StartLightStage.HIDDEN
            }
        }
        else -> StartLightStage.HIDDEN
    }

    /**
     * Evaluates the active snapshot without allocating on the hot render path whenever
     * [reducedMotion] is enabled or using [outSnapshot] scratch storage when passed.
     */
    fun evaluate(
        phase: GamePhase,
        countdownRemaining: Float,
        greenHoldRemaining: Float,
        reducedMotion: Boolean,
    ): StartLightSnapshot {
        val stage = stageFor(phase, countdownRemaining, greenHoldRemaining)
        if (stage == StartLightStage.HIDDEN) return SNAP_HIDDEN
        if (reducedMotion) {
            return when (stage) {
                StartLightStage.RED -> SNAP_RED_STATIC
                StartLightStage.RED_DOUBLE -> SNAP_RED2_STATIC
                StartLightStage.AMBER -> SNAP_AMBER_STATIC
                StartLightStage.GREEN -> SNAP_GREEN_STATIC
                StartLightStage.HIDDEN -> SNAP_HIDDEN
            }
        }
        return when (stage) {
            StartLightStage.RED, StartLightStage.RED_DOUBLE, StartLightStage.AMBER -> {
                val pulse = computeBeatPulse(countdownRemaining)
                StartLightSnapshot(
                    stage = stage,
                    redOneLit = true,
                    redTwoLit = stage != StartLightStage.RED,
                    amberLit = stage == StartLightStage.AMBER,
                    greenLit = false,
                    alpha = 1f,
                    beatPulse = pulse,
                )
            }
            StartLightStage.GREEN -> {
                val alpha = (greenHoldRemaining / GREEN_FADE_SEC).coerceIn(0f, 1f)
                StartLightSnapshot(
                    stage = StartLightStage.GREEN,
                    redOneLit = false,
                    redTwoLit = false,
                    amberLit = false,
                    greenLit = true,
                    alpha = alpha,
                    beatPulse = if (greenHoldRemaining > GREEN_TOTAL_SEC - BEAT_PULSE_SEC) {
                        ((greenHoldRemaining - (GREEN_TOTAL_SEC - BEAT_PULSE_SEC)) / BEAT_PULSE_SEC).coerceIn(0f, 1f)
                    } else {
                        0f
                    },
                )
            }
            StartLightStage.HIDDEN -> SNAP_HIDDEN
        }
    }

    fun computeAlpha(
        stage: StartLightStage,
        greenHoldRemaining: Float,
        reducedMotion: Boolean,
    ): Float = when {
        stage == StartLightStage.HIDDEN -> 0f
        reducedMotion || stage != StartLightStage.GREEN -> 1f
        greenHoldRemaining.isNaN() || greenHoldRemaining <= 0f -> 0f
        else -> (greenHoldRemaining / GREEN_FADE_SEC).coerceIn(0f, 1f)
    }

    fun computeBeatPulse(
        stage: StartLightStage,
        countdownRemaining: Float,
        greenHoldRemaining: Float,
        reducedMotion: Boolean,
    ): Float {
        if (reducedMotion || stage == StartLightStage.HIDDEN) return 0f
        return when (stage) {
            StartLightStage.GREEN -> {
                if (greenHoldRemaining.isNaN()) return 0f
                val elapsed = (GREEN_TOTAL_SEC - greenHoldRemaining).coerceAtLeast(0f)
                (1f - elapsed / BEAT_PULSE_SEC).coerceIn(0f, 1f)
            }
            else -> computeBeatPulse(countdownRemaining)
        }
    }

    private fun computeBeatPulse(countdownRemaining: Float): Float {
        if (countdownRemaining.isNaN() || countdownRemaining <= 0f) return 0f
        val lightSec = Tuning.COUNTDOWN_LIGHT_SEC
        val rem = countdownRemaining.coerceIn(0f, Tuning.COUNTDOWN_DURATION_SEC)
        val beatStart = when {
            rem > lightSec * 2f -> lightSec * 3f
            rem > lightSec -> lightSec * 2f
            else -> lightSec
        }
        val elapsedInBeat = (beatStart - rem).coerceAtLeast(0f)
        return (1f - elapsedInBeat / BEAT_PULSE_SEC).coerceIn(0f, 1f)
    }
}

typealias MedalTier = com.happypuppy.neonapex.sim.MedalTier
typealias MedalThresholds = com.happypuppy.neonapex.sim.MedalThresholds

data class ResultsSummary(
    val levelIndex: Int,
    val levelName: String,
    val medal: MedalTier,
    val finishTimeSec: Float,
    val bestLapSec: Float,
    val timeRemainingSec: Float,
    val timeBonusScore: Int,
    val cleanLapBonusScore: Int,
    val cleanLaps: Int,
    val nearMissCount: Int,
    val bestComboMultiplier: Int,
    val totalScore: Int,
    val isNewBest: Boolean,
    val isNewBestTime: Boolean,
    val isNewBestScore: Boolean,
    val unlockedNextTrackName: String? = null,
    val unlockedGarageItems: List<String> = emptyList(),
    val isTimeTrial: Boolean = false,
    val ghostSaved: Boolean = false,
    val isEndless: Boolean = false,
    val endlessDistanceM: Int = 0,
    val endlessBestDistanceM: Int = 0,
    val endlessTierReached: Int = 1,
)

/**
 * Runtime view-model of track records & unlocks, backed by [com.happypuppy.neonapex.sim.SaveManager].
 * Enforces Bronze-or-better unlock progression across all 6 Tour circuits.
 */
class SessionRecords {
    private val bestTimesByLevel = HashMap<Int, Float>()
    private val bestLapsByLevel = HashMap<Int, Float>()
    private val bestScoresByLevel = HashMap<Int, Int>()
    private val bestMedalsByLevel = HashMap<Int, MedalTier>()
    private val ttBestTimesByLevel = HashMap<Int, Float>()
    private val ghostAvailableLevels = HashSet<Int>()
    private val clearedLevelIndices = HashSet<Int>()
    private val explicitUnlockedIndices = HashSet<Int>().apply { add(0) }
    var endlessRecord: EndlessRecord = EndlessRecord()
        private set
    var garageSave: GarageSave = GarageSave()
        private set
    var saveDataSnapshot: SaveData = SaveData.default()
        private set

    fun recordClear(
        level: LevelDefinition,
        finishTimeSec: Float,
        bestLapSec: Float,
        timeRemainingSec: Float,
        timeBonusScore: Int,
        cleanLapBonusScore: Int,
        cleanLaps: Int,
        nearMissCount: Int,
        bestComboMultiplier: Int,
        totalScore: Int,
        levels: List<LevelDefinition> = Levels.all,
    ): ResultsSummary {
        val prevBestTime = bestTimesByLevel[level.index]
        val prevBestLap = bestLapsByLevel[level.index]
        val prevBestScore = bestScoresByLevel[level.index]

        val isNewBestTime = prevBestTime == null || finishTimeSec < prevBestTime
        val isNewBestScore = prevBestScore == null || totalScore > prevBestScore

        if (isNewBestTime) bestTimesByLevel[level.index] = finishTimeSec
        if (bestLapSec > 0f && (prevBestLap == null || bestLapSec < prevBestLap)) {
            bestLapsByLevel[level.index] = bestLapSec
        }
        if (isNewBestScore) bestScoresByLevel[level.index] = totalScore

        val medal = MedalThresholds.forLevel(level).evaluate(finishTimeSec)
        val prevMedal = bestMedalsByLevel[level.index]
        if (prevMedal == null || medal.ordinal > prevMedal.ordinal) {
            bestMedalsByLevel[level.index] = medal
        }

        var unlockedNextTrackName: String? = null
        if (medal.qualifiesForUnlock) {
            val wasCleared = clearedLevelIndices.contains(level.index)
            clearedLevelIndices.add(level.index)
            val nextLevel = levels.getOrNull(level.index + 1)
            if (nextLevel != null) {
                val wasUnlocked = isUnlocked(nextLevel.index)
                explicitUnlockedIndices.add(nextLevel.index)
                if (!wasCleared && !wasUnlocked) {
                    unlockedNextTrackName = nextLevel.name
                }
            }
        }

        return ResultsSummary(
            levelIndex = level.index,
            levelName = level.name,
            medal = medal,
            finishTimeSec = finishTimeSec,
            bestLapSec = bestLapSec,
            timeRemainingSec = timeRemainingSec,
            timeBonusScore = timeBonusScore,
            cleanLapBonusScore = cleanLapBonusScore,
            cleanLaps = cleanLaps,
            nearMissCount = nearMissCount,
            bestComboMultiplier = bestComboMultiplier,
            totalScore = totalScore,
            isNewBest = isNewBestTime || isNewBestScore,
            isNewBestTime = isNewBestTime,
            isNewBestScore = isNewBestScore,
            unlockedNextTrackName = unlockedNextTrackName,
        )
    }

    fun hydrateFromSaveData(saveData: SaveData, levels: List<LevelDefinition> = Levels.all) {
        clearAll()
        saveDataSnapshot = saveData
        endlessRecord = saveData.endless
        garageSave = saveData.garage
        for (lvl in levels) {
            val rec = saveData.trackRecordFor(lvl)
            if (rec.unlocked) explicitUnlockedIndices.add(lvl.index)
            if (rec.cleared) clearedLevelIndices.add(lvl.index)
            rec.bestTimeSec?.let { bestTimesByLevel[lvl.index] = it }
            rec.bestLapSec?.let { bestLapsByLevel[lvl.index] = it }
            rec.bestScore?.let { bestScoresByLevel[lvl.index] = it }
            if (rec.bestMedal != MedalTier.NONE) {
                bestMedalsByLevel[lvl.index] = rec.bestMedal
            }
            saveData.timeTrialBestTimeFor(lvl)?.let { ttBestTimesByLevel[lvl.index] = it }
            if (saveData.ghostFor(lvl)?.isValid == true) {
                ghostAvailableLevels.add(lvl.index)
            }
        }
    }

    fun loadPersistedRecord(
        levelIndex: Int,
        cleared: Boolean,
        bestTimeSec: Float?,
        bestScore: Int?,
        bestMedal: MedalTier?,
        bestLapSec: Float? = null,
        unlocked: Boolean = levelIndex == 0,
    ) {
        if (unlocked) explicitUnlockedIndices.add(levelIndex)
        val qualifies = when {
            bestMedal != null -> bestMedal.qualifiesForUnlock
            else -> cleared
        }
        if (qualifies) {
            clearedLevelIndices.add(levelIndex)
            explicitUnlockedIndices.add(levelIndex + 1)
        }
        if (bestTimeSec != null && bestTimeSec > 0f) bestTimesByLevel[levelIndex] = bestTimeSec
        if (bestLapSec != null && bestLapSec > 0f) bestLapsByLevel[levelIndex] = bestLapSec
        if (bestScore != null && bestScore > 0) bestScoresByLevel[levelIndex] = bestScore
        if (bestMedal != null && bestMedal != MedalTier.NONE) bestMedalsByLevel[levelIndex] = bestMedal
    }

    fun clearAll() {
        bestTimesByLevel.clear()
        bestLapsByLevel.clear()
        bestScoresByLevel.clear()
        bestMedalsByLevel.clear()
        ttBestTimesByLevel.clear()
        ghostAvailableLevels.clear()
        clearedLevelIndices.clear()
        explicitUnlockedIndices.clear()
        explicitUnlockedIndices.add(0)
        endlessRecord = EndlessRecord()
        garageSave = GarageSave()
        saveDataSnapshot = SaveData.default()
    }

    fun isCleared(levelIndex: Int): Boolean = clearedLevelIndices.contains(levelIndex)

    fun isUnlocked(levelIndex: Int): Boolean =
        explicitUnlockedIndices.contains(levelIndex) ||
            TrackUnlockRules.isUnlocked(levelIndex, clearedLevelIndices)

    fun unlockedCount(levels: List<LevelDefinition>): Int =
        levels.count { isUnlocked(it.index) }

    fun bestTimeFor(levelIndex: Int): Float? = bestTimesByLevel[levelIndex]
    fun bestLapFor(levelIndex: Int): Float? = bestLapsByLevel[levelIndex]
    fun bestScoreFor(levelIndex: Int): Int? = bestScoresByLevel[levelIndex]
    fun bestMedalFor(levelIndex: Int): MedalTier? = bestMedalsByLevel[levelIndex]
    fun timeTrialBestFor(levelIndex: Int): Float? = ttBestTimesByLevel[levelIndex]
    fun hasGhostFor(levelIndex: Int): Boolean = ghostAvailableLevels.contains(levelIndex)
}
