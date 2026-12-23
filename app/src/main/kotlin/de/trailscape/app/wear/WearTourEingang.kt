package de.trailscape.app.wear

import android.content.Context
import de.trailscape.app.data.GearAndNotesStore
import de.trailscape.app.data.RideMeta
import de.trailscape.app.data.RideStorage
import de.trailscape.app.data.TombstoneStore
import de.trailscape.app.strava.StravaServices
import de.trailscape.core.Doppelabgleich
import de.trailscape.core.Ride
import de.trailscape.core.ergaenzePuls
import de.trailscape.core.gleicheDoppelaufzeichnungAb
import de.trailscape.core.sindUhrUndTelefon
import de.trailscape.core.ueberschneidenSich
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Nimmt eigenstaendig auf der Uhr gefahrene Touren in den Bestand auf und
 * meldet jede genau einmal. Hat das Telefon dieselbe Fahrt aufgezeichnet,
 * entscheidet hier — fuer beide Reihenfolgen — der Abgleich, welche bleibt.
 *
 * Bewusst ein eigener Fluss statt `RecordingRepository.publishFinishedRide`,
 * wie bei `IndoorRideHost.savedRides`: Jener Weg waehlt die Tour auf der Karte
 * aus, zeigt „Tour gespeichert" und schickt ihre Highlights an die Uhr. Eine
 * nachsynchronisierte Tour kommt aber irgendwann an — auch waehrend das Telefon
 * selbst aufzeichnet oder gerade eine andere Tour offen ist.
 */
internal class WearTourEingang {

    private val _savedRides = MutableSharedFlow<String>(replay = 1, extraBufferCapacity = 8)

    /** IDs neu gespeicherter Uhr-Touren. */
    val savedRides: SharedFlow<String> = _savedRides.asSharedFlow()

