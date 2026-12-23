package de.trailscape.wear.record

import de.trailscape.core.TrackPoint
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Absturzsicheres Punkte-Journal der laufenden Uhr-Fahrt — das Gegenstueck zu
 * `de.trailscape.app.record.RecordingJournal`. Stirbt der Prozess oder der
 * Akku, baut [FahrtRettung] daraus beim naechsten Start die Tour.
 *
 * (Nicht zu verwechseln mit [RecordingJournal], dem Ereignisprotokoll zur
 * Fehlersuche — das enthaelt keine Punkte.)
 *
 * ## Format
 * Eine Datei je Fahrt, `<filesDir>/fahrt_journal/fahrt-<startMs>.jsonl`, eine
 * JSON-Zeile je Eintrag:
 * ```json
 * {"type":"header","v":1,"startMs":1723118400000}
 * {"type":"point","point":{"lat":52.51,"lon":13.37,"time":1723118405000,"hr":131}}
 * {"type":"stand","laufzeitMs":5000,"distanzM":31.5,"hfSumme":655,"hfAnzahl":5,"hfMax":133,"telefon":false}
 * ```
 * Der `stand` traegt, was sich aus den Punkten nicht ableiten laesst; der
 * letzte gilt. Pausen stehen nicht als eigene Zeilen darin: `laufzeitMs` ist
 * bereits pausenfrei und mit der monotonen Uhr gemessen, und bei Pause und
 * Fortsetzen wird sofort ein Stand geschrieben.
 *
 * ## Akku
 * Anders als am Telefon geht nicht jeder Punkt einzeln auf den Flash, sondern
 * alle [SCHREIB_INTERVALL_MS] ein Schwung mit EINEM `sync()`. Das Journal
 * weckt die Uhr nie: Geschrieben wird nur, wenn sie wegen neuer Messwerte oder
 * des Chronometers ohnehin wach ist. Ein Tod kostet hoechstens diese Sekunden.
 *
 * ## Welches Journal ist verwaist?
 * Jedes, das nicht in [aktive] steht. Die Uhr-App hat nur einen Prozess, und
 * mit ihm verschwindet die Menge — ein Lebenszeichen in einer Datei wie am
 * Telefon braucht es deshalb nicht.
 *
 * Alle Methoden sind synchronisiert und blockieren auf Datei-IO: nie vom
 * Hauptthread aufrufen (ausser [punkt], das nur puffert).
 */
internal class FahrtJournal(verzeichnis: File, private val startMs: Long) {

    /** Was sich nicht aus den Punkten ableiten laesst (siehe Klassendoc). */
    data class Stand(
        val laufzeitMs: Long = 0L,
        val distanzM: Double = 0.0,
        val hfSumme: Long = 0L,
        val hfAnzahl: Int = 0,
        val hfMax: Int? = null,
        /** Das Telefon hat bis hierher durchgehend mitaufgezeichnet ([TelefonPraesenz]). */
        val telefonDurchgehend: Boolean = false,
    )

    data class Fahrt(val startMs: Long, val punkte: List<TrackPoint>, val stand: Stand)

    private val datei = File(verzeichnis, "$PRAEFIX$startMs$ENDUNG")
    private var stream: FileOutputStream? = null
    private val puffer = ArrayList<TrackPoint>()
    private var letzterStandMs = 0L
    private var letzteLaufzeitMs = 0L

    /** Letzter Schreibversuch schlug fehl: Die Datei endet evtl. mitten in einer Zeile. */
    private var zeileOffen = false

    /** Legt die Datei an. Ab hier gilt das Journal als aktiv, bis [gibFrei] oder [loesche]. */
    fun oeffne() = synchronized(this) {
        // Erst anmelden, dann anlegen: Sonst faende die Rettung in der Luecke
        // dazwischen eine vermeintlich verwaiste Datei.
        aktive += datei.absolutePath
        datei.parentFile?.mkdirs()
        stream = FileOutputStream(datei, /* append = */ true)
        schreibeZeilen(
            listOf(
                buildJsonObject {
                    put("type", TYP_KOPF)
                    put("v", 1)
                    put("startMs", startMs)
                },
            ),
        )
        Unit
    }

    /** Merkt einen Punkt vor; auf den Datentraeger kommt er mit dem naechsten Stand. */
    fun punkt(punkt: TrackPoint) = synchronized(this) {
        puffer += punkt
        Unit
    }

    /**
     * Schreibt, wenn es an der Zeit ist: mit neuen Punkten alle
     * [SCHREIB_INTERVALL_MS], ohne (kein GPS) seltener und nur, wenn die
     * Laufzeit vorangekommen ist — in einer Pause also gar nicht.
     */
    fun schreibeWennFaellig(jetztMs: Long, stand: () -> Stand): Unit = synchronized(this) {
        val seitMs = jetztMs - letzterStandMs
        if (seitMs < SCHREIB_INTERVALL_MS) return
        if (puffer.isEmpty() && seitMs < INTERVALL_OHNE_PUNKTE_MS) return
        val aktuell = stand()
        if (puffer.isEmpty() && aktuell.laufzeitMs == letzteLaufzeitMs) return
        schreibe(jetztMs, aktuell)
    }

