package de.trailscape.core.indoor

import de.trailscape.core.TrainingProfile
import de.trailscape.core.garage.BikeAccessory
import de.trailscape.core.garage.BikePhysicsMapper
import de.trailscape.core.garage.GarageCatalog
import de.trailscape.core.garage.RiderAvatar
import de.trailscape.core.garage.WheelStyle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * End-to-End-Physiktests fuer Garage-Radmodelle, Laufradsaetze, Zubehoer und den
 * Gleichsetzungs-Schalter in [steadySpeedMps] sowie [IndoorSessionImpl].
 */
class BikePhysicsSessionTest {

    private val baseProfile = TrainingProfile(ageYears = 34, weightKg = 75.0, eftpOverrideW = 260.0)
    private val baseRider = riderSetupFrom(baseProfile)

    private fun setupFor(
        bikeId: String,
        surface: SurfaceKind = SurfaceKind.ASPHALT,
        wheelStyle: WheelStyle? = null,
        accessories: Set<BikeAccessory> = emptySet(),
        realistic: Boolean = true,
    ): RiderSetup {
        val bike = GarageCatalog.findBike(bikeId)!!
        val avatar = GarageCatalog.applyBike(RiderAvatar.DEFAULT, bike).let { a ->
            val withWheel = if (wheelStyle != null) GarageCatalog.applyWheelStyle(a, wheelStyle) else a
            withWheel.copy(accessories = accessories)
        }
        return BikePhysicsMapper.applyTo(baseRider, avatar, surface, realisticBikePhysics = realistic)
    }

    private fun runSessionDistanceM(
        route: IndoorRoute,
        rider: RiderSetup,
        powerW: Int = 220,
        seconds: Int = 60,
    ): Double {
        val session = IndoorSessionImpl(
            IndoorSessionConfig(
                route = route,
                mode = IndoorMode.SIM,
                rider = rider,
                startedAtEpochMs = 1_700_000_000_000L,
            ),
        )
        var now = 1_000L
        session.step(now, SessionInput(telemetry = null))
        repeat(seconds * 10) {
            now += 100L
            session.step(now, SessionInput(TrainerTelemetry(powerW, 90.0, null, now)))
        }
        return session.state.totals.distanceM
    }

    @Test
    fun `Aero-Rad ist auf flachem Asphalt schneller als Kletter-, Gravel- und Trail-Raeder`() {
        val oltre = setupFor("bianchi_oltre_rc_celeste", SurfaceKind.ASPHALT)
        val cerveloS5 = setupFor("cervelo_s5", SurfaceKind.ASPHALT)
        val tarmac = setupFor("specialized_sworks_tarmac_sl8", SurfaceKind.ASPHALT)
        val impulso = setupFor(GarageCatalog.BIANCHI_IMPULSO_PRO_ID, SurfaceKind.ASPHALT)
        val stigmata = setupFor("santa_cruz_stigmata", SurfaceKind.ASPHALT)

        val vOltre = steadySpeedMps(220.0, 0.0, effectiveCrr(SurfaceKind.ASPHALT, oltre), 0.0, 0.0, oltre)
        val vS5 = steadySpeedMps(220.0, 0.0, effectiveCrr(SurfaceKind.ASPHALT, cerveloS5), 0.0, 0.0, cerveloS5)
        val vTarmac = steadySpeedMps(220.0, 0.0, effectiveCrr(SurfaceKind.ASPHALT, tarmac), 0.0, 0.0, tarmac)
        val vImpulso = steadySpeedMps(220.0, 0.0, effectiveCrr(SurfaceKind.ASPHALT, impulso), 0.0, 0.0, impulso)
        val vStigmata = steadySpeedMps(220.0, 0.0, effectiveCrr(SurfaceKind.ASPHALT, stigmata), 0.0, 0.0, stigmata)

        assertTrue(vOltre > vTarmac, "Oltre ($vOltre) > Tarmac ($vTarmac) flach")
        assertTrue(vS5 > vTarmac, "Cervelo S5 ($vS5) > Tarmac ($vTarmac) flach")
        assertTrue(vTarmac > vImpulso, "Tarmac ($vTarmac) > Impulso ($vImpulso) auf Asphalt")
        assertTrue(vImpulso > vStigmata, "Impulso ($vImpulso) > Stigmata ($vStigmata) auf Asphalt")

        val flatAsphaltRoute = IndoorTestRoutes.straight(
            lengthM = 5_000.0,
            surfaces = listOf(SurfaceSection(0.0, 5_000.0, SurfaceKind.ASPHALT)),
        )
        val dOltre = runSessionDistanceM(flatAsphaltRoute, oltre, seconds = 90)
        val dImpulso = runSessionDistanceM(flatAsphaltRoute, impulso, seconds = 90)
        assertTrue(dOltre > dImpulso + 25.0, "Aero-Rad legt auf Asphalt deutlich mehr Strecke zurueck: $dOltre vs $dImpulso")
    }

