package de.trailscape.app.ui.indoor

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.trailscape.app.R
import de.trailscape.app.i18n.LocalAppFormats
import de.trailscape.app.ui.components.AtlasCard
import de.trailscape.app.ui.components.Eyebrow
import de.trailscape.app.ui.components.LocalFloatingNavigationBarSpace
import de.trailscape.app.ui.components.NoticeBox
import de.trailscape.app.ui.components.PillSegments
import de.trailscape.app.ui.components.RouteCard
import de.trailscape.app.ui.components.ScreenHeader
import de.trailscape.app.ui.components.SectionEyebrow
import de.trailscape.app.ui.components.SettingsAction
import de.trailscape.app.ui.components.TrailscapePrimaryButton
import de.trailscape.app.ui.components.TrailscapeSecondaryButton
import de.trailscape.app.ui.components.TwoPaneLayout
import de.trailscape.app.ui.theme.LocalSignalColors
import de.trailscape.app.ui.theme.LocalWindowLayoutClass
import de.trailscape.app.ui.theme.TabletCardGap
import de.trailscape.app.ui.theme.TabletScreenPadding
import de.trailscape.app.ui.theme.useNavigationRail
import de.trailscape.app.ui.theme.useTwoPaneLayout
import de.trailscape.core.FamiliarRouteGroup
import de.trailscape.core.garage.GarageCatalog
import de.trailscape.core.indoor.IndoorMode
import de.trailscape.core.indoor.catalog.CatalogRider
import de.trailscape.core.indoor.catalog.estimateCatalogRideSeconds

/** Schrittweite der Vergleichsleistung in Watt. */
private const val GHOST_WATTS_STEP = 10

/** Grenzen der Vergleichsleistung (wie im ViewModel). */
private const val GHOST_WATTS_MIN = 30
private const val GHOST_WATTS_MAX = 1000

/**
 * # Startseite des Indoor-Trainings (docs/indoor/app.md, „Nutzerfluss")
 *
 * Ein offensichtlicher Hauptweg von oben nach unten:
 *
 *  1. **Trainer** — Status mit direktem „Koppeln" bzw. „Ändern" (fuehrt auf
 *     die Nebenseite [IndoorPairScreen]); Bluetooth aus oder fehlende
 *     Berechtigung stehen hier, nicht erst beim Start der Fahrt.
 *  2. Die Karte **Training des Tages**, wenn es eins gibt (eigener Knopf).
 *  3. **Optionen** (Fahrweise, Mitfahrer) — eingeklappt mit dem gewaehlten
 *     Stand in einer Zeile.
 *  4. **Eine Streckenliste**: deine Strecken und die bekannten Strecken
 *     untereinander, jede mit Status („Bereit", „Herunterladen · 77 MB",
 *     „Laedt · 45 %", „Wird einmal vorbereitet").
 *  5. Unten fest: ein Satz, was noch fehlt, mit dem Knopf, der es behebt
 *     (Koppeln, Herunterladen, Fortsetzen, Abbrechen), und der grosse Knopf
 *     **„Fahren"** — nur aktiv, wenn alles bereit ist ([indoorCanRide]).
 *
 * ## Genau eine Hauptaktion
 * Schlaegt die Karte „Einheit des Tages" etwas zum Losfahren vor und ist in
 * der Liste noch nichts gewaehlt, ist ihr Knopf die Hauptaktion: Unten
 * entfallen dann der (sonst ausgegraute) Knopf „Fahren" und der Satz „Wähle
 * oben eine Strecke." — er widerspraeche der Karte. Sobald eine Strecke
 * gewaehlt ist, steht unten wieder „Fahren" fuer diese Strecke, und der Knopf
 * der Karte tritt getoent zurueck.
 *
 * Technisches (Fahrgefuehl, Tageszeit, Diagnose, Strecken auf dem Geraet,
 * Liste aktualisieren) liegt hinter dem Zahnrad ([onOpenSettings]).
 * Zustandslos: jede Wahl geht als Rueckruf nach oben.
 *
 * [onGhostChange] bekommt bei „Frühere Fahrt" ein `PastRide` mit leerem Label
 * — das ViewModel setzt Namen und Datum selbst.
 *
 * ## Als Tab
 * Im Tab „Indoor" (`IndoorTabScreen.kt`) ist diese Seite die Sicht
 * „Strecken": [onBack] ist dann `null` (kein Zurueck-Pfeil), [title] der Name
 * des Tabs, [headerExtra] traegt die Segmente, und das Zahnrad
 * ([onOpenSettings]) oeffnet die eine Einstellungsseite der App. Daneben
 * steht dann das Symbol der Garage ([onOpenGarage]).
 */
