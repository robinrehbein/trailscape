package de.trailscape.wear.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import de.trailscape.core.formatDuration
import de.trailscape.core.i18n.AppLanguage
import de.trailscape.core.i18n.formatDecimal
import de.trailscape.core.i18n.formatDistanceKm
import de.trailscape.wear.R
import de.trailscape.wear.comm.WearRideSync
import de.trailscape.wear.record.WatchRideSummary
import de.trailscape.wear.record.WearRideStore
import de.trailscape.wear.ui.theme.AccentGreen
import de.trailscape.wear.ui.theme.MutedText
import de.trailscape.wear.ui.theme.OnAccentGreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Eigenstaendige Touren-Historie direkt auf der Uhr — zeigt alle lokal
 * aufgezeichneten Standalone-Fahrten samt Sync-Status zum Handy und oeffnet
 * bei Tipp eine kompakte Detailansicht mit Kennzahlen und Loeschfunktion.
 */
@Composable
internal fun WearHistoryScreen(
    telefonVerbunden: Boolean,
    sprache: AppLanguage,
    onZurueck: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(context) { WearRideStore.instance(context) }
    val touren by store.summaries.collectAsStateWithLifecycle()
    var ausgewaehlteId by rememberSaveable { mutableStateOf<String?>(null) }
    var syncing by remember { mutableStateOf(false) }

    val ausgewaehlt = remember(touren, ausgewaehlteId) {
        ausgewaehlteId?.let { id -> touren.firstOrNull { it.id == id } }
    }

    BackHandler {
        if (ausgewaehlteId != null) {
            ausgewaehlteId = null
        } else {
            onZurueck()
        }
    }

    if (ausgewaehlt != null) {
        WearRideDetailScreen(
            tour = ausgewaehlt,
            telefonVerbunden = telefonVerbunden,
            sprache = sprache,
            onSync = {
                if (!syncing) {
                    syncing = true
                    scope.launch {
                        WearRideSync.synchronisiereAlle(context)
                        syncing = false
                    }
                }
            },
            onLoeschen = {
                val id = ausgewaehlt.id
                ausgewaehlteId = null
                scope.launch(Dispatchers.IO) { store.deleteRide(id) }
            },
            onZurueck = { ausgewaehlteId = null },
        )
        return
    }

    val ungesynct = touren.count { !it.synced }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentPadding = PaddingValues(top = 34.dp, bottom = 44.dp, start = 20.dp, end = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item(key = "header") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MutedText.copy(alpha = 0.18f))
                        .clickable(role = Role.Button, onClick = onZurueck),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.wear_back_to_start_cd),
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = stringResource(R.string.wear_history_title),
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (ungesynct > 0 && telefonVerbunden) {
            item(key = "sync_now") {
                Row(
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(AccentGreen)
                        .clickable(enabled = !syncing, role = Role.Button) {
                            syncing = true
                            scope.launch {
                                WearRideSync.synchronisiereAlle(context)
                                syncing = false
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Sync,
                        contentDescription = null,
                        tint = OnAccentGreen,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (syncing) {
                            stringResource(R.string.wear_history_syncing)
                        } else {
                            stringResource(R.string.wear_history_sync_action, ungesynct)
                        },
                        color = OnAccentGreen,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        if (touren.isEmpty()) {
            item(key = "empty") {
                Text(
                    text = stringResource(R.string.wear_history_empty),
                    color = MutedText,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                )
            }
        } else {
            items(items = touren, key = { it.id }) { tour ->
                WearRideListCard(
                    tour = tour,
                    sprache = sprache,
                    onClick = { ausgewaehlteId = tour.id },
                )
            }
        }
    }
}

@Composable
private fun WearRideListCard(
    tour: WatchRideSummary,
    sprache: AppLanguage,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF1A1F24))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = tour.name,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = if (tour.synced) Icons.Filled.CheckCircle else Icons.Filled.CloudUpload,
                contentDescription = stringResource(
                    if (tour.synced) R.string.wear_history_synced else R.string.wear_history_pending_sync,
                ),
                tint = if (tour.synced) AccentGreen else Color(0xFFFBBF24),
                modifier = Modifier.size(14.dp),
            )
        }
        val kennzahlen = buildString {
            append(stringResource(R.string.wear_value_km, formatDistanceKm(tour.distanceKm, sprache)))
            append(" · ")
            append(formatDuration(tour.durationS))
            if (tour.ascentM > 0) {
                append(" · ")
                append(stringResource(R.string.wear_ascent_value, tour.ascentM))
            }
        }
        Text(
            text = kennzahlen,
            color = MutedText,
            fontSize = 11.sp,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun WearRideDetailScreen(
    tour: WatchRideSummary,
    telefonVerbunden: Boolean,
    sprache: AppLanguage,
    onSync: () -> Unit,
    onLoeschen: () -> Unit,
    onZurueck: () -> Unit,
) {
    var loeschenBestaetigen by remember { mutableStateOf(false) }
    LaunchedEffect(loeschenBestaetigen) {
        if (loeschenBestaetigen) {
            delay(3_000L)
            loeschenBestaetigen = false
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentPadding = PaddingValues(top = 26.dp, bottom = 26.dp, start = 26.dp, end = 26.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item {
            Text(
                text = tour.name,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp),
            )
        }

        item {
            Text(
                text = stringResource(R.string.wear_value_km, formatDistanceKm(tour.distanceKm, sprache)),
                color = AccentGreen,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }

        item {
            DetailZeile(
                label = stringResource(R.string.wear_history_duration),
                wert = formatDuration(tour.durationS),
            )
            DetailZeile(
                label = stringResource(R.string.wear_history_speed),
                wert = stringResource(R.string.wear_value_kmh, formatDecimal(tour.avgSpeedKmh, 1, sprache)),
            )
            if (tour.ascentM > 0) {
                DetailZeile(
                    label = stringResource(R.string.wear_history_ascent),
                    wert = stringResource(R.string.wear_ascent_value, tour.ascentM),
                )
            }
            if (tour.avgHrBpm != null) {
                val hrText = if (tour.maxHrBpm != null) {
                    stringResource(R.string.wear_history_hr_avg_max, tour.avgHrBpm, tour.maxHrBpm)
                } else {
                    "${tour.avgHrBpm} ${stringResource(R.string.wear_hr_unit_bpm)}"
                }
                DetailZeile(
                    label = stringResource(R.string.wear_history_hr),
                    wert = hrText,
                )
            }
        }

        item {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(
                    if (tour.synced) R.string.wear_history_synced else R.string.wear_history_pending_sync,
                ),
                color = if (tour.synced) AccentGreen else Color(0xFFFBBF24),
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
            )
        }

        if (!tour.synced && telefonVerbunden) {
            item {
                Row(
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(AccentGreen)
                        .clickable(role = Role.Button, onClick = onSync)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Sync,
                        contentDescription = null,
                        tint = OnAccentGreen,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = stringResource(R.string.wear_history_sync_single),
                        color = OnAccentGreen,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MutedText.copy(alpha = 0.18f))
                        .clickable(role = Role.Button, onClick = onZurueck),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.wear_back_cd),
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }

                if (loeschenBestaetigen) {
                    Row(
                        modifier = Modifier
                            .height(48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xFFB91C1C))
                            .clickable(role = Role.Button, onClick = onLoeschen)
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.wear_history_delete_confirm),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(MutedText.copy(alpha = 0.18f))
                            .clickable(role = Role.Button) { loeschenBestaetigen = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = stringResource(R.string.wear_history_delete_cd),
                            tint = MutedText,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailZeile(label: String, wert: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = MutedText,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = wert,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
    }
}
