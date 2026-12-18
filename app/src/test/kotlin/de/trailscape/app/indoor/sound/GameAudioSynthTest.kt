package de.trailscape.app.indoor.sound

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GameAudioSynthTest {

    @Test
    fun allGameCuesSynthesizeBoundedClickFreePcm() {
        for (cue in GameCue.entries) {
            val samples = GameAudioSynth.synthesize(cue)
            assertTrue(samples.size >= 1600, "$cue unexpectedly short: ${samples.size}")
            val peak = samples.maxOf { abs(it.toInt()) }
            assertTrue(peak in 2_000..32_767, "$cue peak out of healthy range: $peak")
            // Klickfrei am Anfang und Ende
            assertTrue(abs(samples.first().toInt()) < 500, "$cue start click: ${samples.first()}")
            assertEquals(0, samples.last().toInt(), "$cue tail should end smoothly at 0")
        }
    }
}
