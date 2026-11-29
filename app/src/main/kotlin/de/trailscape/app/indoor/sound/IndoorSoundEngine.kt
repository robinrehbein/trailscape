package de.trailscape.app.indoor.sound

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import de.trailscape.core.indoor.ErgState
import de.trailscape.core.indoor.IndoorMode
import de.trailscape.core.indoor.IndoorPhase
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/** Road surface acoustics modeled by [CyclingAudioSynth]. */
enum class RoadSurfaceSound {
    ASPHALT,
    GRAVEL,
    COBBLE,
}

/** Real-time ride telemetry consumed by [CyclingAudioSynth] and [IndoorSoundEngine]. */
data class SoundTelemetry(
    val speedMps: Double,
    val cadenceRpm: Double,
    val surface: RoadSurfaceSound = RoadSurfaceSound.ASPHALT,
    val paused: Boolean = false,
)

/** Procedural workout audio cue kinds detected by [WorkoutCueTracker]. */
internal enum class WorkoutCueKind {
    COUNTDOWN_TICK,
    INTERVAL_CHANGE,
}

/**
 * Pure JVM-testable state machine detecting structured workout cue transitions:
 * - [WorkoutCueKind.INTERVAL_CHANGE] on workout interval start, step change, and completion.
 * - [WorkoutCueKind.COUNTDOWN_TICK] once per second at 3, 2, and 1 seconds remaining.
 */
internal class WorkoutCueTracker {
    private var lastStepIndex: Int = -1
    private var lastCountdownSec: Int = -1
    private var lastDone: Boolean = false

    fun reset() {
        lastStepIndex = -1
        lastCountdownSec = -1
        lastDone = false
    }

    fun step(
        phase: IndoorPhase,
        mode: IndoorMode,
        erg: ErgState?,
        active: Boolean = true,
    ): WorkoutCueKind? {
        if (!active || phase != IndoorPhase.RUNNING || mode != IndoorMode.ERG || erg == null) {
            return null
        }
        if (erg.done) {
            if (!lastDone) {
                lastDone = true
                lastCountdownSec = -1
                return WorkoutCueKind.INTERVAL_CHANGE
            }
            return null
        }
        lastDone = false
        if (erg.stepIndex != lastStepIndex) {
            lastStepIndex = erg.stepIndex
            val rem = erg.stepRemainingS
            lastCountdownSec = if (rem in 1..3) rem else -1
            return WorkoutCueKind.INTERVAL_CHANGE
        }
        val rem = erg.stepRemainingS
        if (rem in 1..3 && rem != lastCountdownSec) {
            lastCountdownSec = rem
            return WorkoutCueKind.COUNTDOWN_TICK
        }
        return null
    }
}

/**
 * Pure JVM-testable procedural cycling audio synthesizer.
 *
 * Generates 16-bit mono PCM audio from deterministic noise, surface-dependent filters,
 * speed-scaled freehub pawl clicks, high-speed wind rush, and a subtle two-note KOM/sprint
 * arch chime without external audio assets or Android framework dependencies.
 */
internal class CyclingAudioSynth(private val sampleRate: Int = DEFAULT_SAMPLE_RATE) {
    private val safeSampleRate: Int = sampleRate.coerceAtLeast(8000)

    // Precomputed per-sample filter/smoothing coefficients.
    private val speedAlpha: Double = 1.0 - exp(-1.0 / (0.018 * safeSampleRate))
    private val envAlpha: Double = 1.0 - exp(-1.0 / (0.008 * safeSampleRate))
    private val surfaceAlpha: Double = 1.0 - exp(-1.0 / (0.050 * safeSampleRate))
    private val decayFactor: Double = exp(-1.0 / (0.015 * safeSampleRate))
    private val gravelGrainDecay: Double = exp(-1.0 / (0.0028 * safeSampleRate))
    private val cobbleDecay: Double = exp(-1.0 / (0.015 * safeSampleRate))
    private val cobbleLpAlpha: Double = lowPassAlpha(195.0)
    private val windHpAlpha: Double = lowPassAlpha(560.0)
    private val windLpAlpha: Double = lowPassAlpha(2600.0)

