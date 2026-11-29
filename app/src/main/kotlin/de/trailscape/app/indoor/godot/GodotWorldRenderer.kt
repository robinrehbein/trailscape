package de.trailscape.app.indoor.godot

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.trailscape.app.indoor.render.loadOwnAvatar
import de.trailscape.core.garage.RiderLook
import de.trailscape.core.indoor.world.CameraMode
import de.trailscape.core.indoor.world.RenderFailure
import de.trailscape.core.indoor.world.RenderSettings
import de.trailscape.core.indoor.world.SkySetting
import de.trailscape.core.indoor.world.WorldManifest
import de.trailscape.core.indoor.world.WorldRenderer
import de.trailscape.core.indoor.world.WorldRendererListener
import de.trailscape.core.indoor.world.WorldState
import de.trailscape.core.indoor.world.WorldTrack
import java.io.File

/**
 * # Godot-4-Umsetzung von [WorldRenderer]
 *
 * Drop-in-Ersatz fuer `FilamentWorldRenderer`, angetrieben von der eingebetteten
 * Godot-4-Game-Engine (`org.godotengine:godot:4.4.1.stable`).
 *
 * Hält die letzte geladene Welt und leitet alle Steuerbefehle (Welt, Testszene,
 * Kamera, Himmel, Live-Zustand von Fahrer/Geist/RoboPacer/Peloton) ueber
 * [GodotWorldBridge] an `res://scripts/world_controller.gd` weiter.
 */
internal class GodotWorldRenderer(
    private val context: Context,
) : WorldRenderer {
    var fallbackTrack: WorldTrack? by mutableStateOf(null)
        private set

    var failure: RenderFailure? by mutableStateOf(null)
        private set

    private var lastState: WorldState? = null
    private var destroyed = false

    init {
        GodotWorldBridge.claimOwner(this)
    }

    override fun setListener(listener: WorldRendererListener?) {
        GodotWorldBridge.setListener(listener, owner = this)
    }

    override fun loadWorld(worldDir: File, manifest: WorldManifest) {
        if (destroyed) return
        fallbackTrack = manifest.track
        pushAvatarColors()
        GodotWorldBridge.enqueueLoadWorld(worldDir)
    }

    override fun loadTestScene() {
        if (destroyed) return
        pushAvatarColors()
        GodotWorldBridge.enqueueLoadTestScene()
    }

    private fun pushAvatarColors() {
        val avatar = loadOwnAvatar(context)
        val map = RiderLook.zoneColors(avatar).entries.associate { (zone, srgb) -> zone.materialName to srgb }
        GodotWorldBridge.enqueueAvatar(map)
    }

    override fun unloadWorld() {
        if (destroyed) return
        fallbackTrack = null
        GodotWorldBridge.clear()
    }

    override fun setState(state: WorldState) {
        if (destroyed) return
        lastState = state
        GodotWorldBridge.pushState(state)
    }

    override fun setCamera(mode: CameraMode) {
        if (destroyed) return
        GodotWorldBridge.enqueueCamera(mode)
    }

    override fun setSky(sky: SkySetting) {
        if (destroyed) return
        GodotWorldBridge.enqueueSky(sky)
    }

    override fun setSettings(settings: RenderSettings) {
        // Godot-Qualitaet wird in project.godot / WorldEnvironment gefuehrt.
    }

    override fun pause() {
        lastState?.let { GodotWorldBridge.pushState(it.copy(paused = true)) }
    }

    override fun resume() {
        lastState?.let { GodotWorldBridge.pushState(it.copy(paused = false)) }
    }

    override fun destroy() {
        if (destroyed) return
        destroyed = true
        GodotWorldBridge.releaseOwner(this)
    }

    fun triggerConfetti() {
        if (!destroyed) GodotWorldBridge.enqueueConfetti()
    }

    fun setWeather(rain: Boolean, gravel: Boolean = false) {
        if (!destroyed) GodotWorldBridge.enqueueWeather(rain, gravel)
    }

    companion object {
        private const val PREFS_NAME = "trailscape.indoor.engine"
        private const val KEY_USE_GODOT = "use_godot_engine"

        /** Standardmaessig aktiv: Godot 4 als 3D-Game-Engine (ueber Einstellungen umschaltbar). */
        fun isEnabled(context: Context): Boolean =
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_USE_GODOT, true)

        fun setEnabled(context: Context, enabled: Boolean) {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_USE_GODOT, enabled)
                .apply()
        }
    }
}
