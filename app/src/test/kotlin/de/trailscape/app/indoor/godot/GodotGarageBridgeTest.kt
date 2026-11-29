package de.trailscape.app.indoor.godot

import de.trailscape.core.garage.BikeAccessory
import de.trailscape.core.garage.FramePattern
import de.trailscape.core.garage.GarageCatalog
import de.trailscape.core.garage.GaragePalettes
import de.trailscape.core.garage.HelmetStyle
import de.trailscape.core.garage.JerseyPattern
import de.trailscape.core.garage.RiderAvatar
import de.trailscape.core.garage.RiderZone
import de.trailscape.core.garage.WheelStyle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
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
        assertEquals(0.0, obj["offsetX"]!!.jsonPrimitive.double, 1e-6)
        assertEquals(0.0, obj["offsetY"]!!.jsonPrimitive.double, 1e-6)
        assertEquals("", GodotWorldBridge.pollCommandJson())
    }

    @Test
    fun enqueueGarageModeSerializesClampsAndSanitizesFramingOffsets() {
        GodotWorldBridge.clear()
        GodotWorldBridge.enqueueGarageMode(
            enabled = true,
            orbitDeg = 18f,
            darkTheme = true,
            offsetX = -0.24f,
            offsetY = 0.25f,
        )
        GodotWorldBridge.enqueueGarageMode(
            enabled = true,
            orbitDeg = 18f,
            darkTheme = false,
            offsetX = -1.2f,
            offsetY = 0.9f,
        )
        GodotWorldBridge.enqueueGarageMode(
            enabled = true,
            orbitDeg = 18f,
            darkTheme = false,
            offsetX = Float.NaN,
            offsetY = Float.POSITIVE_INFINITY,
        )

        val normal = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals(-0.24, normal["offsetX"]!!.jsonPrimitive.double, 1e-5)
        assertEquals(0.25, normal["offsetY"]!!.jsonPrimitive.double, 1e-5)

        val clamped = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals(-0.45, clamped["offsetX"]!!.jsonPrimitive.double, 1e-5)
        assertEquals(0.45, clamped["offsetY"]!!.jsonPrimitive.double, 1e-5)

        val sanitized = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals(0.0, sanitized["offsetX"]!!.jsonPrimitive.double, 1e-6)
        assertEquals(0.0, sanitized["offsetY"]!!.jsonPrimitive.double, 1e-6)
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

    @Test
    fun enqueueAvatarSerializesRealBikeLiveryWheelsHelmetAndAccessories() {
        GodotWorldBridge.clear()
        val bianchi = GarageCatalog.findBike(GarageCatalog.BIANCHI_IMPULSO_PRO_ID)!!
        val fox = GarageCatalog.findHelmet("fox_speedframe_pro")!!
        val kit = GarageCatalog.findJersey("gravel_terra_camo")!!

        val avatar = GarageCatalog.applyJersey(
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
            ),
        )

        GodotWorldBridge.enqueueAvatar(avatar)
        val obj = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("AVATAR", obj["type"]?.jsonPrimitive?.content)
        assertEquals(RiderZone.entries.size, obj["colors"]!!.jsonObject.size)

        assertEquals(GarageCatalog.BIANCHI_IMPULSO_PRO_ID, obj["bikeModelId"]?.jsonPrimitive?.content)
        assertEquals(FramePattern.TERRA_CAMO.id, obj["framePattern"]?.jsonPrimitive?.content)
        assertEquals(FramePattern.TERRA_CAMO.shaderPatternType, obj["framePatternType"]?.jsonPrimitive?.int)
        assertEquals("#5FD1C5", obj["frameAccentHex"]?.jsonPrimitive?.content)
        assertEquals("#B35737", obj["frameTertiaryHex"]?.jsonPrimitive?.content)

        assertEquals("fox_speedframe_pro", obj["helmetModelId"]?.jsonPrimitive?.content)
        assertEquals(HelmetStyle.TRAIL_VISOR.id, obj["helmetStyle"]?.jsonPrimitive?.content)

        assertEquals("gravel_terra_camo", obj["jerseyModelId"]?.jsonPrimitive?.content)
        assertEquals(JerseyPattern.TERRA_CAMO.id, obj["jerseyPattern"]?.jsonPrimitive?.content)
        assertEquals(JerseyPattern.TERRA_CAMO.shaderPatternType, obj["jerseyPatternType"]?.jsonPrimitive?.int)
        assertEquals("#5FD1C5", obj["jerseyAccentHex"]?.jsonPrimitive?.content)
        assertEquals("#B35737", obj["jerseyTertiaryHex"]?.jsonPrimitive?.content)

        assertEquals(WheelStyle.GRAVEL_TANWALL.id, obj["wheelStyle"]?.jsonPrimitive?.content)
        val accessories = obj["accessories"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("frame_bag", "dual_bottles", "radar_light"), accessories)
        assertEquals("", GodotWorldBridge.pollCommandJson())
    }
}
