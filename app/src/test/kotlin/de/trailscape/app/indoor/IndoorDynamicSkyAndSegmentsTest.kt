package de.trailscape.app.indoor

import de.trailscape.app.indoor.godot.GodotWorldBridge
import de.trailscape.app.ui.indoor.IndoorAtmosphere
import de.trailscape.app.ui.indoor.IndoorRenderUi
import de.trailscape.app.ui.indoor.IndoorRideUi
import de.trailscape.core.indoor.GearState
import de.trailscape.core.indoor.IndoorMode
import de.trailscape.core.indoor.IndoorPhase
import de.trailscape.core.indoor.IndoorRoute
import de.trailscape.core.indoor.IndoorRoutePoint
import de.trailscape.core.indoor.IndoorRouteSource
import de.trailscape.core.indoor.IndoorSessionState
import de.trailscape.core.indoor.IndoorTotals
import de.trailscape.core.indoor.SurfaceKind
import de.trailscape.core.indoor.SurfaceSection
import de.trailscape.core.indoor.TrainerConnection
import de.trailscape.core.indoor.world.CameraMode
import de.trailscape.core.indoor.world.SkySetting
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class IndoorDynamicSkyAndSegmentsTest {

    @Test
    fun dynamicAtmosphereBridgeEncodingAndWorldControllerHandlers() {
        assertEquals(
            listOf(
                IndoorAtmosphere.DAY,
                IndoorAtmosphere.GOLDEN,
                IndoorAtmosphere.NIGHT,
                IndoorAtmosphere.RAIN,
                IndoorAtmosphere.WINTER,
                IndoorAtmosphere.DYNAMIC,
            ),
            IndoorAtmosphere.entries,
        )

        GodotWorldBridge.clear()
        GodotWorldBridge.enqueueSkyMode("DYNAMIC")
        val modeCmd = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("SKY_MODE", modeCmd["type"]?.jsonPrimitive?.content)
        assertEquals("DYNAMIC", modeCmd["mode"]?.jsonPrimitive?.content)

        GodotWorldBridge.enqueueSkyMode("WINTER")
        val winterModeCmd = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("SKY_MODE", winterModeCmd["type"]?.jsonPrimitive?.content)
        assertEquals("WINTER", winterModeCmd["mode"]?.jsonPrimitive?.content)

        GodotWorldBridge.enqueueWeather(rain = false, gravel = false, snow = true)
        val winterWeatherCmd = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("WEATHER", winterWeatherCmd["type"]?.jsonPrimitive?.content)
        assertEquals(false, winterWeatherCmd["rain"]?.jsonPrimitive?.boolean)
        assertEquals(true, winterWeatherCmd["snow"]?.jsonPrimitive?.boolean)

        GodotWorldBridge.enqueueSky(SkySetting(hourOfDay = 18.0, dayOfYear = 160, haze = 0.28), mode = "DYNAMIC")
        val skyWithMode = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("SKY", skyWithMode["type"]?.jsonPrimitive?.content)
        assertEquals(18.0, skyWithMode["hour"]!!.jsonPrimitive.double, 1e-9)
        assertEquals(0.28, skyWithMode["haze"]!!.jsonPrimitive.double, 1e-9)
        assertEquals("DYNAMIC", skyWithMode["mode"]?.jsonPrimitive?.content)

        GodotWorldBridge.enqueueSky(SkySetting.DEFAULT)
        val staticSky = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("SKY", staticSky["type"]?.jsonPrimitive?.content)
        assertFalse("mode" in staticSky)
        assertEquals("", GodotWorldBridge.pollCommandJson())

        val script = readAssetText("scripts/world_controller.gd")
        assertTrue("var sky_mode: String" in script)
        assertTrue("const DYNAMIC_SKY_CYCLE_S: float = 600.0" in script)
        assertTrue("const DYNAMIC_SKY_INITIAL_PHASE: float = 0.15" in script)
        assertTrue("var dynamic_sky_phase: float = DYNAMIC_SKY_INITIAL_PHASE" in script)
        assertTrue("\"SKY_MODE\":" in script)
        assertTrue("if sky_mode == \"DYNAMIC\":" in script)
        assertTrue("func _advance_dynamic_sky(" in script)
        assertTrue("func _sync_dynamic_sky_params(" in script)
        assertTrue("func _night_weight_for_hour(" in script)
        assertTrue("func _building_night_for_hour(" in script)
        assertTrue("func _bike_light_weight_for_hour(" in script)
        assertTrue("current_building_night" in script)
        assertTrue("sky_mode == \"WINTER\"" in script)
        assertTrue("snow_enabled" in script)

        val skyShader = readAssetText("shaders/cloud_sky.gdshader")
        assertTrue("uniform float winter_factor" in skyShader)
        for (shaderPath in listOf(
            "shaders/terrain_detail.gdshader",
            "shaders/road_detail.gdshader",
            "shaders/grass_wind.gdshader",
            "shaders/building_detail.gdshader",
        )) {
            assertTrue("uniform float snow_amount" in readAssetText(shaderPath), "$shaderPath missing snow_amount")
        }

        val spaceIndented = script.lineSequence()
            .filter { line -> line.startsWith(" ") }
            .toList()
        assertTrue(spaceIndented.isEmpty(), "Spaces used for indentation in world_controller.gd: ${spaceIndented.take(5)}")
    }

    @Test
    fun segmentTrackerDetectsClimbsAboveThresholdAndIgnoresFalseFlatsOrShortBumps() {
        val route = routeFromProfile(
            lengthM = 1_200.0,
            stepM = 25.0,
        ) { d ->
            when {
                // 0..100 m @ 6% (100 m < 150 m min length -> ignored)
                d <= 100.0 -> d * 0.06
                // 100..300 m flat
                d <= 300.0 -> 6.0
                // 300..550 m @ 2.5% (250 m >= 150 m, but avg grade < 3.5% -> ignored)
                d <= 550.0 -> 6.0 + (d - 300.0) * 0.025
                // 550..650 m flat
                d <= 650.0 -> 12.25
                // 650..950 m @ 6% (300 m >= 150 m and >= 3.5% -> detected!)
                d <= 950.0 -> 12.25 + (d - 650.0) * 0.06
                else -> 30.25
            }
        }

        val tracker = IndoorSegmentTracker(route)
        val climbs = tracker.segments.filter { it.isClimb }
        assertEquals(1, climbs.size)
        val climb = climbs.first()
        assertEquals(650.0, climb.startM, 1e-6)
        assertEquals(950.0, climb.endM, 1e-6)
        assertEquals(6.0, climb.avgGradePct, 0.05)
        assertTrue(climb.isClimb)
        assertEquals(0, tracker.segments.count { !it.isClimb }, "Routes < 1.5 km have no finish sprint")
    }

    @Test
    fun segmentTrackerDetectsFinishSprintOnlyOnRoutesAtLeast1500mWithoutOverlap() {
        val flatLong = routeFromProfile(lengthM = 1_800.0, stepM = 25.0, isLoop = true) { _ -> 120.0 }
        val flatTracker = IndoorSegmentTracker(flatLong)
        assertEquals(1, flatTracker.segments.size)
        val sprint = flatTracker.segments.first()
        assertFalse(sprint.isClimb)
        assertEquals(1_500.0, sprint.startM, 1e-6)
        assertEquals(1_800.0, sprint.endM, 1e-6)
        assertEquals(300.0, sprint.lengthM, 1e-6)
        assertEquals(0.0, sprint.avgGradePct, 1e-6)

        val sprintClimbOverlap = routeFromProfile(lengthM = 1_800.0, stepM = 25.0) { d ->
            if (d <= 1_400.0) 100.0 else 100.0 + (d - 1_400.0) * 0.05
        }
        val overlapTracker = IndoorSegmentTracker(sprintClimbOverlap)
        assertEquals(1, overlapTracker.segments.size)
        assertTrue(overlapTracker.segments.first().isClimb)
    }

    @Test
    fun segmentTrackerTracksEntryProgressPauseAndExitTransitions() {
        val route = routeFromProfile(lengthM = 1_600.0, stepM = 25.0) { d ->
            if (d in 300.0..700.0) 50.0 + (d - 300.0) * 0.05 else if (d > 700.0) 70.0 else 50.0
        }
        val tracker = IndoorSegmentTracker(route)
        val climb = assertNotNull(tracker.segments.firstOrNull { it.isClimb })
        assertEquals(300.0, climb.startM, 1e-6)
        assertEquals(700.0, climb.endM, 1e-6)

        // Before segment
        assertNull(tracker.update(nowMs = 1_000L, running = true, routeDistM = 250.0))

        // Enter climb
        val entry = assertNotNull(tracker.update(nowMs = 2_000L, running = true, routeDistM = 300.0))
        assertTrue(entry.isClimb)
        assertEquals(5.0, entry.avgGradePct, 0.05)
        assertEquals(400.0, entry.remainingM, 1e-6)
        assertEquals(0, entry.elapsedSec)
        assertEquals(0f, entry.progress, 1e-4f)

        // Advance halfway while running (12 seconds later)
        val mid = assertNotNull(tracker.update(nowMs = 14_000L, running = true, routeDistM = 500.0))
        assertEquals(200.0, mid.remainingM, 1e-6)
        assertEquals(12, mid.elapsedSec)
        assertEquals(0.5f, mid.progress, 1e-4f)

        // Pause freezes elapsedSec across paused duration
        val paused = assertNotNull(tracker.update(nowMs = 20_000L, running = false, routeDistM = 500.0))
        assertEquals(12, paused.elapsedSec)
        val resumed = assertNotNull(tracker.update(nowMs = 30_000L, running = true, routeDistM = 500.0))
        assertEquals(12, resumed.elapsedSec)
        val afterResume = assertNotNull(tracker.update(nowMs = 35_000L, running = true, routeDistM = 580.0))
        assertEquals(120.0, afterResume.remainingM, 1e-6)
        assertEquals(17, afterResume.elapsedSec)

        // Exit climb
        assertNull(tracker.update(nowMs = 40_000L, running = true, routeDistM = 700.0))

        // Re-entry starts a fresh timer
        val reentry = assertNotNull(tracker.update(nowMs = 45_000L, running = true, routeDistM = 310.0))
        assertEquals(0, reentry.elapsedSec)
    }

    @Test
    fun segmentTrackerEmitsCompletionOnceOnNormalFinishFinishedPhaseAndLoopWrapOnlyWhenActive() {
        val route = routeFromProfile(lengthM = 1_800.0, stepM = 25.0, isLoop = false) { d ->
            if (d in 300.0..600.0) 50.0 + (d - 300.0) * 0.06 else if (d > 600.0) 68.0 else 50.0
        }
        val tracker = IndoorSegmentTracker(route)
        val climb = assertNotNull(tracker.segments.firstOrNull { it.isClimb })
        val sprint = assertNotNull(tracker.segments.firstOrNull { !it.isClimb })

        // Enter climb while running and exit at 600 m -> completion fires once
        assertNotNull(tracker.update(nowMs = 1_000L, running = true, routeDistM = 450.0))
        assertNull(tracker.pollCompletedSegment())
        assertNull(tracker.update(nowMs = 2_000L, running = true, routeDistM = 602.0))
        assertEquals(climb.id, tracker.pollCompletedSegment()?.id)
        assertNull(tracker.pollCompletedSegment())

        // Subsequent tick outside segment does not re-emit completion
        assertNull(tracker.update(nowMs = 3_000L, running = true, routeDistM = 700.0))
        assertNull(tracker.pollCompletedSegment())

        // Enter sprint at 1500..1800, then cross 1800 on FINISHED tick (running = false after wasRunning = true)
        assertNotNull(tracker.update(nowMs = 4_000L, running = true, routeDistM = 1_790.0))
        assertNull(tracker.update(nowMs = 5_000L, running = false, routeDistM = 1_800.0))
        assertEquals(sprint.id, tracker.pollCompletedSegment()?.id)
        assertNull(tracker.pollCompletedSegment())

        // Paused moveStart jump across climb end must NOT trigger completion
        assertNotNull(tracker.update(nowMs = 6_000L, running = false, routeDistM = 450.0))
        assertNull(tracker.update(nowMs = 7_000L, running = false, routeDistM = 620.0))
        assertNull(tracker.pollCompletedSegment())

        // Loop route: wrapping across routeLengthM at end of sprint triggers completion
        val loopRoute = routeFromProfile(lengthM = 1_800.0, stepM = 25.0, isLoop = true) { _ -> 100.0 }
        val loopTracker = IndoorSegmentTracker(loopRoute)
        val loopSprint = assertNotNull(loopTracker.segments.firstOrNull { !it.isClimb })
        assertNotNull(loopTracker.update(nowMs = 1_000L, running = true, routeDistM = 1_795.0))
        assertNull(loopTracker.update(nowMs = 2_000L, running = true, routeDistM = 1_804.0))
        assertEquals(loopSprint.id, loopTracker.pollCompletedSegment()?.id)
    }

    @Test
    fun segmentTrackerShortAndDegenerateRoutesReturnEmptySafely() {
        val shortRoute = routeFromProfile(lengthM = 120.0, stepM = 20.0) { d -> d * 0.1 }
        val shortTracker = IndoorSegmentTracker(shortRoute)
        assertTrue(shortTracker.segments.isEmpty())
        assertNull(shortTracker.update(nowMs = 1_000L, running = true, routeDistM = 50.0))

        val nanRoute = IndoorRoute(
            id = "nan",
            name = "NaN",
            points = listOf(
                IndoorRoutePoint(0.0, 50.0, 7.0, Double.NaN),
                IndoorRoutePoint(300.0, 50.002, 7.0, 120.0),
            ),
            surfaces = listOf(SurfaceSection(0.0, 300.0, SurfaceKind.ASPHALT)),
            isLoop = false,
            source = IndoorRouteSource.NONE,
        )
        val nanTracker = IndoorSegmentTracker(nanRoute)
        assertTrue(nanTracker.segments.isEmpty())
        assertNull(nanTracker.update(nowMs = 1_000L, running = true, routeDistM = 100.0))
    }

    @Test
    fun draftingThresholdHidesUnder5WattsAndFormatsAboveThreshold() {
        assertNull(draftingDisplaySavingsW(-5))
        assertNull(draftingDisplaySavingsW(0))
        assertNull(draftingDisplaySavingsW(4))
        assertEquals(5, draftingDisplaySavingsW(5))
        assertEquals(24, draftingDisplaySavingsW(24))

        assertNull(formatDraftingPill(4, german = true))
        assertNull(formatDraftingPill(4, german = false))
        assertEquals("Windschatten · −24 W", formatDraftingPill(24, german = true))
        assertEquals("Drafting · −24 W", formatDraftingPill(24, german = false))

        assertNull(draftingDisplaySavingsW(sampleRideUi(phase = IndoorPhase.RUNNING, draftSavingsW = 4)))
        assertEquals(24, draftingDisplaySavingsW(sampleRideUi(phase = IndoorPhase.RUNNING, draftSavingsW = 24)))
        assertNull(draftingDisplaySavingsW(sampleRideUi(phase = IndoorPhase.PAUSED, draftSavingsW = 24)))
        assertNull(draftingDisplaySavingsW(sampleRideUi(phase = IndoorPhase.READY, draftSavingsW = 24)))

        val fastDraft = draftingDisplaySavingsW(
            sampleRideUi(phase = IndoorPhase.RUNNING, draftSavingsPct = 20, speedMps = 10.0),
        )
        assertNotNull(fastDraft)
        assertTrue(fastDraft >= MIN_DRAFT_DISPLAY_WATTS)
        assertNull(
            draftingDisplaySavingsW(
                sampleRideUi(phase = IndoorPhase.RUNNING, draftSavingsPct = 5, speedMps = 1.0),
            ),
        )
        assertEquals(0, estimateDraftSavingsW(speedMps = 10.0, draftFactor = 1.0))
        assertTrue(estimateDraftSavingsW(speedMps = 10.0, draftFactor = 0.72) >= 20)
    }

    private fun sampleRideUi(
        phase: IndoorPhase,
        draftSavingsW: Int = 0,
        draftSavingsPct: Int = 0,
        speedMps: Double = 8.5,
    ): IndoorRideUi = IndoorRideUi(
        routeName = "Test",
        session = IndoorSessionState(
            phase = phase,
            mode = IndoorMode.SIM,
            nowMs = 1_000L,
            elapsedS = 120,
            distM = 1_000.0,
            routeDistM = 1_000.0,
            lap = 1,
            speedMps = speedMps,
            powerW = 210,
            cadenceRpm = 88,
            hrBpm = 145,
            gradePct = 0.0,
            surface = SurfaceKind.ASPHALT,
            crr = 0.005,
            headwindMps = 0.0,
            gear = GearState(12, 24, 2.2),
            ghost = null,
            erg = null,
            totals = IndoorTotals(1_000.0, 10.0, 120, 210.0, 210.0, 88.0, 145.0, 25.0),
        ),
        trainerName = "Demo",
        trainer = TrainerConnection.READY,
        shifter = null,
        shifterBatteryPct = null,
        render = IndoorRenderUi.Ready,
        camera = CameraMode.CHASE,
        profile = null,
        notice = null,
        demoPowerW = null,
        demoCadenceRpm = null,
        ghostLabel = null,
        ergTitle = null,
        attribution = emptyList(),
        draftSavingsPct = draftSavingsPct,
        draftSavingsW = draftSavingsW,
    )

    private fun routeFromProfile(
        lengthM: Double,
        stepM: Double,
        isLoop: Boolean = false,
        elevationAt: (Double) -> Double,
    ): IndoorRoute {
        val count = (lengthM / stepM).toInt() + 1
        val points = List(count) { idx ->
            val d = minOf(idx * stepM, lengthM)
            IndoorRoutePoint(
                distM = d,
                lat = 50.94 + Math.toDegrees(d / 6_371_000.0),
                lon = 6.96,
                eleM = elevationAt(d),
            )
        }.distinctBy { it.distM }
        return IndoorRoute(
            id = "route-${lengthM.toInt()}",
            name = "Segment Test Route",
            points = points,
            surfaces = listOf(SurfaceSection(0.0, points.last().distM, SurfaceKind.ASPHALT)),
            isLoop = isLoop,
            source = IndoorRouteSource.NONE,
        )
    }

    private fun readAssetText(relPath: String): String {
        val candidates = listOf(
            File("src/main/assets/$relPath"),
            File("app/src/main/assets/$relPath"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("Asset $relPath nicht gefunden (geprueft: ${candidates.joinToString()})")
        return file.readText(Charsets.UTF_8)
    }
}
