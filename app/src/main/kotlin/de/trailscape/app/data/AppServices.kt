package de.trailscape.app.data

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import de.trailscape.app.BuildConfig
import de.trailscape.app.health.HealthConnectGateway
import de.trailscape.app.i18n.AppLocale
import de.trailscape.app.i18n.localized
import de.trailscape.app.i18n.localizedFor
import de.trailscape.app.indoor.DefaultIndoorParts
import de.trailscape.app.indoor.catalog.CatalogDownloader
import de.trailscape.app.indoor.catalog.CatalogStore
import de.trailscape.app.indoor.IndoorParts
import de.trailscape.app.indoor.geo.BitmapRasterDecoder
import de.trailscape.app.indoor.geo.OkHttpGeoFetcher
import de.trailscape.app.indoor.world.WorldLibrary
import de.trailscape.app.record.OutdoorRideCompanion
import de.trailscape.app.record.workoutCueText
import de.trailscape.app.reminder.ReminderStore
import de.trailscape.app.routing.RoutingServerSettings
import de.trailscape.app.routing.SegmentDownloadWorker
import de.trailscape.app.routing.SegmentDownloader
import de.trailscape.app.routing.SegmentInventory
import de.trailscape.app.routing.SegmentMetadataStore
import de.trailscape.app.routing.SegmentSettings
import de.trailscape.app.sensors.BleSensors
import de.trailscape.app.update.UpdateChecker
import de.trailscape.app.update.installerPackageName
import de.trailscape.app.update.isUpdateCheckAllowed
import de.trailscape.app.update.runNumberFromVersionCode
import de.trailscape.app.voice.VoiceAnnouncer
import de.trailscape.core.collectExplorerTiles
import de.trailscape.core.indoor.catalog.IndoorCatalog
import de.trailscape.core.HealthGateway
import de.trailscape.core.HealthSyncService
import de.trailscape.core.HealthSyncStore
import de.trailscape.core.HttpClient
import de.trailscape.core.KeyValueStore
import de.trailscape.core.TrainingPlanStore
import de.trailscape.core.i18n.AppLanguage
import de.trailscape.core.i18n.CoreTexts
import de.trailscape.core.i18n.coreTexts
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * Zentrale, einfache manuelle Dependency-Injection fuer `:app`.
 *
 * Kein DI-Framework (Hilt/Koin): Bei der ueberschaubaren Anzahl an
 * Abhaengigkeiten in Phase 3/4 lohnt sich der Build-Zeit- und
 * Boilerplate-Aufwand eines Frameworks nicht. Alle Properties sind `lazy`,
 * damit [init] selbst billig bleibt (nur den `Context` merken) und die
 * eigentlichen Objekte erst beim ersten Zugriff entstehen — praktisch fuer
 * Tests/Previews, die nur einen Teil brauchen.
 *
 * Muss vor jedem Zugriff auf eine der Properties per [init] mit einem
 * `Application`-Context versorgt sein; siehe [de.trailscape.app.TrailscapeApplication].
 *
 * Verwendung durch ViewModels (Phase 4): `AppServices.rideStorage`,
 * `AppServices.httpClient`, `AppServices.keyValueStore`,
 * `AppServices.healthSyncStore`, `AppServices.trainingPlanStore`,
 * `AppServices.healthGateway`, `AppServices.healthSyncService`,
 * `AppServices.updateChecker`, `AppServices.reminderStore`,
 * `AppServices.explorerTilesCacheStore`, `AppServices.routeSignatureCacheStore`,
 * `AppServices.outdoorRideCompanion`, `AppServices.appScope`,
 * `AppServices.segmentInventory`,
 * `AppServices.segmentDownloader`, `AppServices.segmentSettings`,
 * `AppServices.routingServerSettings`, `AppServices.weatherHttpClient`,
 * `AppServices.indoorParts`, `AppServices.indoorWorldLibrary`.
 */
object AppServices {
    private lateinit var appContext: Context

    /**
     * Muss genau einmal beim App-Start aufgerufen werden (siehe
     * [de.trailscape.app.TrailscapeApplication.onCreate]). Wiederholte
     * Aufrufe (z. B. in Tests) sind unschaedlich, solange derselbe
     * Application-Context hereingereicht wird.
     */
    fun init(context: Context) {
        appContext = context.applicationContext
    }

