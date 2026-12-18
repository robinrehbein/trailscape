package de.trailscape.app.indoor.godot

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.trailscape.app.data.GameMetaStore
import de.trailscape.app.indoor.IndoorSegment
import de.trailscape.app.indoor.render.loadOwnAvatar
import de.trailscape.core.indoor.world.CameraMode
import de.trailscape.core.indoor.world.RenderDeviceInfo
import de.trailscape.core.indoor.world.RenderFailure
import de.trailscape.core.indoor.world.RenderSettings
import de.trailscape.core.indoor.world.RenderStats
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
    context: Context,
) : WorldRenderer {
    private val appContext = context.applicationContext ?: context

    var fallbackTrack: WorldTrack? by mutableStateOf(null)
        private set

    var failure: RenderFailure? by mutableStateOf(null)
        private set

    var engineReady: Boolean by mutableStateOf(false)
        private set

    var worldReady: Boolean by mutableStateOf(false)
        private set

    @Volatile private var externalListener: WorldRendererListener? = null
    @Volatile private var lastState: WorldState? = null
    @Volatile private var lastCamera: CameraMode? = null
    @Volatile private var lastSky: SkySetting? = null
    @Volatile private var lastSkyMode: String? = null
    @Volatile private var lastRain: Boolean = false
    @Volatile private var lastGravel: Boolean = false
    @Volatile private var lastSnow: Boolean = false
    @Volatile private var lastSegments: List<IndoorSegment>? = null
    @Volatile private var lastSettings: RenderSettings? = null
    @Volatile private var destroyed = false

    private val bridgeListener = object : WorldRendererListener {
        override fun onReady(info: RenderDeviceInfo) {
            if (destroyed) return
            engineReady = true
            worldReady = true
            externalListener?.onReady(info)
        }

        override fun onLoading(loadedTiles: Int, neededTiles: Int) {
            if (destroyed) return
            engineReady = true
            externalListener?.onLoading(loadedTiles, neededTiles)
        }

        override fun onTileFailed(tileId: String, detail: String) {
            if (destroyed) return
            externalListener?.onTileFailed(tileId, detail)
        }

        override fun onFailure(failure: RenderFailure, detail: String) {
            if (destroyed) return
            this@GodotWorldRenderer.failure = failure
            externalListener?.onFailure(failure, detail)
        }

        override fun onStats(stats: RenderStats) {
            if (destroyed) return
            engineReady = true
            externalListener?.onStats(stats)
        }
    }

    init {
        GodotWorldBridge.claimOwner(this)
        GodotWorldBridge.setListener(bridgeListener, owner = this)
    }

    override fun setListener(listener: WorldRendererListener?) {
        externalListener = listener
        if (!destroyed) {
            GodotWorldBridge.setListener(bridgeListener, owner = this)
        }
    }

    override fun loadWorld(worldDir: File, manifest: WorldManifest) {
        if (destroyed) return
        worldReady = false
        failure = null
        fallbackTrack = manifest.track
        pushAvatarColors()
        GodotWorldBridge.enqueueLoadWorld(worldDir)
        replayVisualState()
    }

    override fun loadTestScene() {
        if (destroyed) return
        worldReady = false
        failure = null
        pushAvatarColors()
        GodotWorldBridge.enqueueLoadTestScene()
        replayVisualState()
    }

    private fun replayVisualState() {
        lastCamera?.let { GodotWorldBridge.enqueueCamera(it) }
        if (lastSkyMode == "DYNAMIC") {
            GodotWorldBridge.enqueueSkyMode("DYNAMIC")
        } else {
            lastSky?.let { GodotWorldBridge.enqueueSky(it) }
            lastSkyMode?.let { GodotWorldBridge.enqueueSkyMode(it) }
        }
        lastSettings?.let { enqueueGraphics(it) }
        if (lastRain || lastGravel || lastSnow) {
            GodotWorldBridge.enqueueWeather(lastRain, lastGravel, lastSnow)
        }
        lastSegments?.let { GodotWorldBridge.enqueueSegments(it) }
        val tronEquipped = runCatching { GameMetaStore(appContext).isTronEquipped() }.getOrDefault(false)
        GodotWorldBridge.enqueueTronMode(tronEquipped)
    }

    private fun pushAvatarColors() {
        GodotWorldBridge.enqueueAvatar(loadOwnAvatar(appContext))
    }

    override fun unloadWorld() {
        if (destroyed) return
        worldReady = false
        fallbackTrack = null
        lastState = null
        lastSegments = null
        GodotWorldBridge.clear()
        GodotWorldBridge.enqueueUnloadWorld()
    }

    override fun setState(state: WorldState) {
        if (destroyed) return
        lastState = state
        GodotWorldBridge.pushState(state)
    }

    override fun setCamera(mode: CameraMode) {
        if (destroyed) return
        lastCamera = mode
        GodotWorldBridge.enqueueCamera(mode)
    }

    override fun setSky(sky: SkySetting) {
        if (destroyed) return
        lastSky = sky
        GodotWorldBridge.enqueueSky(sky)
    }

    override fun setSettings(settings: RenderSettings) {
        if (destroyed) return
        lastSettings = settings
        enqueueGraphics(settings)
    }

    private fun enqueueGraphics(settings: RenderSettings) {
        val params = mapGraphicsSettings(settings)
        GodotWorldBridge.enqueueGraphics(
            shadowEnabled = params.shadowEnabled,
            shadowMaxDistM = params.shadowMaxDistM,
            drawDistM = params.drawDistM,
            resolutionScale = params.resolutionScale,
            particlesEnabled = params.particlesEnabled,
        )
    }

    override fun pause() {
        if (destroyed) return
        lastState?.let { GodotWorldBridge.pushState(it.copy(paused = true)) }
    }

    override fun resume() {
        if (destroyed) return
        lastState?.let { GodotWorldBridge.pushState(it.copy(paused = false)) }
    }

    override fun destroy() {
        if (destroyed) return
        destroyed = true
        externalListener = null
        lastState = null
        GodotWorldBridge.releaseOwner(this)
    }

    fun triggerConfetti() {
        if (!destroyed) GodotWorldBridge.enqueueConfetti()
    }

    fun setSegments(segments: List<IndoorSegment>) {
        if (destroyed) return
        val copy = segments.toList()
        lastSegments = copy
        GodotWorldBridge.enqueueSegments(copy)
    }

    fun triggerSegmentComplete(segment: IndoorSegment) {
        if (!destroyed) GodotWorldBridge.enqueueSegmentComplete(segment)
    }

    fun setWeather(rain: Boolean, gravel: Boolean = false, snow: Boolean = false) {
        if (destroyed) return
        lastRain = rain
        lastGravel = gravel
        lastSnow = snow
        GodotWorldBridge.enqueueWeather(rain, gravel, snow)
    }

    fun setSkyMode(mode: String) {
        if (destroyed) return
        lastSkyMode = mode
        GodotWorldBridge.enqueueSkyMode(mode)
    }

    companion object {
        private const val PREFS_NAME = "trailscape.indoor.engine"
        private const val KEY_USE_GODOT = "use_godot_engine"

        internal data class GraphicsParams(
            val shadowEnabled: Boolean,
            val shadowMaxDistM: Double,
            val drawDistM: Double,
            val resolutionScale: Double,
            val particlesEnabled: Boolean,
        )

        internal fun mapGraphicsSettings(settings: RenderSettings): GraphicsParams {
            val shadowEnabled = settings.shadows
            val isUltra = settings.effectQuality >= 2 || settings.shadowFarM > 400.0 || settings.terrainShadows
            val isHigh = !isUltra && (settings.effectQuality >= 1 || settings.reflections || settings.treeDetail >= 1)
            val shadowMaxDistM = when {
                !shadowEnabled -> 0.0
                isUltra -> 220.0
                isHigh -> 160.0
                else -> 95.0
            }
            val drawDistM = when {
                !settings.trees && !settings.fog -> 900.0
                isUltra -> 3000.0
                isHigh -> 2200.0
                !settings.shadows || settings.resolutionScale < 0.85 -> 1200.0
                else -> 1800.0
            }
            return GraphicsParams(
                shadowEnabled = shadowEnabled,
                shadowMaxDistM = shadowMaxDistM,
                drawDistM = drawDistM,
                resolutionScale = settings.resolutionScale.coerceIn(0.65, 1.0),
                particlesEnabled = settings.resolutionScale >= 0.75,
            )
        }

        /** Standardmaessig aktiv: Godot 4 als 3D-Game-Engine (ueber Einstellungen umschaltbar). */
        fun isEnabled(context: Context): Boolean =
            (context.applicationContext ?: context)
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_USE_GODOT, true)

        fun setEnabled(context: Context, enabled: Boolean) {
            (context.applicationContext ?: context)
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_USE_GODOT, enabled)
                .apply()
        }
    }
}
