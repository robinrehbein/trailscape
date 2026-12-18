package de.trailscape.core

import de.trailscape.core.indoor.ErgWorkout
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * # Reiner Kotlin-FIT-Encoder (Aktivitaeten, Kurse & Workouts)
 *
 * Erzeugt standardkonforme Garmin/Strava/Wahoo-kompatible `.fit`-Binaerdateien
 * (FIT-Protokoll 2.0, Profil 21.40) ohne das proprietaere Garmin-FIT-SDK:
 *
 *  * [encodeFitActivity] — aufgezeichnete Fahrt (inkl. GPS, Hoehe, Puls,
 *    Leistung, Kadenz, Distanz, Tempo, Indoor-Kennzeichen und optionaler
 *    Privatzone am Start/Ziel).
 *  * [encodeFitCourse] — geplante Route als FIT-Kurs fuer Radcomputer
 *    (Garmin Edge, Wahoo ELEMNT, Hammerhead Karoo).
 *  * [encodeFitWorkout] — strukturiertes ERG-Workout als FIT-Workout-Datei.
 */
object FitEncoder {
    private const val PROTOCOL_VERSION = 0x20
    private const val PROFILE_VERSION = 2140

    private const val FILE_TYPE_ACTIVITY = 4
    private const val FILE_TYPE_WORKOUT = 5
    private const val FILE_TYPE_COURSE = 6

    private const val SPORT_CYCLING = 2
    private const val SUB_SPORT_GENERIC = 0
    private const val SUB_SPORT_INDOOR_CYCLING = 6

    // Globale FIT-Message-Nummern
    private const val MSG_FILE_ID = 0
    private const val MSG_SESSION = 18
    private const val MSG_LAP = 19
    private const val MSG_RECORD = 20
    private const val MSG_EVENT = 21
    private const val MSG_WORKOUT = 26
    private const val MSG_WORKOUT_STEP = 27
    private const val MSG_COURSE = 31
    private const val MSG_ACTIVITY = 34

    // FIT Base Types (mit Endian-Flag 0x80 fuer Mehrbyte-Typen)
    private const val TYPE_ENUM = 0x00
    private const val TYPE_UINT8 = 0x02
    private const val TYPE_STRING = 0x07
    private const val TYPE_UINT16 = 0x84
    private const val TYPE_SINT32 = 0x85
    private const val TYPE_UINT32 = 0x86

    private const val DEGREES_TO_SEMICIRCLES = 2147483648.0 / 180.0

    private val CRC_TABLE = intArrayOf(
        0x0000, 0xCC01, 0xD801, 0x1400, 0xF001, 0x3C00, 0x2800, 0xE401,
        0xA001, 0x6C00, 0x7800, 0xB401, 0x5000, 0x9C01, 0x8801, 0x4400,
    )

    private data class FieldDef(val num: Int, val size: Int, val baseType: Int)

