package com.happypuppy.neonapex.audio

import com.happypuppy.neonapex.sim.ColorGradePreset
import com.happypuppy.neonapex.sim.Levels
import com.happypuppy.neonapex.sim.RadioStation
import com.happypuppy.neonapex.sim.RenderConfig
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class RadioAudioTest {

    @Test
    fun radioStationCyclingCoversAllStationsAndOff() {
        val entries = RadioStation.entries
        assertTrue("Expected at least 3 music stations + OFF", entries.size >= 4)
        assertTrue("Must include explicit OFF option", entries.contains(RadioStation.OFF))
        assertFalse("OFF must not be flagged as music", RadioStation.OFF.isMusic)

        val musicStations = entries.filter { it.isMusic }
        assertEquals(4, musicStations.size)
        assertEquals(musicStations.size, musicStations.map { it.bpm }.toSet().size)
        assertEquals(musicStations.size, musicStations.map { it.label }.toSet().size)
        assertEquals(musicStations.size, musicStations.map { it.shortLabel }.toSet().size)

        var current = entries.first()
        val visited = mutableListOf<RadioStation>()
        repeat(entries.size) {
            visited.add(current)
            current = current.next()
        }
        assertEquals(entries, visited)
        assertEquals("Cycling full list must wrap back to start", entries.first(), current)

        val cfg = RenderConfig()
        assertTrue("Default radio station should be an active music station", cfg.radioStation.isMusic)
    }

    @Test
    fun synthesisIsDeterministicAndOffIsSilent() {
        val offSynth = RadioSynth()
        val offSamples = offSynth.renderSamples(RadioStation.OFF, 4096)
        assertTrue("OFF station must output exact silence", offSamples.all { it == 0f })
        assertFalse("OFF synth must report not audible", offSynth.isAudible())

        for (station in RadioStation.entries.filter { it.isMusic }) {
            val a = RadioSynth().renderSamples(station, 22050)
            val b = RadioSynth().renderSamples(station, 22050)
            assertArrayEquals("Station $station must be deterministic", a, b, 0f)
        }
    }

    @Test
    fun allMusicStationsAreDistinctAndBoundedBelowSfx() {
        val sampleRate = RadioSynth.DEFAULT_SAMPLE_RATE
        // Render 4 seconds (~2 bars) per station to capture kick, snare, bass, pad, arp, and lead.
        val renders = mutableMapOf<RadioStation, FloatArray>()
        val zcrByStation = mutableMapOf<RadioStation, Double>()

        for (station in RadioStation.entries.filter { it.isMusic }) {
            val synth = RadioSynth(sampleRate)
            // Render a full 4-bar loop for peak/clipping checks (96 BPM -> 10s max).
            val loopSamples = (sampleRate * (60.0 / station.bpm) * 16.0).toInt()
            val fullLoop = synth.renderSamples(station, loopSamples)
            var peak = 0f
            var sumSq = 0.0
            var sum = 0.0
            var maxDelta = 0f
            var prev = 0f
            for (s in fullLoop) {
                assertFalse("NaN detected in $station", s.isNaN())
                assertFalse("Infinite sample detected in $station", s.isInfinite())
                val a = abs(s)
                if (a > peak) peak = a
                sum += s.toDouble()
                sumSq += s.toDouble() * s.toDouble()
                val d = abs(s - prev)
                if (d > maxDelta) maxDelta = d
                prev = s
            }
            val mean = sum / fullLoop.size
            val rms = sqrt(sumSq / fullLoop.size)
            assertTrue("$station peak $peak exceeded ceiling", peak <= RadioSynth.MUSIC_CEILING + 1e-6f)
            assertTrue("$station RMS $rms is unexpectedly quiet", rms >= 0.028)
            assertTrue("$station peak $peak is too quiet", peak >= 0.10f)
            assertTrue("$station DC offset too large: $mean", abs(mean) < 0.008)
            assertTrue("$station loop sample jump too large: $maxDelta", maxDelta < 0.25f)

            // Explicitly verify bar-4 -> bar-1 loop boundary does not pop.
            val postLoop = synth.renderSamples(station, 256)
            var boundaryMaxDelta = 0f
            for (s in postLoop) {
                val d = abs(s - prev)
                if (d > boundaryMaxDelta) boundaryMaxDelta = d
                prev = s
            }
            assertTrue("$station loop wrap boundary jump too large: $boundaryMaxDelta", boundaryMaxDelta < 0.25f)

            val slice = fullLoop.copyOfRange(0, sampleRate * 4)
            renders[station] = slice

            var crossings = 0
            for (i in 1 until slice.size) {
                if ((slice[i - 1] >= 0f && slice[i] < 0f) || (slice[i - 1] < 0f && slice[i] >= 0f)) {
                    crossings++
                }
            }
            zcrByStation[station] = crossings.toDouble() / slice.size

            // Combined engine + music mix must stay strictly bounded below SFX headroom.
            for (i in 0 until minOf(slice.size, 8192)) {
                val mixed = SoundEngine.mixEngineAndMusic(engineSample = 0.14f, musicSample = slice[i])
                assertTrue("Combined mix clipped: $mixed", abs(mixed) <= SoundEngine.MIX_CEILING + 1e-6f)
            }
        }

        val musicStations = renders.keys.toList()
        for (i in musicStations.indices) {
            for (j in i + 1 until musicStations.size) {
                val sA = renders[musicStations[i]]!!
                val sB = renders[musicStations[j]]!!
                var diffSum = 0.0
                for (k in sA.indices) {
                    diffSum += abs(sA[k] - sB[k])
                }
                val meanDiff = diffSum / sA.size
                assertTrue(
                    "Stations ${musicStations[i]} and ${musicStations[j]} are too similar (meanDiff=$meanDiff)",
                    meanDiff > 0.024,
                )
            }
        }
        assertTrue(
            "Expected varied spectral density across stations: $zcrByStation",
            zcrByStation.values.max() - zcrByStation.values.min() > 0.01,
        )
    }

    @Test
    fun stationSwitchingAndMuteAndOffAreClickFree() {
        val synth = RadioSynth()
        val sequence = listOf(
            RadioStation.SYNTHWAVE_DRIVE,
            RadioStation.TURBO_PULSE,
            RadioStation.TOKYO_RAIN,
            RadioStation.MIDNIGHT_BASS,
            RadioStation.OFF,
            RadioStation.SYNTHWAVE_DRIVE,
        )

        var prev = 0f
        var maxDelta = 0f
        for (station in sequence) {
            val chunk = synth.renderSamples(station, 11025) // 0.5s each
            for (s in chunk) {
                val d = abs(s - prev)
                if (d > maxDelta) maxDelta = d
                prev = s
            }
        }
        // Bounded step size guarantees no full-scale pops or discontinuities on switches.
        assertTrue("Excessive sample jump during station switches: $maxDelta", maxDelta < 0.25f)

        // Switching to OFF must silence cleanly within ~50ms.
        synth.renderSamples(RadioStation.OFF, 2205) // 100ms
        assertFalse("Synth should not be audible after fading to OFF", synth.isAudible())
        val afterOff = synth.renderSamples(RadioStation.OFF, 512)
        assertTrue("Samples after OFF fade must be exact zero", afterOff.all { it == 0f })

        // Global mute silences music independently of selected station.
        synth.renderSamples(RadioStation.SYNTHWAVE_DRIVE, 4096, isPlaying = true, muted = false)
        assertTrue(synth.isAudible())
        synth.renderSamples(RadioStation.SYNTHWAVE_DRIVE, 2205, isPlaying = true, muted = true)
        assertFalse("Muted synth must become inaudible", synth.isAudible())
        val mutedTail = synth.renderSamples(RadioStation.SYNTHWAVE_DRIVE, 512, isPlaying = true, muted = true)
        assertTrue("Muted tail must be exact zero", mutedTail.all { it == 0f })

        // Switching to OFF while muted must not leak old-station audio when unmuted.
        synth.renderSamples(RadioStation.SYNTHWAVE_DRIVE, 4096, isPlaying = true, muted = false)
        synth.renderSamples(RadioStation.SYNTHWAVE_DRIVE, 2205, isPlaying = true, muted = true)
        assertFalse(synth.isAudible())
        val unmutedAfterOff = synth.renderSamples(RadioStation.OFF, 1024, isPlaying = true, muted = false)
        assertTrue("Unmuting after switching to OFF while muted must stay silent", unmutedAfterOff.all { it == 0f })

        // Pause resets fade so resume ramps smoothly from zero.
        synth.renderSamples(RadioStation.TURBO_PULSE, 4096, isPlaying = true, muted = false)
        assertTrue(synth.isAudible())
        synth.onPause()
        assertFalse("Paused synth must report not audible", synth.isAudible())
        val firstResumed = synth.nextSample(RadioStation.TURBO_PULSE, isPlaying = true, muted = false)
        assertTrue("First resumed sample must start near zero (was $firstResumed)", abs(firstResumed) < 0.01f)
    }

    @Test
    fun synthWorksAtNonDefaultSampleRateAndValidatesInput() {
        val synth44k = RadioSynth(sampleRate = 44100)
        val samples = synth44k.renderSamples(RadioStation.SYNTHWAVE_DRIVE, 44100)
        assertTrue(samples.all { !it.isNaN() && !it.isInfinite() && abs(it) <= RadioSynth.MUSIC_CEILING + 1e-6f })
        assertTrue("44.1 kHz synth should produce audible output", rms(samples, 4410, samples.size) > 0.018)

        var threw = false
        try {
            RadioSynth(sampleRate = 0)
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue("sampleRate <= 0 must throw IllegalArgumentException", threw)
    }

    @Test
    fun duckingLowersMusicGainWhenNotPlaying() {
        val playingSynth = RadioSynth()
        val duckedSynth = RadioSynth()
        // Warm up past fade transitions.
        val playSamples = playingSynth.renderSamples(RadioStation.SYNTHWAVE_DRIVE, 44100, isPlaying = true, muted = false)
        val duckSamples = duckedSynth.renderSamples(RadioStation.SYNTHWAVE_DRIVE, 44100, isPlaying = false, muted = false)

        val playRms = rms(playSamples, 22050, playSamples.size)
        val duckRms = rms(duckSamples, 22050, duckSamples.size)
        assertTrue("Ducked RMS ($duckRms) should be lower than playing RMS ($playRms)", duckRms < playRms * 0.7f)
        assertTrue("Ducked music should still remain audible ($duckRms)", duckRms > 0.015)
    }

    @Test
    fun realTimeSynthesisIsWellWithinCpuBudget() {
        val synth = RadioSynth()
        val totalSamples = RadioSynth.DEFAULT_SAMPLE_RATE * 10
        val startNs = System.nanoTime()
        var sink = 0f
        for (i in 0 until totalSamples) {
            sink += synth.nextSample(RadioStation.TURBO_PULSE, isPlaying = true, muted = false)
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        assertFalse(sink.isNaN())
        assertTrue("10s of audio took ${elapsedMs}ms, expected < 1500ms", elapsedMs < 1500L)
    }

    @Test
    fun headlessSoundEngineHandlesAllRadioAndLifecycleCalls() {
        val engine = SoundEngine()
        for (station in RadioStation.entries) {
            engine.setRadioStation(station)
            engine.updateEngine(speedRatio = 0.6f, isBoosting = true, isPlaying = true, muted = false, radioStation = station)
            engine.setMuted(true)
            engine.setMuted(false)
        }
        engine.pause()
        engine.resume()
        engine.playBoostPad()
        engine.playCheckpoint()
        engine.playCollision()
        engine.playLowTimeTick(5)
        engine.playLowTimeTick(2)
        engine.playLapComplete()
        engine.playLevelClear()
        engine.playTimeUp()
        engine.dispose()
        engine.dispose() // idempotent dispose
    }

    @Test
    fun independentMusicAndSfxVolumesAndMixCeiling() {
        // Channel scaling is independent and strictly bounded in [0, 1].
        assertEquals(0.40f, SoundEngine.scaleVolume(baseVolume = 0.80f, channelGain = 0.50f, muted = false), 1e-6f)
        assertEquals(0f, SoundEngine.scaleVolume(baseVolume = 0.80f, channelGain = 0f, muted = false), 1e-6f)
        assertEquals(0f, SoundEngine.scaleVolume(baseVolume = 0.80f, channelGain = 1f, muted = true), 1e-6f)
        assertEquals(1f, SoundEngine.scaleVolume(baseVolume = 1.5f, channelGain = 1.5f, muted = false), 1e-6f)
        assertEquals(0f, SoundEngine.scaleVolume(baseVolume = -0.2f, channelGain = 0.8f, muted = false), 1e-6f)

        // Engine amp depends on sfxVolume and mute, never on musicVolume.
        val engineFull = SoundEngine.computeEngineTargetAmp(0.8f, isBoosting = true, isPlaying = true, muted = false, sfxVolume = 1f)
        val engineHalf = SoundEngine.computeEngineTargetAmp(0.8f, isBoosting = true, isPlaying = true, muted = false, sfxVolume = 0.5f)
        val engineZero = SoundEngine.computeEngineTargetAmp(0.8f, isBoosting = true, isPlaying = true, muted = false, sfxVolume = 0f)
        val engineMuted = SoundEngine.computeEngineTargetAmp(0.8f, isBoosting = true, isPlaying = true, muted = true, sfxVolume = 1f)
        assertTrue("Expected audible engine amp at full sfxVolume", engineFull > 0.08f)
        assertEquals(engineFull * 0.5f, engineHalf, 1e-5f)
        assertEquals(0f, engineZero, 1e-6f)
        assertEquals(0f, engineMuted, 1e-6f)

        // Muting or lowering one bus leaves the other audible.
        val musicGainFull = 1f
        val musicGainZero = 0f
        val musicSynthA = RadioSynth()
        val musicSynthB = RadioSynth()
        val sampleA = musicSynthA.renderSamples(RadioStation.SYNTHWAVE_DRIVE, 22050, isPlaying = true, muted = musicGainFull <= 0.001f)
        val sampleB = musicSynthB.renderSamples(RadioStation.SYNTHWAVE_DRIVE, 22050, isPlaying = true, muted = musicGainZero <= 0.001f)
        assertTrue("Full music with zero SFX must remain audible", rms(sampleA, 4096, sampleA.size) > 0.025)
        // After the click-free 25ms mute ramp completes, the muted music bus must output exact silence.
        assertTrue(
            "Zero music must silence music bus after mute fade even when engine is loud",
            sampleB.copyOfRange(2048, sampleB.size).all { it == 0f },
        )

        // Extreme gain combinations must never exceed MIX_CEILING.
        val extremes = floatArrayOf(-10f, -1f, -0.5f, -0.25f, 0f, 0.25f, 0.5f, 1f, 10f)
        for (e in extremes) {
            for (m in extremes) {
                val mixed = SoundEngine.mixEngineAndMusic(e, m)
                assertFalse("NaN mix for engine=$e music=$m", mixed.isNaN())
                assertFalse("Infinite mix for engine=$e music=$m", mixed.isInfinite())
                assertTrue(
                    "Mix $mixed exceeded MIX_CEILING for engine=$e music=$m",
                    abs(mixed) <= SoundEngine.MIX_CEILING + 1e-6f,
                )
            }
        }
    }

    @Test
    fun allProceduralSfxAreBoundedNormalizedDeterministicAndClickFree() {
        val sfxList = listOf(
            "boostPad" to { SoundEngine.synthesizeBoostPad() },
            "checkpoint" to { SoundEngine.synthesizeCheckpoint() },
            "collision" to { SoundEngine.synthesizeCollision() },
            "lowTimeTick" to { SoundEngine.synthesizeLowTimeTick(urgent = false) },
            "lowTimeUrgent" to { SoundEngine.synthesizeLowTimeTick(urgent = true) },
            "lapComplete" to { SoundEngine.synthesizeLapComplete() },
            "levelClear" to { SoundEngine.synthesizeLevelClear() },
            "timeUp" to { SoundEngine.synthesizeTimeUp() },
            "uiTap" to { SoundEngine.synthesizeUiTap() },
            "uiConfirm" to { SoundEngine.synthesizeUiConfirm() },
            "uiBack" to { SoundEngine.synthesizeUiBack() },
            "countdownTick" to { SoundEngine.synthesizeCountdownTick(isGo = false) },
            "countdownGo" to { SoundEngine.synthesizeCountdownTick(isGo = true) },
            "launchBoost" to { SoundEngine.synthesizeLaunchBoost() },
            "driftTireHiss" to { SoundEngine.synthesizeDriftTireHiss() },
            "nearMiss" to { SoundEngine.synthesizeNearMiss() },
            "slipstream" to { SoundEngine.synthesizeSlipstream() },
            "medalBronze" to { SoundEngine.synthesizeMedalReveal(tier = 0) },
            "medalSilver" to { SoundEngine.synthesizeMedalReveal(tier = 1) },
            "medalGold" to { SoundEngine.synthesizeMedalReveal(tier = 2) },
            "medalApex" to { SoundEngine.synthesizeMedalReveal(tier = 3) },
            "guardrailScrape" to { SoundEngine.synthesizeGuardrailScrape() },
        )

        val medalBuffers = mutableListOf<ShortArray>()
        for ((name, gen) in sfxList) {
            val pcm = gen()
            val pcmRepeat = gen()
            assertTrue("$name must be non-empty", pcm.isNotEmpty())
            assertArrayEquals("$name must be deterministic", pcm, pcmRepeat)

            var peak = 0.0
            var sumSq = 0.0
            for (raw in pcm) {
                val n = raw / 32767.0
                assertFalse("$name produced NaN", n.isNaN())
                assertFalse("$name produced Inf", n.isInfinite())
                val a = abs(n)
                if (a > peak) peak = a
                sumSq += n * n
            }
            val rmsVal = sqrt(sumSq / pcm.size)
            assertTrue("$name peak $peak clipped above 0.96", peak <= 0.96)
            assertTrue("$name peak $peak is too quiet", peak >= 0.60)
            assertTrue("$name RMS $rmsVal is too quiet", rmsVal >= 0.04)

            val first = abs(pcm.first() / 32767.0)
            val last = abs(pcm.last() / 32767.0)
            assertTrue("$name start boundary not faded cleanly: $first", first < 0.01)
            assertTrue("$name end boundary not faded cleanly: $last", last < 0.01)

            if (name.startsWith("medal")) {
                medalBuffers.add(pcm)
            }
        }

        // Countdown GO should be longer than 3-2-1 tick.
        assertTrue(
            "Countdown GO must be longer than countdown tick",
            SoundEngine.synthesizeCountdownTick(isGo = true).size >
                SoundEngine.synthesizeCountdownTick(isGo = false).size,
        )

        // All 4 medal tiers must be distinct waveforms.
        for (i in medalBuffers.indices) {
            for (j in i + 1 until medalBuffers.size) {
                var diffSum = 0.0
                val n = minOf(medalBuffers[i].size, medalBuffers[j].size)
                for (k in 0 until n) {
                    diffSum += abs(medalBuffers[i][k] - medalBuffers[j][k]) / 32767.0
                }
                assertTrue("Medal tiers $i and $j must be distinct", diffSum / n > 0.02)
            }
        }
    }

    @Test
    fun pauseDuckingAppliesLowPassAttenuationWhileStayingAudibleAndClickFree() {
        assertTrue(
            "PAUSE_LP_CUTOFF should sit in gentle warm range",
            RadioSynth.PAUSE_LP_CUTOFF in 0.24f..0.34f,
        )

        for (station in listOf(RadioStation.SYNTHWAVE_DRIVE, RadioStation.TURBO_PULSE)) {
            val playSynth = RadioSynth()
            val pauseSynth = RadioSynth()
            val playSamples = playSynth.renderSamples(station, 44100, isPlaying = true, muted = false)
            val pauseSamples = pauseSynth.renderSamples(station, 44100, isPlaying = false, muted = false)

            val start = 22050
            val end = playSamples.size
            val playRms = rms(playSamples, start, end)
            val pauseRms = rms(pauseSamples, start, end)
            assertTrue("$station paused RMS ($pauseRms) should be lower than playing ($playRms)", pauseRms < playRms * 0.7f)
            assertTrue("$station paused music must stay audible ($pauseRms)", pauseRms > 0.015)

            val playHfRatio = normalizedHfDeltaEnergy(playSamples, start, end)
            val pauseHfRatio = normalizedHfDeltaEnergy(pauseSamples, start, end)
            assertTrue(
                "$station paused HF ratio ($pauseHfRatio) should be attenuated below playing ($playHfRatio)",
                pauseHfRatio < playHfRatio * 0.85,
            )

            val playZcr = zeroCrossingRate(playSamples, start, end)
            val pauseZcr = zeroCrossingRate(pauseSamples, start, end)
            assertTrue(
                "$station paused ZCR ($pauseZcr) should be lower than playing ($playZcr)",
                pauseZcr < playZcr * 0.90,
            )
        }

        // Verify live transition true -> false -> true stays click-free.
        val transitionSynth = RadioSynth()
        val warm = transitionSynth.renderSamples(RadioStation.TURBO_PULSE, 22050, isPlaying = true, muted = false)
        val paused = transitionSynth.renderSamples(RadioStation.TURBO_PULSE, 22050, isPlaying = false, muted = false)
        val resumed = transitionSynth.renderSamples(RadioStation.TURBO_PULSE, 22050, isPlaying = true, muted = false)
        var prev = warm.last()
        var maxDelta = 0f
        for (s in paused) {
            val d = abs(s - prev)
            if (d > maxDelta) maxDelta = d
            prev = s
        }
        for (s in resumed) {
            val d = abs(s - prev)
            if (d > maxDelta) maxDelta = d
            prev = s
        }
        assertTrue("Pause/resume filter transition jump too large: $maxDelta", maxDelta < 0.25f)
    }

    @Test
    fun sfxRateLimiterEnforcesCooldownAndConcurrencyAndReclaimsSlots() {
        assertTrue(
            "Default cooldown should be within 40-60ms",
            SoundEngine.DEFAULT_SFX_COOLDOWN_MS in 40L..60L,
        )
        assertTrue(
            "Max concurrent identical SFX must be <= 8",
            SoundEngine.MAX_CONCURRENT_SAME_SFX <= 8,
        )

        val limiter = SfxRateLimiter(maxConcurrentPerSfx = 8, cooldownMs = 50L)

        // Works cleanly starting at timestamp 0L and blocks inside cooldown.
        assertTrue(limiter.tryAcquire(SfxId.UI_TAP, nowMs = 0L, durationMs = 500L))
        assertFalse(limiter.tryAcquire(SfxId.UI_TAP, nowMs = 0L, durationMs = 500L))
        assertFalse(limiter.tryAcquire(SfxId.UI_TAP, nowMs = 49L, durationMs = 500L))

        // Different SFX id is independent.
        assertTrue(limiter.tryAcquire(SfxId.BOOST_PAD, nowMs = 10L, durationMs = 200L))

        // Fill remaining 7 concurrent slots spaced at cooldown intervals (total 8 active).
        for (i in 1 until 8) {
            assertTrue(
                "Slot $i should be acquired",
                limiter.tryAcquire(SfxId.UI_TAP, nowMs = i * 50L, durationMs = 500L),
            )
        }

        // 9th concurrent stream at t=400ms must be rejected (earliest expires at t=500ms).
        assertFalse(limiter.tryAcquire(SfxId.UI_TAP, nowMs = 400L, durationMs = 500L))

        // At t=500ms slot 0 expires and is reclaimed.
        assertTrue(limiter.tryAcquire(SfxId.UI_TAP, nowMs = 500L, durationMs = 500L))
        // Still blocked at t=520ms by cooldown after the reclaimed acquire.
        assertFalse(limiter.tryAcquire(SfxId.UI_TAP, nowMs = 520L, durationMs = 500L))
        // At t=550ms slot 1 expires and is reclaimed.
        assertTrue(limiter.tryAcquire(SfxId.UI_TAP, nowMs = 550L, durationMs = 500L))
    }

    @Test
    fun headlessSoundEngineHandlesExpandedSfxAndSurfaceStates() {
        val engine = SoundEngine()
        engine.setVolumes(musicVolume = 0.7f, sfxVolume = 0.85f)
        engine.updateEngine(
            speedRatio = 0.85f,
            isBoosting = true,
            isPlaying = true,
            muted = false,
            radioStation = RadioStation.SYNTHWAVE_DRIVE,
            musicVolume = 0.6f,
            sfxVolume = 0.9f,
            isDrifting = true,
            isSlipstreaming = true,
        )
        engine.playUiTap()
        engine.playUiConfirm()
        engine.playUiBack()
        engine.playCountdownTick(3)
        engine.playCountdownTick(2)
        engine.playCountdownTick(1)
        engine.playCountdownTick(0)
        engine.playLaunchBoost()
        engine.playNearMiss()
        engine.playNearMiss(multiplier = 4)
        engine.playSlipstream()
        for (tier in -1..5) {
            engine.playMedalReveal(tier)
        }
        engine.playGuardrailScrape()
        engine.playGuardrailScrape(speedRatio = 0.25f)
        engine.playGuardrailScrape(speedRatio = 1.2f)
        engine.updateEngine(
            speedRatio = 0.0f,
            isBoosting = false,
            isPlaying = false,
            muted = true,
            isDrifting = false,
            isSlipstreaming = false,
        )
        engine.dispose()
    }

    @Test
    fun audioDevicePauseGateInvokesPauseAndResumeOncePerEdgeAndHandlesExceptions() {
        val gate = AudioDevicePauseGate()
        var pauseCalls = 0
        var resumeCalls = 0

        // Unpaused loop ticks should be no-ops initially.
        assertFalse(gate.isDevicePaused)
        repeat(5) {
            gate.sync(wantPaused = false, onPause = { pauseCalls++ }, onResume = { resumeCalls++ })
        }
        assertEquals(0, pauseCalls)
        assertEquals(0, resumeCalls)
        assertFalse(gate.isDevicePaused)

        // Entering paused calls onPause() exactly once across repeated ticks.
        repeat(10) {
            gate.sync(wantPaused = true, onPause = { pauseCalls++ }, onResume = { resumeCalls++ })
        }
        assertEquals(1, pauseCalls)
        assertEquals(0, resumeCalls)
        assertTrue(gate.isDevicePaused)

        // Returning to unpaused calls onResume() exactly once across repeated ticks.
        repeat(10) {
            gate.sync(wantPaused = false, onPause = { pauseCalls++ }, onResume = { resumeCalls++ })
        }
        assertEquals(1, pauseCalls)
        assertEquals(1, resumeCalls)
        assertFalse(gate.isDevicePaused)

        // 15 repeated pause/resume cycles invoke each callback once per cycle.
        repeat(15) {
            gate.sync(wantPaused = true, onPause = { pauseCalls++ }, onResume = { resumeCalls++ })
            gate.sync(wantPaused = true, onPause = { pauseCalls++ }, onResume = { resumeCalls++ })
            gate.sync(wantPaused = false, onPause = { pauseCalls++ }, onResume = { resumeCalls++ })
            gate.sync(wantPaused = false, onPause = { pauseCalls++ }, onResume = { resumeCalls++ })
        }
        assertEquals(16, pauseCalls)
        assertEquals(16, resumeCalls)
        assertFalse(gate.isDevicePaused)

        // If onPause throws, state must remain unpaused so the next tick retries cleanly.
        var threw = false
        try {
            gate.sync(
                wantPaused = true,
                onPause = { throw IllegalStateException("AudioTrack busy") },
                onResume = { resumeCalls++ },
            )
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue(threw)
        assertFalse(gate.isDevicePaused)
        gate.sync(wantPaused = true, onPause = { pauseCalls++ }, onResume = { resumeCalls++ })
        assertTrue(gate.isDevicePaused)
        assertEquals(17, pauseCalls)
    }

    @Test
    fun playerFacingNamesMatchApprovedOriginalCatalog() {
        assertEquals(
            listOf("Synthwave Drive", "Tokyo Rain", "Turbo Pulse", "Midnight Bass", "Off"),
            RadioStation.entries.map { it.label },
        )
        assertEquals(
            listOf("SYNTH", "TOKYO", "TURBO", "BASS", "OFF"),
            RadioStation.entries.map { it.shortLabel },
        )
        assertEquals(
            listOf("Cyber Dusk", "Tokyo Rain", "Amber Horizon", "Noir Chrome"),
            ColorGradePreset.entries.filterNot { it.isBonus }.map { it.label },
        )
        assertEquals(
            listOf("Emerald Midnight", "Chrome Dawn"),
            ColorGradePreset.entries.filter { it.isBonus }.map { it.label },
        )
        assertEquals(
            listOf(
                "Harbor Dusk",
                "Solar Sprint",
                "Midnight Apex",
                "Rainline Express",
                "Chrome Viaduct",
                "Apex Grand Circuit",
            ),
            Levels.all.map { it.name },
        )
    }

    private fun rms(samples: FloatArray, start: Int, end: Int): Double {
        var sumSq = 0.0
        for (i in start until end) {
            val s = samples[i].toDouble()
            sumSq += s * s
        }
        return sqrt(sumSq / (end - start))
    }

    private fun normalizedHfDeltaEnergy(samples: FloatArray, start: Int, end: Int): Double {
        val baseRms = rms(samples, start, end)
        if (baseRms <= 1e-9) return 0.0
        var sumSq = 0.0
        val count = (end - start - 1).coerceAtLeast(1)
        for (i in start + 1 until end) {
            val d = (samples[i] - samples[i - 1]).toDouble()
            sumSq += d * d
        }
        return sqrt(sumSq / count) / baseRms
    }

    private fun zeroCrossingRate(samples: FloatArray, start: Int, end: Int): Double {
        var crossings = 0
        for (i in start + 1 until end) {
            val a = samples[i - 1]
            val b = samples[i]
            if ((a >= 0f && b < 0f) || (a < 0f && b >= 0f)) {
                crossings++
            }
        }
        return crossings.toDouble() / (end - start).coerceAtLeast(1)
    }
}
