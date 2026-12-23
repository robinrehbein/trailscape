package de.trailscape.app.record

import android.content.Context
import de.trailscape.app.R
import de.trailscape.core.ExplorerTile
import de.trailscape.core.OutdoorGameLoop
import de.trailscape.core.OutdoorGameState
import de.trailscape.core.OutdoorWorkoutController
import de.trailscape.core.OutdoorWorkoutCue
import de.trailscape.core.OutdoorWorkoutSnapshot
import de.trailscape.core.TrackPoint
import de.trailscape.core.haversineM
import de.trailscape.core.indoor.ErgWorkout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Das fuer draussen gewaehlte Workout — vorgemerkt oder schon laufend. */
data class ActiveOutdoorWorkout(
    val workout: ErgWorkout,
    val ftpW: Double,
)

/**
 * Was eine Aufzeichnung ueber die reine Spur hinaus begleitet: das gefuehrte
 * Workout samt Ansagen und das Outdoor-Spiel (neue Gebiete, XP).
 *
 * ## Warum am Prozess und nicht im Dienst oder ViewModel
 * Beides lag frueher in der Komposition des Karten-Screens und starb mit
 * Tab-Wechsel und Bildschirmsperre. Ein ViewModel haengt an der Activity, die
 * waehrend der Fahrt verschwinden darf. Der [RecordingService] wiederum lebt
 * noch nicht, wenn ein Workout **vor** dem Start vorgemerkt wird. Also gehoert
 * der Zustand dem Prozess (`AppServices.outdoorRideCompanion`), und der Dienst
 * treibt ihn direkt an: Start, Punkt, Takt, Ende. Bewusst keine Sammler auf den
 * Flows des [RecordingRepository] — ein `StateFlow` verschluckt
 * Zwischenstaende, und beim Ende stehen dort schon wieder Nullen.
 *
 * Alle Methoden sind thread-sicher: Der Dienst ruft vom Aufzeichnungs-Thread,
 * die Oberflaeche vom Main-Thread, der Kachelbestand kommt von IO. Die
 * hereingereichten Funktionen laufen ausserhalb der Sperre (bis auf [powerW]).
 *
 * @param loadExploredTiles alle bereits entdeckten Kacheln ohne die Tour mit
 *   der uebergebenen ID; laeuft im [scope] und darf dauern.
 * @param announce spricht einen Hinweis; prueft den Hauptschalter selbst.
 * @param credit schreibt XP und Drops gut — je Aufzeichnung hoechstens einmal.
 */
