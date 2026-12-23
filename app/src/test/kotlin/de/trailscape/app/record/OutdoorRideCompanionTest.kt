package de.trailscape.app.record

import de.trailscape.core.ExplorerTile
import de.trailscape.core.OutdoorGameState
import de.trailscape.core.OutdoorWorkoutCue
import de.trailscape.core.TrackPoint
import de.trailscape.core.explorerTileAt
import de.trailscape.core.indoor.ErgStep
import de.trailscape.core.indoor.ErgStepKind
import de.trailscape.core.indoor.ErgWorkout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/**
 * Der [OutdoorRideCompanion] ohne Android: Workout-Uhr, Kachelbestand und
 * Gutschrift, angetrieben wie vom `RecordingService`.
 */
class OutdoorRideCompanionTest {

    private val cues = mutableListOf<OutdoorWorkoutCue>()
    private val credits = mutableListOf<Pair<Long, Long>>()

    /** Der Kachelbestand kommt erst, wenn ein Test ihn liefert. */
    private var explored = CompletableDeferred<Set<ExplorerTile>>()

    private val companion = OutdoorRideCompanion(
        scope = CoroutineScope(Dispatchers.Unconfined),
        loadExploredTiles = { explored.await() },
        announce = { cues += it },
        credit = { xp, drops -> credits += xp to drops },
        powerW = { null },
    )

    private val workout = ErgWorkout(
        title = "Intervalle",
        steps = listOf(
            ErgStep(ErgStepKind.WARMUP, durationS = 60, ftpFraction = 0.50),
            ErgStep(ErgStepKind.WORK, durationS = 120, ftpFraction = 0.90),
            ErgStep(ErgStepKind.COOLDOWN, durationS = 60, ftpFraction = 0.50),
        ),
    )

    private val home = TrackPoint(lat = 48.137, lon = 11.575, ele = 500.0, time = 1_000L)
    private val away = TrackPoint(lat = 48.200, lon = 11.650, ele = 500.0, time = 2_000L)

    private fun point(p: TrackPoint, km: Double = 0.1, nowMs: Long = 1_000L) =
        companion.onPoint(p, km, elapsedMs = nowMs, nowMs = nowMs)

    // ------------------------------------------------------------- Workout

    @Test
    fun `Start mitten in der Fahrt beginnt beim ersten Abschnitt`() {
        companion.onRecordingStarted("a")
        companion.onTick(30 * 60_000L)
        companion.startWorkout(workout, 200.0)
        companion.onTick(30 * 60_000L + 1_000L)

        val start = assertNotNull(companion.workoutSnapshot.value)
        assertEquals(0, start.stepIndex)
        assertEquals(60, start.remainingStepS)

        companion.onTick(30 * 60_000L + 61_000L)
        assertEquals(1, companion.workoutSnapshot.value?.stepIndex)
    }

    @Test
    fun `Vor der Aufzeichnung gewaehlt laeuft es erst mit ihr los`() {
        companion.startWorkout(workout, 200.0)
        companion.onTick(5_000L)
        assertNull(companion.workoutSnapshot.value)
        assertEquals(emptyList(), cues)

        companion.onRecordingStarted("a")
        companion.onTick(0L)
        companion.onTick(20_000L)
        assertEquals(40, companion.workoutSnapshot.value?.remainingStepS)
    }

    @Test
    fun `Pause haelt die Workout-Uhr an`() {
        companion.onRecordingStarted("a")
        companion.startWorkout(workout, 200.0)
        companion.onTick(0L)
        // Der Dienst tickt in der Pause mit stehender Fahrzeit weiter.
        repeat(100) { companion.onTick(20_000L) }
        assertEquals(40, companion.workoutSnapshot.value?.remainingStepS)
    }

    @Test
    fun `Ueberspringen wirkt sofort und bleibt bestehen`() {
        companion.onRecordingStarted("a")
        companion.startWorkout(workout, 200.0)
        companion.onTick(0L)
        companion.onTick(10_000L)
        companion.skipWorkoutStep()
        assertEquals(1, companion.workoutSnapshot.value?.stepIndex)

        companion.onTick(20_000L)
        assertEquals(1, companion.workoutSnapshot.value?.stepIndex)
        assertEquals(110, companion.workoutSnapshot.value?.remainingStepS)
    }

