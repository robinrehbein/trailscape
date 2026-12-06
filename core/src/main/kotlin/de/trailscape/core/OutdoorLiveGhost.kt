package de.trailscape.core

import kotlin.math.roundToInt

/**
 * Live-Vergleich draussen gegen eine fruehere Bestzeit („Outdoor Ghost“) sowie
 * Live-Tracking bekannter Anstiegssegmente ([ClimbSegment]) im Fahrmodus.
 *
 * Reine Kotlin-Logik ohne Android-Abhaengigkeit.
 */

/** Ergebnis des Live-Vergleichs gegen eine Referenz-Tour. */
data class OutdoorGhostDelta(
    /** Zeitdifferenz zur Referenz an derselben Distanz (`< 0` = schneller). */
    val deltaS: Int,
    /** Referenzzeit bis hierhin in Sekunden. */
    val referenceElapsedS: Int,
    /** Hochgerechnete Zielzeit in Sekunden. */
    val projectedTotalS: Int,
)

/**
 * Interpoliert die Referenz-Zeitkurve entlang der gefahrenen Streckendistanz
 * fuer einen Live-Vergleich draussen.
 */
class OutdoorGhostTracker(referencePoints: List<TrackPoint>) {
    private val distM: DoubleArray
    private val relTimeS: DoubleArray

    val isAvailable: Boolean get() = distM.size >= 2
    val totalDistanceM: Double get() = distM.lastOrNull() ?: 0.0
    val totalDurationS: Int get() = relTimeS.lastOrNull()?.roundToInt() ?: 0

    init {
        val timed = referencePoints.filter { it.time != null }
        if (timed.size < 2) {
            distM = DoubleArray(0)
            relTimeS = DoubleArray(0)
        } else {
            val startMs = timed.first().time!!
            val d = DoubleArray(timed.size)
            val t = DoubleArray(timed.size)
            var accD = 0.0
            var lastT = 0.0
            for (i in timed.indices) {
                if (i > 0) {
                    accD += haversineM(timed[i - 1], timed[i])
                }
                val rawT = ((timed[i].time!! - startMs) / 1000.0).coerceAtLeast(lastT)
                lastT = rawT
                d[i] = accD
                t[i] = rawT
            }
            if (accD > 0.0 && lastT > 0.0) {
                distM = d
                relTimeS = t
            } else {
                distM = DoubleArray(0)
                relTimeS = DoubleArray(0)
            }
        }
    }

    fun evaluate(currentDoneM: Double, currentElapsedS: Int): OutdoorGhostDelta? {
        if (!isAvailable || currentElapsedS < 0) return null
        val targetD = currentDoneM.coerceIn(0.0, totalDistanceM)
        val idx = distM.binarySearch(targetD).let { if (it >= 0) it else (-it - 1).coerceIn(1, distM.lastIndex) }
        val i0 = (idx - 1).coerceAtLeast(0)
        val i1 = idx.coerceIn(0, distM.lastIndex)
        val d0 = distM[i0]
        val d1 = distM[i1]
        val frac = if (d1 > d0) ((targetD - d0) / (d1 - d0)).coerceIn(0.0, 1.0) else 0.0
        val refS = (relTimeS[i0] + frac * (relTimeS[i1] - relTimeS[i0])).roundToInt()
        val deltaS = currentElapsedS - refS
        val projected = (totalDurationS + deltaS).coerceAtLeast(1)
        return OutdoorGhostDelta(
            deltaS = deltaS,
            referenceElapsedS = refS,
            projectedTotalS = projected,
        )
    }
}

enum class LiveSegmentPhase { APPROACHING, ACTIVE, FINISHED }

/** Live-Zustand eines bekannten Anstiegssegments waehrend der Fahrt. */
data class LiveClimbSegmentState(
    val segmentId: String,
    val name: String,
    val phase: LiveSegmentPhase,
    val distanceToStartM: Double?,
    val progressFraction: Float,
    val elapsedS: Int,
    val bestTimeS: Int?,
    /** Geschaetztes Zeitdelta gegen die Bestzeit (`< 0` = auf Bestzeitkurs). */
    val deltaS: Int?,
)

/**
 * Erkennt Annaeherung, Befahrung und Abschluss bekannter [ClimbSegment]s
 * waehrend einer Live-Aufzeichnung bzw. Navigation.
 */
