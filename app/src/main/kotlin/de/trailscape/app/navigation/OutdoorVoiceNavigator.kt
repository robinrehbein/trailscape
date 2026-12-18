package de.trailscape.app.navigation

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import de.trailscape.app.R
import de.trailscape.app.i18n.AppLocale
import de.trailscape.app.i18n.UiText
import de.trailscape.app.i18n.localizedFor
import de.trailscape.app.voice.ttsLocaleCandidates
import de.trailscape.core.TurnRichtung
import de.trailscape.core.i18n.AppLanguage
import kotlin.math.roundToInt

/** Minimum distance (m) for pre-announcing an upcoming turn. */
internal const val PRE_ANNOUNCEMENT_MIN_M = 120.0

/** Maximum distance (m) for pre-announcing an upcoming turn. */
internal const val PRE_ANNOUNCEMENT_MAX_M = 220.0

/** Maximum distance (m) for triggering the immediate turn cue. */
internal const val IMMEDIATE_TURN_MAX_M = 35.0

/** Default cooldown (ms) between repeated off-route voice alerts. */
internal const val DEFAULT_OFF_ROUTE_COOLDOWN_MS = 30_000L

/** Distance stage of a turn-by-turn voice cue. */
enum class TurnCueStage {
    PRE_ANNOUNCEMENT,
    IMMEDIATE,
}

/** Identifies the next turn along the active route for deduplicated voice cues. */
data class TurnInstruction(
    val turnIndex: Int,
    val direction: TurnRichtung,
)

/** Snapshot of outdoor navigation state consumed by [VoiceGuidancePlanner]. */
data class VoiceNavigationState(
    val nextTurnInstruction: TurnInstruction? = null,
    val distanceToTurnM: Double? = null,
    val offRoute: Boolean = false,
    val arrived: Boolean = false,
    val muted: Boolean = false,
)

/** Discrete voice guidance cue emitted by [VoiceGuidancePlanner]. */
sealed interface VoiceCue {
    data class PreAnnouncement(
        val turnIndex: Int,
        val direction: TurnRichtung,
        val distanceM: Int,
    ) : VoiceCue

    data class ImmediateTurn(
        val turnIndex: Int,
        val direction: TurnRichtung,
    ) : VoiceCue

    data object OffRoute : VoiceCue
    data object BackOnRoute : VoiceCue
    data object Arrival : VoiceCue
}

/**
 * Pure-Kotlin outdoor voice announcement planner.
 *
 * Emits at most one [VoiceCue] per update with strict deduplication per turn index and stage,
 * rate-limited off-route reminders, single arrival cue, and complete suppression when muted.
 */
