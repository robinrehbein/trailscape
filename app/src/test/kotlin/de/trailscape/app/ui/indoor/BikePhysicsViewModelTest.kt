package de.trailscape.app.ui.indoor

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import de.trailscape.app.data.RideStorage
import de.trailscape.app.indoor.testing.FakeClock
import de.trailscape.app.indoor.testing.FakeIndoorParts
import de.trailscape.app.indoor.world.WorldLibrary
import de.trailscape.app.testing.MemoryKeyValueStore
import de.trailscape.app.testing.TestLocales
import de.trailscape.core.TrainingProfile
import de.trailscape.core.garage.BikePhysicsMapper
import de.trailscape.core.garage.BikePhysicsPrefs
import de.trailscape.core.garage.BikeRecommendationReason
import de.trailscape.core.garage.GarageCatalog
import de.trailscape.core.garage.RiderAvatar
import de.trailscape.core.garage.RiderAvatarStore
import de.trailscape.core.garage.WheelStyle
import de.trailscape.core.i18n.AppLanguage
import de.trailscape.core.i18n.CoreTextsDe
import de.trailscape.core.indoor.SurfaceKind
import de.trailscape.core.indoor.catalog.CatalogRideKind
import de.trailscape.core.indoor.catalog.CatalogText
import de.trailscape.core.indoor.createIndoorSession
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = TestLocales.DE)
class BikePhysicsViewModelTest {

    private val tmp: File = createTempDirectory("bike-physics-vm").toFile()
    private val rideStorage = RideStorage(File(tmp, "rides"))
    private val worlds = WorldLibrary(File(tmp, "files/indoor/worlds"), File(tmp, "cache/indoor/geo"))
    private val clock = FakeClock()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val viewModels = mutableListOf<IndoorViewModel>()

    @After
    fun cleanup() {
        viewModels.forEach { it.release() }
        scope.cancel()
        tmp.deleteRecursively()
    }

    private fun viewModel(
        parts: FakeIndoorParts = FakeIndoorParts(sessionFactory = { createIndoorSession(it) }),
        store: MemoryKeyValueStore = MemoryKeyValueStore(),
    ) = IndoorViewModel(
        parts = parts,
        rideStorage = rideStorage,
        worlds = worlds,
        store = store,
        texts = ContextIndoorTexts(
            context = { ApplicationProvider.getApplicationContext<Application>() },
            language = { AppLanguage.DE },
        ),
        profile = { TrainingProfile(ageYears = 35, weightKg = 75.0, eftpOverrideW = 260.0) },
        plan = { null },
        coreTexts = { CoreTextsDe },
        io = Dispatchers.Unconfined,
        clock = clock,
        wallClock = { 1_765_000_000_000L },
        runtimeDispatcher = Dispatchers.Unconfined,
        autoLoop = false,
        scope = scope,
    ).also { viewModels += it }

    private fun IndoorViewModel.rideSeconds(seconds: Int) {
        val runtime = assertNotNull(activeRuntime)
        releaseStart()
        repeat(seconds * 10) {
            clock.advance(100)
            runtime.tickOnce()
        }
    }

