package de.trailscape.core.indoor

import kotlin.math.ceil

/**
 * # Zwift-artige Power-Ups mit echter Physik-Wirkung
 *
 * Werden beim Durchfahren von 3D-Streckenboegen (Start/Ziel, KOM, Sprint)
 * vergeben (und eines liegt zum Start bereit) und per Tipp in der Aktionsleiste
 * ausgeloest:
 *
 *  * [FEATHER] — Federgewicht: −10 % Fahrermasse fuer 30 s (perfekt am Berg).
 *  * [AERO] — Aero-Boost: −25 % Luftwiderstand (CdA) fuer 15 s (fuer Sprints).
 *  * [DRAFT] — Windschatten-Boost: verdoppelt den Windschatten fuer 30 s.
 *  * [ANVIL] — Amboss: +50 kg virtuelle Masse fuer 30 s (fuer schnelle Abfahrten).
 */
enum class PowerUpKind(
    val durationS: Double,
    val nameDe: String,
    val nameEn: String,
    val shortDe: String,
    val shortEn: String,
    val colorHex: Long,
) {
    FEATHER(30.0, "Federgewicht", "Feather", "−10 % Gewicht", "−10% weight", 0xFF10B981),
    AERO(15.0, "Aero-Boost", "Aero Boost", "−25 % Luftwiderstand", "−25% drag", 0xFF3B82F6),
    DRAFT(30.0, "Windschatten-Boost", "Draft Boost", "2× Windschatten", "2× draft", 0xFF0EA5E9),
    ANVIL(30.0, "Amboss", "Anvil", "+50 kg bergab", "+50 kg downhill", 0xFFF59E0B);

    fun title(german: Boolean): String = if (german) nameDe else nameEn
    fun effect(german: Boolean): String = if (german) shortDe else shortEn
}

/** Physik-Faktoren, die ein aktives Power-Up an [IndoorSessionImpl] weitergibt. */
data class PowerUpModifiers(
    val massMultiplier: Double = 1.0,
    val extraMassKg: Double = 0.0,
    val cdaMultiplier: Double = 1.0,
    val draftBoostMultiplier: Double = 1.0,
) {
    companion object {
        val NONE = PowerUpModifiers()
    }
}

/** Zustand fuer das HUD (gehaltenes oder laufendes Power-Up). */
data class PowerUpState(
    val held: PowerUpKind? = null,
    val active: PowerUpKind? = null,
    val remainingS: Double = 0.0,
) {
    val activeProgress: Float
        get() = if (active != null && active.durationS > 0.0) {
            (remainingS / active.durationS).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }
    val remainingWholeS: Int get() = ceil(remainingS).toInt().coerceAtLeast(0)
}

/** Verwaltet Vergabe, Aktivierung und Ablauf von Power-Ups waehrend einer Fahrt. */
class PowerUpController(
    initialHeld: PowerUpKind? = PowerUpKind.FEATHER,
) {
    private var held: PowerUpKind? = initialHeld
    private var active: PowerUpKind? = null
    private var remainingS: Double = 0.0
    private var nextIndex: Int = 1

    val state: PowerUpState get() = PowerUpState(held = held, active = active, remainingS = remainingS)

    /** Vergibt das naechste Power-Up (z. B. beim Durchfahren eines Bogens), falls kein Slot belegt ist. */
    fun awardNext(gradePct: Double = 0.0): PowerUpKind? {
        if (held != null) return null
        val picked = when {
            gradePct >= 4.0 -> PowerUpKind.FEATHER
            gradePct <= -3.0 -> PowerUpKind.ANVIL
            else -> PowerUpKind.entries[nextIndex++ % PowerUpKind.entries.size]
        }
        held = picked
        return picked
    }

    /** Aktiviert das gehaltene Power-Up. Liefert `true`, wenn ausgeloest. */
    fun activate(): Boolean {
        val h = held ?: return false
        held = null
        active = h
        remainingS = h.durationS
        return true
    }

    /** Schreibt die Restzeit fort und liefert die wirksamen [PowerUpModifiers]. */
    fun tick(dtS: Double): PowerUpModifiers {
        val step = dtS.coerceIn(0.0, 2.0)
        if (active != null && step > 0.0) {
            remainingS -= step
            if (remainingS <= 0.0) {
                active = null
                remainingS = 0.0
            }
        }
        return currentModifiers()
    }

    fun currentModifiers(): PowerUpModifiers = when (active) {
        PowerUpKind.FEATHER -> PowerUpModifiers(massMultiplier = 0.90)
        PowerUpKind.AERO -> PowerUpModifiers(cdaMultiplier = 0.75)
        PowerUpKind.DRAFT -> PowerUpModifiers(draftBoostMultiplier = 1.6)
        PowerUpKind.ANVIL -> PowerUpModifiers(extraMassKg = 50.0)
        null -> PowerUpModifiers.NONE
    }
}