@Composable
fun IndoorHomeScreen(
    route: IndoorRouteUi,
    pair: IndoorPairUi,
    trainerIssue: IndoorTrainerIssue?,
    onSelect: (IndoorRouteOption) -> Unit,
    onModeChange: (IndoorMode) -> Unit,
    onGhostChange: (IndoorGhostOption) -> Unit,
    onRide: () -> Unit,
    onBack: (() -> Unit)?,
    onOpenPair: () -> Unit,
    onOpenSettings: () -> Unit,
    catalog: IndoorCatalogUi = IndoorCatalogUi(emptyList()),
    onCatalogDownload: (String) -> Unit = {},
    onCatalogCancel: (String) -> Unit = {},
    onCatalogDiscard: (String) -> Unit = {},
    day: IndoorDayUi? = null,
    onDayRide: () -> Unit = {},
    onDayNext: () -> Unit = {},
    onDayGenerated: () -> Unit = {},
    onDayPath: (IndoorDayPath) -> Unit = {},
    initialOptionsOpen: Boolean = false,
    initialCatalogOpen: Boolean = false,
    catalogExtras: IndoorCatalogExtras = IndoorCatalogExtras(),
    initialCatalogFilterOpen: Boolean = false,
    initialCatalogDetailId: String? = null,
    title: String = stringResource(R.string.indoor_app_route_title),
    headerExtra: (@Composable () -> Unit)? = null,
    onOpenGarage: (() -> Unit)? = null,
    onLoadPreview: (suspend (String) -> List<Float>)? = null,
    selectedPacer: de.trailscape.core.indoor.PacerTier? = null,
    onSelectPacer: ((de.trailscape.core.indoor.PacerTier?) -> Unit)? = null,
    onOpenWorkoutLibrary: (() -> Unit)? = null,
    riderProgression: de.trailscape.core.indoor.RiderProgression? = null,
    selectedWorkoutTitle: String? = null,
    equippedBikeId: String? = null,
    onEquipRecommendedBike: ((GarageCatalog.BikeSpec) -> Unit)? = null,
    familiarGroups: List<FamiliarRouteGroup> = emptyList(),
    pinnedRideIds: Set<String> = emptySet(),
    rides: List<de.trailscape.core.RideInfo> = emptyList(),
    onProgressionChanged: ((de.trailscape.core.indoor.RiderProgression) -> Unit)? = null,
    onAvatarChanged: ((de.trailscape.core.garage.RiderAvatar) -> Unit)? = null,
) {
    val lang = LocalAppFormats.current.language.tag
    val readiness = indoorRouteReadiness(
        route = route,
        catalog = catalog,
        testWorldName = stringResource(R.string.indoor_app_route_testworld_title),
        nameOf = { it.name.pick(lang) },
    )
    val canRide = indoorCanRide(trainerIssue, route, readiness)
    // Die Tageskarte traegt die Hauptaktion, solange unten nichts gewaehlt ist.
    val dayLeads = readiness == IndoorRouteReadiness.NoRoute && (day as? IndoorDayUi.Offer)?.startable == true
    val layoutClass = LocalWindowLayoutClass.current
    val twoPane = useTwoPaneLayout(layoutClass)
    val showSettingsInHeader = onBack != null || !useNavigationRail(layoutClass)
    val familiarByRideId = remember(familiarGroups) {
        buildMap {
            for (g in familiarGroups) {
                for (id in g.rideIds) put(id, g)
            }
        }
    }
    val ownOptions = remember(route.options, familiarByRideId, pinnedRideIds) {
        route.options
            .filter { it !is IndoorRouteOption.Catalog }
            .sortedBy { opt ->
                when (opt) {
                    IndoorRouteOption.TestWorld -> 0
                    is IndoorRouteOption.Generated -> 1
                    is IndoorRouteOption.Saved -> {
                        val isPinned = opt.rideId in pinnedRideIds || familiarByRideId[opt.rideId]?.isPinned == true
                        val isFamiliar = opt.rideId in familiarByRideId
                        when {
                            isPinned -> 2
                            isFamiliar -> 3
                            else -> 4
                        }
                    }
                    is IndoorRouteOption.Catalog -> 5
                }
            }
    }
    val bikeRecommendation = remember(route.selected, catalog.items, equippedBikeId) {
        routeBikeRecommendation(route.selected, catalog, equippedBikeId)
    }
    val actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        if (onOpenGarage != null) {
            IconButton(onClick = onOpenGarage) {
                Icon(Icons.Outlined.Palette, contentDescription = stringResource(R.string.garage_home_cd))
            }
        }
        if (showSettingsInHeader) {
            if (onBack == null) {
                SettingsAction(onClick = onOpenSettings)
            } else {
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.indoor_app_home_settings_cd))
                }
            }
        }
    }

    if (twoPane) {
        val systemBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val bottomSpace = maxOf(LocalFloatingNavigationBarSpace.current, systemBottom)
        val filter by CatalogBrowseSession.filter.collectAsState()
        val rows = remember(catalog.items, catalogExtras) { catalogRows(catalog.items, catalogExtras) }
        val shown = remember(rows, filter, lang) { rows.filteredBy(filter) { it.item.name.pick(lang) } }
        var detailId by rememberSaveable { mutableStateOf(initialCatalogDetailId) }

        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(bottom = bottomSpace)
                    .padding(start = TabletScreenPadding, top = TabletScreenPadding, end = TabletScreenPadding),
                verticalArrangement = Arrangement.spacedBy(TabletCardGap),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScreenHeader(
                        title = title,
                        backLabel = if (onBack != null) stringResource(R.string.indoor_app_action_back) else null,
                        onBack = onBack,
                        actions = actions,
                    )
                    headerExtra?.invoke()
                }
                TwoPaneLayout(
                    primaryWeight = 0.45f,
                    gap = TabletCardGap,
                    modifier = Modifier.weight(1f),
                    primary = {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                SectionEyebrow(stringResource(R.string.indoor_app_home_trainer_eyebrow), first = true)
                                TrainerCard(pair = pair, issue = trainerIssue, onOpenPair = onOpenPair)
                                if (riderProgression != null && onSelectPacer != null && onOpenWorkoutLibrary != null) {
                                    ZwiftHomeHubCard(
                                        progression = riderProgression,
                                        selectedPacer = selectedPacer,
                                        selectedWorkoutTitle = selectedWorkoutTitle,
                                        onSelectPacer = onSelectPacer,
                                        onOpenWorkouts = onOpenWorkoutLibrary,
                                        rides = rides,
                                        familiarGroups = familiarGroups,
                                        onProgressionChanged = onProgressionChanged,
                                        onAvatarChanged = onAvatarChanged,
                                    )
                                }
                                day?.let {
                                    SectionEyebrow(stringResource(R.string.indoor_app_day_eyebrow))
                                    IndoorDayCard(
                                        ui = it,
                                        onRide = { onDayRide() },
                                        onNext = onDayNext,
                                        onRideGenerated = onDayGenerated,
                                        onPathChange = onDayPath,
                                        primary = dayLeads,
                                        showEyebrow = false,
                                    )
                                }
                                OptionsCard(
                                    route = route,
                                    onModeChange = onModeChange,
                                    onGhostChange = onGhostChange,
                                    initiallyOpen = initialOptionsOpen,
                                    selectedPacer = selectedPacer,
                                    onSelectPacer = onSelectPacer,
                                    onOpenWorkoutLibrary = onOpenWorkoutLibrary,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                            }
                            if (!(dayLeads && trainerIssue == null)) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (bikeRecommendation != null && onEquipRecommendedBike != null) {
                                        BikeRecommendationCard(
                                            recommendation = bikeRecommendation,
                                            onEquip = onEquipRecommendedBike,
                                        )
                                    }
                                    ReadinessLines(
                                        trainerIssue = trainerIssue,
                                        readiness = readiness,
                                        showNoRoute = !dayLeads,
                                        twoPane = true,
                                        onOpenPair = onOpenPair,
                                        onDownload = onCatalogDownload,
                                        onCancel = onCatalogCancel,
                                        onDiscard = onCatalogDiscard,
                                    )
                                    if (!dayLeads) {
                                        TrailscapePrimaryButton(
                                            onClick = onRide,
                                            enabled = canRide,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp))
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(stringResource(R.string.indoor_app_home_ride_action), style = MaterialTheme.typography.titleMedium)
                                        }
                                    }
                                }
                            }
                        }
                    },
                    secondary = {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(TabletCardGap),
                            verticalArrangement = Arrangement.spacedBy(TabletCardGap),
                        ) {
                            item(span = { GridItemSpan(2) }) {
                                SectionEyebrow(stringResource(R.string.indoor_app_route_tab_own), first = true)
                            }
                            items(ownOptions, key = { it.key }) { option ->
                                val fam = (option as? IndoorRouteOption.Saved)?.let { familiarByRideId[it.rideId] }
                                val pinned = (option as? IndoorRouteOption.Saved)?.let {
                                    it.rideId in pinnedRideIds || fam?.isPinned == true
                                } == true
                                OwnRouteCard(
                                    option = option,
                                    selected = route.selected?.key == option.key,
                                    rider = catalogExtras.rider,
                                    catalog = catalog,
                                    onLoadPreview = onLoadPreview,
                                    onSelect = { onSelect(option) },
                                    familiarCount = fam?.totalCount ?: 0,
                                    isPinned = pinned,
                                    completedRoutes = riderProgression?.completedRoutes.orEmpty(),
                                )
                            }
                            if (route.loadingOptions) {
                                item(span = { GridItemSpan(2) }) {
                                    Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                    }
                                }
                            } else if (ownOptions.size <= 1) {
                                item(span = { GridItemSpan(2) }) {
                                    MutedText(stringResource(R.string.indoor_app_route_no_saved))
                                }
                            }
                            item(span = { GridItemSpan(2) }) {
                                SectionEyebrow(stringResource(R.string.indoor_app_route_tab_catalog))
                            }
                            item(span = { GridItemSpan(2) }) {
                                MutedText(stringResource(R.string.indoor_app_catalog_intro))
                            }
                            indoorCatalogGridItems(
                                catalog = catalog,
                                rows = rows,
                                shown = shown,
                                filter = filter,
                                selectedKey = route.selected?.key,
                                onSelect = onSelect,
                                onOpenDetail = { detailId = it },
                                initialFilterOpen = initialCatalogFilterOpen,
                                completedRoutes = riderProgression?.completedRoutes.orEmpty(),
                            )
                        }
                    },
                )
            }
        }
        val detail = rows.firstOrNull { it.item.id == detailId }
        if (detail != null) {
            CatalogDetailDialog(
                row = detail,
                selected = route.selected?.key == "catalog:${detail.item.id}",
                canRide = trainerIssue == null && pair.canContinue,
                onSelect = onSelect,
                onRide = onRide,
                onDownload = onCatalogDownload,
                onCancel = onCatalogCancel,
                onDiscard = onCatalogDiscard,
                onDismiss = { detailId = null },
                equippedBikeId = equippedBikeId,
                onEquipRecommendedBike = onEquipRecommendedBike,
            )
        }
        return
    }

    IndoorPage(
        title = title,
        onBack = onBack,
        headerExtra = headerExtra,
        actions = actions,
        // Mit der Tageskarte als Hauptaktion bleibt unten nur, was am Trainer fehlt.
        bottomBar = if (dayLeads && trainerIssue == null) null else {
            {
                if (bikeRecommendation != null && onEquipRecommendedBike != null) {
                    BikeRecommendationCard(
                        recommendation = bikeRecommendation,
                        onEquip = onEquipRecommendedBike,
                    )
                }
                ReadinessLines(
                    trainerIssue = trainerIssue,
                    readiness = readiness,
                    showNoRoute = !dayLeads,
                    twoPane = false,
                    onOpenPair = onOpenPair,
                    onDownload = onCatalogDownload,
                    onCancel = onCatalogCancel,
                    onDiscard = onCatalogDiscard,
                )
                if (!dayLeads) {
                    TrailscapePrimaryButton(
                        onClick = onRide,
                        enabled = canRide,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.indoor_app_home_ride_action), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        },
    ) {
        SectionEyebrow(stringResource(R.string.indoor_app_home_trainer_eyebrow), first = true)
        TrainerCard(pair = pair, issue = trainerIssue, onOpenPair = onOpenPair)

        if (riderProgression != null && onSelectPacer != null && onOpenWorkoutLibrary != null) {
            ZwiftHomeHubCard(
                progression = riderProgression,
                selectedPacer = selectedPacer,
                selectedWorkoutTitle = selectedWorkoutTitle,
                onSelectPacer = onSelectPacer,
                onOpenWorkouts = onOpenWorkoutLibrary,
                rides = rides,
                familiarGroups = familiarGroups,
                onProgressionChanged = onProgressionChanged,
                onAvatarChanged = onAvatarChanged,
            )
        }

        // Training des Tages: eine passende Strecke ohne weitere Auswahl.
        day?.let {
            SectionEyebrow(stringResource(R.string.indoor_app_day_eyebrow))
            IndoorDayCard(
                ui = it,
                onRide = { onDayRide() },
                onNext = onDayNext,
                onRideGenerated = onDayGenerated,
                onPathChange = onDayPath,
                primary = dayLeads,
                showEyebrow = false,
            )
        }

        OptionsCard(
            route = route,
            onModeChange = onModeChange,
            onGhostChange = onGhostChange,
            initiallyOpen = initialOptionsOpen,
            selectedPacer = selectedPacer,
            onSelectPacer = onSelectPacer,
            onOpenWorkoutLibrary = onOpenWorkoutLibrary,
        )

        SectionEyebrow(stringResource(R.string.indoor_app_route_tab_own))
        ownOptions.forEach { option ->
            val fam = (option as? IndoorRouteOption.Saved)?.let { familiarByRideId[it.rideId] }
            val pinned = (option as? IndoorRouteOption.Saved)?.let {
                it.rideId in pinnedRideIds || fam?.isPinned == true
            } == true
            OwnRouteCard(
                option = option,
                selected = route.selected?.key == option.key,
                rider = catalogExtras.rider,
                catalog = catalog,
                onLoadPreview = onLoadPreview,
                onSelect = { onSelect(option) },
                familiarCount = fam?.totalCount ?: 0,
                isPinned = pinned,
                completedRoutes = riderProgression?.completedRoutes.orEmpty(),
            )
        }
        if (route.loadingOptions) {
            Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            }
        } else if (ownOptions.size <= 1) {
            MutedText(
                text = stringResource(R.string.indoor_app_route_no_saved),
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }

        // Bekannte Strecken: eingeklappt, damit die Seite kurz bleibt — offen, sobald eine davon gewaehlt ist.
        val catalogSelected = route.selected is IndoorRouteOption.Catalog
        var catalogOpen by rememberSaveable { mutableStateOf(catalogSelected || initialCatalogOpen) }
        AtlasCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { catalogOpen = !catalogOpen }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Eyebrow(stringResource(R.string.indoor_app_route_tab_catalog))
                    Text(
                        text = if (catalog.items.isEmpty()) {
                            stringResource(R.string.indoor_app_catalog_intro)
                        } else {
                            pluralStringResource(R.plurals.indoor_app_home_catalog_summary, catalog.items.size, catalog.items.size)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Icon(
                    if (catalogOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (catalogOpen || catalogSelected) {
            MutedText(stringResource(R.string.indoor_app_catalog_intro))
            IndoorCatalogList(
                catalog = catalog,
                selectedKey = route.selected?.key,
                onSelect = onSelect,
                extras = catalogExtras,
                canRide = trainerIssue == null && pair.canContinue,
                onRide = onRide,
                onDownload = onCatalogDownload,
                onCancel = onCatalogCancel,
                onDiscard = onCatalogDiscard,
                initialFilterOpen = initialCatalogFilterOpen,
                initialDetailId = initialCatalogDetailId,
                equippedBikeId = equippedBikeId,
                onEquipRecommendedBike = onEquipRecommendedBike,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Trainer
// ---------------------------------------------------------------------------

@Composable
private fun TrainerCard(pair: IndoorPairUi, issue: IndoorTrainerIssue?, onOpenPair: () -> Unit) {
    val signals = LocalSignalColors.current
    val usingPowerMeter = pair.trainerName == null && pair.usePowerMeterAsTrainer && pair.pairedPowerMeterName != null
    val name = pair.trainerName ?: pair.pairedPowerMeterName.orEmpty()
    data class Look(val icon: ImageVector, val tint: Color, val title: String, val body: String, val action: String, val strong: Boolean)
    val look = when {
        pair.demoTrainer -> Look(
            Icons.AutoMirrored.Filled.DirectionsBike, MaterialTheme.colorScheme.primary,
            stringResource(R.string.indoor_app_home_trainer_demo_title),
            stringResource(R.string.indoor_app_home_trainer_demo_body),
            stringResource(R.string.indoor_app_home_trainer_change_action), strong = false,
        )
        issue == IndoorTrainerIssue.NOT_PAIRED -> Look(
            Icons.Filled.Warning, signals.warning,
            stringResource(R.string.indoor_app_home_trainer_missing_title),
            stringResource(R.string.indoor_app_home_trainer_missing_body),
            stringResource(R.string.indoor_app_home_trainer_pair_action), strong = true,
        )
        issue == IndoorTrainerIssue.BLUETOOTH_OFF -> Look(
            Icons.Filled.BluetoothDisabled, signals.warning,
            stringResource(R.string.indoor_app_home_trainer_bt_off_title),
            stringResource(R.string.indoor_app_home_trainer_bt_off_body, name),
            stringResource(R.string.indoor_app_home_trainer_fix_action), strong = true,
        )
        issue == IndoorTrainerIssue.NO_PERMISSION -> Look(
            Icons.Filled.BluetoothDisabled, signals.warning,
            stringResource(R.string.indoor_app_home_trainer_permission_title),
            stringResource(R.string.indoor_app_home_trainer_permission_body, name),
            stringResource(R.string.indoor_app_home_trainer_fix_action), strong = true,
        )
        usingPowerMeter -> Look(
            Icons.Filled.CheckCircle, signals.good, name,
            stringResource(R.string.indoor_app_home_trainer_power_meter_body),
            stringResource(R.string.indoor_app_home_trainer_change_action), strong = false,
        )
        else -> Look(
            Icons.Filled.CheckCircle, signals.good, name,
            stringResource(R.string.indoor_app_home_trainer_paired_body),
            stringResource(R.string.indoor_app_home_trainer_change_action), strong = false,
        )
    }
    AtlasCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = look.action, onClick = onOpenPair),
    ) {
        Row(
            modifier = Modifier.padding(IndoorCardPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(look.icon, contentDescription = null, tint = look.tint, modifier = Modifier.size(28.dp))
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = look.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                Text(
                    text = look.body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!pair.demoTrainer && issue == null && pair.shifterName != null) {
                    Text(
                        text = stringResource(R.string.indoor_app_home_trainer_shifter, pair.shifterName),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (look.strong) {
                TrailscapeSecondaryButton(onClick = onOpenPair) { Text(look.action) }
            } else {
                TextButton(onClick = onOpenPair) { Text(look.action) }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Was fehlt (unten ueber „Fahren")
// ---------------------------------------------------------------------------

@Composable
private fun ReadinessLines(
    trainerIssue: IndoorTrainerIssue?,
    readiness: IndoorRouteReadiness,
    showNoRoute: Boolean,
    twoPane: Boolean,
    onOpenPair: () -> Unit,
    onDownload: (String) -> Unit,
    onCancel: (String) -> Unit,
    onDiscard: (String) -> Unit,
) {
    val formats = LocalAppFormats.current
    if (trainerIssue != null) {
        StatusLine(
            text = stringResource(
                when (trainerIssue) {
                    IndoorTrainerIssue.NOT_PAIRED -> R.string.indoor_app_home_need_trainer
                    IndoorTrainerIssue.BLUETOOTH_OFF -> R.string.indoor_app_home_need_bluetooth
                    IndoorTrainerIssue.NO_PERMISSION -> R.string.indoor_app_home_need_permission
                },
            ),
            warning = true,
        ) {
            TrailscapeSecondaryButton(onClick = onOpenPair) {
                Text(
                    stringResource(
                        if (trainerIssue == IndoorTrainerIssue.NOT_PAIRED) {
                            R.string.indoor_app_home_trainer_pair_action
                        } else {
                            R.string.indoor_app_home_trainer_fix_action
                        },
                    ),
                )
            }
        }
    }
    when (readiness) {
        IndoorRouteReadiness.NoRoute -> if (showNoRoute) {
            StatusLine(
                stringResource(
                    if (twoPane) R.string.indoor_app_home_need_route_side else R.string.indoor_app_home_need_route,
                ),
            )
        }
        is IndoorRouteReadiness.Ready -> {
            val update = readiness.update
            if (update == null) {
                if (trainerIssue == null) StatusLine(stringResource(R.string.indoor_app_home_ready, readiness.name), good = true)
            } else {
                StatusLine(stringResource(R.string.indoor_app_home_update, readiness.name), stacked = true) {
                    TrailscapeSecondaryButton(onClick = { onDownload(update.id) }) {
                        Text(
                            if (update.packageBytes > 0) {
                                stringResource(R.string.indoor_app_catalog_update, formats.indoorBytes(update.packageBytes))
                            } else {
                                stringResource(R.string.indoor_app_catalog_update_unknown)
                            },
                        )
                    }
                }
            }
        }
        is IndoorRouteReadiness.NeedsPreparing -> StatusLine(stringResource(R.string.indoor_app_home_ready_prepare, readiness.name))
        is IndoorRouteReadiness.Catalog -> CatalogLines(readiness, onDownload, onCancel, onDiscard)
    }
}

@Composable
private fun CatalogLines(
    readiness: IndoorRouteReadiness.Catalog,
    onDownload: (String) -> Unit,
    onCancel: (String) -> Unit,
    onDiscard: (String) -> Unit,
) {
    val formats = LocalAppFormats.current
    val item = readiness.item
    val name = readiness.name
    when (val s = item.state) {
        IndoorCatalogState.NotLoaded -> StatusLine(
            if (item.packageBytes > 0) {
                stringResource(R.string.indoor_app_home_need_download, name, formats.indoorBytes(item.packageBytes))
            } else {
                stringResource(R.string.indoor_app_home_need_download_unknown, name)
            },
        ) {
            TrailscapeSecondaryButton(onClick = { onDownload(item.id) }) { Text(stringResource(R.string.indoor_app_home_download_action)) }
        }
        is IndoorCatalogState.Paused -> {
            StatusLine(stringResource(R.string.indoor_app_home_paused, name), stacked = true) {
                TextButton(onClick = { onDiscard(item.id) }) { Text(stringResource(R.string.indoor_app_catalog_discard)) }
                TrailscapeSecondaryButton(onClick = { onDownload(item.id) }) { Text(stringResource(R.string.indoor_app_catalog_resume)) }
            }
            CatalogProgressLine(s.doneBytes, s.totalBytes, indeterminate = false)
        }
        is IndoorCatalogState.Downloading -> {
            StatusLine(stringResource(R.string.indoor_app_home_downloading, name)) {
                TextButton(onClick = { onCancel(item.id) }, enabled = !s.cancelling) {
                    Text(stringResource(if (s.cancelling) R.string.indoor_app_catalog_cancelling else R.string.indoor_app_action_cancel))
                }
            }
            CatalogProgressLine(s.doneBytes, s.totalBytes, indeterminate = s.totalBytes <= 0)
        }
        IndoorCatalogState.Installing -> {
            StatusLine(stringResource(R.string.indoor_app_home_installing, name))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        is IndoorCatalogState.Failed -> {
            NoticeBox(
                icon = when (s.reason) {
                    IndoorCatalogFailure.OFFLINE -> Icons.Filled.CloudOff
                    IndoorCatalogFailure.NOT_AVAILABLE -> Icons.Filled.Info
                    else -> Icons.Filled.Warning
                },
                color = if (s.reason == IndoorCatalogFailure.NOT_AVAILABLE) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                title = name,
                text = listOfNotNull(
                    catalogFailureText(s.reason),
                    if (s.installed) stringResource(R.string.indoor_app_catalog_failed_keeps_old) else null,
                ).joinToString(" "),
                action = {
                    TextButton(onClick = { onDownload(item.id) }) {
                        Text(stringResource(if (s.doneBytes > 0) R.string.indoor_app_catalog_resume else R.string.indoor_app_action_retry))
                    }
                },
            )
            if (s.reason != IndoorCatalogFailure.NOT_AVAILABLE) TechnicalDetail(s.detail)
        }
        // Bereit und neue Fassung behandelt indoorRouteReadiness als Ready.
        IndoorCatalogState.Ready, is IndoorCatalogState.UpdateAvailable -> Unit
    }
}

/**
 * Ein Satz ueber „Fahren", rechts optional der Knopf, der ihn behebt.
 *
 * @param stacked die Knoepfe stehen in einer eigenen Zeile unter dem Satz —
 *   fuer zwei Knoepfe oder einen langen („Aktualisieren (114 MB)"), neben denen
 *   dem Satz auf einem schmalen Geraet nur ein Streifen bliebe.
 */
@Composable
private fun StatusLine(
    text: String,
    warning: Boolean = false,
    good: Boolean = false,
    stacked: Boolean = false,
    actions: (@Composable () -> Unit)? = null,
) {
    if (stacked && actions != null) {
        Column(modifier = Modifier.fillMaxWidth()) {
            StatusLine(text = text, warning = warning, good = good)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) { actions() }
        }
        return
    }
    val signals = LocalSignalColors.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        when {
            warning -> Icon(Icons.Filled.Warning, contentDescription = null, tint = signals.warning, modifier = Modifier.size(20.dp))
            good -> Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = signals.good, modifier = Modifier.size(20.dp))
            else -> Unit
        }
        if (warning || good) Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (warning || good) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (actions != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) { actions() }
        }
    }
}

// ---------------------------------------------------------------------------
// Optionen: Fahrweise und Mitfahrer
// ---------------------------------------------------------------------------

@Composable
private fun OptionsCard(
    route: IndoorRouteUi,
    onModeChange: (IndoorMode) -> Unit,
    onGhostChange: (IndoorGhostOption) -> Unit,
    initiallyOpen: Boolean,
    selectedPacer: de.trailscape.core.indoor.PacerTier? = null,
    onSelectPacer: ((de.trailscape.core.indoor.PacerTier?) -> Unit)? = null,
    onOpenWorkoutLibrary: (() -> Unit)? = null,
    riderProgression: de.trailscape.core.indoor.RiderProgression? = null,
    selectedWorkoutTitle: String? = null,
) {
    var open by rememberSaveable { mutableStateOf(initiallyOpen) }
    val summary = listOf(
        modeLabel(route.mode),
        when (val g = route.ghost) {
            IndoorGhostOption.None -> stringResource(R.string.indoor_app_ghost_none_body)
            is IndoorGhostOption.PastRide -> stringResource(R.string.indoor_app_ghost_past)
            is IndoorGhostOption.ConstantPower -> stringResource(R.string.indoor_app_ghost_power_label, g.watts)
            is IndoorGhostOption.Challenge -> g.label
        },
    ).joinToString(" · ")
    AtlasCard(modifier = Modifier.fillMaxWidth().animateContentSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { open = !open }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Eyebrow(stringResource(R.string.indoor_app_home_section_options))
                Text(text = summary, style = MaterialTheme.typography.bodyMedium)
            }
            Icon(
                if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (open) {
            Column(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(R.string.indoor_app_route_section_mode), style = MaterialTheme.typography.titleSmall)
                if (route.ergTitle != null) {
                    PillSegments(
                        options = listOf(modeLabel(IndoorMode.SIM), modeLabel(IndoorMode.ERG)),
                        selectedIndex = if (route.mode == IndoorMode.SIM) 0 else 1,
                        onSelect = { onModeChange(if (it == 0) IndoorMode.SIM else IndoorMode.ERG) },
                    )
                }
                when {
                    route.mode == IndoorMode.SIM -> MutedText(stringResource(R.string.indoor_app_mode_sim_body))
                    route.ergTitle != null -> MutedText(
                        if (route.ergMinutes != null) {
                            stringResource(R.string.indoor_app_mode_erg_body, route.ergTitle, route.ergMinutes)
                        } else {
                            stringResource(R.string.indoor_app_mode_erg_body_no_duration, route.ergTitle)
                        },
                    )
                }
                // Ohne geeignete Einheit gibt es keine Wahl — ein Satz sagt warum.
                if (route.ergTitle == null && !route.loadingOptions) {
                    MutedText(stringResource(R.string.indoor_app_mode_erg_unavailable))
                }
                if (onOpenWorkoutLibrary != null) {
                    TrailscapeSecondaryButton(
                        onClick = onOpenWorkoutLibrary,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.indoor_app_workouts_title))
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(stringResource(R.string.indoor_app_route_section_ghost), style = MaterialTheme.typography.titleSmall)
                GhostChooser(ui = route, onGhostChange = onGhostChange)
                if (onSelectPacer != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(stringResource(R.string.indoor_app_pacer_section_title), style = MaterialTheme.typography.titleSmall)
                    PacerSelectorRow(selected = selectedPacer, onSelect = onSelectPacer)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Eigene Strecken
// ---------------------------------------------------------------------------

private val TEST_WORLD_LOOP_PREVIEW = listOf(
    0.22f, 0.72f,
    0.16f, 0.52f,
    0.24f, 0.28f,
    0.48f, 0.18f,
    0.76f, 0.26f,
    0.84f, 0.52f,
    0.72f, 0.76f,
    0.45f, 0.82f,
    0.22f, 0.72f,
)

@Composable
private fun OwnRouteCard(
    option: IndoorRouteOption,
    selected: Boolean,
    rider: CatalogRider,
    catalog: IndoorCatalogUi,
    onLoadPreview: (suspend (String) -> List<Float>)?,
    onSelect: () -> Unit,
    familiarCount: Int = 0,
    isPinned: Boolean = false,
    completedRoutes: Set<String> = emptySet(),
) {
    val formats = LocalAppFormats.current
    val german = formats.language.tag.startsWith("de", ignoreCase = true)
    val mastery = de.trailscape.core.RouteMastery.masteryForKey(
        routeKey = option.key,
        completedRoutes = completedRoutes,
    )
    val routeBadgeTag = when {
        mastery.hasBadge -> stringResource(R.string.indoor_app_route_done_badge, mastery.tier.label(german))
        completedRoutes.isNotEmpty() || option == IndoorRouteOption.TestWorld || option is IndoorRouteOption.Saved ->
            stringResource(R.string.indoor_app_route_new_xp_badge)
        else -> null
    }
    val selectModifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
    when (option) {
        IndoorRouteOption.TestWorld -> {
            val title = stringResource(R.string.indoor_app_route_testworld_title)
            val estS = remember(rider) {
                estimateCatalogRideSeconds(3000.0, 45.0, null, emptyMap(), rider) ?: 420
            }
            val baseSub = stringResource(R.string.indoor_app_route_testworld_body)
            RouteCard(
                title = title,
                subtitle = if (routeBadgeTag != null) "$routeBadgeTag · $baseSub" else baseSub,
                distanceText = stringResource(R.string.indoor_app_value_km, formats.km(3.0)),
                ascentText = stringResource(R.string.indoor_app_value_elevation, formats.indoorAscent(45.0)),
                durationText = catalogDuration(estS),
                statusLabel = stringResource(R.string.indoor_app_home_status_ready),
                selected = selected,
                modifier = selectModifier,
                media = { IndoorTrackMedia(points = TEST_WORLD_LOOP_PREVIEW, routeName = title) },
            )
        }
        is IndoorRouteOption.Saved -> {
            val loadedPoints by produceState(option.previewPoints, option.rideId, onLoadPreview) {
                if (value.isEmpty() && onLoadPreview != null) {
                    value = onLoadPreview(option.rideId)
                }
            }
            val durationS = option.durationS
                ?: remember(option.distanceKm, option.ascentM, rider) {
                    estimateCatalogRideSeconds(option.distanceKm * 1000.0, option.ascentM, null, emptyMap(), rider) ?: 60
                }
            val baseSubtitle = stringResource(
                if (option.planned) R.string.indoor_app_route_kind_planned else R.string.indoor_app_route_kind_ride,
                formats.dateShort(option.createdAt),
            )
            val familiarTag = when {
                familiarCount >= 2 -> stringResource(R.string.indoor_app_route_familiar_badge, familiarCount)
                isPinned -> stringResource(R.string.indoor_app_route_pinned_badge)
                else -> null
            }
            val subtitleParts = listOfNotNull(familiarTag, routeBadgeTag, baseSubtitle)
            val subtitle = subtitleParts.joinToString(" · ")
            RouteCard(
                title = option.name,
                subtitle = subtitle,
                distanceText = stringResource(R.string.indoor_app_value_km, formats.km(option.distanceKm)),
                ascentText = stringResource(R.string.indoor_app_value_elevation, formats.indoorAscent(option.ascentM)),
                durationText = catalogDuration(durationS),
                statusLabel = stringResource(
                    if (option.hasWorld) R.string.indoor_app_home_status_ready else R.string.indoor_app_home_status_prepare,
                ),
                selected = selected,
                modifier = selectModifier,
                media = { IndoorTrackMedia(points = loadedPoints, routeName = option.name) },
            )
        }
        is IndoorRouteOption.Catalog -> {
            val catalogItem = remember(catalog.items, option.catalogId) {
                catalog.items.firstOrNull { it.id == option.catalogId }
            }
            val elevM = remember(catalogItem) {
                catalogItem?.profile?.elevM?.map { it.toFloat() }.orEmpty()
            }
            val estS = remember(option.distanceKm, option.ascentM, rider) {
                estimateCatalogRideSeconds(option.distanceKm * 1000.0, option.ascentM, null, emptyMap(), rider) ?: 60
            }
            RouteCard(
                title = option.name,
                distanceText = stringResource(R.string.indoor_app_value_km, formats.km(option.distanceKm)),
                ascentText = stringResource(R.string.indoor_app_value_elevation, formats.indoorAscent(option.ascentM)),
                durationText = catalogDuration(estS),
                statusLabel = stringResource(R.string.indoor_app_home_status_ready),
                selected = selected,
                modifier = selectModifier,
                media = { IndoorElevationMedia(elevM = elevM, routeName = option.name) },
            )
        }
        is IndoorRouteOption.Generated -> {
            val ascentM = remember(option.profile) {
                option.profile.legs.filter { it.gradePct > 0 }.sumOf { it.lengthM * it.gradePct / 100.0 }
            }
            val elevM = remember(option.profile) { sampleGeneratedElevProfile(option.profile) }
            val estS = remember(option.distanceKm, ascentM, rider) {
                estimateCatalogRideSeconds(option.distanceKm * 1000.0, ascentM, null, emptyMap(), rider) ?: 60
            }
            RouteCard(
                title = option.name,
                distanceText = stringResource(R.string.indoor_app_value_km, formats.km(option.distanceKm)),
                ascentText = stringResource(R.string.indoor_app_value_elevation, formats.indoorAscent(ascentM)),
                durationText = catalogDuration(estS),
                selected = selected,
                modifier = selectModifier,
                media = { IndoorElevationMedia(elevM = elevM, routeName = option.name) },
            )
        }
    }
}

@Composable
private fun GhostChooser(ui: IndoorRouteUi, onGhostChange: (IndoorGhostOption) -> Unit) {
    val ghost = ui.ghost
    // Ohne gefahrene Tour mit Zeitstempeln gibt es „Frühere Fahrt" nicht.
    val baseLabels = buildList {
        add(stringResource(R.string.indoor_app_ghost_none))
        if (ui.ghostPastRideAvailable) add(stringResource(R.string.indoor_app_ghost_past))
        add(stringResource(R.string.indoor_app_ghost_power))
    }
    val powerIndex = baseLabels.lastIndex
    // Eine gewählte Herausforderung bekommt einen eigenen Eintrag am Ende; gewählt wird sie im Segment „Herausforderungen".
    val challengeIndex = if (ghost is IndoorGhostOption.Challenge) baseLabels.size else -1
    val labels = if (challengeIndex >= 0) baseLabels + stringResource(R.string.spiel3_ghost_pill) else baseLabels
    val selectedIndex = when (ghost) {
        IndoorGhostOption.None -> 0
        is IndoorGhostOption.PastRide -> if (ui.ghostPastRideAvailable) 1 else 0
        is IndoorGhostOption.ConstantPower -> powerIndex
        is IndoorGhostOption.Challenge -> challengeIndex
    }
    PillSegments(
        options = labels,
        selectedIndex = selectedIndex,
        onSelect = { index ->
            val pastIndex = if (ui.ghostPastRideAvailable) 1 else -1
            val selectedRide = ui.selected as? IndoorRouteOption.Saved
            onGhostChange(
                when {
                    index == challengeIndex -> ghost
                    index == 0 -> IndoorGhostOption.None
                    index == pastIndex && selectedRide != null ->
                        IndoorGhostOption.PastRide(selectedRide.rideId, "")
                    else -> IndoorGhostOption.ConstantPower(
                        (ghost as? IndoorGhostOption.ConstantPower)?.watts ?: ui.defaultGhostWatts,
                    )
                },
            )
        },
    )
    when (ghost) {
        IndoorGhostOption.None -> MutedText(stringResource(R.string.indoor_app_ghost_none_body))
        is IndoorGhostOption.PastRide -> MutedText(stringResource(R.string.indoor_app_ghost_past_body))
        is IndoorGhostOption.Challenge -> MutedText(stringResource(R.string.spiel3_ghost_challenge_body))
        is IndoorGhostOption.ConstantPower -> {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(
                    onClick = {
                        onGhostChange(IndoorGhostOption.ConstantPower((ghost.watts - GHOST_WATTS_STEP).coerceAtLeast(GHOST_WATTS_MIN)))
                    },
                    enabled = ghost.watts > GHOST_WATTS_MIN,
                ) {
                    Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.indoor_app_ghost_power_less_cd))
                }
                Text(
                    text = stringResource(R.string.indoor_app_ghost_power_value, ghost.watts),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                )
                IconButton(
                    onClick = {
                        onGhostChange(IndoorGhostOption.ConstantPower((ghost.watts + GHOST_WATTS_STEP).coerceAtMost(GHOST_WATTS_MAX)))
                    },
                    enabled = ghost.watts < GHOST_WATTS_MAX,
                ) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.indoor_app_ghost_power_more_cd))
                }
            }
            MutedText(stringResource(R.string.indoor_app_ghost_power_body))
        }
    }
}
