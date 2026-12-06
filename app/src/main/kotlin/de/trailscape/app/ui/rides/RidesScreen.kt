package de.trailscape.app.ui.rides

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.trailscape.app.R
import de.trailscape.app.i18n.LocalAppLanguage
import de.trailscape.app.ui.AppTab
import de.trailscape.app.ui.AppViewModel
import de.trailscape.app.ui.HistorySegment
import de.trailscape.app.data.ErfolgeStore
import de.trailscape.app.ui.erfolge.ErfolgeHistoryContent
import de.trailscape.app.ui.historySegments
import de.trailscape.app.ui.resolveSegment
import de.trailscape.app.ui.components.AtlasCard
import de.trailscape.app.ui.components.PillSegments
import de.trailscape.app.ui.more.rememberArchiveImportAction
import de.trailscape.app.ui.training.ProgressContent
import androidx.compose.ui.semantics.Role
import de.trailscape.app.ui.components.ForwardBackwardHost
import de.trailscape.app.ui.components.ScreenHeader
import de.trailscape.app.ui.components.LocalFloatingNavigationBarSpace
import de.trailscape.app.ui.components.OneUiSearchField
import de.trailscape.app.ui.components.SettingsAction
import de.trailscape.app.ui.components.TrailscapeSecondaryButton
import de.trailscape.app.ui.components.TwoPaneLayout
import de.trailscape.app.ui.components.screenContentPadding
import de.trailscape.app.ui.localOfEpochMs
import de.trailscape.app.ui.rememberActivityImportAction
import de.trailscape.app.ui.FileImportNoticeEffect
import de.trailscape.app.ui.theme.CardGap
import de.trailscape.app.ui.theme.CardPadding
import de.trailscape.app.ui.theme.ContentMaxWidth
import de.trailscape.app.ui.theme.LocalWindowLayoutClass
import de.trailscape.app.ui.theme.TabletScreenPadding
import de.trailscape.app.ui.theme.useNavigationRail
import de.trailscape.app.ui.theme.useTwoPaneLayout
import java.time.LocalDate
import kotlinx.coroutines.Job

/**
 * # Der Verlauf-Tab — was bin ich gefahren?
 *
 * Vierter Platz der Navigationskapsel (Heute · Karte · Indoor · Verlauf).
 *
 * ## Segmente: Touren | Fortschritt [| Erfolge]
 * Seit dem Umbau nach der Seitenkarte (`docs/ux/umbau.md`) hat der Verlauf
 * Segmente unter dem Titel ([historySegments]): „Touren" ist die Liste,
 * „Fortschritt" die fruehere erste Sicht des Tabs „Training"
 * ([ProgressContent]) — beides ist der Blick zurueck. „Erfolge"
 * ([HistorySegment.ACHIEVEMENTS], [ErfolgeHistoryContent]) ist das dritte
 * Segment, solange „Erfolge anzeigen" eingeschaltet ist. Von aussen springt
 * [AppViewModel.requestProgress] direkt auf „Fortschritt".
 *
 * Zieldesign der Liste:
 * `docs/design/prototyp-klartext.html`, Screen `#s-verlauf` (Listenansicht)
 * und `NOTES.verlauf`: Touren nach Monaten gruppiert, je mit Mini-Karte und
 * einem Wort fuer die Haerte statt „TL 68"; Suche und Import oben rechts neben
 * dem Zahnrad statt nur im Leerzustand oder tief in den Einstellungen.
 *
 * ## Titel im Inhalt statt einklappender Kopfzeile
 * Hier stand eine `OneUiLargeTopAppBar`, ausgeklappt rund 40 % der
 * Bildschirmhoehe — fuer eine Liste, die man oeffnet, um etwas zu finden,
 * verschenkter Platz. Wie auf „Heute" steht der Titel jetzt als Inhalt oben
 * in der Liste ([VerlaufHeader]): eine Zeile Symbolknoepfe, darunter
 * „Verlauf" in `headlineLarge`. Beides scrollt mit weg.
 *
 * ## „Alle Touren auf der Karte" statt „Liste | Karte"
 * Unter dem Titel stand frueher ein Umschalter „Liste | Karte" — und die
 * Navigationskapsel hat ebenfalls einen Tab „Karte". Zwei Stellen mit
 * demselben Wort, die Verschiedenes tun, sind genau die Art Raetsel, die die
 * App nicht stellen soll; ausserdem war es gar kein Umschalter: „Karte"
 * wechselte den Tab, die Pille sprang also nie sichtbar um. Jetzt steht dort
 * ein Knopf, der sagt, was passiert ([VerlaufHeader]). Er erscheint nur, wenn
 * es mindestens eine *gefahrene* Tour gibt — geplante Routen zeichnet die
 * Verlaufskarte nicht, ohne gefahrene Tour oeffnete sie eine leere Karte.
 *
 * ## Die Detailansicht ist eine Ebene tiefer
 * Sie gleitet nach M3 „Forward and backward" ueber die Liste
 * ([ForwardBackwardHost]); die Liste bleibt darunter komponiert und steht
 * beim Zurueckgehen wieder genau da, wo sie war. Solange das Detail offen
 * ist, blendet die Huelle die schwebende Navigationskapsel aus
 * ([AppViewModel.rideDetailOpen]). Die Zurueckgeste schliesst zuerst das
 * Detail, nicht den Tab (`BackHandler` in [RideDetailHost]).
 *
 * ## Meldungen und „Rückgängig"
 * [AppViewModel.messages] sammelt dieser Screen ein, das Ergebnis eines
 * Datei-Imports holt er ueber [FileImportNoticeEffect] ab. Auch die
 * „Rückgängig"-Snackbar nach dem Loeschen steht hier und nicht im Detail: Das Detail schliesst sich mit dem Loeschen, und mit seinem
 * Fenster verschwaende auch eine Snackbar darin (Begruendung bei
 * [RideDetailHost]).
 */