    // -----------------------------------------------------------------------
    // Sprache
    // -----------------------------------------------------------------------

    private val languageState: MutableStateFlow<AppLanguage> by lazy {
        MutableStateFlow(AppLocale.current(appContext))
    }

    /**
     * Die Sprache der App. Startwert aus [AppLocale.current]; danach setzt
     * `TrailscapeApp()` sie aus der Konfiguration der Activity (siehe
     * [setAppLanguage]). Jeder Flow, der `:core`-Texte erzeugt, kombiniert
     * diesen Wert — sonst blieben nach einem Sprachwechsel alte Saetze stehen.
     */
    val appLanguage: StateFlow<AppLanguage> get() = languageState

    /** Setzt die Sprache (von `TrailscapeApp()` und [AppLocale.refresh]). */
    fun setAppLanguage(language: AppLanguage) {
        languageState.value = language
    }

    /** Die `:core`-Texte in der aktuellen Sprache. */
    fun coreTexts(): CoreTexts = coreTexts(appLanguage.value)

    /**
     * Ein Kontext, dessen Ressourcen in der aktuellen App-Sprache antworten —
     * fuer Meldungen, die ausserhalb einer Komposition entstehen
     * (`AppViewModel.showMessage`).
     */
    fun localizedContext(): Context = appContext.localizedFor(appLanguage.value)

    /**
     * Lang laufender Scope fuer App-weite Hintergrundarbeit (Health-Sync,
     * periodische Aufraeumarbeiten), NICHT fuer UI-gebundene Arbeit — dafuer
     * ist `viewModelScope` in den kommenden ViewModels zustaendig.
     * `SupervisorJob`, damit ein fehlgeschlagenes Kind (z. B. ein
     * abgebrochener Sync) nicht die Geschwister-Coroutinen mitreisst.
     */
    val appScope: CoroutineScope by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    /** Siehe [RideStorage]-Klassendoc: Tour-Dateien unter `<filesDir>/rides`. */
    val rideStorage: RideStorage by lazy {
        RideStorage(File(appContext.filesDir, "rides"))
    }

    /**
     * Loesch-Merkzettel des Selfhost-Syncs (siehe [TombstoneStore]) — liegt
     * im selben Verzeichnis wie die Tour-Dateien (`<filesDir>/rides`).
     */
    val tombstoneStore: TombstoneStore by lazy {
        TombstoneStore(File(appContext.filesDir, "rides"))
    }

    /**
     * Persistenter Tourlast-Cache der Trainingsauswertung (siehe
     * [RideLoadCacheStore]) — `<filesDir>/rides/last-cache.json`, im selben
     * Verzeichnis wie die Tour-Dateien.
     */
    val rideLoadCacheStore: RideLoadCacheStore by lazy {
        RideLoadCacheStore(File(appContext.filesDir, "rides"))
    }

    /**
     * Persistenter Kachel-Cache der Entdeckt-Kacheln (siehe
     * [ExplorerTilesCacheStore]) — `<filesDir>/rides/explorer-tiles.json`, im
     * selben Verzeichnis wie die Tour-Dateien.
     */
    val explorerTilesCacheStore: ExplorerTilesCacheStore by lazy {
        ExplorerTilesCacheStore(File(appContext.filesDir, "rides"))
    }

    /**
     * Gefuehrtes Workout und Outdoor-Spiel der laufenden Aufzeichnung (siehe
     * [OutdoorRideCompanion]) — hier am Prozess, weil beides Activity,
     * ViewModel und Dienst-Neustarts ueberdauern muss.
     */
    val outdoorRideCompanion: OutdoorRideCompanion by lazy {
        OutdoorRideCompanion(
            scope = appScope,
            loadExploredTiles = { rideId ->
                collectExplorerTiles(
                    summaries = rideStorage.listSummaries().summaries.filterNot { it.id == rideId },
                    store = explorerTilesCacheStore,
                    loadRide = { rideStorage.loadRide(it) },
                )
            },
            // Ueber den Announcer des Aufzeichnungsdienstes: keine zweite
            // Engine, und er prueft den Hauptschalter „Sprachansagen" selbst.
            announce = { cue -> VoiceAnnouncer.sagAn(appContext) { workoutCueText(appContext.localized(), cue) } },
            // Auf dem Main-Thread, wie alle anderen Schreiber des Fortschritts:
            // Lesen-Aendern-Schreiben ist dort nicht gegeneinander gesperrt.
            credit = { xp, drops ->
                appScope.launch(Dispatchers.Main) { GameMetaStore(appContext).addReward(xp, drops) }
            },
            powerW = { BleSensors.kanaele.value.leistung.let { kanal -> kanal.wert.takeIf { kanal.aktiv } } },
        )
    }

