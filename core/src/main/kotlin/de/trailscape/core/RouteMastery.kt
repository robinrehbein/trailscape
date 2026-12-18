package de.trailscape.core

import de.trailscape.core.indoor.RiderProgression
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

enum class MasteryTier(
    val minCompletions: Int,
    val labelDe: String,
    val labelEn: String,
) {
    NONE(0, "Neu", "New"),
    BRONZE(1, "Bronze", "Bronze"),
    SILVER(3, "Silber", "Silver"),
    GOLD(5, "Gold", "Gold"),
    LEGEND(10, "Legende", "Legend"),
    ;

    fun label(german: Boolean): String = if (german) labelDe else labelEn
}

data class RouteMasteryInfo(
    val routeKey: String,
    val completions: Int,
    val tier: MasteryTier,
    val indoorCount: Int,
    val outdoorCount: Int,
    val hasBadge: Boolean,
)

enum class BadgeCategory { ROUTES, CLIMBING, EXPLORE, ROUTINE, RACING }

data class TrailscapeBadge(
    val id: String,
    val titleDe: String,
    val titleEn: String,
    val descDe: String,
    val descEn: String,
    val unlocked: Boolean,
    val progressFraction: Float,
    val progressLabel: String,
    val category: BadgeCategory,
) {
    fun title(german: Boolean): String = if (german) titleDe else titleEn
    fun description(german: Boolean): String = if (german) descDe else descEn
}

data class EverestProgress(
    val lifetimeAscentM: Double,
    val everestTargetM: Double = EVEREST_HEIGHT_M,
    val tronTargetM: Double = TRON_UNLOCK_ASCENT_M,
) {
    val everestFraction: Float
        get() = (lifetimeAscentM / everestTargetM).toFloat().coerceIn(0f, 1f)
    val tronFraction: Float
        get() = (lifetimeAscentM / tronTargetM).toFloat().coerceIn(0f, 1f)
    val everestDone: Boolean get() = lifetimeAscentM >= everestTargetM
    val tronDone: Boolean get() = lifetimeAscentM >= tronTargetM

    companion object {
        const val EVEREST_HEIGHT_M: Double = 8_849.0
        const val TRON_UNLOCK_ASCENT_M: Double = 50_000.0
    }
}

/**
 * # Route-Badges, Strecken-Meisterschaft & 12 erholungsfreundliche Abzeichen (`RouteMastery`)
 *
 * Verbindet Indoor-Route-Badges mit Outdoor-Hausrunden und Entdeckt-Kacheln,
 * ohne jemals Ruhetage oder Pausen zu bestrafen.
 */
object RouteMastery {

    fun tierForCount(completions: Int): MasteryTier = when {
        completions >= MasteryTier.LEGEND.minCompletions -> MasteryTier.LEGEND
        completions >= MasteryTier.GOLD.minCompletions -> MasteryTier.GOLD
        completions >= MasteryTier.SILVER.minCompletions -> MasteryTier.SILVER
        completions >= MasteryTier.BRONZE.minCompletions -> MasteryTier.BRONZE
        else -> MasteryTier.NONE
    }

    fun masteryForKey(
        routeKey: String,
        completedRoutes: Set<String> = emptySet(),
        familiarGroup: FamiliarRouteGroup? = null,
    ): RouteMasteryInfo {
        val hasBadge = routeKey in completedRoutes
        val groupTotal = familiarGroup?.totalCount ?: 0
        val indoorCount = familiarGroup?.indoorCount ?: (if (hasBadge) 1 else 0)
        val outdoorCount = familiarGroup?.outdoorCount ?: 0
        val effectiveCompletions = maxOf(groupTotal, if (hasBadge) 1 else 0)
        return RouteMasteryInfo(
            routeKey = routeKey,
            completions = effectiveCompletions,
            tier = tierForCount(effectiveCompletions),
            indoorCount = indoorCount,
            outdoorCount = outdoorCount,
            hasBadge = hasBadge || effectiveCompletions > 0,
        )
    }

