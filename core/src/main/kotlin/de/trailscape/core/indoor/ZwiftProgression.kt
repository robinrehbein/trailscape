package de.trailscape.core.indoor

import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * # Zwift-artiges Fortschrittssystem: XP, Level (1–100), Drops & Pacer-Multiplikator
 *
 * Alles lokal auf dem Geraet (kein Konto, keine Cloud):
 *  * **+20 XP** je gefahrenem Kilometer
 *  * **+30 XP** beim Durchfahren eines 3D-Streckenbogens (Start/Ziel, KOM, Sprint)
 *  * **+50 XP** fuer jedes abgeschlossene ERG-Intervall
 *  * **Drops** laufend aus Leistung × Steigungsbonus × **Tempomacher-Multiplikator**
 *    (`1,0×` bis `2,5×`, je laenger man im ±25-m-Fenster des Tempomachers bleibt).
 */
data class RiderProgression(
    val totalXp: Long = 0L,
    val totalDrops: Long = 0L,
    val completedRoutes: Set<String> = emptySet(),
) {
    val level: Int get() = ZwiftLevels.levelForXp(totalXp)
    val levelProgress: Float get() = ZwiftLevels.progressInLevel(totalXp)
    val xpToNextLevel: Long get() = ZwiftLevels.xpToNextLevel(totalXp)
}

object ZwiftLevels {
    const val MAX_LEVEL: Int = 100

    /** Gesamt-XP, ab der [level] (1..100) erreicht ist. */
    fun xpForLevel(level: Int): Long {
        val l = level.coerceIn(1, MAX_LEVEL)
        if (l <= 1) return 0L
        // Sanft ansteigende Zwift-Kurve: Level 2 bei 1000 XP, dann +1000 + 250*(l-2) je Stufe
        var sum = 0L
        for (k in 2..l) {
            sum += 1000L + (k - 2) * 250L
        }
        return sum
    }

    fun levelForXp(xp: Long): Int {
        if (xp <= 0L) return 1
        var lvl = 1
        while (lvl < MAX_LEVEL && xp >= xpForLevel(lvl + 1)) {
            lvl++
        }
        return lvl
    }

    fun progressInLevel(xp: Long): Float {
        val lvl = levelForXp(xp)
        if (lvl >= MAX_LEVEL) return 1f
        val cur = xpForLevel(lvl)
        val next = xpForLevel(lvl + 1)
        val span = (next - cur).coerceAtLeast(1L)
        return ((xp - cur).toDouble() / span).toFloat().coerceIn(0f, 1f)
    }

    fun xpToNextLevel(xp: Long): Long {
        val lvl = levelForXp(xp)
        if (lvl >= MAX_LEVEL) return 0L
        return (xpForLevel(lvl + 1) - xp).coerceAtLeast(0L)
    }
}

/** Zuwachs an XP und Drops einer Fahrt, siehe [RideProgressionTracker.earned]. */
data class RideEarnings(val xp: Long, val drops: Long)

/** Aktueller Live-Stand von XP, Level, Drops und Pacer-Multiplikator waehrend einer Fahrt. */
data class RideProgressionState(
    val totalXp: Long,
    val sessionXp: Long,
    val level: Int,
    val levelProgress: Float,
    val totalDrops: Long,
    val sessionDrops: Long,
    val pacerMultiplier: Double,
    val inPacerZone: Boolean,
    val recentToast: String? = null,
    val levelUpTo: Int? = null,
)

/**
 * Zaehlt XP, Drops, Level-Ups und Pacer-Multiplikator waehrend einer laufenden
 * Indoor-Fahrt mit.
 */
