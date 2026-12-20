package de.trailscape.app.ui.rides

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.trailscape.app.R
import de.trailscape.app.data.RideMeta
import de.trailscape.app.ui.components.AtlasCard
import de.trailscape.app.ui.components.Eyebrow
import de.trailscape.app.ui.theme.CardPadding
import de.trailscape.core.BikeGear
import kotlin.math.roundToInt

/**
 * # Gefuehlte Anstrengung (RPE 1–10), Rad-Zuordnung & Tour-Notizen (Vorbild Strava / JOIN)
 */
@Composable
internal fun RideNotesAndRpeCard(
    meta: RideMeta,
    bikes: List<BikeGear>,
    onMetaChange: (RideMeta) -> Unit,
    modifier: Modifier = Modifier,
) {
    var notesDraft by remember(meta.notes) { mutableStateOf(meta.notes) }
    val rpeValue = meta.rpe

    AtlasCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Eyebrow(stringResource(R.string.rides_meta_title))

            // RPE-Regler (1..10)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (rpeValue != null) {
                        stringResource(R.string.rides_meta_rpe_value, rpeValue)
                    } else {
                        stringResource(R.string.rides_meta_rpe_unset)
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                )
                Slider(
                    value = (rpeValue ?: 5).toFloat(),
                    onValueChange = { v -> onMetaChange(meta.copy(rpe = v.roundToInt().coerceIn(1, 10))) },
                    valueRange = 1f..10f,
                    steps = 8,
                )
            }

            // Rad-Auswahl (falls Raeder angelegt sind)
            if (bikes.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.rides_meta_bike_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (b in bikes) {
                            FilterChip(
                                selected = meta.bikeId == b.id,
                                onClick = { onMetaChange(meta.copy(bikeId = if (meta.bikeId == b.id) null else b.id)) },
                                label = { Text(b.name) },
                            )
                        }
                    }
                }
            }

            // Notizen
            OutlinedTextField(
                value = notesDraft,
                onValueChange = { text ->
                    notesDraft = text
                    onMetaChange(meta.copy(notes = text))
                },
                label = { Text(stringResource(R.string.rides_meta_notes_label)) },
                placeholder = { Text(stringResource(R.string.rides_meta_notes_placeholder)) },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
