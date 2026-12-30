package com.happypuppy.neonapex.audio

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.audio.AudioDevice
import com.badlogic.gdx.audio.Sound
import com.badlogic.gdx.files.FileHandle
import com.badlogic.gdx.utils.Disposable
import com.happypuppy.neonapex.sim.RadioStation
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Identifiers for every procedural SFX channel tracked by [SfxRateLimiter].
 */
internal enum class SfxId {
    BOOST_PAD,
    CHECKPOINT,
    COLLISION,
    LOW_TIME_TICK,
    LOW_TIME_URGENT,
    LAP_COMPLETE,
    LEVEL_CLEAR,
    TIME_UP,
    UI_TAP,
    UI_CONFIRM,
    UI_BACK,
    COUNTDOWN_TICK,
    COUNTDOWN_GO,
    LAUNCH_BOOST,
    DRIFT_HISS,
    NEAR_MISS,
    SLIPSTREAM,
    MEDAL_REVEAL,
    GUARDRAIL_SCRAPE,
}

/**
 * Zero-allocation per-SFX cooldown and concurrency guard using fixed primitive arrays.
 */
internal class SfxRateLimiter(
    val maxConcurrentPerSfx: Int = SoundEngine.MAX_CONCURRENT_SAME_SFX,
    val cooldownMs: Long = SoundEngine.DEFAULT_SFX_COOLDOWN_MS,
) {
    init {
        require(maxConcurrentPerSfx > 0) { "maxConcurrentPerSfx must be positive, was $maxConcurrentPerSfx" }
        require(cooldownMs >= 0L) { "cooldownMs must be non-negative, was $cooldownMs" }
    }

    private val sfxCount = SfxId.entries.size
    private val lastPlayMs = LongArray(sfxCount) { NEVER_PLAYED }
    private val activeEndMs = LongArray(sfxCount * maxConcurrentPerSfx) { NEVER_PLAYED }

    @Synchronized
    fun tryAcquire(id: SfxId, nowMs: Long, durationMs: Long): Boolean {
        val idx = id.ordinal
        val prev = lastPlayMs[idx]
        if (prev != NEVER_PLAYED && nowMs >= prev && nowMs - prev < cooldownMs) {
            return false
        }

        val base = idx * maxConcurrentPerSfx
        var freeOffset = -1
        for (slot in 0 until maxConcurrentPerSfx) {
            val end = activeEndMs[base + slot]
            if (end == NEVER_PLAYED || end <= nowMs) {
                freeOffset = slot
                break
            }
        }
        if (freeOffset < 0) return false

        val safeDuration = durationMs.coerceAtLeast(1L)
        activeEndMs[base + freeOffset] = nowMs + safeDuration
        lastPlayMs[idx] = nowMs
        return true
    }

    private companion object {
        const val NEVER_PLAYED = Long.MIN_VALUE
    }
}

/**
 * Edge-triggered pause/resume gate owned exclusively by the `NeonApexAudio` thread so
 * [AudioDevice.pause] and [AudioDevice.resume] are each invoked once per pause transition
 * and never race [AudioDevice.writeSamples].
 */
internal class AudioDevicePauseGate {
    var isDevicePaused: Boolean = false
        private set

    inline fun sync(
        wantPaused: Boolean,
        onPause: () -> Unit,
        onResume: () -> Unit,
    ) {
        if (wantPaused) {
            if (!isDevicePaused) {
                onPause()
                isDevicePaused = true
            }
        } else {
            if (isDevicePaused) {
                onResume()
                isDevicePaused = false
            }
        }
    }
}

/**
 * Pure Kotlin + LibGDX procedural arcade sound engine with zero external asset files.
 *
 * Synthesizes 22050 Hz mono 16-bit PCM WAV sound effects into local temp files
 * loaded via [Gdx.audio.newSound], and streams a continuous low-latency engine hum
 * with nitro boost, drift tire hiss, and slipstream shimmer layers mixed with the
 * procedural [RadioSynth] soundtrack on a lightweight daemon thread via [AudioDevice].
 *
 * All audio hardware initialization and playback calls are guarded so headless
 * tests, audio-less emulators, or denied audio devices never crash.
 */
class SoundEngine : Disposable {

    private var boostPadSound: Sound? = null
    private var checkpointSound: Sound? = null
    private var collisionSound: Sound? = null
    private var lowTimeTickSound: Sound? = null
    private var lowTimeUrgentSound: Sound? = null
    private var lapCompleteSound: Sound? = null
    private var levelClearSound: Sound? = null
    private var timeUpSound: Sound? = null
    private var uiTapSound: Sound? = null
    private var uiConfirmSound: Sound? = null
    private var uiBackSound: Sound? = null
    private var countdownTickSound: Sound? = null
    private var countdownGoSound: Sound? = null
    private var launchBoostSound: Sound? = null
    private var nearMissSound: Sound? = null
    private var slipstreamSound: Sound? = null
    private var medalBronzeSound: Sound? = null
    private var medalSilverSound: Sound? = null
    private var medalGoldSound: Sound? = null
    private var medalApexSound: Sound? = null
    private var guardrailScrapeSound: Sound? = null

    private var audioDevice: AudioDevice? = null
    private var audioThread: Thread? = null
    private val radioSynth = RadioSynth(SAMPLE_RATE)
    private val rateLimiter = SfxRateLimiter()

    // Lock-free engine & radio parameters updated from the render thread (zero allocations).
    @Volatile
    private var targetSpeedRatio: Float = 0f

    @Volatile
    private var targetBoosting: Boolean = false

    @Volatile
    private var targetDrifting: Boolean = false

    @Volatile
    private var targetSlipstreaming: Boolean = false

    @Volatile
    private var targetPlaying: Boolean = false

    @Volatile
    private var targetMuted: Boolean = false

    @Volatile
    private var targetRadioStation: RadioStation = RadioStation.OFF

    @Volatile
    private var targetMusicVolume: Float = 0.85f

    @Volatile
    private var targetSfxVolume: Float = 0.90f

    @Volatile
    private var paused: Boolean = false

    @Volatile
    private var running: Boolean = false

    @Volatile
    private var disposed: Boolean = false

    init {
        initSfx()
        initEngineLoop()
    }