    private val _bestandGeaendert = MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 1)

    /** Eine schon gespeicherte Tour hat Puls von der Uhr bekommen, ohne dass eine neue entstand. */
    val bestandGeaendert: SharedFlow<Unit> = _bestandGeaendert.asSharedFlow()

    /**
     * Speichert [ride], falls es sie noch nicht gibt und keine Telefon-Tour sie
     * abdeckt ([gleicheDoppelaufzeichnungAb]). Die Uhr stellt eine Tour so oft
     * zu, bis die Bestaetigung ankommt, und zwei Zustellungen koennen sich
     * ueberschneiden — Pruefen und Speichern gehoeren deshalb unter eine Sperre.
     *
     * Eine verworfene Uhr-Tour hinterlaesst einen Loesch-Merkzettel: Eine
     * erneute Zustellung legt sie dann auch nicht wieder an, wenn es die
     * Telefon-Tour inzwischen nicht mehr gibt. Dasselbe gilt fuer eine
     * Uhr-Tour, die die Nutzerin geloescht hat. Auf der Uhr bleibt sie.
     *
     * @param hatSpuren ob es zu einer Tour Notizen oder einen Strava-Vermerk
     *   gibt (siehe [WearTourEingang.hatSpuren]).
     * @return ob die Tour neu war. Wirft, wenn das Speichern scheitert; dann
     *   wird weder gemeldet noch (vom Aufrufer) bestaetigt.
     */
    fun nimmAuf(
        ride: Ride,
        storage: RideStorage,
        tombstones: TombstoneStore,
        hatSpuren: (String) -> Boolean,
    ): Boolean = synchronized(this) {
        if (storage.loadRide(ride.id) != null) return false
        if (tombstones.list().any { it.id == ride.id }) return false
        // Die Uhr stempelt updatedAt beim Speichern. Hier heisst „gleich
        // createdAt" aber „nie bearbeitet", wie bei Telefon-Touren.
        val neu = ride.copy(updatedAt = ride.createdAt)
        when (val abgleich = gleicheAb(neu, storage, hatSpuren)) {
            is Doppelabgleich.NeueVerwerfen -> {
                if (trageNach(abgleich.abgedecktVon, neu, storage)) _bestandGeaendert.tryEmit(Unit)
                tombstones.add(neu.id)
                false
            }
            is Doppelabgleich.NeueSpeichern -> {
                speichereUndErsetze(neu, abgleich.ersetzt, storage, tombstones)
                _savedRides.tryEmit(neu.id)
                true
            }
        }
    }

    /**
     * Der Gegenweg: Speichert die gerade beendete (oder gerettete) Tour des
     * Telefons. Die Uhr-Tour derselben Fahrt kann schon da sein, etwa wenn das
     * Telefon unterwegs ausging und seine Aufzeichnung erst spaeter gerettet
     * wird.
     *
     * @return die ID der Tour, unter der die Fahrt jetzt gespeichert ist — die
     *   von [ride] oder die der Uhr-Tour, die [ride] abdeckt. Wirft, wenn das
     *   Speichern scheitert; das Journal muss dann liegen bleiben.
     */
    fun speichereTelefonTour(
        ride: Ride,
        storage: RideStorage,
        tombstones: TombstoneStore,
        hatSpuren: (String) -> Boolean,
    ): String = synchronized(this) {
        when (val abgleich = gleicheAb(ride, storage, hatSpuren)) {
            is Doppelabgleich.NeueVerwerfen -> {
                trageNach(abgleich.abgedecktVon, ride, storage)
                abgleich.abgedecktVon.id
            }
            is Doppelabgleich.NeueSpeichern -> {
                speichereUndErsetze(ride, abgleich.ersetzt, storage, tombstones)
                ride.id
            }
        }
    }

    /**
     * Reiht [rideId] fuer den Strava-Auto-Upload ein, ausser die andere
     * Aufzeichnung derselben Fahrt ist schon dort oder auf dem Weg dorthin
     * ([beiStrava]) — auch wenn beide Touren behalten wurden, weil keine die
     * andere abdeckt. Von Hand laesst sich die zweite weiterhin hochladen.
     *
     * Unter derselben Sperre wie das Speichern: Der Abgleich sieht entweder den
     * fertigen Vermerk und laesst die Tour stehen, oder er war schneller, und
     * die ersetzte Tour wird nicht mehr eingereiht.
     */
    fun reiheFuerStravaEin(
        rideId: String,
        storage: RideStorage,
        beiStrava: (String) -> Boolean,
        einreihen: (String) -> Unit,
    ) = synchronized(this) {
        val ride = storage.loadRide(rideId) ?: return
        val schonDort = gegenstuecke(ride, storage).any { beiStrava(it.id) && ueberschneidenSich(ride, it) }
        if (!schonDort) einreihen(rideId)
    }

    /** Ein Fehler beim Vergleichen darf das Speichern nie verhindern. */
    private fun gleicheAb(neu: Ride, storage: RideStorage, hatSpuren: (String) -> Boolean): Doppelabgleich =
        runCatching {
            gleicheDoppelaufzeichnungAb(neu, gegenstuecke(neu, storage)) {
                it.updatedAt == it.createdAt && !hatSpuren(it.id)
            }
        }.getOrElse { Doppelabgleich.NeueSpeichern(emptyList()) }

    /** Die Zusammenfassung kennt die Pausen nicht, daher grosszuegig nach Startzeit; genau prueft `:core`. */
    private fun gegenstuecke(ride: Ride, storage: RideStorage): List<Ride> =
        storage.listSummaries().summaries
            .filter { sindUhrUndTelefon(ride, it) && abs(it.createdAt - ride.createdAt) <= SUCHFENSTER_MS }
            .mapNotNull { storage.loadRide(it.id) }

    private fun trageNach(behalten: Ride, entfaellt: Ride, storage: RideStorage): Boolean {
        val ergaenzt = ergaenzePuls(behalten, entfaellt) ?: return false
        storage.saveRide(ergaenzt.copy(updatedAt = System.currentTimeMillis()))
        return true
    }

    /**
     * Erst speichern, dann loeschen: Bricht es dazwischen ab, bleiben beide.
     * Geloescht wird wie von Hand mit Merkzettel, sonst braechte der
     * Selfhost-Sync die ersetzte Tour zurueck.
     */
    private fun speichereUndErsetze(
        neu: Ride,
        ersetzt: List<Ride>,
        storage: RideStorage,
        tombstones: TombstoneStore,
    ) {
        storage.saveRide(ersetzt.fold(neu) { tour, alt -> ergaenzePuls(tour, alt) ?: tour })
        ersetzt.forEach {
            // Merkzettel zuerst, damit auch ein gerade laufender Sync ihn sieht.
            tombstones.add(it.id)
            storage.deleteRide(it.id)
        }
    }

    companion object {
        /** Die Instanz des App-Prozesses. */
        val shared = WearTourEingang()

        private const val SUCHFENSTER_MS = 24 * 60 * 60_000L

        /**
         * Ob jemand die Tour [rideId] beschrieben (Notiz, Anstrengung, Rad) oder
         * zu Strava geschickt hat; auch ein gescheiterter Upload zaehlt. Laesst
         * es sich nicht feststellen, gilt sie als angefasst.
         */
        fun hatSpuren(context: Context, rideId: String): Boolean = runCatching {
            StravaServices.init(context)
            StravaServices.recordFor(rideId) != null ||
                GearAndNotesStore(context).loadRideMeta(rideId) != RideMeta()
        }.getOrDefault(true)
    }
}
