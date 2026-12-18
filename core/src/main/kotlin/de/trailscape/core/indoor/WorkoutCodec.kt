package de.trailscape.core.indoor

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

/**
 * Parser und Serializer fuer strukturierte Workouts im Zwift-Format (`.zwo`),
 * TrainerRoad/ErgVideo-Format (`.mrc` / `.erg`) sowie lokales JSON fuer eigene
 * Workouts. Reines Kotlin ohne Android-Abhaengigkeit.
 */
object WorkoutCodec {

    private const val RAMP_SEGMENTS = 6

    // -----------------------------------------------------------------------
    // Zwift .zwo (XML)
    // -----------------------------------------------------------------------

    /**
     * Liest eine Zwift-`.zwo`-XML-Datei und erzeugt ein [LibraryWorkout].
     * Unterstuetzt `<Warmup>`, `<Cooldown>`, `<SteadyState>`, `<Ramp>`,
     * `<IntervalsT>` und `<FreeRide>`. Wirft [IllegalArgumentException], wenn
     * keine gueltigen Abschnitte enthalten sind.
     */
    fun parseZwo(xml: String, fallbackName: String = "Imported Workout", id: String = "zwo_${xml.hashCode()}"): LibraryWorkout {
        val cleanedXml = xml.replace(Regex("""<!--[\s\S]*?-->"""), "")
        val name = extractTagText(cleanedXml, "name")?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackName
        val description = extractTagText(cleanedXml, "description")?.trim().orEmpty()
        val steps = mutableListOf<ErgStep>()

        val tagRegex = Regex("""<(Warmup|Cooldown|SteadyState|Ramp|IntervalsT|FreeRide)\b([^>]*)/?>""", RegexOption.IGNORE_CASE)
        for (match in tagRegex.findAll(cleanedXml)) {
            val tag = match.groupValues[1].lowercase()
            val attrs = parseXmlAttributes(match.groupValues[2])
            when (tag) {
                "warmup" -> {
                    val dur = attrs["duration"]?.toDoubleOrNull()?.roundToInt() ?: continue
                    val lo = attrs["powerlow"]?.toDoubleOrNull() ?: attrs["power"]?.toDoubleOrNull() ?: 0.50
                    val hi = attrs["powerhigh"]?.toDoubleOrNull() ?: lo
                    steps += expandRamp(ErgStepKind.WARMUP, dur, lo, hi)
                }
                "cooldown" -> {
                    val dur = attrs["duration"]?.toDoubleOrNull()?.roundToInt() ?: continue
                    val lo = attrs["powerlow"]?.toDoubleOrNull() ?: attrs["power"]?.toDoubleOrNull() ?: 0.60
                    val hi = attrs["powerhigh"]?.toDoubleOrNull() ?: 0.45
                    steps += expandRamp(ErgStepKind.COOLDOWN, dur, lo, hi)
                }
                "ramp" -> {
                    val dur = attrs["duration"]?.toDoubleOrNull()?.roundToInt() ?: continue
                    val lo = attrs["powerlow"]?.toDoubleOrNull() ?: 0.60
                    val hi = attrs["powerhigh"]?.toDoubleOrNull() ?: 0.90
                    steps += expandRamp(ErgStepKind.WORK, dur, lo, hi)
                }
                "steadystate" -> {
                    val dur = attrs["duration"]?.toDoubleOrNull()?.roundToInt() ?: continue
                    val power = attrs["power"]?.toDoubleOrNull() ?: 0.70
                    val kind = when {
                        power >= 0.85 -> ErgStepKind.WORK
                        power <= 0.58 -> ErgStepKind.RECOVER
                        else -> ErgStepKind.STEADY
                    }
                    if (dur > 0) steps += ErgStep(kind, dur, clampFraction(power))
                }
                "intervalst" -> {
                    val reps = (attrs["repeat"]?.toDoubleOrNull()?.roundToInt() ?: 1).coerceIn(1, 100)
                    val onDur = attrs["onduration"]?.toDoubleOrNull()?.roundToInt() ?: continue
                    val offDur = attrs["offduration"]?.toDoubleOrNull()?.roundToInt() ?: 0
                    val onPow = clampFraction(attrs["onpower"]?.toDoubleOrNull() ?: 1.00)
                    val offPow = clampFraction(attrs["offpower"]?.toDoubleOrNull() ?: 0.50)
                    repeat(reps) {
                        if (onDur > 0) steps += ErgStep(ErgStepKind.WORK, onDur, onPow)
                        if (offDur > 0) steps += ErgStep(ErgStepKind.RECOVER, offDur, offPow)
                    }
                }
                "freeride" -> {
                    val dur = attrs["duration"]?.toDoubleOrNull()?.roundToInt() ?: continue
                    if (dur > 0) steps += ErgStep(ErgStepKind.STEADY, dur, 0.65)
                }
            }
        }
        require(steps.isNotEmpty()) { "Keine gueltigen Workout-Abschnitte in ZWO-Datei gefunden." }
        return LibraryWorkout(
            id = id,
            nameDe = name,
            nameEn = name,
            descriptionDe = description,
            descriptionEn = description,
            category = WorkoutCategory.CUSTOM,
            steps = steps,
            isCustom = true,
        )
    }

