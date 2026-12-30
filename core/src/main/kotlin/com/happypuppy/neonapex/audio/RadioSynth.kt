package com.happypuppy.neonapex.audio

import com.happypuppy.neonapex.sim.RadioStation
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Pure Kotlin zero-asset real-time procedural synthwave radio synthesizer.
 *
 * Synthesizes 4 distinct looping 4-bar arcade soundtrack stations plus an explicit
 * [RadioStation.OFF] silent state with zero allocations per sample or buffer.
 * Handles click-free crossfade/fade-out on station changes, mute toggles, and
 * play/pause transitions. Has no LibGDX dependencies so it is directly unit-testable.
 */
class RadioSynth(val sampleRate: Int = DEFAULT_SAMPLE_RATE) {

    init {
        require(sampleRate > 0) { "sampleRate must be positive, was $sampleRate" }
    }

    private val invSampleRate = 1.0 / sampleRate.toDouble()
    private val fadeOutStep = 1f / (sampleRate * FADE_OUT_SEC).coerceAtLeast(1f)
    private val fadeInStep = 1f / (sampleRate * FADE_IN_SEC).coerceAtLeast(1f)
    private val muteStep = 1f / (sampleRate * MUTE_FADE_SEC).coerceAtLeast(1f)
    private val duckStep = 1f / (sampleRate * DUCK_FADE_SEC).coerceAtLeast(1f)
    private val duckLpStep = (1f - PAUSE_LP_CUTOFF) / (sampleRate * DUCK_FADE_SEC).coerceAtLeast(1f)

    private val delayBuf = FloatArray(DELAY_BUFFER_SIZE)
    private var delayIdx = 0
    private var delaySamples = 6000
    private var delayLp = 0f

    private var currentStation: RadioStation = RadioStation.OFF
    private var activeTrack: TrackData? = null
    private var switchGain: Float = 0f
    private var muteGain: Float = 1f
    private var duckGain: Float = 1f
    private var duckLpCutoff: Float = 1f
    private var duckLpState: Float = 0f

    // Step sequencer state
    private var stepIndex: Int = 0
    private var stepSampleCounter: Double = 0.0
    private var samplesPerStep: Double = sampleRate * 0.125

    // Drum voices
    private var kickPhase = 0.0
    private var kickEnv = 0f
    private var kickPitchEnv = 0f

    private var snareEnv = 0f
    private var snareTonePhase = 0.0
    private var snareToneEnv = 0f
    private var snareLp = 0f
    private var snareHp = 0f

    private var hatEnv = 0f
    private var hatDecayMul = 0.996f
    private var hatLp = 0f
    private var hatHp = 0f

    private var tomPhase = 0.0
    private var tomEnv = 0f
    private var tomBaseFreq = 120.0

    // Bass voice
    private var bassPhaseA = 0.0
    private var bassPhaseB = 0.0
    private var bassSubPhase = 0.0
    private var bassFreq = 55.0
    private var bassEnv = 0f
    private var bassSmoothEnv = 0f
    private var bassFilterEnv = 0f
    private var bassFilter = 0f
    private var bassSidechain = 1f

    // Pad / Chord stab voice (4 oscillators)
    private val padPhase = DoubleArray(4)
    private val padPhaseDetune = DoubleArray(4)
    private val padFreq = DoubleArray(4)
    private var padVoiceCount = 0
    private var padEnv = 0f
    private var padSmoothEnv = 0f
    private var padFilter = 0f

    // Arpeggio voice
    private var arpPhase = 0.0
    private var arpPhaseB = 0.0
    private var arpFreq = 440.0
    private var arpEnv = 0f
    private var arpSmoothEnv = 0f
    private var arpFilter = 0f

    // Lead melody voice
    private var leadPhase = 0.0
    private var leadPhaseB = 0.0
    private var leadVibPhase = 0.0
    private var leadFreq = 440.0
    private var leadEnv = 0f
    private var leadSmoothEnv = 0f
    private var leadFilter = 0f

    // Deterministic xorshift32 noise generator
    private var rng = 0x13579BDF

    // Per-sample decay multipliers derived from track params
    private var kickDecayMul = 0.9990f
    private var kickPitchDecayMul = 0.9940f
    private var snareDecayMul = 0.9990f
    private var snareToneDecayMul = 0.9970f
    private var tomDecayMul = 0.9991f
    private var bassDecayMul = 0.9996f
    private var bassFilterDecayMul = 0.9986f
    private var padDecayMul = 0.9999f
    private var arpDecayMul = 0.9993f
    private var leadDecayMul = 0.9997f
    private var sidechainRecoverPerSample = 1f / (DEFAULT_SAMPLE_RATE * 0.16f)

    /**
     * Returns true if the synth is currently outputting or fading out non-zero audio.
     */
    fun isAudible(): Boolean = switchGain > 0.0005f && muteGain > 0.0005f

    /**
     * Resets fade gain to zero on app pause so resuming ramps in smoothly without a click,
     * while preserving song position and station.
     */
    fun onPause() {
        switchGain = 0f
        muteGain = 0f
        duckLpState = 0f
    }