    fun everestProgress(rides: List<RideInfo>): EverestProgress {
        val ascent = rides.filter { !it.planned }.sumOf { it.stats.ascentM.coerceAtLeast(0.0) }
        return EverestProgress(lifetimeAscentM = ascent)
    }

    fun evaluateBadges(
        rides: List<RideInfo>,
        progression: RiderProgression,
        totalCrowns: Int = 0,
        uniqueTilesCount: Int = 0,
        familiarGroups: List<FamiliarRouteGroup> = emptyList(),
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<TrailscapeBadge> {
        val ridden = rides.filter { !it.planned }
        val routeBadgeCount = maxOf(progression.completedRoutes.size, familiarGroups.count { it.totalCount >= 1 && !it.isPinned || it.indoorCount > 0 && it.outdoorCount > 0 })
        val dualWorldDone = familiarGroups.any { it.indoorCount > 0 && it.outdoorCount > 0 } ||
            (ridden.any { it.indoor } && ridden.any { !it.indoor && it.id in progression.completedRoutes })
        val maxRouteRepeat = familiarGroups.maxOfOrNull { it.totalCount } ?: if (progression.completedRoutes.isNotEmpty()) 1 else 0
        val maxSingleRideAscent = ridden.maxOfOrNull { it.stats.ascentM } ?: 0.0
        val lifetimeAscent = ridden.sumOf { it.stats.ascentM.coerceAtLeast(0.0) }

        val facts = ridden.map { r ->
            RideFact(
                id = r.id,
                date = Instant.ofEpochMilli(r.createdAt).atZone(zoneId).toLocalDate(),
                distanceKm = r.stats.distanceKm,
                ascentM = r.stats.ascentM,
                timeS = r.stats.movingTimeS ?: r.stats.durationS ?: 0,
                avgSpeedKmh = r.stats.avgSpeedKmh,
            )
        }
        val streakWeeks = weekStreak(facts, today).weeks

        fun badge(
            id: String,
            titleDe: String,
            titleEn: String,
            descDe: String,
            descEn: String,
            value: Double,
            target: Double,
            unitLabel: String,
            category: BadgeCategory,
        ): TrailscapeBadge {
            val clamped = value.coerceAtLeast(0.0)
            val frac = if (target > 0.0) (clamped / target).toFloat().coerceIn(0f, 1f) else 0f
            val valStr = clamped.roundToInt().toString()
            val tgtStr = target.roundToInt().toString()
            return TrailscapeBadge(
                id = id,
                titleDe = titleDe,
                titleEn = titleEn,
                descDe = descDe,
                descEn = descEn,
                unlocked = clamped >= target,
                progressFraction = frac,
                progressLabel = if (unitLabel.isEmpty()) "$valStr / $tgtStr" else "$valStr / $tgtStr $unitLabel",
                category = category,
            )
        }

        return listOf(
            badge(
                id = "badge_route_1",
                titleDe = "Erstes Route-Badge",
                titleEn = "First Route Badge",
                descDe = "Schließe deine erste Indoor-Strecke vollständig ab.",
                descEn = "Complete your first full indoor route.",
                value = routeBadgeCount.toDouble(),
                target = 1.0,
                unitLabel = "",
                category = BadgeCategory.ROUTES,
            ),
            badge(
                id = "badge_route_5",
                titleDe = "Strecken-Sammler (5)",
                titleEn = "Route Collector (5)",
                descDe = "Hole 5 verschiedene Route-Badges.",
                descEn = "Unlock 5 distinct route badges.",
                value = routeBadgeCount.toDouble(),
                target = 5.0,
                unitLabel = "",
                category = BadgeCategory.ROUTES,
            ),
            badge(
                id = "badge_route_15",
                titleDe = "Weltenbummler (15)",
                titleEn = "Globe Trotter (15)",
                descDe = "Hole 15 verschiedene Route-Badges.",
                descEn = "Unlock 15 distinct route badges.",
                value = routeBadgeCount.toDouble(),
                target = 15.0,
                unitLabel = "",
                category = BadgeCategory.ROUTES,
            ),
            badge(
                id = "badge_dual_world",
                titleDe = "Doppel-Welt",
                titleEn = "Dual World",
                descDe = "Fahre dieselbe Strecke sowohl draußen als auch drinnen.",
                descEn = "Ride the same route both outdoors and indoors.",
                value = if (dualWorldDone) 1.0 else 0.0,
                target = 1.0,
                unitLabel = "",
                category = BadgeCategory.ROUTES,
            ),
            badge(
                id = "badge_home_gold",
                titleDe = "Hausrunden-Meister",
                titleEn = "Home Loop Master",
                descDe = "Erreiche Gold (5×) auf einer deiner gewohnten Strecken.",
                descEn = "Reach Gold mastery (5×) on any familiar route.",
                value = maxRouteRepeat.toDouble(),
                target = 5.0,
                unitLabel = "×",
                category = BadgeCategory.ROUTES,
            ),
            badge(
                id = "badge_tiles_25",
                titleDe = "Karten-Scout (25)",
                titleEn = "Tile Scout (25)",
                descDe = "Entdecke 25 Entdecker-Kacheln auf der Karte.",
                descEn = "Conquer 25 explorer tiles on the map.",
                value = uniqueTilesCount.toDouble(),
                target = 25.0,
                unitLabel = "",
                category = BadgeCategory.EXPLORE,
            ),
            badge(
                id = "badge_tiles_100",
                titleDe = "Nebel-Bezwinger (100)",
                titleEn = "Fog Conqueror (100)",
                descDe = "Entdecke 100 Entdecker-Kacheln.",
                descEn = "Conquer 100 explorer tiles.",
                value = uniqueTilesCount.toDouble(),
                target = 100.0,
                unitLabel = "",
                category = BadgeCategory.EXPLORE,
            ),
            badge(
                id = "badge_climb_1000",
                titleDe = "Alpen-Kletterer",
                titleEn = "Alpine Climber",
                descDe = "Bewältige 1.000 hm auf einer einzigen Tour.",
                descEn = "Climb 1,000 m in a single ride.",
                value = maxSingleRideAscent,
                target = 1_000.0,
                unitLabel = "m",
                category = BadgeCategory.CLIMBING,
            ),
            badge(
                id = "badge_everest",
                titleDe = "Everest-Höhenmeter",
                titleEn = "Mount Everest",
                descDe = "Sammle 8.849 hm über alle Fahrten hinweg.",
                descEn = "Climb 8,849 m total across all rides.",
                value = lifetimeAscent,
                target = EverestProgress.EVEREST_HEIGHT_M,
                unitLabel = "m",
                category = BadgeCategory.CLIMBING,
            ),
            badge(
                id = "badge_tron_legend",
                titleDe = "Tron-Legende",
                titleEn = "Tron Legend",
                descDe = "Klettere 50.000 hm für das kostenlose Neon Tron Bike.",
                descEn = "Climb 50,000 m to unlock the Neon Tron Bike.",
                value = lifetimeAscent,
                target = EverestProgress.TRON_UNLOCK_ASCENT_M,
                unitLabel = "m",
                category = BadgeCategory.CLIMBING,
            ),
            badge(
                id = "badge_streak_4",
                titleDe = "Wochen-Rhythmus (4 W.)",
                titleEn = "Weekly Rhythm (4w)",
                descDe = "4 Wochen am Stück mit mindestens einer Tour — Ruhetage bleiben frei.",
                descEn = "4 consecutive active weeks — rest days stay unpunished.",
                value = streakWeeks.toDouble(),
                target = 4.0,
                unitLabel = "W",
                category = BadgeCategory.ROUTINE,
            ),
            badge(
                id = "badge_crown_1",
                titleDe = "Berg- & Sprint-Krone",
                titleEn = "KOM & Sprint Crown",
                descDe = "Erobere deine erste Gold- oder Bestzeit-Krone auf einem Segment.",
                descEn = "Claim your first KOM or Sprint crown on a segment.",
                value = totalCrowns.toDouble(),
                target = 1.0,
                unitLabel = "",
                category = BadgeCategory.RACING,
            ),
        )
    }
}
