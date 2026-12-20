package de.trailscape.app.ui.rides

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PedalBike
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import de.trailscape.app.R
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.trailscape.app.i18n.LocalAppFormats
import de.trailscape.app.i18n.LocalAppLanguage
import de.trailscape.app.i18n.LocalCoreTexts
import de.trailscape.app.i18n.UiText
import de.trailscape.app.i18n.asString
import de.trailscape.app.ui.AppViewModel
import de.trailscape.app.ui.MapStyle
import de.trailscape.app.ui.components.AtlasCard
import de.trailscape.app.ui.components.CoachCard
import de.trailscape.app.ui.components.Eyebrow
import de.trailscape.app.ui.components.Fact
import de.trailscape.app.ui.components.LocalFloatingNavigationBarSpace
import de.trailscape.app.ui.components.MetricBlock
import de.trailscape.app.ui.components.NoticeBox
import de.trailscape.app.ui.components.ScreenHeader
import de.trailscape.app.ui.components.TagPill
import de.trailscape.app.ui.components.TrailscapePrimaryButton
import de.trailscape.app.ui.components.TrailscapeSecondaryButton
import de.trailscape.app.ui.components.screenContentPadding
import de.trailscape.app.ui.progress.AchievementsCard
import de.trailscape.app.ui.progress.rememberRideFacts
import de.trailscape.core.milestonesReachedBy
import de.trailscape.core.recordsSetBy
import de.trailscape.app.ui.localOfEpochMs
import de.trailscape.app.ui.map.ElevationProfile
import de.trailscape.app.ui.map.ElevationSample
import de.trailscape.app.ui.map.GravelGreen
import de.trailscape.app.ui.map.MapController
import de.trailscape.app.ui.map.MapMarker
import de.trailscape.app.ui.map.MapPadding
import de.trailscape.app.ui.map.MapViewHost
import de.trailscape.app.ui.map.RecordRed
import de.trailscape.app.ui.map.buildElevationSamples
import de.trailscape.app.ui.rememberTodayDecision
import de.trailscape.app.ui.theme.CardGap
import de.trailscape.app.ui.theme.CardPadding
import de.trailscape.app.ui.theme.ContentMaxWidth
import de.trailscape.app.ui.theme.LocalAtlasColors
import de.trailscape.app.ui.theme.LocalSignalColors
import de.trailscape.app.ui.theme.ScreenPadding
import de.trailscape.app.ui.theme.TabletScreenPadding
import de.trailscape.core.Confidence
import de.trailscape.core.DecouplingResult
import de.trailscape.core.Ride
import de.trailscape.core.TrackOrigin
import de.trailscape.core.classifyTrackOrigin
import de.trailscape.core.RideCurve
import de.trailscape.core.RouteComparison
import de.trailscape.core.RideLoad
import de.trailscape.core.SegmentEffortView
import de.trailscape.core.TrainingProfile
import de.trailscape.core.Vo2MaxEstimate
import de.trailscape.core.buildRideSeries
import de.trailscape.core.computeDecoupling
import de.trailscape.core.computePhysicsEstimate
import de.trailscape.core.computeRideImpact
import de.trailscape.core.estimateVo2MaxFromSegments
import de.trailscape.core.sensorMittelwerte
import de.trailscape.core.extractSteadySegments
import de.trailscape.core.formatDuration
import de.trailscape.core.heartRateCurve
import de.trailscape.core.i18n.AppLanguage
import de.trailscape.core.i18n.CoreTexts
import de.trailscape.core.i18n.formatTime
import de.trailscape.core.i18n.formatWeekdayDate
import de.trailscape.core.i18n.formatWeekdayDateYear
import de.trailscape.core.segmentEffortsForRide
import de.trailscape.core.speedCurveKmh
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * # Detailansicht einer Tour — was hat die Fahrt gebracht?
 *
 * Zieldesign `docs/design/prototyp-klartext.html`, Screen `#s-tour`, Menue
 * `m-tourmenu` und `NOTES.tour`. Vorher standen hier zehn Abschnitte
 * untereinander, vom Coach mit „Entkopplung Pe:Hr" bis zu den Segmenten. Jetzt
 * zuerst nur, was man nach einer Fahrt wissen will — und alles andere einen
 * Tipp tiefer, aber vollstaendig:
 *
 *  1. Kopf: „‹ Verlauf", rechts das Symbol „Teilen" und das Menue der Tour
 *     (⋮) — siehe Punkt 5.
 *  2. Name gross, darunter gedaempft Wochentag, Datum, Uhrzeit — und die
 *     Herkunft („aus Health Connect", „geplante Route") genau einmal.
 *  3. Karte mit der Spur, darunter km · Std. · Hm · Ø Puls.
 *  4. Ein Satz in Klartext ([rideNote]): passt die Tour zum Plan, oder wie
 *     hart war sie?
 *  4a. Erfolge (`AchievementsCard`) und — nur bei wiederholter Strecke —
 *     der Rundenvergleich ([RouteComparisonCard]): „2. schnellste von 5,
 *     3:12 min schneller als beim letzten Mal".
 *  4b. Was die Tour gebracht hat ([RideImpactCard]) — Fitness/Frische,
 *     Wochenziel, neue Kacheln, neue Bestzeiten; entfaellt ganz ohne Daten.
 *  5. Die Aktionen sind nach Haeufigkeit geordnet (docs/ux/seitenkarte.md,
 *     Befund 4; docs/ux/umbau.md):
 *      * **ein fester Knopf unten** — „Nochmal fahren" (bei einer Planung
 *        „Planung fahren"). Er oeffnet das Blatt [RideAgainSheet] mit allen
 *        Arten des Nachfahrens: draussen mit Navigation
 *        ([AppViewModel.requestRideAsRoute]), Indoor fahren, in 3D ansehen.
 *        Welche Zeilen es zeigt, entscheidet [rideAgainOptions]; bleibt nur
 *        eine, loest der Knopf sie direkt aus.
 *      * **„Teilen" als Symbol oben** — das Blatt `ShareRideDialog.kt`: Bild
 *        (Story, Quadrat), GPX und Strava ([StravaShareRow]), Strava auch ohne
 *        Verbindung als sichtbare Zeile.
 *      * **Menue der Tour (⋮)** — [RideDetailMenu]: Auf der Karte zeigen,
 *        Umbenennen, Tour <-> Planung umwandeln (`PlanFlip.kt`), Loeschen.
 *     Die vier Kacheln und die Einzelknoepfe „Indoor fahren" / „In 3D
 *     ansehen" im scrollenden Inhalt sind dafuer entfallen: Mit ihnen standen
 *     bis zu neun gleichrangige Aktionen untereinander, „Löschen" direkt neben
 *     „Teilen".
 *  6. Hoehenprofil.
 *  7. „Alle Werte" klappt den Rest auf: Fahrzeit, Ø Tempo, Hm ↓, Max. Puls,
 *     Tempo- und Pulskurve, die Coach-Auswertung (Trainingslast als Zahl,
 *     Entkopplung, VO₂max samt Verlaesslichkeit) und die Segmente.
 *
 * „Auf der Karte öffnen" als eigener Knopf unter der Karte ist entfallen: Es
 * gab dafuer zwei Woerter an zwei Stellen („zeigen" im Listenmenue, „öffnen"
 * hier). Jetzt gibt es eines: „Auf der Karte zeigen" im Menue der Tour.
 *
 * ## Warum die Karte hier nicht bedienbar ist
 * MapLibre bringt eine eigene Gestenerkennung mit; in einer scrollbaren
 * Spalte stritten sich beide um jeden senkrechten Wisch. Die Karte hat deshalb
 * eine feste Hoehe und nimmt keine Gesten an — wer die Tour erkunden will,
 * nimmt „Auf der Karte zeigen".
 *
 * ## Was hier NICHT gerechnet wird
 * Kennzahlen aus `ride.stats` (`:core`/`Stats.kt`), Kurven aus
 * `:core`/`RideCurves.kt`, Hoehenprofil aus `ui/map/ElevationProfile.kt`,
 * Auswertung aus `:core`/`RideAnalysis.kt`, Planzuordnung aus
 * `:core`/`TrainingPlanProgress.kt`, Wirkung aus `:core`/`RideImpact.kt`.
 * Diese Datei formatiert und zeichnet nur.
 *
 * ## Grenzfaelle
 * Abschnitte ohne Datengrundlage entfallen **ganz**: keine Hoehen → kein
 * Hoehenprofil, keine Zeitstempel → keine Tempokurve, keine Herzfrequenz →
 * keine Pulskurve, keine Last → kein Satz. Eine Tour aus zwei, drei Punkten
 * zeigt am Ende nur Karte und Kennzahlen — und genau das ist richtig.
 *
 * @param snackbarHostState vom [RideDetailHost] gehalten, der auch die
 *   Meldungen einsammelt.
 */
