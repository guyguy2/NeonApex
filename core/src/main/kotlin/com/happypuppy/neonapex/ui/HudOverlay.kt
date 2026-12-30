package com.happypuppy.neonapex.ui

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Mesh
import com.badlogic.gdx.graphics.OrthographicCamera
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.Texture.TextureFilter
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.GlyphLayout
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.glutils.ShapeRenderer
import com.badlogic.gdx.math.Vector3
import com.badlogic.gdx.utils.Align
import com.badlogic.gdx.utils.Disposable
import com.badlogic.gdx.utils.viewport.ExtendViewport
import com.happypuppy.neonapex.gfx.GlContextReloadTracker
import com.happypuppy.neonapex.gfx.ManagedProceduralTextureData
import com.happypuppy.neonapex.sim.AppBuildInfo
import com.happypuppy.neonapex.sim.ColorGradeOverride
import com.happypuppy.neonapex.sim.ColorGradePreset
import com.happypuppy.neonapex.sim.ControlInput
import com.happypuppy.neonapex.sim.ControlLayout
import com.happypuppy.neonapex.sim.FrameTelemetry
import com.happypuppy.neonapex.sim.GameMode
import com.happypuppy.neonapex.sim.GamePhase
import com.happypuppy.neonapex.sim.GameStateMachine
import com.happypuppy.neonapex.sim.GarageCatalog
import com.happypuppy.neonapex.sim.GarageCategory
import com.happypuppy.neonapex.sim.GarageItem
import com.happypuppy.neonapex.sim.GestureExclusionRect
import com.happypuppy.neonapex.sim.HudViewportMetrics
import com.happypuppy.neonapex.sim.Levels
import com.happypuppy.neonapex.sim.RacingSimulation
import com.happypuppy.neonapex.sim.RadioStation
import com.happypuppy.neonapex.sim.RenderConfig
import com.happypuppy.neonapex.sim.SafeAreaInsets
import com.happypuppy.neonapex.sim.SettingsBounds
import com.happypuppy.neonapex.sim.SteerInputMapper
import com.happypuppy.neonapex.sim.TimeOfDay
import com.happypuppy.neonapex.sim.TrackMinimapGeometry
import com.happypuppy.neonapex.sim.TrackUnlockRules
import com.happypuppy.neonapex.sim.Tuning
import kotlin.math.abs
import kotlin.math.sin

enum class HudAction {
    NONE,
    SKIP_SPLASH,
    PAUSE,
    RESUME,
    RESTART,
    SETTINGS,
    TRACKS,
    GARAGE,
    ABOUT,
    HELP,
    RETRY,
    NEXT_LEVEL,
    PLAY,
    PLAY_SELECTED_TRACK,
    RESET_PROGRESS,
    OPEN_PRIVACY,
    RATE_APP,
    COLOR_GRADE_CHANGED,
    GARAGE_PREVIEW,
    GARAGE_EQUIP,
    UI_TAP_HAPTIC,
    HOME,
    BACK,
}

/**
 * Clean, allocation-free Arcade HUD + optional 6-Pillar Pipeline Inspector + Pause/Results/Settings
 * modals + non-blocking first-run onboarding cue.
 *
 * Uses [NeonApexUiControls.computeLayout] as the single layout source of truth shared with JVM
 * unit tests (`UiIconControlsTest.kt`), and an ExtendViewport(1280, 720) with Android safe-area
 * inset margins so 16:9 and 20:9 cutout displays have zero stretching or overlap.
 */
