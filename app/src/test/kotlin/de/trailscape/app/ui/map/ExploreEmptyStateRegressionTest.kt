package de.trailscape.app.ui.map

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import de.trailscape.app.R
import de.trailscape.app.testing.TestLocales
import de.trailscape.app.ui.ScreenshotApplication
import de.trailscape.app.ui.theme.LocalWindowLayoutClass
import de.trailscape.app.ui.theme.TrailscapeTheme
import de.trailscape.app.ui.theme.windowLayoutClassFor
import de.trailscape.core.RideStats
import de.trailscape.core.RideSummary
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Regressions-Tests fuer den Leerzustand im Erkunden-Blatt ([ExploreSheet]):
 *  - Zeigt den Leerzustand, wenn `savedRoutes` und `searchHistory` leer sind und kein Suchfehler vorliegt.
 *  - Verbirgt den Leerzustand, sobald eine gespeicherte Route, ein Suchverlaufseintrag oder ein Suchfehler angezeigt wird.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = TestLocales.S25_DE, application = ScreenshotApplication::class)
class ExploreEmptyStateRegressionTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context: Context get() = compose.activity

    private fun sampleSavedRoute(
        id: String = "route-1",
        name: String = "Alb-Runde",
    ) = RideSummary(
        id = id,
        name = name,
        createdAt = 1_700_000_000_000L,
        updatedAt = 1_700_000_000_000L,
        stats = RideStats(
            distanceKm = 32.5,
            ascentM = 420.0,
            descentM = 420.0,
            durationS = 5_400,
        ),
        planned = true,
        pointCount = 120,
    )

    private fun setExploreContent(
        savedRoutes: List<RideSummary> = emptyList(),
        searchHistory: List<Place> = emptyList(),
        searching: Boolean = false,
        searchError: String? = null,
        expanded: Boolean = true,
    ) {
        compose.setContent {
            val layoutClass = windowLayoutClassFor(LocalConfiguration.current.screenWidthDp)
            CompositionLocalProvider(
                LocalMapRenderingAvailable provides false,
                LocalWindowLayoutClass provides layoutClass,
            ) {
                TrailscapeTheme {
                    ProvideTestLanguage {
                        Surface(Modifier.fillMaxSize()) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.BottomCenter,
                            ) {
                                ExploreSheet(
                                    searchMaxHeight = 220.dp,
                                    searchQuery = "",
                                    onSearchQueryChange = {},
                                    onSubmitSearch = {},
                                    searching = searching,
                                    onSearchingChange = {},
                                    onEndSearch = {},
                                    searchBusy = false,
                                    searchError = searchError,
                                    searchResults = emptyList(),
                                    searchHistory = searchHistory,
                                    onSelectPlace = {},
                                    onPlanRoute = {},
                                    onRoundTripHere = {},
                                    onOpenSettings = {},
                                    expanded = expanded,
                                    onExpandedChange = {},
                                    savedRoutes = savedRoutes,
                                    onSelectRoute = {},
                                    expandedHeight = 520.dp,
                                    bottomInset = 0.dp,
                                    loadRide = { null },
                                )
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun showsEmptyStateWhenSavedRoutesAndSearchHistoryEmptyAndNoError() {
        setExploreContent(
            savedRoutes = emptyList(),
            searchHistory = emptyList(),
            searching = false,
            searchError = null,
        )

        compose.onNodeWithText(context.getString(R.string.map_explore_empty_title))
            .assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.map_explore_empty_body))
            .assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.map_explore_empty_hint))
            .assertIsDisplayed()
    }

    @Test
    fun hidesEmptyStateWhenSavedRouteIsPresent() {
        setExploreContent(
            savedRoutes = listOf(sampleSavedRoute(name = "Alb-Runde")),
            searchHistory = emptyList(),
            searching = false,
            searchError = null,
        )

        compose.onNodeWithText(context.getString(R.string.map_explore_empty_title))
            .assertDoesNotExist()
        compose.onNodeWithText("Alb-Runde").assertIsDisplayed()
    }

    @Test
    fun hidesEmptyStateWhenSearchHistoryItemIsPresent() {
        setExploreContent(
            savedRoutes = emptyList(),
            searchHistory = listOf(Place("Tübingen, Baden-Württemberg", 48.52, 9.05)),
            searching = false,
            searchError = null,
        )

        compose.onNodeWithText(context.getString(R.string.map_explore_empty_title))
            .assertDoesNotExist()
        compose.onNodeWithText("Tübingen").assertIsDisplayed()
    }

    @Test
    fun hidesEmptyStateWhenSearchErrorIsDisplayed() {
        val errorMessage = "Ortssuche fehlgeschlagen"
        setExploreContent(
            savedRoutes = emptyList(),
            searchHistory = emptyList(),
            searching = true,
            searchError = errorMessage,
        )

        compose.onNodeWithText(context.getString(R.string.map_explore_empty_title))
            .assertDoesNotExist()
        compose.onNodeWithText(errorMessage).assertIsDisplayed()
    }
}
