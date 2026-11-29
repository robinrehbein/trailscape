package de.trailscape.app.ui.training

import de.trailscape.core.LoadSource
import de.trailscape.core.Ride
import de.trailscape.core.RideInfo
import de.trailscape.core.RideLoadFacts
import de.trailscape.core.TrackPoint
import de.trailscape.core.TrainingProfile
import de.trailscape.core.computeRideLoadForRide
import de.trailscape.core.i18n.CoreTexts
import de.trailscape.core.i18n.CoreTextsDe
import de.trailscape.core.loadRatioBandHigh
import de.trailscape.core.loadRatioBandLow
import de.trailscape.core.maxEftpW
import de.trailscape.core.maxLoad
import de.trailscape.core.maxSegmentDtS
import de.trailscape.core.minChronicWeeklyLoad
import de.trailscape.core.minEftpW
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-Kotlin domain logic for automatic eFTP estimation and combined
 * Indoor + Outdoor training load & form insights.
 *
 * Intentionally free of Android imports so it can be exercised directly by
 * fast JVM unit tests (`TrainingLoadAndEftpTest`).
 */

/** Lookback window for automatic eFTP estimation (90 days, matching `:core`). */
const val EFTP_WINDOW_DAYS: Long = 90L

/** Minimum measured power duration required for a ride to qualify for eFTP (20 minutes). */
const val EFTP_MIN_DURATION_S: Double = 20.0 * 60.0

/** Standard Coggan 20-minute multiplier (`0.95 * best 20-min power`). */
const val EFTP_TWENTY_MIN_FACTOR: Double = 0.95

/** Minimum difference from configured FTP (in W) before offering a 1-tap apply prompt. */
const val EFTP_MIN_APPLY_DELTA_W: Int = 5

/** Minimum average power inside a qualifying effort window to filter sensor noise/zeroes. */
const val EFTP_MIN_VALID_POWER_W: Double = 50.0

private const val EFTP_MIN_WATTS: Int = 60
private const val EFTP_MAX_WATTS: Int = 600
private const val EFTP_MIN_WINDOW_COVERAGE: Double = 0.90
private const val DAY_MS: Long = 24L * 60L * 60L * 1000L

/** Acute load rolling calendar-day window (today + prior 6 days). */
const val ACUTE_WINDOW_DAYS: Long = 7L

/** Chronic weekly baseline rolling calendar-day window (4 weeks). */
const val CHRONIC_WINDOW_DAYS: Long = 28L

/** Minimum history span in days before classifying ratio-based form states. */
const val MIN_HISTORY_DAYS_FOR_FORM: Int = 14

/** Duration-adjusted eFTP curve multipliers: (window seconds, FTP factor). */
private val EFTP_DURATION_CURVE: List<Pair<Double, Double>> = listOf(
    1200.0 to 0.95, // 20 min
    1800.0 to 0.97, // 30 min
    2700.0 to 0.99, // 45 min
    3600.0 to 1.00, // 60 min
)

/**
 * Result of automatic eFTP detection across recent rides with measured power data.
 *
 * Never overwrites the user's configured FTP silently — callers check
 * [shouldOfferApply] (when `deltaFromCurrentFtp == null` or `|delta| >= 5 W`)
 * to present an explicit apply action.
 */
data class EftpEstimate(
    val watts: Int,
    val deltaFromCurrentFtp: Int?,
    val basedOnRides: Int,
    val sourceDateMs: Long,
) {
    /**
     * `true` when the user has no configured FTP yet (`deltaFromCurrentFtp == null`)
     * or the estimated value differs from the configured FTP by at least
     * [EFTP_MIN_APPLY_DELTA_W] (5 W).
     */
    val shouldOfferApply: Boolean
        get() = deltaFromCurrentFtp == null || abs(deltaFromCurrentFtp) >= EFTP_MIN_APPLY_DELTA_W
}

/** High-level training load balance state derived from acute/chronic load ratio. */
enum class TrainingFormState {
    /** Acute 7d load is notably below chronic weekly baseline (`ratio < 0.8`). */
    FRESH,

    /** Acute 7d load is within the productive range (`0.8 <= ratio <= 1.5`). */
    PRODUCTIVE,

    /** Acute 7d load spikes above the chronic weekly baseline (`ratio > 1.5`). */
    HIGH_LOAD,

    /** Less than 14 days of history or chronic baseline below minimum threshold. */
    BUILDING,
}

/**
 * Combined Indoor + Outdoor training load, form classification, and volume split.
 */
