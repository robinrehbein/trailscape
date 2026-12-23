package de.trailscape.app.wear

import de.trailscape.app.data.RideStorage
import de.trailscape.core.Ride
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Nimmt eigenstaendig auf der Uhr gefahrene Touren in den Bestand auf und
 * meldet jede genau einmal.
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

    /**
     * Speichert [ride], falls es sie noch nicht gibt. Die Uhr stellt eine Tour
     * so oft zu, bis die Bestaetigung ankommt, und zwei Zustellungen koennen
     * sich ueberschneiden — Pruefen und Speichern gehoeren deshalb unter eine
     * Sperre.
     *
     * @return ob die Tour neu war. Wirft, wenn das Speichern scheitert; dann
     *   wird weder gemeldet noch (vom Aufrufer) bestaetigt.
     */
    fun nimmAuf(ride: Ride, storage: RideStorage): Boolean = synchronized(this) {
        if (storage.loadRide(ride.id) != null) return false
        storage.saveRide(ride)
        _savedRides.tryEmit(ride.id)
        true
    }

    companion object {
        /** Die Instanz des App-Prozesses. */
        val shared = WearTourEingang()
    }
}