    private fun initSfx() {
        try {
            val audio = Gdx.audio ?: return
            val files = Gdx.files ?: return
            if (!files.isLocalStorageAvailable) return

            boostPadSound = writeWavAndLoadSound(audio, files, "boost_pad", synthesizeBoostPad())
            checkpointSound = writeWavAndLoadSound(audio, files, "checkpoint", synthesizeCheckpoint())
            collisionSound = writeWavAndLoadSound(audio, files, "collision", synthesizeCollision())
            lowTimeTickSound = writeWavAndLoadSound(audio, files, "low_time_tick", synthesizeLowTimeTick(urgent = false))
            lowTimeUrgentSound = writeWavAndLoadSound(audio, files, "low_time_urgent", synthesizeLowTimeTick(urgent = true))
            lapCompleteSound = writeWavAndLoadSound(audio, files, "lap_complete", synthesizeLapComplete())
            levelClearSound = writeWavAndLoadSound(audio, files, "level_clear", synthesizeLevelClear())
            timeUpSound = writeWavAndLoadSound(audio, files, "time_up", synthesizeTimeUp())
            uiTapSound = writeWavAndLoadSound(audio, files, "ui_tap", synthesizeUiTap())
            uiConfirmSound = writeWavAndLoadSound(audio, files, "ui_confirm", synthesizeUiConfirm())
            uiBackSound = writeWavAndLoadSound(audio, files, "ui_back", synthesizeUiBack())
            countdownTickSound = writeWavAndLoadSound(audio, files, "countdown_tick", synthesizeCountdownTick(isGo = false))
            countdownGoSound = writeWavAndLoadSound(audio, files, "countdown_go", synthesizeCountdownTick(isGo = true))
            launchBoostSound = writeWavAndLoadSound(audio, files, "launch_boost", synthesizeLaunchBoost())
            nearMissSound = writeWavAndLoadSound(audio, files, "near_miss", synthesizeNearMiss())
            slipstreamSound = writeWavAndLoadSound(audio, files, "slipstream", synthesizeSlipstream())
            medalBronzeSound = writeWavAndLoadSound(audio, files, "medal_bronze", synthesizeMedalReveal(tier = 0))
            medalSilverSound = writeWavAndLoadSound(audio, files, "medal_silver", synthesizeMedalReveal(tier = 1))
            medalGoldSound = writeWavAndLoadSound(audio, files, "medal_gold", synthesizeMedalReveal(tier = 2))
            medalApexSound = writeWavAndLoadSound(audio, files, "medal_apex", synthesizeMedalReveal(tier = 3))
            guardrailScrapeSound = writeWavAndLoadSound(audio, files, "guardrail_scrape", synthesizeGuardrailScrape())
        } catch (_: Throwable) {
            // Silently disable SFX in headless or unsupported audio environments.
        }
    }

    private fun writeWavAndLoadSound(
        audio: com.badlogic.gdx.Audio,
        files: com.badlogic.gdx.Files,
        name: String,
        samples: ShortArray,
    ): Sound? {
        return try {
            val handle: FileHandle = files.local("neon_sfx_$name.wav")
            val wavBytes = encodeWavMono16(samples, SAMPLE_RATE)
            handle.writeBytes(wavBytes, false)
            audio.newSound(handle)
        } catch (_: Throwable) {
            null
        }
    }

