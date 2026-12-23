package de.trailscape.core

import de.trailscape.core.i18n.CoreTexts
import java.io.InputStream
import java.io.Reader
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Streamender Leser fuer Trailscape-Sicherungen — das Gegenstueck zu
 * [writeBackupJson].
 *
 * [parseBackupJson] braucht den ganzen Text UND den ganzen JSON-Baum im
 * Speicher; bei 200 Touren mit je 4000 Punkten sprengt das den Heap eines
 * Telefons. Hier zerlegt [JsonScanner] nur die oberste Ebene der Datei und
 * hebt immer genau EINE Tour in den Speicher.
 */

/**
 * Ergebnis von [readBackupStream].
 *
 * @property data alles ausser den Touren ([BackupData.rides] ist immer leer —
 *   die gingen einzeln an den Aufrufer).
 * @property unreadableRides Eintraege der Tourenliste, die sich nicht als Tour
 *   lesen liessen und uebersprungen wurden.
 */
data class BackupStreamResult(val data: BackupData, val unreadableRides: Int)

/**
 * Liest eine Sicherung aus [open] und reicht jede Tour einzeln an [onRide],
 * sobald sie gelesen ist — nicht erst am Dateiende.
 *
 * Unbekannte Schluessel werden uebersprungen, ohne sie zu puffern; die
 * Reihenfolge der Schluessel ist egal. Steht die Tourenliste VOR der Signatur
 * (`app`/`backupVersion` — so schreibt es die App nie, eine von Hand
 * bearbeitete Datei vielleicht), wird sie zunaechst uebersprungen und nach der
 * Pruefung in einem zweiten Durchlauf gelesen: Es soll nie eine Tour aus einer
 * fremden Datei ankommen. Nur dafuer wird [open] ein zweites Mal aufgerufen;
 * den Strom schliesst jeweils diese Funktion.
 *
 * Anders als [parseBackupJson] macht eine einzelne unlesbare Tour nicht die
 * ganze Sicherung ungueltig ([BackupStreamResult.unreadableRides]).
 *
 * Wirft [FormatException] bei fremdem Format, neuerer Version oder einer
 * abgeschnittenen Datei. Im letzten Fall sind die Touren davor bereits bei
 * [onRide] angekommen — der Aufrufer muss das berichten. Ausnahmen aus
 * [onRide] und Lesefehler des Stroms gehen unveraendert durch.
 */
fun readBackupStream(
    open: () -> InputStream,
    texts: CoreTexts,
    onRide: (Ride) -> Unit,
): BackupStreamResult {
    val pass = BackupPass(texts, onRide)
    open().use { pass.run(it) }
    pass.requireComplete()
    if (pass.ridesPostponed) {
        open().use { pass.run(it) }
    }
    return pass.result()
}

/** Zustand eines Lesevorgangs; [run] laeuft einmal, in Sonderfaellen zweimal (siehe [readBackupStream]). */
private class BackupPass(private val texts: CoreTexts, private val onRide: (Ride) -> Unit) {
    private val head = HashMap<String, JsonElement>()
    private var signatureOk = false
    private var versionOk = false
    private var ridesSeen = false
    private var unreadable = 0
    private var profile: TrainingProfile? = null

    var ridesPostponed = false
        private set

    fun requireComplete() {
        val t = texts.files
        if (!signatureOk) throw FormatException(t.backupNotTrailscape())
        if (!versionOk) throw FormatException(t.backupNoVersion())
        if (!ridesSeen) throw FormatException(t.backupNoRideList())
    }

    fun result() = BackupStreamResult(
        data = backupDataFrom(rides = emptyList(), profile = profile, head = head),
        unreadableRides = unreadable,
    )

    fun run(input: InputStream) {
        val scanner = JsonScanner(input.reader(Charsets.UTF_8), texts)
        scanner.skipByteOrderMark()
        when (scanner.peek()) {
            '{' -> Unit
            // Gueltiges JSON, aber kein Objekt: fremde Datei, nicht kaputte.
            '[', '"' -> throw FormatException(texts.files.backupNotTrailscape())
            else -> scanner.fail()
        }
        scanner.expect('{')
        if (scanner.tryConsume('}')) return
        while (true) {
            val key = scanner.readKey()
            scanner.expect(':')
            readField(key, scanner)
            if (scanner.tryConsume('}')) return
            scanner.expect(',')
        }
    }

