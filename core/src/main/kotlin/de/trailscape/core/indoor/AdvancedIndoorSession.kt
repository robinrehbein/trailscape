package de.trailscape.core.indoor

import kotlin.math.roundToInt

/**
 * Erweiterte Steuerung einer Indoor-Sitzung (ERG-Intervall ueberspringen,
 * Windschatten-Faktor aus Tempomacher-/Gruppenfahrt), ohne die eingefrorene
 * Vertragsdatei `IndoorSession.kt` zu aendern.
 */
interface AdvancedIndoorSession : MovableIndoorSession {
    /**
     * Springt im ERG-Modus sofort zum naechsten Abschnitt der Einheit.
     * Liefert `true`, wenn ein naechster Abschnitt erreicht wurde.
     */
    fun skipErgStep(): Boolean

    /**
     * Setzt den wirksamen Luftwiderstands-Faktor (`CdA`-Multiplikator, Bereich
     * `0.70..1.0`). `1.0` = freier Wind, `0.75` = 25 % Windschatten-Ersparnis.
     */
    fun setDraftFactor(factor: Double)

    /** Aktueller CdA-Faktor (`0.70..1.0`). */
    val draftFactor: Double

    /** Aktuelle Windschatten-Ersparnis in Prozent (`0..30`). */
    val draftSavingsPct: Int get() = ((1.0 - draftFactor) * 100.0).roundToInt().coerceIn(0, 30)

    /** Setzt aktive Power-Up-Modifikatoren (Masse, CdA) fuer die Fahrphysik. */
    fun setPowerUpModifiers(modifiers: PowerUpModifiers)
}

/** Ueberspringt den aktuellen ERG-Abschnitt, falls die Sitzung dies unterstuetzt. */
fun IndoorSession.skipCurrentErgStep(): Boolean =
    (this as? AdvancedIndoorSession)?.skipErgStep() ?: false

/** Setzt den Windschatten-Faktor, falls die Sitzung dies unterstuetzt. */
fun IndoorSession.applyDraftFactor(factor: Double) {
    (this as? AdvancedIndoorSession)?.setDraftFactor(factor)
}

/** Setzt Power-Up-Physikmodifikatoren, falls die Sitzung dies unterstuetzt. */
fun IndoorSession.applyPowerUpModifiers(modifiers: PowerUpModifiers) {
    (this as? AdvancedIndoorSession)?.setPowerUpModifiers(modifiers)
}

/** Aktuelle Windschatten-Ersparnis in Prozent (`0`, wenn nicht unterstuetzt). */
fun IndoorSession.currentDraftSavingsPct(): Int =
    (this as? AdvancedIndoorSession)?.draftSavingsPct ?: 0
