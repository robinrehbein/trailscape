package de.trailscape.core

import de.trailscape.core.garage.RiderAvatar
import de.trailscape.core.i18n.CoreTexts
import de.trailscape.core.indoor.climb.ClimbBestBook
import java.time.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Export, Backup und Import von Nutzerdaten.
 *
 * 1:1-Portierung von `lib/export.dart`. Baut auf dem bestehenden GPX-Code
 * ([Gpx.kt]), den vorhandenen JSON-Serialisierungen aus [Models.kt] sowie
 * [TrainingProfile] (`TrainingLoad.kt`, Portierung von
 * `lib/training_load.dart`) auf, damit Sicherungen und Einzeltour-Exporte
 * jederzeit zum Speicherformat der App kompatibel bleiben. Enthaelt keine
 * Plattform-Zugriffe (kein Dateisystem, kein Share-Sheet) — das uebernehmen
 * die aufrufenden Screens.
 */

/**
 * Aktuelle Version des Backup-JSON-Formats (siehe [buildBackupJson]).
 *
 * Wird erhoeht, sobald sich das Format inkompatibel aendert — aeltere
 * App-Versionen koennen dann anhand der Nummer erkennen, dass sie eine
 * Sicherung nicht lesen koennen, statt sie fehlerhaft zu interpretieren.
 */
const val backupFormatVersion: Int = 1

/**
 * Name der App, wie er im Backup-JSON unter `"app"` steht — dient als
 * einfache Signatur, um fremde JSON-Dateien frueh zurueckzuweisen.
 */
const val backupAppName: String = "trailscape"

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
private val prettyJson: Json = Json {
    prettyPrint = true
    prettyPrintIndent = "  "
}

// ---------------------------------------------------------------------------
// GPX-Export einer einzelnen Tour
// ---------------------------------------------------------------------------

/**
 * Erzeugt eine valide GPX-1.1-Datei fuer eine einzelne Tour: Metadaten (Name,
 * Aufnahmezeitpunkt), ein Track mit einem Segment sowie — falls vorhanden —
 * Herzfrequenz je Trackpunkt als Garmin-TrackPointExtension.
 */
fun rideToGpx(ride: Ride): String = buildGpx(ride.name, ride.points, time = ride.createdAt)

/**
 * GPX-Export mit optionaler Privatzone (kuerzt Start und Ziel bei Aussenfahrten
 * um [privacyTrimMeters], falls > 0).
 */
fun rideToGpx(ride: Ride, privacyTrimMeters: Double): String {
    // Bei aktiver Privatzone niemals auf die ungekuerzten Heimkoordinaten zurueckfallen.
    val pts = if (privacyTrimMeters > 0.0 && !ride.indoor) {
        trimTrackEnds(ride.points, radiusM = privacyTrimMeters)
    } else {
        ride.points
    }
    return buildGpx(ride.name, pts, time = ride.createdAt)
}

/** FIT-Export einer einzelnen Tour (optional mit Privatzone am Start/Ziel). */
fun rideToFit(ride: Ride, privacyTrimMeters: Double = 0.0): ByteArray =
    FitEncoder.encodeFitActivity(ride, privacyTrimMeters = privacyTrimMeters)

/**
 * Macht einen Tournamen dateisystemtauglich (nur Buchstaben, Ziffern, `-`
 * und `_`), z. B. fuer den Dateinamen eines GPX- oder Backup-Exports.
 */
fun safeFileName(name: String): String {
    val cleaned = name.trim()
        .replace(Regex("[^a-zA-Z0-9\\-_]+"), "_")
        .replace(Regex("^_+|_+$"), "")
    return cleaned.ifEmpty { "tour" }
}

/** Dateiname fuer einen Backup-Export, z. B. `trailscape-backup-2026-08-08.json`. */
fun backupFileName(at: LocalDate): String {
    fun pad2(v: Int): String = v.toString().padStart(2, '0')
    return "trailscape-backup-${at.year}-${pad2(at.monthValue)}-${pad2(at.dayOfMonth)}.json"
}

// ---------------------------------------------------------------------------
// GPX-Import (einzelne Datei, z. B. von Komoot/Strava)
// ---------------------------------------------------------------------------

