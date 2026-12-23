package de.trailscape.app.ui.training

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.trailscape.app.R
import de.trailscape.app.testing.TestLocales
import de.trailscape.app.ui.ScreenshotApplication
import de.trailscape.app.ui.map.ProvideTestLanguage
import de.trailscape.app.ui.theme.TrailscapeTheme
import de.trailscape.core.FitnessLevel
import de.trailscape.core.Goal
import de.trailscape.core.TrainingPlan
import de.trailscape.core.TrainingSession
import de.trailscape.core.TrainingWeek
import de.trailscape.core.WeekKind
import de.trailscape.core.i18n.CoreTextsEn
import de.trailscape.core.plainSessionTitle
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Das Zielevent hat ein festes Datum: kein Verschieben, und der Grund steht da. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "${TestLocales.EN}-w411dp-h2400dp-xxhdpi", application = ScreenshotApplication::class)
class EventDayMoveUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int, vararg args: Any): String = compose.activity.getString(id, *args)

    @Test
    fun renntagIstGesperrtUndNenntDenGrund() {
        val ride = TrainingSession(day = "Di", title = "Locker", description = "", targetKm = 40)
        val race = TrainingSession(day = "So", title = "Rennen", description = "", targetKm = 100, isEvent = true)
        val now = System.currentTimeMillis()
        val week = TrainingWeek(
            index = 0, start = now + 86_400_000L, end = now + 8 * 86_400_000L,
            kind = WeekKind.ZIELWOCHE, targetKm = 140, sessions = listOf(ride, race),
        )
        val plan = TrainingPlan(
            createdAt = now,
            goal = Goal(name = "Rennen", distanceKm = 100.0, ascentM = 500.0, date = now + 7 * 86_400_000L),
            level = FitnessLevel.FORTGESCHRITTEN,
            weeks = listOf(week),
        )
        compose.setContent {
            ProvideTestLanguage {
                TrailscapeTheme(darkTheme = false) {
                    CurrentWeekCard(week = week, plan = plan, rides = emptyList(), onPlanRoute = {}, onMoveSessionDay = { _, _ -> })
                }
            }
        }

        compose.onNodeWithText(string(R.string.training_plan_event_fixed_note)).assertIsDisplayed()
        compose.onNodeWithContentDescription(
            string(R.string.training_plan_move_day_cd, plainSessionTitle(race, CoreTextsEn)),
        ).assertDoesNotExist()

        compose.onNodeWithContentDescription(
            string(R.string.training_plan_move_day_cd, plainSessionTitle(ride, CoreTextsEn)),
        ).performClick()
        compose.onNodeWithText(string(R.string.training_plan_move_day_event, "Sunday")).assertIsNotEnabled()
        compose.onNodeWithText("Saturday").assertIsEnabled()
    }
}
