package com.happypuppy.neonapex

import com.badlogic.gdx.ApplicationAdapter
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import com.badlogic.gdx.graphics.GL20
import com.happypuppy.neonapex.audio.SoundEngine
import com.happypuppy.neonapex.gfx.GlContextGenerationObserver
import com.happypuppy.neonapex.gfx.GlContextReloadTracker
import com.happypuppy.neonapex.gfx.NeonApexRenderer
import com.happypuppy.neonapex.sim.AppBuildInfo
import com.happypuppy.neonapex.sim.BackResult
import com.happypuppy.neonapex.sim.CameraMode
import com.happypuppy.neonapex.sim.ColorGradeOverride
import com.happypuppy.neonapex.sim.ControlInput
import com.happypuppy.neonapex.sim.FrameTelemetry
import com.happypuppy.neonapex.sim.GameEvent
import com.happypuppy.neonapex.sim.GameMode
import com.happypuppy.neonapex.sim.GamePhase
import com.happypuppy.neonapex.sim.GameStateMachine
import com.happypuppy.neonapex.sim.GarageCatalog
import com.happypuppy.neonapex.sim.GarageCategory
import com.happypuppy.neonapex.sim.GpuTierClassifier
import com.happypuppy.neonapex.sim.HapticKind
import com.happypuppy.neonapex.sim.Levels
import com.happypuppy.neonapex.sim.MedalTier
import com.happypuppy.neonapex.sim.PlatformCallbacks
import com.happypuppy.neonapex.sim.QualityTier
import com.happypuppy.neonapex.sim.RacingSimulation
import com.happypuppy.neonapex.sim.RadioStation
import com.happypuppy.neonapex.sim.RenderConfig
import com.happypuppy.neonapex.sim.SafeAreaInsets
import com.happypuppy.neonapex.sim.SaveLoadStatus
import com.happypuppy.neonapex.sim.SaveManager
import com.happypuppy.neonapex.sim.Tuning
import com.happypuppy.neonapex.ui.EdgeSteerGuideState
import com.happypuppy.neonapex.ui.HudAction
import com.happypuppy.neonapex.ui.HudOverlay
import com.happypuppy.neonapex.ui.OnboardingCueState
import com.happypuppy.neonapex.ui.ResultsSummary
import com.happypuppy.neonapex.ui.SessionRecords
import com.happypuppy.neonapex.ui.SplashIntroState
import kotlin.math.abs