/**
 * Baut aus dem Inhalt einer GPX-Datei eine vollstaendige Tour, inklusive
 * berechneter Statistiken (Distanz, Hoehenmeter, Ø-/Max-Puls aus den
 * Trackpunkten). Wirft [FormatException], falls die Datei kein gueltiges GPX
 * mit Trackpunkten ist (siehe [parseGpx]).
 *
 * [fallbackName] wird verwendet, wenn die GPX-Datei selbst keinen Tracknamen
 * traegt (ueblicherweise der Dateiname ohne Endung). [id] ueberschreibt die
 * sonst aus der aktuellen Uhrzeit generierte Tour-ID — fuer Tests gedacht.
 *
 * ## GPX ohne Zeitstempel ist eine Planung
 * Traegt **kein** Punkt ein `<time>` (genauer: keine echte Aufzeichnung, siehe
 * [classifyTrackOrigin] fuer Grenzfaelle wie teilweise oder gleiche Stempel),
 * ist die Datei eine Route und keine Aufzeichnung — so exportieren Komoot,
 * Strava-Routen und Routenplaner.
 * Solche Dateien kommen als [Ride.planned] herein: Als Fahrt gezaehlt,
 * landeten ihre Kilometer im Wochenfortschritt und in Fitness/Form, obwohl
 * niemand sie gefahren ist; und als Startzeit bliebe nur „jetzt".
 *
 * Das gilt fuer **jeden** GPX-Weg, also auch fuer den Archiv-Import
 * ([importArchive]). Touren, die vor dieser Regel als Fahrt ankamen, bleiben
 * Fahrten; die Duplikatpruefung erkennt sie beim erneuten Import nicht als
 * dieselbe Planung (Grenzen siehe [findDuplicateRide]).
 */
fun rideFromGpx(xml: String, fallbackName: String, id: String? = null, texts: CoreTexts): Ride {
    val parsed = parseGpx(xml, texts)
    val points = parsed.points
    val planned = classifyTrackOrigin(points) == TrackOrigin.PLANNED_ROUTE
    val stats = rideStatsFromPoints(points)

    val parsedName = parsed.name?.trim()
    val name = if (!parsedName.isNullOrEmpty()) parsedName else fallbackName
    // Eine Planung ist „von jetzt" (nichts davon ist je gefahren worden);
    // eine Aufzeichnung beginnt mit ihrem ersten echten Zeitstempel.
    val now = System.currentTimeMillis()
    val createdAt = if (planned) now else firstTrackTime(points) ?: now

    return Ride(
        id = id ?: now.toString(),
        name = name,
        createdAt = createdAt,
        points = points,
        // Auch bei teilweisen oder gleichen Stempeln (Planung): keine Dauer,
        // kein Tempo — sie stuenden sonst auf einer Strecke, die niemand fuhr.
        stats = if (planned) stats.copy(durationS = null, movingTimeS = null, avgSpeedKmh = null) else stats,
        planned = planned,
    )
}

// ---------------------------------------------------------------------------
// Vollstaendiges Backup (alle Touren + Trainingsprofil)
// ---------------------------------------------------------------------------

/**
 * Baut eine vollstaendige Sicherung aus allen Touren und optional dem
 * Trainingsprofil als eingeruecktes JSON.
 *
 * Haelt dafuer den kompletten Dump als EINEN String im Speicher — fuer
 * grosse Bestaende nimmt der Backup-Export in der App deshalb die streamende
 * Variante [writeBackupJson], die Tour fuer Tour laedt und schreibt. Diese
 * Funktion bleibt als Referenz-Implementierung des Formats bestehen; ein
 * Test stellt sicher, dass beide byteidentische Ausgaben erzeugen.
 *
 * @param exportedAtMs Zeitstempel im `exportedAt`-Feld; Parameter (statt fest
 *   `System.currentTimeMillis()`), damit der Byte-Vergleichstest beider
 *   Varianten deterministisch ist.
 */
fun buildBackupJson(
    rides: List<Ride>,
    profile: TrainingProfile?,
    exportedAtMs: Long = System.currentTimeMillis(),
    yearGoal: YearGoal? = null,
    climbBests: ClimbBestBook? = null,
    progress: AchievementProgressData? = null,
    avatar: RiderAvatar? = null,
    extras: BackupExtras = BackupExtras(),
): String {
    val json = buildJsonObject {
        put("app", backupAppName)
        put("backupVersion", backupFormatVersion)
        put("exportedAt", formatIso8601Utc(exportedAtMs))
        put("profile", profile?.toJson() ?: JsonNull)
        yearGoal?.let { put("yearGoal", it.toBackupJson()) }
        climbBests?.takeUnless { it.isEmpty() }?.let { put("climbBests", it.toJsonObject()) }
        // Erfolge (`AchievementProgress.kt`): rein additiv wie `yearGoal`.
        progress?.let { put("progress", it.toJson()) }
        avatar?.let { put("avatar", it.toJsonObject()) }
        extras.writeTo(this)
        put("rides", buildJsonArray { rides.forEach { add(it.toJson()) } })
    }
    return prettyJson.encodeToString(JsonObject.serializer(), json)
}