    private val freehubMaxSamples: Int = (0.004 * safeSampleRate).toInt().coerceAtLeast(16)
    private val chimeNote2StartSample: Int = (0.11 * safeSampleRate).toInt()
    private val chimeTotalSamples: Int = (0.46 * safeSampleRate).toInt()
    private val countdownTotalSamples: Int = (0.095 * safeSampleRate).toInt().coerceAtLeast(32)
    private val arpeggioNote2StartSample: Int = (0.085 * safeSampleRate).toInt()
    private val arpeggioNote3StartSample: Int = (0.170 * safeSampleRate).toInt()
    private val arpeggioTotalSamples: Int = (0.480 * safeSampleRate).toInt().coerceAtLeast(64)

    // Deterministic Xorshift64* state.
    private var rngState: Long = 0x123456789ABCDEF0L

    // Smoothed telemetry & envelope state.
    private var smoothedSpeed: Double = 0.0
    private var resumeEnvelope: Double = 0.0
    private var freehubEnv: Double = 0.0
    private var windEnv: Double = 0.0

    // Surface crossfade weights.
    private var surfaceInitialized: Boolean = false
    private var wAsphalt: Double = 1.0
    private var wGravel: Double = 0.0
    private var wCobble: Double = 0.0

    // Tire filter states.
    private var asphaltLp1: Double = 0.0
    private var asphaltLp2: Double = 0.0

    private var gravelBpZ1: Double = 0.0
    private var gravelBpZ2: Double = 0.0
    private var gravelGrainEnv: Double = 0.0
    private var gravelB0: Double = 0.0
    private var gravelB2: Double = 0.0
    private var gravelA1: Double = 0.0
    private var gravelA2: Double = 0.0
    private var lastGravelFc: Double = -1.0

    private var cobblePhase: Double = 0.0
    private var cobbleImpactEnv: Double = 0.0
    private var cobbleTonePhase: Double = 0.0
    private var cobbleToneFreq: Double = 78.0
    private var cobbleLp: Double = 0.0

    // Wind filter states.
    private var windHpLp: Double = 0.0
    private var windLp: Double = 0.0
    private var windLfoPhase: Double = 0.0

    // Freehub pawl click state.
    private var wasCoasting: Boolean = false
    private var freehubPhase: Double = 0.92
    private var clickActiveSamples: Int = freehubMaxSamples
    private var clickJitter: Double = 1.0

    // Arch chime state.
    private val chimeRequested = AtomicBoolean(false)
    private var chimeActive: Boolean = false
    private var chimeSampleIndex: Int = 0

    // Workout cue state (880 Hz countdown tick vs 3-note interval arpeggio).
    private val cueRequested = AtomicInteger(CUE_NONE)
    private var cueActive: Boolean = false
    private var cueIsCountdown: Boolean = true
    private var cueSampleIndex: Int = 0

    /** Schedules a subtle two-note rising harmonic chime (~523 Hz -> 659 Hz, 0.35s decay). */
    fun triggerArchChime() {
        chimeRequested.set(true)
    }

    /**
     * Schedules a procedural workout cue:
     * - [isCountdown] = `true`: crisp 880 Hz beep for 3-2-1 s countdown ticks.
     * - [isCountdown] = `false`: uplifting 3-note major arpeggio (523 -> 659 -> 784 Hz) for interval start/change.
     */
    fun triggerWorkoutCue(isCountdown: Boolean) {
        cueRequested.set(if (isCountdown) CUE_COUNTDOWN else CUE_ARPEGGIO)
    }