class HudOverlay(
    contextReloadTracker: GlContextReloadTracker = GlContextReloadTracker(),
) : Disposable {
    private val uiCam = OrthographicCamera()
    private val uiViewport = ExtendViewport(VIRTUAL_W, VIRTUAL_H, uiCam)
    private var viewportMetrics = HudViewportMetrics.compute(
        screenWidthPx = VIRTUAL_W.toInt(),
        screenHeightPx = VIRTUAL_H.toInt(),
        insets = SafeAreaInsets.ZERO,
    )
    private var currentInsets: SafeAreaInsets = SafeAreaInsets.ZERO
    private var lastScreenW: Int = VIRTUAL_W.toInt()
    private var lastScreenH: Int = VIRTUAL_H.toInt()
    private var lastDebugChromeFlag: Boolean = false
    private var lastControlLayout: ControlLayout = ControlLayout.EDGE_STEER
    private var lastSwapControls: Boolean = false

    private var layout: HudLayout = NeonApexUiControls.computeLayout(viewportMetrics, showDebugChrome = false)

    // Precomputed procedural Catmull-Rom minimaps & scratch buffers (zero per-frame alloc)
    private val trackMinimaps: List<TrackMinimapGeometry> = Levels.all.map { TrackMinimapGeometry.fromLevel(it) }
    private val minimapCoordsScratch = FloatArray(TrackMinimapGeometry.DEFAULT_SAMPLE_COUNT * 2)
    private val minimapTickScratch = FloatArray(4)

    // Build info resolved from PackageManager in AndroidLauncher
    private var appBuildInfo: AppBuildInfo = AppBuildInfo.UNKNOWN
    private val sbVersionPill = StringBuilder(32)

    // Sub-modal states inside SETTINGS and ABOUT (keeps 11-phase state machine unchanged)
    private var resetConfirmOpen: Boolean = false
    private var licenseModalOpen: Boolean = false

    // Track Select carousel state
    private var trackSelectPage: Int = 0
    private var selectedTrackIndex: Int = 0
    private var trackStatusHint: String = ""
    private var trackStatusHintTimer: Float = 0f

    // Earnable Garage UI state
    private var garageCategory: GarageCategory = GarageCategory.PAINT
    private var selectedGarageItemId: String = ""
    private var previewPaintId: String = GarageCatalog.paints.first().id
    private var previewGlowId: String = GarageCatalog.glows.first().id
    private var previewRimId: String = GarageCatalog.rims.first().id
    private var garageStatusHint: String = ""
    private var garageStatusHintTimer: Float = 0f

    // Settings dirty notification flag for persistence in NeonApexGame
    private var settingsDirty: Boolean = false
    private var settingsStatusHint: String = ""
    private var settingsStatusHintTimer: Float = 0f

    // Drag slider multi-touch state
    private var dragSliderPointerId: Int = -1
    private var dragSliderSteer: Float = 0f

    // Tap-to-toggle Nitro Boost state (used in EDGE_STEER mode)
    private var boostLatched: Boolean = false
    private var prevBoostTouchDown: Boolean = false

    // Reusable gesture exclusion buffers (zero per-frame allocations)
    private val exclusionRectsOut = ArrayList<GestureExclusionRect>(2)
    private var lastExclusionActive: Boolean = false
    private var lastExclL: Int = -1
    private var lastExclT: Int = -1
    private var lastExclR: Int = -1
    private var lastExclB: Int = -1
    private var lastExclRL: Int = -1
    private var lastExclRT: Int = -1
    private var lastExclRR: Int = -1
    private var lastExclRB: Int = -1

    private var shapes = ShapeRenderer()
    private val batch: SpriteBatch = run {
        @Suppress("DEPRECATION")
        SpriteBatch.overrideVertexType = Mesh.VertexDataType.VertexBufferObject
        SpriteBatch()
    }
    private val font = BitmapFont().apply {
        data.setScale(1.25f)
        region.texture.setFilter(TextureFilter.Linear, TextureFilter.Linear)
    }
    private val bigFont = BitmapFont().apply {
        data.setScale(2.45f)
        region.texture.setFilter(TextureFilter.Linear, TextureFilter.Linear)
    }
    private val medFont = BitmapFont().apply {
        data.setScale(1.55f)
        region.texture.setFilter(TextureFilter.Linear, TextureFilter.Linear)
    }
    private val smallFont = BitmapFont().apply {
        data.setScale(1.02f)
        region.texture.setFilter(TextureFilter.Linear, TextureFilter.Linear)
    }
    private val titleFont = BitmapFont().apply {
        data.setScale(3.6f)
        region.texture.setFilter(TextureFilter.Linear, TextureFilter.Linear)
    }
    private val studioLogoTexture: Texture? = loadStudioLogoTexture()
    private val contextSentinelTexture: Texture = createContextSentinelTexture(contextReloadTracker)
    private val glyphLayout = GlyphLayout()
    private val tmpTouch = Vector3()
    private val tmpColor = Color(1f, 1f, 1f, 1f)
    private val tmpBorderColor = Color(1f, 1f, 1f, 1f)
    private val pillarStates = BooleanArray(6)

    /** Hidden by default in clean arcade gameplay; enabled via Settings or Pipeline Showcase mode. */
    var inspectorOpen: Boolean = false
    private var pendingAction: HudAction = HudAction.NONE

    private var radioToastTimer: Float = 0f
    private var radioToastStationIndex: Int = 0
    private var radioToastMuted: Boolean = false
    private var uiClock: Float = 0f
    private var resultsAnimTimer: Float = 0f
    private var greenLightTimer: Float = 0f
    private var lastRenderedPhase: GamePhase = GamePhase.SPLASH

    // Driving pad touch state
    private var leftHeld = false
    private var rightHeld = false
    private var brakeHeld = false
    private var boostHeld = false

    // Reusable zero-allocation StringBuilder buffers
    private val sbSpeed = StringBuilder(8)
    private val sbLap = StringBuilder(16)
    private val sbLapTime = StringBuilder(12)
    private val sbTimer = StringBuilder(12)
    private val sbStage = StringBuilder(48)
    private val sbScore = StringBuilder(24)
    private val sbCombo = StringBuilder(32)
    private val sbTelemetry = StringBuilder(64)
    private val sbRadioToast = StringBuilder(40)
    private val sbInspInst = StringBuilder(40)
    private val sbInspMeta = StringBuilder(40)
    private val sbInspLut = StringBuilder(32)
    private val sbPauseSub = StringBuilder(48)
    private val sbPauseRadio = StringBuilder(32)
    private val sbResSub = StringBuilder(48)
    private val sbResFinish = StringBuilder(16)
    private val sbResBestLap = StringBuilder(16)
    private val sbResTimeBonus = StringBuilder(20)
    private val sbResCleanBonus = StringBuilder(20)
    private val sbResNearMiss = StringBuilder(24)
    private val sbResScore = StringBuilder(20)
    private val sbTimeUpCps = StringBuilder(16)
    private val sbTimeUpDist = StringBuilder(16)
    private val sbSetMusicPct = StringBuilder(8)
    private val sbSetSfxPct = StringBuilder(8)
    private val sbTrackUnlocked = StringBuilder(24)
    private val sbTrackTitle = StringBuilder(40)
    private val sbTrackLaps = StringBuilder(16)
    private val sbTrackBestTime = StringBuilder(16)
    private val sbTrackBestScore = StringBuilder(20)
    private val sbTrackLockRule = StringBuilder(48)
    private val sbSplitDelta = StringBuilder(20)
    private val sbGarageCount = StringBuilder(20)
    private val sbEndlessDist = StringBuilder(20)
    private val sbEndlessBest = StringBuilder(20)
    private val sbEndlessTier = StringBuilder(16)
    private val sbUnlockBanner = StringBuilder(64)

    // Dirty-tracking keys for cached HUD strings (zero rebuild when unchanged)
    private var cacheSpeedKmh = Int.MIN_VALUE
    private var cacheLap = -1
    private var cacheTargetLaps = -1
    private var cacheLapTimeTenths = -1
    private var cacheTimeTenths = -1
    private var cacheLevelIdx = -1
    private var cacheScore = Int.MIN_VALUE
    private var cacheComboMult = -1
    private var cacheComboCount = -1
    private var cacheSplitHundredths = Int.MIN_VALUE
    private var cacheEndlessDistM = -1
    private var cacheEndlessTier = -1
    private var cacheEndlessPhase: String = ""
    private var cacheGameModeOrd = -1
    private var cacheRadioToastKey = -1
    private var cacheGradeOrd = -1
    private var cachePauseKey = -1L
    private var cachePauseLapTenths = -1
    private var cachePauseRadioOrd = -1
    private var cachePauseMuted = false
    private var cacheResLevelIdx = -1
    private var cacheResScore = -1
    private var cacheResTimeTenths = -1
    private var cacheResCps = -1
    private var cacheResDist = -1
    private var cacheResLapTenths = -1
    private var telemetryRefreshAccum = TELEMETRY_INTERVAL_SEC
    private var cacheTelemetryKey = -1

    // Cached tabular digit advance widths per font scale (computed once at init)
    private val bigDigitAdv: Float
    private val medDigitAdv: Float
    private val smallDigitAdv: Float

    init {
        uiViewport.update(lastScreenW, lastScreenH, true)
        bigDigitAdv = measureMaxDigitWidth(bigFont)
        medDigitAdv = measureMaxDigitWidth(medFont)
        smallDigitAdv = measureMaxDigitWidth(smallFont)
        setBuildInfo(AppBuildInfo.UNKNOWN)
    }

    fun setBuildInfo(info: AppBuildInfo) {
        appBuildInfo = info
        sbVersionPill.setLength(0)
        sbVersionPill.append(info.formattedVersion)
    }

    fun consumeSettingsDirty(): Boolean {
        val d = settingsDirty
        settingsDirty = false
        return d
    }

    fun selectedTrackIndex(): Int = selectedTrackIndex

    fun selectedGarageCategory(): GarageCategory = garageCategory

    fun selectedGarageItemId(): String = selectedGarageItemId

    fun syncGarageSelection(config: RenderConfig, records: SessionRecords?) {
        val g = records?.garageSave
        previewPaintId = g?.equippedPaintId ?: config.carAppearance.paintId
        previewGlowId = g?.equippedGlowId ?: config.carAppearance.glowId
        previewRimId = g?.equippedRimId ?: config.carAppearance.rimId
        val items = GarageCatalog.itemsFor(garageCategory)
        selectedGarageItemId = when (garageCategory) {
            GarageCategory.PAINT -> previewPaintId
            GarageCategory.GLOW -> previewGlowId
            GarageCategory.RIM -> previewRimId
            GarageCategory.LUT -> items.firstOrNull()?.id ?: ""
        }
        garageStatusHint = ""
        garageStatusHintTimer = 0f
    }

    fun syncTrackSelection(levelIndex: Int) {
        val clamped = levelIndex.coerceIn(0, (Levels.all.size - 1).coerceAtLeast(0))
        selectedTrackIndex = clamped
        trackSelectPage = clamped / NeonApexUiControls.TRACK_CARDS_PER_PAGE
        trackStatusHint = ""
        trackStatusHintTimer = 0f
    }

    fun notifyProgressReset() {
        resetConfirmOpen = false
        selectedTrackIndex = 0
        trackSelectPage = 0
        settingsStatusHint = LABEL_PROGRESS_RESET_DONE
        settingsStatusHintTimer = 2.4f
        settingsDirty = true
    }

    fun isSubModalOpen(): Boolean = resetConfirmOpen || licenseModalOpen

    /**
     * Dismisses an open Reset Confirmation or License & Credits dialog on Back key.
     * Returns true if a sub-modal was open and consumed the Back event.
     */
    fun dismissSubModal(): Boolean {
        if (resetConfirmOpen) {
            resetConfirmOpen = false
            return true
        }
        if (licenseModalOpen) {
            licenseModalOpen = false
            return true
        }
        return false
    }

    /**
     * Rebuilds [shapes] (`ShapeRenderer`) on the GL thread after an EGL context loss.
     * `ImmediateModeRenderer20` inside `ShapeRenderer` allocates a `VertexBufferObjectWithVAO`
     * whose cached attribute locations survive `Mesh.invalidateAllMeshes()`, leaving the new VAO
     * unbound until `ShapeRenderer` is recreated.
     */
    fun onContextLost() {
        shapes.dispose()
        shapes = ShapeRenderer()
    }

    private fun createContextSentinelTexture(tracker: GlContextReloadTracker): Texture {
        val data = ManagedProceduralTextureData(
            generator = {
                Pixmap(1, 1, Pixmap.Format.RGBA8888).apply {
                    drawPixel(0, 0, -1)
                }
            },
            useMipMaps = false,
            contextReloadTracker = tracker,
            initialWidth = 1,
            initialHeight = 1,
        )
        return Texture(data)
    }

    private fun loadStudioLogoTexture(): Texture? = try {
        val handle = Gdx.files.internal(STUDIO_LOGO_ASSET)
        if (handle.exists()) {
            Texture(handle).apply {
                setFilter(TextureFilter.Linear, TextureFilter.Linear)
            }
        } else {
            null
        }
    } catch (_: Exception) {
        null
    }

    private fun measureMaxDigitWidth(f: BitmapFont): Float {
        var maxW = 0f
        for (d in '0'..'9') {
            glyphLayout.setText(f, DIGIT_STRINGS[d - '0'])
            if (glyphLayout.width > maxW) maxW = glyphLayout.width
        }
        return maxW + 1.5f
    }

    fun consumeAction(): HudAction {
        val a = pendingAction
        pendingAction = HudAction.NONE
        return a
    }

    fun resize(width: Int, height: Int, insets: SafeAreaInsets = currentInsets) {
        lastScreenW = width.coerceAtLeast(1)
        lastScreenH = height.coerceAtLeast(1)
        currentInsets = insets.sanitized()
        uiViewport.update(lastScreenW, lastScreenH, true)
        viewportMetrics = HudViewportMetrics.compute(
            screenWidthPx = lastScreenW,
            screenHeightPx = lastScreenH,
            insets = currentInsets,
            minWorldW = VIRTUAL_W,
            minWorldH = VIRTUAL_H,
        )
        layout = NeonApexUiControls.computeLayout(
            viewportMetrics,
            showDebugChrome = lastDebugChromeFlag,
            controlLayout = lastControlLayout,
            swapControls = lastSwapControls,
        )
    }

    fun setSafeAreaInsets(insets: SafeAreaInsets) {
        val clean = insets.sanitized()
        if (clean == currentInsets) return
        currentInsets = clean
        viewportMetrics = HudViewportMetrics.compute(
            screenWidthPx = lastScreenW,
            screenHeightPx = lastScreenH,
            insets = currentInsets,
            minWorldW = VIRTUAL_W,
            minWorldH = VIRTUAL_H,
        )
        layout = NeonApexUiControls.computeLayout(
            viewportMetrics,
            showDebugChrome = lastDebugChromeFlag,
            controlLayout = lastControlLayout,
            swapControls = lastSwapControls,
        )
    }

    fun isLeftHeld(): Boolean = leftHeld
    fun isRightHeld(): Boolean = rightHeld
    fun isBoostLatched(): Boolean = boostLatched

    /**
     * Returns updated OS gesture-exclusion rectangles only when active state or pixel bounds
     * actually change (returns null when unchanged so Android launcher never churns per frame).
     */
    fun pollGestureExclusionUpdate(phase: GamePhase, config: RenderConfig): List<GestureExclusionRect>? {
        val wantActive = config.controlLayout == ControlLayout.EDGE_STEER &&
            (phase == GamePhase.PLAYING || phase == GamePhase.COUNTDOWN)
        if (!wantActive) {
            if (!lastExclusionActive) return null
            lastExclusionActive = false
            exclusionRectsOut.clear()
            return emptyList()
        }
        val m = viewportMetrics
        val l = layout
        val scale = m.scalePxPerUnit
        // Left edge extends to x=0 so cutout-margin bezel hits avoid triggering OS Back swipe.
        val ll = 0
        val lt = ((m.worldHeight - l.btnLeft.top) * scale).toInt().coerceIn(0, m.screenHeightPx)
        val lr = (l.btnLeft.right * scale).toInt().coerceIn(0, m.screenWidthPx)
        val lb = ((m.worldHeight - l.btnLeft.y) * scale).toInt().coerceIn(lt, m.screenHeightPx)
        // Right edge extends to screenWidthPx for the same bezel-edge forgiveness.
        val rl = (l.btnRight.x * scale).toInt().coerceIn(0, m.screenWidthPx)
        val rt = ((m.worldHeight - l.btnRight.top) * scale).toInt().coerceIn(0, m.screenHeightPx)
        val rr = m.screenWidthPx
        val rb = ((m.worldHeight - l.btnRight.y) * scale).toInt().coerceIn(rt, m.screenHeightPx)

        if (lastExclusionActive &&
            ll == lastExclL && lt == lastExclT && lr == lastExclR && lb == lastExclB &&
            rl == lastExclRL && rt == lastExclRT && rr == lastExclRR && rb == lastExclRB
        ) {
            return null
        }
        lastExclusionActive = true
        lastExclL = ll; lastExclT = lt; lastExclR = lr; lastExclB = lb
        lastExclRL = rl; lastExclRT = rt; lastExclRR = rr; lastExclRB = rb
        exclusionRectsOut.clear()
        exclusionRectsOut.add(GestureExclusionRect(ll, lt, lr, lb))
        exclusionRectsOut.add(GestureExclusionRect(rl, rt, rr, rb))
        return exclusionRectsOut
    }

    private fun syncLayoutMode(config: RenderConfig) {
        val wantDebug = config.showDebugChrome
        val wantLayout = config.controlLayout
        val wantSwap = config.swapControls
        if (wantDebug != lastDebugChromeFlag ||
            wantLayout != lastControlLayout ||
            wantSwap != lastSwapControls
        ) {
            lastDebugChromeFlag = wantDebug
            lastControlLayout = wantLayout
            lastSwapControls = wantSwap
            layout = NeonApexUiControls.computeLayout(
                viewportMetrics,
                showDebugChrome = wantDebug,
                controlLayout = wantLayout,
                swapControls = wantSwap,
            )
            if (!wantDebug) {
                inspectorOpen = false
            }
            dragSliderPointerId = -1
            dragSliderSteer = 0f
            boostLatched = false
            prevBoostTouchDown = false
        }
    }

    fun pollInput(
        config: RenderConfig,
        sim: RacingSimulation,
        phase: GamePhase = sim.phase,
        onboarding: OnboardingCueState? = null,
        records: SessionRecords? = null,
    ): ControlInput {
        syncLayoutMode(config)
        val l = layout

        // Reset sub-modals when leaving their parent phase
        if (phase != GamePhase.SETTINGS && resetConfirmOpen) resetConfirmOpen = false
        if (phase != GamePhase.ABOUT && licenseModalOpen) licenseModalOpen = false

        // Strict modal input isolation: non-PLAYING phases never pass steering/braking.
        // During COUNTDOWN, only the Boost launch-timing button/keys and Pause are polled.
        if (phase == GamePhase.COUNTDOWN) {
            leftHeld = false
            rightHeld = false
            brakeHeld = false
            dragSliderPointerId = -1
            dragSliderSteer = 0f
            boostLatched = false
            val newTouchThisFrame = Gdx.input.justTouched()
            var touchBoost = false
            boostHeld = Gdx.input.isKeyPressed(Input.Keys.W) ||
                Gdx.input.isKeyPressed(Input.Keys.UP) ||
                Gdx.input.isKeyPressed(Input.Keys.SPACE)
            for (p in 0 until 5) {
                if (!Gdx.input.isTouched(p)) continue
                screenToVirtual(Gdx.input.getX(p).toFloat(), Gdx.input.getY(p).toFloat(), tmpTouch)
                if (newTouchThisFrame && l.btnPause.contains(tmpTouch.x, tmpTouch.y)) {
                    pendingAction = HudAction.PAUSE
                    boostHeld = false
                    prevBoostTouchDown = false
                    return ControlInput()
                }
                if (l.btnBoost.contains(tmpTouch.x, tmpTouch.y)) {
                    boostHeld = true
                    touchBoost = true
                }
            }
            // Carry held touch state into PLAYING so a launch press never triggers a toggle latch.
            prevBoostTouchDown = touchBoost
            return ControlInput(boost = boostHeld)
        }

        if (!GameStateMachine.acceptsDrivingInput(phase)) {
            leftHeld = false
            rightHeld = false
            brakeHeld = false
            boostHeld = false
            boostLatched = false
            prevBoostTouchDown = false
            dragSliderPointerId = -1
            dragSliderSteer = 0f
            handleModalInput(phase, config, records)
            return ControlInput()
        }

        // Keyboard shortcuts (PLAYING only)
        if (Gdx.input.isKeyJustPressed(Input.Keys.G)) {
            config.gradePreset = config.gradePreset.nextUnlocked(config.unlockedLutIds)
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.C)) config.cameraMode = config.cameraMode.next()
        if (Gdx.input.isKeyJustPressed(Input.Keys.M)) config.muted = !config.muted
        if (Gdx.input.isKeyJustPressed(Input.Keys.N)) cycleRadioStation(config)
        if (Gdx.input.isKeyJustPressed(Input.Keys.TAB)) {
            if (!config.showDebugChrome) {
                config.inspectorEnabled = true
                inspectorOpen = true
                syncLayoutMode(config)
            } else {
                inspectorOpen = !inspectorOpen
            }
        }
        if (config.showDebugChrome) {
            if (Gdx.input.isKeyJustPressed(Input.Keys.NUM_1)) config.proceduralInstancing = !config.proceduralInstancing
            if (Gdx.input.isKeyJustPressed(Input.Keys.NUM_2)) config.pbrTextures = !config.pbrTextures
            if (Gdx.input.isKeyJustPressed(Input.Keys.NUM_3)) config.planarReflections = !config.planarReflections
            if (Gdx.input.isKeyJustPressed(Input.Keys.NUM_4)) config.emissiveBloom = !config.emissiveBloom
            if (Gdx.input.isKeyJustPressed(Input.Keys.NUM_5)) config.volumetricLight = !config.volumetricLight
            if (Gdx.input.isKeyJustPressed(Input.Keys.NUM_6)) config.colorGrading = !config.colorGrading
            if (Gdx.input.isKeyJustPressed(Input.Keys.P)) config.autopilot = !config.autopilot
            if (Gdx.input.isKeyJustPressed(Input.Keys.T)) {
                config.daytime = !config.daytime
                config.dayFactor = if (config.daytime) 1f else 0f
            }
        }

        val showInspectorDrawer = config.showDebugChrome && inspectorOpen

        // Single-tap HUD utility actions
        if (Gdx.input.justTouched()) {
            screenToVirtual(Gdx.input.x.toFloat(), Gdx.input.y.toFloat(), tmpTouch)
            val tx = tmpTouch.x
            val ty = tmpTouch.y
            when {
                l.btnPause.contains(tx, ty) -> {
                    pendingAction = HudAction.PAUSE
                    return ControlInput()
                }
                l.btnCamera.contains(tx, ty) -> {
                    config.cameraMode = config.cameraMode.next()
                    pendingAction = HudAction.UI_TAP_HAPTIC
                }
                l.btnMute.contains(tx, ty) -> {
                    config.muted = !config.muted
                    settingsDirty = true
                    pendingAction = HudAction.UI_TAP_HAPTIC
                }
                l.radioButton.contains(tx, ty) -> {
                    cycleRadioStation(config)
                    pendingAction = HudAction.UI_TAP_HAPTIC
                }
                config.showDebugChrome && l.btnInspector.contains(tx, ty) -> inspectorOpen = !inspectorOpen
                config.showDebugChrome && l.btnAutopilot.contains(tx, ty) -> config.autopilot = !config.autopilot
                config.showDebugChrome && l.btnTimeOfDay.contains(tx, ty) -> {
                    config.daytime = !config.daytime
                    config.dayFactor = if (config.daytime) 1f else 0f
                }
                showInspectorDrawer && l.inspectorPanel.contains(tx, ty) -> handleInspectorTap(tx, ty, config)
                onboarding != null && onboarding.visible && l.btnOnboardingClose.contains(tx, ty) ->
                    onboarding.dismiss()
            }
        }

        // Multi-touch driving controls (strict pointerId isolation for both layouts)
        leftHeld = Gdx.input.isKeyPressed(Input.Keys.A) || Gdx.input.isKeyPressed(Input.Keys.LEFT)
        rightHeld = Gdx.input.isKeyPressed(Input.Keys.D) || Gdx.input.isKeyPressed(Input.Keys.RIGHT)
        brakeHeld = Gdx.input.isKeyPressed(Input.Keys.S) || Gdx.input.isKeyPressed(Input.Keys.DOWN)
        boostHeld = Gdx.input.isKeyPressed(Input.Keys.W) ||
            Gdx.input.isKeyPressed(Input.Keys.UP) ||
            Gdx.input.isKeyPressed(Input.Keys.SPACE)

        val isSlider = config.controlLayout == ControlLayout.DRAG_SLIDER
        val isEdgeSteer = config.controlLayout == ControlLayout.EDGE_STEER
        if (isSlider && dragSliderPointerId >= 0 && !Gdx.input.isTouched(dragSliderPointerId)) {
            dragSliderPointerId = -1
            dragSliderSteer = 0f
        }

        var sliderActiveThisFrame = false
        var boostTouchDown = false
        for (p in 0 until 5) {
            if (!Gdx.input.isTouched(p)) continue
            screenToVirtual(Gdx.input.getX(p).toFloat(), Gdx.input.getY(p).toFloat(), tmpTouch)
            val tx = tmpTouch.x
            val ty = tmpTouch.y
            if (l.btnPause.contains(tx, ty) ||
                l.btnCamera.contains(tx, ty) ||
                l.btnMute.contains(tx, ty) ||
                l.radioButton.contains(tx, ty) ||
                l.speedCard.contains(tx, ty) ||
                ((config.showTelemetry || config.showDebugChrome) && l.statusPill.contains(tx, ty))
            ) {
                continue
            }
            if (config.showDebugChrome && (
                    l.btnInspector.contains(tx, ty) ||
                        l.btnAutopilot.contains(tx, ty) ||
                        l.btnTimeOfDay.contains(tx, ty) ||
                        (inspectorOpen && l.inspectorPanel.contains(tx, ty))
                    )
            ) {
                continue
            }
            if (onboarding != null && onboarding.visible && l.btnOnboardingClose.contains(tx, ty)) {
                continue
            }

            if (isSlider) {
                when {
                    p == dragSliderPointerId -> {
                        dragSliderSteer = SteerInputMapper.mapDragSlider(tx, l.dragSlider.x, l.dragSlider.width)
                        sliderActiveThisFrame = true
                    }
                    dragSliderPointerId < 0 && l.dragSlider.contains(tx, ty) -> {
                        dragSliderPointerId = p
                        dragSliderSteer = SteerInputMapper.mapDragSlider(tx, l.dragSlider.x, l.dragSlider.width)
                        sliderActiveThisFrame = true
                    }
                    l.btnBrake.contains(tx, ty) -> brakeHeld = true
                    l.btnBoost.contains(tx, ty) -> boostTouchDown = true
                }
            } else {
                // Inboard Brake & Boost win over edge hit zones when pressed.
                when {
                    l.btnBrake.contains(tx, ty) -> brakeHeld = true
                    l.btnBoost.contains(tx, ty) -> boostTouchDown = true
                    l.btnLeft.contains(tx, ty) -> leftHeld = true
                    l.btnRight.contains(tx, ty) -> rightHeld = true
                    else -> {
                        // Outer bezel / camera-cutout forgiveness for split-edge thumbs.
                        val edgeSteer = SteerInputMapper.mapEdgeTouchSteer(
                            tx = tx,
                            ty = ty,
                            safeBottom = viewportMetrics.safeBottom,
                            safeHeight = viewportMetrics.safeHeight,
                            leftZoneRight = l.btnLeft.right,
                            rightZoneLeft = l.btnRight.x,
                        )
                        if (edgeSteer < 0f) leftHeld = true
                        else if (edgeSteer > 0f) rightHeld = true
                    }
                }
            }
        }

        if (!isSlider || !sliderActiveThisFrame) {
            if (!sliderActiveThisFrame) {
                dragSliderSteer = 0f
                if (isSlider && dragSliderPointerId >= 0 && !Gdx.input.isTouched(dragSliderPointerId)) {
                    dragSliderPointerId = -1
                }
            }
        }

        if (isEdgeSteer) {
            if (boostTouchDown && !prevBoostTouchDown) {
                if (!brakeHeld && sim.nitro > 1f) {
                    boostLatched = !boostLatched
                } else {
                    boostLatched = false
                }
            }
            if (brakeHeld || sim.nitro <= 1f) {
                boostLatched = false
            }
            prevBoostTouchDown = boostTouchDown
        } else {
            boostLatched = false
            prevBoostTouchDown = false
        }

        val effectiveBoost = boostHeld || (if (isEdgeSteer) boostLatched else boostTouchDown)
        val buttonSteer = SteerInputMapper.mapButtons(leftHeld, rightHeld)
        val steer = if (isSlider && sliderActiveThisFrame) {
            dragSliderSteer
        } else {
            buttonSteer
        }
        return ControlInput(steer = steer, boost = effectiveBoost, brake = brakeHeld)
    }

    private fun handleModalInput(phase: GamePhase, config: RenderConfig, records: SessionRecords?) {
        val l = layout
        when (phase) {
            GamePhase.SPLASH -> {
                if (Gdx.input.isKeyJustPressed(Input.Keys.ENTER) ||
                    Gdx.input.isKeyJustPressed(Input.Keys.SPACE)
                ) {
                    pendingAction = HudAction.SKIP_SPLASH
                }
            }
            GamePhase.TIME_UP -> {
                if (Gdx.input.isKeyJustPressed(Input.Keys.R) ||
                    Gdx.input.isKeyJustPressed(Input.Keys.ENTER) ||
                    Gdx.input.isKeyJustPressed(Input.Keys.SPACE)
                ) {
                    pendingAction = HudAction.RETRY
                }
            }
            GamePhase.LEVEL_CLEAR -> {
                if (Gdx.input.isKeyJustPressed(Input.Keys.ENTER) || Gdx.input.isKeyJustPressed(Input.Keys.SPACE)) {
                    pendingAction = HudAction.NEXT_LEVEL
                } else if (Gdx.input.isKeyJustPressed(Input.Keys.R)) {
                    pendingAction = HudAction.RETRY
                }
            }
            GamePhase.PAUSED -> {
                if (Gdx.input.isKeyJustPressed(Input.Keys.ENTER) || Gdx.input.isKeyJustPressed(Input.Keys.SPACE)) {
                    pendingAction = HudAction.RESUME
                } else if (Gdx.input.isKeyJustPressed(Input.Keys.R)) {
                    pendingAction = HudAction.RESTART
                }
            }
            GamePhase.TITLE -> {
                if (Gdx.input.isKeyJustPressed(Input.Keys.ENTER) || Gdx.input.isKeyJustPressed(Input.Keys.SPACE)) {
                    pendingAction = HudAction.PLAY
                }
            }
            GamePhase.TRACK_SELECT -> {
                if (Gdx.input.isKeyJustPressed(Input.Keys.ENTER) || Gdx.input.isKeyJustPressed(Input.Keys.SPACE)) {
                    tryLaunchSelectedTrack(records)
                } else if (Gdx.input.isKeyJustPressed(Input.Keys.LEFT)) {
                    stepTrackPage(-1)
                } else if (Gdx.input.isKeyJustPressed(Input.Keys.RIGHT)) {
                    stepTrackPage(1)
                }
            }
            else -> Unit
        }

        if (!Gdx.input.justTouched()) return
        screenToVirtual(Gdx.input.x.toFloat(), Gdx.input.y.toFloat(), tmpTouch)
        val tx = tmpTouch.x
        val ty = tmpTouch.y

        when (phase) {
            GamePhase.SPLASH -> {
                // Consume tap anywhere on splash intro to skip to Title; never passes through.
                pendingAction = HudAction.SKIP_SPLASH
            }
            GamePhase.PAUSED -> when {
                l.btnPauseHelp.contains(tx, ty) -> pendingAction = HudAction.HELP
                l.btnPauseRadio.contains(tx, ty) -> cycleRadioStation(config)
                l.btnPauseResume.contains(tx, ty) -> pendingAction = HudAction.RESUME
                l.btnPauseRestart.contains(tx, ty) -> pendingAction = HudAction.RESTART
                l.btnPauseSettings.contains(tx, ty) -> pendingAction = HudAction.SETTINGS
                l.btnPauseTracks.contains(tx, ty) -> pendingAction = HudAction.TRACKS
                l.btnPauseHome.contains(tx, ty) -> pendingAction = HudAction.HOME
            }
            GamePhase.LEVEL_CLEAR -> when {
                l.btnClearNext.contains(tx, ty) -> pendingAction = HudAction.NEXT_LEVEL
                l.btnClearRetry.contains(tx, ty) -> pendingAction = HudAction.RETRY
                l.btnClearTracks.contains(tx, ty) -> pendingAction = HudAction.TRACKS
            }
            GamePhase.TIME_UP -> when {
                l.btnTimeUpRetry.contains(tx, ty) -> pendingAction = HudAction.RETRY
                l.btnTimeUpTracks.contains(tx, ty) -> pendingAction = HudAction.TRACKS
            }
            GamePhase.SETTINGS -> {
                if (resetConfirmOpen) {
                    // Two-step destructive confirmation: Cancel first, Reset All second.
                    when {
                        l.btnResetCancel.contains(tx, ty) -> {
                            resetConfirmOpen = false
                            pendingAction = HudAction.UI_TAP_HAPTIC
                        }
                        l.btnResetConfirm.contains(tx, ty) -> {
                            resetConfirmOpen = false
                            pendingAction = HudAction.RESET_PROGRESS
                        }
                        !l.resetConfirmCard.contains(tx, ty) -> {
                            resetConfirmOpen = false
                        }
                    }
                    return
                }
                when {
                    l.btnSettingsClose.contains(tx, ty) -> pendingAction = HudAction.BACK
                    l.btnSettingsHelp.contains(tx, ty) -> pendingAction = HudAction.HELP
                    // Audio
                    l.btnSettingsMute.contains(tx, ty) -> {
                        config.muted = !config.muted
                        markSettingsDirty()
                    }
                    l.btnSettingsMusicDec.contains(tx, ty) -> {
                        config.musicVolume = SettingsBounds.stepVolume(config.musicVolume, -2)
                        markSettingsDirty()
                    }
                    l.btnSettingsMusicInc.contains(tx, ty) -> {
                        config.musicVolume = SettingsBounds.stepVolume(config.musicVolume, 2)
                        markSettingsDirty()
                    }
                    l.btnSettingsSfxDec.contains(tx, ty) -> {
                        config.sfxVolume = SettingsBounds.stepVolume(config.sfxVolume, -2)
                        markSettingsDirty()
                    }
                    l.btnSettingsSfxInc.contains(tx, ty) -> {
                        config.sfxVolume = SettingsBounds.stepVolume(config.sfxVolume, 2)
                        markSettingsDirty()
                    }
                    l.btnSettingsRadio.contains(tx, ty) -> {
                        val next = config.defaultRadioStation.next()
                        config.defaultRadioStation = next
                        config.radioStation = next
                        markSettingsDirty()
                    }
                    // Controls
                    l.btnSettingsLayout.contains(tx, ty) -> {
                        config.controlLayout = config.controlLayout.next()
                        syncLayoutMode(config)
                        markSettingsDirty()
                    }
                    l.btnSettingsSensitivity.contains(tx, ty) -> {
                        config.steerSensitivity = config.steerSensitivity.next()
                        markSettingsDirty()
                    }
                    l.btnSettingsSwap.contains(tx, ty) -> {
                        config.swapControls = !config.swapControls
                        syncLayoutMode(config)
                        markSettingsDirty()
                    }
                    l.btnSettingsHaptics.contains(tx, ty) -> {
                        config.hapticsEnabled = !config.hapticsEnabled
                        markSettingsDirty()
                    }
                    // Graphics & Comfort
                    l.btnSettingsQuality.contains(tx, ty) -> {
                        config.applyQualityTier(config.qualityTier.next())
                        telemetryRefreshAccum = TELEMETRY_INTERVAL_SEC
                        markSettingsDirty()
                    }
                    l.btnSettingsColorGrade.contains(tx, ty) -> {
                        config.colorGradeOverride = config.colorGradeOverride.nextUnlocked(config.unlockedLutIds)
                        pendingAction = HudAction.COLOR_GRADE_CHANGED
                        settingsDirty = true
                    }
                    l.btnSettingsReducedMotion.contains(tx, ty) -> {
                        config.reducedMotion = !config.reducedMotion
                        markSettingsDirty()
                    }
                    l.btnSettingsReducedShake.contains(tx, ty) -> {
                        config.reducedShake = !config.reducedShake
                        markSettingsDirty()
                    }
                    l.btnSettingsReducedCa.contains(tx, ty) -> {
                        config.reducedChromaticAberration = !config.reducedChromaticAberration
                        markSettingsDirty()
                    }
                    l.btnSettingsTelemetry.contains(tx, ty) -> {
                        config.showTelemetry = !config.showTelemetry
                        telemetryRefreshAccum = TELEMETRY_INTERVAL_SEC
                        markSettingsDirty()
                    }
                    l.btnSettingsInspector.contains(tx, ty) -> {
                        config.inspectorEnabled = !config.inspectorEnabled
                        if (config.inspectorEnabled) inspectorOpen = true
                        syncLayoutMode(config)
                        telemetryRefreshAccum = TELEMETRY_INTERVAL_SEC
                        markSettingsDirty()
                    }
                    // Data
                    l.btnSettingsReset.contains(tx, ty) -> {
                        resetConfirmOpen = true
                        pendingAction = HudAction.UI_TAP_HAPTIC
                    }
                }
            }
            GamePhase.ABOUT -> {
                if (licenseModalOpen) {
                    when {
                        l.btnLicenseClose.contains(tx, ty) ||
                            l.btnLicenseDismiss.contains(tx, ty) ||
                            !l.licenseCard.contains(tx, ty) -> {
                            licenseModalOpen = false
                            pendingAction = HudAction.UI_TAP_HAPTIC
                        }
                    }
                    return
                }
                when {
                    l.btnAboutClose.contains(tx, ty) -> pendingAction = HudAction.BACK
                    l.btnAboutPrivacy.contains(tx, ty) -> pendingAction = HudAction.OPEN_PRIVACY
                    l.btnAboutLicense.contains(tx, ty) -> {
                        licenseModalOpen = true
                        pendingAction = HudAction.UI_TAP_HAPTIC
                    }
                    l.btnAboutRate.contains(tx, ty) -> pendingAction = HudAction.RATE_APP
                }
            }
            GamePhase.TITLE -> when {
                l.titleRadio.contains(tx, ty) -> {
                    cycleRadioStation(config)
                    pendingAction = HudAction.UI_TAP_HAPTIC
                }
                l.titleMute.contains(tx, ty) -> {
                    config.muted = !config.muted
                    settingsDirty = true
                    pendingAction = HudAction.UI_TAP_HAPTIC
                }
                l.titleGarage.contains(tx, ty) -> pendingAction = HudAction.GARAGE
                l.titleSettings.contains(tx, ty) -> pendingAction = HudAction.SETTINGS
                l.titleAbout.contains(tx, ty) -> pendingAction = HudAction.ABOUT
                l.titlePlay.contains(tx, ty) -> pendingAction = HudAction.PLAY
                l.titleTracks.contains(tx, ty) -> pendingAction = HudAction.TRACKS
                l.titleModes.contains(tx, ty) -> {
                    config.gameMode = config.gameMode.next()
                    config.showcaseMode = config.gameMode == GameMode.PIPELINE_SHOWCASE
                    if (config.showcaseMode) {
                        inspectorOpen = true
                    }
                    syncLayoutMode(config)
                    pendingAction = HudAction.UI_TAP_HAPTIC
                }
            }
            GamePhase.TRACK_SELECT -> {
                when {
                    l.btnTrackBack.contains(tx, ty) -> pendingAction = HudAction.BACK
                    l.btnTrackPagePrev.contains(tx, ty) -> stepTrackPage(-1)
                    l.btnTrackPageNext.contains(tx, ty) -> stepTrackPage(1)
                    l.btnTrackPlay.contains(tx, ty) -> tryLaunchSelectedTrack(records)
                    else -> {
                        for (mIdx in l.trackModeTabs.indices) {
                            if (l.trackModeTabs[mIdx].contains(tx, ty)) {
                                config.gameMode = when (mIdx) {
                                    0 -> GameMode.ARCADE_TOUR
                                    1 -> GameMode.TIME_TRIAL
                                    else -> GameMode.ENDLESS
                                }
                                config.showcaseMode = false
                                syncLayoutMode(config)
                                pendingAction = HudAction.UI_TAP_HAPTIC
                                return
                            }
                        }
                        val pageStart = trackSelectPage * NeonApexUiControls.TRACK_CARDS_PER_PAGE
                        for (slot in l.trackCards.indices) {
                            val idx = pageStart + slot
                            if (idx >= Levels.all.size) break
                            if (l.trackCards[slot].contains(tx, ty)) {
                                val unlocked = records?.isUnlocked(idx) ?: TrackUnlockRules.isUnlocked(idx, emptySet())
                                if (unlocked) {
                                    if (selectedTrackIndex == idx) {
                                        pendingAction = HudAction.PLAY_SELECTED_TRACK
                                    } else {
                                        selectedTrackIndex = idx
                                        trackStatusHint = ""
                                        trackStatusHintTimer = 0f
                                        pendingAction = HudAction.UI_TAP_HAPTIC
                                    }
                                } else {
                                    trackStatusHint = TrackUnlockRules.unlockRequirementText(Levels.all[idx])
                                    trackStatusHintTimer = 2.6f
                                    pendingAction = HudAction.UI_TAP_HAPTIC
                                }
                                break
                            }
                        }
                    }
                }
            }
            GamePhase.GARAGE -> handleGarageInput(tx, ty, config, records)
            else -> Unit
        }
    }

    private fun markSettingsDirty() {
        settingsDirty = true
        pendingAction = HudAction.UI_TAP_HAPTIC
    }

    private fun stepTrackPage(delta: Int) {
        val pageCount = ((Levels.all.size - 1) / NeonApexUiControls.TRACK_CARDS_PER_PAGE) + 1
        if (pageCount <= 1) return
        trackSelectPage = (trackSelectPage + delta).coerceIn(0, pageCount - 1)
        pendingAction = HudAction.UI_TAP_HAPTIC
    }

    private fun tryLaunchSelectedTrack(records: SessionRecords?) {
        val unlocked = records?.isUnlocked(selectedTrackIndex)
            ?: TrackUnlockRules.isUnlocked(selectedTrackIndex, emptySet())
        if (unlocked) {
            pendingAction = HudAction.PLAY_SELECTED_TRACK
        } else {
            val lvl = Levels.all.getOrNull(selectedTrackIndex)
            if (lvl != null) {
                trackStatusHint = TrackUnlockRules.unlockRequirementText(lvl)
                trackStatusHintTimer = 2.6f
            }
        }
    }

    private fun handleGarageInput(
        tx: Float,
        ty: Float,
        config: RenderConfig,
        records: SessionRecords?,
    ) {
        val l = layout
        if (l.btnGarageBack.contains(tx, ty)) {
            pendingAction = HudAction.BACK
            return
        }
        val categories = GarageCategory.entries
        for (i in l.garageCategoryTabs.indices) {
            if (i < categories.size && l.garageCategoryTabs[i].contains(tx, ty)) {
                garageCategory = categories[i]
                val items = GarageCatalog.itemsFor(garageCategory)
                selectedGarageItemId = when (garageCategory) {
                    GarageCategory.PAINT -> previewPaintId
                    GarageCategory.GLOW -> previewGlowId
                    GarageCategory.RIM -> previewRimId
                    GarageCategory.LUT -> items.firstOrNull()?.id ?: ""
                }
                garageStatusHint = ""
                garageStatusHintTimer = 0f
                pendingAction = HudAction.UI_TAP_HAPTIC
                return
            }
        }
        val items = GarageCatalog.itemsFor(garageCategory)
        for (i in l.garageItemRows.indices) {
            if (i < items.size && l.garageItemRows[i].contains(tx, ty)) {
                val item = items[i]
                selectedGarageItemId = item.id
                when (item.category) {
                    GarageCategory.PAINT -> previewPaintId = item.id
                    GarageCategory.GLOW -> previewGlowId = item.id
                    GarageCategory.RIM -> previewRimId = item.id
                    GarageCategory.LUT -> {
                        item.lutPreset?.let { config.gradePreset = it }
                    }
                }
                config.previewGarageColors(previewPaintId, previewGlowId, previewRimId)
                val unlocked = isGarageItemUnlocked(item, records)
                garageStatusHint = if (unlocked) "" else item.unlockDescription
                garageStatusHintTimer = if (unlocked) 0f else 3.0f
                pendingAction = HudAction.GARAGE_PREVIEW
                return
            }
        }
        if (l.btnGarageEquip.contains(tx, ty)) {
            val item = GarageCatalog.byId(selectedGarageItemId) ?: return
            if (isGarageItemUnlocked(item, records)) {
                pendingAction = HudAction.GARAGE_EQUIP
                garageStatusHint = if (item.category == GarageCategory.LUT) {
                    LABEL_LUT_APPLIED
                } else {
                    LABEL_EQUIPPED
                }
                garageStatusHintTimer = 1.6f
            } else {
                garageStatusHint = item.unlockDescription
                garageStatusHintTimer = 2.8f
                pendingAction = HudAction.UI_TAP_HAPTIC
            }
        }
    }

    private fun isGarageItemUnlocked(item: GarageItem, records: SessionRecords?): Boolean {
        if (item.isDefault) return true
        val g = records?.garageSave ?: return false
        return when (item.category) {
            GarageCategory.PAINT -> g.unlockedPaintIds.contains(item.id)
            GarageCategory.GLOW -> g.unlockedGlowIds.contains(item.id)
            GarageCategory.RIM -> g.unlockedRimIds.contains(item.id)
            GarageCategory.LUT -> g.unlockedLutIds.contains(item.id)
        }
    }

    private fun isGarageItemEquipped(item: GarageItem, config: RenderConfig, records: SessionRecords?): Boolean {
        val g = records?.garageSave
        return when (item.category) {
            GarageCategory.PAINT -> (g?.equippedPaintId ?: config.carAppearance.paintId) == item.id
            GarageCategory.GLOW -> (g?.equippedGlowId ?: config.carAppearance.glowId) == item.id
            GarageCategory.RIM -> (g?.equippedRimId ?: config.carAppearance.rimId) == item.id
            GarageCategory.LUT -> item.lutPreset != null && config.colorGradeOverride.toPresetOrNull() == item.lutPreset
        }
    }

    private fun handleInspectorTap(tx: Float, ty: Float, config: RenderConfig) {
        val rows = layout.pillarRows
        for (i in rows.indices) {
            if (rows[i].contains(tx, ty)) {
                when (i) {
                    0 -> config.proceduralInstancing = !config.proceduralInstancing
                    1 -> config.pbrTextures = !config.pbrTextures
                    2 -> config.planarReflections = !config.planarReflections
                    3 -> config.emissiveBloom = !config.emissiveBloom
                    4 -> config.volumetricLight = !config.volumetricLight
                    5 -> config.colorGrading = !config.colorGrading
                }
                telemetryRefreshAccum = TELEMETRY_INTERVAL_SEC
                return
            }
        }
        if (layout.lutRow.contains(tx, ty)) {
            config.gradePreset = config.gradePreset.nextUnlocked(config.unlockedLutIds)
        }
    }

    private fun cycleRadioStation(config: RenderConfig) {
        val next = config.radioStation.next()
        config.radioStation = next
        settingsDirty = true
        radioToastTimer = RADIO_TOAST_SEC
        radioToastStationIndex = next.ordinal
        radioToastMuted = config.muted
    }

    fun render(
        sim: RacingSimulation,
        config: RenderConfig,
        telemetry: FrameTelemetry,
        phase: GamePhase = sim.phase,
        results: ResultsSummary? = null,
        onboarding: OnboardingCueState? = null,
        splashState: SplashIntroState? = null,
        reducedMotion: Boolean = config.reducedMotion,
        records: SessionRecords? = null,
        edgeGuide: EdgeSteerGuideState? = null,
    ) {
        val dt = Gdx.graphics.deltaTime.coerceIn(0f, 0.05f)
        uiClock += dt
        if (radioToastTimer > 0f) {
            radioToastTimer = (radioToastTimer - dt).coerceAtLeast(0f)
        }
        if (trackStatusHintTimer > 0f) {
            trackStatusHintTimer = (trackStatusHintTimer - dt).coerceAtLeast(0f)
            if (trackStatusHintTimer == 0f) trackStatusHint = ""
        }
        if (settingsStatusHintTimer > 0f) {
            settingsStatusHintTimer = (settingsStatusHintTimer - dt).coerceAtLeast(0f)
            if (settingsStatusHintTimer == 0f) settingsStatusHint = ""
        }
        if (garageStatusHintTimer > 0f) {
            garageStatusHintTimer = (garageStatusHintTimer - dt).coerceAtLeast(0f)
            if (garageStatusHintTimer == 0f) garageStatusHint = ""
        }
        if (phase != lastRenderedPhase) {
            if (phase == GamePhase.LEVEL_CLEAR || phase == GamePhase.TIME_UP) {
                resultsAnimTimer = 0f
            }
            if (lastRenderedPhase == GamePhase.COUNTDOWN && phase == GamePhase.PLAYING) {
                greenLightTimer = StartLightState.GREEN_TOTAL_SEC
            } else if (phase != GamePhase.PLAYING && phase != GamePhase.PAUSED) {
                greenLightTimer = 0f
            }
            lastRenderedPhase = phase
        }
        if (phase == GamePhase.PLAYING && greenLightTimer > 0f) {
            greenLightTimer = (greenLightTimer - dt).coerceAtLeast(0f)
        }
        if (phase == GamePhase.LEVEL_CLEAR || phase == GamePhase.TIME_UP) {
            resultsAnimTimer += dt
        }
        syncLayoutMode(config)

        if (phase == GamePhase.SPLASH) {
            renderSplashIntro(splashState, reducedMotion)
            return
        }

        if (phase == GamePhase.TITLE) {
            renderTitleScreen(config, reducedMotion)
            return
        }

        if (phase == GamePhase.SETTINGS) {
            renderSettingsScreen(config)
            return
        }

        if (phase == GamePhase.ABOUT) {
            renderAboutScreen()
            return
        }

        if (phase == GamePhase.TRACK_SELECT) {
            renderTrackSelectScreen(config, records)
            return
        }

        if (phase == GamePhase.GARAGE) {
            renderGarageScreen(config, records)
            return
        }

        val l = layout
        val m = viewportMetrics
        val daytime = if (sim.gameMode == GameMode.ENDLESS) {
            sim.endlessDayFactor > 0.5f
        } else {
            config.daytime || config.dayFactor > 0.5f
        }
        val cardAlpha = if (daytime) 0.93f else 0.80f
        val secondaryTextColor = if (daytime) COL_TEXT_SECONDARY_DAY else COL_TEXT_SECONDARY
        val showDebug = config.showDebugChrome
        val showTelemetryStrip = config.showTelemetry || showDebug
        val showInspectorDrawer = showDebug && inspectorOpen

        // Refresh cached dirty strings before drawing (zero heap alloc per frame)
        refreshHudStrings(sim, config, telemetry, dt, showTelemetryStrip)

        val isTimeTrial = sim.gameMode == GameMode.TIME_TRIAL
        val isEndless = sim.gameMode == GameMode.ENDLESS
        val isLowTime = !isTimeTrial && phase == GamePhase.PLAYING && sim.timeRemaining <= Tuning.LOW_TIME_WARNING_SEC
        val pulse = if (isLowTime && !reducedMotion) 0.5f + 0.5f * sin(sim.elapsedTime * 12f) else 0f
        val showSplitChip = isTimeTrial && phase == GamePhase.PLAYING
        val showCombo = !isTimeTrial && phase == GamePhase.PLAYING && (sim.comboTimer > 0f || sim.comboMultiplier > 1)
        val lightStage = StartLightState.stageFor(phase, sim.countdownRemaining, greenLightTimer)
        val lightAlpha = StartLightState.computeAlpha(lightStage, greenLightTimer, reducedMotion)
        val lightPulse = StartLightState.computeBeatPulse(lightStage, sim.countdownRemaining, greenLightTimer, reducedMotion)
        val suppressGoBanner = sim.bannerText == LABEL_GO && lightStage == StartLightStage.GREEN
        val showBanner = phase == GamePhase.PLAYING && !suppressGoBanner && sim.bannerTimer > 0f && sim.bannerText.isNotEmpty()
        val showPopup = phase == GamePhase.PLAYING && !showBanner && sim.lastPopupTimer > 0f && sim.lastPopupText.isNotEmpty()
        val showOnboarding = phase == GamePhase.PLAYING && onboarding != null && onboarding.visible
        val showRadioToast = phase == GamePhase.PLAYING && radioToastTimer > 0f
        val radioToastAlpha = if (showRadioToast) (radioToastTimer / RADIO_TOAST_FADE_SEC).coerceIn(0f, 1f) else 0f
        val radioAccent = radioAccentColor(config.radioStation)
        val radioActive = config.radioStation.isMusic && !config.muted

        val toastWidth = if (showRadioToast) {
            glyphLayout.setText(smallFont, sbRadioToast)
            glyphLayout.width + 24f
        } else {
            0f
        }

        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST)
        Gdx.gl.glDisable(GL20.GL_CULL_FACE)
        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)

        shapes.projectionMatrix = uiCam.combined
        batch.projectionMatrix = uiCam.combined

        // =========================================================================
        // PASS 1: Filled shapes, rounded borders, and crisp vector icons (zero alloc)
        // =========================================================================
        shapes.begin(ShapeRenderer.ShapeType.Filled)

        // 1A. Top-left Speedometer + Nitro card
        tmpColor.set(COL_SURFACE_BASE.r, COL_SURFACE_BASE.g, COL_SURFACE_BASE.b, cardAlpha)
        shapes.color = tmpColor
        UiIcons.drawRoundedRectFilled(shapes, l.speedCard.x, l.speedCard.y, l.speedCard.width, l.speedCard.height, 10f)
        shapes.color = if (daytime) COL_BORDER_DAY else COL_ACCENT_CYAN_BORDER
        UiIcons.drawRoundedRectBorder(shapes, l.speedCard.x, l.speedCard.y, l.speedCard.width, l.speedCard.height, 10f, 1.5f)

        // Nitro bar track & animated fill (magenta boosting, amber drift-charge, cyan normal)
        val nitroFrac = (sim.nitro / Tuning.NITRO_MAX).coerceIn(0f, 1f)
        val nitroBarX = l.speedCard.x + 14f
        val nitroBarY = l.speedCard.y + 14f
        val nitroBarW = l.speedCard.width - 28f
        shapes.color = COL_BAR_TRACK
        shapes.rect(nitroBarX, nitroBarY, nitroBarW, 13f)
        shapes.color = when {
            sim.isBoosting -> COL_NITRO_BOOST
            sim.isDrifting -> COL_ACCENT_WARN
            sim.isSlipstreaming -> COL_ACCENT_SUCCESS
            else -> COL_ACCENT_PRIMARY
        }
        shapes.rect(nitroBarX, nitroBarY, nitroBarW * nitroFrac, 13f)

        // Compact Radio pill
        drawActionButton(l.radioButton, active = radioActive, accent = radioAccent, radius = 10f, daytime = daytime)
        UiIcons.drawRadioEqualizer(
            shapes = shapes,
            x = l.radioButton.x + 14f,
            baseY = l.radioButton.y + 14f,
            station = config.radioStation,
            muted = config.muted,
            uiClock = if (reducedMotion) 0.5f else uiClock,
            activeColor = radioAccent,
            inactiveColor = COL_MUTED_ICON,
            slashColor = COL_ACCENT_DANGER,
        )
        if (showRadioToast) {
            tmpColor.set(COL_SURFACE_BASE.r, COL_SURFACE_BASE.g, COL_SURFACE_BASE.b, (if (daytime) 0.95f else 0.90f) * radioToastAlpha)
            shapes.color = tmpColor
            UiIcons.drawRoundedRectFilled(shapes, l.radioButton.right + 10f, l.radioButton.y + 8f, toastWidth, 34f, 8f)
            tmpBorderColor.set(radioAccent.r, radioAccent.g, radioAccent.b, (if (daytime) 0.96f else 0.90f) * radioToastAlpha)
            shapes.color = tmpBorderColor
            UiIcons.drawRoundedRectBorder(shapes, l.radioButton.right + 10f, l.radioButton.y + 8f, toastWidth, 34f, 8f, 1.5f)
        }

        // Optional Telemetry pill (hidden in clean arcade gameplay!)
        if (showTelemetryStrip) {
            glyphLayout.setText(smallFont, sbTelemetry)
            val pillW = (glyphLayout.width + 20f).coerceAtLeast(240f)
            tmpColor.set(COL_SURFACE_BASE.r, COL_SURFACE_BASE.g, COL_SURFACE_BASE.b, if (daytime) 0.94f else 0.80f)
            shapes.color = tmpColor
            UiIcons.drawRoundedRectFilled(shapes, l.statusPill.x, l.statusPill.y, pillW, l.statusPill.height, 6f)
            shapes.color = if (daytime) COL_BORDER_DAY else COL_BORDER_SUBTLE
            UiIcons.drawRoundedRectBorder(shapes, l.statusPill.x, l.statusPill.y, pillW, l.statusPill.height, 6f, 1f)
        }

        // 1B. Top-center Timer + Lap/Checkpoints + Score card
        if (isLowTime) {
            tmpColor.set(0.24f + pulse * 0.10f, 0.04f, 0.08f, 0.94f)
        } else {
            tmpColor.set(COL_SURFACE_BASE.r, COL_SURFACE_BASE.g, COL_SURFACE_BASE.b, cardAlpha)
        }
        shapes.color = tmpColor
        UiIcons.drawRoundedRectFilled(shapes, l.timerCard.x, l.timerCard.y, l.timerCard.width, l.timerCard.height, 10f)
        shapes.color = if (isLowTime) COL_ACCENT_DANGER else if (daytime) COL_ACCENT_SUCCESS_STRONG else COL_ACCENT_SUCCESS
        UiIcons.drawRoundedRectBorder(shapes, l.timerCard.x, l.timerCard.y, l.timerCard.width, l.timerCard.height, 10f, if (isLowTime) 2f else 1.5f)

        // Checkpoint pip strip inside timer card
        val totalCps = sim.checkpointGates.size
        if (totalCps > 0) {
            val pipW = 18f
            val pipGap = 6f
            val totalPipW = totalCps * pipW + (totalCps - 1) * pipGap
            val pipStartX = l.timerCard.centerX - totalPipW * 0.5f
            val pipY = l.timerCard.y + 30f
            for (i in 0 until totalCps) {
                val hitThisLap = sim.checkpointGates[i].activeLap > sim.lap
                shapes.color = if (hitThisLap) COL_ACCENT_SUCCESS else COL_BAR_TRACK
                shapes.rect(pipStartX + i * (pipW + pipGap), pipY, pipW, 6f)
            }
        }

        // Time Trial live split delta chip OR Active Combo Multiplier chip
        if (showSplitChip) {
            val delta = sim.ghostSplitDeltaSec
            val chipFill = when {
                delta == null -> COL_SURFACE_ELEVATED
                delta <= 0f -> COL_BANNER_GREEN_BG_DAY
                else -> COL_DANGER_SUBTLE_BG
            }
            val chipBorder = when {
                delta == null -> COL_BORDER_SUBTLE
                delta <= 0f -> COL_ACCENT_SUCCESS
                else -> COL_ACCENT_DANGER
            }
            shapes.color = chipFill
            UiIcons.drawRoundedRectFilled(shapes, l.comboChip.x, l.comboChip.y, l.comboChip.width, l.comboChip.height, 8f)
            shapes.color = chipBorder
            UiIcons.drawRoundedRectBorder(shapes, l.comboChip.x, l.comboChip.y, l.comboChip.width, l.comboChip.height, 8f, 1.5f)
        } else if (showCombo) {
            tmpColor.set(0.14f, 0.09f, 0.04f, if (daytime) 0.95f else 0.90f)
            shapes.color = tmpColor
            UiIcons.drawRoundedRectFilled(shapes, l.comboChip.x, l.comboChip.y, l.comboChip.width, l.comboChip.height, 8f)
            shapes.color = COL_ACCENT_WARN
            UiIcons.drawRoundedRectBorder(shapes, l.comboChip.x, l.comboChip.y, l.comboChip.width, l.comboChip.height, 8f, 1.5f)
            val decayW = (l.comboChip.width - 16f) * sim.comboDecayFraction
            shapes.color = COL_BAR_TRACK
            shapes.rect(l.comboChip.x + 8f, l.comboChip.y + 4f, l.comboChip.width - 16f, 4f)
            shapes.color = COL_ACCENT_WARN
            shapes.rect(l.comboChip.x + 8f, l.comboChip.y + 4f, decayW, 4f)
        }

        // Floating non-overlapping event banner / popup
        if (showBanner || showPopup) {
            val isGreen = if (showBanner) isGreenBanner(sim.bannerText) else false
            shapes.color = if (isGreen) {
                if (daytime) COL_BANNER_GREEN_BG_DAY else COL_BANNER_GREEN_BG
            } else {
                if (daytime) COL_BANNER_CYAN_BG_DAY else COL_BANNER_CYAN_BG
            }
            UiIcons.drawRoundedRectFilled(shapes, l.bannerCard.x, l.bannerCard.y, l.bannerCard.width, l.bannerCard.height, 10f)
            shapes.color = if (isGreen) COL_ACCENT_SUCCESS else COL_ACCENT_PRIMARY
            UiIcons.drawRoundedRectBorder(shapes, l.bannerCard.x, l.bannerCard.y, l.bannerCard.width, l.bannerCard.height, 10f, if (daytime) 2f else 1.5f)
        }

        // 1C. Top-right Tier 1 icon-only utility buttons (clean arcade: Pause, Camera, Mute)
        drawActionButton(l.btnPause, active = phase == GamePhase.PAUSED, accent = COL_ACCENT_PRIMARY, radius = 10f, daytime = daytime)
        UiIcons.drawPauseIcon(shapes, l.btnPause, COL_TEXT_PRIMARY)

        drawActionButton(l.btnCamera, active = false, accent = COL_ACCENT_BLUE, radius = 10f, daytime = daytime)
        UiIcons.drawCameraIcon(shapes, l.btnCamera, COL_TEXT_PRIMARY)

        drawActionButton(l.btnMute, active = !config.muted, accent = if (config.muted) COL_ACCENT_DANGER else COL_ACCENT_SUCCESS, radius = 10f, daytime = daytime)
        UiIcons.drawMuteIcon(shapes, l.btnMute, config.muted, COL_ACCENT_SUCCESS, COL_ACCENT_DANGER)

        // Optional debug/showcase top-right buttons (hidden in clean arcade gameplay!)
        if (showDebug) {
            drawActionButton(l.btnInspector, active = inspectorOpen, accent = COL_ACCENT_PRIMARY, radius = 10f, daytime = daytime)
            UiIcons.drawInspectorIcon(shapes, l.btnInspector, if (inspectorOpen) COL_TEXT_PRIMARY else COL_ACCENT_PRIMARY)

            drawActionButton(l.btnAutopilot, active = config.autopilot, accent = COL_ACCENT_SUCCESS, radius = 10f, daytime = daytime)
            UiIcons.drawAutopilotIcon(shapes, l.btnAutopilot, if (config.autopilot) COL_ACCENT_SUCCESS else COL_TEXT_SECONDARY)

            drawActionButton(l.btnTimeOfDay, active = config.daytime, accent = COL_ACCENT_WARN, radius = 10f, daytime = daytime)
            UiIcons.drawTimeOfDayIcon(shapes, l.btnTimeOfDay, config.daytime, COL_SUN, COL_MOON, COL_SURFACE_BASE)
        }

        // 1D. Bottom driving controls (split EDGE_STEER with translucent fade-out, or DRAG_SLIDER)
        val isEdgeSteer = config.controlLayout == ControlLayout.EDGE_STEER
        if (config.controlLayout == ControlLayout.DRAG_SLIDER) {
            val sRect = l.dragSlider
            val sliderActive = dragSliderPointerId >= 0
            drawActionButton(sRect, active = sliderActive, accent = COL_ACCENT_PRIMARY, radius = 14f, daytime = daytime)
            val trackX = sRect.x + 22f
            val trackW = sRect.width - 44f
            val trackCy = sRect.centerY
            // Outer bar track + deadzone band + center notch
            shapes.color = COL_BAR_TRACK
            UiIcons.drawRoundedRectFilled(shapes, trackX, trackCy - 5f, trackW, 10f, 5f)
            val dzW = trackW * SettingsBounds.DRAG_SLIDER_DEADZONE
            tmpColor.set(COL_BORDER_SUBTLE.r, COL_BORDER_SUBTLE.g, COL_BORDER_SUBTLE.b, 0.9f)
            shapes.color = tmpColor
            shapes.rect(sRect.centerX - dzW * 0.5f, trackCy - 5f, dzW, 10f)
            shapes.color = COL_BORDER_INTERACTIVE
            UiIcons.drawRoundedRectBorder(shapes, trackX, trackCy - 5f, trackW, 10f, 5f, 1.2f)
            shapes.color = COL_TEXT_SECONDARY
            shapes.rect(sRect.centerX - 1f, trackCy - 12f, 2f, 24f)
            // Sliding thumb knob
            val knobX = sRect.centerX + dragSliderSteer * (trackW * 0.5f - 16f)
            shapes.color = if (sliderActive) COL_NITRO_BOOST else COL_ACCENT_PRIMARY
            shapes.circle(knobX, trackCy, 19f, 20)
            shapes.color = COL_TEXT_PRIMARY
            shapes.circle(knobX, trackCy, 7f, 12)
            // Left/Right directional chevron ticks
            UiIcons.drawLeftChevron(shapes, UiRect(sRect.x + 6f, trackCy - 8f, 16f, 16f), COL_TEXT_SECONDARY)
            UiIcons.drawRightChevron(shapes, UiRect(sRect.right - 22f, trackCy - 8f, 16f, 16f), COL_TEXT_SECONDARY)
        } else {
            val gAlpha = edgeGuide?.guideAlpha ?: 0f
            val leftGlow = edgeGuide?.pressedGlowAlpha(leftHeld, reducedMotion) ?: 0f
            val rightGlow = edgeGuide?.pressedGlowAlpha(rightHeld, reducedMotion) ?: 0f
            UiIcons.drawEdgeSteerGuide(
                shapes = shapes,
                rect = l.btnLeft,
                isLeft = true,
                guideAlpha = gAlpha,
                pressed = leftHeld,
                pressedGlowAlpha = leftGlow,
                daytime = daytime,
                scratchColor = tmpColor,
                bgColor = COL_SPLASH_BG,
                accentColor = COL_ACCENT_PRIMARY,
                chevronColor = COL_TEXT_PRIMARY,
            )
            UiIcons.drawEdgeSteerGuide(
                shapes = shapes,
                rect = l.btnRight,
                isLeft = false,
                guideAlpha = gAlpha,
                pressed = rightHeld,
                pressedGlowAlpha = rightGlow,
                daytime = daytime,
                scratchColor = tmpColor,
                bgColor = COL_SPLASH_BG,
                accentColor = COL_ACCENT_PRIMARY,
                chevronColor = COL_TEXT_PRIMARY,
            )
        }

        if (isEdgeSteer && !brakeHeld) {
            drawQuietBrakeButton(l.btnBrake, radius = 14f, daytime = daytime)
            UiIcons.drawBrakeIcon(shapes, l.btnBrake, COL_BRAKE_ICON_QUIET, scale = 0.80f)
        } else {
            drawActionButton(l.btnBrake, active = brakeHeld, accent = COL_BRAKE, radius = 14f, daytime = daytime)
            UiIcons.drawBrakeIcon(shapes, l.btnBrake, COL_BRAKE_ICON, scale = if (isEdgeSteer) 0.88f else 1f)
        }

        val boostActive = boostHeld || boostLatched || sim.isBoosting
        drawActionButton(l.btnBoost, active = boostActive, accent = COL_NITRO_BOOST, radius = 14f, daytime = daytime)
        val latchedBorderShown = isEdgeSteer && boostLatched
        if (latchedBorderShown) {
            tmpBorderColor.set(COL_NITRO_ICON.r, COL_NITRO_ICON.g, COL_NITRO_ICON.b, 0.96f)
            shapes.color = tmpBorderColor
            UiIcons.drawRoundedRectBorder(
                shapes,
                l.btnBoost.x - 3f,
                l.btnBoost.y - 3f,
                l.btnBoost.width + 6f,
                l.btnBoost.height + 6f,
                16f,
                2.5f,
            )
        }
        val boostRingStage = StartLightState.boostRingStageFor(lightStage)
        if (boostRingStage != BoostRingStage.NONE) {
            UiIcons.drawBoostStartLightRing(
                shapes = shapes,
                rect = l.btnBoost,
                ringColor = if (boostRingStage == BoostRingStage.AMBER) COL_LIGHT_AMBER else COL_LIGHT_GREEN,
                darkHaloColor = COL_LIGHT_HOUSING,
                alpha = lightAlpha,
                beatPulse = lightPulse,
                reducedMotion = reducedMotion,
                daytime = daytime,
                extraPad = if (latchedBorderShown) 3.5f else 0f,
                scratchColor = tmpColor,
            )
        }
        val boostIconColor = when {
            boostLatched -> COL_TEXT_PRIMARY
            boostActive || nitroFrac >= 0.20f -> COL_NITRO_ICON
            else -> COL_NITRO_ICON_LOW
        }
        UiIcons.drawBoostIcon(shapes, l.btnBoost, boostIconColor, centerYOffset = 6f)
        val boostMeterColor = when {
            boostLatched || sim.isBoosting -> COL_NITRO_FILL_ACTIVE
            sim.isDrifting && nitroFrac > 0.01f -> COL_ACCENT_WARN
            sim.isSlipstreaming && nitroFrac > 0.01f -> COL_ACCENT_SUCCESS
            nitroFrac >= 0.20f -> COL_ACCENT_PRIMARY
            else -> COL_NITRO_FILL_LOW
        }
        UiIcons.drawBoostNitroMeter(
            shapes = shapes,
            rect = l.btnBoost,
            fraction = nitroFrac,
            trackColor = COL_BAR_TRACK,
            trackBorderColor = COL_BORDER_INTERACTIVE,
            fillColor = boostMeterColor,
        )

        // 1E. Optional 6-Pillar Pipeline Inspector Drawer (>= 48f rows, >= 8f gap)
        if (showInspectorDrawer) {
            drawInspectorShapes(config, l)
        }

        // 1F. Non-blocking First-Run Onboarding cue strip
        if (showOnboarding) {
            drawOnboardingShapes(l)
        }

        // 1G. Phase Overlays (COUNTDOWN / PAUSED / LEVEL_CLEAR / TIME_UP / SETTINGS / menu shells)
        when (phase) {
            GamePhase.COUNTDOWN -> {
                tmpColor.set(COL_SCRIM.r, COL_SCRIM.g, COL_SCRIM.b, 0.18f)
                shapes.color = tmpColor
                shapes.rect(0f, 0f, m.worldWidth, m.worldHeight)
            }
            GamePhase.PAUSED -> drawPauseModalShapes(l)
            GamePhase.LEVEL_CLEAR -> drawClearModalShapes(l, results, reducedMotion)
            GamePhase.TIME_UP -> drawTimeUpModalShapes(l)
            GamePhase.PLAYING, GamePhase.SETTINGS, GamePhase.ABOUT, GamePhase.TRACK_SELECT -> Unit
            else -> drawGenericShellShapes(phase, l, m)
        }

        // 1H. Racing start-light gantry (visible during COUNTDOWN and brief PLAYING green hold)
        if (lightStage != StartLightStage.HIDDEN) {
            // Sit cleanly above the player car silhouette while keeping >= 12f below bannerCard.
            val maxGantryCy = l.bannerCard.y - 74f
            val gantryCy = (m.safeCenterY + 26f).coerceAtMost(maxGantryCy)
            UiIcons.drawStartLightGantry(
                shapes = shapes,
                centerX = m.safeCenterX,
                centerY = gantryCy,
                stage = lightStage,
                alpha = lightAlpha,
                beatPulse = lightPulse,
                daytime = daytime,
                scratchColor = tmpColor,
                housingColor = COL_LIGHT_HOUSING,
                bezelBorderColor = if (daytime) COL_LIGHT_BEZEL_DAY else COL_LIGHT_BEZEL_NIGHT,
                socketColor = COL_LIGHT_SOCKET,
                socketRingColor = COL_LIGHT_SOCKET_RING,
                redColor = COL_LIGHT_RED,
                redCoreColor = COL_LIGHT_RED_CORE,
                amberColor = COL_LIGHT_AMBER,
                amberCoreColor = COL_LIGHT_AMBER_CORE,
                greenColor = COL_LIGHT_GREEN,
                greenCoreColor = COL_LIGHT_GREEN_CORE,
                glyphDarkColor = COL_LIGHT_GLYPH,
                shadowColor = COL_LIGHT_SHADOW,
            )
        }

        shapes.end()

        // =========================================================================
        // PASS 2: Crisp HUD & Modal Text Labels (zero String.format / allocs)
        // =========================================================================
        batch.begin()

        // Top-left speed + unit + lap/time
        bigFont.color = COL_TEXT_PRIMARY
        drawTabularText(bigFont, sbSpeed, l.speedCard.x + 14f, l.speedCard.y + 89f, bigDigitAdv)
        smallFont.color = COL_ACCENT_PRIMARY
        smallFont.draw(batch, LABEL_KMH, l.speedCard.x + 14f + bigDigitAdv * 3.15f, l.speedCard.y + 72f)

        font.color = COL_TEXT_PRIMARY
        font.draw(batch, sbLap, l.speedCard.x + 188f, l.speedCard.y + 86f)
        smallFont.color = secondaryTextColor
        drawTabularText(smallFont, sbLapTime, l.speedCard.x + 188f, l.speedCard.y + 56f, smallDigitAdv)

        // Radio pill label + transient toast
        font.color = if (radioActive) COL_TEXT_PRIMARY else COL_TEXT_SECONDARY_DAY
        font.draw(batch, config.radioStation.shortLabel, l.radioButton.x + 52f, l.radioButton.y + 33f)
        if (showRadioToast) {
            tmpColor.set(radioAccent.r, radioAccent.g, radioAccent.b, radioToastAlpha)
            smallFont.color = tmpColor
            smallFont.draw(batch, sbRadioToast, l.radioButton.right + 22f, l.radioButton.y + 31f)
        }

        // Optional Telemetry strip text
        if (showTelemetryStrip) {
            smallFont.color = COL_ACCENT_PRIMARY
            smallFont.draw(batch, sbTelemetry, l.statusPill.x + 10f, l.statusPill.y + 20f)
        }

        // Top-center tabular countdown (or elapsed in Time Trial) + stage/score
        bigFont.color = when {
            isTimeTrial -> COL_ACCENT_PRIMARY
            isLowTime -> COL_TEXT_PRIMARY
            else -> COL_ACCENT_SUCCESS
        }
        val timerW = measureTabularWidth(sbTimer, bigDigitAdv)
        drawTabularText(bigFont, sbTimer, l.timerCard.centerX - timerW * 0.5f, l.timerCard.y + 81f, bigDigitAdv)

        smallFont.color = COL_TEXT_PRIMARY
        glyphLayout.setText(smallFont, sbStage)
        smallFont.draw(batch, sbStage, l.timerCard.centerX - glyphLayout.width * 0.5f, l.timerCard.y + 22f)

        // Split delta chip (Time Trial) OR Combo multiplier chip
        if (showSplitChip) {
            val delta = sim.ghostSplitDeltaSec
            smallFont.color = when {
                delta == null -> COL_TEXT_SECONDARY
                delta <= 0f -> COL_ACCENT_SUCCESS
                else -> COL_ACCENT_DANGER
            }
            glyphLayout.setText(smallFont, sbSplitDelta)
            smallFont.draw(batch, sbSplitDelta, l.comboChip.centerX - glyphLayout.width * 0.5f, l.comboChip.y + 22f)
        } else if (showCombo) {
            smallFont.color = COL_ACCENT_WARN
            glyphLayout.setText(smallFont, sbCombo)
            smallFont.draw(batch, sbCombo, l.comboChip.centerX - glyphLayout.width * 0.5f, l.comboChip.y + 24f)
        }

        // Floating event banner / popup
        if (showBanner || showPopup) {
            val text = if (showBanner) sim.bannerText else sim.lastPopupText
            val isGreen = if (showBanner) isGreenBanner(sim.bannerText) else false
            font.color = if (isGreen) COL_ACCENT_SUCCESS else COL_ACCENT_PRIMARY
            glyphLayout.setText(font, text)
            font.draw(batch, text, l.bannerCard.centerX - glyphLayout.width * 0.5f, l.bannerCard.centerY + glyphLayout.height * 0.5f)
        }

        // Optional Inspector Drawer text
        if (showInspectorDrawer) {
            drawInspectorText(config, l)
        }

        // Non-blocking First-Run Onboarding cue text
        if (showOnboarding) {
            drawOnboardingText(l)
        }

        // Phase overlay text
        when (phase) {
            GamePhase.COUNTDOWN -> Unit // Start-light gantry replaces 3-2-1 text
            GamePhase.PAUSED -> drawPauseModalText(sim, config, l)
            GamePhase.LEVEL_CLEAR -> drawClearModalText(sim, results, records, l)
            GamePhase.TIME_UP -> drawTimeUpModalText(sim, records, l)
            GamePhase.PLAYING, GamePhase.SETTINGS, GamePhase.ABOUT, GamePhase.TRACK_SELECT -> Unit
            else -> drawGenericShellText(phase, sim, l)
        }

        batch.end()
        Gdx.gl.glEnable(GL20.GL_BLEND)
    }

    private fun renderSplashIntro(splashState: SplashIntroState?, reducedMotion: Boolean) {
        val m = viewportMetrics
        val cx = m.safeCenterX
        val cy = m.safeCenterY
        val progress = splashState?.progress ?: 1f
        val alpha = splashState?.visualAlpha(reducedMotion) ?: 1f
        val scale = splashState?.visualScale(reducedMotion) ?: 1f
        val hintAlpha = splashState?.hintAlpha(reducedMotion) ?: 0.78f

        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST)
        Gdx.gl.glDisable(GL20.GL_CULL_FACE)
        Gdx.gl.glClearColor(COL_SPLASH_BG.r, COL_SPLASH_BG.g, COL_SPLASH_BG.b, 1f)
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)
        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)

        shapes.projectionMatrix = uiCam.combined
        batch.projectionMatrix = uiCam.combined

        // Compute layout anchored to safe center
        val logoH = 196f * scale
        val logoW = logoH * STUDIO_LOGO_ASPECT
        val logoX = cx - logoW * 0.5f
        val logoY = cy + 68f - (logoH - 196f) * 0.5f
        val barW = 300f
        val barH = 6f
        val barX = cx - barW * 0.5f
        val barY = m.safeBottom + 86f
        val emblemCy = cy - 72f

        // Shapes pass: subtle backdrop accent line, Neon Apex emblem, progress bar
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        shapes.color = COL_SPLASH_BG
        shapes.rect(0f, 0f, m.worldWidth, m.worldHeight)

        // Subtle dark elevated studio halo behind mascot (matches dark arcade polarity)
        tmpColor.set(COL_SURFACE_BASE.r, COL_SURFACE_BASE.g, COL_SURFACE_BASE.b, 0.35f * alpha)
        shapes.color = tmpColor
        shapes.circle(cx, logoY + logoH * 0.5f, 132f * scale, 32)

        // Drawn Neon Apex emblem beside/above title lockup
        tmpColor.set(COL_ACCENT_PRIMARY.r, COL_ACCENT_PRIMARY.g, COL_ACCENT_PRIMARY.b, alpha)
        tmpBorderColor.set(COL_NITRO_BOOST.r, COL_NITRO_BOOST.g, COL_NITRO_BOOST.b, alpha)
        UiIcons.drawApexEmblem(shapes, cx, emblemCy, 32f * scale, tmpColor, tmpBorderColor)

        // Progress bar track + fill
        shapes.color = COL_BAR_TRACK
        UiIcons.drawRoundedRectFilled(shapes, barX, barY, barW, barH, 3f)
        if (progress > 0.01f) {
            tmpColor.set(COL_ACCENT_PRIMARY.r, COL_ACCENT_PRIMARY.g, COL_ACCENT_PRIMARY.b, 0.95f)
            shapes.color = tmpColor
            UiIcons.drawRoundedRectFilled(shapes, barX, barY, (barW * progress).coerceAtLeast(8f), barH, 3f)
        }
        shapes.end()

        // SpriteBatch pass: Happy Puppy mascot texture + copy
        batch.begin()
        val logoTex = studioLogoTexture
        if (logoTex != null) {
            batch.setColor(1f, 1f, 1f, alpha)
            batch.draw(logoTex, logoX, logoY, logoW, logoH)
            batch.setColor(1f, 1f, 1f, 1f)
        }

        tmpColor.set(COL_TEXT_SECONDARY.r, COL_TEXT_SECONDARY.g, COL_TEXT_SECONDARY.b, alpha)
        font.color = tmpColor
        glyphLayout.setText(font, LABEL_STUDIO_PRESENTS)
        font.draw(batch, LABEL_STUDIO_PRESENTS, cx - glyphLayout.width * 0.5f, cy + 44f)

        tmpColor.set(COL_TEXT_PRIMARY.r, COL_TEXT_PRIMARY.g, COL_TEXT_PRIMARY.b, alpha)
        medFont.color = tmpColor
        glyphLayout.setText(medFont, LABEL_NEON_APEX)
        medFont.draw(batch, LABEL_NEON_APEX, cx - glyphLayout.width * 0.5f, emblemCy - 46f)

        tmpColor.set(COL_TEXT_SECONDARY.r, COL_TEXT_SECONDARY.g, COL_TEXT_SECONDARY.b, hintAlpha)
        smallFont.color = tmpColor
        glyphLayout.setText(smallFont, LABEL_TAP_TO_SKIP)
        smallFont.draw(batch, LABEL_TAP_TO_SKIP, cx - glyphLayout.width * 0.5f, barY - 22f)

        batch.end()
        Gdx.gl.glEnable(GL20.GL_BLEND)
    }

    private fun renderTitleScreen(config: RenderConfig, reducedMotion: Boolean) {
        val l = layout
        val m = viewportMetrics
        val cx = m.safeCenterX
        val daytime = config.daytime || config.dayFactor > 0.5f
        val radioAccent = radioAccentColor(config.radioStation)
        val radioActive = config.radioStation.isMusic && !config.muted

        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST)
        Gdx.gl.glDisable(GL20.GL_CULL_FACE)
        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)

        shapes.projectionMatrix = uiCam.combined
        batch.projectionMatrix = uiCam.combined

        val pulse = if (reducedMotion) 0f else 0.5f + 0.5f * sin(uiClock * 3.0f)
        val emblemCy = m.safeTop - 166f
        val titleY = m.safeTop - 228f
        val subtitleY = m.safeTop - 288f

        shapes.begin(ShapeRenderer.ShapeType.Filled)

        // Subtle bottom scrim framing CTAs (leave skyline crisp edge-to-edge at top)
        tmpColor.set(COL_SPLASH_BG.r, COL_SPLASH_BG.g, COL_SPLASH_BG.b, if (daytime) 0.48f else 0.34f)
        shapes.color = tmpColor
        shapes.rect(0f, 0f, m.worldWidth, l.titlePlay.top + 24f)

        // Clean translucent dark lockup card for crisp WCAG contrast over headlights/sky
        val lockupW = 468f
        val lockupH = 212f
        val lockupX = cx - lockupW * 0.5f
        val lockupY = subtitleY - 40f
        tmpColor.set(COL_SPLASH_BG.r, COL_SPLASH_BG.g, COL_SPLASH_BG.b, if (daytime) 0.90f else 0.86f)
        shapes.color = tmpColor
        UiIcons.drawRoundedRectFilled(shapes, lockupX, lockupY, lockupW, lockupH, 20f)
        tmpBorderColor.set(COL_ACCENT_PRIMARY.r, COL_ACCENT_PRIMARY.g, COL_ACCENT_PRIMARY.b, 0.38f + pulse * 0.14f)
        shapes.color = tmpBorderColor
        UiIcons.drawRoundedRectBorder(shapes, lockupX, lockupY, lockupW, lockupH, 20f, 1.5f)

        // Crisp Neon Apex "A" emblem
        UiIcons.drawApexEmblem(shapes, cx, emblemCy, 34f, COL_ACCENT_PRIMARY, COL_NITRO_BOOST)

        // Top-left: Radio pill (Tier 2) + Mute button (Tier 1)
        drawActionButton(l.titleRadio, active = radioActive, accent = radioAccent, radius = 10f, daytime = daytime)
        UiIcons.drawRadioEqualizer(
            shapes = shapes,
            x = l.titleRadio.x + 14f,
            baseY = l.titleRadio.y + 15f,
            station = config.radioStation,
            muted = config.muted,
            uiClock = if (reducedMotion) 0.5f else uiClock,
            activeColor = radioAccent,
            inactiveColor = COL_MUTED_ICON,
            slashColor = COL_ACCENT_DANGER,
        )

        drawActionButton(l.titleMute, active = !config.muted, accent = if (config.muted) COL_ACCENT_DANGER else COL_ACCENT_SUCCESS, radius = 10f, daytime = daytime)
        UiIcons.drawMuteIcon(shapes, l.titleMute, config.muted, COL_ACCENT_SUCCESS, COL_ACCENT_DANGER)

        // Top-right: Tier 1 icon-only actions (Garage, Settings, About)
        drawActionButton(l.titleGarage, active = false, accent = COL_ACCENT_PRIMARY, radius = 10f, daytime = daytime)
        UiIcons.drawGarageIcon(shapes, l.titleGarage, COL_TEXT_PRIMARY, COL_ACCENT_PRIMARY)

        drawActionButton(l.titleSettings, active = false, accent = COL_ACCENT_PRIMARY, radius = 10f, daytime = daytime)
        UiIcons.drawSettingsIcon(shapes, l.titleSettings, COL_TEXT_PRIMARY, COL_SURFACE_BASE)

        drawActionButton(l.titleAbout, active = false, accent = COL_ACCENT_PRIMARY, radius = 10f, daytime = daytime)
        UiIcons.drawAboutIcon(shapes, l.titleAbout, COL_TEXT_PRIMARY, COL_SURFACE_BASE)

        // Prominent Tier 3 PLAY CTA
        tmpBorderColor.set(COL_ACCENT_PRIMARY.r, COL_ACCENT_PRIMARY.g, COL_ACCENT_PRIMARY.b, 0.88f + pulse * 0.12f)
        drawModalButton(l.titlePlay, COL_TITLE_PLAY_BG, tmpBorderColor, 2.5f)

        // Secondary TRACKS and MODES buttons
        drawModalButton(l.titleTracks, COL_MODAL_CARD, COL_BORDER_INTERACTIVE, 1.5f)
        UiIcons.drawTracksIcon(shapes, l.titleTracks.x + 28f, l.titleTracks.centerY, COL_ACCENT_PRIMARY)

        val modeActive = config.gameMode != GameMode.ARCADE_TOUR
        val modeAccent = when (config.gameMode) {
            GameMode.ARCADE_TOUR -> COL_ACCENT_PRIMARY
            GameMode.TIME_TRIAL -> COL_ACCENT_SUCCESS
            GameMode.ENDLESS -> COL_ACCENT_DAWN
            GameMode.PIPELINE_SHOWCASE -> COL_ACCENT_WARN
        }
        drawModalButton(
            l.titleModes,
            if (modeActive) COL_INSPECTOR_ON_BG else COL_MODAL_CARD,
            if (modeActive) modeAccent else COL_BORDER_INTERACTIVE,
            1.5f,
        )
        UiIcons.drawModesIcon(shapes, l.titleModes.x + 28f, l.titleModes.centerY, modeAccent)

        shapes.end()

        batch.begin()

        // Radio label
        font.color = if (radioActive) COL_TEXT_PRIMARY else COL_TEXT_SECONDARY_DAY
        font.draw(batch, config.radioStation.shortLabel, l.titleRadio.x + 52f, l.titleRadio.y + 34f)

        // Title wordmark with subtle cyan drop shadow + subtitle
        glyphLayout.setText(titleFont, LABEL_NEON_APEX)
        val wordX = cx - glyphLayout.width * 0.5f
        tmpColor.set(COL_ACCENT_PRIMARY.r, COL_ACCENT_PRIMARY.g, COL_ACCENT_PRIMARY.b, 0.28f)
        titleFont.color = tmpColor
        titleFont.draw(batch, LABEL_NEON_APEX, wordX + 2f, titleY - 2f)
        titleFont.color = COL_TEXT_PRIMARY
        titleFont.draw(batch, LABEL_NEON_APEX, wordX, titleY)

        font.color = COL_ACCENT_PRIMARY
        glyphLayout.setText(font, LABEL_SUBTITLE)
        font.draw(batch, LABEL_SUBTITLE, cx - glyphLayout.width * 0.5f, subtitleY)

        // CTA labels
        medFont.color = COL_TEXT_PRIMARY
        glyphLayout.setText(medFont, LABEL_PLAY)
        medFont.draw(
            batch,
            LABEL_PLAY,
            l.titlePlay.centerX - glyphLayout.width * 0.5f,
            l.titlePlay.centerY + glyphLayout.height * 0.5f,
        )

        drawCenteredLabel(l.titleTracks, LABEL_TRACKS, COL_TEXT_PRIMARY, xOffset = 10f)
        val modeLabel = config.gameMode.shortLabel
        drawCenteredLabel(l.titleModes, modeLabel, if (modeActive) modeAccent else COL_TEXT_PRIMARY, xOffset = 12f)

        batch.end()
        Gdx.gl.glEnable(GL20.GL_BLEND)
    }

    private fun drawActionButton(
        rect: UiRect,
        active: Boolean,
        accent: Color,
        radius: Float,
        daytime: Boolean,
    ) {
        if (active) {
            if (daytime) {
                tmpColor.set(
                    COL_SURFACE_BASE.r * 0.72f + accent.r * 0.22f,
                    COL_SURFACE_BASE.g * 0.72f + accent.g * 0.22f,
                    COL_SURFACE_BASE.b * 0.72f + accent.b * 0.22f,
                    0.95f,
                )
            } else {
                tmpColor.set(accent.r * 0.36f, accent.g * 0.36f, accent.b * 0.36f, 0.86f)
            }
        } else {
            tmpColor.set(COL_SURFACE_BASE.r, COL_SURFACE_BASE.g, COL_SURFACE_BASE.b, if (daytime) 0.92f else 0.76f)
        }
        shapes.color = tmpColor
        UiIcons.drawRoundedRectFilled(shapes, rect.x, rect.y, rect.width, rect.height, radius)

        tmpBorderColor.set(accent.r, accent.g, accent.b, if (active || daytime) 0.96f else 0.68f)
        shapes.color = tmpBorderColor
        UiIcons.drawRoundedRectBorder(shapes, rect.x, rect.y, rect.width, rect.height, radius, if (active || daytime) 2f else 1.5f)
    }

    private fun drawQuietBrakeButton(
        rect: UiRect,
        radius: Float,
        daytime: Boolean,
    ) {
        tmpColor.set(COL_SURFACE_BASE.r, COL_SURFACE_BASE.g, COL_SURFACE_BASE.b, if (daytime) 0.88f else 0.60f)
        shapes.color = tmpColor
        UiIcons.drawRoundedRectFilled(shapes, rect.x, rect.y, rect.width, rect.height, radius)

        shapes.color = COL_BRAKE_QUIET_BORDER
        UiIcons.drawRoundedRectBorder(shapes, rect.x, rect.y, rect.width, rect.height, radius, if (daytime) 1.6f else 1.25f)
    }

    private fun drawInspectorShapes(config: RenderConfig, l: HudLayout) {
        shapes.color = COL_MODAL_CARD
        UiIcons.drawRoundedRectFilled(shapes, l.inspectorPanel.x, l.inspectorPanel.y, l.inspectorPanel.width, l.inspectorPanel.height, 14f)
        shapes.color = COL_ACCENT_PRIMARY
        UiIcons.drawRoundedRectBorder(shapes, l.inspectorPanel.x, l.inspectorPanel.y, l.inspectorPanel.width, l.inspectorPanel.height, 14f, 1.5f)

        pillarStates[0] = config.proceduralInstancing
        pillarStates[1] = config.pbrTextures
        pillarStates[2] = config.planarReflections
        pillarStates[3] = config.emissiveBloom
        pillarStates[4] = config.volumetricLight
        pillarStates[5] = config.colorGrading

        for (i in 0 until 6) {
            val r = l.pillarRows[i]
            val on = pillarStates[i]
            shapes.color = if (on) COL_INSPECTOR_ON_BG else COL_SURFACE_ELEVATED
            UiIcons.drawRoundedRectFilled(shapes, r.x, r.y, r.width, r.height, 8f)
            // Toggle pill on right edge
            shapes.color = if (on) COL_ACCENT_PRIMARY else COL_TOGGLE_OFF
            UiIcons.drawRoundedRectFilled(shapes, r.right - 54f, r.centerY - 12f, 44f, 24f, 6f)
            if (!on) {
                shapes.color = COL_SWITCH_OFF_BORDER
                UiIcons.drawRoundedRectBorder(shapes, r.right - 54f, r.centerY - 12f, 44f, 24f, 6f, 1.2f)
            }
        }

        // LUT preset row
        shapes.color = COL_LUT_BG
        UiIcons.drawRoundedRectFilled(shapes, l.lutRow.x, l.lutRow.y, l.lutRow.width, l.lutRow.height, 8f)
        shapes.color = COL_LUT_BORDER
        UiIcons.drawRoundedRectBorder(shapes, l.lutRow.x, l.lutRow.y, l.lutRow.width, l.lutRow.height, 8f, 1f)
    }

    private fun drawInspectorText(config: RenderConfig, l: HudLayout) {
        smallFont.color = COL_ACCENT_PRIMARY
        smallFont.draw(batch, LABEL_PIPELINE_TITLE, l.inspectorPanel.x + 14f, l.inspectorPanel.top - 14f)

        for (i in 0 until 6) {
            val r = l.pillarRows[i]
            val on = pillarStates[i]
            font.color = if (on) COL_TEXT_PRIMARY else COL_TEXT_SECONDARY
            font.draw(batch, PILLAR_LABELS[i], r.x + 10f, r.centerY + 7f)

            val tag = if (on) LABEL_ON else LABEL_OFF
            smallFont.color = if (on) COL_TEXT_ON_ACCENT else COL_TEXT_PRIMARY
            glyphLayout.setText(smallFont, tag)
            smallFont.draw(batch, tag, r.right - 32f - glyphLayout.width * 0.5f, r.centerY + 5f)
        }

        font.color = COL_LUT_TEXT
        font.draw(batch, sbInspLut, l.lutRow.x + 10f, l.lutRow.centerY + 7f)

        smallFont.color = COL_TEXT_PRIMARY
        smallFont.draw(batch, sbInspInst, l.inspectorPanel.x + 14f, l.inspectorPanel.y + 38f)
        smallFont.color = COL_TEXT_SECONDARY
        smallFont.draw(batch, sbInspMeta, l.inspectorPanel.x + 14f, l.inspectorPanel.y + 19f)
    }

    private fun drawOnboardingShapes(l: HudLayout) {
        tmpColor.set(COL_MODAL_CARD.r, COL_MODAL_CARD.g, COL_MODAL_CARD.b, 0.90f)
        shapes.color = tmpColor
        UiIcons.drawRoundedRectFilled(shapes, l.onboardingCard.x, l.onboardingCard.y, l.onboardingCard.width, l.onboardingCard.height, 14f)
        shapes.color = COL_ACCENT_PRIMARY
        UiIcons.drawRoundedRectBorder(shapes, l.onboardingCard.x, l.onboardingCard.y, l.onboardingCard.width, l.onboardingCard.height, 14f, 1.5f)

        // Four crisp mini vector cues (steer, drift->nitro, boost pads, emerald checkpoints)
        val startX = l.onboardingCard.x + 12f
        val usableW = l.onboardingCard.width - 82f
        val colW = usableW * 0.25f
        val iconY = l.onboardingCard.y + 56f
        UiIcons.drawSteerMiniIcon(shapes, startX + colW * 0.5f, iconY, COL_ACCENT_PRIMARY)
        UiIcons.drawDriftMiniIcon(shapes, startX + colW * 1.5f, iconY, COL_ACCENT_WARN)
        UiIcons.drawBoostPadMiniIcon(shapes, startX + colW * 2.5f, iconY, COL_NITRO_BOOST)
        UiIcons.drawCheckpointMiniIcon(shapes, startX + colW * 3.5f, iconY, COL_ACCENT_SUCCESS)

        // Tier 1 close X button (>= 48x48)
        shapes.color = COL_SURFACE_ELEVATED
        UiIcons.drawRoundedRectFilled(shapes, l.btnOnboardingClose.x, l.btnOnboardingClose.y, l.btnOnboardingClose.width, l.btnOnboardingClose.height, 10f)
        shapes.color = COL_BORDER_INTERACTIVE
        UiIcons.drawRoundedRectBorder(shapes, l.btnOnboardingClose.x, l.btnOnboardingClose.y, l.btnOnboardingClose.width, l.btnOnboardingClose.height, 10f, 1.5f)
        UiIcons.drawCloseIcon(shapes, l.btnOnboardingClose, COL_TEXT_PRIMARY)
    }

    private fun drawOnboardingText(l: HudLayout) {
        val startX = l.onboardingCard.x + 12f
        val usableW = l.onboardingCard.width - 82f
        val colW = usableW * 0.25f
        val labelY = l.onboardingCard.y + 28f
        smallFont.color = COL_TEXT_PRIMARY
        drawCenteredSmall(startX + colW * 0.5f, labelY, TIP_STEER)
        smallFont.color = COL_ACCENT_WARN
        drawCenteredSmall(startX + colW * 1.5f, labelY, TIP_DRIFT)
        smallFont.color = COL_ACCENT_PRIMARY
        drawCenteredSmall(startX + colW * 2.5f, labelY, TIP_BOOST)
        smallFont.color = COL_ACCENT_SUCCESS
        drawCenteredSmall(startX + colW * 3.5f, labelY, TIP_CHECKPOINT)
    }

    private fun drawPauseModalShapes(l: HudLayout) {
        drawModalBackdropAndCard(l.pauseCard, COL_BORDER_SUBTLE)

        // Top-right Tier 1 Help button (drawn ? glyph, never ASCII)
        shapes.color = COL_SURFACE_ELEVATED
        UiIcons.drawRoundedRectFilled(shapes, l.btnPauseHelp.x, l.btnPauseHelp.y, l.btnPauseHelp.width, l.btnPauseHelp.height, 10f)
        shapes.color = COL_BORDER_INTERACTIVE
        UiIcons.drawRoundedRectBorder(shapes, l.btnPauseHelp.x, l.btnPauseHelp.y, l.btnPauseHelp.width, l.btnPauseHelp.height, 10f, 1.5f)
        UiIcons.drawHelpIcon(shapes, l.btnPauseHelp, COL_ACCENT_PRIMARY, COL_SURFACE_ELEVATED)

        // Inline compact radio switcher pill
        shapes.color = COL_SURFACE_ELEVATED
        UiIcons.drawRoundedRectFilled(shapes, l.btnPauseRadio.x, l.btnPauseRadio.y, l.btnPauseRadio.width, l.btnPauseRadio.height, 10f)
        shapes.color = COL_BORDER_INTERACTIVE
        UiIcons.drawRoundedRectBorder(shapes, l.btnPauseRadio.x, l.btnPauseRadio.y, l.btnPauseRadio.width, l.btnPauseRadio.height, 10f, 1.5f)

        // Primary CTA: RESUME
        drawModalButton(l.btnPauseResume, COL_PRIMARY_CTA_BG, COL_ACCENT_PRIMARY, 2f)
        // Secondary CTAs
        drawModalButton(l.btnPauseRestart, COL_SURFACE_ELEVATED, COL_BORDER_INTERACTIVE, 1.5f)
        drawModalButton(l.btnPauseSettings, COL_SURFACE_ELEVATED, COL_BORDER_INTERACTIVE, 1.5f)
        drawModalButton(l.btnPauseTracks, COL_SURFACE_ELEVATED, COL_BORDER_INTERACTIVE, 1.5f)
        drawModalButton(l.btnPauseHome, COL_SURFACE_ELEVATED, COL_BORDER_INTERACTIVE, 1.5f)

        UiIcons.drawTracksIcon(shapes, l.btnPauseTracks.x + 28f, l.btnPauseTracks.centerY, COL_TEXT_SECONDARY)
        UiIcons.drawHomeIcon(shapes, l.btnPauseHome.x + 28f, l.btnPauseHome.centerY, COL_TEXT_SECONDARY)
    }

    private fun drawPauseModalText(sim: RacingSimulation, config: RenderConfig, l: HudLayout) {
        medFont.color = COL_ACCENT_PRIMARY
        glyphLayout.setText(medFont, LABEL_PAUSED)
        medFont.draw(batch, LABEL_PAUSED, l.pauseCard.centerX - glyphLayout.width * 0.5f, l.pauseCard.top - 28f)

        val lapTenths = (sim.lapTime * 10f).toInt()
        val key = (sim.level.index.toLong() shl 20) or (sim.lap.toLong() shl 10) or sim.level.targetLaps.toLong()
        if (key != cachePauseKey || lapTenths != cachePauseLapTenths) {
            cachePauseKey = key
            cachePauseLapTenths = lapTenths
            sbPauseSub.setLength(0)
            sbPauseSub.append(LEVEL_UPPER[sim.level.index % LEVEL_UPPER.size])
            sbPauseSub.append("  |  LAP ").append(sim.lap).append('/').append(sim.level.targetLaps)
            sbPauseSub.append("  |  ")
            appendLapTime(sbPauseSub, sim.lapTime)
        }
        smallFont.color = COL_TEXT_SECONDARY
        glyphLayout.setText(smallFont, sbPauseSub)
        smallFont.draw(batch, sbPauseSub, l.pauseCard.centerX - glyphLayout.width * 0.5f, l.pauseCard.top - 66f)

        val radOrd = config.radioStation.ordinal
        if (radOrd != cachePauseRadioOrd || config.muted != cachePauseMuted) {
            cachePauseRadioOrd = radOrd
            cachePauseMuted = config.muted
            sbPauseRadio.setLength(0)
            sbPauseRadio.append("RADIO: ").append(RADIO_LABELS[radOrd])
            if (config.muted && config.radioStation.isMusic) sbPauseRadio.append(" (MUTED)")
        }
        drawCenteredLabel(l.btnPauseRadio, sbPauseRadio, COL_TEXT_PRIMARY)

        drawCenteredLabel(l.btnPauseResume, LABEL_RESUME, COL_TEXT_PRIMARY)
        drawCenteredLabel(l.btnPauseRestart, LABEL_RESTART, COL_TEXT_PRIMARY)
        drawCenteredLabel(l.btnPauseSettings, LABEL_SETTINGS, COL_TEXT_PRIMARY)
        drawCenteredLabel(l.btnPauseTracks, LABEL_TRACKS, COL_TEXT_PRIMARY, xOffset = 10f)
        drawCenteredLabel(l.btnPauseHome, LABEL_HOME, COL_TEXT_PRIMARY, xOffset = 10f)
    }

    private fun drawClearModalShapes(l: HudLayout, results: ResultsSummary?, reducedMotion: Boolean) {
        drawModalBackdropAndCard(l.clearCard, COL_BORDER_SUBTLE)

        // Animated medal reveal badge
        val medal = results?.medal ?: MedalTier.BRONZE
        val animFrac = (resultsAnimTimer / 0.45f).coerceIn(0f, 1f)
        val scale = if (reducedMotion) {
            1f
        } else {
            0.72f + 0.28f * animFrac + (if (resultsAnimTimer < 0.6f) sin(animFrac * 3.1415927f) * 0.14f else 0f)
        }
        val medalFill = medalFillColor(medal)
        val medalRim = medalRimColor(medal)
        UiIcons.drawMedalBadge(
            shapes = shapes,
            cx = l.clearCard.x + 64f,
            cy = l.clearCard.top - 98f,
            radius = 28f * scale,
            fillColor = medalFill,
            rimColor = medalRim,
            ribbonColor = COL_ACCENT_PRIMARY,
        )

        // "NEW BEST!" pill badge
        if (results?.isNewBest == true) {
            shapes.color = COL_NEW_BEST_BG
            UiIcons.drawRoundedRectFilled(shapes, l.clearCard.right - 134f, l.clearCard.top - 104f, 110f, 26f, 12f)
            shapes.color = COL_ACCENT_WARN
            UiIcons.drawRoundedRectBorder(shapes, l.clearCard.right - 134f, l.clearCard.top - 104f, 110f, 26f, 12f, 1.5f)
        }

        // Breakdown panel backdrop (clear of medal reveal ribbon even at peak bounce scale)
        val boxX = l.clearCard.x + 24f
        val boxW = l.clearCard.width - 48f
        val boxY = l.btnClearNext.top + 12f
        val boxH = 176f
        shapes.color = COL_SURFACE_ELEVATED
        UiIcons.drawRoundedRectFilled(shapes, boxX, boxY, boxW, boxH, 12f)
        shapes.color = COL_BORDER_SUBTLE
        UiIcons.drawRoundedRectBorder(shapes, boxX, boxY, boxW, boxH, 12f, 1f)

        // CTAs
        drawModalButton(l.btnClearNext, COL_PRIMARY_CTA_BG, COL_ACCENT_SUCCESS, 2f)
        drawModalButton(l.btnClearRetry, COL_SURFACE_ELEVATED, COL_BORDER_INTERACTIVE, 1.5f)
        drawModalButton(l.btnClearTracks, COL_SURFACE_ELEVATED, COL_BORDER_INTERACTIVE, 1.5f)
    }

    private fun drawClearModalText(
        sim: RacingSimulation,
        results: ResultsSummary?,
        records: SessionRecords?,
        l: HudLayout,
    ) {
        val title = when {
            results?.isTimeTrial == true -> LABEL_TIME_TRIAL_CLEAR
            sim.hasNextLevel() -> LABEL_LEVEL_CLEAR
            else -> LABEL_ALL_CLEAR
        }
        medFont.color = if (results?.isTimeTrial == true) COL_ACCENT_PRIMARY else COL_ACCENT_SUCCESS
        glyphLayout.setText(medFont, title)
        medFont.draw(batch, title, l.clearCard.centerX - glyphLayout.width * 0.5f, l.clearCard.top - 22f)

        val medal = results?.medal ?: MedalTier.BRONZE
        font.color = if (results?.isTimeTrial == true) {
            if (results.ghostSaved) COL_ACCENT_PRIMARY else COL_TEXT_SECONDARY
        } else {
            medalRimColor(medal)
        }
        font.draw(
            batch,
            if (results?.isTimeTrial == true) {
                if (results.ghostSaved) LABEL_GHOST_SAVED else LABEL_TIME_TRIAL
            } else {
                medal.label
            },
            l.clearCard.x + 110f,
            l.clearCard.top - 80f,
        )

        val finishTime = results?.finishTimeSec ?: sim.elapsedTime
        val bestLap = results?.bestLapSec ?: sim.bestLapTime
        val timeBonus = results?.timeBonusScore ?: (sim.timeRemaining * Tuning.SCORE_PER_SECOND_REMAINING).toInt()
        val cleanBonus = results?.cleanLapBonusScore ?: sim.totalCleanLapBonus
        val nearMisses = results?.nearMissCount ?: sim.nearMissCount
        val maxCombo = results?.bestComboMultiplier ?: sim.bestComboMultiplier
        val totalScore = results?.totalScore ?: sim.score
        val timeTenths = (finishTime * 10f).toInt()

        if (sim.level.index != cacheResLevelIdx || totalScore != cacheResScore || timeTenths != cacheResTimeTenths) {
            cacheResLevelIdx = sim.level.index
            cacheResScore = totalScore
            cacheResTimeTenths = timeTenths

            sbResSub.setLength(0)
            sbResSub.append("LVL ").append(sim.levelNumber()).append(' ').append(LEVEL_UPPER[sim.level.index % LEVEL_UPPER.size])

            sbResFinish.setLength(0)
            appendLapTime(sbResFinish, finishTime)

            sbResBestLap.setLength(0)
            if (bestLap > 0f) appendLapTime(sbResBestLap, bestLap) else appendLapTime(sbResBestLap, finishTime)

            sbResTimeBonus.setLength(0)
            sbResTimeBonus.append('+').append(timeBonus).append(" PTS")

            sbResCleanBonus.setLength(0)
            sbResCleanBonus.append('+').append(cleanBonus).append(" PTS")

            sbResNearMiss.setLength(0)
            sbResNearMiss.append(nearMisses).append(" | MAX x").append(maxCombo)

            sbResScore.setLength(0)
            sbResScore.append(totalScore).append(" PTS")
        }

        smallFont.color = COL_TEXT_SECONDARY
        smallFont.draw(batch, sbResSub, l.clearCard.x + 110f, l.clearCard.top - 108f)

        if (results?.isNewBest == true) {
            smallFont.color = COL_ACCENT_WARN
            glyphLayout.setText(smallFont, LABEL_NEW_BEST)
            smallFont.draw(batch, LABEL_NEW_BEST, l.clearCard.right - 79f - glyphLayout.width * 0.5f, l.clearCard.top - 85f)
        }

        // Breakdown rows inside card box
        val rowX = l.clearCard.x + 40f
        val valRightX = l.clearCard.right - 40f
        var ry = l.btnClearNext.top + 170f
        drawStatRow(rowX, valRightX, ry, LABEL_FINISH_TIME, sbResFinish, COL_TEXT_PRIMARY, tabular = true); ry -= 27f
        drawStatRow(rowX, valRightX, ry, LABEL_BEST_LAP, sbResBestLap, COL_TEXT_PRIMARY, tabular = true); ry -= 27f
        drawStatRow(rowX, valRightX, ry, LABEL_TIME_BONUS, sbResTimeBonus, COL_ACCENT_SUCCESS, tabular = false); ry -= 27f
        drawStatRow(rowX, valRightX, ry, LABEL_CLEAN_BONUS, sbResCleanBonus, if (cleanBonus > 0) COL_ACCENT_SUCCESS else COL_TEXT_SECONDARY, tabular = false); ry -= 27f
        drawStatRow(rowX, valRightX, ry, LABEL_NEAR_MISSES, sbResNearMiss, COL_ACCENT_WARN, tabular = false); ry -= 30f
        drawStatRow(rowX, valRightX, ry, LABEL_TOTAL_SCORE, sbResScore, COL_ACCENT_PRIMARY, tabular = false)

        if (results != null && results.unlockedGarageItems.isNotEmpty()) {
            sbUnlockBanner.setLength(0)
            sbUnlockBanner.append("GARAGE UNLOCK: ").append(results.unlockedGarageItems.first())
            if (results.unlockedGarageItems.size > 1) {
                sbUnlockBanner.append(" (+").append(results.unlockedGarageItems.size - 1).append(')')
            }
            smallFont.color = COL_ACCENT_WARN
            smallFont.draw(batch, sbUnlockBanner, l.clearCard.x + 110f, l.btnClearNext.top + 208f)
        }

        val isTt = results?.isTimeTrial == true
        val canAdvance = !isTt && sim.hasNextLevel() &&
            (records?.isUnlocked(sim.level.index + 1) ?: medal.qualifiesForUnlock)
        val nextLabel = when {
            isTt -> LABEL_RACE_GHOST
            !sim.hasNextLevel() -> LABEL_PLAY_AGAIN
            canAdvance -> LABEL_NEXT
            else -> LABEL_RETRY_BRONZE
        }
        drawCenteredLabel(l.btnClearNext, nextLabel, COL_TEXT_PRIMARY)
        drawCenteredLabel(l.btnClearRetry, LABEL_RETRY, COL_TEXT_PRIMARY)
        drawCenteredLabel(l.btnClearTracks, LABEL_TRACKS, COL_TEXT_PRIMARY)
    }

    private fun drawTimeUpModalShapes(l: HudLayout) {
        drawModalBackdropAndCard(l.timeUpCard, COL_BORDER_SUBTLE)

        val boxX = l.timeUpCard.x + 24f
        val boxW = l.timeUpCard.width - 48f
        shapes.color = COL_SURFACE_ELEVATED
        UiIcons.drawRoundedRectFilled(shapes, boxX, l.btnTimeUpRetry.top + 44f, boxW, 114f, 12f)
        shapes.color = COL_BORDER_SUBTLE
        UiIcons.drawRoundedRectBorder(shapes, boxX, l.btnTimeUpRetry.top + 44f, boxW, 114f, 12f, 1f)

        drawModalButton(l.btnTimeUpRetry, COL_DANGER_CTA_BG, COL_ACCENT_DANGER, 2f)
        drawModalButton(l.btnTimeUpTracks, COL_SURFACE_ELEVATED, COL_BORDER_INTERACTIVE, 1.5f)
    }

    private fun drawTimeUpModalText(sim: RacingSimulation, records: SessionRecords?, l: HudLayout) {
        val isEndless = sim.gameMode == GameMode.ENDLESS
        val header = if (isEndless) LABEL_ENDLESS_OVER else LABEL_TIME_UP
        medFont.color = if (isEndless) COL_ACCENT_DAWN else COL_ACCENT_DANGER
        glyphLayout.setText(medFont, header)
        medFont.draw(batch, header, l.timeUpCard.centerX - glyphLayout.width * 0.5f, l.timeUpCard.top - 26f)

        val distInt = sim.totalDistance.toInt()
        val lapTenths = (sim.bestLapTime * 10f).toInt()
        if (sim.checkpointsHit != cacheResCps || distInt != cacheResDist || lapTenths != cacheResLapTenths || sim.score != cacheResScore) {
            cacheResCps = sim.checkpointsHit
            cacheResDist = distInt
            cacheResLapTenths = lapTenths
            cacheResScore = sim.score

            sbTimeUpCps.setLength(0)
            sbTimeUpCps.append(sim.checkpointsHit).append(" / ").append(sim.checkpointGates.size * sim.level.targetLaps)
            sbTimeUpDist.setLength(0)
            sbTimeUpDist.append(distInt).append(" m")
            sbResBestLap.setLength(0)
            if (sim.bestLapTime > 0f) appendLapTime(sbResBestLap, sim.bestLapTime) else sbResBestLap.append("--:--.-")
            sbResScore.setLength(0)
            sbResScore.append(sim.score).append(" PTS")
            sbEndlessTier.setLength(0)
            sbEndlessTier.append("TIER ").append(sim.endlessTier)
        }

        val rowX = l.timeUpCard.x + 40f
        val valRightX = l.timeUpCard.right - 40f
        var ry = l.btnTimeUpRetry.top + 138f
        if (isEndless) {
            sbEndlessBest.setLength(0)
            val bestM = maxOf(records?.endlessRecord?.bestDistanceM ?: 0, distInt)
            sbEndlessBest.append(bestM).append(" m")
            drawStatRow(rowX, valRightX, ry, LABEL_TIER_REACHED, sbEndlessTier, COL_ACCENT_DAWN, tabular = false); ry -= 28f
            drawStatRow(rowX, valRightX, ry, LABEL_DISTANCE, sbTimeUpDist, COL_TEXT_PRIMARY, tabular = false); ry -= 28f
            drawStatRow(rowX, valRightX, ry, LABEL_BEST_DIST, sbEndlessBest, COL_ACCENT_SUCCESS, tabular = false)
            smallFont.color = COL_TEXT_SECONDARY
            glyphLayout.setText(smallFont, LABEL_ENDLESS_TIP)
            smallFont.draw(batch, LABEL_ENDLESS_TIP, l.timeUpCard.centerX - glyphLayout.width * 0.5f, l.btnTimeUpRetry.top + 28f)
        } else {
            drawStatRow(rowX, valRightX, ry, LABEL_CHECKPOINTS, sbTimeUpCps, COL_TEXT_PRIMARY, tabular = false); ry -= 28f
            drawStatRow(rowX, valRightX, ry, LABEL_DISTANCE, sbTimeUpDist, COL_TEXT_PRIMARY, tabular = false); ry -= 28f
            drawStatRow(rowX, valRightX, ry, LABEL_TOTAL_SCORE, sbResScore, COL_ACCENT_PRIMARY, tabular = false)
            smallFont.color = COL_TEXT_SECONDARY
            glyphLayout.setText(smallFont, LABEL_TIME_UP_TIP)
            smallFont.draw(batch, LABEL_TIME_UP_TIP, l.timeUpCard.centerX - glyphLayout.width * 0.5f, l.btnTimeUpRetry.top + 28f)
        }

        drawCenteredLabel(l.btnTimeUpRetry, LABEL_RETRY, COL_TEXT_PRIMARY)
        drawCenteredLabel(l.btnTimeUpTracks, LABEL_TRACKS, COL_TEXT_PRIMARY)
    }

    private fun renderSettingsScreen(config: RenderConfig) {
        val l = layout
        val m = viewportMetrics
        val cx = m.safeCenterX

        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST)
        Gdx.gl.glDisable(GL20.GL_CULL_FACE)
        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)
        shapes.projectionMatrix = uiCam.combined
        batch.projectionMatrix = uiCam.combined

        val musicPct = SettingsBounds.volumePercent(config.musicVolume)
        val sfxPct = SettingsBounds.volumePercent(config.sfxVolume)
        sbSetMusicPct.setLength(0)
        sbSetMusicPct.append(musicPct).append('%')
        sbSetSfxPct.setLength(0)
        sbSetSfxPct.append(sfxPct).append('%')

        val showSettingsHint = settingsStatusHintTimer > 0f && settingsStatusHint.isNotEmpty()
        val hintPillH = 34f
        val hintPillW = if (showSettingsHint) {
            glyphLayout.setText(smallFont, settingsStatusHint)
            (glyphLayout.width + 28f).coerceAtMost(l.btnSettingsClose.x - l.btnSettingsHelp.right - 24f)
        } else {
            0f
        }
        val hintPillX = cx - hintPillW * 0.5f
        val hintPillY = l.btnSettingsClose.centerY - hintPillH * 0.5f

        shapes.begin(ShapeRenderer.ShapeType.Filled)

        // Calm dark scrim backdrop
        shapes.color = COL_SCRIM_STRONG
        shapes.rect(0f, 0f, m.worldWidth, m.worldHeight)

        // Top bar Help pill + Close X button
        drawModalButton(l.btnSettingsHelp, COL_SURFACE_ELEVATED, COL_BORDER_INTERACTIVE, 1.5f)
        UiIcons.drawHelpIcon(shapes, UiRect(l.btnSettingsHelp.x + 8f, l.btnSettingsHelp.centerY - 16f, 32f, 32f), COL_ACCENT_PRIMARY, COL_SURFACE_ELEVATED)

        if (showSettingsHint) {
            shapes.color = COL_BANNER_GREEN_BG
            UiIcons.drawRoundedRectFilled(shapes, hintPillX, hintPillY, hintPillW, hintPillH, 12f)
            shapes.color = COL_ACCENT_SUCCESS
            UiIcons.drawRoundedRectBorder(shapes, hintPillX, hintPillY, hintPillW, hintPillH, 12f, 1.5f)
        }

        drawModalButton(l.btnSettingsClose, COL_SURFACE_ELEVATED, COL_BORDER_INTERACTIVE, 1.5f)
        UiIcons.drawCloseIcon(shapes, l.btnSettingsClose, COL_TEXT_PRIMARY)

        // Option A grouped cards
        drawGroupedCard(l.settingsAudioCard)
        drawGroupedCard(l.settingsControlsCard)
        drawGroupedCard(l.settingsGraphicsCard)
        drawGroupedCard(l.settingsDataCard)

        // AUDIO rows
        drawSettingsSwitchRow(l.btnSettingsMute, checked = config.muted, dangerTint = true)
        drawSettingsStepperRow(l.settingsMusicRow, l.btnSettingsMusicDec, l.btnSettingsMusicInc, config.musicVolume)
        drawSettingsStepperRow(l.settingsSfxRow, l.btnSettingsSfxDec, l.btnSettingsSfxInc, config.sfxVolume)
        drawSettingsChipRow(l.btnSettingsRadio, radioAccentColor(config.defaultRadioStation))

        // CONTROLS rows
        drawSettingsChipRow(l.btnSettingsLayout, COL_ACCENT_PRIMARY)
        drawSettingsChipRow(l.btnSettingsSensitivity, COL_ACCENT_PRIMARY)
        drawSettingsSwitchRow(l.btnSettingsSwap, checked = config.swapControls)
        drawSettingsSwitchRow(l.btnSettingsHaptics, checked = config.hapticsEnabled)

        // GRAPHICS & COMFORT rows
        drawSettingsChipRow(l.btnSettingsQuality, qualityTierColor(config.qualityTier))
        drawSettingsChipRow(l.btnSettingsColorGrade, COL_LUT_BORDER)
        drawSettingsSwitchRow(l.btnSettingsReducedMotion, checked = config.reducedMotion)
        drawSettingsSwitchRow(l.btnSettingsReducedShake, checked = config.reducedShake)
        drawSettingsSwitchRow(l.btnSettingsReducedCa, checked = config.reducedChromaticAberration)
        drawSettingsSwitchRow(l.btnSettingsTelemetry, checked = config.showTelemetry)
        drawSettingsSwitchRow(l.btnSettingsInspector, checked = config.inspectorEnabled)

        // DATA row (destructive styled subtly with danger border)
        drawModalButton(l.btnSettingsReset, COL_DANGER_SUBTLE_BG, COL_ACCENT_DANGER, 1.5f)
        UiIcons.drawTrashIcon(shapes, l.btnSettingsReset.x + 26f, l.btnSettingsReset.centerY, COL_DANGER_TEXT)

        shapes.end()

        batch.begin()

        // Title & top bar labels (status confirmation pill replaces header title while active)
        if (showSettingsHint) {
            smallFont.color = COL_ACCENT_SUCCESS
            glyphLayout.setText(smallFont, settingsStatusHint)
            smallFont.draw(
                batch,
                settingsStatusHint,
                cx - glyphLayout.width * 0.5f,
                l.btnSettingsClose.centerY + glyphLayout.height * 0.5f,
            )
        } else {
            medFont.color = COL_ACCENT_PRIMARY
            glyphLayout.setText(medFont, LABEL_SETTINGS)
            medFont.draw(batch, LABEL_SETTINGS, cx - glyphLayout.width * 0.5f, l.btnSettingsClose.centerY + glyphLayout.height * 0.5f)
        }
        smallFont.color = COL_TEXT_PRIMARY
        glyphLayout.setText(smallFont, LABEL_HELP_SHORT)
        smallFont.draw(batch, LABEL_HELP_SHORT, l.btnSettingsHelp.x + 50f, l.btnSettingsHelp.centerY + glyphLayout.height * 0.5f)

        // Outside section headers
        val secHeaderOffY = if (l.settingsCompact) 15f else 20f
        smallFont.color = COL_ACCENT_PRIMARY
        smallFont.draw(batch, SEC_AUDIO, l.settingsAudioCard.x + 6f, l.settingsAudioCard.top + secHeaderOffY)
        smallFont.draw(batch, SEC_CONTROLS, l.settingsControlsCard.x + 6f, l.settingsControlsCard.top + secHeaderOffY)
        smallFont.draw(batch, SEC_GRAPHICS, l.settingsGraphicsCard.x + 6f, l.settingsGraphicsCard.top + secHeaderOffY)
        smallFont.draw(batch, SEC_DATA, l.settingsDataCard.x + 6f, l.settingsDataCard.top + secHeaderOffY)

        // AUDIO text
        drawSettingRowLabel(l.btnSettingsMute, ROW_MASTER_MUTE, COL_TEXT_PRIMARY)
        drawSettingRowLabel(l.settingsMusicRow, ROW_MUSIC_VOL, COL_TEXT_PRIMARY)
        drawStepperValue(l.btnSettingsMusicDec, l.btnSettingsMusicInc, sbSetMusicPct)
        drawSettingRowLabel(l.settingsSfxRow, ROW_SFX_VOL, COL_TEXT_PRIMARY)
        drawStepperValue(l.btnSettingsSfxDec, l.btnSettingsSfxInc, sbSetSfxPct)
        drawSettingChipText(l.btnSettingsRadio, ROW_DEFAULT_RADIO, RADIO_SHORT_LABELS[config.defaultRadioStation.ordinal], radioAccentColor(config.defaultRadioStation))

        // CONTROLS text
        drawSettingChipText(l.btnSettingsLayout, ROW_CONTROL_LAYOUT, config.controlLayout.shortLabel, COL_ACCENT_PRIMARY)
        drawSettingChipText(l.btnSettingsSensitivity, ROW_STEER_SENS, config.steerSensitivity.shortLabel, COL_ACCENT_PRIMARY)
        drawSettingRowLabel(l.btnSettingsSwap, ROW_SWAP_CONTROLS, COL_TEXT_PRIMARY)
        drawSettingRowLabel(l.btnSettingsHaptics, ROW_HAPTICS, COL_TEXT_PRIMARY)

        // GRAPHICS & COMFORT text
        drawSettingChipText(l.btnSettingsQuality, ROW_QUALITY_TIER, config.qualityTier.shortLabel, qualityTierColor(config.qualityTier))
        drawSettingChipText(l.btnSettingsColorGrade, ROW_COLOR_GRADE, COLOR_OVERRIDE_LABELS[config.colorGradeOverride.ordinal], COL_LUT_TEXT)
        drawSettingRowLabel(l.btnSettingsReducedMotion, ROW_REDUCED_MOTION, COL_TEXT_PRIMARY)
        drawSettingRowLabel(l.btnSettingsReducedShake, ROW_REDUCED_SHAKE, COL_TEXT_PRIMARY)
        drawSettingRowLabel(l.btnSettingsReducedCa, ROW_REDUCED_CA, COL_TEXT_PRIMARY)
        drawSettingRowLabel(l.btnSettingsTelemetry, ROW_SHOW_TELEMETRY, COL_TEXT_PRIMARY)
        drawSettingRowLabel(l.btnSettingsInspector, ROW_SHOW_INSPECTOR, COL_TEXT_PRIMARY)

        // DATA text
        smallFont.color = COL_DANGER_TEXT
        glyphLayout.setText(smallFont, ROW_RESET_PROGRESS)
        smallFont.draw(batch, ROW_RESET_PROGRESS, l.btnSettingsReset.x + 50f, l.btnSettingsReset.centerY + glyphLayout.height * 0.5f)

        batch.end()

        // Dedicated top-layer pass for Reset Confirmation overlay so base text never bleeds through.
        if (resetConfirmOpen) {
            shapes.begin(ShapeRenderer.ShapeType.Filled)
            shapes.color = COL_SCRIM_STRONG
            shapes.rect(0f, 0f, m.worldWidth, m.worldHeight)
            shapes.color = COL_MODAL_CARD
            UiIcons.drawRoundedRectFilled(shapes, l.resetConfirmCard.x, l.resetConfirmCard.y, l.resetConfirmCard.width, l.resetConfirmCard.height, NeonApexUiControls.MODAL_RADIUS)
            shapes.color = COL_ACCENT_DANGER
            UiIcons.drawRoundedRectBorder(shapes, l.resetConfirmCard.x, l.resetConfirmCard.y, l.resetConfirmCard.width, l.resetConfirmCard.height, NeonApexUiControls.MODAL_RADIUS, NeonApexUiControls.MODAL_BORDER_PX)

            // Safe default CANCEL first (left), destructive RESET ALL second (right)
            drawModalButton(l.btnResetCancel, COL_SURFACE_ELEVATED, COL_ACCENT_PRIMARY, 2f)
            drawModalButton(l.btnResetConfirm, COL_DANGER_CTA_BG, COL_ACCENT_DANGER, 2f)
            shapes.end()

            batch.begin()
            medFont.color = COL_ACCENT_DANGER
            glyphLayout.setText(medFont, LABEL_RESET_TITLE)
            medFont.draw(batch, LABEL_RESET_TITLE, l.resetConfirmCard.centerX - glyphLayout.width * 0.5f, l.resetConfirmCard.top - 26f)

            smallFont.color = COL_TEXT_PRIMARY
            glyphLayout.setText(smallFont, LABEL_RESET_BODY_1)
            smallFont.draw(batch, LABEL_RESET_BODY_1, l.resetConfirmCard.centerX - glyphLayout.width * 0.5f, l.resetConfirmCard.top - 74f)
            smallFont.color = COL_TEXT_SECONDARY
            glyphLayout.setText(smallFont, LABEL_RESET_BODY_2)
            smallFont.draw(batch, LABEL_RESET_BODY_2, l.resetConfirmCard.centerX - glyphLayout.width * 0.5f, l.resetConfirmCard.top - 100f)

            drawCenteredLabel(l.btnResetCancel, LABEL_CANCEL, COL_TEXT_PRIMARY)
            drawCenteredLabel(l.btnResetConfirm, LABEL_RESET_ALL, COL_TEXT_PRIMARY)
            batch.end()
        }

        Gdx.gl.glEnable(GL20.GL_BLEND)
    }

    private fun renderAboutScreen() {
        val l = layout
        val m = viewportMetrics
        val card = l.aboutCard

        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST)
        Gdx.gl.glDisable(GL20.GL_CULL_FACE)
        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)
        shapes.projectionMatrix = uiCam.combined
        batch.projectionMatrix = uiCam.combined

        val versionPillW = 166f
        val versionPillH = 30f
        val versionPillX = card.centerX - versionPillW * 0.5f
        val versionPillY = card.top - 224f

        val trustPillW = 336f
        val trustPillH = 32f
        val trustPillX = card.centerX - trustPillW * 0.5f
        val trustPillY = versionPillY - 76f

        shapes.begin(ShapeRenderer.ShapeType.Filled)
        shapes.color = COL_SCRIM_STRONG
        shapes.rect(0f, 0f, m.worldWidth, m.worldHeight)

        shapes.color = COL_MODAL_CARD
        UiIcons.drawRoundedRectFilled(shapes, card.x, card.y, card.width, card.height, NeonApexUiControls.MODAL_RADIUS)
        shapes.color = COL_BORDER_SUBTLE
        UiIcons.drawRoundedRectBorder(shapes, card.x, card.y, card.width, card.height, NeonApexUiControls.MODAL_RADIUS, NeonApexUiControls.MODAL_BORDER_PX)

        // Top-right Tier 1 close X button
        drawModalButton(l.btnAboutClose, COL_SURFACE_ELEVATED, COL_BORDER_INTERACTIVE, 1.5f)
        UiIcons.drawCloseIcon(shapes, l.btnAboutClose, COL_TEXT_PRIMARY)

        // Subtle studio halo behind Happy Puppy mascot
        tmpColor.set(COL_SURFACE_ELEVATED.r, COL_SURFACE_ELEVATED.g, COL_SURFACE_ELEVATED.b, 0.72f)
        shapes.color = tmpColor
        shapes.circle(card.centerX, card.top - 86f, 60f, 28)

        // Dynamic version pill
        shapes.color = COL_SURFACE_ELEVATED
        UiIcons.drawRoundedRectFilled(shapes, versionPillX, versionPillY, versionPillW, versionPillH, 15f)
        shapes.color = COL_ACCENT_CYAN_BORDER
        UiIcons.drawRoundedRectBorder(shapes, versionPillX, versionPillY, versionPillW, versionPillH, 15f, 1.5f)

        // Truthful trust pill (measure icon + text together for exact horizontal centering)
        glyphLayout.setText(smallFont, LABEL_TRUST_PILL)
        val trustContentW = 24f + glyphLayout.width
        val trustStartX = card.centerX - trustContentW * 0.5f
        shapes.color = COL_BANNER_GREEN_BG
        UiIcons.drawRoundedRectFilled(shapes, trustPillX, trustPillY, trustPillW, trustPillH, 16f)
        shapes.color = COL_ACCENT_SUCCESS
        UiIcons.drawRoundedRectBorder(shapes, trustPillX, trustPillY, trustPillW, trustPillH, 16f, 1.2f)
        UiIcons.drawShieldCheckIcon(shapes, trustStartX + 8f, trustPillY + trustPillH * 0.5f, COL_ACCENT_SUCCESS, COL_BANNER_GREEN_BG)

        // Action rows
        drawModalButton(l.btnAboutPrivacy, COL_SURFACE_ELEVATED, COL_BORDER_INTERACTIVE, 1.5f)
        UiIcons.drawShieldCheckIcon(shapes, l.btnAboutPrivacy.x + 26f, l.btnAboutPrivacy.centerY, COL_ACCENT_PRIMARY, COL_SURFACE_ELEVATED)
        UiIcons.drawExternalLinkIcon(shapes, l.btnAboutPrivacy.right - 26f, l.btnAboutPrivacy.centerY, COL_TEXT_SECONDARY)

        drawModalButton(l.btnAboutLicense, COL_SURFACE_ELEVATED, COL_BORDER_INTERACTIVE, 1.5f)
        UiIcons.drawLicenseIcon(shapes, l.btnAboutLicense.x + 26f, l.btnAboutLicense.centerY, COL_ACCENT_PRIMARY, COL_SURFACE_ELEVATED)
        UiIcons.drawPageChevronRight(shapes, UiRect(l.btnAboutLicense.right - 38f, l.btnAboutLicense.centerY - 12f, 24f, 24f), COL_TEXT_SECONDARY)

        drawModalButton(l.btnAboutRate, COL_SURFACE_ELEVATED, COL_ACCENT_WARN, 1.5f)
        UiIcons.drawStarIcon(shapes, l.btnAboutRate.x + 26f, l.btnAboutRate.centerY, COL_ACCENT_WARN)
        UiIcons.drawExternalLinkIcon(shapes, l.btnAboutRate.right - 26f, l.btnAboutRate.centerY, COL_TEXT_SECONDARY)

        shapes.end()

        batch.begin()

        val logoTex = studioLogoTexture
        if (logoTex != null) {
            val lh = 92f
            val lw = lh * STUDIO_LOGO_ASPECT
            batch.draw(logoTex, card.centerX - lw * 0.5f, card.top - 134f, lw, lh)
        }

        bigFont.color = COL_TEXT_PRIMARY
        glyphLayout.setText(bigFont, LABEL_ABOUT_TITLE)
        bigFont.draw(batch, LABEL_ABOUT_TITLE, card.centerX - glyphLayout.width * 0.5f, card.top - 148f)

        // Dynamic PackageManager version text
        smallFont.color = COL_ACCENT_PRIMARY
        glyphLayout.setText(smallFont, sbVersionPill)
        smallFont.draw(batch, sbVersionPill, card.centerX - glyphLayout.width * 0.5f, versionPillY + versionPillH * 0.5f + glyphLayout.height * 0.5f)

        // 1-line tagline
        smallFont.color = COL_TEXT_SECONDARY
        glyphLayout.setText(smallFont, LABEL_ABOUT_TAGLINE)
        smallFont.draw(batch, LABEL_ABOUT_TAGLINE, card.centerX - glyphLayout.width * 0.5f, versionPillY - 14f)

        // Truthful trust pill (centered beside shield icon)
        smallFont.color = COL_ACCENT_SUCCESS
        glyphLayout.setText(smallFont, LABEL_TRUST_PILL)
        smallFont.draw(batch, LABEL_TRUST_PILL, trustStartX + 24f, trustPillY + trustPillH * 0.5f + glyphLayout.height * 0.5f)

        // Action row labels
        font.color = COL_TEXT_PRIMARY
        drawAboutRowLabel(l.btnAboutPrivacy, LABEL_PRIVACY_POLICY)
        drawAboutRowLabel(l.btnAboutLicense, LABEL_LICENSE_CREDITS)
        drawAboutRowLabel(l.btnAboutRate, LABEL_RATE_PLAY)

        // Colophon footer
        smallFont.color = COL_TEXT_SECONDARY
        glyphLayout.setText(smallFont, LABEL_COLOPHON)
        smallFont.draw(batch, LABEL_COLOPHON, card.centerX - glyphLayout.width * 0.5f, card.y + 30f)

        batch.end()

        // Dedicated top-layer pass for License & Credits sub-modal so base About content never bleeds through.
        if (licenseModalOpen) {
            shapes.begin(ShapeRenderer.ShapeType.Filled)
            shapes.color = COL_SCRIM_STRONG
            shapes.rect(0f, 0f, m.worldWidth, m.worldHeight)
            shapes.color = COL_MODAL_CARD
            UiIcons.drawRoundedRectFilled(shapes, l.licenseCard.x, l.licenseCard.y, l.licenseCard.width, l.licenseCard.height, NeonApexUiControls.MODAL_RADIUS)
            shapes.color = COL_ACCENT_PRIMARY
            UiIcons.drawRoundedRectBorder(shapes, l.licenseCard.x, l.licenseCard.y, l.licenseCard.width, l.licenseCard.height, NeonApexUiControls.MODAL_RADIUS, NeonApexUiControls.MODAL_BORDER_PX)

            drawModalButton(l.btnLicenseClose, COL_SURFACE_ELEVATED, COL_BORDER_INTERACTIVE, 1.5f)
            UiIcons.drawCloseIcon(shapes, l.btnLicenseClose, COL_TEXT_PRIMARY)

            shapes.color = COL_SURFACE_ELEVATED
            UiIcons.drawRoundedRectFilled(shapes, l.licenseCard.x + 28f, l.btnLicenseDismiss.top + 16f, l.licenseCard.width - 56f, 272f, 12f)
            shapes.color = COL_BORDER_SUBTLE
            UiIcons.drawRoundedRectBorder(shapes, l.licenseCard.x + 28f, l.btnLicenseDismiss.top + 16f, l.licenseCard.width - 56f, 272f, 12f, 1f)

            drawModalButton(l.btnLicenseDismiss, COL_PRIMARY_CTA_BG, COL_ACCENT_PRIMARY, 1.5f)
            shapes.end()

            batch.begin()
            medFont.color = COL_ACCENT_PRIMARY
            glyphLayout.setText(medFont, LABEL_LICENSE_TITLE)
            medFont.draw(batch, LABEL_LICENSE_TITLE, l.licenseCard.centerX - glyphLayout.width * 0.5f, l.licenseCard.top - 26f)

            val tx = l.licenseCard.x + 44f
            var ty = l.btnLicenseDismiss.top + 266f
            smallFont.color = COL_ACCENT_PRIMARY
            smallFont.draw(batch, LIC_LINE_1, tx, ty); ty -= 24f
            smallFont.color = COL_TEXT_PRIMARY
            smallFont.draw(batch, LIC_LINE_2, tx, ty); ty -= 22f
            smallFont.color = COL_TEXT_SECONDARY
            smallFont.draw(batch, LIC_LINE_3, tx, ty); ty -= 32f

            smallFont.color = COL_ACCENT_PRIMARY
            smallFont.draw(batch, LIC_LINE_4, tx, ty); ty -= 24f
            smallFont.color = COL_TEXT_SECONDARY
            smallFont.draw(batch, LIC_LINE_5, tx, ty); ty -= 22f
            smallFont.draw(batch, LIC_LINE_6, tx, ty); ty -= 32f

            smallFont.color = COL_ACCENT_PRIMARY
            smallFont.draw(batch, LIC_LINE_7, tx, ty); ty -= 24f
            smallFont.color = COL_TEXT_SECONDARY
            smallFont.draw(batch, LIC_LINE_8, tx, ty); ty -= 22f
            smallFont.draw(batch, LIC_LINE_9, tx, ty)

            drawCenteredLabel(l.btnLicenseDismiss, LABEL_CLOSE, COL_TEXT_PRIMARY)
            batch.end()
        }

        Gdx.gl.glEnable(GL20.GL_BLEND)
    }

    private fun renderTrackSelectScreen(config: RenderConfig, records: SessionRecords?) {
        val l = layout
        val m = viewportMetrics
        val cx = m.safeCenterX
        val totalLevels = Levels.all.size
        val pageCount = ((totalLevels - 1) / NeonApexUiControls.TRACK_CARDS_PER_PAGE) + 1
        val pageStart = trackSelectPage * NeonApexUiControls.TRACK_CARDS_PER_PAGE
        val unlockedTotal = records?.unlockedCount(Levels.all) ?: 1
        val activeMode = if (config.gameMode.isRaceSelectable) config.gameMode else GameMode.ARCADE_TOUR

        sbTrackUnlocked.setLength(0)
        sbTrackUnlocked.append(unlockedTotal).append(" / ").append(totalLevels).append(" UNLOCKED")

        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST)
        Gdx.gl.glDisable(GL20.GL_CULL_FACE)
        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)
        shapes.projectionMatrix = uiCam.combined
        batch.projectionMatrix = uiCam.combined

        shapes.begin(ShapeRenderer.ShapeType.Filled)
        shapes.color = COL_SCRIM_STRONG
        shapes.rect(0f, 0f, m.worldWidth, m.worldHeight)

        // Top-left back arrow
        drawModalButton(l.btnTrackBack, COL_SURFACE_ELEVATED, COL_BORDER_INTERACTIVE, 1.5f)
        UiIcons.drawBackArrow(shapes, l.btnTrackBack, COL_TEXT_PRIMARY)

        // Mode selector pill tabs (TOUR | TIME TRIAL | ENDLESS)
        for (i in l.trackModeTabs.indices) {
            val tab = l.trackModeTabs[i]
            val tabMode = when (i) {
                0 -> GameMode.ARCADE_TOUR
                1 -> GameMode.TIME_TRIAL
                else -> GameMode.ENDLESS
            }
            val selected = activeMode == tabMode
            val accent = when (tabMode) {
                GameMode.ARCADE_TOUR -> COL_ACCENT_PRIMARY
                GameMode.TIME_TRIAL -> COL_ACCENT_SUCCESS
                else -> COL_ACCENT_DAWN
            }
            drawModalButton(
                tab,
                if (selected) COL_INSPECTOR_ON_BG else COL_SURFACE_ELEVATED,
                if (selected) accent else COL_BORDER_INTERACTIVE,
                if (selected) 2f else 1.2f,
            )
        }

        // Unlocked count pill on top-right
        val pillW = 166f
        val pillX = m.safeRight - 20f - pillW
        val pillY = l.btnTrackBack.y + 8f
        shapes.color = COL_SURFACE_ELEVATED
        UiIcons.drawRoundedRectFilled(shapes, pillX, pillY, pillW, 36f, 18f)
        shapes.color = COL_ACCENT_SUCCESS
        UiIcons.drawRoundedRectBorder(shapes, pillX, pillY, pillW, 36f, 18f, 1.2f)

        // Left / Right paging buttons (dimmed when disabled)
        val hasPrev = trackSelectPage > 0
        val hasNext = trackSelectPage < pageCount - 1
        drawModalButton(l.btnTrackPagePrev, COL_SURFACE_ELEVATED, if (hasPrev) COL_ACCENT_PRIMARY else COL_BORDER_SUBTLE, 1.5f)
        UiIcons.drawPageChevronLeft(shapes, l.btnTrackPagePrev, if (hasPrev) COL_TEXT_PRIMARY else COL_TOGGLE_OFF)
        drawModalButton(l.btnTrackPageNext, COL_SURFACE_ELEVATED, if (hasNext) COL_ACCENT_PRIMARY else COL_BORDER_SUBTLE, 1.5f)
        UiIcons.drawPageChevronRight(shapes, l.btnTrackPageNext, if (hasNext) COL_TEXT_PRIMARY else COL_TOGGLE_OFF)

        // Track cards
        for (slot in l.trackCards.indices) {
            val idx = pageStart + slot
            val card = l.trackCards[slot]
            if (idx >= totalLevels) continue
            val level = Levels.all[idx]
            val unlocked = records?.isUnlocked(idx) ?: TrackUnlockRules.isUnlocked(idx, emptySet())
            val selected = unlocked && idx == selectedTrackIndex
            val medal = records?.bestMedalFor(idx)

            // Card container
            shapes.color = if (unlocked) COL_MODAL_CARD else COL_TRACK_LOCKED_BG
            UiIcons.drawRoundedRectFilled(shapes, card.x, card.y, card.width, card.height, 16f)
            shapes.color = when {
                selected -> COL_ACCENT_PRIMARY
                unlocked -> COL_BORDER_INTERACTIVE
                else -> COL_TOGGLE_OFF
            }
            UiIcons.drawRoundedRectBorder(shapes, card.x, card.y, card.width, card.height, 16f, if (selected) 2.5f else 1.5f)

            // Mood LUT color swatch strip at top
            val swY = card.top - 14f
            val swW = (card.width - 28f) / 3f
            val swX = card.x + 14f
            shapes.color = lutSwatchColor(level.defaultPreset, 0)
            shapes.rect(swX, swY, swW, 6f)
            shapes.color = lutSwatchColor(level.defaultPreset, 1)
            shapes.rect(swX + swW, swY, swW, 6f)
            shapes.color = lutSwatchColor(level.defaultPreset, 2)
            shapes.rect(swX + swW * 2f, swY, swW, 6f)

            // Time-of-day badge pill
            val todW = 68f
            val todX = card.right - 14f - todW
            val todY = card.top - 48f
            shapes.color = when (level.timeOfDay) {
                TimeOfDay.DAY -> COL_TOD_DAY_BG
                TimeOfDay.DAWN -> COL_TOD_DAWN_BG
                TimeOfDay.NIGHT -> COL_TOD_NIGHT_BG
            }
            UiIcons.drawRoundedRectFilled(shapes, todX, todY, todW, 24f, 12f)
            shapes.color = when (level.timeOfDay) {
                TimeOfDay.DAY -> COL_ACCENT_WARN
                TimeOfDay.DAWN -> COL_ACCENT_DAWN
                TimeOfDay.NIGHT -> COL_ACCENT_BLUE
            }
            UiIcons.drawRoundedRectBorder(shapes, todX, todY, todW, 24f, 12f, 1.0f)

            // Procedural 2D Catmull-Rom minimap viewport
            val mapBoxX = card.x + 14f
            val mapBoxW = card.width - 28f
            val mapBoxH = (card.height - 230f).coerceIn(112f, 166f)
            val mapBoxY = card.top - 58f - mapBoxH
            shapes.color = COL_MINIMAP_BG
            UiIcons.drawRoundedRectFilled(shapes, mapBoxX, mapBoxY, mapBoxW, mapBoxH, 12f)
            shapes.color = if (selected) COL_ACCENT_CYAN_BORDER else COL_BORDER_SUBTLE
            UiIcons.drawRoundedRectBorder(shapes, mapBoxX, mapBoxY, mapBoxW, mapBoxH, 12f, 1.2f)

            val geom = trackMinimaps.getOrNull(idx)
            if (geom != null) {
                geom.fitInto(
                    rectX = mapBoxX,
                    rectY = mapBoxY,
                    rectW = mapBoxW,
                    rectH = mapBoxH,
                    padding = 18f,
                    outCoords = minimapCoordsScratch,
                    outStartTick = minimapTickScratch,
                )
                UiIcons.drawTrackMinimap(
                    shapes = shapes,
                    coords = minimapCoordsScratch,
                    pointCount = geom.pointCount,
                    startTick = minimapTickScratch,
                    glowColor = if (unlocked) COL_MINIMAP_GLOW else COL_MINIMAP_GLOW_LOCKED,
                    lineColor = if (unlocked) COL_ACCENT_PRIMARY else COL_MUTED_ICON,
                    startColor = if (unlocked) COL_ACCENT_SUCCESS else COL_TEXT_SECONDARY,
                )
            }

            // Lock badge overlay when locked
            if (!unlocked) {
                tmpColor.set(COL_SPLASH_BG.r, COL_SPLASH_BG.g, COL_SPLASH_BG.b, 0.56f)
                shapes.color = tmpColor
                UiIcons.drawRoundedRectFilled(shapes, mapBoxX, mapBoxY, mapBoxW, mapBoxH, 12f)
                UiIcons.drawLockIcon(shapes, mapBoxX + mapBoxW * 0.5f, mapBoxY + mapBoxH * 0.5f, COL_TEXT_PRIMARY, COL_SPLASH_BG)
            }

            // Medal crest indicator
            val medalCx = card.right - 36f
            val medalCy = mapBoxY - 46f
            if (medal != null) {
                UiIcons.drawMedalBadge(
                    shapes = shapes,
                    cx = medalCx,
                    cy = medalCy,
                    radius = 16f,
                    fillColor = medalFillColor(medal),
                    rimColor = medalRimColor(medal),
                    ribbonColor = COL_ACCENT_PRIMARY,
                )
            } else {
                shapes.color = COL_SURFACE_ELEVATED
                shapes.circle(medalCx, medalCy, 15f, 16)
                shapes.color = COL_BORDER_SUBTLE
                UiIcons.drawRoundedRectBorder(shapes, medalCx - 15f, medalCy - 15f, 30f, 30f, 15f, 1.5f)
            }

            // Divider above stats
            shapes.color = COL_BORDER_SUBTLE
            shapes.rect(card.x + 14f, card.y + 84f, card.width - 28f, 1f)
        }

        // Status hint pill replaces page indicator dots while active
        val showTrackHint = trackStatusHintTimer > 0f && trackStatusHint.isNotEmpty()
        if (showTrackHint) {
            glyphLayout.setText(smallFont, trackStatusHint)
            val hintW = (glyphLayout.width + 28f).coerceAtMost(m.safeWidth - 80f)
            val hintH = 26f
            val hintX = cx - hintW * 0.5f
            val hintY = l.btnTrackPlay.top + 8f
            tmpColor.set(COL_MODAL_CARD.r, COL_MODAL_CARD.g, COL_MODAL_CARD.b, 0.93f)
            shapes.color = tmpColor
            UiIcons.drawRoundedRectFilled(shapes, hintX, hintY, hintW, hintH, 13f)
            shapes.color = COL_ACCENT_WARN
            UiIcons.drawRoundedRectBorder(shapes, hintX, hintY, hintW, hintH, 13f, 1.5f)
        } else if (pageCount > 1) {
            val dotGap = 16f
            val startX = cx - (pageCount - 1) * dotGap * 0.5f
            val dotY = l.btnTrackPlay.top + 22f
            for (p in 0 until pageCount) {
                shapes.color = if (p == trackSelectPage) COL_ACCENT_PRIMARY else COL_TOGGLE_OFF
                shapes.circle(startX + p * dotGap, dotY, if (p == trackSelectPage) 5.5f else 4f, 12)
            }
        }

        // Bottom primary RACE CTA
        val selUnlocked = records?.isUnlocked(selectedTrackIndex)
            ?: TrackUnlockRules.isUnlocked(selectedTrackIndex, emptySet())
        drawModalButton(
            l.btnTrackPlay,
            if (selUnlocked) COL_PRIMARY_CTA_BG else COL_SURFACE_ELEVATED,
            if (selUnlocked) COL_ACCENT_SUCCESS else COL_TOGGLE_OFF,
            2f,
        )

        shapes.end()

        batch.begin()

        // Top bar title + mode tab labels + unlocked pill
        medFont.color = COL_ACCENT_PRIMARY
        glyphLayout.setText(medFont, LABEL_TRACK_SELECT)
        medFont.draw(batch, LABEL_TRACK_SELECT, cx - glyphLayout.width * 0.5f, l.btnTrackBack.centerY + glyphLayout.height * 0.5f)

        for (i in l.trackModeTabs.indices) {
            val tab = l.trackModeTabs[i]
            val tabMode = when (i) {
                0 -> GameMode.ARCADE_TOUR
                1 -> GameMode.TIME_TRIAL
                else -> GameMode.ENDLESS
            }
            val selected = activeMode == tabMode
            val accent = when (tabMode) {
                GameMode.ARCADE_TOUR -> COL_ACCENT_PRIMARY
                GameMode.TIME_TRIAL -> COL_ACCENT_SUCCESS
                else -> COL_ACCENT_DAWN
            }
            smallFont.color = if (selected) accent else COL_TEXT_SECONDARY
            val lbl = tabMode.shortLabel
            glyphLayout.setText(smallFont, lbl)
            smallFont.draw(batch, lbl, tab.centerX - glyphLayout.width * 0.5f, tab.centerY + glyphLayout.height * 0.5f)
        }

        smallFont.color = COL_ACCENT_SUCCESS
        glyphLayout.setText(smallFont, sbTrackUnlocked)
        smallFont.draw(batch, sbTrackUnlocked, pillX + (pillW - glyphLayout.width) * 0.5f, pillY + 23f)

        // Track card text
        for (slot in l.trackCards.indices) {
            val idx = pageStart + slot
            val card = l.trackCards[slot]
            if (idx >= totalLevels) continue
            val level = Levels.all[idx]
            val unlocked = records?.isUnlocked(idx) ?: TrackUnlockRules.isUnlocked(idx, emptySet())
            val bestTime = records?.bestTimeFor(idx)
            val bestScore = records?.bestScoreFor(idx)
            val medal = records?.bestMedalFor(idx)
            val ttBest = records?.timeTrialBestFor(idx)
            val hasGhost = records?.hasGhostFor(idx) == true
            val mapBottom = card.top - 58f - (card.height - 230f).coerceIn(112f, 166f)

            sbTrackTitle.setLength(0)
            sbTrackTitle.append('0').append(idx + 1).append(' ').append(LEVEL_UPPER[idx % LEVEL_UPPER.size])
            font.color = if (unlocked) COL_TEXT_PRIMARY else COL_TEXT_SECONDARY
            font.draw(batch, sbTrackTitle, card.x + 14f, card.top - 30f)

            val todLabel = when (level.timeOfDay) {
                TimeOfDay.DAY -> LABEL_DAY
                TimeOfDay.DAWN -> LABEL_DAWN
                TimeOfDay.NIGHT -> LABEL_NIGHT
            }
            smallFont.color = when (level.timeOfDay) {
                TimeOfDay.DAY -> COL_ACCENT_WARN
                TimeOfDay.DAWN -> COL_ACCENT_DAWN
                TimeOfDay.NIGHT -> COL_ACCENT_BLUE
            }
            glyphLayout.setText(smallFont, todLabel)
            smallFont.draw(batch, todLabel, card.right - 14f - 68f + (68f - glyphLayout.width) * 0.5f, card.top - 31f)

            sbTrackLaps.setLength(0)
            sbTrackLaps.append(level.targetLaps).append(if (level.targetLaps == 1) " LAP" else " LAPS")
            sbTrackLaps.append("  |  ").append(GRADE_LABELS[level.defaultPreset.ordinal])
            smallFont.color = COL_TEXT_SECONDARY
            smallFont.draw(batch, sbTrackLaps, card.x + 14f, mapBottom - 16f)

            val medalLabel = when (activeMode) {
                GameMode.TIME_TRIAL -> if (hasGhost) LABEL_GHOST_READY else if (unlocked) LABEL_NO_GHOST else LABEL_LOCKED
                GameMode.ENDLESS -> if (unlocked) LABEL_ENDLESS_BADGE else LABEL_LOCKED
                else -> medal?.label ?: if (unlocked) LABEL_NO_MEDAL else LABEL_LOCKED
            }
            smallFont.color = when {
                !unlocked -> COL_TEXT_SECONDARY
                activeMode == GameMode.TIME_TRIAL && hasGhost -> COL_ACCENT_PRIMARY
                activeMode == GameMode.ENDLESS -> COL_ACCENT_DAWN
                medal != null -> medalRimColor(medal)
                else -> COL_TEXT_SECONDARY
            }
            smallFont.draw(batch, medalLabel, card.x + 14f, mapBottom - 40f)

            if (unlocked) {
                when (activeMode) {
                    GameMode.TIME_TRIAL -> {
                        sbTrackBestTime.setLength(0)
                        if (ttBest != null) appendLapTime(sbTrackBestTime, ttBest) else sbTrackBestTime.append("--:--.-")
                        sbTrackBestScore.setLength(0)
                        sbTrackBestScore.append(if (hasGhost) LABEL_GHOST_READY else LABEL_NONE)
                        drawStatRow(card.x + 14f, card.right - 14f, card.y + 62f, LABEL_TT_BEST, sbTrackBestTime, COL_ACCENT_PRIMARY, tabular = true)
                        drawStatRow(card.x + 14f, card.right - 14f, card.y + 34f, LABEL_GHOST_SHORT, sbTrackBestScore, if (hasGhost) COL_ACCENT_SUCCESS else COL_TEXT_SECONDARY, tabular = false)
                    }
                    GameMode.ENDLESS -> {
                        val endRec = records?.endlessRecord
                        sbEndlessDist.setLength(0)
                        sbEndlessDist.append(endRec?.bestDistanceM ?: 0).append(" m")
                        sbEndlessBest.setLength(0)
                        sbEndlessBest.append(endRec?.bestScore ?: 0).append(" PTS")
                        drawStatRow(card.x + 14f, card.right - 14f, card.y + 62f, LABEL_BEST_DIST, sbEndlessDist, COL_ACCENT_DAWN, tabular = false)
                        drawStatRow(card.x + 14f, card.right - 14f, card.y + 34f, LABEL_BEST_SCORE_SHORT, sbEndlessBest, COL_ACCENT_PRIMARY, tabular = false)
                    }
                    else -> {
                        sbTrackBestTime.setLength(0)
                        if (bestTime != null) appendLapTime(sbTrackBestTime, bestTime) else sbTrackBestTime.append("--:--.-")
                        sbTrackBestScore.setLength(0)
                        if (bestScore != null) sbTrackBestScore.append(bestScore).append(" PTS") else sbTrackBestScore.append("----")
                        drawStatRow(card.x + 14f, card.right - 14f, card.y + 62f, LABEL_BEST_TIME_SHORT, sbTrackBestTime, COL_TEXT_PRIMARY, tabular = true)
                        drawStatRow(card.x + 14f, card.right - 14f, card.y + 34f, LABEL_BEST_SCORE_SHORT, sbTrackBestScore, COL_ACCENT_PRIMARY, tabular = false)
                    }
                }
            } else {
                sbTrackLockRule.setLength(0)
                sbTrackLockRule.append(TrackUnlockRules.unlockRequirementText(level))
                smallFont.color = COL_ACCENT_WARN
                glyphLayout.setText(smallFont, sbTrackLockRule)
                smallFont.draw(batch, sbTrackLockRule, card.centerX - glyphLayout.width * 0.5f, card.y + 48f)
            }
        }

        // Transient unlock hint inside pill if user tapped a locked track
        if (showTrackHint) {
            smallFont.color = COL_ACCENT_WARN
            glyphLayout.setText(smallFont, trackStatusHint)
            val hintCenterY = l.btnTrackPlay.top + 8f + 13f
            smallFont.draw(batch, trackStatusHint, cx - glyphLayout.width * 0.5f, hintCenterY + glyphLayout.height * 0.5f)
        }

        drawCenteredLabel(l.btnTrackPlay, if (selUnlocked) LABEL_RACE else LABEL_LOCKED, if (selUnlocked) COL_TEXT_PRIMARY else COL_TEXT_SECONDARY)

        batch.end()
        Gdx.gl.glEnable(GL20.GL_BLEND)
    }

    private fun drawGroupedCard(card: UiRect) {
        shapes.color = COL_MODAL_CARD
        UiIcons.drawRoundedRectFilled(shapes, card.x, card.y, card.width, card.height, 16f)
        shapes.color = COL_BORDER_SUBTLE
        UiIcons.drawRoundedRectBorder(shapes, card.x, card.y, card.width, card.height, 16f, 1.5f)
    }

    private fun drawSettingsSwitchRow(row: UiRect, checked: Boolean, dangerTint: Boolean = false) {
        shapes.color = COL_SURFACE_ELEVATED
        UiIcons.drawRoundedRectFilled(shapes, row.x, row.y, row.width, row.height, 10f)
        UiIcons.drawSwitchToggle(
            shapes = shapes,
            x = row.right - 64f,
            cy = row.centerY,
            w = 54f,
            h = 28f,
            checked = checked,
            trackOnColor = if (dangerTint) COL_ACCENT_DANGER else COL_ACCENT_PRIMARY,
            trackOffColor = COL_TOGGLE_OFF,
            thumbOnColor = COL_TEXT_PRIMARY,
            thumbOffColor = COL_SWITCH_OFF_THUMB,
            checkColor = COL_TEXT_ON_ACCENT,
            trackOffBorderColor = COL_SWITCH_OFF_BORDER,
        )
    }

    private fun drawSettingsStepperRow(row: UiRect, decBtn: UiRect, incBtn: UiRect, value: Float) {
        shapes.color = COL_SURFACE_ELEVATED
        UiIcons.drawRoundedRectFilled(shapes, row.x, row.y, row.width, row.height, 10f)

        drawModalButton(decBtn, COL_MODAL_CARD, COL_BORDER_INTERACTIVE, 1.2f)
        UiIcons.drawMinusIcon(shapes, decBtn.centerX, decBtn.centerY, COL_TEXT_PRIMARY)

        val barX = decBtn.right + 8f
        val barW = incBtn.x - 8f - barX
        val barY = row.y + 8f
        shapes.color = COL_BAR_TRACK
        shapes.rect(barX, barY, barW, 5f)
        shapes.color = COL_ACCENT_PRIMARY
        shapes.rect(barX, barY, barW * value.coerceIn(0f, 1f), 5f)
        shapes.color = COL_BORDER_INTERACTIVE
        UiIcons.drawRoundedRectBorder(shapes, barX - 1f, barY - 1f, barW + 2f, 7f, 2f, 1.0f)

        drawModalButton(incBtn, COL_MODAL_CARD, COL_BORDER_INTERACTIVE, 1.2f)
        UiIcons.drawPlusIcon(shapes, incBtn.centerX, incBtn.centerY, COL_TEXT_PRIMARY)
    }

    private fun drawSettingsChipRow(row: UiRect, accent: Color) {
        shapes.color = COL_SURFACE_ELEVATED
        UiIcons.drawRoundedRectFilled(shapes, row.x, row.y, row.width, row.height, 10f)
        val chipW = 114f
        val chipH = 30f
        val chipX = row.right - 10f - chipW
        val chipY = row.centerY - chipH * 0.5f
        shapes.color = COL_MODAL_CARD
        UiIcons.drawRoundedRectFilled(shapes, chipX, chipY, chipW, chipH, 15f)
        shapes.color = accent
        UiIcons.drawRoundedRectBorder(shapes, chipX, chipY, chipW, chipH, 15f, 1.3f)
    }

    private fun drawSettingRowLabel(row: UiRect, label: String, color: Color) {
        smallFont.color = color
        glyphLayout.setText(smallFont, label)
        smallFont.draw(batch, label, row.x + 12f, row.centerY + glyphLayout.height * 0.5f)
    }

    private fun drawStepperValue(decBtn: UiRect, incBtn: UiRect, text: CharSequence) {
        smallFont.color = COL_ACCENT_PRIMARY
        glyphLayout.setText(smallFont, text)
        val midX = (decBtn.right + incBtn.x) * 0.5f
        smallFont.draw(batch, text, midX - glyphLayout.width * 0.5f, decBtn.centerY + 12f)
    }

    private fun drawSettingChipText(row: UiRect, label: String, chipText: String, accent: Color) {
        drawSettingRowLabel(row, label, COL_TEXT_PRIMARY)
        val chipW = 114f
        val chipX = row.right - 10f - chipW
        smallFont.color = accent
        glyphLayout.setText(smallFont, chipText)
        smallFont.draw(batch, chipText, chipX + (chipW - glyphLayout.width) * 0.5f, row.centerY + glyphLayout.height * 0.5f)
    }

    private fun drawAboutRowLabel(row: UiRect, label: String) {
        glyphLayout.setText(font, label)
        font.draw(batch, label, row.x + 50f, row.centerY + glyphLayout.height * 0.5f)
    }

    private fun qualityTierColor(tier: com.happypuppy.neonapex.sim.QualityTier): Color = when (tier) {
        com.happypuppy.neonapex.sim.QualityTier.BATTERY -> COL_ACCENT_SUCCESS
        com.happypuppy.neonapex.sim.QualityTier.BALANCED -> COL_ACCENT_WARN
        com.happypuppy.neonapex.sim.QualityTier.ULTRA -> COL_ACCENT_PRIMARY
    }

    private fun lutSwatchColor(preset: ColorGradePreset, slot: Int): Color = when (preset) {
        ColorGradePreset.CYBER_DUSK -> when (slot) {
            0 -> COL_SWATCH_CYBER_0
            1 -> COL_SWATCH_CYBER_1
            else -> COL_SWATCH_CYBER_2
        }
        ColorGradePreset.TOKYO_RAIN -> when (slot) {
            0 -> COL_SWATCH_TOKYO_0
            1 -> COL_SWATCH_TOKYO_1
            else -> COL_SWATCH_TOKYO_2
        }
        ColorGradePreset.AMBER_HORIZON -> when (slot) {
            0 -> COL_SWATCH_AMBER_0
            1 -> COL_SWATCH_AMBER_1
            else -> COL_SWATCH_AMBER_2
        }
        ColorGradePreset.NOIR_CHROME -> when (slot) {
            0 -> COL_SWATCH_NOIR_0
            1 -> COL_SWATCH_NOIR_1
            else -> COL_SWATCH_NOIR_2
        }
        ColorGradePreset.EMERALD_MIDNIGHT -> when (slot) {
            0 -> COL_SWATCH_EMERALD_0
            1 -> COL_SWATCH_EMERALD_1
            else -> COL_SWATCH_EMERALD_2
        }
        ColorGradePreset.CHROME_DAWN -> when (slot) {
            0 -> COL_SWATCH_CHROME_0
            1 -> COL_SWATCH_CHROME_1
            else -> COL_SWATCH_CHROME_2
        }
    }

    private fun renderGarageScreen(config: RenderConfig, records: SessionRecords?) {
        val l = layout
        val panel = l.garagePanel
        val items = GarageCatalog.itemsFor(garageCategory)
        val gSave = records?.garageSave
        val unlockedInCat = when (garageCategory) {
            GarageCategory.PAINT -> gSave?.unlockedPaintIds?.size ?: 1
            GarageCategory.GLOW -> gSave?.unlockedGlowIds?.size ?: 1
            GarageCategory.RIM -> gSave?.unlockedRimIds?.size ?: 1
            GarageCategory.LUT -> gSave?.unlockedLutIds?.size ?: 0
        }
        sbGarageCount.setLength(0)
        sbGarageCount.append(unlockedInCat).append(" / ").append(items.size).append(" UNLOCKED")

        val selectedItem = GarageCatalog.byId(selectedGarageItemId) ?: items.firstOrNull()
        val selectedUnlocked = selectedItem != null && isGarageItemUnlocked(selectedItem, records)
        val selectedEquipped = selectedItem != null && isGarageItemEquipped(selectedItem, config, records)

        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST)
        Gdx.gl.glDisable(GL20.GL_CULL_FACE)
        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)
        shapes.projectionMatrix = uiCam.combined
        batch.projectionMatrix = uiCam.combined

        shapes.begin(ShapeRenderer.ShapeType.Filled)

        // Top-left Back arrow (leaves live 3D car showcase crystal clear!)
        drawModalButton(l.btnGarageBack, COL_SURFACE_ELEVATED, COL_BORDER_INTERACTIVE, 1.5f)
        UiIcons.drawBackArrow(shapes, l.btnGarageBack, COL_TEXT_PRIMARY)

        // Right-side Dark Arcade customization drawer
        tmpColor.set(COL_MODAL_CARD.r, COL_MODAL_CARD.g, COL_MODAL_CARD.b, 0.92f)
        shapes.color = tmpColor
        UiIcons.drawRoundedRectFilled(shapes, panel.x, panel.y, panel.width, panel.height, 16f)
        shapes.color = COL_BORDER_SUBTLE
        UiIcons.drawRoundedRectBorder(shapes, panel.x, panel.y, panel.width, panel.height, 16f, 2f)

        // Category tabs (PAINT, GLOW, RIM, LUT)
        val categories = GarageCategory.entries
        for (i in l.garageCategoryTabs.indices) {
            val tab = l.garageCategoryTabs[i]
            val active = i < categories.size && categories[i] == garageCategory
            drawModalButton(
                tab,
                if (active) COL_INSPECTOR_ON_BG else COL_SURFACE_ELEVATED,
                if (active) COL_ACCENT_PRIMARY else COL_BORDER_INTERACTIVE,
                if (active) 2f else 1.2f,
            )
        }

        // Cosmetic item rows
        for (i in items.indices) {
            if (i >= l.garageItemRows.size) break
            val row = l.garageItemRows[i]
            val item = items[i]
            val unlocked = isGarageItemUnlocked(item, records)
            val equipped = isGarageItemEquipped(item, config, records)
            val selected = item.id == selectedGarageItemId

            shapes.color = if (selected) COL_INSPECTOR_ON_BG else COL_SURFACE_ELEVATED
            UiIcons.drawRoundedRectFilled(shapes, row.x, row.y, row.width, row.height, 10f)
            shapes.color = when {
                selected -> COL_ACCENT_PRIMARY
                equipped -> COL_ACCENT_SUCCESS
                else -> COL_BORDER_INTERACTIVE
            }
            UiIcons.drawRoundedRectBorder(shapes, row.x, row.y, row.width, row.height, 10f, if (selected) 2f else 1f)

            // Color swatch circle
            val swatchX = row.x + 26f
            val swatchY = row.centerY
            tmpColor.set(item.color.r, item.color.g, item.color.b, if (unlocked) 1f else 0.45f)
            shapes.color = tmpColor
            shapes.circle(swatchX, swatchY, 13f, 18)
            shapes.color = if (equipped) COL_ACCENT_SUCCESS else COL_BORDER_SUBTLE
            UiIcons.drawRoundedRectBorder(shapes, swatchX - 13f, swatchY - 13f, 26f, 26f, 13f, 1.5f)

            if (!unlocked) {
                UiIcons.drawLockIcon(shapes, row.right - 24f, row.centerY, COL_TEXT_SECONDARY, COL_SURFACE_ELEVATED)
            }
        }

        // Bottom primary EQUIP / EQUIPPED / LOCKED CTA
        val ctaFill = when {
            !selectedUnlocked -> COL_SURFACE_ELEVATED
            selectedEquipped -> COL_BANNER_GREEN_BG
            else -> COL_PRIMARY_CTA_BG
        }
        val ctaBorder = when {
            !selectedUnlocked -> COL_TOGGLE_OFF
            selectedEquipped -> COL_ACCENT_SUCCESS
            else -> COL_ACCENT_PRIMARY
        }
        drawModalButton(l.btnGarageEquip, ctaFill, ctaBorder, 2f)

        // Transient status hint backing pill on left bottom below car (WCAG contrast over bright car/sky)
        val showGarageHint = garageStatusHintTimer > 0f && garageStatusHint.isNotEmpty()
        var gHintPillX = 0f
        var gHintPillY = 0f
        var gHintPillW = 0f
        val gHintPillH = 30f
        if (showGarageHint) {
            val maxHintW = (l.garagePanel.x - l.btnGarageBack.x - 16f).coerceAtLeast(120f)
            glyphLayout.setText(smallFont, garageStatusHint)
            gHintPillW = (glyphLayout.width + 24f).coerceAtMost(maxHintW)
            gHintPillX = l.btnGarageBack.x
            gHintPillY = l.btnGarageEquip.centerY - gHintPillH * 0.5f
            tmpColor.set(COL_MODAL_CARD.r, COL_MODAL_CARD.g, COL_MODAL_CARD.b, 0.93f)
            shapes.color = tmpColor
            UiIcons.drawRoundedRectFilled(shapes, gHintPillX, gHintPillY, gHintPillW, gHintPillH, 10f)
            shapes.color = COL_ACCENT_WARN
            UiIcons.drawRoundedRectBorder(shapes, gHintPillX, gHintPillY, gHintPillW, gHintPillH, 10f, 1.5f)
        }

        shapes.end()

        batch.begin()

        // Title & zero-IAP trust badge
        medFont.color = COL_ACCENT_PRIMARY
        medFont.draw(batch, LABEL_GARAGE, panel.x + 18f, panel.top - 20f)
        smallFont.color = COL_ACCENT_SUCCESS
        glyphLayout.setText(smallFont, sbGarageCount)
        smallFont.draw(batch, sbGarageCount, panel.right - 18f - glyphLayout.width, panel.top - 25f)
        smallFont.color = COL_TEXT_SECONDARY
        smallFont.draw(batch, LABEL_GARAGE_SUB, panel.x + 18f, panel.top - 52f)

        // Category tab labels
        for (i in l.garageCategoryTabs.indices) {
            if (i >= categories.size) break
            val tab = l.garageCategoryTabs[i]
            val active = categories[i] == garageCategory
            smallFont.color = if (active) COL_ACCENT_PRIMARY else COL_TEXT_SECONDARY
            val lbl = GARAGE_CAT_LABELS[i]
            glyphLayout.setText(smallFont, lbl)
            smallFont.draw(batch, lbl, tab.centerX - glyphLayout.width * 0.5f, tab.centerY + glyphLayout.height * 0.5f)
        }

        // Item row labels + status/unlock text
        for (i in items.indices) {
            if (i >= l.garageItemRows.size) break
            val row = l.garageItemRows[i]
            val item = items[i]
            val unlocked = isGarageItemUnlocked(item, records)
            val equipped = isGarageItemEquipped(item, config, records)
            val selected = item.id == selectedGarageItemId

            smallFont.color = when {
                unlocked -> COL_TEXT_PRIMARY
                selected -> COL_TEXT_SECONDARY_DAY
                else -> COL_TEXT_SECONDARY
            }
            smallFont.draw(batch, item.label, row.x + 48f, row.top - 10f)

            val subText = when {
                equipped -> LABEL_EQUIPPED
                unlocked -> LABEL_UNLOCKED
                else -> item.unlockDescription
            }
            smallFont.color = when {
                equipped -> COL_ACCENT_SUCCESS
                unlocked -> COL_ACCENT_PRIMARY
                selected -> COL_TEXT_SECONDARY_DAY
                else -> COL_TEXT_SECONDARY
            }
            smallFont.draw(batch, subText, row.x + 48f, row.y + 19f)
        }

        // Transient status hint on left bottom below car inside WCAG backing pill
        if (showGarageHint) {
            smallFont.color = COL_ACCENT_WARN
            glyphLayout.setText(smallFont, garageStatusHint)
            smallFont.draw(
                batch,
                garageStatusHint,
                gHintPillX + 12f,
                gHintPillY + (gHintPillH + glyphLayout.height) * 0.5f,
                gHintPillW - 24f,
                Align.center,
                false,
            )
        }

        val ctaLabel = when {
            !selectedUnlocked -> LABEL_LOCKED
            selectedEquipped -> LABEL_EQUIPPED
            garageCategory == GarageCategory.LUT -> LABEL_APPLY_LUT
            else -> LABEL_EQUIP
        }
        drawCenteredLabel(l.btnGarageEquip, ctaLabel, if (selectedUnlocked) COL_TEXT_PRIMARY else COL_TEXT_SECONDARY)

        batch.end()
        Gdx.gl.glEnable(GL20.GL_BLEND)
    }

    private fun drawGenericShellShapes(phase: GamePhase, l: HudLayout, m: HudViewportMetrics) {
        val card = l.timeUpCard
        drawModalBackdropAndCard(card, COL_BORDER_SUBTLE)
        when (phase) {
            GamePhase.TRACK_SELECT -> {
                drawModalButton(l.btnTimeUpRetry, COL_PRIMARY_CTA_BG, COL_ACCENT_SUCCESS, 2f)
                drawModalButton(l.btnTimeUpTracks, COL_SURFACE_ELEVATED, COL_BORDER_INTERACTIVE, 1.5f)
            }
            else -> {
                drawModalButton(l.btnTimeUpRetry, COL_PRIMARY_CTA_BG, COL_ACCENT_PRIMARY, 2f)
            }
        }
        // Keep scrim reference clear for 20:9
        if (m.worldWidth < 0f) return
    }

    private fun drawGenericShellText(phase: GamePhase, sim: RacingSimulation, l: HudLayout) {
        val card = l.timeUpCard
        val title = when (phase) {
            GamePhase.TITLE -> LABEL_NEON_APEX
            GamePhase.TRACK_SELECT -> LABEL_TRACKS
            GamePhase.GARAGE -> LABEL_GARAGE
            GamePhase.ABOUT -> LABEL_ABOUT
            else -> phase.name
        }
        medFont.color = COL_ACCENT_PRIMARY
        glyphLayout.setText(medFont, title)
        medFont.draw(batch, title, card.centerX - glyphLayout.width * 0.5f, card.top - 42f)

        val sub = when (phase) {
            GamePhase.TITLE -> LABEL_SUBTITLE
            GamePhase.TRACK_SELECT -> LEVEL_UPPER[sim.level.index % LEVEL_UPPER.size]
            else -> LABEL_BACK_HINT
        }
        smallFont.color = COL_TEXT_SECONDARY
        glyphLayout.setText(smallFont, sub)
        smallFont.draw(batch, sub, card.centerX - glyphLayout.width * 0.5f, card.top - 102f)

        when (phase) {
            GamePhase.TITLE -> drawCenteredLabel(l.btnTimeUpRetry, LABEL_PLAY, COL_TEXT_PRIMARY)
            GamePhase.TRACK_SELECT -> {
                drawCenteredLabel(l.btnTimeUpRetry, LABEL_PLAY, COL_TEXT_PRIMARY)
                drawCenteredLabel(l.btnTimeUpTracks, LABEL_BACK, COL_TEXT_PRIMARY)
            }
            else -> drawCenteredLabel(l.btnTimeUpRetry, LABEL_BACK, COL_TEXT_PRIMARY)
        }
    }

    private fun drawModalBackdropAndCard(card: UiRect, borderColor: Color) {
        shapes.color = COL_SCRIM
        shapes.rect(0f, 0f, viewportMetrics.worldWidth, viewportMetrics.worldHeight)
        shapes.color = COL_MODAL_CARD
        UiIcons.drawRoundedRectFilled(shapes, card.x, card.y, card.width, card.height, NeonApexUiControls.MODAL_RADIUS)
        shapes.color = borderColor
        UiIcons.drawRoundedRectBorder(
            shapes,
            card.x,
            card.y,
            card.width,
            card.height,
            NeonApexUiControls.MODAL_RADIUS,
            NeonApexUiControls.MODAL_BORDER_PX,
        )
    }

    private fun drawModalButton(rect: UiRect, fill: Color, border: Color, borderThickness: Float) {
        shapes.color = fill
        UiIcons.drawRoundedRectFilled(shapes, rect.x, rect.y, rect.width, rect.height, 10f)
        shapes.color = border
        UiIcons.drawRoundedRectBorder(shapes, rect.x, rect.y, rect.width, rect.height, 10f, borderThickness)
    }

    private fun drawStatRow(
        leftX: Float,
        rightX: Float,
        y: Float,
        label: CharSequence,
        value: CharSequence,
        valueColor: Color,
        tabular: Boolean,
    ) {
        smallFont.color = COL_TEXT_SECONDARY
        smallFont.draw(batch, label, leftX, y)
        smallFont.color = valueColor
        if (tabular) {
            val w = measureTabularWidth(value, smallDigitAdv)
            drawTabularText(smallFont, value, rightX - w, y, smallDigitAdv)
        } else {
            glyphLayout.setText(smallFont, value)
            smallFont.draw(batch, value, rightX - glyphLayout.width, y)
        }
    }

    private fun drawCenteredSmall(cx: Float, y: Float, text: CharSequence) {
        glyphLayout.setText(smallFont, text)
        smallFont.draw(batch, text, cx - glyphLayout.width * 0.5f, y)
    }

    private fun drawCenteredLabel(rect: UiRect, label: CharSequence, color: Color, xOffset: Float = 0f) {
        font.color = color
        glyphLayout.setText(font, label)
        font.draw(
            batch,
            label,
            rect.x + xOffset + (rect.width - glyphLayout.width) * 0.5f,
            rect.y + (rect.height + glyphLayout.height) * 0.5f,
        )
    }

    private fun refreshHudStrings(
        sim: RacingSimulation,
        config: RenderConfig,
        telemetry: FrameTelemetry,
        dt: Float,
        showTelemetryStrip: Boolean,
    ) {
        // Speed
        val spd = sim.speedKmh()
        if (spd != cacheSpeedKmh) {
            cacheSpeedKmh = spd
            sbSpeed.setLength(0)
            sbSpeed.append(spd)
        }

        // Lap count
        if (sim.lap != cacheLap || sim.level.targetLaps != cacheTargetLaps) {
            cacheLap = sim.lap
            cacheTargetLaps = sim.level.targetLaps
            sbLap.setLength(0)
            sbLap.append("LAP ").append(sim.lap).append('/').append(sim.level.targetLaps)
        }

        // Lap time (tenths precision)
        val lapTenths = (sim.lapTime * 10f).toInt()
        if (lapTenths != cacheLapTimeTenths) {
            cacheLapTimeTenths = lapTenths
            sbLapTime.setLength(0)
            appendLapTime(sbLapTime, sim.lapTime)
        }

        // Countdown timer (or elapsed time in Time Trial)
        val isTimeTrial = sim.gameMode == GameMode.TIME_TRIAL
        val isEndless = sim.gameMode == GameMode.ENDLESS
        val shownTime = if (isTimeTrial) sim.elapsedTime.coerceAtLeast(0f) else sim.timeRemaining.coerceAtLeast(0f)
        val timeTenths = (shownTime * 10f).toInt()
        if (timeTenths != cacheTimeTenths || sim.gameMode.ordinal != cacheGameModeOrd) {
            cacheTimeTenths = timeTenths
            sbTimer.setLength(0)
            if (isTimeTrial) appendLapTime(sbTimer, shownTime) else appendCountdown(sbTimer, shownTime)
        }

        // Stage + score line (mode-aware)
        if (isEndless) {
            val distM = sim.totalDistance.toInt()
            if (sim.endlessTier != cacheEndlessTier ||
                distM != cacheEndlessDistM ||
                sim.endlessLightingLabel != cacheEndlessPhase ||
                sim.score != cacheScore ||
                sim.gameMode.ordinal != cacheGameModeOrd
            ) {
                cacheEndlessTier = sim.endlessTier
                cacheEndlessDistM = distM
                cacheEndlessPhase = sim.endlessLightingLabel
                cacheScore = sim.score
                cacheGameModeOrd = sim.gameMode.ordinal
                sbStage.setLength(0)
                sbStage.append("T").append(sim.endlessTier)
                sbStage.append(" | ").append(distM).append("m | ").append(sim.endlessLightingLabel)
            }
        } else if (isTimeTrial) {
            if (sim.level.index != cacheLevelIdx || sim.gameMode.ordinal != cacheGameModeOrd) {
                cacheLevelIdx = sim.level.index
                cacheGameModeOrd = sim.gameMode.ordinal
                sbStage.setLength(0)
                sbStage.append("TIME TRIAL | ").append(LEVEL_UPPER[sim.level.index % LEVEL_UPPER.size])
            }
            val split = sim.ghostSplitDeltaSec
            val splitHundredths = if (split != null) (split * 100f).toInt() else Int.MIN_VALUE + 1
            if (splitHundredths != cacheSplitHundredths) {
                cacheSplitHundredths = splitHundredths
                sbSplitDelta.setLength(0)
                if (split == null) {
                    sbSplitDelta.append(LABEL_NO_GHOST)
                } else {
                    val neg = split < 0f
                    val absVal = abs(split)
                    val totalH = (absVal * 100f).toInt()
                    val whole = totalH / 100
                    val frac = totalH % 100
                    sbSplitDelta.append(if (neg) '-' else '+')
                    sbSplitDelta.append(whole).append('.')
                    if (frac < 10) sbSplitDelta.append('0')
                    sbSplitDelta.append(frac).append("s VS PB")
                }
            }
        } else if (sim.level.index != cacheLevelIdx || sim.score != cacheScore || sim.gameMode.ordinal != cacheGameModeOrd) {
            cacheLevelIdx = sim.level.index
            cacheScore = sim.score
            cacheGameModeOrd = sim.gameMode.ordinal
            sbStage.setLength(0)
            sbStage.append("LVL ").append(sim.levelNumber()).append('/').append(Levels.all.size)
            sbStage.append("  |  ").append(sim.score).append(" PTS")
        }

        // Combo chip text
        if (sim.comboMultiplier != cacheComboMult || sim.comboCount != cacheComboCount) {
            cacheComboMult = sim.comboMultiplier
            cacheComboCount = sim.comboCount
            sbCombo.setLength(0)
            sbCombo.append('x').append(sim.comboMultiplier).append(" NEAR MISS")
        }

        // Radio toast text
        val toastKey = (radioToastStationIndex shl 1) or (if (radioToastMuted) 1 else 0)
        if (toastKey != cacheRadioToastKey) {
            cacheRadioToastKey = toastKey
            sbRadioToast.setLength(0)
            sbRadioToast.append("RADIO: ").append(RADIO_LABELS[radioToastStationIndex])
            if (radioToastMuted && radioToastStationIndex != RadioStation.OFF.ordinal) {
                sbRadioToast.append(" (MUTED)")
            }
        }

        // LUT label
        val gradeOrd = config.gradePreset.ordinal
        if (gradeOrd != cacheGradeOrd) {
            cacheGradeOrd = gradeOrd
            sbInspLut.setLength(0)
            sbInspLut.append("LUT: ").append(GRADE_LABELS[gradeOrd])
        }

        // Throttled telemetry (~4 Hz) when telemetry strip or inspector is visible
        if (showTelemetryStrip) {
            telemetryRefreshAccum += dt
            val configKey = (config.enabledPillarCount() shl 4) or
                (if (config.daytime) 8 else 0) or
                (if (config.autopilot) 4 else 0) or
                config.cameraMode.ordinal
            if (telemetryRefreshAccum >= TELEMETRY_INTERVAL_SEC || configKey != cacheTelemetryKey) {
                telemetryRefreshAccum = 0f
                cacheTelemetryKey = configKey

                sbTelemetry.setLength(0)
                sbTelemetry.append(config.enabledPillarCount()).append("/6 GFX | ")
                sbTelemetry.append(telemetry.fps).append(" FPS | ")
                sbTelemetry.append(telemetry.drawCalls).append(" DC | ")
                sbTelemetry.append(if (config.daytime) "DAY" else "NIGHT").append(" | ")
                sbTelemetry.append(if (config.autopilot) "AUTO" else CAMERA_LABELS[config.cameraMode.ordinal])

                sbInspInst.setLength(0)
                sbInspInst.append("Inst: ").append(telemetry.instancedObjects)
                    .append(" | Draws: ").append(telemetry.drawCalls)

                sbInspMeta.setLength(0)
                sbInspMeta.append(telemetry.hdrFormat).append(" | ").append(telemetry.glesVersion)
            }
        }
    }

    /**
     * Draws tabular digits using fixed-width cell advance so ticking timers/speeds never jitter.
     */
    private fun drawTabularText(
        f: BitmapFont,
        cs: CharSequence,
        startX: Float,
        y: Float,
        digitAdv: Float,
    ) {
        var x = startX
        val punctAdv = digitAdv * 0.44f
        for (i in 0 until cs.length) {
            val ch = cs[i]
            val isDigit = ch in '0'..'9'
            val adv = if (isDigit) digitAdv else punctAdv
            glyphLayout.setText(f, cs, i, i + 1, f.color, 0f, Align.left, false, null)
            val drawX = x + (adv - glyphLayout.width) * 0.5f
            f.draw(batch, cs, drawX, y, i, i + 1, 0f, Align.left, false)
            x += adv
        }
    }

    private fun measureTabularWidth(cs: CharSequence, digitAdv: Float): Float {
        var w = 0f
        val punctAdv = digitAdv * 0.44f
        for (i in 0 until cs.length) {
            val ch = cs[i]
            w += if (ch in '0'..'9') digitAdv else punctAdv
        }
        return w
    }

    private fun appendLapTime(sb: StringBuilder, seconds: Float) {
        val clamped = seconds.coerceAtLeast(0f)
        val totalTenths = (clamped * 10f).toInt()
        val tenths = totalTenths % 10
        val totalSecs = totalTenths / 10
        val mins = totalSecs / 60
        val secs = totalSecs % 60
        sb.append(mins).append(':')
        if (secs < 10) sb.append('0')
        sb.append(secs).append('.').append(tenths)
    }

    private fun appendCountdown(sb: StringBuilder, seconds: Float) {
        val totalTenths = (seconds.coerceAtLeast(0f) * 10f).toInt()
        val tenths = totalTenths % 10
        val secs = totalTenths / 10
        if (secs < 10) sb.append('0')
        sb.append(secs).append('.').append(tenths)
    }

    private fun isGreenBanner(text: String): Boolean =
        text.contains("TIME") || text == "GO!" || text.contains("CLEAN") || text.contains("APEX")

    private fun radioAccentColor(station: RadioStation): Color = RADIO_COLORS[station.ordinal]

    private fun medalFillColor(medal: MedalTier): Color = when (medal) {
        MedalTier.APEX -> COL_MEDAL_APEX_FILL
        MedalTier.GOLD -> COL_MEDAL_GOLD_FILL
        MedalTier.SILVER -> COL_MEDAL_SILVER_FILL
        MedalTier.BRONZE -> COL_MEDAL_BRONZE_FILL
        MedalTier.NONE -> COL_SURFACE_ELEVATED
    }

    private fun medalRimColor(medal: MedalTier): Color = when (medal) {
        MedalTier.APEX -> COL_ACCENT_PRIMARY
        MedalTier.GOLD -> COL_ACCENT_WARN
        MedalTier.SILVER -> COL_MEDAL_SILVER_RIM
        MedalTier.BRONZE -> COL_MEDAL_BRONZE_RIM
        MedalTier.NONE -> COL_TEXT_SECONDARY
    }

    private fun screenToVirtual(sx: Float, sy: Float, out: Vector3) {
        out.set(sx, sy, 0f)
        uiViewport.unproject(out)
    }

    override fun dispose() {
        contextSentinelTexture.dispose()
        studioLogoTexture?.dispose()
        shapes.dispose()
        batch.dispose()
        font.dispose()
        medFont.dispose()
        bigFont.dispose()
        smallFont.dispose()
        titleFont.dispose()
    }

    companion object {
        const val VIRTUAL_W = HudViewportMetrics.DEFAULT_VIRTUAL_W
        const val VIRTUAL_H = HudViewportMetrics.DEFAULT_VIRTUAL_H
        private const val RADIO_TOAST_SEC = 2.2f
        private const val RADIO_TOAST_FADE_SEC = 0.45f
        private const val TELEMETRY_INTERVAL_SEC = 0.25f

        // HappyPuppyApps Dark Arcade palette constants (zero per-frame Color allocations)
        private const val STUDIO_LOGO_ASSET = "happy_puppy_logo.png"
        private const val STUDIO_LOGO_ASPECT = 1.5f // 768x512 exact 3:2 ratio
        private val COL_SPLASH_BG = Color(0.043f, 0.063f, 0.125f, 1.0f) // #0B1020
        private val COL_TITLE_PLAY_BG = Color(0.055f, 0.29f, 0.34f, 0.96f)
        private val COL_SCRIM = Color(0.027f, 0.043f, 0.086f, 0.72f) // #070B16 @ 72%
        private val COL_MODAL_CARD = Color(0.067f, 0.094f, 0.173f, 0.95f) // #11182C @ 95%
        private val COL_SURFACE_BASE = Color(0.067f, 0.094f, 0.173f, 0.80f) // #11182C
        private val COL_SURFACE_ELEVATED = Color(0.094f, 0.133f, 0.239f, 0.95f) // #18223D
        private val COL_BORDER_SUBTLE = Color(0.169f, 0.227f, 0.361f, 1.0f) // #2B3A5C (non-interactive dividers/frames)
        private val COL_BORDER_INTERACTIVE = Color(0.361f, 0.467f, 0.675f, 1.0f) // #5C77AC (WCAG >= 3.0:1 UI borders)
        private val COL_BORDER_DAY = Color(0.20f, 0.84f, 0.96f, 0.92f)
        private val COL_BAR_TRACK = Color(0.12f, 0.16f, 0.28f, 0.92f)
        private val COL_TOGGLE_OFF = Color(0.32f, 0.35f, 0.45f, 1.0f)
        private val COL_SWITCH_OFF_BORDER = Color(0.392f, 0.455f, 0.545f, 1.0f) // #64748B (WCAG >= 3.3:1 on #18223D)
        private val COL_SWITCH_OFF_THUMB = Color(0.886f, 0.910f, 0.941f, 1.0f) // #E2E8F0 (WCAG >= 5.6:1 on #525973)
        private val COL_MUTED_ICON = Color(0.55f, 0.60f, 0.70f, 0.90f)

        private val COL_TEXT_PRIMARY = Color(0.973f, 0.980f, 0.988f, 1.0f) // #F8FAFC
        private val COL_TEXT_SECONDARY = Color(0.580f, 0.639f, 0.722f, 1.0f) // #94A3B8
        private val COL_TEXT_SECONDARY_DAY = Color(0.761f, 0.812f, 0.875f, 1.0f) // #C2CFDF (WCAG >= 7.5:1 on daytime HUD pills)
        private val COL_TEXT_ON_ACCENT = Color(0.04f, 0.06f, 0.12f, 1.0f)

        private val COL_ACCENT_PRIMARY = Color(0.133f, 0.827f, 0.933f, 1.0f) // #22D3EE
        private val COL_ACCENT_CYAN_BORDER = Color(0.133f, 0.827f, 0.933f, 0.72f)
        private val COL_ACCENT_BLUE = Color(0.55f, 0.70f, 1.0f, 1.0f)
        private val COL_ACCENT_WARN = Color(0.961f, 0.620f, 0.043f, 1.0f) // #F59E0B
        private val COL_ACCENT_DANGER = Color(0.984f, 0.443f, 0.522f, 1.0f) // #FB7185
        private val COL_ACCENT_SUCCESS = Color(0.204f, 0.827f, 0.600f, 1.0f) // #34D399
        private val COL_ACCENT_SUCCESS_STRONG = Color(0.204f, 0.827f, 0.600f, 0.95f)

        // Start-light gantry palette (high-contrast on both night neon and daytime Solar Sprint)
        private val COL_LIGHT_SHADOW = Color(0.015f, 0.025f, 0.055f, 1.0f)
        private val COL_LIGHT_HOUSING = Color(0.039f, 0.055f, 0.106f, 1.0f) // #0A0E1B
        private val COL_LIGHT_BEZEL_NIGHT = Color(0.361f, 0.467f, 0.675f, 1.0f) // #5C77AC
        private val COL_LIGHT_BEZEL_DAY = Color(0.886f, 0.910f, 0.941f, 1.0f) // #E2E8F0
        private val COL_LIGHT_SOCKET = Color(0.082f, 0.110f, 0.180f, 1.0f) // #151C2E
        private val COL_LIGHT_SOCKET_RING = Color(0.278f, 0.333f, 0.412f, 1.0f) // #475569
        private val COL_LIGHT_RED = Color(1.0f, 0.21f, 0.32f, 1.0f)
        private val COL_LIGHT_RED_CORE = Color(1.0f, 0.72f, 0.77f, 1.0f)
        private val COL_LIGHT_AMBER = Color(0.98f, 0.69f, 0.08f, 1.0f)
        private val COL_LIGHT_AMBER_CORE = Color(1.0f, 0.92f, 0.56f, 1.0f)
        private val COL_LIGHT_GREEN = Color(0.08f, 0.89f, 0.56f, 1.0f)
        private val COL_LIGHT_GREEN_CORE = Color(0.75f, 1.0f, 0.89f, 1.0f)
        private val COL_LIGHT_GLYPH = Color(0.039f, 0.055f, 0.106f, 1.0f)

        private val COL_BRAKE = Color(1.0f, 0.42f, 0.18f, 1.0f)
        private val COL_BRAKE_QUIET_BORDER = Color(0.78f, 0.44f, 0.30f, 1.0f)
        private val COL_BRAKE_ICON = Color(1.0f, 0.72f, 0.42f, 1.0f)
        private val COL_BRAKE_ICON_QUIET = Color(0.86f, 0.58f, 0.42f, 1.0f)
        private val COL_NITRO_BOOST = Color(1.0f, 0.18f, 0.64f, 1.0f)
        private val COL_NITRO_ICON = Color(1.0f, 0.44f, 0.82f, 1.0f)
        private val COL_NITRO_ICON_LOW = Color(0.78f, 0.50f, 0.68f, 1.0f)
        private val COL_NITRO_FILL_ACTIVE = Color(1.0f, 0.56f, 0.88f, 1.0f)
        private val COL_NITRO_FILL_LOW = Color(0.48f, 0.57f, 0.68f, 1.0f)
        private val COL_SUN = Color(1.0f, 0.88f, 0.30f, 1.0f)
        private val COL_MOON = Color(0.84f, 0.92f, 1.0f, 1.0f)

        private val COL_BANNER_GREEN_BG = Color(0.03f, 0.24f, 0.15f, 0.90f)
        private val COL_BANNER_GREEN_BG_DAY = Color(0.02f, 0.18f, 0.11f, 0.95f)
        private val COL_BANNER_CYAN_BG = Color(0.04f, 0.14f, 0.28f, 0.90f)
        private val COL_BANNER_CYAN_BG_DAY = Color(0.03f, 0.11f, 0.22f, 0.95f)
        private val COL_PRIMARY_CTA_BG = Color(0.07f, 0.34f, 0.26f, 0.98f)
        private val COL_DANGER_CTA_BG = Color(0.42f, 0.11f, 0.17f, 0.98f)
        private val COL_DANGER_SUBTLE_BG = Color(0.24f, 0.08f, 0.12f, 0.92f)
        private val COL_DANGER_TEXT = Color(0.992f, 0.643f, 0.686f, 1.0f) // #FDA4AF (WCAG >= 6:1 on dark card)
        private val COL_SCRIM_STRONG = Color(0.027f, 0.043f, 0.086f, 0.88f)
        private val COL_TRACK_LOCKED_BG = Color(0.055f, 0.075f, 0.135f, 0.92f)
        private val COL_MINIMAP_BG = Color(0.039f, 0.055f, 0.110f, 0.96f)
        private val COL_MINIMAP_GLOW = Color(0.133f, 0.827f, 0.933f, 0.22f)
        private val COL_MINIMAP_GLOW_LOCKED = Color(0.38f, 0.44f, 0.55f, 0.16f)
        private val COL_TOD_DAY_BG = Color(0.30f, 0.20f, 0.05f, 0.92f)
        private val COL_TOD_DAWN_BG = Color(0.24f, 0.14f, 0.26f, 0.92f)
        private val COL_TOD_NIGHT_BG = Color(0.08f, 0.14f, 0.30f, 0.92f)
        private val COL_ACCENT_DAWN = Color(0.95f, 0.66f, 0.84f, 1.0f)
        private val COL_SWATCH_CYBER_0 = Color(0.07f, 0.09f, 0.22f, 1f)
        private val COL_SWATCH_CYBER_1 = Color(0.13f, 0.83f, 0.93f, 1f)
        private val COL_SWATCH_CYBER_2 = Color(1.00f, 0.18f, 0.64f, 1f)
        private val COL_SWATCH_TOKYO_0 = Color(0.05f, 0.13f, 0.22f, 1f)
        private val COL_SWATCH_TOKYO_1 = Color(0.22f, 0.88f, 1.00f, 1f)
        private val COL_SWATCH_TOKYO_2 = Color(0.20f, 0.83f, 0.60f, 1f)
        private val COL_SWATCH_AMBER_0 = Color(0.26f, 0.46f, 0.82f, 1f)
        private val COL_SWATCH_AMBER_1 = Color(0.98f, 0.72f, 0.24f, 1f)
        private val COL_SWATCH_AMBER_2 = Color(0.96f, 0.46f, 0.20f, 1f)
        private val COL_SWATCH_NOIR_0 = Color(0.12f, 0.14f, 0.18f, 1f)
        private val COL_SWATCH_NOIR_1 = Color(0.58f, 0.64f, 0.72f, 1f)
        private val COL_SWATCH_NOIR_2 = Color(0.90f, 0.94f, 0.98f, 1f)
        private val COL_SWATCH_EMERALD_0 = Color(0.03f, 0.18f, 0.14f, 1f)
        private val COL_SWATCH_EMERALD_1 = Color(0.10f, 0.86f, 0.62f, 1f)
        private val COL_SWATCH_EMERALD_2 = Color(0.45f, 0.98f, 0.84f, 1f)
        private val COL_SWATCH_CHROME_0 = Color(0.24f, 0.22f, 0.34f, 1f)
        private val COL_SWATCH_CHROME_1 = Color(0.76f, 0.80f, 0.90f, 1f)
        private val COL_SWATCH_CHROME_2 = Color(0.94f, 0.72f, 0.88f, 1f)
        private val COL_INSPECTOR_ON_BG = Color(0.06f, 0.24f, 0.34f, 0.94f)
        private val COL_LUT_BG = Color(0.16f, 0.09f, 0.28f, 0.92f)
        private val COL_LUT_BORDER = Color(0.82f, 0.45f, 0.92f, 0.75f)
        private val COL_LUT_TEXT = Color(1.0f, 0.72f, 0.92f, 1.0f)
        private val COL_NEW_BEST_BG = Color(0.28f, 0.19f, 0.04f, 0.96f)

        private val COL_MEDAL_APEX_FILL = Color(0.05f, 0.34f, 0.46f, 1.0f)
        private val COL_MEDAL_GOLD_FILL = Color(0.48f, 0.34f, 0.05f, 1.0f)
        private val COL_MEDAL_SILVER_FILL = Color(0.32f, 0.36f, 0.44f, 1.0f)
        private val COL_MEDAL_SILVER_RIM = Color(0.82f, 0.86f, 0.94f, 1.0f)
        private val COL_MEDAL_BRONZE_FILL = Color(0.36f, 0.20f, 0.09f, 1.0f)
        private val COL_MEDAL_BRONZE_RIM = Color(0.88f, 0.56f, 0.32f, 1.0f)

        private val RADIO_COLORS = arrayOf(
            Color(1.0f, 0.28f, 0.76f, 1.0f), // SYNTHWAVE_DRIVE
            Color(0.22f, 0.88f, 1.0f, 1.0f), // TOKYO_RAIN
            Color(1.0f, 0.64f, 0.20f, 1.0f), // TURBO_PULSE
            Color(0.72f, 0.44f, 1.0f, 1.0f), // MIDNIGHT_BASS
            Color(0.52f, 0.58f, 0.70f, 1.0f), // OFF
        )

        private val DIGIT_STRINGS = arrayOf("0", "1", "2", "3", "4", "5", "6", "7", "8", "9")
        private val RADIO_LABELS = RadioStation.entries.map { it.label.uppercase() }.toTypedArray()
        private val RADIO_SHORT_LABELS = RadioStation.entries.map { it.shortLabel }.toTypedArray()
        private val COLOR_OVERRIDE_LABELS = ColorGradeOverride.entries.map { it.shortLabel }.toTypedArray()
        private val GRADE_LABELS = arrayOf(
            "Cyber Dusk",
            "Tokyo Rain",
            "Amber Horizon",
            "Noir Chrome",
            "Emerald Midnight",
            "Chrome Dawn",
        )
        private val GARAGE_CAT_LABELS = arrayOf("PAINT", "GLOW", "RIM", "LUT")
        private val CAMERA_LABELS = arrayOf("CHASE", "BUMPER", "ORBIT")
        private val LEVEL_UPPER = Levels.all.map { it.name.uppercase() }.toTypedArray()
        private val PILLAR_LABELS = arrayOf(
            "1. Instancing",
            "2. PBR Textures",
            "3. Planar Refl",
            "4. Emissive Bloom",
            "5. Volumetric",
            "6. Color Grading",
        )

        // Constant UI copy strings (zero per-frame allocations)
        private const val LABEL_KMH = "KM/H"
        private const val LABEL_GO = "GO!"
        private const val LABEL_PIPELINE_TITLE = "6-PILLAR 3D PIPELINE"
        private const val LABEL_ON = "ON"
        private const val LABEL_OFF = "OFF"
        private const val LABEL_PAUSED = "PAUSED"
        private const val LABEL_RESUME = "RESUME"
        private const val LABEL_RESTART = "RESTART"
        private const val LABEL_SETTINGS = "SETTINGS"
        private const val LABEL_TRACKS = "TRACKS"
        private const val LABEL_HOME = "HOME"
        private const val LABEL_LEVEL_CLEAR = "LEVEL CLEAR!"
        private const val LABEL_ALL_CLEAR = "ALL CLEAR!"
        private const val LABEL_TIME_UP = "TIME UP"
        private const val LABEL_NEW_BEST = "NEW BEST!"
        private const val LABEL_FINISH_TIME = "FINISH TIME"
        private const val LABEL_BEST_LAP = "BEST LAP"
        private const val LABEL_TIME_BONUS = "TIME BONUS"
        private const val LABEL_CLEAN_BONUS = "CLEAN LAP BONUS"
        private const val LABEL_NEAR_MISSES = "NEAR MISSES"
        private const val LABEL_TOTAL_SCORE = "TOTAL SCORE"
        private const val LABEL_NEXT = "NEXT"
        private const val LABEL_RETRY_BRONZE = "RETRY FOR BRONZE"
        private const val LABEL_PLAY_AGAIN = "PLAY AGAIN"
        private const val LABEL_RETRY = "RETRY"
        private const val LABEL_CHECKPOINTS = "CHECKPOINTS"
        private const val LABEL_DISTANCE = "DISTANCE"
        private const val LABEL_TIME_UP_TIP = "Drift corners and hit boost pads to extend time"
        private const val LABEL_HELP_CONTROLS = "HELP / CONTROLS"
        private const val LABEL_NEON_APEX = "NEON APEX"
        private const val LABEL_SUBTITLE = "ARCADE HIGHWAY RACER"
        private const val LABEL_STUDIO_PRESENTS = "HAPPY PUPPY APPS PRESENTS"
        private const val LABEL_TAP_TO_SKIP = "TAP TO SKIP"
        private const val LABEL_MODE_TOUR = "TOUR"
        private const val LABEL_MODE_SHOWCASE = "SHOWCASE"
        private const val LABEL_PLAY = "PLAY"
        private const val LABEL_BACK = "BACK"
        private const val LABEL_GARAGE = "GARAGE"
        private const val LABEL_ABOUT = "ABOUT"
        private const val LABEL_BACK_HINT = "TAP BACK TO RETURN"

        // Settings Screen labels (zero emojis, zero em dashes)
        private const val LABEL_HELP_SHORT = "HELP"
        private const val SEC_AUDIO = "AUDIO"
        private const val SEC_CONTROLS = "CONTROLS"
        private const val SEC_GRAPHICS = "GRAPHICS & COMFORT"
        private const val SEC_DATA = "DATA"
        private const val ROW_MASTER_MUTE = "Master Mute"
        private const val ROW_MUSIC_VOL = "Music / Radio"
        private const val ROW_SFX_VOL = "SFX / Engine"
        private const val ROW_DEFAULT_RADIO = "Default Radio"
        private const val ROW_CONTROL_LAYOUT = "Control Layout"
        private const val ROW_STEER_SENS = "Steer Sensitivity"
        private const val ROW_SWAP_CONTROLS = "Swap Left / Right"
        private const val ROW_HAPTICS = "Haptics"
        private const val ROW_QUALITY_TIER = "Quality Tier"
        private const val ROW_COLOR_GRADE = "Color Grade"
        private const val ROW_REDUCED_MOTION = "Reduced Motion"
        private const val ROW_REDUCED_SHAKE = "Reduced Shake"
        private const val ROW_REDUCED_CA = "Reduced Chromatic"
        private const val ROW_SHOW_TELEMETRY = "Show FPS / Telemetry"
        private const val ROW_SHOW_INSPECTOR = "Pipeline Inspector"
        private const val ROW_RESET_PROGRESS = "Reset Progress & Best Times"
        private const val LABEL_RESET_TITLE = "RESET PROGRESS?"
        private const val LABEL_RESET_BODY_1 = "Clear all best times, medals, and track unlocks."
        private const val LABEL_RESET_BODY_2 = "This action cannot be undone."
        private const val LABEL_CANCEL = "CANCEL"
        private const val LABEL_RESET_ALL = "RESET ALL"
        private const val LABEL_PROGRESS_RESET_DONE = "Progress and best times cleared."

        // About Screen labels (zero emojis, zero em dashes)
        private const val LABEL_ABOUT_TITLE = "Neon Apex"
        private const val LABEL_ABOUT_TAGLINE = "Rain-slicked 3D arcade highway racing"
        private const val LABEL_TRUST_PILL = "Offline - Ad-free - No data collected"
        private const val LABEL_PRIVACY_POLICY = "Privacy Policy"
        private const val LABEL_LICENSE_CREDITS = "License & Credits"
        private const val LABEL_RATE_PLAY = "Rate on Google Play"
        private const val LABEL_COLOPHON = "Happy Puppy Apps"
        private const val LABEL_LICENSE_TITLE = "LICENSE & CREDITS"
        private const val LABEL_CLOSE = "CLOSE"
        private const val LIC_LINE_1 = "MIT License - Happy Puppy Apps"
        private const val LIC_LINE_2 = "Copyright (c) 2026 guyguy2"
        private const val LIC_LINE_3 = "Offline-first, zero ads, zero tracking, zero INTERNET."
        private const val LIC_LINE_4 = "Engine & Graphics"
        private const val LIC_LINE_5 = "LibGDX 1.14.2 (Apache 2.0) + Custom GLES 3.0 shaders."
        private const val LIC_LINE_6 = "Procedural PBR textures, meshes, and 3D LUT color grading."
        private const val LIC_LINE_7 = "Audio Synthesis"
        private const val LIC_LINE_8 = "Zero-asset Kotlin PCM synthwave radio and engine synth."
        private const val LIC_LINE_9 = "All sound effects generated procedurally at 22050 Hz."

        // Track Select labels
        private const val LABEL_TRACK_SELECT = "TRACK SELECT"
        private const val LABEL_DAY = "DAY"
        private const val LABEL_DAWN = "DAWN"
        private const val LABEL_NIGHT = "NIGHT"
        private const val LABEL_RACE = "RACE"
        private const val LABEL_LOCKED = "LOCKED"
        private const val LABEL_NO_MEDAL = "UNCLAIMED"
        private const val LABEL_BEST_TIME_SHORT = "BEST TIME"
        private const val LABEL_BEST_SCORE_SHORT = "BEST SCORE"
        private const val LABEL_TT_BEST = "TT BEST"
        private const val LABEL_GHOST_SHORT = "GHOST"
        private const val LABEL_GHOST_READY = "GHOST READY"
        private const val LABEL_NO_GHOST = "NO GHOST YET"
        private const val LABEL_NONE = "NONE"
        private const val LABEL_GHOST_SAVED = "GHOST SAVED"
        private const val LABEL_TIME_TRIAL = "TIME TRIAL"
        private const val LABEL_TIME_TRIAL_CLEAR = "RUN COMPLETE!"
        private const val LABEL_RACE_GHOST = "RACE GHOST"
        private const val LABEL_ENDLESS_BADGE = "SURVIVAL RUN"
        private const val LABEL_ENDLESS_OVER = "RUN OVER"
        private const val LABEL_ENDLESS_TIP = "Chain checkpoints as tiers escalate every 1500m"
        private const val LABEL_TIER_REACHED = "TIER REACHED"
        private const val LABEL_BEST_DIST = "BEST DIST"
        private const val LABEL_GARAGE_SUB = "ZERO IAP - EARN BY DRIVING"
        private const val LABEL_EQUIP = "EQUIP"
        private const val LABEL_EQUIPPED = "EQUIPPED"
        private const val LABEL_UNLOCKED = "UNLOCKED"
        private const val LABEL_APPLY_LUT = "APPLY LUT"
        private const val LABEL_LUT_APPLIED = "LUT APPLIED"

        private const val TIP_STEER = "EDGE STEER L/R"
        private const val TIP_DRIFT = "DRIFT = NITRO"
        private const val TIP_BOOST = "TAP NITRO"
        private const val TIP_CHECKPOINT = "GATES +TIME"
    }
}
