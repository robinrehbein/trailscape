package de.trailscape.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Stellt sicher, dass `app/proguard-rules.pro` die fuer einen minifizierten
 * Release-Build (R8) kritischen Keep-Regeln fuer Godot 4, Filament/gltfio,
 * BRouter und Bridge-/Persistenz-Enums enthaelt und keine pauschalen
 * Wildcard-Hacks eingefuehrt werden.
 */
class ReleaseProguardRulesTest {

    private fun readActiveRules(): String {
        val candidates = listOf(File("proguard-rules.pro"), File("app/proguard-rules.pro"))
        val file = candidates.firstOrNull { it.isFile }
            ?: error("proguard-rules.pro nicht gefunden (geprueft: ${candidates.joinToString()})")
        return file.readLines(Charsets.UTF_8)
            .map { line -> line.substringBefore('#').trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    @Test
    fun keepsStacktraceAttributes() {
        val rules = readActiveRules()
        assertTrue("-keepattributes SourceFile,LineNumberTable" in rules, "SourceFile/LineNumberTable fehlt")
        assertTrue("-renamesourcefileattribute SourceFile" in rules, "renamesourcefileattribute fehlt")
    }

    @Test
    fun keepsGodotEngineFragmentHostAndUsedByGodotPlugin() {
        val rules = readActiveRules()
        assertTrue(
            "org.godotengine.godot.**" in rules,
            "Godot-Engine-Klassen (org.godotengine.godot.**) muessen behalten werden",
        )
        assertTrue(
            "org.godotengine.godot.GodotFragment" in rules,
            "GodotFragment-Keep-Regel fehlt",
        )
        assertTrue(
            "org.godotengine.godot.GodotHost" in rules,
            "GodotHost-Interface-Keep-Regel fehlt",
        )
        assertTrue(
            "org.godotengine.godot.plugin.UsedByGodot" in rules,
            "@UsedByGodot-Annotation muss erhalten bleiben",
        )
        assertTrue(
            "org.godotengine.godot.plugin.GodotPlugin" in rules,
            "GodotPlugin-Subklassen-Regel fehlt",
        )
        assertTrue(
            "de.trailscape.app.indoor.godot.TrailscapeGodotPlugin" in rules,
            "TrailscapeGodotPlugin muss fuer JNI/Reflection erhalten bleiben",
        )
    }

    @Test
    fun keepsFilamentAndGltfioJniEntryPoints() {
        val rules = readActiveRules()
        assertTrue(
            "de.trailscape.app.indoor.render.WorldMaterialProvider" in rules,
            "WorldMaterialProvider-JNI-Regel fehlt",
        )
        assertTrue(
            "com.google.android.filament.MaterialInstance" in rules && "getNativeObject()" in rules,
            "MaterialInstance.getNativeObject()-Regel fehlt",
        )
        assertTrue(
            "com.google.android.filament.Material" in rules && "getNativeObject()" in rules,
            "Material.getNativeObject()-Regel fehlt",
        )
        assertTrue(
            "com.google.android.filament.Renderer\$FrameInfo" in rules,
            "Renderer\$FrameInfo-Feldregel fuer getFrameInfoHistory fehlt",
        )
    }

    @Test
    fun keepsBrouterAndBridgePersistedEnums() {
        val rules = readActiveRules()
        listOf(
            "btools.router.StdModel",
            "btools.router.KinematicModel",
            "btools.router.KinematicNoCostModel",
            "de.trailscape.core.indoor.world.RenderFailure",
            "de.trailscape.core.indoor.world.CameraMode",
            "de.trailscape.core.indoor.SurfaceKind",
            "de.trailscape.core.BikeType",
            "de.trailscape.core.ComponentKind",
            "de.trailscape.core.indoor.WorkoutCategory",
            "de.trailscape.core.indoor.ErgStepKind",
            "de.trailscape.app.ui.rides.RideKindFilter",
        ).forEach { fqcn ->
            assertTrue(fqcn in rules, "Keep-Regel fuer $fqcn fehlt in proguard-rules.pro")
        }
    }

    @Test
    fun avoidsOverlyBroadGlobalWildcardKeepHacks() {
        val lines = readActiveRules().lines()
        val broadKeep = Regex("""^-keep\s+class\s+\*+(\s|\{|$)""")
        lines.forEach { line ->
            assertFalse(
                broadKeep.containsMatchIn(line),
                "Ueberbreite globale Keep-Regel unzulaessig: $line",
            )
        }
    }
}
