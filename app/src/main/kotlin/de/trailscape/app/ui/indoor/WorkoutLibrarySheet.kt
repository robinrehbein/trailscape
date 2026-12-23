package de.trailscape.app.ui.indoor

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import de.trailscape.app.R
import de.trailscape.app.i18n.LocalAppLanguage
import de.trailscape.core.i18n.AppLanguage
import de.trailscape.core.indoor.CustomWorkout
import de.trailscape.core.indoor.CustomWorkoutCodec
import de.trailscape.core.indoor.ErgStep
import de.trailscape.core.indoor.LibraryWorkout
import de.trailscape.core.indoor.WorkoutCategory
import de.trailscape.core.indoor.WorkoutCodec
import de.trailscape.core.indoor.WorkoutLibrary

/**
 * Farbe einer Leistungsstufe (Zwift-kompatible 6-Zonen-Farbskala):
 * Z1 Grau · Z2 Blau · Z3 Gruen · Z4 Gelb · Z5 Orange · Z6 Rot.
 */
internal fun ergZoneColor(ftpFraction: Double): Color = when {
    ftpFraction < 0.60 -> Color(0xFF94A3B8) // Z1 Erholung (Grau)
    ftpFraction < 0.76 -> Color(0xFF3B82F6) // Z2 Grundlage (Blau)
    ftpFraction < 0.90 -> Color(0xFF10B981) // Z3 Tempo / Sweet Spot (Gruen)
    ftpFraction < 1.05 -> Color(0xFFF59E0B) // Z4 Schwelle (Gelb/Amber)
    ftpFraction < 1.20 -> Color(0xFFF97316) // Z5 VO2max (Orange)
    else -> Color(0xFFEF4444)               // Z6 Anaerob (Rot)
}

/**
 * Farbige Zwift-artige Intervall-Vorschau (Balkenprofil) eines strukturierten
 * Workouts — wiederverwendbar in Bibliothek, Builder und Live-ERG-HUD.
 *
 * @param activeStepIndex Optional: hebt den laufenden Abschnitt im Live-HUD hervor.
 * @param progressInStep 0..1 Fortschritt im laufenden Abschnitt fuer die Spielkopf-Linie.
 */
@Composable
internal fun WorkoutProfileGraph(
    steps: List<ErgStep>,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
    activeStepIndex: Int? = null,
    progressInStep: Float = 0f,
    referenceLineColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
    playheadColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    if (steps.isEmpty()) return
    val totalS = steps.sumOf { it.durationS }.coerceAtLeast(1)
    val maxFrac = (steps.maxOfOrNull { it.ftpFraction } ?: 1.2).coerceAtLeast(1.15).toFloat()

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
    ) {
        var x = 0f
        var playheadX: Float? = null
        val gapPx = 1.5f
        for ((index, step) in steps.withIndex()) {
            val w = (step.durationS.toFloat() / totalS) * size.width
            val h = ((step.ftpFraction.toFloat() / maxFrac) * size.height).coerceAtLeast(size.height * 0.14f)
            val baseColor = ergZoneColor(step.ftpFraction)
            val alpha = when {
                activeStepIndex == null -> 0.92f
                index < activeStepIndex -> 0.35f
                index == activeStepIndex -> 1.0f
                else -> 0.75f
            }
            val barW = (w - gapPx).coerceAtLeast(1f)
            drawRoundRect(
                color = baseColor.copy(alpha = alpha),
                topLeft = Offset(x, size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(3f, 3f),
            )
            if (index == activeStepIndex) {
                playheadX = x + w * progressInStep.coerceIn(0f, 1f)
            }
            x += w
        }
        // 100 % FTP Referenzlinie
        val ftpY = size.height - (1.0f / maxFrac) * size.height
        if (ftpY in 2f..(size.height - 2f)) {
            drawLine(
                color = referenceLineColor,
                start = Offset(0f, ftpY),
                end = Offset(size.width, ftpY),
                strokeWidth = 1f,
            )
        }
        playheadX?.let { px ->
            drawLine(
                color = playheadColor,
                start = Offset(px, 0f),
                end = Offset(px, size.height),
                strokeWidth = 2.5f,
            )
        }
    }
}

private val EditingWorkoutSaver = Saver<CustomWorkout?, String>(
    save = { it?.let { workout -> runCatching { CustomWorkoutCodec.encodeWorkout(workout) }.getOrNull() } },
    restore = { CustomWorkoutCodec.decodeWorkoutOrNull(it) },
)

/**
 * Dialog/Blatt fuer die Workout-Bibliothek (20 Vorlagen + eigene + `.zwo`/`.mrc`/`.erg`-Import
 * + vollwertiger Workout-Builder + FTP-Stufentest + 1-Tap „ERG starten“).
 */
