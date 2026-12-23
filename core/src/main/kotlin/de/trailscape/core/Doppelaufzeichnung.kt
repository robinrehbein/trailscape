package de.trailscape.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Dieselbe Fahrt, von Uhr **und** Telefon aufgezeichnet.
 *
 * Die Uhr speichert ihre eigene Aufzeichnung, sobald das Telefon nicht
 * durchgehend dabei war. Hat das Telefon trotzdem einen Teil oder fast alles
 * aufgezeichnet, gaebe es die Fahrt doppelt — in Kilometern, Belastung, Serien
 * und auf Strava.
 *
 * ## Regel
 * Eine Aufzeichnung darf nur entfallen, wenn die andere sie **vollstaendig
 * abdeckt** ([deckt]). Deckt die schon gespeicherte die neue ab, wird die neue
 * verworfen; deckt nur die neue die gespeicherte ab und hat niemand diese
 * angefasst, ersetzt sie sie. In jedem anderen Fall bleiben beide: Eine
 * doppelte Tour laesst sich loeschen, eine verlorene nicht zurueckholen.
 *
 * Verglichen werden ausschliesslich Aufzeichnungen der Uhr mit denen des
 * Telefons ([sindUhrUndTelefon]) — nie Importe, Health-Touren, Planungen oder
 * Indoor-Fahrten. Anders als [findDuplicateRide], das dieselbe *Datei* erkennt,
 * geht es hier um zwei verschiedene Messungen derselben Fahrt.
 */
sealed interface Doppelabgleich {
    /** Die neue Tour steckt vollstaendig in [abgedecktVon] und wird nicht gespeichert. */
    data class NeueVerwerfen(val abgedecktVon: Ride) : Doppelabgleich

    /** Die neue Tour speichern; [ersetzt] steckt vollstaendig in ihr und entfaellt (meist leer). */
    data class NeueSpeichern(val ersetzt: List<Ride>) : Doppelabgleich
}

/**
 * Entscheidet ueber [neu] gegen den Bestand. Reihenfolgeunabhaengig benutzbar:
 * [neu] ist die eintreffende Uhr-Tour oder die gerade beendete Telefon-Tour.
 *
 * @param vorhandene in Frage kommende gespeicherte Touren; Unpassendes wird
 *   hier aussortiert.
 * @param unangetastet ob die gespeicherte Tour entfallen darf: nie bearbeitet,
 *   ohne Notizen, nicht bei Strava.
 */
fun gleicheDoppelaufzeichnungAb(
    neu: Ride,
    vorhandene: List<Ride>,
    unangetastet: (Ride) -> Boolean,
): Doppelabgleich {
    val gegenstuecke = vorhandene.filter { sindUhrUndTelefon(neu, it) }
    gegenstuecke.firstOrNull { deckt(it, neu) }?.let { return Doppelabgleich.NeueVerwerfen(it) }
    return Doppelabgleich.NeueSpeichern(gegenstuecke.filter { deckt(neu, it) && unangetastet(it) })
}

/** Ob eine der beiden Touren von der Uhr und die andere vom Aufzeichnungsdienst des Telefons stammt. */
fun sindUhrUndTelefon(a: RideInfo, b: RideInfo): Boolean =
    (istUhrAufzeichnung(a) && istTelefonAufzeichnung(b)) || (istTelefonAufzeichnung(a) && istUhrAufzeichnung(b))

private fun istUhrAufzeichnung(ride: RideInfo): Boolean =
    ride.id.startsWith(UHR_TOUR_PREFIX) && !ride.planned && !ride.indoor

/**
 * Das Telefon vergibt `<Startzeit in ms>-<Suffix>` beim **Beginn** der
 * Aufzeichnung (`RecordingJournal.newRideId`). GPX-/FIT-Importe haben kein
 * Suffix, und bei allem, was seine ID erst hinterher bekam, passt die Zeit
 * nicht zum ersten Punkt.
 */