data class TrainingLoadSummary(
    val acuteLoad7d: Double,
    val chronicWeeklyLoad28d: Double,
    val loadRatio: Double?,
    val formState: TrainingFormState,
    val indoorKm7d: Double,
    val indoorMinutes7d: Int,
    val indoorRides7d: Int,
    val indoorLoad7d: Double,
    val outdoorKm7d: Double,
    val outdoorMinutes7d: Int,
    val outdoorRides7d: Int,
    val outdoorLoad7d: Double,
    val indoorKm28d: Double,
    val indoorMinutes28d: Int,
    val indoorRides28d: Int,
    val indoorLoad28d: Double,
    val outdoorKm28d: Double,
    val outdoorMinutes28d: Int,
    val outdoorRides28d: Int,
    val outdoorLoad28d: Double,
    val historyDays: Int,
) {
    val totalKm7d: Double get() = indoorKm7d + outdoorKm7d
    val totalMinutes7d: Int get() = indoorMinutes7d + outdoorMinutes7d
    val totalRides7d: Int get() = indoorRides7d + outdoorRides7d

    val totalKm28d: Double get() = indoorKm28d + outdoorKm28d
    val totalMinutes28d: Int get() = indoorMinutes28d + outdoorMinutes28d
    val totalRides28d: Int get() = indoorRides28d + outdoorRides28d
    val totalLoad28d: Double get() = indoorLoad28d + outdoorLoad28d

    val hasData: Boolean get() = totalRides28d > 0 || acuteLoad7d > 0.0 || chronicWeeklyLoad28d > 0.0

    /** Share of indoor volume over the last 28 days (`0.0..1.0`). */
    val indoorShare28d: Double
        get() = when {
            totalKm28d > 0.0 -> (indoorKm28d / totalKm28d).coerceIn(0.0, 1.0)
            totalMinutes28d > 0 -> (indoorMinutes28d.toDouble() / totalMinutes28d).coerceIn(0.0, 1.0)
            totalLoad28d > 0.0 -> (indoorLoad28d / totalLoad28d).coerceIn(0.0, 1.0)
            else -> 0.0
        }

    companion object {
        val EMPTY = TrainingLoadSummary(
            acuteLoad7d = 0.0,
            chronicWeeklyLoad28d = 0.0,
            loadRatio = null,
            formState = TrainingFormState.BUILDING,
            indoorKm7d = 0.0,
            indoorMinutes7d = 0,
            indoorRides7d = 0,
            indoorLoad7d = 0.0,
            outdoorKm7d = 0.0,
            outdoorMinutes7d = 0,
            outdoorRides7d = 0,
            outdoorLoad7d = 0.0,
            indoorKm28d = 0.0,
            indoorMinutes28d = 0,
            indoorRides28d = 0,
            indoorLoad28d = 0.0,
            outdoorKm28d = 0.0,
            outdoorMinutes28d = 0,
            outdoorRides28d = 0,
            outdoorLoad28d = 0.0,
            historyDays = 0,
        )
    }
}

private data class PowerInterval(
    val startS: Double,
    val endS: Double,
    val dtS: Double,
    val powerW: Double,
)

private fun extractPowerIntervals(points: List<TrackPoint>): List<PowerInterval> {
    val timed = points.filter { it.time != null }.sortedBy { it.time!! }
    if (timed.size < 2) return emptyList()

    val t0 = timed.first().time!!
    val intervals = ArrayList<PowerInterval>(timed.size)
    var firstValidDt: Double? = null

    for (i in 1 until timed.size) {
        val startS = (timed[i - 1].time!! - t0) / 1000.0
        val endS = (timed[i].time!! - t0) / 1000.0
        val dtS = endS - startS
        if (dtS <= 0.0 || dtS > maxSegmentDtS) continue
        val p = timed[i].power ?: continue
        if (p < 0) continue
        if (firstValidDt == null) firstValidDt = dtS
        intervals += PowerInterval(
            startS = startS,
            endS = endS,
            dtS = dtS,
            powerW = p.toDouble(),
        )
    }

    // Account for the initial timestamp sample (`timed[0]`) when points are sampled regularly
    // (e.g., 1200 1s points spanning 0..1199s represent 1200 seconds of recorded effort).
    val firstPower = timed.first().power
    val leadDt = firstValidDt
    if (firstPower != null && firstPower >= 0 && leadDt != null && leadDt <= 10.0) {
        intervals.add(
            0,
            PowerInterval(
                startS = -leadDt,
                endS = 0.0,
                dtS = leadDt,
                powerW = firstPower.toDouble(),
            ),
        )
    }
    return intervals
}