@Composable
internal fun WorkoutLibraryDialog(
    customWorkouts: List<CustomWorkout>,
    selectedWorkoutId: String?,
    ftpW: Double,
    onSelect: (LibraryWorkout) -> Unit,
    onStartErg: (LibraryWorkout) -> Unit,
    onSaveCustom: (CustomWorkout) -> Unit,
    onDeleteCustom: (String) -> Unit,
    onDismiss: () -> Unit,
    onStartOutdoor: ((LibraryWorkout) -> Unit)? = null,
    saveError: String? = null,
) {
    val german = LocalAppLanguage.current == AppLanguage.DE
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val copySuffix = stringResource(R.string.indoor_app_workouts_builder_copy_suffix)
    val readErrorText = stringResource(R.string.indoor_app_workouts_import_read_error)
    val importFailedText = stringResource(R.string.indoor_app_workouts_import_failed)
    var selectedCategory by remember { mutableStateOf<WorkoutCategory?>(null) }
    // Saveable, damit auch der Entwurf im Builder eine Drehung uebersteht.
    var showBuilder by rememberSaveable { mutableStateOf(false) }
    var editingWorkout by rememberSaveable(stateSaver = EditingWorkoutSaver) {
        mutableStateOf<CustomWorkout?>(null)
    }
    var pendingDelete by remember { mutableStateOf<LibraryWorkout?>(null) }
    var importError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(customWorkouts.isEmpty()) {
        if (customWorkouts.isEmpty() && selectedCategory == WorkoutCategory.CUSTOM) {
            selectedCategory = null
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: return@withContext null
                    val name = uri.lastPathSegment ?: "workout.zwo"
                    val parsed = WorkoutCodec.parseAuto(text, fileName = name, ftpW = ftpW)
                    CustomWorkout.fromLibraryWorkout(
                        workout = parsed,
                        idOverride = "custom_${System.currentTimeMillis()}",
                        german = german,
                        nowMs = System.currentTimeMillis(),
                    ).also {
                        // Z. B. zu viele Abschnitte: melden statt still welche wegzulassen.
                        require(CustomWorkoutCodec.isValid(it))
                    }
                }
            }
            if (result == null) {
                importError = readErrorText
                return@launch
            }
            result.onSuccess { custom ->
                onSaveCustom(custom)
                importError = null
            }.onFailure {
                // Parser-Meldungen sind deutsche Diagnose und gehoeren nicht in die Oberflaeche.
                importError = importFailedText
            }
        }
    }

    val customById = remember(customWorkouts) { customWorkouts.associateBy { it.id } }
    val customLib = remember(customWorkouts) { customWorkouts.map { it.toLibraryWorkout() } }
    val allWorkouts = remember(customLib) { customLib + WorkoutLibrary.builtIn }
    val filtered = remember(allWorkouts, selectedCategory) {
        if (selectedCategory == null) allWorkouts else allWorkouts.filter { it.category == selectedCategory }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .fillMaxWidth(0.94f)
            .widthIn(max = 520.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.FitnessCenter, contentDescription = null)
                Text(stringResource(R.string.indoor_app_workouts_title))
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Aktionszeile: Eigenes erstellen & .zwo/.mrc/.erg importieren
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            editingWorkout = null
                            showBuilder = true
                        },
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.indoor_app_workouts_create), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("*/*")) },
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.indoor_app_workouts_import), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                (importError ?: saveError)?.let { err ->
                    Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                // Kategorie-Filter
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text(stringResource(R.string.indoor_app_workouts_cat_all)) },
                    )
                    for (cat in WorkoutCategory.entries) {
                        if (cat == WorkoutCategory.CUSTOM && customWorkouts.isEmpty()) continue
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(workoutCategoryLabel(cat)) },
                        )
                    }
                }

                // Workout-Liste
                val formats = de.trailscape.app.i18n.LocalAppFormats.current
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (filtered.isEmpty()) {
                        item(key = "empty") {
                            Text(
                                text = stringResource(R.string.indoor_app_workouts_empty_filtered),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 24.dp),
                            )
                        }
                    }
                    items(filtered, key = { it.id }) { workout ->
                        val isSelected = workout.id == selectedWorkoutId
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(workout) },
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = workout.title(german),
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${formatWorkoutDuration(workout.totalSeconds)} · TSS ${workout.estimatedTss} · IF ${formats.decimal(workout.intensityFactor, 2)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (workout.isCustom) {
                                        customById[workout.id]?.let { custom ->
                                            IconButton(
                                                onClick = {
                                                    editingWorkout = custom
                                                    showBuilder = true
                                                },
                                            ) {
                                                Icon(
                                                    Icons.Filled.Edit,
                                                    contentDescription = stringResource(R.string.indoor_app_workouts_edit_cd),
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { pendingDelete = workout },
                                        ) {
                                            Icon(
                                                Icons.Filled.Delete,
                                                contentDescription = stringResource(R.string.indoor_app_workouts_delete_cd),
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    } else {
                                            IconButton(
                                                onClick = {
                                                    editingWorkout = CustomWorkout.fromLibraryWorkout(
                                                        workout = workout,
                                                        idOverride = "custom_${System.currentTimeMillis()}",
                                                        nameOverride = "${workout.title(german)} ($copySuffix)",
                                                        german = german,
                                                        nowMs = System.currentTimeMillis(),
                                                    )
                                                    showBuilder = true
                                                },
                                            ) {
                                                Icon(
                                                    Icons.Filled.ContentCopy,
                                                    contentDescription = stringResource(R.string.indoor_app_workouts_duplicate_cd),
                                                    modifier = Modifier.size(17.dp),
                                                )
                                            }
                                        }
                                        var shareMenuOpen by remember { mutableStateOf(false) }
                                        Box {
                                            IconButton(
                                                onClick = { shareMenuOpen = true },
                                            ) {
                                                Icon(
                                                    Icons.Filled.Share,
                                                    contentDescription = stringResource(R.string.indoor_app_workouts_share_cd),
                                                    modifier = Modifier.size(17.dp),
                                                )
                                            }
                                            DropdownMenu(
                                                expanded = shareMenuOpen,
                                                onDismissRequest = { shareMenuOpen = false },
                                            ) {
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.indoor_app_workouts_export_fit)) },
                                                    onClick = {
                                                        shareMenuOpen = false
                                                        scope.launch {
                                                            shareFitWorkout(
                                                                context = context,
                                                                title = workout.title(german),
                                                                workout = workout.toErgWorkout(german),
                                                                ftpW = ftpW,
                                                            )
                                                        }
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.indoor_app_workouts_export_zwo)) },
                                                    onClick = {
                                                        shareMenuOpen = false
                                                        scope.launch {
                                                            shareZwoWorkout(
                                                                context = context,
                                                                workout = workout,
                                                                german = german,
                                                            )
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                    }
                                WorkoutProfileGraph(steps = workout.steps, height = 34.dp)
                                val desc = workout.description(german)
                                if (desc.isNotBlank()) {
                                    Text(
                                        text = desc,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (onStartOutdoor != null) {
                                        TextButton(
                                            onClick = { onStartOutdoor(workout) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        ) {
                                            Text(stringResource(R.string.indoor_app_workouts_start_outdoor))
                                        }
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    TextButton(
                                        onClick = { onSelect(workout) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text(stringResource(R.string.indoor_app_workouts_select_action))
                                    }
                                    Spacer(Modifier.width(4.dp))
                                    OutlinedButton(
                                        onClick = { onStartErg(workout) },
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            contentColor = MaterialTheme.colorScheme.onSurface,
                                        ),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    ) {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.indoor_app_workouts_start_erg))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.indoor_app_action_close))
            }
        },
    )

    // Nachfrage statt „Rueckgaengig": Eine Snackbar laege hinter diesem Dialog.
    pendingDelete?.let { workout ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.indoor_app_workouts_delete_confirm_title)) },
            text = {
                Text(stringResource(R.string.indoor_app_workouts_delete_confirm_body, workout.title(german)))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        onDeleteCustom(workout.id)
                    },
                ) {
                    Text(stringResource(R.string.common_action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.common_action_cancel))
                }
            },
        )
    }

    if (showBuilder) {
        WorkoutBuilderSheet(
            ftpW = ftpW,
            initialWorkout = editingWorkout,
            onSave = { created ->
                onSaveCustom(created)
                showBuilder = false
                editingWorkout = null
            },
            onStartErg = { created ->
                onSaveCustom(created)
                showBuilder = false
                editingWorkout = null
                onStartErg(created.toLibraryWorkout())
            },
            onDismiss = {
                showBuilder = false
                editingWorkout = null
            },
        )
    }
}

@Composable
private fun workoutCategoryLabel(cat: WorkoutCategory): String = when (cat) {
    WorkoutCategory.RECOVERY -> stringResource(R.string.indoor_app_workouts_cat_recovery)
    WorkoutCategory.ENDURANCE -> stringResource(R.string.indoor_app_workouts_cat_endurance)
    WorkoutCategory.TEMPO -> stringResource(R.string.indoor_app_workouts_cat_tempo)
    WorkoutCategory.SWEET_SPOT -> stringResource(R.string.indoor_app_workouts_cat_sweet_spot)
    WorkoutCategory.THRESHOLD -> stringResource(R.string.indoor_app_workouts_cat_threshold)
    WorkoutCategory.VO2MAX -> stringResource(R.string.indoor_app_workouts_cat_vo2max)
    WorkoutCategory.ANAEROBIC -> stringResource(R.string.indoor_app_workouts_cat_anaerobic)
    WorkoutCategory.FTP_TEST -> stringResource(R.string.indoor_app_workouts_cat_ftp_test)
    WorkoutCategory.CUSTOM -> stringResource(R.string.indoor_app_workouts_cat_custom)
}
