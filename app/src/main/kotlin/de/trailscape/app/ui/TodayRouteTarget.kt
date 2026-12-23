package de.trailscape.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.trailscape.app.data.AppServices
import de.trailscape.app.i18n.LocalCoreTexts
import de.trailscape.app.i18n.UiText
import de.trailscape.app.ui.today.TodayEffort
import de.trailscape.app.ui.today.TodayOffer
import de.trailscape.app.ui.today.offeredTarget
import de.trailscape.app.ui.today.todayEffort
import de.trailscape.app.widget.ShownWeekTarget
import de.trailscape.core.PlanDayOverride
import de.trailscape.core.RideFact
import de.trailscape.core.RideSummary
import de.trailscape.core.TodayRoute
import de.trailscape.core.TrainingPlan
import de.trailscape.core.TrainingSession
import de.trailscape.core.TrainingWeek
import de.trailscape.core.WeeklyGoalProgress
import de.trailscape.core.currentWeekIndex
import de.trailscape.core.decideTodayRoute
import de.trailscape.core.effectivePlan
import de.trailscape.core.i18n.CoreTexts
import de.trailscape.core.restDayRideTarget
import de.trailscape.core.sessionsForDay
import de.trailscape.core.suggestWeeklyGoal
import de.trailscape.core.weeklyGoalProgress
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Alles, was „heute" ausmacht — einmal gerechnet fuer jede Stelle, die davon
 * spricht: „Heute", der Knopf „★ Heute 45 km" auf der Karte und der
 * Losfahren-Dialog des Aufnahme-Knopfs.
 *
 * ## Warum ein gemeinsames Ergebnis
 * Bisher rechneten die Karte und der Dialog eine verkuerzte Kette (die
 * inzwischen entfernte Funktion `rememberTodayRoute`): angepasster Plan → heutige Einheit →
 * [decideTodayRoute]. Was fehlte, war der **Plan-Ruhetag** — den kannte nur
 * `today/TodayScreen.kt`. An einem planfreien Tag stand deshalb oben „Heute
 * ist Ruhetag" und auf der Karte die volle Tagesrunde. Jetzt gibt es genau
 * eine Kette, und [offer] ist die eine Antwort auf „was biete ich an?".
 *
 * @param displayPlan der an die gefahrene Realitaet angepasste Plan samt
 *   verschobener Tage (`effectivePlan`).
 * @param currentWeek die laufende Planwoche — nur, wenn heute wirklich in ihr
 *   liegt; vor Planbeginn und nach Planende `null`.
 * @param planRestDay heute liegt in einer Planwoche, aber ohne Einheit.
 * @param offer die angebotene Runde, oder `null` (Zieltag, oder kein Ziel).
 */
data class TodayDecision(
    val displayPlan: TrainingPlan?,
    val todaySession: TrainingSession?,
    val currentWeek: TrainingWeek?,
    val planRestDay: Boolean,
    val route: TodayRoute,
    val effort: TodayEffort,
    val offer: TodayOffer?,
) {
    /** Einheiten der laufenden Planwoche (leer ohne Plan). */
    val weekSessions: List<TrainingSession> get() = currentWeek?.sessions.orEmpty()

    /**
     * Der Ruhetag-Grund, wie ihn die Schlagzeile in „Heute" nennt — fuer den
     * Losfahren-Dialog, damit beide dasselbe sagen ([restHeadline]).
     */
    val restHeadline: UiText get() = de.trailscape.app.ui.today.restHeadline(route, planRestDay)
}

/**
 * Die Tagesentscheidung als reine Funktion — ohne Compose, damit „Heute" und
 * die Karte nachweislich dasselbe rechnen.
 */