    private fun readField(key: String, scanner: JsonScanner) {
        when (key) {
            "app" -> {
                requireBackupSignature(scanner.readElement(), texts)
                signatureOk = true
            }
            "backupVersion" -> {
                requireBackupVersion(scanner.readElement(), texts)
                versionOk = true
            }
            "rides" -> when {
                scanner.peek() != '[' -> scanner.skipValue()
                signatureOk && versionOk -> {
                    ridesSeen = true
                    readRides(scanner)
                }
                else -> {
                    ridesSeen = true
                    ridesPostponed = true
                    scanner.skipValue()
                }
            }
            // Sofort pruefen: Der Schreiber legt das Profil vor die Touren, ein
            // kaputtes faellt so auf, bevor die erste Tour gespeichert ist.
            "profile" -> profile = backupProfileFrom(scanner.readElement(), texts)
            in backupHeadKeys -> head[key] = scanner.readElement()
            else -> scanner.skipValue()
        }
    }

    private fun readRides(scanner: JsonScanner) {
        scanner.expect('[')
        if (scanner.tryConsume(']')) return
        while (true) {
            val raw = scanner.readRaw()
            val ride = try {
                Ride.fromJson(Json.parseToJsonElement(raw) as JsonObject)
            } catch (_: Exception) {
                null
            }
            if (ride == null) unreadable++ else onRide(ride)
            if (scanner.tryConsume(']')) return
            scanner.expect(',')
        }
    }
}

/**
 * Minimaler JSON-Zerleger: findet nur die Grenzen von Werten. Ob ein
 * gepufferter Wert in sich gueltig ist, prueft danach kotlinx; ein
 * uebersprungener wird bewusst nicht weiter geprueft.
 */
private class JsonScanner(private val reader: Reader, private val texts: CoreTexts) {
    private val buffer = CharArray(BUFFER_CHARS)
    private var position = 0
    private var limit = 0
    private val sink = StringBuilder()

    fun fail(): Nothing = throw FormatException(texts.files.backupInvalidJson())

    /** Das naechste Zeichen, ohne es zu verbrauchen; am Dateiende [fail]. */
    private fun current(): Char {
        if (position >= limit) {
            do {
                limit = reader.read(buffer, 0, buffer.size)
            } while (limit == 0)
            position = 0
            if (limit < 0) {
                limit = 0
                fail()
            }
        }
        return buffer[position]
    }

    fun skipByteOrderMark() {
        if (current() == '\uFEFF') position++
    }

    /** Das naechste Zeichen nach Leerraum, ohne es zu verbrauchen. */
    fun peek(): Char {
        while (isBlank(current())) position++
        return current()
    }

    fun expect(expected: Char) {
        if (peek() != expected) fail()
        position++
    }

    fun tryConsume(wanted: Char): Boolean {
        if (peek() != wanted) return false
        position++
        return true
    }

    fun readKey(): String {
        if (peek() != '"') fail()
        val element = readElement() as? JsonPrimitive ?: fail()
        return element.content
    }

    fun readElement(): JsonElement {
        val raw = readRaw()
        return try {
            Json.parseToJsonElement(raw)
        } catch (_: Exception) {
            fail()
        }
    }

    /** Der naechste Wert als Text; Leerraum ausserhalb von Zeichenketten schrumpft auf ein Zeichen. */
    fun readRaw(): String {
        sink.setLength(0)
        scanValue(sink)
        return sink.toString()
    }

    fun skipValue() = scanValue(null)

    private fun scanValue(out: StringBuilder?) {
        when (peek()) {
            '"' -> scanString(out)
            '{', '[' -> scanNested(out)
            else -> scanLiteral(out)
        }
    }

    private fun take(out: StringBuilder?): Char {
        val c = current()
        position++
        out?.append(c)
        return c
    }

    private fun scanString(out: StringBuilder?) {
        take(out)
        while (true) {
            when (take(out)) {
                '\\' -> take(out)
                '"' -> return
            }
        }
    }

    private fun scanNested(out: StringBuilder?) {
        var depth = 0
        while (true) {
            when (val c = current()) {
                '"' -> scanString(out)
                '{', '[' -> {
                    take(out)
                    depth++
                }
                '}', ']' -> {
                    take(out)
                    if (--depth == 0) return
                }
                else -> if (isBlank(c)) {
                    peek()
                    out?.append(' ')
                } else {
                    take(out)
                }
            }
        }
    }

    private fun scanLiteral(out: StringBuilder?) {
        var length = 0
        while (true) {
            val c = current()
            if (isBlank(c) || c == ',' || c == '}' || c == ']') break
            take(out)
            length++
        }
        if (length == 0) fail()
    }

    private fun isBlank(c: Char): Boolean = c == ' ' || c == '\n' || c == '\r' || c == '\t'

    private companion object {
        const val BUFFER_CHARS = 16 * 1024
    }
}