@Composable
internal fun RideDetailScreen(
    ride: Ride,
    appViewModel: AppViewModel,
    snackbarHostState: SnackbarHostState?,
    onBack: (() -> Unit)?,
    onShowOnMap: () -> Unit,
    onRideAgain: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    inline: Boolean = false,
    onRideIndoor: (() -> Unit)? = null,
    // „In 3D ansehen" (Idee 4, docs/indoor/vorschau.md); `null` = kein Einstieg.
    onPreview3d: (() -> Unit)? = null,
) {
    val mapStyle by appViewModel.mapStyle.collectAsStateWithLifecycle()
    val insights by appViewModel.insights.collectAsStateWithLifecycle()
    val plan by appViewModel.plan.collectAsStateWithLifecycle()
    val rides by appViewModel.rides.collectAsStateWithLifecycle()
    val favoriteIds by appViewModel.favoriteRouteIds.collectAsStateWithLifecycle()
    val isPinned = ride.id in favoriteIds
    val load = insights.rideLoads[ride.id]

    // Segment-Bestleistungen dieser Tour. Der Aufruf stoesst zugleich den
    // lazy Erstlauf der Registry an (siehe [AppViewModel.refreshSegments]) —
    // die Detailansicht ist ihr „erster Bedarf".
    val segmentRegistry by appViewModel.segmentRegistry.collectAsStateWithLifecycle()
    LaunchedEffect(ride.id) { appViewModel.refreshSegments() }
    val segmentViews = remember(segmentRegistry, ride.id) {
        segmentRegistry?.let { segmentEffortsForRide(it, ride.id) }.orEmpty()
    }

    val curves by rememberRideCurves(ride)
    val analysis by rememberRideAnalysis(ride, insights.profile, insights.eftp.watts)

    // Dieselbe Zuordnung wie die Haken der Planwoche im Trainings-Tab.
    val planMatch = remember(plan, rides, insights.rideLoads, ride.id) {
        planMatchForRide(
            plan = plan,
            rides = rides,
            rideId = ride.id,
            rideLoads = insights.rideLoads.mapValues { it.value.load },
            now = System.currentTimeMillis(),
        )
    }
    val effort = rideEffort(load, ride.stats)
    val note = rideNote(effort, planMatch, analysis?.decoupling?.decouplingPercent)

    // Was die Tour gebracht hat — Wochenziel aus demselben Anzeigeplan wie auf
    // „Heute"; die Kachelzahl kommt nach, sobald der Kachelbestand steht.
    val decision = rememberTodayDecision(appViewModel)
    val explorerTiles by appViewModel.explorerTiles.collectAsStateWithLifecycle()
    val newTiles by produceState<Int?>(null, ride.id, ride.updatedAt, explorerTiles) {
        value = appViewModel.explorerTilesGainedBy(ride.id)
    }
    val impact = remember(
        ride.id, ride.updatedAt, load, insights.fitness, decision.displayPlan, rides, newTiles, segmentViews,
    ) {
        computeRideImpact(
            ride = ride,
            rideAt = localOfEpochMs(ride.createdAt),
            rideLoad = load?.takeIf { it.available }?.load,
            fitness = insights.fitness,
            plan = decision.displayPlan,
            rides = rides,
            newTiles = newTiles,
            segmentViews = segmentViews,
        )
    }

    // Erfolge dieser Tour: gesetzte Bestwerte und ueberschrittene
    // Meilensteine (`core/…/Motivation.kt`), verglichen mit allem davor.
    val facts = rememberRideFacts(rides)
    val recordGains = remember(facts, ride.id) { recordsSetBy(ride.id, facts) }
    val milestonesReached = remember(facts, ride.id) { milestonesReachedBy(ride.id, facts) }

    // Dieselbe Runde schon einmal gefahren? Kommt nach, sobald der
    // Signatur-Cache steht (beim allerersten Mal einmal der ganze Bestand).
    // `rides` als Schluessel: Eine neue, geloeschte oder umbenannte Fahrt
    // auf derselben Strecke aendert den Vergleich.
    val routeComparison by produceState<RouteComparison?>(null, ride.id, ride.updatedAt, rides) {
        // Indoor-Fahrten vergleicht `:core` ohnehin nicht (`outdoorRides`) —
        // dann gar nicht erst den Signatur-Cache anwerfen.
        value = if (ride.planned || ride.indoor) null else appViewModel.routeComparisonFor(ride.id)
    }

    // Aufgeklappt bleibt aufgeklappt, auch ueber eine Drehung hinweg.
    var allValues by rememberSaveable(ride.id) { mutableStateOf(false) }

    // Menue der Tour (⋮) und die Rueckfrage vor dem Umwandeln Tour <-> Planung.
    var menuOpen by remember { mutableStateOf(false) }
    var confirmFlip by rememberSaveable(ride.id) { mutableStateOf(false) }
    // Umwandeln kann jede Nicht-Indoor-Tour mit Spur (siehe PlanFlip.kt).
    val canFlip = !ride.indoor && ride.points.size >= 2
    val looksLikeRoute = remember(ride.id, ride.updatedAt) {
        classifyTrackOrigin(ride.points) == TrackOrigin.PLANNED_ROUTE
    }

    // Der eine Hauptknopf: was er anbietet, entscheidet [rideAgainOptions].
    val againOptions = remember(ride.id, ride.indoor, ride.points.size, onRideIndoor != null, onPreview3d != null) {
        rideAgainOptions(
            indoor = ride.indoor,
            pointCount = ride.points.size,
            indoorAvailable = onRideIndoor != null,
            previewAvailable = onPreview3d != null,
        )
    }
    var againOpen by rememberSaveable(ride.id) { mutableStateOf(false) }
    val pickAgain: (RideAgainOption) -> Unit = { option ->
        againOpen = false
        when (option) {
            RideAgainOption.OUTDOOR -> onRideAgain()
            RideAgainOption.INDOOR -> onRideIndoor?.invoke()
            RideAgainOption.PREVIEW_3D -> onPreview3d?.invoke()
        }
    }

    val scrollState = rememberScrollState()
    LaunchedEffect(ride.id) { scrollState.scrollTo(0) }
    val contentPadding = if (inline) {
        PaddingValues(
            top = TabletScreenPadding,
            end = TabletScreenPadding,
            bottom = TabletScreenPadding + LocalFloatingNavigationBarSpace.current,
        )
    } else {
        screenContentPadding()
    }
    val layoutDirection = LocalLayoutDirection.current
    val horizontalStartPadding = contentPadding.calculateStartPadding(layoutDirection)
    val horizontalEndPadding = contentPadding.calculateEndPadding(layoutDirection)

    Scaffold(
        // Die Insets hat der Wirt (Dialogfenster in `RidesScreen.kt`) oben und
        // seitlich bereits aufgeloest.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { snackbarHostState?.let { SnackbarHost(it) } },
        bottomBar = {
            // Fest am unteren Rand statt im scrollenden Inhalt: Die Hauptaktion
            // ist immer erreichbar, egal wie lang die Auswertung ist.
            if (againOptions.isNotEmpty()) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = LocalAtlasColors.current.cardBorder)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding(),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            TrailscapePrimaryButton(
                                onClick = {
                                    // Bleibt nur eine Art, braucht es kein Blatt.
                                    if (againOptions.size == 1) pickAgain(againOptions.first()) else againOpen = true
                                },
                                modifier = Modifier
                                    .widthIn(max = ContentMaxWidth)
                                    .fillMaxWidth()
                                    .padding(
                                        start = horizontalStartPadding,
                                        end = horizontalEndPadding,
                                        top = 10.dp,
                                        bottom = 10.dp,
                                    ),
                            ) {
                                Icon(
                                    Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(ButtonDefaults.IconSize),
                                )
                                Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                                Text(
                                    stringResource(
                                        if (ride.planned) {
                                            R.string.rides_again_planned_action
                                        } else {
                                            R.string.rides_detail_ride_again_action
                                        },
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = ContentMaxWidth)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(contentPadding),
                verticalArrangement = Arrangement.spacedBy(CardGap),
            ) {
                // Dieselbe Kopfzeile wie ueberall (Fuehrung „Klartext"): das
                // Datum als ruhige Zeile ueber dem Titel, wie auf „Heute".
                ScreenHeader(
                    title = ride.name,
                    overline = rideDetailDateLine(
                        at = localOfEpochMs(ride.createdAt),
                        today = LocalDate.now(),
                        planned = ride.planned,
                        fromHealthConnect = ride.id.startsWith("hc-"),
                        language = LocalAppLanguage.current,
                    ).asString(),
                    backLabel = if (onBack != null) stringResource(R.string.rides_detail_back_label) else null,
                    onBack = onBack,
                    actions = {
                        // Alles, was die App verlaesst, liegt hinter diesem einen
                        // Symbol (Blatt „Teilen": Bild, GPX, Strava).
                        IconButton(onClick = onShare) {
                            Icon(
                                Icons.Filled.Share,
                                contentDescription = stringResource(R.string.rides_detail_share_cd),
                            )
                        }
                        // Das Menue der Tour: die seltenen Handgriffe, Loeschen
                        // zuletzt und nicht mehr neben „Teilen".
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(
                                    Icons.Filled.MoreVert,
                                    contentDescription = stringResource(R.string.rides_detail_menu_cd),
                                )
                            }
                            RideDetailMenu(
                                expanded = menuOpen,
                                onDismiss = { menuOpen = false },
                                planned = ride.planned,
                                canFlip = canFlip,
                                isPinned = isPinned,
                                onShowOnMap = onShowOnMap,
                                onRename = onRename,
                                onTogglePin = {
                                    val nowPinned = appViewModel.toggleFavoriteRoute(ride.id)
                                    appViewModel.showMessage(
                                        UiText.Res(
                                            if (nowPinned) R.string.rides_familiar_pinned_status else R.string.rides_familiar_unpinned_status,
                                        ),
                                    )
                                },
                                onFlip = { confirmFlip = true },
                                onDelete = onDelete,
                            )
                        }
                    },
                )

                if (ride.points.isNotEmpty()) {
                    RideMapCard(ride = ride, style = mapStyle)
                }

                // Indoor-Fahrt (`docs/indoor.md` 10.2): Die Karte zeigt die
                // virtuell gefahrene Strecke — gesagt wird, dass niemand dort
                // draussen unterwegs war.
                if (ride.indoor) {
                    NoticeBox(
                        icon = Icons.Filled.PedalBike,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        text = stringResource(R.string.indoor_app_detail_notice),
                    )
                }

                RideStatsRow(ride = ride)

                val showIndoorGhostEntry = remember(ride.id, ride.updatedAt, ride.indoor, ride.planned, ride.points.size, onRideIndoor != null) {
                    canRideIndoorsAsGhost(ride, indoorAvailable = onRideIndoor != null)
                }
                if (showIndoorGhostEntry) {
                    TrailscapeSecondaryButton(
                        onClick = { onRideIndoor?.invoke() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            Icons.Filled.PedalBike,
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.IconSize),
                        )
                        Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                        Text(stringResource(R.string.rides_detail_indoor_ghost_action))
                    }
                }

                // Eine gespeicherte Planung hat weder Last noch Plantreffer —
                // statt eines Satzes zur Haerte steht hier, was das fuer die
                // Auswertung bedeutet (siehe `:core`: `Ride.planned`).
                if (ride.planned) {
                    NoticeBox(
                        icon = Icons.Filled.Route,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        text = stringResource(R.string.rides_detail_planned_notice),
                    )
                } else {
                    note?.let { RideNoteBox(it) }
                    AchievementsCard(records = recordGains, milestones = milestonesReached)
                    routeComparison?.let {
                        RouteComparisonCard(comparison = it, onOpenRide = appViewModel::requestRideDetail)
                    }
                    impact?.let { RideImpactCard(rideImpactLines(it, LocalCoreTexts.current)) }
                }

                // Idee 7: Der Hinweis, dass diese „Tour" vermutlich eine Route ist,
                // bleibt im Inhalt; umgewandelt wird im Menue der Tour (⋮).
                if (canFlip && !ride.planned && looksLikeRoute) {
                    PlanFlipRouteHint()
                }

                val elevation = curves?.elevation.orEmpty()
                if (elevation.size >= 2) {
                    // Ohne eigene Abschnittsueberschrift: Das Hoehenprofil
                    // traegt seinen Titel selbst, eine zweite „Höhenprofil"-
                    // Zeile darueber war doppelt.
                    run {
                        DetailCard {
                            // Wiederverwendung statt Nachbau: dieselbe
                            // Darstellung wie auf dem Karten-Screen, die
                            // Linienfarbe aus dem Theme.
                            ElevationProfile(
                                points = ride.points,
                                lineColor = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                TrailscapeSecondaryButton(
                    onClick = { allValues = !allValues },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(
                            if (allValues) {
                                R.string.rides_detail_fewer_values_action
                            } else {
                                R.string.rides_detail_all_values_action
                            },
                        ),
                    )
                }

                if (allValues) {
                    if (!ride.planned) {
                        val ctx = LocalContext.current
                        val gearStore = remember(ctx) { de.trailscape.app.data.GearAndNotesStore(ctx) }
                        var rideMeta by remember(ride.id) { mutableStateOf(gearStore.loadRideMeta(ride.id)) }
                        val bikes = remember(ctx) { gearStore.loadBikes() }
                        val trainingProfile = insights.profile
                        val ftpW = insights.eftp.watts.takeIf { it > 40.0 } ?: 220.0
                        val maxHr = trainingProfile.hrMaxOverride?.roundToInt() ?: (208 - (0.7 * trainingProfile.ageYears)).roundToInt()
                        val pZones = remember(ride.id, ftpW) {
                            de.trailscape.core.RideZoneSummary.powerZones(ride.points, ftpW)
                        }
                        val hZones = remember(ride.id, maxHr) {
                            de.trailscape.core.RideZoneSummary.hrZones(ride.points, maxHr)
                        }
                        val pCurve = remember(ride.id, trainingProfile.weightKg) {
                            de.trailscape.core.PowerCurve.forRide(ride.points, riderMassKg = trainingProfile.weightKg, rideId = ride.id)
                        }
                        val metaStore = remember(ctx) { de.trailscape.app.data.GameMetaStore(ctx) }
                        var lootRevision by remember { mutableStateOf(0) }
                        val progNow = remember(ride.id, lootRevision) { metaStore.loadProgression() }
                        val rideLoot = remember(ride.id) {
                            de.trailscape.core.GameQuestsAndShop.computeRideLoot(
                                distanceKm = ride.stats.distanceKm,
                                ascentM = ride.stats.ascentM,
                                newTilesCount = 0,
                                before = progNow,
                            )
                        }
                        val claimableQuests = remember(ride.id, lootRevision) {
                            de.trailscape.core.GameQuestsAndShop.dailyQuestsFor(
                                date = java.time.LocalDate.now(),
                                rides = listOf(ride),
                                claimedIds = metaStore.claimedQuestIds(),
                            ).filter { it.completed && !it.claimed }
                        }
                        de.trailscape.app.ui.components.PostRideLootCard(
                            loot = rideLoot,
                            xpProgressBefore = progNow.levelProgress,
                            xpProgressAfter = progNow.levelProgress,
                            claimableQuests = claimableQuests,
                            onClaimQuest = { q ->
                                metaStore.claimQuest(q)
                                de.trailscape.app.indoor.IndoorGameAudio.playXpChime()
                                lootRevision++
                            },
                        )
                        RideZonesAndPowerCard(
                            powerZones = pZones,
                            hrZones = hZones,
                            powerCurve = pCurve,
                            newPrDurations = emptySet(),
                        )
                        RideNotesAndRpeCard(
                            meta = rideMeta,
                            bikes = bikes,
                            onMetaChange = { updated ->
                                rideMeta = updated
                                gearStore.saveRideMeta(ride.id, updated)
                            },
                        )
                    }
                    AllValues(
                        ride = ride,
                        load = load,
                        curves = curves,
                        analysis = analysis,
                        segmentViews = segmentViews,
                    )
                }

                // Ein wenig Luft unter dem letzten Element tut dem Daumen gut.
                Spacer(Modifier.height(ScreenPadding))
            }
        }
    }

    if (againOpen) {
        RideAgainSheet(
            options = againOptions,
            planned = ride.planned,
            onPick = pickAgain,
            onDismiss = { againOpen = false },
        )
    }

    if (confirmFlip) {
        PlanFlipConfirmDialog(
            toPlanned = !ride.planned,
            rideName = ride.name,
            onDismiss = { confirmFlip = false },
            onConfirm = {
                confirmFlip = false
                appViewModel.setRidePlanned(ride.id, !ride.planned)
            },
        )
    }
}

