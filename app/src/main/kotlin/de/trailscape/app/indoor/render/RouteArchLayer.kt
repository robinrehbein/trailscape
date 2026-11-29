package de.trailscape.app.indoor.render

import de.trailscape.core.indoor.world.WorldTrack
import kotlin.math.abs

/**
 * Verwaltet die 3D-Streckenboegen (Start/Ziel, KOM, Meilensteine) in einer
 * laufenden Filament-Szene. Haelt hoechstens drei leichte Assets (eines je
 * [ArchKind]) und setzt sie jeweils auf das naechste sichtbare Tor voraus.
 * Nur Hauptthread.
 */
internal class RouteArchLayer(private val core: FilamentCore) {
    private val assets = HashMap<ArchKind, LoadedAsset>()
    private var placements: List<ArchPlacement> = emptyList()
    private var enabled = true

    fun setTrack(track: WorldTrack?) {
        placements = if (track != null) RouteArchModel.planFor(track) else emptyList()
        if (placements.isEmpty()) {
            hideAll()
            return
        }
        // Lazy-Load der benoetigten Bogen-Arten
        for (kind in placements.map { it.kind }.toSet()) {
            if (kind !in assets) {
                runCatching {
                    val glb = RouteArchModel.buildGlb(kind)
                    val loaded = LoadedAsset.loadSync(core, glb)
                    loaded.applyShadows(true to true)
                    loaded.setAllVisible(false)
                    loaded.addToScene()
                    assets[kind] = loaded
                }
            }
        }
    }

    fun setEnabled(visible: Boolean) {
        enabled = visible
        if (!visible) hideAll()
    }

    fun update(track: WorldTrack, riderDistM: Double, offset: V3) {
        if (!enabled || placements.isEmpty()) {
            hideAll()
            return
        }
        val len = track.lengthM.coerceAtLeast(1.0)
        val localDist = if (track.loop) ((riderDistM % len) + len) % len else riderDistM

        for ((kind, asset) in assets) {
            var best: ArchPlacement? = null
            var bestDelta = Double.MAX_VALUE
            for (p in placements) {
                if (p.kind != kind) continue
                var delta = p.distM - localDist
                if (track.loop) {
                    if (delta < -len / 2.0) delta += len
                    if (delta > len / 2.0) delta -= len
                }
                // Sichtbar 60 m hinter bis 450 m vor dem Fahrer
                if (delta in -60.0..450.0 && abs(delta) < bestDelta) {
                    bestDelta = abs(delta)
                    best = p
                }
            }
            if (best == null) {
                asset.setAllVisible(false)
            } else {
                val pose = track.poseAt(best.distM)
                val pos = pose.position() - offset
                val m = modelMatrix(pos, pose.headingDeg, 0.0)
                // Breite sanft an die reale Fahrbahnbreite anpassen (Basis 6,4 m)
                val sx = (best.spanM / 6.4).coerceIn(0.75, 1.55).toFloat()
                m[0] *= sx; m[1] *= sx; m[2] *= sx
                asset.setRootTransform(m)
                asset.setAllVisible(true)
            }
        }
    }

    private fun hideAll() {
        for (a in assets.values) a.setAllVisible(false)
    }

    fun destroy() {
        for (a in assets.values) runCatching { a.destroy() }
        assets.clear()
        placements = emptyList()
    }
}
