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
    val isEstimated: Boolean = false,
    val rideDateMs: Long? = null,
)

/**
 * Athleten-Profil / Phaenotyp, abgeleitet aus der 90-Tage-Leistungskurve
 * (Verhaeltnis aus Sprint-, Kurzzeit-, VO2max- und Schwellenleistung).
 */
enum class RiderPhenotype {
    SPRINTER,
    PUNCHEUR,
    ALL_ROUNDER,
    CLIMBER,
    ENDURANCE,
}

/**
 * Kompakte Fahrtebene-Kennzahlen als Fallback fuer die Leistungskurve,
 * falls keine sekundengenauen Leistungsproben (`TrackPoint.power`) vorliegen.
 */
data class RidePowerSummary(
    val rideId: String,
    val createdAt: Long,
    val durationS: Int,
    val avgPowerW: Double? = null,
    val normalizedPowerW: Double? = null,
    val best20MinW: Double? = null,
    val maxPowerW: Double? = null,
    val measured: Boolean = true,
)

/**
 * Ergebnis der 90-Tage-Leistungskurve ueber die Schluesseldauern inkl.
 * Anzahl eingeflossener Touren und optionalem Fahrer-Phaenotyp.
 */
data class PowerCurveSummary(
    val points: List<PowerCurvePoint>,
    val windowDays: Int = PowerCurve.WINDOW_DAYS_90,
    val rideCount: Int = 0,
    val phenotype: RiderPhenotype? = null,
    val hasEstimatedFallback: Boolean = false,
) {
    val hasData: Boolean get() = points.isNotEmpty()

    fun pointFor(durationS: Int): PowerCurvePoint? = points.firstOrNull { it.durationS == durationS }
}

/**
 * # Leistungskurve (MMP) & Leistungs-Bestwerte (Vorbild Strava / intervals.icu)
 *
 * Berechnet die maximale Durchschnittsleistung ueber Standard- bzw.
 * Schluesseldauern (`5s`, `15s`, `1min`, `5min`, `20min`, `60min`) — fuer
 * eine einzelne Tour, fuer ein 90-Tage-Fenster (inkl. Fallback auf
 * Zusammenfassungen ohne Punktproben) oder ueber alle Touren hinweg.
 */
object PowerCurve {
    const val WINDOW_DAYS_90: Int = 90
    private const val DAY_MS: Long = 24L * 60L * 60L * 1000L
    private const val MIN_VALID_MASS_KG: Double = 25.0