/**
 * Das Menue der Tour hinter ⋮ (docs/ux/seitenkarte.md, „Menü der Tour"): die
 * vier seltenen Handgriffe, jeder ausgeschrieben. „Löschen" steht zuletzt und
 * in der Fehlerfarbe; es fragt nicht nach, sondern bietet im Verlauf
 * „Rückgängig" an (siehe [deleteRideWithUndo]).
 *
 * @param canFlip ob sich die Tour in eine Planung umwandeln laesst (oder zurueck).
 */
@Composable
private fun RideDetailMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    planned: Boolean,
    canFlip: Boolean,
    isPinned: Boolean,
    onShowOnMap: () -> Unit,
    onRename: () -> Unit,
    onTogglePin: () -> Unit,
    onFlip: () -> Unit,
    onDelete: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.rides_detail_show_map_action)) },
            leadingIcon = { Icon(Icons.Filled.Map, contentDescription = null) },
            onClick = {
                onDismiss()
                onShowOnMap()
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.rides_detail_rename_action)) },
            leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
            onClick = {
                onDismiss()
                onRename()
            },
        )
        DropdownMenuItem(
            text = {
                Text(
                    stringResource(
                        if (isPinned) R.string.rides_familiar_unpin_action else R.string.rides_familiar_pin_action,
                    ),
                )
            },
            leadingIcon = {
                Icon(
                    if (isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                    contentDescription = null,
                )
            },
            onClick = {
                onDismiss()
                onTogglePin()
            },
        )
        if (canFlip) {
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(
                            if (planned) {
                                R.string.gpxplan_detail_to_ridden_action
                            } else {
                                R.string.gpxplan_detail_to_planned_action
                            },
                        ),
                    )
                },
                leadingIcon = { Icon(Icons.Filled.Route, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onFlip()
                },
            )
        }
        DropdownMenuItem(
            text = {
                Text(
                    text = stringResource(R.string.common_action_delete),
                    color = MaterialTheme.colorScheme.error,
                )
            },
            leadingIcon = {
                Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            },
            onClick = {
                onDismiss()
                onDelete()
            },
        )
    }
}