    /**
     * Renders [out.size] mono 16-bit PCM samples into [out] for the current [telemetry].
     *
     * When [telemetry.paused] is true or [masterGain] <= 0f, outputs zeros while smoothly
     * decaying internal filter and envelope states.
     */
    fun renderBlock(out: ShortArray, telemetry: SoundTelemetry, masterGain: Float = 0.35f) {
        if (out.isEmpty()) return

        if (chimeRequested.compareAndSet(true, false)) {
            chimeActive = true
            chimeSampleIndex = 0
        }
        val cueReq = cueRequested.getAndSet(CUE_NONE)
        if (cueReq != CUE_NONE) {
            cueActive = true
            cueIsCountdown = (cueReq == CUE_COUNTDOWN)
            cueSampleIndex = 0
        }

        val safeGain = if (masterGain.isFinite() && masterGain > 0f) masterGain.toDouble() else 0.0
        if (telemetry.paused || safeGain <= 0.0) {
            renderSilentWithDecay(out)
            return
        }

        val targetSpeed = if (telemetry.speedMps.isFinite()) telemetry.speedMps.coerceIn(0.0, 45.0) else 0.0
        val targetCadence = if (telemetry.cadenceRpm.isFinite()) telemetry.cadenceRpm.coerceIn(0.0, 250.0) else 0.0

        val targetAsphalt = if (telemetry.surface == RoadSurfaceSound.ASPHALT) 1.0 else 0.0
        val targetGravel = if (telemetry.surface == RoadSurfaceSound.GRAVEL) 1.0 else 0.0
        val targetCobble = if (telemetry.surface == RoadSurfaceSound.COBBLE) 1.0 else 0.0
        if (!surfaceInitialized) {
            wAsphalt = targetAsphalt
            wGravel = targetGravel
            wCobble = targetCobble
            surfaceInitialized = true
        }

        for (i in out.indices) {
            // Smooth scalar controls.
            smoothedSpeed += speedAlpha * (targetSpeed - smoothedSpeed)
            resumeEnvelope += envAlpha * (1.0 - resumeEnvelope)
            wAsphalt += surfaceAlpha * (targetAsphalt - wAsphalt)
            wGravel += surfaceAlpha * (targetGravel - wGravel)
            wCobble += surfaceAlpha * (targetCobble - wCobble)

            // Refresh gravel bandpass coefficients periodically as speed changes.
            if (i and 31 == 0) {
                val gravelFc = (850.0 + smoothedSpeed * 45.0).coerceIn(800.0, 1900.0)
                if (abs(gravelFc - lastGravelFc) > 2.0) {
                    updateGravelBandpass(gravelFc)
                    lastGravelFc = gravelFc
                }
            }

            val n1 = nextWhiteNoise()
            val n2 = nextWhiteNoise()

            // 1. Tire rolling hum across surfaces.
            val tireScale = if (smoothedSpeed <= 0.1) {
                0.0
            } else {
                (smoothedSpeed / 14.0).coerceIn(0.0, 1.5).pow(0.75)
            }

            val asphaltFc = (160.0 + smoothedSpeed * 12.0).coerceIn(140.0, 420.0)
            val asphaltAlpha = lowPassAlpha(asphaltFc)
            asphaltLp1 += asphaltAlpha * (n1 - asphaltLp1)
            asphaltLp2 += asphaltAlpha * (asphaltLp1 - asphaltLp2)
            val asphaltSample = asphaltLp2 * 1.15

            val grainProb = (smoothedSpeed * 11.0 / safeSampleRate).coerceIn(0.0, 0.05)
            if (abs(n2) < grainProb) {
                gravelGrainEnv = 0.6 + 0.4 * abs(nextWhiteNoise())
            } else {
                gravelGrainEnv *= gravelGrainDecay
            }
            val gravelExciter = n1 * 0.65 + n2 * gravelGrainEnv * 1.65
            val gravelBp = gravelB0 * gravelExciter + gravelBpZ1
            gravelBpZ1 = -gravelA1 * gravelBp + gravelBpZ2
            gravelBpZ2 = gravelB2 * gravelExciter - gravelA2 * gravelBp
            val gravelSample = gravelBp * 0.65

            if (smoothedSpeed > 0.1) {
                val cobbleFreq = (smoothedSpeed / 0.42).coerceIn(5.0, 40.0)
                cobblePhase += cobbleFreq / safeSampleRate
                if (cobblePhase >= 1.0) {
                    cobblePhase -= 1.0
                    cobbleImpactEnv = 0.75 + 0.25 * n2
                    cobbleTonePhase = 0.0
                    cobbleToneFreq = 72.0 + 18.0 * n2
                }
            }
            cobbleTonePhase += TWO_PI * cobbleToneFreq / safeSampleRate
            if (cobbleTonePhase >= TWO_PI) cobbleTonePhase -= TWO_PI
            cobbleImpactEnv *= cobbleDecay
            cobbleLp += cobbleLpAlpha * (n1 - cobbleLp)
            val cobbleThump = cobbleImpactEnv * cos(cobbleTonePhase)
            val cobbleSample = 0.14 * cobbleThump + 1.15 * cobbleLp * (0.55 + 0.45 * cobbleImpactEnv)

            val tireMix = tireScale * (
                wAsphalt * asphaltSample +
                    wGravel * gravelSample +
                    wCobble * cobbleSample
                )

            // 2. Freehub pawl clicks when coasting above 3.5 m/s with cadence < 12 rpm.
            val coasting = smoothedSpeed > 3.5 && targetCadence < 12.0
            if (coasting && !wasCoasting) {
                freehubPhase = 0.92
            }
            wasCoasting = coasting
            val targetFreehubEnv = if (coasting) 1.0 else 0.0
            freehubEnv += envAlpha * (targetFreehubEnv - freehubEnv)

            var freehubSample = 0.0
            if (coasting) {
                val speedFrac = ((smoothedSpeed - 3.5) / (16.0 - 3.5)).coerceIn(0.0, 1.0)
                val clickRateHz = 28.0 + speedFrac * 20.0
                freehubPhase += clickRateHz / safeSampleRate
                if (freehubPhase >= 1.0) {
                    freehubPhase -= 1.0
                    clickActiveSamples = 0
                    clickJitter = 0.92 + 0.08 * n2
                }
            }
            if (clickActiveSamples < freehubMaxSamples) {
                val tClick = clickActiveSamples.toDouble() / safeSampleRate
                val clickDecay = exp(-tClick / 0.00072)
                val ring = 0.65 * cos(TWO_PI * 2450.0 * tClick) + 0.35 * cos(TWO_PI * 3950.0 * tClick)
                freehubSample = freehubEnv * clickJitter * clickDecay * (0.80 * ring + 0.20 * n2) * 0.62
                clickActiveSamples++
            }

            // 3. Gentle high-pass wind rush ramping in above 9.0 m/s (~32 km/h).
            val targetWindEnv = if (smoothedSpeed > 9.0) {
                val frac = ((smoothedSpeed - 9.0) / 9.0).coerceIn(0.0, 1.5)
                (frac * frac).coerceIn(0.0, 1.35) * 0.22
            } else {
                0.0
            }
            windEnv += envAlpha * (targetWindEnv - windEnv)
            windHpLp += windHpAlpha * (n2 - windHpLp)
            val windHp = n2 - windHpLp
            windLp += windLpAlpha * (windHp - windLp)
            windLfoPhase += TWO_PI * 0.42 / safeSampleRate
            if (windLfoPhase >= TWO_PI) windLfoPhase -= TWO_PI
            val windSample = windEnv * windLp * (0.88 + 0.12 * sin(windLfoPhase))

            // 4. Rising two-note harmonic KOM/Sprint arch chime (~523 Hz -> 659 Hz).
            val chimeSample = nextChimeSample()

            // 5. Procedural workout countdown tick (880 Hz) or interval-change 3-note arpeggio.
            val cueSample = nextWorkoutCueSample()

            val combined = (tireMix + freehubSample + windSample + chimeSample + cueSample) * safeGain * resumeEnvelope
            if (!combined.isFinite()) {
                resetFilterStates()
                out[i] = 0
            } else {
                val soft = tanh(combined)
                val pcm = (soft * Short.MAX_VALUE.toDouble())
                    .roundToInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                out[i] = pcm.toShort()
            }
        }
    }