/**
 * Streamende Variante von [buildBackupJson]: schreibt die Sicherung Tour fuer
 * Tour nach [out], ohne je alle Touren gleichzeitig im Speicher zu halten.
 *
 * [rides] wird genau einmal und lazy durchlaufen — der Aufrufer haengt hier
 * typischerweise eine Sequenz an, die jede Tour erst beim Zugriff von der
 * Platte laedt (`summaries.asSequence().mapNotNull { loadRide(it.id) }`).
 *
 * ## Byteidentisch zum bisherigen Format
 * Kopf (app/backupVersion/exportedAt/profile) und jede einzelne Tour werden
 * mit demselben [prettyJson] serialisiert wie in [buildBackupJson]; nur das
 * Zusammenfuegen (Einrueckung der Tour-Objekte um eine Array-Ebene, Kommata,
 * schliessende Klammern) passiert von Hand. `ExportTest` prueft die
 * Byte-Gleichheit beider Varianten — auch fuer den leeren Bestand.
 */
fun writeBackupJson(
    out: Appendable,
    rides: Sequence<Ride>,
    profile: TrainingProfile?,
    exportedAtMs: Long = System.currentTimeMillis(),
    yearGoal: YearGoal? = null,
    climbBests: ClimbBestBook? = null,
    progress: AchievementProgressData? = null,
    avatar: RiderAvatar? = null,
    extras: BackupExtras = BackupExtras(),
) {
    // Kopf als eigenes Objekt serialisieren und die schliessende Klammer
    // abschneiden — so stammen Escaping und Einrueckung aller Kopffelder
    // nachweislich aus demselben Serialisierer wie bisher.
    val head = buildJsonObject {
        put("app", backupAppName)
        put("backupVersion", backupFormatVersion)
        put("exportedAt", formatIso8601Utc(exportedAtMs))
        put("profile", profile?.toJson() ?: JsonNull)
        yearGoal?.let { put("yearGoal", it.toBackupJson()) }
        climbBests?.takeUnless { it.isEmpty() }?.let { put("climbBests", it.toJsonObject()) }
        progress?.let { put("progress", it.toJson()) }
        avatar?.let { put("avatar", it.toJsonObject()) }
        extras.writeTo(this)
    }
    val headText = prettyJson.encodeToString(JsonObject.serializer(), head)
    // "…\n}" → "…" (der Kopf ist nie leer, die Klammer steht immer auf
    // einer eigenen Zeile).
    out.append(headText.removeSuffix("\n}"))
    out.append(",\n  \"rides\": [")

    var first = true
    for (ride in rides) {
        out.append(if (first) "\n" else ",\n")
        first = false
        val rideText = prettyJson.encodeToString(JsonObject.serializer(), ride.toJson())
        // Jede Zeile des einzeln serialisierten Tour-Objekts rueckt um eine
        // Array-Ebene (4 Leerzeichen) ein — exakt dort, wo der
        // Gesamt-Serialisierer sie hinschreiben wuerde.
        var lineStart = 0
        while (lineStart <= rideText.length) {
            val lineEnd = rideText.indexOf('\n', lineStart)
            if (lineStart > 0) {
                out.append('\n')
            }
            out.append("    ")
            if (lineEnd < 0) {
                out.append(rideText, lineStart, rideText.length)
                break
            }
            out.append(rideText, lineStart, lineEnd)
            lineStart = lineEnd + 1
        }
    }

    if (first) {
        // Leerer Bestand: kotlinx schreibt ein leeres Array kompakt als `[]`.
        out.append("]\n}")
    } else {
        out.append("\n  ]\n}")
    }
}

/**
 * Ergebnis von [parseBackupJson]: die enthaltenen Touren sowie ein
 * optionales Trainingsprofil.
 */
data class BackupData(
    val rides: List<Ride>,
    val profile: TrainingProfile? = null,
    /** Jahresziel aus dem optionalen Feld `yearGoal`; `null`, wenn es fehlt oder unlesbar ist. */
    val yearGoal: YearGoal? = null,
    /**
     * Bestzeiten an Anstiegen (Indoor-Bergwertung) aus dem optionalen Feld
     * `climbBests` (Format: `ClimbBestBook`); leer, wenn es fehlt oder unlesbar ist.
     */
    val climbBests: ClimbBestBook = ClimbBestBook(),
    /**
     * Gespeicherter Stand der Erfolge aus dem optionalen Feld `progress`
     * ([AchievementProgressData]); `null`, wenn es fehlt oder kein Objekt ist.
     * Tolerant gelesen: ein kaputter Eintrag darin macht nie das Backup ungueltig.
     */
    val progress: AchievementProgressData? = null,
    /** Aussehen von Fahrer und Rad (Garage) aus dem optionalen Feld `avatar`; `null`, wenn es fehlt oder kein Objekt ist. */
    val avatar: RiderAvatar? = null,
    /** Raeder, Tour-Notizen, eigene Workouts und Spielstand; leer, wenn die Felder fehlen (siehe [BackupExtras]). */
    val extras: BackupExtras = BackupExtras(),
)

