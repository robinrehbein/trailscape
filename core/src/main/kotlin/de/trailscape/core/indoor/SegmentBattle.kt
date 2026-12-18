package de.trailscape.core.indoor

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

/** Eine gespeicherte Segment-Zeit fuer die lokale Bestenliste. */
data class SegmentAttempt(
    val timeSec: Int,
    val avgWatts: Int? = null,
    val timestampMs: Long = 0L,
)

/** Berechnete Gold-/Silber-/Bronze-Richtzeiten fuer ein Segment basierend auf Physik & FTP. */
data class SegmentRivalTargets(
    val goldSec: Int,
    val silverSec: Int,
    val bronzeSec: Int,
)

/** Ergebnis einer Segment-Zieldurchfahrt (Anstieg oder Sprint). */
data class SegmentFinishResult(
    val segmentId: String,
    val name: String,
    val isClimb: Boolean,
    val elapsedSec: Int,
    val rank: Int,
    val isNewPr: Boolean,
    val isCrown: Boolean,
    val deltaToTargetSec: Int?,
    val bonusXp: Long,
    val bonusDrops: Long,
)

/**
 * Lokale Top-5-Bestenliste je Segment-Schluessel (`"<routeKey>::<segmentId>"`).
 * Unveraenderlich, deterministisch und ohne Cloud-Abhaengigkeit.
 */
data class SegmentLeaderboard(
    val entries: Map<String, List<SegmentAttempt>> = emptyMap(),
) {
    fun attemptsFor(key: String): List<SegmentAttempt> = entries[key].orEmpty()

    fun bestSecFor(key: String): Int? = entries[key]?.minOfOrNull { it.timeSec }

    fun record(key: String, attempt: SegmentAttempt): SegmentLeaderboard {
        if (key.isBlank() || attempt.timeSec <= 0) return this
        val nextList = (entries[key].orEmpty() + attempt)
            .sortedWith(compareBy<SegmentAttempt> { it.timeSec }.thenBy { it.timestampMs })
            .take(MAX_ENTRIES_PER_SEGMENT)
        return copy(entries = entries + (key to nextList))
    }

    fun toJson(): String = buildJsonObject {
        put("format", FORMAT)
        put(
            "segments",
            buildJsonObject {
                entries.toSortedMap().forEach { (key, list) ->
                    put(
                        key,
                        buildJsonArray {
                            list.forEach { a ->
                                add(
                                    buildJsonObject {
                                        put("t", a.timeSec)
                                        a.avgWatts?.let { put("w", it) }
                                        put("ts", a.timestampMs)
                                    },
                                )
                            }
                        },
                    )
                }
            },
        )
    }.toString()

    companion object {
        const val FORMAT: Int = 1
        const val MAX_ENTRIES_PER_SEGMENT: Int = 5

        fun fromJson(raw: String?): SegmentLeaderboard {
            if (raw.isNullOrBlank()) return SegmentLeaderboard()
            val root = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return SegmentLeaderboard()
            val segs = root["segments"] as? JsonObject ?: return SegmentLeaderboard()
            val map = LinkedHashMap<String, List<SegmentAttempt>>()
            for ((key, value) in segs) {
                val arr = value as? JsonArray ?: continue
                val attempts = arr.mapNotNull { elem ->
                    val o = elem as? JsonObject ?: return@mapNotNull null
                    val t = o["t"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 } ?: return@mapNotNull null
                    val w = o["w"]?.jsonPrimitive?.intOrNull?.takeIf { it >= 0 }
                    val ts = o["ts"]?.jsonPrimitive?.longOrNull ?: 0L
                    SegmentAttempt(timeSec = t, avgWatts = w, timestampMs = ts)
                }.sortedBy { it.timeSec }.take(MAX_ENTRIES_PER_SEGMENT)
                if (attempts.isNotEmpty()) map[key] = attempts
            }
            return SegmentLeaderboard(map)
        }
    }
}

/**
 * # Segment-Fieber & KOM/Sprint-Wertungen (`SegmentBattle`)
 *
 * Berechnet fuer jeden Anstieg und jeden Ziel-Sprint realistische lokale
 * Richtzeiten (Gold / Silber / Bronze) aus Fahrer-Masse, FTP und Strecken-Steigung,
 * schaetzt die Live-Prognose waehrend der Befahrung und vergibt beim Zieldurchfahrt
 * Rang, PR, Krone (KOM/Sprint) sowie Bonus-XP & -Drops.
 */
object SegmentBattle {
    const val CROWN_BONUS_XP: Long = 75L
    const val CROWN_BONUS_DROPS: Long = 150L
    const val PODIUM_BONUS_XP: Long = 40L
    const val PODIUM_BONUS_DROPS: Long = 80L