@Composable
fun RidesScreen(appViewModel: AppViewModel) {
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(appViewModel) {
        appViewModel.messages.collect { snackbarHostState.showSnackbar(it) }
    }
    val scope = rememberCoroutineScope()
    var undoJob by remember { mutableStateOf<Job?>(null) }
    val deletedMessage = stringResource(R.string.rides_delete_undo_status)
    val undoLabel = stringResource(R.string.rides_delete_undo_action)

    val rides by appViewModel.rides.collectAsStateWithLifecycle()
    // Nur gefahrene Touren landen auf der Verlaufskarte (siehe
    // [AppViewModel.historyMapRequest]); Planungen allein ergaeben eine leere.
    val hasRiddenRides = rides.any { !it.planned }

    val layoutClass = LocalWindowLayoutClass.current
    val isTwoPane = useTwoPaneLayout(layoutClass)

    // Die geoeffnete Tour als ID, nicht als `Ride`: Nach einem Umbenennen oder
    // HF-Merge liefert `appViewModel.rides` ein neues Objekt, ueber die ID
    // zeigt die Ansicht immer auf den aktuellen Stand.
    var detailRideId by rememberSaveable { mutableStateOf<String?>(null) }
    val detailFullscreen = detailRideId != null && !isTwoPane

    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    fun closeSearch() {
        searchOpen = false
        query = ""
    }
    BackHandler(enabled = searchOpen && !detailFullscreen) { closeSearch() }

    // Ergebnis eines Datei-Imports (auch per Teilen/Oeffnen, dafuer springt
    // die App hierher). Liegt ein Detail vollflachig ueber der Liste, zeigt es
    // das Detail — der Snackbar-Host der Liste waere darunter verdeckt.
    FileImportNoticeEffect(appViewModel, snackbarHostState, standBy = { detailFullscreen })

    // Der Datei-Import (GPX/FIT, Mehrfachauswahl) samt SAF-Launcher und Fehlerdialog — die
    // geteilte Aktion aus `ui/ActivityImportAction.kt`.
    val importAction = rememberActivityImportAction(appViewModel)
    // Der Archiv-Import (ZIP mit Fortschritts- und Ergebnisdialog) startet
    // direkt von hier: Touren kommen dort hinein, wo sie danach liegen. Die
    // Aktion samt Dialogen ist dieselbe wie auf der Backup-Seite
    // (`ui/more/ArchiveImportAction.kt`).
    val archiveImport = rememberArchiveImportAction(appViewModel)
    val importArchive = archiveImport.start

    // Die Segmente des Tabs. „Erfolge" haengt am Schalter „Erfolge anzeigen"
    // (Einstellungen → Erinnerungen & Motivation): Ist er aus, fehlt das
    // Segment; war es gerade offen, faellt [resolveSegment] auf „Touren".
    val erfolgeProgress by ErfolgeStore.shared.state.collectAsStateWithLifecycle()
    val segments = historySegments(achievementsVisible = !erfolgeProgress.hidden)
    var wantedSegment by rememberSaveable { mutableStateOf(HistorySegment.TOURS) }
    val pendingSegment by appViewModel.pendingHistorySegment.collectAsStateWithLifecycle()
    LaunchedEffect(pendingSegment) {
        val requested = pendingSegment ?: return@LaunchedEffect
        if (requested != HistorySegment.TOURS) {
            closeSearch()
            detailRideId = null
        }
        wantedSegment = requested
        appViewModel.consumeHistorySegmentRequest()
    }
    val segment = resolveSegment(wantedSegment, segments)

    // Filterstand hier gehalten, damit Master-Detail die aktuell sichtbare
    // Liste kennt und bei Trefferwechsel direkt rechts nachfuehrt.
    val today = remember { LocalDate.now() }
    val language = LocalAppLanguage.current
    val favoriteIds by appViewModel.favoriteRouteIds.collectAsStateWithLifecycle()
    val familiarRoutes by appViewModel.familiarRoutes.collectAsStateWithLifecycle()
    LaunchedEffect(rides, favoriteIds) { appViewModel.refreshFamiliarRoutes() }
    val hasIndoor = remember(rides) { rides.any { it.indoor && !it.planned } }
    val showKindFilter = hasIndoor || familiarRoutes.isNotEmpty() || favoriteIds.isNotEmpty()
    var kindName by rememberSaveable { mutableStateOf(RideKindFilter.ALL.name) }
    val kind = if (showKindFilter) RideKindFilter.valueOf(kindName) else RideKindFilter.ALL
    val activeQuery = if (searchOpen) query else ""
    val sections = remember(rides, activeQuery, today, language, kind) {
        splitHistory(rides, activeQuery, today, ::localOfEpochMs, language, kind)
    }
    val visibleFamiliarIds = remember(familiarRoutes, activeQuery, kind) {
        if (kind == RideKindFilter.FAMILIAR) {
            filterFamiliarGroupsByName(familiarRoutes, activeQuery).map { it.representativeRideId }
        } else {
            emptyList()
        }
    }
    val visibleIds = remember(sections, visibleFamiliarIds, kind) {
        if (kind == RideKindFilter.FAMILIAR) {
            visibleFamiliarIds.toSet()
        } else {
            buildSet {
                sections.planned.forEach { add(it.id) }
                sections.months.forEach { group -> group.rides.forEach { add(it.id) } }
            }
        }
    }
    val activeDetailId = if (isTwoPane) {
        detailRideId?.takeIf { it in visibleIds }
            ?: if (kind == RideKindFilter.FAMILIAR) visibleFamiliarIds.firstOrNull() else firstDisplayRideId(sections)
    } else {
        detailRideId
    }

    // Von der Startseite („Letzte Tour") oder Rekorden angeforderte Detailansicht.
    // Erst quittieren, wenn die Tour wirklich in [rides] vorliegt, sonst ginge
    // eine Anfrage kurz nach dem Kaltstart (Liste noch leer) spurlos verloren.
    val pendingRideDetailRequest by appViewModel.pendingRideDetail.collectAsStateWithLifecycle()
    LaunchedEffect(pendingRideDetailRequest, rides) {
        val wanted = pendingRideDetailRequest ?: return@LaunchedEffect
        if (rides.any { it.id == wanted }) {
            wantedSegment = HistorySegment.TOURS
            if (searchOpen) closeSearch()
            kindName = RideKindFilter.ALL.name
            detailRideId = wanted
            appViewModel.consumeRideDetailRequest()
        }
    }

    // Verschwindet die geoeffnete Tour aus der Liste (Sync, Loeschen), schliesst
    // sich die Ansicht von selbst.
    LaunchedEffect(rides) {
        if (detailRideId != null && rides.none { it.id == detailRideId }) {
            detailRideId = null
        }
    }

    // Auf schmalen Geraeten und Tablet hochkant liegt das Detail als eigene
    // Ebene ueber der Liste und blendet die Navigation aus. Im Tablet-Querformat
    // steht es direkt rechts neben der Liste — die linke Leiste bleibt sichtbar.
    DisposableEffect(detailFullscreen) {
        appViewModel.setRideDetailOpen(detailFullscreen)
        onDispose { appViewModel.setRideDetailOpen(false) }
    }

    ForwardBackwardHost(
        key = if (isTwoPane) null else detailRideId,
        modifier = Modifier.fillMaxSize(),
        base = {
            Scaffold(
                // Die aeussere Huelle (TrailscapeApp) hat die System-Insets bereits
                // aufgeloest — hier duerfen sie nicht noch einmal aufschlagen.
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = {
                    // Ohne dieses Padding erschiene die Meldung hinter der schwebenden
                    // Navigationskapsel.
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.padding(bottom = LocalFloatingNavigationBarSpace.current),
                    )
                },
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    // Derselbe Kopf (Titel, Aktionen, Segmente) ueber jeder Sicht.
                    val header: @Composable () -> Unit = {
                        VerlaufHeader(
                            segments = segments,
                            segment = segment,
                            onSegment = {
                                if (it != HistorySegment.TOURS) {
                                    closeSearch()
                                    detailRideId = null
                                }
                                wantedSegment = it
                            },
                            searchOpen = searchOpen,
                            query = query,
                            onQueryChange = { query = it },
                            onToggleSearch = {
                                if (searchOpen) closeSearch() else searchOpen = true
                            },
                            onImportFile = importAction.start,
                            onImportArchive = importArchive,
                            onOpenSettings = { appViewModel.requestTab(AppTab.MORE) },
                            onShowMap = if (hasRiddenRides) appViewModel::requestHistoryMap else null,
                        )
                    }
                    when (segment) {
                        HistorySegment.TOURS -> if (isTwoPane && rides.isNotEmpty()) {
                            TwoPaneLayout(
                                primaryWeight = 0.42f,
                                modifier = Modifier.fillMaxSize(),
                                primary = {
                                    TourListContent(
                                        appViewModel = appViewModel,
                                        query = activeQuery,
                                        onOpenDetail = { detailRideId = it },
                                        onRecord = { appViewModel.requestRecording() },
                                        onImportFile = importAction.start,
                                        onImportArchive = importArchive,
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(
                                            start = TabletScreenPadding,
                                            top = TabletScreenPadding,
                                            bottom = TabletScreenPadding + LocalFloatingNavigationBarSpace.current,
                                        ),
                                        selectedRideId = activeDetailId,
                                        showDetailSelection = true,
                                        recordAsSecondary = activeDetailId != null,
                                        kindFilter = kind,
                                        onKindFilterChange = { kindName = it.name },
                                        header = { item(key = "kopf") { header() } },
                                    )
                                },
                                secondary = {
                                    if (activeDetailId != null) {
                                        Surface(
                                            modifier = Modifier.fillMaxSize(),
                                            color = MaterialTheme.colorScheme.surface,
                                        ) {
                                            RideDetailHost(
                                                rideId = activeDetailId,
                                                appViewModel = appViewModel,
                                                inline = true,
                                                onBack = { detailRideId = null },
                                                onDelete = { rideId ->
                                                    detailRideId = null
                                                    undoJob = deleteRideWithUndo(
                                                        rideId = rideId,
                                                        appViewModel = appViewModel,
                                                        scope = scope,
                                                        snackbarHostState = snackbarHostState,
                                                        undoJob = undoJob,
                                                        message = deletedMessage,
                                                        actionLabel = undoLabel,
                                                    )
                                                },
                                            )
                                        }
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(
                                                    top = TabletScreenPadding,
                                                    end = TabletScreenPadding,
                                                    bottom = TabletScreenPadding + LocalFloatingNavigationBarSpace.current,
                                                ),
                                            contentAlignment = Alignment.TopCenter,
                                        ) {
                                            EmptyDetailPlaceholder(modifier = Modifier.widthIn(max = ContentMaxWidth))
                                        }
                                    }
                                },
                            )
                        } else {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.TopCenter,
                            ) {
                                TourListContent(
                                    appViewModel = appViewModel,
                                    query = activeQuery,
                                    onOpenDetail = { detailRideId = it },
                                    onRecord = { appViewModel.requestRecording() },
                                    onImportFile = importAction.start,
                                    onImportArchive = importArchive,
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .widthIn(max = ContentMaxWidth)
                                        .fillMaxWidth(),
                                    contentPadding = screenContentPadding(),
                                    kindFilter = kind,
                                    onKindFilterChange = { kindName = it.name },
                                    header = { item(key = "kopf") { header() } },
                                )
                            }
                        }

                        HistorySegment.PROGRESS -> ProgressContent(
                            appViewModel = appViewModel,
                            header = header,
                            onImport = importAction.start,
                        )

                        HistorySegment.ACHIEVEMENTS -> ErfolgeHistoryContent(
                            appViewModel = appViewModel,
                            header = header,
                        )
                    }
                }
            }
        },
        detail = { id ->
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.surface,
            ) {
                RideDetailHost(
                    rideId = id,
                    appViewModel = appViewModel,
                    onBack = { detailRideId = null },
                    onDelete = { rideId ->
                        detailRideId = null
                        undoJob = deleteRideWithUndo(
                            rideId = rideId,
                            appViewModel = appViewModel,
                            scope = scope,
                            snackbarHostState = snackbarHostState,
                            undoJob = undoJob,
                            message = deletedMessage,
                            actionLabel = undoLabel,
                        )
                    },
                )
            }
        },
    )
}

