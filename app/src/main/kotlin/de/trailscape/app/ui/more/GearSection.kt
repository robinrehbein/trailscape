package de.trailscape.app.ui.more

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import de.trailscape.core.BikeGear
import de.trailscape.core.BikeType
import de.trailscape.core.GearTracking
import de.trailscape.core.RideInfo
import kotlin.math.roundToInt

/**
 * # Raeder & Verschleiss (Einstellungen -> Ausrustung / Strava Gear)
 *
 * Verwaltet eigene Raeder (Rennrad, Gravel, MTB, Indoor) mit Kilometerstand
 * aus allen Touren und Komponenten-Verschleissbalken samt Wartungshinweis.
 */
@Composable
internal fun GearSectionCard(
    rides: List<RideInfo>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val store = remember(context) { GearAndNotesStore(context) }
    var bikes by remember { mutableStateOf(store.loadBikes()) }
    val assignments = remember(rides, bikes) { store.allBikeAssignments() }
    var showAddDialog by remember { mutableStateOf(false) }

    fun updateBikes(next: List<BikeGear>) {
        bikes = next
        store.saveBikes(next)
    }

    AtlasCard(modifier = modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                    text = "${totalKm.roundToInt()} km · ${bike.type.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = { updateBikes(bikes.filterNot { it.id == bike.id }) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                        }

                        // Komponenten-Verschleiss
                        for (comp in bike.components) {
                            val pct = comp.wearPercent(totalKm)
                            val warn = comp.needsService(totalKm)
                            val barColor = when {
                                pct >= 100 -> Color(0xFFEF4444)
                                warn -> Color(0xFFF59E0B)
                                else -> MaterialTheme.colorScheme.primary
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = comp.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.width(100.dp),
                                    maxLines = 1,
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
                                        val updatedBike = bike.copy(
                                            components = bike.components.map { c ->
                                                if (c.id == comp.id) {
                                                    c.copy(
                                                        installedAtBikeKm = totalKm,
                                                        installedAtEpochMs = System.currentTimeMillis(),
                                                    )
                                                } else {
                                                    c
                                                }
                                            },
                                        )
                                        updateBikes(bikes.map { if (it.id == bike.id) updatedBike else it })
                                    },
                                    modifier = Modifier.size(28.dp),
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
    var name by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(BikeType.GRAVEL) }
    var initialKmText by remember { mutableStateOf("0") }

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
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (t in listOf(BikeType.ROAD, BikeType.GRAVEL, BikeType.INDOOR)) {
                        FilterChip(
                            selected = type == t,
                            onClick = { type = t },
                            label = { Text(t.name) },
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
