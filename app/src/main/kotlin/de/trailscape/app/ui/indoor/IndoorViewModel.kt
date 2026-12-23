package de.trailscape.app.ui.indoor

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import de.trailscape.app.data.AppServices
import de.trailscape.app.data.GameMetaStore
import de.trailscape.app.data.RideStorage
import de.trailscape.app.indoor.catalog.CatalogDownloader
import de.trailscape.app.indoor.catalog.CatalogStore
import de.trailscape.app.indoor.BleHeartRateSource
import de.trailscape.app.indoor.IndoorProtocolStore
import de.trailscape.app.indoor.IndoorDayPlan
import de.trailscape.app.indoor.IndoorDayRouteFinder
import de.trailscape.app.indoor.DefaultIndoorGeneratedWorlds
import de.trailscape.app.indoor.GENERATED_SOURCE_PREFIX
import de.trailscape.app.indoor.IndoorGeneratedWorlds
import de.trailscape.app.indoor.IndoorHeartRateSource
import de.trailscape.app.indoor.indoorDayPlanOf
import de.trailscape.app.indoor.rank
import de.trailscape.app.indoor.IndoorPart
import de.trailscape.app.indoor.IndoorParts
import de.trailscape.app.indoor.IndoorProblem
import de.trailscape.app.indoor.IndoorRematchRouter
import de.trailscape.app.indoor.IndoorRideRuntime
import de.trailscape.app.indoor.IndoorRouteSourcing
import de.trailscape.app.indoor.IndoorRuntimeState
import de.trailscape.app.indoor.IndoorSegmentTracker
import de.trailscape.app.indoor.MIN_INDOOR_RIDE_S
import de.trailscape.app.indoor.OfflineFirstRematchRouter
import de.trailscape.app.indoor.estimateDraftSavingsW
import de.trailscape.app.indoor.indoorCatching
import de.trailscape.app.indoor.indoorProfileOf
import de.trailscape.app.indoor.indoorRideToRide
import de.trailscape.app.indoor.problemOf
import de.trailscape.app.indoor.technicalDetailOf
import de.trailscape.app.indoor.background.IndoorRideCloser
import de.trailscape.app.indoor.background.IndoorRideHost
import de.trailscape.app.indoor.background.IndoorRideJournal
import de.trailscape.app.indoor.background.IndoorRideService
import de.trailscape.app.indoor.godot.GodotWorldRenderer
import de.trailscape.app.indoor.sound.*
import de.trailscape.app.indoor.world.WorldLibrary
import de.trailscape.app.indoor.worldRouteOf
import de.trailscape.app.sensors.BleSensors
import de.trailscape.app.sensors.indoor.IndoorDeviceRef
import de.trailscape.app.sensors.indoor.IndoorDevices
import de.trailscape.core.BleSensorTyp
import de.trailscape.core.KeyValueStore
import de.trailscape.core.Ride
import de.trailscape.core.RouteTarget
import de.trailscape.core.TodayRoute
import de.trailscape.core.TrainingPlan
import de.trailscape.core.TrainingProfile
import de.trailscape.app.challenge.ChallengeDraftStore
import de.trailscape.app.challenge.ChallengeStore
import de.trailscape.app.challenge.challengeRouteInfo
import de.trailscape.core.challenge.ChallengeRoute
import de.trailscape.core.challenge.routeOfKey
import de.trailscape.core.garage.BikePhysicsMapper
import de.trailscape.core.garage.BikePhysicsPrefs
import de.trailscape.core.garage.GarageCatalog
import de.trailscape.core.garage.RiderAvatar
import de.trailscape.core.garage.RiderAvatarStore
import de.trailscape.core.i18n.CoreTexts
import de.trailscape.core.i18n.sessionTitle
import de.trailscape.core.indoor.BleLink
import de.trailscape.core.indoor.DayRideEnd
import de.trailscape.core.indoor.DayRouteAvailability
import de.trailscape.core.indoor.DayRouteMatch
import de.trailscape.core.indoor.DemoTrainer
import de.trailscape.core.indoor.GhostOutcome
import de.trailscape.core.indoor.ghostResultOf
import de.trailscape.core.indoor.ErgWorkout
import de.trailscape.core.indoor.GhostSpec
import de.trailscape.core.room.RoomRoute
import de.trailscape.core.indoor.IndoorDeviceRole
import de.trailscape.core.indoor.IndoorMode
import de.trailscape.core.indoor.IndoorPhase
import de.trailscape.core.indoor.IndoorResumePoint
import de.trailscape.core.indoor.IndoorRideRecord
import de.trailscape.core.indoor.IndoorRoute
import de.trailscape.core.indoor.IndoorSessionConfig
import de.trailscape.core.indoor.IndoorSessionState
import de.trailscape.core.indoor.IndoorShifter
import de.trailscape.core.indoor.IndoorStartPoints
import de.trailscape.core.indoor.IndoorTrainer
import de.trailscape.core.indoor.RideFeel
import de.trailscape.core.indoor.RideProtocolRecorder
import de.trailscape.core.indoor.RiderSetup
import de.trailscape.core.indoor.calibrationGearShift
import de.trailscape.core.indoor.catalog.estimateCatalogRideSeconds
import de.trailscape.core.indoor.flatCalibrationRoute
import de.trailscape.core.indoor.ShifterEvent
import de.trailscape.core.indoor.TrainerCapabilities
import de.trailscape.core.indoor.TrainerConnection
import de.trailscape.core.indoor.VirtualGearTable
import de.trailscape.core.indoor.preview.PreviewPlayer
import de.trailscape.core.indoor.preview.PreviewTimeline
import de.trailscape.core.indoor.sky.IndoorDaylight
import de.trailscape.core.indoor.sky.IndoorTimeOfDay
import de.trailscape.core.indoor.world.CameraMode
import de.trailscape.core.indoor.world.GeoOrigin
import de.trailscape.core.indoor.world.IndoorQuality
import de.trailscape.core.indoor.world.RenderFailure
import de.trailscape.core.indoor.world.SkySetting
import de.trailscape.core.indoor.world.WorldBuildCancelled
import de.trailscape.core.indoor.world.WorldBuildDeps
import de.trailscape.core.indoor.world.WorldBuildFailed
import de.trailscape.core.indoor.world.WorldBuildListener
import de.trailscape.core.indoor.world.WorldBuildPhase
import de.trailscape.core.indoor.world.WorldManifest
import de.trailscape.core.indoor.world.WorldPlan
import de.trailscape.core.indoor.world.WorldRenderer
import de.trailscape.core.indoor.dayRideEnd
import de.trailscape.core.indoor.ergRemainingS
import de.trailscape.core.indoor.moveStartTo
import de.trailscape.core.indoor.sampleAt
import de.trailscape.core.sessionsForDay
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * # Zustand und Ablauf des Indoor-Trainings (docs/indoor.md, Abschnitt 10.1)
 *
 * Koppeln → Strecke und Modus → Welt laden → Fahren → Auswertung. Die
 * Bildschirme unter `ui/indoor/` sind zustandslos; sie lesen die StateFlows
 * hier ([stage], [pair], [route], [world], [ride], [summary]) und melden
 * Aktionen ueber die oeffentlichen Methoden.
 *
 * ## Lebensdauer
 * An den Backstack-Eintrag `indoor` gebunden: ueberlebt Drehung, endet mit dem
 * Verlassen des Ablaufs ([onCleared] verwirft eine laufende Fahrt ohne
 * Aufzeichnung und gibt Trainer, Schalttaster, Puls und Darstellung frei).
 * **Fahrt im Hintergrund** (docs/indoor/hintergrund.md): Mit „Im
 * Hintergrund weiterfahren" gehoert eine laufende Fahrt dem [rideHost] und
 * dem Vordergrunddienst; [onCleared] parkt sie dann, statt sie zu verwerfen,
 * und ein neues ViewModel uebernimmt sie beim Anlegen.
 * **Nach einem Prozesstod** beginnt der Ablauf neu auf der Startseite — die
 * unterbrochene Fahrt wird aus der Sicherung ([journal]) beim Start der App
 * zur Tour „(wiederhergestellt)", nicht fortgesetzt. Gemerkt wird allein der
 * Demo-Schalter ([KEY_DEMO_TRAINER]), das Kettenblatt am Trainer
 * ([KEY_CHAINRING_TEETH]), die Gangtabelle ([KEY_GEAR_TABLE]) und die
 * Tageszeit der 3D-Welt ([KEY_TIME_OF_DAY]), alle im [store].
 *
 * ## Fremde Teile
 * Alles aus anderen Slices kommt ueber [parts] und steckt in [indoorCatching]:
 * Ein Platzhalter oder Fehler wird zu einer sichtbaren Meldung (`Failed`,
 * `RouteUnavailable`, `startProblem`, Hinweis im HUD), nie zum Absturz. Ohne
 * Welt faehrt man mit HUD und Hoehenprofil.
 *
 * ## Netz
 * Netzverkehr entsteht erst mit [loadWorld] (Nutzeraktion „Welt laden"):
 * Belagsabgleich ueber den vorhandenen Router, dann der Weltbau ueber die
 * Geodaten-Huelle. Der Voranschlag ([IndoorWorldUi.Plan]) rechnet ohne Netz.
 *
 * ## Injektion
 * Alle Abhaengigkeiten kommen ueber den Konstruktor; die App baut ihn ueber
 * [factory]. Tests reichen Attrappen, einen eigenen [scope]
 * (z. B. `Dispatchers.Unconfined`), eine Fake-Uhr und `autoLoop = false`
 * herein und treiben die Fahrt ueber [activeRuntime].
 *
 * @param profile das aktuelle Trainingsprofil (Masse, CdA, Crr, FTP).
 * @param plan der aktuelle Trainingsplan fuer die Einheit des Tages, `null` = keiner.
 * @param today die Tagesentscheidung (`decideTodayRoute` ueber `decideToday`);
 *   `null` = unbekannt — dann gilt die Planeinheit ungedaempft wie bisher und es
 *   gibt keine Karte „Einheit des Tages" (docs/indoor/app.md).
 * @param dayFinder Kandidaten fuer die Einheit des Tages; `null` = keine Karte.
 * @param onPlanRoute „Runde planen" der Karte: oeffnet die Routensuche mit dem Ziel.
 * @param devices die gemerkten Indoor-Geraete (`IndoorDevices.remembered`).
 * @param heartRate liefert je Fahrt eine Pulsquelle, `null` = ohne Puls.
 * @param io Dispatcher fuer Dateien, Weltbau und Routing.
 * @param clock monotone Uhr der Fahrt.
 * @param wallClock Wanduhr (Startzeit der Aufzeichnung, Einheit des Tages).
 * @param runtimeDispatcher serieller Dispatcher der Fahrt-Schleife, `null` = eigener Thread.
 * @param autoLoop `false` = keine Schleife; Tests rufen `tickOnce()` selbst.
 * @param onRideSaved meldet die ID einer gespeicherten Indoor-Tour (die
 *   Integration laedt damit die Touren im `AppViewModel` neu).
 * @param rideHost Halter der Fahrt im Hintergrund (docs/indoor/hintergrund.md);
 *   `null` = keine Fahrt im Hintergrund (Tests, altes Verhalten).
 * @param journal laufende Sicherung der Fahrt gegen einen Prozesstod; `null` = keine.
 * @param startBackgroundService startet den Vordergrunddienst; `false` = ging nicht.
 */
class IndoorViewModel(
    private val parts: IndoorParts,
    private val rideStorage: RideStorage,
    private val worlds: WorldLibrary,
    private val store: KeyValueStore,
    private val texts: IndoorTexts,
    private val profile: () -> TrainingProfile,
    private val plan: () -> TrainingPlan?,
    private val coreTexts: () -> CoreTexts,
    private val today: () -> TodayRoute? = { null },
    private val dayFinder: IndoorDayRouteFinder? = null,
    private val generatedWorlds: IndoorGeneratedWorlds = DefaultIndoorGeneratedWorlds,
    devices: Flow<Map<IndoorDeviceRole, IndoorDeviceRef>> = flowOf(emptyMap()),
    rematchRouter: IndoorRematchRouter? = null,
    private val heartRate: () -> IndoorHeartRateSource? = { null },
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val runtimeDispatcher: CoroutineDispatcher? = null,
    private val autoLoop: Boolean = true,
    scope: CoroutineScope? = null,
    private val quality: IndoorQuality = IndoorQuality.MEDIUM,
    catalogStore: CatalogStore? = null,
    catalogDownloader: CatalogDownloader? = null,
    catalogOnline: () -> Boolean = { false },
    serverDeps: IndoorServerDeps? = null,
    challengeStore: ChallengeStore? = null,
    private val avatarJson: () -> String? = { null },
    challengeDrafts: ChallengeDraftStore? = null,
    var onRideSaved: (String) -> Unit = {},
    var onPlanRoute: (RouteTarget) -> Unit = {},
    protocolStore: IndoorProtocolStore? = null,
    roomDeps: IndoorRoomDeps? = null,
    private val appContext: Context? = null,
    private val powerMeterName: () -> String? = { null },
    private val rideHost: IndoorRideHost? = null,
    private val journal: IndoorRideJournal? = null,
    private val startBackgroundService: () -> Boolean = { false },
) : ViewModel() {

    private val scope: CoroutineScope = scope ?: viewModelScope

    /** Fahrgefuehl, gefuehrter Abgleich und Fahrprotokolle (idee-06, docs/indoor/kalibrierung.md). */
    private val feelController = IndoorFeelController(store, protocolStore)

    /** Das eingestellte Fahrgefuehl (Gesamtwiderstand, Belagsstaerke). */
    val feel: StateFlow<RideFeel> = feelController.feel

    /** Stand des gefuehrten Abgleichs; `null`, wenn keiner laeuft. */
    val calibration: StateFlow<IndoorCalibrationUi?> = feelController.calibration

    /** Die abgelegten Fahrprotokolle (nur auf dem Geraet); `null`, wenn die Ablage fehlt (Tests). */
    val protocols: IndoorProtocolStore? get() = feelController.protocols

    /** Der naechste Start ist der Abgleich auf der ebenen Teststrecke. */
    private var calibrationRequested = false

    /** Bereich „Bekannte Strecken" (docs/indoor/catalog.md). */
    private val catalogController = IndoorCatalogController(catalogStore, catalogDownloader, this.scope, io, catalogOnline, wallClock)

    /** Zustand der Katalogkarten im Schritt Streckenwahl. */
    val catalog: StateFlow<IndoorCatalogUi> = catalogController.ui

    private val _catalogExtras = MutableStateFlow(IndoorCatalogExtras())

    /** Fahrerangaben und eigene Indoor-Fahrten fuer die Streckenkarten (Fahrzeit, „Gefahren"). */
    val catalogExtras: StateFlow<IndoorCatalogExtras> = _catalogExtras.asStateFlow()
    /** Geteilte Herausforderungen (docs/herausforderung.md): Liste, Import, Teilen. */
    private val challengeController = IndoorChallengeController(
        store = challengeStore,
        routeInfo = { ref ->
            challengeRouteInfo(
                ref,
                entry = { catalogController.entry(it) },
                installedVersion = { catalogController.installedWorld(it)?.version },
            )
        },
        scope = this.scope,
        io = io,
        kv = store,
        nowMs = wallClock,
        avatarJson = avatarJson,
        drafts = challengeDrafts,
    )

    /** Gespeicherte Herausforderungen. */
    val challenges: StateFlow<List<IndoorChallengeUi>> = challengeController.items

    /** Vorschau und Rückmeldung beim Import einer Datei; `null` = keine. */
    val challengeImport: StateFlow<ChallengeImportUi?> = challengeController.importState

    /** Vorschau beim Teilen der eigenen Fahrt; `null` = keine. */
    val challengeShare: StateFlow<ChallengeShareUi?> = challengeController.share

    /**
     * Raum für Gruppenfahrten (docs/raum-protokoll.md, docs/ux/umbau.md); `null`
     * ohne [IndoorRoomDeps] (Tests, alte Einbindung) — dann bleibt der Abschnitt
     * „Raum" geschlossen und nichts verbindet sich.
     */
    private val roomController: IndoorRoomController? = roomDeps?.let { deps ->
        IndoorRoomController(
            newClient = { deps.newClient(clock) },
            createRoom = deps.createRoom,
            syncConfig = deps.syncConfig,
            routeInfo = { ref ->
                challengeRouteInfo(
                    ref,
                    entry = { catalogController.entry(it) },
                    installedVersion = { catalogController.installedWorld(it)?.version },
                )
            },
            scope = this.scope,
            io = io,
            kv = store,
            clientClock = clock,
            self = ::roomSelfState,
            onStart = { activeRuntime?.releaseStart() },
            autoTick = deps.autoTick,
        )
    }

    /** Der Abschnitt „Raum" in Indoor → Gemeinsam. */
    val room: StateFlow<IndoorRoomUi> = roomController?.ui ?: MutableStateFlow(IndoorRoomUi.Closed())

    /** Der eigene Server aus Einstellungen → Sync mit eigenem Server (nur der Rechnername). */
    val roomServer: StateFlow<RoomServerUi> = roomController?.server ?: MutableStateFlow(RoomServerUi(null))

    /** Bau auf dem eigenen Server (docs/indoor/serverbau.md). */
    private val serverController = IndoorServerBuildController(serverDeps, this.scope, io) { rideId, dir, manifest, laser, replaced ->
        onServerWorldInstalled(rideId, dir, manifest, laser, replaced)
    }

    /** Die zweite Wahl im Schritt „Welt laden": Server-Bau in Laserqualitaet. */
    val server: StateFlow<IndoorServerUi> = serverController.ui
    private val sourcing = IndoorRouteSourcing(parts, rematchRouter)

    /** Bergwertung und Kilometermarken der laufenden Fahrt (`IndoorTrail.kt`). */
    private val trail = IndoorTrailController(store, wallClock)

    // -----------------------------------------------------------------------
    // Oeffentliche Zustaende
    // -----------------------------------------------------------------------

    // Der Ablauf beginnt auf der Startseite (Trainer-Status, Strecken, „Fahren");
    // Koppeln und Einstellungen sind Nebenseiten davon.
    private val _stage = MutableStateFlow(IndoorStage.ROUTE)
    val stage: StateFlow<IndoorStage> = _stage.asStateFlow()

    private val avatarStore = RiderAvatarStore(store)
    private val _avatar = MutableStateFlow(loadActiveAvatar())
    val avatar: StateFlow<RiderAvatar> = _avatar.asStateFlow()

    private var remembered: Map<IndoorDeviceRole, IndoorDeviceRef> = emptyMap()
    private val _pair = MutableStateFlow(
        IndoorPairUi(
            demoTrainer = readDemoFlag(),
            trainerName = null,
            shifterName = null,
            chainringTeeth = readChainringTeeth(),
            gearTable = readGearTable(),
            timeOfDay = readTimeOfDay(),
            otherRiders = readOtherRiders(),
            trailOverlays = IndoorTrailController.readOverlays(store),
            graphics = readGraphics(),
            realisticBikePhysics = readRealisticBikePhysics(),
            usePowerMeterAsTrainer = readUsePowerMeterFlag(),
            pairedPowerMeterName = powerMeterName(),
        ),
    )
    val pair: StateFlow<IndoorPairUi> = _pair.asStateFlow()

    private val _route = MutableStateFlow(
        IndoorRouteUi(
            options = listOf(IndoorRouteOption.TestWorld),
            selected = null,
            mode = IndoorMode.SIM,
            ergTitle = null,
            ergMinutes = null,
            ghost = IndoorGhostOption.None,
            ghostPastRideAvailable = false,
            defaultGhostWatts = DEFAULT_GHOST_WATTS,
            loadingOptions = true,
        ),
    )
    val route: StateFlow<IndoorRouteUi> = _route.asStateFlow()

    private val _day = MutableStateFlow<IndoorDayUi?>(null)

    /**
     * Die Karte „Einheit des Tages" im Schritt Strecke; `null` = keine (ohne
     * Tagesentscheidung oder ohne Kandidatensuche).
     */
    val day: StateFlow<IndoorDayUi?> = _day.asStateFlow()

    private val _world = MutableStateFlow<IndoorWorldUi>(IndoorWorldUi.Preparing)
    val world: StateFlow<IndoorWorldUi> = _world.asStateFlow()

    private val _ride = MutableStateFlow<IndoorRideUi?>(null)
    val ride: StateFlow<IndoorRideUi?> = _ride.asStateFlow()

    private val _summary = MutableStateFlow<IndoorSummaryUi?>(null)
    val summary: StateFlow<IndoorSummaryUi?> = _summary.asStateFlow()

    private val _renderer = MutableStateFlow<WorldRenderer?>(null)

    /** Die Darstellung der laufenden Fahrt fuer `WorldSurface`, `null` ohne Welt. */
    val renderer: StateFlow<WorldRenderer?> = _renderer.asStateFlow()

    /** Die Laufzeit der laufenden Fahrt — fuer Tests (Takt von Hand). */
    var activeRuntime: IndoorRideRuntime? = null
        private set

    // Vorschau „Strecke vor der Tour ansehen" (Idee 4, docs/indoor/vorschau.md)
    private val _preview = MutableStateFlow<IndoorPreviewUi?>(null)

    /** Die laufende 3D-Vorschau, `null` ausserhalb von [IndoorStage.PREVIEW]. */
    val preview: StateFlow<IndoorPreviewUi?> = _preview.asStateFlow()

    /** Der Abspieler der Vorschau — fuer Tests (Takt von Hand). */
    var activePreview: IndoorPreviewController? = null
        private set
    private var previewCollectJob: Job? = null

    /** Der Ablauf wurde zum Ansehen geoeffnet ([openPreview]): kein Trainer, keine Fahrt, Zurueck verlaesst ihn. */
    var previewMode: Boolean = false
        private set

    // -----------------------------------------------------------------------
    // Innerer Zustand des Ablaufs
    // -----------------------------------------------------------------------

    private var ergWorkout: ErgWorkout? = null

    // Einheit des Tages (docs/indoor/app.md, „Einheit des Tages")
    private var dayPlan: IndoorDayPlan? = null
    private var dayMatches: List<DayRouteMatch> = emptyList()

    /** Von „Heute" gewaehlter Vorschlag, der beim Anzeigen vorausgewaehlt wird. */
    private var preferredDayKey: String? = null

    /** Von „Heute" gewaehlter Vorschlag zum direkten Starten, sobald Einheit und Strecken geladen sind. */
    private var pendingDayStartKey: String? = null

    private enum class PendingAfterPair { DAY_SUGGESTION, DAY_GENERATED, START_ERG }

    private var pendingAfterPair: PendingAfterPair? = null
    private val _pairFromRideFlow = MutableStateFlow(false)
    val pairFromRideFlow: StateFlow<Boolean> = _pairFromRideFlow.asStateFlow()

    private val previewPointsCache = java.util.concurrent.ConcurrentHashMap<String, List<Float>>()

    /** „Indoor fahren" aus der Tourdetailansicht: diese Tour waehlen, sobald die Strecken gelesen sind. */
    private var preferredRideId: String? = null

    /** Startpunkt des gewaehlten Vorschlags: Schluessel der Streckenwahl und Anteil der Laenge. */
    private var dayStartPick: Pair<String, Double>? = null

    /** Katalogstrecke, die fuer die Einheit gerade geladen wird — danach geht es von selbst weiter. */
    private var dayAwaitingCatalog: String? = null

    /** Das Ende-Angebot, das in dieser Fahrt schon weggetippt wurde. */
    private var dismissedDayEnd: DayRideEnd? = null
    private var routeName: String = ""
    private var selectedRide: Ride? = null

    /** Die Strecke ohne Welt (aus der Tour bzw. dem Streckenband). */
    private var baseRoute: IndoorRoute? = null
    private var worldPlan: WorldPlan? = null
    private var worldManifest: WorldManifest? = null
    private var worldDir: File? = null

    /**
     * Der laufende Welt-Auftrag (Aufbereiten oder Bau). Jeder Auftrag hat sein
     * eigenes Token: Ergebnisse sammelt er darin und uebernimmt sie erst auf
     * dem Hauptthread — und nur, solange er noch der aktuelle ist. Ein
     * abgeloester Auftrag (Zurueck, andere Strecke, neuer Bau) schreibt so nie
     * in die gemeinsamen Felder oder in [world].
     */
    @Volatile private var worldToken: WorldJobToken? = null
    private var worldJob: Job? = null
    private var worldAutoStartPending = false

    private class WorldJobToken {
        /** Abbruch fuer den Weltbau ([WorldBuildListener.isCancelled]). */
        @Volatile var stopRequested = false
        var routeName: String? = null
        var ride: Ride? = null
        var baseRoute: IndoorRoute? = null
        var plan: WorldPlan? = null
        var manifest: WorldManifest? = null
        var dir: File? = null

        /** Katalogwelt bereit → ohne „Welt laden" direkt losfahren. */
        var autoStart = false

        /** Generierte Welt der Einheit des Tages, die gerade aufbereitet oder gebaut wird. */
        var generated: IndoorRouteOption.Generated? = null
    }

    // Fahrt
    private var rideCollectJob: Job? = null
    private var rideStatic: RideStatic? = null
    private var finishing = false
    private var pendingRide: Ride? = null

    // Herausforderung teilen (docs/herausforderung.md): was die Auswertung zum Teilen braucht
    private var shareRoute: IndoorRoute? = null
    private var shareRef: ChallengeRoute? = null
    private var challengeOpponent: String? = null
    private var rideDateIso: String? = null

    /** Stelle in der Runde, an der die Fahrt mit dem ersten Tritt begann; `null` vorher. */
    private var rideStartRouteM: Double? = null

    /** Die Fahrt beim [rideHost] (Hintergrund), `null` = Fahrt gehoert nur dem Bildschirm. */
    private var hostRide: IndoorRideHost.Ride? = null

    /** „Beenden" aus der Benachrichtigung, solange dieses ViewModel die Fahrt zeigt. */
    private val finishFromHost: () -> Unit = { finishRide() }

    private val _backgroundRide = MutableStateFlow(true)

    /** Schalter „Im Hintergrund weiterfahren" (Vorgabe an). */
    val backgroundRide: StateFlow<Boolean> = _backgroundRide.asStateFlow()

    /** Strecke und Schluessel, mit denen [trail] diese Fahrt begleitet (fuer die Uebernahme). */
    private var rideTrail: Pair<IndoorRoute, String>? = null

    /** Was ein neues ViewModel braucht, um eine im Hintergrund laufende Fahrt wieder zu zeigen. */
    private class ParkedRide(
        val static: RideStatic,
        val routeName: String,
        val rideStartRouteM: Double?,
        val dismissedDayEnd: DayRideEnd?,
        val worldDir: File?,
        val manifest: WorldManifest?,
        val hadRenderer: Boolean,
        /** Begleitung der Strecke (Idee 11); Abschnitte vor dem Parken gehen dabei verloren. */
        val trail: Pair<IndoorRoute, String>?,
        val segmentTracker: IndoorSegmentTracker?,
        val pacerSim: de.trailscape.core.indoor.PacerSimulation?,
        val ambientPeloton: de.trailscape.core.indoor.AmbientPelotonSimulation?,
        val lastPacerStepMs: Long,
        val latestPacerState: de.trailscape.core.indoor.PacerState?,
        val latestAmbientState: de.trailscape.core.indoor.AmbientPelotonState?,
        val progressionTracker: de.trailscape.core.indoor.RideProgressionTracker?,
        val powerUpController: de.trailscape.core.indoor.PowerUpController?,
        val lastActivePowerUpKind: de.trailscape.core.indoor.PowerUpKind?,
        val powerUpAwardCount: Int,
        val lastHistorySec: Int,
        val powerHistoryRing: List<Int>,
        val hrHistoryRing: List<Int?>,
        val lastArchMilestoneIdx: Int,
        val lastProgressionState: de.trailscape.core.indoor.RideProgressionState?,
        val miniChallengeEngine: de.trailscape.core.indoor.RideMiniChallengeEngine,
        val activeMiniChallenge: de.trailscape.core.indoor.ActiveMiniChallenge?,
        val activeSegmentTrackId: String?,
        val activeSegmentPowerSum: Long,
        val activeSegmentPowerCount: Int,
        val hasKomCrown: Boolean,
        val hasSprintCrown: Boolean,
        val earnedCrownLabels: List<String>,
        val routeBadgeUnlockedThisRide: Boolean,
        val lastKnownLevel: Int,
        val lastChimeSector: Int,
        val shareRoute: IndoorRoute?,
        val shareRef: ChallengeRoute?,
        val challengeOpponent: String?,
    )

    private val _selectedPacer = MutableStateFlow<de.trailscape.core.indoor.PacerTier?>(null)
    val selectedPacer: StateFlow<de.trailscape.core.indoor.PacerTier?> = _selectedPacer.asStateFlow()

    private val _selectedLibraryWorkout = MutableStateFlow<de.trailscape.core.indoor.LibraryWorkout?>(null)
    val selectedLibraryWorkout: StateFlow<de.trailscape.core.indoor.LibraryWorkout?> = _selectedLibraryWorkout.asStateFlow()

    private var pacerSim: de.trailscape.core.indoor.PacerSimulation? = null
    private var ambientPeloton: de.trailscape.core.indoor.AmbientPelotonSimulation? = null
    private var lastPacerStepMs: Long = 0L
    private var latestPacerState: de.trailscape.core.indoor.PacerState? = null
    private var latestAmbientState: de.trailscape.core.indoor.AmbientPelotonState? = null
    private var progressionTracker: de.trailscape.core.indoor.RideProgressionTracker? = null
    private var powerUpController: de.trailscape.core.indoor.PowerUpController? = null
    private var lastActivePowerUpKind: de.trailscape.core.indoor.PowerUpKind? = null
    private var powerUpAwardCount: Int = 0
    private var lastHistorySec: Int = -1
    private val powerHistoryRing = ArrayDeque<Int>()
    private val hrHistoryRing = ArrayDeque<Int?>()
    private var lastArchMilestoneIdx: Int = 0
    private var rideOnUntilMs: Long = 0L
    private var lastRideOnReturnMs: Long = 0L
    private var lastProgressionState: de.trailscape.core.indoor.RideProgressionState? = null
    private val ergStarTracker = de.trailscape.core.indoor.ErgStarTracker()
    private val workoutCueTracker = WorkoutCueTracker()
    private var segmentTracker: IndoorSegmentTracker? = null
    private var miniChallengeEngine = de.trailscape.core.indoor.RideMiniChallengeEngine()
    private var activeMiniChallenge: de.trailscape.core.indoor.ActiveMiniChallenge? = null
    private var activeSegmentTrackId: String? = null
    private var activeSegmentPowerSum: Long = 0L
    private var activeSegmentPowerCount: Int = 0
    private var lastSegmentPowerSampleMs: Long = Long.MIN_VALUE
    private var cachedSegmentLeaderboard: de.trailscape.core.indoor.SegmentLeaderboard =
        de.trailscape.core.indoor.SegmentLeaderboard()
    private var latestSegmentResultBanner: de.trailscape.core.indoor.SegmentFinishResult? = null
    private var segmentResultBannerUntilMs: Long = 0L
    private var hasKomCrown: Boolean = false
    private var hasSprintCrown: Boolean = false
    private val earnedCrownLabels = mutableListOf<String>()
    private var routeBadgeUnlockedThisRide: Boolean = false
    private var routeBadgeBannerText: String? = null
    private var routeBadgeBannerUntilMs: Long = 0L
    private var lastKnownLevel: Int = 1
    private val soundEngineLazy = lazy { appContext?.let(::IndoorSoundEngine) }
    private val soundEngine: IndoorSoundEngine? get() = soundEngineLazy.value
    private var lastChimeSector: Int = 0

    private val _rideSummaries = MutableStateFlow<List<de.trailscape.core.RideSummary>>(emptyList())
    val rideSummaries: StateFlow<List<de.trailscape.core.RideSummary>> = _rideSummaries.asStateFlow()

    private val gameStore = appContext?.let(::GameMetaStore)
    private val _riderProgression = MutableStateFlow(
        gameStore?.let { runCatching { it.loadProgression() }.getOrNull() }
            ?: de.trailscape.core.indoor.RiderProgression(),
    )

    /** XP, Drops und Strecken — folgt dem [GameMetaStore], hier wird nichts zurueckgeschrieben. */
    val riderProgression: StateFlow<de.trailscape.core.indoor.RiderProgression> = _riderProgression.asStateFlow()

    fun activatePowerUp() {
        val ctrl = powerUpController ?: return
        if (ctrl.activate()) {
            val activeNow = ctrl.state.active
            if (activeNow != lastActivePowerUpKind) {
                lastActivePowerUpKind = activeNow
                de.trailscape.app.indoor.godot.GodotWorldBridge.enqueuePowerUp(activeNow?.name ?: "NONE")
            }
            activeRuntime?.setPowerUpModifiers(ctrl.currentModifiers())
            de.trailscape.app.indoor.IndoorGameAudio.playPowerUpSound()
            republishRide()
        }
    }

    fun sendRideOn() {
        val now = clock()
        rideOnUntilMs = now + 2500L
        de.trailscape.app.indoor.IndoorGameAudio.playRideOnSend()
        de.trailscape.app.indoor.godot.GodotWorldBridge.enqueueRideOn()
        republishRide()

        val responderName = pacerSim?.let { it.tier.label(true).substringBefore(" ·") }
            ?: _ride.value?.session?.distM?.let { ambientPeloton?.pickRideOnResponder(it) }
        if (responderName != null && now - lastRideOnReturnMs >= 15_000L) {
            lastRideOnReturnMs = now
            scope.launch {
                kotlinx.coroutines.delay(1200L)
                val rsSession = activeRuntime?.state?.value?.session ?: return@launch
                if (rsSession.phase != IndoorPhase.RUNNING) return@launch
                progressionTracker?.awardBonus(
                    nowMs = rsSession.nowMs,
                    xp = 0L,
                    drops = 15L,
                    toast = texts.rideOnReturnToast(responderName, 15L),
                )
                de.trailscape.app.indoor.IndoorGameAudio.playRideOnReturn()
                de.trailscape.app.indoor.godot.GodotWorldBridge.enqueueRideOn()
                republishRide()
            }
        }
    }

    fun selectPacer(tier: de.trailscape.core.indoor.PacerTier?) {
        _selectedPacer.value = tier
    }

    fun selectLibraryWorkout(workout: de.trailscape.core.indoor.LibraryWorkout, german: Boolean) {
        _selectedLibraryWorkout.value = workout
        val erg = workout.toErgWorkout(german)
        ergWorkout = erg
        _route.update { cur ->
            cur.copy(
                mode = IndoorMode.ERG,
                ergTitle = erg.title,
                ergMinutes = (erg.totalS + 30) / 60,
            )
        }
    }

    /**
     * Waehlt [workout] fuer den ERG-Modus und startet die Indoor-Fahrt direkt
     * (oder leitet zuerst in „Trainer koppeln“, falls noch kein Trainer bereit ist).
     */
    fun startErgWorkout(workout: de.trailscape.core.indoor.LibraryWorkout, german: Boolean) {
        when (_stage.value) {
            IndoorStage.RIDE -> return
            IndoorStage.WORLD -> {
                cancelRunningWorldJob()
                serverController.close()
                _stage.value = IndoorStage.ROUTE
            }
            IndoorStage.PREVIEW -> {
                closePreview()
                _stage.value = IndoorStage.ROUTE
            }
            IndoorStage.SUMMARY -> {
                _summary.value = null
                pendingRide = null
                _stage.value = IndoorStage.ROUTE
            }
            IndoorStage.PAIR, IndoorStage.SETTINGS -> {
                pendingAfterPair = null
                _pairFromRideFlow.value = false
                _stage.value = IndoorStage.ROUTE
            }
            IndoorStage.ROUTE -> Unit
        }
        selectLibraryWorkout(workout, german)
        val cur = _route.value
        if (cur.selected == null) {
            val fallback = cur.options.firstOrNull { it is IndoorRouteOption.Catalog }
                ?: cur.options.firstOrNull()
                ?: IndoorRouteOption.TestWorld
            selectRoute(fallback)
        }
        if (trainerIssue() != null) {
            openPairFromRideFlow(PendingAfterPair.START_ERG)
        } else {
            continueFromRoute()
        }
    }

    /** Was sich waehrend der Fahrt nicht aus der Laufzeit ergibt. */
    private data class RideStatic(
        val routeName: String,
        val trainerName: String,
        val profile: IndoorProfileUi?,
        val camera: CameraMode,
        val demoPowerW: Int?,
        val demoCadenceRpm: Int?,
        val ghostLabel: String?,
        val ergTitle: String?,
        val attribution: List<de.trailscape.core.indoor.world.WorldAttribution>,
        val mode: IndoorMode,
        /** Die ERG-Einheit dieser Fahrt (fuer das Ende-Angebot), `null` in SIM. */
        val dayWorkout: ErgWorkout? = null,
        /** Schluessel der gemerkten Stelle dieser Strecke, `null` = nicht merken. */
        val resumeKey: String? = null,
        /** Angebot „Weiter bei km …" (bis zum ersten Tritt). */
        val resumeM: Double? = null,
        val startMaxM: Double = 0.0,
        val routeLengthM: Double = 0.0,
        val routeIsLoop: Boolean = false,
        /** Der Mitfahrer ist die eigene Aussenfahrt ([IndoorGhostOption.PastRide]). */
        val ghostOutdoor: Boolean = false,
        /** Die Fahrt gehoert zum offenen Raum: Start bei 0, gehalten bis zum gemeinsamen Start. */
        val roomRide: Boolean = false,
        /** Normierte 2D-Minimap-Punkte `(x, y)` in `[0..1]`. */
        val minimapPoints: List<Pair<Float, Float>> = emptyList(),
        /** Aktive Atmosphaere-/Wetter-Voreinstellung in der 3D-Ansicht. */
        val atmosphere: IndoorAtmosphere = IndoorAtmosphere.DAY,
        /** Prozedurale Fahrgeraeusch-Synthese aktiv (`IndoorSoundEngine`). */
        val soundEnabled: Boolean = true,
        /** Fahrt laeuft ueber einen reinen BLE-Leistungsmesser. */
        val isPowerMeterSource: Boolean = false,
        /** Stabiler Streckenschluessel (`testwelt`, `ride:<id>`, `catalog:<id>`, `generated:<seed>`). */
        val routeKey: String = "",
        /** Berechnete Gold-/Silber-/Bronze-Zeiten je Segment-ID. */
        val segmentTargetsById: Map<String, de.trailscape.core.indoor.SegmentRivalTargets> = emptyMap(),
    )

    init {
        this.scope.launch {
            devices.collect { map ->
                remembered = map
                publishPair()
            }
        }
        // Einheit des Tages: Ist die fuer sie geladene Katalogstrecke bereit,
        // geht es ohne weitere Auswahl weiter; neue Metadaten (Groesse/Vorschau)
        // uebernimmt die Karte auch nachtraeglich.
        this.scope.launch {
            catalog.collect { c ->
                val offer = _day.value as? IndoorDayUi.Offer
                if (offer != null && c.items.isNotEmpty()) {
                    val byId = c.items.associateBy { it.id }
                    var changed = false
                    val updated = offer.suggestions.map { s ->
                        if (!s.key.startsWith("catalog:")) {
                            s
                        } else {
                            val item = byId[s.key.removePrefix("catalog:")]
                            if (item == null) {
                                s
                            } else {
                                val newPreview = item.previewPath
                                if (item.ready && s.availability == DayRouteAvailability.DOWNLOAD) {
                                    changed = true
                                    s.copy(
                                        availability = DayRouteAvailability.READY,
                                        downloadBytes = null,
                                        previewPath = newPreview,
                                    )
                                } else {
                                    val newBytes = if (s.availability == DayRouteAvailability.DOWNLOAD) item.packageBytes else s.downloadBytes
                                    if (newBytes != s.downloadBytes || newPreview != s.previewPath) {
                                        changed = true
                                        s.copy(downloadBytes = newBytes, previewPath = newPreview)
                                    } else {
                                        s
                                    }
                                }
                            }
                        }
                    }
                    if (changed) _day.value = offer.copy(suggestions = updated)
                }
                val id = dayAwaitingCatalog ?: return@collect
                val item = c.items.firstOrNull { it.id == id } ?: return@collect
                when {
                    item.ready -> {
                        dayAwaitingCatalog = null
                        if (_stage.value == IndoorStage.ROUTE) {
                            val p = _pair.value
                            if (indoorTrainerIssue(p, p.bluetoothOn, p.permissionGranted) != null) {
                                openPairFromRideFlow(PendingAfterPair.DAY_SUGGESTION)
                            } else {
                                rideDayOn(
                                    IndoorRouteOption.Catalog(id, item.name.pick(texts.languageTag()), item.distanceKm, item.ascentM),
                                    "catalog:$id",
                                )
                            }
                        }
                    }
                    item.state is IndoorCatalogState.Failed -> dayAwaitingCatalog = null
                    else -> Unit
                }
            }
        }
    }

    // -----------------------------------------------------------------------
    // 1. Koppeln
    // -----------------------------------------------------------------------

    /** Schalter „Demo-Trainer" — gemerkt in den Einstellungen. */
    fun setDemoTrainer(enabled: Boolean) {
        runCatching { store.setString(KEY_DEMO_TRAINER, enabled.toString()) }
        _pair.update { it.copy(demoTrainer = enabled) }
    }

    /** Schalter „Leistungsmesser als Trainer nutzen“ — gemerkt in den Einstellungen. */
    fun setUsePowerMeterAsTrainer(enabled: Boolean) {
        runCatching { store.setString(KEY_USE_POWER_METER_AS_TRAINER, enabled.toString()) }
        _pair.update { it.copy(usePowerMeterAsTrainer = enabled, pairedPowerMeterName = powerMeterName()) }
    }

    /**
     * Kettenblatt am Trainer in Zaehnen — gemerkt in den Einstellungen und auf
     * [CHAINRING_MIN_TEETH]..[CHAINRING_MAX_TEETH] begrenzt. Bezug der
     * virtuellen Gaenge: `RiderSetup.realGearRatio = Kettenblatt / ZWIFT_COG_TEETH`.
     */
    fun setFeelResistance(value: Double) = feelController.setResistance(value)

    fun setFeelSurfaceStrength(value: Double) = feelController.setSurfaceStrength(value)

    /** „Zuruecksetzen“: Fahrgefuehl wieder wie heute (Faktoren 1,0). */
    fun resetFeel() = feelController.reset()

    /**
     * Startet den gefuehrten Abgleich „Fahrgefuehl einstellen“: eine Fahrt auf
     * der ebenen Teststrecke ([flatCalibrationRoute]) ohne 3D-Ansicht, im
     * passenden Gang, ohne Speichern. Braucht einen echten Trainer — der
     * Demo-Trainer treibt kein Messgeraet an.
     */
    fun startCalibration() {
        if (activeRuntime != null || _pair.value.demoTrainer || _pair.value.trainerName == null) return
        val route = flatCalibrationRoute()
        calibrationRequested = true
        resetWorld()
        baseRoute = route
        routeName = route.name
        startRide(withWorld = false)
    }

    /** Vorschlag annehmen. */
    fun acceptCalibration() = feelController.acceptSuggestion()

    /** „Fertig“ vor Ablauf des Messfensters. */
    fun finishCalibrationNow() = feelController.finishCalibrationNow()

    /** Beendet den Abgleich (nach Annehmen, Ablehnen oder Abbrechen) und kehrt zu den Einstellungen zurueck. Nichts wird als Tour gespeichert. */
    fun leaveCalibration() {
        val runtime = activeRuntime
        feelController.endCalibration()
        calibrationRequested = false
        if (runtime == null) {
            segmentTracker = null
            _ride.value = null
            rideStatic = null
            _stage.value = IndoorStage.SETTINGS
            return
        }
        if (finishing) return
        finishing = true
        scope.launch {
            runtime.finish()
            feelController.endRide()
            rideCollectJob?.cancel()
            rideCollectJob = null
            activeRuntime = null
            endBackgroundRide()
            journal?.discard()
            segmentTracker = null
            _ride.value = null
            rideStatic = null
            pendingRide = null
            resetWorld()
            finishing = false
            _stage.value = IndoorStage.SETTINGS
        }
    }

    fun setChainringTeeth(teeth: Int) {
        val clamped = teeth.coerceIn(CHAINRING_MIN_TEETH, CHAINRING_MAX_TEETH)
        runCatching { store.setString(KEY_CHAINRING_TEETH, clamped.toString()) }
        _pair.update { it.copy(chainringTeeth = clamped) }
    }

    /**
     * Gangtabelle der virtuellen Gaenge (`RiderSetup.gearTable`) — gemerkt in
     * den Einstellungen; gespeichert wird der Enum-Name.
     */
    fun setGearTable(table: VirtualGearTable) {
        runCatching { store.setString(KEY_GEAR_TABLE, table.name) }
        _pair.update { it.copy(gearTable = table) }
    }

    /**
     * Tageszeit der 3D-Welt — gemerkt in den Einstellungen (Enum-Name). Gilt ab
     * der naechsten Fahrt; waehrend einer Fahrt sofort.
     */
    fun setTimeOfDay(choice: IndoorTimeOfDay) {
        runCatching { store.setString(KEY_TIME_OF_DAY, choice.name) }
        _pair.update { it.copy(timeOfDay = choice) }
        atmosphereManualOverride = false
        rideStatic = rideStatic?.copy(atmosphere = IndoorAtmosphere.DAY)
        (_renderer.value as? GodotWorldRenderer)?.let { r ->
            indoorCatching(IndoorPart.RENDER) { r.setSkyMode("STATIC") }
            indoorCatching(IndoorPart.RENDER) { r.setWeather(rain = false, gravel = false, snow = false) }
        }
        applySky(force = true)
    }

    /**
     * Andere Radfahrer in der 3D-Welt anzeigen — gemerkt in den Einstellungen. Rein dekorativ;
     * waehrend einer Fahrt sofort.
     */
    fun setOtherRiders(enabled: Boolean) {
        runCatching { store.setString(KEY_OTHER_RIDERS, enabled.toString()) }
        _pair.update { it.copy(otherRiders = enabled) }
        _renderer.value?.let { r -> indoorCatching(IndoorPart.RENDER) { r.setOtherRidersEnabled(enabled) } }
    }

    /** Schalter „Einblendungen auf der Strecke" (Bergwertung, Kilometer im HUD). */
    fun setTrailOverlays(enabled: Boolean) {
        IndoorTrailController.writeOverlays(store, enabled)
        _pair.update { it.copy(trailOverlays = enabled) }
        republishRide()
    }

    /** Schalter „Realistische Rad-Physik" — wirkt ab der naechsten Fahrt und auf Zeit-Schaetzungen. */
    fun setRealisticBikePhysics(enabled: Boolean) {
        BikePhysicsPrefs.write(store, enabled)
        _pair.update { it.copy(realisticBikePhysics = enabled) }
        refreshCatalogExtrasAsync()
    }

    /** Ruestet ein empfohlenes Rad aus der 1-Tipp-Karte sofort in der Garage aus. */
    fun equipRecommendedBike(bike: GarageCatalog.BikeSpec) {
        val updated = GarageCatalog.applyBike(loadActiveAvatar(), bike)
        avatarStore.save(updated)
        _avatar.value = updated
        refreshCatalogExtrasAsync()
    }

    /** Laedt Avatar und Physik-Einstellung nach (z. B. nach Rueckkehr aus der Garage). */
    fun refreshGaragePreferences() {
        val latestAvatar = loadActiveAvatar()
        val realistic = readRealisticBikePhysics()
        val changed = latestAvatar != _avatar.value || realistic != _pair.value.realisticBikePhysics
        _avatar.value = latestAvatar
        _pair.update { it.copy(realisticBikePhysics = realistic) }
        if (changed && routeOptionsRequested) refreshCatalogExtrasAsync()
    }

    private fun refreshCatalogExtrasAsync() {
        scope.launch {
            _catalogExtras.value = withContext(io) { readCatalogExtras() }
        }
    }

    private fun loadActiveAvatar(): RiderAvatar = when {
        avatarStore.hasSaved() -> avatarStore.load()
        else -> runCatching { avatarJson()?.let(RiderAvatar::parse) }.getOrNull() ?: RiderAvatar.DEFAULT
    }

    private fun readRealisticBikePhysics(): Boolean = BikePhysicsPrefs.read(store)

    private fun readOtherRiders(): Boolean = runCatching { store.getString(KEY_OTHER_RIDERS) != "false" }.getOrDefault(true)

    /**
     * Schalter „Im Hintergrund weiterfahren" — gemerkt in den Einstellungen,
     * gilt ab der naechsten Fahrt (docs/indoor/hintergrund.md).
     */
    fun setBackgroundRide(enabled: Boolean) {
        runCatching { store.setString(KEY_BACKGROUND_RIDE, enabled.toString()) }
        _backgroundRide.value = enabled
    }

    private fun readBackgroundRide(): Boolean =
        runCatching { store.getString(KEY_BACKGROUND_RIDE) != "false" }.getOrDefault(true)

    /** Die Fahrt laeuft im Vordergrunddienst weiter, wenn die App geht. */
    private val runsInBackground: Boolean
        get() = hostRide?.let { !it.serviceFailed } ?: false

    /**
     * Grafikstufe der 3D-Ansicht — gemerkt in den Einstellungen; waehrend einer Fahrt sofort.
     * Standard laesst die Darstellung wie bisher bei der Voreinstellung der Weltqualitaet.
     */
    fun setGraphics(graphics: de.trailscape.core.indoor.world.IndoorGraphics) {
        runCatching { store.setString(KEY_GRAPHICS, graphics.name) }
        _pair.update { it.copy(graphics = graphics) }
        _renderer.value?.let { r -> indoorCatching(IndoorPart.RENDER) { applyGraphics(r) } }
    }

    private fun readGraphics(): de.trailscape.core.indoor.world.IndoorGraphics =
        runCatching { de.trailscape.core.indoor.world.IndoorGraphics.fromNameOrNull(store.getString(KEY_GRAPHICS)) }.getOrNull()
            ?: de.trailscape.core.indoor.world.IndoorGraphics.STANDARD

    /**
     * Zuletzt an die Darstellung gegebene Stufe (`null` = neue Fahrt). Standard ergibt genau
     * die Voreinstellung, die `loadWorld` ohnehin setzt (`RenderSettings.forQuality`).
     */
    private var graphicsApplied: de.trailscape.core.indoor.world.IndoorGraphics? = null

    private fun applyGraphics(r: de.trailscape.core.indoor.world.WorldRenderer) {
        val g = _pair.value.graphics
        if (g == de.trailscape.core.indoor.world.IndoorGraphics.STANDARD && graphicsApplied == g) return
        val q = rendererWorldQuality ?: de.trailscape.core.indoor.world.IndoorQuality.MEDIUM
        r.setSettings(de.trailscape.core.indoor.world.RenderTiers.settingsFor(g, q))
        graphicsApplied = g
    }

    private var rendererWorldQuality: de.trailscape.core.indoor.world.IndoorQuality? = null

    /**
     * Uebernimmt den aktuellen Bluetooth-/Berechtigungsstand der Oberflaeche,
     * damit `BLUETOOTH_OFF` / `NO_PERMISSION` bei gemerktem Trainer den Fluss
     * in „Trainer koppeln" statt in die Fahrt leiten.
     */
    fun updateBluetoothState(bluetoothOn: Boolean, permissionGranted: Boolean) {
        _pair.update {
            if (it.bluetoothOn == bluetoothOn && it.permissionGranted == permissionGranted) {
                it
            } else {
                it.copy(bluetoothOn = bluetoothOn, permissionGranted = permissionGranted)
            }
        }
    }

    private fun trainerIssue(): IndoorTrainerIssue? {
        val p = _pair.value
        return indoorTrainerIssue(p, p.bluetoothOn, p.permissionGranted)
    }

    /**
     * Zurueck von „Trainer koppeln" zur Startseite und die Strecken neu lesen
     * (nur wenn der Trainer fahrbereit ist; sonst bleibt die Seite offen).
     * Kam der Nutzer aus dem Fahrt-Ablauf (z. B. Tageskarte), wird dieser
     * nahtlos fortgesetzt.
     */
    fun continueFromPair() {
        if (trainerIssue() != null) return
        val after = pendingAfterPair
        pendingAfterPair = null
        _pairFromRideFlow.value = false
        _stage.value = IndoorStage.ROUTE
        when (after) {
            null -> loadRouteOptions()
            PendingAfterPair.DAY_SUGGESTION ->
                if (routeOptionsRequested && !_route.value.loadingOptions && _day.value is IndoorDayUi.Offer) {
                    rideDaySuggestion()
                } else {
                    pendingDayStartKey = (_day.value as? IndoorDayUi.Offer)?.current?.key ?: preferredDayKey
                    loadRouteOptions()
                }
            PendingAfterPair.DAY_GENERATED ->
                if (routeOptionsRequested && !_route.value.loadingOptions && _day.value is IndoorDayUi.Offer) {
                    rideDayGenerated()
                } else {
                    pendingDayStartKey = INDOOR_DAY_GENERATED_KEY
                    loadRouteOptions()
                }
            PendingAfterPair.START_ERG -> continueFromRoute()
        }
    }

    /** Nebenseite „Trainer koppeln" (von der Startseite). */
    fun openPair() {
        if (_stage.value == IndoorStage.ROUTE) {
            pendingAfterPair = null
            _pairFromRideFlow.value = false
            _stage.value = IndoorStage.PAIR
        }
    }

    private fun openPairFromRideFlow(kind: PendingAfterPair) {
        if (_stage.value != IndoorStage.ROUTE) return
        pendingAfterPair = kind
        _pairFromRideFlow.value = true
        _stage.value = IndoorStage.PAIR
    }

    /** Nebenseite „Einstellungen" (von der Startseite). */
    fun openSettings() {
        if (_stage.value == IndoorStage.ROUTE) _stage.value = IndoorStage.SETTINGS
    }

    /** Nebenseite schliessen — zurueck zur Startseite, die Auswahl bleibt. */
    fun closeSubPage() {
        if (_stage.value == IndoorStage.PAIR || _stage.value == IndoorStage.SETTINGS) {
            if (_stage.value == IndoorStage.PAIR) {
                pendingAfterPair = null
                _pairFromRideFlow.value = false
            }
            _stage.value = IndoorStage.ROUTE
        }
    }

    private fun readDemoFlag(): Boolean = runCatching { store.getString(KEY_DEMO_TRAINER) == "true" }.getOrDefault(false)

    private fun readUsePowerMeterFlag(): Boolean = runCatching { store.getString(KEY_USE_POWER_METER_AS_TRAINER) == "true" }.getOrDefault(false)

    private fun readChainringTeeth(): Int =
        runCatching { store.getString(KEY_CHAINRING_TEETH)?.trim()?.toIntOrNull() }.getOrNull()
            ?.coerceIn(CHAINRING_MIN_TEETH, CHAINRING_MAX_TEETH)
            ?: CHAINRING_DEFAULT_TEETH

    private fun readTimeOfDay(): IndoorTimeOfDay =
        runCatching { IndoorTimeOfDay.fromName(store.getString(KEY_TIME_OF_DAY)) }.getOrDefault(IndoorTimeOfDay.AUTO)

    /** Wann der Himmel zuletzt gesetzt wurde (Wanduhr), fuer das Nachfuehren bei „Automatisch“. */
    private var skySetAtMs = Long.MIN_VALUE
    private var skyOrigin: GeoOrigin? = null
    private var atmosphereManualOverride = false

    /**
     * Setzt den Himmel der laufenden Darstellung aus der gewaehlten Tageszeit
     * und dem Ort der Welt. Ohne [force] nur, wenn „Automatisch“ gewaehlt ist
     * und der letzte Stand mindestens [SKY_REFRESH_MS] alt ist (die Sonne
     * wandert waehrend langer Fahrten mit).
     */
    private fun applySky(force: Boolean) {
        val r = _renderer.value ?: return
        val origin = skyOrigin ?: return
        val choice = _pair.value.timeOfDay
        val now = wallClock()
        if (!force && (atmosphereManualOverride || choice != IndoorTimeOfDay.AUTO || now - skySetAtMs < SKY_REFRESH_MS)) return
        skySetAtMs = now
        indoorCatching(IndoorPart.RENDER) {
            r.setSky(IndoorDaylight.skySetting(choice, now, origin.lat, origin.lon))
        }
    }

    private fun readGearTable(): VirtualGearTable =
        runCatching { store.getString(KEY_GEAR_TABLE)?.trim() }.getOrNull()
            ?.let { name -> VirtualGearTable.entries.firstOrNull { it.name == name } }
            ?: VirtualGearTable.EVEN

    private fun publishPair() {
        val trainer = remembered[IndoorDeviceRole.TRAINER]
        val shifter = remembered[IndoorDeviceRole.SHIFTER]
        val pm = powerMeterName()
        _pair.update {
            it.copy(
                trainerName = trainer?.let { d -> d.name ?: d.address },
                shifterName = shifter?.let { d -> d.name ?: d.address },
                pairedPowerMeterName = pm,
            )
        }
    }

    // -----------------------------------------------------------------------
    // 2. Strecke und Modus
    // -----------------------------------------------------------------------

    private var routeOptionsRequested = false

    /**
     * Beim Oeffnen der Startseite: die Strecken lesen, falls das noch nicht
     * geschah (nach einer Drehung nicht noch einmal).
     */
    fun ensureRouteOptions() {
        if (!routeOptionsRequested) loadRouteOptions()
    }

    /**
     * Der Indoor-Tab kommt (wieder) nach vorn. Sein ViewModel lebt ueber
     * Tab-Wechsel hinweg — anders als der gepushte Ablauf, der bei jedem
     * Oeffnen neu entsteht. Deshalb hier neu lesen, was sich inzwischen
     * geaendert haben kann: die Indoor-Einstellungen (sie werden unter
     * „Einstellungen → Indoor" von einem eigenen ViewModel geschrieben), das
     * Fahrgefuehl, die Strecken (neue Tour, neuer Plan) und die Einheit des
     * Tages. Nur auf der Startseite und nie waehrend einer Fahrt.
     */
    fun refreshHome() {
        if (_stage.value != IndoorStage.ROUTE || activeRuntime != null) {
            ensureRouteOptions()
            return
        }
        _avatar.value = loadActiveAvatar()
        _pair.update {
            it.copy(
                demoTrainer = readDemoFlag(),
                chainringTeeth = readChainringTeeth(),
                gearTable = readGearTable(),
                timeOfDay = readTimeOfDay(),
                otherRiders = readOtherRiders(),
                trailOverlays = IndoorTrailController.readOverlays(store),
                graphics = readGraphics(),
                realisticBikePhysics = readRealisticBikePhysics(),
                usePowerMeterAsTrainer = readUsePowerMeterFlag(),
                pairedPowerMeterName = powerMeterName(),
            )
        }
        _backgroundRide.value = readBackgroundRide()
        feelController.reload()
        loadRouteOptions()
    }

    /**
     * Liest die waehlbaren Strecken: Testwelt, gespeicherte Planungen und
     * gefahrene Touren. **Indoor-Fahrten sind keine Strecke** — ihre Punkte
     * sind die virtuelle Spur einer anderen Strecke, niemand war dort.
     */
    fun loadRouteOptions() {
        routeOptionsRequested = true
        _route.update { it.copy(loadingOptions = true) }
        catalogController.load()
        challengeController.refresh()
        scope.launch {
            val (saved, erg) = withContext(io) { savedOptions() to computeErg() }
            catalogController.awaitDiskLoad()
            val activeErg = if (_selectedLibraryWorkout.value != null && ergWorkout != null) ergWorkout else erg
            ergWorkout = activeErg
            _catalogExtras.value = withContext(io) { readCatalogExtras() }
            launchDaySearch()
            val ghostWatts = defaultGhostWatts()
            _route.update { current ->
                val options = listOf<IndoorRouteOption>(IndoorRouteOption.TestWorld) + saved
                val selected = current.selected?.let { sel -> options.firstOrNull { it.key == sel.key } }
                    ?: current.selected as? IndoorRouteOption.Catalog
                    ?: current.selected as? IndoorRouteOption.Generated
                val mode = when {
                    activeErg == null -> IndoorMode.SIM
                    _selectedLibraryWorkout.value != null -> IndoorMode.ERG
                    else -> current.mode
                }
                current.copy(
                    options = options,
                    selected = selected,
                    mode = mode,
                    ergTitle = activeErg?.title,
                    ergMinutes = activeErg?.let { (it.totalS + 30) / 60 },
                    ghostPastRideAvailable = isPastRideAvailable(selected),
                    ghost = sanitizeGhost(current.ghost, selected),
                    defaultGhostWatts = ghostWatts,
                    loadingOptions = false,
                )
            }
            applyPreferredRide()
            tryConsumePendingDayStart()
        }
    }

    private fun readCatalogExtras(): IndoorCatalogExtras = runCatching {
        IndoorCatalogExtras(
            rider = catalogRiderOf(profile(), loadActiveAvatar(), readRealisticBikePhysics()),
            rides = catalogRideRecordsOf(rideStorage.listSummaries().summaries),
        )
    }.getOrDefault(IndoorCatalogExtras())

    /**
     * „Indoor fahren" in der Tourdetailansicht (docs/indoor/app.md, „Drinnen
     * nachfahren"): waehlt die Tour [rideId] auf der Startseite vor, im Modus
     * „Frei fahren"; bei einer gefahrenen Tour (keine Planung) faehrt die
     * Aussenfahrt als Mitfahrer mit. Alles Weitere — Trainer, „Wird einmal
     * vorbereitet", „Fahren" — laeuft ueber die Startseite wie bei jeder
     * anderen Wahl. Kennt die Liste die Tour nicht (z. B. unter zwei Punkten),
     * bleibt die Startseite ohne Wahl.
     */
    fun preferRide(rideId: String) {
        preferredRideId = rideId
        if (routeOptionsRequested && !_route.value.loadingOptions) applyPreferredRide()
    }

    private fun applyPreferredRide() {
        val id = preferredRideId ?: return
        preferredRideId = null
        val option = _route.value.options.firstOrNull { it is IndoorRouteOption.Saved && it.rideId == id } as? IndoorRouteOption.Saved
            ?: return
        selectRoute(option)
        setMode(IndoorMode.SIM)
        setGhost(if (option.planned) IndoorGhostOption.None else IndoorGhostOption.PastRide(option.rideId, ""))
    }

    private fun savedOptions(): List<IndoorRouteOption.Saved> {
        val summaries = runCatching { rideStorage.listSummaries().summaries }.getOrDefault(emptyList())
        _rideSummaries.value = summaries
        val worldByRideId = runCatching {
            worlds.listWorlds()
                .filter { it.complete }
                .mapNotNull { info -> info.source?.rideId?.let { it to info } }
                .toMap()
        }.getOrDefault(emptyMap())
        val rider = runCatching {
            catalogRiderOf(profile(), loadActiveAvatar(), readRealisticBikePhysics())
        }.getOrDefault(de.trailscape.core.indoor.catalog.CatalogRider.NEUTRAL)
        return summaries
            .filter { !it.indoor && it.pointCount >= 2 }
            .sortedByDescending { it.createdAt }
            .map { s ->
                val durationS = s.stats.movingTimeS
                    ?: s.stats.durationS
                    ?: estimateCatalogRideSeconds(s.stats.distanceKm * 1000.0, s.stats.ascentM, null, emptyMap(), rider)
                val worldInfo = worldByRideId[s.id]
                val gravelRatio = worldInfo?.manifest?.track?.let { track ->
                    BikePhysicsMapper.gravelRatioOf(track.surfaces, track.lengthM)
                } ?: 0.0
                IndoorRouteOption.Saved(
                    rideId = s.id,
                    name = s.name,
                    distanceKm = s.stats.distanceKm,
                    ascentM = s.stats.ascentM,
                    createdAt = s.createdAt,
                    planned = s.planned,
                    hasWorld = worldInfo != null,
                    durationS = durationS,
                    gravelRatio = gravelRatio,
                )
            }
    }

    suspend fun routePreviewPoints(rideId: String): List<Float> {
        previewPointsCache[rideId]?.let { return it }
        val points = withContext(io) {
            runCatching {
                val ride = rideStorage.loadRide(rideId) ?: return@runCatching emptyList()
                indoorRoutePolyline(ride.points)
            }.getOrDefault(emptyList())
        }
        if (points.isNotEmpty()) previewPointsCache[rideId] = points
        return points
    }

    /**
     * Die Einheit des Tages als ERG-Einheit — `null`, wenn es keine passende
     * gibt. Mit Tagesentscheidung ([today]) die von der Tagesform gedaempfte
     * Einheit ([indoorDayPlanOf]): dieselbe, die die Karte „Einheit des Tages"
     * anbietet; am Ruhetag keine, an einem Tag ohne Planeinheit die lockere Runde.
     */
    private fun computeErg(): ErgWorkout? {
        val plan = computeDayPlan()
        dayPlan = plan
        if (plan != null) return plan.workout
        val p = runCatching { plan() }.getOrNull() ?: return null
        val session = runCatching { sessionsForDay(p, wallClock()) }.getOrNull()
            ?.firstOrNull { !it.isEvent } ?: return null
        val title = runCatching { sessionTitle(session, coreTexts()) }.getOrElse { session.title }
        return indoorCatching(IndoorPart.CORE) { parts.ergWorkout(session, title) }.getOrNull()
    }

    private fun computeDayPlan(): IndoorDayPlan? {
        val t = runCatching { today() }.getOrNull() ?: return null
        return runCatching {
            indoorDayPlanOf(
                today = t,
                parts = parts,
                profile = profile(),
                plannedTitle = { d -> d.planned?.let { s -> runCatching { sessionTitle(s, coreTexts()) }.getOrElse { s.title } } },
                easyTitle = texts.dayEasyTitle(),
            )
        }.getOrNull()
    }

    /** Sucht die Strecken zur Einheit des Tages (im Hintergrund) und zeigt die Karte. */
    private fun launchDaySearch() {
        val plan = dayPlan
        val finder = dayFinder
        if (plan == null || finder == null) {
            _day.value = null
            pendingDayStartKey = null
            return
        }
        val first = indoorDayUiOf(plan, emptyList())
        if (first !is IndoorDayUi.Offer) {
            _day.value = first
            pendingDayStartKey = null
            return
        }
        if (_day.value !is IndoorDayUi.Offer) _day.value = IndoorDayUi.Loading
        scope.launch {
            val (matches, genReady) = withContext(io) {
                runCatching { finder.rank(plan, texts.testWorldName(), texts.languageTag(), texts.dayPlanName()) }.getOrDefault(emptyList()) to
                    generatedReady(plan)
            }
            if (dayPlan !== plan) return@launch
            dayMatches = matches
            val items = catalog.value.items
            val bytes = items.associate { it.id to it.packageBytes }
            val previews = items.associate { it.id to it.previewPath }
            val ui = indoorDayUiOf(
                plan,
                matches,
                generatedReady = genReady,
                previewPathFor = { id -> previews[id] },
            ) { id -> bytes[id] }
            val previous = (_day.value as? IndoorDayUi.Offer)?.current?.key
            val prev = _day.value as? IndoorDayUi.Offer
            val shown = (ui as? IndoorDayUi.Offer)?.let { offer ->
                when {
                    preferredDayKey != null -> offer.showing(preferredDayKey)
                    prev?.path == IndoorDayPath.GENERATED && offer.generated != null -> offer.copy(path = IndoorDayPath.GENERATED)
                    else -> offer.showing(previous)
                }
            }
            preferredDayKey = null
            _day.value = shown ?: ui
            tryConsumePendingDayStart()
        }
    }

    /** Von „Heute": diesen Vorschlag vorauswaehlen, sobald die Karte steht. */
    fun preferDaySuggestion(key: String?) {
        val offer = _day.value as? IndoorDayUi.Offer
        if (offer != null) _day.value = offer.showing(key) else preferredDayKey = key
    }

    /** Von „Heute": diesen Vorschlag direkt starten, sobald Einheit und Strecken bereit sind. */
    fun startDaySuggestion(key: String) {
        preferredDayKey = key
        pendingDayStartKey = key
        tryConsumePendingDayStart()
    }

    private fun tryConsumePendingDayStart() {
        val key = pendingDayStartKey ?: return
        if (_stage.value != IndoorStage.ROUTE || _route.value.loadingOptions) return
        val dayUi = _day.value
        if (dayUi == null || dayUi is IndoorDayUi.Rest || dayUi is IndoorDayUi.Event) {
            pendingDayStartKey = null
            return
        }
        val offer = dayUi as? IndoorDayUi.Offer ?: return
        pendingDayStartKey = null
        val shown = offer.showing(key)
        when {
            key == INDOOR_DAY_GENERATED_KEY && shown.generated != null -> {
                _day.value = shown
                rideDayGenerated()
            }
            shown.current?.key == key -> {
                _day.value = shown
                rideDaySuggestion()
            }
        }
    }

    /** Ob die generierte Welt zur Einheit [plan] schon gebaut auf dem Geraet liegt (blockierend). */
    private fun generatedReady(plan: IndoorDayPlan): Boolean = runCatching {
        val profile = de.trailscape.core.indoor.dayGeneratedProfile(plan.goal!!)
        val wp = generatedWorlds.plan(profile, quality, "")
        worlds.get(wp.worldId)?.complete == true
    }.getOrDefault(false)

    /** Weg der Karte: echte Strecke oder generierte Welt. */
    fun setDayPath(path: IndoorDayPath) {
        (_day.value as? IndoorDayUi.Offer)?.let { if (it.generated != null) _day.value = it.copy(path = path) }
    }

    /**
     * „Fahren"/„Welt bauen" auf dem Weg „Generierte Welt": Zielprofil aus der
     * Einheit, ERG-Modus, weiter zu „Welt laden" (bereit → direkt in die Fahrt).
     */
    fun rideDayGenerated() {
        if (trainerIssue() != null) {
            openPairFromRideFlow(PendingAfterPair.DAY_GENERATED)
            return
        }
        val goal = dayPlan?.goal ?: return
        val profile = runCatching { de.trailscape.core.indoor.dayGeneratedProfile(goal) }.getOrNull() ?: return
        val option = IndoorRouteOption.Generated(profile, texts.dayGeneratedName(dayPlan?.title ?: ""))
        dayStartPick = null
        rideDayOn(option, option.key)
    }

    /** „Andere Strecke": der naechste Vorschlag. */
    fun nextDaySuggestion() {
        (_day.value as? IndoorDayUi.Offer)?.let { _day.value = it.next() }
    }

    /**
     * „Fahren" auf der Karte: waehlt die Strecke, den ERG-Modus und den
     * Startpunkt des Vorschlags und geht weiter — ohne weitere Auswahl. Eine
     * Katalogstrecke wird erst geladen (danach geht es von selbst weiter), eine
     * neue Runde oeffnet die Routensuche ([onPlanRoute]).
     */
    fun rideDaySuggestion() {
        val s = (_day.value as? IndoorDayUi.Offer)?.current ?: return
        val match = dayMatches.firstOrNull { it.candidate.key == s.key }
        dayStartPick = match?.start?.let { st ->
            val len = match.candidate.profile?.lengthM ?: 0.0
            if (st.startM > 0 && len > 0) s.key to st.startM / len else null
        }
        val catalogReady = s.availability == DayRouteAvailability.DOWNLOAD &&
            s.key.startsWith("catalog:") &&
            catalog.value.items.firstOrNull { it.id == s.key.removePrefix("catalog:") }?.ready == true
        val effectiveAvailability = if (catalogReady) DayRouteAvailability.READY else s.availability
        // Ohne fahrbereiten Trainer fuehrt „Fahren" erst zum Koppeln (die
        // Katalogstrecke laedt sich auch ohne Trainer).
        if (trainerIssue() != null &&
            (effectiveAvailability == DayRouteAvailability.READY || effectiveAvailability == DayRouteAvailability.BUILD)
        ) {
            openPairFromRideFlow(PendingAfterPair.DAY_SUGGESTION)
            return
        }
        when (effectiveAvailability) {
            DayRouteAvailability.PLAN -> dayPlan?.planTarget?.let { onPlanRoute(it) }
            DayRouteAvailability.DOWNLOAD -> {
                val id = s.key.removePrefix("catalog:")
                dayAwaitingCatalog = id
                // Die Strecke ist danach in der Liste gewaehlt; unten steht der Fortschritt.
                optionForDayKey(s.key, s.name, match)?.let(::selectRoute)
                downloadCatalog(id)
            }
            DayRouteAvailability.READY, DayRouteAvailability.BUILD -> {
                val option = optionForDayKey(s.key, s.name, match) ?: return
                rideDayOn(option, s.key)
            }
        }
    }

    private fun rideDayOn(option: IndoorRouteOption, key: String) {
        if (ergWorkout == null) return
        if (dayStartPick?.first != key) dayStartPick = null
        selectRoute(option)
        setMode(IndoorMode.ERG)
        continueFromRoute()
    }

    private fun optionForDayKey(key: String, name: String, match: DayRouteMatch?): IndoorRouteOption? = when {
        key == IndoorRouteOption.TestWorld.key -> IndoorRouteOption.TestWorld
        key.startsWith("ride:") -> _route.value.options.firstOrNull { it.key == key }
        key.startsWith("catalog:") -> IndoorRouteOption.Catalog(
            catalogId = key.removePrefix("catalog:"),
            name = name,
            distanceKm = (match?.candidate?.profile?.lengthM ?: 0.0) / 1000.0,
            ascentM = match?.candidate?.profile?.ascentM ?: 0.0,
        )
        else -> null
    }

    private fun defaultGhostWatts(): Int {
        val ftp = runCatching { profile().eftpW }.getOrNull() ?: return DEFAULT_GHOST_WATTS
        return ((ftp * GHOST_FTP_FRACTION / 5.0).roundToInt() * 5).coerceIn(50, 500)
    }

    private fun isPastRideAvailable(option: IndoorRouteOption?): Boolean =
        option is IndoorRouteOption.Saved && !option.planned

    private fun sanitizeGhost(ghost: IndoorGhostOption, selected: IndoorRouteOption?): IndoorGhostOption = when (ghost) {
        is IndoorGhostOption.PastRide ->
            if (selected is IndoorRouteOption.Saved && !selected.planned && selected.rideId == ghost.rideId) {
                ghost
            } else {
                IndoorGhostOption.None
            }
        is IndoorGhostOption.Challenge ->
            if (challengeController.rideable(ghost.challengeId)?.route?.key == selected?.key) ghost else IndoorGhostOption.None
        else -> ghost
    }

    fun selectRoute(option: IndoorRouteOption) {
        _route.update {
            it.copy(
                selected = option,
                ghostPastRideAvailable = isPastRideAvailable(option),
                ghost = sanitizeGhost(it.ghost, option),
            )
        }
    }

    fun setMode(mode: IndoorMode) {
        if (mode == IndoorMode.ERG && ergWorkout == null) return
        _route.update { it.copy(mode = mode) }
    }

    fun setGhost(ghost: IndoorGhostOption) {
        val selected = _route.value.selected
        val accepted = when (ghost) {
            is IndoorGhostOption.PastRide ->
                if (selected is IndoorRouteOption.Saved && !selected.planned) {
                    IndoorGhostOption.PastRide(selected.rideId, texts.ghostPastRideLabel(selected.createdAt))
                } else {
                    return
                }
            is IndoorGhostOption.ConstantPower -> IndoorGhostOption.ConstantPower(ghost.watts.coerceIn(30, 1000))
            is IndoorGhostOption.Challenge -> {
                val c = challengeController.rideable(ghost.challengeId) ?: return
                if (c.route.key != selected?.key) return
                IndoorGhostOption.Challenge(c.id, c.name.ifBlank { texts.challengeFallbackName() })
            }
            IndoorGhostOption.None -> ghost
        }
        _route.update { it.copy(ghost = accepted) }
    }

    // -----------------------------------------------------------------------
    // Herausforderungen (docs/herausforderung.md)
    // -----------------------------------------------------------------------

    /** Die Strecke zur Herausforderung als Kennung des Teilens; `null` = nicht teilbar (nur bekannte Strecken und die Teststrecke). */
    private fun challengeRefOf(option: IndoorRouteOption): ChallengeRoute? = when (option) {
        IndoorRouteOption.TestWorld -> ChallengeRoute.TestWorld
        is IndoorRouteOption.Catalog -> catalogController.installedWorld(option.catalogId)?.version?.let { routeOfKey(option.key, it) }
        else -> null
    }

    /** Liest die gespeicherten Herausforderungen neu (beim Öffnen der Startseite). */
    fun refreshChallenges() = challengeController.refresh()

    fun deleteChallenge(id: String) {
        challengeController.delete(id)
        _route.update { if ((it.ghost as? IndoorGhostOption.Challenge)?.challengeId == id) it.copy(ghost = IndoorGhostOption.None) else it }
    }

    /** Eine Datei wurde gewählt: prüft sie und zeigt die Vorschau (`null` = nicht lesbar oder zu groß). */
    fun importChallengeFile(bytes: ByteArray?) = challengeController.importBytes(bytes)

    fun confirmChallengeImport() = challengeController.confirmImport()

    fun dismissChallengeImport() = challengeController.dismissImport()

    /**
     * „Gegen <Name> fahren": wählt die Strecke der Herausforderung und sie als
     * Mitfahrer. Nur, wenn die Strecke in der passenden Version bereitliegt.
     *
     * @param routeName Anzeigename der Strecke in der Sprache der Oberfläche.
     */
    fun useChallenge(id: String, routeName: String) {
        val c = challengeController.rideable(id) ?: return
        val option: IndoorRouteOption = _route.value.options.firstOrNull { it.key == c.route.key } ?: when (val r = c.route) {
            ChallengeRoute.TestWorld -> IndoorRouteOption.TestWorld
            is ChallengeRoute.Catalog -> {
                val e = catalogController.entry(r.id) ?: return
                IndoorRouteOption.Catalog(r.id, routeName.ifBlank { e.name.de }, e.lengthM / 1000.0, e.ascentM)
            }
        }
        selectRoute(option)
        setGhost(IndoorGhostOption.Challenge(id, ""))
    }

    /** Öffnet die Vorschau zum Teilen der eben beendeten Fahrt. */
    fun openChallengeShare() = challengeController.openShare(
        route = shareRoute,
        points = pendingRide?.points.orEmpty(),
        ref = shareRef,
        dateIso = rideDateIso,
        reply = challengeOpponent != null,
    )

    fun setChallengeShareName(name: String) = challengeController.setShareName(name)

    fun setChallengeShareDate(include: Boolean) = challengeController.setShareIncludeDate(include)

    fun closeChallengeShare() = challengeController.closeShare()

    // -----------------------------------------------------------------------
    // Raum für Gruppenfahrten (docs/raum-protokoll.md)
    // -----------------------------------------------------------------------

    /** Liest die Sync-Einstellung neu (beim Öffnen der Sicht „Gemeinsam"); ohne Netz. */
    fun refreshRoomServer() {
        roomController?.refreshServer()
    }

    /** Der zuletzt benutzte Anzeigename für den Raum. */
    fun roomSavedName(): String = roomController?.savedName().orEmpty()

    /** Die zuletzt gewählte Einstellung „Leistung zeigen". */
    fun roomSavedSharePower(): Boolean = roomController?.savedSharePower() == true

    /**
     * Die unter „Strecken" gewählte Strecke als Strecke eines neuen Raums;
     * `null` = keine gewählt oder nicht teilbar (nur bekannte Strecken, die auf
     * dem Gerät liegen, und die Teststrecke — eigene Touren kennt nur dieses Gerät).
     */
    fun roomRouteOfSelection(): RoomRoute? {
        val selected = _route.value.selected ?: return null
        val ref = challengeRefOf(selected) ?: return null
        return when (selected) {
            IndoorRouteOption.TestWorld ->
                IndoorRoomController.roomRouteOf(ref, ROOM_TEST_WORLD_LENGTH_M, texts.testWorldName())
            is IndoorRouteOption.Catalog -> IndoorRoomController.roomRouteOf(
                ref,
                catalogController.entry(selected.catalogId)?.lengthM ?: (selected.distanceKm * 1000.0),
                selected.name,
            )
            else -> null
        }
    }

    /** „Raum anlegen" mit der unter „Strecken" gewählten Strecke. */
    fun createRoom(name: String, sharePower: Boolean) {
        val route = roomRouteOfSelection() ?: return
        roomController?.create(route, name, sharePower)
    }

    /** „Raum beitreten"; `false` = kein gültiger Einladungslink. */
    fun joinRoom(link: String, name: String, sharePower: Boolean): Boolean =
        roomController?.join(link, name, sharePower) == true

    fun leaveRoom() {
        roomController?.leave()
    }

    fun endRoom() {
        roomController?.endRoom()
    }

    fun startRoomCountdown() {
        roomController?.startCountdown()
    }

    fun setRoomSharePower(enabled: Boolean) {
        roomController?.setSharePower(enabled)
    }

    fun dismissRoomNotice() {
        roomController?.dismissNotice()
    }

    /**
     * „Zum Start": wählt die Strecke des Raums (ohne Mitfahrer, freie Fahrt)
     * und geht weiter zur Fahrt. `false` = es ging nicht weiter (kein Trainer
     * gekoppelt, Strecke nicht bereit) — die Sicht „Strecken" zeigt dann, was fehlt.
     *
     * @param routeName Anzeigename der Strecke in der Sprache der Oberfläche.
     */
    fun rideRoomRoute(routeName: String): Boolean {
        val open = roomController?.ui?.value as? IndoorRoomUi.Open ?: return false
        if (open.route.availability != de.trailscape.app.challenge.ChallengeAvailability.READY) return false
        val key = open.route.key
        val option: IndoorRouteOption = _route.value.options.firstOrNull { it.key == key } ?: when {
            key == IndoorRouteOption.TestWorld.key -> IndoorRouteOption.TestWorld
            else -> {
                val id = open.route.catalogId ?: return false
                val e = catalogController.entry(id) ?: return false
                IndoorRouteOption.Catalog(id, routeName.ifBlank { e.name.de }, e.lengthM / 1000.0, e.ascentM)
            }
        }
        selectRoute(option)
        setGhost(IndoorGhostOption.None)
        setMode(IndoorMode.SIM)
        if (_stage.value != IndoorStage.ROUTE) return false
        continueFromRoute()
        return _stage.value != IndoorStage.ROUTE
    }

    /** Ein Takt des Raums — nur für Tests, die den Takt selbst treiben ([IndoorRoomDeps.autoTick] aus). */
    internal fun tickRoom() {
        roomController?.tick()
        republishRide()
    }

    /** Die eigene Stelle für den Raum: nur während einer Fahrt, die zum Raum gehört. */
    private fun roomSelfState(): RoomSelfState? {
        if (rideStatic?.roomRide != true) return null
        val rs = activeRuntime?.state?.value ?: return null
        // Noch kein erster Takt: schon „am Start", damit ein Raumende die gehaltene Fahrt freigibt.
        val s = rs.session ?: return RoomSelfState(0.0, 0.0, null, held = rs.startHeld)
        if (rs.finished || s.phase == IndoorPhase.FINISHED) return null
        return RoomSelfState(
            distM = s.totals.distanceM,
            speedMps = s.speedMps,
            powerW = s.powerW,
            held = rs.startHeld,
        )
    }

    /** Nutzeraktion „Laden"/„Fortsetzen"/„Aktualisieren" einer bekannten Strecke. */
    fun downloadCatalog(id: String) = catalogController.download(id)

    /** Bricht das Laden ab; der geladene Teil bleibt fuer „Fortsetzen". */
    fun cancelCatalogDownload(id: String) = catalogController.cancel(id)

    /** Verwirft einen angefangenen Download. */
    fun discardCatalogDownload(id: String) = catalogController.discard(id)

    /** Nutzeraktion „Katalog aktualisieren". */
    fun refreshCatalog() = catalogController.refreshCatalog()

    fun dismissCatalogRefresh() = catalogController.dismissRefreshResult()

    /**
     * Weiter zu „Welt laden". Eine bekannte Strecke mit fertiger Welt faehrt
     * direkt los (ohne Voranschlag und ohne Netz).
     */
    fun continueFromRoute() {
        calibrationRequested = false
        // Ohne fahrbereiten Trainer (oder Demo) geht es nicht in die Fahrt; die
        // Startseite sagt das und bietet „Koppeln"/„Beheben" an.
        if (!_route.value.canContinue || trainerIssue() != null) return
        _stage.value = IndoorStage.WORLD
        prepareWorld(autoStart = true)
    }

    // -----------------------------------------------------------------------
    // 3. Welt laden
    // -----------------------------------------------------------------------

    /** Bereitet die gewaehlte Strecke auf und rechnet den Voranschlag (ohne Netz). */
    fun prepareWorld(autoStart: Boolean = false) {
        val option = _route.value.selected ?: return
        val previous = cancelRunningWorldJob()
        resetWorld()
        serverController.close()
        worldAutoStartPending = autoStart && !previewMode
        _world.value = IndoorWorldUi.Preparing
        val token = WorldJobToken().also {
            it.autoStart = autoStart
            worldToken = it
        }
        worldJob = scope.launch {
            // Ein abgeloester Testwelt-Bau schreibt sonst noch ins selbe Verzeichnis.
            previous?.join()
            val ui = withContext(io) {
                worldGuard(canRetry = false) {
                    when (option) {
                        IndoorRouteOption.TestWorld -> prepareTestWorld(token)
                        is IndoorRouteOption.Saved -> prepareSaved(option, token)
                        is IndoorRouteOption.Catalog -> prepareCatalog(option, token)
                        is IndoorRouteOption.Generated -> prepareGenerated(option, token)
                    }
                }
            }
            commitWorld(token, ui)
            if (token === worldToken && !previewMode && _stage.value == IndoorStage.WORLD) openServerFor(option, ui)
        }
    }

    /**
     * Bietet fuer eine eigene Tour den Server-Bau an (fragt den eigenen Server
     * nach dem Bau-Dienst, ohne Streckendaten) — auch, wenn schon eine auf dem
     * Geraet gebaute Welt bereitliegt (dann ersetzt die Server-Welt sie).
     */
    private fun openServerFor(option: IndoorRouteOption, ui: IndoorWorldUi) {
        val ride = selectedRide
        if (option !is IndoorRouteOption.Saved || ride == null) {
            serverController.close()
            return
        }
        val track = ride.points.map { it.lat to it.lon }
        when (ui) {
            is IndoorWorldUi.Plan -> serverController.open(ride.id, track, hasDeviceWorld = false)
            is IndoorWorldUi.Ready -> if (ui.fromServer) serverController.close() else serverController.open(ride.id, track, hasDeviceWorld = true)
            else -> serverController.close()
        }
    }

    /**
     * Nutzeraktion „Auf dem Server in Laserqualitaet bauen": Strecke wie fuer
     * den Bau auf dem Geraet aufbereiten (Belagsabgleich), Welt-ID planen, an
     * den eigenen Server schicken.
     */
    fun buildOnServer() {
        val ride = selectedRide ?: return
        if (serverController.busy) return
        val name = routeName
        serverController.showSending()
        scope.launch {
            val prepared = withContext(io) {
                try {
                    val sourced = sourcing.fromRide(ride, name, rematch = true).getOrThrow()
                    val plan = indoorCatching(IndoorPart.WORLD) { parts.worldBuilder().plan(sourced.route, quality) }.getOrThrow()
                    Result.success(sourced.route to plan.worldId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Result.failure(e)
                }
            }
            prepared.fold(
                onSuccess = { (route, worldId) -> serverController.start(ride.id, name, route, quality, worldId) },
                onFailure = { serverController.showFailure(technicalDetailOf(it)) },
            )
        }
    }

    /** „Abbrechen" des Server-Baus: Auftrag auf dem Server loeschen. */
    fun cancelServerBuild() = serverController.cancel()

    /** „Erneut versuchen" nach einem Fehler des Server-Baus. */
    fun retryServerBuild() {
        val ui = serverController.ui.value
        if (ui is IndoorServerUi.Failed && ui.canResume) serverController.resume() else buildOnServer()
    }

    private fun onServerWorldInstalled(rideId: String, dir: File, manifest: WorldManifest, laser: String?, replaced: Boolean) {
        if (_stage.value != IndoorStage.WORLD || selectedRide?.id != rideId) return
        cancelRunningWorldJob()
        worldManifest = manifest
        worldDir = dir
        _world.value = IndoorWorldUi.Ready(routeName, manifest.attribution, fromServer = true, serverLaser = laser, replacedDeviceWorld = replaced)
    }

    /** Uebernimmt das Ergebnis eines Welt-Auftrags — nur, wenn er noch der aktuelle ist. */
    private fun commitWorld(token: WorldJobToken, ui: IndoorWorldUi) {
        if (token !== worldToken) return
        token.routeName?.let { routeName = it }
        token.ride?.let { selectedRide = it }
        token.baseRoute?.let { baseRoute = it }
        token.plan?.let { worldPlan = it }
        token.manifest?.let { worldManifest = it }
        token.dir?.let { worldDir = it }
        _world.value = ui
        if (token.autoStart && ui is IndoorWorldUi.Ready && _stage.value == IndoorStage.WORLD) startRide(withWorld = true)
        // Vorschau: Ist die 3D-Ansicht bereit (vorhanden oder gerade vorbereitet), geht es direkt in die Vorschau.
        if (previewMode && ui is IndoorWorldUi.Ready && _stage.value == IndoorStage.WORLD) startPreview(withWorld = true)
    }

    private fun resetWorld() {
        baseRoute = null
        worldPlan = null
        worldManifest = null
        worldDir = null
        selectedRide = null
    }

    private fun prepareTestWorld(token: WorldJobToken): IndoorWorldUi {
        val routeName = texts.testWorldName()
        token.routeName = routeName
        val dir = worlds.testWorldDir()
        val existing = readManifest(dir)
        val manifest = existing ?: run {
            val progress = BuildProgress()
            val listener = object : WorldBuildListener {
                override fun onProgress(phase: WorldBuildPhase, done: Int, total: Int) {
                    if (token.stopRequested || token !== worldToken) return
                    _world.value = progress.report(phase, done, total)
                    if (token.stopRequested) markCancelling()
                }

                override fun isCancelled(): Boolean = token.stopRequested || token !== worldToken
            }
            indoorCatching(IndoorPart.WORLD) {
                parts.worldBuilder().buildTestWorld(dir, quality, listener)
            }.getOrElse { err ->
                return if (err is WorldBuildCancelled) {
                    IndoorWorldUi.Preparing
                } else {
                    IndoorWorldUi.RouteUnavailable(problemOf(IndoorPart.WORLD, err))
                }
            }
        }
        val route = indoorCatching(IndoorPart.CORE) { worldRouteOf(manifest, routeName) }
            .getOrElse { return IndoorWorldUi.RouteUnavailable(problemOf(IndoorPart.CORE, it)) }
        token.baseRoute = route
        token.manifest = manifest
        token.dir = dir
        return IndoorWorldUi.Ready(routeName, manifest.attribution)
    }

    /** Bekannte Strecke: Welt liegt fertig vor, die Strecke kommt aus ihrem Manifest. */
    private fun prepareCatalog(option: IndoorRouteOption.Catalog, token: WorldJobToken): IndoorWorldUi {
        val routeName = option.name
        token.routeName = routeName
        val installed = catalogController.installedWorld(option.catalogId)
            ?: return IndoorWorldUi.RouteUnavailable(
                IndoorProblem(IndoorPart.APP, false, "Katalogwelt ${option.catalogId} nicht vorhanden"),
            )
        val route = indoorCatching(IndoorPart.CORE) { worldRouteOf(installed.manifest, routeName) }
            .getOrElse { return IndoorWorldUi.RouteUnavailable(problemOf(IndoorPart.CORE, it)) }
        token.baseRoute = route
        token.manifest = installed.manifest
        token.dir = installed.dir
        return IndoorWorldUi.Ready(routeName, installed.manifest.attribution)
    }

    /**
     * Generierte Welt der Einheit des Tages: Voranschlag ohne Netz; liegt die
     * Welt schon gebaut vor, ist sie sofort bereit.
     */
    private fun prepareGenerated(option: IndoorRouteOption.Generated, token: WorldJobToken): IndoorWorldUi {
        token.routeName = option.name
        token.generated = option
        val plan = indoorCatching(IndoorPart.WORLD) { generatedWorlds.plan(option.profile, quality, option.name) }
            .getOrElse { return IndoorWorldUi.RouteUnavailable(problemOf(IndoorPart.WORLD, it)) }
        token.plan = plan
        token.baseRoute = plan.route
        val dir = runCatching { worlds.worldDirFor(plan.worldId) }
            .getOrElse { return IndoorWorldUi.RouteUnavailable(problemOf(IndoorPart.APP, it)) }
        readManifest(dir)?.let { m ->
            token.manifest = m
            token.dir = dir
            return IndoorWorldUi.Ready(option.name, m.attribution)
        }
        val resumable = runCatching { worlds.get(plan.worldId)?.let { !it.complete } ?: false }.getOrDefault(false)
        return planUi(plan, resumable, option.name)
    }

    private fun buildGenerated(option: IndoorRouteOption.Generated, token: WorldJobToken): IndoorWorldUi {
        token.generated = option
        val plan = worldPlan ?: indoorCatching(IndoorPart.WORLD) { generatedWorlds.plan(option.profile, quality, option.name) }
            .getOrElse { return failedOf(it, canRetry = true) }
        token.plan = plan
        token.baseRoute = plan.route
        val dir = runCatching { worlds.worldDirFor(plan.worldId) }.getOrElse { return failedOf(it, canRetry = false) }
        runCatching { WorldLibrary.writeSource(dir, GENERATED_SOURCE_PREFIX + java.lang.Long.toHexString(option.profile.seed), option.name) }
        val listener = buildListener(token)
        return indoorCatching(IndoorPart.WORLD) { generatedWorlds.build(plan, option.profile, dir, listener) }.fold(
            onSuccess = { manifest ->
                token.manifest = manifest
                token.dir = dir
                IndoorWorldUi.Ready(option.name, manifest.attribution)
            },
            onFailure = { e ->
                if (causeOf<WorldBuildCancelled>(e) != null || token.stopRequested) {
                    planUi(plan, resumable = true, option.name)
                } else {
                    failedOf(e, canRetry = true)
                }
            },
        )
    }

    private fun buildListener(token: WorldJobToken): WorldBuildListener {
        val progress = BuildProgress()
        return object : WorldBuildListener {
            override fun onProgress(phase: WorldBuildPhase, done: Int, total: Int) {
                if (token.stopRequested || token !== worldToken) return
                _world.value = progress.report(phase, done, total)
                if (token.stopRequested) markCancelling()
            }

            override fun isCancelled(): Boolean = token.stopRequested || token !== worldToken
        }
    }

    private suspend fun prepareSaved(option: IndoorRouteOption.Saved, token: WorldJobToken): IndoorWorldUi {
        val ride = runCatching { rideStorage.loadRide(option.rideId) }.getOrNull()
            ?: return IndoorWorldUi.RouteUnavailable(
                IndoorProblem(IndoorPart.APP, false, "Tour ${option.rideId} nicht lesbar"),
            )
        val routeName = ride.name.ifBlank { option.name }
        token.ride = ride
        token.routeName = routeName

        // Vorhandene Welt: direkt weiter, ohne Abgleich und ohne Netz.
        val existing = runCatching { worlds.findWorldForRide(ride.id) }.getOrNull()
        val existingManifest = existing?.manifest
        if (existing != null && existingManifest != null) {
            token.manifest = existingManifest
            token.dir = existing.dir
            return IndoorWorldUi.Ready(
                routeName,
                existingManifest.attribution,
                fromServer = existing.server != null,
                serverLaser = existing.server?.laserSource,
            )
        }

        val sourced = sourcing.fromRide(ride, routeName, rematch = false)
            .getOrElse { return IndoorWorldUi.RouteUnavailable(problemOf(IndoorPart.CORE, it)) }
        token.baseRoute = sourced.route
        val planned = indoorCatching(IndoorPart.WORLD) { parts.worldBuilder().plan(sourced.route, quality) }
            .getOrElse { return failedOf(it, canRetry = false) }
        token.plan = planned
        val resumable = runCatching { worlds.get(planned.worldId)?.let { !it.complete } ?: false }.getOrDefault(false)
        return planUi(planned, resumable, routeName)
    }

    private fun planUi(plan: WorldPlan, resumable: Boolean, routeName: String = this.routeName) = IndoorWorldUi.Plan(
        routeName = routeName,
        distanceKm = plan.route.lengthM / 1000.0,
        quality = plan.quality,
        downloadBytes = plan.downloadBytes,
        diskBytes = plan.diskBytes,
        hosts = plan.hosts,
        aerialLabels = plan.aerial.map { it.label },
        surfaceSource = plan.route.source,
        resumable = resumable,
    )

    /**
     * Nutzeraktion „Welt laden": Belagsabgleich ueber den Router, Voranschlag
     * neu, dann der Bau auf [io] mit Fortschritt; abbrechbar ueber
     * [cancelWorldBuild].
     */
    fun loadWorld() {
        val current = _world.value
        if (current !is IndoorWorldUi.Plan && current !is IndoorWorldUi.Failed) return
        // Nie zugleich auf dem Server und auf dem Geraet bauen.
        if (serverController.busy) return
        val autoStart = worldAutoStartPending && !previewMode
        (_route.value.selected as? IndoorRouteOption.Generated)?.let { generated ->
            val previous = cancelRunningWorldJob()
            _world.value = IndoorWorldUi.Building(WorldBuildPhase.ELEVATION, 0, 0, 0f)
            val token = WorldJobToken().also {
                it.autoStart = autoStart
                worldToken = it
            }
            worldJob = scope.launch {
                previous?.join()
                val ui = withContext(io) { worldGuard(canRetry = true) { buildGenerated(generated, token) } }
                commitWorld(token, ui)
            }
            return
        }
        val ride = selectedRide ?: return
        val previous = cancelRunningWorldJob()
        _world.value = IndoorWorldUi.Building(WorldBuildPhase.ELEVATION, 0, 0, 0f)
        val token = WorldJobToken().also {
            it.autoStart = autoStart
            worldToken = it
        }
        val name = routeName
        worldJob = scope.launch {
            // Nie zwei Bauten gleichzeitig: der abgeloeste laeuft bis zur
            // naechsten Abfrage von isCancelled() weiter (ggf. im selben Verzeichnis).
            previous?.join()
            val ui = withContext(io) { worldGuard(canRetry = true) { buildWorld(ride, name, token) } }
            commitWorld(token, ui)
        }
    }

    private suspend fun buildWorld(ride: Ride, routeName: String, token: WorldJobToken): IndoorWorldUi {
        val sourced = sourcing.fromRide(ride, routeName, rematch = true)
            .getOrElse { return failedOf(it, canRetry = true) }
        token.baseRoute = sourced.route
        val builder = indoorCatching(IndoorPart.WORLD) { parts.worldBuilder() }
            .getOrElse { return failedOf(it, canRetry = true) }
        val plan = indoorCatching(IndoorPart.WORLD) { builder.plan(sourced.route, quality) }
            .getOrElse { return failedOf(it, canRetry = true) }
        token.plan = plan
        val dir = runCatching { worlds.worldDirFor(plan.worldId) }
            .getOrElse { return failedOf(it, canRetry = false) }
        runCatching { WorldLibrary.writeSource(dir, ride.id, routeName) }
        val deps = indoorCatching(IndoorPart.WORLD) { WorldBuildDeps(parts.geoPipeline(), parts.rasterDecoder()) }
            .getOrElse { return failedOf(it, canRetry = true) }
        val progress = BuildProgress()
        val listener = object : WorldBuildListener {
            override fun onProgress(phase: WorldBuildPhase, done: Int, total: Int) {
                if (token.stopRequested || token !== worldToken) return
                _world.value = progress.report(phase, done, total)
                // „Abbrechen" kam genau dazwischen: den Hinweis nicht ueberschreiben.
                if (token.stopRequested) markCancelling()
            }

            override fun isCancelled(): Boolean = token.stopRequested || token !== worldToken
        }
        val built = indoorCatching(IndoorPart.WORLD) { builder.build(plan, deps, dir, listener) }
        return built.fold(
            onSuccess = { manifest ->
                token.manifest = manifest
                token.dir = dir
                IndoorWorldUi.Ready(routeName, manifest.attribution)
            },
            onFailure = { e ->
                if (causeOf<WorldBuildCancelled>(e) != null || token.stopRequested) {
                    planUi(plan, resumable = true, routeName)
                } else {
                    failedOf(e, canRetry = true)
                }
            },
        )
    }

    /** Bricht einen laufenden Weltbau ab; fertige Kacheln bleiben liegen. */
    fun cancelWorldBuild() {
        val token = worldToken ?: return
        token.stopRequested = true
        // Sofort sichtbar machen: Der Bau endet erst, wenn die laufenden Kacheln fertig sind.
        markCancelling()
    }

    private fun markCancelling() {
        _world.update { if (it is IndoorWorldUi.Building) it.copy(cancelling = true) else it }
    }

    /** „Erneut versuchen" nach einem Fehler. */
    fun retryWorld() {
        if (selectedRide != null && worldPlan != null) {
            _world.value.let { if (it is IndoorWorldUi.Failed) loadWorld() else prepareWorld() }
        } else {
            prepareWorld()
        }
    }

    /**
     * Loest den laufenden Welt-Auftrag ab: Abbruch angefordert, Ergebnisse
     * werden verworfen. Liefert den Job, damit ein neuer Auftrag auf sein Ende
     * warten kann (ein blockierender Bau endet erst bei der naechsten Abfrage).
     */
    private fun cancelRunningWorldJob(): Job? {
        worldToken?.stopRequested = true
        worldToken = null
        // Der Job bleibt gemerkt (abgebrochen), damit auch ein spaeterer
        // Auftrag nach „Zurueck" noch auf sein Ende warten kann.
        val job = worldJob
        job?.cancel()
        return job
    }

    private fun failedOf(e: Throwable, canRetry: Boolean): IndoorWorldUi.Failed {
        val reason = causeOf<WorldBuildFailed>(e)?.reason
        return IndoorWorldUi.Failed(
            reason = reason,
            problem = problemOf(IndoorPart.WORLD, e),
            canRetry = canRetry,
            detail = technicalDetailOf(e),
        )
    }

    /**
     * Letztes Netz um einen Welt-Auftrag: Was trotz der einzelnen
     * [indoorCatching] noch durchkommt — auch `Error`s wie
     * `OutOfMemoryError`, `StackOverflowError` oder `NoSuchMethodError` —,
     * wird zur Fehlerkarte mit technischer Einzelheit statt zum Absturz.
     * Abbruch der Koroutine geht weiter.
     */
    private suspend fun worldGuard(canRetry: Boolean, block: suspend () -> IndoorWorldUi): IndoorWorldUi = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        failedOf(e, canRetry)
    }

    private fun readManifest(dir: File): WorldManifest? = runCatching {
        val file = File(dir, WorldManifest.FILE_NAME)
        if (file.isFile) WorldManifest.parse(file.readText(Charsets.UTF_8)) else null
    }.getOrNull()

    // -----------------------------------------------------------------------
    // 4. Fahren
    // -----------------------------------------------------------------------

    /**
     * Startet die Fahrt — mit Welt ([withWorld] und eine fertige Welt liegt
     * vor) auf dem Streckenband des Manifests, sonst auf der urspruenglichen
     * Strecke („Ohne Welt fahren"). Vom Hauptthread (erzeugt die Darstellung).
     */
    fun startRide(withWorld: Boolean) {
        if (activeRuntime != null) return
        val manifest = worldManifest
        val dir = worldDir
        val useWorld = withWorld && manifest != null && dir != null
        val routeResult: Result<IndoorRoute> = when {
            useWorld -> indoorCatching(IndoorPart.CORE) { worldRouteOf(manifest, routeName) }
            baseRoute != null -> Result.success(baseRoute!!)
            manifest != null -> indoorCatching(IndoorPart.CORE) { worldRouteOf(manifest, routeName) }
            else -> Result.failure(IllegalStateException("keine Strecke aufbereitet"))
        }
        val route = routeResult.getOrElse {
            _world.value = IndoorWorldUi.RouteUnavailable(problemOf(IndoorPart.APP, it))
            return
        }
        val routeUi = _route.value
        // Fahrt im offenen Raum (docs/raum-protokoll.md): dieselbe Strecke wie der Raum.
        // Alle starten bei 0 und gemeinsam; Mitfahrer sind die anderen im Raum.
        val selectedKey = routeUi.selected?.key
        val roomRide = !calibrationRequested && selectedKey != null && roomController?.rideableRouteKey() == selectedKey
        shareRoute = route
        shareRef = routeUi.selected?.let { challengeRefOf(it) }
        challengeOpponent = (routeUi.ghost as? IndoorGhostOption.Challenge)?.label?.takeIf { !roomRide }
        val demo = _pair.value.demoTrainer
        val mode = if (!roomRide && routeUi.mode == IndoorMode.ERG && ergWorkout != null && !calibrationRequested) IndoorMode.ERG else IndoorMode.SIM

        finishing = false
        pendingRide = null
        rideStartRouteM = null
        _summary.value = null
        val ghostLabel = if (roomRide) null else ghostLabelOf(routeUi.ghost)
        // Fortsetzen: die gemerkte Stelle dieser Strecke ist die Vorauswahl.
        // Im Raum nicht: Dort starten alle am Anfang, und die Stelle wird nicht gemerkt.
        val resumeKey = if (calibrationRequested || roomRide) null else routeUi.selected?.let { resumeKeyOf(it) }
        val resumeM = resumeKey?.let { key ->
            runCatching { IndoorStartPoints.offer(readResume(key), route.lengthM, route.isLoop) }.getOrNull()
        }
        // Einheit des Tages: der vorgeschlagene Startpunkt (anteilig auf die
        // Strecke dieser Fahrt umgerechnet) geht vor der gemerkten Stelle;
        // „Weiter bei …" bleibt als Angebot auf der Startpunkt-Karte.
        val dayStartM = dayStartPick?.takeIf { mode == IndoorMode.ERG && it.first == routeUi.selected?.key }
            ?.let { IndoorStartPoints.clamp(it.second * route.lengthM, route.lengthM, route.isLoop) }
            ?.takeIf { it > 0 }
        val initialM = dayStartM ?: resumeM
        dismissedDayEnd = null
        trail.start(route, routeUi.selected?.key ?: "route:${route.id}")
        val routeKey = routeUi.selected?.key ?: "route:${route.id}"
        rideTrail = route to routeKey
        val tracker = IndoorSegmentTracker(route)
        segmentTracker = tracker
        cachedSegmentLeaderboard = de.trailscape.app.indoor.SegmentLeaderboardStore.read(store)
        val profStart = profile()
        val segTargets = tracker.segments.associate { seg ->
            seg.id to de.trailscape.core.indoor.SegmentBattle.benchmarkTargets(
                lengthM = seg.lengthM,
                avgGradePct = seg.avgGradePct,
                isClimb = seg.isClimb,
                ftpW = profStart.eftpW,
                massKg = profStart.weightKg,
            )
        }
        val chosenPacer = if (roomRide) null else _selectedPacer.value
        pacerSim = chosenPacer?.let { tier ->
            de.trailscape.core.indoor.PacerSimulation(tier = tier, route = route, startDistM = initialM ?: 0.0)
        }
        ambientPeloton = if (!roomRide && chosenPacer == null && _pair.value.otherRiders) {
            de.trailscape.core.indoor.AmbientPelotonSimulation(
                route = route,
                startDistM = initialM ?: 0.0,
                riderFtpW = profStart.eftpW,
                riderMassKg = profStart.weightKg,
            )
        } else {
            null
        }
        lastPacerStepMs = 0L
        latestPacerState = null
        latestAmbientState = null
        progressionTracker = de.trailscape.core.indoor.RideProgressionTracker(_riderProgression.value)
        powerUpController = de.trailscape.core.indoor.PowerUpController()
        lastActivePowerUpKind = null
        powerUpAwardCount = 0
        lastHistorySec = -1
        powerHistoryRing.clear()
        hrHistoryRing.clear()
        lastArchMilestoneIdx = 0
        rideOnUntilMs = 0L
        lastRideOnReturnMs = 0L
        lastProgressionState = null
        ergStarTracker.reset()
        workoutCueTracker.reset()
        miniChallengeEngine.reset()
        activeMiniChallenge = null
        activeSegmentTrackId = null
        activeSegmentPowerSum = 0L
        activeSegmentPowerCount = 0
        lastSegmentPowerSampleMs = Long.MIN_VALUE
        latestSegmentResultBanner = null
        segmentResultBannerUntilMs = 0L
        hasKomCrown = false
        hasSprintCrown = false
        earnedCrownLabels.clear()
        routeBadgeUnlockedThisRide = false
        routeBadgeBannerText = null
        routeBadgeBannerUntilMs = 0L
        lastKnownLevel = _riderProgression.value.level
        lastChimeSector = 0
        atmosphereManualOverride = false
        de.trailscape.app.indoor.IndoorGameAudio.enabled = soundEngine?.isEnabled() ?: true
        de.trailscape.app.indoor.godot.GodotWorldBridge.enqueuePowerUp("NONE")
        val pmName = _pair.value.pairedPowerMeterName
        val usingPowerMeter = !demo &&
            remembered[IndoorDeviceRole.TRAINER] == null &&
            _pair.value.usePowerMeterAsTrainer &&
            pmName != null
        rideStatic = RideStatic(
            routeName = routeName,
            trainerName = when {
                demo -> texts.demoTrainerName()
                usingPowerMeter -> pmName
                else -> _pair.value.trainerName ?: ""
            },
            profile = runCatching { indoorProfileOf(route) }.getOrNull(),
            camera = CameraMode.CHASE,
            demoPowerW = if (demo) DEMO_DEFAULT_POWER_W else null,
            demoCadenceRpm = if (demo) DEMO_DEFAULT_CADENCE_RPM else null,
            ghostLabel = ghostLabel,
            ghostOutdoor = !roomRide && routeUi.ghost is IndoorGhostOption.PastRide,
            roomRide = roomRide,
            ergTitle = if (mode == IndoorMode.ERG) ergWorkout?.title else null,
            attribution = if (useWorld) manifest.attribution else emptyList(),
            mode = mode,
            dayWorkout = if (mode == IndoorMode.ERG) ergWorkout else null,
            resumeKey = resumeKey,
            resumeM = resumeM,
            startMaxM = IndoorStartPoints.maxStartM(route.lengthM, route.isLoop),
            routeLengthM = route.lengthM,
            routeIsLoop = route.isLoop,
            minimapPoints = minimapPointsOf(route),
            soundEnabled = soundEngine?.isEnabled() ?: true,
            isPowerMeterSource = usingPowerMeter,
            routeKey = routeKey,
            segmentTargetsById = segTargets,
        )
        _stage.value = IndoorStage.RIDE

        // Trainer. Ein Rohr, das kein Trainer oder Schalttaster uebernommen hat,
        // schliesst der Start selbst wieder (ein uebernommenes schliesst
        // dessen `stop()`, bzw. die Laufzeit am Ende der Fahrt).
        var trainerLink: BleLink? = null
        val trainerResult: Result<IndoorTrainer> = when {
            demo -> indoorCatching(IndoorPart.CORE) { parts.createDemoTrainer() }
            usingPowerMeter -> indoorCatching(IndoorPart.CORE) {
                parts.createPowerMeterTrainer(pmName)
                    ?: throw IllegalStateException("kein Leistungsmesser")
            }
            else -> indoorCatching(IndoorPart.BLE) { parts.openLink(IndoorDeviceRole.TRAINER) }.mapCatching { link ->
                link ?: throw IllegalStateException("kein Trainer gemerkt")
            }.mapCatching { link ->
                trainerLink = link
                indoorCatching(IndoorPart.CORE) { parts.createFtmsTrainer(link) }.getOrThrow()
            }
        }
        val trainer = trainerResult.getOrElse {
            trainerLink?.let { l -> indoorCatching(IndoorPart.BLE) { l.close() } }
            showStartProblem(problemOf(IndoorPart.CORE, it))
            return
        }
        if (trainer is DemoTrainer) {
            indoorCatching(IndoorPart.CORE) {
                trainer.riderPowerW = DEMO_DEFAULT_POWER_W
                trainer.riderCadenceRpm = DEMO_DEFAULT_CADENCE_RPM
            }
        } else {
            indoorCatching(IndoorPart.CORE) { trainer.name }.getOrNull()?.takeIf { it.isNotBlank() }?.let { name ->
                rideStatic = rideStatic?.copy(trainerName = name)
            }
        }

        // Schalttaster (optional). Je Fahrt eine neue Instanz: Ein Taster, der
        // UNSUPPORTED meldet, bleibt es fuer seine Instanz endgueltig (und
        // schliesst sein Rohr selbst); der naechste Versuch ist die naechste Fahrt.
        var shifterLink: BleLink? = null
        val shifter: IndoorShifter? = if (remembered[IndoorDeviceRole.SHIFTER] != null) {
            indoorCatching(IndoorPart.BLE) { parts.openLink(IndoorDeviceRole.SHIFTER) }.getOrNull()?.let { link ->
                shifterLink = link
                indoorCatching(IndoorPart.CORE) { parts.createShifter(link) }
                    .onFailure { indoorCatching(IndoorPart.BLE) { link.close() } }
                    .getOrNull()
            }
        } else {
            null
        }

        // Sitzung
        // Echte Uebersetzung am Trainer (gewaehltes Kettenblatt auf dem Zwift
        // Cog) und Gangtabelle aus den Einstellungen.
        val startSurface = route.sampleAt(initialM ?: 0.0).surface.kind
        val activeAvatar = loadActiveAvatar()
        val realisticPhysics = _pair.value.realisticBikePhysics
        val rider = indoorCatching(IndoorPart.CORE) { parts.riderSetup(profile()) }
            .getOrElse { fallbackRiderSetup(profile()) }
            .copy(
                realGearRatio = realGearRatioOf(_pair.value.chainringTeeth),
                gearTable = _pair.value.gearTable,
            )
            .let { feelController.feel.value.applyTo(it) }
            .let { BikePhysicsMapper.applyTo(it, activeAvatar, startSurface, realisticPhysics) }
        val config = IndoorSessionConfig(
            route = route,
            mode = mode,
            rider = rider,
            workout = if (mode == IndoorMode.ERG) ergWorkout else null,
            ghost = if (roomRide) GhostSpec.None else ghostSpecOf(routeUi.ghost),
            // Die Faehigkeiten eines Trainers kennt erst die Verbindung; bis
            // dahin gilt die Annahme „SIM und ERG" (Abschnitt 5.2). Meldet der
            // Trainer sie vor dem ersten Tritt, tauscht die Laufzeit die
            // Sitzung gegen eine mit den echten ([rebuildSession] unten).
            capabilities = ASSUMED_CAPABILITIES,
            startedAtEpochMs = wallClock(),
        )
        feelController.beginRide(
            rider = rider,
            header = RideProtocolRecorder.headerOf(rider, mode, routeName, config.startedAtEpochMs),
            startedAtMs = config.startedAtEpochMs,
            routeName = routeName,
            calibrate = calibrationRequested,
        )
        val session = indoorCatching(IndoorPart.CORE) { parts.createSession(config) }.getOrElse {
            feelController.endRide()
            feelController.endCalibration()
            calibrationRequested = false
            indoorCatching(IndoorPart.CORE) { trainer.stop() }
            shifter?.let { s -> indoorCatching(IndoorPart.CORE) { s.stop() } }
            // Noch nicht gestartet: stop() schliesst ein Rohr dann nicht selbst.
            trainerLink?.let { l -> indoorCatching(IndoorPart.BLE) { l.close() } }
            shifterLink?.let { l -> indoorCatching(IndoorPart.BLE) { l.close() } }
            showStartProblem(problemOf(IndoorPart.CORE, it))
            return
        }
        // Vor dem ersten Schritt versetzt: Darstellung, Kacheln und erste Vorgabe gelten schon der Startstelle.
        initialM?.let { d -> indoorCatching(IndoorPart.CORE) { session.moveStartTo(d) } }

        // Darstellung (nur mit Welt)
        var renderer: WorldRenderer? = null
        var initialRender: IndoorRenderUi = IndoorRenderUi.NoWorld
        if (useWorld) {
            indoorCatching(IndoorPart.RENDER) { parts.createRenderer() }.fold(
                onSuccess = {
                    renderer = it
                    initialRender = IndoorRenderUi.Loading(0, 0)
                },
                onFailure = { initialRender = IndoorRenderUi.Failed(null, problemOf(IndoorPart.RENDER, it)) },
            )
        }

        val runtime = IndoorRideRuntime(
            session = session,
            trainer = trainer,
            shifter = shifter,
            renderer = renderer,
            heartRate = runCatching { heartRate() }.getOrNull(),
            initialRender = initialRender,
            dispatcher = runtimeDispatcher,
            clock = clock,
            autoLoop = autoLoop,
            rebuildSession = { caps ->
                if (caps == config.capabilities) {
                    null
                } else {
                    parts.createSession(config.copy(capabilities = caps)).also { s -> initialM?.let { s.moveStartTo(it) } }
                }
            },
            // Vor jeder Fahrt steht die Startpunkt-Karte, bis „Losfahren" kommt. Mit
            // echtem Trainer gilt auch der erste Tritt, solange der Startpunkt
            // nicht angefasst wurde (wer einfach lostritt, will an der Vorauswahl
            // starten); der Demo-Trainer „tritt" sofort und wartet deshalb immer.
            // Im Raum loest nur der gemeinsame Start (oder das Ende des Raums) die Fahrt
            // ([IndoorRoomController.tick]); der erste Tritt zaehlt dort nicht.
            holdStart = true,
            releaseOnFirstStroke = !demo && !roomRide,
            journal = beginBackgroundJournal(mode),
            onStep = feelController::onStep,
        )
        activeRuntime = runtime
        renderer?.let { r ->
            val loaded = indoorCatching(IndoorPart.RENDER) {
                r.setListener(runtime.rendererListener)
                r.setCamera(CameraMode.CHASE)
                r.loadWorld(dir!!, manifest!!)
            }
            skyOrigin = manifest?.origin
            loaded.exceptionOrNull()?.let { e ->
                runtime.rendererListener.onFailure(RenderFailure.INTERNAL, problemOf(IndoorPart.RENDER, e).detail)
            }
            _renderer.value = r
            applySky(force = true)
            indoorCatching(IndoorPart.RENDER) {
                (r as? GodotWorldRenderer)?.setSegments(segmentTracker?.segments.orEmpty())
            }
            indoorCatching(IndoorPart.RENDER) { r.setOtherRidersEnabled(_pair.value.otherRiders) }
            rendererWorldQuality = manifest?.quality
            graphicsApplied = null
            indoorCatching(IndoorPart.RENDER) { applyGraphics(r) }
        }
        publishRide(runtime.state.value)
        rideCollectJob = scope.launch { runtime.state.collect { publishRide(it) } }
        runtime.start()
        soundEngine?.resume()
        if (calibrationRequested) {
            // Abgleich: gleich los (keine Startpunkt-Karte) und in den Gang, der bei ~85 U/min moderate Leistung ergibt.
            val shift = indoorCatching(IndoorPart.CORE) { calibrationGearShift(rider) }.getOrDefault(0)
            repeat(kotlin.math.abs(shift)) { runtime.shift(if (shift > 0) ShifterEvent.UP else ShifterEvent.DOWN) }
            runtime.releaseStart()
        }
        registerBackgroundRide(runtime)
    }

    // -----------------------------------------------------------------------
    // Fahrt im Hintergrund (docs/indoor/hintergrund.md)
    // -----------------------------------------------------------------------

    /**
     * Legt die Sicherung der Fahrt an — unabhaengig vom Schalter, denn auch
     * eine Fahrt, die im Hintergrund pausiert, kann der Prozesstod treffen.
     * `null` ohne Sicherung oder wenn sie sich nicht anlegen liess.
     */
    private fun beginBackgroundJournal(mode: IndoorMode): IndoorRideJournal? {
        val j = journal ?: return null
        val st = rideStatic ?: return null
        return runCatching {
            j.begin(
                IndoorRideJournal.Header(
                    startedAtEpochMs = wallClock(),
                    rideName = texts.rideName(st.routeName),
                    mode = mode,
                    resumeKey = st.resumeKey,
                    routeLengthM = st.routeLengthM,
                    routeIsLoop = st.routeIsLoop,
                ),
            )
            j
        }.getOrNull()
    }

    /** Meldet die gerade gestartete Fahrt beim Halter an und startet den Vordergrunddienst. */
    private fun registerBackgroundRide(runtime: IndoorRideRuntime) {
        val host = rideHost ?: return
        // Frisch gelesen: Der Schalter steht unter „Einstellungen → Indoor",
        // also in einem anderen ViewModel als der Tab, der die Fahrt startet.
        _backgroundRide.value = readBackgroundRide()
        if (!_backgroundRide.value) return
        val st = rideStatic ?: return
        // Nur Werte, kein `this`: Der Abschluss ohne Oberflaeche darf das ViewModel nicht festhalten.
        val storage = rideStorage
        val ioDispatcher = io
        val t = texts
        val name = st.routeName
        val ride = IndoorRideHost.Ride(
            runtime = runtime,
            routeName = name,
            journal = journal?.takeIf { it.exists() },
            closer = IndoorRideCloser(
                save = { r -> withContext(ioDispatcher) { storage.saveRide(r) } },
                store = store,
                nameOf = { km -> if (km != null) t.rideNameFrom(name, km) else t.rideName(name) },
                resumeKey = st.resumeKey,
                routeLengthM = st.routeLengthM,
                routeIsLoop = st.routeIsLoop,
                wallClock = wallClock,
                minShownStartM = MIN_SHOWN_START_M,
            ),
        )
        hostRide = ride
        host.begin(ride)
        host.attachUi(finishFromHost)
        if (!runCatching { startBackgroundService() }.getOrDefault(false)) ride.serviceFailed = true
    }

    /** Die Fahrt endet (beendet oder verworfen): beim Halter abmelden — der Dienst beendet sich. */
    private fun endBackgroundRide() {
        val ride = hostRide ?: return
        hostRide = null
        rideHost?.detachUi(finishFromHost)
        rideHost?.end(ride)
    }

    /**
     * Die Oberflaeche geht, die Fahrt bleibt im Dienst: Darstellung abgeben,
     * Zustand fuer ein spaeteres ViewModel ablegen.
     */
    private fun parkBackgroundRide(runtime: IndoorRideRuntime, ride: IndoorRideHost.Ride) {
        val st = rideStatic ?: return
        if (soundEngineLazy.isInitialized()) soundEngine?.pause()
        rideCollectJob?.cancel()
        rideCollectJob = null
        val hadRenderer = _renderer.value != null
        runtime.replaceRenderer(null, runtime.state.value.render)
        destroyRenderer()
        ride.parked = ParkedRide(
            static = st,
            routeName = routeName,
            rideStartRouteM = rideStartRouteM,
            dismissedDayEnd = dismissedDayEnd,
            worldDir = worldDir,
            manifest = worldManifest,
            hadRenderer = hadRenderer,
            trail = rideTrail,
            segmentTracker = segmentTracker,
            pacerSim = pacerSim,
            ambientPeloton = ambientPeloton,
            lastPacerStepMs = lastPacerStepMs,
            latestPacerState = latestPacerState,
            latestAmbientState = latestAmbientState,
            progressionTracker = progressionTracker,
            powerUpController = powerUpController,
            lastActivePowerUpKind = lastActivePowerUpKind,
            powerUpAwardCount = powerUpAwardCount,
            lastHistorySec = lastHistorySec,
            powerHistoryRing = powerHistoryRing.toList(),
            hrHistoryRing = hrHistoryRing.toList(),
            lastArchMilestoneIdx = lastArchMilestoneIdx,
            lastProgressionState = lastProgressionState,
            miniChallengeEngine = miniChallengeEngine,
            activeMiniChallenge = activeMiniChallenge,
            activeSegmentTrackId = activeSegmentTrackId,
            activeSegmentPowerSum = activeSegmentPowerSum,
            activeSegmentPowerCount = activeSegmentPowerCount,
            hasKomCrown = hasKomCrown,
            hasSprintCrown = hasSprintCrown,
            earnedCrownLabels = earnedCrownLabels.toList(),
            routeBadgeUnlockedThisRide = routeBadgeUnlockedThisRide,
            lastKnownLevel = lastKnownLevel,
            lastChimeSector = lastChimeSector,
            shareRoute = shareRoute,
            shareRef = shareRef,
            challengeOpponent = challengeOpponent,
        )
        // Nur Werte, kein `this` (siehe [registerBackgroundRide]).
        val game = gameStore
        val tracker = progressionTracker
        val badgeKey = st.routeKey.takeIf { routeBadgeUnlockedThisRide && it.isNotBlank() }
        ride.creditParked = if (game == null || tracker == null) {
            null
        } else {
            { last ->
                // Kilometer seit dem Parken nachzaehlen; Drops zaehlen nur mit Oberflaeche.
                last?.let {
                    tracker.step(
                        nowMs = it.nowMs, dtS = 0.0, riddenM = it.totals.distanceM, powerW = null,
                        gradePct = 0.0, ergStepIndex = null, pacerGapM = null,
                    )
                }
                val earned = tracker.earned(badgeKey, game.loadProgression().completedRoutes)
                game.addReward(earned.xp, earned.drops, setOfNotNull(badgeKey))
            }
        }
        rideHost?.detachUi(finishFromHost)
        hostRide = null
        activeRuntime = null
    }

    /**
     * Ein neues ViewModel (App wieder geoeffnet) uebernimmt eine im
     * Hintergrund laufende Fahrt. Nur der Ablauf ruft das (Tab „Indoor" und
     * gepushte Seite), nicht „Einstellungen → Indoor" — sonst landete die
     * Fahrt auf der Einstellungsseite. Ohne geparkte Fahrt ohne Wirkung.
     */
    fun adoptBackgroundRide() {
        if (activeRuntime != null) return
        val host = rideHost ?: return
        val ride = host.ride.value ?: return
        val parked = ride.parked as? ParkedRide ?: return
        if (ride.closing || ride.runtime.state.value.finished) return
        ride.parked = null
        ride.creditParked = null
        val runtime = ride.runtime
        hostRide = ride
        activeRuntime = runtime
        rideStatic = parked.static
        routeName = parked.routeName
        rideStartRouteM = parked.rideStartRouteM
        dismissedDayEnd = parked.dismissedDayEnd
        worldDir = parked.worldDir
        worldManifest = parked.manifest
        finishing = false
        pendingRide = null
        _summary.value = null
        rideTrail = parked.trail
        parked.trail?.let { (route, key) -> trail.start(route, key) }
        segmentTracker = parked.segmentTracker
        pacerSim = parked.pacerSim
        ambientPeloton = parked.ambientPeloton
        lastPacerStepMs = parked.lastPacerStepMs
        latestPacerState = parked.latestPacerState
        latestAmbientState = parked.latestAmbientState
        progressionTracker = parked.progressionTracker
        powerUpController = parked.powerUpController
        lastActivePowerUpKind = parked.lastActivePowerUpKind
        powerUpAwardCount = parked.powerUpAwardCount
        lastHistorySec = parked.lastHistorySec
        powerHistoryRing.clear()
        powerHistoryRing.addAll(parked.powerHistoryRing)
        hrHistoryRing.clear()
        hrHistoryRing.addAll(parked.hrHistoryRing)
        lastArchMilestoneIdx = parked.lastArchMilestoneIdx
        lastProgressionState = parked.lastProgressionState
        miniChallengeEngine = parked.miniChallengeEngine
        activeMiniChallenge = parked.activeMiniChallenge
        cachedSegmentLeaderboard = de.trailscape.app.indoor.SegmentLeaderboardStore.read(store)
        lastSegmentPowerSampleMs = Long.MIN_VALUE
        activeSegmentTrackId = parked.activeSegmentTrackId
        activeSegmentPowerSum = parked.activeSegmentPowerSum
        activeSegmentPowerCount = parked.activeSegmentPowerCount
        hasKomCrown = parked.hasKomCrown
        hasSprintCrown = parked.hasSprintCrown
        earnedCrownLabels.clear()
        earnedCrownLabels.addAll(parked.earnedCrownLabels)
        routeBadgeUnlockedThisRide = parked.routeBadgeUnlockedThisRide
        lastKnownLevel = parked.lastKnownLevel
        lastChimeSector = parked.lastChimeSector
        shareRoute = parked.shareRoute
        shareRef = parked.shareRef
        challengeOpponent = parked.challengeOpponent
        _stage.value = IndoorStage.RIDE
        val dir = parked.worldDir
        val manifest = parked.manifest
        if (parked.hadRenderer && dir != null && manifest != null) {
            indoorCatching(IndoorPart.RENDER) { parts.createRenderer() }.fold(
                onSuccess = { r ->
                    runtime.replaceRenderer(r, IndoorRenderUi.Loading(0, 0))
                    val loaded = indoorCatching(IndoorPart.RENDER) {
                        r.setListener(runtime.rendererListener)
                        r.setCamera(parked.static.camera)
                        r.loadWorld(dir, manifest)
                    }
                    skyOrigin = manifest.origin
                    loaded.exceptionOrNull()?.let { e ->
                        runtime.rendererListener.onFailure(RenderFailure.INTERNAL, problemOf(IndoorPart.RENDER, e).detail)
                    }
                    _renderer.value = r
                    applySky(force = true)
                    indoorCatching(IndoorPart.RENDER) {
                        (r as? GodotWorldRenderer)?.setSegments(segmentTracker?.segments.orEmpty())
                    }
                    indoorCatching(IndoorPart.RENDER) { r.setOtherRidersEnabled(_pair.value.otherRiders) }
                    rendererWorldQuality = manifest.quality
                    graphicsApplied = null
                    indoorCatching(IndoorPart.RENDER) { applyGraphics(r) }
                    de.trailscape.app.indoor.godot.GodotWorldBridge.enqueuePowerUp(
                        lastActivePowerUpKind?.name ?: "NONE",
                    )
                },
                onFailure = { e -> runtime.replaceRenderer(null, IndoorRenderUi.Failed(null, problemOf(IndoorPart.RENDER, e))) },
            )
        }
        host.attachUi(finishFromHost)
        publishRide(runtime.state.value)
        rideCollectJob = scope.launch { runtime.state.collect { publishRide(it) } }
        soundEngine?.resume()
    }

    private fun showStartProblem(problem: IndoorProblem) {
        if (soundEngineLazy.isInitialized()) soundEngine?.pause()
        val st = rideStatic ?: return
        _ride.value = IndoorRideUi(
            routeName = st.routeName,
            session = null,
            trainerName = st.trainerName,
            trainer = TrainerConnection.OFF,
            shifter = null,
            shifterBatteryPct = null,
            render = IndoorRenderUi.NoWorld,
            camera = st.camera,
            profile = st.profile,
            notice = null,
            demoPowerW = st.demoPowerW,
            demoCadenceRpm = st.demoCadenceRpm,
            ghostLabel = st.ghostLabel,
            ergTitle = st.ergTitle,
            attribution = st.attribution,
            startProblem = problem,
            atmosphere = st.atmosphere,
            soundEnabled = st.soundEnabled,
            isPowerMeterSource = st.isPowerMeterSource,
        )
    }

    private fun publishRide(rs: IndoorRuntimeState) {
        val st = rideStatic ?: return
        rs.session?.let { s ->
            if (rideStartRouteM == null && s.phase != IndoorPhase.READY && !(s.phase == IndoorPhase.PAUSED && s.elapsedS == 0)) {
                // Beim ersten Tritt: Stelle minus das schon Gefahrene (hier fast 0).
                var d = s.routeDistM - s.totals.distanceM
                if (d < -1.0 && st.routeIsLoop) d += st.routeLengthM
                rideStartRouteM = d.coerceAtLeast(0.0)
                hostRide?.closer?.startRouteM = rideStartRouteM
            }
        }
        applySky(force = false)
        val trailLive = trail.update(rs.session)?.takeIf { _pair.value.trailOverlays }
        val pSim = pacerSim
        val aSim = ambientPeloton
        val sess = rs.session
        var pState = latestPacerState
        var aState = latestAmbientState
        val dtS = if (sess != null && sess.phase == IndoorPhase.RUNNING) {
            val d = if (lastPacerStepMs == 0L) 0.0 else ((sess.nowMs - lastPacerStepMs) / 1000.0).coerceIn(0.0, 2.0)
            lastPacerStepMs = sess.nowMs
            d
        } else {
            // Nach Pause/Auto-Pause nicht mit altem Zeitstempel 2 s vorspringen.
            if (sess != null) lastPacerStepMs = sess.nowMs
            0.0
        }
        val prof = profile()
        if (pSim != null && sess != null && sess.phase == IndoorPhase.RUNNING) {
            pState = pSim.step(dtS, sess.distM, sess.speedMps)
            latestPacerState = pState
            activeRuntime?.setDraftFactor(pState.draftFactor)
            activeRuntime?.setTelemetryContext(ftpW = prof.eftpW, draftSavingsPct = pState.draftSavingsPct)
            activeRuntime?.setPacerActors(
                pacer = de.trailscape.core.indoor.world.PacerWorldActor(
                    distM = pState.pacerDistM,
                    speedMps = pState.pacerSpeedMps,
                    cadenceRpm = pState.pacerCadenceRpm,
                    badgeColorHex = pState.tier.badgeColorHex,
                ),
                pack = pState.packRiders.map { bot ->
                    de.trailscape.core.indoor.world.PacerWorldActor(
                        distM = bot.distM,
                        speedMps = bot.speedMps,
                        cadenceRpm = pState.pacerCadenceRpm,
                        badgeColorHex = pState.tier.badgeColorHex,
                    )
                },
            )
        } else if (pSim == null && aSim != null && sess != null && sess.phase == IndoorPhase.RUNNING) {
            aState = aSim.step(dtS, sess.distM, sess.speedMps)
            latestAmbientState = aState
            activeRuntime?.setDraftFactor(aState.draftFactor)
            activeRuntime?.setTelemetryContext(ftpW = prof.eftpW, draftSavingsPct = aState.draftSavingsPct)
            activeRuntime?.setPacerActors(pacer = null, pack = aSim.worldActors())
            aState.justOvertaken?.let { pass ->
                progressionTracker?.awardBonus(
                    nowMs = sess.nowMs,
                    xp = pass.rewardXp,
                    drops = pass.rewardDrops,
                    toast = texts.overtakeToast(pass.riderName, pass.rewardXp, pass.rewardDrops),
                )
                de.trailscape.app.indoor.IndoorGameAudio.playOvertakePing()
            }
        } else {
            if (pSim == null && aSim == null) activeRuntime?.setPacerActors(null, emptyList())
            val fallbackPct = pState?.draftSavingsPct ?: aState?.draftSavingsPct ?: 0
            activeRuntime?.setTelemetryContext(ftpW = prof.eftpW, draftSavingsPct = fallbackPct)
        }
        // Power-Up ticken + an jedem 2-km-Bogen ein neues Power-Up + +30 XP vergeben
        val puCtrl = powerUpController
        if (puCtrl != null && sess != null && sess.phase == IndoorPhase.RUNNING) {
            val mods = puCtrl.tick(dtS)
            val activePu = puCtrl.state.active
            if (activePu != lastActivePowerUpKind) {
                lastActivePowerUpKind = activePu
                de.trailscape.app.indoor.godot.GodotWorldBridge.enqueuePowerUp(activePu?.name ?: "NONE")
            }
            activeRuntime?.setPowerUpModifiers(mods)
            val archIdx = (sess.totals.distanceM / 2000.0).toInt()
            if (archIdx > lastArchMilestoneIdx) {
                lastArchMilestoneIdx = archIdx
                val awarded = puCtrl.awardNext(sess.gradePct)
                if (awarded != null) {
                    powerUpAwardCount++
                }
                progressionTracker?.awardArchBonus(sess.nowMs, "+30 XP · Power-Up!")
            }
        }
        // XP, Level, Drops & Pacer-Multiplikator fortschreiben
        val progState = if (sess != null && progressionTracker != null) {
            progressionTracker!!.step(
                nowMs = sess.nowMs,
                dtS = if (sess.phase == IndoorPhase.RUNNING) dtS else 0.0,
                riddenM = sess.totals.distanceM,
                powerW = sess.powerW,
                gradePct = sess.gradePct,
                ergStepIndex = sess.erg?.stepIndex,
                pacerGapM = pState?.gapM,
            ).also { lastProgressionState = it }
        } else {
            lastProgressionState
        }
        // 1-Hz Live-Leistungs- & Puls-Verlauf (letzte 120 Sekunden) fuer das Zwift-Zonenband
        if (sess != null && sess.phase == IndoorPhase.RUNNING && sess.totals.movingS != lastHistorySec) {
            lastHistorySec = sess.totals.movingS
            powerHistoryRing.addLast(sess.powerW ?: 0)
            hrHistoryRing.addLast(sess.hrBpm)
            while (powerHistoryRing.size > 120) powerHistoryRing.removeFirst()
            while (hrHistoryRing.size > 120) hrHistoryRing.removeFirst()
        }
        val rideOnNow = sess != null && sess.nowMs <= rideOnUntilMs
        val ergStarState = ergStarTracker.step(sess?.erg, sess?.powerW)
        if (ergStarState.justEarnedStar) {
            de.trailscape.app.indoor.IndoorGameAudio.playIntervalStarChime()
        }
        if (progState != null && progState.level > lastKnownLevel) {
            lastKnownLevel = progState.level
            de.trailscape.app.indoor.IndoorGameAudio.playLevelUpFanfare()
            de.trailscape.app.indoor.godot.GodotWorldBridge.enqueueConfetti()
        }
        val isGermanUi = texts.languageTag().startsWith("de", ignoreCase = true)
        val selfLabelUi = texts.selfLabel()
        val nearby = when {
            pSim != null && pState != null && sess != null -> pSim.nearbyList(
                state = pState,
                riderDistM = sess.distM,
                riderSpeedMps = sess.speedMps,
                riderPowerW = sess.powerW,
                riderMassKg = prof.weightKg,
                selfLabel = selfLabelUi,
                german = isGermanUi,
                ghostDistM = sess.ghost?.distM,
                ghostLabel = st.ghostLabel,
                ghostPowerW = sess.ghost?.powerW,
            ).map { row ->
                if (row.isSelf) row.copy(hasKomCrown = hasKomCrown, hasSprintCrown = hasSprintCrown) else row
            }
            aSim != null && sess != null -> aSim.nearbyList(
                riderDistM = sess.distM,
                riderSpeedMps = sess.speedMps,
                riderPowerW = sess.powerW,
                riderMassKg = prof.weightKg,
                selfLabel = selfLabelUi,
                ghostDistM = sess.ghost?.distM,
                ghostLabel = st.ghostLabel,
                ghostPowerW = sess.ghost?.powerW,
            ).map { row ->
                if (row.isSelf) row.copy(hasKomCrown = hasKomCrown, hasSprintCrown = hasSprintCrown) else row
            }
            else -> emptyList()
        }
        val startUi = startUiOf(rs, st)
        if (sess != null) {
            soundEngine?.update(
                SoundTelemetry(
                    speedMps = sess.speedMps,
                    cadenceRpm = (sess.cadenceRpm ?: 0).toDouble(),
                    surface = roadSurfaceSoundOf(sess.surface.name),
                    paused = finishing || sess.phase == IndoorPhase.PAUSED || sess.phase == IndoorPhase.FINISHED || startUi != null,
                ),
            )
            if (st.dayWorkout != null) {
                when (workoutCueTracker.step(sess.phase, sess.mode, sess.erg, active = !finishing && startUi == null)) {
                    WorkoutCueKind.COUNTDOWN_TICK -> soundEngine?.triggerWorkoutCue(isCountdown = true)
                    WorkoutCueKind.INTERVAL_CHANGE -> soundEngine?.triggerWorkoutCue(isCountdown = false)
                    null -> Unit
                }
            }
            val sector = (sess.routeDistM / 2500.0).toInt()
            if (startUi != null || sess.phase == IndoorPhase.READY) {
                lastChimeSector = sector
            } else if (sess.phase == IndoorPhase.RUNNING) {
                if (sector > lastChimeSector) {
                    lastChimeSector = sector
                    soundEngine?.triggerArchChime()
                } else if (sector < lastChimeSector) {
                    lastChimeSector = sector
                }
            }
        }
        val activeSegment = sess?.let { s ->
            segmentTracker?.update(
                nowMs = s.nowMs,
                running = s.phase == IndoorPhase.RUNNING,
                routeDistM = s.routeDistM,
            )
        }
        if (activeSegment != null) {
            if (activeSegmentTrackId != activeSegment.segment.id) {
                activeSegmentTrackId = activeSegment.segment.id
                activeSegmentPowerSum = 0L
                activeSegmentPowerCount = 0
                lastSegmentPowerSampleMs = Long.MIN_VALUE
            }
            if (sess.phase == IndoorPhase.RUNNING && sess.powerW != null && sess.nowMs != lastSegmentPowerSampleMs) {
                lastSegmentPowerSampleMs = sess.nowMs
                activeSegmentPowerSum += sess.powerW!!.toLong()
                activeSegmentPowerCount++
            }
        }
        val completedResult = segmentTracker?.pollCompletedSegmentResult()
        val completedSegment = completedResult?.segment
        if (completedSegment != null && sess != null && !finishing && startUi == null) {
            (_renderer.value as? GodotWorldRenderer)?.let { r ->
                indoorCatching(IndoorPart.RENDER) { r.triggerSegmentComplete(completedSegment) }
            }
            soundEngine?.triggerArchChime()
            val segKey = de.trailscape.core.indoor.SegmentBattle.segmentKey(st.routeKey, completedSegment.id)
            val targets = st.segmentTargetsById[completedSegment.id]
                ?: de.trailscape.core.indoor.SegmentBattle.benchmarkTargets(
                    lengthM = completedSegment.lengthM,
                    avgGradePct = completedSegment.avgGradePct,
                    isClimb = completedSegment.isClimb,
                    ftpW = prof.eftpW,
                    massKg = prof.weightKg,
                )
            val avgSegW = if (activeSegmentPowerCount > 0) (activeSegmentPowerSum / activeSegmentPowerCount).toInt() else null
            val segElapsedS = completedResult.elapsedSec.takeIf { it > 0 }
                ?: (completedSegment.lengthM / sess.speedMps.coerceAtLeast(3.0)).roundToInt().coerceAtLeast(1)
            var evaluatedSegResult: de.trailscape.core.indoor.SegmentFinishResult? = null
            cachedSegmentLeaderboard = de.trailscape.app.indoor.SegmentLeaderboardStore.update(store) { b ->
                val (res, updatedBoard) = de.trailscape.core.indoor.SegmentBattle.evaluateFinish(
                    segmentId = completedSegment.id,
                    segmentName = completedSegment.name,
                    isClimb = completedSegment.isClimb,
                    segmentKey = segKey,
                    elapsedSec = segElapsedS,
                    avgWatts = avgSegW,
                    nowMs = wallClock(),
                    leaderboard = b,
                    targets = targets,
                )
                evaluatedSegResult = res
                updatedBoard
            }
            val segResult = evaluatedSegResult!!
            progressionTracker?.awardBonus(
                nowMs = sess.nowMs,
                xp = segResult.bonusXp,
                drops = segResult.bonusDrops,
                toast = null,
            )
            if (segResult.isCrown) {
                if (completedSegment.isClimb) {
                    hasKomCrown = true
                    if ("KOM" !in earnedCrownLabels) earnedCrownLabels.add("KOM")
                } else {
                    hasSprintCrown = true
                    if ("Sprint" !in earnedCrownLabels) earnedCrownLabels.add("Sprint")
                }
                de.trailscape.app.indoor.IndoorGameAudio.playKomFanfare()
                de.trailscape.app.indoor.godot.GodotWorldBridge.enqueueConfetti()
            } else {
                de.trailscape.app.indoor.IndoorGameAudio.playIntervalStarChime()
            }
            latestSegmentResultBanner = segResult
            segmentResultBannerUntilMs = sess.nowMs + 5_000L
            activeSegmentTrackId = null
        }

        // Segment-Rivalen-Delta waehrend der Befahrung (gecachte Bestenliste, kein 10-Hz-JSON-Parse)
        var segTargetSec: Int? = null
        var segDeltaSec: Int? = null
        if (activeSegment != null) {
            val segKey = de.trailscape.core.indoor.SegmentBattle.segmentKey(st.routeKey, activeSegment.segment.id)
            val board = cachedSegmentLeaderboard
            val targets = st.segmentTargetsById[activeSegment.segment.id]
                ?: de.trailscape.core.indoor.SegmentBattle.benchmarkTargets(
                    lengthM = activeSegment.totalM,
                    avgGradePct = activeSegment.avgGradePct,
                    isClimb = activeSegment.isClimb,
                    ftpW = prof.eftpW,
                    massKg = prof.weightKg,
                )
            val (tgt, dlt) = de.trailscape.core.indoor.SegmentBattle.liveTargetAndDeltaSec(
                segmentKey = segKey,
                leaderboard = board,
                targets = targets,
                progress = activeSegment.progress,
                elapsedSec = activeSegment.elapsedSec,
            )
            segTargetSec = tgt
            segDeltaSec = dlt
        }

        val baseDraftFactor = pState?.draftFactor ?: aState?.draftFactor ?: 1.0
        val draftBoost = puCtrl?.currentModifiers()?.draftBoostMultiplier ?: 1.0
        val effectiveDraftFactor = if (draftBoost > 1.0 && baseDraftFactor < 1.0) {
            (1.0 - (1.0 - baseDraftFactor) * draftBoost).coerceIn(0.60, 1.0)
        } else {
            baseDraftFactor
        }
        val effectiveDraftPct = maxOf(
            pState?.draftSavingsPct ?: 0,
            aState?.draftSavingsPct ?: 0,
            if (effectiveDraftFactor < 1.0) ((1.0 - effectiveDraftFactor) * 100.0).roundToInt() else 0,
        )

        // Spontane Free-Ride Blitz-Challenges (nur SIM, ausserhalb aktiver Segmente)
        if (sess != null && !finishing && startUi == null) {
            val mcRes = miniChallengeEngine.step(
                dtS = if (sess.phase == IndoorPhase.RUNNING) dtS else 0.0,
                running = sess.phase == IndoorPhase.RUNNING,
                isSimMode = st.mode == IndoorMode.SIM,
                inActiveSegment = activeSegment != null,
                powerW = sess.powerW,
                ftpW = prof.eftpW,
                cadenceRpm = sess.cadenceRpm,
                gradePct = sess.gradePct,
                draftSavingsPct = effectiveDraftPct,
                hasOtherRiders = pSim != null || aSim != null,
            )
            activeMiniChallenge = mcRes.active
            mcRes.completed?.let { done ->
                progressionTracker?.awardBonus(
                    nowMs = sess.nowMs,
                    xp = done.bonusXp,
                    drops = done.bonusDrops,
                    toast = texts.miniChallengeDoneToast(done.bonusXp, done.bonusDrops, done.comboCount),
                )
                de.trailscape.app.indoor.IndoorGameAudio.playChallengeComplete()
            }
        }

        // Route-Badge-Fortschritt & sofortige Freischaltung bei 100 % der Strecke
        val routeNotYetBadged = st.routeKey.isNotBlank() && st.routeKey !in _riderProgression.value.completedRoutes
        val routeBadgeProg = if (routeNotYetBadged && !routeBadgeUnlockedThisRide && st.routeLengthM >= 500.0 && sess != null) {
            (sess.totals.distanceM / st.routeLengthM).toFloat().coerceIn(0f, 1f)
        } else {
            null
        }
        if (routeNotYetBadged && !routeBadgeUnlockedThisRide && st.routeLengthM >= 500.0 && sess != null &&
            sess.phase == IndoorPhase.RUNNING && sess.totals.distanceM >= st.routeLengthM && startUi == null
        ) {
            routeBadgeUnlockedThisRide = true
            routeBadgeBannerText = st.routeName
            routeBadgeBannerUntilMs = sess.nowMs + 5_500L
            progressionTracker?.awardBonus(
                nowMs = sess.nowMs,
                xp = 250L,
                drops = 400L,
                toast = null,
            )
            de.trailscape.app.indoor.IndoorGameAudio.playRouteBadgeFanfare()
            de.trailscape.app.indoor.godot.GodotWorldBridge.enqueueConfetti()
        }

        val draftSavingsW = if (sess != null && sess.phase == IndoorPhase.RUNNING && effectiveDraftFactor < 1.0) {
            estimateDraftSavingsW(
                speedMps = sess.speedMps,
                draftFactor = effectiveDraftFactor,
                headwindMps = sess.headwindMps,
                cdaM2 = prof.cda,
                driveEfficiency = prof.driveEfficiency,
            )
        } else {
            0
        }
        val updatedProg = lastProgressionState
        _ride.value = IndoorRideUi(
            routeName = st.routeName,
            session = rs.session,
            trainerName = st.trainerName,
            trainer = rs.trainer,
            shifter = rs.shifter,
            shifterBatteryPct = rs.shifterBatteryPct,
            render = rs.render,
            camera = st.camera,
            profile = st.profile,
            notice = rs.notice,
            demoPowerW = st.demoPowerW,
            demoCadenceRpm = st.demoCadenceRpm,
            ghostLabel = st.ghostLabel,
            ergTitle = st.ergTitle,
            attribution = st.attribution,
            runtimeProblem = rs.problem,
            ghostOutdoor = st.ghostOutdoor,
            start = startUi,
            dayEnd = dayEndOf(rs, st),
            trail = trailLive,
            room = if (st.roomRide) roomController?.ride?.value else null,
            ergWorkout = st.dayWorkout,
            draftSavingsPct = effectiveDraftPct,
            draftSavingsW = draftSavingsW,
            activeSegment = activeSegment,
            nearbyRiders = nearby,
            minimapPoints = st.minimapPoints,
            pacerDistM = pState?.pacerDistM,
            pacerColorHex = pState?.tier?.badgeColorHex,
            progression = updatedProg,
            powerUp = puCtrl?.state ?: de.trailscape.core.indoor.PowerUpState(),
            powerHistoryW = powerHistoryRing.toList(),
            hrHistoryBpm = hrHistoryRing.toList(),
            ftpW = prof.eftpW,
            riderWeightKg = prof.weightKg,
            rideOnActive = rideOnNow,
            ergStar = ergStarState,
            atmosphere = st.atmosphere,
            soundEnabled = st.soundEnabled,
            isPowerMeterSource = st.isPowerMeterSource,
            ergTargetCadenceRpm = run {
                val activeErg = sess?.erg
                if (st.mode == IndoorMode.ERG && activeErg != null && !activeErg.done) {
                    _selectedLibraryWorkout.value?.cadenceTargetForStep(activeErg.stepIndex)
                } else {
                    null
                }
            },
            chaseTarget = aState?.chaseTarget,
            segmentTargetSec = segTargetSec,
            segmentDeltaSec = segDeltaSec,
            segmentFinalKick = activeSegment != null && activeSegment.remainingM <= 150.0,
            segmentResultBanner = if (sess != null && sess.nowMs <= segmentResultBannerUntilMs) latestSegmentResultBanner else null,
            hasKomCrown = hasKomCrown,
            hasSprintCrown = hasSprintCrown,
            miniChallenge = activeMiniChallenge,
            routeBadgeProgress = routeBadgeProg,
            routeBadgeUnlockedBanner = if (sess != null && sess.nowMs <= routeBadgeBannerUntilMs) routeBadgeBannerText else null,
            powerUpAwardCount = powerUpAwardCount,
        )
    }

    private fun roadSurfaceSoundOf(surfaceName: String): RoadSurfaceSound {
        val upper = surfaceName.uppercase()
        return when {
            "GRAVEL" in upper || "DIRT" in upper || "UNPAVED" in upper || "COMPACTED" in upper -> RoadSurfaceSound.GRAVEL
            "COBBLE" in upper || "PAVING" in upper || "SETT" in upper -> RoadSurfaceSound.COBBLE
            else -> RoadSurfaceSound.ASPHALT
        }
    }

    /** Einheit und Strecke enden nicht gleichzeitig ([dayRideEnd]); `null` = nichts anzubieten. */
    private fun dayEndOf(rs: IndoorRuntimeState, st: RideStatic): IndoorDayEndUi? {
        val s = rs.session ?: return null
        val w = st.dayWorkout ?: return null
        val kind = runCatching { dayRideEnd(s) }.getOrDefault(DayRideEnd.NONE)
        if (kind == DayRideEnd.NONE || kind == dismissedDayEnd) return null
        val remaining = s.erg?.let { e -> runCatching { ergRemainingS(w, e) }.getOrDefault(0) } ?: 0
        return IndoorDayEndUi(kind, ((remaining + 59) / 60).coerceAtLeast(if (kind == DayRideEnd.ROUTE_DONE_EARLY) 1 else 0))
    }

    /** „Ausfahren" bzw. Hinweis weggetippt — fuer diese Fahrt nicht wieder anbieten. */
    fun dismissDayEnd() {
        dismissedDayEnd = _ride.value?.dayEnd?.kind ?: return
        republishRide()
    }

    /** Startpunkt-Wahl fuer das HUD, solange sich der Fahrer versetzen laesst. */
    private fun startUiOf(rs: IndoorRuntimeState, st: RideStatic): IndoorStartUi? {
        val s = rs.session ?: return null
        // Im Raum gibt es keine Startpunkt-Wahl: Alle stehen am Anfang.
        if (st.roomRide) return null
        if (!rs.canMoveStart || rs.finished || st.profile == null) return null
        if (s.phase != IndoorPhase.READY && s.phase != IndoorPhase.PAUSED) return null
        return IndoorStartUi(
            selectedM = s.routeDistM,
            maxM = st.startMaxM,
            // „Weiter bei …" gilt nur vor dem ersten Tritt; in der Pause wird frei versetzt.
            resumeM = if (s.phase == IndoorPhase.READY) st.resumeM else null,
            held = rs.startHeld,
            pedalStarts = rs.pedalStarts,
        )
    }

    private fun republishRide() {
        activeRuntime?.let { publishRide(it.state.value) }
    }

    private fun ghostLabelOf(ghost: IndoorGhostOption): String? = when (ghost) {
        IndoorGhostOption.None -> null
        is IndoorGhostOption.PastRide -> ghost.label
        is IndoorGhostOption.ConstantPower -> texts.ghostConstantPowerLabel(ghost.watts)
        is IndoorGhostOption.Challenge -> ghost.label
    }

    private fun ghostSpecOf(ghost: IndoorGhostOption): GhostSpec = when (ghost) {
        IndoorGhostOption.None -> GhostSpec.None
        is IndoorGhostOption.ConstantPower -> GhostSpec.ConstantPower(ghost.watts.toDouble())
        is IndoorGhostOption.PastRide -> {
            val ride = selectedRide?.takeIf { it.id == ghost.rideId }
            val timed = ride?.points?.count { it.time != null } ?: 0
            if (ride != null && timed >= 2) GhostSpec.PastRide(ghost.label, ride.points) else GhostSpec.None
        }
        is IndoorGhostOption.Challenge ->
            challengeController.rideable(ghost.challengeId)?.let { GhostSpec.Shared(ghost.label, it.curve) } ?: GhostSpec.None
    }

    private fun fallbackRiderSetup(p: TrainingProfile): RiderSetup = RiderSetup(
        riderMassKg = p.weightKg,
        bikeMassKg = p.setupMassKg,
        cdaM2 = p.cda,
        profileCrr = p.crr,
        ftpW = p.eftpW,
        driveEfficiency = p.driveEfficiency,
    )

    fun shift(event: ShifterEvent) {
        activeRuntime?.shift(event)
    }

    fun adjustErg(deltaPct: Int) {
        activeRuntime?.adjustErg(deltaPct)
    }

    fun skipErgStep() {
        activeRuntime?.skipErgStep()
    }

    private fun minimapPointsOf(route: IndoorRoute): List<Pair<Float, Float>> {
        val pts = route.points
        if (pts.size < 2) return emptyList()
        val step = maxOf(1, pts.size / 100)
        val sampled = buildList {
            var i = 0
            while (i < pts.size) {
                add(pts[i])
                i += step
            }
            if (last() !== pts.last()) add(pts.last())
        }
        val minLat = sampled.minOf { it.lat }
        val maxLat = sampled.maxOf { it.lat }
        val minLon = sampled.minOf { it.lon }
        val maxLon = sampled.maxOf { it.lon }
        val spanLat = (maxLat - minLat).coerceAtLeast(1e-5)
        val spanLon = (maxLon - minLon).coerceAtLeast(1e-5)
        val span = maxOf(spanLat, spanLon)
        val padLon = (span - spanLon) / 2.0
        val padLat = (span - spanLat) / 2.0
        return sampled.map { p ->
            val nx = ((p.lon - minLon + padLon) / span).toFloat().coerceIn(0f, 1f)
            val ny = (1.0 - (p.lat - minLat + padLat) / span).toFloat().coerceIn(0f, 1f)
            nx to ny
        }
    }

    fun pauseRide() {
        activeRuntime?.pause()
        if (soundEngineLazy.isInitialized()) soundEngine?.pause()
    }

    fun resumeRide() {
        activeRuntime?.resume()
        if (soundEngineLazy.isInitialized()) soundEngine?.resume()
    }

    /** Schaltet die prozedurale Fahrgeraeusch-Synthese um. */
    fun toggleSound() {
        val st = rideStatic ?: return
        val next = !(soundEngine?.isEnabled() ?: st.soundEnabled)
        soundEngine?.setEnabled(next)
        de.trailscape.app.indoor.IndoorGameAudio.enabled = next
        rideStatic = st.copy(soundEnabled = next)
        republishRide()
    }

    fun dismissNotice() {
        activeRuntime?.dismissNotice()
    }

    // -----------------------------------------------------------------------
    // Startpunkt und Fortsetzen
    // -----------------------------------------------------------------------

    /** Setzt den Fahrer an [routeDistM] (Meter auf der Strecke) — vor dem ersten Tritt und in der Pause. */
    fun moveStart(routeDistM: Double) {
        val st = rideStatic ?: return
        if (_ride.value?.start == null) return
        activeRuntime?.moveStart(IndoorStartPoints.clamp(routeDistM, st.routeLengthM, st.routeIsLoop))
    }

    /** Feinknoepfe −/+: um [deltaM] Meter verschieben. */
    fun nudgeStart(deltaM: Double) {
        val st = rideStatic ?: return
        val current = _ride.value?.start ?: return
        activeRuntime?.moveStart(IndoorStartPoints.nudge(current.selectedM, deltaM, st.routeLengthM, st.routeIsLoop))
    }

    /** „Losfahren": Die Fahrt beginnt mit dem ersten Tritt an der gewaehlten Stelle. */
    fun releaseStart() {
        // Im offenen Raum loest nur der gemeinsame Start die Fahrt (IndoorRoomController.tick).
        if (rideStatic?.roomRide == true && roomController?.openRouteKey() != null) return
        activeRuntime?.releaseStart()
    }

    private fun resumeKeyOf(option: IndoorRouteOption): String = KEY_RESUME_PREFIX + option.key

    private fun readResume(key: String): IndoorResumePoint? =
        runCatching { IndoorResumePoint.fromJson(store.getString(key)) }.getOrNull()

    /**
     * Merkt die Stelle, an der die Fahrt endete, bzw. loescht sie am Ziel
     * (Regeln: [IndoorStartPoints.afterStop]).
     */
    private fun rememberPosition(st: RideStatic?, last: IndoorSessionState?) {
        val key = st?.resumeKey ?: return
        last ?: return
        val point = IndoorStartPoints.afterStop(last.routeDistM, st.routeLengthM, st.routeIsLoop, wallClock())
        runCatching {
            if (point == null) store.remove(key) else store.setString(key, point.toJson())
        }
    }

    /** Regler „Leistung" des Demo-Trainers (0..600 W). */
    fun setDemoPower(watts: Int) {
        val st = rideStatic ?: return
        if (st.demoPowerW == null) return
        val w = watts.coerceIn(0, DEMO_MAX_POWER_W)
        rideStatic = st.copy(demoPowerW = w)
        activeRuntime?.setDemoInput(w, st.demoCadenceRpm ?: DEMO_DEFAULT_CADENCE_RPM)
        republishRide()
    }

    /** Regler „Trittfrequenz" des Demo-Trainers (0..130 U/min). */
    fun setDemoCadence(rpm: Int) {
        val st = rideStatic ?: return
        if (st.demoCadenceRpm == null) return
        val c = rpm.coerceIn(0, DEMO_MAX_CADENCE_RPM)
        rideStatic = st.copy(demoCadenceRpm = c)
        activeRuntime?.setDemoInput(st.demoPowerW ?: DEMO_DEFAULT_POWER_W, c)
        republishRide()
    }

    /** Kamera wechseln (Hauptthread). */
    fun setCamera(mode: CameraMode) {
        val st = rideStatic ?: return
        rideStatic = st.copy(camera = mode)
        _renderer.value?.let { r -> indoorCatching(IndoorPart.RENDER) { r.setCamera(mode) } }
        republishRide()
    }

    /** Schaltet die Atmosphaere der 3D-Welt zyklisch um (Tag -> Abendlicht -> Nacht -> Regen -> Winter -> Dynamisch). */
    fun cycleAtmosphere() {
        val st = rideStatic ?: return
        val next = when (st.atmosphere) {
            IndoorAtmosphere.DAY -> IndoorAtmosphere.GOLDEN
            IndoorAtmosphere.GOLDEN -> IndoorAtmosphere.NIGHT
            IndoorAtmosphere.NIGHT -> IndoorAtmosphere.RAIN
            IndoorAtmosphere.RAIN -> IndoorAtmosphere.WINTER
            IndoorAtmosphere.WINTER -> IndoorAtmosphere.DYNAMIC
            IndoorAtmosphere.DYNAMIC -> IndoorAtmosphere.DAY
        }
        atmosphereManualOverride = true
        rideStatic = st.copy(atmosphere = next)
        republishRide()
        val (sky, rain, snow) = when (next) {
            IndoorAtmosphere.DAY -> Triple(SkySetting(hourOfDay = 15.5, dayOfYear = IndoorDaylight.PRESET_DAY_OF_YEAR, haze = 0.22), false, false)
            IndoorAtmosphere.GOLDEN -> Triple(SkySetting(hourOfDay = 19.15, dayOfYear = IndoorDaylight.PRESET_DAY_OF_YEAR, haze = 0.35), false, false)
            IndoorAtmosphere.NIGHT -> Triple(SkySetting(hourOfDay = 22.3, dayOfYear = IndoorDaylight.PRESET_DAY_OF_YEAR, haze = 0.20), false, false)
            IndoorAtmosphere.RAIN -> Triple(SkySetting(hourOfDay = 14.0, dayOfYear = IndoorDaylight.PRESET_DAY_OF_YEAR, haze = 0.78), true, false)
            IndoorAtmosphere.WINTER -> Triple(SkySetting(hourOfDay = 11.2, dayOfYear = IndoorDaylight.PRESET_DAY_OF_YEAR, haze = 0.68), false, true)
            IndoorAtmosphere.DYNAMIC -> Triple(SkySetting(hourOfDay = 18.0, dayOfYear = IndoorDaylight.PRESET_DAY_OF_YEAR, haze = 0.28), false, false)
        }
        _renderer.value?.let { r ->
            indoorCatching(IndoorPart.RENDER) {
                r.setSky(sky)
                (r as? GodotWorldRenderer)?.setSkyMode(next.name)
                (r as? GodotWorldRenderer)?.setWeather(rain = rain, gravel = false, snow = snow)
            }
        }
    }

    /**
     * Die App verlaesst den Vordergrund. Laeuft die Fahrt im Vordergrunddienst
     * (docs/indoor/hintergrund.md), geht sie weiter und wird nur sofort
     * gesichert; sonst pausiert sie wie bisher.
     */
    fun onAppBackground() {
        activeRuntime?.let { runtime -> if (runsInBackground) runtime.requestJournal() else runtime.onAppBackground() }
        activePreview?.onAppBackground()
        if (soundEngineLazy.isInitialized()) soundEngine?.pause()
    }

    fun onAppForeground() {
        activeRuntime?.onAppForeground()
        if (activeRuntime != null && soundEngineLazy.isInitialized()) soundEngine?.resume()
    }

    /**
     * Beendet die Fahrt (Knopf „Beenden" nach Halten) und zeigt die
     * Auswertung. Ohne laufende Fahrt (Start scheiterte) zurueck zu „Welt laden".
     */
    fun finishRide() {
        if (soundEngineLazy.isInitialized()) soundEngine?.pause()
        val runtime = activeRuntime
        if (runtime == null) {
            calibrationRequested = false
            feelController.endCalibration()
            _ride.value = null
            rideStatic = null
            _stage.value = IndoorStage.WORLD
            return
        }
        if (finishing) return
        finishing = true
        scope.launch {
            val record = runtime.finish()
            feelController.endRide()
            rememberPosition(rideStatic, runtime.state.value.session)
            rideCollectJob?.cancel()
            rideCollectJob = null
            publishRide(runtime.state.value)
            if (soundEngineLazy.isInitialized()) soundEngine?.pause()
            destroyRenderer()
            segmentTracker = null
            _summary.value = summaryOf(record, runtime.state.value)
            activeRuntime = null
            endBackgroundRide()
            // Zu kurz fuer eine Tour: nichts zu sichern. Sonst bleibt die
            // Sicherung, bis gespeichert oder verworfen ist (Prozesstod in der
            // Auswertung → wiederhergestellte Tour beim naechsten Start).
            if (record != null && pendingRide == null && _summary.value?.tooShort == true) journal?.discard()
            roomController?.onRideEnded()
            _stage.value = IndoorStage.SUMMARY
        }
    }

    // -----------------------------------------------------------------------
    // 5. Auswertung
    // -----------------------------------------------------------------------

    private fun summaryOf(record: IndoorRideRecord?, rs: IndoorRuntimeState): IndoorSummaryUi {
        val st = rideStatic
        val name = st?.routeName ?: routeName
        val startKm = rideStartRouteM?.takeIf { it >= MIN_SHOWN_START_M }?.let { it / 1000.0 }
        pendingRide = record?.let { r ->
            val rideName = if (startKm != null) texts.rideNameFrom(name, startKm) else texts.rideName(name)
            runCatching { indoorRideToRide(r, rideName) }.getOrNull()
        }
        rideDateIso = record?.let {
            java.time.Instant.ofEpochMilli(it.startedAtEpochMs).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
        }
        val totals = record?.totals ?: rs.session?.totals
        val progBefore = gameStore?.let { runCatching { it.loadProgression() }.getOrNull() } ?: _riderProgression.value
        val badgeKey = if (routeBadgeUnlockedThisRide) {
            st?.routeKey?.takeIf { it.isNotBlank() } ?: record?.routeId?.takeIf { it.isNotBlank() }
        } else {
            null
        }
        progressionTracker?.let { tracker ->
            // Genau einmal gutschreiben, und nur den Zuwachs dieser Fahrt.
            progressionTracker = null
            val earned = tracker.earned(completedRouteId = badgeKey, previousCompleted = progBefore.completedRoutes)
            val newRoutes = buildSet {
                badgeKey?.let(::add)
                if (routeBadgeUnlockedThisRide && st?.routeKey?.isNotBlank() == true) add(st.routeKey)
                record?.routeId?.takeIf { routeBadgeUnlockedThisRide && it.isNotBlank() }?.let(::add)
            }
            _riderProgression.value = gameStore
                ?.let { runCatching { it.addReward(earned.xp, earned.drops, newRoutes) }.getOrNull() }
                ?: progBefore.copy(
                    totalXp = progBefore.totalXp + earned.xp,
                    totalDrops = progBefore.totalDrops + earned.drops,
                    completedRoutes = progBefore.completedRoutes + newRoutes,
                )
        }
        val progAfter = _riderProgression.value
        val movingS = totals?.movingS ?: 0
        val distanceM = totals?.distanceM ?: 0.0
        val finalDistKm = record?.stats?.distanceKm ?: (distanceM / 1000.0)
        val finalAscM = totals?.ascentM ?: 0.0
        val computedLoot = if (movingS >= MIN_INDOOR_RIDE_S) {
            val baseLoot = de.trailscape.core.GameQuestsAndShop.computeRideLoot(
                distanceKm = finalDistKm,
                ascentM = finalAscM,
                newTilesCount = 0,
                before = progBefore,
            )
            val earnedXp = (progAfter.totalXp - progBefore.totalXp).coerceAtLeast(0L)
            val earnedDrops = (progAfter.totalDrops - progBefore.totalDrops).coerceAtLeast(0L)
            baseLoot.copy(
                totalXpGained = maxOf(baseLoot.totalXpGained, earnedXp),
                dropsGained = maxOf(baseLoot.dropsGained, earnedDrops),
                levelAfter = progAfter.level,
                leveledUp = progAfter.level > progBefore.level,
            )
        } else {
            null
        }
        return IndoorSummaryUi(
            routeName = name,
            mode = record?.mode ?: st?.mode ?: IndoorMode.SIM,
            distanceKm = finalDistKm,
            movingS = movingS,
            ascentM = finalAscM,
            avgPowerW = totals?.avgPowerW?.roundToInt(),
            normalizedPowerW = totals?.normalizedPowerW?.roundToInt(),
            avgCadenceRpm = totals?.avgCadenceRpm?.roundToInt(),
            avgHrBpm = totals?.avgHrBpm?.roundToInt(),
            workKj = totals?.workKj?.roundToInt() ?: 0,
            avgSpeedKmh = if (movingS > 0) distanceM / movingS * 3.6 else 0.0,
            laps = record?.laps ?: rs.session?.lap ?: 1,
            ghostLabel = st?.ghostLabel,
            // Vorrang hat die Zeitdifferenz auf demselben Abschnitt (IndoorGhostSection.kt).
            ghostGapS = record?.let { r -> ghostResultOf(r)?.let { if (it.outcome == GhostOutcome.BEHIND) it.seconds else -it.seconds } }
                ?: record?.ghostFinalGapS,
            ghostOutdoor = st?.ghostOutdoor == true,
            ghostSection = record?.ghostSection?.takeIf { st?.ghostOutdoor == true },
            // „Zu kurz" nur bei einer echten Aufzeichnung unter 60 s; fehlt sie
            // (fremder Teil warf in finish()) oder liess sie sich nicht
            // umwandeln, ist das ein eigener Zustand mit dem Grund.
            tooShort = record != null && record.totals.movingS < MIN_INDOOR_RIDE_S,
            recordMissing = pendingRide == null && (record == null || record.totals.movingS >= MIN_INDOOR_RIDE_S),
            recordProblem = if (record == null) rs.problem else null,
            startKm = startKm,
            climbs = trail.efforts(),
            challengeOpponent = challengeOpponent,
            // Teilbar: bekannte Strecke oder Teststrecke, ab dem Start, lang genug, mit Aufzeichnung.
            canShareChallenge = pendingRide != null && shareRef != null && startKm == null &&
                record != null && record.totals.movingS >= MIN_INDOOR_RIDE_S,
            ftpTestResult = if (_selectedLibraryWorkout.value?.isRampTest == true && record != null) {
                de.trailscape.core.indoor.FtpRampTest.evaluateRampTest(
                    record.points,
                    previousFtpW = profile().eftpW.roundToInt(),
                )
            } else {
                null
            },
            lootSummary = computedLoot,
            xpProgressBefore = progBefore.levelProgress,
            xpProgressAfter = progAfter.levelProgress,
            routeBadgeUnlockedName = if (routeBadgeUnlockedThisRide) name else null,
            crownsEarned = earnedCrownLabels.toList(),
        )
    }

    /** Speichert die Fahrt als Indoor-Tour (Fahrten unter 60 s gar nicht). */
    fun saveRide() {
        val ride = pendingRide ?: return
        val current = _summary.value ?: return
        if (current.saving || current.savedRideId != null) return
        _summary.value = current.copy(saving = true, saveFailed = false)
        scope.launch {
            val ok = withContext(io) { runCatching { rideStorage.saveRide(ride) }.isSuccess }
            if (ok) {
                journal?.discard()
                _summary.update { it?.copy(saving = false, savedRideId = ride.id) }
                // Teilbar? Dann fuer das Blatt „Teilen" der Tour festhalten (docs/ux/umbau.md).
                if (current.canShareChallenge) {
                    challengeController.keepDraft(ride.id, shareRoute, ride.points, shareRef, rideDateIso, challengeOpponent != null)
                }
                runCatching { onRideSaved(ride.id) }
            } else {
                _summary.update { it?.copy(saving = false, saveFailed = true) }
            }
        }
    }

    /** Verwirft die Aufzeichnung — danach laesst sie sich nicht mehr speichern. */
    fun discardRide() {
        pendingRide = null
        journal?.discard()
    }

    /** Eine neue Fahrt: zurueck zur Streckenwahl. */
    fun startOver() {
        if (pendingRide != null) journal?.discard()
        calibrationRequested = false
        trail.stop()
        segmentTracker = null
        pendingRide = null
        dayStartPick = null
        pendingDayStartKey = null
        pendingAfterPair = null
        _pairFromRideFlow.value = false
        _summary.value = null
        _ride.value = null
        rideStatic = null
        roomController?.onRideEnded()
        _stage.value = IndoorStage.ROUTE
        loadRouteOptions()
    }

    /**
     * Zurueck-Taste. `true` = im Ablauf verarbeitet; `false` = der Ablauf
     * darf verlassen werden. Waehrend der Fahrt wird sie verschluckt — beendet
     * wird nur ueber „Beenden".
     */
    fun back(): Boolean = when (_stage.value) {
        // Die Startseite ist der Anfang: Zurueck verlaesst den Ablauf.
        IndoorStage.ROUTE -> false
        IndoorStage.PAIR, IndoorStage.SETTINGS -> {
            if (_stage.value == IndoorStage.PAIR) {
                pendingAfterPair = null
                _pairFromRideFlow.value = false
            }
            _stage.value = IndoorStage.ROUTE
            true
        }
        IndoorStage.WORLD -> {
            cancelRunningWorldJob()
            serverController.close()
            // Zum Ansehen geoeffnet: Zurueck verlaesst den Ablauf (dorthin, woher die Vorschau kam).
            if (previewMode) {
                false
            } else {
                _stage.value = IndoorStage.ROUTE
                true
            }
        }
        IndoorStage.PREVIEW -> {
            closePreview()
            false
        }
        IndoorStage.RIDE -> {
            val runtime = activeRuntime
            when {
                runtime == null -> finishRide()
                // Die Laufzeit laeuft, die Sitzung liefert aber keinen Zustand
                // (fremder Teil wirft bei jedem Takt): kein Weg in die Fahrt —
                // alles freigeben und zurueck zu „Welt laden".
                runtime.state.value.session == null && !finishing -> abortRideStart()
                // Laufende Fahrt: beendet wird nur ueber „Beenden".
                else -> Unit
            }
            true
        }
        IndoorStage.SUMMARY -> false
    }

    // -----------------------------------------------------------------------
    // Aufraeumen
    // -----------------------------------------------------------------------

    /** Gibt eine Fahrt frei, die nie einen Sitzungszustand lieferte, und kehrt zu „Welt laden" zurueck. */
    private fun abortRideStart() {
        if (soundEngineLazy.isInitialized()) soundEngine?.pause()
        feelController.endRide()
        feelController.endCalibration()
        calibrationRequested = false
        rideCollectJob?.cancel()
        rideCollectJob = null
        activeRuntime?.close()
        activeRuntime = null
        endBackgroundRide()
        journal?.discard()
        destroyRenderer()
        segmentTracker = null
        _ride.value = null
        rideStatic = null
        roomController?.onRideEnded()
        _stage.value = IndoorStage.WORLD
    }

    private fun destroyRenderer() {
        val r = _renderer.value ?: return
        _renderer.value = null
        skyOrigin = null
        atmosphereManualOverride = false
        indoorCatching(IndoorPart.RENDER) {
            r.setListener(null)
            r.destroy()
        }
    }

    /** Gibt alles frei; eine laufende Fahrt wird ohne Aufzeichnung verworfen. */
    fun release() {
        if (soundEngineLazy.isInitialized()) soundEngine?.release()
        // Der Raum endet mit dem Ablauf: Platz freigeben, Verbindung schliessen.
        roomController?.close()
        feelController.endRide()
        cancelRunningWorldJob()
        serverController.close()
        catalogController.release()
        val runtime = activeRuntime
        val ride = hostRide
        if (runtime != null && ride != null && runsInBackground && !finishing && !runtime.state.value.finished) {
            // Im Hintergrund weiterfahren: Die Fahrt bleibt im Dienst, nur die Oberflaeche geht.
            parkBackgroundRide(runtime, ride)
            return
        }
        rideCollectJob?.cancel()
        activeRuntime?.close()
        activeRuntime = null
        // Eine Sicherung bleibt liegen: Die Fahrt endete ungeplant (die
        // Activity ging), beim naechsten Start der App wird sie zur Tour.
        if (ride != null) endBackgroundRide()
        closePreview()
        destroyRenderer()
    }

    // -----------------------------------------------------------------------
    // Vorschau „Strecke vor der Tour ansehen" (Idee 4, docs/indoor/vorschau.md)
    // -----------------------------------------------------------------------

    /**
     * Oeffnet den Ablauf zum **Ansehen** der Tour [rideId] (geplant oder
     * gefahren): derselbe Weg wie vor einer Fahrt — vorhandene 3D-Ansicht
     * direkt, sonst „Strecke vorbereiten" mit Voranschlag und Datenmenge —,
     * danach die Vorschau statt der Fahrt. Braucht keinen Trainer.
     */
    fun openPreview(rideId: String) {
        if (activeRuntime != null || rideId.isBlank()) return
        previewMode = true
        val option = _route.value.options.filterIsInstance<IndoorRouteOption.Saved>().firstOrNull { it.rideId == rideId }
            ?: IndoorRouteOption.Saved(rideId = rideId, name = "", distanceKm = 0.0, ascentM = 0.0, createdAt = 0L, planned = false)
        selectRoute(option)
        _stage.value = IndoorStage.WORLD
        prepareWorld(autoStart = false)
    }

    /**
     * Startet die Vorschau auf der aufbereiteten Strecke — mit 3D-Ansicht
     * ([withWorld] und eine fertige Welt liegt vor) oder nur auf dem
     * Hoehenprofil. Die Darstellung entsteht wie in [startRide] ueber
     * `parts.createRenderer()` und laedt die Welt ueber `loadWorld` — es gibt
     * keinen zweiten Ladeweg.
     */
    fun startPreview(withWorld: Boolean = true) {
        if (activeRuntime != null) return
        closePreview()
        val manifest = worldManifest
        val dir = worldDir
        val useWorld = withWorld && manifest != null && dir != null
        val routeResult: Result<IndoorRoute> = when {
            useWorld -> indoorCatching(IndoorPart.CORE) { worldRouteOf(manifest, routeName) }
            baseRoute != null -> Result.success(baseRoute!!)
            manifest != null -> indoorCatching(IndoorPart.CORE) { worldRouteOf(manifest, routeName) }
            else -> Result.failure(IllegalStateException("keine Strecke aufbereitet"))
        }
        val route = routeResult.getOrElse {
            _world.value = IndoorWorldUi.RouteUnavailable(problemOf(IndoorPart.APP, it))
            return
        }
        val rider = indoorCatching(IndoorPart.CORE) { parts.riderSetup(profile()) }
            .getOrElse { fallbackRiderSetup(profile()) }
            .let {
                BikePhysicsMapper.applyTo(
                    base = it,
                    avatar = loadActiveAvatar(),
                    surface = route.sampleAt(0.0).surface.kind,
                    realisticBikePhysics = _pair.value.realisticBikePhysics,
                )
            }
        // Gefahrene Tour: 1× = ihr Schnitt (Strecke / Bewegungszeit); Planung: das Modell.
        val rideAvgMps = selectedRide?.takeIf { !it.planned && !it.indoor }?.stats?.let { s ->
            s.movingTimeS?.takeIf { it > 0 }?.let { t -> s.distanceKm * 1000.0 / t }
        }?.takeIf { it.isFinite() && it in PreviewTimeline.MIN_TARGET_SPEED_MPS..PreviewTimeline.MAX_TARGET_SPEED_MPS }
        val timeline = indoorCatching(IndoorPart.CORE) { PreviewTimeline.of(route, rider, targetAvgSpeedMps = rideAvgMps) }
            .getOrElse {
                _world.value = IndoorWorldUi.RouteUnavailable(problemOf(IndoorPart.CORE, it))
                return
            }

        var renderer: WorldRenderer? = null
        var initialRender: IndoorRenderUi = IndoorRenderUi.NoWorld
        if (useWorld) {
            indoorCatching(IndoorPart.RENDER) { parts.createRenderer() }.fold(
                onSuccess = {
                    renderer = it
                    initialRender = IndoorRenderUi.Loading(0, 0)
                },
                onFailure = { initialRender = IndoorRenderUi.Failed(null, problemOf(IndoorPart.RENDER, it)) },
            )
        }
        val controller = IndoorPreviewController(
            player = PreviewPlayer(timeline),
            renderer = renderer,
            scope = scope,
            clock = clock,
            autoLoop = autoLoop,
            routeName = routeName,
            profile = runCatching { indoorProfileOf(route) }.getOrNull(),
            attribution = if (useWorld) manifest.attribution else emptyList(),
            initialRender = initialRender,
            paceFromRide = rideAvgMps != null,
            paceWatts = (rider.ftpW * PreviewTimeline.ENDURANCE_FTP_SHARE).takeIf { it.isFinite() && it > 0 }
                ?.roundToInt() ?: PreviewTimeline.FALLBACK_POWER_W.roundToInt(),
        )
        activePreview = controller
        renderer?.let { r ->
            val loaded = indoorCatching(IndoorPart.RENDER) {
                r.setListener(controller.rendererListener)
                r.loadWorld(dir!!, manifest!!)
            }
            skyOrigin = manifest?.origin
            loaded.exceptionOrNull()?.let { e ->
                controller.rendererListener.onFailure(RenderFailure.INTERNAL, problemOf(IndoorPart.RENDER, e).detail)
            }
            _renderer.value = r
            applySky(force = true)
            indoorCatching(IndoorPart.RENDER) {
                (r as? GodotWorldRenderer)?.setSegments(IndoorSegmentTracker.deriveSegments(route))
            }
            indoorCatching(IndoorPart.RENDER) { r.setOtherRidersEnabled(_pair.value.otherRiders) }
        }
        _preview.value = controller.ui.value
        previewCollectJob = scope.launch { controller.ui.collect { _preview.value = it } }
        _stage.value = IndoorStage.PREVIEW
        controller.start()
    }

    fun previewTogglePlay() = activePreview?.togglePlay()

    fun previewCycleSpeed() = activePreview?.cycleSpeed()

    fun previewSeek(distM: Double) = activePreview?.seekTo(distM)

    fun previewSetCamera(mode: CameraMode) = activePreview?.setCamera(mode)

    /** Beendet die Vorschau und gibt die Darstellung frei. */
    fun closePreview() {
        previewCollectJob?.cancel()
        previewCollectJob = null
        val controller = activePreview ?: return
        activePreview = null
        controller.close()
        destroyRenderer()
        _preview.value = null
    }

    override fun onCleared() {
        if (soundEngineLazy.isInitialized()) soundEngine?.release()
        release()
        super.onCleared()
    }

    init {
        // Am Ende der Klasse, damit alle Felder schon belegt sind.
        _backgroundRide.value = readBackgroundRide()
        gameStore?.let { game ->
            this.scope.launch { game.progress.collect { _riderProgression.value = it.progression } }
        }
    }

    companion object {
        /** Schluessel des Demo-Schalters im [KeyValueStore]. */
        const val KEY_DEMO_TRAINER = "trailscape.indoor.demo_trainer"

        /** Schluessel „Leistungsmesser als Trainer nutzen“ im [KeyValueStore]. */
        const val KEY_USE_POWER_METER_AS_TRAINER = "trailscape.indoor.use_power_meter"

        /** Schluessel des Kettenblatts am Trainer (Zaehne) im [KeyValueStore]. */
        const val KEY_CHAINRING_TEETH = "trailscape.indoor.chainring_teeth"

        /**
         * Vorsilbe der gemerkten Stelle je Strecke im [KeyValueStore]; dahinter
         * der Schluessel der Streckenwahl ([IndoorRouteOption.key]).
         */
        const val KEY_RESUME_PREFIX = "trailscape.indoor.resume."

        /** Ab hier zeigen Auswertung und Tourname „ab km …" (darunter gilt es als Start am Anfang). */
        const val MIN_SHOWN_START_M = 50.0

        /** Schluessel der Gangtabelle (Enum-Name von [VirtualGearTable]) im [KeyValueStore]. */
        const val KEY_GEAR_TABLE = "trailscape.indoor.gear_table"

        /** Schluessel der Tageszeit der 3D-Welt (Enum-Name von [IndoorTimeOfDay]). */
        const val KEY_TIME_OF_DAY = "trailscape.indoor.time_of_day"
        const val KEY_OTHER_RIDERS = "trailscape.indoor.other_riders"
        const val KEY_GRAPHICS = "trailscape.indoor.graphics"
        const val KEY_REALISTIC_BIKE_PHYSICS = BikePhysicsPrefs.KEY

        /** Schluessel des Schalters „Im Hintergrund weiterfahren" (`"false"` = aus, sonst an). */
        const val KEY_BACKGROUND_RIDE = "trailscape.indoor.background_ride"

        /** „Automatisch“: Himmel waehrend der Fahrt alle 10 Minuten der Uhr nachfuehren. */
        const val SKY_REFRESH_MS = 10 * 60_000L

        /** Annahme ueber den Trainer, bis er seine Faehigkeiten meldet. */
        val ASSUMED_CAPABILITIES = TrainerCapabilities(simulation = true, targetPower = true)

        /** Das einzige Ritzel am Trainer: der Zwift Cog hat 14 Zaehne. */
        const val ZWIFT_COG_TEETH = 14

        /** Vorgabe: 48er-Kettenblatt (z. B. GRX 820 2x12, 48/31). */
        const val CHAINRING_DEFAULT_TEETH = 48
        const val CHAINRING_MIN_TEETH = 28
        const val CHAINRING_MAX_TEETH = 60

        /** Echte Uebersetzung am Trainer: Kettenblatt / Zwift Cog. */
        fun realGearRatioOf(chainringTeeth: Int): Double = chainringTeeth.toDouble() / ZWIFT_COG_TEETH

        const val DEMO_DEFAULT_POWER_W = 180
        const val DEMO_DEFAULT_CADENCE_RPM = 85
        const val DEMO_MAX_POWER_W = 600
        const val DEMO_MAX_CADENCE_RPM = 130

        private const val DEFAULT_GHOST_WATTS = 150

        /**
         * Laenge der eingebauten Teststrecke fuer einen Raum (Meter, etwa 3 km).
         * Der Server prueft nur „groesser 0"; gefahren wird die Strecke des Geraets.
         */
        private const val ROOM_TEST_WORLD_LENGTH_M = 3000.0

        /** Vergleichsleistung des Geists als Anteil der FTP (lockere Grundlage). */
        private const val GHOST_FTP_FRACTION = 0.75

        private inline fun <reified T : Throwable> causeOf(e: Throwable): T? {
            var current: Throwable? = e
            var depth = 0
            while (current != null && depth < 10) {
                if (current is T) return current
                current = current.cause
                depth++
            }
            return null
        }

        /**
         * Die Fabrik fuer `viewModel(factory = …)` am Backstack-Eintrag `indoor`.
         *
         * @param profile / [plan] lesen den aktuellen Stand (z. B. aus dem `AppViewModel`).
         * @param onRideSaved z. B. `appViewModel::refreshRides` (Touren neu laden).
         */
        fun factory(
            context: Context,
            profile: () -> TrainingProfile,
            plan: () -> TrainingPlan?,
            onRideSaved: (String) -> Unit = {},
            today: () -> TodayRoute? = { null },
        ): ViewModelProvider.Factory {
            val app = context.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = IndoorViewModel(
                    parts = AppServices.indoorParts,
                    rideStorage = AppServices.rideStorage,
                    worlds = AppServices.indoorWorldLibrary,
                    store = AppServices.keyValueStore,
                    texts = ContextIndoorTexts(
                        context = { AppServices.localizedContext() },
                        language = { AppServices.appLanguage.value },
                    ),
                    profile = profile,
                    plan = plan,
                    coreTexts = { AppServices.coreTexts() },
                    today = today,
                    dayFinder = IndoorDayRouteFinder(
                        AppServices.rideStorage,
                        AppServices.indoorWorldLibrary,
                        AppServices.indoorCatalogStore,
                    ),
                    devices = IndoorDevices.remembered(app),
                    rematchRouter = OfflineFirstRematchRouter(app),
                    heartRate = { BleHeartRateSource(app) },
                    catalogStore = AppServices.indoorCatalogStore,
                    catalogDownloader = AppServices.indoorCatalogDownloader,
                    catalogOnline = { AppServices.isNetworkAvailable() },
                    serverDeps = AppServices.indoorServerDeps,
                    challengeStore = AppServices.challengeStore,
                    challengeDrafts = AppServices.challengeDraftStore,
                    onRideSaved = onRideSaved,
                    protocolStore = IndoorProtocolStore(java.io.File(app.filesDir, "diag/fahrprotokolle")),
                    roomDeps = IndoorRoomDeps.of(
                        http = { AppServices.httpClient },
                        syncConfig = { de.trailscape.core.getSyncConfig(AppServices.keyValueStore) },
                    ),
                    appContext = app,
                    rideHost = IndoorRideHost.shared,
                    journal = IndoorRideJournal.inFilesDir(app.filesDir),
                    startBackgroundService = { IndoorRideService.start(app) },
                    powerMeterName = {
                        BleSensors.gemerkte(app)
                            .firstOrNull { it.typ == BleSensorTyp.LEISTUNG }
                            ?.let { it.name ?: it.adresse }
                    },
                ) as T
            }
        }
    }
}

