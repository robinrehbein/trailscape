package de.trailscape.core.garage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Tests fuer Performance-Spezifikationen der 8 Katalograeder, Laufrad-/Zubehoer-Modifikatoren
 * in [GarageCatalog.effectiveSpecs] und Streckenempfehlungen via [GarageCatalog.recommendedBikeFor].
 */
class GarageBikeSpecsTest {

    @Test
    fun `alle 8 raeder besitzen authentische gewichte und gueltige 1-bis-5-wertungen`() {
        assertEquals(8, GarageCatalog.bikes.size)

        val expectedWeights = mapOf(
            GarageCatalog.BIANCHI_IMPULSO_PRO_ID to 8.1,
            "bianchi_oltre_rc_celeste" to 6.9,
            "specialized_sworks_tarmac_sl8" to 6.8,
            "canyon_grail_cf_slx" to 8.2,
            "pinarello_dogma_f" to 6.9,
            "cervelo_s5" to 7.2,
            "trek_checkpoint_slr" to 8.4,
            "santa_cruz_stigmata" to 8.7,
        )
        assertEquals(expectedWeights.keys, GarageCatalog.BIKES.map { it.id }.toSet())

        for (bike in GarageCatalog.BIKES) {
            assertEquals(expectedWeights.getValue(bike.id), bike.weightKg, 1e-6, "Weight mismatch for ${bike.id}")
            assertTrue(bike.aeroRating in 1..5, "Invalid aeroRating for ${bike.id}")
            assertTrue(bike.weightRating in 1..5, "Invalid weightRating for ${bike.id}")
            assertTrue(bike.gravelRating in 1..5, "Invalid gravelRating for ${bike.id}")
        }
    }

    @Test
    fun `konstruktor von BikeSpec bleibt ohne spek-parameter abwaertskompatibel`() {
        val legacyBike: BikeModel = GarageCatalog.BikeSpec(
            id = "custom_test_bike",
            brand = "Custom",
            model = "Test",
            edition = "Base",
            discipline = GarageCatalog.BikeDiscipline.ROAD_RACE,
            frameHex = 0x112233,
            frameAccentHex = 0x445566,
            tertiaryHex = 0x778899,
            barTapeHex = 0x222222,
            framePattern = FramePattern.SOLID,
            wheelStyle = WheelStyle.ROAD_35,
        )
        assertTrue(legacyBike.weightKg > 0.0)
        assertTrue(legacyBike.aeroRating in 1..5)
        assertTrue(legacyBike.weightRating in 1..5)
        assertTrue(legacyBike.gravelRating in 1..5)
    }

    @Test
    fun `effectiveSpecs behaelt werksdaten und beruecksichtigt laufradsaetze realistisch`() {
        val impulso = GarageCatalog.findBike(GarageCatalog.BIANCHI_IMPULSO_PRO_ID)!!
        val impulsoAvatar = GarageCatalog.applyBike(RiderAvatar.DEFAULT, impulso)

        val stockSpecs = GarageCatalog.effectiveSpecs(impulsoAvatar)
        assertEquals(8.1, stockSpecs.weightKg, 1e-6)
        assertEquals(impulso.aeroRating, stockSpecs.aeroRating)
        assertEquals(impulso.weightRating, stockSpecs.weightRating)
        assertEquals(impulso.gravelRating, stockSpecs.gravelRating)

        // Wechsel auf 60-mm-Aero-Carbon-Laufradsatz steigert Aero und senkt Gewicht gegenueber Gravel Tanwall
        val aeroSpecs = GarageCatalog.effectiveSpecs(
            GarageCatalog.applyWheelStyle(impulsoAvatar, WheelStyle.AERO_CARBON_60),
        )
        assertTrue(aeroSpecs.aeroRating > stockSpecs.aeroRating)
        assertTrue(aeroSpecs.weightKg < stockSpecs.weightKg)
        assertTrue(aeroSpecs.gravelRating < stockSpecs.gravelRating)

        // Wechsel auf Trail Knobby steigert Gravel auf Maximum und erhoeht das Gewicht
        val knobbySpecs = GarageCatalog.effectiveSpecs(
            GarageCatalog.applyWheelStyle(impulsoAvatar, WheelStyle.TRAIL_KNOBBY),
        )
        assertEquals(5, knobbySpecs.gravelRating)
        assertTrue(knobbySpecs.weightKg > stockSpecs.weightKg)

        // Klassisches Standardrad profitiert von Gravel Tanwall / Trail Knobby bzw. Aero Carbon 60
        val roadDefaultSpecs = GarageCatalog.effectiveSpecs(RiderAvatar.DEFAULT)
        val roadWithAero = GarageCatalog.effectiveSpecs(
            GarageCatalog.applyWheelStyle(RiderAvatar.DEFAULT, WheelStyle.AERO_CARBON_60),
        )
        val roadWithTanwall = GarageCatalog.effectiveSpecs(
            GarageCatalog.applyWheelStyle(RiderAvatar.DEFAULT, WheelStyle.GRAVEL_TANWALL),
        )
        assertTrue(roadWithAero.aeroRating > roadDefaultSpecs.aeroRating)
        assertTrue(roadWithTanwall.gravelRating > roadDefaultSpecs.gravelRating)
    }