/**
 * Das Jahresziel im Backup: `{"targetKm": 4000, "since": "2026-01-05"}`.
 * Das Feld ist rein additiv — fehlt es, bleibt alles wie vor seiner Einfuehrung.
 */
private fun YearGoal.toBackupJson(): JsonObject = buildJsonObject {
    put("targetKm", targetKm)
    put("since", since.toString())
}

/** Gegenstueck zu [toBackupJson]; `null` bei allem, was kein gueltiges Ziel ist (nie ein Fehler). */
private fun parseYearGoal(element: JsonElement?): YearGoal? {
    val obj = element as? JsonObject ?: return null
    val km = (obj["targetKm"] as? JsonPrimitive)?.asDartIntOrNull()?.takeIf { it > 0 } ?: return null
    val sinceText = (obj["since"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
    return YearGoal.decode("$km|$sinceText")
}

private fun JsonPrimitive.asDartIntOrNull(): Int? {
    if (isString) return null
    // Dart unterscheidet beim JSON-Decodieren `int` von `double` anhand der
    // Literal-Syntax (kein Punkt/Exponent), nicht anhand des Werts — das
    // bilden wir hier ueber den Text der Zahl nach, nicht ueber ihren Wert.
    if (!Regex("^-?\\d+$").matches(content)) return null
    return content.toIntOrNull()
}

/**
 * Liest eine Trailscape-Sicherung (siehe [buildBackupJson]) und liefert
 * Touren sowie optionales Profil. Wirft [FormatException] mit einer Meldung
 * in der Sprache von [texts] bei kaputtem JSON, fremdem Format oder einer
 * neueren, hier noch unbekannten Backup-Version.
 *
 * Haelt Text und Baum der ganzen Datei im Speicher; die App liest deshalb
 * ueber [readBackupStream]. Diese Funktion bleibt wie [buildBackupJson] als
 * Referenz des Formats.
 */
fun parseBackupJson(raw: String, texts: CoreTexts): BackupData {
    val t = texts.files
    val decoded = try {
        Json.parseToJsonElement(raw)
    } catch (e: Exception) {
        throw FormatException(t.backupInvalidJson())
    }

    if (decoded !is JsonObject) {
        throw FormatException(t.backupNotTrailscape())
    }

    requireBackupSignature(decoded["app"], texts)
    requireBackupVersion(decoded["backupVersion"], texts)

    val ridesRaw = decoded["rides"] as? JsonArray
        ?: throw FormatException(t.backupNoRideList())

    val rides = mutableListOf<Ride>()
    for (entry in ridesRaw) {
        val entryObj = entry as? JsonObject
            ?: throw FormatException(t.backupInvalidRide())
        try {
            rides.add(Ride.fromJson(entryObj))
        } catch (e: Exception) {
            throw FormatException(t.backupInvalidRide())
        }
    }

    return backupDataFrom(rides = rides, profile = backupProfileFrom(decoded["profile"], texts), head = decoded)
}

// ---------------------------------------------------------------------------
// Gemeinsame Bausteine von [parseBackupJson] und [readBackupStream]
// ---------------------------------------------------------------------------

/** Die optionalen Felder, die [backupDataFrom] auswertet. */
internal val backupHeadKeys: Set<String> =
    setOf("yearGoal", "climbBests", "progress", "avatar") + BackupExtras.keys

internal fun requireBackupSignature(element: JsonElement?, texts: CoreTexts) {
    val app = (element as? JsonPrimitive)?.takeIf { it.isString }?.content
    if (app != backupAppName) throw FormatException(texts.files.backupNotTrailscape())
}

internal fun requireBackupVersion(element: JsonElement?, texts: CoreTexts) {
    val version = (element as? JsonPrimitive)?.asDartIntOrNull()
        ?: throw FormatException(texts.files.backupNoVersion())
    if (version > backupFormatVersion) {
        throw FormatException(texts.files.backupTooNew(version, backupFormatVersion))
    }
}

internal fun backupProfileFrom(element: JsonElement?, texts: CoreTexts): TrainingProfile? {
    val raw = element as? JsonObject ?: return null
    return try {
        TrainingProfile.fromJson(raw)
    } catch (e: Exception) {
        throw FormatException(texts.files.backupInvalidProfile())
    }
}

internal fun backupDataFrom(
    rides: List<Ride>,
    profile: TrainingProfile?,
    head: Map<String, JsonElement>,
): BackupData = BackupData(
    rides = rides,
    profile = profile,
    yearGoal = parseYearGoal(head["yearGoal"]),
    climbBests = ClimbBestBook.fromJsonObject(head["climbBests"] as? JsonObject),
    progress = AchievementProgressData.fromJson(head["progress"]),
    avatar = RiderAvatar.fromJson(head["avatar"]),
    extras = BackupExtras.fromHead(head),
)