    private fun initEngineLoop() {
        try {
            val audio = Gdx.audio ?: return
            val device = audio.newAudioDevice(SAMPLE_RATE, true)
            audioDevice = device
            running = true
            val thread = Thread({ runEngineLoop(device) }, "NeonApexAudio").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY
            }
            audioThread = thread
            thread.start()
        } catch (_: Throwable) {
            audioDevice = null
            running = false
        }
    }

    private fun runEngineLoop(device: AudioDevice) {
        val buffer = ShortArray(ENGINE_BUFFER_SAMPLES)
        val invSampleRate = 1.0 / SAMPLE_RATE.toDouble()

        var phaseA = 0.0
        var phaseB = 0.0
        var phaseSub = 0.0
        var currentFreq = IDLE_FREQ_HZ
        var currentAmp = 0f
        var boostMix = 0f
        var driftMix = 0f
        var slipstreamMix = 0f
        var filterState = 0f
        var noiseRng = 0x6D2B79F5
        var driftLp = 0f
        var driftHp = 0f
        var slipLp = 0f
        var slipHp = 0f
        var slipShimmerPhase = 0.0
        val pauseGate = AudioDevicePauseGate()

        while (running) {
            try {
                if (paused) {
                    pauseGate.sync(
                        wantPaused = true,
                        onPause = { device.pause() },
                        onResume = { device.resume() },
                    )
                    currentAmp = 0f
                    filterState = 0f
                    driftMix = 0f
                    slipstreamMix = 0f
                    driftLp = 0f
                    driftHp = 0f
                    slipLp = 0f
                    slipHp = 0f
                    radioSynth.onPause()
                    Thread.sleep(20L)
                    continue
                }
                pauseGate.sync(
                    wantPaused = false,
                    onPause = { device.pause() },
                    onResume = { device.resume() },
                )

                val speed = targetSpeedRatio.coerceIn(0f, 1f)
                val boosting = targetBoosting
                val drifting = targetDrifting
                val slipstreaming = targetSlipstreaming
                val playing = targetPlaying
                val muted = targetMuted
                val station = targetRadioStation
                val musicVol = targetMusicVolume.coerceIn(0f, 1f)
                val sfxVol = targetSfxVolume.coerceIn(0f, 1f)
                val engineActive = playing && !muted && sfxVol > 0.001f
                val musicActive = station.isMusic && !muted && musicVol > 0.001f

                val desiredFreq = if (boosting) {
                    BOOST_BASE_FREQ_HZ + speed * (BOOST_FREQ_HZ - BOOST_BASE_FREQ_HZ)
                } else {
                    IDLE_FREQ_HZ + speed * (TOP_SPEED_FREQ_HZ - IDLE_FREQ_HZ)
                }

                val desiredAmp = computeEngineTargetAmp(speed, boosting, playing, muted, sfxVol)

                val desiredBoostMix = if (boosting) 1f else 0f
                val desiredDriftMix = if (engineActive && drifting && speed > 0.15f) 1f else 0f
                val desiredSlipMix = if (engineActive && slipstreaming && speed > 0.20f) 1f else 0f

                // When fully faded out and both engine & radio are inactive, sleep briefly instead of writing silent buffers.
                if (!engineActive && currentAmp <= 0.0004f && driftMix <= 0.0005f &&
                    slipstreamMix <= 0.0005f && !musicActive && !radioSynth.isAudible()
                ) {
                    currentAmp = 0f
                    driftMix = 0f
                    slipstreamMix = 0f
                    currentFreq += (desiredFreq - currentFreq) * 0.1f
                    boostMix += (desiredBoostMix - boostMix) * 0.1f
                    Thread.sleep(16L)
                    continue
                }

                for (i in 0 until ENGINE_BUFFER_SAMPLES) {
                    currentFreq += (desiredFreq - currentFreq) * 0.0025f
                    val ampRate = if (desiredAmp > currentAmp) 0.0020f else 0.0045f
                    currentAmp += (desiredAmp - currentAmp) * ampRate
                    boostMix += (desiredBoostMix - boostMix) * 0.0030f
                    val driftRate = if (desiredDriftMix > driftMix) 0.0035f else 0.0055f
                    driftMix += (desiredDriftMix - driftMix) * driftRate
                    val slipRate = if (desiredSlipMix > slipstreamMix) 0.0022f else 0.0040f
                    slipstreamMix += (desiredSlipMix - slipstreamMix) * slipRate

                    val freqD = currentFreq.toDouble()
                    phaseA += freqD * invSampleRate
                    phaseB += freqD * 1.007 * invSampleRate
                    phaseSub += freqD * 0.5 * invSampleRate

                    if (phaseA >= 1.0) phaseA -= 1.0
                    if (phaseB >= 1.0) phaseB -= 1.0
                    if (phaseSub >= 1.0) phaseSub -= 1.0

                    // Warm detuned sawtooth pair + sub-octave sine + subtle nitro harmonic.
                    val sawA = (phaseA * 2.0 - 1.0).toFloat()
                    val sawB = (phaseB * 2.0 - 1.0).toFloat()
                    val sub = sin(phaseSub * TWO_PI).toFloat()
                    val nitroHarm = sin(phaseA * 2.0 * TWO_PI).toFloat()

                    val raw = (sawA * 0.34f + sawB * 0.28f + sub * 0.38f) + (nitroHarm * 0.18f * boostMix)

                    // Smooth one-pole low-pass opens up with speed and nitro boost.
                    val cutoff = (0.14f + speed * 0.22f + boostMix * 0.16f).coerceIn(0.10f, 0.55f)
                    filterState += (raw - filterState) * cutoff

                    // Continuous drift tire hiss & subtle slipstream wind shimmer layers.
                    var surfaceLayer = 0f
                    if (driftMix > 0.0005f || slipstreamMix > 0.0005f) {
                        noiseRng = xorshift32(noiseRng)
                        val white = ((noiseRng and 0xFFFF) / 32767.5f) - 1f

                        if (driftMix > 0.0005f) {
                            val driftCut = (0.34f + speed * 0.22f).coerceIn(0.25f, 0.62f)
                            driftLp += (white - driftLp) * driftCut
                            driftHp += (driftLp - driftHp) * 0.18f
                            val tireBand = driftLp - driftHp
                            val driftAmp = (0.042f + speed * 0.040f) * sfxVol
                            surfaceLayer += tireBand * driftMix * driftAmp
                        }

                        if (slipstreamMix > 0.0005f) {
                            slipLp += (white - slipLp) * 0.72f
                            slipHp += (slipLp - slipHp) * 0.36f
                            val windBand = slipLp - slipHp
                            slipShimmerPhase += (880.0 + speed * 220.0) * invSampleRate
                            if (slipShimmerPhase >= 1.0) slipShimmerPhase -= 1.0
                            val shimmer = sin(slipShimmerPhase * TWO_PI).toFloat() * 0.18f
                            val slipAmp = (0.032f + speed * 0.030f) * sfxVol
                            surfaceLayer += (windBand * 0.88f + shimmer) * slipstreamMix * slipAmp
                        }
                    }

                    val engineSample = filterState * currentAmp + surfaceLayer
                    val musicSample = radioSynth.nextSample(
                        desiredStation = station,
                        isPlaying = playing,
                        muted = muted || musicVol <= 0.001f,
                    ) * musicVol
                    // Soft-limit the combined bed so engine + radio never clip and leave headroom for SFX.
                    val combined = mixEngineAndMusic(engineSample, musicSample)
                    buffer[i] = (combined * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                }

                if (!running) break
                device.writeSamples(buffer, 0, ENGINE_BUFFER_SAMPLES)
            } catch (_: InterruptedException) {
                break
            } catch (_: Throwable) {
                try {
                    Thread.sleep(25L)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }
    }

    fun setMuted(muted: Boolean) {
        targetMuted = muted
    }

    fun setRadioStation(station: RadioStation) {
        targetRadioStation = station
    }

    fun setVolumes(musicVolume: Float, sfxVolume: Float) {
        targetMusicVolume = musicVolume.coerceIn(0f, 1f)
        targetSfxVolume = sfxVolume.coerceIn(0f, 1f)
    }

    fun updateEngine(
        speedRatio: Float,
        isBoosting: Boolean,
        isPlaying: Boolean,
        muted: Boolean,
        radioStation: RadioStation = targetRadioStation,
        musicVolume: Float = targetMusicVolume,
        sfxVolume: Float = targetSfxVolume,
        isDrifting: Boolean = targetDrifting,
        isSlipstreaming: Boolean = targetSlipstreaming,
    ) {
        targetSpeedRatio = speedRatio.coerceIn(0f, 1f)
        targetBoosting = isBoosting
        targetPlaying = isPlaying
        targetMuted = muted
        targetRadioStation = radioStation
        targetMusicVolume = musicVolume.coerceIn(0f, 1f)
        targetSfxVolume = sfxVolume.coerceIn(0f, 1f)
        targetDrifting = isDrifting
        targetSlipstreaming = isSlipstreaming
    }

    fun pause() {
        paused = true
    }

    fun resume() {
        paused = false
    }

    fun playBoostPad() {
        playSound(SfxId.BOOST_PAD, boostPadSound, volume = 0.72f, durationMs = 320L)
    }

    fun playCheckpoint() {
        playSound(SfxId.CHECKPOINT, checkpointSound, volume = 0.78f, durationMs = 450L)
    }

    fun playCollision() {
        playSound(SfxId.COLLISION, collisionSound, volume = 0.85f, durationMs = 240L)
    }

    fun playLowTimeTick(secondsLeft: Int) {
        if (secondsLeft <= 3) {
            val pitch = if (secondsLeft <= 1) 1.07f else 1.0f
            playSound(SfxId.LOW_TIME_URGENT, lowTimeUrgentSound, volume = 0.68f, pitch = pitch, durationMs = 120L)
        } else {
            playSound(SfxId.LOW_TIME_TICK, lowTimeTickSound, volume = 0.58f, durationMs = 120L)
        }
    }

    fun playLapComplete() {
        playSound(SfxId.LAP_COMPLETE, lapCompleteSound, volume = 0.76f, durationMs = 350L)
    }

    fun playLevelClear() {
        playSound(SfxId.LEVEL_CLEAR, levelClearSound, volume = 0.84f, durationMs = 750L)
    }

    fun playTimeUp() {
        playSound(SfxId.TIME_UP, timeUpSound, volume = 0.82f, durationMs = 650L)
    }

    fun playUiTap() {
        playSound(SfxId.UI_TAP, uiTapSound, volume = 0.55f, durationMs = 60L)
    }

    fun playUiConfirm() {
        playSound(SfxId.UI_CONFIRM, uiConfirmSound, volume = 0.62f, durationMs = 120L)
    }

    fun playUiBack() {
        playSound(SfxId.UI_BACK, uiBackSound, volume = 0.55f, durationMs = 100L)
    }

    fun playCountdownTick(secondsLeft: Int) {
        if (secondsLeft <= 0) {
            playSound(SfxId.COUNTDOWN_GO, countdownGoSound, volume = 0.86f, durationMs = 340L)
        } else {
            val pitch = when (secondsLeft) {
                1 -> 1.10f
                2 -> 1.04f
                else -> 1.0f
            }
            playSound(SfxId.COUNTDOWN_TICK, countdownTickSound, volume = 0.76f, pitch = pitch, durationMs = 200L)
        }
    }

    fun playLaunchBoost() {
        playSound(SfxId.LAUNCH_BOOST, launchBoostSound, volume = 0.88f, durationMs = 480L)
    }

    fun playNearMiss(multiplier: Int = 1) {
        val pitch = 1.0f + (multiplier.coerceIn(1, 5) - 1) * 0.06f
        playSound(SfxId.NEAR_MISS, nearMissSound, volume = 0.74f, pitch = pitch, durationMs = 260L)
    }

    fun playSlipstream() {
        playSound(SfxId.SLIPSTREAM, slipstreamSound, volume = 0.62f, durationMs = 320L)
    }

    fun playMedalReveal(medalOrdinal: Int) {
        val sound = when (medalOrdinal.coerceIn(0, 3)) {
            0 -> medalBronzeSound
            1 -> medalSilverSound
            2 -> medalGoldSound
            else -> medalApexSound
        }
        playSound(SfxId.MEDAL_REVEAL, sound, volume = 0.84f, durationMs = 550L)
    }

    fun playGuardrailScrape(speedRatio: Float = 0.7f) {
        val clamped = speedRatio.coerceIn(0.1f, 1f)
        val vol = 0.35f + clamped * 0.45f
        val pitch = 0.88f + clamped * 0.24f
        playSound(SfxId.GUARDRAIL_SCRAPE, guardrailScrapeSound, volume = vol, pitch = pitch, durationMs = 180L)
    }

    private fun playSound(
        id: SfxId,
        sound: Sound?,
        volume: Float,
        pitch: Float = 1.0f,
        durationMs: Long = 200L,
    ) {
        val scaledVol = scaleVolume(volume, targetSfxVolume, targetMuted)
        if (disposed || paused || scaledVol <= 0.001f || sound == null) return
        val nowMs = System.nanoTime() / 1_000_000L
        if (!rateLimiter.tryAcquire(id, nowMs, durationMs)) return
        try {
            sound.play(scaledVol, pitch, 0f)
        } catch (_: Throwable) {
            // Never crash on audio playback failure.
        }
    }

    override fun dispose() {
        if (disposed) return
        disposed = true
        running = false
        paused = true

        val thread = audioThread
        audioThread = null
        if (thread != null) {
            try {
                thread.interrupt()
                thread.join(250L)
            } catch (_: Throwable) {
            }
        }

        val device = audioDevice
        audioDevice = null
        if (device != null) {
            try {
                device.dispose()
            } catch (_: Throwable) {
            }
        }

        disposeSound(boostPadSound); boostPadSound = null
        disposeSound(checkpointSound); checkpointSound = null
        disposeSound(collisionSound); collisionSound = null
        disposeSound(lowTimeTickSound); lowTimeTickSound = null
        disposeSound(lowTimeUrgentSound); lowTimeUrgentSound = null
        disposeSound(lapCompleteSound); lapCompleteSound = null
        disposeSound(levelClearSound); levelClearSound = null
        disposeSound(timeUpSound); timeUpSound = null
        disposeSound(uiTapSound); uiTapSound = null
        disposeSound(uiConfirmSound); uiConfirmSound = null
        disposeSound(uiBackSound); uiBackSound = null
        disposeSound(countdownTickSound); countdownTickSound = null
        disposeSound(countdownGoSound); countdownGoSound = null
        disposeSound(launchBoostSound); launchBoostSound = null
        disposeSound(nearMissSound); nearMissSound = null
        disposeSound(slipstreamSound); slipstreamSound = null
        disposeSound(medalBronzeSound); medalBronzeSound = null
        disposeSound(medalSilverSound); medalSilverSound = null
        disposeSound(medalGoldSound); medalGoldSound = null
        disposeSound(medalApexSound); medalApexSound = null
        disposeSound(guardrailScrapeSound); guardrailScrapeSound = null
    }

    private fun disposeSound(sound: Sound?) {
        if (sound == null) return
        try {
            sound.dispose()
        } catch (_: Throwable) {
        }
    }

    companion object {
        private const val SAMPLE_RATE = 22050
        private const val ENGINE_BUFFER_SAMPLES = 512
        private const val TWO_PI = 2.0 * PI

        private const val IDLE_FREQ_HZ = 65f
        private const val TOP_SPEED_FREQ_HZ = 220f
        private const val BOOST_BASE_FREQ_HZ = 245f
        private const val BOOST_FREQ_HZ = 275f

        private const val ENGINE_IDLE_AMP = 0.055f
        private const val ENGINE_SPEED_AMP = 0.055f
        private const val ENGINE_BOOST_AMP = 0.030f
        private const val MAX_ENGINE_AMP = 0.14f

        internal const val MIX_CEILING = 0.36f
        internal const val MAX_CONCURRENT_SAME_SFX = 8
        internal const val DEFAULT_SFX_COOLDOWN_MS = 50L

        /**
         * Scales a base volume by a channel gain (music or SFX) while respecting global mute.
         */
        internal fun scaleVolume(baseVolume: Float, channelGain: Float, muted: Boolean): Float {
            if (muted) return 0f
            return (baseVolume.coerceIn(0f, 1f) * channelGain.coerceIn(0f, 1f)).coerceIn(0f, 1f)
        }

        /**
         * Computes the target engine bed amplitude from playback state and independent SFX gain.
         */
        internal fun computeEngineTargetAmp(
            speedRatio: Float,
            isBoosting: Boolean,
            isPlaying: Boolean,
            muted: Boolean,
            sfxVolume: Float,
        ): Float {
            val sfxGain = sfxVolume.coerceIn(0f, 1f)
            if (!isPlaying || muted || sfxGain <= 0.001f) return 0f
            val speed = speedRatio.coerceIn(0f, 1f)
            val base = ENGINE_IDLE_AMP + speed * ENGINE_SPEED_AMP
            val boostAdd = if (isBoosting) ENGINE_BOOST_AMP else 0f
            return ((base + boostAdd) * sfxGain).coerceAtMost(MAX_ENGINE_AMP)
        }

        /**
         * Combines engine hum and radio music with gentle soft limiting so the
         * continuous bed never clips and stays well below gameplay SFX peaks.
         */
        internal fun mixEngineAndMusic(engineSample: Float, musicSample: Float): Float {
            val sum = engineSample + musicSample
            return (tanh((sum / MIX_CEILING).toDouble()).toFloat() * MIX_CEILING)
                .coerceIn(-MIX_CEILING, MIX_CEILING)
        }

        /**
         * Boost pad (~0.32s): bright rising synth whoosh + dual harmonic chirp.
         */
        internal fun synthesizeBoostPad(): ShortArray {
            val duration = 0.32
            val count = (SAMPLE_RATE * duration).toInt()
            val out = DoubleArray(count)
            val invSr = 1.0 / SAMPLE_RATE

            var phaseWhoosh = 0.0
            var phaseChirp1 = 0.0
            var phaseChirp2 = 0.0
            var rng = 0x5A3C91B7
            var lpNoise = 0.0

            for (i in 0 until count) {
                val t = i * invSr
                val u = t / duration

                // Rising whoosh body with filtered noise air rush.
                val whooshFreq = 260.0 * (5.2).pow(u.coerceIn(0.0, 1.0))
                phaseWhoosh += whooshFreq * invSr
                if (phaseWhoosh >= 1.0) phaseWhoosh -= 1.0
                val whooshEnv = smoothAttack(t, 0.012) * exp(-t * 6.5)

                rng = xorshift32(rng)
                val white = ((rng and 0xFFFF) / 32767.5) - 1.0
                val noiseCut = (0.06 + u * 0.42).coerceIn(0.05, 0.55)
                lpNoise += (white - lpNoise) * noiseCut
                val highNoise = white - lpNoise
                val air = (lpNoise * 0.55 + highNoise * 0.45) * smoothAttack(t, 0.015) * (1.0 - u) * (1.0 - u)

                // Dual harmonic chirp (fifth interval sweeping bright).
                val chirpU = ((t - 0.03) / (duration - 0.03)).coerceIn(0.0, 1.0)
                val chirpFreq1 = 587.33 * (2.6).pow(chirpU)
                val chirpFreq2 = chirpFreq1 * 1.498
                phaseChirp1 += chirpFreq1 * invSr
                phaseChirp2 += chirpFreq2 * invSr
                if (phaseChirp1 >= 1.0) phaseChirp1 -= 1.0
                if (phaseChirp2 >= 1.0) phaseChirp2 -= 1.0

                val chirpEnv = if (t < 0.03) 0.0 else smoothAttack(t - 0.03, 0.008) * exp(-(t - 0.03) * 8.5)
                val chirp = (triangle(phaseChirp1) * 0.6 + sin(phaseChirp2 * TWO_PI) * 0.4) * chirpEnv

                val body = saw(phaseWhoosh) * 0.35 + sin(phaseWhoosh * TWO_PI) * 0.35
                out[i] = body * whooshEnv * 0.55 + air * 0.32 + chirp * 0.72
            }

            return finalizePcm(out, fadeInSec = 0.003, fadeOutSec = 0.025, targetPeak = 0.85)
        }

        /**
         * Checkpoint TIME EXTEND (~0.45s): crisp ascending major-triad arcade chime.
         */
        internal fun synthesizeCheckpoint(): ShortArray {
            val duration = 0.45
            val count = (SAMPLE_RATE * duration).toInt()
            val out = DoubleArray(count)

            // C6 - E6 - G6 - C7 sparkling arcade triad chime.
            addChimeNote(out, startSec = 0.00, durSec = 0.24, freq = 1046.50, gain = 0.55)
            addChimeNote(out, startSec = 0.07, durSec = 0.26, freq = 1318.51, gain = 0.60)
            addChimeNote(out, startSec = 0.14, durSec = 0.30, freq = 1567.98, gain = 0.65)
            addChimeNote(out, startSec = 0.21, durSec = 0.24, freq = 2093.00, gain = 0.45)

            return finalizePcm(out, fadeInSec = 0.002, fadeOutSec = 0.035, targetPeak = 0.86)
        }

        /**
         * Collision (~0.24s): punchy low-pass thud + short metallic noise crunch.
         */
        internal fun synthesizeCollision(): ShortArray {
            val duration = 0.24
            val count = (SAMPLE_RATE * duration).toInt()
            val out = DoubleArray(count)
            val invSr = 1.0 / SAMPLE_RATE

            var phaseSub = 0.0
            var phaseMetalA = 0.0
            var phaseMetalB = 0.0
            var lpThud = 0.0
            var lpNoise = 0.0
            var rng = 0x2F6E2B1

            for (i in 0 until count) {
                val t = i * invSr

                // Sub-bass impact thud dropping from 155 Hz to 38 Hz.
                val subFreq = 38.0 + 117.0 * exp(-t * 28.0)
                phaseSub += subFreq * invSr
                if (phaseSub >= 1.0) phaseSub -= 1.0
                val rawSub = sin(phaseSub * TWO_PI) + 0.35 * saw(phaseSub)
                lpThud += (rawSub - lpThud) * 0.24
                val thudEnv = smoothAttack(t, 0.002) * exp(-t * 14.5)

                // Metallic noise crunch.
                rng = xorshift32(rng)
                val white = ((rng and 0xFFFF) / 32767.5) - 1.0
                lpNoise += (white - lpNoise) * 0.36
                val crunchEnv = smoothAttack(t, 0.001) * exp(-t * 32.0)

                // Short inharmonic metallic ring.
                phaseMetalA += 437.0 * invSr
                phaseMetalB += 623.0 * invSr
                if (phaseMetalA >= 1.0) phaseMetalA -= 1.0
                if (phaseMetalB >= 1.0) phaseMetalB -= 1.0
                val metal = sin(phaseMetalA * TWO_PI) * sin(phaseMetalB * TWO_PI)
                val metalEnv = exp(-t * 40.0)

                val mixed = lpThud * thudEnv * 0.95 + lpNoise * crunchEnv * 0.80 + metal * metalEnv * 0.42
                out[i] = tanh(mixed * 1.45)
            }

            return finalizePcm(out, fadeInSec = 0.001, fadeOutSec = 0.018, targetPeak = 0.88)
        }

        /**
         * Low time countdown tick (~0.12s): sharp high-pitched arcade beep.
         */
        internal fun synthesizeLowTimeTick(urgent: Boolean): ShortArray {
            val duration = 0.12
            val count = (SAMPLE_RATE * duration).toInt()
            val out = DoubleArray(count)
            val invSr = 1.0 / SAMPLE_RATE

            val freq = if (urgent) 1396.91 else 1046.50 // F6 urgent vs C6 warning
            var phase = 0.0
            var lp = 0.0

            for (i in 0 until count) {
                val t = i * invSr
                phase += freq * invSr
                if (phase >= 1.0) phase -= 1.0

                val wave = square(phase, duty = if (urgent) 0.35 else 0.45) * 0.50 +
                    sin(phase * TWO_PI) * 0.50
                lp += (wave - lp) * (if (urgent) 0.62 else 0.48)
                val env = smoothAttack(t, 0.002) * exp(-t * (if (urgent) 22.0 else 25.0))
                out[i] = lp * env
            }

            return finalizePcm(out, fadeInSec = 0.0015, fadeOutSec = 0.015, targetPeak = 0.82)
        }

        /**
         * Lap complete (~0.35s): upbeat 2-note synth flourish.
         */
        internal fun synthesizeLapComplete(): ShortArray {
            val duration = 0.35
            val count = (SAMPLE_RATE * duration).toInt()
            val out = DoubleArray(count)

            addSynthNote(out, startSec = 0.00, durSec = 0.15, freq = 880.00, gain = 0.62)  // A5
            addSynthNote(out, startSec = 0.11, durSec = 0.24, freq = 1318.51, gain = 0.72) // E6

            return finalizePcm(out, fadeInSec = 0.002, fadeOutSec = 0.030, targetPeak = 0.85)
        }

        /**
         * Level clear (~0.75s): celebratory 4-note ascending arpeggio fanfare.
         */
        internal fun synthesizeLevelClear(): ShortArray {
            val duration = 0.75
            val count = (SAMPLE_RATE * duration).toInt()
            val out = DoubleArray(count)

            // C5 -> E5 -> G5 -> C6 with warm supporting fifth on the final chord.
            addSynthNote(out, startSec = 0.00, durSec = 0.17, freq = 523.25, gain = 0.58)
            addSynthNote(out, startSec = 0.11, durSec = 0.18, freq = 659.25, gain = 0.60)
            addSynthNote(out, startSec = 0.22, durSec = 0.20, freq = 783.99, gain = 0.64)
            addSynthNote(out, startSec = 0.34, durSec = 0.41, freq = 1046.50, gain = 0.72)
            addChimeNote(out, startSec = 0.34, durSec = 0.40, freq = 1567.98, gain = 0.32)
            addChimeNote(out, startSec = 0.34, durSec = 0.38, freq = 523.25, gain = 0.28)

            return finalizePcm(out, fadeInSec = 0.003, fadeOutSec = 0.060, targetPeak = 0.86)
        }

        /**
         * Time up (~0.65s): descending retro synth power-down.
         */
        internal fun synthesizeTimeUp(): ShortArray {
            val duration = 0.65
            val count = (SAMPLE_RATE * duration).toInt()
            val out = DoubleArray(count)
            val invSr = 1.0 / SAMPLE_RATE

            var phaseMain = 0.0
            var phaseSub = 0.0
            var lp = 0.0

            for (i in 0 until count) {
                val t = i * invSr
                val u = (t / duration).coerceIn(0.0, 1.0)

                // Slight retro vibrato on top of an exponential power-down sweep.
                val wobble = 1.0 + 0.018 * sin(t * 18.0 * TWO_PI)
                val freq = (620.0 * (0.13).pow(u)) * wobble
                phaseMain += freq * invSr
                phaseSub += (freq * 0.5) * invSr
                if (phaseMain >= 1.0) phaseMain -= 1.0
                if (phaseSub >= 1.0) phaseSub -= 1.0

                val wave = square(phaseMain, duty = 0.38) * 0.45 +
                    saw(phaseMain) * 0.30 +
                    sin(phaseSub * TWO_PI) * 0.35

                val cutoff = (0.48 * (1.0 - 0.78 * u)).coerceIn(0.08, 0.50)
                lp += (wave - lp) * cutoff

                val env = smoothAttack(t, 0.008) * (1.0 - u).pow(0.75)
                out[i] = lp * env
            }

            return finalizePcm(out, fadeInSec = 0.003, fadeOutSec = 0.055, targetPeak = 0.84)
        }

        /**
         * UI tap (~0.06s): crisp tactile click.
         */
        internal fun synthesizeUiTap(): ShortArray {
            val duration = 0.06
            val count = (SAMPLE_RATE * duration).toInt()
            val out = DoubleArray(count)
            val invSr = 1.0 / SAMPLE_RATE

            var phase = 0.0
            var lp = 0.0
            var rng = 0x41C64E6D

            for (i in 0 until count) {
                val t = i * invSr
                val freq = 620.0 + 780.0 * exp(-t * 95.0)
                phase += freq * invSr
                if (phase >= 1.0) phase -= 1.0

                rng = xorshift32(rng)
                val white = ((rng and 0xFFFF) / 32767.5) - 1.0
                lp += (white - lp) * 0.42

                val body = sin(phase * TWO_PI) * smoothAttack(t, 0.001) * exp(-t * 62.0)
                val click = lp * exp(-t * 140.0) * 0.38
                out[i] = body + click
            }

            return finalizePcm(out, fadeInSec = 0.001, fadeOutSec = 0.008, targetPeak = 0.72)
        }

        /**
         * UI confirm (~0.12s): bright rising 2-note chime.
         */
        internal fun synthesizeUiConfirm(): ShortArray {
            val duration = 0.12
            val count = (SAMPLE_RATE * duration).toInt()
            val out = DoubleArray(count)

            addChimeNote(out, startSec = 0.00, durSec = 0.075, freq = 783.99, gain = 0.65)
            addChimeNote(out, startSec = 0.042, durSec = 0.078, freq = 1046.50, gain = 0.78)

            return finalizePcm(out, fadeInSec = 0.002, fadeOutSec = 0.015, targetPeak = 0.78)
        }

        /**
         * UI back (~0.10s): gentle descending blip.
         */
        internal fun synthesizeUiBack(): ShortArray {
            val duration = 0.10
            val count = (SAMPLE_RATE * duration).toInt()
            val out = DoubleArray(count)
            val invSr = 1.0 / SAMPLE_RATE

            var phase = 0.0
            var lp = 0.0

            for (i in 0 until count) {
                val t = i * invSr
                val u = (t / duration).coerceIn(0.0, 1.0)
                val freq = 680.0 * (0.53).pow(u)
                phase += freq * invSr
                if (phase >= 1.0) phase -= 1.0

                val wave = sin(phase * TWO_PI) * 0.65 + triangle(phase) * 0.35
                lp += (wave - lp) * 0.45
                val env = smoothAttack(t, 0.003) * exp(-t * 20.0)
                out[i] = lp * env
            }

            return finalizePcm(out, fadeInSec = 0.002, fadeOutSec = 0.014, targetPeak = 0.70)
        }

        /**
         * Race countdown tone (~0.20s for 3-2-1, ~0.34s bright triad chord for GO).
         */
        internal fun synthesizeCountdownTick(isGo: Boolean): ShortArray {
            val duration = if (isGo) 0.34 else 0.20
            val count = (SAMPLE_RATE * duration).toInt()
            val out = DoubleArray(count)

            if (isGo) {
                addSynthNote(out, startSec = 0.00, durSec = 0.34, freq = 1046.50, gain = 0.62) // C6
                addSynthNote(out, startSec = 0.00, durSec = 0.34, freq = 1318.51, gain = 0.56) // E6
                addSynthNote(out, startSec = 0.00, durSec = 0.34, freq = 1567.98, gain = 0.58) // G6
                addChimeNote(out, startSec = 0.01, durSec = 0.32, freq = 2093.00, gain = 0.30) // C7 shimmer
                return finalizePcm(out, fadeInSec = 0.002, fadeOutSec = 0.040, targetPeak = 0.88)
            }

            val invSr = 1.0 / SAMPLE_RATE
            var phase = 0.0
            var lp = 0.0
            for (i in 0 until count) {
                val t = i * invSr
                phase += 880.0 * invSr
                if (phase >= 1.0) phase -= 1.0

                val wave = square(phase, duty = 0.42) * 0.42 +
                    sin(phase * TWO_PI) * 0.48 +
                    sin(phase * 1.5 * TWO_PI) * 0.16
                lp += (wave - lp) * 0.52
                val env = smoothAttack(t, 0.003) * exp(-t * 11.5)
                out[i] = lp * env
            }

            return finalizePcm(out, fadeInSec = 0.002, fadeOutSec = 0.025, targetPeak = 0.82)
        }

        /**
         * Launch boost (~0.48s): punchy sub roar + rising turbine sweep.
         */
        internal fun synthesizeLaunchBoost(): ShortArray {
            val duration = 0.48
            val count = (SAMPLE_RATE * duration).toInt()
            val out = DoubleArray(count)
            val invSr = 1.0 / SAMPLE_RATE

            var phaseSub = 0.0
            var phaseTurbA = 0.0
            var phaseTurbB = 0.0
            var lpNoise = 0.0
            var hpNoise = 0.0
            var rng = 0x7F4A7C15

            for (i in 0 until count) {
                val t = i * invSr
                val u = (t / duration).coerceIn(0.0, 1.0)

                val subFreq = 58.0 + 110.0 * u * exp(-u * 1.8)
                phaseSub += subFreq * invSr
                if (phaseSub >= 1.0) phaseSub -= 1.0
                val subEnv = smoothAttack(t, 0.005) * exp(-t * 4.2)
                val subRoar = (sin(phaseSub * TWO_PI) + 0.45 * saw(phaseSub)) * subEnv

                val turbFreq = 260.0 * (6.2).pow(u)
                phaseTurbA += turbFreq * invSr
                phaseTurbB += turbFreq * 1.5 * invSr
                if (phaseTurbA >= 1.0) phaseTurbA -= 1.0
                if (phaseTurbB >= 1.0) phaseTurbB -= 1.0
                val turbEnv = smoothAttack(t, 0.015) * (1.0 - u * 0.55) * exp(-t * 2.4)
                val turbine = (saw(phaseTurbA) * 0.45 + sin(phaseTurbB * TWO_PI) * 0.35) * turbEnv

                rng = xorshift32(rng)
                val white = ((rng and 0xFFFF) / 32767.5) - 1.0
                val cut = (0.14 + u * 0.48).coerceIn(0.10, 0.65)
                lpNoise += (white - lpNoise) * cut
                hpNoise += (lpNoise - hpNoise) * 0.12
                val roar = (lpNoise - hpNoise) * smoothAttack(t, 0.008) * (1.0 - u * 0.7)

                out[i] = tanh((subRoar * 0.90 + turbine * 0.52 + roar * 0.68) * 1.25)
            }

            return finalizePcm(out, fadeInSec = 0.003, fadeOutSec = 0.045, targetPeak = 0.90)
        }

        /**
         * Drift tire hiss (~0.35s): band-passed filtered rubber tire hiss using deterministic xorshift32 noise.
         */
        internal fun synthesizeDriftTireHiss(): ShortArray {
            val duration = 0.35
            val count = (SAMPLE_RATE * duration).toInt()
            val out = DoubleArray(count)
            val invSr = 1.0 / SAMPLE_RATE

            var rng = 0x3C6EF372
            var lp = 0.0
            var hp = 0.0
            var squealPhase = 0.0

            for (i in 0 until count) {
                val t = i * invSr
                val u = (t / duration).coerceIn(0.0, 1.0)

                rng = xorshift32(rng)
                val white = ((rng and 0xFFFF) / 32767.5) - 1.0
                val lpCut = (0.44 + 0.16 * sin(t * 21.0 * TWO_PI)).coerceIn(0.28, 0.64)
                lp += (white - lp) * lpCut
                hp += (lp - hp) * 0.18
                val band = lp - hp

                squealPhase += (1420.0 + 180.0 * sin(t * 14.0 * TWO_PI)) * invSr
                if (squealPhase >= 1.0) squealPhase -= 1.0
                val rubber = sin(squealPhase * TWO_PI) * 0.14

                val swell = sin(u * PI).pow(0.75)
                out[i] = (band * 0.92 + rubber) * swell
            }

            return finalizePcm(out, fadeInSec = 0.015, fadeOutSec = 0.055, targetPeak = 0.68)
        }

        /**
         * Near miss (~0.26s): Doppler frequency-sweep whoosh + subtle bright glint.
         */
        internal fun synthesizeNearMiss(): ShortArray {
            val duration = 0.26
            val count = (SAMPLE_RATE * duration).toInt()
            val out = DoubleArray(count)
            val invSr = 1.0 / SAMPLE_RATE

            var rng = 0x9E3779B9.toInt()
            var lp = 0.0
            var hp = 0.0
            var dopplerPhase = 0.0
            var glintPhase = 0.0

            for (i in 0 until count) {
                val t = i * invSr
                val u = (t / duration).coerceIn(0.0, 1.0)
                val delta = u - 0.42
                val envelope = exp(-(delta * delta) / 0.060)

                rng = xorshift32(rng)
                val white = ((rng and 0xFFFF) / 32767.5) - 1.0
                val cut = (0.20 + 0.56 * envelope).coerceIn(0.16, 0.78)
                lp += (white - lp) * cut
                hp += (lp - hp) * 0.18
                val whoosh = (lp - hp) * envelope

                val dopplerFreq = 320.0 + 620.0 / (1.0 + exp((u - 0.42) * 14.0))
                dopplerPhase += dopplerFreq * invSr
                if (dopplerPhase >= 1.0) dopplerPhase -= 1.0
                val tone = sin(dopplerPhase * TWO_PI) * envelope * 0.36

                var glint = 0.0
                if (t >= 0.085) {
                    val gt = t - 0.085
                    glintPhase += 2637.02 * invSr
                    if (glintPhase >= 1.0) glintPhase -= 1.0
                    glint = sin(glintPhase * TWO_PI) * smoothAttack(gt, 0.002) * exp(-gt * 28.0) * 0.24
                }

                out[i] = whoosh * 0.85 + tone + glint
            }

            return finalizePcm(out, fadeInSec = 0.006, fadeOutSec = 0.035, targetPeak = 0.80)
        }

        /**
         * Slipstream (~0.32s): airy shimmering high-band wind swell.
         */
        internal fun synthesizeSlipstream(): ShortArray {
            val duration = 0.32
            val count = (SAMPLE_RATE * duration).toInt()
            val out = DoubleArray(count)
            val invSr = 1.0 / SAMPLE_RATE

            var rng = 0x243F6A88
            var lp = 0.0
            var hp = 0.0
            var shimmerA = 0.0
            var shimmerB = 0.0

            for (i in 0 until count) {
                val t = i * invSr
                val u = (t / duration).coerceIn(0.0, 1.0)
                val swell = sin(u * PI).pow(1.2)

                rng = xorshift32(rng)
                val white = ((rng and 0xFFFF) / 32767.5) - 1.0
                lp += (white - lp) * 0.78
                hp += (lp - hp) * 0.42
                val wind = (lp - hp) * swell

                shimmerA += (880.0 + u * 220.0) * invSr
                shimmerB += (1318.51 + u * 330.0) * invSr
                if (shimmerA >= 1.0) shimmerA -= 1.0
                if (shimmerB >= 1.0) shimmerB -= 1.0
                val shimmer = (sin(shimmerA * TWO_PI) * 0.14 + sin(shimmerB * TWO_PI) * 0.10) * swell

                out[i] = wind * 0.90 + shimmer
            }

            return finalizePcm(out, fadeInSec = 0.020, fadeOutSec = 0.055, targetPeak = 0.72)
        }

        /**
         * Medal reveal (~0.55s): arcade chime arpeggio scaling richer/higher across tiers
         * 0 = Bronze, 1 = Silver, 2 = Gold, 3 = Apex.
         */
        internal fun synthesizeMedalReveal(tier: Int): ShortArray {
            val duration = 0.55
            val count = (SAMPLE_RATE * duration).toInt()
            val out = DoubleArray(count)

            when (tier.coerceIn(0, 3)) {
                0 -> { // Bronze: warm 3-note G major triad
                    addChimeNote(out, startSec = 0.00, durSec = 0.24, freq = 392.00, gain = 0.58)
                    addChimeNote(out, startSec = 0.10, durSec = 0.26, freq = 493.88, gain = 0.62)
                    addChimeNote(out, startSec = 0.20, durSec = 0.34, freq = 587.33, gain = 0.70)
                }
                1 -> { // Silver: brighter 4-note C major arpeggio
                    addChimeNote(out, startSec = 0.00, durSec = 0.20, freq = 523.25, gain = 0.56)
                    addChimeNote(out, startSec = 0.08, durSec = 0.22, freq = 659.25, gain = 0.60)
                    addChimeNote(out, startSec = 0.16, durSec = 0.26, freq = 783.99, gain = 0.64)
                    addChimeNote(out, startSec = 0.25, durSec = 0.30, freq = 1046.50, gain = 0.72)
                }
                2 -> { // Gold: rich 4-note D major arpeggio + fifth sparkle
                    addChimeNote(out, startSec = 0.00, durSec = 0.18, freq = 587.33, gain = 0.56)
                    addChimeNote(out, startSec = 0.07, durSec = 0.20, freq = 739.99, gain = 0.60)
                    addChimeNote(out, startSec = 0.14, durSec = 0.24, freq = 880.00, gain = 0.64)
                    addChimeNote(out, startSec = 0.22, durSec = 0.33, freq = 1174.66, gain = 0.74)
                    addChimeNote(out, startSec = 0.26, durSec = 0.29, freq = 1760.00, gain = 0.36)
                }
                else -> { // Apex: exuberant 5-note E major arpeggio + shimmering high chord
                    addChimeNote(out, startSec = 0.00, durSec = 0.16, freq = 659.25, gain = 0.56)
                    addChimeNote(out, startSec = 0.06, durSec = 0.18, freq = 830.61, gain = 0.58)
                    addChimeNote(out, startSec = 0.12, durSec = 0.20, freq = 987.77, gain = 0.62)
                    addChimeNote(out, startSec = 0.18, durSec = 0.28, freq = 1318.51, gain = 0.70)
                    addChimeNote(out, startSec = 0.24, durSec = 0.31, freq = 1661.22, gain = 0.54)
                    addChimeNote(out, startSec = 0.26, durSec = 0.29, freq = 1975.53, gain = 0.44)
                }
            }

            return finalizePcm(out, fadeInSec = 0.003, fadeOutSec = 0.055, targetPeak = 0.86)
        }

        /**
         * Guardrail scrape (~0.18s): metallic rasp and spark crackle.
         */
        internal fun synthesizeGuardrailScrape(): ShortArray {
            val duration = 0.18
            val count = (SAMPLE_RATE * duration).toInt()
            val out = DoubleArray(count)
            val invSr = 1.0 / SAMPLE_RATE

            var rng = 0x517CC1B7
            var lp = 0.0
            var hp = 0.0
            var ringA = 0.0
            var ringB = 0.0

            for (i in 0 until count) {
                val t = i * invSr
                val u = (t / duration).coerceIn(0.0, 1.0)

                rng = xorshift32(rng)
                val white = ((rng and 0xFFFF) / 32767.5) - 1.0
                lp += (white - lp) * 0.68
                hp += (lp - hp) * 0.28
                val rasp = lp - hp

                // Deterministic sparse spark crackles.
                val spark = if ((rng and 0x3FF) < 18) white * 1.4 else 0.0

                ringA += 1180.0 * invSr
                ringB += 1790.0 * invSr
                if (ringA >= 1.0) ringA -= 1.0
                if (ringB >= 1.0) ringB -= 1.0
                val metal = sin(ringA * TWO_PI) * sin(ringB * TWO_PI) * 0.36

                val env = smoothAttack(t, 0.004) * (1.0 - u * 0.65) * exp(-t * 5.2)
                out[i] = tanh((rasp * 0.85 + metal + spark * 0.32) * env * 1.35)
            }

            return finalizePcm(out, fadeInSec = 0.002, fadeOutSec = 0.022, targetPeak = 0.80)
        }

        private fun addChimeNote(
            buffer: DoubleArray,
            startSec: Double,
            durSec: Double,
            freq: Double,
            gain: Double,
        ) {
            val startIdx = (startSec * SAMPLE_RATE).toInt().coerceAtLeast(0)
            val endIdx = ((startSec + durSec) * SAMPLE_RATE).toInt().coerceAtMost(buffer.size)
            val invSr = 1.0 / SAMPLE_RATE
            var phase = 0.0

            for (i in startIdx until endIdx) {
                val localT = (i - startIdx) * invSr
                phase += freq * invSr
                if (phase >= 1.0) phase -= 1.0

                val env1 = smoothAttack(localT, 0.003) * exp(-localT * 11.0)
                val env2 = smoothAttack(localT, 0.002) * exp(-localT * 22.0)
                val bell = sin(phase * TWO_PI) * env1 + 0.42 * sin(phase * 2.0 * TWO_PI) * env2
                buffer[i] += bell * gain
            }
        }

        private fun addSynthNote(
            buffer: DoubleArray,
            startSec: Double,
            durSec: Double,
            freq: Double,
            gain: Double,
        ) {
            val startIdx = (startSec * SAMPLE_RATE).toInt().coerceAtLeast(0)
            val endIdx = ((startSec + durSec) * SAMPLE_RATE).toInt().coerceAtMost(buffer.size)
            val invSr = 1.0 / SAMPLE_RATE
            var phaseA = 0.0
            var phaseB = 0.0
            var lp = 0.0

            for (i in startIdx until endIdx) {
                val localT = (i - startIdx) * invSr
                phaseA += freq * invSr
                phaseB += freq * 1.006 * invSr
                if (phaseA >= 1.0) phaseA -= 1.0
                if (phaseB >= 1.0) phaseB -= 1.0

                val raw = triangle(phaseA) * 0.45 + saw(phaseB) * 0.35 + sin(phaseA * TWO_PI) * 0.30
                lp += (raw - lp) * 0.38
                val release = if (localT > durSec - 0.04) {
                    ((durSec - localT) / 0.04).coerceIn(0.0, 1.0)
                } else {
                    1.0
                }
                val env = smoothAttack(localT, 0.005) * exp(-localT * 4.5) * release
                buffer[i] += lp * env * gain
            }
        }

        private fun finalizePcm(
            samples: DoubleArray,
            fadeInSec: Double,
            fadeOutSec: Double,
            targetPeak: Double,
        ): ShortArray {
            val fadeInCount = (fadeInSec * SAMPLE_RATE).toInt().coerceAtLeast(1)
            val fadeOutCount = (fadeOutSec * SAMPLE_RATE).toInt().coerceAtLeast(1)
            var peak = 0.0

            for (i in samples.indices) {
                var s = samples[i]
                if (i < fadeInCount) {
                    s *= i.toDouble() / fadeInCount
                }
                val remaining = samples.size - 1 - i
                if (remaining < fadeOutCount) {
                    s *= remaining.toDouble() / fadeOutCount
                }
                samples[i] = s
                val absS = if (s < 0.0) -s else s
                if (absS > peak) peak = absS
            }

            val scale = if (peak > 1e-6) (targetPeak / peak).coerceAtMost(2.5) else 1.0
            val pcm = ShortArray(samples.size)
            for (i in samples.indices) {
                val scaled = (samples[i] * scale).coerceIn(-1.0, 1.0)
                pcm[i] = (scaled * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
            }
            return pcm
        }

        private fun encodeWavMono16(pcm: ShortArray, sampleRate: Int): ByteArray {
            val dataSize = pcm.size * 2
            val wav = ByteArray(44 + dataSize)

            // RIFF header
            wav[0] = 'R'.code.toByte()
            wav[1] = 'I'.code.toByte()
            wav[2] = 'F'.code.toByte()
            wav[3] = 'F'.code.toByte()
            writeIntLE(wav, 4, 36 + dataSize)
            wav[8] = 'W'.code.toByte()
            wav[9] = 'A'.code.toByte()
            wav[10] = 'V'.code.toByte()
            wav[11] = 'E'.code.toByte()

            // fmt subchunk
            wav[12] = 'f'.code.toByte()
            wav[13] = 'm'.code.toByte()
            wav[14] = 't'.code.toByte()
            wav[15] = ' '.code.toByte()
            writeIntLE(wav, 16, 16)              // PCM chunk size
            writeShortLE(wav, 20, 1)             // Audio format: PCM
            writeShortLE(wav, 22, 1)             // Channels: mono
            writeIntLE(wav, 24, sampleRate)      // Sample rate
            writeIntLE(wav, 28, sampleRate * 2)  // Byte rate
            writeShortLE(wav, 32, 2)             // Block align
            writeShortLE(wav, 34, 16)            // Bits per sample

            // data subchunk
            wav[36] = 'd'.code.toByte()
            wav[37] = 'a'.code.toByte()
            wav[38] = 't'.code.toByte()
            wav[39] = 'a'.code.toByte()
            writeIntLE(wav, 40, dataSize)

            var offset = 44
            for (s in pcm) {
                val v = s.toInt()
                wav[offset] = (v and 0xFF).toByte()
                wav[offset + 1] = ((v ushr 8) and 0xFF).toByte()
                offset += 2
            }
            return wav
        }

        private fun writeIntLE(bytes: ByteArray, offset: Int, value: Int) {
            bytes[offset] = (value and 0xFF).toByte()
            bytes[offset + 1] = ((value ushr 8) and 0xFF).toByte()
            bytes[offset + 2] = ((value ushr 16) and 0xFF).toByte()
            bytes[offset + 3] = ((value ushr 24) and 0xFF).toByte()
        }

        private fun writeShortLE(bytes: ByteArray, offset: Int, value: Int) {
            bytes[offset] = (value and 0xFF).toByte()
            bytes[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        }

        private fun smoothAttack(t: Double, attackSec: Double): Double {
            if (attackSec <= 0.0) return 1.0
            return (t / attackSec).coerceIn(0.0, 1.0)
        }

        private fun saw(phase: Double): Double = phase * 2.0 - 1.0

        private fun triangle(phase: Double): Double =
            if (phase < 0.5) phase * 4.0 - 1.0 else 3.0 - phase * 4.0

        private fun square(phase: Double, duty: Double = 0.5): Double =
            if (phase < duty) 1.0 else -1.0

        private fun xorshift32(state: Int): Int {
            var x = state
            x = x xor (x shl 13)
            x = x xor (x ushr 17)
            x = x xor (x shl 5)
            return x
        }
    }
}
