package de.trailscape.app.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.trailscape.app.R
import de.trailscape.app.data.AppServices
import de.trailscape.app.data.BackupExtrasStore
import de.trailscape.app.data.BackupRestoreResult
import de.trailscape.app.data.BackupRestorer
import de.trailscape.app.data.ExplorerTilesCacheStore
import de.trailscape.app.data.FavoriteRoutesStore
import de.trailscape.app.data.PlanOverridesStore
import de.trailscape.app.data.RideLoadCacheStore
import de.trailscape.app.data.RideStorage
import de.trailscape.app.data.RouteSignatureCacheStore
import de.trailscape.app.data.SegmentStore
import de.trailscape.app.data.TombstoneStore
import de.trailscape.app.i18n.UiText
import de.trailscape.app.record.ActiveOutdoorWorkout
import de.trailscape.app.record.RecordingRepository
import de.trailscape.app.reminder.ReminderStore
import de.trailscape.app.routing.RoutingServerSettings
import de.trailscape.app.routing.SegmentDownloads
import de.trailscape.app.routing.SegmentOffer
import de.trailscape.app.routing.SegmentSettings
import de.trailscape.app.routing.describeSegmentOffer
import de.trailscape.app.ui.rides.formatImprovementDe
import de.trailscape.app.update.UpdateCheckResult
import de.trailscape.app.update.UpdateChecker
import de.trailscape.core.ActivityFileInput
import de.trailscape.core.BackupExtras
import de.trailscape.core.asPlanned
import de.trailscape.core.asRidden
import de.trailscape.core.EXPLORER_TILES_CHEAP_REFRESH_MAX
import de.trailscape.core.ExplorerTile
import de.trailscape.core.ExplorerTilesStore
import de.trailscape.core.FamiliarRouteGroup
import de.trailscape.core.GoalType
import de.trailscape.core.HealthConnection
import de.trailscape.core.HealthRoutePoint
import de.trailscape.core.HealthSyncException
import de.trailscape.core.HealthSyncReport
import de.trailscape.core.HealthSyncService
import de.trailscape.core.HttpClient
import de.trailscape.core.KeyValueStore
import de.trailscape.core.YearGoal
import de.trailscape.app.widget.ShownWeekTarget
import de.trailscape.core.maxYearGoalKm
import de.trailscape.core.minYearGoalKm
import de.trailscape.core.ReminderSettings
import de.trailscape.core.RiddenWaysIndex
import de.trailscape.core.RiddenWaysSnapshot
import de.trailscape.core.RiddenWaysStore
import de.trailscape.core.Ride
import de.trailscape.core.RideLoad
import de.trailscape.core.RideSummary
import de.trailscape.core.RouteComparison
import de.trailscape.core.RouteConsentRequest
import de.trailscape.core.RouteSignature
import de.trailscape.core.RouteTarget
import de.trailscape.core.SegmentNewBest
import de.trailscape.core.SegmentRegistry
import de.trailscape.core.SyncConfig
import de.trailscape.core.SyncResult
import de.trailscape.core.TrackPoint
import de.trailscape.core.TrainingPlan
import de.trailscape.core.TrainingPlanStore
import de.trailscape.core.TrainingProfile
import de.trailscape.core.VitalsHistory
import de.trailscape.core.VitalsSummary
import de.trailscape.core.attachRouteToRide
import de.trailscape.core.bulkImportFailureText
import de.trailscape.core.bulkImportMessage
import de.trailscape.core.collectExplorerTiles
import de.trailscape.core.collectRouteSignatures
import de.trailscape.core.compareOnRoute
import de.trailscape.core.decodeRouteConsentRequests
import de.trailscape.core.encodeRouteConsentRequests
import de.trailscape.core.eventDays
import de.trailscape.core.explorerTilesCacheGaps
import de.trailscape.core.explorerTilesNewInRide
import de.trailscape.core.formatDuration
import de.trailscape.core.garage.RiderAvatar
import de.trailscape.core.garage.RiderAvatarStore
import de.trailscape.core.getSyncConfig
import de.trailscape.core.groupFamiliarRoutes
import de.trailscape.core.i18n.AppLanguage
import de.trailscape.core.i18n.coreTexts
import de.trailscape.core.loadPlan
import de.trailscape.core.mergeRouteConsentRequests
import de.trailscape.core.outdoorRides
import de.trailscape.core.readVitalsHistory
import de.trailscape.core.retainRidesInSegmentRegistry
import de.trailscape.core.ridesNeedingSegmentUpdate
import de.trailscape.core.routeConsentStorageKey
import de.trailscape.core.routeSignature
import de.trailscape.core.savePlan
import de.trailscape.core.shouldShowShortSleeperHint
import de.trailscape.core.syncRides
import de.trailscape.core.toLocalRideSummary
import de.trailscape.core.updateSegmentRegistry
import de.trailscape.core.withVitalsDiagnostics
import de.trailscape.core.writeBackupJson
import de.trailscape.core.writeVitalsHistory
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Die Hauptbereiche als navigierbarer Wert (siehe [AppViewModel.requestTab]).
 *
 * Reihenfolge wie in der Navigationsleiste (`ui/AppNavigation.kt`,
 * [SHELL_TABS]): [HOME] ist die Startseite „Heute" und damit der erste Tab,
 * danach [MAP], [INDOOR] und [RIDES] („Verlauf") — vier gleichrangige Ziele in
 * der schwebenden Kapsel (Seitenkarte `docs/ux/seitenkarte.md`, Umbau
 * `docs/ux/umbau.md`).
 *
 * Den frueheren Tab „Training" gibt es nicht mehr: Der Plan liegt im
 * Indoor-Tab ([IndoorSegment.PLAN], siehe [AppViewModel.requestPlan]), der
 * Fortschritt im Verlauf ([HistorySegment.PROGRESS], siehe
 * [AppViewModel.requestProgress]).
 *
 * [MORE] ist der eine Wert, der **kein** Tab ist: Die Einstellungen liegen
 * hinter dem Zahnrad in den Kopfzeilen aller vier Tabs und sind ein gepushtes
 * Ziel der Route „mehr". Der Aufzaehlungswert bleibt trotzdem bestehen: Ein
 * gutes Dutzend Aufrufer — Leerzustaende, Hinweise, [requestMoreSection] —
 * bittet weiterhin schlicht um „die Einstellungen" und braucht den Unterschied
 * zwischen Tab und gepushtem Ziel nicht zu kennen. Die Huelle loest ihn auf.
 */
enum class AppTab { HOME, MAP, INDOOR, RIDES, MORE }

/**
 * Die Sichten des Tabs „Verlauf" (Segmente unter dem Titel).
 *
 * [ACHIEVEMENTS] ist der festgelegte Platz fuer die Erfolge
 * (`docs/ux/umbau.md`, „Erfolge"): Solange es die Funktion nicht gibt oder sie
 * ausgeschaltet ist, liefert [historySegments] das Segment nicht — der Platz
 * bleibt unsichtbar.
 */
enum class HistorySegment { TOURS, PROGRESS, ACHIEVEMENTS }

/**
 * Die Sichten des Tabs „Indoor" (Segmente unter dem Titel).
 *
 * [CHALLENGES] und [ROOM] sind die festgelegten Plaetze fuer Herausforderungen
 * und den Raum fuer Gruppenfahrten (`docs/ux/umbau.md`); [indoorSegments]
 * liefert sie erst, wenn es die Funktion gibt.
 */
enum class IndoorSegment {
    ROUTES,
    PLAN,
    CHALLENGES,
    ROOM,

    /**
     * „Gemeinsam": der eine Platz fuer [ROOM] und [CHALLENGES] zusammen (zwei
     * Abschnitte einer Sicht), weil vier Segmente nicht in die Zeile passen
     * (`docs/ux/umbau.md`, „Platzfrage"). Wuensche nach [ROOM] oder
     * [CHALLENGES] landen hier ([indoorSegmentTarget]).
     */
    TOGETHER,
}

/**
 * Die gepushten Indoor-Ziele im `NavHost` (siehe `TrailscapeApp.kt`), alle
 * ohne Navigationsleiste. Die Indoor-Startseite selbst ist **kein** solches
 * Ziel, sondern der Tab [AppTab.INDOOR].
 *
 *  * [FLOW] — der Ablauf mit einer vorgewaehlten Strecke (Einheit des Tages
 *    von „Heute", „Indoor fahren" und „In 3D ansehen" aus dem Tourdetail);
 *    Zurueck fuehrt dorthin, woher man kam.
 *  * [SETTINGS] — „Einstellungen → Indoor".
 *  * [WORLDS], [DIAGNOSTICS] — Strecken auf dem Geraet und die Diagnose der
 *    Darstellung, beide unter „Einstellungen → Indoor".
 */
enum class IndoorDestination { FLOW, SETTINGS, WORLDS, DIAGNOSTICS }

/**
 * Eine Unterseite der Einstellungen als Sprungziel (siehe
 * [AppViewModel.requestMoreSection]).
 *
 * Bewusst nur die Seiten, auf die von aussen verwiesen wird — nicht alle.
 * Ein Aufzaehlungswert ohne Verweis waere ein Versprechen ohne Einloeser; die
 * Zuordnung Wert → Seite steht an genau einer Stelle (`ui/more/MoreScreen.kt`).
 */
enum class MoreSection {
    /** „Profil" — Alter, Gewicht, Zeitbudget, HFmax/FTP. */
    PROFILE,

    /** „Health Connect" — Uhr verbinden, Vitalwerte holen. */
    HEALTH,

    /** „Strava" — Konto verbinden (z. B. nachdem Strava den Zugang entzogen hat). */
    STRAVA,
}

/**
 * Zentraler, geteilter App-Zustand — Kotlin-Port von `AppState` aus
 * `lib/state.dart`.
 *
 * ## Nutzung durch die Screens
 * Es gibt genau **eine** Instanz pro Activity: `TrailscapeApp()` holt sie
 * ueber `viewModel()` im Activity-Scope und reicht sie jedem Screen als
 * Parameter herein. Screens erzeugen **nie** ein eigenes [AppViewModel] und
 * halten selbst keinen dauerhaften Zustand, der hier hingehoert.
 *
 * Alle beobachtbaren Werte sind [StateFlow]s; in Compose:
 * ```kotlin
 * val rides by appViewModel.rides.collectAsStateWithLifecycle()
 * ```
 *
 * ## Nebenlaeufigkeit
 * Jede Datei-/Netz-/Health-Connect-Operation laeuft auf [Dispatchers.IO], die
 * Trainingsauswertung auf [Dispatchers.Default]; die Flows werden immer im
 * Main-Thread-freien `viewModelScope` fortgeschrieben. `void`-Methoden feuern
 * und vergessen (Fehler landen als Text in [messages]), `suspend`-Methoden
 * geben ihr Ergebnis bzw. ihren Fehler an den Aufrufer weiter — das braucht
 * z. B. der Mehr-Screen, um eine Health-Connect-Fehlermeldung anzuzeigen.
 *
 * ## Unterschiede zum Dart-Original (bewusst)
 *  * Statt `ChangeNotifier` + `notifyListeners()` ein Satz getrennter
 *    [StateFlow]s: Compose rekomponiert dadurch nur die Screens, die den
 *    jeweiligen Wert wirklich lesen.
 *  * Die Auswahl wird als **ID** gehalten und die Tour daraus abgeleitet
 *    ([selectedRide]). Das Dart-Original haengt das Objekt nach jedem
 *    `loadRides()` von Hand um; hier faellt dieser Schritt weg und die
 *    Auswahl kann per Konstruktion nicht auf eine veraltete Tour zeigen.
 *  * `insights` ist kein lazy Cache mit manueller Invalidierung, sondern ein
 *    aus (Touren, Vitaldaten, Profil) abgeleiteter Flow. Die Tourlasten
 *    kommen aus einem persistenten Destillat-Cache je Tour (siehe
 *    [RideLoadCacheStore] und `:core`/`RideLoadFacts.kt`); die Invalidierung
 *    laeuft ueber `updatedAt` und Profil-Signatur, nie von Hand.
 *  * [rides] haelt **Zusammenfassungen** ([RideSummary]) statt voller Touren:
 *    Der komplette Bestand mit allen GPS-Punkten dauerhaft im RAM war bei
 *    grossen Bestaenden ein OOM-Risiko. Volle Touren laedt [selectedRide]
 *    bzw. [loadRide] on-demand.
 *  * Zusaetzlich zum Original: [renameRide], [mapStyle], [plan],
 *    [syncConfig], [tabRequest], [pendingRouteTarget] und [messages] — in
 *    Flutter lagen diese Zustaende verstreut in den einzelnen Screens.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(
    private val rideStorage: RideStorage = AppServices.rideStorage,
    /** Persistenter Tourlast-Cache der Trainingsauswertung (siehe [RideLoadCacheStore]). */
    private val rideLoadCache: de.trailscape.core.RideLoadFactsStore = AppServices.rideLoadCacheStore,
    /** Persistenter Kachel-Cache der Entdeckt-Kacheln (siehe [ExplorerTilesCacheStore]). */
    private val explorerTilesStore: ExplorerTilesStore = AppServices.explorerTilesCacheStore,
    /** Persistenter Signatur-Cache des Rundenvergleichs (siehe [RouteSignatureCacheStore]). */
    private val routeSignatureStore: RouteSignatureCacheStore = AppServices.routeSignatureCacheStore,
    /** Persistenter Wege-Cache fuer „Neue Wege" (siehe `data/RiddenWaysCacheStore.kt`). */
    private val riddenWaysStore: RiddenWaysStore = AppServices.riddenWaysCacheStore,
    /** Loesch-Merkzettel des Selfhost-Syncs (siehe [TombstoneStore]). */
    private val tombstoneStore: TombstoneStore = AppServices.tombstoneStore,
    /** Persistente Segment-Registry der lokalen Bestleistungen (siehe [SegmentStore]). */
    private val segmentStore: SegmentStore = AppServices.segmentStore,
    private val keyValueStore: KeyValueStore = AppServices.keyValueStore,
    private val trainingPlanStore: TrainingPlanStore = AppServices.trainingPlanStore,
    /** Einstellungen der lokalen Erinnerungen (siehe [reminderSettings]). */
    private val reminderStore: ReminderStore = AppServices.reminderStore,
    /**
     * „Nur über WLAN laden?" fuer die Offline-Routingdaten (siehe
     * [segmentUnmeteredOnly]).
     */
    private val segmentSettings: SegmentSettings = AppServices.segmentSettings,
    /**
     * Eigene Server-URL fuer die Routenberechnung (siehe [routingServerUrl]);
     * leer ist die Vorgabe.
     */
    private val routingServerSettings: RoutingServerSettings = AppServices.routingServerSettings,
    /**
     * Zugriff auf Health Connect. Der Mehr-Screen benutzt ihn fuer Status,
     * Verbindungsaufbau und manuellen Sync direkt — genau wie in Dart
     * (`AppState.healthSync`).
     */
    val healthSync: HealthSyncService = AppServices.healthSyncService,
    private val httpClient: HttpClient = AppServices.httpClient,
    /** Der Update-Kanal (siehe [UpdateChecker]); versorgt [updateAvailable]. */
    private val updateChecker: UpdateChecker = AppServices.updateChecker,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val computation: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    // -------------------------------------------------------------------------
    // Meldungen (Snackbar)
    // -------------------------------------------------------------------------

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /**
     * Einmalige, kurze Hinweise fuer eine Snackbar, bereits in der App-Sprache
     * aufgeloest (siehe [showMessage] mit [UiText]). Der Screen, der gerade
     * sichtbar ist, sammelt sie ein:
     * ```kotlin
     * LaunchedEffect(Unit) { appViewModel.messages.collect { snackbarHostState.showSnackbar(it) } }
     * ```
     */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    /**
     * Stellt einen fertigen Hinweis in die Warteschlange (verwirft ihn bei
     * vollem Puffer). Fuer Texte, die schon aufgeloest sind — Fehlermeldungen
     * aus `:core`, Namen. Neue Meldungen kommen als [UiText] (siehe unten).
     */
    fun showMessage(text: String) {
        _messages.tryEmit(text)
    }

    /**
     * Stellt einen Ressourcen-Hinweis in die Warteschlange. Er wird **sofort**
     * in der aktuellen App-Sprache aufgeloest ([AppServices.localizedContext]):
     * [messages] bleibt ein Strom fertiger Strings, und die Sammler in den
     * Screens aendern sich nicht.
     */
    fun showMessage(text: UiText) {
        showMessage(text.resolve(AppServices.localizedContext()))
    }

    // -------------------------------------------------------------------------
    // Erststart-Einfuehrung
    // -------------------------------------------------------------------------

    private val _onboardingVisible = MutableStateFlow(false)

    /**
     * Ob die Einfuehrung (`ui/onboarding/OnboardingScreen.kt`) statt der
     * Haupt-App gezeigt wird.
     *
     * Startet bewusst mit `false` und wird erst `true`, nachdem der
     * init-Block gelesen hat, dass [ONBOARDING_STORAGE_KEY] fehlt. Andersherum
     * — mit `true` als Startwert — waere bei jedem App-Start ein kurzes
     * Aufblitzen der Einfuehrung zu sehen, auch fuer Nutzer, die sie laengst
     * abgeschlossen haben.
     */
    val onboardingVisible: StateFlow<Boolean> = _onboardingVisible.asStateFlow()

    /**
     * Beendet die Einfuehrung und merkt sich das dauerhaft — egal ob sie
     * durchgeklickt oder uebersprungen wurde. Danach startet die App direkt in
     * die Karte; erneut aufrufbar ist sie ueber [showOnboardingAgain]
     * („Mehr → Über → Einführung erneut ansehen").
     */
    fun completeOnboarding() {
        _onboardingVisible.value = false
        viewModelScope.launch {
            withContext(io) {
                runCatching { keyValueStore.setString(ONBOARDING_STORAGE_KEY, "1") }
            }
        }
    }

    /** Zeigt die Einfuehrung noch einmal (Mehr → Über). */
    fun showOnboardingAgain() {
        _onboardingVisible.value = true
    }

    // -------------------------------------------------------------------------
    // Tab-Wechsel aus einem Screen heraus
    // -------------------------------------------------------------------------

    private val _tabRequest = MutableStateFlow<AppTab?>(null)

    /**
     * Bitte an die Navigationshuelle, zu einem anderen Tab zu wechseln —
     * der Ersatz fuer den `onShowMap`-Callback der Flutter-Screens. Wird von
     * `TrailscapeApp()` beobachtet und danach mit [consumeTabRequest]
     * quittiert; Screens rufen nur [requestTab].
     */
    val tabRequest: StateFlow<AppTab?> = _tabRequest.asStateFlow()

    fun requestTab(tab: AppTab) {
        _tabRequest.value = tab
    }

    fun consumeTabRequest() {
        _tabRequest.value = null
    }

    // -------------------------------------------------------------------------
    // Indoor-Ablauf oeffnen (docs/indoor.md, Abschnitt 10.1)
    // -------------------------------------------------------------------------

    private val _indoorRequest = MutableStateFlow<IndoorDestination?>(null)

    /**
     * Bitte an die Navigationshuelle, ein gepushtes Indoor-Ziel zu oeffnen —
     * dasselbe Muster wie [tabRequest]: `TrailscapeApp()` navigiert und
     * quittiert mit [consumeIndoorRequest]. Die Indoor-Startseite ist ein Tab:
     * dafuer `requestTab(AppTab.INDOOR)`.
     */
    val indoorRequest: StateFlow<IndoorDestination?> = _indoorRequest.asStateFlow()

    /** Bewusst ohne Vorgabewert: Jeder Aufrufer sagt, welches Ziel er meint. */
    fun requestIndoor(destination: IndoorDestination) {
        _indoorRequest.value = destination
    }

    private val _indoorTaskActive = MutableStateFlow(false)

    /**
     * Ob der Indoor-Tab gerade eine Aufgabe zeigt, die den ganzen Bildschirm
     * braucht (Koppeln, Strecke vorbereiten, Fahrt, Auswertung) — dann treten
     * Kapsel und Fahren-Knopf zurueck, wie bei [mapTaskActive] und
     * [rideDetailOpen]. Auf der Startseite des Tabs ist der Wert `false`.
     */
    val indoorTaskActive: StateFlow<Boolean> = _indoorTaskActive.asStateFlow()

    fun setIndoorTaskActive(active: Boolean) {
        _indoorTaskActive.value = active
    }

    // -------------------------------------------------------------------------
    // Segmente der Tabs „Indoor" und „Verlauf" als Sprungziel
    // -------------------------------------------------------------------------

    private val _pendingIndoorSegment = MutableStateFlow<IndoorSegment?>(null)

    /**
     * Das Segment, das der Indoor-Tab als Naechstes zeigen soll — dasselbe
     * Muster wie [pendingRideDetail]: Der Wert wartet, bis der Tab in der
     * Komposition ist, und wird mit [consumeIndoorSegmentRequest] quittiert.
     */
    val pendingIndoorSegment: StateFlow<IndoorSegment?> = _pendingIndoorSegment.asStateFlow()

    fun consumeIndoorSegmentRequest() {
        _pendingIndoorSegment.value = null
    }

    private val _pendingGoalEditor = MutableStateFlow(false)

    /** Ob die Sicht „Plan" beim Erscheinen gleich das Blatt „Ziel festlegen" oeffnen soll. */
    val pendingGoalEditor: StateFlow<Boolean> = _pendingGoalEditor.asStateFlow()

    fun consumeGoalEditorRequest() {
        _pendingGoalEditor.value = false
    }

    /**
     * Oeffnet den Trainingsplan: Tab „Indoor", Segment „Plan". Jeder Knopf,
     * der „Plan", „Diese Woche" oder „Dein Ziel" sagt, landet damit dort, wo
     * er hinzeigt (Seitenkarte, Befund 9).
     *
     * @param openGoalEditor `true` oeffnet zusaetzlich das Blatt „Ziel
     *   festlegen" — fuer den Knopf „Ziel festlegen" auf „Heute".
     */
    fun requestPlan(openGoalEditor: Boolean = false) {
        _pendingGoalEditor.value = openGoalEditor
        _pendingIndoorSegment.value = IndoorSegment.PLAN
        requestTab(AppTab.INDOOR)
    }

    /** Oeffnet die Streckenwahl: Tab „Indoor", Segment „Strecken". */
    fun requestIndoorRoutes() {
        _pendingIndoorSegment.value = IndoorSegment.ROUTES
        requestTab(AppTab.INDOOR)
    }

    /** Ausgewaehltes/erstelltes Workout fuer den direkten Start im Indoor-ERG-Modus. */
    data class PendingIndoorWorkout(
        val workout: de.trailscape.core.indoor.LibraryWorkout,
        val startImmediately: Boolean = true,
    )

    private val _pendingIndoorWorkout = MutableStateFlow<PendingIndoorWorkout?>(null)
    val pendingIndoorWorkout: StateFlow<PendingIndoorWorkout?> = _pendingIndoorWorkout.asStateFlow()

    /** Startet (oder waehlt) ein strukturiertes Workout im Indoor-ERG-Modus. */
    fun requestIndoorWorkout(
        workout: de.trailscape.core.indoor.LibraryWorkout,
        startImmediately: Boolean = true,
    ) {
        _pendingIndoorWorkout.value = PendingIndoorWorkout(workout, startImmediately)
        requestIndoorRoutes()
    }

    fun consumeIndoorWorkoutRequest(): PendingIndoorWorkout? =
        _pendingIndoorWorkout.value?.also { _pendingIndoorWorkout.value = null }

    /**
     * Strukturiertes Workout fuer die Live-Fuehrung draussen (WP5). Gehoert dem
     * Prozess und nicht diesem ViewModel, siehe
     * [de.trailscape.app.record.OutdoorRideCompanion].
     */
    val activeOutdoorWorkout: StateFlow<ActiveOutdoorWorkout?>
        get() = AppServices.outdoorRideCompanion.workout

    fun startOutdoorWorkout(
        workout: de.trailscape.core.indoor.ErgWorkout,
        ftpW: Double,
    ) {
        AppServices.outdoorRideCompanion.startWorkout(workout, ftpW)
        requestTab(AppTab.MAP)
    }

    fun clearOutdoorWorkout() = AppServices.outdoorRideCompanion.clearWorkout()

    /**
     * Oeffnet die gespeicherten Herausforderungen: Tab „Indoor", Segment
     * „Herausforderungen" — das Ziel von „Trailscape öffnen" nach dem Import
     * einer Datei von aussen (`ChallengeImportActivity`).
     */
    fun requestChallenges() {
        _pendingIndoorSegment.value = IndoorSegment.CHALLENGES
        requestTab(AppTab.INDOOR)
    }

    private val _pendingRoomInvite = MutableStateFlow<String?>(null)

    /**
     * Ein von aussen geoeffneter Einladungslink zu einem Raum (`trailscape://room?…`),
     * bis ihn der Abschnitt „Raum" uebernommen hat ([consumeRoomInvite]). Er wird
     * nur vorgemerkt: Verbunden wird erst, wenn der Nutzer im Dialog „Raum
     * beitreten" bestaetigt. Nie gespeichert, nie protokolliert (er enthaelt das
     * Raum-Geheimnis).
     */
    val pendingRoomInvite: StateFlow<String?> = _pendingRoomInvite.asStateFlow()

    fun consumeRoomInvite() {
        _pendingRoomInvite.value = null
    }

    /**
     * Oeffnet den Raum fuer Gruppenfahrten: Tab „Indoor", Segment „Gemeinsam",
     * Abschnitt „Raum" — mit [inviteLink] gleich der Dialog „Raum beitreten".
     * Das Ziel eines Einladungslinks von aussen (`MainActivity`).
     */
    fun requestRoom(inviteLink: String? = null) {
        if (inviteLink != null) _pendingRoomInvite.value = inviteLink
        _pendingIndoorSegment.value = IndoorSegment.ROOM
        requestTab(AppTab.INDOOR)
    }

    private val _pendingHistorySegment = MutableStateFlow<HistorySegment?>(null)

    /** Das Segment, das der Verlauf als Naechstes zeigen soll (wie [pendingIndoorSegment]). */
    val pendingHistorySegment: StateFlow<HistorySegment?> = _pendingHistorySegment.asStateFlow()

    fun consumeHistorySegmentRequest() {
        _pendingHistorySegment.value = null
    }

    /** Oeffnet den Fortschritt: Tab „Verlauf", Segment „Fortschritt". */
    fun requestProgress() {
        _pendingHistorySegment.value = HistorySegment.PROGRESS
        requestTab(AppTab.RIDES)
    }

    fun consumeIndoorRequest() {
        _indoorRequest.value = null
    }

    /** Auf „Heute" gewaehlter Vorschlag der Einheit des Tages (Schluessel der Streckenwahl). */
    private var indoorDayPick: String? = null

    /**
     * „Einheit des Tages fahren" auf „Heute": oeffnet den Indoor-Ablauf, und
     * der Schritt Strecke zeigt den gewaehlten Vorschlag [key] vorausgewaehlt
     * (docs/indoor/app.md, „Einheit des Tages").
     */
    fun requestIndoorDay(key: String?) {
        indoorDayPick = key
        requestIndoor(IndoorDestination.FLOW)
    }

    /** Holt den Vorschlag ab (einmal; der Indoor-Ablauf ruft es beim Anlegen). */
    fun consumeIndoorDayPick(): String? = indoorDayPick.also { indoorDayPick = null }

    /** In der Tourdetailansicht gewaehlte Tour oder Planung fuer „Indoor fahren". */
    private var indoorRidePick: String? = null

    /**
     * „Indoor fahren" in der Tourdetailansicht: oeffnet den Indoor-Ablauf mit
     * genau dieser Strecke vorausgewaehlt; bei einer gefahrenen Tour faehrt die
     * Aussenfahrt als Mitfahrer mit (docs/indoor/app.md, „Drinnen nachfahren").
     */
    fun requestIndoorRide(rideId: String) {
        indoorRidePick = rideId
        requestIndoor(IndoorDestination.FLOW)
    }

    /** Holt die Tour ab (einmal; der Indoor-Ablauf ruft es beim Anlegen). */
    fun consumeIndoorRidePick(): String? = indoorRidePick.also { indoorRidePick = null }

    /** Tour, deren Strecke der Indoor-Ablauf als 3D-Vorschau zeigen soll (Idee 4, docs/indoor/vorschau.md). */
    private var indoorPreviewPick: String? = null

    /** „In 3D ansehen" im Tourdetail: oeffnet den Indoor-Ablauf direkt mit der Vorschau dieser Tour. */
    fun requestIndoorPreview(rideId: String) {
        indoorPreviewPick = rideId
        requestIndoor(IndoorDestination.FLOW)
    }

    /** Holt die Tour fuer die Vorschau ab (einmal; der Indoor-Ablauf ruft es beim Anlegen). */
    fun consumeIndoorPreviewPick(): String? = indoorPreviewPick.also { indoorPreviewPick = null }

    // -------------------------------------------------------------------------
    // Trainingsempfehlung → Routenziel
    // -------------------------------------------------------------------------

    private val _pendingRouteTarget = MutableStateFlow<RouteTarget?>(null)

    /**
     * Das Routenziel, das der Karten-Tab als Naechstes anbieten soll — genau
     * dasselbe Muster wie [tabRequest]: Der Trainings-Tab legt es hin, der
     * Karten-Tab holt es ab und quittiert mit [consumeRouteTarget].
     *
     * Bewusst ein [StateFlow] und kein Ereigniskanal: Zwischen dem Tippen im
     * Trainings-Tab und dem Zeitpunkt, an dem der Karten-Screen ueberhaupt in
     * der Komposition ist, liegt der Tab-Wechsel. Ein einmaliges Ereignis
     * waere bis dahin verpufft; der gehaltene Wert wartet.
     */
    val pendingRouteTarget: StateFlow<RouteTarget?> = _pendingRouteTarget.asStateFlow()

    /**
     * Ob der Karten-Tab die Suche zum [pendingRouteTarget] sofort starten soll,
     * statt nur das Panel mit „Routen suchen" zu oeffnen. Eine einfache `var`:
     * Sie wird immer vor dem Ziel gesetzt und mit ihm zusammen abgeholt, beides
     * auf dem Main-Thread.
     */
    private var pendingRouteAutoStart = false

    /**
     * Uebergibt ein aus einer Einheit oder der Tagesempfehlung abgeleitetes
     * Ziel an den Karten-Tab und wechselt dorthin
     * (`:core`: `routeTargetForSession` / `routeTargetForToday` /
     * `firstRoundTarget`).
     *
     * @param autoStart `true` startet die Suche direkt (nur ab echtem
     *   Standort, siehe MapScreen). Das gibt es nur nach einer ausdruecklichen
     *   „Runde bauen"-Handlung — am Ende der Einfuehrung und bei der ersten
     *   Runde auf „Heute". Die uebrigen Aufrufer (Training, Heute-Normalfall)
     *   oeffnen weiterhin nur das Panel; dort entscheidet erst „Routen suchen".
     */
    fun requestRouteGeneration(target: RouteTarget, autoStart: Boolean = false) {
        pendingRouteAutoStart = autoStart
        _pendingRouteTarget.value = target
        requestTab(AppTab.MAP)
    }

    /**
     * Quittiert das abgeholte Ziel (ruft der Karten-Screen).
     *
     * @return ob die Suche sofort starten soll (siehe [requestRouteGeneration]).
     */
    fun consumeRouteTarget(): Boolean {
        val autoStart = pendingRouteAutoStart
        pendingRouteAutoStart = false
        _pendingRouteTarget.value = null
        return autoStart
    }

    // -------------------------------------------------------------------------
    // Startseite → Aufzeichnung starten
    // -------------------------------------------------------------------------

    private val _pendingRecordStart = MutableStateFlow(false)

    /**
     * Die Bitte an den Karten-Tab, die Aufzeichnung zu starten — dasselbe
     * Muster wie [pendingRouteTarget]: Die Startseite legt die Bitte hin, der
     * Karten-Screen holt sie mit [consumeRecordStart] ab und loest dort
     * **denselben** Pfad aus wie der gruene Aufnahme-Knopf, samt der dort
     * ohnehin noetigen Standort- und Benachrichtigungsabfrage. Ein zweiter,
     * eigener Startpfad fuer die Startseite haette diese Berechtigungslogik
     * verdoppeln oder umgehen muessen — beides schlechter als der eine Schritt
     * (Tab-Wechsel), den der Nutzer jetzt noch sieht.
     */
    val pendingRecordStart: StateFlow<Boolean> = _pendingRecordStart.asStateFlow()

    /** Bittet den Karten-Tab, die Aufzeichnung zu starten, und wechselt dorthin. */
    fun requestRecording() {
        _pendingRecordStart.value = true
        requestTab(AppTab.MAP)
    }

    /** Quittiert die abgeholte Bitte (ruft der Karten-Screen). */
    fun consumeRecordStart() {
        _pendingRecordStart.value = false
    }

    // -------------------------------------------------------------------------
    // Startseite → Tourendetail
    // -------------------------------------------------------------------------

    private val _pendingRideDetail = MutableStateFlow<String?>(null)

    /**
     * Die Tour, deren Detailansicht als Naechstes geoeffnet werden soll.
     * Dasselbe Muster wie [pendingRouteTarget], aus demselben Grund: Zwischen
     * dem Tippen auf der Startseite und dem Erscheinen der Tourenliste liegt
     * ein Tab-Wechsel, den ein einmaliges Ereignis nicht ueberleben wuerde.
     *
     * Ohne diesen Weg landete „Letzte Tour" nur in der Liste — der Nutzer haette
     * die Tour, die er gerade angetippt hat, dort ein zweites Mal suchen und
     * antippen muessen.
     *
     * Abgeholt wird der Wert vom Touren-Tab (`ui/rides/RidesScreen.kt`), der
     * seit der Fuehrung „Eine Leiste" wieder ein eigenes Ziel ist. Davor lag
     * die Liste als Blatt ueber der Karte und der Karten-Screen holte den Wert
     * ab; [requestRideDetail] und dieser Zustand selbst blieben ueber beide
     * Umbauten hinweg unveraendert, nur der Abholer ist ein anderer.
     */
    val pendingRideDetail: StateFlow<String?> = _pendingRideDetail.asStateFlow()

    /** Oeffnet die Detailansicht einer Tour und wechselt in den Touren-Tab. */
    fun requestRideDetail(rideId: String) {
        _pendingRideDetail.value = rideId
        requestTab(AppTab.RIDES)
    }

    /** Quittiert die abgeholte Tour (ruft der Touren-Tab). */
    fun consumeRideDetailRequest() {
        _pendingRideDetail.value = null
    }

    // -------------------------------------------------------------------------
    // „Auf der Karte zeigen" → Tour-Spur auf Zuruf
    // -------------------------------------------------------------------------

    private val _showRideOnMapRequest = MutableStateFlow<String?>(null)

    /**
     * Die Tour, deren Spur der Karten-Tab als Naechstes zeigen soll — dasselbe
     * Muster wie [pendingRideDetail] und [pendingRouteTarget], aus demselben
     * Grund: Zwischen dem Tippen im Touren-Tab und dem Erscheinen des
     * Karten-Screens liegt ein Tab-Wechsel. Ein einmaliges Ereignis waere bis
     * dahin verpufft, ohne dass die Spur je erschiene — der gehaltene Wert
     * wartet, bis der Karten-Screen in der Komposition ist.
     *
     * Abgeholt und quittiert wird der Wert vom Karten-Screen
     * (`ui/map/MapScreen.kt`, siehe [consumeShowRideOnMapRequest]).
     *
     * ## Ersatz fuer das Tourenblatt, nicht fuer die Auswahl
     * Bis zur Dreiteilung des Karten-Blatts (Suche/Aktionen/Planen) oeffnete
     * „Auf der Karte zeigen" das Tourenblatt ueber der Karte — eine zweite,
     * dauerhafte Kopie der Tourenliste neben dem inzwischen eigenstaendigen
     * Touren-Tab. Die liegt jetzt **nur noch** im Touren-Tab; die Karte zeigt
     * eine Tour-Spur seither ausschliesslich „auf Zuruf" von dort aus — dieser
     * Zustand ist der Zuruf. Er ersetzt bewusst NICHT [selectedRideId]: Wer
     * eine Tour hier hinlegt, will sie einmalig auf der Karte sehen, nicht
     * dauerhaft „ausgewaehlt" haben.
     */
    val showRideOnMapRequest: StateFlow<String?> = _showRideOnMapRequest.asStateFlow()

    /** Zeigt die Spur der Tour [rideId] auf der Karte und wechselt dorthin. */
    fun requestShowRideOnMap(rideId: String) {
        _showRideOnMapRequest.value = rideId
        requestTab(AppTab.MAP)
    }

    /** Quittiert die abgeholte Bitte (ruft der Karten-Screen). */
    fun consumeShowRideOnMapRequest() {
        _showRideOnMapRequest.value = null
    }

    // -------------------------------------------------------------------------
    // Verlauf (Klartext): „Diese Tour nochmal fahren" → Tour als Route
    // -------------------------------------------------------------------------

    private val _rideAsRouteRequest = MutableStateFlow<String?>(null)
    private var rideAsRouteGhostId: String? = null

    /**
     * Die Tour, deren Spur der Karten-Tab als **Route** uebernehmen soll —
     * ausgeloest ueber „Diese Tour nochmal fahren" in der Detailansicht
     * (`ui/rides/RideDetailScreen.kt`). Dasselbe gehaltene Muster wie
     * [showRideOnMapRequest], aus demselben Grund (Tab-Wechsel dazwischen).
     *
     * Anders als dort soll die Spur nicht nur *gezeigt*, sondern als geplante
     * Route geladen werden, mit der man losfahren kann. Was genau daraus wird
     * (Abbiegehinweise, Neuberechnung), entscheidet der Karten-Screen, der den
     * Wert abholt und mit [consumeRideAsRouteRequest] quittiert.
     */
    val rideAsRouteRequest: StateFlow<String?> = _rideAsRouteRequest.asStateFlow()

    /** Bittet den Karten-Tab, die Tour [rideId] als Route zu laden, und wechselt dorthin. */
    fun requestRideAsRoute(rideId: String, ghostReferenceRideId: String? = null) {
        rideAsRouteGhostId = ghostReferenceRideId
        _rideAsRouteRequest.value = rideId
        requestTab(AppTab.MAP)
    }

    /** Quittiert die abgeholte Bitte (ruft der Karten-Screen). */
    fun consumeRideAsRouteRequest() {
        _rideAsRouteRequest.value = null
    }

    /** Optionale Referenz-Tour-ID fuer den Live-Outdoor-PR-Ghost. */
    fun consumeRideAsRouteGhostId(): String? = rideAsRouteGhostId.also { rideAsRouteGhostId = null }

    // -------------------------------------------------------------------------
    // Geplante Route → der Aufnahme-Knopf der Navigationshuelle
    // -------------------------------------------------------------------------

    private val _plannedRouteKm = MutableStateFlow<Double?>(null)

    /**
     * Die Laenge der aktuell geplanten Route in Kilometern, oder `null`, wenn
     * gerade keine vorliegt.
     *
     * ## Warum die Huelle das ueberhaupt wissen muss
     * Der Aufnahme-Knopf schwebt seit der Navigations-Fuehrung „Eine Leiste"
     * neben der Navigationskapsel und damit **ausserhalb** jedes Screens
     * (siehe `ui/TrailscapeApp.kt` und `ui/components/RecCapsuleButton.kt`).
     * Er hat drei Zustaende — Ruhe, „Route bereit", „laeuft" —, und den
     * mittleren kann er nur zeigen, wenn er von einer geplanten Route weiss.
     * Die Route selbst lebt aber als Bildschirmzustand im Karten-Screen
     * (`plannedRoute` in `ui/map/MapScreen.kt`) und ueberlebt dort einen
     * Tab-Wechsel nur, weil sie in `rememberSaveable` liegt — von aussen ist
     * sie unerreichbar.
     *
     * Hier steht deshalb bewusst **nur die eine Zahl**, die der Knopf und
     * sein Dialog anzeigen — nicht die Route, nicht ihre Punkte, nicht der
     * Planungszustand. Die Planungslogik bleibt vollstaendig im Karten-Screen;
     * dieser Wert ist ihr Schaufenster, kein zweiter Wohnort. Wer die Route
     * wirklich braucht (navigieren, verwerfen), bittet den Karten-Screen
     * darum — siehe [navigatePlannedRequest] und [discardPlannedRouteRequest].
     *
     * Ueberlebt bewusst **keinen** Prozesstod: Der Karten-Screen meldet den
     * Wert nach, sobald er wieder in der Komposition ist. Bis dahin zeigt der
     * Knopf seine Ruhelage — eine Zahl, fuer die es gerade keine Route gibt,
     * waere schlimmer als ein Knopf, der einen Tab-Wechsel spaeter Bescheid
     * weiss.
     */
    val plannedRouteKm: StateFlow<Double?> = _plannedRouteKm.asStateFlow()

    /**
     * Meldet der Huelle, dass eine Route vorliegt ([km]) bzw. keine mehr
     * ([km] `= null`). Ruft ausschliesslich der Karten-Screen.
     */
    fun reportPlannedRoute(km: Double?) {
        _plannedRouteKm.value = km
    }

    private val _navigatePlannedRequest = MutableStateFlow(false)

    /**
     * Bitte an den Karten-Screen, die geplante Route zu navigieren — dasselbe
     * Muster wie [pendingRecordStart], aus demselben Grund und mit demselben
     * Gewinn: Der Karten-Screen beantwortet sie mit seiner **bestehenden**
     * lokalen Funktion `navigatePlannedRoute()`, also samt Standort- und
     * Benachrichtigungsabfrage. Der Dialog am Aufnahme-Knopf (siehe
     * `ui/ReadyToRideDialog.kt`) haette diese Berechtigungslogik sonst
     * verdoppeln oder umgehen muessen.
     */
    val navigatePlannedRequest: StateFlow<Boolean> = _navigatePlannedRequest.asStateFlow()

    /** Bittet den Karten-Tab, die geplante Route zu navigieren, und wechselt dorthin. */
    fun requestNavigatePlanned() {
        _navigatePlannedRequest.value = true
        requestTab(AppTab.MAP)
    }

    /** Quittiert die abgeholte Bitte (ruft der Karten-Screen). */
    fun consumeNavigatePlannedRequest() {
        _navigatePlannedRequest.value = false
    }

    private val _discardPlannedRouteRequest = MutableStateFlow(false)

    /**
     * Bitte an den Karten-Screen, die geplante Route (und mit ihr die
     * Planung) wegzuwerfen — der „Route verwerfen"-Weg aus dem Dialog des
     * Aufnahme-Knopfs.
     *
     * Bewusst **ohne** Tab-Wechsel: Wer eine Route verwirft, will nicht als
     * Belohnung auf der Karte landen. [plannedRouteKm] wird deshalb sofort
     * mitgeleert, damit der Knopf augenblicklich in seine Ruhelage faellt;
     * das eigentliche Aufraeumen erledigt der Karten-Screen, sobald er das
     * naechste Mal komponiert ist.
     */
    val discardPlannedRouteRequest: StateFlow<Boolean> = _discardPlannedRouteRequest.asStateFlow()

    /** Wirft die geplante Route weg (siehe [discardPlannedRouteRequest]). */
    fun requestDiscardPlannedRoute() {
        _plannedRouteKm.value = null
        _discardPlannedRouteRequest.value = true
    }

    /** Quittiert die abgeholte Bitte (ruft der Karten-Screen). */
    fun consumeDiscardPlannedRouteRequest() {
        _discardPlannedRouteRequest.value = false
    }

    // -------------------------------------------------------------------------
    // Leerzustand → passende Seite der Einstellungen
    // -------------------------------------------------------------------------

    private val _pendingMoreSection = MutableStateFlow<MoreSection?>(null)

    /**
     * Die Seite, die die Einstellungen als Naechstes oeffnen sollen — dasselbe
     * Muster wie [pendingRideDetail], aus demselben Grund: Zwischen dem Tippen
     * im Leerzustand und dem Erscheinen der Einstellungen liegt ein Wechsel,
     * den ein einmaliges Ereignis nicht ueberleben wuerde.
     *
     * ## Wofuer
     * Hinweise und Leerzustaende verweisen auf genau eine Seite (Profil,
     * Uhr & Gesundheitsdaten, Strava); ohne Sprungziel landete man oben in
     * der Liste und muesste die Seite selbst suchen. Der Tour-Import ist kein
     * Sprungziel mehr: Er liegt im Verlauf („+").
     */
    val pendingMoreSection: StateFlow<MoreSection?> = _pendingMoreSection.asStateFlow()

    /** Oeffnet die Einstellungen direkt auf der Seite [section]. */
    fun requestMoreSection(section: MoreSection) {
        _pendingMoreSection.value = section
        requestTab(AppTab.MORE)
    }

    /** Quittiert das abgeholte Sprungziel (ruft der Mehr-Screen). */
    fun consumeMoreSectionRequest() {
        _pendingMoreSection.value = null
    }

    // -------------------------------------------------------------------------
    // Touren
    // -------------------------------------------------------------------------

    private val _rides = MutableStateFlow<List<RideSummary>>(emptyList())

    /**
     * Zusammenfassungen aller gespeicherten Touren, **neueste zuerst**.
     *
     * Bewusst [RideSummary] statt voller [Ride]-Objekte: Der Gesamtbestand
     * mit allen GPS-Punkten dauerhaft im RAM war der Speicherfresser der App
     * (200+ MB bei ~500 Touren). Wer Punkte braucht, laedt die eine Tour
     * on-demand — ueber [selectedRide] oder [loadRide].
     */
    val rides: StateFlow<List<RideSummary>> = _rides.asStateFlow()

    private val _ridesLoading = MutableStateFlow(true)

    /** Ob gerade vom Datentraeger gelesen wird (erster Lauf: `true`). */
    val ridesLoading: StateFlow<Boolean> = _ridesLoading.asStateFlow()

    private val _selectedRideId = MutableStateFlow<String?>(null)

    /** ID der ausgewaehlten Tour, oder `null`. */
    val selectedRideId: StateFlow<String?> = _selectedRideId.asStateFlow()

    /**
     * Ungefilterte, sortierte Zusammenfassungen — die Quelle von [_rides].
     * [publishRides] blendet daraus die gerade schwebende Loeschung aus
     * (siehe [deleteRideWithUndo]); nur ueber diesen einen Weg wird [_rides]
     * geschrieben, damit die Ausblendung an KEINER Stelle vergessen werden
     * kann — auch nicht bei einem `reloadRides()` mitten in der Gnadenfrist.
     */
    private var allSummaries: List<RideSummary> = emptyList()

    /**
     * IDs, deren Loeschung gerade schwebt (Datei noch da, Tour schon aus der
     * Liste). Nur aus `viewModelScope`-Coroutinen (Main) angefasst.
     */
    private val pendingDeletionIds = mutableSetOf<String>()

    /** Veroeffentlicht [allSummaries] ohne die schwebenden Loeschungen. */
    private fun publishRides() {
        _rides.value = if (pendingDeletionIds.isEmpty()) {
            allSummaries
        } else {
            allSummaries.filterNot { it.id in pendingDeletionIds }
        }
    }

    /** Ersetzt bzw. ergaenzt eine Zusammenfassung und haelt die Sortierung. */
    private fun upsertSummary(summary: RideSummary) {
        allSummaries = (allSummaries.filterNot { it.id == summary.id } + summary)
            .sortedByDescending { it.createdAt }
        publishRides()
    }

    private val _selectedRideLoading = MutableStateFlow(false)

    /** Ob [selectedRide] gerade von der Platte geladen wird. */
    val selectedRideLoading: StateFlow<Boolean> = _selectedRideLoading.asStateFlow()

    /**
     * Die ausgewaehlte Tour — **on-demand von der Platte geladen** statt aus
     * einer im RAM gehaltenen Vollliste gefischt.
     *
     * Abgeleitet aus [rides] und [selectedRideId]: verschwindet automatisch,
     * wenn die Tour geloescht wurde, und laedt nach einem HF-Merge oder
     * Umbenennen automatisch die neue Fassung (der Schluessel enthaelt
     * `updatedAt`). `WhileSubscribed` statt `Eagerly`: Ohne Beobachter (kein
     * Karten-Screen in der Komposition) wird weder geladen noch die zuletzt
     * geladene Tour laenger als noetig festgehalten.
     */
    val selectedRide: StateFlow<Ride?> = combine(_rides, _selectedRideId) { list, id ->
        // Schluessel bewusst billig (ID + updatedAt) statt der Tour selbst:
        // distinctUntilChanged verhindert, dass jede Listen-Emission die
        // Datei neu liest.
        if (id == null) null else list.firstOrNull { it.id == id }?.let { it.id to it.updatedAt }
    }
        .distinctUntilChanged()
        .mapLatest { key ->
            if (key == null) {
                null
            } else {
                _selectedRideLoading.value = true
                try {
                    withContext(io) { rideStorage.loadRide(key.first) }
                } finally {
                    _selectedRideLoading.value = false
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Laedt eine volle Tour (mit Punkten) on-demand von der Platte; `null`,
     * wenn sie nicht (mehr) lesbar ist. Fuer punktbeduerftige Einzelfaelle
     * ausserhalb der Auswahl — GPX-Teilen, Navigation, Detailansicht.
     */
    suspend fun loadRide(id: String): Ride? = withContext(io) { rideStorage.loadRide(id) }

    /**
     * Schreibt die vollstaendige Sicherung (alle Touren + Profil) **streamend**
     * nach [out]: Tour fuer Tour ueber [RideStorage.loadRide] geladen und
     * sofort geschrieben — der Gesamtdump entsteht nie als ein String im
     * Speicher (siehe `:core`, `writeBackupJson`; byteidentisch zum
     * bisherigen `buildBackupJson`-Format). Eine nicht (mehr) lesbare Datei
     * wird uebersprungen; sie liegt dann bereits in der Quarantaene und wurde
     * gemeldet (siehe [reportQuarantined]).
     */
    suspend fun writeBackup(out: Appendable) {
        withContext(io) {
            val summaries = rideStorage.listSummaries().summaries
            writeBackupJson(
                out = out,
                rides = summaries.asSequence().mapNotNull { rideStorage.loadRide(it.id) },
                profile = _profile.value,
                yearGoal = _yearGoal.value,
                climbBests = de.trailscape.app.indoor.ClimbBestStore.read(keyValueStore),
                // Erfolge (`docs/erfolge.md`): der kleine gespeicherte Stand.
                progress = de.trailscape.app.data.ErfolgeStore.shared.value,
                // Garage: nur, wenn je etwas gewaehlt wurde (sonst bleibt das Backup wie bisher).
                avatar = runCatching { RiderAvatarStore(keyValueStore).takeIf { it.hasSaved() }?.load() }.getOrNull(),
                // Raeder, Notizen je Tour, eigene Workouts und Spielstand.
                extras = backupExtrasStore().collect(summaries.map { it.id }),
            )
        }
    }

    private fun backupExtrasStore() =
        BackupExtrasStore(AppServices.localizedContext(), AppServices.appLanguage.value)

    /**
     * Spielt die Touren einer Sicherung ein und zieht Liste, Segmente und
     * Kacheln nach (Regeln: [BackupRestorer]). Kehrt erst zurueck, wenn alles
     * gespeichert ist; ein Fehler steht im Ergebnis statt zu fliegen.
     */
    suspend fun restoreBackupRides(open: () -> InputStream): BackupRestoreResult = viewModelScope.async {
        fileImportMutex.withLock {
            // Eine noch schwebende Loeschung erst abschliessen: Sonst gaelte die
            // Tour als vorhanden und verschwaende nach der Frist trotz Import.
            finalizePendingDeletion()?.join()
            _ridesLoading.first { loading -> !loading }
            val existingIds = allSummaries.mapTo(HashSet()) { it.id }
            val result = withContext(io) {
                BackupRestorer(rideStorage, tombstoneStore).restore(open, existingIds, AppServices.coreTexts())
            }
            if (result.savedIds.isNotEmpty()) {
                reloadRides()
                refreshSegments(reportRideIds = result.savedIds)
                refreshExplorerTilesIfEnabled()
            }
            result
        }
    }.await()

    /** Uebernimmt Raeder, Notizen, Workouts und Spielstand einer Sicherung; Vorhandenes bleibt (siehe [BackupExtrasStore]). */
    suspend fun restoreBackupExtras(extras: BackupExtras) {
        val rideIds = allSummaries.mapTo(HashSet()) { it.id }
        withContext(io) { backupExtrasStore().restore(extras, rideIds) }
    }

    /** Laedt alle gespeicherten Touren neu. Die Auswahl bleibt erhalten. */
    fun refreshRides() {
        viewModelScope.launch { reloadRides() }
    }

    /**
     * Meldung des Indoor-Ablaufs (`ui/indoor`), dass er eine Indoor-Tour
     * ([Ride.indoor]) selbst ueber [RideStorage] gespeichert hat: Die Liste
     * wird aus dem Index neu gelesen, damit Tourenliste, Wochenziel und
     * Belastung die Fahrt sofort zeigen.
     *
     * Bewusst ohne Segment- und Kachel-Lauf: Eine Indoor-Fahrt hat keinen
     * echten Ort (`docs/indoor.md` 10.2), `ridesNeedingSegmentUpdate` und
     * `collectExplorerTiles` lassen sie ohnehin aus. Auch die Auswahl bleibt
     * unangetastet — die Auswertung zeigt der Indoor-Ablauf selbst.
     *
     * @param rideId die ID der gespeicherten Tour (fuer kuenftige Zwecke wie
     *   eine Auswahl; heute nur zur Nachvollziehbarkeit).
     */
    fun onIndoorRideSaved(rideId: String) {
        viewModelScope.launch {
            reloadRides()
            if (_rides.value.none { it.id == rideId }) {
                // Index noch ohne die Tour (z. B. Datei gerade erst atomar
                // umbenannt): einmal nachlesen schadet nicht.
                reloadRides()
            }
        }
    }

    /**
     * Eine auf der Uhr aufgezeichnete Tour ist angekommen und gespeichert
     * (`WearTourEingang`). Liste, Kacheln und Segmente ziehen still nach:
     * Auswahl und Karte bleiben, wie sie sind, denn die Tour kann waehrend
     * einer laufenden Aufzeichnung eintreffen.
     */
    fun onWatchRideSaved() {
        viewModelScope.launch {
            reloadRides()
            refreshExplorerTilesIfEnabled()
            refreshSegments()
        }
    }

    /**
     * Liest den Bestand neu ein — nur noch Zusammenfassungen ueber den
     * Metadaten-Index (siehe [RideStorage.listSummaries]), kein Voll-Parse
     * aller Dateien mehr. Wird nur noch fuer echte Bestandsaenderungen von
     * aussen gebraucht (Import, Sync, Health, Aufzeichnungsende); einzelne
     * Mutationen pflegen die Liste inkrementell.
     */
    private suspend fun reloadRides() {
        _ridesLoading.value = true
        try {
            val listing = withContext(io) { rideStorage.listSummaries() }
            allSummaries = listing.summaries
            publishRides()
            reportQuarantined(listing.quarantinedCount)
        } finally {
            _ridesLoading.value = false
        }
    }

    /** Ob der Quarantaene-Hinweis in diesem Prozesslauf schon gezeigt wurde. */
    private var quarantineReported = false

    /**
     * Meldet einmalig, dass unlesbare Tour-Dateien in Quarantaene verschoben
     * wurden — der Ersatz fuer das fruehere stille Verschlucken defekter
     * Dateien (die damit auch aus jedem spaeteren Backup verschwanden).
     */
    private fun reportQuarantined(count: Int) {
        if (count <= 0 || quarantineReported) return
        quarantineReported = true
        showMessage(UiText.Plural(R.plurals.rides_import_quarantined_count, count))
    }

    /**
     * Markiert eine Tour als **jetzt** geaendert — jeder Speicherweg, der eine
     * lokale Bearbeitung darstellt, laeuft hierdurch, damit der Selfhost-Sync
     * die Aenderung per Last-Write-Wins propagiert (siehe [Ride.updatedAt]).
     * Bewusst NICHT beim Speichern gepullter Touren in [syncNow] — die
     * behalten den `updatedAt` des Servers, sonst entstuende ein Push-Loop —
     * und weder beim Einspielen einer Sicherung (siehe [BackupRestorer]) noch
     * bei neuen Touren aus Health Connect (siehe [runHealthImport]).
     */
    private fun Ride.touchedNow(): Ride = copy(updatedAt = System.currentTimeMillis())

    /**
     * Speichert eine neue Tour, ergaenzt die Liste inkrementell und waehlt sie aus.
     *
     * @param selectAfter `false`, wenn die Tour nicht ausgewaehlt werden soll — die
     *   Planung auf der Karte bleibt nach „Speichern" stehen, eine zusaetzlich
     *   ausgewaehlte Tour laege dann unsichtbar unter ihr.
     */
    fun addRide(ride: Ride, selectAfter: Boolean = true) {
        viewModelScope.launch {
            val touched = ride.touchedNow()
            withContext(io) { rideStorage.saveRide(touched) }
            upsertSummary(touched.toSummary())
            if (selectAfter) select(ride.id)
            // Segment-Bestleistungen im Hintergrund nachziehen — mit
            // Bestzeit-Hinweis, das hier ist eine neue Tour.
            refreshSegments(reportRideIds = setOf(ride.id))
            // Ebenso die Entdeckt-Kacheln (still). Eine gespeicherte geplante
            // Route aendert daran nichts — `collectExplorerTiles` in `:core`
            // laesst geplante Touren aus.
            refreshExplorerTilesIfEnabled()
        }
    }

    /** Ergebnis von [addRides]: [saved] Touren liegen sicher, [error] beendete den Lauf vorzeitig. */
    data class RideSaveResult(val saved: Int, val error: Throwable? = null)

    /**
     * Speichert mehrere neue Touren, ohne die Auswahl zu aendern (z. B. beim
     * Archiv-Import), und kehrt erst danach zurueck. Die Liste wird
     * inkrementell ergaenzt — kein Neueinlesen des Bestands. Laeuft im
     * `viewModelScope` weiter, auch wenn der Aufrufer verschwindet.
     */
    suspend fun addRides(newRides: List<Ride>): RideSaveResult =
        viewModelScope.async { saveNewRides(newRides) }.await()

    /**
     * Der eigentliche Speicherweg von [addRides]. Ein Fehler (etwa voller
     * Speicher) steht im Ergebnis; die Touren davor sind dann schon in der Liste.
     */
    private suspend fun saveNewRides(newRides: List<Ride>): RideSaveResult {
        val touched = ArrayList<Ride>(newRides.size)
        val error = withContext(io) {
            try {
                rideStorage.saveRides(newRides.asSequence().map { it.touchedNow() }.asIterable()) { touched += it }
                null
            } catch (e: Exception) {
                e
            } catch (e: OutOfMemoryError) {
                e
            }
        }
        if (touched.isEmpty()) return RideSaveResult(saved = 0, error = error)
        val byId = touched.associateBy { it.id }
        allSummaries = (allSummaries.filterNot { it.id in byId } + byId.values.map { it.toSummary() })
            .sortedByDescending { it.createdAt }
        publishRides()
        refreshSegments(reportRideIds = byId.keys)
        refreshExplorerTilesIfEnabled()
        return RideSaveResult(saved = touched.size, error = error)
    }

    // -------------------------------------------------------------------------
    // Datei-Import (Teilen/Oeffnen und Mehrfachauswahl)
    // -------------------------------------------------------------------------

    /**
     * Reiht Importe hintereinander: Zwei gleichzeitig laufende Laeufe saehen
     * die Touren des jeweils anderen noch nicht und liessen dieselbe Datei
     * zweimal durch die Duplikatpruefung.
     */
    private val fileImportMutex = Mutex()

    private val _fileImportsRunning = MutableStateFlow(0)

    /** Laeuft gerade ein Datei-Import? Import-Knoepfe zeigen dann einen Spinner. */
    val fileImportRunning: StateFlow<Boolean> = _fileImportsRunning
        .map { it > 0 }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _fileImportFailure = MutableStateFlow<String?>(null)

    /**
     * Fehlertext, wenn sich von einem Import **keine** Datei lesen liess —
     * fuer den stehenden Fehlerdialog (`ui/ActivityImportAction.kt`). Ein
     * [StateFlow] statt einer Snackbar: Der Text muss stehen bleiben, bis
     * jemand reagiert, und eine Drehung ueberleben.
     */
    val fileImportFailure: StateFlow<String?> = _fileImportFailure.asStateFlow()

    /** Schliesst den Fehlerdialog aus [fileImportFailure]. */
    fun dismissFileImportFailure() {
        _fileImportFailure.value = null
    }

    private val _fileImportNotice = MutableStateFlow<FileImportNotice?>(null)

    /**
     * Die Ergebnismeldung des letzten Datei-Imports („7 importiert · 1 schon
     * vorhanden · 1 unlesbar"), bis ein Screen sie anzeigt und mit
     * [consumeFileImportNotice] quittiert (`FileImportNoticeEffect` in
     * `ui/ActivityImportAction.kt`).
     *
     * Ein gehaltener Zustand statt [showMessage]: Beim Teilen aus einer
     * anderen App steht die MainActivity waehrend des Imports still, der
     * Tab-Wechsel in den Verlauf passiert erst im naechsten Frame danach. Eine
     * einmalige Meldung fing bis dahin der Snackbar-Host des **alten** Tabs
     * ein und verschwand mit ihm; beim Erststart (Einfuehrung davor) sammelte
     * sie gar niemand. So wartet sie, bis der richtige Screen steht.
     */
    val fileImportNotice: StateFlow<FileImportNotice?> = _fileImportNotice.asStateFlow()

    private val _importRecognition = MutableStateFlow<ImportRecognition?>(null)

    /**
     * Was eine per Teilen/Oeffnen gereichte **einzelne** Datei war (Planung
     * oder gefahrene Tour), bis der Nutzer es bestaetigt oder umdreht. Der
     * Dialog dazu steht in `ImportRecognitionHost`; mehrere Dateien und
     * Importe aus dem App-Dialog laufen weiter ueber [fileImportNotice].
     */
    val importRecognition: StateFlow<ImportRecognition?> = _importRecognition.asStateFlow()

    /** Schliesst den Erkennungs-Dialog, die Datei bleibt, wie erkannt. */
    fun dismissImportRecognition() {
        _importRecognition.value = null
    }

    /** Dreht die Erkennung einmalig um: Planung wird Tour und umgekehrt. */
    fun flipImportRecognition() {
        val recognition = _importRecognition.value ?: return
        _importRecognition.value = null
        setRidePlanned(recognition.rideId, !recognition.planned)
    }

    /**
     * Wandelt eine Tour in eine Planung um ([planned] = `true`) oder eine
     * Planung in eine gefahrene Tour. Die Punkte bleiben unveraendert; die
     * Tour faellt aus Statistik, Wochenfortschritt, Fitness und
     * Entdeckt-Kacheln (alle filtern ueber `Ride.planned`) bzw. kommt hinein.
     *
     * Der Weg ist derselbe wie beim Umbenennen: laden, aendern, speichern,
     * Zusammenfassung ersetzen. `updatedAt` waechst (`asPlanned`/`asRidden`),
     * damit der Selfhost-Sync die Aenderung per Last-Write-Wins uebernimmt --
     * `planned` steht bereits in Tour-Datei, Sicherung und Index. Die
     * Segment-Bestzeiten werden danach neu abgeglichen.
     */
    fun setRidePlanned(id: String, planned: Boolean) {
        viewModelScope.launch {
            val current = _rides.value.firstOrNull { it.id == id } ?: return@launch
            if (current.planned == planned || current.indoor) return@launch
            val changed = withContext(io) {
                val ride = rideStorage.loadRide(id) ?: return@withContext null
                val now = System.currentTimeMillis()
                val updated = if (planned) ride.asPlanned(now) else ride.asRidden(now)
                rideStorage.saveRide(updated)
                updated.toSummary()
            } ?: return@launch
            upsertSummary(changed)
            refreshSegments()
            showMessage(
                UiText.Res(
                    if (planned) R.string.gpxplan_flipped_to_planned_message else R.string.gpxplan_flipped_to_ridden_message,
                    listOf(changed.name),
                ),
            )
        }
    }

    /** Quittiert [notice] — nur, wenn inzwischen keine neuere Meldung darueber liegt. */
    fun consumeFileImportNotice(notice: FileImportNotice) {
        _fileImportNotice.compareAndSet(notice, null)
    }

    /**
     * Importiert bereits eingelesene Aktivitaetsdateien (GPX/FIT) — der eine
     * Weg fuer „Teilen an Trailscape", „Oeffnen mit" und die Mehrfachauswahl
     * im App-Dialog.
     *
     * Laeuft im `viewModelScope`, nicht im Scope eines Screens: Eine Drehung
     * mitten im Import darf ihn weder abbrechen noch (ueber einen neu
     * gestarteten Aufruf) verdoppeln. Die Duplikatpruefung wartet, bis der
     * Bestand geladen ist — beim Kaltstart ueber „Teilen" kommt der Import
     * sonst vor den Touren an und wuerde gegen eine leere Liste pruefen.
     *
     * Das Ergebnis steht danach in [fileImportNotice]; liess sich gar nichts
     * lesen oder scheiterte der Lauf selbst (Speicherfehler, volles Geraet),
     * stattdessen in [fileImportFailure] — nie nur im Log.
     *
     * Bei genau einer neuen Tour wird sie ausgewaehlt; mit [openInHistory]
     * springt die App ausserdem in den Verlauf und oeffnet sie dort. Tab- und
     * Detailwunsch sind gehaltene Zustaende: Laeuft beim Erststart noch die
     * Einfuehrung, greifen sie erst danach (siehe `TrailscapeApp`).
     */
    fun importActivityFiles(
        files: List<ActivityFileInput>,
        openInHistory: Boolean = false,
    ): Job {
        if (openInHistory) requestTab(AppTab.RIDES)
        _fileImportsRunning.update { it + 1 }
        return viewModelScope.launch {
            try {
                fileImportMutex.withLock {
                    _ridesLoading.first { loading -> !loading }
                    val texts = AppServices.coreTexts()
                    val result = withContext(computation) {
                        de.trailscape.core.importActivityFiles(files, allSummaries, texts = texts)
                    }
                    saveNewRides(result.rides).error?.let { throw it }
                    val single = result.rides.singleOrNull()
                    single?.let { ride ->
                        select(ride.id)
                        if (openInHistory) {
                            // Eine erkannte Route gehoert auf die Karte (dort ist sie
                            // abzufahren), eine Aufzeichnung in die Tourdetails.
                            if (ride.planned) requestShowRideOnMap(ride.id) else requestRideDetail(ride.id)
                        }
                    }
                    val failure = bulkImportFailureText(result, texts = texts)
                    if (failure != null) {
                        _fileImportFailure.value = failure
                    } else if (openInHistory && single != null && result.errors.isEmpty()) {
                        // Teilen/Oeffnen einer einzelnen Datei: ein Dialog sagt, als was
                        // sie erkannt wurde, und laesst es einmalig umdrehen -- er
                        // ersetzt hier die Snackbar (Idee 7, siehe [importRecognition]).
                        _importRecognition.value = ImportRecognition(single.id, single.name, single.planned)
                    } else {
                        _fileImportNotice.value = FileImportNotice(
                            message = bulkImportMessage(result, texts = texts),
                            errors = result.errors,
                            inHistory = openInHistory,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _fileImportFailure.value = withCause(FILE_IMPORT_CRASH_MESSAGE, e)
            } catch (e: OutOfMemoryError) {
                _fileImportFailure.value = FILE_IMPORT_CRASH_MESSAGE
            } finally {
                _fileImportsRunning.update { it - 1 }
            }
        }
    }

    /**
     * Loescht eine Tour und nimmt sie inkrementell aus der Liste. Die Auswahl
     * loest sich dadurch von selbst auf (siehe [selectedRide]).
     *
     * Sofortige, endgueltige Loeschung ohne Rueckgaengig-Moeglichkeit — benutzt
     * vom Karten-Screen (Loeschen der gerade offenen Tour). Der Touren-Tab
     * benutzt stattdessen [deleteRideWithUndo].
     */
    fun removeRide(id: String) {
        viewModelScope.launch {
            withContext(io) { deleteRideForGood(id) }
            allSummaries = allSummaries.filterNot { it.id == id }
            publishRides()
            // Efforts der geloeschten Tour still aus der Registry raeumen.
            refreshSegments()
        }
    }

    /**
     * Loescht die Datei und hinterlaesst den Loesch-Merkzettel fuer den
     * Selfhost-Sync, sonst kaeme die Tour beim naechsten Abgleich zurueck.
     *
     * Der Merkzettel zuerst: Ein gerade laufender Sync, der dieselbe Tour
     * herunterlaedt, erkennt daran die Loeschung (siehe `syncRides`).
     */
    private fun deleteRideForGood(id: String) {
        tombstoneStore.add(id)
        rideStorage.deleteRide(id)
    }

    /** Eine per [deleteRideWithUndo] optimistisch entfernte, aber noch nicht endgueltig geloeschte Tour. */
    private data class PendingRideDeletion(val summary: RideSummary, val job: Job)

    /**
     * Ausstehende Loeschung, die [deleteRideWithUndo] zuletzt angestossen hat —
     * `null`, wenn gerade keine laeuft. Es gibt bewusst nie mehr als eine
     * gleichzeitig: Eine neue Loeschung schliesst die vorige sofort endgueltig
     * ab (siehe [deleteRideWithUndo]).
     */
    private var pendingDeletion: PendingRideDeletion? = null

    /**
     * Entfernt eine Tour **optimistisch** aus [rides] — sie verschwindet
     * sofort aus der Liste — loescht sie aber erst nach [UNDO_DELETE_GRACE_MS]
     * wirklich von der Platte (`rideStorage.deleteRide`). Der Touren-Tab zeigt
     * in dieser Frist eine Snackbar „Tour gelöscht" mit Aktion „Rückgängig"
     * (siehe `TourList.kt`); tippt niemand darauf, laeuft der hier
     * gestartete Timer ab und die Datei ist weg.
     *
     * Folgt eine weitere Loeschung — derselben oder einer anderen Tour —,
     * bevor die Frist um ist, wird die vorige sofort endgueltig abgeschlossen
     * (ihre Datei geloescht): Es soll nie zwei gleichzeitig „schwebende"
     * Loeschungen geben, deren Snackbars sich gegenseitig verdraengen wuerden.
     *
     * ACHTUNG Prozess-Tod waehrend der Frist: Der Timer laeuft im
     * `viewModelScope` und damit nur, solange der Prozess lebt. Stirbt er
     * vorher, wurde die Datei nie geloescht — die Tour ist einfach noch da und
     * taucht beim naechsten Start ganz normal wieder in der Liste auf. Das ist
     * bewusst so belassen (kein Datenverlust) statt ueber einen persistenten
     * „geloescht, aber…"-Zustand nachzuhalten.
     *
     * ## Das fruehere Race mit `reloadRides()`
     * Vorher entfernte diese Methode die Tour nur aus dem einen Listen-Wert;
     * lief in der Frist ein `reloadRides()` (Sync, Health-Import,
     * Aufzeichnungsende), tauchte die Tour wieder in der Liste auf — und die
     * Datei wurde nach Fristablauf TROTZDEM geloescht: eine sichtbare Tour
     * verschwand kommentarlos. Jetzt laeuft jede Veroeffentlichung der Liste
     * durch [publishRides], das schwebende Loeschungen zentral herausfiltert
     * — egal, woher die Liste gerade kommt.
     */
    fun deleteRideWithUndo(id: String) {
        val summary = _rides.value.firstOrNull { it.id == id } ?: return
        finalizePendingDeletion()
        pendingDeletionIds.add(id)
        publishRides()
        val job = viewModelScope.launch {
            delay(UNDO_DELETE_GRACE_MS)
            // Erst nach der Gnadenfrist — ein Undo soll keinen
            // Loesch-Merkzettel fuer den Selfhost-Sync hinterlassen.
            withContext(io) { deleteRideForGood(id) }
            pendingDeletionIds.remove(id)
            allSummaries = allSummaries.filterNot { it.id == id }
            publishRides()
            pendingDeletion = null
            refreshSegments()
        }
        pendingDeletion = PendingRideDeletion(summary, job)
    }

    /**
     * Macht die zuletzt per [deleteRideWithUndo] entfernte Tour rueckgaengig
     * (Aktion der Snackbar). Ohne ausstehende Loeschung — etwa weil die Frist
     * schon abgelaufen ist — passiert nichts.
     *
     * Die Tour steckt noch in [allSummaries] (sie war nur ausgeblendet, die
     * Datei nie weg) — das Aufheben des Filters bringt sie an ihrer alten,
     * nach Datum sortierten Stelle zurueck. War die Zusammenfassung durch ein
     * zwischenzeitliches `reloadRides()` bereits wieder eingelesen, gilt
     * dasselbe.
     */
    fun undoDeleteRide() {
        val pending = pendingDeletion ?: return
        pendingDeletion = null
        pending.job.cancel()
        pendingDeletionIds.remove(pending.summary.id)
        if (allSummaries.none { it.id == pending.summary.id }) {
            // Sicherheitsnetz: Sollte die Zusammenfassung der Quelle
            // abhandengekommen sein, kommt sie aus dem Merker zurueck.
            allSummaries = (allSummaries + pending.summary).sortedByDescending { it.createdAt }
        }
        publishRides()
    }

    /**
     * Schliesst eine noch laufende Loeschung sofort endgueltig ab (siehe
     * [deleteRideWithUndo]); der [Job] endet, wenn die Datei weg ist.
     */
    private fun finalizePendingDeletion(): Job? {
        val pending = pendingDeletion ?: return null
        pendingDeletion = null
        pending.job.cancel()
        return viewModelScope.launch {
            withContext(io) { deleteRideForGood(pending.summary.id) }
            pendingDeletionIds.remove(pending.summary.id)
            allSummaries = allSummaries.filterNot { it.id == pending.summary.id }
            publishRides()
            refreshSegments()
        }
    }

    /**
     * Benennt eine Tour um. Leere Namen werden ignoriert, fuehrende/folgende
     * Leerzeichen abgeschnitten. Kein Dart-Vorbild — die Flutter-App konnte
     * Touren nicht umbenennen.
     *
     * Inkrementell statt Bestands-Neuladen: EINE Datei laden, aendern,
     * speichern, Zusammenfassung in der Liste ersetzen — frueher las diese
     * Methode danach den kompletten Bestand neu von der Platte.
     */
    fun renameRide(id: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val current = _rides.value.firstOrNull { it.id == id } ?: return@launch
            if (current.name == trimmed) return@launch
            val renamed = withContext(io) {
                val ride = rideStorage.loadRide(id) ?: return@withContext null
                val updated = ride.copy(name = trimmed).touchedNow()
                rideStorage.saveRide(updated)
                updated.toSummary()
            } ?: return@launch
            upsertSummary(renamed)
        }
    }

    /** Setzt die ausgewaehlte Tour (oder hebt die Auswahl mit `null` auf). */
    fun select(rideId: String?) {
        _selectedRideId.value = rideId
    }

    // -------------------------------------------------------------------------
    // Trainingsprofil
    // -------------------------------------------------------------------------

    private val _profile = MutableStateFlow(defaultTrainingProfile)

    /** Vom Nutzer gepflegtes Trainingsprofil (Alter, Gewicht, Overrides). */
    val profile: StateFlow<TrainingProfile> = _profile.asStateFlow()

    private val _profileConfirmed = MutableStateFlow(false)

    /**
     * Ob die Werte in [profile] wirklich **von der Nutzerin** stammen.
     *
     * ## Das Problem, das dieses Kennzeichen loest
     * [defaultTrainingProfile] traegt Alter 40 und Gewicht 75 kg. Wer die
     * Einfuehrung ueberspringt — ausdruecklich erlaubt —, bekommt Trainingslast,
     * HFmax, Schwelle und geschaetzte Leistung aus den Massen eines fremden
     * Koerpers, ohne dass irgendwo staende, dass das Schaetzwerte sind.
     * Verschaerfend fuellte das Profilformular seine Felder mit genau diesen
     * Zahlen vor: Sie sahen aus wie eine eigene Eingabe. Ohne dieses Kennzeichen
     * kann die App „nicht gesetzt" und „auf Standard gesetzt" nicht
     * unterscheiden — beides ist derselbe [TrainingProfile].
     *
     * ## Wer es setzt
     * Jeder Weg, auf dem ein Profil bewusst uebernommen wird, laeuft ueber
     * [setProfile]: die Profilseite der Einstellungen (speichert sofort), die Profilseite der
     * Einfuehrung und der Backup-Import (ein wiederhergestelltes Profil ist
     * ebenso das eigene). Ueberspringt die Einfuehrung, ruft niemand
     * [setProfile] — und das Kennzeichen bleibt aus.
     *
     * Zurueckgenommen wird es nie: Einmal eingetragen bleibt eingetragen, auch
     * wenn spaeter zufaellig wieder 40/75 dasteht.
     */
    val profileConfirmed: StateFlow<Boolean> = _profileConfirmed.asStateFlow()

    /**
     * Uebernimmt ein neues Profil und speichert es. Die abgeleiteten Werte in
     * [insights] rechnen sich daraufhin selbst neu.
     *
     * Setzt zugleich [profileConfirmed] — siehe dort, warum das genau hier und
     * nicht an den einzelnen Aufrufstellen passiert.
     */
    fun setProfile(profile: TrainingProfile) {
        _profile.value = profile
        val wasConfirmed = _profileConfirmed.value
        _profileConfirmed.value = true
        viewModelScope.launch {
            withContext(io) {
                runCatching {
                    keyValueStore.setString(PROFILE_STORAGE_KEY, profile.toJson().toString())
                }
                if (!wasConfirmed) {
                    runCatching { keyValueStore.setString(PROFILE_CONFIRMED_STORAGE_KEY, "1") }
                }
            }
        }
    }

    private fun readProfile(): TrainingProfile = readTrainingProfile(keyValueStore)

    /**
     * Liest das Bestaetigungs-Kennzeichen.
     *
     * Der zweite Zweig ist die Nachruestung fuer Bestandsnutzer: Wer laengst
     * ein Profil gespeichert hat, soll nicht ploetzlich leere Felder und einen
     * „noch nicht eingetragen"-Hinweis sehen, nur weil der Schluessel neu ist.
     * Ein vorhandener Profileintrag gilt deshalb als Bestaetigung.
     */
    private fun readProfileConfirmed(): Boolean = runCatching {
        keyValueStore.getString(PROFILE_CONFIRMED_STORAGE_KEY) != null ||
            keyValueStore.getString(PROFILE_STORAGE_KEY) != null
    }.getOrDefault(false)

    // -------------------------------------------------------------------------
    // Kurzschlaefer-Hinweis
    // -------------------------------------------------------------------------

    private val _shortSleeperHintShownAt = MutableStateFlow<LocalDateTime?>(null)

    /**
     * Wann der Kurzschlaefer-Hinweis zuletzt gezeigt wurde; `null` = nie.
     *
     * `:core` bringt mit `shouldShowShortSleeperHint` bereits die Regel
     * „hoechstens einmal im Monat" mit — sie war nur nie angeschlossen, der
     * Hinweis stand bei jedem Blick auf die Vitalwerte da. Ein
     * Gesundheitshinweis, den man taeglich liest, ist keiner mehr.
     */
    val shortSleeperHintShownAt: StateFlow<LocalDateTime?> = _shortSleeperHintShownAt.asStateFlow()

    private val _shortSleeperHintVisible = MutableStateFlow(false)

    /**
     * Ob der Kurzschlaefer-Hinweis in **dieser** Sitzung gezeigt werden darf.
     *
     * Wird genau einmal beim Start entschieden (nachdem der gespeicherte
     * Zeitpunkt gelesen ist) und danach nicht mehr angefasst — sonst wuerde der
     * Hinweis vor den Augen der Nutzerin verschwinden, sobald die Karte ihn als
     * gezeigt quittiert. Beim naechsten Start ist er dann fuer 30 Tage weg.
     */
    val shortSleeperHintVisible: StateFlow<Boolean> = _shortSleeperHintVisible.asStateFlow()

    /** Quittiert den gezeigten Hinweis (ruft die Vitalwerte-Karte). */
    fun markShortSleeperHintShown(now: LocalDateTime = LocalDateTime.now()) {
        if (_shortSleeperHintShownAt.value == now) return
        _shortSleeperHintShownAt.value = now
        viewModelScope.launch {
            withContext(io) {
                runCatching {
                    keyValueStore.setString(
                        SHORT_SLEEPER_HINT_STORAGE_KEY,
                        now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli().toString(),
                    )
                }
            }
        }
    }

    private fun readShortSleeperHintShownAt(): LocalDateTime? = runCatching {
        val raw = keyValueStore.getString(SHORT_SLEEPER_HINT_STORAGE_KEY) ?: return null
        val ms = raw.toLongOrNull() ?: return null
        LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())
    }.getOrNull()

    // -------------------------------------------------------------------------
    // Health Connect
    // -------------------------------------------------------------------------

    private val _vitals = MutableStateFlow<VitalsSummary?>(null)

    /**
     * Vitaldaten aus der **lokalen Historie**, `null` solange nichts vorliegt.
     *
     * Nicht mehr direkt das Ergebnis des letzten Health-Connect-Lesens: Health
     * Connect loescht nach 30 Tagen, die Baselines brauchen aber bis zu 60
     * Tage Material (siehe [de.trailscape.core.VitalsHistory]). Gelesen wird
     * deshalb nur noch die Luecke seit dem letzten Sync; der Rest kommt aus
     * dem lokalen Speicher.
     */
    val vitals: StateFlow<VitalsSummary?> = _vitals.asStateFlow()

    /**
     * Der lokal gehaltene Stand. Nur aus [syncVitals] heraus benutzt, das
     * immer im selben Coroutine-Kontext laeuft — kein zusaetzlicher Schutz
     * noetig.
     */
    private var vitalsHistory: VitalsHistory = VitalsHistory.EMPTY

    /**
     * Holt die fehlenden Tage aus Health Connect, legt sie auf die lokale
     * Historie und schreibt beides zurueck.
     *
     * Bewusst **nicht** „immer 60 Tage neu lesen": Health Connect gibt nur
     * her, was es noch hat (Standard-Aufbewahrung 30 Tage). Wer jeden Start
     * das Fenster neu liest und das Ergebnis ersetzt, verliert alles
     * Aeltere — und die Ruhepuls-Baseline (≥ 21 Werte aus den Tagen −8 … −60)
     * kann dann dauerhaft unerreichbar bleiben.
     */
    private suspend fun syncVitals() {
        val now = LocalDateTime.now()
        // Hooks in den Block „Health Connect: Routen-Einzelfreigabe &
        // Vitaldiagnose" weiter unten.
        val days = vitalsDaysToFetch(now)
        val fresh = withContext(io) { healthSync.readVitals(days = days) }
        attachVitalsDiagnostics(fresh)
        val merged = vitalsHistory.merge(fresh, now = now)
        vitalsHistory = merged
        _vitals.value = merged.toSummary(
            now = now,
            days = VITALS_HISTORY_WINDOW_DAYS,
            unavailable = fresh.unavailable,
        )
        withContext(io) { runCatching { writeVitalsHistory(keyValueStore, merged) } }
        // --- Klartext/Training: Zeitpunkt des letzten Vitalwerte-Syncs ---
        _vitalsSyncedAt.value = now
    }

    // -------------------------------------------------------------------------
    // Klartext/Training (Anfang): Zeitpunkt des letzten Vitalwerte-Syncs
    // -------------------------------------------------------------------------

    private val _vitalsSyncedAt = MutableStateFlow<LocalDateTime?>(null)

    /**
     * Wann [syncVitals] in dieser Sitzung zuletzt erfolgreich durchlief —
     * Grundlage der Quellzeile „Von deiner Uhr über Health Connect · heute
     * 6:12" unter den Körperwerten des Trainings-Tabs. `null`, solange in
     * dieser Sitzung noch kein Sync lief; die Zeile nennt dann keine Uhrzeit.
     * Bewusst nicht gespeichert: Eine alte Uhrzeit von gestern waere eine
     * Auskunft ueber einen Zustand, den niemand mehr geprueft hat.
     */
    val vitalsSyncedAt: StateFlow<LocalDateTime?> = _vitalsSyncedAt.asStateFlow()

    // Klartext/Training (Ende)

    private val _lastSyncReport = MutableStateFlow<HealthSyncReport?>(null)

    /** Bericht des letzten Imports — Grundlage der Diagnose in den Einstellungen. */
    val lastSyncReport: StateFlow<HealthSyncReport?> = _lastSyncReport.asStateFlow()

    private val _healthConnection = MutableStateFlow<HealthConnection?>(null)

    /** Zuletzt ermittelter Health-Connect-Status; `null` = noch nicht geprueft. */
    val healthConnection: StateFlow<HealthConnection?> = _healthConnection.asStateFlow()

    private val _healthHistoryAccess = MutableStateFlow<Boolean?>(null)

    /**
     * Stand der Historien-Freigabe (Daten aelter als 30 Tage): `true`
     * erteilt, `false` moeglich, aber nicht erteilt, `null` unbekannt, nicht
     * verbunden oder vom Geraet nicht unterstuetzt. Nur bei `false` bietet
     * die Health-Karte die Freigabe an.
     */
    val healthHistoryAccess: StateFlow<Boolean?> = _healthHistoryAccess.asStateFlow()

    /**
     * Fragt den Health-Connect-Status ab und legt ihn in [healthConnection]
     * (und den Stand der Historien-Freigabe in [healthHistoryAccess]) ab.
     */
    suspend fun refreshHealthConnection(): HealthConnection {
        val connection = withContext(io) { healthSync.checkAvailability() }
        _healthConnection.value = connection
        _healthHistoryAccess.value = if (connection.isReady) {
            withContext(io) { healthSync.historyAccessStatus() }
        } else {
            null
        }
        return connection
    }

    /**
     * Fragt die Historien-Freigabe nach und holt, wenn sie erteilt wurde,
     * sofort den einmaligen Lang-Import (bis zu 365 Tage Radfahrten).
     *
     * Direkt synchronisieren statt auf den naechsten Sync zu warten: Die
     * Nutzerin hat gerade ausdruecklich „aeltere Fahrten holen" gewaehlt und
     * erwartet ein Ergebnis, nicht einen stillen Zustandswechsel.
     *
     * @return der Bericht des Lang-Imports, `null` wenn die Freigabe
     *   ausblieb. Wirft wie [syncHealthNow] [HealthSyncException].
     */
    suspend fun requestHealthHistoryAccess(): HealthSyncReport? {
        val granted = withContext(io) { healthSync.requestHistoryAccess() }
        refreshHealthConnection()
        if (!granted) return null
        return runHealthImport(reimportAll = false)
    }

    /**
     * Oeffnet den Health-Connect-Berechtigungsdialog (blockiert bis zur
     * Antwort) und aktualisiert danach [healthConnection].
     */
    suspend fun requestHealthPermissions(): Boolean {
        val granted = withContext(io) { healthSync.requestPermissions() }
        refreshHealthConnection()
        return granted
    }

    /**
     * Einmaliger, stiller Hintergrund-Sync beim App-Start.
     *
     * Fragt **nie** Berechtigungen an; importiert nur, wenn Health Connect
     * bereits verbunden ist. Fehler werden verschluckt, damit ein
     * Health-Connect-Problem den App-Start nie stoert.
     */
    fun autoSyncHealth() {
        viewModelScope.launch {
            runCatching {
                val connection = refreshHealthConnection()
                if (!connection.isReady) return@runCatching
                try {
                    runHealthImport(reimportAll = false)
                } catch (e: HealthSyncException) {
                    // Ein fehlgeschlagenes Speichern ist der eine Fehler, den
                    // auch der stille Sync melden muss: Die Nutzerin sieht
                    // sonst nie, dass Touren fehlen (bestaetigt ist zwar nur,
                    // was gespeichert wurde, der naechste Versuch kann aber
                    // genauso scheitern — etwa bei vollem Speicher). Jeder
                    // andere Fehler bleibt still.
                    if (e.message != healthSaveFailedMessage()) throw e
                    showMessage(e.message)
                }
                syncVitals()
            }
        }
    }

    /**
     * Manueller Sync, ausgeloest ueber den Mehr-Screen. Liefert die Anzahl neu
     * importierter Touren; der vollstaendige Bericht steht danach unter
     * [lastSyncReport].
     *
     * Wirft [de.trailscape.core.HealthSyncException] mit einer fuer die UI
     * geeigneten Meldung — anders als [autoSyncHealth] wird der Fehler hier
     * bewusst nicht verschluckt.
     *
     * @param reimportAll betrachtet wieder das volle Fenster (30 Tage, mit
     *   Historien-Freigabe ein Jahr). Der gespeicherte Zeitstempel wird
     *   dafuer **nicht** geloescht (das Importfenster kommt ueber `since`):
     *   Wirft der Import — etwa weil Health Connect zwischenzeitlich die
     *   Berechtigung entzogen hat —, bleibt der bisherige Stand erhalten,
     *   statt den naechsten normalen Sync unnoetig das ganze Fenster scannen
     *   zu lassen.
     */
    suspend fun syncHealthNow(reimportAll: Boolean = false): Int {
        val report = runHealthImport(reimportAll)
        syncVitals()
        refreshHealthConnection()
        return report.imported.size
    }

    /** Serialisiert alle Health-Imports, siehe [runHealthImport]. */
    private val healthImportMutex = Mutex()

    /**
     * Ein Health-Import samt Speichern und Nachlauf.
     *
     * **Im [viewModelScope], nicht im Scope des Aufrufers.** Die Knoepfe der
     * Health-Karte starten den Import aus `rememberCoroutineScope()`. Verliess
     * die Nutzerin waehrend eines langen Imports die Einstellungen, lief der
     * blockierende Teil zwar zu Ende, das Speichern danach aber nicht mehr —
     * mit abgehakten Zeitstempeln und ohne Touren auf der Platte. Jetzt wird
     * der Aufrufer nur vom *Warten* befreit; die Arbeit laeuft weiter.
     *
     * **Unter [healthImportMutex].** Der Start-Sync ([autoSyncHealth]) und ein
     * Tippen auf „Ältere Fahrten freigeben" sehen sonst beide „Lang-Import
     * offen" und laesen dasselbe Jahr parallel. Duplikate entstuenden dank der
     * festen Ride-IDs nicht, wohl aber die doppelte Last.
     *
     * **Speichern je Abschnitt.** Die Touren gehen ueber den
     * `persist`-Rueckruf direkt aus `:core` auf die Platte; erst danach
     * bestaetigt `:core` Zeitstempel und Lang-Import-Fortschritt. Scheitert das
     * Speichern, ist also nichts abgehakt, was nicht gespeichert ist — ein
     * Zurueckrollen wie frueher entfaellt.
     *
     * @throws HealthSyncException bei Lesefehlern oder, mit
     *   [healthSaveFailedMessage], wenn das Speichern scheiterte.
     */
    private suspend fun runHealthImport(reimportAll: Boolean): HealthSyncReport =
        viewModelScope.async {
            healthImportMutex.withLock {
                var anySaved = false
                val result = withContext(io) {
                    runCatching {
                        healthSync.importWithReport(
                            existing = _rides.value,
                            loadRide = { rideStorage.loadRide(it) },
                            // fullWindowStart() fragt Health Connect, darum
                            // erst hier im IO-Dispatcher.
                            since = if (reimportAll) healthSync.fullWindowStart() else null,
                            // Geloeschte Touren nicht zurueckholen — der
                            // Lang-Import liest ein ganzes Jahr, nach einer
                            // entzogenen und neu erteilten Freigabe auch
                            // erneut. Das traegt, weil Tombstones nicht
                            // zeitlich verfallen: planSync verwirft einen nur,
                            // wenn eine neuere Fassung die Tour wiederbelebt.
                            excludedRideIds = runCatching { tombstoneStore.list() }
                                .getOrDefault(emptyList())
                                .mapTo(HashSet()) { it.id },
                            persist = { slice ->
                                try {
                                    // Ein Import ist keine Bearbeitung: Mit dem
                                    // Fahrtbeginn als Stempel verliert er gegen jede
                                    // Bearbeitung oder Loeschung auf dem Server. Sonst
                                    // ueberschriebe der erste Import nach einer
                                    // Neuinstallation (feste IDs) neuere Fassungen.
                                    // Dem Server Unbekanntes laedt planSync trotzdem hoch.
                                    rideStorage.saveRides(slice.imported.map { it.copy(updatedAt = it.createdAt) })
                                    // touchedNow(): Die HF-Anreicherung bestehender
                                    // Touren ist dagegen eine Bearbeitung, die der
                                    // Sync per Last-Write-Wins zum Server tragen soll.
                                    rideStorage.saveRides(slice.mergedRides.map { it.touchedNow() })
                                } catch (e: Exception) {
                                    throw HealthSaveFailedException(e)
                                }
                                anySaved = true
                                // Hook in den Block „Health Connect:
                                // Routen-Einzelfreigabe & Vitaldiagnose"
                                // weiter unten — je Abschnitt, damit die
                                // Freigaben gespeicherter Touren auch einen
                                // spaeteren Abbruch ueberleben.
                                rememberRouteConsents(slice)
                            },
                        )
                    }
                }
                result.fold(
                    onSuccess = { report ->
                        finishReport(report, quietSegments = report.historyImport || reimportAll)
                        report
                    },
                    onFailure = { error ->
                        if (anySaved) {
                            // Ein Teil liegt schon auf der Platte: Liste und
                            // Bestzeiten trotzdem nachziehen.
                            reloadRides()
                            refreshSegments()
                        }
                        throw when (error) {
                            is HealthSaveFailedException -> HealthSyncException(healthSaveFailedMessage())
                            else -> error
                        }
                    },
                )
            }
        }.await()

    /** Speichern eines Import-Abschnitts ist gescheitert (nur intern, siehe [runHealthImport]). */
    private class HealthSaveFailedException(cause: Throwable) : Exception(cause)

    /**
     * Nachlauf eines erfolgreichen Imports: Bericht fuer die Health-Karte
     * merken, Touren-Liste neu laden, Bestzeiten und Kacheln nachziehen.
     *
     * Gespeichert ist hier schon alles (siehe [runHealthImport]); der Bericht
     * traegt deshalb keine Trackpunkte mehr und wird nur noch angezeigt.
     *
     * @param quietSegments rechnet die neuen Touren ohne Bestzeit-Hinweis in
     *   die Segmente ein. Fuer den Jahres-Import und „Alles neu importieren":
     *   Dort kommen Dutzende alter Fahrten auf einmal, und eine Flut von
     *   „Neue Bestzeit"-Meldungen fuer Fahrten vom letzten Herbst waere
     *   Rauschen, keine Neuigkeit.
     */
    private suspend fun finishReport(report: HealthSyncReport, quietSegments: Boolean) {
        _lastSyncReport.value = report
        if (report.isEmpty) return

        reloadRides()
        // Neue Touren mit Bestzeit-Hinweis einrechnen; die nur um
        // Herzfrequenz angereicherten (mergedRides) zieht der Abgleich ueber
        // ihr neues updatedAt still nach.
        refreshSegments(
            reportRideIds = if (quietSegments) emptySet() else report.imported.mapTo(HashSet()) { it.id },
        )
        // Still: Importierte Touren sind meist alte Fahrten — ein „+12 neue
        // Kacheln entdeckt" gehoert nur hinter eine gerade beendete Fahrt.
        refreshExplorerTilesIfEnabled()
    }

    // =========================================================================
    // >>> Health Connect: Routen-Einzelfreigabe & Vitaldiagnose — BEGINN
    // Eigener Block (plus je ein Hook-Aufruf in syncVitals und runHealthImport).
    // Logik in :core: HealthRouteConsent.kt, HealthDiagnostics.kt,
    // HealthVitalsDerivation.kt. UI-Einstieg: ui/health/RouteConsent.kt.
    // =========================================================================

    private val _routeConsentPending = MutableStateFlow<List<RouteConsentRequest>>(emptyList())

    /**
     * Importierte Touren, deren GPS-Route Health Connect nur nach einer
     * Einzel-Freigabe herausgibt (`ExerciseRouteResult.ConsentRequired`),
     * neueste zuerst.
     *
     * Ueberlebt App-Neustarts (gespeichert unter [routeConsentStorageKey]):
     * Der Import sieht eine Session nur einmal — beim naechsten Lauf ist sie
     * ein Duplikat und wuerde nie wieder gemeldet. Abarbeiten per
     * `rememberRouteConsentLauncher(appViewModel)` (ui/health/RouteConsent.kt),
     * das den Freigabedialog zeigt und [applyConsentedRoute] aufruft.
     */
    val routeConsentPending: StateFlow<List<RouteConsentRequest>> = _routeConsentPending.asStateFlow()

    init {
        viewModelScope.launch {
            val stored = withContext(io) {
                runCatching { decodeRouteConsentRequests(keyValueStore.getString(routeConsentStorageKey)) }
                    .getOrDefault(emptyList())
            }
            if (stored.isNotEmpty()) {
                _routeConsentPending.update { mergeRouteConsentRequests(stored, it) }
            }
        }
    }

    /** Nimmt die offenen Freigaben eines Import-Berichts auf (Hook in [runHealthImport]). */
    private fun rememberRouteConsents(report: HealthSyncReport) {
        if (report.routeConsentPending.isEmpty()) return
        updateRouteConsents { mergeRouteConsentRequests(it, report.routeConsentPending) }
    }

    private fun updateRouteConsents(transform: (List<RouteConsentRequest>) -> List<RouteConsentRequest>) {
        _routeConsentPending.update(transform)
        viewModelScope.launch {
            withContext(io) {
                runCatching {
                    // Den dann aktuellen Stand schreiben: Zwei schnelle
                    // Aenderungen sollen sich nicht ueberholen.
                    val current = _routeConsentPending.value
                    if (current.isEmpty()) {
                        keyValueStore.remove(routeConsentStorageKey)
                    } else {
                        keyValueStore.setString(routeConsentStorageKey, encodeRouteConsentRequests(current))
                    }
                }
            }
        }
    }

    /** Verwirft eine offene Freigabe, ohne die Route zu holen. */
    fun dismissRouteConsent(request: RouteConsentRequest) {
        updateRouteConsents { list -> list.filterNot { it.sessionId == request.sessionId } }
    }

    /**
     * Traegt eine per Einzel-Freigabe erhaltene Route in die importierte Tour
     * ein und speichert sie.
     *
     * @param route Ergebnis von `ExerciseRouteRequestContract`, schon in
     *   `:core`-Punkte umgewandelt. `null` = Dialog abgebrochen oder abgelehnt
     *   — die Freigabe bleibt offen. Leer = Health Connect hat doch keine
     *   Route; die Freigabe wird verworfen.
     * @return `true`, wenn die Tour jetzt eine Route hat.
     */
    suspend fun applyConsentedRoute(request: RouteConsentRequest, route: List<HealthRoutePoint>?): Boolean {
        if (route == null) return false
        if (route.isEmpty()) {
            dismissRouteConsent(request)
            showMessage(UiText.Res(R.string.rides_health_route_missing_error))
            return false
        }
        val ride = withContext(io) { runCatching { rideStorage.loadRide(request.rideId) }.getOrNull() }
        if (ride == null || ride.points.isNotEmpty()) {
            // Tour geloescht oder schon mit Route: nichts mehr zu tun.
            dismissRouteConsent(request)
            return ride != null
        }
        val heartRate = withContext(io) {
            runCatching { healthSync.gateway.readHeartRate(request.start, request.end) }
                .getOrDefault(emptyList())
        }
        val updated = attachRouteToRide(ride, route, heartRate).touchedNow()
        val saved = withContext(io) { runCatching { rideStorage.saveRides(listOf(updated)) } }
        if (saved.isFailure) {
            showMessage(UiText.Res(R.string.rides_health_route_save_error))
            return false
        }
        dismissRouteConsent(request)
        reloadRides()
        refreshSegments(reportRideIds = setOf(updated.id))
        refreshExplorerTilesIfEnabled()
        showMessage(UiText.Res(R.string.rides_health_route_added_status, listOf(ride.name)))
        return true
    }

    /**
     * Traegt die Vitaldaten-Diagnose in den letzten Import-Bericht ein
     * (Hook in [syncVitals]) — sie erscheint damit unter „Diagnose-Details"
     * und im Problembericht.
     */
    private fun attachVitalsDiagnostics(fresh: VitalsSummary) {
        _lastSyncReport.update { it?.withVitalsDiagnostics(fresh) }
    }

    /**
     * Wie viele Tage [syncVitals] liest. Normalerweise nur die Luecke seit dem
     * letzten Lauf; **einmalig** nach diesem Update aber das volle Fenster,
     * damit der Ruhepuls-Ersatz aus dem Nacht-Puls und die korrigierte
     * Schlafsumme (ueberlappende Sitzungen) auch die bereits gespeicherte
     * Historie nachtraeglich fuellen bzw. berichtigen.
     */
    private val vitalsDerivationBackfillKey = "trailscape.vitals.derivationBackfill.v1"

    private suspend fun vitalsDaysToFetch(now: LocalDateTime): Int {
        val regular = vitalsHistory.daysToFetch(now, VITALS_WINDOW_DAYS)
        if (regular >= VITALS_WINDOW_DAYS) return regular
        val done = withContext(io) {
            runCatching { keyValueStore.getString(vitalsDerivationBackfillKey) != null }
                .getOrDefault(true)
        }
        if (done) return regular
        withContext(io) { runCatching { keyValueStore.setString(vitalsDerivationBackfillKey, "1") } }
        return VITALS_WINDOW_DAYS
    }

    // =========================================================================
    // <<< Health Connect: Routen-Einzelfreigabe & Vitaldiagnose — ENDE
    // =========================================================================

    // -------------------------------------------------------------------------
    // Abgeleitete Trainingsauswertung
    // -------------------------------------------------------------------------

    /**
     * Gesamte Trainingsauswertung (CTL/ATL/TSB-Serie, Ampeln, Readiness,
     * Deload, Wochenziel, VO2max, Tourlasten). Rechnet sich neu, sobald sich
     * Touren, Vitaldaten oder Profil aendern — und nur dann.
     *
     * Arbeitet auf den **Zusammenfassungen**: Das je Tour noetige
     * Punkt-Destillat kommt aus dem persistenten [rideLoadCache]
     * (`rides/last-cache.json`); nur fuer fehlende oder ungueltige Eintraege
     * laedt der Lauf die eine volle Tour nach — die frueher dafuer im RAM
     * gehaltenen Punktlisten aller Touren gibt es nicht mehr. `mapLatest`
     * bricht den vorigen Lauf ab, bevor es den naechsten startet — es gibt
     * also nie zwei gleichzeitige Zugriffe auf den Cache aus diesem Flow.
     */
    val insights: StateFlow<TrainingInsights> =
        combine(_rides, _vitals, _profile, AppServices.appLanguage) { rides, vitals, profile, language ->
            InsightsInput(rides, vitals, profile, language)
        }
            .mapLatest { input ->
                computeInsights(
                    rides = input.rides,
                    vitals = input.vitals,
                    profile = input.profile,
                    now = LocalDateTime.now(),
                    factsStore = rideLoadCache,
                    loadRide = { rideStorage.loadRide(it) },
                    // Die Sprache ist Eingang des Flows: Nach einem Wechsel
                    // rechnet die Auswertung ihre Saetze neu, statt die alten
                    // stehen zu lassen (siehe docs/i18n.md).
                    texts = coreTexts(input.language),
                )
            }
            .flowOn(computation)
            .stateIn(
                viewModelScope,
                SharingStarted.Eagerly,
                emptyTrainingInsights(texts = AppServices.coreTexts()),
            )

    /** Eingang von [insights] — ein Tupel mit sprechenden Namen. */
    private data class InsightsInput(
        val rides: List<RideSummary>,
        val vitals: VitalsSummary?,
        val profile: TrainingProfile,
        val language: AppLanguage,
    )

    /** Trainingslast einer einzelnen Tour; `null`, wenn sie unbekannt ist. */
    fun rideLoad(rideId: String): RideLoad? = insights.value.rideLoads[rideId]

    // -------------------------------------------------------------------------
    // Segment-Bestleistungen
    // -------------------------------------------------------------------------

    private val _segmentRegistry = MutableStateFlow<SegmentRegistry?>(null)

    /**
     * Die Segment-Registry der lokalen Bestleistungen (siehe `:core`,
     * `RideSegments.kt`) — `null`, solange sie in diesem Prozesslauf noch nie
     * gebraucht wurde. Der erste Lauf ueber den Bestand passiert **lazy**
     * beim ersten [refreshSegments] (Detailansicht oder Pflege-Hook), nicht
     * beim App-Start: Wer nur auf die Karte schaut, zahlt nichts dafuer.
     */
    val segmentRegistry: StateFlow<SegmentRegistry?> = _segmentRegistry.asStateFlow()

    /** Serialisiert die Pflege-Laeufe — es rechnet immer hoechstens einer. */
    private val segmentMutex = Mutex()

    /**
     * Bringt die Segment-Registry auf den Stand des aktuellen Tourbestands —
     * der EINE Pflegeweg, gerufen nach jeder Bestandsaenderung (Aufzeichnung
     * beendet, Import, Health-Import, Sync, Loeschung) und beim ersten Bedarf
     * der Detailansicht.
     *
     * Laeuft komplett im Hintergrund ([computation]); Volltouren werden dafuer
     * **nacheinander** on-demand geladen und wieder verworfen — nie der ganze
     * Bestand auf einmal (siehe `reconcileSegments`). Fehler sind still: Eine
     * nicht aktualisierte Registry kostet nur einen spaeteren Neuversuch.
     *
     * @param reportRideIds Touren, deren neue Bestleistungen gemeldet werden
     *   sollen (Snackbar „Neue Bestzeit …"). Leer fuer stille Laeufe —
     *   erster Bestandslauf, Sync und Loeschungen melden nichts, sonst
     *   feierte die App beim Nachrechnen alter Touren jahrealte Fahrten.
     */
    fun refreshSegments(reportRideIds: Set<String> = emptySet()) {
        viewModelScope.launch {
            val newBests = withContext(computation) {
                runCatching { reconcileSegments(reportRideIds) }.getOrDefault(emptyList())
            }
            reportNewBests(newBests)
        }
    }

    /**
     * Der eigentliche Abgleich (unter [segmentMutex]): Registry laden (beim
     * ersten Mal von der Platte), Efforts geloeschter Touren entfernen, dann
     * jede neue oder geaenderte Tour einzeln laden und einrechnen —
     * chronologisch, damit „neue Bestzeit" auch beim Nachrechnen stimmt.
     * Geschrieben wird nur, wenn sich wirklich etwas geaendert hat.
     */
    private suspend fun reconcileSegments(reportRideIds: Set<String>): List<SegmentNewBest> =
        segmentMutex.withLock {
            val before = _segmentRegistry.value
                ?: withContext(io) { runCatching { segmentStore.read() }.getOrDefault(SegmentRegistry.EMPTY) }
            val summaries = _rides.value

            var registry = retainRidesInSegmentRegistry(before, summaries.mapTo(HashSet()) { it.id })
            val newBests = mutableListOf<SegmentNewBest>()
            for (info in ridesNeedingSegmentUpdate(registry, summaries)) {
                // Eine Volltour zurzeit: laden, einrechnen, verwerfen.
                val ride = withContext(io) { rideStorage.loadRide(info.id) } ?: continue
                val update = updateSegmentRegistry(registry, ride, AppServices.coreTexts())
                registry = update.registry
                if (info.id in reportRideIds) {
                    newBests += update.newBests
                }
            }

            _segmentRegistry.value = registry
            if (registry !== before) {
                withContext(io) { runCatching { segmentStore.write(registry) } }
            }
            newBests
        }

    /** Der Hinweis nach der Fahrt: einmalige Snackbar ueber [messages]. */
    private fun reportNewBests(newBests: List<SegmentNewBest>) {
        when {
            newBests.isEmpty() -> Unit
            newBests.size == 1 -> {
                val best = newBests.first()
                showMessage(
                    UiText.Res(
                        R.string.rides_segment_new_best_status,
                        listOf(best.segmentName, formatDuration(best.timeS), formatImprovementDe(best.improvementS)),
                    ),
                )
            }
            // Mehrere auf einmal (z. B. Runden-Tour ueber mehrere Anstiege):
            // EINE Meldung statt einer Snackbar-Kaskade.
            else -> showMessage(UiText.Plural(R.plurals.rides_segment_new_bests_count, newBests.size))
        }
    }

    // -------------------------------------------------------------------------
    // Trainingsplan
    // -------------------------------------------------------------------------

    private val _plan = MutableStateFlow<TrainingPlan?>(null)

    /** Der gespeicherte Trainingsplan, oder `null`. */
    val plan: StateFlow<TrainingPlan?> = _plan.asStateFlow()

    /** Speichert den Plan; `null` loescht den gespeicherten Plan. */
    fun setPlan(plan: TrainingPlan?) {
        if (plan == null || plan.createdAt != _plan.value?.createdAt) {
            planOverridesStore.clear()
        }
        _plan.value = plan
        viewModelScope.launch {
            withContext(io) { savePlan(trainingPlanStore, plan) }
        }
    }

    // -------------------------------------------------------------------------
    // Quittierung der Plan-Tragfaehigkeit ("Plan und Ziel passen nicht zusammen")
    // -------------------------------------------------------------------------

    private val _planFeasibilityAckKey = MutableStateFlow<String?>(null)

    /**
     * Der Plan-Schluessel ([planFeasibilityIdentityKey]), fuer den die
     * Startseite den Hinweis „Plan und Ziel passen nicht zusammen" zuletzt mit
     * „Verstanden" quittiert hat — `null`, wenn noch keiner quittiert ist.
     *
     * Dasselbe Muster wie [profileConfirmed]: ein reines Anzeige-Flag, das nur
     * `de.trailscape.app.ui.today.TodayScreen` liest, um die Karte
     * auszublenden. Der Schluessel selbst haengt NICHT an der Zeit, sondern an
     * Zieldistanz, Zieldatum und Wochenzahl des Plans — legt jemand einen
     * neuen oder veraenderten Plan an, ist das ein anderer Schluessel, die
     * gestrige Quittierung passt nicht mehr, und die Karte erscheint
     * automatisch wieder.
     */
    val planFeasibilityAckKey: StateFlow<String?> = _planFeasibilityAckKey.asStateFlow()

    /** Quittiert die Karte fuer den Plan mit Schluessel [key] (Knopf „Verstanden"). */
    fun acknowledgePlanFeasibility(key: String) {
        _planFeasibilityAckKey.value = key
        viewModelScope.launch {
            withContext(io) {
                runCatching { keyValueStore.setString(PLAN_FEASIBILITY_ACK_STORAGE_KEY, key) }
            }
        }
    }

    private fun readPlanFeasibilityAckKey(): String? = runCatching {
        keyValueStore.getString(PLAN_FEASIBILITY_ACK_STORAGE_KEY)
    }.getOrNull()

    // -------------------------------------------------------------------------
    // Jahresziel
    // -------------------------------------------------------------------------

    private val _yearGoal = MutableStateFlow<YearGoal?>(null)

    /**
     * Das selbst gesetzte Jahresziel — `null`, solange keines gesetzt ist.
     * Es gilt ueber den Jahreswechsel hinweg weiter: Wer sich 4000 km
     * vornimmt, meint das im Januar wieder; der Stand dazu
     * ([de.trailscape.core.yearGoalProgress]) beginnt mit dem Kalenderjahr
     * von selbst bei null.
     */
    val yearGoal: StateFlow<YearGoal?> = _yearGoal.asStateFlow()

    /**
     * Setzt das Jahresziel; `null` entfernt es. Wer nur die Zahl aendert,
     * behaelt den Tag, ab dem das Soll laeuft ([YearGoal.since]) — sonst
     * liesse sich ein Rueckstand durch erneutes Speichern wegklicken.
     */
    /** Aussehen aus einem Backup (Garage); ueberschreibt das gespeicherte. */
    fun restoreAvatar(avatar: RiderAvatar) {
        viewModelScope.launch { withContext(io) { RiderAvatarStore(keyValueStore).save(avatar) } }
    }

    /**
     * Stellt ein Jahresziel aus einem Backup wieder her — mit [YearGoal.since]
     * wie gesichert (anders als [setYearGoalKm], das den Starttag neu setzt).
     */
    fun restoreYearGoal(goal: YearGoal) {
        val value = goal.copy(targetKm = goal.targetKm.coerceIn(minYearGoalKm, maxYearGoalKm))
        _yearGoal.value = value
        viewModelScope.launch {
            withContext(io) {
                runCatching { keyValueStore.setString(YEAR_GOAL_STORAGE_KEY, value.encode()) }
            }
        }
    }

    fun setYearGoalKm(km: Int?) {
        val today = LocalDate.now()
        val value = km?.let {
            val since = _yearGoal.value?.since?.takeIf { it.year == today.year } ?: today
            YearGoal(targetKm = it.coerceIn(minYearGoalKm, maxYearGoalKm), since = since)
        }
        _yearGoal.value = value
        viewModelScope.launch {
            withContext(io) {
                runCatching {
                    if (value == null) {
                        keyValueStore.remove(YEAR_GOAL_STORAGE_KEY)
                    } else {
                        keyValueStore.setString(YEAR_GOAL_STORAGE_KEY, value.encode())
                    }
                }
            }
        }
    }

    /**
     * Notiert das Wochenziel, das die Startseite gerade zeigt, fuer das
     * Startbildschirm-Widget ([ShownWeekTarget]) — `null` entfernt die Notiz.
     * Geschrieben wird nur bei einer Aenderung; die Startseite ruft das bei
     * jedem Aufbau.
     */
    fun rememberShownWeekTarget(monday: LocalDate, targetKm: Int?) {
        val encoded = targetKm?.takeIf { it > 0 }?.let { ShownWeekTarget(monday, it).encode() }
        if (encoded == lastShownWeekTarget) return
        lastShownWeekTarget = encoded
        viewModelScope.launch {
            // Nacheinander schreiben: Zwei kurz aufeinander folgende Werte
            // (Plan geladen, Auswertung noch nicht) liefen sonst parallel im
            // IO-Pool, und der aeltere konnte als letzter landen.
            shownWeekTargetMutex.withLock {
                withContext(io) {
                    runCatching {
                        if (encoded == null) {
                            keyValueStore.remove(ShownWeekTarget.STORAGE_KEY)
                        } else {
                            keyValueStore.setString(ShownWeekTarget.STORAGE_KEY, encoded)
                        }
                    }
                }
            }
        }
    }

    /** Haelt die Schreibvorgaenge von [rememberShownWeekTarget] in ihrer Reihenfolge. */
    private val shownWeekTargetMutex = Mutex()

    /** Zuletzt notierter Wert von [rememberShownWeekTarget]; nur auf dem Hauptthread gelesen und geschrieben. */
    private var lastShownWeekTarget: String? = null

    private fun readYearGoal(): YearGoal? = runCatching {
        YearGoal.decode(keyValueStore.getString(YEAR_GOAL_STORAGE_KEY))
    }.getOrNull()

    // -------------------------------------------------------------------------
    // Erinnerungen
    // -------------------------------------------------------------------------

    private val _reminderSettings = MutableStateFlow(ReminderSettings())

    /**
     * Einstellungen der lokalen Erinnerungen — drei Schalter und zwei
     * Uhrzeiten, ab Werk alle aus (siehe [ReminderSettings]). Gelesen wird der
     * Wert von der Seite in den Einstellungen; der Hintergrundlauf liest ihn
     * unabhaengig davon direkt aus dem Speicher, weil er ohne ViewModel laeuft.
     */
    val reminderSettings: StateFlow<ReminderSettings> = _reminderSettings.asStateFlow()

    /**
     * Uebernimmt geaenderte Erinnerungs-Einstellungen und speichert sie.
     *
     * Den **Zeitplan** stellt diese Methode bewusst nicht um: Dafuer braucht
     * es einen `Context` (WorkManager), den das ViewModel nicht hat und nicht
     * haben soll. Die Seite in den Einstellungen ruft direkt im Anschluss
     * `ReminderScheduler.reschedule(context, settings)` mit **demselben**
     * Wert auf — dadurch haengt die Neuplanung nicht davon ab, ob dieses
     * Speichern schon durch ist.
     */
    fun setReminderSettings(settings: ReminderSettings) {
        _reminderSettings.value = settings
        viewModelScope.launch {
            withContext(io) { runCatching { reminderStore.writeSettings(settings) } }
        }
    }

    // -------------------------------------------------------------------------
    // Kartenstil
    // -------------------------------------------------------------------------

    private val _mapStyle = MutableStateFlow(defaultMapStyle)

    /** Der gewaehlte Kartenstil (siehe [mapStyles]). */
    val mapStyle: StateFlow<MapStyle> = _mapStyle.asStateFlow()

    /** Waehlt einen Kartenstil und merkt sich die Auswahl. */
    fun setMapStyle(style: MapStyle) {
        _mapStyle.value = style
        viewModelScope.launch {
            withContext(io) {
                runCatching { keyValueStore.setString(MAP_STYLE_STORAGE_KEY, style.id) }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Entdeckt-Kacheln
    // -------------------------------------------------------------------------

    private val _explorerTilesEnabled = MutableStateFlow(false)

    /**
     * Ob der Karten-Layer „Entdeckt-Kacheln" an ist: Alle jemals befahrenen
     * z14-Kacheln bleiben klar, ueber allem anderen liegt ein leichter Nebel
     * (siehe `:core`, `ExplorerTiles.kt`, und `ui/map/ExplorerTileLayer.kt`).
     *
     * Ab Werk **aus**, und das mit Absicht: Der Layer legt sich ueber die
     * ganze Karte und braucht dazu einen Lauf ueber den gesamten Tourbestand.
     * Wer ihn nicht kennt, soll ihn nicht ungefragt vorgesetzt bekommen —
     * gefunden wird er im Kartenstil-Blatt gleich unter der Stilliste.
     */
    val explorerTilesEnabled: StateFlow<Boolean> = _explorerTilesEnabled.asStateFlow()

    /**
     * Schaltet den Layer und merkt sich das dauerhaft — dasselbe Muster wie
     * [setMapStyle] daneben, nur mit einem Schalter statt einer ID: „an" legt
     * eine `1` ab, „aus" raeumt den Schluessel weg. So ist der fehlende
     * Schluessel eindeutig der Auslieferungszustand.
     *
     * Beim Einschalten laeuft sofort eine Neuberechnung ([refreshExplorerTiles]):
     * Ohne sie bliebe die Karte nach dem Umlegen des Schalters unveraendert,
     * bis zufaellig eine Tour endet.
     */
    fun setExplorerTilesEnabled(enabled: Boolean) {
        if (_explorerTilesEnabled.value == enabled) return
        _explorerTilesEnabled.value = enabled
        viewModelScope.launch {
            withContext(io) {
                runCatching {
                    if (enabled) {
                        keyValueStore.setString(EXPLORER_TILES_STORAGE_KEY, "1")
                    } else {
                        keyValueStore.remove(EXPLORER_TILES_STORAGE_KEY)
                    }
                }
            }
            if (enabled) refreshExplorerTiles()
        }
    }

    private val _explorerTiles = MutableStateFlow<Set<ExplorerTile>>(emptySet())

    /**
     * Alle befahrenen Kacheln des gesamten Bestands — die Grundlage von Nebel,
     * Raster, groesstem Quadrat und Zaehler-Pille auf der Karte.
     *
     * Wird beim Ausschalten des Layers bewusst **nicht** geleert: Die UI
     * blendet ueber [explorerTilesEnabled] aus, und der gemerkte Stand
     * erspart beim Wiedereinschalten den kompletten Lauf ueber den Bestand.
     */
    val explorerTiles: StateFlow<Set<ExplorerTile>> = _explorerTiles.asStateFlow()

    /**
     * Rechnet den Kachelbestand neu — ueber den persistenten Cache
     * ([explorerTilesStore]), sodass jede Tour ihre Punkte nur ein einziges
     * Mal durchlaufen muss; danach traegt `rides/explorer-tiles.json` die paar
     * Kachelnummern je Tour.
     *
     * `suspend` und nicht „feuern und vergessen": Der Aufrufer nach einer
     * beendeten Fahrt muss den Stand *davor* mit dem *danach* vergleichen
     * koennen, um „+3 neue Kacheln" melden zu duerfen. Wer das nicht braucht,
     * ruft [refreshExplorerTilesIfEnabled].
     *
     * Geplante Routen und Indoor-Fahrten zaehlen nicht mit — das filtert
     * `collectExplorerTiles` in `:core` selbst (`outdoorRides`); hier gehen
     * schlicht die aktuellen Zusammenfassungen hinein. Fehler sind still: Ein
     * nicht aktualisierter Kachelbestand kostet nur einen spaeteren Neuversuch.
     */
    private suspend fun refreshExplorerTiles() {
        // Vor dem Dispatcher-Wechsel gelesen: [allSummaries] gehoert dem
        // Main-Thread (siehe [publishRides]) und wird nicht nebenbei aus einer
        // IO-Coroutine angefasst.
        val summaries = allSummaries
        val tiles = withContext(io) {
            runCatching {
                collectExplorerTiles(
                    summaries = summaries,
                    store = explorerTilesStore,
                    loadRide = { rideStorage.loadRide(it) },
                )
            }.getOrNull()
        } ?: return
        _explorerTiles.value = tiles
    }

    /**
     * [refreshExplorerTiles] fuer alle Bestandsaenderungen, die nichts vom
     * Ergebnis wissen wollen (Import, Health, Sync) — und nur, wenn der Layer
     * ueberhaupt an ist: Wer ihn nie einschaltet, soll nach jedem Import
     * keinen Lauf ueber seinen ganzen Tourbestand bezahlen.
     */
    private fun refreshExplorerTilesIfEnabled() {
        if (!_explorerTilesEnabled.value) return
        viewModelScope.launch { refreshExplorerTiles() }
    }

    // -------------------------------------------- Karte: Aufgabe und Cockpit
    // (Fuehrung „Klartext")

    private val _mapTaskActive = MutableStateFlow(false)

    /**
     * Ob die Karte gerade eine **Aufgabe** zeigt — Ortskarte, „Runde ab hier",
     * Vorschlaege oder Planung. Die Huelle blendet dann die Navigationskapsel
     * samt Fahren-Knopf aus, damit die Karte Platz hat; heraus geht es ueber
     * ✕ oder die Zurueck-Geste.
     */
    val mapTaskActive: StateFlow<Boolean> = _mapTaskActive.asStateFlow()

    fun setMapTaskActive(active: Boolean) {
        _mapTaskActive.value = active
    }

    private val _mapSheetUnderNav = MutableStateFlow(false)

    /**
     * Ob auf der Karte gerade das „Wohin?"-Blatt unter der Navigationskapsel
     * liegt. Die Kapsel liegt dann flach auf dem Blatt statt zu schweben.
     */
    val mapSheetUnderNav: StateFlow<Boolean> = _mapSheetUnderNav.asStateFlow()

    fun setMapSheetUnderNav(value: Boolean) {
        _mapSheetUnderNav.value = value
    }

    private val _rideDetailOpen = MutableStateFlow(false)

    /**
     * Ob der Verlauf gerade eine Tour im Detail zeigt. Die Huelle blendet
     * solange die Navigationskapsel aus — das Detail ist eine Ebene tiefer
     * und hat seinen eigenen Zurueck-Weg.
     */
    val rideDetailOpen: StateFlow<Boolean> = _rideDetailOpen.asStateFlow()

    fun setRideDetailOpen(open: Boolean) {
        _rideDetailOpen.value = open
    }

    private val _cockpitRequest = MutableStateFlow(false)

    /**
     * Bitte, das Fahr-Cockpit zu oeffnen — vom Fahren-Knopf waehrend einer
     * laufenden Aufzeichnung. Der Karten-Screen, in dem das Cockpit wohnt,
     * loest sie nach dem Tab-Wechsel ein (dasselbe Muster wie
     * [pendingRecordStart]).
     */
    val cockpitRequest: StateFlow<Boolean> = _cockpitRequest.asStateFlow()

    fun requestRideCockpit() {
        _cockpitRequest.value = true
        requestTab(AppTab.MAP)
    }

    fun consumeCockpitRequest() {
        _cockpitRequest.value = false
    }

    // ------------------------------------------------ Verlauf als Karte
    // (Fuehrung „Klartext": „Alle Touren auf der Karte" im Verlauf)

    private val _historyMapRequest = MutableStateFlow(false)

    /**
     * Bitte, den Verlauf als Karte zu zeigen — alle Spuren auf einmal plus die
     * entdeckten Kacheln. Die Karte wohnt im Karten-Tab; der Verlauf schickt
     * die Bitte und wechselt dorthin, ✕ fuehrt zurueck.
     */
    val historyMapRequest: StateFlow<Boolean> = _historyMapRequest.asStateFlow()

    fun requestHistoryMap() {
        _historyMapRequest.value = true
        requestTab(AppTab.MAP)
    }

    fun consumeHistoryMapRequest() {
        _historyMapRequest.value = false
    }

    /** Vereinfachte Spuren je Tour, gemerkt mit ihrem Stand ([RideSummary.updatedAt]). */
    private val historyTrackCache = HashMap<String, Pair<Long, List<TrackPoint>>>()

    /**
     * Alle gefahrenen Spuren, je Tour auf hoechstens [HISTORY_TRACK_MAX_POINTS]
     * Punkte ausgeduennt (jeder n-te Punkt, Start und Ziel bleiben) — genug
     * fuer die Uebersicht, klein genug fuer eine einzige GeoJSON-Quelle mit
     * hunderten Touren. Geplante Routen zaehlen nicht, nur Gefahrenes; ebenso
     * wenig Indoor-Fahrten (`docs/indoor.md` 10.2) — ihre Spur ist virtuell. Beim
     * ersten Aufruf wird jede Tour einmal von der Platte gelesen, danach
     * kommen unveraenderte Touren aus dem Speicher.
     */
    suspend fun historyTracks(): List<List<TrackPoint>> = withContext(io) {
        val summaries = allSummaries.filterNot { it.planned || it.indoor || it.id in pendingDeletionIds }
        historyTrackCache.keys.retainAll(summaries.map { it.id }.toSet())
        summaries.mapNotNull { summary ->
            val cached = historyTrackCache[summary.id]
            if (cached != null && cached.first == summary.updatedAt) return@mapNotNull cached.second
            val points = runCatching { rideStorage.loadRide(summary.id)?.points }.getOrNull()
                ?: return@mapNotNull null
            val thinned = thinTrack(points, HISTORY_TRACK_MAX_POINTS)
            historyTrackCache[summary.id] = summary.updatedAt to thinned
            thinned
        }
    }

    // ---------------------------------------------- Kacheln fuer die Routenwahl
    // (Fuehrung „Klartext": „Neue Gegenden bevorzugen" im Blatt „Runde ab hier")

    /**
     * Die entdeckten Kacheln fuer die Rundkurs-Suche — auch dann, wenn der
     * Kachel-Layer auf der Karte aus ist. Ist der Bestand noch nicht
     * gerechnet, wird er es jetzt (der Cache in [explorerTilesStore] macht
     * das ab dem zweiten Mal billig).
     *
     * Der Aufrufer ist meist der Routen-Controller auf `Dispatchers.IO`;
     * [refreshExplorerTiles] liest aber [allSummaries], das dem Main-Thread
     * gehoert. Deshalb wechselt der Aufruf dafuer auf Main (vom Main-Thread
     * aus ohne Umweg), die eigentliche Rechnung laeuft dort wie immer auf [io].
     * Touren in der Gnadenfrist einer Loeschung zaehlen hier noch mit — der
     * Kachelbestand ist derselbe wie der des Layers.
     */
    suspend fun exploredTilesForPlanning(): Set<ExplorerTile> {
        if (_explorerTiles.value.isEmpty()) {
            withContext(Dispatchers.Main.immediate) { refreshExplorerTiles() }
        }
        return _explorerTiles.value
    }

    // ------------------------------------------------ Wege fuer die Routenwahl
    // („Neue Wege" im Blatt „Runde ab hier", `core/…/RiddenWays.kt`)

    /**
     * Der Routen-Controller ist ein Singleton und merkt sich fuer „Andere
     * Vorschläge" Methodenreferenzen auf dieses ViewModel — samt
     * [riddenWaysSnapshot] (bei grossem Bestand rund 5 MB). Mit dem Ende des
     * ViewModels laesst er sie los.
     */
    override fun onCleared() {
        de.trailscape.app.ui.map.RouteGenerationController.releasePlanningSources()
        super.onCleared()
    }

    /** Serialisiert [riddenWaysForPlanning] — „Andere Vorschläge" kurz nacheinander rechnet nicht doppelt. */
    private val riddenWaysMutex = Mutex()

    /**
     * Zuletzt gerechneter Wege-Index samt Fingerabdruecken. Bleibt am
     * ViewModel haengen (bei 10 000 km Bestand knapp 5 MB), damit jede
     * weitere Suche nur noch vergleicht oder neue Touren dazumischt.
     * Gefuellt wird er erst, wenn jemand „Neue Wege" waehlt.
     */
    @Volatile
    private var riddenWaysSnapshot: RiddenWaysSnapshot? = null

    /**
     * Der Index der gefahrenen Wege fuer die Rundkurs-Suche
     * (`:core`/[de.trailscape.core.updateRiddenWays]): beim ersten Mal aus
     * dem Cache aufgebaut (Touren ohne Eintrag werden einmal geladen), danach
     * inkrementell. `null` bei einem Fehler — die Suche laeuft dann ohne
     * „Neue Wege" weiter, statt zu scheitern (und sagt das in ihren Hinweisen).
     *
     * ## Welche Touren
     * Die sichtbare Liste [rides], nicht [allSummaries]: Eine Tour in der
     * Gnadenfrist einer Loeschung ([pendingDeletionIds]) ist fuer die
     * Nutzerin schon weg und soll ihre Wege nicht mehr als „bekannt" melden.
     * Wird die Loeschung rueckgaengig gemacht, rechnet der naechste Aufruf
     * nur diese eine Tour nach.
     *
     * ## Thread
     * Der Aufrufer ist der [de.trailscape.app.ui.map.RouteGenerationController]
     * auf `Dispatchers.IO`, nicht der Main-Thread. Deshalb wird nicht
     * [allSummaries] (gehoert dem Main-Thread, siehe [publishRides]) gelesen,
     * sondern der `StateFlow` [_rides], der von jedem Thread aus sicher ist.
     *
     * ## Abbruch
     * [isCancelled] wird vor jeder Tour gefragt (der Controller reicht sein
     * Abbruch-Flag hinein). Ein Abbruch wirft eine `CancellationException`
     * weiter; der bisherige [riddenWaysSnapshot] bleibt, und der Store gibt
     * seine Eintraege frei, ohne abzuraeumen — ein halber Index landet nirgends.
     */
    suspend fun riddenWaysForPlanning(isCancelled: () -> Boolean = { false }): RiddenWaysIndex? {
        val summaries = _rides.value
        return riddenWaysMutex.withLock {
            withContext(io) {
                try {
                    de.trailscape.core.updateRiddenWays(
                        previous = riddenWaysSnapshot,
                        summaries = summaries,
                        store = riddenWaysStore,
                        loadRide = { rideStorage.loadRide(it) },
                        isCancelled = isCancelled,
                    ).also { riddenWaysSnapshot = it }.index
                } catch (e: CancellationException) {
                    // Nichts abraeumen, aber die Eintraege nicht am Singleton
                    // haengen lassen (die schon gerechneten sind je Tour
                    // vollstaendig und duerfen in die Datei).
                    runCatching { riddenWaysStore.flush() }
                    throw e
                } catch (e: Exception) {
                    // Auch nach einem Fehler nichts im Store festhalten.
                    runCatching { riddenWaysStore.flush() }
                    null
                }
            }
        }
    }

    /**
     * Wie viele Kacheln die Tour [rideId] zum ersten Mal befahren hat — fuer
     * „Was die Tour gebracht hat" in der Detailansicht
     * (`:core`/[explorerTilesNewInRide]).
     *
     * Nachgeschlagen wird immer, auch bei ausgeschaltetem Kachel-Layer: der
     * Blick in den Cache ist billig und liefert `null`, wenn er unvollstaendig
     * oder veraltet ist.
     *
     * ## Wann nachgerechnet wird
     * Bei eingeschaltetem Layer ohne Bestand: voll ([refreshExplorerTiles]).
     * Bei ausgeschaltetem Layer nur, wenn der Cache hoechstens
     * [EXPLORER_TILES_CHEAP_REFRESH_MAX] Luecken hat
     * ([explorerTilesCacheGaps]) — typisch direkt nach einer Aufzeichnung,
     * wenn allein die neue Tour fehlt, oder bei der allerersten Tour.
     * `collectExplorerTiles` laedt dann nur diese paar Touren. Sonst bliebe
     * die Zeile „N neue Kacheln" gerade nach der Fahrt leer, obwohl sie dort
     * am meisten sagt. Einen nie gecachten Bestand rechnet diese Ansicht
     * dagegen nicht durch — wer den Layer nie einschaltet, bezahlt dafuer
     * nichts.
     */
    suspend fun explorerTilesGainedBy(rideId: String): Int? {
        if (_explorerTilesEnabled.value && _explorerTiles.value.isEmpty()) refreshExplorerTiles()
        // Wie in [refreshExplorerTiles] vor dem Dispatcher-Wechsel gelesen.
        val summaries = allSummaries
        val lookup = suspend {
            withContext(io) {
                runCatching { explorerTilesNewInRide(rideId, summaries, explorerTilesStore) }.getOrNull()
            }
        }
        lookup()?.let { return it }
        val gaps = withContext(io) {
            runCatching { explorerTilesCacheGaps(summaries, explorerTilesStore) }.getOrNull()
        } ?: return null
        if (gaps == 0 || gaps > EXPLORER_TILES_CHEAP_REFRESH_MAX) return null
        refreshExplorerTiles()
        return lookup()
    }

    // ------------------------------------------------- Rundenvergleich
    // („Diese Runde bist du 5× gefahren — heute die 2. schnellste Zeit")

    /**
     * Serialisiert die Laeufe von [routeComparisonFor] — es scannt immer
     * hoechstens einer den Bestand. Zwei Detailansichten kurz nacheinander
     * (Tippen auf eine fruehere Fahrt in der Rundenkarte) laden so keine Tour
     * doppelt: Der zweite Lauf findet den Cache vom ersten schon gefuellt.
     */
    private val routeComparisonMutex = Mutex()

    /**
     * Vergleich der Tour [rideId] mit allen anderen gefahrenen Touren auf
     * derselben Strecke (`:core`/[compareOnRoute]) — fuer die Karte
     * „Diese Runde" in der Detailansicht. `null`, wenn die Tour keine
     * Wiederholung hat (oder zu kurz, geplant, ohne Zeit ist) und bei jedem
     * Fehler: Ein kaputter Cache darf die Detailansicht nie stoeren.
     *
     * ## Kosten
     * Die Signaturen kommen aus dem persistenten Cache
     * ([routeSignatureStore], `route-cache/route-signatures.json`);
     * `collectRouteSignatures` laedt nur Touren, deren Eintrag fehlt oder
     * veraltet ist. **Der allererste Aufruf auf einem grossen Bestand laedt
     * daher jede gefahrene Tour einmal von der Platte** (nacheinander, nie
     * alle zugleich im Speicher) — bewusst in Kauf genommen; danach genuegt
     * die Datei, und nach einer neuen Aufzeichnung fehlt nur diese eine Tour.
     *
     * ## Nebenlaeufigkeit
     * Die Zusammenfassungen werden wie in [refreshExplorerTiles] vor dem
     * Dispatcher-Wechsel gelesen ([allSummaries] gehoert dem Main-Thread).
     * Der Lauf selbst steht unter [routeComparisonMutex] auf [io]; der Store
     * ist zusaetzlich `@Synchronized`. Wird die Ansicht verlassen, laeuft ein
     * begonnener Scan im Hintergrund zu Ende — sein Ergebnis landet im Cache,
     * nicht verloren.
     *
     * ## Speicher
     * Weder der Store noch dieser Aufruf halten die Signaturen dauerhaft:
     * `flush` gibt die Eintraege des Stores frei (und schreibt nur, wenn sich
     * etwas geaendert hat), und die Map der Signaturen ist eine lokale Variable
     * — zurueck geht nur der [RouteComparison], der keine Zellen enthaelt. Das
     * `flush` steht im `finally`, damit auch ein fehlgeschlagener Lauf nichts
     * festhaelt.
     *
     * ## Aufraeumen
     * Wie beim Kachel-Cache (`collectExplorerTiles` raeumt am Ende jedes
     * Laufs per `retainAll` ab) wirft jeder Lauf die Eintraege geloeschter und
     * geplanter Touren weg und schreibt den Stand fest. Gefiltert wird gegen
     * [allSummaries], nicht gegen die sichtbare Liste: Eine schwebende,
     * noch rueckgaengig machbare Loeschung behaelt ihren Eintrag. Verglichen
     * wird dagegen nur mit der sichtbaren Liste ([rides]) — eine gerade
     * geloeschte Tour taucht in der Karte nicht mehr auf.
     */
    suspend fun routeComparisonFor(rideId: String): RouteComparison? {
        // Wie in [refreshExplorerTiles] vor dem Dispatcher-Wechsel gelesen.
        val summaries = allSummaries
        val visible = _rides.value
        return routeComparisonMutex.withLock {
            withContext(io) {
                try {
                    val signatures = collectRouteSignatures(
                        rides = summaries,
                        store = routeSignatureStore,
                        loadRide = { rideStorage.loadRide(it) },
                    )
                    // Wie `collectRouteSignatures`: nur draussen gefahrene
                    // Touren — Planungen und Indoor-Fahrten behalten keinen Eintrag.
                    routeSignatureStore.retainAll(outdoorRides(summaries).mapTo(HashSet()) { it.id })
                    compareOnRoute(rideId, visible, signatures)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                } finally {
                    routeSignatureStore.flush()
                }
            }
        }
    }

    /**
     * Fuer die Erfolge („Rundenkenner", `docs/erfolge.md`): wie oft die am
     * haeufigsten gefahrene Runde gefahren wurde — aus denselben Signaturen
     * und demselben Cache wie [routeComparisonFor]. `null` bei einem Fehler.
     */
    suspend fun achievementRounds(): de.trailscape.core.RoundAchievementFacts? {
        val summaries = allSummaries
        return routeComparisonMutex.withLock {
            withContext(io) {
                try {
                    val signatures = collectRouteSignatures(
                        rides = summaries,
                        store = routeSignatureStore,
                        loadRide = { rideStorage.loadRide(it) },
                    )
                    de.trailscape.core.roundAchievementFacts(summaries, signatures) {
                        localOfEpochMs(it).toLocalDate()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                } finally {
                    routeSignatureStore.flush()
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Hausrunden (gewohnte Strecken Indoor & Outdoor)
    // -------------------------------------------------------------------------

    private val favoriteRoutesStore = FavoriteRoutesStore(keyValueStore)
    private val planOverridesStore = PlanOverridesStore(keyValueStore)

    /** Flexible Tagesverschiebungen/-tausche fuer den aktuellen Trainingsplan. */
    val planOverrides: StateFlow<List<de.trailscape.core.PlanDayOverride>> = planOverridesStore.overrides

    /** Verschiebt bzw. tauscht einen Tag des Plans; vom oder auf den Tag des Zielevents geht das nicht. */
    fun movePlanSessionDay(weekIndex: Int, fromDay: String, toDay: String) {
        val eventDays = plan.value?.weeks?.firstOrNull { it.index == weekIndex }?.eventDays().orEmpty()
        if (fromDay in eventDays || toDay in eventDays) return
        planOverridesStore.moveDay(weekIndex = weekIndex, fromDay = fromDay, toDay = toDay)
        // Betrifft es heute, stimmt der fuer die Uhr gemerkte Vorschlag nicht
        // mehr; „Heute" schreibt beim naechsten Anzeigen einen neuen. Widget
        // und Uhr holen den Stand beim Verlassen der App (TrailscapeApplication).
        val today = de.trailscape.core.PLAN_WEEK_DAYS[java.time.LocalDate.now().dayOfWeek.value - 1]
        if (fromDay == today || toDay == today) {
            runCatching { de.trailscape.core.writeShownHeute(keyValueStore, null) }
        }
    }

    fun clearPlanOverrides() {
        planOverridesStore.clear()
    }

    /** Angeheftete Touren/Planungen („Hausrunden“). */
    val favoriteRouteIds: StateFlow<Set<String>> = favoriteRoutesStore.pinnedIds

    private val _familiarRoutes = MutableStateFlow<List<FamiliarRouteGroup>>(emptyList())

    /** Gruppierte Hausrunden (wiederholt gefahren oder angeheftet). */
    val familiarRoutes: StateFlow<List<FamiliarRouteGroup>> = _familiarRoutes.asStateFlow()

    private val extraRouteSignatures = HashMap<String, Pair<Pair<Long, Int>, RouteSignature?>>()

    fun toggleFavoriteRoute(rideId: String): Boolean {
        val pinned = favoriteRoutesStore.toggle(rideId)
        refreshFamiliarRoutes()
        return pinned
    }

    fun refreshFamiliarRoutes() {
        val summaries = allSummaries
        val visible = _rides.value
        val pinned = favoriteRoutesStore.pinnedIds.value
        viewModelScope.launch {
            val groups = routeComparisonMutex.withLock {
                withContext(io) {
                    try {
                        val combined = LinkedHashMap<String, RouteSignature>()
                        combined += collectRouteSignatures(
                            rides = summaries,
                            store = routeSignatureStore,
                            loadRide = { rideStorage.loadRide(it) },
                        )
                        val extraTargets = summaries.filter {
                            (it.indoor && !it.planned) || (it.id in pinned && it.id !in combined)
                        }
                        for (info in extraTargets) {
                            val fp = info.updatedAt to info.pointCount
                            val cached = extraRouteSignatures[info.id]
                            val sig = if (cached != null && cached.first == fp) {
                                cached.second
                            } else {
                                val loaded = rideStorage.loadRide(info.id)
                                val computed = loaded?.let { routeSignature(it.points) }
                                extraRouteSignatures[info.id] = fp to computed
                                computed
                            }
                            if (sig != null) combined[info.id] = sig
                        }
                        groupFamiliarRoutes(visible, combined, pinnedIds = pinned)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    } finally {
                        routeSignatureStore.flush()
                    }
                }
            }
            _familiarRoutes.value = groups
        }
    }

    // -------------------------------------------------------------------------
    // Suchverlauf der Ortssuche (Karten-Tab)
    // -------------------------------------------------------------------------

    private val _placeSearchHistory = MutableStateFlow<List<PlaceSearchHistoryEntry>>(emptyList())

    /**
     * Die zuletzt ausgewaehlten Orte der Kartensuche, neuester zuerst — hoechstens
     * [PLACE_SEARCH_HISTORY_LIMIT]. Zeigt sie an: `de.trailscape.app.ui.map.SearchSheet`
     * unter „Zuletzt gesucht", solange das Suchfeld leer ist.
     *
     * Dasselbe Muster wie [mapStyle] direkt darueber: ein einzelner
     * [KeyValueStore]-Schluessel, hier aber fuer eine kleine Liste statt eines
     * einzelnen Werts. Ein eigener Eintrag pro Ort waere fuer fuenf Zeilen
     * unnoetiger Aufwand — die Liste liegt deshalb wie schon der Wegpunktname
     * in `PlanningStateSavers.kt` als ein einziger, mit Steuerzeichen
     * zusammengesetzter String im Speicher (siehe [encodePlaceSearchHistory]).
     */
    val placeSearchHistory: StateFlow<List<PlaceSearchHistoryEntry>> =
        _placeSearchHistory.asStateFlow()

    /**
     * Merkt sich [entry] als zuletzt gewaehlten Ort — vorne angefuegt, ein
     * schon vorhandener Eintrag *desselben* Orts (Koordinaten) ruckt dabei nur
     * nach vorn statt sich zu verdoppeln.
     */
    fun recordPlaceSearchHistory(entry: PlaceSearchHistoryEntry) {
        val updated = (listOf(entry) + _placeSearchHistory.value.filterNot { it.sameLocationAs(entry) })
            .take(PLACE_SEARCH_HISTORY_LIMIT)
        _placeSearchHistory.value = updated
        viewModelScope.launch {
            withContext(io) {
                runCatching {
                    keyValueStore.setString(
                        PLACE_SEARCH_HISTORY_STORAGE_KEY,
                        encodePlaceSearchHistory(updated),
                    )
                }
            }
        }
    }

    private fun readPlaceSearchHistory(): List<PlaceSearchHistoryEntry> = runCatching {
        decodePlaceSearchHistory(keyValueStore.getString(PLACE_SEARCH_HISTORY_STORAGE_KEY))
    }.getOrDefault(emptyList())

    // -------------------------------------------------------------------------
    // Offline-Routingdaten (Kacheln)
    // -------------------------------------------------------------------------

    private val _segmentUnmeteredOnly = MutableStateFlow(true)

    /**
     * „Kacheln nur über WLAN laden?" — die eine Einstellung der
     * Kachelverwaltung (siehe
     * [de.trailscape.app.routing.SegmentSettings]). Vorgabe ist die schonende
     * Antwort `true`.
     */
    val segmentUnmeteredOnly: StateFlow<Boolean> = _segmentUnmeteredOnly.asStateFlow()

    /** Setzt die WLAN-Einstellung und merkt sie sich. */
    fun setSegmentUnmeteredOnly(value: Boolean) {
        _segmentUnmeteredOnly.value = value
        viewModelScope.launch {
            withContext(io) { runCatching { segmentSettings.unmeteredOnly = value } }
        }
    }

    private val _segmentOffer = MutableStateFlow<SegmentOffer?>(null)

    /**
     * Das offene Download-Angebot fuer Kacheln, die einer geplanten Route
     * fehlen — `null`, wenn gerade keins ansteht.
     *
     * ## Warum das ein Angebot ist und keine Fehlermeldung
     * Die Planung laeuft in diesem Fall ueber den Server ganz normal weiter
     * (siehe `de.trailscape.core.routeOfflineFirst`). Der Nutzer hat also
     * kein Problem, das er loesen muesste — er hat die **Gelegenheit**, das
     * naechste Mal schneller und ohne Netz zu routen. Deshalb ein Dialog mit
     * Namen und Groesse und nicht die rote Zeile der Planung, und deshalb
     * blockiert er nichts.
     */
    val segmentOffer: StateFlow<SegmentOffer?> = _segmentOffer.asStateFlow()

    /**
     * Kachelmengen, fuer die in dieser Sitzung schon einmal gefragt wurde.
     *
     * Ohne das Gedaechtnis kaeme der Dialog bei **jedem** gesetzten Wegpunkt
     * wieder — die Planung rechnet nach jeder Aenderung neu. Wer einmal „Nicht
     * jetzt" gesagt hat, wird fuer dieselbe Gegend nicht noch einmal gefragt;
     * beim naechsten App-Start schon, denn dann kann die Antwort anders
     * ausfallen (anderes Netz, anderer Plan).
     */
    private val askedSegmentOffers = mutableSetOf<Set<String>>()

    /**
     * Bietet die fehlenden Kacheln [fileNames] zum Laden an — mit Namen und
     * echter Groesse (`HEAD`, siehe
     * [de.trailscape.app.routing.describeSegmentOffer]).
     *
     * Still, wenn die Liste leer ist, dieselbe Gegend schon abgelehnt wurde,
     * gerade ein anderes Angebot offen steht oder der Server keine Groesse
     * liefert: Ein Angebot ohne Preisschild waere schlechter als keins.
     */
    fun offerMissingSegments(fileNames: List<String>) {
        if (fileNames.isEmpty()) return
        val key = fileNames.toSet()
        if (key in askedSegmentOffers || _segmentOffer.value != null) return
        askedSegmentOffers.add(key)
        viewModelScope.launch {
            _segmentOffer.value = runCatching { describeSegmentOffer(fileNames) }.getOrNull()
        }
    }

    /** Schliesst das Angebot, ohne zu laden. */
    fun dismissSegmentOffer() {
        _segmentOffer.value = null
    }

    /**
     * Nimmt das offene Angebot an und reiht die Kacheln in den
     * Hintergrund-Download ein.
     *
     * [context] kommt von der Aufrufstelle, weil der Rest dieses ViewModels
     * ohne Android-Context auskommt und das so bleiben soll — nur WorkManager
     * braucht einen.
     */
    fun acceptSegmentOffer(context: Context) {
        val offer = _segmentOffer.value ?: return
        _segmentOffer.value = null
        downloadSegments(context, offer.fileNames)
    }

    /**
     * Reiht Kacheln in den Hintergrund-Download ein — der eine Weg dorthin,
     * egal ob er vom Angebot der Planung oder aus der Verwaltung im Mehr-Tab
     * kommt. Nur so gilt die WLAN-Einstellung ueberall gleich und die
     * Rueckmeldung lautet ueberall gleich.
     */
    fun downloadSegments(context: Context, fileNames: List<String>) {
        if (fileNames.isEmpty()) return
        viewModelScope.launch {
            val started = withContext(io) {
                SegmentDownloads.enqueue(
                    context = context,
                    fileNames = fileNames,
                    unmeteredOnly = _segmentUnmeteredOnly.value,
                )
            }
            showMessage(
                UiText.Res(
                    when {
                        // Kein Entwicklerdeutsch („nicht eingereiht") und kein
                        // Rueckschluss, den nur wir ziehen koennen: WorkManager
                        // lehnt praktisch nur bei fehlendem Speicher oder
                        // eingeschraeteter App ab — beides loest ein neuer
                        // Versuch nach dem Nachsehen.
                        !started -> R.string.map_segments_download_start_error
                        _segmentUnmeteredOnly.value -> R.string.map_segments_download_wifi_status
                        else -> R.string.map_segments_download_status
                    },
                ),
            )
        }
    }

    // -------------------------------------------------------------------------
    // Eigener Routing-Server (nur Routenberechnung)
    // -------------------------------------------------------------------------

    private val _routingServerUrl = MutableStateFlow("")

    /**
     * Basis-URL eines selbst betriebenen BRouter-Servers fuer die
     * ROUTENBERECHNUNG — leer heisst „öffentlicher brouter.de" (siehe
     * [RoutingServerSettings]).
     *
     * ## Warum das die Segment-Downloads (Kacheln) NICHT betrifft
     * [downloadSegments] laedt weiterhin ausschliesslich von brouter.de: Dort
     * liegen die offiziellen `*.rd5`-Kacheln, ein selbst betriebener
     * Routing-Server bietet sie in aller Regel gar nicht an. Diese
     * Einstellung entscheidet nur, wohin `de.trailscape.app.routing.planRouteOfflineFirst`
     * eine Route zur Berechnung schickt, wenn lokal nicht geroutet werden
     * kann.
     */
    val routingServerUrl: StateFlow<String> = _routingServerUrl.asStateFlow()

    /**
     * Setzt die eigene Server-URL und merkt sie sich; ein leerer Text setzt
     * auf die Vorgabe (öffentlicher brouter.de) zurueck. Trailing-Slash wird
     * NICHT hier entfernt, sondern erst beim Aufbau der Anfrage in `:core`
     * (siehe `de.trailscape.core.fetchRoute`) — so bleibt exakt der Text
     * sichtbar, den die Nutzerin eingegeben hat.
     */
    fun setRoutingServerUrl(value: String) {
        _routingServerUrl.value = value.trim()
        viewModelScope.launch {
            withContext(io) { runCatching { routingServerSettings.url = value } }
        }
    }

    // -------------------------------------------------------------------------
    // Selfhost-Sync
    // -------------------------------------------------------------------------

    private val _syncConfig = MutableStateFlow<SyncConfig?>(null)

    /** Zugangsdaten des eigenen Sync-Servers, oder `null`. */
    val syncConfig: StateFlow<SyncConfig?> = _syncConfig.asStateFlow()

    /** Speichert die Sync-Zugangsdaten; `null` entfernt sie. */
    fun setSyncConfig(config: SyncConfig?) {
        _syncConfig.value = config
        viewModelScope.launch {
            // Voll qualifiziert: der gleichnamige `:core`-Aufruf soll hier
            // nicht mit dieser Methode verwechselt werden koennen.
            withContext(io) {
                runCatching { de.trailscape.core.setSyncConfig(keyValueStore, config) }
            }
        }
    }

    /**
     * Gleicht die Touren mit dem konfigurierten Server ab und laedt die Liste
     * danach neu. Wirft, wenn kein Server konfiguriert ist oder der Abgleich
     * fehlschlaegt — die Meldung ist fuer die UI geeignet.
     */
    suspend fun syncNow(): SyncResult {
        val result = withContext(io) {
            syncRides(
                // Fuer die Sync-Entscheidung reichen die Zusammenfassungen;
                // volle Touren laedt der Sync nur je Push ueber loadLocal.
                listLocal = { rideStorage.listSummaries().summaries.map { it.toLocalRideSummary() } },
                loadLocal = { rideStorage.loadRide(it) },
                // Bewusst OHNE touchedNow(): gepullte Touren behalten den
                // updatedAt des Servers (siehe [touchedNow]).
                saveLocal = { rideStorage.saveRide(it) },
                client = httpClient,
                store = keyValueStore,
                deleteLocal = { rideStorage.deleteRide(it) },
                listTombstones = { tombstoneStore.list() },
                updateTombstones = tombstoneStore::update,
                texts = AppServices.coreTexts(),
            )
        }
        reloadRides()
        // Still: Gepullte Touren sind meist alte Bekannte anderer Geraete —
        // ein Bestzeit-Jubel Tage nach der Fahrt waere nur Laerm. Fuer die
        // Entdeckt-Kacheln gilt dasselbe: nachziehen, nicht feiern.
        refreshSegments()
        refreshExplorerTilesIfEnabled()
        return result
    }

    // -------------------------------------------------------------------------
    // Update-Hinweis
    // -------------------------------------------------------------------------

    private val _updateAvailable = MutableStateFlow<String?>(null)

    /**
     * Der `versionName` einer verfuegbaren neueren Version (z. B. `"2.0.123"`),
     * sonst `null`.
     *
     * Der Mehr-Tab zeigt daraufhin eine schliessbare Hinweis-Karte. Wurde die
     * Karte fuer genau diese Version schon weggewischt, bleibt der Wert
     * `null` — siehe [de.trailscape.app.update.UpdateChecker.dismiss].
     */
    val updateAvailable: StateFlow<String?> = _updateAvailable.asStateFlow()

    /**
     * Blendet die Update-Karte aus und merkt sich das fuer diese Version.
     * Eine spaetere, hoehere Version meldet sich wieder.
     */
    fun dismissUpdateNotice() {
        val versionName = _updateAvailable.value ?: return
        _updateAvailable.value = null
        viewModelScope.launch {
            withContext(io) { updateChecker.dismiss(versionName) }
        }
    }

    /**
     * Manuelle Pruefung („Mehr → Über → Nach Updates suchen"). Liefert das
     * Ergebnis fuer die Anzeige zurueck und aktualisiert nebenbei
     * [updateAvailable].
     *
     * Ein [UpdateCheckResult.Failed] laesst einen bereits bekannten Hinweis
     * stehen: Dass GitHub gerade nicht erreichbar ist, sagt nichts darueber
     * aus, ob das Update noch existiert.
     */
    suspend fun checkForUpdateNow(): UpdateCheckResult {
        val result = withContext(io) { updateChecker.checkNow() }
        when (result) {
            is UpdateCheckResult.Available -> _updateAvailable.value = result.versionName
            UpdateCheckResult.UpToDate -> _updateAvailable.value = null
            else -> Unit
        }
        return result
    }

    /**
     * Der stille Update-Check beim App-Start: gedrosselt auf hoechstens einen
     * Netzzugriff pro Tag, komplett auf [io], Fehler ohne jede Meldung —
     * offline zu sein ist bei einer Fahrrad-App der Normalfall.
     */
    private fun checkForUpdateInBackground() {
        viewModelScope.launch {
            val startup = withContext(io) {
                runCatching { updateChecker.startupCheck() }.getOrNull()
            } ?: return@launch
            startup.noticeVersion?.let { _updateAvailable.value = it }
            startup.announceVersion?.let {
                showMessage(UiText.Res(R.string.more_update_available_status, listOf(it)))
            }
        }
    }

    // -------------------------------------------------------------------------
    // Start
    // -------------------------------------------------------------------------

    init {
        // Fertig gespeicherte Touren quittiert das ViewModel, nicht ein
        // einzelner Screen: Gestoppt wird auch ueber die Notification-Aktion,
        // und die Wiederherstellung eines verwaisten Journals meldet ihre Tour
        // beim App-Start. Beides muss die Tourenliste aktualisieren, egal
        // welcher Tab gerade sichtbar ist. Die Snackbar laeuft ueber
        // [messages] — den Kanal sammelt ohnehin jeder Screen ein.
        viewModelScope.launch {
            RecordingRepository.lastFinishedRideId.filterNotNull().collect { rideId ->
                reloadRides()
                select(rideId)
                RecordingRepository.clearFinishedRide()
                showMessage(UiText.Res(R.string.rides_record_saved_status))
                // Nach der Fahrt: die Entdeckt-Kacheln nachziehen und melden,
                // wie viele davon neu sind — der eigentliche Reiz des Layers
                // ist ja, dass eine Fahrt ihn veraendert. Der Vergleich
                // braucht den Stand *vor* der Neuberechnung, deshalb hier
                // synchron ([refreshExplorerTiles] wartet auf sein Ergebnis)
                // statt ueber [refreshExplorerTilesIfEnabled].
                if (_explorerTilesEnabled.value) {
                    val vorher = _explorerTiles.value
                    refreshExplorerTiles()
                    val neue = (_explorerTiles.value - vorher).size
                    if (neue > 0) {
                        showMessage(UiText.Plural(R.plurals.map_explorer_new_tiles_count, neue))
                    }
                }
                // Nach der Fahrt: Segmente einrechnen und eine etwaige
                // Bestzeit als Snackbar melden.
                refreshSegments(reportRideIds = setOf(rideId))
            }
        }

        viewModelScope.launch {
            // Alles, was von der Platte kommt, in EINEM IO-Sprung — danach
            // steht der Zustand vollstaendig, bevor der erste Sync laeuft.
            val restored = withContext(io) {
                Restored(
                    profile = readProfile(),
                    profileConfirmed = readProfileConfirmed(),
                    plan = loadPlan(trainingPlanStore),
                    mapStyle = mapStyleById(
                        runCatching { keyValueStore.getString(MAP_STYLE_STORAGE_KEY) }.getOrNull(),
                    ),
                    explorerTilesEnabled = runCatching {
                        keyValueStore.getString(EXPLORER_TILES_STORAGE_KEY) != null
                    }.getOrDefault(false),
                    syncConfig = runCatching { getSyncConfig(keyValueStore) }.getOrNull(),
                    onboardingSeen = runCatching {
                        keyValueStore.getString(ONBOARDING_STORAGE_KEY) != null
                    }.getOrDefault(true),
                    reminderSettings = reminderStore.readSettings(),
                    segmentUnmeteredOnly = runCatching { segmentSettings.unmeteredOnly }
                        .getOrDefault(true),
                    routingServerUrl = runCatching { routingServerSettings.url }.getOrDefault(""),
                    vitalsHistory = readVitalsHistory(keyValueStore),
                    shortSleeperHintShownAt = readShortSleeperHintShownAt(),
                    planFeasibilityAckKey = readPlanFeasibilityAckKey(),
                    yearGoal = readYearGoal(),
                    placeSearchHistory = readPlaceSearchHistory(),
                )
            }
            _profile.value = restored.profile
            _profileConfirmed.value = restored.profileConfirmed
            _plan.value = restored.plan
            _planFeasibilityAckKey.value = restored.planFeasibilityAckKey
            _yearGoal.value = restored.yearGoal
            _mapStyle.value = restored.mapStyle
            _explorerTilesEnabled.value = restored.explorerTilesEnabled
            _placeSearchHistory.value = restored.placeSearchHistory
            _syncConfig.value = restored.syncConfig
            _reminderSettings.value = restored.reminderSettings
            _segmentUnmeteredOnly.value = restored.segmentUnmeteredOnly
            _routingServerUrl.value = restored.routingServerUrl
            _shortSleeperHintShownAt.value = restored.shortSleeperHintShownAt
            _shortSleeperHintVisible.value = shouldShowShortSleeperHint(
                restored.shortSleeperHintShownAt,
                LocalDateTime.now(),
            )
            // Die gespeicherte Historie steht sofort zur Verfuegung — die
            // Auswertung wartet nicht auf Health Connect.
            vitalsHistory = restored.vitalsHistory
            if (!restored.vitalsHistory.isEmpty) {
                _vitals.value = restored.vitalsHistory.toSummary(
                    now = LocalDateTime.now(),
                    days = VITALS_HISTORY_WINDOW_DAYS,
                )
            }
            // Erst hier, nicht als Startwert: siehe KDoc von [onboardingVisible].
            // Bei einem Lesefehler gilt die Einfuehrung als gesehen — lieber
            // einmal zu wenig zeigen als bei jedem Start erneut.
            _onboardingVisible.value = !restored.onboardingSeen

            reloadRides()
            // Erst nach [reloadRides]: Der Kachel-Lauf arbeitet auf den
            // Zusammenfassungen, die es davor noch gar nicht gibt. Wer den
            // Layer eingeschaltet gelassen hat, findet ihn beim naechsten
            // Start sonst leer vor — ohne Nebel und ohne Zaehler, bis
            // zufaellig eine Tour endet.
            refreshExplorerTilesIfEnabled()
            autoSyncHealth()
        }

        // Feuern und vergessen, ganz am Ende: Der Update-Check haelt nichts
        // auf und braucht nichts von dem, was oben von der Platte kommt.
        checkForUpdateInBackground()
    }

    private data class Restored(
        val profile: TrainingProfile,
        val profileConfirmed: Boolean,
        val plan: TrainingPlan?,
        val mapStyle: MapStyle,
        val explorerTilesEnabled: Boolean,
        val syncConfig: SyncConfig?,
        val onboardingSeen: Boolean,
        val reminderSettings: ReminderSettings,
        val segmentUnmeteredOnly: Boolean,
        val routingServerUrl: String,
        val vitalsHistory: VitalsHistory,
        val shortSleeperHintShownAt: LocalDateTime?,
        val planFeasibilityAckKey: String?,
        val yearGoal: YearGoal?,
        val placeSearchHistory: List<PlaceSearchHistoryEntry>,
    )
}

/**
 * Schluessel, der einen Trainingsplan fuer [AppViewModel.acknowledgePlanFeasibility]
 * identifiziert: Zieldistanz, Zieldatum und Wochenzahl — und, sobald es sie
 * gibt, Zieltyp, Zielzeit und Praeferenzen (Trainingstage, Tag der langen
 * Tour, Zeitbudget). Das sind die Groessen, aus denen der Plan entsteht und die
 * [de.trailscape.core.assessPlanFeasibility] bewertet: Ein anderes Zeitbudget
 * kann denselben Plan zum Tragen oder Nichttragen bringen, und eine alte
 * Quittierung darf dann nicht mehr gelten.
 *
 * **Rueckwaertsvertraeglich:** Die Zusaetze haengen nur an, was vom
 * Auslieferungszustand abweicht. Ein Eventplan ohne Zielzeit und ohne
 * Praeferenzen behaelt genau den frueheren Schluessel
 * `distanz|datum|wochen` — eine vor dem Update gesetzte Quittierung gilt fuer
 * ihn weiter. Nur Plaene mit Zielzeit (oder neuen Praeferenzen) zeigen die
 * Karte einmal erneut, wenn sie schon quittiert war.
 *
 * Bewusst keine kryptografische Pruefsumme: Ein simpler String bleibt beim
 * Nachlesen in `SharedPreferences` verstaendlich.
 */
fun planFeasibilityIdentityKey(plan: TrainingPlan): String = buildString {
    append(plan.goal.distanceKm).append('|').append(plan.goal.date).append('|').append(plan.weeks.size)
    if (plan.goal.type != GoalType.EVENT) append("|type=").append(plan.goal.type.name)
    plan.goal.targetDurationMin?.let { append("|target=").append(it) }
    plan.preferences?.let { prefs ->
        // Sieben Tage sind keine Einschraenkung — wie in `normalizedForCompare`.
        val days = prefs.normalizedDays()?.takeIf { it.size < 7 }
        val longDay = prefs.validLongRideDay()
        val hours = prefs.validWeeklyHours()
        if (days != null || longDay != null || hours != null) {
            append("|prefs=")
            append(days?.joinToString(",") ?: "-")
            append(';').append(longDay ?: "-")
            append(';').append(hours ?: "-")
        }
    }
}

/**
 * Schluessel im [KeyValueStore], unter dem steht, dass die Erststart-Einfuehrung
 * durch ist.
 *
 * Im selben `trailscape.*`-Namensraum wie alle uebrigen Schluessel (siehe
 * `data/PrefsStores.kt`). Das `.v1` am Ende ist Absicht: Wird die Einfuehrung
 * spaeter einmal grundlegend anders, laesst sie sich durch einen neuen
 * Schluessel gezielt noch einmal zeigen, ohne den alten Wert loeschen zu
 * muessen.
 */
const val ONBOARDING_STORAGE_KEY: String = "trailscape.onboarding.v1"

/**
 * Schluessel im [KeyValueStore], unter dem steht, dass der Karten-Layer
 * „Entdeckt-Kacheln" eingeschaltet ist (siehe
 * [AppViewModel.explorerTilesEnabled]).
 *
 * Im selben `trailscape.*`-Namensraum wie alle uebrigen Schluessel (siehe
 * `data/PrefsStores.kt`). Der Wert ist immer `"1"`; „aus" wird durch das
 * Entfernen des Schluessels ausgedrueckt, damit ein fehlender Schluessel
 * eindeutig der Auslieferungszustand ist und nicht mit „schon einmal
 * abgeschaltet" verwechselt werden kann.
 */
const val EXPLORER_TILES_STORAGE_KEY: String = "trailscape.map.explorertiles.v1"

/**
 * Wartezeit, bevor eine per [AppViewModel.deleteRideWithUndo] entfernte Tour
 * endgueltig von der Platte verschwindet. `TourList` legt die Anzeigedauer
 * seiner Undo-Snackbar auf denselben Wert, damit beide synchron ablaufen.
 */
const val UNDO_DELETE_GRACE_MS: Long = 5_000L

/**
 * Schluessel im [KeyValueStore] fuer den Zeitpunkt, an dem der
 * Kurzschlaefer-Hinweis zuletzt gezeigt wurde (siehe
 * [AppViewModel.shortSleeperHintShownAt]).
 */
const val SHORT_SLEEPER_HINT_STORAGE_KEY: String = "trailscape.hint.shortsleeper.v1"

/**
 * Schluessel im [KeyValueStore] fuer den zuletzt quittierten Plan-Schluessel
 * der Karte „Plan und Ziel passen nicht zusammen" (siehe
 * [AppViewModel.planFeasibilityAckKey] und [planFeasibilityIdentityKey]).
 */
const val PLAN_FEASIBILITY_ACK_STORAGE_KEY: String = "trailscape.today.planfeasibility.ack.v1"

/** Schluessel im [KeyValueStore] fuer das Jahresziel ([AppViewModel.yearGoal], Format [YearGoal.encode]). */
const val YEAR_GOAL_STORAGE_KEY: String = "trailscape.progress.yeargoal.v1"

/**
 * Ein zuletzt gewaehlter Ort der Kartensuche (siehe [AppViewModel.placeSearchHistory]).
 *
 * Bewusst ein eigener, schlanker Typ statt `de.trailscape.app.ui.map.Place`:
 * Das ViewModel liegt im geteilten `ui`-Paket und soll nicht von einem
 * einzelnen Feature-Paket (`ui.map`) abhaengen, nur um drei Werte zu
 * persistieren. Die Umrechnung zwischen beiden ist trivial und liegt beim
 * Aufrufer (`MapScreen.kt`).
 */
data class PlaceSearchHistoryEntry(val displayName: String, val lat: Double, val lon: Double) {
    /** Ob [other] denselben Ort meint — Grundlage fuer „nach vorn ruecken statt verdoppeln". */
    fun sameLocationAs(other: PlaceSearchHistoryEntry): Boolean = lat == other.lat && lon == other.lon
}

/** Wie viele zuletzt gesuchte Orte [AppViewModel.recordPlaceSearchHistory] behaelt. */
const val PLACE_SEARCH_HISTORY_LIMIT: Int = 5

/**
 * Schluessel im [KeyValueStore] fuer den Suchverlauf der Kartensuche (siehe
 * [AppViewModel.placeSearchHistory]).
 */
const val PLACE_SEARCH_HISTORY_STORAGE_KEY: String = "trailscape.map.searchhistory.v1"

/**
 * Trennzeichen der zusammengesetzten Suchverlauf-Zeichenkette — dasselbe
 * Steuerzeichen-Muster wie bei den geretteten Wegpunktnamen
 * (`PlanningStateSavers.kt`, `WAYPOINT_NAME_SEPARATOR`/`WAYPOINT_NO_NAME_MARKER`),
 * hier aber lokal und unabhaengig definiert: Beide Stellen loesen dasselbe
 * Problem (Menschentext, der Steuerzeichen praktisch nie enthaelt, in einem
 * einzelnen `String` fuer eine [KeyValueStore]-Zeile), teilen aber keinen
 * gemeinsamen Datentyp, den ein gemeinsames Symbol rechtfertigen wuerde.
 * [Char(31)] trennt die Felder eines Eintrags (Name/lat/lon), [Char(30)]
 * trennt die Eintraege selbst.
 */
private val SEARCH_HISTORY_FIELD_SEPARATOR: Char = Char(31)
private val SEARCH_HISTORY_ENTRY_SEPARATOR: Char = Char(30)

/** Baut den Suchverlauf zu einer einzelnen, [KeyValueStore]-tauglichen Zeichenkette zusammen. */
private fun encodePlaceSearchHistory(entries: List<PlaceSearchHistoryEntry>): String =
    entries.joinToString(SEARCH_HISTORY_ENTRY_SEPARATOR.toString()) { entry ->
        listOf(entry.displayName, entry.lat.toString(), entry.lon.toString())
            .joinToString(SEARCH_HISTORY_FIELD_SEPARATOR.toString())
    }

/**
 * Das Gegenstueck zu [encodePlaceSearchHistory]. Ein defekter oder fehlender
 * Wert liefert eine leere Liste statt zu werfen — derselbe Umgang wie bei
 * jedem anderen [KeyValueStore]-Lesen in diesem ViewModel (`runCatching` beim
 * Aufrufer).
 */
private fun decodePlaceSearchHistory(raw: String?): List<PlaceSearchHistoryEntry> {
    if (raw.isNullOrEmpty()) return emptyList()
    return raw.split(SEARCH_HISTORY_ENTRY_SEPARATOR).mapNotNull { record ->
        val fields = record.split(SEARCH_HISTORY_FIELD_SEPARATOR)
        if (fields.size != 3) return@mapNotNull null
        val lat = fields[1].toDoubleOrNull() ?: return@mapNotNull null
        val lon = fields[2].toDoubleOrNull() ?: return@mapNotNull null
        PlaceSearchHistoryEntry(displayName = fields[0], lat = lat, lon = lon)
    }.take(PLACE_SEARCH_HISTORY_LIMIT)
}

/**
 * Meldung, wenn die aus Health Connect geholten Touren nicht gespeichert
 * werden konnten. `:core` bestaetigt Zeitstempel und Lang-Import-Fortschritt
 * erst nach dem Speichern (siehe `AppViewModel.runHealthImport`), der naechste
 * Sync holt dieselben Workouts also erneut.
 *
 * Eine Funktion statt Konstante: Die Meldung steht in der App-Sprache. Sie
 * dient zugleich als Erkennungsmerkmal der Ausnahme; beide Seiten loesen sie
 * in derselben Sprache auf.
 */
private fun healthSaveFailedMessage(): String =
    AppServices.localizedContext().getString(R.string.rides_health_import_save_error)

/** Hoechstzahl Punkte je Spur in der Verlaufs-Karte. */
private const val HISTORY_TRACK_MAX_POINTS = 200

/** Jeder n-te Punkt, so dass hoechstens [maxPoints] bleiben; Start und Ziel bleiben immer. */
internal fun thinTrack(points: List<TrackPoint>, maxPoints: Int): List<TrackPoint> {
    if (points.size <= maxPoints || maxPoints < 2) return points
    val step = (points.size - 1).toDouble() / (maxPoints - 1)
    return List(maxPoints) { index -> points[(index * step).toInt().coerceAtMost(points.lastIndex)] }
}
