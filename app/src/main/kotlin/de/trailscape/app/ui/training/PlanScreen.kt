package de.trailscape.app.ui.training

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.trailscape.app.R
import de.trailscape.app.data.AppServices
import de.trailscape.app.i18n.LocalAppLanguage
import de.trailscape.app.i18n.LocalCoreTexts
import de.trailscape.app.ui.AppViewModel
import de.trailscape.app.ui.MoreSection
import de.trailscape.app.ui.components.AtlasCard
import de.trailscape.app.ui.components.LocalFloatingNavigationBarSpace
import de.trailscape.app.ui.components.SectionEyebrow
import de.trailscape.app.ui.components.TrailscapeSecondaryButton
import de.trailscape.app.ui.components.TwoPaneLayout
import de.trailscape.app.ui.components.screenContentPadding
import de.trailscape.app.ui.indoor.WorkoutBuilderSheet
import de.trailscape.app.ui.indoor.WorkoutLibraryDialog
import de.trailscape.app.ui.indoor.WorkoutProfileGraph
import de.trailscape.app.ui.indoor.formatWorkoutDuration
import de.trailscape.app.ui.indoor.shareFitWorkout
import de.trailscape.app.ui.indoor.shareZwoWorkout
import de.trailscape.app.ui.planFeasibilityIdentityKey
import de.trailscape.app.ui.theme.CardGap
import de.trailscape.app.ui.theme.CardPadding
import de.trailscape.app.ui.theme.ContentMaxWidth
import de.trailscape.app.ui.theme.LocalWindowLayoutClass
import de.trailscape.app.ui.theme.TabletCardGap
import de.trailscape.app.ui.theme.TabletScreenPadding
import de.trailscape.app.ui.theme.useTwoPaneLayout
import de.trailscape.core.PLAN_WEEK_DAYS
import de.trailscape.core.TrainingSession
import de.trailscape.core.adaptPlan
import de.trailscape.core.applyPlanScheduleOverrides
import de.trailscape.core.assessPlanFeasibility
import de.trailscape.core.currentWeekIndex
import de.trailscape.core.i18n.AppLanguage
import de.trailscape.app.ui.components.showUndoSnackbar
import de.trailscape.core.indoor.CustomWorkout
import de.trailscape.core.predictGoalFinish
import de.trailscape.core.projectedEventCtl
import de.trailscape.core.routeTargetForSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * # Die Sicht „Plan": „Schaffe ich mein Ziel?"
 *
 * Bis zum Umbau nach der Seitenkarte (`docs/ux/umbau.md`) war das das zweite
 * Segment des Tabs „Training". Den Tab gibt es nicht mehr; der Plan ist jetzt
 * das Segment „Plan" des Tabs „Indoor" (`ui/indoor/IndoorTabScreen.kt`), und
 * jeder Knopf, der „Plan", „Diese Woche" oder „Dein Ziel" sagt, springt ueber
 * [AppViewModel.requestPlan] genau hierher.
 *
 * Ein Scroll-Screen, von oben nach unten:
 *
 *  1. [header] — Titel und Segmente des Tabs (stellt der Aufrufer).
 *  2. **Dein Ziel** — [GoalOverviewCard]: Zielname, Distanz, Hoehenmeter,
 *     Datum, verbleibende Wochen; „Stand heute" gegen die eigene Zielzeit und
 *     der Satz, wo der Plan einen bis zum Renntag hinbringt (Prognose aus
 *     `:core`, [predictGoalFinish]). „Ändern" oeffnet das Zielformular als
 *     Blatt ([GoalEditorSheet]), „Wie wird das berechnet?" die Erklaerung
 *     ([PrognosisSheet]). Ohne Ziel steht dort [GoalSetupCard].
 *  3. Plan-Rezept ([PlanRecipeSection]) und, falls der Plan sein Ziel nicht
 *     traegt, [TrainingPlanFeasibilityCard].
 *  4. **Diese Woche im Plan** — die laufende Woche ([CurrentWeekCard]); alle
 *     Wochen ([PlanWeekCard]) hinter „Alle Wochen ansehen".
 *
 * ## Hinweise und Warnungen
 * Solange [AppViewModel.profileConfirmed] aus ist, steht oben ein Hinweis
 * ([UnconfirmedProfileNotice]). Pro Screen gibt es hoechstens EINE Flaeche in
 * Warnfarbe ([trainingNoticeLayout]).
 *
 * ## „Ziel festlegen" von aussen
 * [AppViewModel.pendingGoalEditor] oeffnet das Zielformular gleich mit — so
 * landet „Ziel festlegen" auf „Heute" mit einem Tipp im Formular.
 *
 * @param header Kopf des Tabs (Titel, Zahnrad, Segmente); erstes Listenelement.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanScreen(appViewModel: AppViewModel, header: @Composable () -> Unit) {
    val coreTexts = LocalCoreTexts.current
    val insights by appViewModel.insights.collectAsStateWithLifecycle()
    val plan by appViewModel.plan.collectAsStateWithLifecycle()
    val planOverrides by appViewModel.planOverrides.collectAsStateWithLifecycle()
    val rides by appViewModel.rides.collectAsStateWithLifecycle()
    val effectivePlan = remember(plan, planOverrides) {
        plan?.let { applyPlanScheduleOverrides(it, planOverrides) }
    }
    val planFeasibilityAckKey by appViewModel.planFeasibilityAckKey.collectAsStateWithLifecycle()
    // Lastwerte je Tour fuer Status-Zuordnung und Plan-Adaption.
    val rideLoadValues = remember(insights) {
        insights.rideLoads.mapValues { it.value.load }
    }
    val currentCtl = insights.latest?.ctl
    // Der ANGEZEIGTE Plan: an die gefahrene Realitaet angepasst (`:core`,
    // adaptPlan). Der gespeicherte Plan bleibt unveraendert — Format und
    // Referenz fuer kuenftige Vergleiche.
    val adaptedPlan = remember(effectivePlan, rides, rideLoadValues, currentCtl, coreTexts) {
        effectivePlan?.let {
            adaptPlan(
                plan = it,
                rides = rides,
                currentCtl = currentCtl,
                rideLoads = rideLoadValues,
                texts = coreTexts,
            )
        }
    }
    val displayPlan = adaptedPlan?.plan
    // Prognose fuer das Ziel: heute und — mit der Fitness, die der Plan bis
    // zum Renntag aufbaut — am Renntag.
    // Ein importierter Plan-Rezeptplan (recipe != null) hat kein Event, also
    // weder Prognose noch Tragfaehigkeitsurteil.
    val prediction = remember(displayPlan, rides, currentCtl, coreTexts) {
        displayPlan?.takeIf { it.recipe == null }?.let {
            predictGoalFinish(
                goal = it.goal,
                rides = rides,
                currentCtl = currentCtl,
                projectedCtl = projectedEventCtl(it, currentCtl),
                texts = coreTexts,
            )
        }
    }
    // Traegt der Plan sein eigenes Ziel? Bewertet wird der angepasste Stand;
    // quittiert wird ueber den Schluessel des gespeicherten Plans.
    // Mit der Prognose: nur so kennt das Urteil die Zielzeit-Luecke.
    val feasibility = remember(displayPlan, prediction, coreTexts) {
        displayPlan?.takeIf { it.recipe == null }?.let { assessPlanFeasibility(it, prognosis = prediction?.prognosis, texts = coreTexts) }
    }
    val feasibilityNotes = remember(displayPlan, feasibility, coreTexts) {
        if (displayPlan != null && feasibility != null) {
            feasibilityNoteLines(displayPlan, feasibility, texts = coreTexts)
        } else {
            emptyList()
        }
    }
    val planKey = remember(plan) { plan?.let { planFeasibilityIdentityKey(it) } }
    val openFeasibility = feasibility?.takeIf { !it.feasible && planKey != planFeasibilityAckKey }
    val currentWeek = remember(displayPlan) {
        displayPlan?.let { p -> p.weeks.getOrNull(currentWeekIndex(p)) }
    }

    // Ob Alter und Gewicht vom Nutzer stammen — sonst rechnet dieser Tab mit
    // den Annahmen aus `defaultTrainingProfile`.
    val profileConfirmed by appViewModel.profileConfirmed.collectAsStateWithLifecycle()
    // Hoechstens eine Warnflaeche: Stehen Tragfaehigkeit und Profil zugleich
    // an, bekommt nur die wichtigere die Karte (siehe TrainingNotices.kt).
    val notices = trainingNoticeLayout(
        feasibilityOpen = openFeasibility != null,
        profileMissing = !profileConfirmed,
    )

    var showGoalEditor by rememberSaveable { mutableStateOf(false) }
    var showPrognosis by rememberSaveable { mutableStateOf(false) }
    var allWeeks by rememberSaveable { mutableStateOf(false) }
    var showWorkoutBuilder by rememberSaveable { mutableStateOf(false) }
    var showWorkoutLibrary by rememberSaveable { mutableStateOf(false) }
    var editingCustomWorkoutId by rememberSaveable { mutableStateOf<String?>(null) }

    val context = LocalContext.current
    val german = LocalAppLanguage.current == AppLanguage.DE
    val customWorkoutStore = remember(context) { AppServices.customWorkoutStoreFor(context) }
    val customWorkouts by customWorkoutStore.workouts.collectAsStateWithLifecycle()
    val editingCustomWorkout = remember(editingCustomWorkoutId, customWorkouts) {
        editingCustomWorkoutId?.let { id -> customWorkouts.firstOrNull { it.id == id } }
    }
    val effectiveFtpW = insights.eftp.watts.takeIf { it > 40.0 } ?: insights.profile.eftpW
    LaunchedEffect(customWorkoutStore) {
        withContext(Dispatchers.IO) { customWorkoutStore.loadAll() }
    }

    // „Ziel festlegen" von „Heute": das Blatt gleich mit oeffnen.
    val pendingGoalEditor by appViewModel.pendingGoalEditor.collectAsStateWithLifecycle()
    LaunchedEffect(pendingGoalEditor) {
        if (pendingGoalEditor) {
            showGoalEditor = true
            appViewModel.consumeGoalEditorRequest()
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(appViewModel) {
        appViewModel.messages.collect { snackbarHostState.showSnackbar(it) }
    }

    // Passende Runde zu einer Einheit bauen; der Wunsch wechselt auf die Karte.
    val onPlanRoute: (TrainingSession) -> Unit = { session ->
        appViewModel.requestRouteGeneration(
            routeTargetForSession(
                session = session,
                profile = insights.profile,
                recentRides = rides,
                texts = coreTexts,
            ),
        )
    }

    val twoPane = useTwoPaneLayout(LocalWindowLayoutClass.current)
    val shownPlan = displayPlan

    val goalAndRecipeItems: LazyListScope.() -> Unit = {
        if (!profileConfirmed) {
            item(key = "profil-hinweis") {
                UnconfirmedProfileNotice(
                    asCard = notices.card == TrainingWarning.PROFILE,
                    onOpenProfile = {
                        appViewModel.requestMoreSection(MoreSection.PROFILE)
                    },
                )
            }
        }

        // ---------------------------------------------------- Dein Ziel
        if (shownPlan != null && prediction != null) {
            item(key = "sec-goal") { SectionEyebrow(stringResource(R.string.training_screen_goal_eyebrow), first = true) }
            item(key = "goal") {
                GoalOverviewCard(
                    goal = shownPlan.goal,
                    prediction = prediction,
                    onEdit = { showGoalEditor = true },
                    onExplain = { showPrognosis = true },
                    testWeek = fitnessTestWeek(shownPlan),
                    // Eine Zielzeit-Luecke nur einmal sagen: den konkreteren
                    // Hinweis (mit Tempo) unter der Karte, nicht beide.
                    targetTimeNoteShown = feasibility?.targetTimeMessage?.isNotBlank() == true,
                )
            }
        } else if (shownPlan?.recipe == null) {
            item(key = "sec-goal") { SectionEyebrow(stringResource(R.string.training_screen_goal_eyebrow), first = true) }
            item(key = "goal-setup") {
                GoalSetupCard(
                    onSetUp = { showGoalEditor = true },
                    primary = true,
                )
            }
        }

        // Plan-Rezepte: Datei oeffnen, Plan/Einheit teilen (docs/plan-rezepte.md).
        item(key = "sec-recipe") { SectionEyebrow(stringResource(R.string.recipe_card_title)) }
        item(key = "plan-rezept") { PlanRecipeSection(appViewModel, plan, showTitle = false) }

        // Die Tragfaehigkeit ist die wichtigste Warnung
        // (trainingNoticeLayout) und steht deshalb immer als Karte.
        openFeasibility?.let { verdict ->
            item(key = "plan-tragfaehigkeit") {
                TrainingPlanFeasibilityCard(
                    feasibility = verdict,
                    onAdjustGoal = { showGoalEditor = true },
                    onAcknowledge = {
                        planKey?.let { appViewModel.acknowledgePlanFeasibility(it) }
                    },
                )
            }
        }

        // Leise Zeilen zu Zeitbudget und Zielzeit (kein zweites Warnfeld).
        if (shownPlan != null) {
            feasibilityNotes.forEachIndexed { index, note ->
                item(key = "plan-hinweis-$index") { QuietNoteLine(text = note) }
            }
        }
    }

    val weekItems: LazyListScope.() -> Unit = {
        // ------------------------------------------ Diese Woche im Plan
        if (shownPlan != null) {
            currentWeek?.let { week ->
                item(key = "sec-week") {
                    SectionEyebrow(stringResource(R.string.training_screen_week_eyebrow), first = twoPane)
                }
                item(key = "week-now") {
                    CurrentWeekCard(
                        week = week,
                        plan = shownPlan,
                        rides = rides,
                        onPlanRoute = onPlanRoute,
                        rideLoads = rideLoadValues,
                        insights = insights,
                        headline = stringResource(
                            R.string.training_screen_week_headline,
                            week.index + 1,
                            shownPlan.weeks.size,
                            coreTexts.training.weekKind(week.kind),
                        ),
                        ftpW = effectiveFtpW,
                        onMoveSessionDay = { fromDay, toDay ->
                            appViewModel.movePlanSessionDay(week.index, fromDay, toDay)
                        },
                        onStartOutdoorWorkout = { erg ->
                            appViewModel.startOutdoorWorkout(erg, effectiveFtpW)
                        },
                    )
                }
            }
            if (adaptedPlan.adapted) {
                adaptedPlan.reason?.let { reason ->
                    item(key = "plan-adaption") { PlanAdaptionNote(reason) }
                }
            }
            item(key = "all-weeks-toggle") {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TextButton(onClick = { allWeeks = !allWeeks }) {
                        Text(
                            stringResource(
                                if (allWeeks) {
                                    R.string.training_screen_show_less_action
                                } else {
                                    R.string.training_screen_all_weeks_action
                                },
                            ),
                        )
                    }
                }
            }
            if (allWeeks) {
                items(items = shownPlan.weeks, key = { "plan-week-${it.index}" }) { week ->
                    PlanWeekCard(
                        week = week,
                        plan = shownPlan,
                        rides = rides,
                        onPlanRoute = onPlanRoute,
                        rideLoads = rideLoadValues,
                        insights = insights,
                    )
                }
            }
        }
    }

    var undoWorkoutJob by remember { mutableStateOf<Job?>(null) }
    val workoutDeletedText = stringResource(R.string.training_custom_workouts_deleted_status)
    val undoLabel = stringResource(R.string.training_custom_workouts_undo_action)
    val deleteCustomWorkout: (String) -> Unit = { id ->
        val index = customWorkouts.indexOfFirst { it.id == id }
        customWorkouts.getOrNull(index)?.let { removed ->
            scope.launch(Dispatchers.IO) { runCatching { customWorkoutStore.delete(id) } }
            undoWorkoutJob = scope.showUndoSnackbar(
                snackbarHostState, undoWorkoutJob, workoutDeletedText, undoLabel,
            ) {
                scope.launch(Dispatchers.IO) { runCatching { customWorkoutStore.restore(removed, index) } }
            }
        }
    }

    val customWorkoutsItems: LazyListScope.() -> Unit = {
        item(key = "sec-custom-workouts") {
            SectionEyebrow(stringResource(R.string.training_custom_workouts_eyebrow))
        }
        item(key = "custom-workouts") {
            CustomWorkoutsCard(
                workouts = customWorkouts,
                onCreate = {
                    editingCustomWorkoutId = null
                    showWorkoutBuilder = true
                },
                onOpenLibrary = { showWorkoutLibrary = true },
                onEdit = { w ->
                    editingCustomWorkoutId = w.id
                    showWorkoutBuilder = true
                },
                onDelete = deleteCustomWorkout,
                onStartErg = { w ->
                    appViewModel.requestIndoorWorkout(w.toLibraryWorkout(), startImmediately = true)
                },
                ftpW = effectiveFtpW,
                onStartOutdoor = { w ->
                    appViewModel.startOutdoorWorkout(w.toErgWorkout(), effectiveFtpW)
                },
            )
        }
    }

    Scaffold(
        // Die aeussere Huelle (TrailscapeApp) hat die System-Insets bereits
        // aufgeloest und als Padding an den NavHost gegeben.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            // Ohne dieses Padding erschiene die Meldung hinter der schwebenden
            // Navigationskapsel (siehe LocalFloatingNavigationBarSpace).
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(
                    bottom = LocalFloatingNavigationBarSpace.current,
                ),
            )
        },
    ) { innerPadding ->
        if (twoPane && shownPlan != null) {
            val paneBottomPadding = TabletScreenPadding + LocalFloatingNavigationBarSpace.current
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(start = TabletScreenPadding, top = TabletScreenPadding, end = TabletScreenPadding),
                verticalArrangement = Arrangement.spacedBy(TabletCardGap),
            ) {
                header()
                TwoPaneLayout(
                    primaryWeight = 0.48f,
                    gap = TabletCardGap,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    primary = {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = paneBottomPadding),
                            verticalArrangement = Arrangement.spacedBy(CardGap),
                            content = goalAndRecipeItems,
                        )
                    },
                    secondary = {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = paneBottomPadding),
                            verticalArrangement = Arrangement.spacedBy(CardGap),
                            content = {
                                weekItems()
                                customWorkoutsItems()
                            },
                        )
                    },
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter,
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxHeight()
                        .widthIn(max = ContentMaxWidth)
                        .fillMaxWidth(),
                    contentPadding = screenContentPadding(),
                    verticalArrangement = Arrangement.spacedBy(CardGap),
                ) {
                    item(key = "kopf") { header() }
                    goalAndRecipeItems()
                    weekItems()
                    customWorkoutsItems()
                }
            }
        }
    }

    if (showGoalEditor) {
        GoalEditorSheet(
            plan = plan,
            rides = rides,
            onSetPlan = { appViewModel.setPlan(it) },
            onMessage = { message -> scope.launch { snackbarHostState.showSnackbar(message) } },
            onDismiss = { showGoalEditor = false },
            currentCtl = currentCtl,
            profileWeeklyHours = insights.profile.weeklyHours,
        )
    }
    val sheetPlan = displayPlan
    if (showPrognosis && sheetPlan != null && prediction != null) {
        PrognosisSheet(
            goal = sheetPlan.goal,
            prediction = prediction,
            currentCtl = currentCtl,
            onDismiss = { showPrognosis = false },
        )
    }
    var workoutSaveError by remember { mutableStateOf<String?>(null) }
    val saveFailedText = stringResource(R.string.indoor_app_workouts_save_failed)
    if (showWorkoutBuilder) {
        WorkoutBuilderSheet(
            ftpW = effectiveFtpW,
            initialWorkout = editingCustomWorkout,
            onSave = { cw ->
                scope.launch {
                    // Bei Fehlschlag bleibt das Blatt offen, der Entwurf damit erhalten.
                    if (!withContext(Dispatchers.IO) { customWorkoutStore.trySave(cw) }) {
                        workoutSaveError = saveFailedText
                        return@launch
                    }
                    workoutSaveError = null
                    showWorkoutBuilder = false
                    editingCustomWorkoutId = null
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.indoor_app_workouts_saved_status, cw.name),
                    )
                }
            },
            onStartErg = { cw ->
                scope.launch {
                    val saved = withContext(Dispatchers.IO) { customWorkoutStore.trySave(cw) }
                    workoutSaveError = null
                    showWorkoutBuilder = false
                    editingCustomWorkoutId = null
                    // Gefahren wird auch ungespeichert, die Meldung sagt es.
                    if (!saved) scope.launch { snackbarHostState.showSnackbar(saveFailedText) }
                    appViewModel.requestIndoorWorkout(cw.toLibraryWorkout(), startImmediately = true)
                }
            },
            onDismiss = {
                workoutSaveError = null
                showWorkoutBuilder = false
                editingCustomWorkoutId = null
            },
            saveError = workoutSaveError,
        )
    }
    if (showWorkoutLibrary) {
        WorkoutLibraryDialog(
            customWorkouts = customWorkouts,
            selectedWorkoutId = null,
            ftpW = effectiveFtpW,
            onSelect = { wkt ->
                showWorkoutLibrary = false
                appViewModel.requestIndoorWorkout(wkt, startImmediately = false)
            },
            onStartErg = { wkt ->
                showWorkoutLibrary = false
                appViewModel.requestIndoorWorkout(wkt, startImmediately = true)
            },
            onStartOutdoor = { wkt ->
                showWorkoutLibrary = false
                appViewModel.startOutdoorWorkout(wkt.toErgWorkout(german), effectiveFtpW)
            },
            onSaveCustom = { cw ->
                scope.launch {
                    val saved = withContext(Dispatchers.IO) { customWorkoutStore.trySave(cw) }
                    workoutSaveError = if (saved) null else saveFailedText
                }
            },
            onDeleteCustom = { id ->
                scope.launch(Dispatchers.IO) { runCatching { customWorkoutStore.delete(id) } }
            },
            onDismiss = {
                workoutSaveError = null
                showWorkoutLibrary = false
            },
            saveError = workoutSaveError,
        )
    }
}

