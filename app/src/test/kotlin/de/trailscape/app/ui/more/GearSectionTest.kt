package de.trailscape.app.ui.more

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.trailscape.app.R
import de.trailscape.app.data.GearAndNotesStore
import de.trailscape.app.data.RideMeta
import de.trailscape.app.testing.TestLocales
import de.trailscape.app.ui.ScreenshotApplication
import de.trailscape.app.ui.map.ProvideTestLanguage
import de.trailscape.app.ui.theme.TrailscapeTheme
import de.trailscape.core.BikeGear
import de.trailscape.core.BikeType
import de.trailscape.core.ComponentKind
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "${TestLocales.EN}-w411dp-h1200dp-xxhdpi", application = ScreenshotApplication::class)
class GearSectionTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int): String = compose.activity.getString(id)

    private val bike = BikeGear(
        id = "bike_1",
        name = "Allroad",
        type = BikeType.GRAVEL,
        initialKm = 1200.0,
        isDefaultOutdoor = true,
        components = BikeGear.defaultComponents().filter { it.kind == ComponentKind.CHAIN },
    )

    private fun show(): GearAndNotesStore {
        val store = GearAndNotesStore(compose.activity)
        store.saveBikes(listOf(bike))
        store.saveRideMeta("ride_1", RideMeta(bikeId = bike.id))
        val host = SnackbarHostState()
        compose.setContent {
            ProvideTestLanguage {
                TrailscapeTheme(darkTheme = false) {
                    Surface {
                        Column {
                            GearSectionCard(rides = emptyList(), snackbarHostState = host)
                            SnackbarHost(host)
                        }
                    }
                }
            }
        }
        return store
    }

    @Test
    fun componentNameComesFromKindNotFromStoredName() {
        show()
        compose.onNodeWithText(string(R.string.more_gear_component_chain)).assertExists()
        compose.onNodeWithText("Kette / Chain").assertDoesNotExist()
    }

    @Test
    fun deletedBikeAndResetComponentCanBeRestored() {
        val store = show()
        val undo = string(R.string.more_gear_undo_action)

        compose.onNodeWithContentDescription(string(R.string.more_gear_reset_cd)).performClick()
        assertEquals(1200.0, store.loadBikes().single().components.single().installedAtBikeKm, 0.0)
        compose.onNodeWithText(undo).performClick()
        compose.waitForIdle()
        assertEquals(listOf(bike), store.loadBikes())

        compose.onNodeWithContentDescription("Delete ${bike.name}").performClick()
        assertEquals(emptyList<BikeGear>(), store.loadBikes())
        compose.onNodeWithText(undo).performClick()
        compose.waitForIdle()
        assertEquals(listOf(bike), store.loadBikes())
        assertEquals(mapOf("ride_1" to bike.id), store.allBikeAssignments())
    }
}