    /**
     * Persistenter Cache der Strecken-Signaturen fuer den Rundenvergleich
     * (siehe [RouteSignatureCacheStore]) —
     * `<filesDir>/route-cache/route-signatures.json`, bewusst NICHT im
     * Touren-Verzeichnis: Das liest jede fremde `.json` als Tour und schoebe
     * den Cache in die Quarantaene.
     */
    val routeSignatureCacheStore: RouteSignatureCacheStore by lazy {
        RouteSignatureCacheStore(File(appContext.filesDir, RouteSignatureCacheStore.DIR_NAME))
    }

    /**
     * Persistenter Cache der gefahrenen Wege fuer „Neue Wege" (siehe
     * [RiddenWaysCacheStore]) — `<filesDir>/route-cache/ridden-ways.bin`,
     * aus demselben Grund wie der Signatur-Cache nicht im Touren-Verzeichnis.
     */
    val riddenWaysCacheStore: RiddenWaysCacheStore by lazy {
        RiddenWaysCacheStore(File(appContext.filesDir, RiddenWaysCacheStore.DIR_NAME))
    }

    /**
     * Persistente Segment-Registry der lokalen Bestleistungen (siehe
     * [SegmentStore]) — `<filesDir>/rides/segmente.json`, im selben
     * Verzeichnis wie die Tour-Dateien.
     */
    val segmentStore: SegmentStore by lazy {
        SegmentStore(File(appContext.filesDir, "rides"))
    }

    private val prefs by lazy { trailscapePrefs(appContext) }

    /** Implementierung von `:core`s [KeyValueStore] (u. a. fuer `SyncConfig`). */
    val keyValueStore: KeyValueStore by lazy { PrefsKeyValueStore(prefs) }

    /** Implementierung von `:core`s [HealthSyncStore] (Zeitstempel des letzten Health-Imports). */
    val healthSyncStore: HealthSyncStore by lazy { PrefsHealthSyncStore(prefs) }

    /** Implementierung von `:core`s [TrainingPlanStore]. */
    val trainingPlanStore: TrainingPlanStore by lazy { PrefsTrainingPlanStore(prefs) }

    /**
     * Einstellungen und Meldestand der lokalen Erinnerungen (siehe
     * [de.trailscape.app.reminder.ReminderScheduler]). Liegt auf demselben
     * [keyValueStore] wie Profil und Kartenstil — die Erinnerungen bringen
     * keinen eigenen Speicher mit.
     */
    val reminderStore: ReminderStore by lazy { ReminderStore(keyValueStore) }

    /**
     * Implementierung von `:core`s [HttpClient] (BRouter-Routing, Geocoding,
     * Selfhost-Sync). Wind (Open-Meteo) laeuft ueber [weatherHttpClient].
     */
    val httpClient: HttpClient by lazy { OkHttpClientAdapter() }

    /**
     * Eigener, knapp bemessener Client fuer die Windabfrage der Rundkurs-Suche
     * (`core/.../WeatherClient.kt`, nur mit Schalter „Wind berücksichtigen").
     *
     * Warum nicht [httpClient]: Der Wind ist eine Zugabe vor einer 20–40 s
     * langen Suche und darf sie bei schlechtem Netz nicht um die
     * 15-Sekunden-Timeouts des Standard-Clients verlaengern. Nach hoechstens
     * 4 s ist Schluss; ein Fehlschlag faellt still auf die Suche ohne Wind
     * zurueck.
     */
    val weatherHttpClient: HttpClient by lazy {
        OkHttpClientAdapter(
            OkHttpClient.Builder()
                .connectTimeout(4, TimeUnit.SECONDS)
                .readTimeout(4, TimeUnit.SECONDS)
                .callTimeout(4, TimeUnit.SECONDS)
                .build(),
        )
    }

