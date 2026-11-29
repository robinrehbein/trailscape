package de.trailscape.core

import kotlin.math.roundToInt

/**
 * Zeit in einer einzelnen Leistungs- oder Herzfrequenzzone.
 */
data class ZoneBucket(
    val zone: Int,
    val labelDe: String,
    val labelEn: String,
    val seconds: Int,
    val fraction: Double,
    val colorHex: Long,
) {
    val percent: Int get() = (fraction * 100.0).roundToInt()
    fun label(german: Boolean): String = if (german) labelDe else labelEn
}

/**
 * # Zeit in Zonen (Leistung Z1–Z7 nach Coggan & Puls Z1–Z5)
 *
 * Vorbild Strava / intervals.icu: Berechnet die genaue Aufenthaltsdauer je
 * Zone aus den Trackpunkten einer Tour oder mehrerer Touren.
 */
object RideZoneSummary {
    private data class ZoneDef(
        val zone: Int,
        val maxRatio: Double,
        val labelDe: String,
        val labelEn: String,
        val colorHex: Long,
    )

    private val POWER_ZONES = listOf(
        ZoneDef(1, 0.55, "Z1 Erholung", "Z1 Recovery", 0xFF94A3B8),
        ZoneDef(2, 0.75, "Z2 Grundlage", "Z2 Endurance", 0xFF3B82F6),
        ZoneDef(3, 0.90, "Z3 Tempo", "Z3 Tempo", 0xFF10B981),
        ZoneDef(4, 1.05, "Z4 Schwelle", "Z4 Threshold", 0xFFF59E0B),
        ZoneDef(5, 1.20, "Z5 VO₂max", "Z5 VO₂max", 0xFFF97316),
        ZoneDef(6, 1.50, "Z6 Anaerob", "Z6 Anaerobic", 0xFFEF4444),
        ZoneDef(7, Double.POSITIVE_INFINITY, "Z7 Sprint", "Z7 Sprint", 0xFFA855F7),
    )

    private val HR_ZONES = listOf(
        ZoneDef(1, 0.60, "Z1 Locker", "Z1 Easy", 0xFF94A3B8),
        ZoneDef(2, 0.70, "Z2 Grundlage", "Z2 Aerobic", 0xFF3B82F6),
        ZoneDef(3, 0.80, "Z3 Tempo", "Z3 Tempo", 0xFF10B981),
        ZoneDef(4, 0.90, "Z4 Schwelle", "Z4 Threshold", 0xFFF59E0B),
        ZoneDef(5, Double.POSITIVE_INFINITY, "Z5 Maximum", "Z5 Maximum", 0xFFEF4444),
    )

    /** Berechnet die Leistungszonen-Verteilung (Z1–Z7) einer Tour bezogen auf [ftpW]. */
    fun powerZones(points: List<TrackPoint>, ftpW: Double): List<ZoneBucket> {
        val safeFtp = ftpW.takeIf { it.isFinite() && it > 40.0 } ?: return emptyList()
        val secs = IntArray(POWER_ZONES.size)
        var totalS = 0
        for (i in points.indices) {
            val p = points[i].power ?: continue
            val dt = segmentSeconds(points, i)
            if (dt <= 0) continue
            val ratio = p / safeFtp
            val idx = POWER_ZONES.indexOfFirst { ratio < it.maxRatio }.coerceAtLeast(0)
            secs[idx] += dt
            totalS += dt
        }
        if (totalS <= 0) return emptyList()
        return POWER_ZONES.mapIndexed { idx, def ->
            ZoneBucket(
                zone = def.zone,
                labelDe = def.labelDe,
                labelEn = def.labelEn,
                seconds = secs[idx],
                fraction = secs[idx].toDouble() / totalS,
                colorHex = def.colorHex,
            )
        }
    }

    /** Berechnet die Herzfrequenzzonen-Verteilung (Z1–Z5) bezogen auf [maxHrBpm]. */
    fun hrZones(points: List<TrackPoint>, maxHrBpm: Int): List<ZoneBucket> {
        if (maxHrBpm < 100) return emptyList()
        val secs = IntArray(HR_ZONES.size)
        var totalS = 0
        for (i in points.indices) {
            val hr = points[i].hr ?: continue
            if (hr < 40) continue
            val dt = segmentSeconds(points, i)
            if (dt <= 0) continue
            val ratio = hr.toDouble() / maxHrBpm
            val idx = HR_ZONES.indexOfFirst { ratio < it.maxRatio }.coerceAtLeast(0)
            secs[idx] += dt
            totalS += dt
        }
        if (totalS <= 0) return emptyList()
        return HR_ZONES.mapIndexed { idx, def ->
            ZoneBucket(
                zone = def.zone,
                labelDe = def.labelDe,
                labelEn = def.labelEn,
                seconds = secs[idx],
                fraction = secs[idx].toDouble() / totalS,
                colorHex = def.colorHex,
            )
        }
    }

    private fun segmentSeconds(points: List<TrackPoint>, index: Int): Int {
        if (index == 0) return 1
        val t0 = points[index - 1].time
        val t1 = points[index].time
        if (t0 == null || t1 == null) return 1
        val dt = ((t1 - t0) / 1000L).toInt()
        return if (dt in 1..15) dt else 1
    }
}
