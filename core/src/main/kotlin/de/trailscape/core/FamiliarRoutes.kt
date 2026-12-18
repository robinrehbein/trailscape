package de.trailscape.core

/**
 * Gruppierung wiederholt gefahrener oder angehefteter Strecken („Hausrunden“),
 * ueber Outdoor- und Indoor-Fahrten hinweg.
 *
 * Reine Kotlin-Logik ohne Android-Abhaengigkeit. Nutzt [RouteSignature] und
 * [sameRoute] aus `RouteMatch.kt`, tastet aber [collectRouteSignatures] und
 * [compareOnRoute] bewusst nicht an: Indoor-Zeiten bleiben virtuell und werden
 * beim Bestzeit-Vergleich getrennt behandelt (Outdoor-Bestzeit bevorzugt).
 */

/** Eine zusammengefasste gewohnte Strecke (Hausrunde). */
data class FamiliarRouteGroup(
    /** Stabile Gruppen-ID (aus der repraesentativen Tour-ID). */
    val id: String,
    /** Tour-ID zum Starten der Strecke (bevorzugt Outdoor mit Route). */
    val representativeRideId: String,
    /** ID der schnellsten Fahrt fuer PR- & Ghost-Vergleich (bevorzugt Outdoor). */
    val bestRideId: String?,
    /** Juengste Tour-ID der Gruppe. */
    val latestRideId: String,
    /** Anzeigename der Gruppe (Name der juengsten Tour). */
    val name: String,
    val distanceKm: Double,
    val ascentM: Double,
    val totalCount: Int,
    val outdoorCount: Int,
    val indoorCount: Int,
    /** Beste Bewegungszeit in Sekunden (bevorzugt Outdoor). */
    val bestMovingTimeS: Int?,
    /** Bewegungszeit der juengsten Fahrt in Sekunden. */
    val latestMovingTimeS: Int?,
    val latestAtMs: Long,
    val isPinned: Boolean,
    /** Alle Tour-IDs der Gruppe, neueste zuerst. */
    val rideIds: List<String>,
)

private fun effectiveTimeS(info: RideInfo): Int? {
    val moving = info.stats.movingTimeS
    if (moving != null && moving > 0) return moving
    val total = info.stats.durationS
    return if (total != null && total > 0) total else null
}

/**
 * Gruppiert gefahrene Touren (sowie angeheftete Touren/Planungen aus [pinnedIds])
 * anhand ihrer [RouteSignature] ueber [sameRoute].
 *
 *  * Nicht-gepinnte Planungen werden ignoriert.
 *  * Touren mit Signatur werden in absteigender Reihenfolge ihrer Startzeit
 *    an bereits bestehende Cluster angeschlossen (deterministisch).
 *  * Gepinnte Touren ohne Signatur (z. B. kurze Runden < 2 km oder Planungen
 *    ohne vorherige Berechnung) bilden eine eigene 1er-Gruppe, solange sie
 *    angeheftet sind.
 *  * Behalten werden Gruppen mit `totalCount >= minOccurrences || isPinned`.
 *  * Sortierung: angeheftete zuerst, dann haeufigste zuerst, dann neueste.
 */
fun groupFamiliarRoutes(
    rides: List<RideInfo>,
    signatures: Map<String, RouteSignature>,
    pinnedIds: Set<String> = emptySet(),
    minOccurrences: Int = 2,
): List<FamiliarRouteGroup> {
    val eligible = rides
        .filter { !it.planned || it.id in pinnedIds }
        .sortedWith(compareByDescending<RideInfo> { it.createdAt }.thenBy { it.id })

    if (eligible.isEmpty()) return emptyList()

    data class Cluster(
        val seedSignature: RouteSignature?,
        val members: MutableList<RideInfo>,
    )

    val clusters = mutableListOf<Cluster>()

    for (ride in eligible) {
        val sig = signatures[ride.id]
        if (sig == null) {
            if (ride.id in pinnedIds) {
                clusters += Cluster(seedSignature = null, members = mutableListOf(ride))
            }
            continue
        }
        val match = clusters.firstOrNull { cluster ->
            cluster.seedSignature != null && sameRoute(cluster.seedSignature, sig)
        }
        if (match != null) {
            match.members += ride
        } else {
            clusters += Cluster(seedSignature = sig, members = mutableListOf(ride))
        }
    }

    return clusters.mapNotNull { cluster ->
        val members = cluster.members
        val isPinned = members.any { it.id in pinnedIds }
        val riddenMembers = members.filter { !it.planned }
        val totalCount = riddenMembers.size
        if (totalCount < minOccurrences && !isPinned) return@mapNotNull null

        val outdoorMembers = riddenMembers.filter { !it.indoor }
        val indoorMembers = riddenMembers.filter { it.indoor }

        val latest = riddenMembers.firstOrNull() ?: members.first()
        val representative = outdoorMembers.maxByOrNull { it.pointCount }
            ?: members.maxByOrNull { it.pointCount }
            ?: latest

        val bestPool = outdoorMembers.ifEmpty { riddenMembers }
        val bestRide = bestPool
            .mapNotNull { info -> effectiveTimeS(info)?.let { t -> info to t } }
            .minWithOrNull(compareBy<Pair<RideInfo, Int>>({ it.second }, { it.first.createdAt }, { it.first.id }))

        FamiliarRouteGroup(
            id = representative.id,
            representativeRideId = representative.id,
            bestRideId = bestRide?.first?.id,
            latestRideId = latest.id,
            name = latest.name,
            distanceKm = representative.stats.distanceKm,
            ascentM = representative.stats.ascentM,
            totalCount = totalCount,
            outdoorCount = outdoorMembers.size,
            indoorCount = indoorMembers.size,
            bestMovingTimeS = bestRide?.second,
            latestMovingTimeS = effectiveTimeS(latest),
            latestAtMs = latest.createdAt,
            isPinned = isPinned,
            rideIds = members.map { it.id },
        )
    }.sortedWith(
        compareByDescending<FamiliarRouteGroup> { it.isPinned }
            .thenByDescending { it.totalCount }
            .thenByDescending { it.latestAtMs }
            .thenBy { it.name },
    )
}
