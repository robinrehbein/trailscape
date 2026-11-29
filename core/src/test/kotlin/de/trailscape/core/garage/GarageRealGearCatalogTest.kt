package de.trailscape.core.garage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

/**
 * Tests fuer den realen Fahrrad- und Ausruestungskatalog ([GarageCatalog]),
 * Abwaertskompatibilitaet, Round-Trip-Serialisierung und unveraenderliche
 * Zubehoer-Umschaltung.
 */
class GarageRealGearCatalogTest {

    @Test
    fun `katalog enthaelt alle realen raeder, helme, trikots, laufraeder und zubehoer mit eindeutigen kennungen`() {
        assertEquals(8, GarageCatalog.BIKES.size)
        assertEquals(8, GarageCatalog.BIKES.map { it.id }.toSet().size)

        assertEquals(6, GarageCatalog.HELMETS.size)
        assertEquals(6, GarageCatalog.HELMETS.map { it.id }.toSet().size)

        assertEquals(7, GarageCatalog.JERSEYS.size)
        assertEquals(7, GarageCatalog.JERSEYS.map { it.id }.toSet().size)

        assertEquals(4, GarageCatalog.WHEELS.size)
        assertEquals(WheelStyle.entries.toSet(), GarageCatalog.WHEELS.map { it.style }.toSet())

        assertEquals(6, BikeAccessory.entries.size)
    }

    @Test
    fun `bianchi impulso pro terra camo fuehrt den katalog mit authentischer lackierung an`() {
        val bianchi = GarageCatalog.BIKES.first()
        assertEquals(GarageCatalog.BIANCHI_IMPULSO_PRO_ID, bianchi.id)
        assertEquals("Bianchi", bianchi.brand)
        assertEquals("Impulso Pro", bianchi.model)
        assertEquals("Terra Camo", bianchi.edition)
        assertEquals(0x5A5D46, bianchi.frameHex)
        assertEquals(0x5FD1C5, bianchi.frameAccentHex)
        assertEquals(FramePattern.TERRA_CAMO, bianchi.framePattern)
        assertEquals(WheelStyle.GRAVEL_TANWALL, bianchi.wheelStyle)
        assertNotNull(GarageCatalog.findBike("bianchi_oltre_rc_celeste"))
        assertNotNull(GarageCatalog.findBike("specialized_sworks_tarmac_sl8"))
        assertNotNull(GarageCatalog.findBike("canyon_grail_cf_slx"))
        assertNotNull(GarageCatalog.findBike("pinarello_dogma_f"))
        assertNotNull(GarageCatalog.findBike("cervelo_s5"))
        assertNotNull(GarageCatalog.findBike("trek_checkpoint_slr"))
        assertNotNull(GarageCatalog.findBike("santa_cruz_stigmata"))
    }

    @Test
    fun `preset-anwendung uebertraegt modellwerte ohne fremde bereiche zu ueberschreiben`() {
        val bianchi = GarageCatalog.findBike(GarageCatalog.BIANCHI_IMPULSO_PRO_ID)!!
        val fox = GarageCatalog.findHelmet("fox_speedframe_pro")!!
        val kit = GarageCatalog.findJersey("gravel_terra_camo")!!

        val withBike = GarageCatalog.applyBike(RiderAvatar.DEFAULT, bianchi)
        assertEquals(bianchi.id, withBike.bikeModelId)
        assertEquals(bianchi.frameHex, withBike.frame)
        assertEquals(bianchi.frameAccentHex, withBike.frameAccent)
        assertEquals(bianchi.barTapeHex, withBike.barTape)
        assertEquals(FramePattern.TERRA_CAMO, withBike.framePattern)
        assertEquals(WheelStyle.GRAVEL_TANWALL, withBike.wheelStyle)
        // Trikot und Helm bleiben unveraendert
        assertEquals(RiderAvatar.DEFAULT.jersey, withBike.jersey)
        assertEquals(RiderAvatar.DEFAULT.helmet, withBike.helmet)

        val withHelmet = GarageCatalog.applyHelmet(withBike, fox)
        assertEquals(fox.id, withHelmet.helmetModelId)
        assertEquals(HelmetStyle.TRAIL_VISOR, withHelmet.helmetStyle)
        assertEquals(fox.defaultColorHex, withHelmet.helmet)
        assertEquals(bianchi.id, withHelmet.bikeModelId)

        val withKit = GarageCatalog.applyJersey(withHelmet, kit)
        assertEquals(kit.id, withKit.jerseyModelId)
        assertEquals(JerseyPattern.TERRA_CAMO, withKit.pattern)
        assertEquals(kit.baseHex, withKit.jersey)
        assertEquals(kit.accentHex, withKit.jerseyAccent)
        assertEquals(kit.bibsHex, withKit.bibs)
        assertEquals(bianchi.id, withKit.bikeModelId)
        assertEquals(fox.id, withKit.helmetModelId)

        val withWheels = GarageCatalog.applyWheelStyle(withKit, WheelStyle.AERO_CARBON_60)
        assertEquals(WheelStyle.AERO_CARBON_60, withWheels.wheelStyle)
    }