    fun segmentKey(routeKey: String, segmentId: String): String = "$routeKey::$segmentId"

    fun benchmarkTargets(
        lengthM: Double,
        avgGradePct: Double,
        isClimb: Boolean,
        ftpW: Double,
        massKg: Double,
    ): SegmentRivalTargets {
        val safeLen = lengthM.coerceAtLeast(50.0)
        val safeFtp = ftpW.coerceIn(90.0, 500.0)
        val safeMass = massKg.coerceIn(45.0, 130.0)
        val setup = RiderSetup(
            riderMassKg = safeMass,
            bikeMassKg = 7.8,
            cdaM2 = 0.32,
            profileCrr = 0.0055,
            ftpW = safeFtp,
        )
        val goldScale = if (isClimb) 1.15 else 1.65
        val silverScale = if (isClimb) 1.00 else 1.40
        val bronzeScale = if (isClimb) 0.85 else 1.15

        fun secAt(powerW: Double): Int {
            val v = steadySpeedMps(
                powerW = powerW,
                gradePct = avgGradePct,
                crr = 0.0055,
                eleM = 300.0,
                headwindMps = 0.0,
                rider = setup,
            ).coerceAtLeast(1.5)
            return (safeLen / v).roundToInt().coerceAtLeast(3)
        }

        val gold = secAt(safeFtp * goldScale)
        val silver = maxOf(gold + 1, secAt(safeFtp * silverScale))
        val bronze = maxOf(silver + 1, secAt(safeFtp * bronzeScale))
        return SegmentRivalTargets(goldSec = gold, silverSec = silver, bronzeSec = bronze)
    }

    /**
     * Liefert die aktuelle Zielzeit (vorrangig eigene PR, sonst Gold-Rivale)
     * sowie das projizierte Live-Delta in Sekunden (`<= 0` = schneller).
     */
    fun liveTargetAndDeltaSec(
        segmentKey: String,
        leaderboard: SegmentLeaderboard,
        targets: SegmentRivalTargets,
        progress: Float,
        elapsedSec: Int,
    ): Pair<Int, Int?> {
        val targetSec = leaderboard.bestSecFor(segmentKey) ?: targets.goldSec
        if (progress < 0.06f || elapsedSec <= 0) return targetSec to null
        val expectedElapsed = targetSec * progress.toDouble()
        val delta = (elapsedSec - expectedElapsed).roundToInt()
        return targetSec to delta
    }

    /**
     * Bewertet eine abgeschlossene Segment-Befahrung gegen die lokale Bestenliste
     * und den Gold-Rivalen.
     */
    fun evaluateFinish(
        segmentId: String,
        segmentName: String,
        isClimb: Boolean,
        segmentKey: String,
        elapsedSec: Int,
        avgWatts: Int?,
        nowMs: Long,
        leaderboard: SegmentLeaderboard,
        targets: SegmentRivalTargets,
    ): Pair<SegmentFinishResult, SegmentLeaderboard> {
        val safeSec = elapsedSec.coerceAtLeast(1)
        val prevBest = leaderboard.bestSecFor(segmentKey)
        val target = prevBest ?: targets.goldSec
        val isNewPr = prevBest == null || safeSec < prevBest
        val beatsGold = safeSec <= targets.goldSec
        val isCrown = if (prevBest != null) safeSec <= prevBest && (safeSec < prevBest || beatsGold) else beatsGold

        val attempt = SegmentAttempt(timeSec = safeSec, avgWatts = avgWatts, timestampMs = nowMs)
        val allSorted = (leaderboard.attemptsFor(segmentKey) + attempt)
            .sortedWith(compareBy<SegmentAttempt> { it.timeSec }.thenBy { it.timestampMs })
        val rank = (allSorted.indexOfFirst { it == attempt } + 1).coerceAtLeast(1)
        val updatedBoard = leaderboard.record(segmentKey, attempt)
        val delta = safeSec - target
        val topAward = isCrown || isNewPr

        val result = SegmentFinishResult(
            segmentId = segmentId,
            name = segmentName,
            isClimb = isClimb,
            elapsedSec = safeSec,
            rank = rank,
            isNewPr = isNewPr,
            isCrown = isCrown,
            deltaToTargetSec = delta,
            bonusXp = if (topAward) CROWN_BONUS_XP else PODIUM_BONUS_XP,
            bonusDrops = if (topAward) CROWN_BONUS_DROPS else PODIUM_BONUS_DROPS,
        )
        return result to updatedBoard
    }
}
