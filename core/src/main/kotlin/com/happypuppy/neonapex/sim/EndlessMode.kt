package com.happypuppy.neonapex.sim

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max

/**
 * Playable game modes for Neon Apex.
 */
enum class GameMode(val label: String, val shortLabel: String) {
    ARCADE_TOUR("Arcade Tour", "TOUR"),
    TIME_TRIAL("Time Trial", "TIME TRIAL"),
    ENDLESS("Endless Highway", "ENDLESS"),
    PIPELINE_SHOWCASE("Pipeline Showcase", "SHOWCASE"),
    ;

    val isRaceSelectable: Boolean
        get() = this != PIPELINE_SHOWCASE

    fun next(): GameMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    fun nextRaceMode(): GameMode = when (this) {
        ARCADE_TOUR -> TIME_TRIAL
        TIME_TRIAL -> ENDLESS
        ENDLESS -> ARCADE_TOUR
        PIPELINE_SHOWCASE -> ARCADE_TOUR
    }
}

/**
 * Snapshot of smooth Endless Highway atmosphere lighting state.
 */
data class EndlessLightingState(
    val dayFactor: Float,
    val phaseLabel: String,
)

/**
 * Pure-Kotlin scaling rules for Endless Highway survival mode:
 * - Escalating tier every [TIER_DISTANCE_M] meters (1500m)
 * - Monotonically increasing rival speed multiplier and active rival count
 * - Monotonically tightening checkpoint time bonus per lap down to a fair floor
 * - Smooth rotating Dusk -> Night -> Dawn -> Day sky lighting cycle
 */
object EndlessRules {
    const val TIER_DISTANCE_M = 1500f
    const val BASE_CHECKPOINT_BONUS_SEC = 12.0f
    const val CHECKPOINT_BONUS_DECAY_PER_LAP_SEC = 0.7f
    const val MIN_CHECKPOINT_BONUS_SEC = 5.5f
    const val INITIAL_TIME_SEC = 28.0f

    const val BASE_ACTIVE_RIVALS = 6
    const val RIVALS_ADDED_PER_TIER = 2
    const val MAX_ENDLESS_RIVALS = 18

    const val RIVAL_SPEED_STEP_PER_TIER = 0.08f
    const val MAX_RIVAL_SPEED_MULT = 1.85f

    const val LIGHTING_CYCLE_PERIOD_SEC = 96f

    fun tierForDistance(totalDistanceM: Float): Int {
        if (!totalDistanceM.isFinite() || totalDistanceM <= 0f) return 1
        return 1 + floor(totalDistanceM / TIER_DISTANCE_M).toInt()
    }

    fun rivalSpeedMultiplierForTier(tier: Int): Float {
        val safeTier = max(1, tier)
        return (1.0f + (safeTier - 1) * RIVAL_SPEED_STEP_PER_TIER).coerceAtMost(MAX_RIVAL_SPEED_MULT)
    }

    fun activeRivalCountForTier(tier: Int): Int {
        val safeTier = max(1, tier)
        return (BASE_ACTIVE_RIVALS + (safeTier - 1) * RIVALS_ADDED_PER_TIER).coerceAtMost(MAX_ENDLESS_RIVALS)
    }

    fun checkpointBonusForLap(lap: Int, baseBonusSec: Float = BASE_CHECKPOINT_BONUS_SEC): Float {
        val safeLap = max(1, lap)
        val raw = baseBonusSec - (safeLap - 1) * CHECKPOINT_BONUS_DECAY_PER_LAP_SEC
        return raw.coerceIn(MIN_CHECKPOINT_BONUS_SEC, max(baseBonusSec, MIN_CHECKPOINT_BONUS_SEC))
    }

    /**
     * Smoothly cycles through Dusk (0.35) -> Night (0.0) -> Dawn (0.55) -> Day (1.0)
     * with cosine interpolation so sky/fog/reflection transitions never pop.
     */
    fun dayFactorForTime(elapsedSec: Float, periodSec: Float = LIGHTING_CYCLE_PERIOD_SEC): Float {
        if (!elapsedSec.isFinite() || periodSec <= 1f) return 0f
        val cyclePos = ((elapsedSec % periodSec) + periodSec) % periodSec
        val phase = (cyclePos / periodSec) * 4f // 0..4 segments
        val seg = phase.toInt().coerceIn(0, 3)
        val frac = (phase - seg).coerceIn(0f, 1f)
        val eased = 0.5f - 0.5f * cos(frac * PI.toFloat())
        val start = LIGHTING_STOPS[seg]
        val end = LIGHTING_STOPS[(seg + 1) % 4]
        return (start + (end - start) * eased).coerceIn(0f, 1f)
    }

    fun phaseLabelForDayFactor(elapsedSec: Float, periodSec: Float = LIGHTING_CYCLE_PERIOD_SEC): String {
        val cyclePos = if (elapsedSec.isFinite() && periodSec > 1f) {
            ((elapsedSec % periodSec) + periodSec) % periodSec
        } else {
            0f
        }
        val seg = ((cyclePos / periodSec) * 4f).toInt().coerceIn(0, 3)
        return PHASE_LABELS[seg]
    }

    fun lightingStateForTime(elapsedSec: Float): EndlessLightingState = EndlessLightingState(
        dayFactor = dayFactorForTime(elapsedSec),
        phaseLabel = phaseLabelForDayFactor(elapsedSec),
    )

    private val LIGHTING_STOPS = floatArrayOf(
        0.35f, // Dusk
        0.00f, // Night
        0.55f, // Dawn
        1.00f, // Day
    )

    private val PHASE_LABELS = arrayOf("DUSK", "NIGHT", "DAWN", "DAY")
}
