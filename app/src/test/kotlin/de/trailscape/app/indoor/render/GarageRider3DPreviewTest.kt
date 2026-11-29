package de.trailscape.app.indoor.render

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import de.trailscape.app.R
import de.trailscape.app.testing.TestLocales
import de.trailscape.app.ui.ScreenshotApplication
import de.trailscape.app.ui.indoor.garage.GarageScreen
import de.trailscape.app.ui.map.ProvideTestLanguage
import de.trailscape.app.ui.theme.TrailscapeTheme
import de.trailscape.core.garage.GaragePalettes
import de.trailscape.core.garage.JerseyPattern
import de.trailscape.core.garage.RiderAvatar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Prueft das Studio-Platzhalter-Verhalten von [GarageRider3DPreview] und
 * [GarageScreen] unter Robolectric (ohne native 3D-Bibliothek / [MainActivity])
 * sowie bei explizit abgeschalteter 3D-Vorschau.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = TestLocales.DE, application = ScreenshotApplication::class)
class GarageRider3DPreviewTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val customAvatar = RiderAvatar(
        jersey = GaragePalettes.BLUE.srgb,
        jerseyAccent = GaragePalettes.YELLOW.srgb,
        pattern = JerseyPattern.SPLIT,
        helmet = GaragePalettes.RED.srgb,
        frame = GaragePalettes.GREEN.srgb,
    )

    @Test
    fun `deaktivierte 3D-Vorschau rendert Studio-Platzhalter und meldet Fallback`() {
        val app = RuntimeEnvironment.getApplication()
        val fallbackStates = mutableListOf<Boolean>()
        val cd = "Garagen-Vorschau Test"
        compose.setContent {
            TrailscapeTheme {
                ProvideTestLanguage {
                    CompositionLocalProvider(LocalGarage3DPreviewEnabled provides false) {
                        GarageRider3DPreview(
                            avatar = customAvatar,
                            safeMode = false,
                            darkTheme = false,
                            description = cd,
                            modifier = Modifier.fillMaxWidth().height(240.dp),
                            onFallbackChanged = { fallbackStates += it },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        assertEquals(listOf(true), fallbackStates)
        compose.onNodeWithContentDescription(cd).assertExists()
        compose.onNodeWithText(app.getString(R.string.garage_preview_fallback_hint)).assertExists()
    }

    @Test
    fun `ohne native Filament-Bibliothek faellt die Vorschau sauber auf den Studio-Platzhalter zurueck`() {
        val app = RuntimeEnvironment.getApplication()
        var fallback = false
        val cd = "Garagen-Vorschau ohne Grafik"
        compose.setContent {
            TrailscapeTheme(darkTheme = true) {
                ProvideTestLanguage {
                    GarageRider3DPreview(
                        avatar = customAvatar,
                        safeMode = false,
                        darkTheme = true,
                        description = cd,
                        modifier = Modifier.fillMaxWidth().height(240.dp),
                        onFallbackChanged = { fallback = it },
                    )
                }
            }
        }
        compose.waitForIdle()
        assertTrue("ohne native Bibliothek muss der Fallback aktiv sein", fallback)
        compose.onAllNodesWithContentDescription(cd).assertCountEquals(1)
        compose.onNodeWithText(app.getString(R.string.garage_preview_fallback_hint)).assertExists()
    }

    @Test
    fun `GarageScreen zeigt bei deaktivierter 3D-Vorschau den Studio-Platzhalter samt Hinweis`() {
        val app = RuntimeEnvironment.getApplication()
        compose.setContent {
            TrailscapeTheme {
                ProvideTestLanguage {
                    CompositionLocalProvider(LocalGarage3DPreviewEnabled provides false) {
                        GarageScreen(avatar = customAvatar, onChange = {}, onBack = {})
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription(app.getString(R.string.garage_preview_cd)).assertExists()
        compose.onNodeWithText(app.getString(R.string.garage_preview_fallback_hint)).assertExists()
        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_studio_action)).assertDoesNotExist()
    }

    @Test
    fun `GarageScreen zeigt ohne MainActivity den 3D-Ladeplatzhalter mit Studio-Knopf`() {
        val app = RuntimeEnvironment.getApplication()
        compose.setContent {
            TrailscapeTheme {
                ProvideTestLanguage {
                    GarageScreen(avatar = customAvatar, onChange = {}, onBack = {})
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription(app.getString(R.string.garage_preview_cd)).assertExists()
        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_studio_loading)).assertExists()
        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_studio_action)).assertExists()
    }
}