class OutdoorSegmentTracker(
    private val segments: List<ClimbSegment>,
) {
    private var activeSegment: ClimbSegment? = null
    private var activeStartedAtMs: Long = 0L
    private var lastFinishedAtMs: Long = 0L
    private var lastFinishedState: LiveClimbSegmentState? = null
    private val completedCooldown = HashMap<String, Long>()

    fun update(lat: Double, lon: Double, nowMs: Long): LiveClimbSegmentState? {
        if (segments.isEmpty()) return null
        val pos = TrackPoint(lat, lon)

        val current = activeSegment
        if (current != null && current.path.size >= 2) {
            val endPt = current.path.last()
            val distToEnd = haversineM(pos, endPt)
            val elapsedS = ((nowMs - activeStartedAtMs) / 1000L).toInt().coerceAtLeast(0)
            if (distToEnd <= FINISH_RADIUS_M) {
                val best = current.bestTimeS
                val finished = LiveClimbSegmentState(
                    segmentId = current.id,
                    name = current.name,
                    phase = LiveSegmentPhase.FINISHED,
                    distanceToStartM = null,
                    progressFraction = 1f,
                    elapsedS = elapsedS,
                    bestTimeS = best,
                    deltaS = best?.let { elapsedS - it },
                )
                completedCooldown[current.id] = nowMs
                activeSegment = null
                lastFinishedState = finished
                lastFinishedAtMs = nowMs
                return finished
            }

            val nearestIdx = nearestPathIndex(current.path, pos)
            val distToCorridor = haversineM(pos, current.path[nearestIdx])
            if (distToCorridor > ABORT_CORRIDOR_M) {
                activeSegment = null
            } else {
                val frac = (nearestIdx.toFloat() / (current.path.size - 1).toFloat()).coerceIn(0f, 1f)
                val best = current.bestTimeS
                val delta = if (best != null && frac >= 0.05f) {
                    (elapsedS - best * frac).roundToInt()
                } else {
                    null
                }
                return LiveClimbSegmentState(
                    segmentId = current.id,
                    name = current.name,
                    phase = LiveSegmentPhase.ACTIVE,
                    distanceToStartM = null,
                    progressFraction = frac,
                    elapsedS = elapsedS,
                    bestTimeS = best,
                    deltaS = delta,
                )
            }
        }

        // Kurz nach Abschluss das Ergebnis anzeigen.
        lastFinishedState?.let { fin ->
            if (nowMs - lastFinishedAtMs <= FINISHED_HOLD_MS) {
                return fin
            }
            lastFinishedState = null
        }

        // Nach Start oder Annaeherung an ein Segment suchen.
        var closestApproach: Pair<ClimbSegment, Double>? = null
        for (seg in segments) {
            if (seg.path.size < 2) continue
            val cooldownAt = completedCooldown[seg.id]
            if (cooldownAt != null && nowMs - cooldownAt < REENTRY_COOLDOWN_MS) continue
            val dStart = haversineM(pos, seg.path.first())
            if (dStart <= START_RADIUS_M) {
                activeSegment = seg
                activeStartedAtMs = nowMs
                return LiveClimbSegmentState(
                    segmentId = seg.id,
                    name = seg.name,
                    phase = LiveSegmentPhase.ACTIVE,
                    distanceToStartM = null,
                    progressFraction = 0f,
                    elapsedS = 0,
                    bestTimeS = seg.bestTimeS,
                    deltaS = null,
                )
            }
            if (dStart <= APPROACH_RADIUS_M) {
                if (closestApproach == null || dStart < closestApproach.second) {
                    closestApproach = seg to dStart
                }
            }
        }

        return closestApproach?.let { (seg, dStart) ->
            LiveClimbSegmentState(
                segmentId = seg.id,
                name = seg.name,
                phase = LiveSegmentPhase.APPROACHING,
                distanceToStartM = dStart,
                progressFraction = 0f,
                elapsedS = 0,
                bestTimeS = seg.bestTimeS,
                deltaS = null,
            )
        }
    }

    fun reset() {
        activeSegment = null
        lastFinishedState = null
        completedCooldown.clear()
    }

    private fun nearestPathIndex(path: List<TrackPoint>, pos: TrackPoint): Int {
        var bestIdx = 0
        var bestDist = Double.POSITIVE_INFINITY
        for (i in path.indices) {
            val d = haversineM(pos, path[i])
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        return bestIdx
    }

    companion object {
        private const val APPROACH_RADIUS_M = 200.0
        private const val START_RADIUS_M = 45.0
        private const val FINISH_RADIUS_M = 45.0
        private const val ABORT_CORRIDOR_M = 85.0
        private const val FINISHED_HOLD_MS = 8_000L
        private const val REENTRY_COOLDOWN_MS = 60_000L
    }
}