fun decideToday(
    insights: TrainingInsights,
    plan: TrainingPlan?,
    overrides: List<PlanDayOverride>,
    rides: List<RideSummary>,
    nowMs: Long,
    ridesLoading: Boolean = false,
    texts: CoreTexts,
): TodayDecision {
    val displayPlan = plan?.let { current ->
        effectivePlan(
            plan = current,
            overrides = overrides,
            rides = rides,
            now = nowMs,
            currentCtl = insights.latest?.ctl,
            rideLoads = insights.rideLoads.mapValues { entry -> entry.value.load },
            texts = texts,
        ).plan
    }
    // Hoechstens eine Einheit ist das Tagesprogramm; `:core` setzt nie zwei
    // auf denselben Tag.
    val todaySession = displayPlan?.let { sessionsForDay(it, nowMs).firstOrNull() }
    val currentWeek = displayPlan?.let { p ->
        p.weeks.getOrNull(currentWeekIndex(p, nowMs))?.takeIf { nowMs >= it.start && nowMs < it.end }
    }
    val planRestDay = currentWeek != null && todaySession == null
    val route = decideTodayRoute(
        recommendation = insights.recommendation,
        session = todaySession,
        profile = insights.profile,
        recentRides = rides,
        weeklyTarget = insights.weeklyTarget,
        texts = texts,
    )
    val effort = todayEffort(route, planRestDay, currentWeek?.sessions.orEmpty())
    // Solange die Touren noch laden, ist `rides` leer — auch fuer jemanden mit
    // Historie. Die erste Runde waere dann eine Fehlannahme: falsche
    // Schlagzeile, falsche Distanz und ein Auto-Start mit dem falschen Ziel.
    // Bis die Liste steht, gibt es deshalb weder erste Runde noch Angebot.
    if (ridesLoading && route.firstRound) {
        val neutral = route.copy(firstRound = false)
        return TodayDecision(
            displayPlan = displayPlan,
            todaySession = todaySession,
            currentWeek = currentWeek,
            planRestDay = planRestDay,
            route = neutral,
            effort = todayEffort(neutral, planRestDay, currentWeek?.sessions.orEmpty()),
            offer = null,
        )
    }
    return TodayDecision(
        displayPlan = displayPlan,
        todaySession = todaySession,
        currentWeek = currentWeek,
        planRestDay = planRestDay,
        route = route,
        effort = effort,
        offer = offeredTarget(route, effort, restDayRideTarget(insights.profile, rides, texts)),
    )
}

/**
 * „Jetzt", aber mit dem Kalendertag als Takt: beim Zurueckkehren in die App
 * ([LifecycleResumeEffect]) neu gelesen und nur dann uebernommen, wenn ein
 * neuer Tag begonnen hat — und, solange die Stelle sichtbar ist, zusaetzlich
 * puenktlich zum naechsten Tagesanfang.
 *
 * Vorher stand hier ein schlichtes `remember { LocalDateTime.now() }`. Wer die
 * App abends offen liess und morgens wieder hervorholte, sah den Vortag —
 * samt dessen Einheit und dessen Ruhetag. Nur beim Tageswechsel neu zu setzen
 * haelt die davon abhaengigen Rechnungen (Plan anpassen, Tagesentscheidung)
 * ruhig: ein gewoehnliches Zurueckkehren am selben Tag aendert nichts.
 *
 * Der Wecker zum Tagesanfang deckt den Fall ab, in dem kein Pause/Resume
 * kommt: die Karte bleibt ueber Mitternacht offen (Navigation, Nachtfahrt).
 * Er laeuft nur zwischen Resume und Pause, im Hintergrund wartet also nichts;
 * nach dem Zurueckkehren uebernimmt das Resume.
 */
@Composable
fun rememberNow(): LocalDateTime {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(now.toLocalDate()) {
        val fresh = LocalDateTime.now()
        if (fresh.toLocalDate() != now.toLocalDate()) now = fresh
        val alarm = scope.launch {
            // Eine Sekunde Luft, damit `now()` sicher schon im neuen Tag liegt.
            delay(millisUntilNextDay(LocalDateTime.now()) + 1_000)
            now = LocalDateTime.now()
        }
        onPauseOrDispose { alarm.cancel() }
    }
    return now
}

/**
 * Millisekunden von [from] bis zum naechsten Tagesanfang in der
 * Systemzeitzone — ueber [ZoneId] gerechnet, damit Sommer-/Winterzeit-Naechte
 * (23 bzw. 25 h) stimmen.
 */
internal fun millisUntilNextDay(from: LocalDateTime, zone: ZoneId = ZoneId.systemDefault()): Long {
    val start = from.atZone(zone)
    val next = from.toLocalDate().plusDays(1).atStartOfDay(zone)
    return (next.toInstant().toEpochMilli() - start.toInstant().toEpochMilli()).coerceAtLeast(0)
}

/**
 * [decideToday] fuer eine Composable-Stelle, mit den Flows des [AppViewModel]
 * und dem tagesgenauen [rememberNow].
 */