    @Test
    fun `aktives Garage-Rad und Laufradsatz wirken beim Start auf RiderSetup und Testwelt-Tempo`() {
        // 1. Bianchi Impulso Pro (Gravel)
        val storeImpulso = MemoryKeyValueStore()
        val impulso = GarageCatalog.findBike(GarageCatalog.BIANCHI_IMPULSO_PRO_ID)!!
        RiderAvatarStore(storeImpulso).save(GarageCatalog.applyBike(RiderAvatar.DEFAULT, impulso))

        val partsImpulso = FakeIndoorParts(sessionFactory = { createIndoorSession(it) })
        val vmImpulso = viewModel(partsImpulso, storeImpulso)
        vmImpulso.setDemoTrainer(true)
        vmImpulso.continueFromPair()
        vmImpulso.selectRoute(IndoorRouteOption.TestWorld)
        vmImpulso.continueFromRoute()

        val cfgImpulso = partsImpulso.sessionConfigs.single()
        assertEquals(8.1, cfgImpulso.rider.bikeMassKg, 1e-6)
        assertEquals(4, cfgImpulso.rider.gravelRating)
        assertEquals(BikePhysicsMapper.cdaForAeroRating(3), cfgImpulso.rider.cdaM2, 1e-6)

        // 2. Bianchi Oltre RC (Aero-Rennrad) mit geringer Gravel-Eignung
        val storeOltre = MemoryKeyValueStore()
        val oltre = GarageCatalog.findBike("bianchi_oltre_rc_celeste")!!
        RiderAvatarStore(storeOltre).save(GarageCatalog.applyBike(RiderAvatar.DEFAULT, oltre))

        val partsOltre = FakeIndoorParts(sessionFactory = { createIndoorSession(it) })
        val vmOltre = viewModel(partsOltre, storeOltre)
        vmOltre.setDemoTrainer(true)
        vmOltre.continueFromPair()
        vmOltre.selectRoute(IndoorRouteOption.TestWorld)
        vmOltre.continueFromRoute()

        val cfgOltre = partsOltre.sessionConfigs.single()
        assertEquals(6.9, cfgOltre.rider.bikeMassKg, 1e-6)
        assertEquals(1, cfgOltre.rider.gravelRating)
        assertEquals(BikePhysicsMapper.cdaForAeroRating(5), cfgOltre.rider.cdaM2, 1e-6)

        // Beide fahren 120 s auf dem Startabschnitt der Testwelt (erster Kilometer Asphalt);
        // das Aero-Rennrad legt durch niedrigere CdA/Crr spuerbar mehr Strecke zurueck.
        vmImpulso.rideSeconds(120)
        vmOltre.rideSeconds(120)
        val distImpulso = assertNotNull(vmImpulso.ride.value?.session).distM
        val distOltre = assertNotNull(vmOltre.ride.value?.session).distM
        assertTrue(distImpulso > 0.0 && distOltre > 0.0)
        assertTrue(distOltre > distImpulso + 20.0, "Oltre ($distOltre) > Impulso ($distImpulso) auf Asphalt-Start")
    }

    @Test
    fun `realisticBikePhysics Schalter wird gespeichert und schaltet auf Baseline um`() {
        val store = MemoryKeyValueStore()
        val impulso = GarageCatalog.findBike(GarageCatalog.BIANCHI_IMPULSO_PRO_ID)!!
        RiderAvatarStore(store).save(
            GarageCatalog.applyWheelStyle(
                GarageCatalog.applyBike(RiderAvatar.DEFAULT, impulso),
                WheelStyle.TRAIL_KNOBBY,
            ),
        )

        val parts = FakeIndoorParts(sessionFactory = { createIndoorSession(it) })
        val vm = viewModel(parts, store)
        assertTrue(vm.pair.value.realisticBikePhysics)

        vm.setRealisticBikePhysics(false)
        assertFalse(vm.pair.value.realisticBikePhysics)
        assertFalse(BikePhysicsPrefs.read(store))

        // Neuer ViewModel-Durchlauf liest den gespeicherten Zustand.
        val vm2 = viewModel(parts, store)
        assertFalse(vm2.pair.value.realisticBikePhysics)

        vm2.setDemoTrainer(true)
        vm2.continueFromPair()
        vm2.selectRoute(IndoorRouteOption.TestWorld)
        vm2.continueFromRoute()

        val cfg = parts.sessionConfigs.single()
        // Equalized Baseline aus TrainingProfile (setupMassKg = 12.0, cda = 0.38, gravelRating = null)
        assertEquals(12.0, cfg.rider.bikeMassKg, 1e-6)
        assertEquals(0.38, cfg.rider.cdaM2, 1e-6)
        assertEquals(0.008, cfg.rider.profileCrr, 1e-6)
        assertNull(cfg.rider.gravelRating)
    }

    @Test
    fun `equipRecommendedBike speichert neues Rad sofort und refreshGaragePreferences uebernimmt externe Aenderungen`() {
        val store = MemoryKeyValueStore()
        val vm = viewModel(store = store)
        assertEquals(RiderAvatar.DEFAULT_BIKE_MODEL_ID, vm.avatar.value.bikeModelId)

        val impulso = GarageCatalog.findBike(GarageCatalog.BIANCHI_IMPULSO_PRO_ID)!!
        vm.equipRecommendedBike(impulso)

        assertEquals(GarageCatalog.BIANCHI_IMPULSO_PRO_ID, vm.avatar.value.bikeModelId)
        assertEquals(WheelStyle.GRAVEL_TANWALL, vm.avatar.value.wheelStyle)
        assertEquals(GarageCatalog.BIANCHI_IMPULSO_PRO_ID, RiderAvatarStore(store).load().bikeModelId)

        // Externe Aenderung (wie aus GarageDestination) + refreshGaragePreferences
        val tarmac = GarageCatalog.findBike("specialized_sworks_tarmac_sl8")!!
        RiderAvatarStore(store).save(GarageCatalog.applyBike(vm.avatar.value, tarmac))
        BikePhysicsPrefs.write(store, false)

        vm.refreshGaragePreferences()

        assertEquals("specialized_sworks_tarmac_sl8", vm.avatar.value.bikeModelId)
        assertFalse(vm.pair.value.realisticBikePhysics)
    }

