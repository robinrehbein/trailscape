package de.trailscape.app.indoor

import de.trailscape.core.indoor.IndoorRoute
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Ein aus dem Strecken-Hoehenprofil abgeleitetes Wertungssegment (Anstieg oder Ziel-Sprint).
 */
data class IndoorSegment(
    val id: String,
    val name: String,
    val startM: Double,
    val endM: Double,
    val avgGradePct: Double,
    val gainM: Double,
    val isClimb: Boolean,
) {
    val lengthM: Double get() = (endM - startM).coerceAtLeast(0.0)
}

/**
 * Ein vollstaendig durchfahrenes Wertungssegment samt gemessener Segmentzeit.
 */
data class CompletedIndoorSegment(
    val segment: IndoorSegment,
    val elapsedSec: Int,
)

/**
 * Live-Fortschritt innerhalb eines aktiven Segments fuer das HUD-Banner.
 */
data class IndoorActiveSegment(
    val segment: IndoorSegment,
    val name: String,
    val isClimb: Boolean,
    val avgGradePct: Double,
    val totalM: Double,
    val remainingM: Double,
    val elapsedSec: Int,
    val progress: Float,
)

/**
 * Deterministische Segment-Erkennung und Live-Verfolgung fuer Indoor-Strecken
 * (ohne Android-Abhaengigkeiten).
 *
 * Erkannt werden:
 *  * Anstiege ab [MIN_CLIMB_LENGTH_M] (150 m) mit mindestens [MIN_CLIMB_AVG_GRADE_PCT] (3,5 %)
 *    mittlerer Steigung;
 *  * ein Ziel-Sprint ueber die letzten [SPRINT_LENGTH_M] (300 m) auf Strecken ab
 *    [MIN_SPRINT_ROUTE_LENGTH_M] (1,5 km), sofern dort kein Anstieg liegt.
 */