private fun istTelefonAufzeichnung(ride: RideInfo): Boolean {
    if (ride.planned || ride.indoor) return false
    val startMs = TELEFON_ID.matchEntire(ride.id)?.groupValues?.get(1)?.toLongOrNull() ?: return false
    return ride.createdAt - startMs in -FENSTER_MS..MAX_BIS_ERSTER_PUNKT_MS
}

/** Ob sich beide Touren zeitlich um mehr als eine Minute ueberschneiden. */
fun ueberschneidenSich(a: Ride, b: Ride): Boolean = gemeinsameMs(a, b) > FENSTER_MS

/**
 * Ob [a] alles enthaelt, was [b] aufgezeichnet hat: Jeder Punkt von [b] liegt
 * hoechstens [MAX_ABSTAND_M] neben dem Weg, den [a] **zur selben Zeit**
 * (± eine Minute) gefahren ist.
 *
 *  * Ein Loch in [a], in dem gefahren wurde ([MAX_ABSCHNITT_M]), deckt nichts
 *    ab; ein Loch im Stand schon.
 *  * Vor dem Beginn und nach dem Ende von [a] zaehlt nur dessen End-Ort: Wer
 *    dort noch stand, hat nichts verpasst, wer weiterfuhr schon.
 *  * Ein einzelner Ausreisser zwischen abgedeckten Nachbarn ist keine Strecke.
 *  * Hat [b] deutlich mehr Distanz als [a], fehlt etwas, das die Punkte nicht
 *    zeigen (die Uhr misst Distanz auch ohne GPS).
 *  * Leistung und Trittfrequenz kennt nur das Telefon; sie duerfen nicht
 *    verloren gehen. Den Puls rettet [ergaenzePuls].
 *
 * Ohne genug Punkte mit Zeitstempel gilt nichts als abgedeckt.
 */
internal fun deckt(a: Ride, b: Ride): Boolean {
    if (gemeinsameMs(a, b) <= 0L) return false
    if (b.points.size < 2 || b.points.any { it.time == null }) return false
    val fehlendeKm = b.stats.distanceKm - a.stats.distanceKm
    if (fehlendeKm > max(MIN_DISTANZ_TOLERANZ_KM, b.stats.distanceKm * DISTANZ_TOLERANZ)) return false
    if (b.points.any { it.power != null } && a.points.none { it.power != null }) return false
    if (b.points.any { it.cad != null } && a.points.none { it.cad != null }) return false

    val weg = a.points.filter { it.time != null }.sortedBy { it.time }
    if (weg.size < 2) return false
    val punkte = b.points.sortedBy { it.time }

    // Beide Listen sind zeitlich sortiert: Der Anfang des Fensters wandert nur vorwaerts.
    var erster = 1
    val nah = BooleanArray(punkte.size) { i ->
        val t = punkte[i].time!!.coerceIn(weg.first().time!! - FENSTER_MS, weg.last().time!! + FENSTER_MS)
        while (erster < weg.size - 1 && weg[erster].time!! < t - FENSTER_MS) erster++
        var j = erster
        var gefunden = false
        while (!gefunden && j < weg.size && weg[j - 1].time!! <= t + FENSTER_MS) {
            gefunden = liegtAmAbschnitt(punkte[i], weg[j - 1], weg[j], t)
            j++
        }
        gefunden
    }
    return nah.indices.all { i ->
        nah[i] || (
            i > 0 && i < nah.lastIndex && nah[i - 1] && nah[i + 1] &&
                punkte[i + 1].time!! - punkte[i - 1].time!! <= MAX_AUSREISSER_MS
            )
    }
}

private fun liegtAmAbschnitt(p: TrackPoint, von: TrackPoint, bis: TrackPoint, t: Long): Boolean {
    if (haversineM(von, bis) <= MAX_ABSCHNITT_M) return abstandVomAbschnittM(p, von, bis) <= MAX_ABSTAND_M
    return listOf(von, bis).any { abs(it.time!! - t) <= FENSTER_MS && haversineM(p, it) <= MAX_ABSTAND_M }
}