/**
 * Die gedaempfte Zeile unter dem Namen: `Dienstag, 23. September · 18:12`
 * (englisch `Tuesday 23 September · 18:12`), aus frueheren Jahren mit
 * Jahreszahl, und die Herkunft genau **einmal** — frueher stand „aus Health
 * Connect" hier *und* als Pille weiter unten. Datumsmuster aus `:core`
 * (`DateFormats.kt`); je Herkunft eine ganze Zeile als Ressource.
 *
 * „aus Health Connect", nicht „aus Samsung Health": Das `hc-`-Praefix vergibt
 * der Health-Connect-Import (`:core`, HealthSyncLogic.kt), unabhaengig davon,
 * welche App die Daten dort hineingeschrieben hat.
 */
internal fun rideDetailDateLine(
    at: LocalDateTime,
    today: LocalDate,
    planned: Boolean,
    fromHealthConnect: Boolean,
    language: AppLanguage,
): UiText {
    val date = if (at.year == today.year) formatWeekdayDate(at, language) else formatWeekdayDateYear(at, language)
    val time = formatTime(at, language)
    val id = when {
        planned && fromHealthConnect -> R.string.rides_detail_date_line_planned_health_connect
        planned -> R.string.rides_detail_date_line_planned
        fromHealthConnect -> R.string.rides_detail_date_line_health_connect
        else -> R.string.rides_detail_date_line
    }
    return UiText.Res(id, listOf(date, time))
}