    /**
     * Der Bestand an Offline-Routing-Kacheln unter `<filesDir>/segments`
     * (siehe [OfflineRoutingFiles.segmentDir]).
     *
     * Die Metadaten je Kachel (`ETag`, `Last-Modified`, Zeitpunkt des
     * Downloads) liegen auf demselben [keyValueStore] wie alles andere — die
     * Kachelverwaltung bringt keinen eigenen Speicher mit.
     */
    val segmentInventory: SegmentInventory by lazy {
        SegmentInventory(
            dir = OfflineRoutingFiles.segmentDir(appContext),
            metadata = SegmentMetadataStore(keyValueStore),
        )
    }

    /**
     * Holt und aktualisiert Kacheln (siehe [SegmentDownloader]).
     *
     * Bewusst ein eigener OkHttp-Client mit anderen Zeitgrenzen als
     * [httpClient] — Begruendung im KDoc von `routing/SegmentDownloader.kt`.
     * Aufrufe blockieren und gehoeren in den [SegmentDownloadWorker], nicht in
     * ein ViewModel.
     */
    val segmentDownloader: SegmentDownloader by lazy { SegmentDownloader(segmentInventory) }

    /** „Nur im WLAN laden?" — die eine Einstellung der Kachelverwaltung. */
    val segmentSettings: SegmentSettings by lazy { SegmentSettings(keyValueStore) }

    /**
     * Die eigene Server-URL fuer die Routenberechnung (siehe
     * [RoutingServerSettings]) — leer ist die Vorgabe (oeffentlicher
     * brouter.de). Betrifft NICHT [segmentDownloader]; Begruendung dort.
     */
    val routingServerSettings: RoutingServerSettings by lazy { RoutingServerSettings(keyValueStore) }

    /**
     * Die Lauf-Nummer der installierten APK — `versionCode` minus dem in
     * `app/build.gradle.kts` gesetzten Offset (siehe
     * [de.trailscape.app.update.runNumberFromVersionCode]).
     *
     * `null`, wenn der PackageManager nichts hergibt oder der Code aus einer
     * fremden Pipeline stammt; der Update-Check laesst es dann bleiben, statt
     * gegen eine geratene Zahl zu vergleichen.
     */
    val installedRunNumber: Int? by lazy {
        runCatching {
            val info = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
            // PackageInfoCompat statt `versionCode`: Letzteres ist seit API 28
            // zugunsten von `longVersionCode` veraltet, minSdk ist 26.
            runNumberFromVersionCode(PackageInfoCompat.getLongVersionCode(info))
        }.getOrNull()
    }

    /**
     * Ob die GitHub-Update-Pruefung laufen darf — `false`, wenn Google Play
     * die App installiert hat (siehe
     * [de.trailscape.app.update.isUpdateCheckAllowed]).
     *
     * Einmal pro Prozess gelesen: Der Installer aendert sich zur Laufzeit
     * nicht; ein Update ueber eine andere Quelle startet den Prozess ohnehin
     * neu.
     */
    val updateChecksAllowed: Boolean by lazy {
        isUpdateCheckAllowed(installerPackageName(appContext))
    }

    /**
     * Der Update-Kanal (siehe [UpdateChecker]). Benutzt denselben
     * [httpClient] und [keyValueStore] wie der Rest der App.
     */
    val updateChecker: UpdateChecker by lazy {
        UpdateChecker(
            httpClient = httpClient,
            store = keyValueStore,
            installedRunNumber = { installedRunNumber },
            checkAllowed = { updateChecksAllowed },
        )
    }

    // -----------------------------------------------------------------------
    // Indoor (docs/indoor.md, Abschnitte 8.3, 8.4, 10.5)
    // -----------------------------------------------------------------------

