package de.trailscape.app.ui.training

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.filled.EditCalendar
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.trailscape.app.R
import de.trailscape.app.i18n.LocalAppFormats
import de.trailscape.app.i18n.LocalCoreTexts
import de.trailscape.app.ui.TrainingInsights
import de.trailscape.app.ui.components.AtlasCard
import de.trailscape.app.ui.components.Fact
import de.trailscape.app.ui.components.TagPill
import de.trailscape.app.ui.indoor.shareFitWorkout
import de.trailscape.app.ui.theme.CardPadding
import de.trailscape.app.ui.theme.LocalSignalColors
import de.trailscape.core.PLAN_WEEK_DAYS
import de.trailscape.core.PlanFeasibility
import de.trailscape.core.PlanSessionProgress
import de.trailscape.core.PlanSessionStatus
import de.trailscape.core.RideInfo
import de.trailscape.core.TrainingPlan
import de.trailscape.core.TrainingSession
import de.trailscape.core.TrainingWeek
import de.trailscape.core.canGenerateRouteFor
import de.trailscape.core.currentWeekIndex
import de.trailscape.core.eventDays
import de.trailscape.core.indoor.ErgWorkout
import de.trailscape.core.indoor.ergWorkoutFor
import de.trailscape.core.planWeekPhases
import de.trailscape.core.i18n.sessionDescription
import de.trailscape.core.i18n.sessionTitle
import kotlinx.coroutines.launch
import de.trailscape.core.plainSessionHint
import de.trailscape.core.plainSessionTitle
import de.trailscape.core.planSessionStatusLabel
import de.trailscape.core.sessionsForDay
import de.trailscape.core.weekKm
import de.trailscape.core.weekSessionProgress
import kotlin.math.roundToInt

/**
 * Der Plan im Trainings-Tab (Redesign „Klartext",
 * `docs/design/prototyp-klartext.html`): oben nur die **laufende Woche** als
 * Liste ([CurrentWeekCard]) mit beschriftetem „Runde"-Knopf am heutigen Tag,
 * alle Wochen erst hinter „Alle Wochen ansehen" ([PlanWeekCard]).
 *
 * Die fruehere Titelzeile (`PlanHeader`: Zielname, Distanz, Datum) ist
 * entfallen — genau das steht jetzt gross in der Zielkarte
 * ([GoalOverviewCard]) darueber.
 *
 * [PlanWeekCard] ist Port von `_buildPlanWeeks`
 * (`lib/screens/training_screen.dart`), bewusst ohne
 * `_EntranceFade`-Aequivalent: die Wochenliste steht in derselben
 * `LazyColumn` wie die uebrigen Karten und wuerde beim Scrollen recycelt.
 */

/**
 * Schlichte Hinweiszeile unter der laufenden Woche, wenn der angezeigte Plan
 * von [de.trailscape.core.adaptPlan] an die gefahrene Realitaet angepasst
 * wurde. Der gespeicherte Plan bleibt unveraendert — genau deshalb muss die
 * Oberflaeche sagen, warum hier andere Zahlen stehen als beim Erstellen.
 *
 * Bewusst eine ruhige `bodySmall`-Zeile ([QuietNoteLine]) statt einer
 * getoenten Karte: Die Anpassung ist keine Warnung, sondern die Erklaerung
 * einer Zahl — in Warnfarbe konkurrierte sie mit der einen echten Warnung des
 * Screens.
 */
@Composable
fun PlanAdaptionNote(reason: String) {
    // Der Grund aus `:core` ist bereits ein vollstaendiger Satz in der
    // App-Sprache („Plan angepasst: …" / „Plan adjusted: …"). Eine eigene
    // Einleitung davor doppelte ihn — und mischte im Englischen die Sprachen.
    QuietNoteLine(text = reason)
}


/**
 * @param onPlanRoute sucht zu einer Einheit eine passende Runde (siehe
 *   `ui/map/RouteGenerationSheet.kt`). Der Knopf steht bewusst nur an den
 *   Einheiten der **laufenden** Woche: Fuer eine Einheit in vier Wochen ist
 *   eine heute berechnete Runde wertlos, und die Zeile bliebe ueberladen.
 * @param rideLoads Last je Tour-ID (aus `insights.rideLoads`) — verfeinert die
 *   Status-Zuordnung der Einheiten; ohne sie entscheidet die Distanz allein.
 * @param insights liefert Profil und FTP fuer die persoenlichen Zielbereiche je
 *   Einheit; ohne sie entfallen die Zielzeilen.
 */
