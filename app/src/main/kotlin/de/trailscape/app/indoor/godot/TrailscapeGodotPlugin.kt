package de.trailscape.app.indoor.godot

import org.godotengine.godot.Godot
import org.godotengine.godot.plugin.GodotPlugin
import org.godotengine.godot.plugin.UsedByGodot

/**
 * Godot-4-Android-Plugin (`Engine.get_singleton("TrailscapeBridge")`).
 *
 * Wird von `MainActivity.getHostPlugins(godot)` registriert und verbindet das
 * GDScript `res://scripts/world_controller.gd` mit [GodotWorldBridge].
 */
class TrailscapeGodotPlugin(godot: Godot) : GodotPlugin(godot) {

    override fun getPluginName(): String = "TrailscapeBridge"

    @UsedByGodot
    fun pollCommandJson(): String = GodotWorldBridge.pollCommandJson()

    @UsedByGodot
    fun pollStateJson(): String = GodotWorldBridge.pollStateJson()

    @UsedByGodot
    fun notifyEngineReady(gpuAdapter: String) {
        GodotWorldBridge.onEngineReady(gpuAdapter)
    }

    @UsedByGodot
    fun notifyWorldReady() {
        GodotWorldBridge.onWorldReady()
    }

    @UsedByGodot
    fun notifyFailure(kind: String, detail: String) {
        GodotWorldBridge.onFailure(kind, detail)
    }

    @UsedByGodot
    fun notifyStats(fps: Double, loadedTiles: Int) {
        GodotWorldBridge.onStats(fps, loadedTiles)
    }
}
