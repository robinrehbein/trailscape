package de.trailscape.app.data

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import de.trailscape.app.i18n.AppLocale
import de.trailscape.app.reminder.loadDueReminder
import de.trailscape.app.testing.TestLocales
import de.trailscape.app.ui.AppViewModel
import de.trailscape.app.ui.ScreenshotApplication
import de.trailscape.app.ui.TodayDecision
import de.trailscape.app.ui.currentTodayDecision
import de.trailscape.app.ui.rememberTodayDecision
import de.trailscape.app.widget.ladeGeraetestand
import de.trailscape.core.Goal
import de.trailscape.core.HeuteVorschlag
import de.trailscape.core.PLAN_WEEK_DAYS
import de.trailscape.core.ReminderSettings
import de.trailscape.core.ReminderState
import de.trailscape.core.Ride
import de.trailscape.core.RideStats
import de.trailscape.core.TrainingPlan
import de.trailscape.core.TrainingSession
import de.trailscape.core.assessFitness
import de.trailscape.core.eventDays
import de.trailscape.core.generatePlan
import de.trailscape.core.i18n.CoreTextsDe
import de.trailscape.core.i18n.sessionTitle
import de.trailscape.core.readShownHeute
import de.trailscape.core.savePlan
import de.trailscape.core.writeShownHeute
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Eine Verschiebung gilt ueberall: Erinnerung, Widget-Stand und „Heute" lesen
 * den wirksamen Plan — auch nach einer Woche unter Soll, in der `adaptPlan`
 * die laufende Woche neu baut (Woche 0 hat hier gar keine Tour).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = TestLocales.DE, application = ScreenshotApplication::class)
class EffectivePlanLoaderTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val viewModels = mutableListOf<ViewModelStore>()
    private val monday = LocalDate.of(2026, 1, 5)

    private fun ms(at: LocalDateTime): Long = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private lateinit var plan: TrainingPlan

    /** Eine Einheit der angepassten zweiten Woche und ein freier Tag dort. */
    private lateinit var session: TrainingSession
    private lateinit var freeDay: String

    private fun at(day: String): LocalDateTime =
        monday.plusDays(7L + PLAN_WEEK_DAYS.indexOf(day)).atTime(8, 0)

    @Before
    fun seed() {
        AppServices.rideStorage.listSummaries().summaries.forEach { AppServices.rideStorage.deleteRide(it.id) }
        AppServices.keyValueStore.remove(PlanOverridesStore.STORAGE_KEY)
        val start = ms(monday.atTime(12, 0))
        plan = generatePlan(
            Goal(name = "Ziel", distanceKm = 100.0, ascentM = 1000.0, date = ms(monday.plusDays(75).atTime(9, 0))),
            assessFitness(emptyList(), now = start),
            now = start,
            texts = CoreTextsDe,
        )
        savePlan(AppServices.trainingPlanStore, plan)
        val week = assertNotNull(loadEffectivePlan(emptyList(), ms(at("Mo")), CoreTextsDe)).weeks[1]
        assertNotEquals(plan.weeks[1], week, "Die Woche muss angepasst sein, sonst prueft der Test nichts")
        session = week.sessions.first()
        freeDay = PLAN_WEEK_DAYS.first { d -> week.sessions.none { it.day == d } }
    }

    @After
    fun cleanUp() {
        viewModels.forEach { it.clear() }
        AppServices.rideStorage.listSummaries().summaries.forEach { AppServices.rideStorage.deleteRide(it.id) }
        AppServices.keyValueStore.remove(PlanOverridesStore.STORAGE_KEY)
        savePlan(AppServices.trainingPlanStore, null)
    }

    private fun move() = PlanOverridesStore(AppServices.keyValueStore).moveDay(1, session.day, freeDay)

    @Test
    fun `die Erinnerung nennt die Einheit am neuen Tag und am alten den Ruhetag`() {
        val texts = AppLocale.coreTexts(context)
        val settings = ReminderSettings(dailySessionEnabled = true)
        fun text(day: String) = loadDueReminder(context, at(day), settings, ReminderState())?.text
        val sessionText = texts.today.reminderSession(sessionTitle(session, texts), session.targetKm)
        val rest = texts.today.reminderRestDay()
        assertEquals(sessionText, text(session.day))
        assertEquals(rest, text(freeDay))

        move()

        assertEquals(sessionText, text(freeDay))
        assertEquals(rest, text(session.day))
    }

    @Test
    fun `der Widget-Stand traegt den angepassten Plan samt Verschiebung`() {
        val before = assertNotNull(ladeGeraetestand(context, ms(at("Mo"))).plan).weeks[1]
        move()
        val after = assertNotNull(ladeGeraetestand(context, ms(at("Mo"))).plan).weeks[1]
        assertEquals(session.copy(day = freeDay), after.sessions.single { it.day == freeDay })
        assertTrue(after.sessions.none { it.day == session.day })
        assertEquals(before.targetKm, after.targetKm)
        assertNotEquals(plan.weeks[1].targetKm, after.targetKm)
    }

    private fun newViewModel(): AppViewModel {
        val factory = viewModelFactory { initializer { AppViewModel() } }
        val vm = ViewModelProvider(ViewModelStore().also { viewModels += it }, factory)[AppViewModel::class.java]
        val deadline = System.currentTimeMillis() + 10_000
        while (vm.plan.value == null || vm.ridesLoading.value) {
            check(System.currentTimeMillis() < deadline) { "Zeitueberschreitung" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        return vm
    }

    @Test
    fun `Heute aendert sich sofort nach dem Verschieben`() {
        val vm = newViewModel()
        var oldDay: TodayDecision? = null
        var newDay: TodayDecision? = null
        compose.setContent {
            oldDay = rememberTodayDecision(vm, at(session.day))
            newDay = rememberTodayDecision(vm, at(freeDay))
        }
        compose.waitForIdle()
        assertEquals(session.day, oldDay?.todaySession?.day)
        assertEquals(true, newDay?.planRestDay)

        vm.movePlanSessionDay(1, session.day, freeDay)
        compose.waitForIdle()

        assertEquals(true, oldDay?.planRestDay)
        assertEquals(freeDay, newDay?.todaySession?.day)
        assertEquals(session.title, newDay?.todaySession?.title)
    }

    @Test
    fun `der Tag des Zielevents laesst sich weder weg- noch hinschieben`() {
        val vm = newViewModel()
        val week = plan.weeks.last { it.eventDays().isNotEmpty() }
        val race = week.eventDays().single()
        val free = PLAN_WEEK_DAYS.first { it != race }

        vm.movePlanSessionDay(week.index, race, free)
        vm.movePlanSessionDay(week.index, free, race)
        assertEquals(emptyList(), vm.planOverrides.value)

        vm.movePlanSessionDay(0, race, free)
        assertEquals(1, vm.planOverrides.value.size, "andere Wochen sind frei")
    }

    @Test
    fun `mit Touren und Lasten rechnet der Hintergrund denselben Plan wie die Oberflaeche`() {
        // Hier mit der echten Uhr: Die Auswertung des ViewModels liest sie selbst.
        val lastMonday = LocalDate.now().minusDays(LocalDate.now().dayOfWeek.value - 1L + 7L)
        fun ride(id: String, day: LocalDate, km: Double) = Ride(
            id = id,
            name = id,
            createdAt = ms(day.atTime(9, 0)),
            updatedAt = 1L,
            points = emptyList(),
            stats = RideStats(distanceKm = km, ascentM = 100.0, descentM = 100.0, durationS = (km * 180).toInt(), movingTimeS = (km * 180).toInt()),
        )
        val history = (1..8).map { ride("alt-$it", lastMonday.minusDays(it * 4L), 40.0) }
        AppServices.rideStorage.saveRides(history + ride("schwach", lastMonday.plusDays(2), 12.0))
        val start = ms(lastMonday.atTime(8, 0))
        savePlan(
            AppServices.trainingPlanStore,
            generatePlan(
                Goal(name = "Ziel", distanceKm = 100.0, ascentM = 1000.0, date = ms(lastMonday.plusDays(75).atTime(9, 0))),
                assessFitness(history, now = start),
                now = start,
                currentCtl = 30.0,
                texts = CoreTextsDe,
            ),
        )
        move()

        val vm = newViewModel()
        val deadline = System.currentTimeMillis() + 10_000
        while (vm.insights.value.rideLoads.size < 9) {
            check(System.currentTimeMillis() < deadline) { "Zeitueberschreitung" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        val shown = assertNotNull(currentTodayDecision(vm).displayPlan)
        assertNotEquals(vm.plan.value?.weeks?.get(1)?.targetKm, shown.weeks[1].targetKm)
        val summaries = AppServices.rideStorage.listSummaries().summaries
        assertEquals(shown, loadEffectivePlan(summaries, System.currentTimeMillis(), CoreTextsDe))
    }

    @Test
    fun `Verschieben von heute verwirft den fuer die Uhr gemerkten Vorschlag`() {
        val vm = newViewModel()
        val today = LocalDate.now()
        val code = PLAN_WEEK_DAYS[today.dayOfWeek.value - 1]
        val others = PLAN_WEEK_DAYS.filter { it != code }
        val shown = HeuteVorschlag(
            tagEpochTag = today.toEpochDay(), drinnen = false, minuten = 60, erledigt = false, gewaehlt = false,
        )
        writeShownHeute(AppServices.keyValueStore, shown)
        vm.movePlanSessionDay(1, others[0], others[1])
        assertEquals(shown, readShownHeute(AppServices.keyValueStore, today))
        vm.movePlanSessionDay(1, code, others[0])
        assertNull(readShownHeute(AppServices.keyValueStore, today))
    }
}
