package de.trailscape.core

import de.trailscape.core.indoor.climb.Climb
import de.trailscape.core.indoor.climb.detectClimbs

/**
 * Ein zusammenhaengendes Streckenband gleichen Belags entlang der Route
 * (`0f` = Start, `1f` = Ziel) fuer das Hoehenprofil.
 */
data class SurfaceBand(
    val startFraction: Float,
    val endFraction: Float,
    val surfaceClass: SurfaceClass,
)

/**
 * Wandelt die BRouter-[RouteWaySection]s einer geplanten Route in lueckenlose,
 * normalisierte [SurfaceBand]s um. Benachbarte Abschnitte gleicher [SurfaceClass]
 * werden zusammengefasst.
 */
fun surfaceBandsFromWaySections(sections: List<RouteWaySection>?): List<SurfaceBand> {
    if (sections.isNullOrEmpty()) return emptyList()
    val totalM = sections.sumOf { it.lengthM.coerceAtLeast(0.0) }
    if (!totalM.isFinite() || totalM <= 0.0) return emptyList()

    val merged = ArrayList<SurfaceBand>(sections.size)
    var accM = 0.0
    for (section in sections) {
        val len = section.lengthM.coerceAtLeast(0.0)
        if (len <= 0.0) continue
        val startF = (accM / totalM).toFloat().coerceIn(0f, 1f)
        accM += len
        val endF = (accM / totalM).toFloat().coerceIn(0f, 1f)
        val cls = classifySurface(section.wayTags)
        val prev = merged.lastOrNull()
        if (prev != null && prev.surfaceClass == cls) {
            merged[merged.lastIndex] = prev.copy(endFraction = endF)
        } else {
            merged.add(SurfaceBand(startFraction = startF, endFraction = endF, surfaceClass = cls))
        }
    }
    if (merged.isNotEmpty()) {
        merged[merged.lastIndex] = merged.last().copy(endFraction = 1f)
    }
    return merged
}

/** Liefert die [SurfaceClass] an der normierten Streckenposition [fraction] (`0f..1f`). */
fun surfaceAtFraction(bands: List<SurfaceBand>, fraction: Float): SurfaceClass? {
    if (bands.isEmpty() || !fraction.isFinite()) return null
    val f = fraction.coerceIn(0f, 1f)
    return bands.firstOrNull { f >= it.startFraction && f <= it.endFraction }?.surfaceClass
        ?: bands.lastOrNull()?.surfaceClass
}

/**
 * Erkennt nennenswerte Anstiege entlang einer geplanten oder gefahrenen
 * Punktliste mit denselben Schwellen und Kategorien wie im Indoor-System
 * (`ClimbDetection`).
 */
fun detectPlannedClimbs(points: List<TrackPoint>): List<Climb> {
    if (points.size < 2 || points.none { it.ele != null }) return emptyList()
    val distM = DoubleArray(points.size)
    val eleM = DoubleArray(points.size)
    var accM = 0.0
    var lastEle = points.firstOrNull { it.ele?.isFinite() == true }?.ele ?: return emptyList()
    for (i in points.indices) {
        if (i > 0) accM += haversineM(points[i - 1], points[i])
        points[i].ele?.takeIf { it.isFinite() }?.let { lastEle = it }
        distM[i] = accM
        eleM[i] = lastEle
    }
    return detectClimbs(distM = distM, eleM = eleM)
}

/**
 * Gegaettete Steigung (%) an Stuetzstelle [index] ueber ein Fenster von
 * [windowM] Metern fuer das Ablesen beim Scrubbing im Hoehenprofil.
 */
fun localGradePctAt(
    distM: DoubleArray,
    eleM: DoubleArray,
    index: Int,
    windowM: Double = 100.0,
): Double? {
    if (distM.size < 2 || distM.size != eleM.size || index !in distM.indices) return null
    val centerDist = distM[index]
    val half = (windowM / 2.0).coerceAtLeast(10.0)
    var lo = index
    while (lo > 0 && centerDist - distM[lo] < half) lo--
    var hi = index
    while (hi < distM.lastIndex && distM[hi] - centerDist < half) hi++
    val run = distM[hi] - distM[lo]
    if (!run.isFinite() || run < 5.0) return null
    val rise = eleM[hi] - eleM[lo]
    if (!rise.isFinite()) return null
    return ((rise / run) * 100.0).coerceIn(-35.0, 35.0)
}