    private fun renderSilentWithDecay(out: ShortArray) {
        for (i in out.indices) {
            smoothedSpeed *= decayFactor
            resumeEnvelope *= decayFactor
            freehubEnv *= decayFactor
            windEnv *= decayFactor
            asphaltLp1 *= decayFactor
            asphaltLp2 *= decayFactor
            gravelBpZ1 *= decayFactor
            gravelBpZ2 *= decayFactor
            gravelGrainEnv *= gravelGrainDecay
            cobbleImpactEnv *= cobbleDecay
            cobbleLp *= decayFactor
            windHpLp *= decayFactor
            windLp *= decayFactor
            if (clickActiveSamples < freehubMaxSamples) {
                clickActiveSamples++
            }
            if (chimeActive) {
                chimeSampleIndex++
                if (chimeSampleIndex >= chimeTotalSamples) {
                    chimeActive = false
                }
            }
            if (cueActive) {
                cueSampleIndex++
                val total = if (cueIsCountdown) countdownTotalSamples else arpeggioTotalSamples
                if (cueSampleIndex >= total) {
                    cueActive = false
                }
            }
            if (freehubEnv < 1e-4) {
                wasCoasting = false
            }
            out[i] = 0
        }
    }

    private fun nextChimeSample(): Double {
        if (!chimeActive) return 0.0
        val idx = chimeSampleIndex++
        if (idx >= chimeTotalSamples) {
            chimeActive = false
            return 0.0
        }

        val t1 = idx.toDouble() / safeSampleRate
        val att1 = (t1 / 0.006).coerceIn(0.0, 1.0)
        val env1 = att1 * exp(-t1 / 0.11)
        val w1 = TWO_PI * 523.25 * t1
        val tone1 = 0.78 * sin(w1) + 0.17 * sin(2.0 * w1) + 0.05 * sin(3.0 * w1)

        var note2 = 0.0
        if (idx >= chimeNote2StartSample) {
            val t2 = (idx - chimeNote2StartSample).toDouble() / safeSampleRate
            val att2 = (t2 / 0.006).coerceIn(0.0, 1.0)
            val env2 = att2 * exp(-t2 / 0.095)
            val w2 = TWO_PI * 659.25 * t2
            val tone2 = 0.78 * sin(w2) + 0.17 * sin(2.0 * w2) + 0.05 * sin(3.0 * w2)
            note2 = env2 * tone2
        }

        val tailRemaining = (chimeTotalSamples - idx).toDouble() / safeSampleRate
        val endTaper = (tailRemaining / 0.030).coerceIn(0.0, 1.0)
        return 0.30 * endTaper * (env1 * tone1 + note2)
    }

