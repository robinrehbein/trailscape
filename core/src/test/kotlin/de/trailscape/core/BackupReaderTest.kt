package de.trailscape.core

import de.trailscape.core.i18n.CoreTextsDe
import de.trailscape.core.indoor.CustomBlockType
import de.trailscape.core.indoor.CustomWorkout
import de.trailscape.core.indoor.CustomWorkoutBlock
import java.io.InputStream
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Tests fuer den streamenden Leser [readBackupStream] und die Zusatzfelder ([BackupExtras]). */
class BackupReaderTest {

    private fun ride(id: String, points: Int = 3) = Ride(
        id = id,
        name = "Tour \"$id\" {[ä\\",
        createdAt = 1_700_000_000_000L,
        updatedAt = 1_700_000_500_000L,
        points = (0 until points).map {
            TrackPoint(lat = 47.0 + it * 1e-5, lon = 11.0, ele = 500.0 + it, time = 1_700_000_000_000L + it * 1000L, hr = 140)
        },
        stats = RideStats(distanceKm = 12.3, ascentM = 300.0, descentM = 100.0, durationS = 600),
    )

    private val profile = TrainingProfile(ageYears = 34, sex = Sex.WEIBLICH, weightKg = 62.0)

    private fun read(text: String): Pair<List<Ride>, BackupStreamResult> {
        val rides = mutableListOf<Ride>()
        val result = readBackupStream({ text.byteInputStream() }, CoreTextsDe) { rides += it }
        return rides to result
    }

    private fun failure(text: String): Pair<List<Ride>, String?> {
        val rides = mutableListOf<Ride>()
        val error = assertFailsWith<FormatException> {
            readBackupStream({ text.byteInputStream() }, CoreTextsDe) { rides += it }
        }
        return rides to error.message
    }

    /** Erzeugt die Sicherung erst beim Lesen; so liegt sie auch im Test nie ganz im Speicher. */
    private class LazyBackupStream(private val chunks: Iterator<String>) : InputStream() {
        private var chunk = ByteArray(0)
        private var position = 0
        var chunksTaken = 0
            private set

        private fun fill(): Boolean {
            while (position >= chunk.size) {
                if (!chunks.hasNext()) return false
                chunk = chunks.next().toByteArray()
                position = 0
                chunksTaken++
            }
            return true
        }