// ---------------------------------------------------------------- Karten

/**
 * Karte mit der gefahrenen Spur, auf die Ausdehnung der Tour eingepasst.
 *
 * Benutzt dieselbe Karteninfrastruktur wie der Karten-Tab
 * ([MapViewHost]/[MapController]) — inklusive der festen Kartenfarben aus
 * `ui/map/MapColors.kt` fuer Spur und Start-/Zielpunkt, damit eine Tour hier
 * genauso aussieht wie dort. Warum die Karte keine Gesten annimmt, steht im
 * KDoc von [RideDetailScreen].
 */
@Composable
private fun RideMapCard(ride: Ride, style: MapStyle) {
    // Controller ohne `ride.id`-Schluessel merken: MapViewHost bindet ihn einmal
    // in `AndroidView.factory`, und im Tablet-Master-Detail wechselt `ride.id`
    // direkt an derselben Kartenflaeche.
    val controller = remember { MapController() }

    LaunchedEffect(controller, ride.id, ride.points.size) {
        controller.setTrack(ride.points)
        controller.setMarkers(startAndFinishMarkers(ride))
        val points = ride.points
        if (points.size >= 2) {
            controller.fitToPoints(points, MapFitPadding)
        } else {
            // Eine Tour aus einem einzigen Punkt hat keine Ausdehnung, aus der
            // sich ein Ausschnitt bilden liesse — dann einfach hinzoomen.
            points.firstOrNull()?.let {
                controller.moveTo(it.lat, it.lon, minZoom = SinglePointZoom, animate = false)
            }
        }
    }

    val description = stringResource(R.string.rides_detail_map_cd, ride.name)
    AtlasCard(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(MapHeight)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .semantics {
                    contentDescription = description
                },
        ) {
            MapViewHost(
                controller = controller,
                style = style,
                // Der eigene Standort gehoert auf die grosse Karte, nicht in
                // die Rueckschau auf eine gefahrene Tour.
                locationEnabled = false,
                onMapTap = { _, _ -> },
                modifier = Modifier.fillMaxSize(),
                gesturesEnabled = false,
            )
        }
    }
}

/**
 * Die vierteilige Zahlenzeile (Zieldesign `.stats3` mit vier Spalten):
 * Distanz, Dauer, Anstieg und Ø Puls als grosse Zahlen mit
 * Tabellenziffern ([MetricBlock]). Die Dauer steht als `h:mm` unter „Std." —
 * Fehlt die Herzfrequenz, steht „–", damit die Zeile immer vierteilig bleibt.
 * Auf schmalen Bildschirmen (360 dp) oder bei grosser Schrift (1,3×) bricht die
 * Zeile sauber in 2×2 um, damit kein Wert abgeschnitten wird.
 */