class IndoorSegmentTracker(
    route: IndoorRoute,
) {
    val segments: List<IndoorSegment> = deriveSegments(route)
    private val routeLengthM: Double = if (route.points.size >= 2 && route.lengthM.isFinite()) route.lengthM.coerceAtLeast(0.0) else 0.0
    private val isLoop: Boolean = route.isLoop

    private var activeSegment: IndoorSegment? = null
    private var pendingCompletedSegment: CompletedIndoorSegment? = null
    private var elapsedMs: Long = 0L
    private var lastNowMs: Long? = null
    private var lastPosM: Double? = null
    private var lastRunning: Boolean = false

    /** Setzt den laufenden Segmentzustand zurueck. */
    fun reset() {
        activeSegment = null
        pendingCompletedSegment = null
        elapsedMs = 0L
        lastNowMs = null
        lastPosM = null
        lastRunning = false
    }

    /**
     * Liefert das zuletzt waehrend der Fahrt vollstaendig durchfahrene Segment genau einmal
     * und loescht das Ereignis danach (z. B. fuer Konfetti & Zielbogen-Ton).
     */
    fun pollCompletedSegment(): IndoorSegment? = pollCompletedSegmentResult()?.segment

    /**
     * Liefert das zuletzt vollstaendig durchfahrene Segment samt echter gemessener
     * Segmentzeit in Sekunden genau einmal und loescht das Ereignis danach.
     */
    fun pollCompletedSegmentResult(): CompletedIndoorSegment? {
        val completed = pendingCompletedSegment
        pendingCompletedSegment = null
        return completed
    }

    /**
     * Schreibt den aktiven Segmentfortschritt fuer die Position [routeDistM] fort.
     * Liefert `null`, wenn der Fahrer ausserhalb jedes Segments liegt.
     */
    fun update(nowMs: Long, running: Boolean, routeDistM: Double): IndoorActiveSegment? {
        if (segments.isEmpty() || routeLengthM <= 0.0 || !routeDistM.isFinite()) {
            resetTracking(nowMs, running, null)
            return null
        }

        val pos = normalizeDist(routeDistM)
        val prev = activeSegment
        val prevPos = lastPosM
        val wasRunning = lastRunning
        val jumpedBack = prevPos != null && pos < prevPos - BACKWARD_RESET_M && !(isLoop && prevPos > routeLengthM * 0.8 && pos < routeLengthM * 0.2)
        val wrappedForward = isLoop && prevPos != null && prevPos > routeLengthM * 0.8 && pos < routeLengthM * 0.2
        val matched = segments.firstOrNull { pos >= it.startM && pos < it.endM }

        if (prev != null && !jumpedBack && (running || wasRunning) && prevPos != null && prevPos >= prev.startM && prevPos < prev.endM) {
            val crossedEnd = pos >= prev.endM || wrappedForward
            if (crossedEnd && (matched == null || matched.id != prev.id)) {
                val prevNow = lastNowMs
                val finalDeltaMs = if (running && wasRunning && prevNow != null && nowMs > prevNow) nowMs - prevNow else 0L
                val totalElapsedSec = ((elapsedMs + finalDeltaMs) / 1000L).toInt().coerceAtLeast(1)
                pendingCompletedSegment = CompletedIndoorSegment(
                    segment = prev,
                    elapsedSec = totalElapsedSec,
                )
            }
        }

        if (matched == null) {
            resetTracking(nowMs, running, pos)
            return null
        }

        if (prev == null || prev.id != matched.id || jumpedBack) {
            activeSegment = matched
            elapsedMs = 0L
        } else if (running && lastRunning) {
            val prevNow = lastNowMs
            if (prevNow != null && nowMs > prevNow) {
                elapsedMs += (nowMs - prevNow)
            }
        }

        lastNowMs = nowMs
        lastPosM = pos
        lastRunning = running

        val totalM = matched.lengthM.coerceAtLeast(1.0)
        val doneM = (pos - matched.startM).coerceIn(0.0, totalM)
        val remainingM = (matched.endM - pos).coerceAtLeast(0.0)
        val progress = (doneM / totalM).toFloat().coerceIn(0f, 1f)
        return IndoorActiveSegment(
            segment = matched,
            name = matched.name,
            isClimb = matched.isClimb,
            avgGradePct = matched.avgGradePct,
            totalM = matched.lengthM,
            remainingM = remainingM,
            elapsedSec = (elapsedMs / 1000L).toInt(),
            progress = progress,
        )
    }

    private fun resetTracking(nowMs: Long, running: Boolean, posM: Double?) {
        activeSegment = null
        elapsedMs = 0L
        lastNowMs = nowMs
        lastPosM = posM
        lastRunning = running
    }

    private fun normalizeDist(routeDistM: Double): Double =
        if (isLoop && routeLengthM > 0.0) {
            ((routeDistM % routeLengthM) + routeLengthM) % routeLengthM
        } else {
            routeDistM.coerceIn(0.0, routeLengthM)
        }

    companion object {
        const val SAMPLE_STEP_M: Double = 25.0
        const val STEP_MIN_GRADE_PCT: Double = 2.0
        const val MAX_FLAT_GAP_M: Double = 75.0
        const val MAX_DIP_M: Double = 4.0
        const val MIN_CLIMB_LENGTH_M: Double = 150.0
        const val MIN_CLIMB_AVG_GRADE_PCT: Double = 3.5
        const val MIN_SPRINT_ROUTE_LENGTH_M: Double = 1500.0
        const val SPRINT_LENGTH_M: Double = 300.0
        private const val BACKWARD_RESET_M: Double = 10.0

        /**
         * Leitet Anstiege und Ziel-Sprint deterministisch aus dem Hoehenprofil von [route] ab.
         */
        fun deriveSegments(route: IndoorRoute): List<IndoorSegment> {
            val pts = route.points
            if (pts.size < 2) return emptyList()
            if (pts.any { !it.distM.isFinite() || !it.eleM.isFinite() }) return emptyList()
            val lengthM = pts.last().distM - pts.first().distM
            if (!lengthM.isFinite() || lengthM < MIN_CLIMB_LENGTH_M) return emptyList()

            val climbs = detectClimbSegments(
                distM = DoubleArray(pts.size) { pts[it].distM },
                eleM = DoubleArray(pts.size) { pts[it].eleM },
            )
            val result = ArrayList<IndoorSegment>(climbs.size + 1)
            result.addAll(climbs)

            if (lengthM >= MIN_SPRINT_ROUTE_LENGTH_M) {
                val sprintEnd = pts.last().distM
                val sprintStart = (sprintEnd - SPRINT_LENGTH_M).coerceAtLeast(pts.first().distM)
                val overlapsClimb = climbs.any { it.startM < sprintEnd && it.endM > sprintStart }
                if (!overlapsClimb && sprintEnd - sprintStart >= SPRINT_LENGTH_M - 1.0) {
                    val startEle = interpolateEle(pts, sprintStart)
                    val endEle = pts.last().eleM
                    val span = sprintEnd - sprintStart
                    val gain = endEle - startEle
                    val avgGrade = if (span > 0.0) (gain / span) * 100.0 else 0.0
                    result.add(
                        IndoorSegment(
                            id = "sprint_${sprintStart.roundToInt()}_${sprintEnd.roundToInt()}",
                            name = "Sprint",
                            startM = sprintStart,
                            endM = sprintEnd,
                            avgGradePct = avgGrade,
                            gainM = gain,
                            isClimb = false,
                        ),
                    )
                }
            }
            return result
        }

        private fun detectClimbSegments(distM: DoubleArray, eleM: DoubleArray): List<IndoorSegment> {
            val startDist = distM.first()
            val totalLen = distM.last() - startDist
            if (totalLen < MIN_CLIMB_LENGTH_M) return emptyList()

            val steps = (totalLen / SAMPLE_STEP_M).toInt()
            val rawD = DoubleArray(steps + 2)
            var count = 0
            for (k in 0..steps) {
                rawD[count++] = startDist + k * SAMPLE_STEP_M
            }
            if (rawD[count - 1] < distM.last() - 1e-6) {
                rawD[count++] = distM.last()
            }
            val sd = rawD.copyOf(count)
            val se = DoubleArray(count)
            var j = 0
            for (i in 0 until count) {
                while (j < distM.size - 2 && distM[j + 1] < sd[i]) j++
                val span = distM[j + 1] - distM[j]
                val t = if (span > 0.0) ((sd[i] - distM[j]) / span).coerceIn(0.0, 1.0) else 0.0
                se[i] = eleM[j] + (eleM[j + 1] - eleM[j]) * t
            }

            fun isStepClimbing(k: Int): Boolean {
                val span = sd[k + 1] - sd[k]
                return span > 0.0 && ((se[k + 1] - se[k]) / span) * 100.0 >= STEP_MIN_GRADE_PCT
            }

            val runs = ArrayList<IntArray>()
            var k = 0
            while (k < count - 1) {
                if (!isStepClimbing(k)) {
                    k++
                    continue
                }
                val from = k
                while (k < count - 1 && isStepClimbing(k)) k++
                runs.add(intArrayOf(from, k))
            }

            val merged = ArrayList<IntArray>()
            for (run in runs) {
                val prev = merged.lastOrNull()
                if (prev != null) {
                    val gapM = sd[run[0]] - sd[prev[1]]
                    var low = se[prev[1]]
                    for (i in prev[1]..run[0]) low = minOf(low, se[i])
                    val mergedLen = sd[run[1]] - sd[prev[0]]
                    val mergedGain = se[run[1]] - se[prev[0]]
                    val mergedAvg = if (mergedLen > 0.0) (mergedGain / mergedLen) * 100.0 else 0.0
                    if (gapM <= MAX_FLAT_GAP_M && se[prev[1]] - low <= MAX_DIP_M && mergedAvg >= MIN_CLIMB_AVG_GRADE_PCT) {
                        prev[1] = run[1]
                        continue
                    }
                }
                merged.add(intArrayOf(run[0], run[1]))
            }

            val climbs = ArrayList<IndoorSegment>()
            for (m in merged) {
                val s = sd[m[0]]
                val e = sd[m[1]]
                val len = e - s
                val gain = se[m[1]] - se[m[0]]
                if (len < MIN_CLIMB_LENGTH_M || gain <= 0.0) continue
                val avgGrade = (gain / len) * 100.0
                if (avgGrade < MIN_CLIMB_AVG_GRADE_PCT) continue
                val idx = climbs.size + 1
                climbs.add(
                    IndoorSegment(
                        id = "climb_${idx}_${s.roundToInt()}_${e.roundToInt()}",
                        name = "Climb $idx",
                        startM = s,
                        endM = e,
                        avgGradePct = avgGrade,
                        gainM = gain,
                        isClimb = true,
                    ),
                )
            }
            return climbs
        }

        private fun interpolateEle(points: List<de.trailscape.core.indoor.IndoorRoutePoint>, targetDistM: Double): Double {
            if (targetDistM <= points.first().distM) return points.first().eleM
            if (targetDistM >= points.last().distM) return points.last().eleM
            var lo = 0
            var hi = points.size - 1
            while (hi - lo > 1) {
                val mid = (lo + hi) ushr 1
                if (points[mid].distM <= targetDistM) lo = mid else hi = mid
            }
            val a = points[lo]
            val b = points[hi]
            val span = b.distM - a.distM
            val t = if (span > 0.0) ((targetDistM - a.distM) / span).coerceIn(0.0, 1.0) else 0.0
            return a.eleM + (b.eleM - a.eleM) * t
        }
    }
}