    /**
     * Eigener OkHttp-Client fuer den rohen Geodaten-Abruf des Weltbaus.
     *
     * Warum nicht [httpClient]: Kacheln und Luftbilder sind Bytes, nicht Text,
     * und der Abruf darf **keinen Weiterleitungen** folgen — eine Umleitung auf
     * einen anderen Host waere ein Loch in der Positivliste
     * (`isAllowedGeoUrl`). Timeouts wie der vorhandene Adapter (15 s je Phase).
     */
    val geoHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    /** Fertige und angefangene Welten: `<filesDir>/indoor/worlds` (vom Backup ausgenommen). */
    val indoorWorldsDir: File by lazy { File(appContext.filesDir, "indoor/worlds") }

    /** Zwischenspeicher der Geodaten: `<cacheDir>/indoor/geo` (legt die Huelle des Weltbaus an). */
    val indoorGeoCacheDir: File by lazy { File(appContext.cacheDir, "indoor/geo") }

    /** Die Welten auf dem Geraet (Weltverwaltung, Indoor-Ablauf). */
    val indoorWorldLibrary: WorldLibrary by lazy { WorldLibrary(indoorWorldsDir, indoorGeoCacheDir) }

    /**
     * Gespeicherte Herausforderungen (docs/herausforderung.md): je eine kleine
     * Datei unter `<filesDir>/challenges`.
     */
    val challengeStore: de.trailscape.app.challenge.ChallengeStore by lazy {
        de.trailscape.app.challenge.ChallengeStore(File(appContext.filesDir, "challenges"))
    }

    /**
     * Teilbare eigene Indoor-Touren (docs/herausforderung.md): je Tour ein
     * kleiner Entwurf unter `<filesDir>/challenge-drafts`, aus dem das Blatt
     * „Teilen" der Tour die Herausforderung baut.
     */
    val challengeDraftStore: de.trailscape.app.challenge.ChallengeDraftStore by lazy {
        de.trailscape.app.challenge.ChallengeDraftStore(File(appContext.filesDir, "challenge-drafts"))
    }

    /**
     * Lokale nutzerdefinierte Intervall-Workouts (`<filesDir>/workouts/custom_workouts.json`,
     * siehe [CustomWorkoutStore]).
     */
    val customWorkoutStore: CustomWorkoutStore by lazy {
        CustomWorkoutStore(File(appContext.filesDir, CustomWorkoutStore.DIR_NAME))
    }

    /** Gibt [customWorkoutStore] zurueck oder erstellt einen kontextbasierten Fallback fuer isolierte Tests. */
    fun customWorkoutStoreFor(context: Context): CustomWorkoutStore =
        if (::appContext.isInitialized) {
            customWorkoutStore
        } else {
            CustomWorkoutStore(File(context.applicationContext.filesDir, CustomWorkoutStore.DIR_NAME))
        }

    /**
     * Katalog bekannter Strecken (docs/indoor/catalog.md): beigelegter Katalog
     * aus dem Asset `indoor/catalog.json`, Downloads und Entpacken unter
     * `<filesDir>/indoor/catalog` (vom Backup ausgenommen wie ganz `indoor/`).
     */
    val indoorCatalogStore: CatalogStore by lazy {
        CatalogStore(
            baseDir = File(appContext.filesDir, "indoor/catalog"),
            worlds = indoorWorldLibrary,
            worldsDir = indoorWorldsDir,
            bundled = {
                runCatching {
                    appContext.assets.open("indoor/${IndoorCatalog.CATALOG_FILE}").use { it.readBytes().toString(Charsets.UTF_8) }
                }.getOrNull()
            },
            previewDir = File(appContext.cacheDir, "indoor/catalog-previews"),
        )
    }