@Composable
private fun RideStatsRow(ride: Ride) {
    val stats = ride.stats
    val formats = LocalAppFormats.current
    val fontScale = LocalDensity.current.fontScale

    val kmValue = formats.km(stats.distanceKm)
    val kmLabel = stringResource(R.string.rides_detail_stat_km_label)
    val hoursValue = formatHoursMinutes(stats.durationS)
    val hoursLabel = stringResource(R.string.rides_detail_stat_hours_label)
    val ascentValue = "${stats.ascentM.roundToInt()}"
    val ascentLabel = stringResource(R.string.rides_detail_stat_elevation_label)
    val hrValue = stats.avgHrBpm?.toString() ?: "–"
    val hrLabel = stringResource(R.string.rides_detail_stat_avg_hr_label)

    DetailCard {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val fourAcross = maxWidth >= 420.dp || (maxWidth >= 340.dp && fontScale <= 1.15f)
            if (fourAcross) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MetricBlock(value = kmValue, unit = "", label = kmLabel, modifier = Modifier.weight(1f))
                    MetricBlock(value = hoursValue, unit = "", label = hoursLabel, modifier = Modifier.weight(1f))
                    MetricBlock(value = ascentValue, unit = "", label = ascentLabel, modifier = Modifier.weight(1f))
                    MetricBlock(value = hrValue, unit = "", label = hrLabel, modifier = Modifier.weight(1f))
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        MetricBlock(value = kmValue, unit = "", label = kmLabel, modifier = Modifier.weight(1f))
                        MetricBlock(value = hoursValue, unit = "", label = hoursLabel, modifier = Modifier.weight(1f))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        MetricBlock(value = ascentValue, unit = "", label = ascentLabel, modifier = Modifier.weight(1f))
                        MetricBlock(value = hrValue, unit = "", label = hrLabel, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/**
 * Der Klartext-Satz (Zieldesign `.note`): Akzent-Toenung
 * (`primaryContainer`/`onPrimaryContainer`), fetter Anfang, dann der Rest.
 * Bewusst keine [CoachCard]: Sie traegt eine Absender-Augenbraue, dieser Satz
 * braucht keinen Absender.
 */
@Composable
private fun RideNoteBox(note: RideNote) {
    val headline = note.headline.asString()
    val body = note.body.asString()
    AtlasCard(
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(headline) }
                append(" ")
                append(body)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(CardPadding),
        )
    }
}

// ---------------------------------------------------------------- Alle Werte

/**
 * Was „Alle Werte" aufklappt — alles, was vor dem Klartext-Umbau bereits auf
 * der Seite stand, nichts davon faellt weg: weitere Kennzahlen, Tempo- und
 * Pulskurve, die Coach-Auswertung und die Segmente. Jeder Abschnitt traegt
 * eine [Eyebrow] und entfaellt ganz, wenn ihm die Daten fehlen.
 */
@Composable
private fun AllValues(
    ride: Ride,
    load: RideLoad?,
    curves: RideCurves?,
    analysis: RideAnalysis?,
    segmentViews: List<SegmentEffortView>,
) {
    // Fuer die Wertebereiche der Kurven — `formatValue` ist kein Composable.
    val context = LocalContext.current
    val formats = LocalAppFormats.current
    Column(verticalArrangement = Arrangement.spacedBy(CardGap)) {
        DetailSection(title = stringResource(R.string.rides_detail_more_values_eyebrow)) {
            RideExtraFactsCard(ride)
        }

        val speed = curves?.speed
        val heartRate = curves?.heartRate
        if (speed != null || heartRate != null) {
            DetailSection(title = stringResource(R.string.rides_detail_curves_eyebrow)) {
                speed?.let {
                    DetailCard {
                        RideCurveChart(
                            title = stringResource(R.string.rides_detail_speed_chart_title),
                            curve = it,
                            lineColor = LocalSignalColors.current.accentBlue,
                            formatValue = { v -> context.getString(R.string.common_value_kmh, formats.decimal(v, 1)) },
                            filled = true,
                        )
                    }
                }
                heartRate?.let {
                    DetailCard {
                        RideCurveChart(
                            title = stringResource(R.string.rides_detail_hr_chart_title),
                            curve = it,
                            lineColor = MaterialTheme.colorScheme.primary,
                            formatValue = { v -> context.getString(R.string.common_value_bpm, "${v.roundToInt()}") },
                        )
                    }
                }
            }
        }

        RideAnalysisCard(
            load = load,
            decoupling = analysis?.decoupling,
            vo2max = analysis?.vo2max,
            powerMeasured = analysis?.powerMeasured == true,
        )

        if (segmentViews.isNotEmpty()) {
            DetailSection(title = stringResource(R.string.rides_detail_segments_eyebrow)) {
                SegmentsCard(views = segmentViews)
            }
        }
    }
}

/**
 * Die Kennzahlen, die nicht in der Zahlenzeile stehen: Fahrzeit (im
 * Unterschied zur Gesamtdauer dort), Ø Tempo, Abstieg und Max. Puls — und,
 * wo ein Leistungsmesser oder Trittfrequenzsensor mitgemessen hat (oder die
 * importierte GPX-Datei es mitbrachte), Ø Leistung und Ø Trittfrequenz.
 */
@Composable
private fun RideExtraFactsCard(ride: Ride) {
    val stats = ride.stats
    val sensoren = remember(ride.id, ride.points.size) { sensorMittelwerte(ride.points) }
    val formats = LocalAppFormats.current

    DetailCard {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Fact(
                stringResource(R.string.rides_detail_moving_time_label),
                stringResource(R.string.rides_detail_hours_value, formatHoursMinutes(stats.movingTimeS)),
            )
            Fact(
                label = stringResource(R.string.rides_detail_avg_speed_label),
                value = stats.avgSpeedKmh
                    ?.let { stringResource(R.string.common_value_kmh, formats.decimal(it, 1)) }
                    ?: "–",
            )
            Fact(
                stringResource(R.string.rides_detail_descent_label),
                stringResource(R.string.rides_detail_elevation_value, stats.descentM.roundToInt()),
            )
            stats.maxHrBpm?.let {
                Fact(
                    stringResource(R.string.rides_detail_max_hr_label),
                    stringResource(R.string.common_value_bpm, "$it"),
                )
            }
            sensoren.avgPowerW?.let {
                Fact(stringResource(R.string.ble_fact_avg_power), stringResource(R.string.ble_fact_power_value, it))
            }
            sensoren.avgCadenceRpm?.let {
                Fact(
                    stringResource(R.string.ble_fact_avg_cadence),
                    stringResource(R.string.ble_fact_cadence_value, it),
                )
            }
        }
    }
}

