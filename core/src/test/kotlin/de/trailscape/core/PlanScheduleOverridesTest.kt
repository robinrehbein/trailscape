package de.trailscape.core

import kotlin.test.Test
import kotlin.test.assertEquals

class PlanScheduleOverridesTest {

    private fun samplePlan(): TrainingPlan = TrainingPlan(
        createdAt = 1_000L,
        goal = Goal(
            name = "Test",
            distanceKm = 100.0,
            ascentM = 1000.0,
            date = 10_000_000L,
        ),
        level = FitnessLevel.FORTGESCHRITTEN,
        weeks = listOf(
            TrainingWeek(
                index = 0,
                start = 0L,
                end = 7 * 86_400_000L,
                kind = WeekKind.AUFBAU,
                targetKm = 100,
                sessions = listOf(
                    TrainingSession(day = "Di", title = "Intervalle", description = "", targetKm = 40),
                    TrainingSession(day = "Do", title = "Tempo", description = "", targetKm = 60),
                ),
            ),
        ),
    )

    @Test
    fun movesSessionToEmptyDayAndSwapsOccupiedDays() {
        val plan = samplePlan()
        val moved = applyPlanScheduleOverrides(plan, listOf(PlanDayOverride(0, "Di", "Mi")))
        assertEquals(listOf("Mi", "Do"), moved.weeks.first().sessions.map { it.day })
        assertEquals("Intervalle", moved.weeks.first().sessions[0].title)

        val swapped = applyPlanScheduleOverrides(moved, listOf(PlanDayOverride(0, "Mi", "Do")))
        assertEquals(listOf("Mi", "Do"), swapped.weeks.first().sessions.map { it.day })
        assertEquals("Tempo", swapped.weeks.first().sessions[0].title)
        assertEquals("Intervalle", swapped.weeks.first().sessions[1].title)
    }

    @Test
    fun ignoresStoredOverridesThatTouchTheEventDay() {
        val base = samplePlan()
        val race = TrainingSession(day = "So", title = "Zielevent", description = "", targetKm = 100, isEvent = true)
        val week = base.weeks.first()
        val plan = base.copy(weeks = listOf(week.copy(sessions = week.sessions + race)))
        assertEquals(setOf("So"), plan.weeks.first().eventDays())

        val stored = listOf(
            PlanDayOverride(0, "So", "Fr"), // Rennen auf einen freien Tag
            PlanDayOverride(0, "Di", "So"), // Einheit auf den Renntag getauscht
            PlanDayOverride(0, "So", "Do"), // Rennen gegen eine Einheit getauscht
        )
        assertEquals(plan, applyPlanScheduleOverrides(plan, stored))

        // Andere Tage derselben Woche bleiben verschiebbar.
        val moved = applyPlanScheduleOverrides(plan, stored + PlanDayOverride(0, "Di", "Mi")).weeks.first().sessions
        assertEquals(listOf("Mi" to "Intervalle", "Do" to "Tempo", "So" to "Zielevent"), moved.map { it.day to it.title })
    }

    @Test
    fun jsonRoundTripPreservesValidOverrides() {
        val list = listOf(
            PlanDayOverride(0, "Di", "Mi"),
            PlanDayOverride(2, "Sa", "So"),
        )
        val encoded = encodePlanDayOverrides(list)
        assertEquals(list, decodePlanDayOverrides(encoded))
    }
}
