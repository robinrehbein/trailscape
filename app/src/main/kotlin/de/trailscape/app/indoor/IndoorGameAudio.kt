package de.trailscape.app.indoor

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import de.trailscape.app.indoor.sound.GameAudioSynth
import de.trailscape.app.indoor.sound.GameCue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * # Musikalische Spiel-Soundeffekte (Indoor & Outdoor)
 *
 * Spielt weiche, prozedurale 16-Bit-PCM-Klaenge aus [GameAudioSynth] ueber
 * `AudioTrack` ab (ganz ohne externe MP3-Assets und ohne DTMF-Piepser).
 * Alle Aufrufe sind gegen Robolectric/fehlende Audio-Hardware abgesichert.
 */
object IndoorGameAudio {

    @Volatile
    var enabled: Boolean = true

    private const val MAX_QUEUED_CUES = 2

    private val cache = ConcurrentHashMap<GameCue, ShortArray>()
    private val queuedCount = AtomicInteger(0)
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "trailscape-game-audio").apply { isDaemon = true }
    }

    fun playCue(cue: GameCue) {
        if (!enabled) return
        if (queuedCount.incrementAndGet() > MAX_QUEUED_CUES) {
            queuedCount.decrementAndGet()
            return
        }
        executor.execute {
            try {
                if (!enabled) return@execute
                runCatching {
                    val samples = cache.getOrPut(cue) { GameAudioSynth.synthesize(cue) }
                    val sr = GameAudioSynth.DEFAULT_SAMPLE_RATE
                    val minBytes = AudioTrack.getMinBufferSize(
                        sr,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                    )
                    if (minBytes <= 0) return@runCatching
                    val pcmBytes = samples.size * 2
                    val bufBytes = maxOf(minBytes, pcmBytes)
                    val track = AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_GAME)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build(),
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setSampleRate(sr)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .build(),
                        )
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .setBufferSizeInBytes(bufBytes)
                        .build()
                    try {
                        track.write(samples, 0, samples.size)
                        track.play()
                        val durationMs = ((samples.size * 1000L) / sr) + 35L
                        Thread.sleep(durationMs)
                    } finally {
                        runCatching { track.stop() }
                        runCatching { track.release() }
                    }
                }
            } finally {
                queuedCount.decrementAndGet()
            }
        }
    }

    fun playCountdownBeep(finalGo: Boolean) {
        playCue(if (finalGo) GameCue.COUNTDOWN_GO else GameCue.COUNTDOWN_TICK)
    }

    fun playIntervalStarChime() = playCue(GameCue.INTERVAL_STAR)

    fun playXpChime() = playCue(GameCue.XP_TICK)

    fun playPowerUpRoulette() = playCue(GameCue.POWERUP_ROULETTE)

    fun playPowerUpSound() = playCue(GameCue.POWERUP_ACTIVATE)

    fun playRideOnSend() = playCue(GameCue.RIDE_ON_SEND)

    fun playRideOnReturn() = playCue(GameCue.RIDE_ON_RETURN)

    fun playRideOnPop() = playCue(GameCue.RIDE_ON_SEND)

    fun playOvertakePing() = playCue(GameCue.OVERTAKE)

    fun playKomFanfare() = playCue(GameCue.KOM_CROWN)

    fun playRouteBadgeFanfare() = playCue(GameCue.ROUTE_BADGE)

    fun playLevelUpFanfare() = playCue(GameCue.LEVEL_UP)

    fun playTileConqueredChime() = playCue(GameCue.TILE_CONQUERED)

    fun playChallengeComplete() = playCue(GameCue.CHALLENGE_COMPLETE)
}
