package de.trailscape.core.indoor

import de.trailscape.core.TrackPoint
import kotlin.math.roundToInt

/**
 * Auswertung eines FTP-Stufentests (Ramp Test) und eines 20-Minuten-FTP-Tests.
 *
 * Standardformel (Zwift / TrainerRoad):
 * - **Stufentest:** `FTP = 0,75 × bestes gleitendes 60-s-Leistungsmittel`
 * - **20-Min-Test:** `FTP = 0,95 × bestes gleitendes 1200-s-Leistungsmittel`
 */
data class FtpTestEvaluation(
    val estimatedFtpW: Int,
    val peakWindowPowerW: Int,
    val windowSeconds: Int,
    val deltaFromPreviousW: Int?,
)

object FtpRampTest {
    const val RAMP_FACTOR: Double = 0.75
    const val TWENTY_MIN_FACTOR: Double = 0.95
    private const val MIN_RAMP_SAMPLES = 360 // mind. 6 Minuten fuer belastbaren Stufentest
    private const val MIN_VALID_POWER_W = 80.0

    /**
     * Berechnet die geschaetzte FTP aus den aufgezeichneten Punkten eines
     * Stufentests (1 Punkt/Sekunde oder beliebige Zeitstempel).
     * Liefert `null`, wenn zu wenig Leistungsdaten vorliegen.
     */
    fun evaluateRampTest(points: List<TrackPoint>, previousFtpW: Int? = null): FtpTestEvaluation? {
        val powerSeries = buildOneSecondPowerSeries(points)
        if (powerSeries.size < MIN_RAMP_SAMPLES) return null
        val best60 = bestRollingMean(powerSeries, 60) ?: return null
        if (best60 < MIN_VALID_POWER_W) return null
        val ftp = (best60 * RAMP_FACTOR).roundToInt().coerceIn(60, 600)
        return FtpTestEvaluation(
            estimatedFtpW = ftp,
            peakWindowPowerW = best60.roundToInt(),
            windowSeconds = 60,
            deltaFromPreviousW = previousFtpW?.let { ftp - it },
        )
    }

    /**
     * Berechnet die geschaetzte FTP aus einem 20-Minuten-Test (`0,95 × bestes 20-min-Mittel`).
     */
    fun evaluate20MinTest(points: List<TrackPoint>, previousFtpW: Int? = null): FtpTestEvaluation? {
        val powerSeries = buildOneSecondPowerSeries(points)
        if (powerSeries.size < 1200) return null
        val best1200 = bestRollingMean(powerSeries, 1200) ?: return null
        if (best1200 < MIN_VALID_POWER_W) return null
        val ftp = (best1200 * TWENTY_MIN_FACTOR).roundToInt().coerceIn(60, 600)
        return FtpTestEvaluation(
            estimatedFtpW = ftp,
            peakWindowPowerW = best1200.roundToInt(),
            windowSeconds = 1200,
            deltaFromPreviousW = previousFtpW?.let { ftp - it },
        )
    }

    internal fun buildOneSecondPowerSeries(points: List<TrackPoint>): DoubleArray {
        val withPower = points.filter { it.power != null }
        if (withPower.isEmpty()) return DoubleArray(0)
        val timed = withPower.filter { it.time != null }.sortedBy { it.time!! }
        val firstT = timed.firstOrNull()?.time
        val lastT = timed.lastOrNull()?.time
        if (firstT == null || lastT == null || lastT <= firstT) {
            return DoubleArray(withPower.size) { withPower[it].power!!.toDouble().coerceAtLeast(0.0) }
        }
        val totalS = ((lastT - firstT) / 1000L).toInt().coerceIn(1, 24 * 3600)
        val out = DoubleArray(totalS + 1)
        var lastIdx = 0
        var lastVal = timed.first().power!!.toDouble().coerceAtLeast(0.0)
        out[0] = lastVal
        for (p in timed) {
            val t = p.time!!
            val idx = ((t - firstT) / 1000L).toInt().coerceIn(0, totalS)
            val v = p.power!!.toDouble().coerceAtLeast(0.0)
            if (idx > lastIdx) {
                val gap = idx - lastIdx
                val fill = if (gap <= 5) lastVal else 0.0
                for (k in (lastIdx + 1) until idx) out[k] = fill
            }
            out[idx] = v
            lastIdx = idx
            lastVal = v
        }
        return out
    }

    internal fun bestRollingMean(series: DoubleArray, windowS: Int): Double? {
        if (windowS <= 0 || series.size < windowS) return null
        var sum = 0.0
        for (i in 0 until windowS) sum += series[i]
        var best = sum / windowS
        for (i in windowS until series.size) {
            sum += series[i] - series[i - windowS]
            val avg = sum / windowS
            if (avg > best) best = avg
        }
        return best
    }
}
