package de.trailscape.core.indoor

import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Abschnittstyp eines selbst gebauten Intervall-Workouts.
 * Verwendet stabile JSON-Namen (`warmup`, `interval`, `recovery`, `cooldown`)
 * unabhaengig von Kotlin-Bezeichnern (R8-sicher).
 */
enum class CustomBlockType(
    val jsonName: String,
    val ergKind: ErgStepKind,
) {
    WARMUP("warmup", ErgStepKind.WARMUP),
    INTERVAL("interval", ErgStepKind.WORK),
    RECOVERY("recovery", ErgStepKind.RECOVER),
    COOLDOWN("cooldown", ErgStepKind.COOLDOWN),
    ;

    companion object {
        fun fromJsonName(raw: String?): CustomBlockType? = when (raw?.trim()?.lowercase()) {
            "warmup" -> WARMUP
            "interval", "work", "steady" -> INTERVAL
            "recovery", "recover" -> RECOVERY
            "cooldown" -> COOLDOWN
            else -> null
        }

        fun fromErgKind(kind: ErgStepKind): CustomBlockType = when (kind) {
            ErgStepKind.WARMUP -> WARMUP
            ErgStepKind.WORK, ErgStepKind.STEADY -> INTERVAL
            ErgStepKind.RECOVER -> RECOVERY
            ErgStepKind.COOLDOWN -> COOLDOWN
        }
    }
}

/**
 * Ein einzelner Block in einem selbst erstellten Intervall-Workout.
 *
 * @property ftpPercent Zielleistung in % der FTP (z. B. `90` fuer 90 % FTP).
 * @property durationS Dauer in Sekunden.
 * @property targetCadenceRpm Optionale Ziel-Trittfrequenz in U/min.
 */
data class CustomWorkoutBlock(
    val id: String = "",
    val type: CustomBlockType,
    val ftpPercent: Int,
    val durationS: Int,
    val targetCadenceRpm: Int? = null,
) {
    val ftpFraction: Double get() = ftpPercent / 100.0

    fun toErgStep(): ErgStep = ErgStep(
        kind = type.ergKind,
        durationS = durationS.coerceAtLeast(1),
        ftpFraction = (ftpPercent / 100.0).coerceIn(
            CustomWorkoutCodec.MIN_FTP_PERCENT / 100.0,
            CustomWorkoutCodec.MAX_FTP_PERCENT / 100.0,
        ),
    )
}

/**
 * Nutzerdefiniertes Intervall-Workout mit Name, Beschreibung, Intervallbloecken
 * (inkl. optionaler Ziel-Kadenz) und direkter Umwandlung in [ErgWorkout] bzw.
 * [LibraryWorkout] fuer den Indoor-ERG-Modus.
 */