/**
 * Die Auswertung, soweit `:core` sie fuer **diese** Fahrt tragen kann:
 * Trainingslast (hier als Zahl samt Quelle — in der Liste steht nur das Wort),
 * Pe:Hr-Entkopplung und VO₂max aus gleichmaessigen Abschnitten, jeweils mit
 * ihrer Verlaesslichkeit. Faellt alles drei aus, entfaellt die Karte ganz.
 *
 * Die geteilte [CoachCard] aus `ui/components/` bringt ihre Augenbraue
 * „Coach" selbst mit — dieselbe Kennzeichnung wie auf „Heute" und „Training".
 */
@Composable
private fun RideAnalysisCard(
    load: RideLoad?,
    decoupling: DecouplingResult?,
    vo2max: Vo2MaxEstimate?,
    powerMeasured: Boolean = false,
) {
    val coreTexts = LocalCoreTexts.current
    val formats = LocalAppFormats.current
    val usableLoad = load?.takeIf { it.available }
    if (usableLoad == null && decoupling == null && vo2max == null) {
        return
    }

    CoachCard(modifier = Modifier.padding(top = SectionTopGap)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            usableLoad?.let { entry ->
                AnalysisEntry(
                    label = stringResource(R.string.rides_detail_load_label),
                    value = stringResource(
                        R.string.rides_detail_load_value,
                        entry.load.roundToInt(),
                        coreTexts.load.loadSource(entry.source),
                    ),
                    explanation = entry.note,
                    confidence = entry.confidence,
                )
            }

            decoupling?.let { result ->
                val percent = formats.decimal(result.decouplingPercent ?: 0.0, 1)
                AnalysisEntry(
                    label = stringResource(R.string.rides_detail_decoupling_label),
                    value = result.rating
                        ?.let { stringResource(R.string.rides_detail_decoupling_value_rated, percent, it) }
                        ?: stringResource(R.string.rides_detail_decoupling_value, percent),
                    explanation = stringResource(R.string.rides_detail_decoupling_body),
                    confidence = result.confidence,
                )
            }

            vo2max?.let { estimate ->
                AnalysisEntry(
                    label = stringResource(R.string.rides_detail_vo2max_label),
                    value = estimate.text(coreTexts),
                    explanation = if (powerMeasured) {
                        stringResource(R.string.ble_vo2max_explanation_measured)
                    } else {
                        stringResource(R.string.rides_detail_vo2max_body)
                    },
                    confidence = estimate.confidence,
                )
            }
        }
    }
}

/**
 * Die Segmente dieser Tour: je automatisch erkanntem Anstieg die Zeit dieser
 * Befahrung, die persoenliche Bestzeit, Platz und Rueckstand — alles aus der
 * lokalen Registry (`:core`, `RideSegments.kt`), nichts davon verlaesst das
 * Geraet. Eine **neue** Bestzeit traegt eine Pille „★ Neue Bestzeit".
 */
@Composable
private fun SegmentsCard(views: List<SegmentEffortView>) {
    DetailCard {
        Text(
            text = stringResource(R.string.rides_detail_segments_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        views.forEach { view ->
            Spacer(Modifier.height(16.dp))
            SegmentEffortEntry(view)
        }
    }
}

/** Ein Eintrag der Segmentkarte: Name, ggf. Bestzeit-Pille, Kennzahlenzeile. */
@Composable
private fun SegmentEffortEntry(view: SegmentEffortView) {
    Column {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = view.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (view.isNewBest) {
                // Bedeutung nicht allein ueber Farbe: Stern und Text tragen
                // sie auch in Graustufen.
                TagPill(
                    text = stringResource(R.string.rides_detail_segment_new_best_label),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Fact(stringResource(R.string.rides_detail_segment_time_label), formatDuration(view.timeS))
            Fact(stringResource(R.string.rides_detail_segment_best_label), formatDuration(view.bestTimeS))
            Fact(
                stringResource(R.string.rides_detail_segment_rank_label),
                stringResource(R.string.rides_detail_segment_rank_value, view.rank, view.effortCount),
            )
            Fact(
                label = stringResource(R.string.rides_detail_segment_gap_label),
                value = if (view.deltaToBestS <= 0) "–" else "+${view.deltaToBestS} s",
            )
            view.avgHr?.let {
                Fact(
                    stringResource(R.string.rides_detail_segment_avg_hr_label),
                    stringResource(R.string.common_value_bpm, "$it"),
                )
            }
        }
    }
}

// -------------------------------------------------------------- Bausteine

/**
 * Ein Abschnitt mit geteilter [Eyebrow] darueber — um [CardPadding]
 * eingerueckt, damit sie auf der Kante des Kartentexts steht (wie die
 * Monatsueberschriften der Liste).
 */
@Composable
private fun DetailSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(CardGap)) {
        Eyebrow(
            text = title,
            modifier = Modifier.padding(start = CardPadding, top = SectionTopGap),
        )
        content()
    }
}

/** Luft ueber einer Abschnitts-Augenbraue — trennt Abschnitte deutlicher als [CardGap]. */
private val SectionTopGap = 8.dp

/** Eine Karte der Detailansicht — ueberall dasselbe Innenmass im Atlas-Stil. */
@Composable
private fun DetailCard(content: @Composable ColumnScope.() -> Unit) {
    AtlasCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(CardPadding), content = content)
    }
}

/**
 * Ein Eintrag der Coach-Auswertung: die Zahl im [Fact]-Mass, darunter kurze
 * Erklaerung und wie belastbar sie ist — gedaempft in der Textfarbe der
 * Akzentflaeche, genau wie die Augenbraue der [CoachCard].
 */
@Composable
private fun AnalysisEntry(
    label: String,
    value: String,
    explanation: String,
    confidence: Confidence,
) {
    val muted = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
    Column {
        Fact(label = label, value = value)
        Text(
            text = explanation,
            style = MaterialTheme.typography.bodySmall,
            color = muted,
        )
        if (confidence != Confidence.NONE) {
            Text(
                text = stringResource(
                    R.string.rides_detail_confidence_label,
                    LocalCoreTexts.current.load.confidence(confidence),
                ),
                style = MaterialTheme.typography.labelSmall,
                color = muted,
            )
        }
    }
}

// ------------------------------------------------------------ Aufbereitung

/** Die fertig aufbereiteten Verlaeufe einer Tour. */
private data class RideCurves(
    val elevation: List<ElevationSample>,
    val speed: RideCurve?,
    val heartRate: RideCurve?,
)