class VoiceGuidancePlanner(
    private val offRouteCooldownMs: Long = DEFAULT_OFF_ROUTE_COOLDOWN_MS,
    private val includeBackOnRoute: Boolean = false,
) {
    private val spokenStages = mutableSetOf<Pair<Int, TurnCueStage>>()
    private var arrivalAnnounced = false
    private var lastOffRouteAtMs: Long? = null
    private var wasOffRoute = false

    /** Resets all deduplication and cooldown state (e.g. when starting a new route). */
    fun reset() {
        spokenStages.clear()
        arrivalAnnounced = false
        lastOffRouteAtMs = null
        wasOffRoute = false
    }

    /**
     * Evaluates [state] at timestamp [nowMs] and returns at most one [VoiceCue] to speak,
     * or `null` when nothing new should be announced.
     */
    fun plan(state: VoiceNavigationState, nowMs: Long = 0L): VoiceCue? {
        if (state.muted) {
            wasOffRoute = state.offRoute
            return null
        }

        if (state.arrived) {
            wasOffRoute = state.offRoute
            if (arrivalAnnounced) return null
            arrivalAnnounced = true
            return VoiceCue.Arrival
        }

        if (state.offRoute) {
            wasOffRoute = true
            val last = lastOffRouteAtMs
            if (last == null || nowMs - last >= offRouteCooldownMs) {
                lastOffRouteAtMs = nowMs
                return VoiceCue.OffRoute
            }
            return null
        }

        val returnedToRoute = wasOffRoute
        wasOffRoute = false

        val turn = state.nextTurnInstruction
        val distanceM = state.distanceToTurnM
        if (turn != null && distanceM != null && distanceM.isFinite() && distanceM >= 0.0) {
            val immediateKey = turn.turnIndex to TurnCueStage.IMMEDIATE
            val preKey = turn.turnIndex to TurnCueStage.PRE_ANNOUNCEMENT

            if (distanceM <= IMMEDIATE_TURN_MAX_M) {
                if (immediateKey !in spokenStages) {
                    spokenStages += immediateKey
                    // Do not retroactively pre-announce if GPS jumped straight to immediate range.
                    spokenStages += preKey
                    return VoiceCue.ImmediateTurn(turn.turnIndex, turn.direction)
                }
            } else if (distanceM in PRE_ANNOUNCEMENT_MIN_M..PRE_ANNOUNCEMENT_MAX_M) {
                if (preKey !in spokenStages && immediateKey !in spokenStages) {
                    spokenStages += preKey
                    return VoiceCue.PreAnnouncement(
                        turnIndex = turn.turnIndex,
                        direction = turn.direction,
                        distanceM = roundPreAnnouncementDistance(distanceM),
                    )
                }
            }
        }

        if (returnedToRoute && includeBackOnRoute) {
            return VoiceCue.BackOnRoute
        }
        return null
    }
}

internal fun roundPreAnnouncementDistance(distanceM: Double): Int =
    ((distanceM / 50.0).roundToInt() * 50).coerceAtLeast(100)

/** Formats a [VoiceCue] directly into localized DE/EN speech text without Android dependencies. */
fun formatVoiceCue(cue: VoiceCue, language: AppLanguage): String = when (cue) {
    is VoiceCue.PreAnnouncement -> when (language) {
        AppLanguage.DE -> "In ${cue.distanceM} Metern ${directionText(cue.direction, language)} abbiegen"
        AppLanguage.EN -> "In ${cue.distanceM} metres, turn ${directionText(cue.direction, language)}"
    }

    is VoiceCue.ImmediateTurn -> when (language) {
        AppLanguage.DE -> "Jetzt ${directionText(cue.direction, language)} abbiegen"
        AppLanguage.EN -> "Turn ${directionText(cue.direction, language)} now"
    }

    VoiceCue.OffRoute -> when (language) {
        AppLanguage.DE -> "Du bist abseits der Route."
        AppLanguage.EN -> "You’re off route."
    }

    VoiceCue.BackOnRoute -> when (language) {
        AppLanguage.DE -> "Zurück auf der Route."
        AppLanguage.EN -> "Back on route."
    }

    VoiceCue.Arrival -> when (language) {
        AppLanguage.DE -> "Ziel erreicht."
        AppLanguage.EN -> "You’ve arrived."
    }
}

private fun directionText(direction: TurnRichtung, language: AppLanguage): String = when (language) {
    AppLanguage.DE -> when (direction) {
        TurnRichtung.LINKS -> "links"
        TurnRichtung.RECHTS -> "rechts"
        TurnRichtung.KEHRE_LINKS -> "scharf links"
        TurnRichtung.KEHRE_RECHTS -> "scharf rechts"
    }

    AppLanguage.EN -> when (direction) {
        TurnRichtung.LINKS -> "left"
        TurnRichtung.RECHTS -> "right"
        TurnRichtung.KEHRE_LINKS -> "sharp left"
        TurnRichtung.KEHRE_RECHTS -> "sharp right"
    }
}