    /**
     * Kodiert eine [Ride] als vollstaendige FIT-Aktivitaetsdatei.
     *
     * @param privacyTrimMeters Wenn > 0 (und keine Indoor-Fahrt), werden Start
     *   und Ziel um diesen Radius gekuerzt ([trimTrackEnds]).
     */
    fun encodeFitActivity(ride: Ride, privacyTrimMeters: Double = 0.0): ByteArray {
        // Bei aktiver Privatzone niemals auf die ungekuerzten Heimkoordinaten zurueckfallen.
        val pts = if (privacyTrimMeters > 0.0 && !ride.indoor) {
            trimTrackEnds(ride.points, radiusM = privacyTrimMeters)
        } else {
            ride.points
        }
        val startMs = pts.firstOrNull()?.time ?: ride.createdAt
        val endMs = pts.lastOrNull()?.time ?: (startMs + (ride.stats.durationS ?: 0) * 1000L)
        val startFit = toFitTimestamp(startMs)
        val endFit = toFitTimestamp(maxOf(endMs, startMs))
        val elapsedMs = maxOf(0L, endMs - startMs)
        val timerMs = (ride.stats.movingTimeS?.toLong()?.times(1000L) ?: elapsedMs).coerceAtLeast(0L)
        val subSport = if (ride.indoor) SUB_SPORT_INDOOR_CYCLING else SUB_SPORT_GENERIC

        val body = ByteArrayOutputStream()

        // 0: file_id (local 0)
        writeDefinition(
            body, localMsg = 0, globalMsg = MSG_FILE_ID,
            fields = listOf(
                FieldDef(0, 1, TYPE_ENUM),   // type
                FieldDef(1, 2, TYPE_UINT16), // manufacturer
                FieldDef(2, 2, TYPE_UINT16), // product
                FieldDef(4, 4, TYPE_UINT32), // time_created
            ),
        )
        writeDataHeader(body, 0)
        body.write(FILE_TYPE_ACTIVITY)
        writeU16(body, 1) // Garmin/Standard
        writeU16(body, 1)
        writeU32(body, startFit)

        // 1: event (local 1)
        writeDefinition(
            body, localMsg = 1, globalMsg = MSG_EVENT,
            fields = listOf(
                FieldDef(253, 4, TYPE_UINT32), // timestamp
                FieldDef(0, 1, TYPE_ENUM),     // event (0 = timer)
                FieldDef(1, 1, TYPE_ENUM),     // event_type (0 = start, 4 = stop_all)
            ),
        )
        writeDataHeader(body, 1)
        writeU32(body, startFit)
        body.write(0) // timer
        body.write(0) // start

        // 2: record (local 2)
        writeDefinition(
            body, localMsg = 2, globalMsg = MSG_RECORD,
            fields = listOf(
                FieldDef(253, 4, TYPE_UINT32), // timestamp
                FieldDef(0, 4, TYPE_SINT32),   // position_lat
                FieldDef(1, 4, TYPE_SINT32),   // position_long
                FieldDef(78, 4, TYPE_UINT32),  // enhanced_altitude
                FieldDef(5, 4, TYPE_UINT32),   // distance (cm)
                FieldDef(73, 4, TYPE_UINT32),  // enhanced_speed (mm/s)
                FieldDef(3, 1, TYPE_UINT8),    // heart_rate
                FieldDef(4, 1, TYPE_UINT8),    // cadence
                FieldDef(7, 2, TYPE_UINT16),   // power
            ),
        )

        var cumDistM = 0.0
        var prevPt: TrackPoint? = null
        var prevTsMs = startMs
        for ((idx, pt) in pts.withIndex()) {
            val tsMs = pt.time ?: (startMs + idx * 1000L)
            var speedMps = 0.0
            if (prevPt != null) {
                val segM = haversineM(prevPt, pt)
                cumDistM += segM
                val dtS = (tsMs - prevTsMs) / 1000.0
                if (dtS > 0.1) speedMps = (segM / dtS).coerceIn(0.0, 45.0)
            }
            writeDataHeader(body, 2)
            writeU32(body, toFitTimestamp(tsMs))
            writeS32(body, degToSemicircles(pt.lat))
            writeS32(body, degToSemicircles(pt.lon))
            val enhAlt = pt.ele?.let { ((it + 500.0) * 5.0).roundToLong().coerceIn(0L, 0xFFFFFFFEL) } ?: 0xFFFFFFFFL
            writeU32(body, enhAlt)
            writeU32(body, (cumDistM * 100.0).roundToLong().coerceIn(0L, 0xFFFFFFFEL))
            writeU32(body, (speedMps * 1000.0).roundToLong().coerceIn(0L, 0xFFFFFFFEL))
            body.write(pt.hr?.coerceIn(0, 254) ?: 0xFF)
            body.write(pt.cad?.coerceIn(0, 254) ?: 0xFF)
            writeU16(body, pt.power?.coerceIn(0, 65534) ?: 0xFFFF)
            prevPt = pt
            prevTsMs = tsMs
        }

        // Stop-Event
        writeDataHeader(body, 1)
        writeU32(body, endFit)
        body.write(0) // timer
        body.write(4) // stop_all

        val powers = pts.mapNotNull { it.power }
        val avgPower = if (powers.isNotEmpty()) powers.average().roundToInt().coerceIn(0, 65534) else 0xFFFF
        val maxPower = powers.maxOrNull()?.coerceIn(0, 65534) ?: 0xFFFF
        val cads = pts.mapNotNull { it.cad }.filter { it > 0 }
        val avgCad = if (cads.isNotEmpty()) cads.average().roundToInt().coerceIn(0, 254) else 0xFF
        val avgHr = ride.stats.avgHrBpm?.coerceIn(0, 254) ?: 0xFF
        val maxHr = ride.stats.maxHrBpm?.coerceIn(0, 254) ?: 0xFF
        val totalDistCm = (maxOf(cumDistM, ride.stats.distanceKm * 1000.0) * 100.0).roundToLong().coerceIn(0L, 0xFFFFFFFEL)
        val totalAscent = ride.stats.ascentM.roundToInt().coerceIn(0, 65534)
        val totalDescent = ride.stats.descentM.roundToInt().coerceIn(0, 65534)

        // 3: lap (local 3)
        writeDefinition(
            body, localMsg = 3, globalMsg = MSG_LAP,
            fields = listOf(
                FieldDef(253, 4, TYPE_UINT32), // timestamp
                FieldDef(2, 4, TYPE_UINT32),   // start_time
                FieldDef(7, 4, TYPE_UINT32),   // total_elapsed_time (ms)
                FieldDef(8, 4, TYPE_UINT32),   // total_timer_time (ms)
                FieldDef(9, 4, TYPE_UINT32),   // total_distance (cm)
                FieldDef(21, 2, TYPE_UINT16),  // total_ascent (m)
                FieldDef(22, 2, TYPE_UINT16),  // total_descent (m)
                FieldDef(15, 1, TYPE_UINT8),   // avg_heart_rate
                FieldDef(16, 1, TYPE_UINT8),   // max_heart_rate
                FieldDef(17, 1, TYPE_UINT8),   // avg_cadence
                FieldDef(19, 2, TYPE_UINT16),  // avg_power
                FieldDef(20, 2, TYPE_UINT16),  // max_power
                FieldDef(25, 1, TYPE_ENUM),    // sport
                FieldDef(39, 1, TYPE_ENUM),    // sub_sport
            ),
        )
        writeDataHeader(body, 3)
        writeU32(body, endFit)
        writeU32(body, startFit)
        writeU32(body, elapsedMs)
        writeU32(body, timerMs)
        writeU32(body, totalDistCm)
        writeU16(body, totalAscent)
        writeU16(body, totalDescent)
        body.write(avgHr)
        body.write(maxHr)
        body.write(avgCad)
        writeU16(body, avgPower)
        writeU16(body, maxPower)
        body.write(SPORT_CYCLING)
        body.write(subSport)

        // 4: session (local 4)
        writeDefinition(
            body, localMsg = 4, globalMsg = MSG_SESSION,
            fields = listOf(
                FieldDef(253, 4, TYPE_UINT32), // timestamp
                FieldDef(2, 4, TYPE_UINT32),   // start_time
                FieldDef(5, 1, TYPE_ENUM),     // sport
                FieldDef(6, 1, TYPE_ENUM),     // sub_sport
                FieldDef(7, 4, TYPE_UINT32),   // total_elapsed_time (ms)
                FieldDef(8, 4, TYPE_UINT32),   // total_timer_time (ms)
                FieldDef(9, 4, TYPE_UINT32),   // total_distance (cm)
                FieldDef(22, 2, TYPE_UINT16),  // total_ascent
                FieldDef(23, 2, TYPE_UINT16),  // total_descent
                FieldDef(16, 1, TYPE_UINT8),   // avg_heart_rate
                FieldDef(17, 1, TYPE_UINT8),   // max_heart_rate
                FieldDef(18, 1, TYPE_UINT8),   // avg_cadence
                FieldDef(20, 2, TYPE_UINT16),  // avg_power
                FieldDef(21, 2, TYPE_UINT16),  // max_power
                FieldDef(25, 2, TYPE_UINT16),  // first_lap_index
                FieldDef(26, 2, TYPE_UINT16),  // num_laps
            ),
        )
        writeDataHeader(body, 4)
        writeU32(body, endFit)
        writeU32(body, startFit)
        body.write(SPORT_CYCLING)
        body.write(subSport)
        writeU32(body, elapsedMs)
        writeU32(body, timerMs)
        writeU32(body, totalDistCm)
        writeU16(body, totalAscent)
        writeU16(body, totalDescent)
        body.write(avgHr)
        body.write(maxHr)
        body.write(avgCad)
        writeU16(body, avgPower)
        writeU16(body, maxPower)
        writeU16(body, 0)
        writeU16(body, 1)

        // 5: activity (local 5)
        writeDefinition(
            body, localMsg = 5, globalMsg = MSG_ACTIVITY,
            fields = listOf(
                FieldDef(253, 4, TYPE_UINT32), // timestamp
                FieldDef(0, 4, TYPE_UINT32),   // total_timer_time (ms)
                FieldDef(1, 2, TYPE_UINT16),   // num_sessions
                FieldDef(2, 1, TYPE_ENUM),     // type (0 = manual)
                FieldDef(3, 1, TYPE_ENUM),     // event (26 = activity)
                FieldDef(4, 1, TYPE_ENUM),     // event_type (1 = stop)
            ),
        )
        writeDataHeader(body, 5)
        writeU32(body, endFit)
        writeU32(body, timerMs)
        writeU16(body, 1)
        body.write(0)
        body.write(26)
        body.write(1)

        return wrapFitFile(body.toByteArray())
    }