    /**
     * Generates a single sample of radio music in approximately [-MUSIC_CEILING, +MUSIC_CEILING].
     * Zero allocations.
     */
    fun nextSample(
        desiredStation: RadioStation,
        isPlaying: Boolean,
        muted: Boolean,
    ): Float {
        // Check silent station switch before ramping muteGain upward so unmuting
        // after switching while muted never leaks a brief snippet of the old station.
        if (desiredStation != currentStation && muteGain <= 0.0005f) {
            switchGain = 0f
            switchToStation(desiredStation)
        }

        // Smooth mute envelope so pressing M never pops.
        val targetMute = if (muted) 0f else 1f
        if (muteGain < targetMute) {
            muteGain = (muteGain + muteStep).coerceAtMost(targetMute)
        } else if (muteGain > targetMute) {
            muteGain = (muteGain - muteStep).coerceAtLeast(targetMute)
        }

        // Smooth level-clear / pause / time-up ducking and gentle low-pass warmth
        // so fanfares and UI stay front-and-center while music remains audible.
        val targetDuck = if (isPlaying) 1f else DUCKED_GAIN
        if (duckGain < targetDuck) {
            duckGain = (duckGain + duckStep).coerceAtMost(targetDuck)
        } else if (duckGain > targetDuck) {
            duckGain = (duckGain - duckStep).coerceAtLeast(targetDuck)
        }

        val targetLpCutoff = if (isPlaying) 1f else PAUSE_LP_CUTOFF
        if (duckLpCutoff < targetLpCutoff) {
            duckLpCutoff = (duckLpCutoff + duckLpStep).coerceAtMost(targetLpCutoff)
        } else if (duckLpCutoff > targetLpCutoff) {
            duckLpCutoff = (duckLpCutoff - duckLpStep).coerceAtLeast(targetLpCutoff)
        }

        // Click-free switch / OFF crossfade state machine.
        if (desiredStation != currentStation) {
            switchGain = (switchGain - fadeOutStep).coerceAtLeast(0f)
            if (switchGain <= 0.0005f) {
                switchGain = 0f
                switchToStation(desiredStation)
            }
        } else if (currentStation != RadioStation.OFF) {
            if (!muted || muteGain > 0.0005f) {
                switchGain = (switchGain + fadeInStep).coerceAtMost(1f)
            }
        } else {
            switchGain = 0f
        }

        val track = activeTrack
        if (track == null || switchGain <= 0.0005f) {
            duckLpState = 0f
            return 0f
        }

        val raw = synthesizeTrackSample(track)
        val soft = tanh((raw * track.drive).toDouble()).toFloat()
        duckLpState += (soft - duckLpState) * duckLpCutoff
        val filtered = if (duckLpCutoff >= 0.999f) soft else duckLpState
        val gain = MUSIC_BASE_GAIN * switchGain * muteGain * duckGain
        return (filtered * gain).coerceIn(-MUSIC_CEILING, MUSIC_CEILING)
    }

    /**
     * Convenience helper for tests and offline rendering.
     */
    fun renderSamples(
        station: RadioStation,
        count: Int,
        isPlaying: Boolean = true,
        muted: Boolean = false,
    ): FloatArray {
        val out = FloatArray(count)
        for (i in 0 until count) {
            out[i] = nextSample(station, isPlaying, muted)
        }
        return out
    }

    private fun switchToStation(station: RadioStation) {
        currentStation = station
        val track = if (station == RadioStation.OFF) null else TRACKS[station]
        activeTrack = track

        // Clear all oscillator, filter, envelope, and delay states so no stale reverb leaks.
        stepIndex = 0
        stepSampleCounter = 0.0
        delayBuf.fill(0f)
        delayIdx = 0
        delayLp = 0f
        duckLpState = 0f

        kickPhase = 0.0
        kickEnv = 0f
        kickPitchEnv = 0f

        snareEnv = 0f
        snareTonePhase = 0.0
        snareToneEnv = 0f
        snareLp = 0f
        snareHp = 0f

        hatEnv = 0f
        hatLp = 0f
        hatHp = 0f

        tomPhase = 0.0
        tomEnv = 0f

        bassPhaseA = 0.0
        bassPhaseB = 0.0
        bassSubPhase = 0.0
        bassEnv = 0f
        bassSmoothEnv = 0f
        bassFilterEnv = 0f
        bassFilter = 0f
        bassSidechain = 1f

        for (i in 0 until 4) {
            padPhase[i] = 0.0
            padPhaseDetune[i] = 0.0
            padFreq[i] = 220.0
        }
        padVoiceCount = 0
        padEnv = 0f
        padSmoothEnv = 0f
        padFilter = 0f

        arpPhase = 0.0
        arpPhaseB = 0.0
        arpEnv = 0f
        arpSmoothEnv = 0f
        arpFilter = 0f

        leadPhase = 0.0
        leadPhaseB = 0.0
        leadVibPhase = 0.0
        leadEnv = 0f
        leadSmoothEnv = 0f
        leadFilter = 0f

        rng = 0x13579BDF xor ((station.ordinal + 1) * 0x9E3779B9.toInt())

        if (track != null) {
            samplesPerStep = sampleRate * 60.0 / (track.bpm * 4.0)
            // Dotted-8th or 8th delay locked to BPM, clamped inside ring buffer.
            delaySamples = (samplesPerStep * track.delaySteps).toInt().coerceIn(256, DELAY_BUFFER_SIZE - 1)
            kickDecayMul = decayMul(track.kickDecaySec)
            kickPitchDecayMul = decayMul(0.032f)
            snareDecayMul = decayMul(track.snareDecaySec)
            snareToneDecayMul = decayMul(0.045f)
            tomDecayMul = decayMul(0.14f)
            bassDecayMul = decayMul(track.bassDecaySec)
            bassFilterDecayMul = decayMul(track.bassFilterDecaySec)
            padDecayMul = decayMul(track.padDecaySec)
            arpDecayMul = decayMul(track.arpDecaySec)
            leadDecayMul = decayMul(track.leadDecaySec)
            sidechainRecoverPerSample = 1f / (sampleRate * track.sidechainRecoverSec).coerceAtLeast(1f)
            triggerStep(track, 0)
        }
    }

