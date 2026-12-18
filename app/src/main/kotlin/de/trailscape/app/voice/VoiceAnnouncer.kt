package de.trailscape.app.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import de.trailscape.app.i18n.AppLocale
import de.trailscape.app.record.sprachansagenAktiviert
import de.trailscape.core.i18n.AppLanguage
import de.trailscape.core.i18n.SpeechTexts
import de.trailscape.core.i18n.coreTexts
import java.util.Locale

/**
 * Lokale Sprachansagen ueber die Android-Sprachausgabe
 * ([android.speech.tts.TextToSpeech]) — der einzige Ort in der App, an dem
 * TTS auftaucht (dasselbe Muster wie `wear/WearBridge.kt` fuer die
 * Data-Layer-API: ein Prozess-Singleton, das jede Ausnahme schluckt, weil
 * weder Aufzeichnung noch Navigation an einer fehlenden Sprachausgabe
 * scheitern duerfen).
 *
 * **Alles lokal**: Gesprochen wird ueber die auf dem Geraet installierte
 * TTS-Engine. Trailscape schickt dafuer nichts ins Netz; ob die
 * Engine des Herstellers ihrerseits offline spricht, entscheidet deren
 * Konfiguration — die ueblichen Engines haben deutsche und englische
 * Offline-Stimmen.
 *
 * **In der App-Sprache**: Der Aufrufer reicht keinen fertigen Satz, sondern
 * eine Funktion auf [SpeechTexts] herein ([sagAn]). Der Announcer bestimmt
 * die Sprache ([AppLocale.current]), baut daraus den Satz und stellt die
 * Engine auf dieselbe Sprache ein (Kandidaten siehe [ttsLocaleCandidates]).
 * Wechselt die Sprache zwischen zwei Ansagen, wird die Engine umgestellt.
 *
 * ## Verhalten
 *  * **Default AUS**: [sagAn] prueft den Hauptschalter „Sprachansagen"
 *    (Mehr → Aufzeichnung, siehe `record/RecordingSettings.kt`) bei jedem
 *    Aufruf selbst — die Aufrufer muessen nur noch ihre eigenen
 *    Unterschalter pruefen (Abbiegehinweise, Kilometer-Ansagen).
 *  * **Trotz Musik hoerbar, ohne sie zu stoppen**: Vor der ersten Aeusserung
 *    wird Audiofokus mit `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` angefragt —
 *    ein laufender Player wird leiser („Ducking"), nicht pausiert. Sobald
 *    die letzte Aeusserung der Warteschlange gesprochen ist, wird der Fokus
 *    wieder freigegeben und die Musik kehrt auf volle Lautstaerke zurueck.
 *  * **Warteschlange statt Abschneiden** ([TextToSpeech.QUEUE_ADD]): Faellt
 *    ein Abbiegehinweis mit einem Kilometer-Meilenstein zusammen, werden
 *    beide nacheinander gesprochen, keiner verschluckt.
 *  * **Graceful ohne Engine**: Meldet die Initialisierung einen Fehler,
 *    verstummen alle Ansagen still ([gescheitert]); fehlt nur die Stimme
 *    einer Sprache, verstummen die Ansagen in dieser Sprache
 *    ([fehlendeSprachen]) — kein Absturz, keine Fehlermeldungsflut waehrend
 *    der Fahrt. Die
 *    Vibrationswarnung (siehe `Vibration.kt`) haengt bewusst NICHT an
 *    dieser Klasse und funktioniert dann weiterhin.
 *
 * ## Lebenszyklus
 * Die Engine wird beim ersten [sagAn] gebaut (lazy — wer Sprachansagen nie
 * einschaltet, bezahlt keinen TTS-Dienst) und lebt dann fuer den Prozess.
 * [shutdown] gibt sie explizit frei und setzt das Singleton so zurueck, dass
 * ein spaeteres [sagAn] sie neu baut. Die Init-Callbacks der Engine kommen
 * auf einem Binder-/Main-Thread, gesprochen wird u. a. vom
 * Aufzeichnungs-Thread des `RecordingService` — daher der [lock] um jeden
 * Zustandszugriff.
 */
object VoiceAnnouncer {

    private val lock = Any()

    private var tts: TextToSpeech? = null

    /** Engine initialisiert — es darf gesprochen werden. */
    private var bereit = false