    @Test
    fun `Gravel-Rad ist auf Schotter und Waldboden deutlich schneller als Aero-Rennrad`() {
        val impulso = setupFor(GarageCatalog.BIANCHI_IMPULSO_PRO_ID, SurfaceKind.GRAVEL)
        val stigmata = setupFor("santa_cruz_stigmata", SurfaceKind.GRAVEL)
        val oltre = setupFor("bianchi_oltre_rc_celeste", SurfaceKind.GRAVEL)
        val cerveloS5 = setupFor("cervelo_s5", SurfaceKind.GRAVEL)
        val tarmac = setupFor("specialized_sworks_tarmac_sl8", SurfaceKind.GRAVEL)

        val vImpulso = steadySpeedMps(200.0, 0.0, effectiveCrr(SurfaceKind.GRAVEL, impulso), 0.0, 0.0, impulso)
        val vStigmata = steadySpeedMps(200.0, 0.0, effectiveCrr(SurfaceKind.GRAVEL, stigmata), 0.0, 0.0, stigmata)
        val vOltre = steadySpeedMps(200.0, 0.0, effectiveCrr(SurfaceKind.GRAVEL, oltre), 0.0, 0.0, oltre)
        val vS5 = steadySpeedMps(200.0, 0.0, effectiveCrr(SurfaceKind.GRAVEL, cerveloS5), 0.0, 0.0, cerveloS5)
        val vTarmac = steadySpeedMps(200.0, 0.0, effectiveCrr(SurfaceKind.GRAVEL, tarmac), 0.0, 0.0, tarmac)

        assertTrue(vImpulso > vOltre + 1.0, "Impulso ($vImpulso) klar schneller als Oltre ($vOltre) auf Schotter")
        assertTrue(vImpulso > vS5 + 1.0, "Impulso ($vImpulso) klar schneller als S5 ($vS5) auf Schotter")
        assertTrue(vImpulso > vTarmac + 1.0, "Impulso ($vImpulso) klar schneller als Tarmac ($vTarmac) auf Schotter")
        assertTrue(vStigmata > vOltre + 0.8, "Stigmata ($vStigmata) klar schneller als Oltre ($vOltre) auf Schotter")

        // Auf grobem Waldboden (DIRT) haengt Trail-Gravel das Aero-Rennrad noch klarer ab; auf tiefem Sand ueberholt es auch Gravel-Race.
        val vStigmataDirt = steadySpeedMps(180.0, 0.0, effectiveCrr(SurfaceKind.DIRT, stigmata), 0.0, 0.0, stigmata)
        val vOltreDirt = steadySpeedMps(180.0, 0.0, effectiveCrr(SurfaceKind.DIRT, oltre), 0.0, 0.0, oltre)
        assertTrue(vStigmataDirt > vOltreDirt + 1.5, "DIRT: Stigmata ($vStigmataDirt) vs Oltre ($vOltreDirt)")

        val vStigmataSand = steadySpeedMps(180.0, 0.0, effectiveCrr(SurfaceKind.SAND, stigmata), 0.0, 0.0, stigmata)
        val vImpulsoSand = steadySpeedMps(180.0, 0.0, effectiveCrr(SurfaceKind.SAND, impulso), 0.0, 0.0, impulso)
        assertTrue(vStigmataSand > vImpulsoSand, "SAND: Stigmata ($vStigmataSand) > Impulso ($vImpulsoSand)")

        // Auch wenn eine Tour auf Asphalt startet und erst dann auf Schotter wechselt,
        // wendet die Sitzung den Belagswechsel je Abschnitt an.
        val mixedRoute = IndoorTestRoutes.straight(
            lengthM = 3_000.0,
            surfaces = listOf(
                SurfaceSection(0.0, 100.0, SurfaceKind.ASPHALT),
                SurfaceSection(100.0, 3_000.0, SurfaceKind.GRAVEL),
            ),
        )
        // Mit Startbelag ASPHALT initialisiert, dennoch wird die Fahrt ab 100 m auf Schotter vom Impulso dominiert.
        val impulsoFromAsphaltStart = setupFor(GarageCatalog.BIANCHI_IMPULSO_PRO_ID, SurfaceKind.ASPHALT)
        val oltreFromAsphaltStart = setupFor("bianchi_oltre_rc_celeste", SurfaceKind.ASPHALT)
        val dImpulso = runSessionDistanceM(mixedRoute, impulsoFromAsphaltStart, powerW = 200, seconds = 90)
        val dOltre = runSessionDistanceM(mixedRoute, oltreFromAsphaltStart, powerW = 200, seconds = 90)
        assertTrue(dImpulso > dOltre + 50.0, "Gemischte Gravel-Strecke: Impulso ($dImpulso) > Oltre ($dOltre)")
    }