    private fun nextWorkoutCueSample(): Double {
        if (!cueActive) return 0.0
        val idx = cueSampleIndex++
        if (cueIsCountdown) {
            if (idx >= countdownTotalSamples) {
                cueActive = false
                return 0.0
            }
            val t = idx.toDouble() / safeSampleRate
            val att = (t / 0.003).coerceIn(0.0, 1.0)
            val tailRemaining = (countdownTotalSamples - idx).toDouble() / safeSampleRate
            val endTaper = (tailRemaining / 0.015).coerceIn(0.0, 1.0)
            val env = att * exp(-t / 0.035) * endTaper
            val w = TWO_PI * 880.0 * t
            val tone = 0.85 * sin(w) + 0.15 * sin(2.0 * w)
            return 0.36 * env * tone
        }

        if (idx >= arpeggioTotalSamples) {
            cueActive = false
            return 0.0
        }
        val t1 = idx.toDouble() / safeSampleRate
        val att1 = (t1 / 0.005).coerceIn(0.0, 1.0)
        val env1 = att1 * exp(-t1 / 0.090)
        val w1 = TWO_PI * 523.25 * t1
        val note1 = env1 * (0.78 * sin(w1) + 0.17 * sin(2.0 * w1) + 0.05 * sin(3.0 * w1))

        var note2 = 0.0
        if (idx >= arpeggioNote2StartSample) {
            val t2 = (idx - arpeggioNote2StartSample).toDouble() / safeSampleRate
            val att2 = (t2 / 0.005).coerceIn(0.0, 1.0)
            val env2 = att2 * exp(-t2 / 0.095)
            val w2 = TWO_PI * 659.25 * t2
            note2 = env2 * (0.78 * sin(w2) + 0.17 * sin(2.0 * w2) + 0.05 * sin(3.0 * w2))
        }

        var note3 = 0.0
        if (idx >= arpeggioNote3StartSample) {
            val t3 = (idx - arpeggioNote3StartSample).toDouble() / safeSampleRate
            val att3 = (t3 / 0.005).coerceIn(0.0, 1.0)
            val env3 = att3 * exp(-t3 / 0.135)
            val w3 = TWO_PI * 783.99 * t3
            note3 = env3 * (0.78 * sin(w3) + 0.17 * sin(2.0 * w3) + 0.05 * sin(3.0 * w3))
        }

        val tailRemaining = (arpeggioTotalSamples - idx).toDouble() / safeSampleRate
        val endTaper = (tailRemaining / 0.030).coerceIn(0.0, 1.0)
        return 0.30 * endTaper * (note1 + note2 + note3)
    }

    private fun updateGravelBandpass(fc: Double) {
        val clampedFc = fc.coerceIn(40.0, safeSampleRate * 0.42)
        val w0 = TWO_PI * clampedFc / safeSampleRate
        val sinW0 = sin(w0)
        val cosW0 = cos(w0)
        val alpha = sinW0 / (2.0 * GRAVEL_Q)
        val invA0 = 1.0 / (1.0 + alpha)
        gravelB0 = alpha * invA0
        gravelB2 = -alpha * invA0
        gravelA1 = (-2.0 * cosW0) * invA0
        gravelA2 = (1.0 - alpha) * invA0
    }