    @Test
    fun `routeBikeRecommendation berechnet Empfehlung aus Belag und Steigung und verschwindet wenn ausgeruestet`() {
        val catalog = IndoorCatalogUi(
            items = listOf(
                catalogItem("alpe-dhuez", CatalogRideKind.ROAD, 15.1, 1253.0, listOf(SurfaceKind.ASPHALT to 1.0)),
                catalogItem("monte-sante-marie", CatalogRideKind.GRAVEL, 12.0, 284.0, listOf(SurfaceKind.COMPACTED to 0.85, SurfaceKind.GRAVEL to 0.15)),
                catalogItem("balkantrasse", CatalogRideKind.ROAD, 7.7, 29.0, listOf(SurfaceKind.ASPHALT to 0.99, SurfaceKind.DIRT to 0.01)),
            ),
        )

        // Testwelt -> Gravel-Spezialist
        val testWorldRec = routeBikeRecommendation(
            option = IndoorRouteOption.TestWorld,
            catalog = catalog,
            equippedBikeId = RiderAvatar.DEFAULT_BIKE_MODEL_ID,
        )
        assertNotNull(testWorldRec)
        assertEquals(GarageCatalog.BIANCHI_IMPULSO_PRO_ID, testWorldRec.bike.id)
        assertEquals(BikeRecommendationReason.GRAVEL, testWorldRec.reason)

        // Sobald Impulso Pro ausgeruestet ist -> keine Empfehlung mehr
        assertNull(
            routeBikeRecommendation(
                option = IndoorRouteOption.TestWorld,
                catalog = catalog,
                equippedBikeId = GarageCatalog.BIANCHI_IMPULSO_PRO_ID,
            ),
        )

        // Alpe d'Huez -> Kletter-Leichtgewicht (Tarmac SL8)
        val alpeRec = routeBikeRecommendation(
            option = IndoorRouteOption.Catalog("alpe-dhuez", "Alpe d'Huez", 15.1, 1253.0),
            catalog = catalog,
            equippedBikeId = GarageCatalog.BIANCHI_IMPULSO_PRO_ID,
        )
        assertNotNull(alpeRec)
        assertEquals("specialized_sworks_tarmac_sl8", alpeRec.bike.id)
        assertEquals(BikeRecommendationReason.CLIMB, alpeRec.reason)

        // Balkantrasse -> Aero-Vorteil (Oltre RC)
        val balkanRec = routeBikeRecommendation(
            option = IndoorRouteOption.Catalog("balkantrasse", "Balkantrasse", 7.7, 29.0),
            catalog = catalog,
            equippedBikeId = "specialized_sworks_tarmac_sl8",
        )
        assertNotNull(balkanRec)
        assertEquals("bianchi_oltre_rc_celeste", balkanRec.bike.id)
        assertEquals(BikeRecommendationReason.AERO, balkanRec.reason)

        // Monte Sante Marie -> Gravel-Spezialist
        val gravelRec = routeBikeRecommendation(
            option = IndoorRouteOption.Catalog("monte-sante-marie", "Monte Sante Marie", 12.0, 284.0),
            catalog = catalog,
            equippedBikeId = "bianchi_oltre_rc_celeste",
        )
        assertNotNull(gravelRec)
        assertEquals(GarageCatalog.BIANCHI_IMPULSO_PRO_ID, gravelRec.bike.id)
        assertEquals(BikeRecommendationReason.GRAVEL, gravelRec.reason)
    }

    private fun catalogItem(
        id: String,
        kind: CatalogRideKind,
        km: Double,
        ascentM: Double,
        surfaces: List<Pair<SurfaceKind, Double>>,
    ) = IndoorCatalogItemUi(
        id = id,
        name = CatalogText(id, id),
        region = CatalogText("", ""),
        description = CatalogText("", ""),
        country = "DE",
        kind = kind,
        distanceKm = km,
        ascentM = ascentM,
        surfaces = surfaces,
        packageBytes = 0L,
        aerial = false,
        state = IndoorCatalogState.Ready,
    )
}
