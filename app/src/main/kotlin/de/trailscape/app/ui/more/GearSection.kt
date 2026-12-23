package de.trailscape.app.ui.more

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PedalBike
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.trailscape.app.R
import de.trailscape.app.data.GearAndNotesStore
import de.trailscape.app.ui.components.AtlasCard
import de.trailscape.app.ui.components.Eyebrow
import de.trailscape.app.ui.components.showUndoSnackbar
import de.trailscape.core.BikeComponent
import de.trailscape.core.BikeGear
import de.trailscape.core.BikeType
import de.trailscape.core.ComponentKind
import de.trailscape.core.GearTracking
import de.trailscape.core.RideInfo
import kotlin.math.roundToInt
import kotlinx.coroutines.Job

/**
 * # Raeder & Verschleiss (Einstellungen -> Ausrustung / Strava Gear)
 *
 * Verwaltet eigene Raeder (Rennrad, Gravel, MTB, Indoor) mit Kilometerstand
 * aus allen Touren und Komponenten-Verschleissbalken samt Wartungshinweis.
 */
@Composable
internal fun GearSectionCard(
    rides: List<RideInfo>,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val store = remember(context) { GearAndNotesStore(context) }
    var bikes by remember { mutableStateOf(store.loadBikes()) }
    val assignments = remember(rides, bikes) { store.allBikeAssignments() }
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    val isGerman = de.trailscape.app.i18n.LocalAppLanguage.current == de.trailscape.core.i18n.AppLanguage.DE
    val signals = de.trailscape.app.ui.theme.LocalSignalColors.current

    fun updateBikes(next: List<BikeGear>) {
        bikes = next
        store.saveBikes(next)
    }

    val scope = rememberCoroutineScope()
    var undoJob by remember { mutableStateOf<Job?>(null) }
    val undoLabel = stringResource(R.string.more_gear_undo_action)
    val bikeDeletedText = stringResource(R.string.more_gear_deleted_status)
    val componentResetText = stringResource(R.string.more_gear_reset_status)

    fun offerUndo(message: String, onUndo: () -> Unit) {
        undoJob = scope.showUndoSnackbar(snackbarHostState, undoJob, message, undoLabel, onUndo)
    }

    // Touren-Zuordnungen bleiben beim Loeschen liegen; mit derselben ID sind sie wieder gueltig.
    fun deleteBike(bike: BikeGear) {
        val index = bikes.indexOfFirst { it.id == bike.id }
        updateBikes(bikes.filterNot { it.id == bike.id })
        offerUndo(bikeDeletedText) {
            if (bikes.none { it.id == bike.id }) {
                updateBikes(bikes.toMutableList().apply { add(index.coerceIn(0, size), bike) })
            }
        }
    }

    fun replaceComponent(bikeId: String, component: BikeComponent) {
        updateBikes(
            bikes.map { b ->
                if (b.id != bikeId) return@map b
                b.copy(components = b.components.map { if (it.id == component.id) component else it })
            },
        )
    }

    AtlasCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(de.trailscape.app.ui.theme.CardPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Filled.PedalBike, contentDescription = null, modifier = Modifier.size(18.dp))
                    Eyebrow(stringResource(R.string.more_gear_title))
                }
                OutlinedButton(onClick = { showAddDialog = true }) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.more_gear_add))
                }
            }

            if (bikes.isEmpty()) {
                Text(
                    text = stringResource(R.string.more_gear_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                for (bike in bikes) {
                    val totalKm = GearTracking.totalKmForBike(bike, rides, assignments)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = bike.name,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                )
                                Text(
                                    text = "${totalKm.roundToInt()} km · ${bikeTypeLabel(bike.type, isGerman)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = { deleteBike(bike) },
                            ) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = if (isGerman) "${bike.name} entfernen" else "Delete ${bike.name}",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }

                        // Komponenten-Verschleiss
                        for (comp in bike.components) {
                            val pct = comp.wearPercent(totalKm)
                            val warn = comp.needsService(totalKm)
                            val barColor = when {
                                pct >= 100 -> MaterialTheme.colorScheme.error
                                warn -> signals.warning
                                else -> MaterialTheme.colorScheme.primary
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    // Nach Art uebersetzt; der gespeicherte Name ist nur Altbestand.
                                    text = stringResource(componentNameRes(comp.kind)),
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.width(100.dp),
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth((pct / 100f).coerceIn(0.02f, 1f))
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(barColor),
                                    )
                                }
                                Text(
                                    text = "$pct%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (warn) barColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.width(38.dp),
                                )
                                IconButton(
                                    onClick = {
                                        replaceComponent(
                                            bike.id,
                                            comp.copy(
                                                installedAtBikeKm = totalKm,
                                                installedAtEpochMs = System.currentTimeMillis(),
                                            ),
                                        )
                                        offerUndo(componentResetText) { replaceComponent(bike.id, comp) }
                                    },
                                ) {
                                    Icon(
                                        Icons.Filled.Refresh,
                                        contentDescription = stringResource(R.string.more_gear_reset_cd),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddBikeDialog(
            isFirst = bikes.isEmpty(),
            onAdd = { newBike ->
                // Sonst koennte das geloeschte Standardrad neben ein neues zurueckkehren.
                undoJob?.cancel()
                updateBikes(bikes + newBike)
                showAddDialog = false
            },
            onDismiss = { showAddDialog = false },
        )
    }
}

@Composable
private fun AddBikeDialog(
    isFirst: Boolean,
    onAdd: (BikeGear) -> Unit,
    onDismiss: () -> Unit,
) {
    val isGerman = de.trailscape.app.i18n.LocalAppLanguage.current == de.trailscape.core.i18n.AppLanguage.DE
    var name by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf(BikeType.GRAVEL) }
    var initialKmText by rememberSaveable { mutableStateOf("0") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.more_gear_add_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.more_gear_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (t in BikeType.entries) {
                        FilterChip(
                            selected = type == t,
                            onClick = { type = t },
                            label = { Text(bikeTypeLabel(t, isGerman)) },
                        )
                    }
                }
                OutlinedTextField(
                    value = initialKmText,
                    onValueChange = { initialKmText = it.filter { ch -> ch.isDigit() } },
                    label = { Text(stringResource(R.string.more_gear_initial_km_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = {
                    onAdd(
                        BikeGear(
                            id = "bike_${System.currentTimeMillis()}",
                            name = name.trim(),
                            type = type,
                            initialKm = initialKmText.toDoubleOrNull() ?: 0.0,
                            isDefaultOutdoor = isFirst && type != BikeType.INDOOR,
                            isDefaultIndoor = isFirst && type == BikeType.INDOOR,
                        ),
                    )
                },
            ) {
                Text(stringResource(R.string.more_gear_add))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_action_cancel))
            }
        },
    )
}

@StringRes
private fun componentNameRes(kind: ComponentKind): Int = when (kind) {
    ComponentKind.CHAIN -> R.string.more_gear_component_chain
    ComponentKind.TIRES -> R.string.more_gear_component_tires
    ComponentKind.BRAKE_PADS -> R.string.more_gear_component_brake_pads
    ComponentKind.CASSETTE -> R.string.more_gear_component_cassette
    ComponentKind.BOTTOM_BRACKET -> R.string.more_gear_component_bottom_bracket
    ComponentKind.BAR_TAPE -> R.string.more_gear_component_bar_tape
}

private fun bikeTypeLabel(type: BikeType, german: Boolean): String = when (type) {
    BikeType.ROAD -> if (german) "Rennrad" else "Road"
    BikeType.GRAVEL -> "Gravel"
    BikeType.MTB -> "MTB"
    BikeType.COMMUTER -> if (german) "Alltagsrad" else "Commuter"
    BikeType.INDOOR -> "Indoor"
}
