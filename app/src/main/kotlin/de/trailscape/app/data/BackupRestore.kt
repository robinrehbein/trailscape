package de.trailscape.app.data

import android.content.Context
import de.trailscape.app.indoor.WorkoutStore
import de.trailscape.core.BackupData
import de.trailscape.core.BackupExtras
import de.trailscape.core.GameProgress
import de.trailscape.core.Ride
import de.trailscape.core.RideMeta
import de.trailscape.core.i18n.AppLanguage
import de.trailscape.core.i18n.CoreTexts
import de.trailscape.core.indoor.CustomWorkout
import de.trailscape.core.mergeBikes
import de.trailscape.core.readBackupStream
import java.io.InputStream
import kotlinx.coroutines.CancellationException

/**
 * Was beim Einspielen einer Sicherung herauskam — zaehlt nur, was wirklich auf
 * der Platte liegt.
 */
data class BackupRestoreResult(
    /** Gespeicherte Touren. */
    val savedIds: Set<String>,
    /** Schon vorhandene Touren; sie bleiben unveraendert. */
    val alreadyPresent: Int = 0,
    /** Unlesbare Eintraege und Touren mit unbrauchbarer ID; uebersprungen. */
    val unreadable: Int = 0,
    /** Alles ausser den Touren; `null`, wenn der Lauf vorher abbrach. */
    val data: BackupData? = null,
    /** Grund des Abbruchs, sonst `null`. */
    val error: Throwable? = null,
    /** `true`, wenn der Abbruch vom Speichern kam (etwa voller Speicher), nicht vom Lesen. */
    val saveFailed: Boolean = false,
)

/**
 * Spielt die Touren einer Sicherung ein: streamend gelesen
 * ([readBackupStream]) und in kleinen Paketen gespeichert, damit auch eine
 * grosse Sicherung nie ganz im Speicher liegt.
 *
 * ## `updatedAt` bleibt, wie es in der Sicherung steht
 * Eine zurueckgeholte Tour ist keine Bearbeitung. Mit „jetzt" gestempelt
 * gewaenne sie beim naechsten Sync gegen jede neuere Fassung auf dem Server und
 * belebte Touren wieder, die auf einem anderen Geraet geloescht wurden.
 * Ausnahme: Wurde die Tour auf DIESEM Geraet geloescht (Tombstone vorhanden),
 * ist das Einspielen eine bewusste Rueckholung — ohne neuen Stempel loeschte
 * der naechste Sync sie sofort wieder.
 *
 * ## Schon vorhandene Touren
 * Eine lokale Tour mit derselben ID bleibt unangetastet, auch wenn die
 * Sicherung eine andere Fassung traegt: Ein Import soll nie etwas
 * ueberschreiben. Ein abgebrochener Lauf laesst sich deshalb einfach
 * wiederholen.
 *
 * Synchron und ohne Android-Zugriff; der Aufrufer wechselt den Dispatcher.
 */