class RideProgressionTracker(
    initial: RiderProgression,
) {
    private val baseXp = initial.totalXp
    private val baseDrops = initial.totalDrops
    private var sessionXp = 0L
    private var sessionDropsAcc = 0.0
    private var lastKmAwarded = 0
    private var lastErgStepIndex = -1
    private var pacerZoneSeconds = 0.0
    private var lastLevel = initial.level
    private var toastText: String? = null
    private var toastUntilMs: Long = 0L
    private var levelUpBadge: Int? = null
    private var levelUpUntilMs: Long = 0L

    private val multipliers = doubleArrayOf(1.0, 1.2, 1.4, 1.6, 1.8, 2.0, 2.5)

    fun awardArchBonus(nowMs: Long, label: String = "+30 XP") {
        awardBonus(nowMs = nowMs, xp = 30L, drops = 0L, toast = label)
    }

    fun awardBonus(nowMs: Long, xp: Long, drops: Long = 0L, toast: String? = null) {
        if (xp > 0L) sessionXp += xp
        if (drops > 0L) sessionDropsAcc += drops.toDouble()
        checkLevelUp(nowMs)
        if (!toast.isNullOrBlank()) {
            toastText = toast
            toastUntilMs = nowMs + 4000L
        }
    }

    fun step(
        nowMs: Long,
        dtS: Double,
        riddenM: Double,
        powerW: Int?,
        gradePct: Double,
        ergStepIndex: Int?,
        pacerGapM: Double?,
    ): RideProgressionState {
        val safeDt = dtS.coerceIn(0.0, 2.0)

        // 1. +20 XP je vollem Kilometer
        val wholeKm = floor(riddenM / 1000.0).toInt().coerceAtLeast(0)
        if (wholeKm > lastKmAwarded) {
            val deltaKm = wholeKm - lastKmAwarded
            lastKmAwarded = wholeKm
            val gained = deltaKm * 20L
            sessionXp += gained
            toastText = "+$gained XP · $wholeKm km"
            toastUntilMs = nowMs + 3000L
        }

        // 2. +50 XP fuer jedes abgeschlossene ERG-Intervall
        if (ergStepIndex != null) {
            if (lastErgStepIndex in 0 until ergStepIndex) {
                sessionXp += 50L
                toastText = "+50 XP"
                toastUntilMs = nowMs + 3000L
            }
            lastErgStepIndex = ergStepIndex
        }

        // 3. Pacer-Multiplikator (im ±25-m-Fenster steigt er alle 60 s bis 2.5×)
        val inZone = pacerGapM != null && kotlin.math.abs(pacerGapM) <= 25.0
        if (inZone && safeDt > 0.0) {
            pacerZoneSeconds += safeDt
        } else if (pacerGapM != null && safeDt > 0.0) {
            // Langsamer Abbau ausserhalb der Zone
            pacerZoneSeconds = (pacerZoneSeconds - safeDt * 2.0).coerceAtLeast(0.0)
        }
        val multIdx = (pacerZoneSeconds / 60.0).toInt().coerceIn(0, multipliers.lastIndex)
        val mult = if (pacerGapM != null) multipliers[multIdx] else 1.0

        // 4. Drops aus Leistung × Steigungsbonus × Multiplikator
        val w = (powerW ?: 0).coerceAtLeast(0)
        if (w > 10 && safeDt > 0.0) {
            val gradeBonus = 1.0 + (gradePct.coerceAtLeast(0.0) * 0.08).coerceAtMost(1.0)
            // ~120 Drops/min bei 200 W flach, schneller bergauf & im Pacer-Pack
            sessionDropsAcc += (w / 100.0) * gradeBonus * mult * safeDt * 1.0
        }

        checkLevelUp(nowMs)
        val totalXp = baseXp + sessionXp
        val sessionDrops = sessionDropsAcc.roundToLong()
        val activeToast = if (nowMs <= toastUntilMs) toastText else null
        val activeLevelUp = if (nowMs <= levelUpUntilMs) levelUpBadge else null

        return RideProgressionState(
            totalXp = totalXp,
            sessionXp = sessionXp,
            level = ZwiftLevels.levelForXp(totalXp),
            levelProgress = ZwiftLevels.progressInLevel(totalXp),
            totalDrops = baseDrops + sessionDrops,
            sessionDrops = sessionDrops,
            pacerMultiplier = mult,
            inPacerZone = inZone,
            recentToast = activeToast,
            levelUpTo = activeLevelUp,
        )
    }

    /**
     * Was die Fahrt eingebracht hat — nur der Zuwachs. Zum Gutschreiben: Der
     * Stand vom Fahrtbeginn ist bis dahin womoeglich ueberholt.
     */
    fun earned(completedRouteId: String? = null, previousCompleted: Set<String> = emptySet()): RideEarnings {
        val bonus = if (completedRouteId != null && completedRouteId !in previousCompleted) 250L else 0L
        return RideEarnings(xp = sessionXp + bonus, drops = sessionDropsAcc.roundToLong())
    }

    fun snapshot(completedRouteId: String? = null, previousCompleted: Set<String> = emptySet()): RiderProgression {
        val earned = earned(completedRouteId, previousCompleted)
        return RiderProgression(
            totalXp = baseXp + earned.xp,
            totalDrops = baseDrops + earned.drops,
            completedRoutes = if (completedRouteId != null) previousCompleted + completedRouteId else previousCompleted,
        )
    }

    private fun checkLevelUp(nowMs: Long) {
        val nowLevel = ZwiftLevels.levelForXp(baseXp + sessionXp)
        if (nowLevel > lastLevel) {
            lastLevel = nowLevel
            levelUpBadge = nowLevel
            levelUpUntilMs = nowMs + 5000L
        }
    }
}
