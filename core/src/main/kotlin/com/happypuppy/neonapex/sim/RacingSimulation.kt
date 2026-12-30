package com.happypuppy.neonapex.sim

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sign

data class ControlInput(
    val steer: Float = 0f,     // -1f left .. +1f right
    val boost: Boolean = false,
    val brake: Boolean = false,
)

data class BoostPad(
    val distance: Float,
    val lateral: Float,
    var cooldown: Float = 0f,
)

data class RivalCar(
    val id: Int,
    var distance: Float,
    var lateral: Float,
    var targetLateral: Float,
    val baseSpeed: Float,
    val bodyR: Float,
    val bodyG: Float,
    val bodyB: Float,
    val neonR: Float,
    val neonG: Float,
    val neonB: Float,
    var laneTimer: Float,
    var visualYawRad: Float = 0f,
    var pendingLaneDir: Int = 0,
    var telegraphTimer: Float = 0f,
    var pendingTargetLateral: Float = targetLateral,
    var nearMissCooldown: Float = 0f,
    var active: Boolean = true,
) {
    val isTelegraphing: Boolean
        get() = active && telegraphTimer > 0f && pendingLaneDir != 0
}

class RacingSimulation(
    val level: LevelDefinition = Levels.all.first(),
    val track: TrackSpline = TrackSpline(level.controlPoints),
    val gameMode: GameMode = GameMode.ARCADE_TOUR,
) {
    constructor(track: TrackSpline) : this(
        level = Levels.all.first(),
        track = track,
        gameMode = GameMode.ARCADE_TOUR,
    )

    var elapsedTime: Float = 0f
        private set
    var playerDistance: Float = 24f
        private set
    var totalDistance: Float = 0f
        private set
    var playerLateral: Float = 0f
        private set
    var lateralVelocity: Float = 0f
        private set
    var speed: Float = Tuning.BASE_CRUISE_SPEED
        private set
    var nitro: Float = Tuning.NITRO_START
        private set
    var isBoosting: Boolean = false
        private set
    var isBraking: Boolean = false
        private set
    var isDrifting: Boolean = false
        private set
    var padBoostTimer: Float = 0f
        private set
    var collisionCooldown: Float = 0f
        private set
    var recoveryInvulnTimer: Float = 0f
        private set
    val isInvulnerable: Boolean
        get() = recoveryInvulnTimer > 0f
    var isScrapingGuardrail: Boolean = false
        private set
    var guardrailScrapeSide: Int = 0
        private set
    var visualSlipYawDeg: Float = 0f
        private set
    var visualRollDeg: Float = 0f
        private set
    var lap: Int = 1
        private set
    var lapTime: Float = 0f
        private set
    var bestLapTime: Float = 0f
        private set
    var lapCollisions: Int = 0
        private set
    var totalCollisions: Int = 0
        private set
    var cleanLaps: Int = 0
        private set
    var totalCleanLapBonus: Int = 0
        private set

    // 3-2-1-GO launch boost state
    var launchOutcome: LaunchOutcome = LaunchOutcome.NONE
        private set
    var launchWindowRemaining: Float = 0f
        private set
    var wheelSpinTimer: Float = 0f
        private set
    var perfectLaunchCount: Int = 0
        private set

    // Near-miss & combo multiplier state
    var comboMultiplier: Int = 1
        private set
    var comboTimer: Float = 0f
        private set
    var comboCount: Int = 0
        private set
    var nearMissCount: Int = 0
        private set
    var bestComboMultiplier: Int = 1
        private set
    val comboDecayFraction: Float
        get() = (comboTimer / Tuning.COMBO_DECAY_SEC).coerceIn(0f, 1f)

    // Slipstream / drafting state
    var draftCharge: Float = 0f
        private set
    var isSlipstreaming: Boolean = false
        private set
    var draftTargetRivalId: Int = -1
        private set

    // Floating popup snapshot (zero-allocation read for HUD)
    var lastPopupText: String = ""
        private set
    var lastPopupKind: PopupKind? = null
        private set
    var lastPopupTimer: Float = 0f
        private set

    // Endless Highway state
    var endlessTier: Int = 1
        private set
    var endlessRivalSpeedMult: Float = 1.0f
        private set
    var activeRivalCount: Int = if (gameMode == GameMode.TIME_TRIAL) 0 else if (gameMode == GameMode.ENDLESS) EndlessRules.BASE_ACTIVE_RIVALS else level.rivalCount
        private set
    var currentCheckpointBonusSec: Float = if (gameMode == GameMode.ENDLESS) EndlessRules.BASE_CHECKPOINT_BONUS_SEC else level.checkpointBonusSec
        private set
    var endlessDayFactor: Float = level.defaultDayFactor
        private set
    var endlessLightingLabel: String = level.timeOfDay.badgeLabel
        private set

    // Time Trial & Ghost Car state (zero-allocation playback)
    val ghostRecorder = GhostRecorder()
    val ghostPlayer = GhostPlayer()
    val ghostPose = GhostPose()
    var ghostSplitDeltaSec: Float? = null
        private set
    var completedGhostReplay: GhostReplay? = null
        private set

    var phase: GamePhase = GamePhase.PLAYING
        private set
    var countdownRemaining: Float = 0f
        private set
    var fixedSubstepsLastFrame: Int = 0
        private set
    var timeRemaining: Float = if (gameMode == GameMode.ENDLESS) EndlessRules.INITIAL_TIME_SEC else level.initialTimeSec
        private set
    var score: Int = 0
        private set
    var checkpointsHit: Int = 0
        private set
    var lastBonusSec: Float = 0f
        private set
    var lastBonusTimer: Float = 0f
        private set
    var bannerText: String = ""
        private set
    var bannerTimer: Float = 0f
        private set

    val checkpointGates: List<CheckpointGate>
    val boostPads: List<BoostPad>
    val rivals: List<RivalCar>

    private val eventQueue = ArrayList<GameEvent>()
    private var scoreDistanceAccum: Float = 0f
    private var lastLowTimeSecond: Int = Int.MAX_VALUE
    private var lastCountdownBeat: Int = Int.MAX_VALUE
    private var accumulator: Float = 0f
    private var pausedFrom: GamePhase? = null
    private var countdownBoostWasHeld: Boolean = false
    private var countdownBoostPressStartRemaining: Float = -1f
    private var perfectLaunchArmed: Boolean = false
    private var launchResolved: Boolean = true
    private var prevPlayBoostHeld: Boolean = false
    private var guardrailScrapeCooldown: Float = 0f

    private val laneCenters = floatArrayOf(-5.6f, -1.9f, 1.9f, 5.6f)

    private val rivalPalette = arrayOf(
        floatArrayOf(0.88f, 0.14f, 0.24f, 1.0f, 0.25f, 0.55f),
        floatArrayOf(0.12f, 0.72f, 0.92f, 0.0f, 0.95f, 1.0f),
        floatArrayOf(0.95f, 0.62f, 0.10f, 1.0f, 0.72f, 0.15f),
        floatArrayOf(0.55f, 0.18f, 0.92f, 0.85f, 0.25f, 1.0f),
        floatArrayOf(0.16f, 0.88f, 0.54f, 0.15f, 1.0f, 0.68f),
        floatArrayOf(0.86f, 0.88f, 0.94f, 0.35f, 0.85f, 1.0f),
        floatArrayOf(0.94f, 0.28f, 0.58f, 1.0f, 0.18f, 0.78f),
        floatArrayOf(0.18f, 0.36f, 0.95f, 0.25f, 0.72f, 1.0f),
    )

    init {
        val len = track.totalLength

        val gates = ArrayList<CheckpointGate>(level.checkpointCount)
        for (i in 0 until level.checkpointCount) {
            val d = ((i + 1).toFloat() / (level.checkpointCount + 1)) * len
            gates.add(CheckpointGate(index = i, distance = d, activeLap = 1))
        }
        checkpointGates = gates

        val pads = ArrayList<BoostPad>(level.boostPadCount)
        for (i in 0 until level.boostPadCount) {
            val d = ((i + 0.5f) / level.boostPadCount) * len
            val lane = laneCenters[(i * 3 + 1) % laneCenters.size]
            pads.add(BoostPad(distance = d, lateral = lane))
        }
        boostPads = pads

        val initialRivalPoolSize = when (gameMode) {
            GameMode.TIME_TRIAL -> 0
            GameMode.ENDLESS -> EndlessRules.MAX_ENDLESS_RIVALS
            GameMode.ARCADE_TOUR, GameMode.PIPELINE_SHOWCASE -> level.rivalCount
        }
        val cars = ArrayList<RivalCar>(initialRivalPoolSize)
        for (i in 0 until initialRivalPoolSize) {
            val d = (85f + i * (len / initialRivalPoolSize)) % len
            val lane = laneCenters[i % laneCenters.size]
            val p = rivalPalette[i % rivalPalette.size]
            val spd = (Tuning.RIVAL_MIN_SPEED +
                (Tuning.RIVAL_MAX_SPEED - Tuning.RIVAL_MIN_SPEED) * ((i * 5 % 7) / 6f)) *
                level.rivalSpeedScale
            val isActive = gameMode != GameMode.ENDLESS || i < EndlessRules.BASE_ACTIVE_RIVALS
            cars.add(
                RivalCar(
                    id = i,
                    distance = d,
                    lateral = lane,
                    targetLateral = lane,
                    baseSpeed = spd,
                    bodyR = p[0],
                    bodyG = p[1],
                    bodyB = p[2],
                    neonR = p[3],
                    neonG = p[4],
                    neonB = p[5],
                    laneTimer = 2.5f + (i % 4) * 1.4f,
                    active = isActive,
                )
            )
        }
        rivals = cars
    }

    fun setGhostReplay(replay: GhostReplay?) {
        ghostPlayer.setReplay(replay)
        ghostPose.clear()
        ghostSplitDeltaSec = null
    }

    fun drainEvents(): List<GameEvent> {
        if (eventQueue.isEmpty()) return emptyList()
        val snapshot = ArrayList(eventQueue)
        eventQueue.clear()
        return snapshot
    }

    fun levelNumber(): Int = level.index + 1

    fun hasNextLevel(): Boolean = level.index + 1 < Levels.all.size

    fun reset(newScore: Int = 0) {
        val len = track.totalLength
        elapsedTime = 0f
        playerDistance = 24f
        totalDistance = 0f
        playerLateral = 0f
        lateralVelocity = 0f
        speed = Tuning.BASE_CRUISE_SPEED
        nitro = Tuning.NITRO_START
        isBoosting = false
        isBraking = false
        isDrifting = false
        padBoostTimer = 0f
        collisionCooldown = 0f
        recoveryInvulnTimer = 0f
        isScrapingGuardrail = false
        guardrailScrapeSide = 0
        guardrailScrapeCooldown = 0f
        visualSlipYawDeg = 0f
        visualRollDeg = 0f
        lap = 1
        lapTime = 0f
        bestLapTime = 0f
        lapCollisions = 0
        totalCollisions = 0
        cleanLaps = 0
        totalCleanLapBonus = 0

        launchOutcome = LaunchOutcome.NONE
        launchWindowRemaining = 0f
        wheelSpinTimer = 0f
        perfectLaunchCount = 0
        countdownBoostWasHeld = false
        countdownBoostPressStartRemaining = -1f
        perfectLaunchArmed = false
        launchResolved = true
        prevPlayBoostHeld = false

        comboMultiplier = 1
        comboTimer = 0f
        comboCount = 0
        nearMissCount = 0
        bestComboMultiplier = 1

        draftCharge = 0f
        isSlipstreaming = false
        draftTargetRivalId = -1

        lastPopupText = ""
        lastPopupKind = null
        lastPopupTimer = 0f

        endlessTier = 1
        endlessRivalSpeedMult = 1.0f
        activeRivalCount = when (gameMode) {
            GameMode.TIME_TRIAL -> 0
            GameMode.ENDLESS -> EndlessRules.BASE_ACTIVE_RIVALS
            GameMode.ARCADE_TOUR, GameMode.PIPELINE_SHOWCASE -> rivals.size
        }
        currentCheckpointBonusSec = if (gameMode == GameMode.ENDLESS) {
            EndlessRules.BASE_CHECKPOINT_BONUS_SEC
        } else {
            level.checkpointBonusSec
        }
        if (gameMode == GameMode.ENDLESS) {
            val lState = EndlessRules.lightingStateForTime(0f)
            endlessDayFactor = lState.dayFactor
            endlessLightingLabel = lState.phaseLabel
        } else {
            endlessDayFactor = level.defaultDayFactor
            endlessLightingLabel = level.timeOfDay.badgeLabel
        }

        ghostPose.clear()
        ghostPlayer.resetSplitCursor()
        ghostSplitDeltaSec = null
        completedGhostReplay = null
        if (gameMode == GameMode.TIME_TRIAL) {
            ghostRecorder.start(
                trackId = level.id,
                initialDistance = playerDistance,
                initialLateral = playerLateral,
                initialYawDeg = visualSlipYawDeg,
                initialBoosting = isBoosting,
                initialTotalDistance = totalDistance,
            )
        } else {
            ghostRecorder.cancel()
        }

        phase = GamePhase.PLAYING
        countdownRemaining = 0f
        fixedSubstepsLastFrame = 0
        accumulator = 0f
        pausedFrom = null
        timeRemaining = if (gameMode == GameMode.ENDLESS) EndlessRules.INITIAL_TIME_SEC else level.initialTimeSec
        score = newScore
        scoreDistanceAccum = 0f
        checkpointsHit = 0
        lastBonusSec = 0f
        lastBonusTimer = 0f
        bannerText = ""
        bannerTimer = 0f
        lastLowTimeSecond = Int.MAX_VALUE
        lastCountdownBeat = Int.MAX_VALUE
        eventQueue.clear()

        for (gate in checkpointGates) {
            gate.activeLap = 1
        }
        for (pad in boostPads) {
            pad.cooldown = 0f
        }
        val poolCount = rivals.size.coerceAtLeast(1)
        for (rival in rivals) {
            val i = rival.id
            val lane = laneCenters[i % laneCenters.size]
            rival.distance = (85f + i * (len / poolCount)) % len
            rival.lateral = lane
            rival.targetLateral = lane
            rival.pendingTargetLateral = lane
            rival.pendingLaneDir = 0
            rival.telegraphTimer = 0f
            rival.nearMissCooldown = 0f
            rival.laneTimer = 2.5f + (i % 4) * 1.4f
            rival.visualYawRad = 0f
            rival.active = gameMode != GameMode.ENDLESS || i < EndlessRules.BASE_ACTIVE_RIVALS
        }
    }

    fun startCountdown(newScore: Int = 0) {
        reset(newScore)
        phase = GamePhase.COUNTDOWN
        countdownRemaining = Tuning.COUNTDOWN_DURATION_SEC
        lastCountdownBeat = 3
        launchResolved = false
        launchOutcome = LaunchOutcome.NONE
        bannerText = "3"
        bannerTimer = Tuning.COUNTDOWN_LIGHT_SEC
        eventQueue.add(GameEvent.CountdownTick(3))
    }

    fun pause() {
        if (phase == GamePhase.PLAYING || phase == GamePhase.COUNTDOWN) {
            pausedFrom = phase
            phase = GamePhase.PAUSED
        }
    }

    fun resumeFromPause(target: GamePhase? = null) {
        if (phase != GamePhase.PAUSED) return
        val resolved = target ?: pausedFrom ?: GamePhase.PLAYING
        if (resolved == GamePhase.PLAYING || resolved == GamePhase.COUNTDOWN) {
            phase = resolved
            pausedFrom = null
        }
    }

    fun setPhase(newPhase: GamePhase) {
        if (newPhase == GamePhase.PAUSED) {
            pause()
            return
        }
        phase = newPhase
        if (newPhase != GamePhase.PLAYING && newPhase != GamePhase.COUNTDOWN) {
            accumulator = 0f
            pausedFrom = null
        }
    }

    fun step(
        rawDt: Float,
        input: ControlInput,
        autopilot: Boolean = false,
        steerSensitivity: Float = 1f,
    ) {
        if (phase != GamePhase.PLAYING &&
            phase != GamePhase.COUNTDOWN &&
            phase != GamePhase.LEVEL_CLEAR &&
            phase != GamePhase.TIME_UP
        ) {
            fixedSubstepsLastFrame = 0
            return
        }
        if (rawDt.isNaN() || rawDt <= 0f) {
            fixedSubstepsLastFrame = 0
            return
        }

        val clampedDt = rawDt.coerceIn(0f, MAX_FRAME_DT)
        val clampedSens = steerSensitivity.coerceIn(0.5f, 1.6f)
        accumulator += clampedDt

        var substeps = 0
        while (accumulator + STEP_EPS >= FIXED_STEP && substeps < MAX_SUBSTEPS) {
            accumulator = (accumulator - FIXED_STEP).coerceAtLeast(0f)
            val stepInput = GameStateMachine.isolateDrivingInput(phase, input)
            val launchBoostHeld = phase == GamePhase.COUNTDOWN && input.boost
            fixedStep(FIXED_STEP, stepInput, autopilot, launchBoostHeld, clampedSens)
            substeps++
            if (phase == GamePhase.PAUSED) {
                break
            }
            if (phase != GamePhase.PLAYING && phase != GamePhase.COUNTDOWN) {
                accumulator = 0f
                break
            }
        }
        if (substeps == MAX_SUBSTEPS && accumulator + STEP_EPS >= FIXED_STEP) {
            accumulator %= FIXED_STEP
        }
        fixedSubstepsLastFrame = substeps
    }

    /**
     * Drives the live 3D attract-mode Title screen on autopilot.
     * Runs only in [GamePhase.TITLE], ignores player input, never expires the timer,
     * never emits race-end events, and never modifies score/lap/phase.
     */
    fun stepAttractMode(rawDt: Float) {
        if (phase != GamePhase.TITLE) {
            fixedSubstepsLastFrame = 0
            return
        }
        if (rawDt.isNaN() || rawDt <= 0f) {
            fixedSubstepsLastFrame = 0
            return
        }

        val clampedDt = rawDt.coerceIn(0f, MAX_FRAME_DT)
        accumulator += clampedDt

        var substeps = 0
        while (accumulator + STEP_EPS >= FIXED_STEP && substeps < MAX_SUBSTEPS) {
            accumulator = (accumulator - FIXED_STEP).coerceAtLeast(0f)
            fixedAttractStep(FIXED_STEP)
            substeps++
        }
        if (substeps == MAX_SUBSTEPS && accumulator + STEP_EPS >= FIXED_STEP) {
            accumulator %= FIXED_STEP
        }
        fixedSubstepsLastFrame = substeps
    }

    private fun fixedAttractStep(dt: Float) {
        elapsedTime += dt
        if (padBoostTimer > 0f) padBoostTimer = (padBoostTimer - dt).coerceAtLeast(0f)

        val autoInput = computeAutopilotInput()
        val steerInput = autoInput.steer.coerceIn(-1f, 1f)
        val wantsBoost = autoInput.boost && nitro > 1f
        isBraking = false
        isBoosting = wantsBoost || padBoostTimer > 0f

        val trackSample = track.sample(playerDistance)
        val targetMax = if (isBoosting) Tuning.MAX_BOOST_SPEED * 0.86f else Tuning.MAX_NORMAL_SPEED * 0.94f
        if (speed < targetMax) {
            val rate = if (isBoosting) Tuning.BOOST_ACCEL_RATE * 0.8f else Tuning.ACCEL_RATE
            speed = (speed + rate * dt).coerceAtMost(targetMax)
        } else {
            speed = (speed - Tuning.COAST_DECEL_RATE * dt).coerceAtLeast(targetMax)
        }

        if (wantsBoost) {
            nitro = (nitro - Tuning.NITRO_DRAIN_PER_SEC * dt).coerceAtLeast(0f)
        } else {
            val driftBonus = if (isDrifting) Tuning.NITRO_DRIFT_BONUS_PER_SEC else 0f
            nitro = (nitro + (Tuning.NITRO_REGEN_PER_SEC + driftBonus) * dt).coerceAtMost(Tuning.NITRO_MAX)
        }

        isDrifting = abs(steerInput) > 0.45f && speed > 44f && abs(trackSample.curvature) > 0.0028f
        val driftScale = if (isDrifting) Tuning.DRIFT_STEER_MULTIPLIER else 1f
        val centrifugal = -trackSample.curvature * speed * speed * Tuning.CENTRIFUGAL_FORCE
        lateralVelocity += (steerInput * Tuning.STEER_ACCEL * driftScale + centrifugal) * dt
        lateralVelocity -= lateralVelocity * Tuning.STEER_DAMPING * dt
        lateralVelocity = lateralVelocity.coerceIn(-Tuning.STEER_MAX_LATERAL_SPEED, Tuning.STEER_MAX_LATERAL_SPEED)

        playerLateral = (playerLateral + lateralVelocity * dt)
            .coerceIn(-Tuning.PLAYER_MAX_LATERAL * 0.9f, Tuning.PLAYER_MAX_LATERAL * 0.9f)

        val targetYaw = (lateralVelocity / Tuning.STEER_MAX_LATERAL_SPEED) * Tuning.MAX_VISUAL_YAW_DEG *
            (if (isDrifting) 1.25f else 1f)
        val targetRoll = -(lateralVelocity / Tuning.STEER_MAX_LATERAL_SPEED) * Tuning.MAX_VISUAL_ROLL_DEG
        val blend = (10f * dt).coerceAtMost(1f)
        visualSlipYawDeg += (targetYaw - visualSlipYawDeg) * blend
        visualRollDeg += (targetRoll - visualRollDeg) * blend

        playerDistance = track.wrapDistance(playerDistance + speed * dt)

        for (pad in boostPads) {
            if (pad.cooldown > 0f) pad.cooldown = (pad.cooldown - dt).coerceAtLeast(0f)
            val dDiff = signedTrackDelta(pad.distance, playerDistance)
            if (pad.cooldown <= 0f && abs(dDiff) < 3.6f && abs(pad.lateral - playerLateral) < 2.2f) {
                pad.cooldown = 3.0f
                padBoostTimer = Tuning.BOOST_PAD_DURATION
                nitro = (nitro + Tuning.BOOST_PAD_NITRO_GAIN).coerceAtMost(Tuning.NITRO_MAX)
            }
        }

        for (rival in rivals) {
            rival.distance = track.wrapDistance(rival.distance + rival.baseSpeed * dt)
            rival.laneTimer -= dt
            if (rival.laneTimer <= 0f) {
                val candidate = selectNextRivalLane(rival.targetLateral, rival.id)
                rival.targetLateral = candidate
                rival.laneTimer = 3.6f + (rival.id % 5) * 0.9f
            }
            val latDelta = rival.targetLateral - rival.lateral
            val latStep = latDelta.coerceIn(
                -Tuning.RIVAL_LANE_CHANGE_SPEED * dt,
                Tuning.RIVAL_LANE_CHANGE_SPEED * dt,
            )
            rival.lateral += latStep
            rival.visualYawRad = (latStep / (dt * 24f)).coerceIn(-0.18f, 0.18f)
        }
    }

    private fun fixedStep(
        dt: Float,
        input: ControlInput,
        autopilot: Boolean,
        launchBoostHeld: Boolean,
        steerSensitivity: Float = 1f,
    ) {
        if (phase == GamePhase.COUNTDOWN) {
            val earlyWindow = abs(Tuning.LAUNCH_WINDOW_EARLY)
            if (launchBoostHeld && !countdownBoostWasHeld) {
                countdownBoostPressStartRemaining = countdownRemaining
                if (countdownRemaining <= earlyWindow) {
                    perfectLaunchArmed = true
                }
            } else if (!launchBoostHeld && countdownBoostWasHeld) {
                countdownBoostPressStartRemaining = -1f
            }
            countdownBoostWasHeld = launchBoostHeld

            countdownRemaining = (countdownRemaining - dt).coerceAtLeast(0f)
            if (countdownRemaining <= 0f) {
                countdownRemaining = 0f
                lastCountdownBeat = 0
                phase = GamePhase.PLAYING
                prevPlayBoostHeld = launchBoostHeld
                eventQueue.add(GameEvent.CountdownTick(0))
                when {
                    perfectLaunchArmed -> {
                        triggerPerfectLaunch()
                    }
                    launchBoostHeld &&
                        countdownBoostPressStartRemaining > Tuning.LAUNCH_EARLY_MASH_THRESHOLD_SEC -> {
                        launchOutcome = LaunchOutcome.WHEEL_SPIN
                        launchResolved = true
                        launchWindowRemaining = 0f
                        wheelSpinTimer = Tuning.LAUNCH_WHEELSPIN_DURATION_SEC
                        bannerText = "WHEEL SPIN!"
                        bannerTimer = 0.85f
                        eventQueue.add(GameEvent.LaunchWheelSpin(Tuning.LAUNCH_WHEELSPIN_DURATION_SEC))
                        emitPopup(PopupKind.WHEEL_SPIN, "WHEEL SPIN!", durationSec = 1.0f)
                    }
                    else -> {
                        launchWindowRemaining = Tuning.LAUNCH_WINDOW_LATE
                        bannerText = "GO!"
                        bannerTimer = 0.8f
                    }
                }
            } else {
                val beat = ceil(countdownRemaining / Tuning.COUNTDOWN_LIGHT_SEC).toInt().coerceIn(1, 3)
                if (beat < lastCountdownBeat) {
                    lastCountdownBeat = beat
                    bannerText = "$beat"
                    bannerTimer = Tuning.COUNTDOWN_LIGHT_SEC
                    eventQueue.add(GameEvent.CountdownTick(beat))
                }
            }
            return
        }

        elapsedTime += dt
        if (bannerTimer > 0f) {
            bannerTimer = (bannerTimer - dt).coerceAtLeast(0f)
            if (bannerTimer == 0f && phase == GamePhase.PLAYING) {
                bannerText = ""
            }
        }
        if (lastBonusTimer > 0f) {
            lastBonusTimer = (lastBonusTimer - dt).coerceAtLeast(0f)
        }
        if (lastPopupTimer > 0f) {
            lastPopupTimer = (lastPopupTimer - dt).coerceAtLeast(0f)
            if (lastPopupTimer == 0f) {
                lastPopupText = ""
                lastPopupKind = null
            }
        }

        if (phase != GamePhase.PLAYING) {
            return
        }

        lapTime += dt
        if (gameMode != GameMode.TIME_TRIAL) {
            timeRemaining -= dt
            if (timeRemaining <= 0f) {
                timeRemaining = 0f
                phase = GamePhase.TIME_UP
                bannerText = "TIME UP"
                bannerTimer = 3.0f
                eventQueue.add(GameEvent.TimeUp)
                return
            }
            if (timeRemaining <= Tuning.LOW_TIME_WARNING_SEC) {
                val secCeil = ceil(timeRemaining).toInt()
                if (secCeil in 1..Tuning.LOW_TIME_WARNING_SEC.toInt() && secCeil < lastLowTimeSecond) {
                    lastLowTimeSecond = secCeil
                    eventQueue.add(GameEvent.LowTimeTick(secCeil))
                }
            } else {
                lastLowTimeSecond = Int.MAX_VALUE
            }
        }

        // Smooth rotating lighting & tier escalation in Endless Highway mode
        if (gameMode == GameMode.ENDLESS) {
            val lState = EndlessRules.lightingStateForTime(elapsedTime)
            endlessDayFactor = lState.dayFactor
            endlessLightingLabel = lState.phaseLabel
        }

        if (padBoostTimer > 0f) padBoostTimer = (padBoostTimer - dt).coerceAtLeast(0f)
        if (collisionCooldown > 0f) collisionCooldown = (collisionCooldown - dt).coerceAtLeast(0f)
        if (recoveryInvulnTimer > 0f) recoveryInvulnTimer = (recoveryInvulnTimer - dt).coerceAtLeast(0f)
        if (guardrailScrapeCooldown > 0f) guardrailScrapeCooldown = (guardrailScrapeCooldown - dt).coerceAtLeast(0f)
        if (wheelSpinTimer > 0f) wheelSpinTimer = (wheelSpinTimer - dt).coerceAtLeast(0f)

        // Combo decay timer
        if (comboTimer > 0f) {
            comboTimer = (comboTimer - dt).coerceAtLeast(0f)
            if (comboTimer <= 0f) {
                resetCombo(ComboResetReason.DECAYED)
            }
        }

        val effectiveInput = if (autopilot) computeAutopilotInput() else input

        // Post-GO late launch boost window [0s, +0.25s]
        if (!launchResolved) {
            if (launchWindowRemaining > 0f) {
                if (!autopilot && effectiveInput.boost && !prevPlayBoostHeld) {
                    triggerPerfectLaunch()
                } else {
                    launchWindowRemaining = (launchWindowRemaining - dt).coerceAtLeast(0f)
                    if (launchWindowRemaining <= 0f) {
                        launchResolved = true
                        if (launchOutcome == LaunchOutcome.NONE) {
                            launchOutcome = LaunchOutcome.NORMAL
                        }
                    }
                }
            } else {
                launchResolved = true
                if (launchOutcome == LaunchOutcome.NONE) {
                    launchOutcome = LaunchOutcome.NORMAL
                }
            }
        }
        prevPlayBoostHeld = effectiveInput.boost

        val steerInput = effectiveInput.steer.coerceIn(-1f, 1f)
        isBraking = effectiveInput.brake
        val wantsBoost = effectiveInput.boost && !isBraking && nitro > 1f
        isBoosting = wantsBoost || padBoostTimer > 0f

        // Slipstream / drafting evaluation before speed & nitro update
        updateSlipstream(dt)

        val trackSample = track.sample(playerDistance)

        // Longitudinal speed dynamics
        val slipstreamBonus = if (isSlipstreaming) Tuning.DRAFT_SPEED_BONUS else 0f
        val targetMax = if (isBoosting) Tuning.MAX_BOOST_SPEED else Tuning.MAX_NORMAL_SPEED + slipstreamBonus
        val accelScale = if (wheelSpinTimer > 0f) Tuning.LAUNCH_WHEELSPIN_ACCEL_SCALE else 1f
        when {
            isBraking -> {
                speed = (speed - Tuning.BRAKE_DECEL_RATE * dt).coerceAtLeast(Tuning.MIN_BRAKE_SPEED)
            }
            isBoosting -> {
                speed = (speed + Tuning.BOOST_ACCEL_RATE * accelScale * dt).coerceAtMost(targetMax)
            }
            speed < targetMax -> {
                speed = (speed + Tuning.ACCEL_RATE * accelScale * dt).coerceAtMost(targetMax)
            }
            else -> {
                speed = (speed - Tuning.COAST_DECEL_RATE * dt).coerceAtLeast(targetMax)
            }
        }

        // Nitro consumption / regeneration
        if (wantsBoost) {
            nitro = (nitro - Tuning.NITRO_DRAIN_PER_SEC * dt).coerceAtLeast(0f)
        } else {
            val driftBonus = if (isDrifting) Tuning.NITRO_DRIFT_BONUS_PER_SEC else 0f
            val draftBonus = if (isSlipstreaming) Tuning.DRAFT_NITRO_PER_SEC else 0f
            nitro = (nitro + (Tuning.NITRO_REGEN_PER_SEC + driftBonus + draftBonus) * dt).coerceAtMost(Tuning.NITRO_MAX)
        }

        // Lateral steering & drift physics
        isDrifting = abs(steerInput) > 0.45f && speed > 44f && (isBraking || abs(trackSample.curvature) > 0.0028f)
        val driftScale = if (isDrifting) Tuning.DRIFT_STEER_MULTIPLIER else 1f
        val sensScale = if (autopilot) 1f else steerSensitivity
        val centrifugal = -trackSample.curvature * speed * speed * Tuning.CENTRIFUGAL_FORCE
        lateralVelocity += (steerInput * Tuning.STEER_ACCEL * driftScale * sensScale + centrifugal) * dt
        lateralVelocity -= lateralVelocity * Tuning.STEER_DAMPING * dt
        lateralVelocity = lateralVelocity.coerceIn(-Tuning.STEER_MAX_LATERAL_SPEED, Tuning.STEER_MAX_LATERAL_SPEED)

        playerLateral += lateralVelocity * dt
        val scrapeSide = when {
            playerLateral < -Tuning.PLAYER_MAX_LATERAL -> {
                playerLateral = -Tuning.PLAYER_MAX_LATERAL
                lateralVelocity = lateralVelocity.coerceAtLeast(0f)
                speed = (speed - Tuning.GUARDRAIL_SCRAPE_DECEL * dt).coerceAtLeast(Tuning.MIN_BRAKE_SPEED)
                -1
            }
            playerLateral > Tuning.PLAYER_MAX_LATERAL -> {
                playerLateral = Tuning.PLAYER_MAX_LATERAL
                lateralVelocity = lateralVelocity.coerceAtMost(0f)
                speed = (speed - Tuning.GUARDRAIL_SCRAPE_DECEL * dt).coerceAtLeast(Tuning.MIN_BRAKE_SPEED)
                1
            }
            else -> 0
        }
        if (scrapeSide != 0) {
            isScrapingGuardrail = true
            guardrailScrapeSide = scrapeSide
            if (guardrailScrapeCooldown <= 0f) {
                guardrailScrapeCooldown = Tuning.GUARDRAIL_SCRAPE_EVENT_COOLDOWN_SEC
                val speedRatio = (speed / Tuning.MAX_BOOST_SPEED).coerceIn(0f, 1f)
                eventQueue.add(GameEvent.GuardrailScrape(side = scrapeSide, speedRatio = speedRatio, active = true))
            }
        } else {
            if (isScrapingGuardrail) {
                eventQueue.add(GameEvent.GuardrailScrape(side = 0, speedRatio = 0f, active = false))
            }
            isScrapingGuardrail = false
            guardrailScrapeSide = 0
            guardrailScrapeCooldown = 0f
        }

        // Visual slip and chassis roll for responsive arcade feel
        val targetYaw = (lateralVelocity / Tuning.STEER_MAX_LATERAL_SPEED) * Tuning.MAX_VISUAL_YAW_DEG *
            (if (isDrifting) 1.25f else 1f)
        val targetRoll = -(lateralVelocity / Tuning.STEER_MAX_LATERAL_SPEED) * Tuning.MAX_VISUAL_ROLL_DEG
        val blend = (10f * dt).coerceAtMost(1f)
        visualSlipYawDeg += (targetYaw - visualSlipYawDeg) * blend
        visualRollDeg += (targetRoll - visualRollDeg) * blend

        // Advance along track spline, score distance, check gates and lap crossing
        val prevDistance = playerDistance
        val deltaDist = speed * dt
        totalDistance += deltaDist
        scoreDistanceAccum += deltaDist * Tuning.SCORE_PER_METER
        val wholeMetersScore = scoreDistanceAccum.toInt()
        if (wholeMetersScore > 0) {
            score += wholeMetersScore
            scoreDistanceAccum -= wholeMetersScore
        }
        playerDistance = track.wrapDistance(playerDistance + deltaDist)

        // Update Endless Highway difficulty tier monotonically every 1500m
        if (gameMode == GameMode.ENDLESS) {
            val newTier = EndlessRules.tierForDistance(totalDistance)
            if (newTier > endlessTier) {
                endlessTier = newTier
                endlessRivalSpeedMult = EndlessRules.rivalSpeedMultiplierForTier(newTier)
                val targetActive = EndlessRules.activeRivalCountForTier(newTier)
                if (targetActive > activeRivalCount) {
                    for (i in activeRivalCount until targetActive.coerceAtMost(rivals.size)) {
                        val rv = rivals[i]
                        rv.active = true
                        rv.distance = track.wrapDistance(playerDistance + 180f + (i - activeRivalCount) * 70f)
                        rv.lateral = laneCenters[(i + newTier) % laneCenters.size]
                        rv.targetLateral = rv.lateral
                        rv.pendingTargetLateral = rv.lateral
                        rv.pendingLaneDir = 0
                        rv.telegraphTimer = 0f
                    }
                    activeRivalCount = targetActive.coerceAtMost(rivals.size)
                }
                bannerText = "TIER $endlessTier"
                bannerTimer = 1.8f
            }
        }

        // Update Time Trial Ghost recorder, playback pose, and live split delta
        if (gameMode == GameMode.TIME_TRIAL) {
            ghostRecorder.update(
                dt = dt,
                distance = playerDistance,
                lateral = playerLateral,
                yawDeg = visualSlipYawDeg,
                isBoosting = isBoosting,
                totalDistance = totalDistance,
            )
            ghostPlayer.sampleInto(elapsedTime, track.totalLength, ghostPose)
            ghostSplitDeltaSec = ghostPlayer.computeSplitDeltaSec(elapsedTime, totalDistance)
        }

        for (gate in checkpointGates) {
            if (gate.activeLap != lap) continue
            val crossed = if (playerDistance >= prevDistance) {
                gate.distance > prevDistance && gate.distance <= playerDistance
            } else {
                gate.distance > prevDistance || gate.distance <= playerDistance
            }
            if (crossed) {
                gate.activeLap = lap + 1
                val bonus = currentCheckpointBonusSec
                if (gameMode != GameMode.TIME_TRIAL) {
                    timeRemaining += bonus
                    if (timeRemaining > Tuning.LOW_TIME_WARNING_SEC) {
                        lastLowTimeSecond = Int.MAX_VALUE
                    }
                }
                score += Tuning.SCORE_CHECKPOINT
                checkpointsHit++
                lastBonusSec = bonus
                lastBonusTimer = 2.2f
                if (gameMode != GameMode.TIME_TRIAL) {
                    bannerText = "+${bonus.toInt()}s TIME EXTEND"
                    bannerTimer = 2.2f
                    eventQueue.add(GameEvent.CheckpointExtended(bonus, gate.index))
                    emitPopup(
                        kind = PopupKind.CHECKPOINT,
                        text = "+${bonus.toInt()}s TIME EXTEND",
                        points = Tuning.SCORE_CHECKPOINT,
                    )
                }
            }
        }

        if (playerDistance < prevDistance) {
            val finishedLap = lap
            val finishedLapTime = lapTime
            if (bestLapTime <= 0f || finishedLapTime < bestLapTime) {
                bestLapTime = finishedLapTime
            }
            val isCleanLap = lapCollisions == 0
            val cleanBonus = if (isCleanLap) Tuning.SCORE_CLEAN_LAP else 0
            if (isCleanLap) {
                score += cleanBonus
                cleanLaps++
                totalCleanLapBonus += cleanBonus
                eventQueue.add(GameEvent.CleanLapBonus(lap = finishedLap, bonusScore = cleanBonus))
                emitPopup(
                    kind = PopupKind.CLEAN_LAP,
                    text = "CLEAN LAP +$cleanBonus",
                    points = cleanBonus,
                )
            }
            eventQueue.add(
                GameEvent.LapCompleted(
                    lapJustFinished = finishedLap,
                    lapTimeSec = finishedLapTime,
                    cleanLap = isCleanLap,
                    cleanLapBonusScore = cleanBonus,
                )
            )
            if (gameMode != GameMode.ENDLESS && finishedLap >= level.targetLaps) {
                if (gameMode == GameMode.TIME_TRIAL) {
                    completedGhostReplay = ghostRecorder.finish(
                        finalTimeSec = elapsedTime,
                        finalDistance = playerDistance,
                        finalLateral = playerLateral,
                        finalYawDeg = visualSlipYawDeg,
                        finalBoosting = isBoosting,
                        finalTotalDistance = totalDistance,
                    )
                    phase = GamePhase.LEVEL_CLEAR
                    bannerText = "FINISH!"
                    bannerTimer = 3.0f
                    eventQueue.add(
                        GameEvent.LevelCleared(
                            levelNumber = levelNumber(),
                            timeBonusScore = 0,
                            cleanLapBonusScore = totalCleanLapBonus,
                            cleanLaps = cleanLaps,
                        )
                    )
                    return
                }
                val timeBonus = (timeRemaining * Tuning.SCORE_PER_SECOND_REMAINING).toInt()
                score += timeBonus
                phase = GamePhase.LEVEL_CLEAR
                bannerText = "LEVEL CLEAR!"
                bannerTimer = 3.0f
                eventQueue.add(
                    GameEvent.LevelCleared(
                        levelNumber = levelNumber(),
                        timeBonusScore = timeBonus,
                        cleanLapBonusScore = totalCleanLapBonus,
                        cleanLaps = cleanLaps,
                    )
                )
                return
            } else {
                lap++
                lapTime = 0f
                lapCollisions = 0
                if (gameMode == GameMode.ENDLESS) {
                    currentCheckpointBonusSec = EndlessRules.checkpointBonusForLap(lap)
                }
                bannerText = "LAP $lap"
                bannerTimer = 2.2f
            }
        }

        // Boost pads
        for (pad in boostPads) {
            if (pad.cooldown > 0f) pad.cooldown = (pad.cooldown - dt).coerceAtLeast(0f)
            val dDiff = signedTrackDelta(pad.distance, playerDistance)
            if (pad.cooldown <= 0f && abs(dDiff) < 3.6f && abs(pad.lateral - playerLateral) < 2.2f) {
                pad.cooldown = 3.0f
                padBoostTimer = Tuning.BOOST_PAD_DURATION
                nitro = (nitro + Tuning.BOOST_PAD_NITRO_GAIN).coerceAtMost(Tuning.NITRO_MAX)
                speed = (speed + Tuning.BOOST_PAD_SPEED_IMPULSE).coerceAtMost(Tuning.MAX_BOOST_SPEED)
                score += Tuning.SCORE_BOOST_PAD
                eventQueue.add(GameEvent.BoostPadHit)
            }
        }

        // AI Rivals update (with 0.65s lane-change telegraphing) + player collisions + near-misses
        var collidedThisStep = false
        for (rival in rivals) {
            if (!rival.active) continue
            val rivalSpeed = if (gameMode == GameMode.ENDLESS) {
                rival.baseSpeed * endlessRivalSpeedMult
            } else {
                rival.baseSpeed
            }
            rival.distance = track.wrapDistance(rival.distance + rivalSpeed * dt)
            if (rival.nearMissCooldown > 0f) {
                rival.nearMissCooldown = (rival.nearMissCooldown - dt).coerceAtLeast(0f)
            }

            if (rival.telegraphTimer > 0f) {
                rival.telegraphTimer = (rival.telegraphTimer - dt).coerceAtLeast(0f)
                if (rival.telegraphTimer <= 0f) {
                    rival.targetLateral = rival.pendingTargetLateral
                    rival.pendingLaneDir = 0
                    rival.laneTimer = 3.2f + ((rival.id * 17 + lap) % 5) * 0.9f
                }
            } else {
                rival.laneTimer -= dt
                if (rival.laneTimer <= 0f) {
                    val candidateLane = selectNextRivalLane(rival.targetLateral, rival.id)
                    val delta = candidateLane - rival.targetLateral
                    if (abs(delta) >= 0.1f) {
                        rival.pendingTargetLateral = candidateLane
                        rival.pendingLaneDir = if (delta > 0f) 1 else -1
                        rival.telegraphTimer = Tuning.RIVAL_TELEGRAPH_SEC
                        eventQueue.add(
                            GameEvent.RivalTelegraph(
                                rivalId = rival.id,
                                laneDir = rival.pendingLaneDir,
                                durationSec = Tuning.RIVAL_TELEGRAPH_SEC,
                            )
                        )
                    } else {
                        rival.laneTimer = 3.2f + ((rival.id * 17 + lap) % 5) * 0.9f
                    }
                }
            }

            val latDelta = rival.targetLateral - rival.lateral
            val latStep = latDelta.coerceIn(
                -Tuning.RIVAL_LANE_CHANGE_SPEED * dt,
                Tuning.RIVAL_LANE_CHANGE_SPEED * dt,
            )
            rival.lateral += latStep
            rival.visualYawRad = (latStep / (dt * 24f)).coerceIn(-0.18f, 0.18f)

            val longDiff = signedTrackDelta(rival.distance, playerDistance)
            val latDiff = rival.lateral - playerLateral
            val absLong = abs(longDiff)
            val absLat = abs(latDiff)

            if (recoveryInvulnTimer <= 0f &&
                collisionCooldown <= 0f &&
                absLong < Tuning.COLLISION_LONGITUDINAL &&
                absLat < Tuning.COLLISION_LATERAL
            ) {
                collidedThisStep = true
                recoveryInvulnTimer = Tuning.RECOVERY_INVULN_SEC
                collisionCooldown = Tuning.COLLISION_COOLDOWN
                speed = (speed * Tuning.COLLISION_SPEED_FACTOR).coerceAtLeast(Tuning.MIN_BRAKE_SPEED)
                val pushSign = if (latDiff == 0f) 1f else -sign(latDiff)
                lateralVelocity = pushSign * Tuning.COLLISION_LATERAL_PUSH
                lapCollisions++
                totalCollisions++
                rival.nearMissCooldown = Tuning.NEAR_MISS_RIVAL_COOLDOWN_SEC
                clearSlipstream()
                resetCombo(ComboResetReason.COLLISION)
                eventQueue.add(GameEvent.Collision)
            }
        }

        // Near-miss & escalating combo evaluation (skipped if a collision just occurred this tick)
        if (!collidedThisStep && speed >= Tuning.NEAR_MISS_MIN_SPEED) {
            for (rival in rivals) {
                if (!rival.active || rival.nearMissCooldown > 0f) continue
                val absLong = abs(signedTrackDelta(rival.distance, playerDistance))
                val absLat = abs(rival.lateral - playerLateral)
                if (absLong < Tuning.NEAR_MISS_LONG_RANGE &&
                    absLat >= Tuning.NEAR_MISS_LAT_MIN &&
                    absLat <= Tuning.NEAR_MISS_LAT_MAX
                ) {
                    rival.nearMissCooldown = Tuning.NEAR_MISS_RIVAL_COOLDOWN_SEC
                    if (comboTimer > 0f) {
                        comboMultiplier = (comboMultiplier + 1).coerceAtMost(Tuning.COMBO_MAX_MULT)
                        comboCount++
                    } else {
                        comboMultiplier = 1
                        comboCount = 1
                    }
                    comboTimer = Tuning.COMBO_DECAY_SEC
                    nearMissCount++
                    if (comboMultiplier > bestComboMultiplier) {
                        bestComboMultiplier = comboMultiplier
                    }
                    val bonusPoints = Tuning.SCORE_NEAR_MISS * comboMultiplier
                    score += bonusPoints
                    nitro = (nitro + Tuning.NEAR_MISS_NITRO_BONUS).coerceAtMost(Tuning.NITRO_MAX)
                    eventQueue.add(
                        GameEvent.NearMiss(
                            rivalId = rival.id,
                            points = bonusPoints,
                            multiplier = comboMultiplier,
                            nitroBonus = Tuning.NEAR_MISS_NITRO_BONUS,
                            clearanceMeters = absLat,
                        )
                    )
                    emitPopup(
                        kind = PopupKind.NEAR_MISS,
                        text = "NEAR MISS +$bonusPoints x$comboMultiplier",
                        points = bonusPoints,
                        multiplier = comboMultiplier,
                    )
                }
            }
        }
    }

    private fun triggerPerfectLaunch() {
        launchOutcome = LaunchOutcome.PERFECT
        launchResolved = true
        launchWindowRemaining = 0f
        perfectLaunchCount++
        speed = (speed + Tuning.LAUNCH_SPEED_IMPULSE).coerceAtMost(Tuning.MAX_BOOST_SPEED)
        nitro = (nitro + Tuning.LAUNCH_NITRO_BONUS).coerceAtMost(Tuning.NITRO_MAX)
        bannerText = "APEX LAUNCH!"
        bannerTimer = 1.2f
        eventQueue.add(
            GameEvent.LaunchBoost(
                speedBonus = Tuning.LAUNCH_SPEED_IMPULSE,
                nitroBonus = Tuning.LAUNCH_NITRO_BONUS,
            )
        )
        emitPopup(PopupKind.APEX_LAUNCH, "APEX LAUNCH!")
    }

    private fun updateSlipstream(dt: Float) {
        if (isBraking) {
            clearSlipstream()
            return
        }

        var bestRivalId = -1
        var bestLongDiff = Float.MAX_VALUE
        for (rival in rivals) {
            if (!rival.active) continue
            val longDiff = signedTrackDelta(rival.distance, playerDistance)
            if (longDiff in Tuning.DRAFT_MIN_DIST..Tuning.DRAFT_MAX_DIST &&
                abs(rival.lateral - playerLateral) < Tuning.DRAFT_LAT_TOLERANCE &&
                speed > rival.baseSpeed &&
                longDiff < bestLongDiff
            ) {
                bestLongDiff = longDiff
                bestRivalId = rival.id
            }
        }

        if (bestRivalId >= 0) {
            draftTargetRivalId = bestRivalId
            draftCharge = (draftCharge + dt / Tuning.DRAFT_CHARGE_SEC).coerceAtMost(1f)
            if (!isSlipstreaming && draftCharge >= 1f) {
                isSlipstreaming = true
                eventQueue.add(
                    GameEvent.SlipstreamActive(
                        rivalId = bestRivalId,
                        active = true,
                        charge = draftCharge,
                    )
                )
                emitPopup(PopupKind.SLIPSTREAM, "SLIPSTREAM")
            }
        } else {
            draftCharge = (draftCharge - dt / Tuning.DRAFT_DECAY_SEC).coerceAtLeast(0f)
            if (isSlipstreaming && draftCharge <= 0f) {
                val endedId = draftTargetRivalId
                isSlipstreaming = false
                draftTargetRivalId = -1
                eventQueue.add(
                    GameEvent.SlipstreamActive(
                        rivalId = endedId,
                        active = false,
                        charge = 0f,
                    )
                )
            } else if (!isSlipstreaming && draftCharge <= 0f) {
                draftTargetRivalId = -1
            }
        }
    }

    private fun clearSlipstream() {
        val wasActive = isSlipstreaming
        val endedId = draftTargetRivalId
        draftCharge = 0f
        isSlipstreaming = false
        draftTargetRivalId = -1
        if (wasActive) {
            eventQueue.add(
                GameEvent.SlipstreamActive(
                    rivalId = endedId,
                    active = false,
                    charge = 0f,
                )
            )
        }
    }

    private fun resetCombo(reason: ComboResetReason) {
        if (comboMultiplier > 1 || comboTimer > 0f || comboCount > 0) {
            val prevMult = comboMultiplier
            val prevCount = comboCount
            comboMultiplier = 1
            comboTimer = 0f
            comboCount = 0
            eventQueue.add(
                GameEvent.ComboReset(
                    reason = reason,
                    previousMultiplier = prevMult,
                    previousCount = prevCount,
                )
            )
        }
    }

    private fun emitPopup(
        kind: PopupKind,
        text: String,
        points: Int = 0,
        multiplier: Int = 1,
        durationSec: Float = 1.6f,
    ) {
        lastPopupKind = kind
        lastPopupText = text
        lastPopupTimer = durationSec
        eventQueue.add(
            GameEvent.FloatingPopup(
                kind = kind,
                text = text,
                points = points,
                multiplier = multiplier,
            )
        )
    }

    private fun selectNextRivalLane(currentLateral: Float, rivalId: Int): Float {
        var currentIdx = 0
        var minDist = Float.MAX_VALUE
        for (i in laneCenters.indices) {
            val d = abs(laneCenters[i] - currentLateral)
            if (d < minDist) {
                minDist = d
                currentIdx = i
            }
        }
        var nextIdx = (rivalId + (elapsedTime / 4f).toInt()) % laneCenters.size
        if (nextIdx == currentIdx) {
            nextIdx = when (currentIdx) {
                0 -> 1
                laneCenters.lastIndex -> currentIdx - 1
                else -> if ((rivalId + lap) % 2 == 0) currentIdx + 1 else currentIdx - 1
            }
        }
        return laneCenters[nextIdx]
    }

    fun playerTrackPoint(): TrackPoint = track.sample(playerDistance)

    fun speedKmh(): Int = (speed * 3.6f).toInt()

    private fun signedTrackDelta(a: Float, b: Float): Float {
        var diff = a - b
        val half = track.totalLength * 0.5f
        if (diff > half) diff -= track.totalLength
        if (diff < -half) diff += track.totalLength
        return diff
    }

    private fun computeAutopilotInput(): ControlInput {
        // Aim for nearest upcoming boost pad unless a rival blocks the lane
        var targetLat = 0f
        var nearestPadDist = 90f
        for (pad in boostPads) {
            val ahead = signedTrackDelta(pad.distance, playerDistance)
            if (ahead in 4f..nearestPadDist) {
                nearestPadDist = ahead
                targetLat = pad.lateral
            }
        }

        // Dodge imminent rival ahead
        for (rival in rivals) {
            if (!rival.active) continue
            val ahead = signedTrackDelta(rival.distance, playerDistance)
            if (ahead in 2f..48f && abs(rival.lateral - playerLateral) < 3.4f) {
                targetLat = if (rival.lateral > 0f) -4.2f else 4.2f
                break
            }
        }

        val error = targetLat - playerLateral
        val steer = (error * 0.35f).coerceIn(-1f, 1f)
        val shouldBoost = nitro > 55f || (isBoosting && nitro > 22f)
        return ControlInput(steer = steer, boost = shouldBoost, brake = false)
    }

    companion object {
        const val FIXED_STEP = Tuning.FIXED_STEP_SEC
        const val MAX_FRAME_DT = Tuning.MAX_FRAME_DT_SEC
        const val MAX_SUBSTEPS = Tuning.MAX_SUBSTEPS
        private const val STEP_EPS = 1e-6f
    }
}