/** Maps a [VoiceCue] to its localized `:app` string resource representation. */
internal fun VoiceCue.toUiText(): UiText = when (this) {
    is VoiceCue.PreAnnouncement -> UiText.Res(
        R.string.map_voice_pre_turn,
        listOf(distanceM, UiText.Res(directionStringRes(direction))),
    )

    is VoiceCue.ImmediateTurn -> UiText.Res(
        R.string.map_voice_immediate_turn,
        listOf(UiText.Res(directionStringRes(direction))),
    )

    VoiceCue.OffRoute -> UiText.Res(R.string.map_voice_off_route)
    VoiceCue.BackOnRoute -> UiText.Res(R.string.map_voice_back_on_route)
    VoiceCue.Arrival -> UiText.Res(R.string.map_voice_arrived)
}

private fun directionStringRes(direction: TurnRichtung): Int = when (direction) {
    TurnRichtung.LINKS -> R.string.map_voice_turn_left
    TurnRichtung.RECHTS -> R.string.map_voice_turn_right
    TurnRichtung.KEHRE_LINKS -> R.string.map_voice_turn_sharp_left
    TurnRichtung.KEHRE_RECHTS -> R.string.map_voice_turn_sharp_right
}

/**
 * Local-only Android [TextToSpeech] navigator for outdoor turn-by-turn voice guidance.
 *
 * Lazily initializes TTS on the first unmuted cue, uses navigation guidance audio attributes
 * with transient ducking focus, respects the current DE/EN app locale, and fails silently when
 * no TTS engine is installed on the device.
 */
