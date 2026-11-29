package de.trailscape.app.indoor.godot

import de.trailscape.core.garage.RiderAvatar
import de.trailscape.core.indoor.world.ActorState
import de.trailscape.core.indoor.world.RenderDeviceInfo
import de.trailscape.core.indoor.world.RenderFailure
import de.trailscape.core.indoor.world.RenderStats
import de.trailscape.core.indoor.world.WorldRendererListener
import de.trailscape.core.indoor.world.WorldState
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class GodotTransitionSafetyTest {

    @AfterTest
    fun tearDown() {
        GodotWorldBridge.clear()
    }

    @Test
    fun garageToRideToGarageOwnerHandoffNeverDropsGarageExitOrMixesListeners() {
        GodotWorldBridge.clear()
        val garageOwner = Any()
        val rideOwner = Any()
        val garageOwnerReopened = Any()

        var garageReadyCount = 0
        var rideReadyCount = 0

        // 1. Garage opens: claims owner, sets listener, enqueues AVATAR & GARAGE_MODE(true)
        GodotWorldBridge.claimOwner(garageOwner)
        GodotWorldBridge.setListener(
            object : WorldRendererListener {
                override fun onReady(info: RenderDeviceInfo) {
                    garageReadyCount++
                }

                override fun onLoading(loadedTiles: Int, neededTiles: Int) = Unit
                override fun onTileFailed(tileId: String, detail: String) = Unit
                override fun onFailure(failure: RenderFailure, detail: String) = Unit
                override fun onStats(stats: RenderStats) = Unit
            },
            owner = garageOwner,
        )
        GodotWorldBridge.enqueueGarageMode(enabled = true, orbitDeg = 28f, darkTheme = true)
        assertEquals("GARAGE_MODE", Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject["type"]?.jsonPrimitive?.content)

        // 2. Garage disposes: releases owner + enqueues GARAGE_MODE(false)
        GodotWorldBridge.releaseOwner(garageOwner)
        GodotWorldBridge.enqueueGarageMode(enabled = false)

        // 3. Ride renderer immediately claims owner, sets listener, enqueues LOAD_WORLD + AVATAR
        GodotWorldBridge.claimOwner(rideOwner)
        GodotWorldBridge.setListener(
            object : WorldRendererListener {
                override fun onReady(info: RenderDeviceInfo) {
                    rideReadyCount++
                }

                override fun onLoading(loadedTiles: Int, neededTiles: Int) = Unit
                override fun onTileFailed(tileId: String, detail: String) = Unit
                override fun onFailure(failure: RenderFailure, detail: String) = Unit
                override fun onStats(stats: RenderStats) = Unit
            },
            owner = rideOwner,
        )
        GodotWorldBridge.enqueueLoadWorld(File("/tmp/test_route"))
        GodotWorldBridge.enqueueAvatar(RiderAvatar.DEFAULT)

        // GARAGE_MODE(false) must NOT have been dropped by claimOwner
        val cmd1 = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        val cmd2 = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        val cmd3 = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("GARAGE_MODE", cmd1["type"]?.jsonPrimitive?.content)
        assertEquals(false, cmd1["enabled"]?.jsonPrimitive?.boolean)
        assertEquals("LOAD_WORLD", cmd2["type"]?.jsonPrimitive?.content)
        assertEquals("AVATAR", cmd3["type"]?.jsonPrimitive?.content)
        assertEquals("", GodotWorldBridge.pollCommandJson())

        // Ready callback reaches ride listener only
        GodotWorldBridge.onWorldReady()
        assertEquals(0, garageReadyCount)
        assertEquals(1, rideReadyCount)

        // 4. Ride pushes telemetry, then releases owner -> stale state cleared
        GodotWorldBridge.pushState(
            WorldState(
                timeMs = 10_000L,
                rider = ActorState(distM = 123.0, speedMps = 9.0, cadenceRpm = 88.0),
            ),
        )
        assertTrue(GodotWorldBridge.pollStateJson().isNotEmpty())
        GodotWorldBridge.releaseOwner(rideOwner)
        assertEquals("", GodotWorldBridge.pollStateJson())

        // 5. Garage re-opens cleanly
        GodotWorldBridge.claimOwner(garageOwnerReopened)
        GodotWorldBridge.enqueueGarageMode(enabled = true, orbitDeg = 15f, darkTheme = false)
        val reopen = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("GARAGE_MODE", reopen["type"]?.jsonPrimitive?.content)
        assertEquals(true, reopen["enabled"]?.jsonPrimitive?.boolean)
        assertEquals("", GodotWorldBridge.pollCommandJson())
    }

    @Test
    fun claimOwnerOverPreviousOwnerSynthesizesOrPreservesGarageExitAndDropsStaleOrbitCommands() {
        GodotWorldBridge.clear()
        val garageOwner = Any()
        val rideOwner = Any()

        GodotWorldBridge.claimOwner(garageOwner)
        GodotWorldBridge.enqueueGarageMode(enabled = true, orbitDeg = 28f, darkTheme = false)
        GodotWorldBridge.enqueueGarageMode(enabled = true, orbitDeg = 35f, darkTheme = false)

        // Ride claims ownership before garage released
        GodotWorldBridge.claimOwner(rideOwner)
        GodotWorldBridge.enqueueLoadWorld(File("/tmp/test_route_2"))

        val first = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        val second = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("GARAGE_MODE", first["type"]?.jsonPrimitive?.content)
        assertEquals(false, first["enabled"]?.jsonPrimitive?.boolean)
        assertEquals("LOAD_WORLD", second["type"]?.jsonPrimitive?.content)
        assertEquals("", GodotWorldBridge.pollCommandJson())

        // Late releaseOwner from garage must not clear rideOwner's queue
        GodotWorldBridge.enqueueAvatar(RiderAvatar.DEFAULT)
        GodotWorldBridge.releaseOwner(garageOwner)
        val afterLateRelease = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("AVATAR", afterLateRelease["type"]?.jsonPrimitive?.content)
    }

    @Test
    fun worldControllerScriptSatisfiesTransitionAndRecursionSafetyInvariants() {
        val candidates = listOf(
            File("src/main/assets/scripts/world_controller.gd"),
            File("app/src/main/assets/scripts/world_controller.gd"),
        )
        val scriptFile = candidates.firstOrNull { it.isFile }
            ?: error("world_controller.gd nicht gefunden (geprueft: ${candidates.joinToString()})")
        val lines = scriptFile.readLines(Charsets.UTF_8)
        val fullText = lines.joinToString("\n")

        // Tab-only indentation (no leading spaces or mixed tab/space indentation on any line)
        val spaceIndented = lines.mapIndexedNotNull { idx, line ->
            val leading = line.takeWhile { it == '\t' || it == ' ' }
            if (' ' in leading) idx + 1 else null
        }
        assertTrue(
            spaceIndented.isEmpty(),
            "world_controller.gd darf keine space-eingerueckten Zeilen enthalten: $spaceIndented",
        )

        // _load_world and _load_test_scene must cleanly exit garage mode and log cleanup
        val loadWorldBody = extractGdFunction(fullText, "_load_world")
        val loadTestBody = extractGdFunction(fullText, "_load_test_scene")
        val cleanHelperBody = extractGdFunction(fullText, "_ensure_world_transition_clean")
        val exitGarageBody = extractGdFunction(fullText, "_exit_garage_mode")

        assertTrue("_ensure_world_transition_clean()" in loadWorldBody)
        assertTrue("_ensure_world_transition_clean()" in loadTestBody)
        assertTrue("_exit_garage_mode()" in cleanHelperBody)
        assertTrue("TrailscapeGodot: garage->world cleanup ok" in exitGarageBody)
        assertTrue("TrailscapeGodot: garage->world cleanup ok" in cleanHelperBody)

        // All recursive scene-tree walkers must have depth cap + is_instance_valid(node)
        val recursiveWalkers = listOf(
            "_collect_tree_meshes",
            "_enhance_tile_materials",
            "_scan_tile_tree_nodes",
            "_prepare_rider_materials",
            "_find_animation_player",
            "_find_node_by_name",
            "_collect_tile_veg_meshes",
            "_scan_tile_lamp_nodes",
            "_collect_tile_props_meshes",
            "_collect_tile_building_meshes",
        )
        for (fn in recursiveWalkers) {
            val body = extractGdFunction(fullText, fn)
            assertTrue("depth: int = 0" in body, "$fn fehlt depth: int = 0 Parameter")
            assertTrue("depth > 24" in body, "$fn fehlt depth > 24 Rekursions-Cap")
            assertTrue("is_instance_valid(node)" in body, "$fn fehlt is_instance_valid(node) Guard")
        }

        // Mesh surface_get_arrays triangle index bounds checks
        for (fn in listOf("_extract_tile_veg_lookup", "_detect_props_lamps")) {
            val body = extractGdFunction(fullText, fn)
            assertTrue("surface_get_arrays" in body, "$fn sollte surface_get_arrays verwenden")
            assertTrue("i0 >= verts.size()" in body && "i1 >= verts.size()" in body && "i2 >= verts.size()" in body, "$fn fehlt Vertex-Index-Bounds-Guard")
            assertTrue("i0 < 0" in body && "i1 < 0" in body && "i2 < 0" in body, "$fn fehlt negativer Index-Guard")
        }

        // Building cells must also validate array sizes before vertex iteration
        val buildingCellsBody = extractGdFunction(fullText, "_collect_tile_building_cells")
        assertTrue("arrays.is_empty() or arrays.size() <= Mesh.ARRAY_VERTEX" in buildingCellsBody)

        // Vegetation & tile unloading must clean up owner vegetation entries before freeing tile
        val streamTilesBody = extractGdFunction(fullText, "_stream_tiles")
        assertTrue("_drop_vegetation_for_owner" in streamTilesBody)
        assertFalse("var node: Node3D = loaded_tiles[tid]" in streamTilesBody)
    }

    private fun extractGdFunction(source: String, funcName: String): String {
        val marker = "func $funcName("
        val start = source.indexOf(marker)
        assertTrue(start >= 0, "Funktion $funcName nicht gefunden")
        val nextFunc = source.indexOf("\nfunc ", start + marker.length)
        return if (nextFunc >= 0) source.substring(start, nextFunc) else source.substring(start)
    }
}