private fun bestRollingMeanInWindow(intervals: List<PowerInterval>, windowS: Double): Double? {
    if (intervals.isEmpty()) return null
    val totalPowerS = intervals.sumOf { it.dtS }
    if (totalPowerS < windowS * EFTP_MIN_WINDOW_COVERAGE) return null

    var lo = 0
    var fullDt = 0.0
    var fullSum = 0.0
    var best: Double? = null

    for (hi in intervals.indices) {
        val cur = intervals[hi]
        fullDt += cur.dtS
        fullSum += cur.dtS * cur.powerW

        val wEnd = cur.endS
        val wStart = wEnd - windowS
        while (lo <= hi && intervals[lo].endS <= wStart) {
            fullDt -= intervals[lo].dtS
            fullSum -= intervals[lo].dtS * intervals[lo].powerW
            lo++
        }
        if (lo > hi) continue

        val first = intervals[lo]
        val clippedBefore = if (first.startS < wStart) wStart - first.startS else 0.0
        val activeDt = fullDt - clippedBefore
        if (activeDt < windowS * EFTP_MIN_WINDOW_COVERAGE) continue

        val weightedSum = fullSum - clippedBefore * first.powerW
        val mean = weightedSum / activeDt
        if (best == null || mean > best) {
            best = mean
        }
    }
    return best
}

private fun estimateEftpForRide(ride: Ride): Int? {
    if (ride.planned) return null
    val intervals = extractPowerIntervals(ride.points)
    val totalPowerS = intervals.sumOf { it.dtS }
    if (totalPowerS < EFTP_MIN_DURATION_S) return null

    var bestFtp: Double? = null
    for ((windowS, factor) in EFTP_DURATION_CURVE) {
        if (totalPowerS < windowS * EFTP_MIN_WINDOW_COVERAGE) continue
        val meanW = bestRollingMeanInWindow(intervals, windowS) ?: continue
        if (meanW < EFTP_MIN_VALID_POWER_W) continue
        val candidate = meanW * factor
        if (bestFtp == null || candidate > bestFtp) {
            bestFtp = candidate
        }
    }

    val raw = bestFtp ?: return null
    if (raw < EFTP_MIN_VALID_POWER_W * EFTP_TWENTY_MIN_FACTOR) return null
    return raw.roundToInt().coerceIn(EFTP_MIN_WATTS, EFTP_MAX_WATTS)
}

/**
 * Estimates FTP from recent qualifying [Ride] records (both indoor and outdoor)
 * within the last [EFTP_WINDOW_DAYS] days.
 *
 * A ride qualifies when it is not planned, falls within `[nowMs - 90d, nowMs]`,
 * and contains at least 20 minutes of measured power data (`TrackPoint.power`).
 * Returns `null` if no qualifying rides exist.
 */
fun estimateEftp(
    rides: List<Ride>,
    currentFtpW: Int? = null,
    nowMs: Long = System.currentTimeMillis(),
): EftpEstimate? {
    val cutoffMs = nowMs - EFTP_WINDOW_DAYS * DAY_MS
    var bestWatts: Int? = null
    var bestDateMs = 0L
    var qualifyingCount = 0

    for (ride in rides) {
        if (ride.planned) continue
        if (ride.createdAt < cutoffMs || ride.createdAt > nowMs) continue
        val candidateWatts = estimateEftpForRide(ride) ?: continue
        qualifyingCount++
        if (bestWatts == null || candidateWatts > bestWatts ||
            (candidateWatts == bestWatts && ride.createdAt > bestDateMs)
        ) {
            bestWatts = candidateWatts
            bestDateMs = ride.createdAt
        }
    }

    val watts = bestWatts ?: return null
    return EftpEstimate(
        watts = watts,
        deltaFromCurrentFtp = currentFtpW?.let { watts - it },
        basedOnRides = qualifyingCount,
        sourceDateMs = bestDateMs,
    )
}

/**
 * Fast cached-facts equivalent of [estimateEftp] used inside `computeInsights`
 * so `TrainingInsights` avoids re-reading unchanged ride JSON files from disk.
 */
