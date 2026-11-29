package de.trailscape.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * # Jahresrueckblick („Year in Sport“ — Vorbild Strava)
 *
 * Fasst alle gefahrenen Touren eines Kalenderjahres zusammen: Distanz,
 * Hoehenmeter, Fahrzeit, Indoor/Outdoor-Anteil, laengste Tour, groesster
 * Anstieg, aktive Tage und Monatsverlauf.
 */
data class YearlyRecapSummary(
    val year: Int,
    val totalRides: Int,
    val indoorRides: Int,
    val outdoorRides: Int,
    val totalKm: Double,
    val totalAscentM: Double,
    val totalMovingS: Int,
    val longestRideKm: Double,
    val biggestAscentM: Double,
    val activeDays: Int,
    val monthlyKm: List<Double>, // 12 Eintraege (Jan..Dez)
)

object YearlyRecap {
    fun compute(
        rides: List<RideInfo>,
        year: Int,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): YearlyRecapSummary {
        val monthly = DoubleArray(12)
        val activeDates = HashSet<LocalDate>()
        var totalRides = 0
        var indoorRides = 0
        var outdoorRides = 0
        var totalKm = 0.0
        var totalAscent = 0.0
        var totalMovingS = 0
        var longestKm = 0.0
        var biggestAscent = 0.0

        for (r in rides) {
            if (r.planned) continue
            val date = Instant.ofEpochMilli(r.createdAt).atZone(zoneId).toLocalDate()
            if (date.year != year) continue
            totalRides++
            if (r.indoor) indoorRides++ else outdoorRides++
            val km = r.stats.distanceKm
            val asc = r.stats.ascentM
            val mov = r.stats.movingTimeS ?: r.stats.durationS ?: 0
            totalKm += km
            totalAscent += asc
            totalMovingS += mov
            if (km > longestKm) longestKm = km
            if (asc > biggestAscent) biggestAscent = asc
            activeDates += date
            monthly[date.monthValue - 1] += km
        }

        return YearlyRecapSummary(
            year = year,
            totalRides = totalRides,
            indoorRides = indoorRides,
            outdoorRides = outdoorRides,
            totalKm = (totalKm * 10.0).roundToInt() / 10.0,
            totalAscentM = totalAscent,
            totalMovingS = totalMovingS,
            longestRideKm = (longestKm * 10.0).roundToInt() / 10.0,
            biggestAscentM = biggestAscent,
            activeDays = activeDates.size,
            monthlyKm = monthly.map { (it * 10.0).roundToInt() / 10.0 },
        )
    }
}
