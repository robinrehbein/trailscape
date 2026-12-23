package de.trailscape.app.ui

import android.content.Context
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import de.trailscape.app.data.GameMetaStore
import de.trailscape.app.data.GearAndNotesStore
import de.trailscape.app.data.RideStorage
import de.trailscape.app.data.TombstoneStore
import de.trailscape.app.testing.TestLocales
import de.trailscape.core.BackupExtras
import de.trailscape.core.BikeGear
import de.trailscape.core.BikeType
import de.trailscape.core.GameQuestsAndShop
import de.trailscape.core.Ride
import de.trailscape.core.RideMeta
import de.trailscape.core.RideStats
import de.trailscape.core.buildBackupJson
import de.trailscape.core.i18n.CoreTextsDe
import de.trailscape.core.parseBackupJson
import java.io.File
import kotlin.io.path.createTempDirectory
import org.junit.After
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Backup einspielen und Archiv speichern am echten [AppViewModel]. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = TestLocales.DE, application = ScreenshotApplication::class)
class BackupRestoreViewModelTest {

    private val dir: File = createTempDirectory("restore-vm").toFile()
    private val storage = RideStorage(dir)
    private val tombstones = TombstoneStore(dir)
    private val viewModels = ViewModelStore()

    @After
    fun cleanup() {
        // Beendet auch die Hintergrundarbeit des ViewModels, sonst liefe sie in fremde Tests hinein.
        viewModels.clear()
        dir.deleteRecursively()
    }

    private fun ride(id: String) = Ride(
        id = id,
        name = id,
        createdAt = 1_000L,
        updatedAt = 2_000L,
        stats = RideStats(distanceKm = 1.0, ascentM = 0.0, descentM = 0.0),
    )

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

    private fun viewModel(): AppViewModel {
        val factory = viewModelFactory { initializer { AppViewModel(rideStorage = storage, tombstoneStore = tombstones) } }
        return ViewModelProvider(viewModels, factory)[AppViewModel::class.java]
    }

    @Test
    fun `eine gerade geloeschte Tour kommt aus dem Backup zurueck`() {
        storage.saveRides(listOf(ride("a"), ride("b")))
        val vm = viewModel()
        await { vm.rides.first { it.size == 2 } }

        vm.deleteRideWithUndo("a")
        val text = buildBackupJson(listOf(ride("a"), ride("b")), null)
        val result = await { vm.restoreBackupRides { text.byteInputStream() } }

        assertEquals(setOf("a"), result.savedIds)
        assertEquals(1, result.alreadyPresent)
        assertEquals(setOf("a", "b"), vm.rides.value.map { it.id }.toSet())
        assertTrue(assertNotNull(storage.loadRide("a")).updatedAt > 2_000L)
        assertEquals(2_000L, storage.loadRide("b")?.updatedAt)
    }

    @Test
    fun `scheitert das Speichern, meldet addRides den echten Stand statt abzustuerzen`() {
        File(dir, "b.json.tmp").mkdirs()
        val vm = viewModel()
        val result = await { vm.addRides(listOf(ride("a"), ride("b"), ride("c"))) }

        assertEquals(1, result.saved)
        assertNotNull(result.error)
        assertEquals(listOf("a"), vm.rides.value.map { it.id })
        // Ein echter Neuimport gilt weiterhin als Bearbeitung von jetzt.
        assertTrue(assertNotNull(storage.loadRide("a")).updatedAt > 2_000L)
    }

    @Test
    fun `der Spielstand geht ins Backup und zaehlt auch bei zweimal Einspielen nur einmal`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val game = GameMetaStore(context)
        val jersey = GameQuestsAndShop.shopCatalog.first { it.id == "kit_neon_pro" }
        game.addReward(xp = 9_000, drops = 5_000)
        assertTrue(game.buyOrEquip(jersey, lifetimeAscentM = 0.0))
        val before = game.load()
        val vm = viewModel()
        val text = StringBuilder().also { out -> await { vm.writeBackup(out) } }.toString()

        // Neues Geraet: leerer Speicher, dann schon ein wenig gefahren.
        context.getSharedPreferences("trailscape.indoor.progression", Context.MODE_PRIVATE).edit().clear().commit()
        game.addReward(xp = 100, drops = 50)
        val extras = parseBackupJson(text, CoreTextsDe).extras
        assertEquals(before, extras.game)
        repeat(2) {
            await { vm.restoreBackupExtras(extras) }
            assertEquals(9_100, game.loadProgression().totalXp)
            assertEquals(5_050 - jersey.priceDrops, game.loadProgression().totalDrops)
            assertEquals(setOf(jersey.id), game.ownedItemIds())
        }
        // Ein Backup ohne Spielstand laesst ihn in Ruhe.
        val now = game.load()
        await { vm.restoreBackupExtras(BackupExtras()) }
        assertEquals(now, game.load())
    }

    @Test
    fun `Notizen und Raeder gehen ins Backup und ergaenzen beim Import nur Fehlendes`() {
        val gear = GearAndNotesStore(ApplicationProvider.getApplicationContext<Context>())
        val bike = BikeGear(id = "rad", name = "Alt", type = BikeType.ROAD)
        storage.saveRides(listOf(ride("a"), ride("b")))
        gear.saveBikes(listOf(bike))
        gear.saveRideMeta("a", RideMeta(rpe = 6, notes = "Gegenwind", bikeId = "rad"))
        gear.saveRideMeta("weg", RideMeta(notes = "Rest einer geloeschten Tour"))
        val vm = viewModel()

        val text = StringBuilder().also { out -> await { vm.writeBackup(out) } }.toString()
        val extras = parseBackupJson(text, CoreTextsDe).extras
        assertEquals(listOf(bike), extras.bikes)
        assertEquals(setOf("a"), extras.rideMeta.keys)

        await { vm.rides.first { it.size == 2 } }
        gear.saveBikes(listOf(bike.copy(name = "Neu")))
        gear.saveRideMeta("a", RideMeta(notes = "Rueckenwind"))
        val backup = BackupExtras(
            bikes = extras.bikes + bike.copy(id = "zweites"),
            rideMeta = extras.rideMeta + ("b" to RideMeta(rpe = 3, bikeId = "unbekannt")) + ("fehlt" to RideMeta(rpe = 1)),
        )
        await { vm.restoreBackupExtras(backup) }

        assertEquals(listOf("Neu", "Alt"), gear.loadBikes().map { it.name })
        assertEquals(RideMeta(rpe = 6, notes = "Rueckenwind", bikeId = "rad"), gear.loadRideMeta("a"))
        assertEquals(RideMeta(rpe = 3), gear.loadRideMeta("b"))
        assertNull(gear.loadRideMeta("fehlt").rpe)
    }
}