class BackupRestorer(
    private val rideStorage: RideStorage,
    private val tombstoneStore: TombstoneStore,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Speichern ist gescheitert — unterscheidet das vom Lesefehler. */
    private class SaveFailedException(cause: Throwable) : RuntimeException(cause)

    fun restore(open: () -> InputStream, existingIds: Set<String>, texts: CoreTexts): BackupRestoreResult {
        val deletedAt = tombstoneStore.list().associate { it.id to it.deletedAt }
        val seenIds = existingIds.toHashSet()
        val savedIds = LinkedHashSet<String>()
        val batch = ArrayList<Ride>()
        var batchPoints = 0
        var alreadyPresent = 0
        var invalidIds = 0

        fun flush() {
            if (batch.isEmpty()) return
            try {
                rideStorage.saveRides(batch, onSaved = { savedIds += it.id })
            } catch (e: Exception) {
                throw SaveFailedException(e)
            } finally {
                batch.clear()
                batchPoints = 0
            }
        }

        fun accept(ride: Ride) {
            if (!RideStorage.isValidRideId(ride.id)) {
                invalidIds++
                return
            }
            if (!seenIds.add(ride.id)) {
                alreadyPresent++
                return
            }
            batch += deletedAt[ride.id]?.let { ride.copy(updatedAt = maxOf(now(), it + 1)) } ?: ride
            batchPoints += ride.points.size
            if (batch.size >= BATCH_RIDES || batchPoints >= BATCH_POINTS) flush()
        }

        fun aborted(error: Throwable) = BackupRestoreResult(
            savedIds = savedIds,
            alreadyPresent = alreadyPresent,
            unreadable = invalidIds,
            error = (error as? SaveFailedException)?.cause ?: error,
            saveFailed = error is SaveFailedException,
        )

        return try {
            val read = readBackupStream(open, texts, ::accept)
            flush()
            BackupRestoreResult(
                savedIds = savedIds,
                alreadyPresent = alreadyPresent,
                unreadable = invalidIds + read.unreadableRides,
                data = read.data,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: SaveFailedException) {
            aborted(e)
        } catch (e: Exception) {
            // Lesefehler mitten in der Datei: Was schon gelesen ist, behalten.
            try {
                flush()
                aborted(e)
            } catch (saveError: SaveFailedException) {
                aborted(saveError)
            }
        } catch (e: OutOfMemoryError) {
            // Eine einzelne riesige Tour kann den Heap immer noch sprengen;
            // das darf den Import beenden, nie die App.
            aborted(e)
        }
    }

    private companion object {
        /** Der Index wird je Paket geschrieben, nicht je Tour — deshalb ueberhaupt Pakete. */
        const val BATCH_RIDES = 20

        /** Deckelt das Paket bei langen Touren (rund 10 zu je 4000 Punkten). */
        const val BATCH_POINTS = 40_000
    }
}

/**
 * Sammelt und verteilt den Teil der Sicherung, der ausserhalb von Touren und
 * Profil liegt ([BackupExtras]).
 */
class BackupExtrasStore(
    private val gear: GearAndNotesStore,
    private val customWorkouts: CustomWorkoutStore,
    private val game: GameMetaStore,
    /** Workouts aus dem aelteren Speicher, die noch nicht uebernommen sind. */
    private val legacyWorkouts: () -> List<CustomWorkout> = { emptyList() },
) {
    constructor(context: Context, language: AppLanguage) : this(
        gear = GearAndNotesStore(context),
        customWorkouts = AppServices.customWorkoutStoreFor(context),
        game = GameMetaStore(context),
        legacyWorkouts = {
            WorkoutStore(context).loadCustom()
                .map { CustomWorkout.fromLibraryWorkout(it, german = language == AppLanguage.DE) }
        },
    )

    /** Notizen nur fuer [rideIds]: Reste geloeschter Touren gehoeren nicht in die Datei. */
    fun collect(rideIds: Collection<String>): BackupExtras {
        val workouts = customWorkouts.loadAll()
        val knownIds = workouts.mapTo(HashSet()) { it.id }
        return BackupExtras(
            bikes = gear.loadBikes(),
            rideMeta = rideIds.associateWith { gear.loadRideMeta(it) }.filterValues { !it.isEmpty },
            customWorkouts = workouts + legacyWorkouts().filter { it.id !in knownIds },
            game = game.load(),
        )
    }

    /**
     * Fuehrt [extras] mit dem lokalen Stand zusammen, ohne Vorhandenes zu
     * ueberschreiben: Raeder und Workouts nur mit unbekannter ID, je Tour nur
     * die leeren Felder. Der Spielstand wird nie kleiner und zaehlt auch bei
     * wiederholtem Import nur einmal ([GameProgress.mergedWith]).
     */
    fun restore(extras: BackupExtras, rideIds: Set<String>) {
        val localBikes = gear.loadBikes()
        val bikes = mergeBikes(local = localBikes, backup = extras.bikes)
        if (bikes != localBikes) gear.saveBikes(bikes)

        val bikeIds = bikes.mapTo(HashSet()) { it.id }
        for ((rideId, meta) in extras.rideMeta) {
            if (rideId !in rideIds) continue
            val local = gear.loadRideMeta(rideId)
            // Zuordnung zu einem Rad, das es nicht gibt, naehme der Tour auch das Standardrad.
            val usable: RideMeta = if (meta.bikeId in bikeIds) meta else meta.copy(bikeId = null)
            val merged = local.filledFrom(usable)
            if (merged != local) gear.saveRideMeta(rideId, merged)
        }

        customWorkouts.saveAllIfAbsent(extras.customWorkouts)
        game.restore(extras.game)
    }
}