    private fun triggerStep(track: TrackData, step: Int) {
        val bar = step ushr 4 // 0..3

        // Kick
        val kickVel = track.kickPattern[step]
        if (kickVel > 0) {
            kickPhase = 0.0
            kickEnv = kickVel / 100f
            kickPitchEnv = 1f
            if (track.sidechainAmount > 0f) {
                bassSidechain = (1f - track.sidechainAmount).coerceIn(0.15f, 1f)
            }
        }

        // Snare / Rimshot
        val snareVel = track.snarePattern[step]
        if (snareVel > 0) {
            snareEnv = snareVel / 100f
            snareTonePhase = 0.0
            snareToneEnv = (snareVel / 100f) * 0.85f
        }

        // Hi-hat (positive = closed, negative = open)
        val hatVel = track.hatPattern[step]
        if (hatVel != 0) {
            val isOpen = hatVel < 0
            hatEnv = (if (isOpen) -hatVel else hatVel) / 100f
            hatDecayMul = decayMul(if (isOpen) 0.14f else track.closedHatDecaySec)
        }

        // Tom fill
        val tomMidi = track.tomPattern[step]
        if (tomMidi > 0) {
            tomPhase = 0.0
            tomBaseFreq = midiToHz(tomMidi)
            tomEnv = 0.72f
        }

        // Bass
        val bassMidi = track.bassNotes[step]
        if (bassMidi >= 0) {
            bassFreq = midiToHz(bassMidi)
            bassEnv = 1f
            bassFilterEnv = 1f
            if (track.retriggerBassPhase) {
                bassPhaseA = 0.0
                bassPhaseB = 0.0
                bassSubPhase = 0.0
            }
        }

        // Chord Pad / Stab
        val padVel = track.padPattern[step]
        if (padVel > 0) {
            val chord = track.chords[bar]
            padVoiceCount = chord.size.coerceAtMost(4)
            for (v in 0 until padVoiceCount) {
                padFreq[v] = midiToHz(chord[v])
            }
            padEnv = padVel / 100f
        }

        // Arpeggio / Pluck
        val arpMidi = track.arpNotes[step]
        if (arpMidi >= 0) {
            arpFreq = midiToHz(arpMidi)
            arpEnv = 1f
        }

        // Lead melody
        val leadMidi = track.leadNotes[step]
        if (leadMidi >= 0) {
            leadFreq = midiToHz(leadMidi)
            leadEnv = 1f
        }
    }