@Composable
internal fun CustomWorkoutsCard(
    workouts: List<CustomWorkout>,
    onCreate: () -> Unit,
    onOpenLibrary: () -> Unit,
    onEdit: (CustomWorkout) -> Unit,
    onDelete: (String) -> Unit,
    onStartErg: (CustomWorkout) -> Unit,
    ftpW: Double = 220.0,
    onStartOutdoor: ((CustomWorkout) -> Unit)? = null,
) {
    val context = LocalContext.current
    val german = LocalAppLanguage.current == AppLanguage.DE
    val scope = rememberCoroutineScope()
    val theme = MaterialTheme.colorScheme
    AtlasCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.training_custom_workouts_title),
                style = MaterialTheme.typography.titleMedium,
            )
            if (workouts.isEmpty()) {
                Text(
                    text = stringResource(R.string.training_custom_workouts_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = theme.onSurfaceVariant,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (workout in workouts) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = theme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, theme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = workout.name,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string.training_custom_workouts_meta,
                                                formatWorkoutDuration(workout.totalDurationS),
                                                workout.estimatedTss,
                                                workout.blocks.size,
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = theme.onSurfaceVariant,
                                        )
                                    }
                                    var exportOpen by remember { mutableStateOf(false) }
                                    Box {
                                        IconButton(
                                            onClick = { exportOpen = true },
                                        ) {
                                            Icon(
                                                Icons.Filled.Share,
                                                contentDescription = stringResource(R.string.indoor_app_workouts_share_cd),
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = exportOpen,
                                            onDismissRequest = { exportOpen = false },
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.indoor_app_workouts_export_fit)) },
                                                onClick = {
                                                    exportOpen = false
                                                    scope.launch {
                                                        shareFitWorkout(
                                                            context = context,
                                                            title = workout.name,
                                                            workout = workout.toErgWorkout(),
                                                            ftpW = ftpW,
                                                        )
                                                    }
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.indoor_app_workouts_export_zwo)) },
                                                onClick = {
                                                    exportOpen = false
                                                    scope.launch {
                                                        shareZwoWorkout(
                                                            context = context,
                                                            workout = workout.toLibraryWorkout(),
                                                            german = german,
                                                        )
                                                    }
                                                },
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { onEdit(workout) },
                                    ) {
                                        Icon(
                                            Icons.Filled.Edit,
                                            contentDescription = stringResource(R.string.indoor_app_workouts_edit_cd),
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDelete(workout.id) },
                                    ) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            contentDescription = stringResource(R.string.indoor_app_workouts_delete_cd),
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                WorkoutProfileGraph(
                                    steps = workout.blocks.map { it.toErgStep() },
                                    height = 30.dp,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (onStartOutdoor != null) {
                                        TextButton(
                                            onClick = { onStartOutdoor(workout) },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        ) {
                                            Text(stringResource(R.string.training_workouts_start_outdoor))
                                        }
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    OutlinedButton(
                                        onClick = { onStartErg(workout) },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    ) {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.indoor_app_workouts_start_erg))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TrailscapeSecondaryButton(onClick = onCreate) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.training_custom_workouts_create_action))
                }
                OutlinedButton(onClick = onOpenLibrary) {
                    Text(stringResource(R.string.training_custom_workouts_library_action))
                }
            }
        }
    }
}
