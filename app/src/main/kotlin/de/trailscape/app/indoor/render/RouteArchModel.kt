package de.trailscape.app.indoor.render

import de.trailscape.core.indoor.world.WorldTrack
import kotlin.math.floor

/**
 * # 3D-Streckenboegen (Start/Ziel, Bergwertung/KOM, Kilometer-Tore)
 *
 * Baut leichte, prozedurale 3D-Bogen-GLBs ueber der Fahrbahn im Zwift-Stil
 * (dunkle Carbon-Pfeiler, Quertraeger mit leuchtender Akzentkante und Fahnen).
 * Dynamisch aus dem [WorldTrack] platziert — wirkt sofort auf allen
 * bestehenden Katalog- und eigenen Welten ohne Kachel-Neubau.
 */
enum class ArchKind {
    START_FINISH,
    KOM_SUMMIT,
    MILESTONE,
}

data class ArchPlacement(
    val distM: Double,
    val kind: ArchKind,
    val spanM: Double,
)

object RouteArchModel {
    /**
     * Plant Streckenboegen fuer ein [WorldTrack]:
     * - Start/Ziel bei `dist = 0` (und am Ende bei Nicht-Runden)
     * - Bergwertungs-Tore an markanten Kuppen (>= 35 m Anstieg vor lokalem Hochpunkt)
     * - Kilometer-Tore alle 5 km (bei genuegend Abstand zu anderen Boegen)
     */
    fun planFor(track: WorldTrack): List<ArchPlacement> {
        val len = track.lengthM
        if (len < 200.0) return emptyList()
        val out = mutableListOf<ArchPlacement>()

        fun spanAt(d: Double): Double {
            val roadW = track.surfaces.firstOrNull { d in it.fromM..it.toM }?.kind?.defaultWidthM ?: 5.0
            return (roadW + 1.6).coerceIn(4.8, 9.5)
        }
        fun farEnough(d: Double, minGap: Double = 350.0): Boolean =
            out.none { kotlin.math.abs(it.distM - d) < minGap }

        // Start/Ziel
        out += ArchPlacement(distM = 25.0.coerceAtMost(len * 0.1), kind = ArchKind.START_FINISH, spanM = spanAt(25.0))
        if (!track.loop && len > 600.0) {
            out += ArchPlacement(distM = len - 15.0, kind = ArchKind.START_FINISH, spanM = spanAt(len - 15.0))
        }

        // Lokale Gipfel (KOM-Tore): alle 100 m abtasten, Anstieg >= 35 m auf 800 m vor Kuppe
        val step = 100.0
        var d = 600.0
        while (d < len - 300.0) {
            val uPrev = track.poseAt(d - 600.0).u
            val uHere = track.poseAt(d).u
            val uNext = track.poseAt(d + 200.0).u
            if (uHere - uPrev >= 35.0 && uHere >= uNext + 1.0 && farEnough(d, 900.0)) {
                out += ArchPlacement(distM = d, kind = ArchKind.KOM_SUMMIT, spanM = spanAt(d))
            }
            d += step
        }

        // Alle 5 km ein gruenes Strecken-/Sprint-Tor
        val fiveKmCount = floor(len / 5000.0).toInt()
        for (k in 1..fiveKmCount) {
            val md = k * 5000.0
            if (md < len - 250.0 && farEnough(md, 450.0)) {
                out += ArchPlacement(distM = md, kind = ArchKind.MILESTONE, spanM = spanAt(md))
            }
        }
        return out.sortedBy { it.distM }
    }

    /**
     * Erzeugt die GLB fuer einen 3D-Bogen mit 6,2 m Standard-Spannweite
     * (Ursprung mittig auf der Fahrbahn, Querbalken entlang X, Durchfahrt +Z).
     */
    fun buildGlb(kind: ArchKind): ByteArray {
        val w = GlbWriter()
        val mPillar = w.material(GlbWriter.Material("x_arch_pillar", floatArrayOf(0.08f, 0.10f, 0.13f, 1f), roughness = 0.55f))
        val mBanner = w.material(GlbWriter.Material("x_arch_banner", floatArrayOf(0.95f, 0.96f, 0.98f, 1f), roughness = 0.5f))
        val accentColor = when (kind) {
            ArchKind.START_FINISH -> floatArrayOf(0.98f, 0.42f, 0.08f, 1f) // Kraeftiges Orange (Trailscape/Zwift)
            ArchKind.KOM_SUMMIT -> floatArrayOf(0.90f, 0.15f, 0.22f, 1f)   // Bergwertung Rot
            ArchKind.MILESTONE -> floatArrayOf(0.08f, 0.78f, 0.46f, 1f)    // Sprint/Meilenstein Gruen
        }
        val mAccent = w.material(GlbWriter.Material("x_arch_accent", accentColor, roughness = 0.35f, unlit = true))

        val halfSpan = 3.2 // Standard 6,4 m Breite, wird per Skalierung an die Wegbreite angepasst
        val height = 4.6
        val bannerBottom = 3.75
        val bannerTop = 4.55

        val pillars = MeshBuilder()
        // Linker & rechter Hauptpfeiler + Sockel
        for (side in doubleArrayOf(-1.0, 1.0)) {
            val x = side * halfSpan
            pillars.box(V3(x - 0.26, 0.0, -0.26), V3(x + 0.26, 0.55, 0.26))
            pillars.box(V3(x - 0.16, 0.55, -0.16), V3(x + 0.16, height + 0.15, 0.16))
            // Schraege Strebe oben
            pillars.tube(V3(x, height - 0.9, 0.0), V3(x - side * 0.75, bannerBottom, 0.0), 0.07, 6)
        }
        // Oberer und unterer Rahmentraeger
        pillars.box(V3(-halfSpan - 0.18, bannerTop, -0.18), V3(halfSpan + 0.18, bannerTop + 0.18, 0.18))
        pillars.box(V3(-halfSpan - 0.16, bannerBottom - 0.12, -0.16), V3(halfSpan + 0.16, bannerBottom, 0.16))

        val banner = MeshBuilder()
        banner.box(V3(-halfSpan + 0.16, bannerBottom, -0.11), V3(halfSpan - 0.16, bannerTop, 0.11))

        val accent = MeshBuilder()
        // Leuchtender Streifen vorn und hinten am Banner + Akzentstreifen an den Pfeilern
        accent.box(V3(-halfSpan + 0.20, bannerBottom + 0.08, -0.14), V3(halfSpan - 0.20, bannerBottom + 0.26, 0.14))
        accent.box(V3(-halfSpan + 0.20, bannerTop - 0.18, -0.14), V3(halfSpan - 0.20, bannerTop - 0.05, 0.14))
        for (side in doubleArrayOf(-1.0, 1.0)) {
            val x = side * halfSpan
            accent.box(V3(x - 0.18, 1.4, -0.18), V3(x + 0.18, 2.5, 0.18))
        }

        val nodeName = "arch_${kind.name.lowercase()}"
        val mesh = w.mesh(
            nodeName,
            listOf(
                pillars.primitive(mPillar),
                banner.primitive(mBanner),
                accent.primitive(mAccent),
            ),
        )
        w.node(GlbWriter.Node(name = nodeName, mesh = mesh))
        return w.build()
    }
}
