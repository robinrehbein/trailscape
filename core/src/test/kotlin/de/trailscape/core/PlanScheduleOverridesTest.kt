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
    fun jsonRoundTripPreservesValidOverrides() {
        val list = listOf(
            PlanDayOverride(0, "Di", "Mi"),
            PlanDayOverride(2, "Sa", "So"),
        )
        val encoded = encodePlanDayOverrides(list)
        assertEquals(list, decodePlanDayOverrides(encoded))
    }
}
