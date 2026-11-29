package de.trailscape.core.indoor

import de.trailscape.core.TrackPoint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkoutLibraryTest {

    @Test
    fun builtInLibraryHas20ValidWorkouts() {
        val all = WorkoutLibrary.builtIn
        assertEquals(20, all.size)
        val ids = all.map { it.id }.toSet()
        assertEquals(20, ids.size, "Alle Workout-IDs muessen eindeutig sein")
        for (w in all) {
            assertTrue(w.steps.isNotEmpty(), "${w.id} braucht Abschnitte")
            assertTrue(w.steps.all { it.durationS > 0 && it.ftpFraction in 0.25..2.5 }, "${w.id} gueltige Schritte")
            assertTrue(w.totalSeconds >= 1800, "${w.id} mindestens 30 min")
            assertTrue(w.estimatedTss > 0, "${w.id} TSS > 0")
            assertTrue(w.intensityFactor > 0.3, "${w.id} IF > 0.3")
            assertTrue(w.title(true).isNotBlank() && w.title(false).isNotBlank())
        }
        val ramp = WorkoutLibrary.byId("ftp_ramp_test")
        assertNotNull(ramp)
        assertTrue(ramp.isRampTest)
    }

    @Test
    fun zwoParseAndRoundTrip() {
        val sampleZwo = """
            <?xml version="1.0" encoding="UTF-8"?>
            <workout_file>
              <name>Zwift SST Test</name>
              <description>Classic Sweet Spot</description>
              <workout>
                <Warmup Duration="300" PowerLow="0.50" PowerHigh="0.75"/>
                <IntervalsT Repeat="2" OnDuration="600" OffDuration="180" OnPower="0.90" OffPower="0.55"/>
                <SteadyState Duration="300" Power="0.70"/>
                <Cooldown Duration="300" PowerLow="0.60" PowerHigh="0.45"/>
              </workout>
            </workout_file>
        """.trimIndent()

        val parsed = WorkoutCodec.parseZwo(sampleZwo)
        assertEquals("Zwift SST Test", parsed.nameEn)
        assertEquals("Classic Sweet Spot", parsed.descriptionEn)
        assertEquals(300 + 2 * (600 + 180) + 300 + 300, parsed.totalSeconds)

        val exported = WorkoutCodec.toZwo(parsed, german = false)
        val reParsed = WorkoutCodec.parseZwo(exported)
        assertEquals(parsed.totalSeconds, reParsed.totalSeconds)
        assertEquals(parsed.steps.size, reParsed.steps.size)
    }

    @Test
    fun mrcParseAndRoundTrip() {
        val sampleMrc = """
            [COURSE HEADER]
            VERSION = 2
            UNITS = ENGLISH
            DESCRIPTION = 2x10 Threshold
            FILE NAME = threshold_2x10.mrc
            MINUTES PERCENT
            [END COURSE HEADER]
            [COURSE DATA]
            0.00 55
            5.00 55
            5.00 100
            15.00 100
            15.00 50
            20.00 50
            20.00 100
            30.00 100
            30.00 45
            35.00 45
            [END COURSE DATA]
        """.trimIndent()

        val parsed = WorkoutCodec.parseMrcOrErg(sampleMrc)
        assertEquals("threshold_2x10", parsed.nameEn)
        assertEquals(35 * 60, parsed.totalSeconds)

        val mrcOut = WorkoutCodec.toMrc(parsed, german = false)
        val reParsed = WorkoutCodec.parseMrcOrErg(mrcOut)
        assertEquals(parsed.totalSeconds, reParsed.totalSeconds)
    }

    @Test
    fun ergWattsFileUsesFtpConversion() {
        val sampleErg = """
            [COURSE HEADER]
            FILE NAME = watt_test.erg
            MINUTES WATTS
            [END COURSE HEADER]
            [COURSE DATA]
            0.0 200
            10.0 200
            [END COURSE DATA]
        """.trimIndent()

        val parsed = WorkoutCodec.parseMrcOrErg(sampleErg, ftpW = 250.0)
        assertEquals(1, parsed.steps.size)
        assertEquals(0.80, parsed.steps[0].ftpFraction, 0.001)
    }

    @Test
    fun customWorkoutJsonRoundTrip() {
        val list = listOf(WorkoutLibrary.byId("sst_2x20")!!.copy(id = "custom_1", isCustom = true))
        val encoded = WorkoutCodec.encodeCustomList(list)
        val decoded = WorkoutCodec.decodeCustomList(encoded)
        assertEquals(1, decoded.size)
        assertEquals("custom_1", decoded[0].id)
        assertEquals(list[0].totalSeconds, decoded[0].totalSeconds)
    }

    @Test
    fun rampTestComputesFtpAs75PercentOfBestMinute() {
        // 5 min warmup @120W, then 8 steps of 60s from 160W to 300W (+20W/min)
        val start = 1_700_000_000_000L
        val points = mutableListOf<TrackPoint>()
        var sec = 0
        repeat(300) {
            points += TrackPoint(lat = 50.0, lon = 7.0, ele = 100.0, time = start + sec * 1000L, power = 120)
            sec++
        }
        for (stage in 0 until 8) {
            val w = 160 + stage * 20
            repeat(60) {
                points += TrackPoint(lat = 50.0, lon = 7.0, ele = 100.0, time = start + sec * 1000L, power = w)
                sec++
            }
        }
        val eval = FtpRampTest.evaluateRampTest(points, previousFtpW = 210)
        assertNotNull(eval)
        assertEquals(300, eval.peakWindowPowerW)
        assertEquals(225, eval.estimatedFtpW) // 300 * 0.75 = 225
        assertEquals(15, eval.deltaFromPreviousW)
    }

    @Test
    fun rampTestReturnsNullWhenTooShort() {
        val points = List(120) { i -> TrackPoint(lat = 50.0, lon = 7.0, time = i * 1000L, power = 200) }
        assertNull(FtpRampTest.evaluateRampTest(points))
    }
}
