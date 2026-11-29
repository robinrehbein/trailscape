package de.trailscape.app.indoor.godot

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import de.trailscape.app.R
import de.trailscape.app.testing.TestLocales
import de.trailscape.app.ui.ScreenshotApplication
import de.trailscape.app.ui.theme.CockpitTheme
import de.trailscape.core.indoor.world.RenderDeviceInfo
import de.trailscape.core.indoor.world.RenderFailure
import de.trailscape.core.indoor.world.RenderStats
import de.trailscape.core.indoor.world.WorldRendererListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Robolectric- und Compose-Tests fuer [GodotWorldRenderer] und [GodotWorldSurface]:
 *  - Reaktiver `engineReady`/`worldReady`-Zustand ueber [GodotWorldBridge].
 *  - Weiterleitung aller [WorldRendererListener]-Ereignisse.
 *  - Sanftes Ausblenden des Lade-Hintergrunds bei Welt-Bereitschaft, Fehler und Timeout.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = TestLocales.S25_DE, application = ScreenshotApplication::class)
class GodotWorldSurfaceTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var activeRenderer: GodotWorldRenderer? = null

    @After
    fun tearDown() {
        activeRenderer?.destroy()
        activeRenderer = null
        GodotWorldBridge.clear()
    }

    private fun createRenderer(): GodotWorldRenderer =
        GodotWorldRenderer(compose.activity).also { activeRenderer = it }

    private fun drainMain() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    @Test
    fun rendererExposesReadyStateAndForwardsListenerCallbacks() {
        val renderer = createRenderer()
        assertFalse(renderer.engineReady)
        assertFalse(renderer.worldReady)
        assertNull(renderer.failure)

        var readyInfo: RenderDeviceInfo? = null
        var failedKind: RenderFailure? = null
        renderer.setListener(
            object : WorldRendererListener {
                override fun onReady(info: RenderDeviceInfo) {
                    readyInfo = info
                }

                override fun onLoading(loadedTiles: Int, neededTiles: Int) = Unit

                override fun onTileFailed(tileId: String, detail: String) = Unit

                override fun onFailure(failure: RenderFailure, detail: String) {
                    failedKind = failure
                }

                override fun onStats(stats: RenderStats) = Unit
            },
        )

        compose.runOnUiThread { GodotWorldBridge.onWorldReady() }
        drainMain()

        assertTrue(renderer.engineReady)
        assertTrue(renderer.worldReady)
        assertNotNull(readyInfo)

        renderer.loadTestScene()
        assertFalse(renderer.worldReady)

        compose.runOnUiThread { GodotWorldBridge.onWorldReady() }
        drainMain()
        assertTrue(renderer.worldReady)

        renderer.unloadWorld()
        assertFalse(renderer.worldReady)
        assertTrue(renderer.engineReady)

        compose.runOnUiThread { GodotWorldBridge.onFailure("BAD_WORLD", "manifest fehlt") }
        drainMain()
        assertEquals(RenderFailure.BAD_WORLD, renderer.failure)
        assertEquals(RenderFailure.BAD_WORLD, failedKind)
    }

    @Test
    fun loadingBackdropIsVisibleUntilWorldReady() {
        val renderer = createRenderer()
        compose.setContent {
            CockpitTheme {
                GodotWorldSurface(renderer = renderer)
            }
        }
        compose.waitForIdle()

        val label = compose.activity.getString(R.string.indoor_app_godot_loading)
        compose.onNodeWithTag(GODOT_LOADING_BACKDROP_TAG).assertIsDisplayed()
        compose.onNodeWithText(label).assertIsDisplayed()

        compose.runOnUiThread { GodotWorldBridge.onWorldReady() }
        drainMain()
        compose.mainClock.advanceTimeBy(600L)
        compose.waitForIdle()

        compose.onNodeWithTag(GODOT_LOADING_BACKDROP_TAG).assertDoesNotExist()
    }

    @Test
    fun loadingBackdropDismissesAfterSafetyTimeout() {
        val renderer = createRenderer()
        compose.setContent {
            CockpitTheme {
                GodotWorldSurface(renderer = renderer)
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag(GODOT_LOADING_BACKDROP_TAG).assertIsDisplayed()

        compose.mainClock.advanceTimeBy(GODOT_WORLD_READY_TIMEOUT_MS + 200L)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(600L)
        compose.waitForIdle()

        compose.onNodeWithTag(GODOT_LOADING_BACKDROP_TAG).assertDoesNotExist()
    }
}
