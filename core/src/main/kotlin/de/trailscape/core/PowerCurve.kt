package de.trailscape.core

import de.trailscape.core.indoor.FtpRampTest
import kotlin.math.roundToInt

/**
 * Ein Punkt der Leistungskurve (Mean Maximal Power, MMP) fuer eine feste Dauer.
 */
data class PowerCurvePoint(
    val durationS: Int,
    val watts: Int,
    val wattsPerKg: Double?,
    val rideId: String? = null,
)

/**
 * # Leistungskurve (MMP) & Leistungs-Bestwerte (Vorbild Strava / intervals.icu)
 *
 * Berechnet die maximale Durchschnittsleistung ueber Standarddauern von
 * 5 Sekunden bis 2 Stunden — fuer eine einzelne Tour, fuer ein Zeitfenster
 * (z. B. 42/90 Tage) oder ueber alle Touren hinweg.
 */
object PowerCurve {
    val STANDARD_DURATIONS_S: IntArray = intArrayOf(
        5, 15, 30, 60, 120, 300, 600, 1200, 1800, 3600, 7200,
    )

    fun durationLabel(seconds: Int): String = when {
        seconds < 60 -> "${seconds}s"
        seconds < 3600 -> "${seconds / 60}m"
        else -> "${seconds / 3600}h"
    }

    /**
     * Berechnet die MMP-Kurve einer einzelnen Tour ueber alle Standarddauern,
     * die hoechstens so lang wie die Tour sind.
     */
    fun forRide(
        points: List<TrackPoint>,
        riderMassKg: Double? = null,
        rideId: String? = null,
        durationsS: IntArray = STANDARD_DURATIONS_S,
    ): List<PowerCurvePoint> {
        val series = FtpRampTest.buildOneSecondPowerSeries(points)
        if (series.isEmpty()) return emptyList()
        val mass = riderMassKg?.takeIf { it.isFinite() && it > 25.0 }
        val out = ArrayList<PowerCurvePoint>(durationsS.size)
        for (d in durationsS) {
            if (series.size < d) break
            val best = FtpRampTest.bestRollingMean(series, d) ?: continue
            val w = best.roundToInt()
            if (w <= 0) continue
            out += PowerCurvePoint(
                durationS = d,
                watts = w,
                wattsPerKg = mass?.let { (w / it * 100.0).roundToInt() / 100.0 },
                rideId = rideId,
            )
        }
        return out
    }

    /**
     * Aggregiert die Bestleistungen ueber eine Liste von Touren (optional ab
     * [sinceEpochMs], z. B. 42- oder 90-Tage-Kurve).
     */
    fun aggregate(
        rides: List<Ride>,
        riderMassKg: Double? = null,
        sinceEpochMs: Long? = null,
        durationsS: IntArray = STANDARD_DURATIONS_S,
    ): List<PowerCurvePoint> {
        val bestByDur = LinkedHashMap<Int, PowerCurvePoint>()
        for (ride in rides) {
            if (ride.planned) continue
            if (sinceEpochMs != null && ride.createdAt < sinceEpochMs) continue
            if (ride.points.none { it.power != null }) continue
            val curve = forRide(ride.points, riderMassKg = riderMassKg, rideId = ride.id, durationsS = durationsS)
            for (pt in curve) {
                val prev = bestByDur[pt.durationS]
                if (prev == null || pt.watts > prev.watts) {
                    bestByDur[pt.durationS] = pt
                }
            }
        }
        return buildList {
            for (d in durationsS) bestByDur[d]?.let(::add)
        }
    }

    /**
     * Liefert alle Leistungs-Bestwerte (PRs), die [ride] im Vergleich zu allen
     * frueheren Touren in [allRides] neu aufgestellt hat.
     */
    fun newPrsForRide(
        ride: Ride,
        allRides: List<Ride>,
        riderMassKg: Double? = null,
    ): List<PowerCurvePoint> {
        val rideCurve = forRide(ride.points, riderMassKg = riderMassKg, rideId = ride.id)
        if (rideCurve.isEmpty()) return emptyList()
        val previousRides = allRides.filter { !it.planned && it.id != ride.id && it.createdAt <= ride.createdAt }
        if (previousRides.isEmpty()) return emptyList()
        val prevBest = aggregate(previousRides, riderMassKg = riderMassKg).associateBy { it.durationS }
        return rideCurve.filter { pt ->
            val old = prevBest[pt.durationS]
            old != null && pt.watts > old.watts
        }
    }
}