class NeonApexGame(
    private val buildInfo: AppBuildInfo = AppBuildInfo.UNKNOWN,
    private val callbacks: PlatformCallbacks = PlatformCallbacks(),
) : ApplicationAdapter() {
    constructor(onExitRequested: () -> Unit) : this(
        buildInfo = AppBuildInfo.UNKNOWN,
        callbacks = PlatformCallbacks(onExitRequested = onExitRequested),
    )
    val stateMachine = GameStateMachine(initialPhase = GamePhase.SPLASH)

    private lateinit var sim: RacingSimulation
    private lateinit var renderer: NeonApexRenderer
    private lateinit var hud: HudOverlay
    private lateinit var soundEngine: SoundEngine
    private lateinit var saveManager: SaveManager
    private val contextReloadTracker = GlContextReloadTracker()
    private lateinit var hudContextObserver: GlContextGenerationObserver
    private val config = RenderConfig()
    private val attractConfig = RenderConfig(autopilot = true)
    private val telemetry = FrameTelemetry()
    private val sessionRecords = SessionRecords()
    private val splashIntro = SplashIntroState()
    private lateinit var onboardingCue: OnboardingCueState
    private lateinit var edgeSteerGuide: EdgeSteerGuideState
    private var lastResultsSummary: ResultsSummary? = null
    private var lastClearedLevelTimeBonus: Int = 0
    private var lastClearedCleanBonus: Int = 0
    private var lastClearedCleanLaps: Int = 0
    private var levelEntryScore: Int = 0
    private var attractClock: Float = 0f
    private var hitstopTimer: Float = 0f
    private var splashFramesDrawn: Int = 0
    private var titleTouchGuardTimer: Float = 0f
    private var prevPhaseForOnboarding: GamePhase = GamePhase.SPLASH

    @Volatile
    private var systemReducedMotion: Boolean = false

    @Volatile
    private var safeAreaInsets: SafeAreaInsets = SafeAreaInsets.ZERO
    private var appliedInsets: SafeAreaInsets = SafeAreaInsets.ZERO

    fun setSystemReducedMotion(enabled: Boolean) {
        systemReducedMotion = enabled
    }

    fun isReducedMotion(): Boolean = systemReducedMotion || config.reducedMotion

    fun updateSafeAreaInsets(leftPx: Int, topPx: Int, rightPx: Int, bottomPx: Int) {
        safeAreaInsets = SafeAreaInsets(leftPx, topPx, rightPx, bottomPx).sanitized()
    }

    fun currentSafeAreaInsets(): SafeAreaInsets = safeAreaInsets

    override fun create() {
        Gdx.input.setCatchKey(Input.Keys.BACK, true)

        val startLevel = Levels.all.first()
        sim = RacingSimulation(level = startLevel)
        sim.setPhase(GamePhase.SPLASH)
        applyLevelVisualDefaults()

        hud = HudOverlay(contextReloadTracker)
        hudContextObserver = contextReloadTracker.createObserver()
        hud.setBuildInfo(buildInfo)
        splashIntro.reset()
        splashFramesDrawn = 0
        loadPersistedState()
        applyLevelVisualDefaults()
        prevPhaseForOnboarding = stateMachine.phase

        appliedInsets = safeAreaInsets
        hud.resize(Gdx.graphics.width, Gdx.graphics.height, appliedInsets)
    }

    /**
     * Initializes heavy 3D shaders/meshes and audio synthesizer after the first splash frame is
     * presented so cold launch transitions immediately from the OS splash to the Happy Puppy intro
     * with no blank gap while warming up the 3D scene behind it.
     */
    private fun ensureHeavySystemsInitialized() {
        if (!::renderer.isInitialized) {
            renderer = NeonApexRenderer(sim, contextReloadTracker)
            renderer.resize(Gdx.graphics.width, Gdx.graphics.height)
        }
        if (!::soundEngine.isInitialized) {
            soundEngine = SoundEngine()
        }
    }

    override fun resize(width: Int, height: Int) {
        if (::renderer.isInitialized) renderer.resize(width, height)
        if (::hud.isInitialized) {
            appliedInsets = safeAreaInsets
            hud.resize(width, height, appliedInsets)
        }
    }

    override fun render() {
        if (::hudContextObserver.isInitialized && hudContextObserver.consumeReload()) {
            hud.onContextLost()
        }

        val currentInsets = safeAreaInsets
        if (currentInsets != appliedInsets) {
            appliedInsets = currentInsets
            hud.setSafeAreaInsets(currentInsets)
        }

        if (Gdx.input.isKeyJustPressed(Input.Keys.BACK) ||
            Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)
        ) {
            handleBackPressed()
        }

        val dt = Gdx.graphics.deltaTime
        val reducedMotion = isReducedMotion()

        // Studio intro phase: instant dark #0B1020 canvas, tap-to-skip, zero passthrough.
        if (stateMachine.phase == GamePhase.SPLASH) {
            if (splashFramesDrawn >= 1 && (!::renderer.isInitialized || !::soundEngine.isInitialized)) {
                ensureHeavySystemsInitialized()
                // Do not jump splash timer forward due to one-time shader/audio init frame.
                hud.render(
                    sim = sim,
                    config = config,
                    telemetry = telemetry,
                    phase = GamePhase.SPLASH,
                    results = null,
                    onboarding = null,
                    splashState = splashIntro,
                    reducedMotion = reducedMotion,
                )
                return
            }
            hud.pollInput(config, sim, GamePhase.SPLASH, onboardingCue)
            val skipped = hud.consumeAction() == HudAction.SKIP_SPLASH
            val finished = splashIntro.update(dt)
            if (skipped || finished) {
                enterTitleScreen()
                // Do not poll Title input on the same frame Splash exited (blocks touch passthrough).
                renderer.render(attractConfig, telemetry, reducedMotion = reducedMotion)
                hud.render(
                    sim = sim,
                    config = config,
                    telemetry = telemetry,
                    phase = GamePhase.TITLE,
                    results = null,
                    onboarding = null,
                    splashState = splashIntro,
                    reducedMotion = reducedMotion,
                )
                return
            } else {
                if (::soundEngine.isInitialized) {
                    soundEngine.updateEngine(
                        speedRatio = 0f,
                        isBoosting = false,
                        isPlaying = false,
                        muted = config.muted,
                        radioStation = RadioStation.OFF,
                    )
                }
                hud.render(
                    sim = sim,
                    config = config,
                    telemetry = telemetry,
                    phase = GamePhase.SPLASH,
                    results = null,
                    onboarding = null,
                    splashState = splashIntro,
                    reducedMotion = reducedMotion,
                )
                splashFramesDrawn++
                return
            }
        }

        ensureHeavySystemsInitialized()

        val dtClamped = dt.coerceIn(0f, 0.05f)
        if (titleTouchGuardTimer > 0f) {
            titleTouchGuardTimer = (titleTouchGuardTimer - dtClamped).coerceAtLeast(0f)
        }
        val rawInput = if (stateMachine.phase == GamePhase.TITLE && titleTouchGuardTimer > 0f) {
            // Brief guard after Splash -> Title prevents queued skip taps from triggering PLAY.
            ControlInput()
        } else {
            hud.pollInput(config, sim, stateMachine.phase, onboardingCue, sessionRecords)
        }
        if (hud.consumeSettingsDirty()) {
            saveSettings()
        }
        handleHudAction(hud.consumeAction())

        val inTitle = stateMachine.phase == GamePhase.TITLE
        val inGarage = stateMachine.phase == GamePhase.GARAGE
        if (inTitle) {
            attractClock += dt.coerceIn(0f, 0.05f)
            sim.stepAttractMode(dt)
            syncAttractConfig()
        } else if (!inGarage) {
            val isolatedInput = if (stateMachine.phase == GamePhase.COUNTDOWN) {
                // Allow only Boost timing input during 3-2-1-GO while steering/brake stay strictly neutral.
                ControlInput(boost = rawInput.boost)
            } else {
                stateMachine.filterDrivingInput(rawInput)
            }
            val simDt = if (hitstopTimer > 0f && !isReducedMotion() && !config.reducedShake) {
                hitstopTimer = (hitstopTimer - dtClamped).coerceAtLeast(0f)
                0f
            } else {
                hitstopTimer = 0f
                dt
            }
            sim.step(
                rawDt = simDt,
                input = isolatedInput,
                autopilot = config.autopilot && stateMachine.canAcceptDrivingInput,
                steerSensitivity = config.steerSensitivity.multiplier,
            )
            stateMachine.syncFromSimulation(sim.phase)
            dispatchAudioEvents()

            if (::onboardingCue.isInitialized) {
                if (stateMachine.phase == GamePhase.PLAYING && prevPhaseForOnboarding != GamePhase.PLAYING) {
                    onboardingCue.onEnterPlaying()
                    if (::edgeSteerGuide.isInitialized) {
                        edgeSteerGuide.onEnterPlaying(isNewRace = prevPhaseForOnboarding != GamePhase.PAUSED)
                    }
                }
                if (stateMachine.phase == GamePhase.PLAYING) {
                    val dtStep = dt.coerceIn(0f, 0.05f)
                    onboardingCue.update(
                        dt = dtStep,
                        steered = abs(isolatedInput.steer) > 0.1f,
                        boostedOrBraked = isolatedInput.boost || isolatedInput.brake,
                    )
                    if (::edgeSteerGuide.isInitialized && config.controlLayout == com.happypuppy.neonapex.sim.ControlLayout.EDGE_STEER) {
                        edgeSteerGuide.update(
                            dt = dtStep,
                            leftHeld = hud.isLeftHeld(),
                            rightHeld = hud.isRightHeld(),
                            reducedMotion = reducedMotion,
                        )
                    }
                }
                if (onboardingCue.consumeSeenPersistedFlag()) {
                    if (::saveManager.isInitialized) {
                        saveManager.markOnboardingSeen(true)
                    }
                }
                prevPhaseForOnboarding = stateMachine.phase
            }
        }

        hud.pollGestureExclusionUpdate(stateMachine.phase, config)?.let { rects ->
            callbacks.onGestureExclusionChanged(rects)
        }

        soundEngine.updateEngine(
            speedRatio = (sim.speed / Tuning.MAX_BOOST_SPEED).coerceIn(0f, 1f),
            isBoosting = sim.isBoosting,
            isPlaying = stateMachine.phase == GamePhase.PLAYING,
            muted = config.muted,
            radioStation = config.radioStation,
            musicVolume = config.musicVolume,
            sfxVolume = config.sfxVolume,
            isDrifting = sim.isDrifting,
            isSlipstreaming = sim.isSlipstreaming,
        )

        val renderCfg = if (inTitle) attractConfig else config
        renderer.render(
            config = renderCfg,
            telemetry = telemetry,
            reducedMotion = reducedMotion,
            garageShowcase = inGarage,
        )
        hud.render(
            sim = sim,
            config = config,
            telemetry = telemetry,
            phase = stateMachine.phase,
            results = lastResultsSummary,
            onboarding = onboardingCue,
            splashState = splashIntro,
            reducedMotion = reducedMotion,
            records = sessionRecords,
            edgeGuide = if (::edgeSteerGuide.isInitialized) edgeSteerGuide else null,
        )
    }

    private fun enterTitleScreen() {
        ensureHeavySystemsInitialized()
        lastResultsSummary = null
        attractClock = 0f
        hitstopTimer = 0f
        titleTouchGuardTimer = TITLE_TOUCH_GUARD_SEC
        stateMachine.transitionTo(GamePhase.TITLE)
        if (::sim.isInitialized) {
            sim.reset(0)
            sim.setPhase(GamePhase.TITLE)
            applyLevelVisualDefaults()
        }
        if (::renderer.isInitialized) {
            renderer.setSimulation(sim)
        }
        syncAttractConfig()
    }

    private fun syncAttractConfig() {
        attractConfig.proceduralInstancing = config.proceduralInstancing
        attractConfig.pbrTextures = config.pbrTextures
        attractConfig.planarReflections = config.planarReflections
        attractConfig.emissiveBloom = config.emissiveBloom
        attractConfig.volumetricLight = config.volumetricLight
        attractConfig.colorGrading = config.colorGrading
        attractConfig.gradePreset = config.gradePreset
        attractConfig.qualityTier = config.qualityTier
        attractConfig.colorGradeOverride = config.colorGradeOverride
        attractConfig.carAppearance = config.carAppearance
        attractConfig.unlockedLutIds = config.unlockedLutIds
        attractConfig.reducedMotion = config.reducedMotion
        attractConfig.reducedShake = config.reducedShake
        attractConfig.reducedChromaticAberration = config.reducedChromaticAberration
        attractConfig.daytime = config.daytime
        attractConfig.dayFactor = config.dayFactor
        attractConfig.autopilot = true
        attractConfig.cameraMode = if (isReducedMotion()) {
            CameraMode.CHASE
        } else {
            // Smoothly alternate Chase and Orbit camera angles during live attract mode.
            if (((attractClock / ATTRACT_CAMERA_CYCLE_SEC).toInt() % 2) == 0) {
                CameraMode.CHASE
            } else {
                CameraMode.CINEMATIC
            }
        }
    }

    fun handleBackPressed(): BackResult {
        if (::hud.isInitialized && hud.dismissSubModal()) {
            triggerHaptic(HapticKind.TAP)
            return BackResult.Consumed
        }
        val wasInGarage = stateMachine.phase == GamePhase.GARAGE
        val result = stateMachine.handleBack()
        if (wasInGarage && stateMachine.phase != GamePhase.GARAGE) {
            restoreEquippedGarageAppearance()
        }
        if (::sim.isInitialized) {
            syncSimulationToStateMachine()
        }
        if (result is BackResult.ExitApp) {
            callbacks.onExitRequested()
        }
        return result
    }

    private fun restoreEquippedGarageAppearance() {
        if (::saveManager.isInitialized) {
            config.applyGarageSelection(saveManager.current.garage)
        }
        applyLevelVisualDefaults()
    }

    private fun attachGhostIfTimeTrial(targetSim: RacingSimulation) {
        if (targetSim.gameMode == GameMode.TIME_TRIAL && ::saveManager.isInitialized) {
            targetSim.setGhostReplay(saveManager.current.ghostFor(targetSim.level))
        } else {
            targetSim.setGhostReplay(null)
        }
    }

    private fun handleHudAction(action: HudAction) {
        when (action) {
            HudAction.NONE -> Unit
            HudAction.SKIP_SPLASH -> enterTitleScreen()
            HudAction.PAUSE -> {
                if (stateMachine.pause()) {
                    sim.pause()
                    playUiBackSfx()
                    triggerHaptic(HapticKind.TAP)
                }
            }
            HudAction.RESUME -> {
                if (stateMachine.resumeFromPause()) {
                    sim.resumeFromPause(stateMachine.phase)
                    playUiConfirmSfx()
                    triggerHaptic(HapticKind.TAP)
                }
            }
            HudAction.RESTART, HudAction.RETRY -> {
                lastResultsSummary = null
                hitstopTimer = 0f
                val mode = sim.gameMode
                if (mode == GameMode.TIME_TRIAL || mode == GameMode.ENDLESS) {
                    sim = RacingSimulation(level = sim.level, gameMode = mode)
                    attachGhostIfTimeTrial(sim)
                }
                stateMachine.transitionTo(GamePhase.COUNTDOWN)
                sim.startCountdown(levelEntryScore)
                renderer.setSimulation(sim)
                playUiConfirmSfx()
                triggerHaptic(HapticKind.TAP)
            }
            HudAction.SETTINGS -> {
                stateMachine.transitionTo(GamePhase.SETTINGS)
                playUiTapSfx()
                triggerHaptic(HapticKind.TAP)
            }
            HudAction.TRACKS -> {
                lastResultsSummary = null
                if (stateMachine.transitionTo(GamePhase.TRACK_SELECT)) {
                    sim.setPhase(GamePhase.TRACK_SELECT)
                    hud.syncTrackSelection(sim.level.index)
                    playUiTapSfx()
                    triggerHaptic(HapticKind.TAP)
                }
            }
            HudAction.GARAGE -> {
                if (stateMachine.transitionTo(GamePhase.GARAGE)) {
                    sim.setPhase(GamePhase.GARAGE)
                    hud.syncGarageSelection(config, sessionRecords)
                    playUiTapSfx()
                    triggerHaptic(HapticKind.TAP)
                }
            }
            HudAction.GARAGE_PREVIEW -> {
                playUiTapSfx()
                triggerHaptic(HapticKind.TAP)
            }
            HudAction.GARAGE_EQUIP -> {
                val cat = hud.selectedGarageCategory()
                val itemId = hud.selectedGarageItemId()
                if (cat == GarageCategory.LUT) {
                    val lutItem = GarageCatalog.byId(itemId)
                    val preset = lutItem?.lutPreset
                    if (preset != null && GarageCatalog.isLutUnlocked(preset, config.unlockedLutIds)) {
                        val override = ColorGradeOverride.entries.firstOrNull { it.toPresetOrNull() == preset }
                        if (override != null) {
                            config.colorGradeOverride = override
                        }
                        config.gradePreset = preset
                        saveSettings()
                        playUiConfirmSfx()
                        triggerHaptic(HapticKind.CHECKPOINT)
                    }
                } else if (::saveManager.isInitialized && saveManager.equipGarageItem(cat, itemId)) {
                    sessionRecords.hydrateFromSaveData(saveManager.current)
                    config.applyGarageSelection(saveManager.current.garage)
                    playUiConfirmSfx()
                    triggerHaptic(HapticKind.CHECKPOINT)
                }
            }
            HudAction.ABOUT -> {
                if (stateMachine.transitionTo(GamePhase.ABOUT)) {
                    sim.setPhase(GamePhase.ABOUT)
                    playUiTapSfx()
                    triggerHaptic(HapticKind.TAP)
                }
            }
            HudAction.HELP -> {
                if (::onboardingCue.isInitialized) {
                    onboardingCue.reopenFromHelp()
                }
                if (::edgeSteerGuide.isInitialized) {
                    edgeSteerGuide.reopenFromHelp()
                }
                if (stateMachine.phase == GamePhase.SETTINGS) {
                    stateMachine.returnToParent()
                }
                if (stateMachine.phase == GamePhase.PAUSED && stateMachine.resumeFromPause()) {
                    sim.resumeFromPause(stateMachine.phase)
                }
                playUiTapSfx()
                triggerHaptic(HapticKind.TAP)
            }
            HudAction.NEXT_LEVEL -> {
                lastResultsSummary = null
                hitstopTimer = 0f
                advanceOrRestartLevels()
                playUiConfirmSfx()
                triggerHaptic(HapticKind.TAP)
            }
            HudAction.PLAY -> {
                lastResultsSummary = null
                hitstopTimer = 0f
                levelEntryScore = 0
                val launchMode = config.gameMode
                if (launchMode == GameMode.PIPELINE_SHOWCASE) {
                    config.showcaseMode = true
                    hud.inspectorOpen = true
                }
                val targetIdx = if (launchMode == GameMode.ENDLESS || launchMode == GameMode.PIPELINE_SHOWCASE) {
                    sim.level.index.coerceIn(0, Levels.all.lastIndex)
                } else {
                    Levels.all.indexOfLast { sessionRecords.isUnlocked(it.index) }
                        .coerceAtLeast(0)
                }
                sim = RacingSimulation(level = Levels.all[targetIdx], gameMode = launchMode)
                attachGhostIfTimeTrial(sim)
                stateMachine.transitionTo(GamePhase.COUNTDOWN)
                sim.startCountdown(0)
                applyLevelVisualDefaults()
                renderer.setSimulation(sim)
                playUiConfirmSfx()
                triggerHaptic(HapticKind.TAP)
            }
            HudAction.PLAY_SELECTED_TRACK -> {
                val targetIdx = hud.selectedTrackIndex().coerceIn(0, Levels.all.lastIndex)
                if (sessionRecords.isUnlocked(targetIdx)) {
                    lastResultsSummary = null
                    hitstopTimer = 0f
                    levelEntryScore = 0
                    val chosenLevel = Levels.all[targetIdx]
                    val launchMode = if (config.gameMode.isRaceSelectable) config.gameMode else GameMode.ARCADE_TOUR
                    sim = RacingSimulation(level = chosenLevel, gameMode = launchMode)
                    attachGhostIfTimeTrial(sim)
                    stateMachine.transitionTo(GamePhase.COUNTDOWN)
                    sim.startCountdown(0)
                    applyLevelVisualDefaults()
                    renderer.setSimulation(sim)
                    playUiConfirmSfx()
                    triggerHaptic(HapticKind.TAP)
                }
            }
            HudAction.RESET_PROGRESS -> {
                if (::saveManager.isInitialized) {
                    saveManager.resetProgress(preserveSettings = true)
                    sessionRecords.hydrateFromSaveData(saveManager.current)
                    config.applyGarageSelection(saveManager.current.garage)
                } else {
                    sessionRecords.clearAll()
                }
                lastResultsSummary = null
                onboardingCue = OnboardingCueState(initialSeen = false)
                edgeSteerGuide = EdgeSteerGuideState(initialSeen = false)
                hud.notifyProgressReset()
                playUiBackSfx()
                triggerHaptic(HapticKind.COLLISION)
            }
            HudAction.OPEN_PRIVACY -> {
                playUiTapSfx()
                triggerHaptic(HapticKind.TAP)
                callbacks.onOpenPrivacyPolicy()
            }
            HudAction.RATE_APP -> {
                playUiTapSfx()
                triggerHaptic(HapticKind.TAP)
                callbacks.onRateApp()
            }
            HudAction.COLOR_GRADE_CHANGED -> {
                applyLevelVisualDefaults()
                playUiTapSfx()
                triggerHaptic(HapticKind.TAP)
            }
            HudAction.UI_TAP_HAPTIC -> {
                playUiTapSfx()
                triggerHaptic(HapticKind.TAP)
            }
            HudAction.HOME -> {
                enterTitleScreen()
                playUiTapSfx()
                triggerHaptic(HapticKind.TAP)
            }
            HudAction.BACK -> {
                handleBackPressed()
                playUiBackSfx()
                triggerHaptic(HapticKind.TAP)
            }
        }
    }

    private fun playUiTapSfx() {
        if (::soundEngine.isInitialized) soundEngine.playUiTap()
    }

    private fun playUiConfirmSfx() {
        if (::soundEngine.isInitialized) soundEngine.playUiConfirm()
    }

    private fun playUiBackSfx() {
        if (::soundEngine.isInitialized) soundEngine.playUiBack()
    }

    private fun syncSimulationToStateMachine() {
        when (stateMachine.phase) {
            GamePhase.PAUSED -> sim.pause()
            GamePhase.PLAYING, GamePhase.COUNTDOWN -> {
                if (sim.phase == GamePhase.PAUSED) {
                    sim.resumeFromPause(stateMachine.phase)
                } else {
                    sim.setPhase(stateMachine.phase)
                }
            }
            else -> sim.setPhase(stateMachine.phase)
        }
    }

    private fun advanceOrRestartLevels() {
        val mode = sim.gameMode
        if (mode == GameMode.TIME_TRIAL) {
            sim = RacingSimulation(level = sim.level, gameMode = GameMode.TIME_TRIAL)
            attachGhostIfTimeTrial(sim)
            stateMachine.transitionTo(GamePhase.COUNTDOWN)
            sim.startCountdown(0)
            applyLevelVisualDefaults()
            renderer.setSimulation(sim)
            return
        }
        if (sim.hasNextLevel() && sessionRecords.isUnlocked(sim.level.index + 1)) {
            val nextLevel = Levels.all[sim.level.index + 1]
            levelEntryScore = sim.score
            sim = RacingSimulation(level = nextLevel, gameMode = mode)
        } else if (!sim.hasNextLevel()) {
            levelEntryScore = 0
            sim = RacingSimulation(level = Levels.all.first(), gameMode = mode)
        }
        stateMachine.transitionTo(GamePhase.COUNTDOWN)
        sim.startCountdown(levelEntryScore)
        applyLevelVisualDefaults()
        renderer.setSimulation(sim)
    }

    private fun applyLevelVisualDefaults() {
        config.daytime = sim.level.defaultDaytime
        config.dayFactor = sim.level.defaultDayFactor
        config.gradePreset = config.effectiveGradePreset(sim.level.defaultPreset)
    }

    private fun triggerHaptic(kind: HapticKind) {
        if (config.hapticsEnabled) {
            callbacks.onVibrate(kind)
        }
    }

    private fun dispatchAudioEvents() {
        val events = sim.drainEvents()
        for (ev in events) {
            when (ev) {
                is GameEvent.CountdownTick -> {
                    soundEngine.playCountdownTick(ev.secondsLeft)
                    triggerHaptic(HapticKind.COUNTDOWN)
                }
                is GameEvent.LaunchBoost -> {
                    soundEngine.playLaunchBoost()
                    renderer.triggerBoostImpulse(0.45f)
                    renderer.triggerShake(0.28f)
                    triggerHaptic(HapticKind.BOOST)
                }
                is GameEvent.LaunchWheelSpin -> {
                    soundEngine.playGuardrailScrape(0.6f)
                    triggerHaptic(HapticKind.TAP)
                }
                is GameEvent.CheckpointExtended -> {
                    soundEngine.playCheckpoint()
                    renderer.triggerCheckpointBurst()
                    triggerHaptic(HapticKind.CHECKPOINT)
                }
                GameEvent.BoostPadHit -> {
                    soundEngine.playBoostPad()
                    renderer.triggerBoostImpulse(0.30f)
                    renderer.triggerShake(0.20f)
                    triggerHaptic(HapticKind.BOOST)
                }
                is GameEvent.NearMiss -> {
                    soundEngine.playNearMiss(ev.multiplier)
                    triggerHaptic(HapticKind.NEAR_MISS)
                }
                is GameEvent.ComboReset -> Unit
                is GameEvent.SlipstreamActive -> {
                    if (ev.active) {
                        soundEngine.playSlipstream()
                    }
                }
                is GameEvent.GuardrailScrape -> {
                    if (::edgeSteerGuide.isInitialized &&
                        config.controlLayout == com.happypuppy.neonapex.sim.ControlLayout.EDGE_STEER
                    ) {
                        edgeSteerGuide.onGuardrailScrape(active = ev.active, side = ev.side)
                    }
                    if (ev.active) {
                        soundEngine.playGuardrailScrape(ev.speedRatio)
                        renderer.triggerShake(0.10f)
                    }
                }
                GameEvent.Collision -> {
                    soundEngine.playCollision()
                    renderer.triggerCollisionBurst()
                    renderer.triggerBoostImpulse(0.22f)
                    renderer.triggerShake(0.48f)
                    if (!isReducedMotion() && !config.reducedShake) {
                        hitstopTimer = HITSTOP_COLLISION_SEC
                    }
                    triggerHaptic(HapticKind.COLLISION)
                }
                is GameEvent.RivalTelegraph -> Unit
                is GameEvent.CleanLapBonus -> Unit
                is GameEvent.LapCompleted -> soundEngine.playLapComplete()
                is GameEvent.LevelCleared -> {
                    lastClearedLevelTimeBonus = ev.timeBonusScore
                    lastClearedCleanBonus = ev.cleanLapBonusScore
                    lastClearedCleanLaps = ev.cleanLaps
                    val summary = if (sim.gameMode == GameMode.TIME_TRIAL) {
                        val ttOutcome = if (::saveManager.isInitialized) {
                            saveManager.recordTimeTrialFinish(
                                level = sim.level,
                                finishTimeSec = sim.elapsedTime,
                                bestLapSec = sim.bestLapTime,
                                ghostReplay = sim.completedGhostReplay,
                                distanceMeters = sim.totalDistance,
                                nearMissCount = sim.nearMissCount,
                                cleanLaps = lastClearedCleanLaps,
                                perfectLaunchCount = sim.perfectLaunchCount,
                            ).also {
                                sessionRecords.hydrateFromSaveData(saveManager.current)
                                config.applyGarageSelection(saveManager.current.garage)
                            }
                        } else {
                            null
                        }
                        ResultsSummary(
                            levelIndex = sim.level.index,
                            levelName = sim.level.name,
                            medal = MedalTier.NONE,
                            finishTimeSec = sim.elapsedTime,
                            bestLapSec = sim.bestLapTime,
                            timeRemainingSec = 0f,
                            timeBonusScore = 0,
                            cleanLapBonusScore = lastClearedCleanBonus,
                            cleanLaps = lastClearedCleanLaps,
                            nearMissCount = sim.nearMissCount,
                            bestComboMultiplier = sim.bestComboMultiplier,
                            totalScore = sim.score,
                            isNewBest = ttOutcome?.isNewBestTime == true,
                            isNewBestTime = ttOutcome?.isNewBestTime == true,
                            isNewBestScore = false,
                            unlockedGarageItems = ttOutcome?.newlyUnlockedGarageItems ?: emptyList(),
                            isTimeTrial = true,
                            ghostSaved = ttOutcome?.ghostSaved == true,
                        )
                    } else if (::saveManager.isInitialized) {
                        val outcome = saveManager.recordTrackClear(
                            level = sim.level,
                            finishTimeSec = sim.elapsedTime,
                            bestLapSec = sim.bestLapTime,
                            totalScore = sim.score,
                            distanceMeters = sim.totalDistance,
                            nearMissCount = sim.nearMissCount,
                            cleanLaps = lastClearedCleanLaps,
                            perfectLaunchCount = sim.perfectLaunchCount,
                        )
                        sessionRecords.hydrateFromSaveData(saveManager.current)
                        config.applyGarageSelection(saveManager.current.garage)
                        ResultsSummary(
                            levelIndex = outcome.levelIndex,
                            levelName = outcome.levelName,
                            medal = outcome.medal,
                            finishTimeSec = sim.elapsedTime,
                            bestLapSec = sim.bestLapTime,
                            timeRemainingSec = sim.timeRemaining,
                            timeBonusScore = lastClearedLevelTimeBonus,
                            cleanLapBonusScore = lastClearedCleanBonus,
                            cleanLaps = lastClearedCleanLaps,
                            nearMissCount = sim.nearMissCount,
                            bestComboMultiplier = sim.bestComboMultiplier,
                            totalScore = sim.score,
                            isNewBest = outcome.isNewBest,
                            isNewBestTime = outcome.isNewBestTime,
                            isNewBestScore = outcome.isNewBestScore,
                            unlockedNextTrackName = outcome.unlockedNextTrackName,
                            unlockedGarageItems = outcome.newlyUnlockedGarageItems,
                        )
                    } else {
                        sessionRecords.recordClear(
                            level = sim.level,
                            finishTimeSec = sim.elapsedTime,
                            bestLapSec = sim.bestLapTime,
                            timeRemainingSec = sim.timeRemaining,
                            timeBonusScore = lastClearedLevelTimeBonus,
                            cleanLapBonusScore = lastClearedCleanBonus,
                            cleanLaps = lastClearedCleanLaps,
                            nearMissCount = sim.nearMissCount,
                            bestComboMultiplier = sim.bestComboMultiplier,
                            totalScore = sim.score,
                        )
                    }
                    lastResultsSummary = summary
                    soundEngine.playLevelClear()
                    if (summary.medal != MedalTier.NONE) {
                        soundEngine.playMedalReveal(summary.medal.ordinal)
                    }
                    triggerHaptic(HapticKind.CHECKPOINT)
                }
                GameEvent.TimeUp -> {
                    if (::saveManager.isInitialized) {
                        if (sim.gameMode == GameMode.ENDLESS) {
                            saveManager.recordEndlessRunWithOutcome(
                                distanceM = sim.totalDistance.toInt(),
                                score = sim.score,
                                nearMissCount = sim.nearMissCount,
                                cleanLaps = sim.cleanLaps,
                                perfectLaunchCount = sim.perfectLaunchCount,
                            )
                        } else {
                            saveManager.recordTimeUp(
                                level = sim.level,
                                distanceMeters = sim.totalDistance,
                                bestLapSec = sim.bestLapTime,
                                nearMissCount = sim.nearMissCount,
                                cleanLaps = sim.cleanLaps,
                                perfectLaunchCount = sim.perfectLaunchCount,
                            )
                        }
                        sessionRecords.hydrateFromSaveData(saveManager.current)
                        config.applyGarageSelection(saveManager.current.garage)
                    }
                    soundEngine.playTimeUp()
                }
                is GameEvent.LowTimeTick -> soundEngine.playLowTimeTick(ev.secondsLeft)
                is GameEvent.FloatingPopup -> Unit
            }
        }
    }

    private fun loadPersistedState() {
        saveManager = SaveManager(GdxSaveStore())
        val loaded = saveManager.load()
        var detectedFirstRunTier: QualityTier? = null
        if (loaded.status == SaveLoadStatus.EMPTY_DEFAULT) {
            val detectedTier = detectDefaultQualityTier()
            val legacy = GdxSaveStore.readLegacyPreferencesOrNull(defaultQualityTier = detectedTier)
            if (legacy != null) {
                saveManager.save(legacy)
            } else {
                detectedFirstRunTier = detectedTier
            }
        } else if (loaded.status == SaveLoadStatus.MIGRATED ||
            loaded.status == SaveLoadStatus.RECOVERED_FROM_BACKUP
        ) {
            saveManager.save()
        }
        val data = saveManager.current
        data.settings.applyTo(config)
        if (detectedFirstRunTier != null) {
            config.applyQualityTier(detectedFirstRunTier)
        }
        config.applyGarageSelection(data.garage)
        onboardingCue = OnboardingCueState(initialSeen = data.onboardingSeen)
        edgeSteerGuide = EdgeSteerGuideState(initialSeen = data.onboardingSeen)
        sessionRecords.hydrateFromSaveData(data)
    }

    private fun detectDefaultQualityTier() = try {
        GpuTierClassifier.defaultTierForRenderer(Gdx.gl?.glGetString(GL20.GL_RENDERER))
    } catch (_: Throwable) {
        GpuTierClassifier.defaultTierForRenderer(null)
    }

    private fun saveSettings() {
        config.clampVolumes()
        if (::saveManager.isInitialized) {
            saveManager.updateSettings(config)
        }
    }

    override fun pause() {
        if (::sim.isInitialized && stateMachine.onSystemPause()) {
            sim.pause()
        }
        if (::renderer.isInitialized) {
            renderer.onPause()
        }
        if (::soundEngine.isInitialized) {
            soundEngine.updateEngine(
                speedRatio = 0f,
                isBoosting = false,
                isPlaying = false,
                muted = config.muted,
                radioStation = config.radioStation,
                musicVolume = config.musicVolume,
                sfxVolume = config.sfxVolume,
            )
            soundEngine.pause()
        }
    }

    override fun resume() {
        if (::soundEngine.isInitialized) soundEngine.resume()
    }

    override fun dispose() {
        if (::soundEngine.isInitialized) soundEngine.dispose()
        if (::hud.isInitialized) hud.dispose()
        if (::renderer.isInitialized) renderer.dispose()
    }

    companion object {
        private const val ATTRACT_CAMERA_CYCLE_SEC = 7.5f
        private const val TITLE_TOUCH_GUARD_SEC = 0.25f
        private const val HITSTOP_COLLISION_SEC = 0.045f
    }
}
