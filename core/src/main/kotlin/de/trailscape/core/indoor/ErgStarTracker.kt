package de.trailscape.core.indoor

import kotlin.math.abs

/**
 * # ERG-Intervall-Goldsterne & Combo-System (Zwift-Workout-Gefuehl)
 *
 * Verfolgt live, wie sauber der Fahrer im Zielbereich (±10 % bzw. ±12 W) des
 * aktuellen ERG-Intervalls bleibt. Ab 80 % Trefferquote am Ende eines
 * Abschnitts gibt es einen **Goldstern ★**, eine steigende **Combo (×2, ×3 …)**
 * und Bonus-XP!
 */
data class ErgStarState(
    val currentFill: Float = 0f, // 0..1 Fortschritt des laufenden Sterns
    val onTarget: Boolean = false,
    val starsEarned: Int = 0,
    val combo: Int = 0,
    val justEarnedStar: Boolean = false,
)

class ErgStarTracker {
    private var lastStepIndex = -1
    private var stepSamples = 0
    private var stepHits = 0
    private var starsEarned = 0
    private var combo = 0

    fun reset() {
        lastStepIndex = -1
        stepSamples = 0
        stepHits = 0
        starsEarned = 0
        combo = 0
    }

    fun step(erg: ErgState?, actualPowerW: Int?): ErgStarState {
        if (erg == null || erg.done) {
            return ErgStarState(starsEarned = starsEarned, combo = combo)
        }
        var earnedNow = false
        if (lastStepIndex >= 0 && erg.stepIndex > lastStepIndex) {
            // Vorheriger Abschnitt beendet -> Stern pruefen
            val ratio = if (stepSamples > 0) stepHits.toDouble() / stepSamples else 0.0
            if (ratio >= 0.75) {
                starsEarned++
                combo++
                earnedNow = true
            } else {
                combo = 0
            }
            stepSamples = 0
            stepHits = 0
        }
        lastStepIndex = erg.stepIndex

        val target = erg.targetW.coerceAtLeast(30)
        val tol = maxOf(12.0, target * 0.10)
        val onTarget = actualPowerW != null && abs(actualPowerW - target) <= tol
        if (actualPowerW != null && actualPowerW > 0) {
            stepSamples++
            if (onTarget) stepHits++
        }
        val fill = if (stepSamples > 0) (stepHits.toFloat() / stepSamples.toFloat()).coerceIn(0f, 1f) else 0f
        return ErgStarState(
            currentFill = fill,
            onTarget = onTarget,
            starsEarned = starsEarned,
            combo = combo,
            justEarnedStar = earnedNow,
        )
    }
}
