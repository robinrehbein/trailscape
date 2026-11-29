package de.trailscape.app.indoor.godot

import de.trailscape.core.garage.GaragePalettes
import de.trailscape.core.garage.JerseyPattern
import de.trailscape.core.garage.RiderAvatar
import de.trailscape.core.garage.RiderZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class GodotGarageBridgeTest {

    @Test
    fun enqueueGarageModeSerializesDefaultParameters() {
        GodotWorldBridge.clear()
        GodotWorldBridge.enqueueGarageMode(enabled = true)

        val obj = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("GARAGE_MODE", obj["type"]?.jsonPrimitive?.content)
        assertEquals(true, obj["enabled"]?.jsonPrimitive?.boolean)
        assertEquals(28.0, obj["orbitDeg"]!!.jsonPrimitive.double, 1e-6)
        assertEquals(false, obj["darkTheme"]?.jsonPrimitive?.boolean)
        assertEquals("", GodotWorldBridge.pollCommandJson())
    }

    @Test
    fun enqueueGarageModeSerializesCustomOrbitAndDarkThemeAndExit() {
        GodotWorldBridge.clear()
        GodotWorldBridge.enqueueGarageMode(enabled = true, orbitDeg = -55.5f, darkTheme = true)
        GodotWorldBridge.enqueueGarageMode(enabled = false, orbitDeg = 0f, darkTheme = false)

        val enterObj = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("GARAGE_MODE", enterObj["type"]?.jsonPrimitive?.content)
        assertEquals(true, enterObj["enabled"]?.jsonPrimitive?.boolean)
        assertEquals(-55.5, enterObj["orbitDeg"]!!.jsonPrimitive.double, 1e-5)
        assertEquals(true, enterObj["darkTheme"]?.jsonPrimitive?.boolean)

        val exitObj = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("GARAGE_MODE", exitObj["type"]?.jsonPrimitive?.content)
        assertEquals(false, exitObj["enabled"]?.jsonPrimitive?.boolean)
        assertEquals(0.0, exitObj["orbitDeg"]!!.jsonPrimitive.double, 1e-6)
        assertEquals(false, exitObj["darkTheme"]?.jsonPrimitive?.boolean)
        assertEquals("", GodotWorldBridge.pollCommandJson())
    }

    @Test
    fun enqueueGarageModeSanitizesNonFiniteOrbitAngles() {
        GodotWorldBridge.clear()
        GodotWorldBridge.enqueueGarageMode(enabled = true, orbitDeg = Float.NaN, darkTheme = true)
        GodotWorldBridge.enqueueGarageMode(enabled = true, orbitDeg = Float.POSITIVE_INFINITY, darkTheme = false)

        val first = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals(28.0, first["orbitDeg"]!!.jsonPrimitive.double, 1e-6)

        val second = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals(28.0, second["orbitDeg"]!!.jsonPrimitive.double, 1e-6)
        assertEquals("", GodotWorldBridge.pollCommandJson())
    }

    @Test
    fun enqueueAvatarAndGarageModeDrainInFifoOrderWithAllRiderZones() {
        GodotWorldBridge.clear()
        val avatar = RiderAvatar(
            jersey = GaragePalettes.BLUE.srgb,
            jerseyAccent = GaragePalettes.YELLOW.srgb,
            pattern = JerseyPattern.BAND,
            helmet = GaragePalettes.RED.srgb,
            frame = GaragePalettes.GREEN.srgb,
        )
        GodotWorldBridge.enqueueAvatar(avatar)
        GodotWorldBridge.enqueueGarageMode(enabled = true, orbitDeg = 42f, darkTheme = true)

        val avatarObj = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("AVATAR", avatarObj["type"]?.jsonPrimitive?.content)
        val colors = avatarObj["colors"]!!.jsonObject
        assertEquals(RiderZone.entries.size, colors.size)
        for (zone in RiderZone.entries) {
            val rgb = colors[zone.materialName]!!.jsonArray
            assertEquals(3, rgb.size)
            assertTrue(rgb.all { it.jsonPrimitive.double in 0.0..1.0 })
        }

        val garageObj = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("GARAGE_MODE", garageObj["type"]?.jsonPrimitive?.content)
        assertEquals(42.0, garageObj["orbitDeg"]!!.jsonPrimitive.double, 1e-6)
        assertEquals("", GodotWorldBridge.pollCommandJson())
    }
}