data class CustomWorkout(
    val id: String,
    val name: String,
    val description: String = "",
    val blocks: List<CustomWorkoutBlock>,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = createdAtMs,
) {
    val totalDurationS: Int get() = blocks.sumOf { it.durationS.coerceAtLeast(0) }
    val durationMinutes: Int get() = (totalDurationS / 60.0).roundToInt()

    /**
     * Geschaetzter Intensity Factor (IF) ueber die Leistungs-4.-Potenz-Gewichtung.
     */
    val intensityFactor: Double
        get() {
            val total = totalDurationS
            if (total <= 0) return 0.0
            val sum4 = blocks.sumOf { b ->
                b.durationS.coerceAtLeast(0) * b.ftpFraction.pow(4.0)
            }
            return (sum4 / total).pow(0.25)
        }

    /**
     * Geschaetzter Training Stress Score (TSS) bei Einhaltung aller Bloecke.
     */
    val estimatedTss: Int
        get() {
            val hours = totalDurationS / 3600.0
            val ivf = intensityFactor
            return (hours * ivf * ivf * 100.0).roundToInt()
        }

    fun toErgWorkout(): ErgWorkout = ErgWorkout(
        title = name.trim(),
        steps = blocks.map { it.toErgStep() },
    )

    fun toLibraryWorkout(): LibraryWorkout = LibraryWorkout(
        id = id,
        nameDe = name.trim(),
        nameEn = name.trim(),
        descriptionDe = description.trim(),
        descriptionEn = description.trim(),
        category = WorkoutCategory.CUSTOM,
        steps = blocks.map { it.toErgStep() },
        isCustom = true,
        targetCadencesRpm = blocks.map { it.targetCadenceRpm },
    )

    companion object {
        /**
         * Ueberlange Namen und Beschreibungen (z. B. aus `.zwo`-Dateien) werden
         * gekuerzt. Die Bloecke bleiben vollstaendig — ob es zu viele sind,
         * prueft der Aufrufer mit [CustomWorkoutCodec.validate].
         */
        fun fromLibraryWorkout(
            workout: LibraryWorkout,
            idOverride: String? = null,
            nameOverride: String? = null,
            german: Boolean = true,
            nowMs: Long = 0L,
        ): CustomWorkout {
            val resolvedId = idOverride ?: workout.id
            val resolvedName = (nameOverride ?: workout.title(german)).trim()
                .truncated(CustomWorkoutCodec.MAX_NAME_LENGTH)
                .ifEmpty { "Workout" }
            val resolvedDesc = workout.description(german).trim()
                .truncated(CustomWorkoutCodec.MAX_DESCRIPTION_LENGTH)
            val blocks = workout.steps.mapIndexed { idx, step ->
                CustomWorkoutBlock(
                    id = "${resolvedId}_b_$idx",
                    type = CustomBlockType.fromErgKind(step.kind),
                    ftpPercent = (step.ftpFraction * 100.0).roundToInt().coerceIn(
                        CustomWorkoutCodec.MIN_FTP_PERCENT,
                        CustomWorkoutCodec.MAX_FTP_PERCENT,
                    ),
                    durationS = step.durationS.coerceIn(
                        CustomWorkoutCodec.MIN_BLOCK_DURATION_S,
                        CustomWorkoutCodec.MAX_BLOCK_DURATION_S,
                    ),
                    targetCadenceRpm = workout.cadenceTargetForStep(idx),
                )
            }
            return CustomWorkout(
                id = resolvedId,
                name = resolvedName,
                description = resolvedDesc,
                blocks = blocks,
                createdAtMs = nowMs,
                updatedAtMs = nowMs,
            )
        }
    }
}

/** Kuerzt auf hoechstens [maxLength] Zeichen, ohne ein Surrogatpaar (Emoji) zu zerteilen. */
private fun String.truncated(maxLength: Int): String {
    if (length <= maxLength) return this
    val end = if (this[maxLength - 1].isHighSurrogate()) maxLength - 1 else maxLength
    return substring(0, end).trimEnd()
}

sealed interface CustomWorkoutValidationError {
    data object BlankId : CustomWorkoutValidationError
    data object BlankName : CustomWorkoutValidationError
    data class NameTooLong(val maxLength: Int) : CustomWorkoutValidationError
    data class DescriptionTooLong(val maxLength: Int) : CustomWorkoutValidationError
    data object EmptyBlocks : CustomWorkoutValidationError
    data class TooManyBlocks(val maxBlocks: Int) : CustomWorkoutValidationError
    data class InvalidFtpPercent(val blockIndex: Int, val ftpPercent: Int) : CustomWorkoutValidationError
    data class InvalidDuration(val blockIndex: Int, val durationS: Int) : CustomWorkoutValidationError
    data class InvalidCadence(val blockIndex: Int, val cadenceRpm: Int) : CustomWorkoutValidationError
    data class TotalDurationTooLong(val totalDurationS: Int, val maxTotalDurationS: Int) : CustomWorkoutValidationError
}

/**
 * Validierung sowie saubere JSON-Serialisierung und -Deserialisierung
 * fuer nutzerdefinierte Intervall-Workouts. Reines Kotlin ohne Android-Import.
 */
object CustomWorkoutCodec {
    const val SCHEMA_VERSION: Int = 1
    const val MAX_NAME_LENGTH: Int = 80
    const val MAX_DESCRIPTION_LENGTH: Int = 400
    const val MIN_FTP_PERCENT: Int = 25
    const val MAX_FTP_PERCENT: Int = 250
    const val MIN_BLOCK_DURATION_S: Int = 10
    const val MAX_BLOCK_DURATION_S: Int = 14_400
    const val MAX_BLOCKS: Int = 200
    const val MAX_TOTAL_DURATION_S: Int = 43_200
    const val MIN_CADENCE_RPM: Int = 30
    const val MAX_CADENCE_RPM: Int = 160