@Composable
fun rememberTodayDecision(appViewModel: AppViewModel, now: LocalDateTime = rememberNow()): TodayDecision {
    val coreTexts = LocalCoreTexts.current
    val insights by appViewModel.insights.collectAsStateWithLifecycle()
    val plan by appViewModel.plan.collectAsStateWithLifecycle()
    val overrides by appViewModel.planOverrides.collectAsStateWithLifecycle()
    val rides by appViewModel.rides.collectAsStateWithLifecycle()
    val ridesLoading by appViewModel.ridesLoading.collectAsStateWithLifecycle()
    val nowMs = remember(now) { now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
    return remember(insights, plan, overrides, rides, nowMs, ridesLoading, coreTexts) {
        decideToday(insights, plan, overrides, rides, nowMs, ridesLoading, coreTexts)
    }
}

/** [decideToday] mit dem Augenblicksstand des [AppViewModel], ausserhalb einer Komposition. */
internal fun currentTodayDecision(appViewModel: AppViewModel): TodayDecision = decideToday(
    insights = appViewModel.insights.value,
    plan = appViewModel.plan.value,
    overrides = appViewModel.planOverrides.value,
    rides = appViewModel.rides.value,
    nowMs = System.currentTimeMillis(),
    texts = AppServices.coreTexts(),
)

/**
 * Das Wochenziel dieser Woche — die EINE Zahl, die „Heute" zeigt und die das
 * Tourblatt nach der Fahrt meint („Wochenziel geschafft", „Noch 22 km bis zum
 * Wochenziel"). Vorher stand die Ableitung nur in `today/TodayScreen.kt`;
 * zwei Kopien liefen frueher oder spaeter auseinander.
 *
 * Regel: Eine laufende Planwoche mit Kilometerziel gewinnt. Ohne sie — oder
 * mit 0 km, dieselbe Regel wie im Widget — gilt das mitwachsende Ziel aus
 * `core/…/WeeklyGoal.kt` ([suggestWeeklyGoal]).
 *
 * @property targetKm das Ziel in km, `null` ohne jedes Ziel.
 * @property adaptive Stand zum mitwachsenden Ziel; `null`, wenn die Planwoche
 *   gilt (oder es keins gibt).
 */
data class WeekTarget(val targetKm: Int?, val adaptive: WeeklyGoalProgress?)

/** [WeekTarget] als reine Funktion — fuer „Heute" und die Karte dieselbe Rechnung. */
fun weekTarget(currentWeek: TrainingWeek?, facts: List<RideFact>, today: LocalDate): WeekTarget {
    val planTargetKm = currentWeek?.targetKm?.takeIf { it > 0 }
    val adaptive = if (planTargetKm == null) {
        suggestWeeklyGoal(facts, today)?.let { weeklyGoalProgress(it, facts, today) }
    } else {
        null
    }
    return WeekTarget(planTargetKm ?: adaptive?.goal?.targetKm, adaptive)
}

/**
 * Das Wochenziel in km ausserhalb der Oberflaeche (Dienste, die Uhr nach der
 * Fahrt).
 *
 * Damit dieselbe Zahl herauskommt wie auf „Heute":
 *  1. Hat „Heute" fuer diese Woche schon ein Ziel gezeigt ([shown], notiert
 *     von `AppViewModel.rememberShownWeekTarget`), gilt genau das — dieselbe
 *     Vorrangregel wie im Widget (`widget/WidgetState.kt`).
 *  2. Sonst [weekTarget] mit der Planwoche von [plan] — dem wirksamen Plan aus
 *     `loadEffectivePlan` — (nur, wenn
 *     [nowMs] wirklich in ihr liegt): Planziel > 0, sonst [suggestWeeklyGoal].
 *
 * @return das Ziel in km, `null` ohne jedes Ziel.
 */
fun weekTargetKmOutsideUi(
    plan: TrainingPlan?,
    facts: List<RideFact>,
    today: LocalDate,
    nowMs: Long,
    shown: ShownWeekTarget?,
): Int? {
    shown?.takeIf { it.monday == today.with(DayOfWeek.MONDAY) && it.targetKm > 0 }?.let { return it.targetKm }
    val planWeek = plan?.let { p ->
        p.weeks.getOrNull(currentWeekIndex(p, nowMs))?.takeIf { nowMs >= it.start && nowMs < it.end }
    }
    return weekTarget(planWeek, facts, today).targetKm
}

/** [weekTarget] fuer eine Composable-Stelle, mit der Planwoche aus [decision]. */
@Composable
fun rememberWeekTarget(decision: TodayDecision, facts: List<RideFact>, today: LocalDate): WeekTarget =
    remember(decision.currentWeek, facts, today) { weekTarget(decision.currentWeek, facts, today) }
