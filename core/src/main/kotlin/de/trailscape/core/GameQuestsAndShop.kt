package de.trailscape.core

import de.trailscape.core.garage.FramePattern
import de.trailscape.core.garage.GarageCatalog
import de.trailscape.core.garage.JerseyPattern
import de.trailscape.core.garage.RiderAvatar
import de.trailscape.core.garage.WheelStyle
import de.trailscape.core.indoor.RiderProgression
import de.trailscape.core.indoor.ZwiftLevels
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * # Taegliche Quests, Drops-Shop (inkl. Tron-Bike) & Post-Ride RPG-Loot
 *
 * Gemeinsames Meta-Spiel fuer **Indoor UND Outdoor**, rein lokal ohne Konto:
 *  * 3 taegliche Quests mit automatischem Fortschritt aus den heutigen Touren.
 *  * Drops-Shop fuer Aero-Rahmen, Carbon-Laufraeder, Trikots und das
 *    **Neon-Tron-Bike** (freigeschaltet ab 50.000 hm Lebenszeit-Anstieg oder
 *    25.000 Drops).
 *  * Einheitlicher RPG-Loot-Rechner nach jeder Fahrt (Indoor & Outdoor).
 */

enum class QuestKind {
    DISTANCE_KM,
    ASCENT_M,
    DURATION_MIN,
    NEW_TILES,
}

data class DailyQuest(
    val id: String,
    val kind: QuestKind,
    val titleDe: String,
    val titleEn: String,
    val target: Double,
    val progress: Double,
    val rewardXp: Long,
    val rewardDrops: Long,
    val claimed: Boolean = false,
) {
    val fraction: Float get() = if (target > 0.0) (progress / target).toFloat().coerceIn(0f, 1f) else 0f
    val completed: Boolean get() = progress >= target
    fun title(german: Boolean): String = if (german) titleDe else titleEn
}

enum class ShopCategory { FRAME, WHEELS, KIT, SPECIAL }

data class ShopItem(
    val id: String,
    val category: ShopCategory,
    val nameDe: String,
    val nameEn: String,
    val priceDrops: Long,
    val aeroStars: Int,
    val weightStars: Int,
    val accentHex: Long,
    val freeAtLifetimeAscentM: Double? = null,
    val isTron: Boolean = false,
) {
    fun name(german: Boolean): String = if (german) nameDe else nameEn
}

data class RideLootSummary(
    val distanceXp: Long,
    val ascentXp: Long,
    val newTilesXp: Long,
    val totalXpGained: Long,
    val dropsGained: Long,
    val levelBefore: Int,
    val levelAfter: Int,
    val leveledUp: Boolean,
    val newTilesCount: Int,
)

object GameQuestsAndShop {

