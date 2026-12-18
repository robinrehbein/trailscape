package de.trailscape.app.ui.indoor

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import de.trailscape.app.data.GameMetaStore
import de.trailscape.app.data.PrefsKeyValueStore
import de.trailscape.app.data.RideStorage
import de.trailscape.app.data.trailscapePrefs
import de.trailscape.app.indoor.IndoorActiveSegment
import de.trailscape.app.indoor.IndoorGameAudio
import de.trailscape.app.indoor.IndoorSegment
import de.trailscape.app.indoor.ProgressionStore
import de.trailscape.app.indoor.testing.FakeClock
import de.trailscape.app.indoor.testing.FakeIndoorParts
import de.trailscape.app.indoor.world.WorldLibrary
import de.trailscape.app.testing.MemoryKeyValueStore
import de.trailscape.app.testing.TestLocales
import de.trailscape.app.ui.ScreenshotApplication
import de.trailscape.app.ui.components.DailyQuestsAndShopDialog
import de.trailscape.app.ui.map.ProvideTestLanguage
import de.trailscape.app.ui.theme.LocalWindowLayoutClass
import de.trailscape.app.ui.theme.TrailscapeTheme
import de.trailscape.app.ui.theme.windowLayoutClassFor
import de.trailscape.core.RideLootSummary
import de.trailscape.core.RideStats
import de.trailscape.core.RideSummary
import de.trailscape.core.TrainingProfile
import de.trailscape.core.garage.JerseyPattern
import de.trailscape.core.garage.RiderAvatarStore
import de.trailscape.core.i18n.AppLanguage
import de.trailscape.core.i18n.CoreTextsDe
import de.trailscape.core.indoor.ActiveMiniChallenge
import de.trailscape.core.indoor.AmbientChaseTarget
import de.trailscape.core.indoor.GearState
import de.trailscape.core.indoor.GhostState
import de.trailscape.core.indoor.IndoorMode
import de.trailscape.core.indoor.IndoorPhase
import de.trailscape.core.indoor.IndoorSessionState
import de.trailscape.core.indoor.IndoorTotals
import de.trailscape.core.indoor.MiniChallengeKind
import de.trailscape.core.indoor.NearbyRiderInfo
import de.trailscape.core.indoor.PowerUpKind
import de.trailscape.core.indoor.PowerUpState
import de.trailscape.core.indoor.RideProgressionState
import de.trailscape.core.indoor.RiderProgression
import de.trailscape.core.indoor.ShifterConnection
import de.trailscape.core.indoor.SurfaceKind
import de.trailscape.core.indoor.TrainerConnection
import de.trailscape.core.indoor.world.CameraMode
import de.trailscape.core.indoor.world.GeoSourceKind
import de.trailscape.core.indoor.world.WorldAttribution
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.math.sin
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Verifiziert das komplette Zwift-artige Gamification-Erlebnis durch UI, Dialoge,
 * Audio-Synchronisation und persistente Fortschritts-Speicherung.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = TestLocales.S25_DE, application = ScreenshotApplication::class)
class ZwiftGamificationFlowTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val tmp: File = createTempDirectory("zwift-gamification-flow").toFile()
    private val clock = FakeClock()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val viewModels = mutableListOf<IndoorViewModel>()

    @Before
    fun resetAudio() {
        IndoorGameAudio.enabled = true
    }

    @After
    fun cleanup() {
        viewModels.forEach { it.release() }
        scope.cancel()
        tmp.deleteRecursively()
        IndoorGameAudio.enabled = true
    }

    private fun setUi(
        screenshotName: String? = null,
        content: @Composable () -> Unit,
    ) {
        compose.setContent {
            val widthDp = LocalConfiguration.current.screenWidthDp
            TrailscapeTheme {
                ProvideTestLanguage {
                    CompositionLocalProvider(LocalWindowLayoutClass provides windowLayoutClassFor(widthDp)) {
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
        if (screenshotName != null && System.getProperty("trailscape.screenshots") == "true") {
            captureScreenRoboImage("build/outputs/roborazzi/$screenshotName.png")
        }
    }

    @Composable
    private fun WorldPlaceholder(modifier: Modifier = Modifier) {
        Canvas(modifier = modifier) {
            val horizon = size.height * 0.48f
            drawRect(
                Brush.verticalGradient(
                    0f to Color(0xFF1D4ED8),
                    0.55f to Color(0xFF60A5FA),
                    1f to Color(0xFFDBEAFE),
                    startY = 0f,
                    endY = horizon,
                ),
                size = Size(size.width, horizon),
            )
            drawRect(
                Brush.verticalGradient(
                    0f to Color(0xFF4D7C0F),
                    1f to Color(0xFF1E3A1E),
                    startY = horizon,
                    endY = size.height,
                ),
                topLeft = Offset(0f, horizon),
                size = Size(size.width, size.height - horizon),
            )
        }
    }

    private fun richGamifiedRideUi(): IndoorRideUi {
        val profile = IndoorProfileUi(
            lengthM = 14_000.0,
            distM = FloatArray(71) { it * 200f },
            eleM = FloatArray(71) { 540f + 55f * sin(it / 8.0).toFloat() + it * 1.4f },
            isLoop = false,
        )
        val session = IndoorSessionState(
            phase = IndoorPhase.RUNNING,
            mode = IndoorMode.SIM,
            nowMs = 0L,
            elapsedS = 1_620,
            distM = 8_640.0,
            routeDistM = 8_640.0,
            lap = 1,
            speedMps = 9.4,
            powerW = 286,
            cadenceRpm = 94,
            hrBpm = 161,
            gradePct = 5.2,
            surface = SurfaceKind.ASPHALT,
            crr = 0.005,
            headwindMps = 0.5,
            gear = GearState(index = 16, count = 24, ratio = 2.55),
            ghost = GhostState(distM = 8_710.0, speedMps = 9.1, gapM = 70.0, gapS = 7.8),
            erg = null,
            totals = IndoorTotals(8_640.0, 148.0, 1_605, 242.0, 258.0, 91.0, 152.0, 412.0),
        )
        val segment = IndoorSegment(
            id = "seg_kom_ammersee",
            name = "Andechser Rampe",
            startM = 8_200.0,
            endM = 9_100.0,
            avgGradePct = 5.8,
            gainM = 52.0,
            isClimb = true,
        )
        return IndoorRideUi(
            routeName = "Hausrunde Ammersee",
            session = session,
            trainerName = "KICKR CORE 7B2F",
            trainer = TrainerConnection.READY,
            shifter = ShifterConnection.READY,
            shifterBatteryPct = 88,
            render = IndoorRenderUi.Ready,
            camera = CameraMode.CHASE,
            profile = profile,
            notice = null,
            demoPowerW = null,
            demoCadenceRpm = null,
            ghostLabel = "Fahrt vom 09.10.",
            ergTitle = null,
            attribution = listOf(
                WorldAttribution(GeoSourceKind.VECTOR, "OpenStreetMap", "ODbL", "https://example.org"),
            ),
            draftSavingsPct = 18,
            draftSavingsW = 36,
            activeSegment = IndoorActiveSegment(
                segment = segment,
                name = segment.name,
                isClimb = true,
                avgGradePct = 5.8,
                totalM = 900.0,
                remainingM = 460.0,
                elapsedSec = 42,
                progress = 0.49f,
            ),
            nearbyRiders = listOf(
                NearbyRiderInfo(
                    id = "bot_lukas",
                    name = "Lukas",
                    distM = 8_705.0,
                    gapM = 65.0,
                    gapS = 6.9,
                    wattsPerKg = 3.9,
                    badgeColorHex = 0xFF0EA5E9,
                    hasKomCrown = false,
                ),
                NearbyRiderInfo(
                    id = "self",
                    name = "Du",
                    distM = 8_640.0,
                    gapM = 0.0,
                    gapS = 0.0,
                    wattsPerKg = 3.81,
                    isSelf = true,
                    hasKomCrown = true,
                    hasSprintCrown = true,
                ),
                NearbyRiderInfo(
                    id = "bot_maren",
                    name = "Maren",
                    distM = 8_590.0,
                    gapM = -50.0,
                    gapS = -5.4,
                    wattsPerKg = 3.4,
                    badgeColorHex = 0xFF10B981,
                ),
            ),
            minimapPoints = listOf(
                0.10f to 0.80f,
                0.28f to 0.58f,
                0.55f to 0.44f,
                0.78f to 0.30f,
                0.90f to 0.16f,
            ),
            progression = RideProgressionState(
                totalXp = 3_420L,
                sessionXp = 410L,
                level = 4,
                levelProgress = 0.64f,
                totalDrops = 6_250L,
                sessionDrops = 840L,
                pacerMultiplier = 1.6,
                inPacerZone = true,
                recentToast = "+20 XP · 8 km",
            ),
            powerUp = PowerUpState(held = PowerUpKind.AERO),
            powerHistoryW = listOf(180, 210, 240, 255, 275, 295, 286, 310, 290, 286),
            hrHistoryBpm = listOf(140, 145, 149, 152, 155, 158, 160, 161, 160, 161),
            ftpW = 240.0,
            riderWeightKg = 75.0,
            chaseTarget = AmbientChaseTarget(
                riderId = "bot_lukas",
                name = "Lukas",
                gapM = 34.0,
                wattsPerKg = 3.9,
            ),
            segmentTargetSec = 88,
            segmentDeltaSec = -4,
            segmentFinalKick = false,
            hasKomCrown = true,
            hasSprintCrown = true,
            miniChallenge = ActiveMiniChallenge(
                kind = MiniChallengeKind.SPRINT_SPARK,
                titleDe = "Sprint-Funke",
                titleEn = "Sprint Spark",
                holdProgress = 0.65f,
                holdRemainingS = 5,
                windowRemainingS = 22,
                rewardXp = 45L,
                rewardDrops = 80L,
                comboCount = 2,
                inZoneNow = true,
            ),
            routeBadgeProgress = 0.62f,
        )
    }

    @Test
    fun gamifiedRideHudRendersPortraitAndCapturesScreenshot() {
        val ui = richGamifiedRideUi()
        setUi(screenshotName = "gamification-ride-portrait") {
            IndoorRideScreen(
                ui = ui,
                worldSurface = { m -> WorldPlaceholder(m) },
                onShift = {},
                onTogglePause = {},
                onFinish = {},
                onCameraChange = {},
                onDemoPower = {},
                onDemoCadence = {},
                onErgAdjust = {},
                onDismissNotice = {},
            )
        }
        compose.onAllNodesWithText("LVL 4", substring = true).fetchSemanticsNodes().let {
            assertTrue(it.isNotEmpty(), "XP-Level-Badge sollte im Ride-HUD sichtbar sein")
        }
        compose.onAllNodesWithText("Anstieg", substring = true).fetchSemanticsNodes().let {
            assertTrue(it.isNotEmpty(), "Aktives Segment sollte sichtbar sein")
        }
    }

    @Test
    @Config(qualifiers = TestLocales.TAB_S11_LANDSCAPE_DE)
    fun gamifiedRideHudRendersLandscapeAndCapturesScreenshot() {
        val ui = richGamifiedRideUi().copy(
            segmentFinalKick = true,
            segmentDeltaSec = -6,
        )
        setUi(screenshotName = "gamification-ride-landscape") {
            IndoorRideScreen(
                ui = ui,
                worldSurface = { m -> WorldPlaceholder(m) },
                onShift = {},
                onTogglePause = {},
                onFinish = {},
                onCameraChange = {},
                onDemoPower = {},
                onDemoCadence = {},
                onErgAdjust = {},
                onDismissNotice = {},
            )
        }
        compose.onAllNodesWithText("LVL 4", substring = true).fetchSemanticsNodes().let {
            assertTrue(it.isNotEmpty(), "XP-Level-Badge sollte im Landscape-HUD sichtbar sein")
        }
        compose.onAllNodesWithText("ENDSPURT!", substring = true).fetchSemanticsNodes().let {
            assertTrue(it.isNotEmpty(), "Final-Kick-Banner sollte im Landscape-HUD sichtbar sein")
        }
        compose.onAllNodesWithText("⛰⚡ Du", substring = true).fetchSemanticsNodes().let {
            assertTrue(it.isNotEmpty(), "KOM- und Sprint-Krone sollten in der Fahrerliste sichtbar sein")
        }
        compose.onAllNodesWithText("Lukas", substring = true).fetchSemanticsNodes().let {
            assertTrue(it.isNotEmpty(), "Nahe Peloton-Fahrer sollten im Landscape-HUD sichtbar sein")
        }
    }

    @Test
    fun animatedSummaryWithPostRideLootCapturesScreenshot() {
        val ui = IndoorSummaryUi(
            routeName = "Hausrunde Ammersee",
            mode = IndoorMode.SIM,
            distanceKm = 24.6,
            movingS = 3_210,
            ascentM = 348.0,
            avgPowerW = 242,
            normalizedPowerW = 258,
            avgCadenceRpm = 90,
            avgHrBpm = 154,
            workKj = 777,
            avgSpeedKmh = 27.6,
            laps = 1,
            ghostLabel = "Fahrt vom 09.10.",
            ghostGapS = -38.0,
            tooShort = false,
            lootSummary = RideLootSummary(
                distanceXp = 492L,
                ascentXp = 174L,
                newTilesXp = 90L,
                totalXpGained = 756L,
                dropsGained = 1_420L,
                levelBefore = 3,
                levelAfter = 4,
                leveledUp = true,
                newTilesCount = 6,
            ),
            xpProgressBefore = 0.72f,
            xpProgressAfter = 0.34f,
            routeBadgeUnlockedName = "Hausrunde Ammersee",
            crownsEarned = listOf("KOM Andechser Rampe", "Ziel-Sprint"),
        )
        setUi(screenshotName = "gamification-summary") {
            IndoorSummaryScreen(
                ui = ui,
                onSave = {},
                onDiscard = {},
                onDone = {},
            )
        }
        compose.onAllNodesWithText("Hausrunde Ammersee", substring = true).fetchSemanticsNodes().let {
            assertTrue(it.isNotEmpty())
        }
    }

    @Test
    fun dailyQuestsDialogTabsClaimAndBuyShopItemPersist() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val prefs = trailscapePrefs(context)
        prefs.edit().clear().commit()
        ProgressionStore(context).save(
            RiderProgression(totalXp = 1_500L, totalDrops = 2_200L, completedRoutes = setOf("Teststrecke")),
        )
        context.getSharedPreferences("trailscape.game.meta", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()

        val nowMs = System.currentTimeMillis()
        val rides = listOf(
            RideSummary(
                id = "r_today",
                name = "Heutige Zwift-Runde",
                createdAt = nowMs,
                updatedAt = nowMs,
                stats = RideStats(
                    distanceKm = 25.0,
                    ascentM = 400.0,
                    descentM = 380.0,
                    durationS = 3_600,
                    movingTimeS = 3_400,
                    avgSpeedKmh = 25.0,
                ),
                indoor = true,
            ),
        )
        var latestProg: RiderProgression? = null

        setUi {
            DailyQuestsAndShopDialog(
                rides = rides,
                onDismiss = {},
                onProgressionChanged = { latestProg = it },
            )
        }

        // Tab 0 (Quests): erste erfuellte Quest einloesen -> XP & Drops steigen.
        compose.onAllNodesWithText("Einlösen", substring = true)[0].performClick()
        compose.waitForIdle()
        val afterClaim = ProgressionStore(context).load()
        assertTrue(afterClaim.totalXp > 1_500L, "Quest-Claim muss XP gutschreiben")
        assertTrue(afterClaim.totalDrops > 2_200L, "Quest-Claim muss Drops gutschreiben")
        assertNotNull(latestProg)

        // Tab 1 (Abzeichen): Everest-Challenge-Karte sichtbar.
        compose.onNodeWithText("Abzeichen").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Everest & Tron Challenge").assertIsDisplayed()

        // Tab 2 (Drops-Shop): Neon-Pro-Trikot kaufen -> aktualisiert Avatar-Store + Drops.
        compose.onNodeWithText("Drops-Shop").performClick()
        compose.waitForIdle()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("2000 \uD83D\uDCA7"))
        compose.waitForIdle()
        compose.onNodeWithText("Neon-Pro-Trikot", substring = true).assertIsDisplayed()
        compose.onNode(hasText("Kaufen") and isEnabled()).performClick()
        compose.waitForIdle()

        val metaStore = GameMetaStore(context)
        assertTrue("kit_neon_pro" in metaStore.ownedItemIds(), "Neon-Pro-Trikot muss im Shop als gekauft gespeichert sein")
        val savedAvatar = RiderAvatarStore(PrefsKeyValueStore(prefs)).load()
        assertEquals(0xFC6719, savedAvatar.jersey, "Trikotfarbe muss auf Neon Pro (0xFC6719) wechseln")
        assertEquals(JerseyPattern.PRO_STRIPE, savedAvatar.pattern)
    }

    @Test
    fun indoorViewModelPopulatesAmbientPelotonSyncsAudioAndPersistsProgressionOnFinish() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        ProgressionStore(context).save(RiderProgression(totalXp = 200L, totalDrops = 500L))
        val parts = FakeIndoorParts()
        val vm = IndoorViewModel(
            parts = parts,
            rideStorage = RideStorage(File(tmp, "rides")),
            worlds = WorldLibrary(File(tmp, "worlds"), File(tmp, "cache")),
            store = MemoryKeyValueStore(),
            texts = ContextIndoorTexts(context = { context }, language = { AppLanguage.DE }),
            profile = { TrainingProfile(ageYears = 38, weightKg = 75.0) },
            plan = { null },
            coreTexts = { CoreTextsDe },
            io = Dispatchers.Unconfined,
            clock = clock,
            wallClock = { 1_765_000_000_000L },
            runtimeDispatcher = Dispatchers.Unconfined,
            autoLoop = false,
            scope = scope,
            appContext = context,
        ).also { viewModels += it }

        vm.openPair()
        vm.setDemoTrainer(true)
        vm.continueFromPair()
        vm.ensureRouteOptions()
        vm.selectRoute(IndoorRouteOption.TestWorld)
        vm.continueFromRoute()
        assertEquals(IndoorStage.RIDE, vm.stage.value)

        // toggleSound synchronisiert IndoorGameAudio.enabled in beide Richtungen.
        assertTrue(IndoorGameAudio.enabled)
        vm.toggleSound()
        assertFalse(IndoorGameAudio.enabled)
        assertFalse(assertNotNull(vm.ride.value).soundEnabled)
        vm.toggleSound()
        assertTrue(IndoorGameAudio.enabled)

        // Freie Fahrt startet mit benanntem Ambient-Peloton in der Naehe.
        vm.releaseStart()
        val runtime = assertNotNull(vm.activeRuntime)
        repeat(150) {
            clock.advance(100)
            runtime.tickOnce()
        }
        val rideState = assertNotNull(vm.ride.value)
        assertTrue(
            rideState.nearbyRiders.any { !it.isSelf },
            "Freie Fahrt sollte nahe Ambient-Peloton-Mitfahrer liefern, war: ${rideState.nearbyRiders}",
        )

        // Beenden uebernimmt den Fortschritt direkt in ProgressionStore (auch vor Speichern).
        vm.finishRide()
        assertEquals(IndoorStage.SUMMARY, vm.stage.value)
        val savedProgression = ProgressionStore(context).load()
        assertTrue(
            savedProgression.totalDrops > 500L || savedProgression.totalXp > 200L,
            "finishRide muss verdiente XP/Drops direkt in ProgressionStore persistieren: $savedProgression",
        )
    }
}