        override fun read(): Int = if (fill()) chunk[position++].toInt() and 0xff else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (!fill()) return -1
            val count = minOf(len, chunk.size - position)
            chunk.copyInto(b, off, position, position + count)
            position += count
            return count
        }
    }

    @Test
    fun `liefert jede Tour, bevor die Datei zu Ende gelesen ist`() {
        val rideCount = 40
        val chunks = sequence {
            yield("""{"app":"trailscape","backupVersion":1,"rides":[""")
            repeat(rideCount) { yield((if (it > 0) "," else "") + ride("r$it", points = 400).toJson()) }
            yield("]}")
        }
        val stream = LazyBackupStream(chunks.iterator())
        val takenAtRide = mutableListOf<Int>()
        readBackupStream({ stream }, CoreTextsDe) { takenAtRide += stream.chunksTaken }

        assertEquals(rideCount, takenAtRide.size)
        // Je Tour ist hoechstens etwas Puffer voraus gelesen, nie der Rest der Datei.
        takenAtRide.forEachIndexed { index, taken ->
            assertTrue(taken <= index + 4, "Tour $index kam erst nach $taken Stuecken")
        }
    }

    @Test
    fun `200 Touren mit je 4000 Punkten passen durch einen kleinen Speicher`() {
        val body = ride("x", points = 4000).toJson().toString().substringAfter(',')
        val chunks = sequence {
            yield("""{"app":"trailscape","backupVersion":1,"rides":[""")
            repeat(200) { yield((if (it > 0) "," else "") + """{"id":"r$it",""" + body) }
            yield("]}")
        }
        var points = 0
        readBackupStream({ LazyBackupStream(chunks.iterator()) }, CoreTextsDe) { points += it.points.size }
        assertEquals(800_000, points)
    }

    @Test
    fun `liest, was der Export schreibt, genauso wie parseBackupJson`() {
        val rides = listOf(ride("a"), ride("b", points = 0).copy(planned = true), ride("c"))
        val text = buildBackupJson(rides, profile, yearGoal = YearGoal(4000, LocalDate.of(2026, 1, 5)))
        val (streamed, result) = read(text)

        assertEquals(rides, streamed)
        assertEquals(0, result.unreadableRides)
        assertEquals(parseBackupJson(text, CoreTextsDe).copy(rides = emptyList()), result.data)
        assertEquals(profile, result.data.profile)
        assertEquals(0, read(buildBackupJson(emptyList(), null)).first.size)
    }

    @Test
    fun `liest eine alte Sicherung ohne die spaeteren Felder`() {
        val (rides, result) = read(
            """
            {
              "app": "trailscape",
              "backupVersion": 1,
              "exportedAt": "2025-05-01T10:00:00.000Z",
              "profile": null,
              "rides": [
                {
                  "id": "1700000000000",
                  "name": "Flutter-Tour",
                  "createdAt": 1700000000000,
                  "points": [ { "lat": 47, "lon": 11.5, "ele": null, "time": null } ],
                  "stats": { "distanceKm": 1, "durationS": null, "movingTimeS": null, "avgSpeedKmh": null, "ascentM": 0, "descentM": 0 }
                }
              ]
            }
            """.trimIndent(),
        )
        assertEquals("Flutter-Tour", rides.single().name)
        assertEquals(1700000000000L, rides.single().updatedAt)
        assertNull(result.data.profile)
        assertEquals(BackupExtras(), result.data.extras)
    }

    @Test
    fun `unbekannte Schluessel und beliebige Reihenfolge stoeren nicht`() {
        val a = ride("a").toJson()
        val (rides, result) = read(
            "\uFEFF" + """{"neu":{"x":["]}",{"y":"\"}"}],"z":-1.5e3},"rides":[$a , {"id":"b","name":"B","createdAt":1,
            "points":[],"extra":[1,2]}],"leer":[],"wahr":true,"backupVersion":1,"profile":${profile.toJson()},"app":"trailscape"}""",
        )
        assertEquals(listOf("a", "b"), rides.map { it.id })
        assertEquals(profile, result.data.profile)
    }

    @Test
    fun `aus einer fremden oder zu neuen Datei kommt keine Tour an`() {
        val list = """"rides":[${ride("a").toJson()}]"""
        val texts = CoreTextsDe.files
        assertEquals(emptyList<Ride>() to texts.backupNotTrailscape(), failure("""{$list,"app":"fremd","backupVersion":1}"""))
        assertEquals(emptyList<Ride>() to texts.backupNotTrailscape(), failure("""{$list}"""))
        assertEquals(emptyList<Ride>() to texts.backupNoVersion(), failure("""{"app":"trailscape",$list}"""))
        assertEquals(emptyList<Ride>() to texts.backupTooNew(9, 1), failure("""{"app":"trailscape","backupVersion":9,$list}"""))
        assertEquals(emptyList<Ride>() to texts.backupNoRideList(), failure("""{"app":"trailscape","backupVersion":1,"rides":3}"""))
        assertEquals(emptyList<Ride>() to texts.backupNotTrailscape(), failure("[]"))
        assertEquals(emptyList<Ride>() to texts.backupInvalidJson(), failure("kein json"))
        assertEquals(emptyList<Ride>() to texts.backupInvalidJson(), failure(""))
    }

    @Test
    fun `eine abgeschnittene Datei liefert die Touren davor und meldet den Bruch`() {
        val text = buildBackupJson(listOf(ride("a"), ride("b"), ride("c")), null)
        val (rides, message) = failure(text.substring(0, text.indexOf("\"id\": \"c\"") + 60))
        assertEquals(listOf("a", "b"), rides.map { it.id })
        assertEquals(CoreTextsDe.files.backupInvalidJson(), message)
    }

    @Test
    fun `eine unlesbare Tour kostet nur sich selbst`() {
        val (rides, result) = read(
            """{"app":"trailscape","backupVersion":1,"rides":[${ride("a").toJson()},{"id":"kaputt"},7,${ride("b").toJson()}]}""",
        )
        assertEquals(listOf("a", "b"), rides.map { it.id })
        assertEquals(2, result.unreadableRides)
    }

    // --- Raeder, Notizen, Workouts ---

    private val extras = BackupExtras(
        bikes = listOf(
            BikeGear(
                id = "bike1",
                name = "Gravel",
                type = BikeType.GRAVEL,
                initialKm = 1200.0,
                isDefaultOutdoor = true,
                components = listOf(BikeComponent("k", ComponentKind.CHAIN, "Kette", installedAtBikeKm = 900.0)),
            ),
        ),
        rideMeta = mapOf("a" to RideMeta(rpe = 7, notes = "Gegenwind\n\"stark\"", bikeId = "bike1")),
        customWorkouts = listOf(
            CustomWorkout(
                id = "cw1",
                name = "4x8",
                blocks = listOf(CustomWorkoutBlock("b1", CustomBlockType.entries.first(), ftpPercent = 90, durationS = 480)),
            ),
        ),
        game = GameProgress(
            credits = mapOf("geraet" to GameCredit(xp = 1_500, dropsEarned = 2_200, dropsSpent = 2_000)),
            completedRoutes = setOf("r1"),
            claimedQuestIds = setOf("q_dist_2026-01-05"),
            ownedItemIds = setOf("kit_neon_pro"),
            equippedItemIds = mapOf(ShopCategory.KIT to "kit_neon_pro"),
        ),
    )

    @Test
    fun `Zusatzfelder ueberstehen den Roundtrip, streamend und am Stueck`() {
        val rides = listOf(ride("a"))
        val text = buildBackupJson(rides, null, exportedAtMs = 1L, extras = extras)
        val streamed = StringBuilder()
        writeBackupJson(streamed, rides.asSequence(), null, exportedAtMs = 1L, extras = extras)

        assertEquals(text, streamed.toString())
        assertEquals(extras, read(text).second.data.extras)
        assertEquals(extras, parseBackupJson(text, CoreTextsDe).extras)
    }

    @Test
    fun `ohne Zusatzdaten bleibt die Sicherung byteidentisch zum bisherigen Format`() {
        val text = buildBackupJson(listOf(ride("a")), profile, exportedAtMs = 1L)
        assertTrue(listOf("bikes", "rideMeta", "customWorkouts", "game").none { "\"$it\"" in text })
    }

    @Test
    fun `kaputte Zusatzfelder machen das Backup nicht ungueltig`() {
        val (rides, result) = read(
            """{"app":"trailscape","backupVersion":1,"bikes":[{"id":{},"name":"x"},{"id":"ok","name":"Rad"},4],
            "rideMeta":{"a":3,"b":{"rpe":99,"notes":5}},"customWorkouts":"nix",
            "game":{"credits":{"a":{"xp":-5,"dropsEarned":"viel"},"b":7},"ownedItems":[3,"ok"],"equippedItems":{"HUT":"x"}},"rides":[${ride("a").toJson()}]}""",
        )
        assertEquals(1, rides.size)
        assertEquals(listOf("ok"), result.data.extras.bikes.map { it.id })
        assertEquals(mapOf("b" to RideMeta(rpe = 10)), result.data.extras.rideMeta)
        assertTrue(result.data.extras.customWorkouts.isEmpty())
        assertEquals(
            GameProgress(credits = mapOf("a" to GameCredit()), ownedItemIds = setOf("ok")),
            result.data.extras.game,
        )
    }

    @Test
    fun `vorhandene Notizen gewinnen, nur Leeres wird gefuellt`() {
        val local = RideMeta(notes = "meine")
        assertEquals(
            RideMeta(rpe = 4, notes = "meine", bikeId = "b"),
            local.filledFrom(RideMeta(rpe = 4, notes = "alte", bikeId = "b")),
        )
    }

    @Test
    fun `mergeBikes laesst bekannte Raeder in Ruhe und vergibt kein zweites Standardrad`() {
        val local = extras.bikes.single().copy(name = "Umbenannt")
        val other = extras.bikes.single().copy(id = "bike2", isDefaultIndoor = true)
        val merged = mergeBikes(listOf(local), extras.bikes + other)

        assertEquals(listOf(local, other.copy(isDefaultOutdoor = false)), merged)
    }
}
