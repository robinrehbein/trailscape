package de.trailscape.app.ui.indoor.garage

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.unit.IntSize
import de.trailscape.app.R
import de.trailscape.app.indoor.godot.GarageGodotStageHost
import de.trailscape.app.indoor.godot.GodotWorldBridge
import de.trailscape.app.indoor.godot.computeGarageCameraOffset
import de.trailscape.app.indoor.render.LocalGarage3DPreviewEnabled
import de.trailscape.app.testing.TestLocales
import de.trailscape.app.ui.ScreenshotApplication
import de.trailscape.app.ui.map.ProvideTestLanguage
import de.trailscape.app.ui.theme.LocalWindowLayoutClass
import de.trailscape.app.ui.theme.TrailscapeTheme
import de.trailscape.app.ui.theme.WindowLayoutClass
import de.trailscape.core.garage.BikeAccessory
import de.trailscape.core.garage.GarageCatalog
import de.trailscape.core.garage.RiderAvatar
import de.trailscape.core.garage.WheelStyle
import de.trailscape.core.i18n.AppLanguage
import de.trailscape.core.i18n.formatDecimal
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
                    GarageScreen(avatar = RiderAvatar.DEFAULT, onChange = {}, onBack = {})
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithContentDescription(app.getString(R.string.garage_preview_cd)).assertExists()
        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_studio_loading)).assertExists()
        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_studio_action)).assertExists()
    }

    @Test
    fun `live customizer dock wechselt tabs, waehlt Bianchi Impulso Pro Terra Camo und zubehoer mit Godot-Sync`() {
        val app = RuntimeEnvironment.getApplication()
        GodotWorldBridge.clear()
        val changes = mutableListOf<RiderAvatar>()
        var latestAvatar = RiderAvatar.DEFAULT

        compose.setContent {
            TrailscapeTheme {
                ProvideTestLanguage {
                    var current by remember { mutableStateOf(RiderAvatar.DEFAULT) }
                    GarageScreen(
                        avatar = current,
                        onChange = {
                            current = it
                            latestAvatar = it
                            changes += it
                        },
                        onBack = {},
                    )
                }
            }
        }
        compose.waitForIdle()

        // Specs-Leiste auf GarageScreen pruefen
        compose.onAllNodesWithText(app.getString(R.string.indoor_app_garage_specs_aero)).onFirst().assertExists()
        compose.onAllNodesWithText(app.getString(R.string.indoor_app_garage_specs_weight)).onFirst().assertExists()
        compose.onAllNodesWithText(app.getString(R.string.indoor_app_garage_specs_gravel)).onFirst().assertExists()
        compose.onNodeWithText(
            app.getString(R.string.indoor_app_garage_specs_weight_kg, formatDecimal(7.8, 1, AppLanguage.DE)),
        ).assertExists()

        // 3D-Studio oeffnen
        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_studio_action)).performClick()
        compose.waitForIdle()

        // Alle 5 Kategorien sichtbar
        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_studio_tab_bikes)).assertExists()
        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_studio_tab_helmets)).assertExists()
        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_studio_tab_kits)).assertExists()
        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_studio_tab_wheels)).assertExists()
        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_studio_tab_gear)).assertExists()

        // Bianchi Impulso Pro · Terra Camo im Dock auswaehlen
        compose.onNodeWithText("Bianchi Impulso Pro").performClick()
        compose.waitForIdle()

        assertEquals(GarageCatalog.BIANCHI_IMPULSO_PRO_ID, latestAvatar.bikeModelId)
        assertEquals(WheelStyle.GRAVEL_TANWALL, latestAvatar.wheelStyle)
        assertTrue(changes.isNotEmpty())
        compose.onNodeWithText("Bianchi Impulso Pro · Terra Camo").assertExists()
        compose.onNodeWithText(
            app.getString(R.string.indoor_app_garage_specs_weight_kg, formatDecimal(8.1, 1, AppLanguage.DE)),
        ).assertExists()

        val bikeCmd = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("AVATAR", bikeCmd["type"]?.jsonPrimitive?.content)
        assertEquals(GarageCatalog.BIANCHI_IMPULSO_PRO_ID, bikeCmd["bikeModelId"]?.jsonPrimitive?.content)

        // Auf Tab "Zubehoer" wechseln und Rahmentasche umschalten
        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_studio_tab_gear)).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_acc_frame_bag)).performClick()
        compose.waitForIdle()

        assertTrue(BikeAccessory.FRAME_BAG in latestAvatar.accessories)
        val expectedAfterBagWeight = GarageCatalog.effectiveSpecs(latestAvatar).weightKg
        compose.onNodeWithText(
            app.getString(
                R.string.indoor_app_garage_specs_weight_kg,
                formatDecimal(expectedAfterBagWeight, 1, AppLanguage.DE),
            ),
        ).assertExists()

        val accCmd = Json.parseToJsonElement(GodotWorldBridge.pollCommandJson()).jsonObject
        assertEquals("AVATAR", accCmd["type"]?.jsonPrimitive?.content)
        assertEquals(
            listOf(BikeAccessory.FRAME_BAG.id),
            accCmd["accessories"]!!.jsonArray.map { it.jsonPrimitive.content },
        )

        // Auf Tab "Helme" wechseln und Fox Speedframe Pro waehlen
        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_studio_tab_helmets)).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNode(hasScrollToNodeAction()).performScrollToKey("fox_speedframe_pro")
        compose.onNodeWithText("Fox Speedframe Pro").performClick()
        compose.waitForIdle()
        assertEquals("fox_speedframe_pro", latestAvatar.helmetModelId)

        // Auf Tab "Kits" wechseln und Terra Camo Kit waehlen
        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_studio_tab_kits)).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNode(hasScrollToNodeAction()).performScrollToKey("gravel_terra_camo")
        compose.onNodeWithText("Bianchi Gravel Terra Camo").performClick()
        compose.waitForIdle()
        assertEquals("gravel_terra_camo", latestAvatar.jerseyModelId)

        // Auf Tab "Laufräder" wechseln und Aero Carbon 60 mm waehlen
        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_studio_tab_wheels)).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNode(hasScrollToNodeAction()).performScrollToKey(WheelStyle.AERO_CARBON_60.name)
        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_wheel_aero_carbon_60)).performClick()
        compose.waitForIdle()
        assertEquals(WheelStyle.AERO_CARBON_60, latestAvatar.wheelStyle)
    }

    @Test
    fun `live customizer dock laesst sich ein- und ausklappen und meldet onAvatarChange`() {
        val app = RuntimeEnvironment.getApplication()
        val recorded = mutableListOf<RiderAvatar>()

        compose.setContent {
            TrailscapeTheme {
                ProvideTestLanguage {
                    GarageGodotStageHost(
                        avatar = RiderAvatar.DEFAULT,
                        darkTheme = true,
                        onClose = {},
                        onAvatarChange = { recorded += it },
                    )
                }
            }
        }
        compose.waitForIdle()

        val bikesTab = app.getString(R.string.indoor_app_garage_studio_tab_bikes)
        val collapseCd = app.getString(R.string.indoor_app_garage_studio_collapse_cd)
        val expandCd = app.getString(R.string.indoor_app_garage_studio_expand_cd)

        compose.onNodeWithText(bikesTab).assertExists()
        compose.onNodeWithText("Bianchi Impulso Pro").assertExists()

        // Einklappen: Tabs und Karten verschwinden, Kopfzeile mit Gewicht bleibt sichtbar
        compose.onNodeWithContentDescription(collapseCd).performClick()
        compose.waitForIdle()

        compose.onNodeWithText(bikesTab).assertDoesNotExist()
        compose.onNodeWithText("Bianchi Impulso Pro").assertDoesNotExist()
        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_studio_default_bike)).assertExists()
        compose.onNodeWithText(
            app.getString(R.string.indoor_app_garage_specs_weight_kg, formatDecimal(7.8, 1, AppLanguage.DE)),
        ).assertExists()

        // Ausklappen: Tabs und Raeder sind wieder da
        compose.onNodeWithContentDescription(expandCd).performClick()
        compose.waitForIdle()

        compose.onNodeWithText(bikesTab).assertExists()
        compose.onNodeWithText("Bianchi Impulso Pro").performClick()
        compose.waitForIdle()
        assertEquals(1, recorded.size)
        assertEquals(GarageCatalog.BIANCHI_IMPULSO_PRO_ID, recorded.single().bikeModelId)
    }

    @Test
    fun `inline garage viewport und kamera-versatz passen fuer zwei-spalten- und kompakt-layout`() {
        val (leftOx, leftOy) = computeGarageCameraOffset(
            rootSize = IntSize(1280, 800),
            stageBoundsInRoot = Rect(0f, 120f, 588f, 680f),
        )
        assertTrue(leftOx < -0.2f && leftOx >= -0.45f)
        assertTrue(leftOy in -0.1f..0.1f)

        val (topOx, topOy) = computeGarageCameraOffset(
            rootSize = IntSize(411, 891),
            stageBoundsInRoot = Rect(0f, 120f, 411f, 390f),
        )
        assertEquals(0f, topOx, 1e-4f)
        assertTrue(topOy > 0.2f && topOy <= 0.45f)

        val (fullOx, fullOy) = computeGarageCameraOffset(
            rootSize = IntSize(1280, 800),
            stageBoundsInRoot = Rect(0f, 0f, 1280f, 800f),
        )
        assertEquals(0f, fullOx, 1e-4f)
        assertEquals(0f, fullOy, 1e-4f)

        val app = RuntimeEnvironment.getApplication()
        compose.setContent {
            TrailscapeTheme {
                ProvideTestLanguage {
                    CompositionLocalProvider(LocalWindowLayoutClass provides WindowLayoutClass.Expanded) {
                        GarageScreen(avatar = RiderAvatar.DEFAULT, onChange = {}, onBack = {})
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithContentDescription(app.getString(R.string.garage_preview_cd)).assertExists()
        compose.onNodeWithContentDescription(app.getString(R.string.indoor_app_garage_studio_theme_cd))
            .assertExists()
            .performClick()
        compose.waitForIdle()
        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_studio_action))
            .assertExists()
            .performClick()
        compose.waitForIdle()
        compose.onNodeWithText(app.getString(R.string.indoor_app_garage_studio_title)).assertExists()
    }
}