    private fun lowPassAlpha(fc: Double): Double {
        val clamped = fc.coerceIn(20.0, safeSampleRate * 0.45)
        return 1.0 - exp(-TWO_PI * clamped / safeSampleRate)
    }

    private fun nextWhiteNoise(): Double {
        var x = rngState
        x = x xor (x ushr 12)
        x = x xor (x shl 25)
        x = x xor (x ushr 27)
        rngState = x
        val mixed = x * 0x2545F4914F6CDD1DL
        val unit = (mixed ushr 11).toDouble() / 9007199254740992.0
        return unit * 2.0 - 1.0
    }

    private fun resetFilterStates() {
        asphaltLp1 = 0.0
        asphaltLp2 = 0.0
        gravelBpZ1 = 0.0
        gravelBpZ2 = 0.0
        gravelGrainEnv = 0.0
        cobbleImpactEnv = 0.0
        cobbleLp = 0.0
        windHpLp = 0.0
        windLp = 0.0
        resumeEnvelope = 0.0
    }

    companion object {
        const val DEFAULT_SAMPLE_RATE: Int = 22050
        private const val TWO_PI: Double = 2.0 * PI
        private const val GRAVEL_Q: Double = 1.35
        private const val CUE_NONE: Int = 0
        private const val CUE_COUNTDOWN: Int = 1
        private const val CUE_ARPEGGIO: Int = 2
    }
}

/**
 * Local-first procedural cycling soundscape runtime backed by Android [AudioTrack].
 *
 * Streams synthesized mono 22.05 kHz 16-bit PCM audio on a lightweight daemon thread and
 * persists the user's mute/enable toggle locally in [SharedPreferences]. Gracefully falls
 * back to silent no-op operation if [AudioTrack] is unavailable (e.g. headless environments).
 */
class IndoorSoundEngine(context: Context) {
    private val appContext = context.applicationContext ?: context
    private val prefs = runCatching { appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }.getOrNull()
    private val enabledFlag = AtomicBoolean(runCatching { prefs?.getBoolean(KEY_ENABLED, true) ?: true }.getOrDefault(true))

    internal val synth = CyclingAudioSynth(SAMPLE_RATE)
    private val lock = ReentrantLock()
    private val stateChanged = lock.newCondition()

    @Volatile
    private var latestTelemetry: SoundTelemetry = SoundTelemetry(speedMps = 0.0, cadenceRpm = 0.0)

    @Volatile
    private var paused: Boolean = false

    private val released = AtomicBoolean(false)

    @Volatile
    private var audioUnavailable: Boolean = false

    @get:JvmName("getEnabledFlag")
    @set:JvmName("setEnabledFlag")
    var enabled: Boolean
        get() = enabledFlag.get()
        set(value) {
            if (released.get()) return
            val prev = enabledFlag.getAndSet(value)
            runCatching { prefs?.edit()?.putBoolean(KEY_ENABLED, value)?.apply() }
            if (prev != value) {
                lock.withLock {
                    if (value) {
                        audioUnavailable = false
                    }
                    stateChanged.signalAll()
                }
            }
        }

    /** Convenience inverse of [enabled] indicating whether soundscape & cues are muted. */
    var muted: Boolean
        get() = !enabled
        set(value) {
            enabled = !value
        }

    private val streamThread: Thread = Thread(::runAudioLoop, THREAD_NAME).apply {
        isDaemon = true
        start()
    }

    /** Updates the current ride telemetry rendered by the audio stream. */
    fun update(telemetry: SoundTelemetry) {
        if (released.get()) return
        latestTelemetry = telemetry
    }

    /** Triggers the subtle two-note KOM/Sprint arch chime overlay. */
    fun triggerArchChime() {
        if (released.get() || !enabledFlag.get() || paused) return
        synth.triggerArchChime()
    }

    /**
     * Triggers a procedural workout audio cue unless muted or paused:
     * - [isCountdown] = `true`: crisp 880 Hz countdown tick (3-2-1 s remaining).
     * - [isCountdown] = `false`: uplifting 3-note arpeggio for interval start/change.
     */
    fun triggerWorkoutCue(isCountdown: Boolean) {
        if (released.get() || !enabledFlag.get() || paused) return
        synth.triggerWorkoutCue(isCountdown)
    }