    val KEY_DURATIONS_S: IntArray = intArrayOf(
        5, 15, 60, 300, 1200, 3600,
    )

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
        rideDateMs: Long? = null,
    ): List<PowerCurvePoint> {
        val orderedPoints = if (points.size >= 2 && points.all { it.time != null }) {
            points.sortedBy { it.time!! }
        } else {
            points
        }
        val series = FtpRampTest.buildOneSecondPowerSeries(orderedPoints)
        if (series.isEmpty()) return emptyList()
        val mass = sanitizeMassKg(riderMassKg)
        val out = ArrayList<PowerCurvePoint>(durationsS.size)
        for (d in durationsS) {
            if (series.size < d) continue
            val best = FtpRampTest.bestRollingMean(series, d) ?: continue
            val w = best.roundToInt()
            if (w <= 0) continue
            out += PowerCurvePoint(
                durationS = d,
                watts = w,
                wattsPerKg = computeWattsPerKg(w, mass),
                rideId = rideId,
                isEstimated = false,
                rideDateMs = rideDateMs,
            )
        }
        return out
    }

    /**
     * Fallback-Leistungspunkte aus fahrtebenen-Zusammenfassungen, wenn keine
     * sekundengenauen Leistungsproben vorliegen. Nur messungsbasierte Werte
     * (`measured == true`) werden uebernommen; unrealistisches Gleichsetzen von
     * Stunden-Durchschnittsleistung mit 5s-Sprints wird vermieden.
     */
    fun forRideSummary(
        summary: RidePowerSummary,
        riderMassKg: Double? = null,
        durationsS: IntArray = KEY_DURATIONS_S,
    ): List<PowerCurvePoint> {
        if (!summary.measured || summary.durationS < 5) return emptyList()
        val mass = sanitizeMassKg(riderMassKg)
        val avgOrNp = summary.avgPowerW?.takeIf { it.isFinite() && it > 0.0 }
            ?: summary.normalizedPowerW?.takeIf { it.isFinite() && it > 0.0 }
        val best20 = summary.best20MinW?.takeIf { it.isFinite() && it > 0.0 }
        val maxW = summary.maxPowerW?.takeIf { it.isFinite() && it > 0.0 }

        val out = ArrayList<PowerCurvePoint>(durationsS.size)
        for (d in durationsS) {
            val rawW: Double? = when {
                d == 5 && maxW != null -> maxW
                d == 1200 && best20 != null && summary.durationS >= 1200 -> best20
                d == 3600 && summary.durationS >= 3600 && avgOrNp != null -> avgOrNp
                d == 1200 && summary.durationS >= 1200 && avgOrNp != null -> avgOrNp
                d == 300 && summary.durationS in 300 until 1200 && avgOrNp != null -> avgOrNp
                d == 60 && summary.durationS in 60 until 300 && avgOrNp != null -> avgOrNp
                d == 15 && summary.durationS in 15 until 60 && avgOrNp != null -> avgOrNp
                d == 5 && summary.durationS in 5 until 15 && avgOrNp != null -> avgOrNp
                else -> null
            }
            val w = rawW?.roundToInt()?.takeIf { it > 0 } ?: continue
            out += PowerCurvePoint(
                durationS = d,
                watts = w,
                wattsPerKg = computeWattsPerKg(w, mass),
                rideId = summary.rideId,
                isEstimated = true,
                rideDateMs = summary.createdAt,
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
        untilEpochMs: Long? = null,
    ): List<PowerCurvePoint> {
        val bestByDur = LinkedHashMap<Int, PowerCurvePoint>()
        for (ride in rides) {
            if (ride.planned) continue
            if (sinceEpochMs != null && ride.createdAt < sinceEpochMs) continue
            if (untilEpochMs != null && ride.createdAt > untilEpochMs) continue
            if (ride.points.none { it.power != null }) continue
            val curve = forRide(
                points = ride.points,
                riderMassKg = riderMassKg,
                rideId = ride.id,
                durationsS = durationsS,
                rideDateMs = ride.createdAt,
            )
            mergePoints(bestByDur, curve)
        }
        return buildList {
            for (d in durationsS) bestByDur[d]?.let(::add)
        }
    }

    /**
     * Berechnet die 90-Tage-Spitzenleistungskurve ueber die Schluesseldauern
     * (`5s`, `15s`, `1min`, `5min`, `20min`, `60min`), kombiniert Fahrten mit
     * sekundengenauen Leistungsproben sowie optionale Zusammenfassungs-Fallbacks
     * und bestimmt bei ausreichender Datenbasis das Fahrerprofil ([RiderPhenotype]).
     */
    fun ninetyDayCurve(
        rides: List<Ride>,
        summaryFallbacks: List<RidePowerSummary> = emptyList(),
        riderMassKg: Double? = null,
        nowMs: Long = System.currentTimeMillis(),
        windowDays: Int = WINDOW_DAYS_90,
        durationsS: IntArray = KEY_DURATIONS_S,
    ): PowerCurveSummary {
        val safeWindow = windowDays.coerceAtLeast(1)
        val cutoffMs = nowMs - safeWindow.toLong() * DAY_MS
        val bestByDur = LinkedHashMap<Int, PowerCurvePoint>()
        val sampleRideIds = HashSet<String>()
        val contributingRideIds = HashSet<String>()

        for (ride in rides) {
            if (ride.planned) continue
            if (ride.createdAt < cutoffMs || ride.createdAt > nowMs) continue
            if (ride.points.none { it.power != null }) continue
            val curve = forRide(
                points = ride.points,
                riderMassKg = riderMassKg,
                rideId = ride.id,
                durationsS = durationsS,
                rideDateMs = ride.createdAt,
            )
            if (curve.isNotEmpty()) {
                sampleRideIds += ride.id
                contributingRideIds += ride.id
                mergePoints(bestByDur, curve)
            }
        }

        for (summary in summaryFallbacks) {
            if (summary.rideId in sampleRideIds) continue
            if (summary.createdAt < cutoffMs || summary.createdAt > nowMs) continue
            val fallbackPoints = forRideSummary(
                summary = summary,
                riderMassKg = riderMassKg,
                durationsS = durationsS,
            )
            if (fallbackPoints.isNotEmpty()) {
                contributingRideIds += summary.rideId
                mergePoints(bestByDur, fallbackPoints)
            }
        }

        val orderedPoints = buildList {
            for (d in durationsS) bestByDur[d]?.let(::add)
        }
        val phenotype = classifyPhenotype(orderedPoints, riderMassKg)
        return PowerCurveSummary(
            points = orderedPoints,
            windowDays = safeWindow,
            rideCount = contributingRideIds.size,
            phenotype = phenotype,
            hasEstimatedFallback = orderedPoints.any { it.isEstimated },
        )
    }

    /**
     * Bestimmt den Fahrer-Phaenotyp aus den Schluesseldauern (`5s`, `1min`,
     * `5min`, `20min`, optional `60min` & W/kg). Liefert `null`, wenn eine der
     * vier Kerndauern (`5s`, `1min`, `5min`, `20min`) fehlt.
     */
    fun classifyPhenotype(
        points: List<PowerCurvePoint>,
        riderMassKg: Double? = null,
    ): RiderPhenotype? {
        val p5 = points.firstOrNull { it.durationS == 5 }?.watts?.takeIf { it > 0 } ?: return null
        val p60 = points.firstOrNull { it.durationS == 60 }?.watts?.takeIf { it > 0 } ?: return null
        val p300 = points.firstOrNull { it.durationS == 300 }?.watts?.takeIf { it > 0 } ?: return null
        val p1200 = points.firstOrNull { it.durationS == 1200 }?.watts?.takeIf { it > 0 } ?: return null
        val p3600 = points.firstOrNull { it.durationS == 3600 }?.watts?.takeIf { it > 0 }

        val sprintTo20 = p5.toDouble() / p1200
        val sprintTo1m = p5.toDouble() / p60
        val oneMinTo20 = p60.toDouble() / p1200
        val fiveMinTo20 = p300.toDouble() / p1200
        val enduranceRetention = p3600?.let { it.toDouble() / p1200 }
        val wkg20 = sanitizeMassKg(riderMassKg)?.let { p1200 / it }

        return when {
            sprintTo20 >= 3.30 && (sprintTo1m >= 1.55 || sprintTo20 >= 3.55) -> RiderPhenotype.SPRINTER
            oneMinTo20 >= 1.72 || (fiveMinTo20 >= 1.24 && oneMinTo20 >= 1.55) -> RiderPhenotype.PUNCHEUR
            wkg20 != null && wkg20 >= 4.00 && sprintTo20 <= 2.90 && oneMinTo20 <= 1.68 -> RiderPhenotype.CLIMBER
            (sprintTo20 <= 2.55 && oneMinTo20 <= 1.50 && fiveMinTo20 <= 1.18) ||
                (enduranceRetention != null && enduranceRetention >= 0.87 && sprintTo20 <= 2.85) -> RiderPhenotype.ENDURANCE
            else -> RiderPhenotype.ALL_ROUNDER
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

    private fun mergePoints(
        bestByDur: MutableMap<Int, PowerCurvePoint>,
        candidates: List<PowerCurvePoint>,
    ) {
        for (pt in candidates) {
            val prev = bestByDur[pt.durationS]
            if (prev == null ||
                pt.watts > prev.watts ||
                (pt.watts == prev.watts && !pt.isEstimated && prev.isEstimated)
            ) {
                bestByDur[pt.durationS] = pt
            }
        }
    }

    private fun sanitizeMassKg(massKg: Double?): Double? =
        massKg?.takeIf { it.isFinite() && it > MIN_VALID_MASS_KG }

    private fun computeWattsPerKg(watts: Int, massKg: Double?): Double? =
        massKg?.let { (watts / it * 100.0).roundToInt() / 100.0 }
}
