package de.trailscape.app.ui.indoor.garage

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.trailscape.app.R
import de.trailscape.app.indoor.render.LocalGarage3DPreviewEnabled
import de.trailscape.app.testing.TestLocales
import de.trailscape.app.ui.ScreenshotApplication
import de.trailscape.app.ui.map.ProvideTestLanguage
import de.trailscape.app.ui.theme.TrailscapeTheme
import de.trailscape.core.garage.RiderAvatar
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = TestLocales.DE, application = ScreenshotApplication::class)
class GarageGodotStudioTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `3D-Studio-Ansicht laesst sich ueber die Garagenkarte oeffnen und wieder schliessen`() {
        val app = RuntimeEnvironment.getApplication()
        compose.setContent {
            TrailscapeTheme {
                ProvideTestLanguage {
                    GarageScreen(avatar = RiderAvatar.DEFAULT, onChange = {}, onBack = {})
                }
            }
        }
        compose.waitForIdle()

        val openStudioLabel = app.getString(R.string.indoor_app_garage_studio_action)
        compose.onNodeWithText(openStudioLabel).assertExists().performClick()
        compose.waitForIdle()

        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_studio_title)).assertExists()
        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_studio_hint)).assertExists()
        compose.onNodeWithContentDescription(app.getString(R.string.indoor_app_garage_studio_cd)).assertExists()
        compose.onNodeWithContentDescription(app.getString(R.string.indoor_app_garage_studio_theme_cd)).assertExists()
        compose.onNodeWithContentDescription(app.getString(R.string.indoor_app_garage_studio_reset_cd)).assertExists()

        compose.onNodeWithText(app.getString(R.string.indoor_app_action_close)).performClick()
        compose.waitForIdle()

        compose.onNodeWithText(openStudioLabel).assertExists()
        compose.onNodeWithText(app.getString(R.string.garage_title)).assertExists()
    }

    @Test
    fun `deaktivierte 3D-Vorschau blendet auch die 3D-Studio-Ansicht aus`() {
        val app = RuntimeEnvironment.getApplication()
        compose.setContent {
            TrailscapeTheme {
                ProvideTestLanguage {
                    CompositionLocalProvider(LocalGarage3DPreviewEnabled provides false) {
                        GarageScreen(avatar = RiderAvatar.DEFAULT, onChange = {}, onBack = {})
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_studio_action)).assertDoesNotExist()
    }
}