    /** Enables or disables soundscape playback and persists the choice locally. */
    fun setEnabled(enabled: Boolean) {
        this.enabled = enabled
    }

    /** Returns whether the soundscape is currently enabled. */
    fun isEnabled(): Boolean = enabled

    /** Pauses audio streaming until [resume] is called. */
    fun pause() {
        if (released.get()) return
        lock.withLock {
            paused = true
            stateChanged.signalAll()
        }
    }

    /** Resumes audio streaming if enabled. */
    fun resume() {
        if (released.get()) return
        lock.withLock {
            paused = false
            audioUnavailable = false
            stateChanged.signalAll()
        }
    }

    /** Permanently stops the streaming thread and releases the underlying [AudioTrack]. */
    fun release() {
        if (!released.compareAndSet(false, true)) return
        lock.withLock {
            stateChanged.signalAll()
        }
        if (Thread.currentThread() !== streamThread) {
            runCatching { streamThread.join(150L) }
        }
    }

    private fun runAudioLoop() {
        val pcmBuffer = ShortArray(BLOCK_SAMPLES)
        var track: AudioTrack? = null

        try {
            while (!released.get()) {
                val shouldStream = enabledFlag.get() && !paused && !audioUnavailable
                if (!shouldStream) {
                    pauseAndFlushTrack(track)
                    // Drain envelopes, filters, and any active chime smoothly before idling.
                    repeat(20) {
                        synth.renderBlock(pcmBuffer, latestTelemetry.copy(paused = true), MASTER_GAIN)
                    }
                    waitForStateChange()
                    continue
                }

                if (track == null) {
                    track = createAudioTrack()
                    if (track == null) {
                        audioUnavailable = true
                        continue
                    }
                }

                val activeTrack = track
                val started = runCatching {
                    if (activeTrack.playState != AudioTrack.PLAYSTATE_PLAYING) {
                        activeTrack.play()
                    }
                    true
                }.getOrDefault(false)

                if (!started) {
                    releaseTrack(activeTrack)
                    track = null
                    audioUnavailable = true
                    continue
                }

                synth.renderBlock(pcmBuffer, latestTelemetry, MASTER_GAIN)
                val written = runCatching {
                    activeTrack.write(pcmBuffer, 0, pcmBuffer.size, AudioTrack.WRITE_BLOCKING)
                }.getOrDefault(AudioTrack.ERROR_DEAD_OBJECT)

                if (written < 0) {
                    releaseTrack(activeTrack)
                    track = null
                    if (written != AudioTrack.ERROR_DEAD_OBJECT) {
                        audioUnavailable = true
                    }
                }
            }
        } finally {
            releaseTrack(track)
        }
    }

    private fun waitForStateChange() {
        lock.withLock {
            while (!released.get() && (!enabledFlag.get() || paused || audioUnavailable)) {
                try {
                    stateChanged.await()
                } catch (_: InterruptedException) {
                    if (released.get()) break
                }
            }
        }
    }

    private fun createAudioTrack(): AudioTrack? = runCatching {
        val minBytes = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBytes <= 0) return@runCatching null

        val bufferBytes = maxOf(minBytes, BLOCK_SAMPLES * Short.SIZE_BYTES * BUFFER_MULTIPLIER)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            null
        } else {
            track
        }
    }.getOrNull()

    private fun pauseAndFlushTrack(track: AudioTrack?) {
        if (track == null) return
        runCatching {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                track.pause()
                track.flush()
            }
        }
    }

    private fun releaseTrack(track: AudioTrack?) {
        if (track == null) return
        runCatching {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                track.pause()
                track.flush()
            }
            track.stop()
        }
        runCatching { track.release() }
    }

    companion object {
        private const val PREFS_NAME = "trailscape.indoor.sound"
        private const val KEY_ENABLED = "enabled"
        private const val THREAD_NAME = "TrailscapeIndoorSound"
        private const val SAMPLE_RATE = CyclingAudioSynth.DEFAULT_SAMPLE_RATE
        private const val BLOCK_SAMPLES = 512
        private const val BUFFER_MULTIPLIER = 4
        private const val MASTER_GAIN = 0.35f
    }
}
