package de.trailscape.app.indoor.render

import de.trailscape.core.indoor.world.PacerWorldActor
import de.trailscape.core.indoor.world.WorldTrack
import kotlin.math.sin

/**
 * # 3D-Tempomacher (RoboPacer) mit leuchtendem Zwift-Holo-Beacon & Peloton
 *
 * Rendert den aktiven RoboPacer als echten animierten 3D-Radfahrer direkt auf
 * der Strecke, gekroent von einem weithin sichtbaren, sanft schwebenden und
 * rotierenden **Holo-Beacon** in der Farbe seiner W/kg-Stufe — plus bis zu 3
 * Begleitfahrer im Peloton in realistischer Staffel-Formation.
 *
 * Nur Hauptthread.
 */
object PacerBeaconModel {
    /**
     * Erzeugt die GLB fuer den leuchtenden Zwift-artigen Holo-Beacon ueber dem
     * RoboPacer (vertikaler Lichtstrahl + schwebender Diamant/Ring in 2,3..4,1 m Hoehe).
     */
    fun buildGlb(argbHex: Long): ByteArray {
        val r = (((argbHex shr 16) and 0xFF) / 255f).coerceIn(0.05f, 1f)
        val g = (((argbHex shr 8) and 0xFF) / 255f).coerceIn(0.05f, 1f)
        val b = ((argbHex and 0xFF) / 255f).coerceIn(0.05f, 1f)

        val w = GlbWriter()
        val mCore = w.material(GlbWriter.Material("x_pacer_core", floatArrayOf(r, g, b, 0.92f), roughness = 0.2f, unlit = true))
        val mHalo = w.material(GlbWriter.Material("x_pacer_halo", floatArrayOf(r, g, b, 0.42f), roughness = 0.2f, blend = true, unlit = true))
        val mWhite = w.material(GlbWriter.Material("x_pacer_white", floatArrayOf(1f, 1f, 1f, 0.95f), roughness = 0.2f, unlit = true))

        // Vertikaler Holo-Lichtstrahl (duenn, durchscheinend)
        val beam = MeshBuilder()
        beam.tube(V3(0.0, 2.0, 0.0), V3(0.0, 4.3, 0.0), 0.045, 8)
        // Schwebender Ring um die Mitte
        beam.box(V3(-0.42, 2.85, -0.05), V3(0.42, 2.95, 0.05))
        beam.box(V3(-0.05, 2.85, -0.42), V3(0.05, 2.95, 0.42))

        // Kraeftiger Kern-Kristall (Pfeil nach unten zeigend ueber dem Kopf)
        val core = MeshBuilder()
        core.box(V3(-0.22, 2.65, -0.22), V3(0.22, 3.15, 0.22))
        core.box(V3(-0.14, 2.35, -0.14), V3(0.14, 2.65, 0.14))

        // Heller weisser Kern-Streifen fuer maximale Fernsicht
        val white = MeshBuilder()
        white.box(V3(-0.25, 2.84, -0.25), V3(0.25, 2.96, 0.25))

        val mesh = w.mesh(
            "pacer_beacon",
            listOf(
                core.primitive(mCore),
                beam.primitive(mHalo),
                white.primitive(mWhite),
            ),
        )
        w.node(GlbWriter.Node("pacer_beacon", mesh))
        return w.build()
    }
}

internal class Pacer3DLayer(private val core: FilamentCore) {
    private var pacerAvatar: AvatarActor? = null
    private var beaconAsset: LoadedAsset? = null
    private var beaconColorLoaded: Long? = null
    private val packAvatars = ArrayList<AvatarActor>()
    private var animTimeS = 0.0
    private var pacerCrank = 0.0
    private var pacerWheel = 0.0