    private fun synthesizeTrackSample(track: TrackData): Float {
        // Advance step clock
        stepSampleCounter += 1.0
        if (stepSampleCounter >= samplesPerStep) {
            stepSampleCounter -= samplesPerStep
            stepIndex = (stepIndex + 1) and (TOTAL_STEPS - 1)
            triggerStep(track, stepIndex)
        }

        // Shared white noise for percussion
        rng = xorshift32(rng)
        val white = ((rng and 0xFFFF) / 32767.5f) - 1f

        // 1. Drums
        var drumOut = 0f
        if (kickEnv > 0.0008f) {
            val kFreq = track.kickBaseHz + track.kickSweepHz * kickPitchEnv
            kickPhase += kFreq * invSampleRate
            if (kickPhase >= 1.0) kickPhase -= 1.0
            val click = if (kickPitchEnv > 0.55f) (kickPitchEnv - 0.55f) * 0.8f else 0f
            drumOut += (sin(kickPhase * TWO_PI).toFloat() + click * white * 0.25f) * kickEnv * track.kickGain
            kickEnv *= kickDecayMul
            kickPitchEnv *= kickPitchDecayMul
        }

        if (snareEnv > 0.0008f) {
            snareLp += (white - snareLp) * track.snareBrightCutoff
            snareHp += (snareLp - snareHp) * 0.16f
            val bodyNoise = snareLp - snareHp
            var snare = bodyNoise * snareEnv
            if (snareToneEnv > 0.001f) {
                snareTonePhase += track.snareToneHz * invSampleRate
                if (snareTonePhase >= 1.0) snareTonePhase -= 1.0
                snare += sin(snareTonePhase * TWO_PI).toFloat() * snareToneEnv * track.snareToneMix
                snareToneEnv *= snareToneDecayMul
            }
            drumOut += snare * track.snareGain
            snareEnv *= snareDecayMul
        }

        if (hatEnv > 0.0008f) {
            hatLp += (white - hatLp) * 0.88f
            hatHp += (hatLp - hatHp) * 0.45f
            val crisp = hatLp - hatHp
            drumOut += crisp * hatEnv * track.hatGain
            hatEnv *= hatDecayMul
        }

        if (tomEnv > 0.0008f) {
            tomPhase += (tomBaseFreq * (0.72 + 0.55 * tomEnv)) * invSampleRate
            if (tomPhase >= 1.0) tomPhase -= 1.0
            drumOut += sin(tomPhase * TWO_PI).toFloat() * tomEnv * 0.42f
            tomEnv *= tomDecayMul
        }

        // 2. Bass
        var bassOut = 0f
        if (bassSidechain < 1f) {
            bassSidechain = (bassSidechain + sidechainRecoverPerSample).coerceAtMost(1f)
        }
        if (bassEnv > 0.0008f || bassSmoothEnv > 0.0008f) {
            bassPhaseA += bassFreq * invSampleRate
            bassPhaseB += bassFreq * 1.005 * invSampleRate
            bassSubPhase += bassFreq * 0.5 * invSampleRate
            if (bassPhaseA >= 1.0) bassPhaseA -= 1.0
            if (bassPhaseB >= 1.0) bassPhaseB -= 1.0
            if (bassSubPhase >= 1.0) bassSubPhase -= 1.0

            val osc = when (track.bassWave) {
                BassWave.SAW_SUB -> {
                    saw(bassPhaseA) * 0.44f + saw(bassPhaseB) * 0.28f + sin(bassSubPhase * TWO_PI).toFloat() * 0.42f
                }
                BassWave.SOFT_SUB -> {
                    sin(bassPhaseA * TWO_PI).toFloat() * 0.58f +
                        triangle(bassPhaseA) * 0.28f +
                        sin(bassSubPhase * TWO_PI).toFloat() * 0.28f
                }
                BassWave.PULSE_ROLL -> {
                    square(bassPhaseA, 0.36) * 0.42f + saw(bassPhaseB) * 0.32f + sin(bassSubPhase * TWO_PI).toFloat() * 0.32f
                }
                BassWave.ACID_BASS -> {
                    val res = saw(bassPhaseA) * 0.65f + square(bassPhaseA, 0.22) * 0.35f
                    res + sin(bassSubPhase * TWO_PI).toFloat() * 0.45f
                }
            }
            val cutoff = (track.bassBaseCutoff + bassFilterEnv * track.bassEnvCutoff).coerceIn(0.03f, 0.65f)
            bassFilter += (osc - bassFilter) * cutoff
            bassSmoothEnv += (bassEnv - bassSmoothEnv) * 0.045f
            val acidBoost = if (track.bassWave == BassWave.ACID_BASS) 1.25f else 1f
            bassOut = bassFilter * bassSmoothEnv * bassSidechain * track.bassGain * acidBoost
            bassEnv *= bassDecayMul
            bassFilterEnv *= bassFilterDecayMul
        }

        // 3. Pad / Chords
        var padOut = 0f
        if ((padEnv > 0.0008f || padSmoothEnv > 0.0008f) && padVoiceCount > 0) {
            var sum = 0f
            for (v in 0 until padVoiceCount) {
                val f = padFreq[v]
                val pA = (padPhase[v] + f * invSampleRate).let { if (it >= 1.0) it - 1.0 else it }
                val pB = (padPhaseDetune[v] + f * 1.007 * invSampleRate).let { if (it >= 1.0) it - 1.0 else it }
                padPhase[v] = pA
                padPhaseDetune[v] = pB
                sum += when (track.padWave) {
                    PadWave.WARM_SAW -> (saw(pA) * 0.55f + saw(pB) * 0.45f)
                    PadWave.MELLOW_EP -> (sin(pA * TWO_PI).toFloat() * 0.68f + triangle(pB) * 0.32f)
                    PadWave.BRIGHT_STAB -> (saw(pA) * 0.50f + square(pB, 0.42) * 0.50f)
                }
            }
            val norm = sum / padVoiceCount.toFloat()
            padFilter += (norm - padFilter) * (track.padBaseCutoff + padEnv * track.padEnvCutoff).coerceIn(0.04f, 0.52f)
            padSmoothEnv += (padEnv - padSmoothEnv) * 0.018f
            padOut = padFilter * padSmoothEnv * bassSidechain * track.padGain
            padEnv *= padDecayMul
        }

        // 4. Arpeggio / Pluck (fed into delay)
        var arpOut = 0f
        if (arpEnv > 0.0008f || arpSmoothEnv > 0.0008f) {
            arpPhase += arpFreq * invSampleRate
            arpPhaseB += arpFreq * 2.0 * invSampleRate
            if (arpPhase >= 1.0) arpPhase -= 1.0
            if (arpPhaseB >= 1.0) arpPhaseB -= 1.0

            val osc = when (track.arpWave) {
                LeadWave.PULSE_BRIGHT -> square(arpPhase, 0.30) * 0.58f + triangle(arpPhase) * 0.42f
                LeadWave.BELL_PLUCK -> {
                    sin(arpPhase * TWO_PI).toFloat() * 0.72f +
                        sin(arpPhaseB * TWO_PI).toFloat() * 0.35f * arpEnv
                }
                LeadWave.SAW_LEAD -> saw(arpPhase) * 0.55f + square(arpPhase, 0.40) * 0.45f
            }
            val cut = (track.arpCutoff + arpEnv * 0.28f).coerceIn(0.06f, 0.68f)
            arpFilter += (osc - arpFilter) * cut
            arpSmoothEnv += (arpEnv - arpSmoothEnv) * 0.055f
            arpOut = arpFilter * arpSmoothEnv * track.arpGain
            arpEnv *= arpDecayMul
        }

        // 5. Lead melody (fed into delay)
        var leadOut = 0f
        if (leadEnv > 0.0008f || leadSmoothEnv > 0.0008f) {
            leadVibPhase += 5.2 * invSampleRate
            if (leadVibPhase >= 1.0) leadVibPhase -= 1.0
            val vib = 1.0 + track.leadVibrato * sin(leadVibPhase * TWO_PI)
            val f = leadFreq * vib
            leadPhase += f * invSampleRate
            leadPhaseB += f * 1.006 * invSampleRate
            if (leadPhase >= 1.0) leadPhase -= 1.0
            if (leadPhaseB >= 1.0) leadPhaseB -= 1.0

            val osc = when (track.leadWave) {
                LeadWave.SAW_LEAD -> saw(leadPhase) * 0.52f + saw(leadPhaseB) * 0.48f
                LeadWave.PULSE_BRIGHT -> square(leadPhase, 0.38) * 0.62f + triangle(leadPhaseB) * 0.38f
                LeadWave.BELL_PLUCK -> {
                    sin(leadPhase * TWO_PI).toFloat() * 0.70f +
                        sin(leadPhase * 2.0 * TWO_PI).toFloat() * 0.30f * leadEnv
                }
            }
            val cut = (track.leadCutoff + leadEnv * 0.22f).coerceIn(0.06f, 0.65f)
            leadFilter += (osc - leadFilter) * cut
            leadSmoothEnv += (leadEnv - leadSmoothEnv) * 0.032f
            leadOut = leadFilter * leadSmoothEnv * track.leadGain
            leadEnv *= leadDecayMul
        }

        // 6. Slapback / Dotted-8th Echo on arp + lead (gives lush synthwave space)
        val send = arpOut * 0.75f + leadOut * 0.90f
        val readIdx = (delayIdx - delaySamples) and (DELAY_BUFFER_SIZE - 1)
        val delayedRaw = delayBuf[readIdx]
        delayLp += (delayedRaw - delayLp) * 0.34f
        delayBuf[delayIdx] = send + delayLp * track.delayFeedback
        delayIdx = (delayIdx + 1) and (DELAY_BUFFER_SIZE - 1)

        return drumOut + bassOut + padOut + arpOut + leadOut + delayLp * track.delayMix
    }

