package com.happypuppy.neonapex.sim

sealed interface BackResult {
    data class Transitioned(val phase: GamePhase) : BackResult
    data object Consumed : BackResult
    data object ExitApp : BackResult
}

/**
 * Pure-Kotlin screen and modal state machine with explicit parent return-target routing.
 * Free of android.* and com.badlogic.gdx.* imports for fast JVM unit testing.
 */
class GameStateMachine(
    initialPhase: GamePhase = GamePhase.SPLASH,
) {
    var phase: GamePhase = initialPhase
        private set

    var pausedFrom: GamePhase? = null
        private set

    private val returnStack = ArrayDeque<GamePhase>()

    val returnTarget: GamePhase?
        get() = returnStack.lastOrNull()

    val canAcceptDrivingInput: Boolean
        get() = acceptsDrivingInput(phase)

    val isModalOrNonPlaying: Boolean
        get() = isNonPlayingPhase(phase)

    fun canTransition(from: GamePhase, to: GamePhase): Boolean {
        if (from == to) return false
        return ALLOWED_TRANSITIONS[from]?.contains(to) == true
    }

    fun transitionTo(target: GamePhase): Boolean {
        val current = phase
        if (!canTransition(current, target)) return false

        when (target) {
            GamePhase.PAUSED -> {
                pausedFrom = if (current == GamePhase.COUNTDOWN) GamePhase.COUNTDOWN else GamePhase.PLAYING
            }
            GamePhase.PLAYING -> {
                pausedFrom = null
                returnStack.clear()
            }
            GamePhase.COUNTDOWN -> {
                pausedFrom = null
                returnStack.clear()
            }
            GamePhase.TITLE -> {
                pausedFrom = null
                returnStack.clear()
            }
            GamePhase.LEVEL_CLEAR, GamePhase.TIME_UP -> {
                pausedFrom = null
                returnStack.clear()
            }
            GamePhase.SETTINGS -> {
                if (current == GamePhase.TITLE || current == GamePhase.PAUSED) {
                    returnStack.addLast(current)
                }
            }
            GamePhase.TRACK_SELECT -> {
                when (current) {
                    GamePhase.TITLE, GamePhase.PAUSED -> returnStack.addLast(current)
                    GamePhase.LEVEL_CLEAR, GamePhase.TIME_UP -> {
                        returnStack.clear()
                        returnStack.addLast(GamePhase.TITLE)
                    }
                    else -> Unit
                }
            }
            GamePhase.GARAGE, GamePhase.ABOUT -> {
                if (current == GamePhase.TITLE) {
                    returnStack.addLast(GamePhase.TITLE)
                }
            }
            GamePhase.SPLASH -> Unit
        }

        phase = target
        return true
    }

    fun pause(): Boolean = when (phase) {
        GamePhase.PLAYING, GamePhase.COUNTDOWN -> transitionTo(GamePhase.PAUSED)
        else -> false
    }

    /**
     * Auto-pauses active gameplay or countdown when Android backgrounds the activity.
     */
    fun onSystemPause(): Boolean = pause()

    fun resumeFromPause(): Boolean {
        if (phase != GamePhase.PAUSED) return false
        val target = pausedFrom ?: GamePhase.PLAYING
        pausedFrom = null
        phase = target
        return true
    }

    fun returnToParent(): Boolean {
        val current = phase
        val parent = when (current) {
            GamePhase.TRACK_SELECT,
            GamePhase.GARAGE,
            GamePhase.SETTINGS,
            GamePhase.ABOUT,
            -> returnStack.removeLastOrNull() ?: GamePhase.TITLE
            GamePhase.LEVEL_CLEAR,
            GamePhase.TIME_UP,
            -> {
                returnStack.clear()
                returnStack.addLast(GamePhase.TITLE)
                GamePhase.TRACK_SELECT
            }
            else -> return false
        }
        phase = parent
        if (parent == GamePhase.TITLE) {
            pausedFrom = null
            returnStack.clear()
        }
        return true
    }

    fun handleBack(): BackResult = when (phase) {
        GamePhase.SPLASH -> BackResult.Consumed
        GamePhase.TITLE -> BackResult.ExitApp
        GamePhase.PLAYING, GamePhase.COUNTDOWN -> {
            pause()
            BackResult.Transitioned(phase)
        }
        GamePhase.PAUSED -> {
            resumeFromPause()
            BackResult.Transitioned(phase)
        }
        GamePhase.TRACK_SELECT,
        GamePhase.GARAGE,
        GamePhase.SETTINGS,
        GamePhase.ABOUT,
        GamePhase.LEVEL_CLEAR,
        GamePhase.TIME_UP,
        -> {
            returnToParent()
            BackResult.Transitioned(phase)
        }
    }

    /**
     * Locks driving controls to neutral whenever a modal or non-PLAYING phase is active.
     */
    fun filterDrivingInput(raw: ControlInput): ControlInput =
        isolateDrivingInput(phase, raw)

    /**
     * Keeps the state machine synchronized when physics completes a race (LEVEL_CLEAR / TIME_UP)
     * or finishes a countdown (COUNTDOWN -> PLAYING).
     */
    fun syncFromSimulation(simPhase: GamePhase): Boolean {
        if (simPhase == phase) return false
        return when {
            phase == GamePhase.COUNTDOWN && simPhase == GamePhase.PLAYING -> transitionTo(GamePhase.PLAYING)
            phase == GamePhase.PLAYING && (simPhase == GamePhase.LEVEL_CLEAR || simPhase == GamePhase.TIME_UP) ->
                transitionTo(simPhase)
            else -> false
        }
    }

    companion object {
        private val NEUTRAL_INPUT = ControlInput()

        private val ALLOWED_TRANSITIONS: Map<GamePhase, Set<GamePhase>> = mapOf(
            GamePhase.SPLASH to setOf(GamePhase.TITLE),
            GamePhase.TITLE to setOf(
                GamePhase.COUNTDOWN,
                GamePhase.TRACK_SELECT,
                GamePhase.GARAGE,
                GamePhase.SETTINGS,
                GamePhase.ABOUT,
            ),
            GamePhase.TRACK_SELECT to setOf(
                GamePhase.TITLE,
                GamePhase.PAUSED,
                GamePhase.COUNTDOWN,
            ),
            GamePhase.GARAGE to setOf(GamePhase.TITLE),
            GamePhase.SETTINGS to setOf(GamePhase.TITLE, GamePhase.PAUSED),
            GamePhase.ABOUT to setOf(GamePhase.TITLE),
            GamePhase.COUNTDOWN to setOf(
                GamePhase.PLAYING,
                GamePhase.PAUSED,
                GamePhase.TITLE,
                GamePhase.TRACK_SELECT,
            ),
            GamePhase.PLAYING to setOf(
                GamePhase.PAUSED,
                GamePhase.LEVEL_CLEAR,
                GamePhase.TIME_UP,
                GamePhase.COUNTDOWN,
                GamePhase.TITLE,
                GamePhase.TRACK_SELECT,
            ),
            GamePhase.PAUSED to setOf(
                GamePhase.PLAYING,
                GamePhase.COUNTDOWN,
                GamePhase.SETTINGS,
                GamePhase.TRACK_SELECT,
                GamePhase.TITLE,
            ),
            GamePhase.LEVEL_CLEAR to setOf(
                GamePhase.COUNTDOWN,
                GamePhase.TRACK_SELECT,
                GamePhase.TITLE,
            ),
            GamePhase.TIME_UP to setOf(
                GamePhase.COUNTDOWN,
                GamePhase.TRACK_SELECT,
                GamePhase.TITLE,
            ),
        )

        fun acceptsDrivingInput(phase: GamePhase): Boolean = phase == GamePhase.PLAYING

        fun isNonPlayingPhase(phase: GamePhase): Boolean = phase != GamePhase.PLAYING

        fun isolateDrivingInput(phase: GamePhase, raw: ControlInput): ControlInput =
            if (acceptsDrivingInput(phase)) raw else NEUTRAL_INPUT
    }
}
