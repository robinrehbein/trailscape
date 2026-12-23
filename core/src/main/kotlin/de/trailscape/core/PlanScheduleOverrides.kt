package de.trailscape.core

import de.trailscape.core.i18n.CoreTexts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Wochentagscodes des Trainingsplans in Montag-bis-Sonntag-Reihenfolge. */
val PLAN_WEEK_DAYS: List<String> = listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")

/**
 * Ueberlagerte Tageszuordnung innerhalb einer einzelnen Trainingswoche.
 *
 * So lassen sich Einheiten flexibel verschieben oder tauschen, ohne das
 * gespeicherte v1-JSON des [TrainingPlan] zu mutieren oder bei `adaptPlan`
 * inkonsistente Daten zu erzeugen.
 */
data class PlanDayOverride(
    val weekIndex: Int,
    val fromDay: String,
    val toDay: String,
)

/**
 * Der **wirksame** Plan: erst an die gefahrene Realitaet angepasst
 * ([adaptPlan]), dann mit den verschobenen Tagen des Nutzers ([overrides]).
 *
 * Alles, was geplante Einheiten zeigt oder danach handelt (Plan, „Heute",
 * Erinnerung, Widget, Uhr, Indoor), nimmt diesen Plan — sonst nennt jede
 * Stelle einen anderen Tag. Der gespeicherte Plan bleibt unberuehrt.
 *
 * Die Reihenfolge ist wesentlich: [adaptPlan] baut die restlichen Wochen neu
 * und wuerfe vorher angewandte Verschiebungen weg. Ob und wie angepasst wird,
 * haengt nur an Wochensummen, nie am Wochentag. Verschiebungen, die zur neu
 * gebauten Woche nicht mehr passen, regelt [applyPlanScheduleOverrides].
 */
fun effectivePlan(
    plan: TrainingPlan,
    overrides: List<PlanDayOverride>,
    rides: List<RideInfo>,
    now: Long? = null,
    currentCtl: Double? = null,
    rideLoads: Map<String, Double> = emptyMap(),
    texts: CoreTexts,
): AdaptedPlan {
    val adapted = adaptPlan(plan, rides, now, currentCtl, rideLoads, texts)
    return adapted.copy(plan = applyPlanScheduleOverrides(adapted.plan, overrides))
}

/**
 * Wendet [overrides] rein funktional auf [plan] an.
 *
 * Findet sich in `weekIndex` am Zieltag [PlanDayOverride.toDay] bereits eine
 * Einheit, werden beide Wochentage getauscht; andernfalls zieht die Einheit
 * von [fromDay] auf [toDay] um. Danach bleiben die Einheiten der Woche sauber
 * von Montag bis Sonntag sortiert.
 *
 * Eine Verschiebung gilt dem **Tag**, nicht einer bestimmten Einheit: Steht
 * dort nach der Anpassung eine andere, zieht diese um; steht dort keine mehr
 * oder gibt es die Woche nicht, passiert nichts. Es aendern sich immer nur
 * Tageskuerzel — keine Einheit geht verloren oder verdoppelt sich.
 *
 * Das Zielevent hat ein festes Datum: Verschiebungen von oder auf seinen Tag
 * ([eventDays]) zaehlen nicht, auch frueher gespeicherte.
 */
fun applyPlanScheduleOverrides(
    plan: TrainingPlan,
    overrides: List<PlanDayOverride>,
): TrainingPlan {
    if (overrides.isEmpty()) return plan
    val byWeek = overrides.groupBy { it.weekIndex }
    val updatedWeeks = plan.weeks.map { week ->
        val weekOverrides = byWeek[week.index] ?: return@map week
        val eventDays = week.eventDays()
        val sessions = week.sessions.toMutableList()
        for (ov in weekOverrides) {
            if (ov.fromDay == ov.toDay || ov.fromDay in eventDays || ov.toDay in eventDays) continue
            val fromIdx = sessions.indexOfFirst { it.day == ov.fromDay }
            if (fromIdx < 0) continue
            val toIdx = sessions.indexOfFirst { it.day == ov.toDay }
            if (toIdx >= 0) {
                val a = sessions[fromIdx]
                val b = sessions[toIdx]
                sessions[fromIdx] = a.copy(day = ov.toDay)
                sessions[toIdx] = b.copy(day = ov.fromDay)
            } else {
                sessions[fromIdx] = sessions[fromIdx].copy(day = ov.toDay)
            }
        }
        val sorted = sessions.sortedBy { s ->
            val pos = PLAN_WEEK_DAYS.indexOf(s.day)
            if (pos >= 0) pos else Int.MAX_VALUE
        }
        week.copy(sessions = sorted)
    }
    return plan.copy(weeks = updatedWeeks)
}

/** Wochentage mit dem Zielevent; Einheiten lassen sich dort weder weg- noch hinschieben. */
fun TrainingWeek.eventDays(): Set<String> =
    sessions.filter { it.isEvent }.mapTo(LinkedHashSet()) { it.day }

/** Kodiert eine Liste von [PlanDayOverride] als kompaktes JSON-Array. */
fun encodePlanDayOverrides(overrides: List<PlanDayOverride>): String =
    buildJsonArray {
        for (ov in overrides) {
            add(
                buildJsonObject {
                    put("weekIndex", ov.weekIndex)
                    put("fromDay", ov.fromDay)
                    put("toDay", ov.toDay)
                },
            )
        }
    }.toString()

/** Dekodiert JSON aus [encodePlanDayOverrides]; ungueltige Eintraege werden still ignoriert. */
fun decodePlanDayOverrides(raw: String?): List<PlanDayOverride> {
    if (raw.isNullOrBlank()) return emptyList()
    val arr = runCatching { Json.parseToJsonElement(raw) }.getOrNull() as? JsonArray ?: return emptyList()
    val out = ArrayList<PlanDayOverride>(arr.size)
    for (el in arr) {
        val obj = el as? JsonObject ?: continue
        val weekIdx = (obj["weekIndex"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: continue
        val from = (obj["fromDay"] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content ?: continue
        val to = (obj["toDay"] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content ?: continue
        if (from in PLAN_WEEK_DAYS && to in PLAN_WEEK_DAYS) {
            out += PlanDayOverride(weekIndex = weekIdx, fromDay = from, toDay = to)
        }
    }
    return out
}
