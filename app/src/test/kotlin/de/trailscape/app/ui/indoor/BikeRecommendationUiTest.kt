package de.trailscape.app.ui.indoor

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import de.trailscape.app.R
import de.trailscape.app.testing.TestLocales
import de.trailscape.app.ui.ScreenshotApplication
import de.trailscape.app.ui.indoor.garage.GarageScreen
import de.trailscape.app.ui.map.ProvideTestLanguage
import de.trailscape.app.ui.theme.TrailscapeTheme
import de.trailscape.core.garage.GarageCatalog
import de.trailscape.core.garage.RiderAvatar
import de.trailscape.core.i18n.AppLanguage
import de.trailscape.core.indoor.IndoorMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = TestLocales.S25_DE, application = ScreenshotApplication::class)
class BikeRecommendationUiTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun testWorldRouteUi() = IndoorRouteUi(
        options = listOf(IndoorRouteOption.TestWorld),
        selected = IndoorRouteOption.TestWorld,
        mode = IndoorMode.SIM,
        ergTitle = null,
        ergMinutes = null,
        ghost = IndoorGhostOption.None,
        ghostPastRideAvailable = false,
        defaultGhostWatts = 180,
    )

    @Test
    fun `1-Tap Radempfehlung erscheint bei abweichendem Rad und ruestet mit einem Tipp aus`() {
        val app = RuntimeEnvironment.getApplication()
        var avatar by mutableStateOf(RiderAvatar.DEFAULT)

        compose.setContent {
            TrailscapeTheme {
                ProvideTestLanguage {
                    IndoorHomeScreen(
                        route = testWorldRouteUi(),
                        pair = IndoorPairUi(demoTrainer = true, trainerName = null, shifterName = null),
                        trainerIssue = null,
                        onSelect = {},
                        onModeChange = {},
                        onGhostChange = {},
                        onRide = {},
                        onBack = null,
                        onOpenPair = {},
                        onOpenSettings = {},
                        equippedBikeId = avatar.bikeModelId,
                        onEquipRecommendedBike = { bike ->
                            avatar = GarageCatalog.applyBike(avatar, bike)
                        },
                    )
                }
            }
        }
        compose.waitForIdle()

        val reason = app.getString(R.string.indoor_app_recommend_reason_gravel)
        val eyebrow = app.getString(R.string.indoor_app_recommend_eyebrow, reason)
        val equipLabel = app.getString(R.string.indoor_app_recommend_equip_action)

        compose.onNodeWithText(eyebrow).assertExists()
        compose.onNodeWithText("Bianchi Impulso Pro").assertExists()
        compose.onNodeWithText(equipLabel).performClick()
        compose.waitForIdle()

        assertEquals(GarageCatalog.BIANCHI_IMPULSO_PRO_ID, avatar.bikeModelId)
        compose.onNodeWithText(eyebrow).assertDoesNotExist()
        compose.onNodeWithText(equipLabel).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "+en-rGB")
    fun `1-Tap Radempfehlung zeigt englische Texte korrekt an`() {
        TestLocales.assertTestLocale(AppLanguage.EN)
        val app = RuntimeEnvironment.getApplication()

        compose.setContent {
            TrailscapeTheme {
                ProvideTestLanguage {
                    IndoorHomeScreen(
                        route = testWorldRouteUi(),
                        pair = IndoorPairUi(demoTrainer = true, trainerName = null, shifterName = null),
                        trainerIssue = null,
                        onSelect = {},
                        onModeChange = {},
                        onGhostChange = {},
                        onRide = {},
                        onBack = null,
                        onOpenPair = {},
                        onOpenSettings = {},
                        equippedBikeId = RiderAvatar.DEFAULT_BIKE_MODEL_ID,
                        onEquipRecommendedBike = {},
                    )
                }
            }
        }
        compose.waitForIdle()

        val reason = app.getString(R.string.indoor_app_recommend_reason_gravel)
        val eyebrow = app.getString(R.string.indoor_app_recommend_eyebrow, reason)
        assertEquals("Gravel specialist", reason)
        assertEquals("Recommended · Gravel specialist", eyebrow)
        compose.onNodeWithText(eyebrow).assertExists()
        compose.onNodeWithText("Equip").assertExists()
    }

    @Test
    fun `Schalter fuer realistische Rad-Physik laesst sich in Einstellungen umschalten`() {
        val app = RuntimeEnvironment.getApplication()
        var settingsPhysics by mutableStateOf(true)

        compose.setContent {
            TrailscapeTheme {
                ProvideTestLanguage {
                    IndoorSettingsScreen(
                        ui = IndoorPairUi(
                            demoTrainer = true,
                            trainerName = null,
                            shifterName = null,
                            realisticBikePhysics = settingsPhysics,
                        ),
                        catalog = IndoorCatalogUi(emptyList()),
                        onChainringChange = {},
                        onGearTableChange = {},
                        onTimeOfDayChange = {},
                        onOtherRidersChange = {},
                        onOpenWorlds = {},
                        onRefreshCatalog = {},
                        onOpenDiagnostics = {},
                        onBack = {},
                        onRealisticBikePhysicsChange = { settingsPhysics = it },
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText(app.getString(R.string.indoor_app_physics_toggle_title))
            .performScrollTo()
            .performClick()
        compose.waitForIdle()
        assertFalse(settingsPhysics)
    }

    @Test
    fun `Schalter fuer realistische Rad-Physik laesst sich in Garage umschalten`() {
        val app = RuntimeEnvironment.getApplication()
        var garagePhysics = false
        compose.setContent {
            TrailscapeTheme {
                ProvideTestLanguage {
                    var checked by remember { mutableStateOf(garagePhysics) }
                    GarageScreen(
                        avatar = RiderAvatar.DEFAULT,
                        onChange = {},
                        onBack = {},
                        realisticBikePhysics = checked,
                        onRealisticBikePhysicsChange = {
                            checked = it
                            garagePhysics = it
                        },
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText(app.getString(R.string.indoor_app_physics_toggle_short))
            .performScrollTo()
            .performClick()
        compose.waitForIdle()
        assertTrue(garagePhysics)
    }
}