class OutdoorVoiceNavigator(
    context: Context,
    private val planner: VoiceGuidancePlanner = VoiceGuidancePlanner(includeBackOnRoute = true),
) : AutoCloseable {

    private val appContext = context.applicationContext
    private val lock = Any()

    private data class QueuedSpeech(val text: String, val language: AppLanguage)

    private var tts: TextToSpeech? = null
    private var ready = false
    private var failed = false
    private var closed = false
    private val missingLanguages = mutableSetOf<AppLanguage>()
    private var engineLanguage: AppLanguage? = null
    private val pending = ArrayDeque<QueuedSpeech>()
    private var openUtterances = 0
    private var nextUtteranceId = 0L

    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null

    private val audioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val progressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit
        override fun onDone(utteranceId: String?) = onUtteranceFinished()

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) = onUtteranceFinished()

        override fun onError(utteranceId: String?, errorCode: Int) = onUtteranceFinished()
    }

    /** Evaluates [state] and speaks any resulting voice cue in the active app locale. */
    fun onStateUpdate(state: VoiceNavigationState, nowMs: Long = System.currentTimeMillis()) {
        if (state.muted) {
            planner.plan(state, nowMs)
            stopSpeaking()
            return
        }
        val cue = planner.plan(state, nowMs) ?: return
        val language = AppLocale.current(appContext)
        val text = runCatching {
            cue.toUiText().resolve(appContext.localizedFor(language))
        }.getOrElse {
            formatVoiceCue(cue, language)
        }
        speak(text, language)
    }

    /** Speaks a single localized sentence directly (e.g. rerouting or outdoor workout cues) when not muted. */
    fun announceDirect(muted: Boolean, textProvider: (de.trailscape.core.i18n.CoreTexts) -> String) {
        if (muted) return
        val language = AppLocale.current(appContext)
        val text = textProvider(de.trailscape.core.i18n.coreTexts(language))
        if (text.isNotBlank()) speak(text, language)
    }

    /** Announces route recalculation when not muted. */
    fun announceRerouted(muted: Boolean) {
        announceDirect(muted) { it.speech.routeRecalculated() }
    }

    /** Resets planner state for a new route and stops any ongoing speech. */
    fun reset() {
        planner.reset()
        stopSpeaking()
    }

    /** Stops queued and active speech and releases transient audio focus without destroying TTS. */
    fun stopSpeaking() {
        synchronized(lock) {
            pending.clear()
            openUtterances = 0
            try {
                tts?.stop()
            } catch (_: Exception) {
                // Ignore engine shutdown/binder errors while stopping.
            }
            abandonAudioFocus()
        }
    }

    /** Releases the underlying [TextToSpeech] engine and transient audio focus. */
    override fun close() {
        synchronized(lock) {
            closed = true
            pending.clear()
            openUtterances = 0
            try {
                tts?.stop()
                tts?.shutdown()
            } catch (_: Exception) {
                // Ignore unavailable or already-dead TTS services.
            }
            tts = null
            ready = false
            failed = false
            missingLanguages.clear()
            engineLanguage = null
            abandonAudioFocus()
        }
    }

    private fun speak(text: String, language: AppLanguage) {
        val speech = QueuedSpeech(text, language)
        synchronized(lock) {
            if (closed || failed) return
            if (audioManager == null) {
                audioManager = runCatching {
                    appContext.getSystemService(AudioManager::class.java)
                }.getOrNull()
            }

            val engine = tts
            if (engine == null) {
                pending.addLast(speech)
                var syncInitStatus: Int? = null
                var assigning = true
                val created = try {
                    TextToSpeech(appContext) { status ->
                        if (assigning) {
                            syncInitStatus = status
                        } else {
                            onInit(status)
                        }
                    }
                } catch (_: Exception) {
                    failed = true
                    pending.clear()
                    null
                }
                tts = created
                assigning = false
                syncInitStatus?.let { onInit(it) }
                return
            }

            if (ready) {
                speakNow(engine, speech)
            } else {
                pending.addLast(speech)
            }
        }
    }

    private fun onInit(status: Int) {
        synchronized(lock) {
            val engine = tts
            if (closed || status != TextToSpeech.SUCCESS || engine == null) {
                discardEngine()
                return
            }
            runCatching { engine.setAudioAttributes(audioAttributes) }
            engine.setOnUtteranceProgressListener(progressListener)
            ready = true
            while (pending.isNotEmpty()) {
                speakNow(engine, pending.removeFirst())
            }
        }
    }

    private fun applyLanguage(engine: TextToSpeech, language: AppLanguage): Boolean {
        if (language in missingLanguages) return false
        if (engineLanguage == language) return true
        val locale = ttsLocaleCandidates(language).firstOrNull { candidate ->
            val availability = try {
                engine.isLanguageAvailable(candidate)
            } catch (_: Exception) {
                TextToSpeech.LANG_NOT_SUPPORTED
            }
            availability >= TextToSpeech.LANG_AVAILABLE
        }
        val result = if (locale == null) {
            TextToSpeech.LANG_NOT_SUPPORTED
        } else {
            try {
                engine.setLanguage(locale)
            } catch (_: Exception) {
                TextToSpeech.LANG_NOT_SUPPORTED
            }
        }
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            missingLanguages += language
            engineLanguage = null
            return false
        }
        engineLanguage = language
        return true
    }

    private fun speakNow(engine: TextToSpeech, speech: QueuedSpeech) {
        if (!applyLanguage(engine, speech.language)) return
        if (openUtterances == 0) requestAudioFocus()
        openUtterances++
        val result = try {
            engine.speak(speech.text, TextToSpeech.QUEUE_ADD, null, "trailscape-nav-${nextUtteranceId++}")
        } catch (_: Exception) {
            TextToSpeech.ERROR
        }
        if (result != TextToSpeech.SUCCESS) {
            openUtterances = (openUtterances - 1).coerceAtLeast(0)
            if (openUtterances == 0) abandonAudioFocus()
        }
    }

    private fun onUtteranceFinished() {
        synchronized(lock) {
            openUtterances = (openUtterances - 1).coerceAtLeast(0)
            if (openUtterances == 0) abandonAudioFocus()
        }
    }

    private fun discardEngine() {
        failed = true
        pending.clear()
        runCatching { tts?.shutdown() }
        tts = null
        ready = false
        engineLanguage = null
    }

    private fun requestAudioFocus() {
        val manager = audioManager ?: return
        try {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(audioAttributes)
                .build()
            focusRequest = request
            manager.requestAudioFocus(request)
        } catch (_: Exception) {
            focusRequest = null
        }
    }

    private fun abandonAudioFocus() {
        val request = focusRequest ?: return
        focusRequest = null
        runCatching { audioManager?.abandonAudioFocusRequest(request) }
    }
}
