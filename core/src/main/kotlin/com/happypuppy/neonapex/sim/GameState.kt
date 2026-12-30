package com.happypuppy.neonapex.sim

enum class GamePhase {
    SPLASH,
    TITLE,
    TRACK_SELECT,
    GARAGE,
    SETTINGS,
    ABOUT,
    COUNTDOWN,
    PLAYING,
    PAUSED,
    LEVEL_CLEAR,
    TIME_UP,
}

enum class LaunchOutcome {
    NONE,
    NORMAL,
    PERFECT,
    WHEEL_SPIN,
}

enum class ComboResetReason {
    DECAYED,
    COLLISION,
}

enum class PopupKind {
    APEX_LAUNCH,
    WHEEL_SPIN,
    NEAR_MISS,
    SLIPSTREAM,
    CLEAN_LAP,
    CHECKPOINT,
}

sealed interface GameEvent {
    data class CountdownTick(val secondsLeft: Int) : GameEvent
    data class LaunchBoost(val speedBonus: Float, val nitroBonus: Float) : GameEvent
    data class LaunchWheelSpin(val durationSec: Float) : GameEvent
    data class CheckpointExtended(val bonusSec: Float, val checkpointIndex: Int) : GameEvent
    data object BoostPadHit : GameEvent
    data class NearMiss(
        val rivalId: Int,
        val points: Int,
        val multiplier: Int,
        val nitroBonus: Float,
        val clearanceMeters: Float,
    ) : GameEvent
    data class ComboReset(
        val reason: ComboResetReason,
        val previousMultiplier: Int,
        val previousCount: Int,
    ) : GameEvent
    data class SlipstreamActive(
        val rivalId: Int,
        val active: Boolean,
        val charge: Float,
    ) : GameEvent
    data class GuardrailScrape(
        val side: Int,
        val speedRatio: Float,
        val active: Boolean = true,
    ) : GameEvent
    data object Collision : GameEvent
    data class RivalTelegraph(
        val rivalId: Int,
        val laneDir: Int,
        val durationSec: Float,
    ) : GameEvent
    data class CleanLapBonus(
        val lap: Int,
        val bonusScore: Int,
    ) : GameEvent
    data class LapCompleted(
        val lapJustFinished: Int,
        val lapTimeSec: Float,
        val cleanLap: Boolean = false,
        val cleanLapBonusScore: Int = 0,
    ) : GameEvent
    data class LevelCleared(
        val levelNumber: Int,
        val timeBonusScore: Int,
        val cleanLapBonusScore: Int = 0,
        val cleanLaps: Int = 0,
    ) : GameEvent
    data object TimeUp : GameEvent
    data class LowTimeTick(val secondsLeft: Int) : GameEvent
    data class FloatingPopup(
        val kind: PopupKind,
        val text: String,
        val points: Int = 0,
        val multiplier: Int = 1,
    ) : GameEvent
}

data class CheckpointGate(
    val index: Int,
    val distance: Float,
    var activeLap: Int = 1,
)