    private fun decayMul(decaySec: Float): Float {
        if (decaySec <= 0.001f) return 0.5f
        return exp(-4.6 / (sampleRate * decaySec.toDouble())).toFloat()
    }

    private enum class BassWave { SAW_SUB, SOFT_SUB, PULSE_ROLL, ACID_BASS }
    private enum class PadWave { WARM_SAW, MELLOW_EP, BRIGHT_STAB }
    private enum class LeadWave { PULSE_BRIGHT, BELL_PLUCK, SAW_LEAD }

    private class TrackData(
        val bpm: Int,
        val chords: Array<IntArray>,
        val bassNotes: IntArray,
        val arpNotes: IntArray,
        val leadNotes: IntArray,
        val kickPattern: IntArray,
        val snarePattern: IntArray,
        val hatPattern: IntArray,
        val padPattern: IntArray,
        val tomPattern: IntArray,
        val bassWave: BassWave,
        val padWave: PadWave,
        val arpWave: LeadWave,
        val leadWave: LeadWave,
        val kickBaseHz: Double,
        val kickSweepHz: Double,
        val kickDecaySec: Float,
        val kickGain: Float,
        val snareDecaySec: Float,
        val snareToneHz: Double,
        val snareToneMix: Float,
        val snareBrightCutoff: Float,
        val snareGain: Float,
        val closedHatDecaySec: Float,
        val hatGain: Float,
        val bassDecaySec: Float,
        val bassFilterDecaySec: Float,
        val bassBaseCutoff: Float,
        val bassEnvCutoff: Float,
        val bassGain: Float,
        val retriggerBassPhase: Boolean,
        val sidechainAmount: Float,
        val sidechainRecoverSec: Float,
        val padDecaySec: Float,
        val padBaseCutoff: Float,
        val padEnvCutoff: Float,
        val padGain: Float,
        val arpDecaySec: Float,
        val arpCutoff: Float,
        val arpGain: Float,
        val leadDecaySec: Float,
        val leadCutoff: Float,
        val leadVibrato: Double,
        val leadGain: Float,
        val delaySteps: Double,
        val delayFeedback: Float,
        val delayMix: Float,
        val drive: Float,
    )

