package de.trailscape.app.indoor

import de.trailscape.app.ui.indoor.IndoorRideUi
import de.trailscape.core.airDensity
import de.trailscape.core.defaultCda
import de.trailscape.core.defaultDriveEfficiency
import de.trailscape.core.indoor.IndoorPhase
import kotlin.math.abs
import kotlin.math.roundToInt

/** Mindest-Ersparnis in Watt, ab der die Windschatten-Pille angezeigt wird. */
const val MIN_DRAFT_DISPLAY_WATTS: Int = 5

/**
 * Schaetzt die durch Windschatten eingesparte aerodynamische Leistung in Watt.
 */
fun estimateDraftSavingsW(
    speedMps: Double,
    draftFactor: Double,
    headwindMps: Double = 0.0,
    cdaM2: Double = defaultCda,
    driveEfficiency: Double = defaultDriveEfficiency,
    eleM: Double = 0.0,
): Int {
    if (!speedMps.isFinite() || speedMps <= 0.0) return 0
    if (!draftFactor.isFinite() || draftFactor >= 1.0) return 0
    val reduction = (1.0 - draftFactor).coerceIn(0.0, 0.40)
    val wind = if (headwindMps.isFinite()) headwindMps else 0.0
    val air = speedMps + wind
    if (air <= 0.0) return 0
    val rho = airDensity(if (eleM.isFinite()) eleM else 0.0)
    val cda = if (cdaM2.isFinite() && cdaM2 > 0.0) cdaM2 else defaultCda
    val eta = if (driveEfficiency.isFinite() && driveEfficiency > 0.0 && driveEfficiency <= 1.0) {
        driveEfficiency
    } else {
        defaultDriveEfficiency
    }
    val aeroPowerW = 0.5 * rho * cda * air * abs(air) * speedMps / eta
    return (aeroPowerW * reduction).roundToInt().coerceAtLeast(0)
}

/**
 * Liefert die anzuzeigende Windschatten-Ersparnis in Watt (`>= 5`), oder `null`,
 * wenn der Fahrer nicht aktiv Windschatten faehrt (< 5 W, pausiert, stehend).
 */
fun draftingDisplaySavingsW(state: IndoorRideUi): Int? {
    val session = state.session ?: return null
    if (session.phase != IndoorPhase.RUNNING) return null
    val watts = if (state.draftSavingsW > 0) {
        state.draftSavingsW
    } else if (state.draftSavingsPct > 0) {
        val factor = (1.0 - state.draftSavingsPct / 100.0).coerceIn(0.60, 1.0)
        estimateDraftSavingsW(
            speedMps = session.speedMps,
            draftFactor = factor,
            headwindMps = session.headwindMps,
        )
    } else {
        0
    }
    return draftingDisplaySavingsW(watts)
}

/**
 * Schwellwertpruefung fuer die Windschatten-Anzeige: `< 5 W` wird ausgeblendet (`null`).
 */
fun draftingDisplaySavingsW(savingsW: Int): Int? =
    savingsW.takeIf { it >= MIN_DRAFT_DISPLAY_WATTS }

/**
 * Formatiert den Windschatten-Text fuer reine Logik-Tests (`< 5 W` → `null`).
 */
fun formatDraftingPill(savingsW: Int, german: Boolean): String? {
    val shown = draftingDisplaySavingsW(savingsW) ?: return null
    val label = if (german) "Windschatten" else "Drafting"
    return "$label · −$shown W"
}