    fun validate(workout: CustomWorkout): List<CustomWorkoutValidationError> {
        val errors = mutableListOf<CustomWorkoutValidationError>()
        if (workout.id.isBlank()) {
            errors += CustomWorkoutValidationError.BlankId
        }
        val cleanName = workout.name.trim()
        if (cleanName.isEmpty()) {
            errors += CustomWorkoutValidationError.BlankName
        } else if (cleanName.length > MAX_NAME_LENGTH) {
            errors += CustomWorkoutValidationError.NameTooLong(MAX_NAME_LENGTH)
        }
        if (workout.description.trim().length > MAX_DESCRIPTION_LENGTH) {
            errors += CustomWorkoutValidationError.DescriptionTooLong(MAX_DESCRIPTION_LENGTH)
        }
        if (workout.blocks.isEmpty()) {
            errors += CustomWorkoutValidationError.EmptyBlocks
        } else if (workout.blocks.size > MAX_BLOCKS) {
            errors += CustomWorkoutValidationError.TooManyBlocks(MAX_BLOCKS)
        }
        var totalDuration = 0L
        workout.blocks.forEachIndexed { index, block ->
            if (block.ftpPercent !in MIN_FTP_PERCENT..MAX_FTP_PERCENT) {
                errors += CustomWorkoutValidationError.InvalidFtpPercent(index, block.ftpPercent)
            }
            if (block.durationS !in MIN_BLOCK_DURATION_S..MAX_BLOCK_DURATION_S) {
                errors += CustomWorkoutValidationError.InvalidDuration(index, block.durationS)
            } else {
                totalDuration += block.durationS
            }
            val cadence = block.targetCadenceRpm
            if (cadence != null && cadence !in MIN_CADENCE_RPM..MAX_CADENCE_RPM) {
                errors += CustomWorkoutValidationError.InvalidCadence(index, cadence)
            }
        }
        if (totalDuration > MAX_TOTAL_DURATION_S) {
            errors += CustomWorkoutValidationError.TotalDurationTooLong(
                totalDurationS = totalDuration.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                maxTotalDurationS = MAX_TOTAL_DURATION_S,
            )
        }
        return errors
    }

    fun isValid(workout: CustomWorkout): Boolean = validate(workout).isEmpty()

    fun encodeWorkout(workout: CustomWorkout): String {
        val errors = validate(workout)
        require(errors.isEmpty()) { "Invalid custom workout: ${errors.joinToString()}" }
        return workoutToJson(workout).toString()
    }

    fun decodeWorkout(jsonText: String): CustomWorkout {
        require(jsonText.isNotBlank()) { "Workout JSON must not be blank." }
        val obj = runCatching { Json.parseToJsonElement(jsonText) as? JsonObject }.getOrNull()
            ?: throw IllegalArgumentException("Expected JSON object for custom workout.")
        return parseWorkoutObject(obj)
            ?: throw IllegalArgumentException("Invalid or incomplete custom workout JSON.")
    }

    fun decodeWorkoutOrNull(jsonText: String): CustomWorkout? =
        runCatching { decodeWorkout(jsonText) }.getOrNull()

    fun encodeList(workouts: List<CustomWorkout>): String {
        val valid = workouts.filter(::isValid)
        val root = buildJsonObject {
            put("version", SCHEMA_VERSION)
            put(
                "workouts",
                buildJsonArray {
                    for (w in valid) {
                        add(workoutToJson(w))
                    }
                },
            )
        }
        return root.toString()
    }

