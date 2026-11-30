package de.trailscape.core.indoor

import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Kategorien der strukturierten Workout-Bibliothek (Vergleich Zwift / TrainerRoad).
 */
enum class WorkoutCategory {
    RECOVERY,
    ENDURANCE,
    TEMPO,
    SWEET_SPOT,
    THRESHOLD,
    VO2MAX,
    ANAEROBIC,
    FTP_TEST,
    CUSTOM,
}

/**
 * Ein strukturiertes Workout aus der Bibliothek, vom Nutzer erstellt oder importiert
 * (`.zwo`, `.mrc`, `.erg`).
 */
data class LibraryWorkout(
    val id: String,
    val nameDe: String,
    val nameEn: String,
    val descriptionDe: String,
    val descriptionEn: String,
    val category: WorkoutCategory,
    val steps: List<ErgStep>,
    val isRampTest: Boolean = false,
    val isCustom: Boolean = false,
    val targetCadencesRpm: List<Int?> = emptyList(),
) {
    val totalSeconds: Int get() = steps.sumOf { it.durationS }
    val durationMinutes: Int get() = (totalSeconds / 60.0).roundToInt()

    /** Optional target cadence (RPM) for step [stepIndex], or `null` if unspecified. */
    fun cadenceTargetForStep(stepIndex: Int): Int? =
        if (stepIndex in targetCadencesRpm.indices) targetCadencesRpm[stepIndex] else null

    /**
     * Geschaetzter Intensity Factor (IF) aus den gewichteten Leistungsanteilen:
     * `IF = (sum(durationS * ftpFraction^4) / totalS)^(1/4)`.
     */
    val intensityFactor: Double
        get() {
            val total = totalSeconds
            if (total <= 0) return 0.0
            val sum4 = steps.sumOf { it.durationS * it.ftpFraction.pow(4.0) }
            return (sum4 / total).pow(0.25)
        }

    /**
     * Geschaetzte Trainingsbelastung (TSS) bei exakter Einhaltung der Zielleistung:
     * `TSS = (totalSeconds / 3600) * IF^2 * 100`.
     */
    val estimatedTss: Int
        get() {
            val hours = totalSeconds / 3600.0
            val ivf = intensityFactor
            return (hours * ivf * ivf * 100.0).roundToInt()
        }

    fun title(german: Boolean): String = if (german) nameDe else nameEn
    fun description(german: Boolean): String = if (german) descriptionDe else descriptionEn

    fun toErgWorkout(german: Boolean): ErgWorkout = ErgWorkout(
        title = title(german),
        steps = steps,
    )
}

/**
 * Kuratierte Workout-Bibliothek mit 20 strukturierten Einheiten fuer alle
 * Trainingszonen (Erholung bis Anaerob) sowie FTP-Stufentest und 20-Min-Test.
 */
object WorkoutLibrary {
    private fun rampSteps(
        kind: ErgStepKind,
        totalSeconds: Int,
        startFrac: Double,
        endFrac: Double,
        segments: Int = 5,
    ): List<ErgStep> {
        val n = segments.coerceAtLeast(1)
        val base = totalSeconds / n
        val rem = totalSeconds % n
        return List(n) { i ->
            val frac = if (n == 1) (startFrac + endFrac) / 2.0 else startFrac + (endFrac - startFrac) * i / (n - 1)
            val rounded = (frac * 100.0).roundToInt() / 100.0
            ErgStep(kind, base + if (i >= n - rem) 1 else 0, rounded)
        }
    }

    private fun repeatIntervals(
        reps: Int,
        workS: Int,
        workFrac: Double,
        restS: Int,
        restFrac: Double,
        includeTrailingRest: Boolean = false,
    ): List<ErgStep> = buildList {
        for (i in 1..reps) {
            add(ErgStep(ErgStepKind.WORK, workS, workFrac))
            if (i < reps || includeTrailingRest) {
                add(ErgStep(ErgStepKind.RECOVER, restS, restFrac))
            }
        }
    }

