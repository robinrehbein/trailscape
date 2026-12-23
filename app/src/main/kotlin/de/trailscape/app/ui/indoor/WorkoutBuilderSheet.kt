package de.trailscape.app.ui.indoor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.trailscape.app.R
import de.trailscape.app.i18n.LocalAppFormats
import de.trailscape.app.ui.components.Fact
import de.trailscape.app.ui.components.TagPill
import de.trailscape.app.ui.components.TrailscapePrimaryButton
import de.trailscape.app.ui.components.TrailscapeSecondaryButton
import de.trailscape.app.ui.theme.CardGap
import de.trailscape.app.ui.theme.CardPadding
import de.trailscape.app.ui.theme.tabular
import de.trailscape.core.indoor.CustomBlockType
import de.trailscape.core.indoor.CustomWorkout
import de.trailscape.core.indoor.CustomWorkoutBlock
import de.trailscape.core.indoor.CustomWorkoutCodec
import de.trailscape.core.indoor.CustomWorkoutValidationError
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Interaktiver Bottom-Sheet-Editor fuer eigene Intervall-Workouts:
 * Name, Beschreibung, Bloecke (Warmup / Interval / Recovery / Cooldown) mit
 * % FTP, Dauer, optionaler Ziel-Kadenz, Duplizieren/Loeschen/Verschieben,
 * Live-Zonenprofilvorschau (Dauer & geschaetzter TSS), lokales Speichern
 * sowie 1-Tap „ERG starten“.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WorkoutBuilderSheet(
    ftpW: Double,
    initialWorkout: CustomWorkout? = null,
    onSave: (CustomWorkout) -> Unit,
    onStartErg: (CustomWorkout) -> Unit,
    onDismiss: () -> Unit,
    saveError: String? = null,
) {
    val theme = MaterialTheme.colorScheme
    val formats = LocalAppFormats.current
    val resources = LocalContext.current.resources
    val safeFtpW = ftpW.takeIf { it.isFinite() && it > 40.0 } ?: 220.0

    val defaultName = stringResource(R.string.indoor_app_workouts_builder_default_name)
    // Alles Bearbeitete liegt in rememberSaveable und uebersteht so Drehung und Prozessneustart.
    val workoutId = rememberSaveable {
        initialWorkout?.id?.takeIf { it.isNotBlank() } ?: "custom_${System.currentTimeMillis()}"
    }
    // Stand beim Oeffnen (Name, Beschreibung, Bloecke): Massstab fuer „geaendert?".
    val baseline = rememberSaveable {
        val seed = initialWorkout?.blocks?.takeIf { it.isNotEmpty() } ?: defaultTemplateBlocks(workoutId)
        arrayListOf(
            initialWorkout?.name ?: defaultName,
            initialWorkout?.description.orEmpty(),
            CustomWorkoutCodec.encodeDraftBlocks(
                seed.mapIndexed { idx, b -> if (b.id.isBlank()) b.copy(id = "${workoutId}_b_$idx") else b },
            ),
        )
    }
    var name by rememberSaveable { mutableStateOf(baseline[0]) }
    var description by rememberSaveable { mutableStateOf(baseline[1]) }
    var seq by rememberSaveable { mutableIntStateOf((initialWorkout?.blocks?.size ?: 5) + 1) }

    val blocks = rememberSaveable(saver = DraftBlocksSaver) {
        CustomWorkoutCodec.decodeDraftBlocks(baseline[2]).orEmpty().toMutableStateList()
    }
    var selectedIndex by rememberSaveable { mutableIntStateOf(if (blocks.size > 1) 1 else 0) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val effectiveSelected = selectedIndex.coerceIn(0, (blocks.size - 1).coerceAtLeast(0))

    val draft = CustomWorkout(
        id = workoutId,
        name = name.trim(),
        description = description.trim(),
        blocks = blocks.toList(),
        createdAtMs = initialWorkout?.createdAtMs ?: System.currentTimeMillis(),
        updatedAtMs = System.currentTimeMillis(),
    )

    fun validatedOrShowError(): CustomWorkout? {
        val now = System.currentTimeMillis()
        val candidate = draft.copy(
            createdAtMs = initialWorkout?.createdAtMs?.takeIf { it > 0L } ?: now,
            updatedAtMs = now,
        )
        val errors = CustomWorkoutCodec.validate(candidate)
        if (errors.isEmpty()) {
            validationError = null
            return candidate
        }
        validationError = when (errors.first()) {
            CustomWorkoutValidationError.BlankName,
            is CustomWorkoutValidationError.NameTooLong ->
                resources.getString(R.string.indoor_app_workouts_builder_error_name)
            CustomWorkoutValidationError.EmptyBlocks ->
                resources.getString(R.string.indoor_app_workouts_builder_error_blocks)
            else ->
                resources.getString(R.string.indoor_app_workouts_builder_error_invalid)
        }
        return null
    }

    val changed = name != baseline[0] ||
        description != baseline[1] ||
        CustomWorkoutCodec.encodeDraftBlocks(blocks) != baseline[2]
    val currentChanged by rememberUpdatedState(changed)
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    // Wischen und Tippen daneben: Das Blatt bleibt stehen, solange nicht verworfen wurde.
    // Die Funktion muss dieselbe bleiben, sonst legt Compose den Blattzustand neu an.
    val mayHide: (SheetValue) -> Boolean = remember {
        { target ->
            val veto = target == SheetValue.Hidden && currentChanged
            if (veto) confirmDiscard = true
            !veto
        }
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = mayHide)
    val scope = rememberCoroutineScope()

    ModalBottomSheet(
        onDismissRequest = {
            if (currentChanged) {
                // Zurueck-Taste: Das Blatt ist schon ausgefahren, also wieder zeigen.
                confirmDiscard = true
                scope.launch { sheetState.show() }
            } else {
                onDismiss()
            }
        },
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            // Kopfzeile
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CardPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        if (initialWorkout == null) {
                            R.string.indoor_app_workouts_builder_title
                        } else {
                            R.string.indoor_app_workouts_builder_edit_title
                        },
                    ),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                IconButton(onClick = { if (changed) confirmDiscard = true else onDismiss() }) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(R.string.indoor_app_workouts_builder_close_cd),
                    )
                }
            }

            // Scrollbarer Inhalt
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = CardPadding),
                verticalArrangement = Arrangement.spacedBy(CardGap),
            ) {
                // Live-Profilvorschau + Dauer / TSS / IF
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = theme.surfaceVariant.copy(alpha = 0.50f),
                    border = BorderStroke(1.dp, theme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        WorkoutProfileGraph(
                            steps = draft.blocks.map { it.toErgStep() },
                            height = 56.dp,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Fact(
                                label = stringResource(R.string.indoor_app_workouts_builder_total_duration),
                                value = formatWorkoutDuration(draft.totalDurationS),
                                compact = true,
                                modifier = Modifier.weight(1f),
                            )
                            Fact(
                                label = stringResource(R.string.indoor_app_workouts_builder_est_tss),
                                value = draft.estimatedTss.toString(),
                                compact = true,
                                modifier = Modifier.weight(1f),
                            )
                            Fact(
                                label = stringResource(R.string.indoor_app_workouts_builder_est_if),
                                value = formats.decimal(draft.intensityFactor, 2),
                                compact = true,
                                modifier = Modifier.weight(1f),
                            )
                            Fact(
                                label = stringResource(R.string.indoor_app_workouts_builder_blocks),
                                value = draft.blocks.size.toString(),
                                compact = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                // Name & Beschreibung
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        validationError = null
                    },
                    label = { Text(stringResource(R.string.indoor_app_workouts_builder_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.indoor_app_workouts_builder_desc)) },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )

                // Bloecke hinzufuegen nach Typ
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.indoor_app_workouts_builder_add_block),
                        style = MaterialTheme.typography.labelMedium,
                        color = theme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (type in CustomBlockType.entries) {
                            OutlinedButton(
                                enabled = blocks.size < CustomWorkoutCodec.MAX_BLOCKS,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                onClick = {
                                    val newBlock = defaultBlockFor(type, id = "${workoutId}_b_${seq++}")
                                    blocks.add(newBlock)
                                    selectedIndex = blocks.lastIndex
                                    validationError = null
                                },
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(blockTypeLabel(type), maxLines = 1)
                            }
                        }
                    }
                }

                // Intervall-Bloecke (bearbeiten / duplizieren / loeschen / umsortieren)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    blocks.forEachIndexed { index, block ->
                        val isSelected = index == effectiveSelected
                        BlockItemCard(
                            index = index,
                            totalCount = blocks.size,
                            block = block,
                            ftpW = safeFtpW,
                            expanded = isSelected,
                            onSelect = { selectedIndex = index },
                            onUpdate = { updated ->
                                blocks[index] = updated
                                validationError = null
                            },
                            onMoveUp = {
                                if (index > 0) {
                                    val moved = blocks.removeAt(index)
                                    blocks.add(index - 1, moved)
                                    selectedIndex = index - 1
                                }
                            },
                            onMoveDown = {
                                if (index < blocks.lastIndex) {
                                    val moved = blocks.removeAt(index)
                                    blocks.add(index + 1, moved)
                                    selectedIndex = index + 1
                                }
                            },
                            onDuplicate = {
                                if (blocks.size < CustomWorkoutCodec.MAX_BLOCKS) {
                                    val copy = block.copy(id = "${workoutId}_b_${seq++}")
                                    blocks.add(index + 1, copy)
                                    selectedIndex = index + 1
                                }
                            },
                            onDelete = {
                                if (blocks.size > 1) {
                                    blocks.removeAt(index)
                                    selectedIndex = selectedIndex.coerceIn(0, blocks.lastIndex)
                                }
                            },
                        )
                    }
                }

                (validationError ?: saveError)?.let { err ->
                    Text(
                        text = err,
                        color = theme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                Spacer(Modifier.height(4.dp))
            }

            HorizontalDivider(color = theme.outlineVariant)

            // Untere Aktionsleiste: Speichern + 1-Tap ERG starten
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CardPadding, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TrailscapeSecondaryButton(
                    onClick = {
                        validatedOrShowError()?.let(onSave)
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.indoor_app_workouts_builder_save),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TrailscapePrimaryButton(
                    onClick = {
                        validatedOrShowError()?.let(onStartErg)
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.indoor_app_workouts_builder_start_erg),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.indoor_app_workouts_builder_discard_title)) },
            text = { Text(stringResource(R.string.indoor_app_workouts_builder_discard_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDiscard = false
                        onDismiss()
                    },
                ) {
                    Text(stringResource(R.string.indoor_app_workouts_builder_discard_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) {
                    Text(stringResource(R.string.indoor_app_workouts_builder_keep_action))
                }
            },
        )
    }
}

