package de.trailscape.app.ui.indoor

import de.trailscape.core.indoor.ErgStep
import de.trailscape.core.indoor.ErgStepKind
import de.trailscape.core.indoor.ErgWorkout
import de.trailscape.core.indoor.LibraryWorkout
import de.trailscape.core.indoor.WorkoutCategory
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

class WorkoutShareTest {

    private lateinit var tempDir: File

    @BeforeTest
    fun setUp() {
        tempDir = Files.createTempDirectory("trailscape-workout-share").toFile()
    }

    @AfterTest
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun writesValidFitWorkoutFile() {
        val workout = ErgWorkout(
            title = "Sweet Spot 2x10",
            steps = listOf(
                ErgStep(kind = ErgStepKind.WARMUP, durationS = 300, ftpFraction = 0.55),
                ErgStep(kind = ErgStepKind.WORK, durationS = 600, ftpFraction = 0.90),
                ErgStep(kind = ErgStepKind.COOLDOWN, durationS = 300, ftpFraction = 0.50),
            ),
        )
        val file = writeFitWorkoutFile(
            dir = tempDir,
            title = workout.title,
            workout = workout,
            ftpW = 250.0,
            createdAtMs = 1_700_000_000_000L,
        )

        assertTrue(file.exists())
        assertTrue(file.name.endsWith(".fit"))
        val bytes = file.readBytes()
        assertTrue(bytes.size > 14)
        // FIT header bytes 8..11 must be ".FIT"
        assertTrue(String(bytes.sliceArray(8..11), Charsets.US_ASCII) == ".FIT")
    }

    @Test
    fun writesValidZwoWorkoutXmlFile() {
        val lib = LibraryWorkout(
            id = "test_ss",
            nameDe = "Schwelle Test",
            nameEn = "Threshold Test",
            descriptionDe = "Kurztest",
            descriptionEn = "Short test",
            category = WorkoutCategory.SWEET_SPOT,
            steps = listOf(
                ErgStep(kind = ErgStepKind.WARMUP, durationS = 300, ftpFraction = 0.55),
                ErgStep(kind = ErgStepKind.WORK, durationS = 600, ftpFraction = 0.95),
            ),
        )

        val file = writeZwoWorkoutFile(dir = tempDir, workout = lib, german = false)

        assertTrue(file.exists())
        assertTrue(file.name.endsWith(".zwo"))
        val xml = file.readText(Charsets.UTF_8)
        assertTrue(xml.contains("<workout_file>"))
        assertTrue(xml.contains("Threshold Test"))
        assertTrue(xml.contains("<workout>"))
    }
}