    /**
     * Standard-FTP-Stufentest (Zwift / TrainerRoad):
     * 5 min lockeres Einfahren @50%, dann jede Minute +6% FTP ab 46% bis 160%
     * (20 Stufen), gefolgt von 10 min Ausfahren @45%.
     */
    fun ftpRampTestWorkout(): LibraryWorkout {
        val steps = buildList {
            add(ErgStep(ErgStepKind.WARMUP, 300, 0.50))
            for (stage in 0 until 20) {
                val frac = ((0.46 + stage * 0.06) * 100.0).roundToInt() / 100.0
                add(ErgStep(ErgStepKind.WORK, 60, frac))
            }
            add(ErgStep(ErgStepKind.COOLDOWN, 600, 0.45))
        }
        return LibraryWorkout(
            id = "ftp_ramp_test",
            nameDe = "FTP-Stufentest",
            nameEn = "FTP Ramp Test",
            descriptionDe = "Steigert jede Minute um 6 % FTP bis zur Erschoepfung. FTP = 75 % der besten Minute.",
            descriptionEn = "Increases by 6% FTP every minute until exhaustion. FTP = 75% of best 1-min power.",
            category = WorkoutCategory.FTP_TEST,
            steps = steps,
            isRampTest = true,
        )
    }

    val builtIn: List<LibraryWorkout> by lazy {
        listOf(
            // 1. Recovery
            LibraryWorkout(
                id = "recovery_spin",
                nameDe = "Lockeres Ausrollen",
                nameEn = "Active Recovery Spin",
                descriptionDe = "30 Minuten sanftes Rollen in Zone 1 zur Regeneration.",
                descriptionEn = "30 minutes of easy Zone 1 spinning for recovery.",
                category = WorkoutCategory.RECOVERY,
                steps = listOf(
                    ErgStep(ErgStepKind.WARMUP, 300, 0.45),
                    ErgStep(ErgStepKind.STEADY, 1200, 0.55),
                    ErgStep(ErgStepKind.COOLDOWN, 300, 0.45),
                ),
            ),
            // 2. Endurance 60
            LibraryWorkout(
                id = "endurance_60",
                nameDe = "Grundlage Z2 (60 min)",
                nameEn = "Endurance Base Z2 (60m)",
                descriptionDe = "Gleichmaessige aerobe Grundlage mit sanftem Ein- und Ausfahren.",
                descriptionEn = "Steady aerobic Zone 2 endurance ride with gradual warmup and cooldown.",
                category = WorkoutCategory.ENDURANCE,
                steps = rampSteps(ErgStepKind.WARMUP, 480, 0.50, 0.65, 4) +
                    listOf(
                        ErgStep(ErgStepKind.STEADY, 1500, 0.68),
                        ErgStep(ErgStepKind.STEADY, 1200, 0.72),
                    ) +
                    rampSteps(ErgStepKind.COOLDOWN, 420, 0.60, 0.45, 3),
            ),
            // 3. Endurance 90
            LibraryWorkout(
                id = "endurance_90",
                nameDe = "Lange Grundlage (90 min)",
                nameEn = "Long Base Ride (90m)",
                descriptionDe = "Ausdauerblock in Zone 2 mit kurzen Tempo-Wechseln gegen Monotonie.",
                descriptionEn = "Extended Zone 2 ride with gentle cadence and tempo variations.",
                category = WorkoutCategory.ENDURANCE,
                steps = rampSteps(ErgStepKind.WARMUP, 600, 0.50, 0.68, 4) +
                    listOf(
                        ErgStep(ErgStepKind.STEADY, 1200, 0.68),
                        ErgStep(ErgStepKind.WORK, 300, 0.78),
                        ErgStep(ErgStepKind.STEADY, 1200, 0.68),
                        ErgStep(ErgStepKind.WORK, 300, 0.78),
                        ErgStep(ErgStepKind.STEADY, 1200, 0.68),
                    ) +
                    rampSteps(ErgStepKind.COOLDOWN, 600, 0.60, 0.45, 4),
            ),
            // 4. Tempo 3x12
            LibraryWorkout(
                id = "tempo_3x12",
                nameDe = "Tempo 3×12 min",
                nameEn = "Tempo 3×12m",
                descriptionDe = "Drei kontrollierte Tempo-Bloecke bei 82 % FTP mit kurzen Pausen.",
                descriptionEn = "Three sustained tempo blocks at 82% FTP with short recoveries.",
                category = WorkoutCategory.TEMPO,
                steps = rampSteps(ErgStepKind.WARMUP, 600, 0.50, 0.75, 4) +
                    repeatIntervals(3, workS = 720, workFrac = 0.82, restS = 240, restFrac = 0.55) +
                    rampSteps(ErgStepKind.COOLDOWN, 360, 0.55, 0.45, 3),
            ),
            // 5. Tempo Bursts
            LibraryWorkout(
                id = "tempo_bursts",
                nameDe = "Tempo mit Antritten",
                nameEn = "Tempo with Bursts",
                descriptionDe = "Tempo-Fahrt mit kurzen 30-Sekunden-Antritten bei 115 % FTP.",
                descriptionEn = "Sustained tempo punctuated by 30-second surges at 115% FTP.",
                category = WorkoutCategory.TEMPO,
                steps = rampSteps(ErgStepKind.WARMUP, 480, 0.50, 0.75, 4) +
                    buildList {
                        repeat(2) { block ->
                            repeat(4) {
                                add(ErgStep(ErgStepKind.STEADY, 210, 0.80))
                                add(ErgStep(ErgStepKind.WORK, 30, 1.15))
                            }
                            if (block == 0) add(ErgStep(ErgStepKind.RECOVER, 300, 0.55))
                        }
                    } +
                    rampSteps(ErgStepKind.COOLDOWN, 360, 0.55, 0.45, 3),
            ),
            // 6. Sweet Spot Short 2x15
            LibraryWorkout(
                id = "sst_2x15",
                nameDe = "Sweet Spot 2×15 min",
                nameEn = "Sweet Spot 2×15m",
                descriptionDe = "Kompakte, hochwirksame Einheit bei 90 % FTP — ideal fuer unter der Woche.",
                descriptionEn = "Time-efficient Sweet Spot session at 90% FTP for busy weekdays.",
                category = WorkoutCategory.SWEET_SPOT,
                steps = rampSteps(ErgStepKind.WARMUP, 480, 0.50, 0.75, 4) +
                    repeatIntervals(2, workS = 900, workFrac = 0.90, restS = 300, restFrac = 0.55) +
                    rampSteps(ErgStepKind.COOLDOWN, 300, 0.55, 0.45, 3),
            ),
            // 7. Sweet Spot Classic 2x20
            LibraryWorkout(
                id = "sst_2x20",
                nameDe = "Sweet Spot 2×20 min",
                nameEn = "Sweet Spot 2×20m",
                descriptionDe = "Der Klassiker fuer aerobe Schwellenleistung: 2×20 min bei 90 % FTP.",
                descriptionEn = "The gold-standard aerobic builder: 2×20 minutes at 90% FTP.",
                category = WorkoutCategory.SWEET_SPOT,
                steps = rampSteps(ErgStepKind.WARMUP, 600, 0.50, 0.75, 4) +
                    repeatIntervals(2, workS = 1200, workFrac = 0.90, restS = 300, restFrac = 0.55) +
                    rampSteps(ErgStepKind.COOLDOWN, 300, 0.55, 0.45, 3),
            ),
            // 8. Sweet Spot 3x15
            LibraryWorkout(
                id = "sst_3x15",
                nameDe = "Sweet Spot 3×15 min",
                nameEn = "Sweet Spot 3×15m",
                descriptionDe = "45 Minuten kumulierte Zeit im Sweet Spot bei 91 % FTP.",
                descriptionEn = "45 minutes of cumulative Sweet Spot work at 91% FTP.",
                category = WorkoutCategory.SWEET_SPOT,
                steps = rampSteps(ErgStepKind.WARMUP, 600, 0.50, 0.75, 4) +
                    repeatIntervals(3, workS = 900, workFrac = 0.91, restS = 240, restFrac = 0.55) +
                    rampSteps(ErgStepKind.COOLDOWN, 360, 0.55, 0.45, 3),
            ),
            // 9. Sweet Spot Pyramid
            LibraryWorkout(
                id = "sst_pyramid",
                nameDe = "Sweet-Spot-Pyramide",
                nameEn = "Sweet Spot Pyramid",
                descriptionDe = "Auf- und absteigende Intervalle (88 % → 94 % → 88 % FTP).",
                descriptionEn = "Ascending and descending Sweet Spot intervals (88% → 94% → 88% FTP).",
                category = WorkoutCategory.SWEET_SPOT,
                steps = rampSteps(ErgStepKind.WARMUP, 480, 0.50, 0.75, 4) +
                    listOf(
                        ErgStep(ErgStepKind.WORK, 480, 0.88),
                        ErgStep(ErgStepKind.RECOVER, 180, 0.55),
                        ErgStep(ErgStepKind.WORK, 600, 0.92),
                        ErgStep(ErgStepKind.RECOVER, 180, 0.55),
                        ErgStep(ErgStepKind.WORK, 480, 0.94),
                        ErgStep(ErgStepKind.RECOVER, 180, 0.55),
                        ErgStep(ErgStepKind.WORK, 480, 0.88),
                    ) +
                    rampSteps(ErgStepKind.COOLDOWN, 360, 0.55, 0.45, 3),
            ),
            // 10. Threshold 4x8
            LibraryWorkout(
                id = "threshold_4x8",
                nameDe = "Schwelle 4×8 min",
                nameEn = "Threshold 4×8m",
                descriptionDe = "Vier harte Schwellenintervalle bei 98 % FTP zur gezielten FTP-Steigerung.",
                descriptionEn = "Four crisp threshold intervals at 98% FTP to raise sustainable power.",
                category = WorkoutCategory.THRESHOLD,
                steps = rampSteps(ErgStepKind.WARMUP, 600, 0.50, 0.80, 4) +
                    repeatIntervals(4, workS = 480, workFrac = 0.98, restS = 240, restFrac = 0.52) +
                    rampSteps(ErgStepKind.COOLDOWN, 360, 0.55, 0.45, 3),
            ),
            // 11. Threshold 2x20
            LibraryWorkout(
                id = "threshold_2x20",
                nameDe = "FTP 2×20 min",
                nameEn = "Classic 2×20m FTP",
                descriptionDe = "Zwei volle 20-Minuten-Bloecke direkt an der Schwelle (100 % FTP).",
                descriptionEn = "Two full 20-minute efforts right at threshold (100% FTP).",
                category = WorkoutCategory.THRESHOLD,
                steps = rampSteps(ErgStepKind.WARMUP, 600, 0.50, 0.80, 4) +
                    repeatIntervals(2, workS = 1200, workFrac = 1.00, restS = 360, restFrac = 0.50) +
                    rampSteps(ErgStepKind.COOLDOWN, 360, 0.55, 0.45, 3),
            ),
            // 12. Over-Unders 3x12
            LibraryWorkout(
                id = "over_unders_3x12",
                nameDe = "Over-Unders 3×12 min",
                nameEn = "Over-Unders 3×12m",
                descriptionDe = "Wechsel zwischen 2 min @95 % und 1 min @106 % FTP fuer Laktat-Toleranz.",
                descriptionEn = "Alternating 2 min @95% and 1 min @106% FTP to build lactate clearance.",
                category = WorkoutCategory.THRESHOLD,
                steps = rampSteps(ErgStepKind.WARMUP, 600, 0.50, 0.80, 4) +
                    buildList {
                        repeat(3) { block ->
                            repeat(4) {
                                add(ErgStep(ErgStepKind.WORK, 120, 0.95))
                                add(ErgStep(ErgStepKind.WORK, 60, 1.06))
                            }
                            if (block < 2) add(ErgStep(ErgStepKind.RECOVER, 300, 0.52))
                        }
                    } +
                    rampSteps(ErgStepKind.COOLDOWN, 360, 0.55, 0.45, 3),
            ),
            // 13. The Gorby (5x5 VO2max)
            LibraryWorkout(
                id = "vo2_5x5",
                nameDe = "VO₂max 5×5 min",
                nameEn = "5×5m VO₂max",
                descriptionDe = "Klassische 5-Minuten-VO₂max-Bloecke bei 110 % FTP mit 5 min Pause.",
                descriptionEn = "Classic 5-minute VO₂max intervals at 110% FTP with equal recovery.",
                category = WorkoutCategory.VO2MAX,
                steps = rampSteps(ErgStepKind.WARMUP, 600, 0.50, 0.80, 4) +
                    repeatIntervals(5, workS = 300, workFrac = 1.10, restS = 300, restFrac = 0.50) +
                    rampSteps(ErgStepKind.COOLDOWN, 300, 0.55, 0.45, 3),
            ),
            // 14. 30/30 Micro-Intervals
            LibraryWorkout(
                id = "vo2_30_30",
                nameDe = "30/30 Mikro-Intervalle",
                nameEn = "30/30 Micro-Intervals",
                descriptionDe = "2 Serien à 10× (30 s @120 % / 30 s @55 %) fuer maximale Sauerstoffaufnahme.",
                descriptionEn = "2 sets of 10× (30s @120% / 30s @55%) to maximize time at VO₂max.",
                category = WorkoutCategory.VO2MAX,
                steps = rampSteps(ErgStepKind.WARMUP, 600, 0.50, 0.80, 4) +
                    repeatIntervals(10, workS = 30, workFrac = 1.20, restS = 30, restFrac = 0.55) +
                    listOf(ErgStep(ErgStepKind.RECOVER, 300, 0.50)) +
                    repeatIntervals(10, workS = 30, workFrac = 1.20, restS = 30, restFrac = 0.55) +
                    rampSteps(ErgStepKind.COOLDOWN, 360, 0.55, 0.45, 3),
            ),
            // 15. Norwegian 4x4
            LibraryWorkout(
                id = "vo2_4x4",
                nameDe = "Norwegische 4×4 min",
                nameEn = "Norwegian 4×4m",
                descriptionDe = "Vier intensive 4-Minuten-Intervalle bei 115 % FTP mit 3 min Pause.",
                descriptionEn = "Four high-intensity 4-minute intervals at 115% FTP with 3 min rest.",
                category = WorkoutCategory.VO2MAX,
                steps = rampSteps(ErgStepKind.WARMUP, 600, 0.50, 0.80, 4) +
                    repeatIntervals(4, workS = 240, workFrac = 1.15, restS = 180, restFrac = 0.50) +
                    rampSteps(ErgStepKind.COOLDOWN, 360, 0.55, 0.45, 3),
            ),
            // 16. Anaerobic 8x1m
            LibraryWorkout(
                id = "anaerobic_8x1",
                nameDe = "Anaerobe Haerte 8×1 min",
                nameEn = "Anaerobic 8×1m",
                descriptionDe = "Acht explosive 1-Minuten-Attacken bei 130 % FTP mit 2 min Erholung.",
                descriptionEn = "Eight sharp 1-minute attacks at 130% FTP with 2-minute recoveries.",
                category = WorkoutCategory.ANAEROBIC,
                steps = rampSteps(ErgStepKind.WARMUP, 600, 0.50, 0.80, 4) +
                    repeatIntervals(8, workS = 60, workFrac = 1.30, restS = 120, restFrac = 0.50) +
                    rampSteps(ErgStepKind.COOLDOWN, 360, 0.55, 0.45, 3),
            ),
            // 17. Pre-Race Opener
            LibraryWorkout(
                id = "race_opener",
                nameDe = "Vorbelastung / Opener",
                nameEn = "Pre-Race Opener",
                descriptionDe = "Kurze Aktivierung am Vortag: lockeres Rollen plus 4 knackige 30-s-Spitzen.",
                descriptionEn = "Short activation ride with 4 snappy 30-second openers for race readiness.",
                category = WorkoutCategory.ANAEROBIC,
                steps = rampSteps(ErgStepKind.WARMUP, 600, 0.50, 0.72, 4) +
                    repeatIntervals(4, workS = 30, workFrac = 1.25, restS = 150, restFrac = 0.55) +
                    listOf(ErgStep(ErgStepKind.STEADY, 480, 0.65)) +
                    rampSteps(ErgStepKind.COOLDOWN, 300, 0.55, 0.45, 3),
            ),
            // 18. Mountain Climber
            LibraryWorkout(
                id = "climbing_sims",
                nameDe = "Bergsimulation",
                nameEn = "Mountain Climber",
                descriptionDe = "Zwei ansteigende Paesse (85 % → 95 % → 105 % FTP) fuer lange Anstiege.",
                descriptionEn = "Two progressive climbs (85% → 95% → 105% FTP) simulating mountain passes.",
                category = WorkoutCategory.THRESHOLD,
                steps = rampSteps(ErgStepKind.WARMUP, 480, 0.50, 0.75, 4) +
                    buildList {
                        repeat(2) { climb ->
                            add(ErgStep(ErgStepKind.WORK, 360, 0.85))
                            add(ErgStep(ErgStepKind.WORK, 300, 0.95))
                            add(ErgStep(ErgStepKind.WORK, 180, 1.05))
                            if (climb == 0) add(ErgStep(ErgStepKind.RECOVER, 360, 0.52))
                        }
                    } +
                    rampSteps(ErgStepKind.COOLDOWN, 360, 0.55, 0.45, 3),
            ),
            // 19. FTP Ramp Test
            ftpRampTestWorkout(),
            // 20. FTP 20-Min Test
            LibraryWorkout(
                id = "ftp_20min_test",
                nameDe = "FTP 20-Minuten-Test",
                nameEn = "FTP 20-Min Test",
                descriptionDe = "Klassisches Protokoll: Einfahren, 5 min Vorbelastung, 20 min Vollgas.",
                descriptionEn = "Classic protocol: warmup, 5-min clearing effort, 20-min max effort.",
                category = WorkoutCategory.FTP_TEST,
                steps = rampSteps(ErgStepKind.WARMUP, 600, 0.50, 0.75, 4) +
                    listOf(
                        ErgStep(ErgStepKind.WORK, 300, 1.10),
                        ErgStep(ErgStepKind.RECOVER, 300, 0.50),
                        ErgStep(ErgStepKind.WORK, 1200, 1.00),
                    ) +
                    rampSteps(ErgStepKind.COOLDOWN, 600, 0.50, 0.42, 3),
            ),
        )
    }

    fun byId(id: String): LibraryWorkout? = builtIn.firstOrNull { it.id == id }

    fun byCategory(category: WorkoutCategory): List<LibraryWorkout> =
        builtIn.filter { it.category == category }
}
