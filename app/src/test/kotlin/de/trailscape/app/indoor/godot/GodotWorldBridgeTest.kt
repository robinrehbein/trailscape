package de.trailscape.app.indoor.godot

import de.trailscape.app.indoor.IndoorSegment
import de.trailscape.core.indoor.world.ActorState
import de.trailscape.core.indoor.world.CameraMode
import de.trailscape.core.indoor.world.IndoorQuality
import de.trailscape.core.indoor.world.PacerWorldActor
import de.trailscape.core.indoor.world.RenderSettings
import de.trailscape.core.indoor.world.RenderTiers
import de.trailscape.core.indoor.world.SkySetting
import de.trailscape.core.indoor.world.WorldState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class GodotWorldBridgeTest {

    @Test
    fun commandsQueueAndDrainInOrder() {
        GodotWorldBridge.clear()
        GodotWorldBridge.enqueueLoadWorld(File("/tmp/world_test"))
        GodotWorldBridge.enqueueCamera(CameraMode.HANDLEBAR)
        GodotWorldBridge.enqueueSky(SkySetting(hourOfDay = 17.5, dayOfYear = 180, haze = 0.25))
        GodotWorldBridge.enqueueConfetti()

        val c1 = GodotWorldBridge.pollCommandJson()
        val c2 = GodotWorldBridge.pollCommandJson()
        val c3 = GodotWorldBridge.pollCommandJson()
        val c4 = GodotWorldBridge.pollCommandJson()
        val c5 = GodotWorldBridge.pollCommandJson()

        assertTrue(c1.contains("LOAD_WORLD") && c1.contains("world_test"))
        assertTrue(c2.contains("CAMERA") && c2.contains("HANDLEBAR"))
        assertTrue(c3.contains("SKY") && c3.contains("17.5"))
        assertTrue(c4.contains("CONFETTI"))
        assertEquals("", c5)
    }

    @Test
    fun enqueueWeatherSerializesRainGravelAndSnowFlags() {
        GodotWorldBridge.clear()
        GodotWorldBridge.enqueueWeather(rain = true, gravel = false)

        val obj = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("WEATHER", obj["type"]?.jsonPrimitive?.content)
        assertEquals(true, obj["rain"]?.jsonPrimitive?.boolean)
        assertEquals(false, obj["gravel"]?.jsonPrimitive?.boolean)
        assertEquals(false, obj["snow"]?.jsonPrimitive?.boolean)

        GodotWorldBridge.enqueueWeather(rain = false, gravel = false, snow = true)
        val snowObj = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("WEATHER", snowObj["type"]?.jsonPrimitive?.content)
        assertEquals(false, snowObj["rain"]?.jsonPrimitive?.boolean)
        assertEquals(false, snowObj["gravel"]?.jsonPrimitive?.boolean)
        assertEquals(true, snowObj["snow"]?.jsonPrimitive?.boolean)
        assertEquals("", GodotWorldBridge.pollCommandJson())
    }

    @Test
    fun enqueueSegmentsAndSegmentCompleteSerializeCleanly() {
        GodotWorldBridge.clear()
        val climb = IndoorSegment(
            id = "climb_1_300_750",
            name = "Climb 1",
            startM = 300.0,
            endM = 750.0,
            avgGradePct = 5.6,
            gainM = 25.2,
            isClimb = true,
        )
        val sprint = IndoorSegment(
            id = "sprint_1500_1800",
            name = "Sprint",
            startM = 1500.0,
            endM = 1800.0,
            avgGradePct = 0.2,
            gainM = 0.6,
            isClimb = false,
        )
        val degenerate = IndoorSegment(
            id = "bad",
            name = "Bad",
            startM = 900.0,
            endM = 900.0,
            avgGradePct = 0.0,
            gainM = 0.0,
            isClimb = true,
        )

        GodotWorldBridge.enqueueSegments(listOf(climb, sprint, degenerate))
        val segsCmd = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("SEGMENTS", segsCmd["type"]?.jsonPrimitive?.content)
        val arr = segsCmd["segments"]!!.jsonArray
        assertEquals(2, arr.size)

        val cObj = arr[0].jsonObject
        assertEquals("climb_1_300_750", cObj["id"]?.jsonPrimitive?.content)
        assertEquals("CLIMB", cObj["kind"]?.jsonPrimitive?.content)
        assertEquals(300.0, cObj["startDistM"]!!.jsonPrimitive.double, 1e-9)
        assertEquals(750.0, cObj["endDistM"]!!.jsonPrimitive.double, 1e-9)
        assertEquals("Climb 1", cObj["label"]?.jsonPrimitive?.content)

        val sObj = arr[1].jsonObject
        assertEquals("sprint_1500_1800", sObj["id"]?.jsonPrimitive?.content)
        assertEquals("SPRINT", sObj["kind"]?.jsonPrimitive?.content)
        assertEquals(1500.0, sObj["startDistM"]!!.jsonPrimitive.double, 1e-9)
        assertEquals(1800.0, sObj["endDistM"]!!.jsonPrimitive.double, 1e-9)
        assertEquals("Sprint", sObj["label"]?.jsonPrimitive?.content)

        GodotWorldBridge.enqueueSegmentComplete(climb)
        val completeCmd = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("SEGMENT_COMPLETE", completeCmd["type"]?.jsonPrimitive?.content)
        assertEquals("climb_1_300_750", completeCmd["id"]?.jsonPrimitive?.content)
        assertEquals("CLIMB", completeCmd["kind"]?.jsonPrimitive?.content)
        assertEquals("Climb 1", completeCmd["label"]?.jsonPrimitive?.content)
        assertEquals(750.0, completeCmd["finishDistM"]!!.jsonPrimitive.double, 1e-9)
        assertEquals("", GodotWorldBridge.pollCommandJson())
    }

    @Test
    fun enqueueSkySerializesNightPresetHourAndHaze() {
        GodotWorldBridge.clear()
        GodotWorldBridge.enqueueSky(SkySetting(hourOfDay = 22.3, dayOfYear = SkySetting.DEFAULT.dayOfYear, haze = 0.20))

        val obj = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("SKY", obj["type"]?.jsonPrimitive?.content)
        assertEquals(22.3, obj["hour"]!!.jsonPrimitive.double, 1e-9)
        assertEquals(0.20, obj["haze"]!!.jsonPrimitive.double, 1e-9)
        assertEquals("", GodotWorldBridge.pollCommandJson())
    }

    @Test
    fun enqueueGraphicsSerializesQualitySettings() {
        GodotWorldBridge.clear()
        GodotWorldBridge.enqueueGraphics(
            shadowEnabled = true,
            shadowMaxDistM = 160.0,
            drawDistM = 2200.0,
            resolutionScale = 0.85,
            particlesEnabled = false,
        )

        val obj = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("GRAPHICS", obj["type"]?.jsonPrimitive?.content)
        assertEquals(true, obj["shadows"]?.jsonPrimitive?.boolean)
        assertEquals(160.0, obj["shadowDist"]!!.jsonPrimitive.double, 1e-9)
        assertEquals(2200.0, obj["drawDist"]!!.jsonPrimitive.double, 1e-9)
        assertEquals(0.85, obj["resScale"]!!.jsonPrimitive.double, 1e-9)
        assertEquals(false, obj["particles"]?.jsonPrimitive?.boolean)
        assertEquals("", GodotWorldBridge.pollCommandJson())
    }

    @Test
    fun mapGraphicsSettingsHandlesQualityTiersAndClampsResolution() {
        val low = GodotWorldRenderer.mapGraphicsSettings(RenderSettings.forQuality(IndoorQuality.LOW))
        assertFalse(low.shadowEnabled)
        assertEquals(0.0, low.shadowMaxDistM, 1e-9)
        assertEquals(0.75, low.resolutionScale, 1e-9)
        assertTrue(low.particlesEnabled)

        val standard = GodotWorldRenderer.mapGraphicsSettings(RenderSettings.forQuality(IndoorQuality.MEDIUM))
        assertTrue(standard.shadowEnabled)
        assertEquals(95.0, standard.shadowMaxDistM, 1e-9)
        assertEquals(1800.0, standard.drawDistM, 1e-9)
        assertEquals(1.0, standard.resolutionScale, 1e-9)
        assertTrue(standard.particlesEnabled)

        val high = GodotWorldRenderer.mapGraphicsSettings(RenderTiers.high())
        assertTrue(high.shadowEnabled)
        assertEquals(160.0, high.shadowMaxDistM, 1e-9)
        assertTrue(high.drawDistM > standard.drawDistM)

        val ultra = GodotWorldRenderer.mapGraphicsSettings(RenderTiers.ultra())
        assertTrue(ultra.shadowEnabled)
        assertTrue(ultra.shadowMaxDistM >= high.shadowMaxDistM)
        assertTrue(ultra.drawDistM > high.drawDistM)

        val clamped = GodotWorldRenderer.mapGraphicsSettings(
            RenderSettings.forQuality(IndoorQuality.LOW).copy(resolutionScale = 0.5),
        )
        assertEquals(0.65, clamped.resolutionScale, 1e-9)
        assertFalse(clamped.particlesEnabled)
    }

    @Test
    fun worldStateEncodesRiderGhostPacerAndPack() {
        val state = WorldState(
            timeMs = 12345L,
            rider = ActorState(distM = 420.5, speedMps = 9.5, cadenceRpm = 88.0),
            ghost = ActorState(distM = 400.0, speedMps = 9.0, cadenceRpm = 85.0),
            paused = false,
            pacer = PacerWorldActor(distM = 425.0, speedMps = 9.6, cadenceRpm = 86.0, badgeColorHex = 0xFF10B981),
            packRiders = listOf(
                PacerWorldActor(distM = 422.5, speedMps = 9.6, cadenceRpm = 86.0),
                PacerWorldActor(distM = 428.0, speedMps = 9.6, cadenceRpm = 86.0),
            ),
        )
        val json = GodotWorldBridge.encodeWorldState(state)
        assertTrue(json.contains("\"distM\":420.5"))
        assertTrue(json.contains("\"ghost\""))
        assertTrue(json.contains("\"pacer\""))
        assertTrue(json.contains("\"pack\""))
    }

    @Test
    fun worldStateEncodesTelemetryAndEnvironmentContext() {
        val state = WorldState(
            timeMs = 2000L,
            rider = ActorState(distM = 100.0, speedMps = 8.5, cadenceRpm = 90.0),
            powerW = 245,
            hrBpm = 152,
            ftpW = 260.0,
            draftSavingsPct = 12,
            surface = "GRAVEL",
            gradePct = 4.5,
        )
        val obj = Json.parseToJsonElement(GodotWorldBridge.encodeWorldState(state)).jsonObject
        assertEquals(245, obj["powerW"]?.jsonPrimitive?.int)
        assertEquals(152, obj["hrBpm"]?.jsonPrimitive?.int)
        assertEquals(260.0, obj["ftpW"]!!.jsonPrimitive.double, 1e-9)
        assertEquals(true, obj["drafting"]?.jsonPrimitive?.boolean)
        assertEquals(12, obj["draftSavingsPct"]?.jsonPrimitive?.int)
        assertEquals("GRAVEL", obj["surface"]?.jsonPrimitive?.content)
        assertEquals(4.5, obj["gradePct"]!!.jsonPrimitive.double, 1e-9)

        val thresholdObj = Json.parseToJsonElement(
            GodotWorldBridge.encodeWorldState(state.copy(draftSavingsPct = 5)),
        ).jsonObject
        assertEquals(true, thresholdObj["drafting"]?.jsonPrimitive?.boolean)

        val noDraftOrSensorsObj = Json.parseToJsonElement(
            GodotWorldBridge.encodeWorldState(
                WorldState(
                    timeMs = 2100L,
                    rider = ActorState(distM = 108.5, speedMps = 8.5, cadenceRpm = 90.0),
                    draftSavingsPct = 4,
                ),
            ),
        ).jsonObject
        assertFalse("powerW" in noDraftOrSensorsObj)
        assertFalse("hrBpm" in noDraftOrSensorsObj)
        assertEquals(false, noDraftOrSensorsObj["drafting"]?.jsonPrimitive?.boolean)
        assertEquals(4, noDraftOrSensorsObj["draftSavingsPct"]?.jsonPrimitive?.int)
    }

    @Test
    fun worldStateDefaultsAndEncodesWorkoutTargetAndRemainingSec() {
        val defaultState = WorldState(
            timeMs = 1000L,
            rider = ActorState(distM = 50.0, speedMps = 8.0, cadenceRpm = 85.0),
        )
        assertEquals(0, defaultState.workoutTargetW)
        assertEquals(0, defaultState.workoutRemainingSec)

        val defaultObj = Json.parseToJsonElement(GodotWorldBridge.encodeWorldState(defaultState)).jsonObject
        assertEquals(0, defaultObj["workoutTargetW"]?.jsonPrimitive?.int)
        assertEquals(0, defaultObj["workoutRemainingSec"]?.jsonPrimitive?.int)

        val workoutState = defaultState.copy(
            powerW = 248,
            workoutTargetW = 250,
            workoutRemainingSec = 185,
        )
        val workoutObj = Json.parseToJsonElement(GodotWorldBridge.encodeWorldState(workoutState)).jsonObject
        assertEquals(248, workoutObj["powerW"]?.jsonPrimitive?.int)
        assertEquals(250, workoutObj["workoutTargetW"]?.jsonPrimitive?.int)
        assertEquals(185, workoutObj["workoutRemainingSec"]?.jsonPrimitive?.int)

        val clampedObj = Json.parseToJsonElement(
            GodotWorldBridge.encodeWorldState(
                defaultState.copy(workoutTargetW = -20, workoutRemainingSec = -5),
            ),
        ).jsonObject
        assertEquals(0, clampedObj["workoutTargetW"]?.jsonPrimitive?.int)
        assertEquals(0, clampedObj["workoutRemainingSec"]?.jsonPrimitive?.int)
    }

    @Test
    fun worldStateDefaultsAndEncodesGhostActiveAndSignedDeltaSec() {
        val defaultState = WorldState(
            timeMs = 1000L,
            rider = ActorState(distM = 50.0, speedMps = 8.0, cadenceRpm = 85.0),
        )
        assertFalse(defaultState.ghostActive)
        assertEquals(0, defaultState.ghostDeltaSec)

        val defaultObj = Json.parseToJsonElement(GodotWorldBridge.encodeWorldState(defaultState)).jsonObject
        assertEquals(false, defaultObj["ghostActive"]?.jsonPrimitive?.boolean)
        assertEquals(0, defaultObj["ghostDeltaSec"]?.jsonPrimitive?.int)

        val aheadObj = Json.parseToJsonElement(
            GodotWorldBridge.encodeWorldState(
                defaultState.copy(
                    ghost = ActorState(distM = 18.0, speedMps = 8.0, cadenceRpm = 85.0),
                    ghostActive = true,
                    ghostDeltaSec = 4,
                ),
            ),
        ).jsonObject
        assertEquals(true, aheadObj["ghostActive"]?.jsonPrimitive?.boolean)
        assertEquals(4, aheadObj["ghostDeltaSec"]?.jsonPrimitive?.int)

        val behindObj = Json.parseToJsonElement(
            GodotWorldBridge.encodeWorldState(
                defaultState.copy(
                    ghost = ActorState(distM = 66.0, speedMps = 8.0, cadenceRpm = 85.0),
                    ghostActive = true,
                    ghostDeltaSec = -2,
                ),
            ),
        ).jsonObject
        assertEquals(true, behindObj["ghostActive"]?.jsonPrimitive?.boolean)
        assertEquals(-2, behindObj["ghostDeltaSec"]?.jsonPrimitive?.int)
    }

    @Test
    fun projectGodotDisablesBlueBootSplashLogo() {
        val text = readAssetText("project.godot")
        assertTrue("boot_splash/show_image=false" in text, "boot_splash/show_image=false fehlt in project.godot")
        assertTrue("boot_splash/fullsize=false" in text, "boot_splash/fullsize=false fehlt in project.godot")
        assertTrue(
            "boot_splash/bg_color=Color(0.06, 0.08, 0.11, 1)" in text,
            "Dunkler neutraler boot_splash/bg_color fehlt in project.godot",
        )
    }

    @Test
    fun worldControllerDeclaresModularVillageStreetlights() {
        val script = readAssetText("scripts/world_controller.gd")
        assertTrue("const STREETLIGHT_POOL_SIZE: int = 6" in script)
        assertTrue("func _setup_streetlights()" in script)
        assertTrue("func _update_streetlights(p_pos: Vector3)" in script)
        assertTrue("func _sync_streetlight_atmosphere()" in script)
        assertTrue("func _sync_streetlight_quality(" in script)
        assertTrue("func _register_tile_streetlights(" in script)
        assertTrue("current_building_night" in script)
        assertTrue("OmniLight3D.new()" in script)
    }

    @Test
    fun worldControllerDeclaresSegmentGatesKmMarkersAndWinterSnowfall() {
        val script = readAssetText("scripts/world_controller.gd")
        assertTrue("\"SEGMENTS\":" in script)
        assertTrue("\"SEGMENT_COMPLETE\":" in script)
        assertTrue("const GATE_WINDOW_AHEAD_M: float = 750.0" in script)
        assertTrue("const KM_POOL_SIZE: int = 6" in script)
        assertTrue("func _apply_segments_command(" in script)
        assertTrue("func _update_segment_gates_window(" in script)
        assertTrue("func _create_segment_gate_node(" in script)
        assertTrue("func _trigger_segment_finish_confetti(" in script)
        assertTrue("func _setup_km_markers()" in script)
        assertTrue("func _update_km_markers(" in script)
        assertTrue("func _is_winter_active()" in script)
        assertTrue("func _sync_snow_particles()" in script)
        assertTrue("func _update_snow_particles(" in script)
        assertTrue("snow_particles = CPUParticles3D.new()" in script)
        assertTrue("segment_confetti_particles = CPUParticles3D.new()" in script)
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