    /** Exportiert ein [LibraryWorkout] als Zwift-kompatible `.zwo`-XML-Datei. */
    fun toZwo(workout: LibraryWorkout, german: Boolean = true): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine("<workout_file>")
        appendLine("  <author>Trailscape</author>")
        appendLine("  <name>${escapeXml(workout.title(german))}</name>")
        appendLine("  <description>${escapeXml(workout.description(german))}</description>")
        appendLine("  <sportType>bike</sportType>")
        appendLine("  <workout>")
        for (step in workout.steps) {
            val p = "%.2f".format(java.util.Locale.US, step.ftpFraction)
            when (step.kind) {
                ErgStepKind.WARMUP -> appendLine("""    <Warmup Duration="${step.durationS}" PowerLow="$p" PowerHigh="$p"/>""")
                ErgStepKind.COOLDOWN -> appendLine("""    <Cooldown Duration="${step.durationS}" PowerLow="$p" PowerHigh="$p"/>""")
                else -> appendLine("""    <SteadyState Duration="${step.durationS}" Power="$p"/>""")
            }
        }
        appendLine("  </workout>")
        appendLine("</workout_file>")
    }

    // -----------------------------------------------------------------------
    // .mrc / .erg (TrainerRoad / ErgVideo)
    // -----------------------------------------------------------------------

    /**
     * Liest eine `.mrc`- (Prozent FTP) oder `.erg`-Datei (Watt, umgerechnet ueber [ftpW]).
     */
    fun parseMrcOrErg(
        content: String,
        ftpW: Double = 250.0,
        fallbackName: String = "Imported Workout",
        id: String = "mrc_${content.hashCode()}",
    ): LibraryWorkout {
        val lines = content.lines().map { it.trim() }
        var name = fallbackName
        var description = ""
        var isWatts = false
        var inHeader = false
        var inData = false
        val points = mutableListOf<Pair<Double, Double>>() // (minutes, value)

        for (line in lines) {
            if (line.isEmpty() || line.startsWith(";")) continue
            val upper = line.uppercase()
            when {
                upper == "[COURSE HEADER]" -> { inHeader = true; inData = false; continue }
                upper == "[END COURSE HEADER]" -> { inHeader = false; continue }
                upper == "[COURSE DATA]" -> { inData = true; inHeader = false; continue }
                upper == "[END COURSE DATA]" -> { inData = false; continue }
            }
            if (inHeader) {
                val idx = line.indexOf('=')
                if (idx > 0) {
                    val k = line.substring(0, idx).trim().uppercase()
                    val v = line.substring(idx + 1).trim()
                    when (k) {
                        "FILE NAME" -> if (v.isNotEmpty()) name = v.removeSuffix(".mrc").removeSuffix(".erg")
                        "DESCRIPTION" -> description = v
                    }
                } else if (upper.contains("WATTS")) {
                    isWatts = true
                }
            } else if (inData) {
                val parts = line.split(Regex("""\s+"""))
                if (parts.size >= 2) {
                    val min = parts[0].toDoubleOrNull()
                    val value = parts[1].toDoubleOrNull()
                    if (min != null && value != null) {
                        points += min to value
                    }
                }
            }
        }

        val steps = mutableListOf<ErgStep>()
        val safeFtp = ftpW.coerceAtLeast(50.0)
        for (i in 0 until points.size - 1) {
            val (t0, v0) = points[i]
            val (t1, v1) = points[i + 1]
            val durS = ((t1 - t0) * 60.0).roundToInt()
            if (durS <= 0) continue
            val f0 = clampFraction(if (isWatts) v0 / safeFtp else v0 / 100.0)
            val f1 = clampFraction(if (isWatts) v1 / safeFtp else v1 / 100.0)
            if (kotlin.math.abs(f1 - f0) > 0.03 && durS >= 60) {
                val kind = if (i == 0) ErgStepKind.WARMUP else if (i == points.size - 2) ErgStepKind.COOLDOWN else ErgStepKind.WORK
                steps += expandRamp(kind, durS, f0, f1)
            } else {
                val avg = clampFraction((f0 + f1) / 2.0)
                val kind = when {
                    i == 0 && avg <= 0.72 -> ErgStepKind.WARMUP
                    i == points.size - 2 && avg <= 0.60 -> ErgStepKind.COOLDOWN
                    avg >= 0.85 -> ErgStepKind.WORK
                    avg <= 0.58 -> ErgStepKind.RECOVER
                    else -> ErgStepKind.STEADY
                }
                steps += ErgStep(kind, durS, avg)
            }
        }
        require(steps.isNotEmpty()) { "Keine gueltigen Datenpunkte in MRC/ERG-Datei gefunden." }
        return LibraryWorkout(
            id = id,
            nameDe = name,
            nameEn = name,
            descriptionDe = description,
            descriptionEn = description,
            category = WorkoutCategory.CUSTOM,
            steps = steps,
            isCustom = true,
        )
    }

    /** Exportiert ein [LibraryWorkout] im `.mrc`-Format (Prozent FTP). */
    fun toMrc(workout: LibraryWorkout, german: Boolean = true): String = buildString {
        appendLine("[COURSE HEADER]")
        appendLine("VERSION = 2")
        appendLine("UNITS = ENGLISH")
        appendLine("DESCRIPTION = ${workout.description(german)}")
        appendLine("FILE NAME = ${workout.title(german)}.mrc")
        appendLine("MINUTES PERCENT")
        appendLine("[END COURSE HEADER]")
        appendLine("[COURSE DATA]")
        var tMin = 0.0
        for (step in workout.steps) {
            val pct = (step.ftpFraction * 100.0).roundToInt()
            appendLine("${"%.2f".format(java.util.Locale.US, tMin)}\t$pct")
            tMin += step.durationS / 60.0
            appendLine("${"%.2f".format(java.util.Locale.US, tMin)}\t$pct")
        }
        appendLine("[END COURSE DATA]")
    }

    /** Erkennt das Format anhand von Dateiendung oder Inhalt und parst das Workout. */
    fun parseAuto(content: String, fileName: String, ftpW: Double = 250.0): LibraryWorkout {
        val trimmed = content.trim()
        val lower = fileName.lowercase()
        val baseName = fileName.substringAfterLast('/').substringBeforeLast('.').ifBlank { "Workout" }
        return when {
            lower.endsWith(".zwo") || trimmed.startsWith("<") -> parseZwo(trimmed, fallbackName = baseName)
            else -> parseMrcOrErg(trimmed, ftpW = ftpW, fallbackName = baseName)
        }
    }

    // -----------------------------------------------------------------------
    // Lokale JSON-Speicherung fuer eigene Workouts
    // -----------------------------------------------------------------------

    fun encodeCustomList(workouts: List<LibraryWorkout>): String {
        val arr = buildJsonArray {
            for (w in workouts) {
                add(
                    buildJsonObject {
                        put("id", w.id)
                        put("name", w.nameDe)
                        put("description", w.descriptionDe)
                        put("category", w.category.name)
                        put(
                            "steps",
                            buildJsonArray {
                                for (s in w.steps) {
                                    add(
                                        buildJsonObject {
                                            put("kind", s.kind.name)
                                            put("durationS", s.durationS)
                                            put("ftpFraction", s.ftpFraction)
                                        },
                                    )
                                }
                            },
                        )
                    },
                )
            }
        }
        return arr.toString()
    }

    fun decodeCustomList(jsonText: String): List<LibraryWorkout> {
        if (jsonText.isBlank()) return emptyList()
        val arr = runCatching { Json.parseToJsonElement(jsonText).jsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val desc = obj["description"]?.jsonPrimitive?.content.orEmpty()
            val cat = obj["category"]?.jsonPrimitive?.content
                ?.let { runCatching { WorkoutCategory.valueOf(it) }.getOrNull() }
                ?: WorkoutCategory.CUSTOM
            val stepsArr = obj["steps"] as? JsonArray ?: return@mapNotNull null
            val steps = stepsArr.mapNotNull { se ->
                val so = se as? JsonObject ?: return@mapNotNull null
                val kind = so["kind"]?.jsonPrimitive?.content
                    ?.let { runCatching { ErgStepKind.valueOf(it) }.getOrNull() }
                    ?: ErgStepKind.WORK
                val dur = so["durationS"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                val frac = so["ftpFraction"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                if (dur > 0) ErgStep(kind, dur, clampFraction(frac)) else null
            }
            if (steps.isEmpty()) null else LibraryWorkout(
                id = id,
                nameDe = name,
                nameEn = name,
                descriptionDe = desc,
                descriptionEn = desc,
                category = cat,
                steps = steps,
                isCustom = true,
            )
        }
    }

    // -----------------------------------------------------------------------
    // Hilfsfunktionen
    // -----------------------------------------------------------------------

    private fun expandRamp(kind: ErgStepKind, totalSeconds: Int, startFrac: Double, endFrac: Double): List<ErgStep> {
        if (totalSeconds <= 0) return emptyList()
        val lo = clampFraction(startFrac)
        val hi = clampFraction(endFrac)
        if (kotlin.math.abs(hi - lo) < 0.02 || totalSeconds < 60) {
            return listOf(ErgStep(kind, totalSeconds, clampFraction((lo + hi) / 2.0)))
        }
        val n = RAMP_SEGMENTS.coerceAtMost(totalSeconds / 30).coerceAtLeast(2)
        val base = totalSeconds / n
        val rem = totalSeconds % n
        return List(n) { i ->
            val f = lo + (hi - lo) * i / (n - 1)
            val rounded = (f * 100.0).roundToInt() / 100.0
            ErgStep(kind, base + if (i >= n - rem) 1 else 0, rounded)
        }
    }

    private fun clampFraction(v: Double): Double = if (v.isFinite()) v.coerceIn(0.25, 2.50) else 0.70

    private fun extractTagText(xml: String, tag: String): String? {
        val m = Regex("""<$tag\b[^>]*>(.*?)</$tag>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(xml) ?: return null
        return unescapeXml(m.groupValues[1])
    }

    private fun parseXmlAttributes(raw: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val r = Regex("""([a-zA-Z0-9_:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")
        for (m in r.findAll(raw)) {
            val value = if (m.groups[2] != null) m.groupValues[2] else m.groupValues[3]
            out[m.groupValues[1].lowercase()] = unescapeXml(value)
        }
        return out
    }

    private fun escapeXml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun unescapeXml(s: String): String = s
        .replace("&quot;", "\"")
        .replace("&gt;", ">")
        .replace("&lt;", "<")
        .replace("&amp;", "&")
}
