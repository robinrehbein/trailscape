package de.trailscape.app.indoor.render

import de.trailscape.core.indoor.world.WorldTrack
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

class RouteArchModelTest {

    @Test
    fun archesPlannedForClimbAndMilestonesAndBuildValidGlbs() {
        // 6 km Strecke mit einem 60-m-Anstieg bei km 2
        val n = 121
        val step = 50.0
        val e = FloatArray(n) { (it * step).toFloat() }
        val u = FloatArray(n) { i ->
            val d = i * step
            when {
                d in 1200.0..2000.0 -> ((d - 1200.0) / 800.0 * 60.0).toFloat()
                d in 2000.0..2800.0 -> (60.0 - (d - 2000.0) / 800.0 * 60.0).toFloat()
                else -> 0f
            }
        }
        val track = WorldTrack(
            lengthM = (n - 1) * step,
            stepM = step,
            loop = false,
            e = e,
            n = FloatArray(n),
            u = u,
            surfaces = listOf(de.trailscape.core.indoor.SurfaceSection(0.0, (n - 1) * step, de.trailscape.core.indoor.SurfaceKind.ASPHALT)),
            source = de.trailscape.core.indoor.IndoorRouteSource.NONE,
        )
        val placements = RouteArchModel.planFor(track)
        assertTrue(placements.any { it.kind == ArchKind.START_FINISH }, "Start/Ziel-Bogen fehlt")
        assertTrue(placements.any { it.kind == ArchKind.KOM_SUMMIT }, "KOM-Bergwertungs-Bogen fehlt")
        assertTrue(placements.any { it.kind == ArchKind.MILESTONE }, "5-km-Meilenstein-Bogen fehlt")

        for (kind in ArchKind.entries) {
            val glb = RouteArchModel.buildGlb(kind)
            assertTrue(glb.size > 500, "GLB fuer $kind muss gueltige Geometrie enthalten")
            // glTF-Magic-Header "glTF"
            assertTrue(glb[0] == 'g'.code.toByte() && glb[1] == 'l'.code.toByte() && glb[2] == 'T'.code.toByte() && glb[3] == 'F'.code.toByte())
        }
    }

    @Test
    fun riderRollAppliesClimbingRockOnSteepGrade() {
        val track = TestSceneModel.track()
        val flatRoll = riderRollRad(track, 50.0, speedMps = 8.0, gradePct = 0.0, cadenceRpm = 90.0, crankPhase = 0.25)
        val climbRoll = riderRollRad(track, 50.0, speedMps = 3.0, gradePct = 10.0, cadenceRpm = 62.0, crankPhase = 0.25)
        assertTrue(abs(climbRoll - flatRoll) > 0.02, "Wiegetritt am steilen Berg erzeugt spuerbare Neigung")
    }

    @Test
    fun pacerBeaconBuildsValidGlbForAllTiers() {
        for (tier in de.trailscape.core.indoor.PacerTier.entries) {
            val glb = PacerBeaconModel.buildGlb(tier.badgeColorHex)
            assertTrue(glb.size > 300, "Beacon-GLB fuer ${tier.id} muss Geometrie enthalten")
            assertTrue(glb[0] == 'g'.code.toByte() && glb[1] == 'l'.code.toByte() && glb[2] == 'T'.code.toByte() && glb[3] == 'F'.code.toByte())
        }
    }
}