    @Test
    fun `leichtes Kletterrad ist am steilen Anstieg schneller als Aero- und Gravelraeder`() {
        val tarmac = setupFor("specialized_sworks_tarmac_sl8", SurfaceKind.ASPHALT)
        val oltre = setupFor("bianchi_oltre_rc_celeste", SurfaceKind.ASPHALT)
        val cerveloS5 = setupFor("cervelo_s5", SurfaceKind.ASPHALT)
        val impulso = setupFor(GarageCatalog.BIANCHI_IMPULSO_PRO_ID, SurfaceKind.ASPHALT)
        val stigmata = setupFor("santa_cruz_stigmata", SurfaceKind.ASPHALT)

        val crrTarmac = effectiveCrr(SurfaceKind.ASPHALT, tarmac)
        val crrOltre = effectiveCrr(SurfaceKind.ASPHALT, oltre)
        val crrS5 = effectiveCrr(SurfaceKind.ASPHALT, cerveloS5)
        val crrImpulso = effectiveCrr(SurfaceKind.ASPHALT, impulso)
        val crrStigmata = effectiveCrr(SurfaceKind.ASPHALT, stigmata)

        val vTarmac = steadySpeedMps(240.0, 9.0, crrTarmac, 0.0, 0.0, tarmac)
        val vOltre = steadySpeedMps(240.0, 9.0, crrOltre, 0.0, 0.0, oltre)
        val vS5 = steadySpeedMps(240.0, 9.0, crrS5, 0.0, 0.0, cerveloS5)
        val vImpulso = steadySpeedMps(240.0, 9.0, crrImpulso, 0.0, 0.0, impulso)
        val vStigmata = steadySpeedMps(240.0, 9.0, crrStigmata, 0.0, 0.0, stigmata)

        assertTrue(vTarmac > vOltre, "Tarmac SL8 ($vTarmac) > Oltre RC ($vOltre) bei 9 % Steigung")
        assertTrue(vTarmac > vS5, "Tarmac SL8 ($vTarmac) > Cervelo S5 ($vS5) bei 9 % Steigung")
        assertTrue(vTarmac > vImpulso, "Tarmac SL8 ($vTarmac) > Impulso ($vImpulso) bei 9 % Steigung")
        assertTrue(vTarmac > vStigmata, "Tarmac SL8 ($vTarmac) > Stigmata ($vStigmata) bei 9 % Steigung")

        val climbRoute = IndoorTestRoutes.straight(
            lengthM = 3_000.0,
            surfaces = listOf(SurfaceSection(0.0, 3_000.0, SurfaceKind.ASPHALT)),
            ele = IndoorTestRoutes.climbProfile(0.0, 3_000.0, 9.0),
        )
        val dTarmac = runSessionDistanceM(climbRoute, tarmac, powerW = 240, seconds = 90)
        val dS5 = runSessionDistanceM(climbRoute, cerveloS5, powerW = 240, seconds = 90)
        assertTrue(dTarmac > dS5, "Tarmac ($dTarmac) legt bergauf mehr Strecke zurueck als Cervelo S5 ($dS5)")
    }