class OutdoorRideCompanion(
    private val scope: CoroutineScope,
    private val loadExploredTiles: suspend (rideId: String) -> Set<ExplorerTile>,
    private val announce: (OutdoorWorkoutCue) -> Unit,
    private val credit: (xp: Long, drops: Long) -> Unit,
    private val powerW: () -> Int?,
) {
    private val lock = Any()
    private var workoutRun: WorkoutRun? = null
    private var gameRun: GameRun? = null

    private val _workout = MutableStateFlow<ActiveOutdoorWorkout?>(null)
    private val _workoutSnapshot = MutableStateFlow<OutdoorWorkoutSnapshot?>(null)
    private val _gameState = MutableStateFlow(OutdoorGameState())

    /** Das gewaehlte Workout, `null` ohne. */
    val workout: StateFlow<ActiveOutdoorWorkout?> = _workout.asStateFlow()

    /** Stand des laufenden Workouts; `null`, solange nicht aufgezeichnet wird. */
    val workoutSnapshot: StateFlow<OutdoorWorkoutSnapshot?> = _workoutSnapshot.asStateFlow()

    /** Spielstand der laufenden Aufzeichnung; leer, bis der Kachelbestand da ist. */
    val gameState: StateFlow<OutdoorGameState> = _gameState.asStateFlow()

    // ------------------------------------------------------------- Workout

    /**
     * Waehlt ein Workout. Seine Uhr beginnt mit dem naechsten Takt der
     * Aufzeichnung — waehrend der Fahrt also sofort, sonst mit deren Beginn.
     */
    fun startWorkout(workout: ErgWorkout, ftpW: Double) = synchronized(lock) {
        workoutRun = WorkoutRun(OutdoorWorkoutController(workout, ftpW))
        _workoutSnapshot.value = null
        _workout.value = ActiveOutdoorWorkout(workout, ftpW)
    }

    fun clearWorkout() = synchronized(lock) {
        workoutRun = null
        _workoutSnapshot.value = null
        _workout.value = null
    }

    /** Ueberspringt den laufenden Abschnitt des Workouts. */
    fun skipWorkoutStep() {
        val cue = synchronized(lock) {
            val run = workoutRun ?: return
            val elapsedMs = run.lastElapsedMs ?: return
            run.controller.skipStep(run.elapsedS(elapsedMs))
            evaluateWorkout(elapsedMs, always = true)
        }
        cue?.let(announce)
    }

    // -------------------------------------------------- nur fuer den Dienst

    /**
     * Eine Aufzeichnung beginnt — oder geht weiter: Nach einem Dienst-Neustart
     * im selben Prozess laeuft der vorhandene Stand einfach weiter. Nach einem
     * Prozesstod werden die geretteten [points] nachgerechnet; gutgeschrieben
     * war davon noch nichts, denn das passiert erst am Ende.
     */
    internal fun onRecordingStarted(rideId: String, points: List<TrackPoint> = emptyList()) {
        if (synchronized(lock) { gameRun?.rideId == rideId }) return
        // Eine Aufzeichnung ohne Ende (Dienst vom System abgeraeumt) abschliessen.
        onRecordingEnded()

        val run = GameRun(rideId)
        var distanceM = 0.0
        points.forEachIndexed { i, point ->
            if (i > 0) distanceM += haversineM(points[i - 1], point)
            run.add(point, distanceM / 1000, point.time ?: 0L)
        }
        synchronized(lock) { gameRun = run }

        scope.launch {
            // Ein Lesefehler soll nicht die ganze Fahrt um ihre XP bringen.
            val tiles = runCatching { loadExploredTiles(rideId) }.getOrDefault(emptySet())
            val known = tiles.mapTo(HashSet(), OutdoorGameLoop::tileKey)
            val reward = synchronized(lock) {
                run.seed(known)
                if (gameRun === run) _gameState.value = run.state
                // Schon beendet: [onRecordingEnded] konnte noch nichts gutschreiben.
                run.takeIf { it.ended }?.state
            }
            reward?.let(::creditIfAny)
        }
    }

    /** Ein angenommener Punkt samt Gesamtdistanz und aktiver Fahrzeit. */
    internal fun onPoint(point: TrackPoint, distanceKm: Double, elapsedMs: Long, nowMs: Long) {
        val cue = synchronized(lock) {
            val run = gameRun ?: return
            run.add(point, distanceKm, nowMs)
            _gameState.value = run.state
            // Bei gesperrtem Bildschirm haelt zwischen zwei Punkten auch der
            // Sekundentakt des Dienstes an; der Punkt weckt die CPU verlaesslich.
            evaluateWorkout(elapsedMs, always = false)
        }
        cue?.let(announce)
    }

    /** Sekundentakt der Aufzeichnung mit der aktiven Fahrzeit (ohne Pausen). */
    internal fun onTick(elapsedMs: Long) {
        val cue = synchronized(lock) {
            if (gameRun == null) return
            evaluateWorkout(elapsedMs, always = true)
        }
        cue?.let(announce)
    }

    /**
     * Die Aufzeichnung ist zu Ende: schreibt den Spielstand gut und raeumt das
     * Workout ab. Ohne laufende Aufzeichnung (auch beim zweiten Aufruf) wirkungslos.
     */
    internal fun onRecordingEnded() {
        val reward = synchronized(lock) {
            val run = gameRun ?: return
            gameRun = null
            run.ended = true
            _gameState.value = OutdoorGameState()
            clearWorkout()
            // Fehlt der Kachelbestand noch, schreibt sein Eintreffen gut.
            run.takeIf { it.seeded }?.state
        }
        reward?.let(::creditIfAny)
    }

    private fun creditIfAny(state: OutdoorGameState) {
        if (state.sessionXp > 0L || state.sessionDrops > 0L) credit(state.sessionXp, state.sessionDrops)
    }

    /** Rechnet das Workout weiter; ohne [always] nur in einer neuen Sekunde. Nur unter [lock]. */
    private fun evaluateWorkout(elapsedMs: Long, always: Boolean): OutdoorWorkoutCue? {
        val run = workoutRun ?: return null
        val elapsedS = run.elapsedS(elapsedMs)
        val sameSecond = run.lastElapsedMs?.let { run.elapsedS(it) == elapsedS } ?: false
        run.lastElapsedMs = elapsedMs
        if (sameSecond && !always) return null
        val (snapshot, cue) = run.controller.tick(elapsedS, powerW())
        _workoutSnapshot.value = snapshot
        return cue
    }

    /** Ein Workout mit eigener Uhr: Null ist die Fahrzeit beim ersten Takt. */
    private class WorkoutRun(val controller: OutdoorWorkoutController) {
        private var startMs: Long? = null
        var lastElapsedMs: Long? = null

        fun elapsedS(elapsedMs: Long): Int {
            val start = startMs ?: elapsedMs.also { startMs = it }
            return ((elapsedMs - start) / 1000L).coerceAtLeast(0L).toInt()
        }
    }

    /**
     * Das Spiel einer Aufzeichnung. Bis der Kachelbestand da ist, sammelt es
     * die Punkte nur und rechnet sie dann mit ihren echten Zeiten nach —
     * bekanntes Gelaende wird so nie als neu gemeldet, neues geht nicht verloren.
     */
    private class GameRun(val rideId: String) {
        private class Input(val point: TrackPoint, val distanceKm: Double, val gradePct: Double, val nowMs: Long)

        private var loop: OutdoorGameLoop? = null
        private val pending = ArrayList<Input>()
        private var lastPoint: TrackPoint? = null
        var ended = false
        var state = OutdoorGameState()
            private set
        val seeded: Boolean get() = loop != null

        fun add(point: TrackPoint, distanceKm: Double, nowMs: Long) {
            val input = Input(point, distanceKm, gradePct(lastPoint, point), nowMs)
            lastPoint = point
            loop?.let { update(it, input) } ?: pending.add(input)
        }

        fun seed(known: Set<Long>) {
            val seeded = OutdoorGameLoop(previouslyExploredTiles = known)
            pending.forEach { update(seeded, it) }
            pending.clear()
            loop = seeded
        }

        private fun update(loop: OutdoorGameLoop, input: Input) {
            state = loop.update(
                nowMs = input.nowMs,
                lat = input.point.lat,
                lon = input.point.lon,
                eleM = input.point.ele,
                distanceKm = input.distanceKm,
                gradePct = input.gradePct,
            )
        }

        private fun gradePct(prev: TrackPoint?, point: TrackPoint): Double {
            val from = prev?.ele ?: return 0.0
            val to = point.ele ?: return 0.0
            return ((to - from) / haversineM(prev, point).coerceAtLeast(1.0) * 100.0).coerceIn(-25.0, 25.0)
        }
    }
}

/** Der gesprochene Satz zu einem Workout-Hinweis, in der Sprache von [context]. */
internal fun workoutCueText(context: Context, cue: OutdoorWorkoutCue): String = when (cue) {
    is OutdoorWorkoutCue.StepStarted ->
        context.getString(R.string.map_outdoor_workout_tts_step, cue.stepIndex + 1, cue.targetW)
    is OutdoorWorkoutCue.Countdown10s ->
        context.getString(R.string.map_outdoor_workout_tts_next10, cue.nextTargetW)
    OutdoorWorkoutCue.Finished -> context.getString(R.string.map_outdoor_workout_tts_done)
}