@Composable
fun PlanWeekCard(
    week: TrainingWeek,
    plan: TrainingPlan,
    rides: List<RideInfo>,
    onPlanRoute: ((TrainingSession) -> Unit)? = null,
    rideLoads: Map<String, Double> = emptyMap(),
    insights: TrainingInsights? = null,
) {
    val coreTexts = LocalCoreTexts.current
    val formats = LocalAppFormats.current
    val theme = MaterialTheme.colorScheme
    val activeIndex = currentWeekIndex(plan)
    val isCurrent = week.index == activeIndex
    val isPastOrCurrent = week.index <= activeIndex
    val ridden = if (isPastOrCurrent) weekKm(week, rides) else 0.0
    val progress = if (week.targetKm > 0) (ridden / week.targetKm).toFloat().coerceIn(0f, 1f) else 0f
    val kindColor = weekKindColor(week.kind)
    val kindLabel = coreTexts.training.weekKind(week.kind)
    // Die Phase kommt aus der Wochenfolge, nicht aus dem Plan-JSON. Traegt sie
    // denselben Namen wie der Wochentyp (Erholung, Taper, Zielwoche), bleibt sie
    // weg — zwei gleiche Pillen waeren Laerm.
    val phaseLabel = planWeekPhases(plan).getOrNull(week.index)
        ?.let { coreTexts.training.trainingPhase(it) }
        ?.takeIf { it != kindLabel }
    // Erledigt-Status je Einheit — nur fuer Wochen, die schon laufen oder
    // vorbei sind; fuer kuenftige Wochen ist „offen" keine Auskunft.
    val sessionProgress: Map<TrainingSession, PlanSessionProgress> = if (isPastOrCurrent) {
        weekSessionProgress(week, rides, rideLoads = rideLoads).associateBy { it.session }
    } else {
        emptyMap()
    }

    AtlasCard(
        containerColor = if (isCurrent) {
            // Solide Tonflaeche statt halbtransparenter Kopie: Eine Flaeche,
            // deren Erscheinung vom Untergrund abhaengt, ist keine Flaeche.
            theme.secondaryContainer
        } else {
            theme.surfaceContainerHighest
        },
    ) {
        Column(modifier = Modifier.padding(CardPadding)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(
                        R.string.training_plan_week_title,
                        week.index + 1,
                        formats.dateShort(week.start),
                        // `end` ist der exklusive Folgemontag 00:00 — eine
                        // Millisekunde davor liegt sicher auf dem Sonntag,
                        // auch in einer Woche mit Zeitumstellung.
                        formats.dateShort(week.end - 1),
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                // Wochentyp-Marke: dieselbe Pille wie der Fitnesslevel-Chip
                // (`TagPill`) — getoente Flaeche, Text in der Vollfarbe.
                if (phaseLabel != null) {
                    TagPill(text = phaseLabel, modifier = Modifier.padding(end = 6.dp))
                }
                TagPill(
                    text = kindLabel,
                    containerColor = kindColor.copy(alpha = 0.15f),
                    contentColor = kindColor,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(4.dp)),
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (isPastOrCurrent) {
                    stringResource(R.string.training_plan_week_progress, formats.km(ridden), week.targetKm)
                } else {
                    stringResource(R.string.training_plan_week_target, week.targetKm)
                },
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(modifier = Modifier.height(12.dp))

            // Kopfzeile (Tag, Titel, Distanz, Planungs-Knopf) und darunter die
            // Beschreibung in voller Breite. Titel und Beschreibung duerfen
            // NICHT in einer Zeile stehen: die Beschreibung bekaeme nur die
            // Restbreite neben Distanz und Knopf und braeche pro Wort um.
            for (session in week.sessions) {
                Row(
                    modifier = Modifier.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    WeekdayLabel(coreTexts.format.weekdayShort(session.day))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = sessionTitle(session, coreTexts),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                // Ziel-Last neben den Kilometern, wenn der Plan
                                // sie kennt — alte Plaene ohne `targetLoad`
                                // zeigen weiterhin nur die Distanz.
                                text = session.targetLoad
                                    ?.let {
                                        stringResource(
                                            R.string.training_plan_session_km_load,
                                            session.targetKm,
                                            it.roundToInt(),
                                        )
                                    }
                                    ?: stringResource(R.string.common_value_km, session.targetKm.toString()),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            sessionProgress[session]?.let { entry ->
                                SessionStatusIcon(entry.status)
                            }
                            // Am Zielevent gibt es nichts zu generieren — die
                            // Strecke steht schon (siehe canGenerateRouteFor).
                            if (isCurrent && onPlanRoute != null &&
                                canGenerateRouteFor(session)
                            ) {
                                // Ohne Groessenangabe: `IconButton` bringt die
                                // 48-dp-Mindestflaeche von Material selbst mit.
                                // `Modifier.size(32.dp)` unterlief sie — bei
                                // einem Knopf, der in einer eng gesetzten
                                // Einheitenzeile neben zwei Textspalten sitzt
                                // und deshalb erst recht getroffen werden will.
                                IconButton(onClick = { onPlanRoute(session) }) {
                                    Icon(
                                        Icons.Filled.Route,
                                        // "Runde", nicht "Route": Das Ergebnis ist ein generierter
                                        // Rundkurs (siehe KDoc oben und `RouteGenerationSheet.kt`,
                                        // das denselben Vorschlag ebenfalls "Runde" nennt) — Route
                                        // meint in dieser App eine geplante Strecke von A nach B.
                                        contentDescription = stringResource(
                                            R.string.training_plan_route_cd,
                                            sessionTitle(session, coreTexts),
                                        ),
                                        tint = theme.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                        Text(
                            text = sessionDescription(session, coreTexts),
                            style = MaterialTheme.typography.bodyMedium,
                            color = theme.onSurfaceVariant,
                        )
                        if (insights != null) {
                            SessionTargetLines(
                                targets = planSessionTargets(session, insights),
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Status-Marke einer Einheit: gruener Haken (erledigt), gelber Haken
 * (teilweise), gedaempftes Kreuz (verpasst). „Offen" bekommt bewusst keine
 * Marke — eine Zeile ohne Symbol *ist* die offene Einheit, und ein viertes
 * Symbol wuerde die Ausnahmen verwaessern. Ein Kalendertag Toleranz und die
 * 60-%-Schwelle stecken in `:core` ([weekSessionProgress]).
 */
@Composable
private fun SessionStatusIcon(status: PlanSessionStatus) {
    val coreTexts = LocalCoreTexts.current
    val signals = LocalSignalColors.current
    val (icon, tint) = when (status) {
        PlanSessionStatus.OFFEN -> return
        PlanSessionStatus.ERLEDIGT -> Icons.Filled.CheckCircle to signals.good
        PlanSessionStatus.TEILWEISE -> Icons.Filled.CheckCircle to signals.caution
        PlanSessionStatus.VERPASST ->
            Icons.Filled.Cancel to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Spacer(modifier = Modifier.width(6.dp))
    Icon(
        icon,
        contentDescription = planSessionStatusLabel(status, coreTexts),
        tint = tint,
        modifier = Modifier.size(16.dp),
    )
}

/**
 * „Diese Woche im Plan": nur die Einheiten der **laufenden** Woche als Liste —
 * Tag, Klartext-Titel („Locker 45 km", [plainSessionTitle]) und darunter eine
 * gedaempfte Zeile, was tatsaechlich gefahren wurde oder wie die Einheit
 * gemeint ist ([plainSessionHint]). Erledigte Einheiten tragen ein ✓, die
 * heutige ist getoent und hat einen **beschrifteten** Knopf „Runde".
 *
 * Vorlage ist `.pday` im Prototyp `docs/design/prototyp-klartext.html`. Keine
 * GA1/Last-Begriffe im Titel: Die stehen weiter in den Wochenkarten hinter
 * „Alle Wochen ansehen" ([PlanWeekCard]).
 *
 * @param onPlanRoute baut zur Einheit eine passende Runde und wechselt auf die
 *   Karte (`AppViewModel.requestRouteGeneration`).
 */
@Composable
fun CurrentWeekCard(
    week: TrainingWeek,
    plan: TrainingPlan,
    rides: List<RideInfo>,
    onPlanRoute: (TrainingSession) -> Unit,
    rideLoads: Map<String, Double> = emptyMap(),
    headline: String? = null,
    insights: TrainingInsights? = null,
    ftpW: Double? = null,
    onMoveSessionDay: ((fromDay: String, toDay: String) -> Unit)? = null,
    onStartOutdoorWorkout: ((ErgWorkout) -> Unit)? = null,
) {
    val coreTexts = LocalCoreTexts.current
    val formats = LocalAppFormats.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val theme = MaterialTheme.colorScheme
    val progress = weekSessionProgress(week, rides, rideLoads = rideLoads).associateBy { it.session }
    val todays = sessionsForDay(plan).toSet()
    val ridesById = rides.associateBy { it.id }
    var movingSession by remember { mutableStateOf<TrainingSession?>(null) }

    AtlasCard(modifier = Modifier.fillMaxWidth()) {
        Column {
            // Kopf der Karte: welche Planwoche das ist („Woche 1 von 9 ·
            // Aufbau") — steht hier statt als ueberlange Abschnittsueberschrift.
            if (headline != null) {
                Text(
                    text = headline,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = CardPadding, end = CardPadding, top = 14.dp, bottom = 10.dp),
                )
                // Phase der Woche (Grundlage/Aufbau/Spezifisch/Testwoche), sofern
                // sie mehr sagt als der Wochentyp in der Ueberschrift.
                val phaseLabel = planWeekPhases(plan).getOrNull(week.index)
                    ?.let { coreTexts.training.trainingPhase(it) }
                    ?.takeIf { it != coreTexts.training.weekKind(week.kind) }
                if (phaseLabel != null) {
                    Text(
                        text = phaseLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = theme.onSurfaceVariant,
                        modifier = Modifier.padding(start = CardPadding, end = CardPadding, bottom = 8.dp),
                    )
                }
                HorizontalDivider(color = theme.outlineVariant, modifier = Modifier.padding(horizontal = CardPadding))
            }
            week.sessions.forEachIndexed { i, session ->
                if (i > 0) HorizontalDivider(color = theme.outlineVariant, modifier = Modifier.padding(horizontal = CardPadding))
                val isToday = session in todays
                val entry = progress[session]
                val done = entry?.status == PlanSessionStatus.ERLEDIGT ||
                    entry?.status == PlanSessionStatus.TEILWEISE
                val ridden = entry?.rideId?.let { ridesById[it] }
                val subline = when {
                    done && ridden != null -> stringResource(
                        R.string.training_plan_session_ridden,
                        ridden.name,
                        formats.km(ridden.stats.distanceKm),
                    )
                    isToday -> stringResource(
                        R.string.training_plan_session_today,
                        plainSessionHint(session, plan.goal, coreTexts),
                    )
                    entry?.status == PlanSessionStatus.VERPASST -> stringResource(R.string.training_plan_session_skipped)
                    else -> plainSessionHint(session, plan.goal, coreTexts)
                }
                val rowColor = if (isToday) theme.primaryContainer else theme.surface.copy(alpha = 0f)
                val textColor = if (isToday) theme.onPrimaryContainer else theme.onSurface
                val mutedColor = if (isToday) theme.onPrimaryContainer.copy(alpha = 0.8f) else theme.onSurfaceVariant
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(rowColor)
                        .padding(horizontal = CardPadding, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = coreTexts.format.weekdayShort(session.day),
                        style = MaterialTheme.typography.labelLarge,
                        color = mutedColor,
                        modifier = Modifier.width(40.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(plainSessionTitle(session, coreTexts), style = MaterialTheme.typography.titleSmall, color = textColor)
                        Text(subline, style = MaterialTheme.typography.bodySmall, color = mutedColor)
                        if (session.isEvent && !done && onMoveSessionDay != null) {
                            Text(
                                stringResource(R.string.training_plan_event_fixed_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = mutedColor,
                            )
                        }
                        if (insights != null && !done) {
                            SessionTargetLines(
                                targets = planSessionTargets(session, insights),
                                color = mutedColor,
                            )
                        }
                    }
                    when {
                        done -> {
                            val c = if (entry.status == PlanSessionStatus.ERLEDIGT) trainingGood else trainingCaution
                            TagPill(
                                text = "✓",
                                containerColor = c.copy(alpha = 0.15f),
                                contentColor = c,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                        isToday && canGenerateRouteFor(session) -> {
                            // Beschriftet statt nur Symbol: „Runde" ist im
                            // Woerterbuch des Redesigns der generierte
                            // Rundkurs — genau das, was hier entsteht.
                            FilledTonalButton(
                                onClick = { onPlanRoute(session) },
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                modifier = Modifier.padding(start = 8.dp).height(36.dp),
                            ) {
                                Icon(Icons.Filled.Route, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.training_plan_loop_action))
                            }
                        }
                    }
                    if (!done && ftpW != null) {
                        val title = plainSessionTitle(session, coreTexts)
                        val fitWorkout = ergWorkoutFor(session, title)
                        if (fitWorkout != null) {
                            if (onStartOutdoorWorkout != null) {
                                IconButton(
                                    onClick = { onStartOutdoorWorkout(fitWorkout) },
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.DirectionsBike,
                                        contentDescription = stringResource(R.string.training_workouts_start_outdoor),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        shareFitWorkout(
                                            context = context,
                                            title = title,
                                            workout = fitWorkout,
                                            ftpW = ftpW,
                                        )
                                    }
                                },
                            ) {
                                Icon(
                                    Icons.Filled.Share,
                                    contentDescription = stringResource(R.string.indoor_app_workouts_export_fit),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                    if (!done && !session.isEvent && onMoveSessionDay != null) {
                        val title = plainSessionTitle(session, coreTexts)
                        IconButton(onClick = { movingSession = session }) {
                            Icon(
                                Icons.Filled.EditCalendar,
                                contentDescription = stringResource(R.string.training_plan_move_day_cd, title),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    val moving = movingSession
    if (moving != null && onMoveSessionDay != null) {
        val eventDays = week.eventDays()
        AlertDialog(
            onDismissRequest = { movingSession = null },
            title = { Text(stringResource(R.string.training_plan_move_day_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (dayCode in PLAN_WEEK_DAYS) {
                        TextButton(
                            onClick = {
                                onMoveSessionDay(moving.day, dayCode)
                                movingSession = null
                            },
                            enabled = dayCode != moving.day && dayCode !in eventDays,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            val dayName = coreTexts.format.weekdayLong(dayCode)
                            Text(
                                text = if (dayCode in eventDays) {
                                    stringResource(R.string.training_plan_move_day_event, dayName)
                                } else {
                                    dayName
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { movingSession = null }) {
                    Text(stringResource(R.string.common_action_cancel))
                }
            },
        )
    }
}

/**
 * „Plan und Ziel passen nicht zusammen" — die Tragfaehigkeitskarte, seit dem
 * Redesign „Klartext" im Trainings-Tab direkt unter der Zielkarte statt auf
 * der Startseite.
 *
 * **Bewusst eine Kopie** von `PlanFeasibilityCard` aus
 * `ui/today/TodayCards.kt` (dort `internal`, Paket `today`): Die Startseite
 * wurde parallel umgebaut und hoert auf, die Karte zu zeigen; ihr Original
 * faellt dort mit weg. Inhalt und Gestaltung sind unveraendert — Feststellung
 * statt Frage, `caution`-Farbe, Zahlenzeile statt Fliesstext —, nur fuehrt
 * „Ziel anpassen" hier direkt ins Zielblatt statt in diesen Tab.
 *
 * Quittiert wird mit demselben Schluessel wie bisher
 * (`AppViewModel.acknowledgePlanFeasibility`): Ein neuer oder veraenderter
 * Plan zeigt sie automatisch wieder.
 */
@Composable
fun TrainingPlanFeasibilityCard(
    feasibility: PlanFeasibility,
    onAdjustGoal: () -> Unit,
    onAcknowledge: () -> Unit,
) {
    val cautionColor = LocalSignalColors.current.caution
    val formats = LocalAppFormats.current
    AtlasCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(CardPadding)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Echte Warnung: das Umriss-Warndreieck in Warnfarbe (einheitlicher
                // Icon-Stil, siehe TrainingNotices.kt).
                Icon(
                    TrainingWarningIcon,
                    contentDescription = null,
                    tint = cautionColor,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.training_plan_feasibility_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Fact(
                    label = stringResource(R.string.training_plan_feasibility_longest_label),
                    value = stringResource(R.string.common_value_km, feasibility.longestRideKm.toString()),
                    compact = true,
                )
                Fact(
                    label = stringResource(R.string.training_plan_feasibility_goal_label),
                    value = stringResource(R.string.common_value_km, formats.km(feasibility.goalDistanceKm)),
                    compact = true,
                )
                feasibility.suggestedDistanceKm?.let { suggested ->
                    Fact(
                        label = stringResource(R.string.training_plan_feasibility_supports_label),
                        value = stringResource(R.string.common_value_km, suggested.toString()),
                        compact = true,
                        valueColor = cautionColor,
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            // Zwei Textknoepfe rechtsbuendig, wie in einem Dialog: kein
            // gefuellter Knopf (der gehoert dem Ziel), und keine helle
            // Flaeche, die auf der weissen Karte unsichtbar waere.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = onAdjustGoal,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                ) { Text(stringResource(R.string.training_plan_feasibility_adjust_action)) }
                TextButton(onClick = onAcknowledge) { Text(stringResource(R.string.training_plan_feasibility_ack_action)) }
            }
        }
    }
}
