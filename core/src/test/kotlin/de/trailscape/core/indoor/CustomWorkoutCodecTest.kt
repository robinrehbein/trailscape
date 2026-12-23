package de.trailscape.core.indoor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CustomWorkoutCodecTest {

    private fun sampleWorkout(): CustomWorkout = CustomWorkout(
        id = "cw_1",
        name = "Threshold 3x8",
        description = "Warmup + three threshold blocks with cadence target.",
        createdAtMs = 1_780_000_000_000L,
        updatedAtMs = 1_780_000_100_000L,
        blocks = listOf(
            CustomWorkoutBlock(id = "b1", type = CustomBlockType.WARMUP, ftpPercent = 55, durationS = 300),
            CustomWorkoutBlock(id = "b2", type = CustomBlockType.INTERVAL, ftpPercent = 100, durationS = 480, targetCadenceRpm = 95),
            CustomWorkoutBlock(id = "b3", type = CustomBlockType.RECOVERY, ftpPercent = 50, durationS = 240, targetCadenceRpm = 80),
            CustomWorkoutBlock(id = "b4", type = CustomBlockType.COOLDOWN, ftpPercent = 45, durationS = 300),
        ),
    )

    @Test
    fun singleWorkoutJsonRoundTripPreservesAllFields() {
        val original = sampleWorkout()
        val encoded = CustomWorkoutCodec.encodeWorkout(original)
        val decoded = CustomWorkoutCodec.decodeWorkout(encoded)

        assertEquals(original.id, decoded.id)
        assertEquals(original.name, decoded.name)
        assertEquals(original.description, decoded.description)
        assertEquals(original.createdAtMs, decoded.createdAtMs)
        assertEquals(original.updatedAtMs, decoded.updatedAtMs)
        assertEquals(original.blocks, decoded.blocks)
        assertEquals(original.totalDurationS, decoded.totalDurationS)
        assertEquals(original.estimatedTss, decoded.estimatedTss)
    }

    @Test
    fun listJsonRoundTripAndLegacyFormatCompatibility() {
        val list = listOf(sampleWorkout())
        val encoded = CustomWorkoutCodec.encodeList(list)
        val decoded = CustomWorkoutCodec.decodeList(encoded)
        assertEquals(1, decoded.size)
        assertEquals(list[0], decoded[0])

        // Also reads legacy WorkoutCodec custom list format cleanly
        val legacy = WorkoutCodec.encodeCustomList(listOf(sampleWorkout().toLibraryWorkout()))
        val decodedLegacy = CustomWorkoutCodec.decodeList(legacy)
        assertEquals(1, decodedLegacy.size)
        assertEquals("cw_1", decodedLegacy[0].id)
        assertEquals(list[0].totalDurationS, decodedLegacy[0].totalDurationS)
    }

    @Test
    fun convertsToErgWorkoutAndLibraryWorkoutCompatibly() {
        val workout = sampleWorkout()
        val erg = workout.toErgWorkout()
        assertEquals("Threshold 3x8", erg.title)
        assertEquals(4, erg.steps.size)
        assertEquals(ErgStepKind.WARMUP, erg.steps[0].kind)
        assertEquals(ErgStepKind.WORK, erg.steps[1].kind)
        assertEquals(1.00, erg.steps[1].ftpFraction, 0.001)
        assertEquals(ErgStepKind.RECOVER, erg.steps[2].kind)
        assertEquals(ErgStepKind.COOLDOWN, erg.steps[3].kind)
        assertEquals(1320, erg.totalS)

        val lib = workout.toLibraryWorkout()
        assertTrue(lib.isCustom)
        assertEquals(WorkoutCategory.CUSTOM, lib.category)
        assertNull(lib.cadenceTargetForStep(0))
        assertEquals(95, lib.cadenceTargetForStep(1))
        assertEquals(80, lib.cadenceTargetForStep(2))
        assertNull(lib.cadenceTargetForStep(3))
    }

    @Test
    fun validationCatchesInvalidFieldsAndRejectsUnsafeEncoding() {
        val blankName = sampleWorkout().copy(name = "   ")
        assertFalse(CustomWorkoutCodec.isValid(blankName))
        assertTrue(CustomWorkoutCodec.validate(blankName).contains(CustomWorkoutValidationError.BlankName))
        assertFailsWith<IllegalArgumentException> { CustomWorkoutCodec.encodeWorkout(blankName) }

        val emptyBlocks = sampleWorkout().copy(blocks = emptyList())
        assertTrue(CustomWorkoutCodec.validate(emptyBlocks).contains(CustomWorkoutValidationError.EmptyBlocks))

        val badFtp = sampleWorkout().copy(
            blocks = listOf(CustomWorkoutBlock(id = "x", type = CustomBlockType.INTERVAL, ftpPercent = 10, durationS = 60)),
        )
        assertTrue(CustomWorkoutCodec.validate(badFtp).any { it is CustomWorkoutValidationError.InvalidFtpPercent })

        val badDuration = sampleWorkout().copy(
            blocks = listOf(CustomWorkoutBlock(id = "x", type = CustomBlockType.INTERVAL, ftpPercent = 90, durationS = 3)),
        )
        assertTrue(CustomWorkoutCodec.validate(badDuration).any { it is CustomWorkoutValidationError.InvalidDuration })

        val badCadence = sampleWorkout().copy(
            blocks = listOf(CustomWorkoutBlock(id = "x", type = CustomBlockType.INTERVAL, ftpPercent = 90, durationS = 60, targetCadenceRpm = 210)),
        )
        assertTrue(CustomWorkoutCodec.validate(badCadence).any { it is CustomWorkoutValidationError.InvalidCadence })
    }

    @Test
    fun decodeListHandlesCorruptJsonGracefully() {
        assertEquals(emptyList(), CustomWorkoutCodec.decodeList(""))
        assertEquals(emptyList(), CustomWorkoutCodec.decodeList("{not-json"))
        assertNull(CustomWorkoutCodec.decodeWorkoutOrNull("{bad"))
        assertNotNull(CustomWorkoutCodec.decodeWorkoutOrNull(CustomWorkoutCodec.encodeWorkout(sampleWorkout())))
    }

    private fun imported(name: String, description: String, stepCount: Int): CustomWorkout =
        CustomWorkout.fromLibraryWorkout(
            LibraryWorkout(
                id = "zwo_1",
                nameDe = name,
                nameEn = name,
                descriptionDe = description,
                descriptionEn = description,
                category = WorkoutCategory.CUSTOM,
                steps = List(stepCount) { ErgStep(ErgStepKind.WORK, 60, 0.9) },
                isCustom = true,
            ),
        )

    @Test
    fun importTruncatesOverlongNameAndDescriptionToAValidWorkout() {
        val workout = imported("n".repeat(200), "d".repeat(900), stepCount = 3)
        assertEquals(CustomWorkoutCodec.MAX_NAME_LENGTH, workout.name.length)
        assertEquals(CustomWorkoutCodec.MAX_DESCRIPTION_LENGTH, workout.description.length)
        assertTrue(CustomWorkoutCodec.isValid(workout))
    }

    @Test
    fun importTruncationDoesNotSplitSurrogatePairs() {
        val bike = "\uD83D\uDEB4"
        val workout = imported(
            name = "n".repeat(CustomWorkoutCodec.MAX_NAME_LENGTH - 1) + bike,
            description = "d".repeat(CustomWorkoutCodec.MAX_DESCRIPTION_LENGTH - 1) + bike,
            stepCount = 1,
        )
        assertEquals("n".repeat(CustomWorkoutCodec.MAX_NAME_LENGTH - 1), workout.name)
        assertEquals("d".repeat(CustomWorkoutCodec.MAX_DESCRIPTION_LENGTH - 1), workout.description)
    }

    @Test
    fun importKeepsAllBlocksAndReportsTooMany() {
        val workout = imported("Lang", "", stepCount = CustomWorkoutCodec.MAX_BLOCKS + 1)
        assertEquals(CustomWorkoutCodec.MAX_BLOCKS + 1, workout.blocks.size)
        assertEquals(
            listOf<CustomWorkoutValidationError>(
                CustomWorkoutValidationError.TooManyBlocks(CustomWorkoutCodec.MAX_BLOCKS),
            ),
            CustomWorkoutCodec.validate(workout),
        )
    }
}