    @Test
    fun `zubehoer umschalten ist unveraenderlich und umkehrbar`() {
        val initial = RiderAvatar.DEFAULT
        val step1 = GarageCatalog.toggleAccessory(initial, BikeAccessory.FRAME_BAG)
        val step2 = step1.toggleAccessory(BikeAccessory.RADAR_LIGHT)
        val step3 = step2.toggleAccessory(BikeAccessory.FRAME_BAG)

        assertNotSame(initial, step1)
        assertTrue(initial.accessories.isEmpty())
        assertEquals(setOf(BikeAccessory.FRAME_BAG), step1.accessories)
        assertEquals(setOf(BikeAccessory.FRAME_BAG, BikeAccessory.RADAR_LIGHT), step2.accessories)
        assertEquals(setOf(BikeAccessory.RADAR_LIGHT), step3.accessories)
        assertFalse(BikeAccessory.FRAME_BAG in step3.accessories)
    }

    @Test
    fun `round-trip-serialisierung und rueckwaertskompatibilitaet fuer reale ausruestung`() {
        val bianchi = GarageCatalog.findBike(GarageCatalog.BIANCHI_IMPULSO_PRO_ID)!!
        val fox = GarageCatalog.findHelmet("fox_speedframe_pro")!!
        val kit = GarageCatalog.findJersey("gravel_terra_camo")!!

        val customized = GarageCatalog.applyJersey(
            GarageCatalog.applyHelmet(
                GarageCatalog.applyBike(RiderAvatar.DEFAULT, bianchi),
                fox,
            ),
            kit,
        ).copy(
            accessories = setOf(
                BikeAccessory.FRAME_BAG,
                BikeAccessory.DUAL_BOTTLES,
                BikeAccessory.RADAR_LIGHT,
                BikeAccessory.MUDGUARDS,
            ),
        )

        val encoded = customized.toJson()
        val decoded = RiderAvatar.parse(encoded)
        assertEquals(customized, decoded)

        // Legacy v1 JSON bleibt 100% kompatibel und fuellt neue Felder mit sicheren Vorgaben.
        val legacyV1 =
            """{"v":1,"body":{"skin":3},"kit":{"jersey":"#2C5BB8","jerseyAccent":"#F1EEE8","pattern":"split","bibs":"#25262B",""" +
                """"shoes":"#F1EEE8","helmet":"#E8B923"},"bike":{"frame":"#1F7A4D","frameAccent":"#F1EEE8","barTape":"#25262B"}}"""
        val legacyParsed = assertNotNull(RiderAvatar.parse(legacyV1))
        assertEquals(3, legacyParsed.skin)
        assertEquals(0x2C5BB8, legacyParsed.jersey)
        assertEquals(JerseyPattern.SPLIT, legacyParsed.pattern)
        assertEquals(RiderAvatar.DEFAULT_BIKE_MODEL_ID, legacyParsed.bikeModelId)
        assertEquals(FramePattern.SOLID, legacyParsed.framePattern)
        assertEquals(HelmetStyle.ROAD, legacyParsed.helmetStyle)
        assertEquals(WheelStyle.ROAD_35, legacyParsed.wheelStyle)
        assertTrue(legacyParsed.accessories.isEmpty())
    }

    @Test
    fun `unbekannte oder fehlerhafte gear-werte im json fallen sicher auf vorgaben zurueck`() {
        val malformed =
            """{"v":1,"body":{"skin":2},"kit":{"jersey":"#D8432C","jerseyAccent":"#F1EEE8","pattern":"terra_camo",""" +
                """"helmetModel":"","helmetStyle":"futuristic","jerseyModel":"night_hi_vis_reflex"},""" +
                """"bike":{"frame":"#5A5D46","framePattern":"camo_99","wheels":"hover","accessories":["bad_item","frame_bag",42]}}"""
        val parsed = assertNotNull(RiderAvatar.parse(malformed))
        assertEquals(JerseyPattern.TERRA_CAMO, parsed.pattern)
        assertEquals(RiderAvatar.DEFAULT_HELMET_MODEL_ID, parsed.helmetModelId)
        assertEquals(HelmetStyle.ROAD, parsed.helmetStyle)
        assertEquals("night_hi_vis_reflex", parsed.jerseyModelId)
        assertEquals(FramePattern.SOLID, parsed.framePattern)
        assertEquals(WheelStyle.ROAD_35, parsed.wheelStyle)
        assertEquals(setOf(BikeAccessory.FRAME_BAG), parsed.accessories)
    }

    @Test
    fun `alle neuen trikotmuster sind frei verfuegbar und liefern alle 14 zonen`() {
        val levelOne = object : GarageProgress {
            override val level = 1
            override fun hasBadge(badgeId: String) = false
        }
        val proPatterns = listOf(
            JerseyPattern.PRO_STRIPE,
            JerseyPattern.DIAGONAL_BLOCK,
            JerseyPattern.TERRA_CAMO,
            JerseyPattern.HI_VIS_REFLEX,
        )
        for (p in proPatterns) {
            assertTrue(GarageUnlocks.isUnlocked(p, levelOne), "Pattern $p should be unlocked")
            val zones = RiderLook.zoneColors(RiderAvatar(pattern = p))
            assertEquals(RiderZone.entries.toSet(), zones.keys)
        }
    }
}
