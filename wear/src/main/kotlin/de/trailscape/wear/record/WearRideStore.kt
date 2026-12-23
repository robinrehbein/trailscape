package de.trailscape.wear.record

import android.content.Context
import de.trailscape.core.Ride
import de.trailscape.core.RideStats
import de.trailscape.core.TrackPoint
import de.trailscape.core.UHR_TOUR_PREFIX
import de.trailscape.core.computeStats
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt

/** Kompakte Zusammenfassung einer lokal auf der Uhr gespeicherten Standalone-Tour. */
data class WatchRideSummary(
    val id: String,
    val name: String,
    val createdAt: Long,
    val distanceKm: Double,
    val durationS: Int,
    val ascentM: Int,
    val avgSpeedKmh: Double,
    val avgHrBpm: Int?,
    val maxHrBpm: Int?,
    val pointCount: Int,
    val synced: Boolean,
)

/**
 * Lokaler, absturzsicherer Touren-Speicher direkt auf der Wear-OS-Uhr.
 *
 * Macht die Uhr vollstaendig unabhaengig vom Telefon: Eigenstaendig
 * aufgezeichnete Fahrten (GPS + Herzfrequenz + Hoehenmeter) werden als volle
 * [Ride]-JSON-Dateien unter `<filesDir>/standalone_rides/` abgelegt, koennen
 * direkt auf der Uhr angesehen werden und werden automatisch ans Telefon
 * nachsynchronisiert, sobald die Verbindung wieder besteht.
 *
 * Ungesyncte Touren werden niemals automatisch geloescht; nur bereits
 * bestaetigte Touren oberhalb von [MAX_STORED_RIDES] werden aelteste-zuerst
 * aufgeraeumt, um den Uhrenspeicher schlank zu halten.
 */
internal class WearRideStore(private val ridesDir: File) {

    private val lock = Any()
    private val _summaries = MutableStateFlow<List<WatchRideSummary>>(emptyList())
    val summaries: StateFlow<List<WatchRideSummary>> = _summaries.asStateFlow()

    init {
        aktualisiereCache()
    }

    /** Speichert [ride] atomar auf der Uhr und aktualisiert die beobachtbare Liste. */
    fun saveRide(ride: Ride, synced: Boolean = false): WatchRideSummary = synchronized(lock) {
        ensureDir()
        val target = rideFile(ride.id)
        val tmp = File(ridesDir, "${ride.id}.json.tmp")
        // Mit sync(): Der Aufrufer loescht nach der Rueckkehr das Journal der
        // Fahrt, dann muss die Tour wirklich auf dem Datentraeger liegen.
        FileOutputStream(tmp).use { out ->
            out.write(ride.toJson().toString().toByteArray(Charsets.UTF_8))
            runCatching { out.fd.sync() }
        }
        if (!tmp.renameTo(target)) {
            target.writeText(ride.toJson().toString(), Charsets.UTF_8)
            tmp.delete()
        }

        val syncedIds = ladeSyncedIds().toMutableSet()
        if (synced) syncedIds += ride.id else syncedIds -= ride.id
        speichereSyncedIds(syncedIds)

        val alle = bereinigeAlteGesyncteTouren(syncedIds)
        _summaries.value = alle
        alle.first { it.id == ride.id }
    }

    /** Laedt die vollstaendige [Ride] inkl. Trackpunkten (z. B. fuer den Sync ans Telefon). */
    fun loadRide(id: String): Ride? = synchronized(lock) {
        val file = runCatching { rideFile(id) }.getOrNull() ?: return null
        if (!file.isFile) return null
        runCatching {
            val obj = Json.parseToJsonElement(file.readText(Charsets.UTF_8)).jsonObject
            Ride.fromJson(obj)
        }.getOrNull()
    }