private val DraftBlocksSaver = Saver<SnapshotStateList<CustomWorkoutBlock>, String>(
    save = { CustomWorkoutCodec.encodeDraftBlocks(it) },
    restore = { CustomWorkoutCodec.decodeDraftBlocks(it)?.toMutableStateList() },
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BlockItemCard(
    index: Int,
    totalCount: Int,
    block: CustomWorkoutBlock,
    ftpW: Double,
    expanded: Boolean,
    onSelect: () -> Unit,
    onUpdate: (CustomWorkoutBlock) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    val theme = MaterialTheme.colorScheme
    val zoneColor = ergZoneColor(block.ftpFraction)
    val targetW = (ftpW * block.ftpPercent / 100.0).roundToInt()

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (expanded) theme.surfaceContainerHigh else theme.surfaceVariant.copy(alpha = 0.42f),
        border = BorderStroke(
            width = if (expanded) 1.5.dp else 1.dp,
            color = if (expanded) theme.primary else theme.outlineVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onSelect)
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(6.dp)
                        .height(34.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(zoneColor),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "${index + 1}. ${blockTypeLabel(block.type)}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        block.targetCadenceRpm?.let { rpm ->
                            TagPill(
                                text = stringResource(R.string.indoor_app_workouts_builder_block_cadence_chip, rpm),
                            )
                        }
                    }
                    Text(
                        text = stringResource(
                            R.string.indoor_app_workouts_builder_block_summary,
                            formatBlockDuration(block.durationS),
                            block.ftpPercent,
                            targetW,
                        ),
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = theme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

            }
            // Eigene Zeile mit vollen 48-dp-Treffflaechen, damit Titel auf schmalen Screens lesbar bleiben.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onMoveUp,
                    enabled = index > 0,
                ) {
                    Icon(
                        Icons.Filled.KeyboardArrowUp,
                        contentDescription = stringResource(R.string.indoor_app_workouts_builder_move_up_cd),
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = index < totalCount - 1,
                ) {
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.indoor_app_workouts_builder_move_down_cd),
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = onDuplicate,
                    enabled = totalCount < CustomWorkoutCodec.MAX_BLOCKS,
                ) {
                    Icon(
                        Icons.Filled.ContentCopy,
                        contentDescription = stringResource(R.string.indoor_app_workouts_builder_duplicate_block_cd),
                        modifier = Modifier.size(16.dp),
                    )
                }
                IconButton(
                    onClick = onDelete,
                    enabled = totalCount > 1,
                ) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.indoor_app_workouts_builder_delete_block_cd),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            if (expanded) {
                HorizontalDivider(color = theme.outlineVariant)

                // Blocktyp-Auswahl
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (type in CustomBlockType.entries) {
                        FilterChip(
                            selected = block.type == type,
                            onClick = { onUpdate(block.copy(type = type)) },
                            label = { Text(blockTypeLabel(type)) },
                        )
                    }
                }

                // % FTP Slider + Stepper
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(
                                R.string.indoor_app_workouts_builder_ftp_label,
                                block.ftpPercent,
                                targetW,
                                zoneTag(block.ftpPercent),
                            ),
                            style = MaterialTheme.typography.bodySmall.tabular().copy(fontWeight = FontWeight.Medium),
                            modifier = Modifier.weight(1f),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(
                                onClick = {
                                    onUpdate(
                                        block.copy(
                                            ftpPercent = (block.ftpPercent - 5).coerceIn(
                                                CustomWorkoutCodec.MIN_FTP_PERCENT,
                                                CustomWorkoutCodec.MAX_FTP_PERCENT,
                                            ),
                                        ),
                                    )
                                },
                            ) {
                                Icon(
                                    Icons.Filled.Remove,
                                    contentDescription = stringResource(R.string.indoor_app_workouts_builder_ftp_minus_cd),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(
                                onClick = {
                                    onUpdate(
                                        block.copy(
                                            ftpPercent = (block.ftpPercent + 5).coerceIn(
                                                CustomWorkoutCodec.MIN_FTP_PERCENT,
                                                CustomWorkoutCodec.MAX_FTP_PERCENT,
                                            ),
                                        ),
                                    )
                                },
                            ) {
                                Icon(
                                    Icons.Filled.Add,
                                    contentDescription = stringResource(R.string.indoor_app_workouts_builder_ftp_plus_cd),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                    Slider(
                        value = block.ftpPercent.toFloat(),
                        onValueChange = { raw ->
                            val snapped = ((raw / 5f).roundToInt() * 5).coerceIn(
                                CustomWorkoutCodec.MIN_FTP_PERCENT,
                                CustomWorkoutCodec.MAX_FTP_PERCENT,
                            )
                            onUpdate(block.copy(ftpPercent = snapped))
                        },
                        valueRange = CustomWorkoutCodec.MIN_FTP_PERCENT.toFloat()..CustomWorkoutCodec.MAX_FTP_PERCENT.toFloat(),
                    )
                }

                // Dauer (Stepper + Schnellwahl)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(
                            R.string.indoor_app_workouts_builder_duration_label,
                            formatBlockDuration(block.durationS),
                        ),
                        style = MaterialTheme.typography.bodySmall.tabular().copy(fontWeight = FontWeight.Medium),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for ((delta, label) in listOf(-60 to "-1m", -15 to "-15s", 15 to "+15s", 60 to "+1m")) {
                            OutlinedButton(
                                onClick = {
                                    onUpdate(
                                        block.copy(
                                            durationS = (block.durationS + delta).coerceIn(
                                                CustomWorkoutCodec.MIN_BLOCK_DURATION_S,
                                                CustomWorkoutCodec.MAX_BLOCK_DURATION_S,
                                            ),
                                        ),
                                    )
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(label, style = MaterialTheme.typography.labelMedium.tabular())
                            }
                        }
                        for ((presetS, label) in listOf(30 to "30s", 180 to "3m", 300 to "5m", 600 to "10m", 1200 to "20m")) {
                            FilterChip(
                                selected = block.durationS == presetS,
                                onClick = { onUpdate(block.copy(durationS = presetS)) },
                                label = { Text(label) },
                            )
                        }
                    }
                }

                // Optionale Ziel-Kadenz (RPM)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.indoor_app_workouts_builder_cadence_toggle),
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    )
                    Switch(
                        checked = block.targetCadenceRpm != null,
                        onCheckedChange = { enabled ->
                            onUpdate(block.copy(targetCadenceRpm = if (enabled) 90 else null))
                        },
                    )
                }
                block.targetCadenceRpm?.let { rpm ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextButton(
                            onClick = {
                                onUpdate(
                                    block.copy(
                                        targetCadenceRpm = (rpm - 5).coerceIn(
                                            CustomWorkoutCodec.MIN_CADENCE_RPM,
                                            CustomWorkoutCodec.MAX_CADENCE_RPM,
                                        ),
                                    ),
                                )
                            },
                        ) {
                            Text("−5")
                        }
                        Text(
                            text = stringResource(R.string.indoor_app_workouts_builder_cadence_value, rpm),
                            style = MaterialTheme.typography.titleSmall.tabular(),
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                onUpdate(
                                    block.copy(
                                        targetCadenceRpm = (rpm + 5).coerceIn(
                                            CustomWorkoutCodec.MIN_CADENCE_RPM,
                                            CustomWorkoutCodec.MAX_CADENCE_RPM,
                                        ),
                                    ),
                                )
                            },
                        ) {
                            Text("+5")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun blockTypeLabel(type: CustomBlockType): String = stringResource(
    when (type) {
        CustomBlockType.WARMUP -> R.string.indoor_app_workouts_builder_block_type_warmup
        CustomBlockType.INTERVAL -> R.string.indoor_app_workouts_builder_block_type_interval
        CustomBlockType.RECOVERY -> R.string.indoor_app_workouts_builder_block_type_recovery
        CustomBlockType.COOLDOWN -> R.string.indoor_app_workouts_builder_block_type_cooldown
    },
)

private fun zoneTag(ftpPercent: Int): String = when {
    ftpPercent < 60 -> "Z1"
    ftpPercent < 76 -> "Z2"
    ftpPercent < 90 -> "Z3"
    ftpPercent < 105 -> "Z4"
    ftpPercent < 120 -> "Z5"
    else -> "Z6"
}

internal fun formatWorkoutDuration(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val h = safe / 3600
    val m = (safe % 3600) / 60
    val s = safe % 60
    return when {
        h > 0 -> "$h:${m.toString().padStart(2, '0')} h"
        s == 0 -> "$m min"
        else -> "$m:${s.toString().padStart(2, '0')}"
    }
}

private fun formatBlockDuration(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    val m = safe / 60
    val s = safe % 60
    return "$m:${s.toString().padStart(2, '0')}"
}

private fun defaultTemplateBlocks(prefix: String): List<CustomWorkoutBlock> = listOf(
    CustomWorkoutBlock(id = "${prefix}_b_0", type = CustomBlockType.WARMUP, ftpPercent = 55, durationS = 300),
    CustomWorkoutBlock(id = "${prefix}_b_1", type = CustomBlockType.INTERVAL, ftpPercent = 92, durationS = 480, targetCadenceRpm = 90),
    CustomWorkoutBlock(id = "${prefix}_b_2", type = CustomBlockType.RECOVERY, ftpPercent = 55, durationS = 180),
    CustomWorkoutBlock(id = "${prefix}_b_3", type = CustomBlockType.INTERVAL, ftpPercent = 92, durationS = 480, targetCadenceRpm = 90),
    CustomWorkoutBlock(id = "${prefix}_b_4", type = CustomBlockType.COOLDOWN, ftpPercent = 45, durationS = 300),
)

private fun defaultBlockFor(type: CustomBlockType, id: String): CustomWorkoutBlock = when (type) {
    CustomBlockType.WARMUP -> CustomWorkoutBlock(id = id, type = type, ftpPercent = 55, durationS = 300)
    CustomBlockType.INTERVAL -> CustomWorkoutBlock(id = id, type = type, ftpPercent = 95, durationS = 240, targetCadenceRpm = 90)
    CustomBlockType.RECOVERY -> CustomWorkoutBlock(id = id, type = type, ftpPercent = 55, durationS = 120)
    CustomBlockType.COOLDOWN -> CustomWorkoutBlock(id = id, type = type, ftpPercent = 45, durationS = 300)
}