    @Test
    fun `Laufradsatz und Zubehoer veraendern die reale Fahrgeschwindigkeit`() {
        val roadStock = setupFor(GarageCatalog.BIANCHI_IMPULSO_PRO_ID, SurfaceKind.ASPHALT, WheelStyle.GRAVEL_TANWALL)
        val roadAeroWheels = setupFor(GarageCatalog.BIANCHI_IMPULSO_PRO_ID, SurfaceKind.ASPHALT, WheelStyle.AERO_CARBON_60)
        val vStock = steadySpeedMps(220.0, 0.0, effectiveCrr(SurfaceKind.ASPHALT, roadStock), 0.0, 0.0, roadStock)
        val vAeroWheels = steadySpeedMps(220.0, 0.0, effectiveCrr(SurfaceKind.ASPHALT, roadAeroWheels), 0.0, 0.0, roadAeroWheels)
        assertTrue(vAeroWheels > vStock, "Aero-Carbon-Laufraeder ($vAeroWheels) schneller als Gravel-Tanwall ($vStock) auf Asphalt")

        val lightClimb = setupFor("specialized_sworks_tarmac_sl8", SurfaceKind.ASPHALT)
        val packedClimb = setupFor(
            "specialized_sworks_tarmac_sl8",
            SurfaceKind.ASPHALT,
            accessories = setOf(BikeAccessory.FRAME_BAG, BikeAccessory.SADDLE_BAG, BikeAccessory.DUAL_BOTTLES, BikeAccessory.MUDGUARDS),
        )
        val vLight = steadySpeedMps(240.0, 8.0, effectiveCrr(SurfaceKind.ASPHALT, lightClimb), 0.0, 0.0, lightClimb)
        val vPacked = steadySpeedMps(240.0, 8.0, effectiveCrr(SurfaceKind.ASPHALT, packedClimb), 0.0, 0.0, packedClimb)
        assertTrue(vLight > vPacked, "Ohne Taschen/Schutzbleche ($vLight) schneller bergauf als beladen ($vPacked)")
    }

    @Test
    fun `Gleichsetzungs-Modus liefert identische Baseline-Physik fuer alle Raeder`() {
        val oltreEq = setupFor("bianchi_oltre_rc_celeste", SurfaceKind.ASPHALT, realistic = false)
        val impulsoEq = setupFor(GarageCatalog.BIANCHI_IMPULSO_PRO_ID, SurfaceKind.GRAVEL, realistic = false)
        val stigmataEq = setupFor("santa_cruz_stigmata", SurfaceKind.DIRT, realistic = false)

        assertEquals(baseRider, oltreEq)
        assertEquals(baseRider, impulsoEq)
        assertEquals(baseRider, stigmataEq)

        val gravelRoute = IndoorTestRoutes.straight(
            lengthM = 3_000.0,
            surfaces = listOf(SurfaceSection(0.0, 3_000.0, SurfaceKind.GRAVEL)),
        )
        val dOltre = runSessionDistanceM(gravelRoute, oltreEq, powerW = 200, seconds = 60)
        val dImpulso = runSessionDistanceM(gravelRoute, impulsoEq, powerW = 200, seconds = 60)
        val dStigmata = runSessionDistanceM(gravelRoute, stigmataEq, powerW = 200, seconds = 60)
        assertEquals(dOltre, dImpulso, 1e-12)
        assertEquals(dOltre, dStigmata, 1e-12)
    }
}
