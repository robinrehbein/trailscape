package de.trailscape.app.data

import de.trailscape.app.ui.VITALS_HISTORY_WINDOW_DAYS
import de.trailscape.app.ui.computeInsights
import de.trailscape.app.ui.localOfEpochMs
import de.trailscape.app.ui.readTrainingProfile
import de.trailscape.core.RideLoadFactsStore
import de.trailscape.core.RideSummary
import de.trailscape.core.TrainingPlan
import de.trailscape.core.applyPlanScheduleOverrides
import de.trailscape.core.effectivePlan
import de.trailscape.core.i18n.CoreTexts
import de.trailscape.core.loadPlan
import de.trailscape.core.readVitalsHistory

/**
 * Der wirksame Plan ([effectivePlan]) fuer Stellen ohne ViewModel:
 * Erinnerung, Widget, Uhr. Rechnet mit derselben Auswertung wie die
 * Oberflaeche ([computeInsights] mit gespeichertem Profil, Vitalwerten und
 * Last-Cache), damit alle denselben Tag und dasselbe Wochenziel nennen.
 *
 * Die Auswertung laeuft nur, wenn der Plan ueberhaupt angepasst werden kann
 * (eine Woche ist vorbei, kein Rezeptplan). Scheitert sie, entscheiden die
 * Kilometer allein; die Verschiebungen gelten in jedem Fall.
 *
 * Blockierend (Dateizugriff): nur von einem IO-Kontext aufrufen.
 */
internal fun loadEffectivePlan(rides: List<RideSummary>, nowMs: Long, texts: CoreTexts): TrainingPlan? {
    val plan = loadPlan(AppServices.trainingPlanStore) ?: return null
    val store = AppServices.keyValueStore
    val insights = if (plan.recipe == null && plan.weeks.any { it.end <= nowMs }) {
        runCatching {
            val now = localOfEpochMs(nowMs)
            computeInsights(
                rides = rides,
                vitals = readVitalsHistory(store).takeUnless { it.isEmpty }
                    ?.toSummary(now = now, days = VITALS_HISTORY_WINDOW_DAYS),
                profile = readTrainingProfile(store),
                now = now,
                factsStore = KeepingFactsStore(AppServices.rideLoadCacheStore),
                loadRide = { AppServices.rideStorage.loadRide(it) },
                texts = texts,
            )
        }.getOrNull()
    } else {
        null
    }
    return effectivePlan(
        plan = plan,
        overrides = PlanOverridesStore.read(store),
        rides = rides,
        now = nowMs,
        currentCtl = insights?.latest?.ctl,
        rideLoads = insights?.rideLoads?.mapValues { it.value.load }.orEmpty(),
        texts = texts,
    ).plan
}

/**
 * Der gespeicherte Plan nur mit den verschobenen Tagen, **ohne** Anpassung —
 * fuer die Erfolge (docs/erfolge.md, Entscheidung 5).
 */
internal fun loadScheduledPlan(): TrainingPlan? =
    loadPlan(AppServices.trainingPlanStore)
        ?.let { applyPlanScheduleOverrides(it, PlanOverridesStore.read(AppServices.keyValueStore)) }

/**
 * Der geteilte Last-Cache, ohne aufzuraeumen: Die Tourliste eines
 * Hintergrundlaufs kann aelter sein als die der offenen App und wuerfe sonst
 * deren frische Eintraege weg.
 */
private class KeepingFactsStore(private val shared: RideLoadFactsStore) : RideLoadFactsStore by shared {
    override fun retainAll(ids: Set<String>) = Unit
}