    /**
     * Schreibt vorgemerkte Punkte und [stand] sofort. Schlaegt das fehl (voller
     * Speicher), bleiben die Punkte vorgemerkt und kommen beim naechsten Mal mit.
     */
    fun schreibe(jetztMs: Long, stand: Stand) = synchronized(this) {
        letzterStandMs = jetztMs
        val zeilen = puffer.map { punkt ->
            buildJsonObject {
                put("type", TYP_PUNKT)
                put("point", punkt.toJson())
            }
        } + buildJsonObject {
            put("type", TYP_STAND)
            put("laufzeitMs", stand.laufzeitMs)
            put("distanzM", stand.distanzM)
            put("hfSumme", stand.hfSumme)
            put("hfAnzahl", stand.hfAnzahl)
            stand.hfMax?.let { put("hfMax", it) }
            put("telefon", stand.telefonDurchgehend)
        }
        if (schreibeZeilen(zeilen)) {
            puffer.clear()
            letzteLaufzeitMs = stand.laufzeitMs
        }
    }

    /** Schliesst die Datei und laesst sie liegen: Ab jetzt darf [FahrtRettung] sie uebernehmen. */
    fun gibFrei() = synchronized(this) {
        schliesse()
        aktive -= datei.absolutePath
    }

    /** Erst aufrufen, wenn die Tour gespeichert ist (oder es bewusst keine geben soll). */
    fun loesche() = synchronized(this) {
        schliesse()
        datei.delete()
        aktive -= datei.absolutePath
    }

    private fun schliesse() {
        runCatching { stream?.close() }
        stream = null
    }

    private fun schreibeZeilen(zeilen: List<JsonObject>): Boolean {
        val out = stream ?: return false
        val text = buildString {
            if (zeileOffen) append('\n')
            zeilen.forEach { append(it.toString()).append('\n') }
        }
        return try {
            out.write(text.toByteArray(Charsets.UTF_8))
            zeileOffen = false
            // Manche Dateisysteme lehnen sync() ab; geschrieben ist trotzdem.
            runCatching { out.fd.sync() }
            true
        } catch (e: Exception) {
            zeileOffen = true
            false
        }
    }

    companion object {
        const val SCHREIB_INTERVALL_MS = 5_000L
        const val INTERVALL_OHNE_PUNKTE_MS = 30_000L

        private const val PRAEFIX = "fahrt-"
        private const val ENDUNG = ".jsonl"
        private const val TYP_KOPF = "header"
        private const val TYP_PUNKT = "point"
        private const val TYP_STAND = "stand"

        /** Pfade der Journale, in die dieser Prozess gerade schreibt (siehe Klassendoc). */
        private val aktive: MutableSet<String> = ConcurrentHashMap.newKeySet()

        fun verzeichnis(filesDir: File): File = File(filesDir, "fahrt_journal")

        /** Alle Journale, in die niemand mehr schreibt, aelteste zuerst. */
        fun verwaiste(verzeichnis: File): List<File> =
            (verzeichnis.listFiles() ?: emptyArray())
                .filter { it.isFile && startAusName(it) != null && it.absolutePath !in aktive }
                .sortedBy { it.name }

        /**
         * Liest ein Journal. Unlesbare Zeilen — nach einem Absturz typischerweise
         * die abgeschnittene letzte — werden uebersprungen. Wirft, wenn sich die
         * Datei selbst nicht lesen laesst.
         */
        fun lies(datei: File): Fahrt {
            // Der Name traegt den Start ebenfalls: Damit ist auch eine Datei
            // mit zerstoerter Kopfzeile noch eine Fahrt mit richtiger ID.
            val start = requireNotNull(startAusName(datei)) { "Kein Fahrt-Journal: ${datei.name}" }
            val punkte = ArrayList<TrackPoint>()
            var stand = Stand()
            datei.forEachLine(Charsets.UTF_8) { zeile ->
                val obj = runCatching { Json.parseToJsonElement(zeile) as? JsonObject }.getOrNull()
                    ?: return@forEachLine
                when (obj.feld("type")?.contentOrNull) {
                    TYP_PUNKT -> runCatching { TrackPoint.fromJson(obj["point"] as JsonObject) }
                        .onSuccess { punkte += it }

                    TYP_STAND -> stand = Stand(
                        laufzeitMs = obj.feld("laufzeitMs")?.longOrNull ?: 0L,
                        distanzM = obj.feld("distanzM")?.doubleOrNull ?: 0.0,
                        hfSumme = obj.feld("hfSumme")?.longOrNull ?: 0L,
                        hfAnzahl = obj.feld("hfAnzahl")?.intOrNull ?: 0,
                        hfMax = obj.feld("hfMax")?.intOrNull,
                        telefonDurchgehend = obj.feld("telefon")?.booleanOrNull ?: false,
                    )
                }
            }
            return Fahrt(start, punkte, stand)
        }

        private fun JsonObject.feld(name: String): JsonPrimitive? = this[name] as? JsonPrimitive

        private fun startAusName(datei: File): Long? = datei.name
            .takeIf { it.startsWith(PRAEFIX) && it.endsWith(ENDUNG) }
            ?.removePrefix(PRAEFIX)?.removeSuffix(ENDUNG)?.toLongOrNull()
    }
}
