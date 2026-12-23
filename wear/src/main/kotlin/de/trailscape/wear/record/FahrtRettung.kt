package de.trailscape.wear.record

import android.content.Context
import android.os.SystemClock
import de.trailscape.wear.R
import de.trailscape.wear.comm.WearRideSync
import de.trailscape.wear.localized
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Macht aus verwaisten [FahrtJournal]en Touren und schickt sie ans Telefon.
 *
 * Laeuft beim Start von App und Aufzeichnungsdienst sowie, wenn der Dienst
 * mitten in einer Fahrt endet. Eigener Scope am Prozess: Der Scope des
 * Dienstes ist in genau diesem Moment schon abgebrochen.
 */
internal object FahrtRettung {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sperre = Any()

    /** Sucht im Hintergrund nach verwaisten Journalen. Beliebig oft aufrufbar. */
    fun starte(context: Context) {
        val app = context.applicationContext
        scope.launch { retteUndSynchronisiere(app) }
    }

    /** Uebernimmt das Journal eines Dienstes, der mitten in der Fahrt endet. */
    fun uebernimm(context: Context, journal: FahrtJournal, stand: FahrtJournal.Stand) {
        val app = context.applicationContext
        scope.launch {
            journal.schreibe(SystemClock.elapsedRealtime(), stand)
            journal.gibFrei()
            retteUndSynchronisiere(app)
        }
    }

    private suspend fun retteUndSynchronisiere(app: Context) {
        val verzeichnis = FahrtJournal.verzeichnis(app.filesDir)
        if (FahrtJournal.verwaiste(verzeichnis).isEmpty()) return
        val gerettet = retteAlle(
            verzeichnis,
            WearRideStore.instance(app),
            app.localized().getString(R.string.wear_standalone_ride_prefix),
        )
        if (gerettet > 0) WearRideSync.synchronisiereAlle(app)
    }

    /**
     * Speichert jedes verwaiste Journal als Tour `wear-<startMs>` und loescht
     * es erst danach. Scheitert etwas, bleibt es fuer den naechsten Start
     * liegen. Mehrfachlaeufe ergeben keine Dubletten: Laeufe warten
     * aufeinander, und eine schon gespeicherte Tour (Tod zwischen Speichern und
     * Loeschen) wird nicht angefasst — sie kann laengst am Telefon sein.
     *
     * @return Anzahl der neu gespeicherten Touren.
     */
    fun retteAlle(verzeichnis: File, store: WearRideStore, namePrefix: String): Int = synchronized(sperre) {
        FahrtJournal.verwaiste(verzeichnis).count { datei ->
            runCatching {
                val fahrt = FahrtJournal.lies(datei)
                // Hatte das Telefon bis zuletzt alles, liegt die Fahrt dort —
                // dieselbe Entscheidung wie beim regulaeren Ende.
                val ride = if (fahrt.stand.telefonDurchgehend) {
                    null
                } else {
                    WearRideStore.baueStandaloneRide(
                        startMs = fahrt.startMs,
                        laufzeitMs = fahrt.stand.laufzeitMs,
                        healthDistanzKm = fahrt.stand.distanzM / 1000.0,
                        points = fahrt.punkte,
                        avgHrFallback = fahrt.stand.hfAnzahl.takeIf { it > 0 }
                            ?.let { (fahrt.stand.hfSumme / it).toInt() },
                        maxHrFallback = fahrt.stand.hfMax,
                        namePrefix = namePrefix,
                    )
                }
                val neu = ride != null && store.loadRide(ride.id) == null
                if (neu) store.saveRide(ride!!, synced = false)
                datei.delete()
                neu
            }.getOrDefault(false)
        }
    }
}