    /** Liefert alle noch nicht vom Telefon bestaetigten Touren (aelteste zuerst). */
    fun unsyncedRides(): List<Ride> = synchronized(lock) {
        val syncedIds = ladeSyncedIds()
        ensureDir()
        ridesDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".json") && it.name != SYNC_META_FILE }
            ?.mapNotNull { file ->
                runCatching {
                    val ride = Ride.fromJson(Json.parseToJsonElement(file.readText(Charsets.UTF_8)).jsonObject)
                    ride.takeUnless { it.id in syncedIds }
                }.getOrNull()
            }
            ?.sortedBy { it.createdAt }
            ?: emptyList()
    }

    /** Markiert eine Tour nach Empfangsbestaetigung vom Telefon als synchronisiert. */
    fun markSynced(id: String): Boolean = synchronized(lock) {
        val syncedIds = ladeSyncedIds().toMutableSet()
        val geaendert = syncedIds.add(id)
        if (geaendert) {
            speichereSyncedIds(syncedIds)
            bereinigeAlteGesyncteTouren(syncedIds)
            _summaries.value = ladeAlleZusammenfassungen(syncedIds)
        }
        geaendert
    }

    /** Loescht eine lokal gespeicherte Tour von der Uhr. */
    fun deleteRide(id: String): Boolean = synchronized(lock) {
        val file = runCatching { rideFile(id) }.getOrNull() ?: return false
        val geloescht = file.delete()
        val syncedIds = ladeSyncedIds().toMutableSet()
        if (syncedIds.remove(id)) {
            speichereSyncedIds(syncedIds)
        }
        _summaries.value = ladeAlleZusammenfassungen(syncedIds)
        geloescht
    }

    fun aktualisiereCache() = synchronized(lock) {
        val syncedIds = ladeSyncedIds()
        _summaries.value = ladeAlleZusammenfassungen(syncedIds)
    }

    private fun ensureDir() {
        if (!ridesDir.exists()) ridesDir.mkdirs()
    }

    private fun rideFile(id: String): File {
        require(id.isNotBlank() && '/' !in id && '\\' !in id && ".." !in id) {
            "Ungueltige Tour-ID: $id"
        }
        return File(ridesDir, "$id.json")
    }

    private fun syncMetaFile(): File = File(ridesDir, SYNC_META_FILE)

    private fun ladeSyncedIds(): Set<String> {
        val file = syncMetaFile()
        if (!file.isFile) return emptySet()
        return runCatching {
            val arr = Json.parseToJsonElement(file.readText(Charsets.UTF_8)).jsonArray
            arr.mapNotNull { it.jsonPrimitive.content.takeIf(String::isNotBlank) }.toSet()
        }.getOrDefault(emptySet())
    }

    private fun speichereSyncedIds(ids: Set<String>) {
        ensureDir()
        val arr = JsonArray(ids.sorted().map(::JsonPrimitive))
        val tmp = File(ridesDir, "$SYNC_META_FILE.tmp")
        tmp.writeText(arr.toString(), Charsets.UTF_8)
        val target = syncMetaFile()
        if (!tmp.renameTo(target)) {
            target.writeText(arr.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun ladeAlleZusammenfassungen(syncedIds: Set<String>): List<WatchRideSummary> {
        if (!ridesDir.isDirectory) return emptyList()
        return ridesDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".json") && it.name != SYNC_META_FILE }
            ?.mapNotNull { file ->
                runCatching {
                    val obj: JsonObject = Json.parseToJsonElement(file.readText(Charsets.UTF_8)).jsonObject
                    val ride = Ride.fromJson(obj)
                    WatchRideSummary(
                        id = ride.id,
                        name = ride.name,
                        createdAt = ride.createdAt,
                        distanceKm = ride.stats.distanceKm,
                        durationS = ride.stats.durationS ?: 0,
                        ascentM = ride.stats.ascentM.roundToInt(),
                        avgSpeedKmh = ride.stats.avgSpeedKmh ?: 0.0,
                        avgHrBpm = ride.stats.avgHrBpm,
                        maxHrBpm = ride.stats.maxHrBpm,
                        pointCount = ride.points.size,
                        synced = ride.id in syncedIds,
                    )
                }.getOrNull()
            }
            ?.sortedByDescending { it.createdAt }
            ?: emptyList()
    }

    private fun bereinigeAlteGesyncteTouren(syncedIds: MutableSet<String>): List<WatchRideSummary> {
        val alle = ladeAlleZusammenfassungen(syncedIds)
        if (alle.size <= MAX_STORED_RIDES) return alle
        val ueberhang = alle.size - MAX_STORED_RIDES
        val loeschbar = alle
            .filter { it.synced }
            .sortedBy { it.createdAt }
            .take(ueberhang)
        for (alt in loeschbar) {
            runCatching { rideFile(alt.id).delete() }
            syncedIds.remove(alt.id)
        }
        if (loeschbar.isNotEmpty()) {
            speichereSyncedIds(syncedIds)
            val entfernt = loeschbar.mapTo(HashSet()) { it.id }
            return alle.filterNot { it.id in entfernt }
        }
        return alle
    }

    companion object {
        private const val SYNC_META_FILE = "synced-ids.json"
        private const val MAX_STORED_RIDES = 50
        private const val MIN_STANDALONE_DURATION_S = 10
        private const val MIN_STANDALONE_DISTANCE_KM = 0.05

        @Volatile
        private var shared: WearRideStore? = null

        fun instance(context: Context): WearRideStore =
            shared ?: synchronized(this) {
                shared ?: WearRideStore(File(context.applicationContext.filesDir, "standalone_rides"))
                    .also { shared = it }
            }

        /**
         * Baut aus den lokal gesammelten Trackpunkten und Health-Services-Messwerten
         * eine vollstaendige [Ride], oder `null`, wenn die Fahrt zu kurz/leer war.
         *
         * Zeiten wie am Telefon (`computeStats` + `ohnePausenzeit`): Die Dauer
         * ist die pausenfreie [laufzeitMs] — die Spanne vom ersten zum letzten
         * Punkt enthielte die Pausen und gilt nur, wenn keine Laufzeit bekannt
         * ist. Fahrzeit und Schnitt beziehen sich auf die Zeit in Bewegung;
         * ohne sie zaehlt die Dauer.
         */
        fun baueStandaloneRide(
            startMs: Long,
            laufzeitMs: Long,
            healthDistanzKm: Double,
            points: List<TrackPoint>,
            avgHrFallback: Int?,
            maxHrFallback: Int?,
            namePrefix: String,
        ): Ride? {
            val dauerS = (laufzeitMs / 1_000L).toInt().coerceAtLeast(0)
            val berechnet = if (points.size >= 2) computeStats(points) else null
            val distanzKm = maxOf(berechnet?.distanceKm ?: 0.0, healthDistanzKm.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0)

            val lohntSich = points.size >= 2 ||
                dauerS >= MIN_STANDALONE_DURATION_S ||
                distanzKm >= MIN_STANDALONE_DISTANCE_KM
            if (!lohntSich) return null

            val finaleDauerS = if (dauerS > 0) dauerS else berechnet?.durationS ?: 0
            // Ungekappt fuer den Schnitt: Wer sein Rad in der Pause bewegt, hat
            // diese Strecke auch in der Distanz.
            val bewegtS = berechnet?.movingTimeS?.takeIf { it > 0 } ?: finaleDauerS
            val movingS = (berechnet?.movingTimeS ?: finaleDauerS).coerceAtMost(finaleDauerS)
            val avgSpeedKmh = if (bewegtS > 0 && distanzKm > 0.0) {
                ((distanzKm / (bewegtS / 3600.0)) * 10.0).roundToInt() / 10.0
            } else {
                berechnet?.avgSpeedKmh ?: 0.0
            }

            val stats = RideStats(
                distanceKm = (distanzKm * 100.0).roundToInt() / 100.0,
                ascentM = berechnet?.ascentM ?: 0.0,
                descentM = berechnet?.descentM ?: 0.0,
                durationS = finaleDauerS,
                movingTimeS = movingS,
                avgSpeedKmh = avgSpeedKmh,
                avgHrBpm = berechnet?.avgHrBpm ?: avgHrFallback,
                maxHrBpm = berechnet?.maxHrBpm ?: maxHrFallback,
            )

            val datum = SimpleDateFormat("dd.MM. HH:mm", Locale.getDefault()).format(Date(startMs))
            return Ride(
                id = "$UHR_TOUR_PREFIX$startMs",
                name = "$namePrefix · $datum",
                createdAt = startMs,
                stats = stats,
                points = points,
                updatedAt = System.currentTimeMillis(),
            )
        }
    }
}
