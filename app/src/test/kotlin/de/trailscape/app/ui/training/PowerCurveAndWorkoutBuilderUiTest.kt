package de.trailscape.app.ui.training

import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.activity.ComponentDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import org.robolectric.shadows.ShadowDialog
import de.trailscape.app.R
import de.trailscape.app.testing.TestLocales
import de.trailscape.app.ui.ScreenshotApplication
import de.trailscape.app.ui.indoor.HudErgPill
import de.trailscape.app.ui.indoor.WorkoutBuilderSheet
import de.trailscape.app.ui.map.ProvideTestLanguage
import de.trailscape.app.ui.theme.TrailscapeTheme
import de.trailscape.core.PowerCurvePoint
import de.trailscape.core.PowerCurveSummary
import de.trailscape.core.RiderPhenotype
import de.trailscape.core.indoor.CustomBlockType
import de.trailscape.core.indoor.CustomWorkout
import de.trailscape.core.indoor.CustomWorkoutBlock
import de.trailscape.core.indoor.CustomWorkoutCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "${TestLocales.EN}-w411dp-h2400dp-xxhdpi", application = ScreenshotApplication::class)
class PowerCurveAndWorkoutBuilderUiTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int, vararg args: Any): String = compose.activity.getString(id, *args)

    @Test
    fun powerCurveCard_emptyState_showsTitleAndHint() {
        compose.setContent {
            ProvideTestLanguage {
                TrailscapeTheme(darkTheme = false) {
                    Surface {
                        PowerCurveCard(summary = PowerCurveSummary(points = emptyList()))
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText(string(R.string.training_power_curve_title)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.training_power_curve_empty_title)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.training_power_curve_empty_body)).assertIsDisplayed()
    }

    @Test
    fun powerCurveCard_populated_showsKeyPillsPhenotypeWkgAndRideCount() {
        val summary = PowerCurveSummary(
            points = listOf(
                PowerCurvePoint(5, 760, 10.86),
                PowerCurvePoint(15, 620, 8.86),
                PowerCurvePoint(60, 420, 6.00),
                PowerCurvePoint(300, 325, 4.64),
                PowerCurvePoint(1200, 280, 4.00, isEstimated = true),
                PowerCurvePoint(3600, 240, 3.43, isEstimated = true),
            ),
            rideCount = 4,
            windowDays = 90,
            phenotype = RiderPhenotype.CLIMBER,
            hasEstimatedFallback = true,
        )

        compose.setContent {
            ProvideTestLanguage {
                TrailscapeTheme(darkTheme = false) {
                    Surface {
                        PowerCurveCard(summary = summary)
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText(string(R.string.training_power_curve_title)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.training_power_curve_phenotype_climber)).assertIsDisplayed()

        // Key duration labels (each appears on axis + pill)
        compose.onAllNodesWithText(string(R.string.training_power_curve_dur_5s)).onFirst().assertIsDisplayed()
        compose.onAllNodesWithText(string(R.string.training_power_curve_dur_1m)).onFirst().assertIsDisplayed()
        compose.onAllNodesWithText(string(R.string.training_power_curve_dur_5m)).onFirst().assertIsDisplayed()
        compose.onAllNodesWithText(string(R.string.training_power_curve_dur_20m)).onFirst().assertIsDisplayed()

        // Key duration W and W/kg pills
        compose.onNodeWithText("760 W").assertIsDisplayed()
        compose.onNodeWithText("10.86 W/kg").assertIsDisplayed()
        compose.onNodeWithText("420 W").assertIsDisplayed()
        compose.onNodeWithText("6.00 W/kg").assertIsDisplayed()
        compose.onNodeWithText("325 W").assertIsDisplayed()
        compose.onNodeWithText("4.64 W/kg").assertIsDisplayed()
        compose.onNodeWithText("280 W").assertIsDisplayed()
        compose.onNodeWithText("4.00 W/kg").assertIsDisplayed()

        val expectedRideCount = compose.activity.resources.getQuantityString(
            R.plurals.training_power_curve_rides_count,
            4,
            4,
            90,
        )
        compose.onNodeWithText(expectedRideCount).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.training_power_curve_summary_note)).assertIsDisplayed()
    }

    @Test
    fun workoutBuilderSheet_editsNameAddsDuplicatesDeletesReordersAndStartsErg() {
        var savedWorkout: CustomWorkout? = null
        var startedWorkout: CustomWorkout? = null

        compose.setContent {
            ProvideTestLanguage {
                TrailscapeTheme(darkTheme = false) {
                    Surface {
                        WorkoutBuilderSheet(
                            ftpW = 250.0,
                            initialWorkout = null,
                            onSave = { savedWorkout = it },
                            onStartErg = { startedWorkout = it },
                            onDismiss = {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        // Rename workout
        val nameField = compose.onAllNodes(hasSetTextAction())[0]
        nameField.performTextClearance()
        nameField.performTextInput("My Builder Tempo")
        compose.waitForIdle()

        // Initial template has 5 blocks totaling 29 min
        compose.onNodeWithText("29 min").assertExists()

        // Add one Interval block (4 min, 95% FTP, 90 rpm) -> 6 blocks, 33 min
        compose.onAllNodesWithText(string(R.string.indoor_app_workouts_builder_block_type_interval))
            .onFirst()
            .performScrollTo()
            .performClick()
        compose.waitForIdle()
        compose.onNodeWithText("33 min").assertExists()
        compose.onNodeWithText("6. ${string(R.string.indoor_app_workouts_builder_block_type_interval)}").assertExists()

        // Duplicate block 2 (index 1: Interval, 8 min) -> 7 blocks, trailing Interval moves to 7
        compose.onAllNodesWithContentDescription(string(R.string.indoor_app_workouts_builder_duplicate_block_cd))[1]
            .performScrollTo()
            .performClick()
        compose.waitForIdle()
        compose.onNodeWithText("7. ${string(R.string.indoor_app_workouts_builder_block_type_interval)}").assertExists()

        // Delete the duplicated block (index 2) -> back to 6 blocks
        compose.onAllNodesWithContentDescription(string(R.string.indoor_app_workouts_builder_delete_block_cd))[2]
            .performScrollTo()
            .performClick()
        compose.waitForIdle()
        compose.onNodeWithText("7. ${string(R.string.indoor_app_workouts_builder_block_type_interval)}").assertDoesNotExist()

        // Move block 0 (Warmup) down so block 1 (Interval) becomes first
        compose.onAllNodesWithContentDescription(string(R.string.indoor_app_workouts_builder_move_down_cd))[0]
            .performScrollTo()
            .performClick()
        compose.waitForIdle()
        compose.onNodeWithText("1. ${string(R.string.indoor_app_workouts_builder_block_type_interval)}").assertExists()
        compose.onNodeWithText("2. ${string(R.string.indoor_app_workouts_builder_block_type_warmup)}").assertExists()

        // Select first block (Interval) and bump cadence by +5 rpm (90 -> 95) and duration by +1m
        compose.onNodeWithText("1. ${string(R.string.indoor_app_workouts_builder_block_type_interval)}")
            .performScrollTo()
            .performClick()
        compose.waitForIdle()
        compose.onNodeWithText("+1m").performScrollTo().performClick()
        compose.onNodeWithText("+5").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("34 min").assertExists()

        // Save
        compose.onNodeWithText(string(R.string.indoor_app_workouts_builder_save)).performClick()
        compose.waitForIdle()

        val saved = requireNotNull(savedWorkout)
        assertEquals("My Builder Tempo", saved.name)
        assertEquals(6, saved.blocks.size)
        assertEquals(CustomBlockType.INTERVAL, saved.blocks[0].type)
        assertEquals(CustomBlockType.WARMUP, saved.blocks[1].type)
        assertEquals(95, saved.blocks[0].targetCadenceRpm)
        assertEquals(540, saved.blocks[0].durationS)
        assertTrue(CustomWorkoutCodec.validate(saved).isEmpty())

        // Start ERG
        compose.onNodeWithText(string(R.string.indoor_app_workouts_builder_start_erg)).performClick()
        compose.waitForIdle()
        val started = requireNotNull(startedWorkout)
        assertEquals("My Builder Tempo", started.name)
        assertEquals(6, started.blocks.size)
    }

    @Test
    fun workoutBuilderSheet_asksBeforeDiscardingChangesAndKeepsTheDraft() {
        var dismissed = 0
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            ProvideTestLanguage {
                TrailscapeTheme(darkTheme = false) {
                    Surface {
                        WorkoutBuilderSheet(ftpW = 250.0, onSave = {}, onStartErg = {}, onDismiss = { dismissed++ })
                    }
                }
            }
        }
        val title = string(R.string.indoor_app_workouts_builder_title)
        val question = string(R.string.indoor_app_workouts_builder_discard_title)
        val keep = string(R.string.indoor_app_workouts_builder_keep_action)
        val close = string(R.string.indoor_app_workouts_builder_close_cd)

        compose.onAllNodes(hasSetTextAction())[0].performTextClearance()
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("Draft name")

        compose.onNodeWithContentDescription(close).performClick()
        compose.onNodeWithText(question).assertIsDisplayed()
        compose.onNodeWithText(keep).performClick()
        compose.onNodeWithText(title).assertIsDisplayed()

        // Zurueck-Taste
        compose.runOnUiThread { (ShadowDialog.getShownDialogs().last { it.isShowing } as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText(question).assertIsDisplayed()
        compose.onNodeWithText(keep).performClick()
        compose.onNodeWithText(title).assertIsDisplayed()

        // Wischen nach unten
        compose.onNodeWithText(title).performTouchInput { swipeDown(startY = centerY, endY = centerY + 4000f) }
        compose.waitForIdle()
        compose.onNodeWithText(question).assertIsDisplayed()
        compose.onNodeWithText(keep).performClick()
        compose.onNodeWithText(title).assertIsDisplayed()
        assertEquals(0, dismissed)

        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Draft name").assertExists()

        compose.onNodeWithContentDescription(close).performClick()
        compose.onNodeWithText(string(R.string.indoor_app_workouts_builder_discard_action)).performClick()
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun workoutBuilderSheet_closesUnchangedDraftWithoutAsking() {
        var dismissed = 0
        compose.setContent {
            ProvideTestLanguage {
                TrailscapeTheme(darkTheme = false) {
                    Surface {
                        WorkoutBuilderSheet(ftpW = 250.0, onSave = {}, onStartErg = {}, onDismiss = { dismissed++ })
                    }
                }
            }
        }
        compose.onNodeWithContentDescription(string(R.string.indoor_app_workouts_builder_close_cd)).performClick()
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun customWorkoutsCard_displaysSavedWorkoutAndTriggersStartErg() {
        val sample = CustomWorkout(
            id = "cw_ui_1",
            name = "Threshold 2x10",
            blocks = listOf(
                CustomWorkoutBlock("b1", CustomBlockType.WARMUP, ftpPercent = 55, durationS = 300),
                CustomWorkoutBlock("b2", CustomBlockType.INTERVAL, ftpPercent = 100, durationS = 600, targetCadenceRpm = 92),
            ),
        )
        var workouts by mutableStateOf(listOf(sample))
        var ergStarted: CustomWorkout? = null
        var createClicked = false

        compose.setContent {
            ProvideTestLanguage {
                TrailscapeTheme(darkTheme = false) {
                    Surface {
                        CustomWorkoutsCard(
                            workouts = workouts,
                            onCreate = { createClicked = true },
                            onOpenLibrary = {},
                            onEdit = {},
                            onDelete = { id -> workouts = workouts.filterNot { it.id == id } },
                            onStartErg = { ergStarted = it },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Threshold 2x10").assertIsDisplayed()
        compose.onNodeWithText(string(R.string.indoor_app_workouts_start_erg)).performClick()
        compose.waitForIdle()
        assertEquals(sample.id, ergStarted?.id)

        compose.onNodeWithText(string(R.string.training_custom_workouts_create_action)).performClick()
        compose.waitForIdle()
        assertTrue(createClicked)
    }

    @Test
    fun hudErgPill_showsOptionalTargetCadenceWhenActive() {
        compose.setContent {
            ProvideTestLanguage {
                TrailscapeTheme(darkTheme = true) {
                    Surface {
                        HudErgPill(
                            title = "Cadence Intervals",
                            targetW = 240,
                            remainingS = 180,
                            done = false,
                            targetCadenceRpm = 95,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Cadence Intervals").assertIsDisplayed()
        compose.onNodeWithText(string(R.string.indoor_app_hud_erg_cadence_target, 95)).assertIsDisplayed()
    }
}