/**
 * Fasst die Fortschrittsmeldungen eines Weltbaus zu **einem** Balken zusammen.
 *
 * Der Weltbau meldet Luftbilder, Geometrie und Speichern verschraenkt (die
 * Kacheln laufen als Fliessband durch alle drei). Wer jede Meldung einzeln
 * anzeigt, laesst Balken und Text zwischen „Luftbilder laden 43 %" und „Welt
 * speichern 84 %" springen. Hier zaehlt deshalb der Stand jeder Phase in eine
 * gewichtete Summe, die nie zurueckgeht; angezeigt wird die frueheste Phase,
 * die noch nicht fertig ist.
 */
internal class BuildProgress {
    private val done = IntArray(WorldBuildPhase.entries.size)
    private val total = IntArray(WorldBuildPhase.entries.size)
    private var shown = 0f

    @Synchronized
    fun report(phase: WorldBuildPhase, phaseDone: Int, phaseTotal: Int): IndoorWorldUi.Building {
        val i = phase.ordinal
        total[i] = phaseTotal.coerceAtLeast(0)
        done[i] = maxOf(done[i], phaseDone).coerceIn(0, total[i])
        // Wer eine spaetere Phase meldet, hat die Ladephasen davor hinter sich.
        for (earlier in 0 until minOf(i, WorldBuildPhase.AERIAL.ordinal)) {
            if (total[earlier] == 0) total[earlier] = 1
            done[earlier] = total[earlier]
        }
        var sum = 0f
        for (p in WorldBuildPhase.entries) sum += WEIGHTS[p.ordinal] * part(p.ordinal)
        shown = maxOf(shown, sum.coerceIn(0f, 1f))
        val current = WorldBuildPhase.entries.firstOrNull { total[it.ordinal] > 0 && done[it.ordinal] < total[it.ordinal] } ?: phase
        return IndoorWorldUi.Building(current, done[current.ordinal], total[current.ordinal], shown)
    }

    private fun part(i: Int): Float = if (total[i] > 0) done[i].toFloat() / total[i] else 0f

    private companion object {
        /** Anteil je Phase in der Reihenfolge von [WorldBuildPhase]; Summe 1. */
        val WEIGHTS = floatArrayOf(0.08f, 0.12f, 0.30f, 0.25f, 0.25f)
    }
}
