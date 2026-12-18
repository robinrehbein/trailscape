package de.trailscape.core

/**
 * Reine Logik fuer das automatische Umplanen (Rerouting) bei Abweichung von der
 * aktiven Route — ohne Android-Abhaengigkeit.
 *
 * Grundsatz:
 *  * Erst ab einem deutlichen Abstand ([REROUTE_MIN_DISTANCE_M]) und nur mit
 *    [NavState.offRoute] == true.
 *  * Nie den Fahrer zurueckschicken: Der Zielpunkt fuer die Umleitung liegt
 *    mindestens [REROUTE_REJOIN_LOOKAHEAD_M] voraus auf der Originalroute
 *    ([chooseRejoinIndex]).
 *  * Zwischen zwei Umplanungs-Versuchen liegt ein Cooldown ([REROUTE_COOLDOWN_MS]),
 *    bei Fehlern (z. B. kein Netz / keine Kacheln) ein verlaengerter Backoff
 *    ([REROUTE_ERROR_BACKOFF_MS]).
 */

const val REROUTE_MIN_DISTANCE_M: Double = 65.0
const val REROUTE_COOLDOWN_MS: Long = 20_000L
const val REROUTE_ERROR_BACKOFF_MS: Long = 35_000L
const val REROUTE_REJOIN_LOOKAHEAD_M: Double = 350.0
const val REROUTE_JOIN_DEDUP_M: Double = 15.0

/**
 * Waehlt den Wiedereinstiegspunkt auf [originalRoute] ab [nearestIndex]
 * mindestens [lookaheadM] Meter voraus, damit der Umweg nach vorne fuehrt.
 */
fun chooseRejoinIndex(
    originalRoute: List<TrackPoint>,
    nearestIndex: Int,
    lookaheadM: Double = REROUTE_REJOIN_LOOKAHEAD_M,
): Int {
    if (originalRoute.isEmpty()) return 0
    val start = nearestIndex.coerceIn(0, originalRoute.lastIndex)
    var accM = 0.0
    var idx = start
    while (idx < originalRoute.lastIndex && accM < lookaheadM) {
        accM += haversineM(originalRoute[idx], originalRoute[idx + 1])
        idx++
    }
    return idx
}

/**
 * Fuegt die berechnete Umleitungs-Spur [detourPoints] vor dem Rest der
 * [originalRoute] ab [rejoinIndex] nahtlos zusammen.
 */
fun spliceReroute(
    detourPoints: List<TrackPoint>,
    originalRoute: List<TrackPoint>,
    rejoinIndex: Int,
): List<TrackPoint> {
    if (originalRoute.isEmpty()) return detourPoints
    val idx = rejoinIndex.coerceIn(0, originalRoute.lastIndex)
    val tail = originalRoute.subList(idx, originalRoute.size)
    if (detourPoints.isEmpty()) return tail.toList()
    val out = ArrayList<TrackPoint>(detourPoints.size + tail.size)
    out.addAll(detourPoints)
    val lastDetour = detourPoints.last()
    val firstTail = tail.first()
    val skipFirst = haversineM(lastDetour, firstTail) < REROUTE_JOIN_DEDUP_M && tail.size > 1
    out.addAll(if (skipFirst) tail.drop(1) else tail)
    return out
}

/**
 * Zustandsautomat fuer Cooldown und Backoff der automatischen Umplanung.
 */
class RerouteController(
    private val cooldownMs: Long = REROUTE_COOLDOWN_MS,
    private val errorBackoffMs: Long = REROUTE_ERROR_BACKOFF_MS,
    private val minDistanceM: Double = REROUTE_MIN_DISTANCE_M,
) {
    private var lastAttemptMs: Long? = null
    private var lastFailed: Boolean = false

    fun shouldReroute(navState: NavState, nowMs: Long, inFlight: Boolean): Boolean {
        if (inFlight) return false
        if (!navState.offRoute) return false
        if (!navState.distanceToRouteM.isFinite() || navState.distanceToRouteM < minDistanceM) return false
        val last = lastAttemptMs ?: return true
        val waitMs = if (lastFailed) errorBackoffMs else cooldownMs
        return nowMs - last >= waitMs
    }

    fun markStarted(nowMs: Long) {
        lastAttemptMs = nowMs
    }

    fun markFinished(success: Boolean, nowMs: Long) {
        lastAttemptMs = nowMs
        lastFailed = !success
    }

    fun reset() {
        lastAttemptMs = null
        lastFailed = false
    }
}
