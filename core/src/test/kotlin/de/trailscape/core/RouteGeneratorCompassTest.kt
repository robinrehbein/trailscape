package de.trailscape.core

import de.trailscape.core.i18n.CoreTextsDe
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertTrue

class RouteGeneratorCompassTest {

    private fun <T> runSync(block: suspend () -> T): T {
        var outcome: Result<T>? = null
        block.startCoroutine(
            object : Continuation<T> {
                override val context: CoroutineContext = EmptyCoroutineContext
                override fun resumeWith(result: Result<T>) {
                    outcome = result
                }
            },
        )
        return checkNotNull(outcome).getOrThrow()
    }

    private fun initialBearing(from: TrackPoint, to: TrackPoint): Double {
        val lat1 = Math.toRadians(from.lat)
        val lat2 = Math.toRadians(to.lat)
        val dLon = Math.toRadians(to.lon - from.lon)
        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    private fun angularDiffDeg(a: Double, b: Double): Double {
        val d = abs(a - b) % 360.0
        return if (d > 180.0) 360.0 - d else d
    }

    @Test
    fun preferredEastDirectionBiasesLoopBearingsEastward() = runSync {
        val centerBearings = mutableListOf<Double>()
        val start = TrackPoint(lat = 48.0, lon = 11.0, ele = 500.0)
        val backend = RoutingBackend { waypoints, _ ->
            if (waypoints.size >= 3) {
                val vias = waypoints.drop(1).dropLast(1)
                val centroid = TrackPoint(
                    lat = vias.map { it.lat }.average(),
                    lon = vias.map { it.lon }.average(),
                )
                centerBearings.add(initialBearing(start, centroid))
            }
            PlannedRoute(
                points = waypoints.map { TrackPoint(it.lat, it.lon, ele = 500.0) },
                distanceKm = 30.0,
                ascentM = 200.0,
            )
        }
        val results = generateRoutes(
            backend = backend,
            start = start,
            target = RouteTarget(
                distanceKm = 30.0,
                ascentPreference = AscentPreference.MODERAT,
                durationH = null,
                speedKmh = 25.0,
                intensity = SessionIntensity.GRUNDLAGE,
                label = "Test",
                source = RouteTargetSource.SELBST_GEWAEHLT,
            ),
            candidates = 3,
            sleeper = { _ -> },
            texts = CoreTextsDe,
            followUpSearch = false,
            preferredDirection = CompassDirection.EAST,
        )

        assertTrue(results.isNotEmpty())
        assertTrue(centerBearings.isNotEmpty())
        assertTrue(centerBearings.all { angularDiffDeg(it, 90.0) <= 65.0 })
    }
}