internal fun estimateEftpFromFacts(
    ordered: List<RideInfo>,
    factsById: Map<String, RideLoadFacts>,
    currentFtpW: Int? = null,
    nowMs: Long = System.currentTimeMillis(),
): EftpEstimate? {
    val cutoffMs = nowMs - EFTP_WINDOW_DAYS * DAY_MS
    var bestWatts: Int? = null
    var bestDateMs = 0L
    var qualifyingCount = 0

    for (ride in ordered) {
        if (ride.planned) continue
        if (ride.createdAt < cutoffMs || ride.createdAt > nowMs) continue
        val facts = factsById[ride.id] ?: continue
        if (!facts.physicsAvailable || !facts.physicsMeasured) continue
        val best20 = facts.bestTwentyMinW ?: continue
        if (best20 < EFTP_MIN_VALID_POWER_W) continue

        val ftp20 = best20 * EFTP_TWENTY_MIN_FACTOR
        val ftp60 = if (facts.physicsMovingTimeS >= 3600.0 && facts.physicsAvgPowerW >= EFTP_MIN_VALID_POWER_W) {
            facts.physicsAvgPowerW
        } else {
            0.0
        }
        val candidateWatts = max(ftp20, ftp60).roundToInt().coerceIn(EFTP_MIN_WATTS, EFTP_MAX_WATTS)
        qualifyingCount++
        if (bestWatts == null || candidateWatts > bestWatts ||
            (candidateWatts == bestWatts && ride.createdAt > bestDateMs)
        ) {
            bestWatts = candidateWatts
            bestDateMs = ride.createdAt
        }
    }

    val watts = bestWatts ?: return null
    return EftpEstimate(
        watts = watts,
        deltaFromCurrentFtp = currentFtpW?.let { watts - it },
        basedOnRides = qualifyingCount,
        sourceDateMs = bestDateMs,
    )
}

/**
 * Classifies acute-vs-chronic load balance into one of the four form states.
 */
fun classifyTrainingForm(
    acuteLoad7d: Double,
    chronicWeeklyLoad28d: Double,
    historyDays: Int,
): TrainingFormState {
    if (historyDays < MIN_HISTORY_DAYS_FOR_FORM || chronicWeeklyLoad28d < minChronicWeeklyLoad) {
        return TrainingFormState.BUILDING
    }
    val ratio = acuteLoad7d / chronicWeeklyLoad28d
    return when {
        ratio < loadRatioBandLow -> TrainingFormState.FRESH
        ratio <= loadRatioBandHigh -> TrainingFormState.PRODUCTIVE
        else -> TrainingFormState.HIGH_LOAD
    }
}

private fun rideLoadForStandalone(
    ride: Ride,
    profile: TrainingProfile,
    eftpW: Double?,
    texts: CoreTexts,
): Double {
    val computed = computeRideLoadForRide(ride, profile, eftpW = eftpW, texts = texts)
    if (computed.source == LoadSource.HERZFREQUENZ ||
        computed.source == LoadSource.LEISTUNG ||
        computed.source == LoadSource.PHYSIK
    ) {
        return computed.load
    }

    // Fallback for stationary indoor rides with measured power and zero GPS movement
    // where `computePhysicsEstimate` suppresses output due to distance < 200 m.
    val intervals = extractPowerIntervals(ride.points)
    val powerDurationS = intervals.sumOf { it.dtS }
    if (powerDurationS >= 60.0) {
        val avgPowerW = intervals.sumOf { it.dtS * it.powerW } / powerDurationS
        if (avgPowerW > 0.0) {
            val ftp = (eftpW ?: profile.eftpW).coerceIn(minEftpW, maxEftpW)
            val intensity = avgPowerW / ftp
            return min((powerDurationS / 3600.0) * intensity * intensity * 100.0, maxLoad)
        }
    }
    return if (computed.available) computed.load else 0.0
}

private fun rideSeconds(ride: RideInfo): Int =
    ride.stats.movingTimeS?.takeIf { it > 0 }
        ?: ride.stats.durationS?.takeIf { it > 0 }
        ?: 0

/**
 * Computes combined Indoor + Outdoor 7-day acute load, 28-day chronic weekly baseline,
 * load ratio/form state, and Indoor vs Outdoor km/minutes splits directly from saved [Ride]s.
 */
fun computeTrainingLoadSummary(
    rides: List<Ride>,
    profile: TrainingProfile = TrainingProfile(ageYears = 40),
    nowMs: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
    eftpW: Double? = null,
    texts: CoreTexts = CoreTextsDe,
): TrainingLoadSummary {
    val ridden = rides.filter { !it.planned }
    if (ridden.isEmpty()) return TrainingLoadSummary.EMPTY

    val loads = HashMap<String, Double>(ridden.size)
    for (ride in ridden) {
        loads[ride.id] = rideLoadForStandalone(ride, profile, eftpW = eftpW, texts = texts)
    }
    return computeTrainingLoadSummaryFromInfos(
        rides = ridden,
        rideLoads = loads,
        nowMs = nowMs,
        zoneId = zoneId,
    )
}