    /**
     * Liest eine Liste gespeicherter Workouts. Unterstuetzt sowohl das
     * versionierte `{ "version": 1, "workouts": [...] }`-Format als auch
     * reine JSON-Arrays (inkl. aelterem `WorkoutCodec`-Format).
     */
    fun decodeList(jsonText: String): List<CustomWorkout> {
        if (jsonText.isBlank()) return emptyList()
        val parsed = runCatching { Json.parseToJsonElement(jsonText) }.getOrNull() ?: return emptyList()
        val arr = when (parsed) {
            is JsonArray -> parsed
            is JsonObject -> parsed["workouts"] as? JsonArray ?: return emptyList()
            else -> return emptyList()
        }
        return arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            parseWorkoutObject(obj) ?: parseLegacyWorkoutObject(obj)
        }
    }

    private fun workoutToJson(workout: CustomWorkout): JsonObject = buildJsonObject {
        put("version", SCHEMA_VERSION)
        put("id", workout.id.trim())
        put("name", workout.name.trim())
        val cleanDesc = workout.description.trim()
        if (cleanDesc.isNotEmpty()) {
            put("description", cleanDesc)
        }
        if (workout.createdAtMs > 0L) {
            put("createdAtMs", workout.createdAtMs)
        }
        if (workout.updatedAtMs > 0L) {
            put("updatedAtMs", workout.updatedAtMs)
        }
        put("blocks", blocksToJson(workout.id, workout.blocks))
    }

    private fun blocksToJson(workoutId: String, blocks: List<CustomWorkoutBlock>): JsonArray = buildJsonArray {
        blocks.forEachIndexed { idx, block ->
            add(
                buildJsonObject {
                    put("id", block.id.ifBlank { "${workoutId}_b_$idx" })
                    put("type", block.type.jsonName)
                    put("ftpPercent", block.ftpPercent)
                    put("durationS", block.durationS)
                    block.targetCadenceRpm?.let { put("targetCadenceRpm", it) }
                },
            )
        }
    }

    private fun parseBlocks(workoutId: String, array: JsonArray): List<CustomWorkoutBlock>? {
        val blocks = array.mapIndexedNotNull { idx, el ->
            val bo = el as? JsonObject ?: return@mapIndexedNotNull null
            val type = CustomBlockType.fromJsonName(bo.str("type")) ?: return@mapIndexedNotNull null
            val ftpPct = bo.int("ftpPercent") ?: return@mapIndexedNotNull null
            val durationS = bo.int("durationS") ?: return@mapIndexedNotNull null
            CustomWorkoutBlock(
                id = bo.str("id")?.takeIf { it.isNotBlank() } ?: "${workoutId}_b_$idx",
                type = type,
                ftpPercent = ftpPct,
                durationS = durationS,
                targetCadenceRpm = bo.int("targetCadenceRpm"),
            )
        }
        return blocks.takeIf { it.size == array.size }
    }

    /**
     * Bloecke eines Editor-Entwurfs, bewusst ohne Validierung: Auch ein noch
     * unfertiger Stand muss eine Drehung oder einen Prozessneustart ueberleben.
     */
    fun encodeDraftBlocks(blocks: List<CustomWorkoutBlock>): String = blocksToJson("draft", blocks).toString()

    /** Gegenstueck zu [encodeDraftBlocks]; `null`, wenn der Text nicht lesbar ist. */
    fun decodeDraftBlocks(jsonText: String): List<CustomWorkoutBlock>? {
        val array = runCatching { Json.parseToJsonElement(jsonText) as? JsonArray }.getOrNull() ?: return null
        return parseBlocks("draft", array)
    }

    private fun parseWorkoutObject(obj: JsonObject): CustomWorkout? {
        val id = obj.str("id")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val name = obj.str("name")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val description = obj.str("description")?.trim().orEmpty()
        val createdAtMs = obj.lng("createdAtMs") ?: 0L
        val updatedAtMs = obj.lng("updatedAtMs") ?: createdAtMs
        val blocksArr = obj["blocks"] as? JsonArray ?: return null
        val blocks = parseBlocks(id, blocksArr) ?: return null
        val candidate = CustomWorkout(
            id = id,
            name = name,
            description = description,
            blocks = blocks,
            createdAtMs = createdAtMs,
            updatedAtMs = updatedAtMs,
        )
        return candidate.takeIf(::isValid)
    }

    private fun parseLegacyWorkoutObject(obj: JsonObject): CustomWorkout? {
        val id = obj.str("id")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val name = obj.str("name")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val description = obj.str("description")?.trim().orEmpty()
        val stepsArr = obj["steps"] as? JsonArray ?: return null
        val blocks = stepsArr.mapIndexedNotNull { idx, el ->
            val so = el as? JsonObject ?: return@mapIndexedNotNull null
            val kind = so.str("kind")?.let { runCatching { ErgStepKind.valueOf(it) }.getOrNull() }
                ?: ErgStepKind.WORK
            val dur = so.int("durationS") ?: return@mapIndexedNotNull null
            val frac = so.dbl("ftpFraction") ?: return@mapIndexedNotNull null
            CustomWorkoutBlock(
                id = "${id}_b_$idx",
                type = CustomBlockType.fromErgKind(kind),
                ftpPercent = (frac * 100.0).roundToInt(),
                durationS = dur,
                targetCadenceRpm = so.int("targetCadenceRpm"),
            )
        }
        val candidate = CustomWorkout(
            id = id,
            name = name,
            description = description,
            blocks = blocks,
        )
        return candidate.takeIf(::isValid)
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull

    private fun JsonObject.lng(key: String): Long? =
        (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull

    private fun JsonObject.dbl(key: String): Double? =
        (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
}