    fun update(
        track: WorldTrack,
        pacer: PacerWorldActor?,
        pack: List<PacerWorldActor>,
        offset: V3,
        dt: Double,
        paused: Boolean,
    ) {
        if (pacer == null) {
            hideAll()
            return
        }
        val stepDt = if (paused) 0.0 else dt.coerceIn(0.0, 0.25)
        animTimeS += stepDt
        pacerCrank = (pacerCrank + (pacer.cadenceRpm / 60.0) * stepDt) % 1.0
        pacerWheel = (pacerWheel + (pacer.speedMps / 2.2) * stepDt) % 1.0

        // 1. Pacer-Avatar + farbiger Holo-Beacon
        ensurePacerAssets(pacer.badgeColorHex)
        val pose = track.poseAt(pacer.distM)
        val roadW = track.surfaces.firstOrNull { pacer.distM in it.fromM..it.toM }?.kind?.defaultWidthM ?: 5.0
        val baseLane = laneOffsetM(roadW)
        val pacerPos = pose.lateral(baseLane + pacer.lateralOffsetM) - offset
        val roll = riderRollRad(track, pacer.distM, pacer.speedMps, pose.gradePct, pacer.cadenceRpm, pacerCrank)
        pacerAvatar?.let { a ->
            a.place(modelMatrix(pacerPos, pose.headingDeg, pose.gradePct, roll))
            a.animate(pacerCrank, pacerWheel)
            a.setVisible(true)
        }
        beaconAsset?.let { b ->
            // Sanftes Schweben und Drehen des Beacons wie bei Zwift RoboPacers
            val bobY = sin(animTimeS * 2.6) * 0.14
            val spinDeg = (animTimeS * 72.0) % 360.0
            b.setRootTransform(modelMatrix(pacerPos + V3(0.0, bobY, 0.0), spinDeg, 0.0))
            b.setAllVisible(true)
        }

        // 2. Peloton-Begleitfahrer (bis zu 3)
        val shownPack = pack.take(3)
        ensurePackCount(shownPack.size)
        val staggerOffsets = doubleArrayOf(-0.85, 0.75, -0.55)
        for (i in packAvatars.indices) {
            val actor = packAvatars[i]
            val item = shownPack.getOrNull(i)
            if (item == null) {
                actor.setVisible(false)
            } else {
                val pp = track.poseAt(item.distM)
                val lat = (baseLane + staggerOffsets[i % staggerOffsets.size]).coerceIn(-1.6, 1.6)
                val pos = pp.lateral(lat) - offset
                val phaseShift = (i + 1) * 0.31
                actor.place(modelMatrix(pos, pp.headingDeg, pp.gradePct))
                actor.animate((pacerCrank + phaseShift) % 1.0, (pacerWheel + phaseShift) % 1.0)
                actor.setVisible(true)
            }
        }
    }

    private fun ensurePacerAssets(colorHex: Long) {
        if (pacerAvatar == null) {
            runCatching {
                val r = (((colorHex shr 16) and 0xFF) / 255f).coerceIn(0.05f, 1f)
                val g = (((colorHex shr 8) and 0xFF) / 255f).coerceIn(0.05f, 1f)
                val b = ((colorHex and 0xFF) / 255f).coerceIn(0.05f, 1f)
                val palette = AvatarModel.RIDER.copy(
                    kit = floatArrayOf(r, g, b, 1f),
                    helmet = floatArrayOf(r, g, b, 1f),
                )
                pacerAvatar = AvatarActor(LoadedAsset.loadSync(core, AvatarModel.buildGlb(palette)))
            }
        }
        if (beaconAsset == null || beaconColorLoaded != colorHex) {
            beaconAsset?.let { runCatching { it.destroy() } }
            beaconAsset = null
            runCatching {
                val loaded = LoadedAsset.loadSync(core, PacerBeaconModel.buildGlb(colorHex))
                loaded.applyShadows(false to false)
                loaded.addToScene()
                beaconAsset = loaded
                beaconColorLoaded = colorHex
            }
        }
    }

    private fun ensurePackCount(needed: Int) {
        val kits = arrayOf(
            floatArrayOf(0.12f, 0.45f, 0.85f, 1f),
            floatArrayOf(0.85f, 0.25f, 0.18f, 1f),
            floatArrayOf(0.15f, 0.68f, 0.40f, 1f),
        )
        while (packAvatars.size < needed) {
            val idx = packAvatars.size
            val loaded = runCatching {
                val pal = AvatarModel.RIDER.copy(kit = kits[idx % kits.size])
                AvatarActor(LoadedAsset.loadSync(core, AvatarModel.buildGlb(pal)))
            }.getOrNull() ?: break
            packAvatars += loaded
        }
    }

    private fun hideAll() {
        pacerAvatar?.setVisible(false)
        beaconAsset?.setAllVisible(false)
        for (a in packAvatars) a.setVisible(false)
    }

    fun destroy() {
        pacerAvatar?.let { runCatching { it.destroy() } }
        pacerAvatar = null
        beaconAsset?.let { runCatching { it.destroy() } }
        beaconAsset = null
        beaconColorLoaded = null
        for (a in packAvatars) runCatching { a.destroy() }
        packAvatars.clear()
    }
}
