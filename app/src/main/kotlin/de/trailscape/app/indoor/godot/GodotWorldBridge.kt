package de.trailscape.app.indoor.godot

import android.os.Build
import android.os.Handler
import android.os.Looper
import de.trailscape.core.garage.GarageCatalog
import de.trailscape.core.garage.RiderAvatar
import de.trailscape.core.garage.RiderLook
import de.trailscape.core.indoor.world.CameraMode
import de.trailscape.core.indoor.world.RenderDeviceInfo
import de.trailscape.core.indoor.world.RenderFailure
import de.trailscape.core.indoor.world.RenderStats
import de.trailscape.core.indoor.world.SkySetting
import de.trailscape.core.indoor.world.WorldRendererListener
import de.trailscape.core.indoor.world.WorldState
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicReference
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Thread-sichere Bruecke zwischen `GodotWorldRenderer` (Kotlin/Compose) und
 * `TrailscapeGodotPlugin` (Godot 4 GDScript-Thread).
 *
 * GDScript pollt Befehle (`pollCommandJson`) und Fahrzustand (`pollStateJson`)
 * im 60-Hz-`_process`-Takt — dadurch gibt es keinerlei JNI-Thread-Konflikte.
 */
internal object GodotWorldBridge {
    private val commands = ConcurrentLinkedQueue<String>()
    private val latestStateJson = AtomicReference("")
    private val listenerRef = AtomicReference<WorldRendererListener?>(null)
    private val ownerRef = AtomicReference<Any?>(null)
    private val gpuAdapter = AtomicReference("Godot 4 GLES3")
    private val mainHandler: Handler? by lazy {
        runCatching { Looper.getMainLooper()?.let(::Handler) }.getOrNull()
    }

    fun claimOwner(owner: Any) {
        ownerRef.set(owner)
    }

    fun releaseOwner(owner: Any) {
        if (ownerRef.compareAndSet(owner, null)) {
            listenerRef.set(null)
            commands.clear()
            latestStateJson.set("")
        }
    }

    fun setListener(listener: WorldRendererListener?, owner: Any? = null) {
        if (owner != null) ownerRef.set(owner)
        listenerRef.set(listener)
    }

    fun clear() {
        commands.clear()
        latestStateJson.set("")
    }

    fun enqueueLoadWorld(worldDir: File) {
        commands.add(
            buildJsonObject {
                put("type", "LOAD_WORLD")
                put("dir", worldDir.absolutePath)
            }.toString(),
        )
    }

    fun enqueueLoadTestScene() {
        commands.add(buildJsonObject { put("type", "LOAD_TEST_SCENE") }.toString())
    }

    fun enqueueCamera(mode: CameraMode) {
        commands.add(
            buildJsonObject {
                put("type", "CAMERA")
                put("mode", mode.name)
            }.toString(),
        )
    }

    fun enqueueSky(sky: SkySetting, mode: String? = null) {
        commands.add(
            buildJsonObject {
                put("type", "SKY")
                put("hour", sky.hourOfDay)
                put("haze", sky.haze)
                if (!mode.isNullOrBlank()) put("mode", mode)
            }.toString(),
        )
    }

    fun enqueueSkyMode(mode: String) {
        commands.add(
            buildJsonObject {
                put("type", "SKY_MODE")
                put("mode", mode)
            }.toString(),
        )
    }

    fun enqueueConfetti() {
        commands.add(buildJsonObject { put("type", "CONFETTI") }.toString())
    }

    fun enqueueRideOn() {
        commands.add(buildJsonObject { put("type", "RIDE_ON") }.toString())
    }

    fun enqueueTronMode(enabled: Boolean, accentHex: Long = 0xFF00F0FFL) {
        commands.add(
            buildJsonObject {
                put("type", "TRON")
                put("enabled", enabled)
                put("accent", accentHex)
            }.toString(),
        )
    }

    fun enqueueWeather(rain: Boolean, gravel: Boolean) {
        commands.add(
            buildJsonObject {
                put("type", "WEATHER")
                put("rain", rain)
                put("gravel", gravel)
            }.toString(),
        )
    }

    fun enqueueGraphics(
        shadowEnabled: Boolean,
        shadowMaxDistM: Double,
        drawDistM: Double,
        resolutionScale: Double,
        particlesEnabled: Boolean,
    ) {
        commands.add(
            buildJsonObject {
                put("type", "GRAPHICS")
                put("shadows", shadowEnabled)
                put("shadowDist", shadowMaxDistM)
                put("drawDist", drawDistM)
                put("resScale", resolutionScale)
                put("particles", particlesEnabled)
            }.toString(),
        )
    }

    fun enqueueGarageMode(
        enabled: Boolean,
        orbitDeg: Float = 28f,
        darkTheme: Boolean = false,
    ) {
        val safeOrbitDeg = if (orbitDeg.isFinite()) orbitDeg else 28f
        commands.add(
            buildJsonObject {
                put("type", "GARAGE_MODE")
                put("enabled", enabled)
                put("orbitDeg", safeOrbitDeg)
                put("darkTheme", darkTheme)
            }.toString(),
        )
    }

    fun enqueueAvatar(avatar: RiderAvatar) {
        val map = RiderLook.zoneColors(avatar).entries.associate { (zone, srgb) -> zone.materialName to srgb }
        commands.add(encodeAvatarCommand(map, avatar))
    }

    fun enqueueAvatar(zoneColorsSrgb: Map<String, Int>) {
        commands.add(encodeAvatarCommand(zoneColorsSrgb, avatar = null))
    }