    /**
     * Kodiert eine geplante Route als FIT-Kursdatei (fuer Garmin Edge / Wahoo / Hammerhead).
     */
    fun encodeFitCourse(name: String, points: List<TrackPoint>, createdAtMs: Long = System.currentTimeMillis()): ByteArray {
        val body = ByteArrayOutputStream()
        val startFit = toFitTimestamp(createdAtMs)
        val nameBytes = fixedStringBytes(name, 32)

        // file_id
        writeDefinition(
            body, localMsg = 0, globalMsg = MSG_FILE_ID,
            fields = listOf(
                FieldDef(0, 1, TYPE_ENUM),
                FieldDef(1, 2, TYPE_UINT16),
                FieldDef(4, 4, TYPE_UINT32),
            ),
        )
        writeDataHeader(body, 0)
        body.write(FILE_TYPE_COURSE)
        writeU16(body, 1)
        writeU32(body, startFit)

        // course
        writeDefinition(
            body, localMsg = 1, globalMsg = MSG_COURSE,
            fields = listOf(
                FieldDef(4, 1, TYPE_ENUM),          // sport
                FieldDef(5, nameBytes.size, TYPE_STRING), // name
            ),
        )
        writeDataHeader(body, 1)
        body.write(SPORT_CYCLING)
        body.write(nameBytes)

        // record
        writeDefinition(
            body, localMsg = 2, globalMsg = MSG_RECORD,
            fields = listOf(
                FieldDef(253, 4, TYPE_UINT32), // timestamp
                FieldDef(0, 4, TYPE_SINT32),   // position_lat
                FieldDef(1, 4, TYPE_SINT32),   // position_long
                FieldDef(78, 4, TYPE_UINT32),  // enhanced_altitude
                FieldDef(5, 4, TYPE_UINT32),   // distance (cm)
            ),
        )
        var cumDistM = 0.0
        var prev: TrackPoint? = null
        // Geschaetztes Kurstempo 25 km/h (6.94 m/s) fuer gleichmaessige Zeitstempel
        for (pt in points) {
            if (prev != null) cumDistM += haversineM(prev, pt)
            val ts = startFit + (cumDistM / 6.944).roundToLong()
            writeDataHeader(body, 2)
            writeU32(body, ts)
            writeS32(body, degToSemicircles(pt.lat))
            writeS32(body, degToSemicircles(pt.lon))
            val enhAlt = pt.ele?.let { ((it + 500.0) * 5.0).roundToLong().coerceIn(0L, 0xFFFFFFFEL) } ?: 0xFFFFFFFFL
            writeU32(body, enhAlt)
            writeU32(body, (cumDistM * 100.0).roundToLong().coerceIn(0L, 0xFFFFFFFEL))
            prev = pt
        }
        return wrapFitFile(body.toByteArray())
    }