    /**
     * Engine fehlt oder laesst sich nicht initialisieren — alle Ansagen
     * verfallen still. Wird nur von [shutdown] zurueckgesetzt (naechster
     * Versuch z. B. nach Installation einer Engine erst im naechsten Prozess
     * bzw. nach Reset).
     */
    private var gescheitert = false

    /**
     * Sprachen, fuer die die Engine keine Stimme hat
     * (`LANG_MISSING_DATA`/`LANG_NOT_SUPPORTED`) — Ansagen in diesen
     * Sprachen verfallen still, die anderen laufen weiter.
     */
    private val fehlendeSprachen = mutableSetOf<AppLanguage>()

    /** Die Sprache, auf die die Engine zuletzt eingestellt wurde. */
    private var engineSprache: AppLanguage? = null

    /** Ein Text samt der Sprache, in der er gebaut wurde. */
    private data class Ansage(val text: String, val sprache: AppLanguage)

    /** Vor Abschluss der Engine-Initialisierung angefallene Texte. */
    private val wartend = ArrayDeque<Ansage>()

    /** Zahl der an die Engine uebergebenen, noch nicht fertig gesprochenen Texte. */
    private var offen = 0

    private var laufendeId = 0L

    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null

    /** Sprachcharakter der Ansagen — Navigationsdurchsage, gesprochen. */
    private val audioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val progressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit

        override fun onDone(utteranceId: String?) = aeusserungBeendet()

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) = aeusserungBeendet()

        override fun onError(utteranceId: String?, errorCode: Int) = aeusserungBeendet()
    }

    /**
     * Spricht den von [text] gebauten Satz in der App-Sprache, sofern der
     * Hauptschalter „Sprachansagen" an ist und die Engine verfuegbar ist.
     * Ansonsten folgenlos — die Aufrufer brauchen keinen eigenen Guard um den
     * Hauptschalter.
     *
     * Beispiel: `VoiceAnnouncer.sagAn(context) { it.recordingStarted() }`.
     */
    fun sagAn(context: Context, text: (SpeechTexts) -> String) {
        if (!sprachansagenAktiviert(context)) return
        val sprache = AppLocale.current(context)
        sprichRoh(context, Ansage(text(coreTexts(sprache).speech), sprache))
    }

    /** Innerer Weg ohne den Hauptschalter-Guard von [sagAn]. */
    private fun sprichRoh(context: Context, text: Ansage) {
        val appContext = context.applicationContext
        synchronized(lock) {
            if (gescheitert) return
            if (audioManager == null) {
                audioManager = try {
                    appContext.getSystemService(AudioManager::class.java)
                } catch (e: Exception) {
                    null
                }
            }

            val engine = tts
            if (engine == null) {
                // Erste Ansage ueberhaupt: Engine bauen, Text bis zum
                // Init-Callback zurueckstellen. Gegen synchrones onInit vor
                // Rueckkehr des Konstruktors absichern.
                wartend.addLast(text)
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
                } catch (e: Exception) {
                    // Kein TTS-Dienst auf dem Geraet.
                    gescheitert = true
                    wartend.clear()
                    null
                }
                tts = created
                assigning = false
                syncInitStatus?.let { onInit(it) }
                return
            }

            if (bereit) {
                sprichJetzt(engine, text)
            } else {
                wartend.addLast(text)
            }
        }
    }

    /** Init-Callback der Engine (fremder Thread, siehe Klassen-KDoc). */
    private fun onInit(status: Int) {
        synchronized(lock) {
            val engine = tts
            if (status != TextToSpeech.SUCCESS || engine == null) {
                verwerfeEngine()
                return
            }
            try {
                engine.setAudioAttributes(audioAttributes)
            } catch (e: Exception) {
                // Dann eben mit den Default-Attributen — hoerbar bleibt es.
            }
            engine.setOnUtteranceProgressListener(progressListener)
            bereit = true
            while (wartend.isNotEmpty()) {
                sprichJetzt(engine, wartend.removeFirst())
            }
        }
    }

    /**
     * Stellt die Engine auf [sprache] ein, falls noetig. `false`, wenn es
     * dafuer keine Stimme gibt (dann verfaellt die Ansage). Nur unter [lock].
     */
    private fun stelleSpracheEin(engine: TextToSpeech, sprache: AppLanguage): Boolean {
        if (sprache in fehlendeSprachen) return false
        if (engineSprache == sprache) return true
        val locale = ttsLocaleCandidates(sprache).firstOrNull { candidate ->
            val verfuegbar = try {
                engine.isLanguageAvailable(candidate)
            } catch (e: Exception) {
                TextToSpeech.LANG_NOT_SUPPORTED
            }
            verfuegbar >= TextToSpeech.LANG_AVAILABLE
        }
        val ergebnis = if (locale == null) {
            TextToSpeech.LANG_NOT_SUPPORTED
        } else {
            try {
                engine.setLanguage(locale)
            } catch (e: Exception) {
                TextToSpeech.LANG_NOT_SUPPORTED
            }
        }
        if (ergebnis == TextToSpeech.LANG_MISSING_DATA || ergebnis == TextToSpeech.LANG_NOT_SUPPORTED) {
            fehlendeSprachen += sprache
            engineSprache = null
            return false
        }
        engineSprache = sprache
        return true
    }

    /** Gibt eine Engine auf, die nicht benutzbar ist. Nur unter [lock] rufen. */
    private fun verwerfeEngine() {
        gescheitert = true
        wartend.clear()
        try {
            tts?.shutdown()
        } catch (e: Exception) {
            // Nichts zu tun.
        }
        tts = null
        bereit = false
        engineSprache = null
    }

    /** Uebergibt einen Text an die Engine. Nur unter [lock] rufen. */
    private fun sprichJetzt(engine: TextToSpeech, ansage: Ansage) {
        if (!stelleSpracheEin(engine, ansage.sprache)) return
        if (offen == 0) holeAudioFokus()
        offen++
        val ergebnis = try {
            engine.speak(ansage.text, TextToSpeech.QUEUE_ADD, null, "trailscape-${laufendeId++}")
        } catch (e: Exception) {
            TextToSpeech.ERROR
        }
        if (ergebnis != TextToSpeech.SUCCESS) {
            offen--
            if (offen <= 0) gibAudioFokusFrei()
        }
    }

    /** Callback der Engine: eine Aeusserung ist fertig (oder gescheitert). */
    private fun aeusserungBeendet() {
        synchronized(lock) {
            offen = (offen - 1).coerceAtLeast(0)
            if (offen == 0) gibAudioFokusFrei()
        }
    }

    /**
     * Fordert voruebergehenden Audiofokus mit Ducking an — Musik wird leiser,
     * nicht gestoppt. Nur unter [lock] rufen.
     */
    private fun holeAudioFokus() {
        val manager = audioManager ?: return
        try {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(audioAttributes)
                .build()
            focusRequest = request
            manager.requestAudioFocus(request)
        } catch (e: Exception) {
            focusRequest = null
        }
    }

    /** Gibt den Audiofokus nach der letzten Aeusserung frei. Nur unter [lock] rufen. */
    private fun gibAudioFokusFrei() {
        val request = focusRequest ?: return
        focusRequest = null
        try {
            audioManager?.abandonAudioFocusRequest(request)
        } catch (e: Exception) {
            // Nichts zu tun.
        }
    }

    /**
     * Faehrt die Engine sauber herunter und gibt den Audiofokus frei. Danach
     * ist das Singleton wieder im Ausgangszustand — die naechste Ansage baut
     * die Engine neu auf (auch nach vorherigem [gescheitert]: vielleicht ist
     * inzwischen eine Engine installiert).
     */
    fun shutdown() {
        synchronized(lock) {
            try {
                tts?.shutdown()
            } catch (e: Exception) {
                // Nichts zu tun.
            }
            tts = null
            bereit = false
            gescheitert = false
            fehlendeSprachen.clear()
            engineSprache = null
            wartend.clear()
            offen = 0
            gibAudioFokusFrei()
        }
    }
}

/**
 * Die Stimmen, die fuer eine Sprache in Frage kommen, in Vorzugsreihenfolge.
 * Der Announcer nimmt die erste, die die Engine kennt.
 *
 * Englisch zuerst britisch — die Saetze sind britisch geschrieben
 * („metres") —, dann amerikanisch, dann irgendein Englisch.
 */
internal fun ttsLocaleCandidates(language: AppLanguage): List<Locale> = when (language) {
    AppLanguage.DE -> listOf(Locale.GERMANY, Locale.GERMAN)
    AppLanguage.EN -> listOf(Locale.UK, Locale.US, Locale.ENGLISH)
}
