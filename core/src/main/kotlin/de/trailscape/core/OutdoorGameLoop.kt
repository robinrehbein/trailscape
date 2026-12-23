package de.trailscape.core

import kotlin.math.floor

/**
 * # Outdoor Open-World RPG-Loop: Fog-of-War-Eroberung & Boss-Anstiege
 *
 * Erkennt waehrend einer echten Aussenfahrt:
 *  * Das Betreten einer **neuen, unentdeckten 14er-Kachel** (Fog-of-War) ->
 *    `+25 XP · +75 Drops · Neues Gebiet!`
 *  * **Boss-Anstiege** (anhaltende Steigung >= 3,5 %) fuer eine Live-Boss-Leiste
 *    im Fahrmodus.
 *  * Kilometer-XP (+20 XP/km) live waehrend der Fahrt.
 */
/** Strukturierter Toast-Anlass des Outdoor-RPG-Loops fuer saubere i18n in der UI. */
sealed interface OutdoorGameToast {
    data class NewArea(val xp: Long, val areaNumber: Int) : OutdoorGameToast
    data class DistanceMilestone(val xp: Long, val km: Int) : OutdoorGameToast
}

data class OutdoorGameState(
    val sessionXp: Long = 0L,
    val sessionDrops: Long = 0L,
    val newTilesConquered: Int = 0,
    val inClimbBoss: Boolean = false,
    val climbGainM: Double = 0.0,
    val climbGradePct: Double = 0.0,
    val recentToast: String? = null,
    val toastCounter: Int = 0,
    val toastEvent: OutdoorGameToast? = null,
)

class OutdoorGameLoop(
    previouslyExploredTiles: Set<Long> = emptySet(),
) {
    private val knownTiles = HashSet<Long>(previouslyExploredTiles)
    private var newTilesCount = 0
    private var lastKmAwarded = 0
    private var sessionXp = 0L
    private var sessionDrops = 0L
    private var climbStartEle: Double? = null
    private var climbGainM = 0.0
    private var toast: String? = null
    private var toastEvent: OutdoorGameToast? = null
    private var toastUntilMs = 0L
    private var toastCounter = 0

    fun update(
        nowMs: Long,
        lat: Double,
        lon: Double,
        eleM: Double?,
        distanceKm: Double,
        gradePct: Double,
    ): OutdoorGameState {
        // 1. Fog-of-War-Kachel (Zoom 14 Slippy Tile)
        val tileKey = tileKeyZ14(lat, lon)
        if (tileKey !in knownTiles) {
            knownTiles += tileKey
            newTilesCount++
            sessionXp += 25L
            sessionDrops += 75L
            toast = "+25 XP · Neues Gebiet #$newTilesCount!"
            toastEvent = OutdoorGameToast.NewArea(xp = 25L, areaNumber = newTilesCount)
            toastUntilMs = nowMs + 4000L
            toastCounter++
        }

        // 2. +20 XP pro gefahrenem Kilometer
        val wholeKm = floor(distanceKm.coerceAtLeast(0.0)).toInt()
        if (wholeKm > lastKmAwarded) {
            val delta = wholeKm - lastKmAwarded
            lastKmAwarded = wholeKm
            val deltaXp = delta * 20L
            sessionXp += deltaXp
            sessionDrops += delta * 45L
            if (nowMs > toastUntilMs) {
                toast = "+$deltaXp XP · $wholeKm km"
                toastEvent = OutdoorGameToast.DistanceMilestone(xp = deltaXp, km = wholeKm)
                toastUntilMs = nowMs + 3000L
                toastCounter++
            }
        }

        // 3. Boss-Anstieg erkennen (>= 3,5 % Steigung)
        val climbing = gradePct >= 3.5
        if (climbing && eleM != null) {
            val start = climbStartEle ?: eleM.also { climbStartEle = it }
            climbGainM = (eleM - start).coerceAtLeast(0.0)
        } else if (gradePct < 1.5) {
            climbStartEle = null
            climbGainM = 0.0
        }

        return OutdoorGameState(
            sessionXp = sessionXp,
            sessionDrops = sessionDrops,
            newTilesConquered = newTilesCount,
            inClimbBoss = climbing && climbGainM >= 5.0,
            climbGainM = climbGainM,
            climbGradePct = gradePct,
            recentToast = if (nowMs <= toastUntilMs) toast else null,
            toastCounter = toastCounter,
            toastEvent = if (nowMs <= toastUntilMs) toastEvent else null,
        )
    }

    companion object {
        /** Der Kachelschluessel an einer Position. */
        fun tileKeyZ14(lat: Double, lon: Double): Long = tileKey(explorerTileAt(lat, lon))

        /**
         * Der Kachelschluessel einer Entdeckt-Kachel — dieselbe Stufe
         * ([EXPLORER_TILE_ZOOM]) wie der gespeicherte Bestand, nur in einen
         * `Long` gepackt. [tileKeyZ14] geht bewusst denselben Weg, damit Bestand
         * und laufende Fahrt nie auseinanderlaufen.
         */
        fun tileKey(tile: ExplorerTile): Long = (tile.x.toLong() shl 20) or tile.y.toLong()
    }
}