    private fun encodeAvatarCommand(zoneColorsSrgb: Map<String, Int>, avatar: RiderAvatar?): String = buildJsonObject {
        put("type", "AVATAR")
        put(
            "colors",
            buildJsonObject {
                for ((matName, srgb) in zoneColorsSrgb) {
                    put(
                        matName,
                        buildJsonArray {
                            add(((srgb shr 16) and 0xFF) / 255.0)
                            add(((srgb shr 8) and 0xFF) / 255.0)
                            add((srgb and 0xFF) / 255.0)
                        },
                    )
                }
            },
        )
        if (avatar != null) {
            put("bikeModelId", avatar.bikeModelId)
            put("framePattern", avatar.framePattern.id)
            put("framePatternType", avatar.framePattern.shaderPatternType)
            put("frameAccentHex", RiderAvatar.hex(avatar.frameAccent))
            put("frameTertiaryHex", RiderAvatar.hex(GarageCatalog.frameTertiaryHex(avatar)))
            put("helmetModelId", avatar.helmetModelId)
            put("helmetStyle", avatar.helmetStyle.id)
            put("jerseyModelId", avatar.jerseyModelId)
            put("jerseyPattern", avatar.pattern.id)
            put("jerseyPatternType", avatar.pattern.shaderPatternType)
            put("jerseyAccentHex", RiderAvatar.hex(avatar.jerseyAccent))
            put("jerseyTertiaryHex", RiderAvatar.hex(GarageCatalog.jerseyTertiaryHex(avatar)))
            put("wheelStyle", avatar.wheelStyle.id)
            put(
                "accessories",
                buildJsonArray {
                    avatar.accessories.sortedBy { it.ordinal }.forEach { add(it.id) }
                },
            )
        }
    }.toString()

    fun pushState(state: WorldState) {
        latestStateJson.set(encodeWorldState(state))
    }

    fun pollCommandJson(): String = commands.poll() ?: ""

    fun pollStateJson(): String = latestStateJson.get()

    fun onEngineReady(adapter: String) {
        if (adapter.isNotBlank()) gpuAdapter.set(adapter)
    }

    fun onWorldReady() {
        val info = RenderDeviceInfo(
            deviceModel = Build.MODEL ?: "",
            androidVersion = Build.VERSION.RELEASE ?: "",
            backend = "Godot 4.4 (GLES3)",
            glVendor = "Godot Engine",
            glRenderer = gpuAdapter.get(),
            glVersion = "OpenGL ES 3.0",
            filamentVersion = "Godot 4.4.1",
        )
        postMain { it.onReady(info) }
    }

    fun onFailure(kind: String, detail: String) {
        val failure = runCatching { RenderFailure.valueOf(kind) }.getOrDefault(RenderFailure.INTERNAL)
        postMain { it.onFailure(failure, detail) }
    }

    fun onStats(fps: Double, loadedTiles: Int) {
        val frameMs = if (fps > 1.0) 1000.0 / fps else 0.0
        val stats = RenderStats(
            fps = fps,
            frameMsP95 = frameMs,
            resolutionScale = 1.0,
            loadedTiles = loadedTiles,
            pendingTiles = 0,
            textureBytes = 0L,
            triangles = 0,
        )
        postMain { it.onStats(stats) }
    }

    private fun postMain(block: (WorldRendererListener) -> Unit) {
        val h = mainHandler
        if (h != null) {
            h.post { listenerRef.get()?.let { l -> runCatching { block(l) } } }
        } else {
            listenerRef.get()?.let { l -> runCatching { block(l) } }
        }
    }

    /** Reine JSON-Serialisierung fuer [WorldState] (auch im JVM-Unit-Test pruefbar). */
    internal fun encodeWorldState(state: WorldState): String = buildJsonObject {
        put("timeMs", state.timeMs)
        put("paused", state.paused)
        state.powerW?.let { put("powerW", it) }
        state.hrBpm?.let { put("hrBpm", it) }
        put("ftpW", state.ftpW)
        put("drafting", state.draftSavingsPct >= 5)
        put("draftSavingsPct", state.draftSavingsPct)
        put("surface", state.surface)
        put("gradePct", state.gradePct)
        put("workoutTargetW", state.workoutTargetW.coerceAtLeast(0))
        put("workoutRemainingSec", state.workoutRemainingSec.coerceAtLeast(0))
        put("ghostActive", state.ghostActive)
        put("ghostDeltaSec", state.ghostDeltaSec)
        put(
            "rider",
            buildJsonObject {
                put("distM", state.rider.distM)
                put("speedMps", state.rider.speedMps)
                put("cadenceRpm", state.rider.cadenceRpm)
            },
        )
        state.ghost?.let { g ->
            put(
                "ghost",
                buildJsonObject {
                    put("distM", g.distM)
                    put("speedMps", g.speedMps)
                    put("cadenceRpm", g.cadenceRpm)
                },
            )
        }
        state.pacer?.let { p ->
            put(
                "pacer",
                buildJsonObject {
                    put("distM", p.distM)
                    put("speedMps", p.speedMps)
                    put("cadenceRpm", p.cadenceRpm)
                    put("color", p.badgeColorHex)
                },
            )
        }
        if (state.packRiders.isNotEmpty()) {
            put(
                "pack",
                buildJsonArray {
                    for (b in state.packRiders) {
                        add(
                            buildJsonObject {
                                put("distM", b.distM)
                                put("speedMps", b.speedMps)
                            },
                        )
                    }
                },
            )
        }
    }.toString()
}
