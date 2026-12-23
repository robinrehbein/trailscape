package de.trailscape.app.ui

import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import de.trailscape.app.data.RideStorage
import de.trailscape.app.data.TombstoneStore
import de.trailscape.app.testing.TestLocales
import de.trailscape.core.HealthActivityKind
import de.trailscape.core.HealthAvailability
import de.trailscape.core.HealthGateway
import de.trailscape.core.HealthHeartRateSample
import de.trailscape.core.HealthNumericSample
import de.trailscape.core.HealthRoutePoint
import de.trailscape.core.HealthSleepSession
import de.trailscape.core.HealthSyncService
import de.trailscape.core.HealthWorkout
import de.trailscape.core.Ride
import de.trailscape.core.RideStats
import de.trailscape.core.TrackPoint
import de.trailscape.core.i18n.CoreTextsDe
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.io.path.createTempDirectory
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Mit welchem `updatedAt` Touren aus Health Connect gespeichert werden. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = TestLocales.DE, application = ScreenshotApplication::class)
class HealthImportStampTest {
    private val dir: File = createTempDirectory("health-stamp").toFile()
    private val storage = RideStorage(dir)
    private val viewModels = ViewModelStore()

    @After
    fun cleanup() {
        viewModels.clear()
        dir.deleteRecursively()
    }

    private class Gateway(private val workouts: List<HealthWorkout>) : HealthGateway {
        override fun availability() = HealthAvailability.VERFUEGBAR
        override fun hasPermissions() = true
        override fun requestPermissions() = true
        override fun readWorkouts(from: LocalDateTime, to: LocalDateTime) =
            workouts.filter { !it.start.isBefore(from) && it.start.isBefore(to) }
        override fun readRoutes(from: LocalDateTime, to: LocalDateTime): Map<String, List<HealthRoutePoint>> = emptyMap()
        override fun readHeartRate(from: LocalDateTime, to: LocalDateTime) =
            (0L..59L).map { HealthHeartRateSample(from.plusMinutes(it), 140.0) }
        override fun readRestingHeartRate(from: LocalDateTime, to: LocalDateTime) = emptyList<HealthNumericSample>()
        override fun readSleepSessions(from: LocalDateTime, to: LocalDateTime) = emptyList<HealthSleepSession>()
        override fun readVo2Max(from: LocalDateTime, to: LocalDateTime) = emptyList<HealthNumericSample>()
        override fun readHrv(from: LocalDateTime, to: LocalDateTime) = emptyList<HealthNumericSample>()
    }

    private fun ms(at: LocalDateTime) = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun <T> await(block: suspend () -> T): T {
        val deferred = CoroutineScope(Dispatchers.Main).async { block() }
        val deadline = System.currentTimeMillis() + 10_000
        while (!deferred.isCompleted) {
            check(System.currentTimeMillis() < deadline) { "Zeitueberschreitung" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        @Suppress("OPT_IN_USAGE")
        return deferred.getCompleted()
    }

    @Test
    fun `neue Touren tragen den Fahrtbeginn, mit Puls angereicherte das Jetzt`() {
        val newStart = LocalDateTime.now().minusDays(3).withNano(0)
        val oldStart = LocalDateTime.now().minusDays(5).withNano(0)
        fun workout(id: String, start: LocalDateTime) =
            HealthWorkout(id, start, start.plusHours(1), HealthActivityKind.RADFAHREN, distanceM = 20_000.0)
        storage.saveRide(
            Ride(
                id = "aufgezeichnet",
                name = "Aufgezeichnet",
                createdAt = ms(oldStart),
                points = (0L..59L).map { TrackPoint(lat = 47.0 + it / 1000.0, lon = 11.0, time = ms(oldStart.plusMinutes(it))) },
                stats = RideStats(distanceKm = 20.0, durationS = 3_600, movingTimeS = 3_600, ascentM = 0.0, descentM = 0.0),
            ),
        )
        val before = System.currentTimeMillis()
        val health = HealthSyncService(
            gateway = Gateway(listOf(workout("neu", newStart), workout("uhr", oldStart))),
            texts = { CoreTextsDe },
        )
        val factory = viewModelFactory {
            initializer { AppViewModel(rideStorage = storage, tombstoneStore = TombstoneStore(dir), healthSync = health) }
        }
        val vm = ViewModelProvider(viewModels, factory)[AppViewModel::class.java]
        await { vm.rides.first { it.size == 1 } }
        // Der Start-Sync des ViewModels kann schneller gewesen sein; danach liegt beides sicher vor.
        await { vm.syncHealthNow() }

        val imported = assertNotNull(storage.loadRide("hc-neu"))
        assertEquals(ms(newStart), imported.createdAt)
        assertEquals(imported.createdAt, imported.updatedAt)
        val merged = assertNotNull(storage.loadRide("aufgezeichnet"))
        assertEquals(140, merged.stats.avgHrBpm)
        assertTrue(merged.updatedAt >= before)
    }
}
