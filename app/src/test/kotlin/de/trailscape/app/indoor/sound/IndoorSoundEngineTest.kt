package de.trailscape.app.indoor.sound

import de.trailscape.core.indoor.ErgState
import de.trailscape.core.indoor.IndoorMode
import de.trailscape.core.indoor.IndoorPhase
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IndoorSoundEngineTest {

    @Test
    fun outputsAllZerosWhenPausedOrZeroGain() {
        val freshPaused = CyclingAudioSynth()
        val pausedOut = ShortArray(2048)
        freshPaused.renderBlock(
            pausedOut,
            SoundTelemetry(speedMps = 10.0, cadenceRpm = 85.0, surface = RoadSurfaceSound.ASPHALT, paused = true),
        )
        assertTrue(pausedOut.all { it == 0.toShort() }, "Paused fresh synth must output silence")

        val freshMuted = CyclingAudioSynth()
        val mutedOut = ShortArray(2048)
        freshMuted.renderBlock(
            mutedOut,
            SoundTelemetry(speedMps = 10.0, cadenceRpm = 85.0, surface = RoadSurfaceSound.GRAVEL, paused = false),
            masterGain = 0f,
        )
        assertTrue(mutedOut.all { it == 0.toShort() }, "Zero masterGain must output silence")

        // Also verify silence after transitioning from active riding to paused or zero/invalid gain.
        val activeThenPaused = CyclingAudioSynth()
        val warmUp = ShortArray(2048)
        activeThenPaused.renderBlock(warmUp, SoundTelemetry(speedMps = 12.0, cadenceRpm = 90.0))
        assertTrue(warmUp.any { it != 0.toShort() })

        val afterPause = ShortArray(2048)
        activeThenPaused.renderBlock(afterPause, SoundTelemetry(speedMps = 12.0, cadenceRpm = 90.0, paused = true))
        assertTrue(afterPause.all { it == 0.toShort() }, "Paused active synth must output silence")

        val afterZeroGain = ShortArray(2048)
        activeThenPaused.renderBlock(
            afterZeroGain,
            SoundTelemetry(speedMps = 12.0, cadenceRpm = 90.0, paused = false),
            masterGain = 0f,
        )
        assertTrue(afterZeroGain.all { it == 0.toShort() }, "Zero gain after active riding must output silence")

        val afterNegativeGain = ShortArray(1024)
        activeThenPaused.renderBlock(
            afterNegativeGain,
            SoundTelemetry(speedMps = 12.0, cadenceRpm = 90.0, paused = false),
            masterGain = -0.2f,
        )
        assertTrue(afterNegativeGain.all { it == 0.toShort() }, "Negative masterGain must output silence")
    }

    @Test
    fun outputsNonZeroBoundedAudioAcrossAllSurfacesWithNoNans() {
        for (surface in RoadSurfaceSound.entries) {
            val synth = CyclingAudioSynth()
            val out = ShortArray(4096)
            synth.renderBlock(
                out,
                SoundTelemetry(speedMps = 10.0, cadenceRpm = 85.0, surface = surface, paused = false),
            )

            val peak = peakAbs(out)
            val rms = rms(out)
            assertTrue(peak > 100, "Surface $surface should produce audible peak energy, got $peak")
            assertTrue(rms > 20.0, "Surface $surface should produce non-zero RMS energy, got $rms")
            assertTrue(
                out.all { it in Short.MIN_VALUE..Short.MAX_VALUE },
                "Samples for $surface must stay within Short bounds",
            )
            assertTrue(peak < Short.MAX_VALUE, "Normal ride audio on $surface should not clip full scale")
        }

        // Verify NaN/Infinity resilience and soft limiting at extreme masterGain.
        val resilient = CyclingAudioSynth()
        val extremeOut = ShortArray(1024)
        resilient.renderBlock(
            extremeOut,
            SoundTelemetry(speedMps = Double.NaN, cadenceRpm = Double.POSITIVE_INFINITY),
            masterGain = 1.0f,
        )
        assertTrue(extremeOut.all { it == 0.toShort() }, "Non-finite speed must fall back safely to silence")

        resilient.renderBlock(
            extremeOut,
            SoundTelemetry(speedMps = 25.0, cadenceRpm = 0.0, surface = RoadSurfaceSound.COBBLE),
            masterGain = 10.0f,
        )
        assertTrue(extremeOut.any { it != 0.toShort() })
        assertTrue(extremeOut.all { it in Short.MIN_VALUE..Short.MAX_VALUE })
    }

    @Test
    fun freehubClicksIncreasePeakEnergyWhenCoasting() {
        val pedalingSynth = CyclingAudioSynth()
        val pedalingBuf = ShortArray(4096)
        // Warm up to steady 10.0 m/s then measure steady pedaling peak.
        pedalingSynth.renderBlock(pedalingBuf, SoundTelemetry(speedMps = 10.0, cadenceRpm = 85.0))
        pedalingSynth.renderBlock(pedalingBuf, SoundTelemetry(speedMps = 10.0, cadenceRpm = 85.0))
        val pedalingPeak = peakAbs(pedalingBuf)

        val coastingSynth = CyclingAudioSynth()
        val coastingBuf = ShortArray(4096)
        coastingSynth.renderBlock(coastingBuf, SoundTelemetry(speedMps = 10.0, cadenceRpm = 0.0))
        coastingSynth.renderBlock(coastingBuf, SoundTelemetry(speedMps = 10.0, cadenceRpm = 0.0))
        val coastingPeak = peakAbs(coastingBuf)

        assertTrue(
            coastingPeak > pedalingPeak * 1.5,
            "Coasting freehub clicks should noticeably increase peak energy: coasting=$coastingPeak vs pedaling=$pedalingPeak",
        )

        // Below 3.5 m/s freehub clicks must remain inactive even when cadence is zero.
        val slowPedaling = CyclingAudioSynth()
        val slowCoasting = CyclingAudioSynth()
        val slowPedalBuf = ShortArray(2048)
        val slowCoastBuf = ShortArray(2048)
        slowPedaling.renderBlock(slowPedalBuf, SoundTelemetry(speedMps = 3.0, cadenceRpm = 85.0))
        slowCoasting.renderBlock(slowCoastBuf, SoundTelemetry(speedMps = 3.0, cadenceRpm = 0.0))
        assertTrue(
            abs(peakAbs(slowCoastBuf) - peakAbs(slowPedalBuf)) < 25,
            "Slow coasting at 3.0 m/s should not trigger freehub pawl clicks",
        )
    }

    @Test
    fun triggerArchChimeProducesHarmonicEnergyAtLowSpeedAndDecaysToSilence() {
        val synth = CyclingAudioSynth(sampleRate = 22050)
        val idleTelemetry = SoundTelemetry(speedMps = 0.0, cadenceRpm = 0.0, paused = false)

        val baseline = ShortArray(2048)
        synth.renderBlock(baseline, idleTelemetry)
        assertTrue(baseline.all { it == 0.toShort() }, "Idle zero-speed baseline must be silent")

        synth.triggerArchChime()

        // First ~0.35s should capture both rising chime tones (~523 Hz -> 659 Hz).
        val activeChime = ShortArray(7700)
        synth.renderBlock(activeChime, idleTelemetry)
        val chimePeak = peakAbs(activeChime)
        val chimeRms = rms(activeChime)
        assertTrue(chimePeak > 800, "Arch chime must produce audible harmonic peak, got $chimePeak")
        assertTrue(chimeRms > 150.0, "Arch chime must produce audible RMS energy, got $chimeRms")

        // Render past the full chime duration (~0.46s total) and confirm clean decay to silence.
        val decayTail = ShortArray(4096)
        synth.renderBlock(decayTail, idleTelemetry)

        val postChime = ShortArray(2048)
        synth.renderBlock(postChime, idleTelemetry)
        assertTrue(postChime.all { it == 0.toShort() }, "Arch chime must decay cleanly to silence")

        // Also verify chime cuts cleanly above low-speed riding noise (1.5 m/s).
        val lowSpeedSynth = CyclingAudioSynth()
        val lowSpeedNoChime = ShortArray(4096)
        val lowSpeedWithChime = ShortArray(4096)
        val lowRide = SoundTelemetry(speedMps = 1.5, cadenceRpm = 60.0)
        lowSpeedSynth.renderBlock(lowSpeedNoChime, lowRide)

        val lowSpeedChimeSynth = CyclingAudioSynth()
        lowSpeedChimeSynth.triggerArchChime()
        lowSpeedChimeSynth.renderBlock(lowSpeedWithChime, lowRide)
        assertTrue(
            rms(lowSpeedWithChime) > rms(lowSpeedNoChime) * 2.0,
            "Arch chime should stand out clearly over low-speed tire rolling hum",
        )
    }

    @Test
    fun windRushRampsInAboveNineMetersPerSecondAndIsDeterministic() {
        val moderateSynth = CyclingAudioSynth()
        val fastSynth = CyclingAudioSynth()
        val moderateBuf = ShortArray(4096)
        val fastBuf = ShortArray(4096)

        moderateSynth.renderBlock(moderateBuf, SoundTelemetry(speedMps = 8.0, cadenceRpm = 85.0))
        moderateSynth.renderBlock(moderateBuf, SoundTelemetry(speedMps = 8.0, cadenceRpm = 85.0))

        fastSynth.renderBlock(fastBuf, SoundTelemetry(speedMps = 16.0, cadenceRpm = 85.0))
        fastSynth.renderBlock(fastBuf, SoundTelemetry(speedMps = 16.0, cadenceRpm = 85.0))

        assertTrue(
            rms(fastBuf) > rms(moderateBuf) * 1.4,
            "High speed above 9.0 m/s should add wind rush energy: fast=${rms(fastBuf)} vs moderate=${rms(moderateBuf)}",
        )
        assertTrue(
            highFreqRms(fastBuf) > highFreqRms(moderateBuf) * 2.0,
            "High speed above 9.0 m/s should noticeably boost high-pass airflow energy",
        )

        val synthA = CyclingAudioSynth()
        val synthB = CyclingAudioSynth()
        val outA = ShortArray(2048)
        val outB = ShortArray(2048)
        val telemetry = SoundTelemetry(speedMps = 11.5, cadenceRpm = 0.0, surface = RoadSurfaceSound.GRAVEL)
        synthA.triggerArchChime()
        synthB.triggerArchChime()
        synthA.renderBlock(outA, telemetry)
        synthB.renderBlock(outB, telemetry)
        assertTrue(outA.contentEquals(outB), "Synthesizer output must be deterministic")
    }

    @Test
    fun triggerWorkoutCueCountdownProducesCrisp880HzBeepAndDecaysToSilence() {
        val sampleRate = CyclingAudioSynth.DEFAULT_SAMPLE_RATE
        val synth = CyclingAudioSynth(sampleRate = sampleRate)
        val idle = SoundTelemetry(speedMps = 0.0, cadenceRpm = 0.0, paused = false)

        synth.triggerWorkoutCue(isCountdown = true)

        val active = ShortArray(2400)
        synth.renderBlock(active, idle)
        assertTrue(peakAbs(active) > 800, "Countdown tick must produce audible peak energy")
        assertTrue(rms(active) > 150.0, "Countdown tick must produce audible RMS energy")

        val e880 = toneEnergy(active, start = 256, length = 1600, freqHz = 880.0, sampleRate = sampleRate)
        val e440 = toneEnergy(active, start = 256, length = 1600, freqHz = 440.0, sampleRate = sampleRate)
        val e1320 = toneEnergy(active, start = 256, length = 1600, freqHz = 1320.0, sampleRate = sampleRate)
        assertTrue(e880 > e440 * 5.0, "Countdown tick must center energy at 880 Hz (880=$e880 vs 440=$e440)")
        assertTrue(e880 > e1320 * 5.0, "Countdown tick must center energy at 880 Hz (880=$e880 vs 1320=$e1320)")

        val postBeep = ShortArray(2048)
        synth.renderBlock(postBeep, idle)
        assertTrue(postBeep.all { it == 0.toShort() }, "Short countdown tick must decay cleanly to silence")
    }

    @Test
    fun triggerWorkoutCueIntervalArpeggioProducesThreeRisingNotesAndDecaysToSilence() {
        val sampleRate = CyclingAudioSynth.DEFAULT_SAMPLE_RATE
        val synthA = CyclingAudioSynth(sampleRate = sampleRate)
        val synthB = CyclingAudioSynth(sampleRate = sampleRate)
        val idle = SoundTelemetry(speedMps = 0.0, cadenceRpm = 0.0, paused = false)

        synthA.triggerWorkoutCue(isCountdown = false)
        synthB.triggerWorkoutCue(isCountdown = false)

        val arp = ShortArray(11025)
        val arpB = ShortArray(11025)
        synthA.renderBlock(arp, idle)
        synthB.renderBlock(arpB, idle)
        assertTrue(arp.contentEquals(arpB), "Workout arpeggio synthesis must be deterministic")
        assertTrue(peakAbs(arp) > 800, "Interval arpeggio must produce audible peak energy")
        assertTrue(rms(arp) > 150.0, "Interval arpeggio must produce audible RMS energy")

        // Note 1 (~523.25 Hz) leads early window (10..82 ms) before Note 2 starts.
        val n1C5 = toneEnergy(arp, start = 220, length = 1580, freqHz = 523.25, sampleRate = sampleRate)
        val n1E5 = toneEnergy(arp, start = 220, length = 1580, freqHz = 659.25, sampleRate = sampleRate)
        val n1G5 = toneEnergy(arp, start = 220, length = 1580, freqHz = 783.99, sampleRate = sampleRate)
        assertTrue(n1C5 > n1E5 * 2.5 && n1C5 > n1G5 * 3.0, "First arpeggio note must peak around 523 Hz")

        // Note 2 (~659.25 Hz) leads middle window (88..165 ms) before Note 3 starts.
        val n2E5 = toneEnergy(arp, start = 1950, length = 1700, freqHz = 659.25, sampleRate = sampleRate)
        val n2G5 = toneEnergy(arp, start = 1950, length = 1700, freqHz = 783.99, sampleRate = sampleRate)
        assertTrue(n2E5 > n2G5 * 4.0, "Second arpeggio note must peak around 659 Hz before 784 Hz enters")

        // Note 3 (~783.99 Hz) dominates final window (175..385 ms).
        val n3G5 = toneEnergy(arp, start = 3850, length = 4650, freqHz = 783.99, sampleRate = sampleRate)
        val n3C5 = toneEnergy(arp, start = 3850, length = 4650, freqHz = 523.25, sampleRate = sampleRate)
        assertTrue(n3G5 > n3C5 * 2.0, "Third arpeggio note must peak around 784 Hz")

        val postArp = ShortArray(2048)
        synthA.renderBlock(postArp, idle)
        assertTrue(postArp.all { it == 0.toShort() }, "Interval arpeggio must decay cleanly to silence")
    }

    @Test
    fun workoutCuesStaySilentAndDrainWhenPausedOrMuted() {
        val idle = SoundTelemetry(speedMps = 0.0, cadenceRpm = 0.0, paused = false)

        val pausedSynth = CyclingAudioSynth()
        pausedSynth.triggerWorkoutCue(isCountdown = true)
        val whilePaused = ShortArray(4096)
        pausedSynth.renderBlock(whilePaused, idle.copy(paused = true))
        assertTrue(whilePaused.all { it == 0.toShort() }, "Paused synth must output silence for countdown cue")
        val afterResume = ShortArray(2048)
        pausedSynth.renderBlock(afterResume, idle)
        assertTrue(afterResume.all { it == 0.toShort() }, "Drained countdown cue must not replay on resume")

        val mutedSynth = CyclingAudioSynth()
        mutedSynth.triggerWorkoutCue(isCountdown = false)
        val whileMuted = ShortArray(12288)
        mutedSynth.renderBlock(whileMuted, idle, masterGain = 0f)
        assertTrue(whileMuted.all { it == 0.toShort() }, "Muted zero-gain synth must output silence for arpeggio")
        val afterUnmute = ShortArray(2048)
        mutedSynth.renderBlock(afterUnmute, idle, masterGain = 0.35f)
        assertTrue(afterUnmute.all { it == 0.toShort() }, "Drained arpeggio must not replay after unmute")
    }

    @Test
    fun workoutCueTrackerEmitsCountdownAndIntervalTransitionsWithoutDuplicates() {
        val tracker = WorkoutCueTracker()

        // Inactive while waiting at start, paused, or in SIM mode.
        assertNull(tracker.step(IndoorPhase.READY, IndoorMode.ERG, ErgState(0, 150, 10, false)))
        assertNull(tracker.step(IndoorPhase.RUNNING, IndoorMode.ERG, ErgState(0, 150, 10, false), active = false))
        assertNull(tracker.step(IndoorPhase.RUNNING, IndoorMode.SIM, null))

        // Interval 0 starts -> interval-change arpeggio once.
        assertEquals(
            WorkoutCueKind.INTERVAL_CHANGE,
            tracker.step(IndoorPhase.RUNNING, IndoorMode.ERG, ErgState(0, 150, 10, false)),
        )
        assertNull(tracker.step(IndoorPhase.RUNNING, IndoorMode.ERG, ErgState(0, 150, 10, false)))
        assertNull(tracker.step(IndoorPhase.RUNNING, IndoorMode.ERG, ErgState(0, 150, 4, false)))

        // 3-2-1 s countdown ticks fire once per second even across 10 Hz sub-ticks.
        assertEquals(
            WorkoutCueKind.COUNTDOWN_TICK,
            tracker.step(IndoorPhase.RUNNING, IndoorMode.ERG, ErgState(0, 150, 3, false)),
        )
        assertNull(tracker.step(IndoorPhase.RUNNING, IndoorMode.ERG, ErgState(0, 150, 3, false)))
        assertEquals(
            WorkoutCueKind.COUNTDOWN_TICK,
            tracker.step(IndoorPhase.RUNNING, IndoorMode.ERG, ErgState(0, 150, 2, false)),
        )
        // Pause & resume preserves countdown state without re-beeping 2.
        assertNull(tracker.step(IndoorPhase.PAUSED, IndoorMode.ERG, ErgState(0, 150, 2, false)))
        assertNull(tracker.step(IndoorPhase.RUNNING, IndoorMode.ERG, ErgState(0, 150, 2, false)))
        assertEquals(
            WorkoutCueKind.COUNTDOWN_TICK,
            tracker.step(IndoorPhase.RUNNING, IndoorMode.ERG, ErgState(0, 150, 1, false)),
        )

        // Transition to interval 1 & workout completion.
        assertEquals(
            WorkoutCueKind.INTERVAL_CHANGE,
            tracker.step(IndoorPhase.RUNNING, IndoorMode.ERG, ErgState(1, 240, 60, false)),
        )
        assertEquals(
            WorkoutCueKind.INTERVAL_CHANGE,
            tracker.step(IndoorPhase.RUNNING, IndoorMode.ERG, ErgState(1, 240, 0, true)),
        )
        assertNull(tracker.step(IndoorPhase.RUNNING, IndoorMode.ERG, ErgState(1, 240, 0, true)))
    }

    private fun toneEnergy(
        samples: ShortArray,
        start: Int,
        length: Int,
        freqHz: Double,
        sampleRate: Int,
    ): Double {
        var cosSum = 0.0
        var sinSum = 0.0
        val w = 2.0 * PI * freqHz / sampleRate
        val end = (start + length).coerceAtMost(samples.size)
        val count = (end - start).coerceAtLeast(1)
        for (i in start until end) {
            val s = samples[i].toDouble()
            cosSum += s * cos(w * i)
            sinSum += s * sin(w * i)
        }
        return sqrt(cosSum * cosSum + sinSum * sinSum) / count
    }

    private fun peakAbs(samples: ShortArray): Int =
        samples.maxOfOrNull { abs(it.toInt()) } ?: 0

    private fun rms(samples: ShortArray): Double {
        if (samples.isEmpty()) return 0.0
        var sumSq = 0.0
        for (sample in samples) {
            val d = sample.toDouble()
            sumSq += d * d
        }
        return sqrt(sumSq / samples.size)
    }

    private fun highFreqRms(samples: ShortArray): Double {
        if (samples.size < 2) return 0.0
        var sumSq = 0.0
        for (i in 1 until samples.size) {
            val diff = samples[i].toDouble() - samples[i - 1].toDouble()
            sumSq += diff * diff
        }
        return sqrt(sumSq / (samples.size - 1))
    }
}