/**
 * Bereitet Hoehen-, Tempo- und Pulsverlauf auf — auf [Dispatchers.Default],
 * nicht im Kompositionsdurchlauf: Eine Tagestour hat schnell zehntausende
 * Punkte, und jede der drei Rechnungen laeuft einmal ueber die ganze Liste.
 *
 * Die Hoehen-Stuetzstellen werden hier nur gebaut, um zu **entscheiden**, ob
 * ein Hoehenprofil ueberhaupt Daten haette; gezeichnet wird es aus den Punkten
 * (siehe `ui/map/ElevationProfile.kt`, das seine Stuetzstellen selbst merkt).
 * Das ist ein zusaetzlicher Durchlauf und trotzdem der bessere Handel: Die
 * Alternative waere ein leer gezeichnetes Diagramm mit Hinweistext.
 */
@Composable
private fun rememberRideCurves(ride: Ride): State<RideCurves?> = produceState<RideCurves?>(
    initialValue = null,
    ride.id,
    ride.points.size,
    ride.stats.avgHrBpm,
) {
    value = withContext(Dispatchers.Default) {
        RideCurves(
            elevation = buildElevationSamples(ride.points),
            speed = speedCurveKmh(ride.points),
            heartRate = heartRateCurve(ride.points),
        )
    }
}

/** Was `:core` an Auswertung fuer genau diese Tour hergibt. */
private data class RideAnalysis(
    val decoupling: DecouplingResult?,
    val vo2max: Vo2MaxEstimate?,
    /** Leistung vom Leistungsmesser statt geschaetzt (siehe `PhysicsEstimate.measured`). */
    val powerMeasured: Boolean = false,
)

/**
 * Rechnet Entkopplung und VO2max fuer diese eine Tour.
 *
 * Die Leistungsreihe wird hier aus der (ohnehin fuer diese Ansicht geladenen)
 * Volltour frisch gebaut: Die Trainingsauswertung haelt seit der Umstellung
 * auf Zusammenfassungen keine Leistungsreihen mehr im Speicher — ihre
 * [RideLoad]-Objekte tragen nur noch Kennzahlen (siehe `:core`,
 * `RideLoadFacts.kt`). Der eine Aufbau fuer die eine offene Tour ist billig
 * und laeuft auf `Dispatchers.Default`. Ohne Leistungsreihe (zu wenige
 * Punkte, keine Zeitstempel, kein Hoehenprofil) gibt es nichts zu rechnen;
 * nicht berechenbare Ergebnisse werden zu `null` und der Abschnitt entfaellt.
 *
 * @param eftpW die FTP der aktuellen Lastskala (`insights.eftp.watts`), damit
 *   die hier gezeigte Analyse zur selben Skala gehoert wie die Trainingslast.
 */
@Composable
private fun rememberRideAnalysis(
    ride: Ride,
    profile: TrainingProfile,
    eftpW: Double,
    texts: CoreTexts = LocalCoreTexts.current,
): State<RideAnalysis?> = produceState<RideAnalysis?>(
    initialValue = null,
    ride.id,
    ride.points.size,
    profile,
    eftpW,
    texts,
) {
    value = withContext(Dispatchers.Default) {
        val estimate = computePhysicsEstimate(
            buildRideSeries(ride.points, profile),
            profile,
            eftpW = eftpW,
            texts = texts,
        )
        if (!estimate.available) {
            RideAnalysis(decoupling = null, vo2max = null)
        } else {
            val decoupling = computeDecoupling(estimate, profile, texts)
            val vo2max = estimateVo2MaxFromSegments(
                extractSteadySegments(estimate.series, profile),
                profile,
                texts,
            )
            RideAnalysis(
                decoupling = decoupling.takeIf { it.available },
                vo2max = vo2max.takeIf { it.available },
                powerMeasured = estimate.measured,
            )
        }
    }
}

/**
 * Start- und Zielpunkt — dieselben Marker wie auf dem Karten-Screen.
 *
 * Start ist ein einfacher Punkt, **Ziel eine Zielscheibe**: derselbe Punkt,
 * umschlossen von einem Ring. Vorher unterschieden sich beide ausschliesslich
 * durch die Farbe (gruen gegen rot) bei gleicher Form und gleicher Groesse —
 * der Lehrbuchfall dessen, was der Leitfaden verbietet: Bedeutung allein ueber
 * Farbe. Wer rot und gruen nicht auseinanderhaelt — und das sind rund acht
 * Prozent der Maenner —, sah zwei identische Punkte und wusste nicht, wo die
 * Tour begann.
 *
 * Die Probe des Leitfadens ist, den Bildschirm in Graustufen zu denken. Punkt
 * gegen Punkt-im-Ring haelt ihr stand; die Farbe bleibt daneben als zweites,
 * schnelleres Signal bestehen.
 */
private fun startAndFinishMarkers(ride: Ride): List<MapMarker> {
    if (ride.points.size < 2) {
        return emptyList()
    }
    val first = ride.points.first()
    val last = ride.points.last()
    return buildList {
        add(MapMarker(first.lat, first.lon, GravelGreen.toArgb(), radius = 7f))
        addAll(finishMarkers(last.lat, last.lon))
    }
}

/**
 * Der Zielpunkt als Zielscheibe: ein gefuellter Kern und ein Ring darum.
 *
 * Zwei Eintraege derselben [MapMarker]-Pipeline statt eines neuen Symbol-Layers
 * — die vorhandene `CircleLayer`-Kette kann Radius und Ringform bereits (siehe
 * `MapMarker.filled`), es braucht also weder ein Bild-Asset noch eine zweite
 * Ebene.
 */
internal fun finishMarkers(lat: Double, lon: Double): List<MapMarker> = listOf(
    MapMarker(lat, lon, RecordRed.toArgb(), radius = 4f),
    MapMarker(lat, lon, RecordRed.toArgb(), radius = 9f, filled = false),
)

/**
 * Hoehe der eingebetteten Karte. Fest, weil sie in einer scrollbaren Spalte
 * liegt (siehe KDoc von [RideDetailScreen]); hoch genug, damit auch eine
 * langgezogene Tour als Form erkennbar bleibt.
 */
private val MapHeight = 200.dp

/**
 * Rand der Kamerafahrt in Pixeln. Deutlich schmaler als der Standardwert des
 * Karten-Screens: Der ist fuer eine bildschirmfuellende Karte mit Panels davor
 * gedacht und wuerde bei 240 dp Hoehe fast die ganze Flaeche wegnehmen.
 */
private val MapFitPadding = MapPadding(left = 32, top = 32, right = 32, bottom = 32)

/** Zoomstufe fuer eine Tour, die nur aus einem einzigen Punkt besteht. */
private const val SinglePointZoom = 14.0