/**
 * Shared aggregation over [RideInfo]s and pre-computed per-ride loads (`TrainingInsights.rideLoads`).
 */
fun computeTrainingLoadSummaryFromInfos(
    rides: List<RideInfo>,
    rideLoads: Map<String, Double>,
    nowMs: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): TrainingLoadSummary {
    val ridden = rides.filter { !it.planned }
    if (ridden.isEmpty()) return TrainingLoadSummary.EMPTY

    val today: LocalDate = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
    val acuteStart: LocalDate = today.minusDays(ACUTE_WINDOW_DAYS - 1)
    val chronicStart: LocalDate = today.minusDays(CHRONIC_WINDOW_DAYS - 1)

    var earliestDay: LocalDate? = null
    var indoorKm7d = 0.0
    var indoorSec7d = 0L
    var indoorRides7d = 0
    var indoorLoad7d = 0.0
    var outdoorKm7d = 0.0
    var outdoorSec7d = 0L
    var outdoorRides7d = 0
    var outdoorLoad7d = 0.0

    var indoorKm28d = 0.0
    var indoorSec28d = 0L
    var indoorRides28d = 0
    var indoorLoad28d = 0.0
    var outdoorKm28d = 0.0
    var outdoorSec28d = 0L
    var outdoorRides28d = 0
    var outdoorLoad28d = 0.0

    for (ride in ridden) {
        val day = Instant.ofEpochMilli(ride.createdAt).atZone(zoneId).toLocalDate()
        if (day.isAfter(today)) continue
        if (earliestDay == null || day.isBefore(earliestDay)) {
            earliestDay = day
        }

        if (day.isBefore(chronicStart)) continue

        val km = ride.stats.distanceKm.coerceAtLeast(0.0)
        val sec = rideSeconds(ride).toLong()
        val load = (rideLoads[ride.id] ?: 0.0).takeIf { it.isFinite() && it >= 0.0 } ?: 0.0

        if (ride.indoor) {
            indoorKm28d += km
            indoorSec28d += sec
            indoorRides28d++
            indoorLoad28d += load
        } else {
            outdoorKm28d += km
            outdoorSec28d += sec
            outdoorRides28d++
            outdoorLoad28d += load
        }

        if (!day.isBefore(acuteStart)) {
            if (ride.indoor) {
                indoorKm7d += km
                indoorSec7d += sec
                indoorRides7d++
                indoorLoad7d += load
            } else {
                outdoorKm7d += km
                outdoorSec7d += sec
                outdoorRides7d++
                outdoorLoad7d += load
            }
        }
    }

    val historyDays = earliestDay?.let { (ChronoUnit.DAYS.between(it, today).toInt() + 1).coerceAtLeast(1) } ?: 0
    val acuteLoad7d = indoorLoad7d + outdoorLoad7d
    val chronicWeeklyLoad28d = (indoorLoad28d + outdoorLoad28d) / 4.0
    val formState = classifyTrainingForm(
        acuteLoad7d = acuteLoad7d,
        chronicWeeklyLoad28d = chronicWeeklyLoad28d,
        historyDays = historyDays,
    )
    val loadRatio = if (formState != TrainingFormState.BUILDING && chronicWeeklyLoad28d > 0.0) {
        acuteLoad7d / chronicWeeklyLoad28d
    } else {
        null
    }

    return TrainingLoadSummary(
        acuteLoad7d = acuteLoad7d,
        chronicWeeklyLoad28d = chronicWeeklyLoad28d,
        loadRatio = loadRatio,
        formState = formState,
        indoorKm7d = indoorKm7d,
        indoorMinutes7d = (indoorSec7d / 60.0).roundToInt(),
        indoorRides7d = indoorRides7d,
        indoorLoad7d = indoorLoad7d,
        outdoorKm7d = outdoorKm7d,
        outdoorMinutes7d = (outdoorSec7d / 60.0).roundToInt(),
        outdoorRides7d = outdoorRides7d,
        outdoorLoad7d = outdoorLoad7d,
        indoorKm28d = indoorKm28d,
        indoorMinutes28d = (indoorSec28d / 60.0).roundToInt(),
        indoorRides28d = indoorRides28d,
        indoorLoad28d = indoorLoad28d,
        outdoorKm28d = outdoorKm28d,
        outdoorMinutes28d = (outdoorSec28d / 60.0).roundToInt(),
        outdoorRides28d = outdoorRides28d,
        outdoorLoad28d = outdoorLoad28d,
        historyDays = historyDays,
    )
}