    /**
     * Kodiert ein [ErgWorkout] als FIT-Workout-Datei (fuer Garmin/Wahoo-Radcomputer).
     */
    fun encodeFitWorkout(workout: ErgWorkout, ftpW: Double, createdAtMs: Long = System.currentTimeMillis()): ByteArray {
        val body = ByteArrayOutputStream()
        val startFit = toFitTimestamp(createdAtMs)
        val nameBytes = fixedStringBytes(workout.title, 32)

        // file_id
        writeDefinition(
            body, localMsg = 0, globalMsg = MSG_FILE_ID,
            fields = listOf(
                FieldDef(0, 1, TYPE_ENUM),
                FieldDef(1, 2, TYPE_UINT16),
                FieldDef(4, 4, TYPE_UINT32),
            ),
        )
        writeDataHeader(body, 0)
        body.write(FILE_TYPE_WORKOUT)
        writeU16(body, 1)
        writeU32(body, startFit)

        // workout
        writeDefinition(
            body, localMsg = 1, globalMsg = MSG_WORKOUT,
            fields = listOf(
                FieldDef(4, 1, TYPE_ENUM),                // sport
                FieldDef(6, 2, TYPE_UINT16),              // num_valid_steps
                FieldDef(8, nameBytes.size, TYPE_STRING), // wkt_name
            ),
        )
        writeDataHeader(body, 1)
        body.write(SPORT_CYCLING)
        writeU16(body, workout.steps.size.coerceAtMost(65534))
        body.write(nameBytes)

        // workout_step
        writeDefinition(
            body, localMsg = 2, globalMsg = MSG_WORKOUT_STEP,
            fields = listOf(
                FieldDef(254, 2, TYPE_UINT16), // message_index
                FieldDef(1, 1, TYPE_ENUM),     // duration_type (0 = time)
                FieldDef(2, 4, TYPE_UINT32),   // duration_value (ms)
                FieldDef(3, 1, TYPE_ENUM),     // target_type (4 = power)
                FieldDef(5, 4, TYPE_UINT32),   // custom_target_value_low (watts + 1000)
                FieldDef(6, 4, TYPE_UINT32),   // custom_target_value_high (watts + 1000)
            ),
        )
        val safeFtp = ftpW.coerceAtLeast(50.0)
        workout.steps.forEachIndexed { idx, step ->
            val targetW = (safeFtp * step.ftpFraction).roundToInt().coerceAtLeast(30)
            val lo = (targetW - 10).coerceAtLeast(20) + 1000L
            val hi = (targetW + 10) + 1000L
            writeDataHeader(body, 2)
            writeU16(body, idx)
            body.write(0) // time
            writeU32(body, step.durationS.toLong() * 1000L)
            body.write(4) // power
            writeU32(body, lo)
            writeU32(body, hi)
        }

        return wrapFitFile(body.toByteArray())
    }