    companion object {
        const val DEFAULT_SAMPLE_RATE = 22050
        private const val TOTAL_STEPS = 64
        private const val DELAY_BUFFER_SIZE = 16384
        private const val TWO_PI = 2.0 * PI

        private const val FADE_OUT_SEC = 0.035f
        private const val FADE_IN_SEC = 0.045f
        private const val MUTE_FADE_SEC = 0.025f
        private const val DUCK_FADE_SEC = 0.14f

        const val MUSIC_BASE_GAIN = 0.21f
        const val MUSIC_CEILING = 0.25f
        const val DUCKED_GAIN = 0.50f
        internal const val PAUSE_LP_CUTOFF = 0.28f

        private val TRACKS: Map<RadioStation, TrackData> = mapOf(
            RadioStation.SYNTHWAVE_DRIVE to buildSynthwaveDrive(),
            RadioStation.TOKYO_RAIN to buildTokyoRain(),
            RadioStation.TURBO_PULSE to buildTurboPulse(),
            RadioStation.MIDNIGHT_BASS to buildMidnightBass(),
        )

        /**
         * Station 1: Synthwave Drive (118 BPM, A minor: Am - F - C - G).
         * Classic 80s highway pulse with sidechained saw bass, shimmering 16th arp,
         * gated snare, and nostalgic lead hook.
         */
        private fun buildSynthwaveDrive(): TrackData {
            val chords = arrayOf(
                intArrayOf(57, 60, 64), // Am
                intArrayOf(53, 57, 60), // F
                intArrayOf(55, 60, 64), // C/G
                intArrayOf(55, 59, 62), // G
            )
            val roots = intArrayOf(33, 29, 36, 31) // A1, F1, C2, G1
            val bass = IntArray(64) { -1 }
            val arp = IntArray(64) { -1 }
            val lead = IntArray(64) { -1 }
            val kick = IntArray(64)
            val snare = IntArray(64)
            val hat = IntArray(64)
            val pad = IntArray(64)
            val tom = IntArray(64)

            val arpOrder = intArrayOf(0, 1, 2, 1, 0, 2, 1, 2)
            for (bar in 0 until 4) {
                val base = bar * 16
                val chord = chords[bar]
                pad[base] = 88
                for (s in 0 until 16) {
                    val idx = base + s
                    if (s % 2 == 0) {
                        bass[idx] = if (s == 14) roots[bar] + 12 else roots[bar]
                    }
                    if (s % 4 == 0) kick[idx] = 95
                    if (s == 4 || s == 12) snare[idx] = 85
                    hat[idx] = when {
                        s % 4 == 2 -> -62 // open offbeat hat
                        s % 2 == 1 -> 38
                        else -> 0
                    }
                    val chordTone = chord[arpOrder[s % arpOrder.size]]
                    arp[idx] = chordTone + 12
                }
            }
            // Bar 4 nostalgic tom fill leading back into bar 1
            tom[61] = 55; tom[62] = 52; tom[63] = 48

            // Catchy synthwave hook melody
            lead[0] = 76; lead[4] = 74; lead[6] = 72; lead[8] = 69; lead[12] = 72
            lead[16] = 69; lead[20] = 72; lead[24] = 77; lead[28] = 76
            lead[32] = 79; lead[38] = 76; lead[40] = 72; lead[44] = 74
            lead[48] = 74; lead[52] = 71; lead[56] = 67; lead[60] = 71

            return TrackData(
                bpm = RadioStation.SYNTHWAVE_DRIVE.bpm,
                chords = chords,
                bassNotes = bass,
                arpNotes = arp,
                leadNotes = lead,
                kickPattern = kick,
                snarePattern = snare,
                hatPattern = hat,
                padPattern = pad,
                tomPattern = tom,
                bassWave = BassWave.SAW_SUB,
                padWave = PadWave.WARM_SAW,
                arpWave = LeadWave.PULSE_BRIGHT,
                leadWave = LeadWave.SAW_LEAD,
                kickBaseHz = 48.0,
                kickSweepHz = 115.0,
                kickDecaySec = 0.22f,
                kickGain = 0.78f,
                snareDecaySec = 0.17f,
                snareToneHz = 185.0,
                snareToneMix = 0.45f,
                snareBrightCutoff = 0.62f,
                snareGain = 0.52f,
                closedHatDecaySec = 0.045f,
                hatGain = 0.22f,
                bassDecaySec = 0.24f,
                bassFilterDecaySec = 0.14f,
                bassBaseCutoff = 0.09f,
                bassEnvCutoff = 0.28f,
                bassGain = 0.52f,
                retriggerBassPhase = true,
                sidechainAmount = 0.55f,
                sidechainRecoverSec = 0.16f,
                padDecaySec = 2.0f,
                padBaseCutoff = 0.08f,
                padEnvCutoff = 0.14f,
                padGain = 0.28f,
                arpDecaySec = 0.12f,
                arpCutoff = 0.26f,
                arpGain = 0.24f,
                leadDecaySec = 0.52f,
                leadCutoff = 0.22f,
                leadVibrato = 0.005,
                leadGain = 0.30f,
                delaySteps = 3.0,
                delayFeedback = 0.34f,
                delayMix = 0.24f,
                drive = 1.15f,
            )
        }

        /**
         * Station 2: Tokyo Rain (96 BPM, D minor: Dm7 - Bbmaj7 - Gm7 - A7sus4).
         * Chill late-night rain cruise with warm EP chords, deep sub bass,
         * echoing bell raindrops, and relaxed rimshot groove.
         */
        private fun buildTokyoRain(): TrackData {
            val chords = arrayOf(
                intArrayOf(50, 53, 57, 60), // Dm7
                intArrayOf(46, 50, 53, 57), // Bbmaj7
                intArrayOf(43, 46, 50, 53), // Gm7
                intArrayOf(45, 50, 52, 55), // A7sus4
            )
            val roots = intArrayOf(38, 34, 31, 33) // D2, Bb1, G1, A1
            val bass = IntArray(64) { -1 }
            val arp = IntArray(64) { -1 }
            val lead = IntArray(64) { -1 }
            val kick = IntArray(64)
            val snare = IntArray(64)
            val hat = IntArray(64)
            val pad = IntArray(64)
            val tom = IntArray(64)

            for (bar in 0 until 4) {
                val base = bar * 16
                val chord = chords[bar]
                pad[base] = 92
                pad[base + 10] = 56
                bass[base] = roots[bar]
                bass[base + 10] = roots[bar]
                if (bar % 2 == 1) bass[base + 14] = roots[bar] + 7

                kick[base] = 84
                kick[base + 10] = 68
                snare[base + 4] = 62
                snare[base + 12] = 66
                for (s in 0 until 16) {
                    hat[base + s] = when {
                        s % 4 == 2 -> 42
                        s % 2 == 0 -> 24
                        else -> 16
                    }
                }
                // Delicate sparse raindrop arpeggio
                arp[base + 2] = chord[2] + 24
                arp[base + 6] = chord[1] + 24
                arp[base + 11] = chord[3 % chord.size] + 24
                arp[base + 14] = chord[0] + 24
            }

            lead[0] = 81; lead[6] = 77; lead[11] = 76; lead[14] = 74
            lead[16] = 77; lead[22] = 74; lead[26] = 69; lead[30] = 72
            lead[34] = 74; lead[38] = 70; lead[43] = 79; lead[46] = 77
            lead[48] = 76; lead[52] = 74; lead[56] = 69; lead[60] = 67

            return TrackData(
                bpm = RadioStation.TOKYO_RAIN.bpm,
                chords = chords,
                bassNotes = bass,
                arpNotes = arp,
                leadNotes = lead,
                kickPattern = kick,
                snarePattern = snare,
                hatPattern = hat,
                padPattern = pad,
                tomPattern = tom,
                bassWave = BassWave.SOFT_SUB,
                padWave = PadWave.MELLOW_EP,
                arpWave = LeadWave.BELL_PLUCK,
                leadWave = LeadWave.BELL_PLUCK,
                kickBaseHz = 44.0,
                kickSweepHz = 82.0,
                kickDecaySec = 0.28f,
                kickGain = 0.78f,
                snareDecaySec = 0.085f,
                snareToneHz = 420.0,
                snareToneMix = 0.65f,
                snareBrightCutoff = 0.44f,
                snareGain = 0.46f,
                closedHatDecaySec = 0.036f,
                hatGain = 0.22f,
                bassDecaySec = 0.88f,
                bassFilterDecaySec = 0.40f,
                bassBaseCutoff = 0.09f,
                bassEnvCutoff = 0.16f,
                bassGain = 0.74f,
                retriggerBassPhase = false,
                sidechainAmount = 0.20f,
                sidechainRecoverSec = 0.22f,
                padDecaySec = 2.8f,
                padBaseCutoff = 0.12f,
                padEnvCutoff = 0.12f,
                padGain = 0.58f,
                arpDecaySec = 0.30f,
                arpCutoff = 0.44f,
                arpGain = 0.30f,
                leadDecaySec = 0.72f,
                leadCutoff = 0.38f,
                leadVibrato = 0.002,
                leadGain = 0.38f,
                delaySteps = 3.0,
                delayFeedback = 0.48f,
                delayMix = 0.36f,
                drive = 1.55f,
            )
        }

        /**
         * Station 3: Turbo Pulse (134 BPM, E minor: Em - C - D - Bm).
         * High-octane arcade chase with fast octave-jumping 16th bass,
         * syncopated brass stabs, and blazing retro square lead.
         */
        private fun buildTurboPulse(): TrackData {
            val chords = arrayOf(
                intArrayOf(52, 55, 59), // Em
                intArrayOf(48, 52, 55), // C
                intArrayOf(50, 54, 57), // D
                intArrayOf(47, 50, 54), // Bm
            )
            val roots = intArrayOf(40, 36, 38, 35) // E2, C2, D2, B1
            val bass = IntArray(64) { -1 }
            val arp = IntArray(64) { -1 }
            val lead = IntArray(64) { -1 }
            val kick = IntArray(64)
            val snare = IntArray(64)
            val hat = IntArray(64)
            val pad = IntArray(64)
            val tom = IntArray(64)

            val stabSteps = intArrayOf(0, 3, 6, 10, 14)
            for (bar in 0 until 4) {
                val base = bar * 16
                val chord = chords[bar]
                val root = roots[bar]
                for (st in stabSteps) pad[base + st] = 74
                for (s in 0 until 16) {
                    val idx = base + s
                    // Rolling octave-bounce 16th bassline
                    bass[idx] = if (s % 2 == 0) root else root + 12
                    if (s % 4 == 0) kick[idx] = 100
                    if (s == 4 || s == 12) snare[idx] = 94
                    hat[idx] = when {
                        s % 4 == 2 -> -78
                        s % 2 == 1 -> 44
                        else -> 0
                    }
                    arp[idx] = chord[(s + bar) % chord.size] + 12
                }
            }
            // Double-kick turbo turnaround at end of bar 4
            kick[62] = 88

            // Driving arcade melody
            lead[0] = 76; lead[2] = 79; lead[4] = 83; lead[6] = 81; lead[8] = 79; lead[10] = 76; lead[12] = 74; lead[14] = 76
            lead[16] = 79; lead[18] = 76; lead[20] = 72; lead[22] = 76; lead[24] = 79; lead[28] = 84
            lead[32] = 81; lead[34] = 78; lead[36] = 74; lead[38] = 78; lead[40] = 81; lead[44] = 83
            lead[48] = 83; lead[50] = 81; lead[52] = 78; lead[54] = 76; lead[56] = 74; lead[60] = 78

            return TrackData(
                bpm = RadioStation.TURBO_PULSE.bpm,
                chords = chords,
                bassNotes = bass,
                arpNotes = arp,
                leadNotes = lead,
                kickPattern = kick,
                snarePattern = snare,
                hatPattern = hat,
                padPattern = pad,
                tomPattern = tom,
                bassWave = BassWave.PULSE_ROLL,
                padWave = PadWave.BRIGHT_STAB,
                arpWave = LeadWave.SAW_LEAD,
                leadWave = LeadWave.PULSE_BRIGHT,
                kickBaseHz = 54.0,
                kickSweepHz = 135.0,
                kickDecaySec = 0.16f,
                kickGain = 0.80f,
                snareDecaySec = 0.14f,
                snareToneHz = 210.0,
                snareToneMix = 0.50f,
                snareBrightCutoff = 0.72f,
                snareGain = 0.56f,
                closedHatDecaySec = 0.036f,
                hatGain = 0.25f,
                bassDecaySec = 0.13f,
                bassFilterDecaySec = 0.09f,
                bassBaseCutoff = 0.12f,
                bassEnvCutoff = 0.36f,
                bassGain = 0.50f,
                retriggerBassPhase = true,
                sidechainAmount = 0.48f,
                sidechainRecoverSec = 0.11f,
                padDecaySec = 0.24f,
                padBaseCutoff = 0.14f,
                padEnvCutoff = 0.26f,
                padGain = 0.28f,
                arpDecaySec = 0.09f,
                arpCutoff = 0.30f,
                arpGain = 0.20f,
                leadDecaySec = 0.28f,
                leadCutoff = 0.32f,
                leadVibrato = 0.006,
                leadGain = 0.30f,
                delaySteps = 2.0,
                delayFeedback = 0.26f,
                delayMix = 0.18f,
                drive = 1.25f,
            )
        }

        /**
         * Station 4: Midnight Bass (108 BPM, F# minor: F#m - D - E - C#m).
         * Dark electro-cyberpunk bass cruiser with funky acid bassline,
         * syncopated breakbeat, ominous drone pad, and sparse metallic plucks.
         */
        private fun buildMidnightBass(): TrackData {
            val chords = arrayOf(
                intArrayOf(54, 57, 61), // F#m
                intArrayOf(50, 54, 57), // D
                intArrayOf(52, 56, 59), // E
                intArrayOf(49, 52, 56), // C#m
            )
            val roots = intArrayOf(42, 38, 40, 37) // F#2, D2, E2, C#2
            val bass = IntArray(64) { -1 }
            val arp = IntArray(64) { -1 }
            val lead = IntArray(64) { -1 }
            val kick = IntArray(64)
            val snare = IntArray(64)
            val hat = IntArray(64)
            val pad = IntArray(64)
            val tom = IntArray(64)

            val bassGrooveSteps = intArrayOf(0, 2, 3, 6, 8, 10, 11, 14)
            for (bar in 0 until 4) {
                val base = bar * 16
                val chord = chords[bar]
                val root = roots[bar]
                pad[base] = 76
                for (gs in bassGrooveSteps) {
                    bass[base + gs] = when (gs) {
                        3 -> root + 12
                        10 -> root + 7
                        14 -> root + 10
                        else -> root
                    }
                }
                // Syncopated electro breakbeat
                kick[base] = 98
                kick[base + 6] = 84
                kick[base + 10] = 92
                snare[base + 4] = 92
                snare[base + 12] = 90
                snare[base + 15] = 42 // ghost snare

                for (s in 0 until 16) {
                    hat[base + s] = when {
                        s == 2 || s == 14 -> -54
                        s % 2 == 0 -> 34
                        else -> 20
                    }
                }
                // Sparse dark pluck accents
                arp[base + 1] = chord[0] + 12
                arp[base + 5] = chord[2] + 12
                arp[base + 9] = chord[1] + 12
                arp[base + 13] = chord[2] + 24
            }

            // Moody slow lead swells in F# minor
            lead[0] = 73; lead[8] = 69; lead[16] = 71; lead[24] = 69
            lead[32] = 76; lead[40] = 73; lead[48] = 71; lead[56] = 68

            return TrackData(
                bpm = RadioStation.MIDNIGHT_BASS.bpm,
                chords = chords,
                bassNotes = bass,
                arpNotes = arp,
                leadNotes = lead,
                kickPattern = kick,
                snarePattern = snare,
                hatPattern = hat,
                padPattern = pad,
                tomPattern = tom,
                bassWave = BassWave.ACID_BASS,
                padWave = PadWave.WARM_SAW,
                arpWave = LeadWave.BELL_PLUCK,
                leadWave = LeadWave.SAW_LEAD,
                kickBaseHz = 42.0,
                kickSweepHz = 128.0,
                kickDecaySec = 0.24f,
                kickGain = 0.86f,
                snareDecaySec = 0.16f,
                snareToneHz = 165.0,
                snareToneMix = 0.50f,
                snareBrightCutoff = 0.58f,
                snareGain = 0.56f,
                closedHatDecaySec = 0.030f,
                hatGain = 0.20f,
                bassDecaySec = 0.20f,
                bassFilterDecaySec = 0.11f,
                bassBaseCutoff = 0.08f,
                bassEnvCutoff = 0.42f,
                bassGain = 0.60f,
                retriggerBassPhase = true,
                sidechainAmount = 0.60f,
                sidechainRecoverSec = 0.17f,
                padDecaySec = 2.4f,
                padBaseCutoff = 0.055f,
                padEnvCutoff = 0.08f,
                padGain = 0.30f,
                arpDecaySec = 0.15f,
                arpCutoff = 0.28f,
                arpGain = 0.22f,
                leadDecaySec = 0.85f,
                leadCutoff = 0.16f,
                leadVibrato = 0.008,
                leadGain = 0.26f,
                delaySteps = 3.0,
                delayFeedback = 0.42f,
                delayMix = 0.28f,
                drive = 1.32f,
            )
        }

        private fun midiToHz(midi: Int): Double = 440.0 * 2.0.pow((midi - 69.0) / 12.0)

        private fun saw(phase: Double): Float = (phase * 2.0 - 1.0).toFloat()

        private fun triangle(phase: Double): Float =
            (if (phase < 0.5) phase * 4.0 - 1.0 else 3.0 - phase * 4.0).toFloat()

        // Mean-centered pulse wave eliminates DC offset at asymmetric duty cycles.
        private fun square(phase: Double, duty: Double = 0.5): Float =
            ((if (phase < duty) 1.0 - duty else -duty) * 2.0).toFloat()

        private fun xorshift32(state: Int): Int {
            var x = state
            x = x xor (x shl 13)
            x = x xor (x ushr 17)
            x = x xor (x shl 5)
            return x
        }
    }
}