    /**
     * Ob gerade ein Netz mit Internet da ist (kein Flugmodus, kein
     * abgeschaltetes Netz). Nur fuer Abrufe ohne Nutzeraktion (taeglicher
     * Katalogabruf, Vorschaubilder): ohne Netz wird gar nicht erst gefragt.
     */
    fun isNetworkAvailable(): Boolean = runCatching {
        val cm = appContext.getSystemService(android.net.ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(false)

    /**
     * Abruf aus dem GitHub-Release: Pakete nur nach „Laden", der kleine
     * Katalog und die Vorschaubilder auch von selbst (hoechstens taeglich bzw.
     * einmal je Bild); Hosts in PRIVACY.md. Weiterleitungen prueft
     * der Downloader selbst gegen `isAllowedCatalogUrl`.
     */
    val indoorCatalogDownloader: CatalogDownloader by lazy {
        CatalogDownloader(CatalogDownloader.createClient(), "Trailscape/${BuildConfig.VERSION_NAME}")
    }

    /**
     * Bau auf dem eigenen Server (docs/indoor/serverbau.md): Adresse und Token
     * des Sync-Servers (`getSyncConfig`), Download nur von genau dieser Adresse,
     * Installation ueber den Katalog-Installationsweg, angefangene Downloads
     * unter `<filesDir>/indoor/server` (vom Backup ausgenommen wie ganz `indoor/`).
     */
    val indoorServerDeps: de.trailscape.app.ui.indoor.IndoorServerDeps by lazy {
        de.trailscape.app.ui.indoor.IndoorServerDeps(
            client = {
                de.trailscape.core.getSyncConfig(keyValueStore)
                    ?.let { de.trailscape.core.indoor.server.WorldServerClient(httpClient, it) }
            },
            downloader = { serverUrl ->
                CatalogDownloader(CatalogDownloader.createClient(), "Trailscape/${BuildConfig.VERSION_NAME}") {
                    de.trailscape.app.ui.indoor.isSameOrigin(it, serverUrl)
                }
            },
            store = indoorCatalogStore,
            keyValue = keyValueStore,
            downloadsDir = File(appContext.filesDir, "indoor/server"),
            serverUrl = { de.trailscape.core.getSyncConfig(keyValueStore)?.url },
        )
    }

    /**
     * Die Teile der anderen Indoor-Slices hinter einer Schnittstelle (siehe
     * [IndoorParts]). Der rohe Abruf ist [OkHttpGeoFetcher] mit
     * `User-Agent: Trailscape/<versionName>` ohne Geraetekennung; die Huelle
     * (Positivliste, Cache, Drosselung) legt `createGeoPipeline` darum, mit
     * `cacheDir` als Wurzel — darunter entsteht `indoor/geo/…`.
     */
    val indoorParts: IndoorParts by lazy {
        DefaultIndoorParts(
            context = appContext,
            geoCacheDir = appContext.cacheDir,
            rawFetcher = OkHttpGeoFetcher(geoHttpClient, "Trailscape/${BuildConfig.VERSION_NAME}"),
            decoder = BitmapRasterDecoder(),
        )
    }

    /**
     * Implementierung von `:core`s [HealthGateway] gegen
     * `androidx.health.connect:connect-client` (siehe
     * [de.trailscape.app.health.HealthConnectGateway]).
     *
     * Alle Methoden blockieren den aufrufenden Thread — Zugriffe gehoeren auf
     * [appScope] bzw. einen anderen `Dispatchers.IO`-Kontext, nie auf den
     * Main-Thread.
     */
    val healthGateway: HealthGateway by lazy { HealthConnectGateway(appContext) }

    /**
     * Der Import-/Vitaldaten-Dienst aus `:core`.
     *
     * Bekommt bewusst nur [healthGateway] und [healthSyncStore]: Die Touren
     * gibt der Aufrufer bei jedem Lauf selbst herein
     * (`importWithReport(existing = ...)`) und speichert das Ergebnis auch
     * selbst — `HealthSyncService` kennt weder [RideStorage] noch das
     * Dateisystem. Der uebliche Ablauf ist deshalb:
     * `rideStorage.listSummaries()` → `healthSyncService.importWithReport(
     * existing = summaries, loadRide = rideStorage::loadRide, persist = …)`,
     * wobei `persist` die Touren aus `imported` und `mergedRides` je Abschnitt
     * ueber [rideStorage] schreibt. Nur mit `persist` bestaetigt der Dienst
     * Zeitstempel und Lang-Import-Merker erst nach dem Speichern — wer ohne
     * speichert, muss beides bei einem Fehler selbst zurueckrollen (siehe
     * `AppViewModel.runHealthImport`).
     *
     * Der dritte Konstruktorparameter (`now`) bleibt auf seiner Vorgabe
     * `LocalDateTime.now()`; er existiert nur, damit die `:core`-Tests die Uhr
     * festhalten koennen.
     */
    val healthSyncService: HealthSyncService by lazy {
        HealthSyncService(gateway = healthGateway, store = healthSyncStore, texts = { coreTexts() })
    }
}