    // -----------------------------------------------------------------------
    // Binaer-Hilfsfunktionen & CRC-16
    // -----------------------------------------------------------------------

    private fun wrapFitFile(data: ByteArray): ByteArray {
        val header = ByteArrayOutputStream(14)
        header.write(14) // Header size
        header.write(PROTOCOL_VERSION)
        writeU16(header, PROFILE_VERSION)
        writeU32(header, data.size.toLong())
        header.write('.'.code)
        header.write('F'.code)
        header.write('I'.code)
        header.write('T'.code)
        val headerPrefix = header.toByteArray()
        val headerCrc = computeCrc(headerPrefix, 0, headerPrefix.size)

        val out = ByteArrayOutputStream(14 + data.size + 2)
        out.write(headerPrefix)
        writeU16(out, headerCrc)
        out.write(data)
        val fullNoCrc = out.toByteArray()
        val fileCrc = computeCrc(fullNoCrc, 0, fullNoCrc.size)
        writeU16(out, fileCrc)
        return out.toByteArray()
    }

    private fun writeDefinition(out: ByteArrayOutputStream, localMsg: Int, globalMsg: Int, fields: List<FieldDef>) {
        out.write(0x40 or (localMsg and 0x0F)) // Definition header
        out.write(0) // Reserved
        out.write(0) // Architecture: little-endian
        writeU16(out, globalMsg)
        out.write(fields.size)
        for (f in fields) {
            out.write(f.num)
            out.write(f.size)
            out.write(f.baseType)
        }
    }