    @Test
    fun `Jeder Hinweis kommt genau einmal, auch aus Takt und Punkt derselben Sekunde`() {
        companion.onRecordingStarted("a")
        companion.startWorkout(workout, 200.0)
        for (s in 0L..300L) {
            companion.onTick(s * 1000)
            point(home, nowMs = s * 1000 + 200)
        }
        assertEquals(3, cues.filterIsInstance<OutdoorWorkoutCue.StepStarted>().size)
        assertEquals(2, cues.filterIsInstance<OutdoorWorkoutCue.Countdown10s>().size)
        assertEquals(1, cues.count { it == OutdoorWorkoutCue.Finished })
    }

    @Test
    fun `Punkte treiben das Workout weiter, wenn der Takt schlaeft`() {
        companion.onRecordingStarted("a")
        companion.startWorkout(workout, 200.0)
        companion.onTick(0L)
        point(home, nowMs = 61_000L)
        assertEquals(1, companion.workoutSnapshot.value?.stepIndex)
        assertIs<OutdoorWorkoutCue.StepStarted>(cues.last())
    }

    @Test
    fun `Das Ende der Aufzeichnung raeumt das Workout ab`() {
        companion.onRecordingStarted("a")
        companion.startWorkout(workout, 200.0)
        companion.onTick(0L)
        companion.onRecordingEnded()
        assertNull(companion.workout.value)
        assertNull(companion.workoutSnapshot.value)

        cues.clear()
        companion.onRecordingStarted("b")
        companion.onTick(0L)
        assertNull(companion.workoutSnapshot.value)
        assertEquals(emptyList(), cues)
    }

    @Test
    fun `Ein gescheiterter Start laesst das vorgemerkte Workout stehen`() {
        companion.startWorkout(workout, 200.0)
        companion.onRecordingEnded()
        assertNotNull(companion.workout.value)
    }

    // --------------------------------------------------------------- Spiel

    @Test
    fun `Bekannte Kachel bringt nichts, neue schon`() {
        explored.complete(setOf(explorerTileAt(home.lat, home.lon)))
        companion.onRecordingStarted("a")
        point(home)
        assertEquals(0, companion.gameState.value.newTilesConquered)
        assertNull(companion.gameState.value.toastEvent)

        point(away, nowMs = 2_000L)
        assertEquals(1, companion.gameState.value.newTilesConquered)
        companion.onRecordingEnded()
        assertEquals(listOf(25L to 75L), credits)
    }

    @Test
    fun `Bis der Bestand da ist, wird nichts gemeldet und danach nachgerechnet`() {
        companion.onRecordingStarted("a")
        point(home)
        point(away, nowMs = 2_000L)
        assertEquals(OutdoorGameState(), companion.gameState.value)

        explored.complete(setOf(explorerTileAt(home.lat, home.lon)))
        assertEquals(1, companion.gameState.value.newTilesConquered)
        assertEquals(25L, companion.gameState.value.sessionXp)
    }

    @Test
    fun `Gutgeschrieben wird genau einmal`() {
        explored.complete(emptySet())
        companion.onRecordingStarted("a")
        point(home)
        companion.onRecordingEnded()
        companion.onRecordingEnded()
        assertEquals(listOf(25L to 75L), credits)
        assertEquals(OutdoorGameState(), companion.gameState.value)
    }

    @Test
    fun `Stopp vor dem Bestand schreibt genau einmal nach, ohne die naechste Fahrt zu beruehren`() {
        val late = explored
        companion.onRecordingStarted("a")
        point(home)
        companion.onRecordingEnded()
        assertEquals(emptyList(), credits)

        explored = CompletableDeferred()
        companion.onRecordingStarted("b")
        late.complete(emptySet())
        assertEquals(listOf(25L to 75L), credits)
        assertEquals(OutdoorGameState(), companion.gameState.value)
    }

    @Test
    fun `Dienst-Neustart im selben Prozess setzt fort statt neu zu zaehlen`() {
        explored.complete(emptySet())
        companion.onRecordingStarted("a")
        point(home)
        companion.onRecordingStarted("a", listOf(home))
        point(home, nowMs = 2_000L)
        assertEquals(1, companion.gameState.value.newTilesConquered)
        companion.onRecordingEnded()
        assertEquals(listOf(25L to 75L), credits)
    }

    @Test
    fun `Nach einem Prozesstod zaehlen die geretteten Punkte einmal`() {
        explored.complete(setOf(explorerTileAt(home.lat, home.lon)))
        companion.onRecordingStarted("a", listOf(home, away))
        assertEquals(1, companion.gameState.value.newTilesConquered)
        // Rund 8,9 km zwischen den Punkten: eine Kachel und acht Kilometer.
        point(away, km = 8.95, nowMs = 10_000L)
        companion.onRecordingEnded()
        assertEquals(listOf(25L + 8 * 20L to 75L + 8 * 45L), credits)
    }
}
