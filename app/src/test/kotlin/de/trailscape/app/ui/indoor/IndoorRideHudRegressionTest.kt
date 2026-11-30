package de.trailscape.app.ui.indoor

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.trailscape.app.R
import de.trailscape.app.indoor.IndoorActiveSegment
import de.trailscape.app.indoor.IndoorSegment
import de.trailscape.app.testing.TestLocales
import de.trailscape.app.ui.ScreenshotApplication
import de.trailscape.app.ui.map.ProvideTestLanguage
import de.trailscape.app.ui.theme.LocalWindowLayoutClass
import de.trailscape.app.ui.theme.TrailscapeTheme
import de.trailscape.app.ui.theme.windowLayoutClassFor
import de.trailscape.core.indoor.GearState
import de.trailscape.core.indoor.IndoorMode
import de.trailscape.core.indoor.IndoorPhase
import de.trailscape.core.indoor.IndoorSessionState
import de.trailscape.core.indoor.IndoorTotals
import de.trailscape.core.indoor.ShifterConnection
import de.trailscape.core.indoor.SurfaceKind
import de.trailscape.core.indoor.TrainerConnection
import de.trailscape.core.indoor.world.CameraMode
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Regressions-Tests fuer das Indoor-Fahr-HUD ([IndoorRideScreen]):
 *  - Rendert absturzfrei im kompakten Querformat (800x411dp) und Hochformat (411x800dp).
 *  - Atmosphaere-Knopf loest Rueckruf aus und aktualisiert Beschreibung ueber DAY, GOLDEN, NIGHT, RAIN, WINTER, DYNAMIC.
 *  - Ton-Knopf loest Rueckruf aus und spiegelt stumm/aktiv in der Inhaltsbeschreibung.
 *  - Eingeklappte Demo-Pille (`Demo · ...`) klappt beim Antippen auf.
 *  - Windschatten-Pille und Segment-Fortschrittsbanner erscheinen nur im aktiven Zustand.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = TestLocales.S25_DE, application = ScreenshotApplication::class)
class IndoorRideHudRegressionTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context: Context get() = compose.activity

    private val profile = IndoorProfileUi(
        lengthM = 12_000.0,
        distM = FloatArray(61) { it * 200f },
        eleM = FloatArray(61) { 560f + 40f * sin(it / 9.0).toFloat() + it * 1.2f },
        isLoop = false,
    )

    private fun sampleSession(
        phase: IndoorPhase = IndoorPhase.RUNNING,
    ) = IndoorSessionState(
        phase = phase,
        mode = IndoorMode.SIM,
        nowMs = 0L,
        elapsedS = 1_472,
        distM = 4_260.0,
        routeDistM = 4_260.0,
        lap = 1,
        speedMps = 7.2,
        powerW = 236,
        cadenceRpm = 88,
        hrBpm = 148,
        gradePct = 4.6,
        surface = SurfaceKind.ASPHALT,
        crr = 0.0055,
        headwindMps = 1.2,
        gear = GearState(index = 14, count = 24, ratio = 2.3),
        ghost = null,
        erg = null,
        totals = IndoorTotals(4_260.0, 96.0, 1_460, 228.0, 234.0, 87.0, 146.0, 332.0),
    )

    private fun sampleUi(
        atmosphere: IndoorAtmosphere = IndoorAtmosphere.DAY,
        soundEnabled: Boolean = true,
        demoPowerW: Int? = null,
        demoCadenceRpm: Int? = null,
        draftSavingsPct: Int = 0,
        draftSavingsW: Int = 0,
        activeSegment: IndoorActiveSegment? = null,
        start: IndoorStartUi? = null,
    ) = IndoorRideUi(
        routeName = "Hausrunde Ammersee",
        session = sampleSession(),
        trainerName = "KICKR CORE 7B2F",
        trainer = TrainerConnection.READY,
        shifter = ShifterConnection.READY,
        shifterBatteryPct = 82,
        render = IndoorRenderUi.Ready,
        camera = CameraMode.CHASE,
        profile = profile,
        notice = null,
        demoPowerW = demoPowerW,
        demoCadenceRpm = demoCadenceRpm,
        ghostLabel = null,
        ergTitle = null,
        attribution = emptyList(),
        start = start,
        draftSavingsPct = draftSavingsPct,
        draftSavingsW = draftSavingsW,
        activeSegment = activeSegment,
        atmosphere = atmosphere,
        soundEnabled = soundEnabled,
    )

    private fun setRideContent(content: @Composable () -> Unit) {
        compose.setContent {
            val config = LocalConfiguration.current
            val layoutClass = windowLayoutClassFor(config.screenWidthDp)
            CompositionLocalProvider(LocalWindowLayoutClass provides layoutClass) {
                TrailscapeTheme {
                    ProvideTestLanguage {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.background,
                        ) {
                            content()
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Composable
    private fun renderScreen(
        ui: IndoorRideUi,
        onCycleAtmosphere: () -> Unit = {},
        onToggleSound: () -> Unit = {},
    ) {
        IndoorRideScreen(
            ui = ui,
            worldSurface = { modifier -> Box(modifier) },
            onShift = {},
            onTogglePause = {},
            onFinish = {},
            onCameraChange = {},
            onDemoPower = {},
            onDemoCadence = {},
            onErgAdjust = {},
            onDismissNotice = {},
            onCycleAtmosphere = onCycleAtmosphere,
            onToggleSound = onToggleSound,
        )
    }

    private fun atmosphereCd(atmosphere: IndoorAtmosphere): String {
        val labelRes = when (atmosphere) {
            IndoorAtmosphere.DAY -> R.string.indoor_app_atmosphere_day
            IndoorAtmosphere.GOLDEN -> R.string.indoor_app_atmosphere_golden
            IndoorAtmosphere.NIGHT -> R.string.indoor_app_atmosphere_night
            IndoorAtmosphere.RAIN -> R.string.indoor_app_atmosphere_rain
            IndoorAtmosphere.WINTER -> R.string.indoor_app_atmosphere_winter
            IndoorAtmosphere.DYNAMIC -> R.string.indoor_app_atmosphere_dynamic
        }
        return context.getString(R.string.indoor_app_hud_atmosphere_cd, context.getString(labelRes))
    }

    @Test
    @Config(qualifiers = "${TestLocales.DE}-w800dp-h411dp-xxhdpi")
    fun compactLandscapeRendersHudWithoutCrashing() {
        setRideContent {
            renderScreen(ui = sampleUi(demoPowerW = 180, demoCadenceRpm = 85))
        }

        compose.onNodeWithContentDescription("Leistung: 236 W").assertExists()
        compose.onNodeWithContentDescription("Gang 14 / 24").assertExists()
        compose.onAllNodesWithContentDescription(context.getString(R.string.indoor_app_ride_pause_action))
            .onFirst()
            .assertExists()
        compose.onNodeWithContentDescription(atmosphereCd(IndoorAtmosphere.DAY)).assertIsDisplayed()
        compose.onNodeWithContentDescription(context.getString(R.string.indoor_app_hud_sound_on_cd))
            .assertIsDisplayed()
        compose.onNodeWithText("Demo · 180 W · 85 rpm").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "${TestLocales.DE}-w411dp-h800dp-xxhdpi")
    fun portraitRendersHudWithoutCrashing() {
        setRideContent {
            renderScreen(ui = sampleUi(demoPowerW = 180, demoCadenceRpm = 85))
        }

        compose.onNodeWithContentDescription("Leistung: 236 W").assertExists()
        compose.onNodeWithContentDescription("Gang 14 / 24").assertExists()
        compose.onAllNodesWithContentDescription(context.getString(R.string.indoor_app_ride_pause_action))
            .onFirst()
            .assertExists()
        compose.onNodeWithContentDescription(atmosphereCd(IndoorAtmosphere.DAY)).assertIsDisplayed()
        compose.onNodeWithContentDescription(context.getString(R.string.indoor_app_hud_sound_on_cd))
            .assertIsDisplayed()
        compose.onNodeWithText("Demo · 180 W · 85 rpm").assertIsDisplayed()
    }

    @Test
    fun atmosphereToggleFiresCallbackAndUpdatesLabelAcrossAllPresets() {
        var atmosphere by mutableStateOf(IndoorAtmosphere.DAY)
        var cycleCalls = 0
        setRideContent {
            renderScreen(
                ui = sampleUi(atmosphere = atmosphere),
                onCycleAtmosphere = {
                    cycleCalls++
                    val entries = IndoorAtmosphere.entries
                    atmosphere = entries[(atmosphere.ordinal + 1) % entries.size]
                },
            )
        }

        val order = listOf(
            IndoorAtmosphere.DAY,
            IndoorAtmosphere.GOLDEN,
            IndoorAtmosphere.NIGHT,
            IndoorAtmosphere.RAIN,
            IndoorAtmosphere.WINTER,
            IndoorAtmosphere.DYNAMIC,
        )
        order.forEachIndexed { index, expectedCurrent ->
            val next = order[(index + 1) % order.size]
            val currentCd = atmosphereCd(expectedCurrent)
            compose.onNodeWithContentDescription(currentCd).assertExists().performClick()
            compose.waitForIdle()
            assertEquals(index + 1, cycleCalls)
            compose.onNodeWithContentDescription(atmosphereCd(next)).assertExists()
            compose.onNodeWithContentDescription(currentCd).assertDoesNotExist()
        }
    }

    @Test
    fun soundToggleFiresCallbackAndReflectsMutedStateInContentDescription() {
        var soundEnabled by mutableStateOf(true)
        var toggleCalls = 0
        setRideContent {
            renderScreen(
                ui = sampleUi(soundEnabled = soundEnabled),
                onToggleSound = {
                    toggleCalls++
                    soundEnabled = !soundEnabled
                },
            )
        }

        val soundOnCd = context.getString(R.string.indoor_app_hud_sound_on_cd)
        val soundOffCd = context.getString(R.string.indoor_app_hud_sound_off_cd)

        compose.onNodeWithContentDescription(soundOnCd).assertExists().performClick()
        compose.waitForIdle()
        assertEquals(1, toggleCalls)
        compose.onNodeWithContentDescription(soundOffCd).assertExists()
        compose.onNodeWithContentDescription(soundOnCd).assertDoesNotExist()

        compose.onNodeWithContentDescription(soundOffCd).performClick()
        compose.waitForIdle()
        assertEquals(2, toggleCalls)
        compose.onNodeWithContentDescription(soundOnCd).assertExists()
        compose.onNodeWithContentDescription(soundOffCd).assertDoesNotExist()
    }

    @Test
    fun collapsedDemoPillExpandsOnTap() {
        setRideContent {
            renderScreen(ui = sampleUi(demoPowerW = 180, demoCadenceRpm = 85))
        }

        val pillSummary = "Demo · 180 W · 85 rpm"
        val powerLabel = context.getString(R.string.indoor_app_demo_power, 180)
        val powerCd = context.getString(R.string.indoor_app_demo_power_cd)
        val cadenceLabel = context.getString(R.string.indoor_app_demo_cadence, 85)
        val cadenceCd = context.getString(R.string.indoor_app_demo_cadence_cd)

        compose.onNodeWithText(pillSummary).assertIsDisplayed()
        compose.onNodeWithText(powerLabel).assertDoesNotExist()
        compose.onNodeWithContentDescription(powerCd).assertDoesNotExist()

        compose.onNodeWithText(pillSummary).performClick()
        compose.waitForIdle()

        compose.onNodeWithText(powerLabel).assertIsDisplayed()
        compose.onNodeWithContentDescription(powerCd).assertExists()
        compose.onNodeWithText(cadenceLabel).assertIsDisplayed()
        compose.onNodeWithContentDescription(cadenceCd).assertExists()
    }

    @Test
    fun draftingPillShownOnlyAtFiveWattsOrMore() {
        var draftWatts by mutableStateOf(4)
        setRideContent {
            renderScreen(ui = sampleUi(draftSavingsW = draftWatts))
        }

        val lowText = context.getString(R.string.indoor_app_draft_watts_pill, 4)
        val shownText = context.getString(R.string.indoor_app_draft_watts_pill, 24)
        compose.onNodeWithText(lowText).assertDoesNotExist()
        compose.onNodeWithText(shownText).assertDoesNotExist()

        draftWatts = 24
        compose.waitForIdle()
        compose.onNodeWithText(shownText).assertIsDisplayed()
    }

    @Test
    fun segmentBannerShownWhenActiveWithoutStartPicker() {
        val climb = IndoorSegment(
            id = "climb_1_1000_1500",
            name = "Climb 1",
            startM = 1_000.0,
            endM = 1_500.0,
            avgGradePct = 4.8,
            gainM = 24.0,
            isClimb = true,
        )
        val active = IndoorActiveSegment(
            segment = climb,
            name = climb.name,
            isClimb = true,
            avgGradePct = 4.8,
            totalM = 500.0,
            remainingM = 180.0,
            elapsedSec = 42,
            progress = 0.64f,
        )
        var segmentState by mutableStateOf<IndoorActiveSegment?>(null)
        var startState by mutableStateOf<IndoorStartUi?>(null)
        setRideContent {
            renderScreen(ui = sampleUi(activeSegment = segmentState, start = startState))
        }

        val expectedBanner = context.getString(R.string.indoor_app_segment_climb_banner, "180 m", "4,8", "0:42")
        compose.onNodeWithText(expectedBanner).assertDoesNotExist()

        segmentState = active
        compose.waitForIdle()
        compose.onNodeWithText(expectedBanner).assertIsDisplayed()

        startState = IndoorStartUi(selectedM = 1_320.0, maxM = 11_700.0, resumeM = null, held = false)
        compose.waitForIdle()
        compose.onNodeWithText(expectedBanner).assertDoesNotExist()
    }
}