    private fun writeDataHeader(out: ByteArrayOutputStream, localMsg: Int) {
        out.write(localMsg and 0x0F)
    }

    private fun writeU16(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }

    private fun writeU32(out: ByteArrayOutputStream, value: Long) {
        out.write((value and 0xFFL).toInt())
        out.write(((value ushr 8) and 0xFFL).toInt())
        out.write(((value ushr 16) and 0xFFL).toInt())
        out.write(((value ushr 24) and 0xFFL).toInt())
    }

    private fun writeS32(out: ByteArrayOutputStream, value: Int) {
        writeU32(out, value.toLong() and 0xFFFFFFFFL)
    }

    private fun toFitTimestamp(epochMs: Long): Long =
        ((epochMs / 1000L) - FIT_EPOCH_OFFSET_S).coerceAtLeast(0L)

    private fun degToSemicircles(deg: Double): Int {
        if (!deg.isFinite()) return 0
        return (deg * DEGREES_TO_SEMICIRCLES).roundToLong().coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
    }

    private fun fixedStringBytes(text: String, length: Int): ByteArray {
        val raw = text.toByteArray(Charsets.UTF_8)
        val out = ByteArray(length)
        var copyLen = minOf(raw.size, length - 1)
        // Keine Mehrbyte-UTF-8-Sequenz (z. B. Umlaute) in der Mitte abschneiden.
        while (copyLen > 0 && copyLen < raw.size && (raw[copyLen].toInt() and 0xC0) == 0x80) {
            copyLen--
        }
        System.arraycopy(raw, 0, out, 0, copyLen)
        return out
    }

    internal fun computeCrc(bytes: ByteArray, offset: Int, length: Int): Int {
        var crc = 0
        for (i in offset until offset + length) {
            val b = bytes[i].toInt() and 0xFF
            var tmp = CRC_TABLE[crc and 0x0F]
            crc = (crc ushr 4) and 0x0FFF
            crc = crc xor tmp xor CRC_TABLE[b and 0x0F]
            tmp = CRC_TABLE[crc and 0x0F]
            crc = (crc ushr 4) and 0x0FFF
            crc = crc xor tmp xor CRC_TABLE[(b ushr 4) and 0x0F]
        }
        return crc and 0xFFFF
    }
}
