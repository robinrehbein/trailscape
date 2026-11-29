package de.trailscape.app.indoor

import android.media.AudioManager
import android.media.ToneGenerator

/**
 * # Prozedurale Spiel-Soundeffekte (Indoor & Outdoor)
 *
 * Erzeugt knackige Arcade-/Zwift-Klaenge ganz ohne externe MP3-Assets ueber
 * Androids `ToneGenerator`:
 *  * Intervall-Countdown (3-2-1-GO!)
 *  * Goldstern- & Combo-Chime
 *  * XP- & Gebiets-Eroberungs-Ton
 *  * Power-Up- & Ride-On-Effekt
 *  * Level-Up-Fanfare
 *
 * Alle Aufrufe sind gegen Robolectric/fehlende Audio-Hardware abgesichert.
 */
object IndoorGameAudio {

    @Volatile
    var enabled: Boolean = true

    private fun playTone(tone: Int, durationMs: Int, volume: Int = 72) {
        if (!enabled) return
        runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, volume)
            tg.startTone(tone, durationMs)
            // Release nach Tonende im Hintergrund vermeiden wir synchron:
            // ToneGenerator wird ueber finalize/GC freigegeben oder nach kurzem Delay.
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                { runCatching { tg.release() } },
                (durationMs + 120).toLong(),
            )
        }
    }

    fun playCountdownBeep(finalGo: Boolean) {
        if (finalGo) {
            playTone(ToneGenerator.TONE_PROP_ACK, 220, 82)
        } else {
            playTone(ToneGenerator.TONE_PROP_BEEP, 95, 68)
        }
    }

    fun playIntervalStarChime() {
        playTone(ToneGenerator.TONE_PROP_BEEP2, 180, 80)
    }

    fun playXpChime() {
        playTone(ToneGenerator.TONE_PROP_PROMPT, 110, 62)
    }

    fun playPowerUpSound() {
        playTone(ToneGenerator.TONE_SUP_CONFIRM, 200, 80)
    }

    fun playRideOnPop() {
        playTone(ToneGenerator.TONE_PROP_ACK, 120, 74)
    }

    fun playLevelUpFanfare() {
        playTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 320, 88)
    }

    fun playTileConqueredChime() {
        playTone(ToneGenerator.TONE_PROP_BEEP2, 150, 76)
    }
}