    /**
     * Erzeugt 3 deterministische Tages-Quests fuer [date] und berechnet ihren
     * Fortschritt aus den heutigen Touren in [rides].
     */
    fun dailyQuestsFor(
        date: LocalDate,
        rides: List<RideInfo>,
        newTilesToday: Int = 0,
        claimedIds: Set<String> = emptySet(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<DailyQuest> {
        val todayRides = rides.filter { !it.planned && Instant.ofEpochMilli(it.createdAt).atZone(zoneId).toLocalDate() == date }
        val kmToday = todayRides.sumOf { it.stats.distanceKm }
        val ascentToday = todayRides.sumOf { it.stats.ascentM }
        val minToday = todayRides.sumOf { (it.stats.movingTimeS ?: it.stats.durationS ?: 0) / 60.0 }
        val seed = date.toEpochDay()
        val kmTarget = listOf(15.0, 20.0, 25.0, 30.0)[(seed % 4).toInt().let { if (it < 0) it + 4 else it }]
        val ascTarget = listOf(150.0, 250.0, 350.0, 500.0)[((seed / 2) % 4).toInt().let { if (it < 0) it + 4 else it }]
        val dateTag = date.toString()

        val q1Id = "q_dist_$dateTag"
        val q2Id = "q_asc_$dateTag"
        val q3Id = "q_time_$dateTag"
        val q4Id = "q_tiles_$dateTag"

        return listOf(
            DailyQuest(
                id = q1Id,
                kind = QuestKind.DISTANCE_KM,
                titleDe = "Fahre ${kmTarget.roundToInt()} km",
                titleEn = "Ride ${kmTarget.roundToInt()} km",
                target = kmTarget,
                progress = kmToday,
                rewardXp = 120L,
                rewardDrops = 300L,
                claimed = q1Id in claimedIds,
            ),
            DailyQuest(
                id = q2Id,
                kind = QuestKind.ASCENT_M,
                titleDe = "Klettere ${ascTarget.roundToInt()} hm",
                titleEn = "Climb ${ascTarget.roundToInt()} m",
                target = ascTarget,
                progress = ascentToday,
                rewardXp = 150L,
                rewardDrops = 400L,
                claimed = q2Id in claimedIds,
            ),
            if (seed % 2L == 0L) {
                DailyQuest(
                    id = q3Id,
                    kind = QuestKind.DURATION_MIN,
                    titleDe = "30 Min. im Sattel",
                    titleEn = "30 min in the saddle",
                    target = 30.0,
                    progress = minToday,
                    rewardXp = 100L,
                    rewardDrops = 250L,
                    claimed = q3Id in claimedIds,
                )
            } else if (newTilesToday > 0) {
                DailyQuest(
                    id = q4Id,
                    kind = QuestKind.NEW_TILES,
                    titleDe = "Entdecke 2 neue Gebiete",
                    titleEn = "Conquer 2 new tiles",
                    target = 2.0,
                    progress = newTilesToday.toDouble(),
                    rewardXp = 160L,
                    rewardDrops = 450L,
                    claimed = q4Id in claimedIds,
                )
            } else {
                DailyQuest(
                    id = q3Id,
                    kind = QuestKind.DURATION_MIN,
                    titleDe = "45 Min. Ausdauer",
                    titleEn = "45 min endurance",
                    target = 45.0,
                    progress = minToday,
                    rewardXp = 140L,
                    rewardDrops = 350L,
                    claimed = q3Id in claimedIds,
                )
            },
        )
    }

    /** Kuratierter Drops-Shop inkl. Everest/Tron-Bike-Freischaltung. */
    val shopCatalog: List<ShopItem> = listOf(
        ShopItem("frame_aero_s1", ShopCategory.FRAME, "Aero Carbon S1", "Aero Carbon S1", 4_500L, aeroStars = 4, weightStars = 3, accentHex = 0xFFEF4444),
        ShopItem("frame_climb_ul", ShopCategory.FRAME, "Bergfeder SL (6,8 kg)", "Featherweight SL (6.8 kg)", 6_000L, aeroStars = 3, weightStars = 5, accentHex = 0xFF10B981),
        ShopItem("frame_gravel_pro", ShopCategory.FRAME, "Gravel Explorer Pro", "Gravel Explorer Pro", 5_000L, aeroStars = 3, weightStars = 4, accentHex = 0xFFF59E0B),
        ShopItem("wheels_60mm", ShopCategory.WHEELS, "Carbon 60 mm Aero", "Carbon 60mm Aero", 3_500L, aeroStars = 5, weightStars = 3, accentHex = 0xFF3B82F6),
        ShopItem("wheels_climb", ShopCategory.WHEELS, "Berg-Laufradsatz 1180 g", "Climbing Wheelset 1180g", 4_200L, aeroStars = 3, weightStars = 5, accentHex = 0xFF06B6D4),
        ShopItem("kit_neon_pro", ShopCategory.KIT, "Neon-Pro-Trikot", "Neon Pro Jersey", 2_000L, aeroStars = 1, weightStars = 1, accentHex = 0xFFFC6719),
        ShopItem(
            id = "bike_tron_neon",
            category = ShopCategory.SPECIAL,
            nameDe = "Neon Tron Concept Bike",
            nameEn = "Neon Tron Concept Bike",
            priceDrops = 25_000L,
            aeroStars = 5,
            weightStars = 5,
            accentHex = 0xFF00F0FF,
            freeAtLifetimeAscentM = 50_000.0,
            isTron = true,
        ),
    )

    /**
     * Berechnet den RPG-Loot (XP, Drops, Level-Up) fuer eine beliebige Tour
     * (Indoor oder Outdoor).
     */
    fun computeRideLoot(
        distanceKm: Double,
        ascentM: Double,
        newTilesCount: Int,
        before: RiderProgression,
    ): RideLootSummary {
        val distXp = (distanceKm.coerceAtLeast(0.0) * 20.0).roundToLong()
        val ascXp = (ascentM.coerceAtLeast(0.0) / 10.0).roundToLong() // +10 XP pro 100 hm
        val tileXp = newTilesCount.coerceAtLeast(0) * 25L
        val totalXp = distXp + ascXp + tileXp
        val drops = (distanceKm.coerceAtLeast(0.0) * 45.0 + ascentM.coerceAtLeast(0.0) * 1.2 + newTilesCount.coerceAtLeast(0) * 75.0).roundToLong()
        val lvlBefore = before.level
        val lvlAfter = ZwiftLevels.levelForXp(before.totalXp + totalXp)
        return RideLootSummary(
            distanceXp = distXp,
            ascentXp = ascXp,
            newTilesXp = tileXp,
            totalXpGained = totalXp,
            dropsGained = drops,
            levelBefore = lvlBefore,
            levelAfter = lvlAfter,
            leveledUp = lvlAfter > lvlBefore,
            newTilesCount = newTilesCount,
        )
    }

    /**
     * Uebertraegt ein gekauftes/ausgeruestetes Drops-Shop-Teil direkt auf den
     * echten 3D-[RiderAvatar], sodass Kauf & Garage nahtlos zusammenspielen.
     */
    fun applyShopItemToAvatar(item: ShopItem, current: RiderAvatar): RiderAvatar = when (item.id) {
        "frame_aero_s1" -> {
            val spec = GarageCatalog.findBike("bianchi_oltre_rc_celeste")
            if (spec != null) {
                GarageCatalog.applyBike(current, spec).copy(frameAccent = 0xEF4444, framePattern = FramePattern.TWO_TONE_FADE)
            } else {
                current.copy(frameAccent = 0xEF4444)
            }
        }
        "frame_climb_ul" -> {
            val spec = GarageCatalog.findBike("specialized_sworks_tarmac_sl8")
            if (spec != null) {
                GarageCatalog.applyBike(current, spec).copy(frameAccent = 0x10B981)
            } else {
                current.copy(frameAccent = 0x10B981)
            }
        }
        "frame_gravel_pro" -> {
            val spec = GarageCatalog.findBike("canyon_grail_cf_slx")
            if (spec != null) {
                GarageCatalog.applyBike(current, spec).copy(frameAccent = 0xF59E0B)
            } else {
                current.copy(frameAccent = 0xF59E0B)
            }
        }
        "wheels_60mm" -> current.copy(wheelStyle = WheelStyle.AERO_CARBON_60)
        "wheels_climb" -> current.copy(wheelStyle = WheelStyle.ROAD_35)
        "kit_neon_pro" -> current.copy(
            jersey = 0xFC6719,
            jerseyAccent = 0x111827,
            pattern = JerseyPattern.PRO_STRIPE,
        )
        else -> current
    }
}