/** Abstand in der Ebene um [p] — auf wenigen hundert Metern genau genug. */
private fun abstandVomAbschnittM(p: TrackPoint, von: TrackPoint, bis: TrackPoint): Double {
    val meterJeGradLon = METER_JE_GRAD * cos(Math.toRadians(p.lat))
    val ax = (von.lon - p.lon) * meterJeGradLon
    val ay = (von.lat - p.lat) * METER_JE_GRAD
    val dx = (bis.lon - von.lon) * meterJeGradLon
    val dy = (bis.lat - von.lat) * METER_JE_GRAD
    val laenge2 = dx * dx + dy * dy
    val anteil = if (laenge2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / laenge2).coerceIn(0.0, 1.0)
    return hypot(ax + anteil * dx, ay + anteil * dy)
}

private fun gemeinsameMs(a: Ride, b: Ride): Long {
    val (aVon, aBis) = zeitspanne(a)
    val (bVon, bBis) = zeitspanne(b)
    return min(aBis, bBis) - max(aVon, bVon)
}

/** Aus den Punkten, sonst aus den Kennzahlen (deren Dauer keine Pausen enthaelt). */
private fun zeitspanne(ride: Ride): Pair<Long, Long> {
    val zeiten = ride.points.mapNotNull { it.time }
    val von = zeiten.minOrNull() ?: ride.createdAt
    val bis = zeiten.maxOrNull() ?: (ride.createdAt + (ride.stats.durationS ?: 0) * 1000L)
    return von to bis
}

/**
 * Traegt in [behalten] den Puls nach, den nur [entfaellt] gemessen hat — ohne
 * Verbindung zur Uhr fehlt er dem Telefon ganz. Vorhandene Werte bleiben.
 * `null`, wenn es nichts nachzutragen gibt.
 */
fun ergaenzePuls(behalten: Ride, entfaellt: Ride): Ride? {
    val proben = entfaellt.points.filter { it.hr != null && it.time != null }.sortedBy { it.time }
    if (proben.isEmpty()) return null
    var ergaenzt = false
    val punkte = behalten.points.map { punkt ->
        val zeit = punkt.time
        if (punkt.hr != null || zeit == null) return@map punkt
        val stelle = proben.binarySearchBy(zeit) { it.time }.let { if (it >= 0) it else -it - 1 }
        val naechste = listOfNotNull(proben.getOrNull(stelle - 1), proben.getOrNull(stelle))
            .minBy { abs(it.time!! - zeit) }
        if (abs(naechste.time!! - zeit) > MAX_PULS_ABSTAND_MS) return@map punkt
        ergaenzt = true
        punkt.copy(hr = naechste.hr)
    }
    if (!ergaenzt) return null
    val puls = punkte.mapNotNull { it.hr }
    return behalten.copy(
        points = punkte,
        stats = behalten.stats.copy(avgHrBpm = dartRound(puls.average()).toInt(), maxHrBpm = puls.max()),
    )
}

/** Anfang der ID jeder auf der Uhr gespeicherten Tour (`WearRideStore`). */
const val UHR_TOUR_PREFIX = "wear-"

private val TELEFON_ID = Regex("(\\d+)-[0-9a-z]+")

/** Der erste GPS-Punkt kann lange nach dem Start kommen (Start im Haus). */
private const val MAX_BIS_ERSTER_PUNKT_MS = 2 * 60 * 60_000L

/** Gleicht Uhrzeit-Versatz und verschiedene Messtakte beider Geraete aus. */
private const val FENSTER_MS = 60_000L

/** Zwei brauchbare GPS-Spuren derselben Fahrt liegen naeher beieinander. */
private const val MAX_ABSTAND_M = 60.0

/** Laengere Abschnitte ohne Zwischenpunkt sind Aufzeichnungsloecher. */
private const val MAX_ABSCHNITT_M = 300.0
private const val MAX_AUSREISSER_MS = 10_000L
private const val DISTANZ_TOLERANZ = 0.05
private const val MIN_DISTANZ_TOLERANZ_KM = 0.3
private const val MAX_PULS_ABSTAND_MS = 15_000L
private const val METER_JE_GRAD = 111_195.0