/**
 * Der Kopf des Verlaufs (Zieldesign `.head` + `.title`): rechts oben Suche,
 * Import und Zahnrad, darunter der Titel, die Segmente und — in der Sicht
 * „Touren", sobald es eine gefahrene Tour gibt — der Knopf „Alle Touren auf
 * der Karte". Ist die Suche offen, steht das Suchfeld darunter; die Lupe wird
 * dann zum Schliessen-Knopf. Die Lupe gehoert zur Tourenliste und fehlt in
 * den anderen Sichten; „+" (Import) und Zahnrad stehen immer da.
 *
 * @param onShowMap `null` blendet den Kartenknopf aus (keine gefahrene Tour).
 */
@Composable
private fun VerlaufHeader(
    segments: List<HistorySegment>,
    segment: HistorySegment,
    onSegment: (HistorySegment) -> Unit,
    searchOpen: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onToggleSearch: () -> Unit,
    onImportFile: () -> Unit,
    onImportArchive: () -> Unit,
    onOpenSettings: () -> Unit,
    onShowMap: (() -> Unit)?,
) {
    var importMenuOpen by remember { mutableStateOf(false) }
    val onTours = segment == HistorySegment.TOURS
    val showSettingsInHeader = !useNavigationRail(LocalWindowLayoutClass.current)

    Column(modifier = Modifier.fillMaxWidth()) {
        ScreenHeader(
            title = stringResource(R.string.rides_screen_title),
            actions = {
                if (onTours) {
                    IconButton(onClick = onToggleSearch) {
                        Icon(
                            imageVector = if (searchOpen) Icons.Outlined.SearchOff else Icons.Outlined.Search,
                            contentDescription = stringResource(
                                if (searchOpen) R.string.rides_screen_search_close_cd else R.string.rides_screen_search_cd,
                            ),
                        )
                    }
                }
                Box {
                    IconButton(onClick = { importMenuOpen = true }) {
                        Icon(Icons.Outlined.Add, contentDescription = stringResource(R.string.rides_screen_import_cd))
                    }
                    ImportMenu(
                        expanded = importMenuOpen,
                        onDismiss = { importMenuOpen = false },
                        onImportFile = onImportFile,
                        onImportArchive = onImportArchive,
                    )
                }
                if (showSettingsInHeader) {
                    SettingsAction(onClick = onOpenSettings)
                }
            },
        )
        // Die Sichten des Tabs. Wechselt die Ansicht, ist also ein Tab und
        // keine Auswahl.
        PillSegments(
            options = segments.map { historySegmentLabel(it) },
            selectedIndex = segments.indexOf(segment).coerceAtLeast(0),
            onSelect = { index -> segments.getOrNull(index)?.let(onSegment) },
            modifier = Modifier.padding(top = 8.dp),
            role = Role.Tab,
        )
        // Die Karte aller Spuren wohnt im Karten-Tab (echte Grundkarte,
        // Kacheln); der Knopf wechselt dorthin, ✕ kommt zurueck. Ein
        // ausgeschriebener Knopf statt Segment „Liste | Karte": Das Wort
        // „Karte" allein gehoert der Navigationskapsel.
        if (onTours && onShowMap != null) {
            TrailscapeSecondaryButton(
                onClick = onShowMap,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            ) {
                Icon(Icons.Outlined.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.rides_screen_show_map_action))
            }
        }
        if (onTours && searchOpen) {
            // Wer die Lupe antippt, will tippen: Fokus (und damit Tastatur)
            // gleich ins Feld.
            val focusRequester = remember { FocusRequester() }
            LaunchedEffect(Unit) { focusRequester.requestFocus() }
            OneUiSearchField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = stringResource(R.string.rides_screen_search_placeholder),
                modifier = Modifier
                    .padding(top = CardGap)
                    .focusRequester(focusRequester),
            )
        }
    }
}

/** Ruhige Hinweis-Karte rechts im Tablet-Querformat, wenn kein Suchtreffer gewaehlt ist. */
@Composable
private fun EmptyDetailPlaceholder(modifier: Modifier = Modifier) {
    AtlasCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.rides_detail_empty_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(R.string.rides_detail_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Die Beschriftung eines Segments des Verlaufs. */
@Composable
private fun historySegmentLabel(segment: HistorySegment): String = stringResource(
    when (segment) {
        HistorySegment.TOURS -> R.string.rides_screen_segment_tours
        HistorySegment.PROGRESS -> R.string.rides_screen_segment_progress
        HistorySegment.ACHIEVEMENTS -> R.string.rides_screen_segment_achievements
    },
)
