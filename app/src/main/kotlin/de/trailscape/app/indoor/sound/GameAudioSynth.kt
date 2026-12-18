package de.trailscape.app.indoor.sound

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/** Musikalische Spiel-Klangereignisse fuer Indoor & Outdoor (ohne externe MP3-Assets). */
enum class GameCue {
    COUNTDOWN_TICK,
    COUNTDOWN_GO,
    XP_TICK,
    INTERVAL_STAR,
    POWERUP_ROULETTE,
    POWERUP_ACTIVATE,
    RIDE_ON_SEND,
    RIDE_ON_RETURN,
    OVERTAKE,
    KOM_CROWN,
    ROUTE_BADGE,
    LEVEL_UP,
    TILE_CONQUERED,
    CHALLENGE_COMPLETE,
}

/**
 * # Reiner JVM-testbarer 16-Bit-PCM-Synthesizer fuer Spiel-Akustik
 *
 * Erzeugt weiche Marimba-/Glocken-/Synth-Klaenge mit sanftem Attack,
 * Oberton-Anteil, harmonischem Ausklingen und klickfreiem Fade-out — ganz ohne
 * Telefon-DTMF-Piepser oder externe Audiodateien.
 */
object GameAudioSynth {
    const val DEFAULT_SAMPLE_RATE: Int = 22050

    private data class Note(
        val startS: Double,
        val durS: Double,
        val freqHz: Double,
        val amp: Double = 0.65,
        val shimmerRatio: Double = 2.0,
    )

    fun synthesize(cue: GameCue, sampleRate: Int = DEFAULT_SAMPLE_RATE): ShortArray {
        val sr = sampleRate.coerceIn(8000, 48000)
        val notes = notesFor(cue)
        val totalS = (notes.maxOfOrNull { it.startS + it.durS } ?: 0.15) + 0.02
        val count = (totalS * sr).roundToInt().coerceAtLeast(1)
        val mix = DoubleArray(count)

        for (n in notes) {
            val startIdx = (n.startS * sr).roundToInt().coerceIn(0, count - 1)
            val noteSamples = (n.durS * sr).roundToInt().coerceAtLeast(16)
            val endIdx = (startIdx + noteSamples).coerceAtMost(count)
            val attackSamples = (0.010 * sr).roundToInt().coerceIn(8, noteSamples / 3)
            val fadeOutSamples = (0.014 * sr).roundToInt().coerceIn(8, noteSamples / 3)

            for (i in startIdx until endIdx) {
                val local = i - startIdx
                val t = local.toDouble() / sr
                val attack = if (local < attackSamples) {
                    0.5 * (1.0 - cos(PI * local / attackSamples))
                } else {
                    1.0
                }
                val rem = endIdx - 1 - i
                val tail = if (rem < fadeOutSamples) {
                    0.5 * (1.0 - cos(PI * rem / fadeOutSamples))
                } else {
                    1.0
                }
                val decay = exp(-t / (n.durS * 0.45).coerceAtLeast(0.03))
                val env = attack * tail * decay
                val phase = 2.0 * PI * n.freqHz * t
                val wave = 0.72 * sin(phase) +
                    0.22 * sin(phase * n.shimmerRatio) * exp(-t * 8.0) +
                    0.06 * sin(phase * 3.0) * exp(-t * 14.0)
                mix[i] += n.amp * env * wave
            }
        }

        // Weicher Master-Limiter + klickfreier End-Fade
        val tailFade = (0.008 * sr).roundToInt().coerceIn(4, count)
        val out = ShortArray(count)
        for (i in 0 until count) {
            val endScale = if (i >= count - tailFade) {
                (count - 1 - i).toDouble() / tailFade
            } else {
                1.0
            }
            val clipped = (mix[i] * endScale).coerceIn(-0.92, 0.92)
            out[i] = (clipped * Short.MAX_VALUE).roundToInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun notesFor(cue: GameCue): List<Note> = when (cue) {
        GameCue.COUNTDOWN_TICK -> listOf(
            Note(0.00, 0.11, 523.25, 0.62), // C5
        )
        GameCue.COUNTDOWN_GO -> listOf(
            Note(0.00, 0.24, 1046.50, 0.65), // C6
            Note(0.01, 0.24, 1318.51, 0.38), // E6
        )
        GameCue.XP_TICK -> listOf(
            Note(0.00, 0.08, 783.99, 0.48), // G5
            Note(0.055, 0.11, 1046.50, 0.56), // C6
        )
        GameCue.INTERVAL_STAR -> listOf(
            Note(0.00, 0.13, 523.25, 0.55), // C5
            Note(0.09, 0.13, 659.25, 0.60), // E5
            Note(0.18, 0.20, 783.99, 0.68), // G5
        )
        GameCue.POWERUP_ROULETTE -> listOf(
            Note(0.00, 0.055, 659.25, 0.42),
            Note(0.045, 0.065, 880.00, 0.48),
        )
        GameCue.POWERUP_ACTIVATE -> listOf(
            Note(0.00, 0.12, 523.25, 0.56), // C5
            Note(0.075, 0.12, 783.99, 0.60), // G5
            Note(0.15, 0.26, 1046.50, 0.72), // C6
            Note(0.16, 0.25, 1318.51, 0.35), // E6 shimmer
        )
        GameCue.RIDE_ON_SEND -> listOf(
            Note(0.00, 0.09, 659.25, 0.55), // E5
            Note(0.065, 0.14, 880.00, 0.64), // A5
        )
        GameCue.RIDE_ON_RETURN -> listOf(
            Note(0.00, 0.10, 880.00, 0.58), // A5
            Note(0.075, 0.16, 1108.73, 0.64), // C#6
        )
        GameCue.OVERTAKE -> listOf(
            Note(0.00, 0.08, 587.33, 0.52), // D5
            Note(0.06, 0.12, 880.00, 0.60), // A5
        )
        GameCue.KOM_CROWN -> listOf(
            Note(0.00, 0.12, 587.33, 0.55), // D5
            Note(0.09, 0.12, 739.99, 0.60), // F#5
            Note(0.18, 0.14, 880.00, 0.64), // A5
            Note(0.28, 0.30, 1174.66, 0.72), // D6
        )
        GameCue.ROUTE_BADGE -> listOf(
            Note(0.00, 0.10, 523.25, 0.52), // C5
            Note(0.08, 0.10, 659.25, 0.56), // E5
            Note(0.16, 0.10, 783.99, 0.60), // G5
            Note(0.24, 0.10, 987.77, 0.64), // B5
            Note(0.32, 0.34, 1046.50, 0.72), // C6
        )
        GameCue.LEVEL_UP -> listOf(
            Note(0.00, 0.13, 392.00, 0.55), // G4
            Note(0.10, 0.13, 493.88, 0.60), // B4
            Note(0.20, 0.15, 587.33, 0.64), // D5
            Note(0.32, 0.38, 783.99, 0.72), // G5
            Note(0.33, 0.36, 987.77, 0.42), // B5
        )
        GameCue.TILE_CONQUERED -> listOf(
            Note(0.00, 0.11, 698.46, 0.55), // F5
            Note(0.08, 0.16, 1046.50, 0.64), // C6
        )
        GameCue.CHALLENGE_COMPLETE -> listOf(
            Note(0.00, 0.11, 659.25, 0.55), // E5
            Note(0.085, 0.11, 830.61, 0.60), // G#5
            Note(0.17, 0.12, 987.77, 0.64), // B5
            Note(0.26, 0.24, 1318.51, 0.68), // E6
        )
    }
}