    @Test
    fun `effectiveSpecs addiert realistische gramm fuer anbauteile und klemmt wertungen auf 1 bis 5`() {
        val tarmac = GarageCatalog.findBike("specialized_sworks_tarmac_sl8")!!
        val baseAvatar = GarageCatalog.applyBike(RiderAvatar.DEFAULT, tarmac)
        val baseSpecs = GarageCatalog.effectiveSpecs(baseAvatar)

        val withSingleBottle = GarageCatalog.toggleAccessory(baseAvatar, BikeAccessory.DUAL_BOTTLES)
        val singleBottleSpecs = GarageCatalog.effectiveSpecs(withSingleBottle)
        assertTrue(singleBottleSpecs.weightKg > baseSpecs.weightKg)
        assertEquals(
            GarageCatalog.accessorySpecs(BikeAccessory.DUAL_BOTTLES).weightDeltaKg,
            singleBottleSpecs.weightKg - baseSpecs.weightKg,
            0.01,
        )

        val loadedAvatar = baseAvatar.copy(
            accessories = setOf(
                BikeAccessory.FRAME_BAG,
                BikeAccessory.DUAL_BOTTLES,
                BikeAccessory.MUDGUARDS,
                BikeAccessory.AERO_BARS,
            ),
        )
        val loadedSpecs = GarageCatalog.effectiveSpecs(loadedAvatar)
        assertTrue(loadedSpecs.weightKg >= baseSpecs.weightKg + 1.0)
        assertTrue(loadedSpecs.weightRating < baseSpecs.weightRating)
        assertEquals(5, loadedSpecs.aeroRating)

        // Auch Extremkombinationen bleiben strikt im Bereich 1..5
        val maxGravel = GarageCatalog.findBike("santa_cruz_stigmata")!!
        val extreme = GarageCatalog.applyBike(RiderAvatar.DEFAULT, maxGravel).copy(
            wheelStyle = WheelStyle.TRAIL_KNOBBY,
            accessories = BikeAccessory.entries.toSet(),
        )
        val extremeSpecs = GarageCatalog.effectiveSpecs(extreme)
        assertTrue(extremeSpecs.aeroRating in 1..5)
        assertTrue(extremeSpecs.weightRating in 1..5)
        assertTrue(extremeSpecs.gravelRating in 1..5)
    }

    @Test
    fun `wheelSpecs liefert gueltige werte fuer jedes laufradprofil`() {
        val road = GarageCatalog.wheelSpecs(WheelStyle.ROAD_35)
        val aero = GarageCatalog.wheelSpecs(WheelStyle.AERO_CARBON_60)
        val tanwall = GarageCatalog.wheelSpecs(WheelStyle.GRAVEL_TANWALL)
        val knobby = GarageCatalog.wheelSpecs(WheelStyle.TRAIL_KNOBBY)

        assertEquals(0.0, road.weightDeltaKg, 1e-6)
        assertTrue(aero.aeroBonus > road.aeroBonus)
        assertTrue(tanwall.gravelBonus > road.gravelBonus)
        assertTrue(knobby.gravelBonus >= tanwall.gravelBonus)
        assertTrue(knobby.weightDeltaKg > tanwall.weightDeltaKg)
    }

    @Test
    fun `recommendedBikeFor waehlt passendes rad fuer schotter berg und flache strasse`() {
        val gravelBike = GarageCatalog.recommendedBikeFor(gravelRatio = 0.35, avgGradePct = 1.5)
        assertEquals(GarageCatalog.BIANCHI_IMPULSO_PRO_ID, gravelBike.id)

        val steepGravelBike = GarageCatalog.recommendedBikeFor(gravelRatio = 0.65, avgGradePct = 7.5)
        assertEquals(GarageCatalog.BIANCHI_IMPULSO_PRO_ID, steepGravelBike.id)

        val climbBike = GarageCatalog.recommendedBikeFor(gravelRatio = 0.10, avgGradePct = 4.0)
        assertEquals("specialized_sworks_tarmac_sl8", climbBike.id)

        val alpineClimbBike = GarageCatalog.recommendedBikeFor(gravelRatio = 0.0, avgGradePct = 8.2)
        assertEquals("specialized_sworks_tarmac_sl8", alpineClimbBike.id)

        val flatRoadBike = GarageCatalog.recommendedBikeFor(gravelRatio = 0.05, avgGradePct = 1.2)
        assertEquals("bianchi_oltre_rc_celeste", flatRoadBike.id)
    }
}
