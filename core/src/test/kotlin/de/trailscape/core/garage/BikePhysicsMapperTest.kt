package de.trailscape.core.garage

import de.trailscape.core.KeyValueStore
import de.trailscape.core.TrainingProfile
import de.trailscape.core.indoor.MIN_EFFECTIVE_CRR
import de.trailscape.core.indoor.RideFeel
import de.trailscape.core.indoor.RiderSetup
import de.trailscape.core.indoor.SurfaceKind
import de.trailscape.core.indoor.SurfaceSection
import de.trailscape.core.indoor.riderSetupFrom
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BikePhysicsMapperTest {

    private class MemoryStore : KeyValueStore {
        val map = HashMap<String, String>()
        override fun getString(key: String) = map[key]
        override fun setString(key: String, value: String) {
            map[key] = value
        }
        override fun remove(key: String) {
            map.remove(key)
        }
    }

    @Test
    fun `cdaForAeroRating sinkt streng monoton von 1 bis 5`() {
        val cdas = (1..5).map { BikePhysicsMapper.cdaForAeroRating(it) }
        for (i in 0 until cdas.lastIndex) {
            assertTrue(cdas[i] > cdas[i + 1], "CdA muss mit hoeherem Aero-Rating sinken: $cdas")
        }
        // Grenzen werden geklemmt.
        assertEquals(cdas.first(), BikePhysicsMapper.cdaForAeroRating(0))
        assertEquals(cdas.last(), BikePhysicsMapper.cdaForAeroRating(99))
    }

    @Test
    fun `crrForSurface bevorzugt Rennrad auf Asphalt und senkt Schotter-Aufschlag bei hohem Gravel-Rating`() {
        // Auf glattem Asphalt rollen schmale Rennradreifen am leichtesten.
        val roadAsphalt = BikePhysicsMapper.crrForSurface(gravelRating = 1, surface = SurfaceKind.ASPHALT)
        val gravelAsphalt = BikePhysicsMapper.crrForSurface(gravelRating = 4, surface = SurfaceKind.ASPHALT)
        val trailAsphalt = BikePhysicsMapper.crrForSurface(gravelRating = 5, surface = SurfaceKind.ASPHALT)
        assertTrue(roadAsphalt < gravelAsphalt && gravelAsphalt < trailAsphalt)

        // Auf Schotter und Waldboden faellt das Rennrad deutlich ab, waehrend Gravel/Trail glaenzen.
        for (rough in listOf(SurfaceKind.GRAVEL, SurfaceKind.DIRT, SurfaceKind.GRASS, SurfaceKind.SAND)) {
            val roadRough = BikePhysicsMapper.crrForSurface(gravelRating = 1, surface = rough)
            val gravelRough = BikePhysicsMapper.crrForSurface(gravelRating = 4, surface = rough)
            val trailRough = BikePhysicsMapper.crrForSurface(gravelRating = 5, surface = rough)
            assertTrue(roadRough > gravelRough * 1.5, "$rough: road=$roadRough vs gravel=$gravelRough")
            assertTrue(trailRough < gravelRough, "$rough: trail=$trailRough vs gravel=$gravelRough")
        }
    }

    @Test
    fun `crrForSurface beruecksichtigt surfaceStrength und klemmt an MIN_EFFECTIVE_CRR`() {
        val mixed = BikePhysicsMapper.crrForSurface(1, SurfaceKind.UNKNOWN, surfaceStrength = 1.0)
        assertEquals(mixed, BikePhysicsMapper.crrForSurface(1, SurfaceKind.ASPHALT, surfaceStrength = 0.0), 1e-12)
        assertEquals(mixed, BikePhysicsMapper.crrForSurface(1, SurfaceKind.GRAVEL, surfaceStrength = 0.0), 1e-12)

        val strongAsphalt = BikePhysicsMapper.crrForSurface(1, SurfaceKind.ASPHALT, surfaceStrength = RideFeel.SURFACE_MAX)
        assertTrue(strongAsphalt >= MIN_EFFECTIVE_CRR)

        val strongGravel = BikePhysicsMapper.crrForSurface(4, SurfaceKind.GRAVEL, surfaceStrength = RideFeel.SURFACE_MAX)
        val normalGravel = BikePhysicsMapper.crrForSurface(4, SurfaceKind.GRAVEL, surfaceStrength = 1.0)
        assertTrue(strongGravel > normalGravel)
    }

    @Test
    fun `applyTo im realistischen Modus uebernimmt Radmasse, CdA, Belags-Crr und gravelRating`() {
        val base = riderSetupFrom(TrainingProfile(ageYears = 35, weightKg = 74.0))
        val impulso = GarageCatalog.findBike(GarageCatalog.BIANCHI_IMPULSO_PRO_ID)!!
        val impulsoAvatar = GarageCatalog.applyBike(RiderAvatar.DEFAULT, impulso)

        val mapped = BikePhysicsMapper.applyTo(
            base = base,
            avatar = impulsoAvatar,
            surface = SurfaceKind.GRAVEL,
            realisticBikePhysics = true,
        )

        assertEquals(74.0, mapped.riderMassKg, 1e-9)
        assertEquals(8.1, mapped.bikeMassKg, 1e-9)
        assertEquals(BikePhysicsMapper.cdaForAeroRating(3), mapped.cdaM2, 1e-9)
        assertEquals(BikePhysicsMapper.crrForSurface(4, SurfaceKind.GRAVEL), mapped.profileCrr, 1e-9)
        assertEquals(4, mapped.gravelRating)
        assertEquals(base.ftpW, mapped.ftpW, 1e-9)
    }

    @Test
    fun `applyTo im gleichgesetzten Modus liefert unveraenderte Baseline fuer alle Raeder`() {
        val base = riderSetupFrom(TrainingProfile(ageYears = 35, weightKg = 74.0))
        val oltre = GarageCatalog.applyBike(RiderAvatar.DEFAULT, GarageCatalog.findBike("bianchi_oltre_rc_celeste")!!)
        val stigmata = GarageCatalog.applyBike(RiderAvatar.DEFAULT, GarageCatalog.findBike("santa_cruz_stigmata")!!)

        val equalizedOltre = BikePhysicsMapper.applyTo(base, oltre, SurfaceKind.ASPHALT, realisticBikePhysics = false)
        val equalizedStigmata = BikePhysicsMapper.applyTo(base, stigmata, SurfaceKind.GRAVEL, realisticBikePhysics = false)

        assertEquals(base, equalizedOltre)
        assertEquals(base, equalizedStigmata)
        assertNull(equalizedOltre.gravelRating)

        // Auch wenn base bereits ein gravelRating trug, setzt der gleichgesetzte Modus es zurueck.
        val withRating = base.copy(gravelRating = 5)
        assertEquals(base, BikePhysicsMapper.applyTo(withRating, stigmata, SurfaceKind.GRAVEL, realisticBikePhysics = false))
    }

    @Test
    fun `recommendBike liefert passendes Rad samt Grund fuer Schotter, Anstieg und Flachland`() {
        val gravel = BikePhysicsMapper.recommendBike(gravelRatio = 0.45, avgGradePct = 1.5)
        assertEquals(GarageCatalog.BIANCHI_IMPULSO_PRO_ID, gravel.bike.id)
        assertEquals(BikeRecommendationReason.GRAVEL, gravel.reason)

        val climb = BikePhysicsMapper.recommendBike(gravelRatio = 0.05, avgGradePct = 8.2)
        assertEquals("specialized_sworks_tarmac_sl8", climb.bike.id)
        assertEquals(BikeRecommendationReason.CLIMB, climb.reason)

        val aero = BikePhysicsMapper.recommendBike(gravelRatio = 0.10, avgGradePct = 1.2)
        assertEquals("bianchi_oltre_rc_celeste", aero.bike.id)
        assertEquals(BikeRecommendationReason.AERO, aero.reason)

        // Kaputte Werte werfen nie.
        val sanitized = BikePhysicsMapper.recommendBike(gravelRatio = Double.NaN, avgGradePct = -3.0)
        assertEquals(BikeRecommendationReason.AERO, sanitized.reason)
        assertEquals(0.0, sanitized.gravelRatio)
        assertEquals(0.0, sanitized.avgGradePct)
    }

    @Test
    fun `gravelRatioOf berechnet unbefestigten Anteil aus Abschnitten und Katalog-Map`() {
        val sections = listOf(
            SurfaceSection(0.0, 500.0, SurfaceKind.ASPHALT),
            SurfaceSection(500.0, 700.0, SurfaceKind.COBBLESTONE), // befestigt
            SurfaceSection(700.0, 1000.0, SurfaceKind.COMPACTED), // unbefestigt
            SurfaceSection(1000.0, 2000.0, SurfaceKind.GRAVEL), // unbefestigt
        )
        assertEquals(1300.0 / 2000.0, BikePhysicsMapper.gravelRatioOf(sections, 2000.0), 1e-9)
        assertEquals(0.0, BikePhysicsMapper.gravelRatioOf(emptyList(), 2000.0), 1e-9)
        assertEquals(0.0, BikePhysicsMapper.gravelRatioOf(sections, 0.0), 1e-9)

        val catalogMap = mapOf(
            SurfaceKind.ASPHALT to 0.214,
            SurfaceKind.COMPACTED to 0.598,
            SurfaceKind.GRAVEL to 0.188,
        )
        assertEquals(0.786, BikePhysicsMapper.gravelRatioOf(catalogMap), 1e-9)
    }

    @Test
    fun `BikePhysicsPrefs startet bei true und merkt Umschalten dauerhaft`() {
        val store = MemoryStore()
        assertTrue(BikePhysicsPrefs.read(store))

        BikePhysicsPrefs.write(store, false)
        assertEquals(false, BikePhysicsPrefs.read(store))
        assertEquals("false", store.getString(BikePhysicsPrefs.KEY))

        BikePhysicsPrefs.write(store, true)
        assertTrue(BikePhysicsPrefs.read(store))

        store.setString(BikePhysicsPrefs.KEY, "ungueltig")
        assertTrue(BikePhysicsPrefs.read(store))
    }
}
