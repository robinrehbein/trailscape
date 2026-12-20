package de.trailscape.app.ui.training

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.trailscape.app.R
import de.trailscape.app.ui.components.AtlasCard
import de.trailscape.app.ui.components.Eyebrow
import de.trailscape.app.ui.theme.CardPadding
import de.trailscape.core.RideInfo
import de.trailscape.core.YearlyRecap
import de.trailscape.core.formatDuration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * # Trainingskalender (Monatsansicht — Vorbild Strava Training Log)
 *
 * Zeigt jeden Tag des Monats mit farbigen Punkten fuer gefahrene Touren
 * (Outdoor = primaer, Indoor = blau) sowie der Monatssumme.
 */
@Composable
internal fun TrainingCalendarCard(
    rides: List<RideInfo>,
    modifier: Modifier = Modifier,
) {
    val today = remember { LocalDate.now() }
    var monthOffset by rememberSaveable { mutableIntStateOf(0) }
    val month = remember(today, monthOffset) { YearMonth.from(today).plusMonths(monthOffset.toLong()) }
    val zone = ZoneId.systemDefault()
    val isGerman = de.trailscape.app.i18n.LocalAppLanguage.current == de.trailscape.core.i18n.AppLanguage.DE
    val locale = if (isGerman) java.util.Locale.GERMAN else java.util.Locale.ENGLISH

    val ridesByDay = remember(rides, month) {
        rides.filter { !it.planned }
            .groupBy { Instant.ofEpochMilli(it.createdAt).atZone(zone).toLocalDate() }
            .filterKeys { YearMonth.from(it) == month }
    }
    val monthKm = ridesByDay.values.flatten().sumOf { it.stats.distanceKm }
    val monthCount = ridesByDay.values.sumOf { it.size }

    AtlasCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Eyebrow(
                    text = stringResource(R.string.training_calendar_title),
                    modifier = Modifier.weight(1f),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { monthOffset-- }) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = if (isGerman) "Vorheriger Monat" else "Previous month",
                        )
                    }
                    Text(
                        text = "${month.monthValue.toString().padStart(2, '0')}/${month.year}",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    )
                    IconButton(onClick = { monthOffset++ }) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = if (isGerman) "Nächster Monat" else "Next month",
                        )
                    }
                }
            }

            // Wochentage Mo–So (lokalisiert nach App-Sprache)
            val weekdays = remember(locale) {
                java.time.DayOfWeek.entries.map {
                    it.getDisplayName(java.time.format.TextStyle.NARROW, locale)
                }
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                for (w in weekdays) {
                    Text(
                        text = w,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            val firstDay = month.atDay(1)
            val leadingBlanks = (firstDay.dayOfWeek.value - 1).coerceIn(0, 6)
            val totalCells = leadingBlanks + month.lengthOfMonth()
            val rows = (totalCells + 6) / 7

            for (r in 0 until rows) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    for (c in 0 until 7) {
                        val dayNum = r * 7 + c - leadingBlanks + 1
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (dayNum in 1..month.lengthOfMonth()) {
                                val date = month.atDay(dayNum)
                                val dayRides = ridesByDay[date].orEmpty()
                                val hasIndoor = dayRides.any { it.indoor }
                                val hasOutdoor = dayRides.any { !it.indoor }
                                val bg = when {
                                    hasOutdoor -> MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                    hasIndoor -> de.trailscape.app.ui.theme.LocalSignalColors.current.accentBlue.copy(alpha = 0.22f)
                                    date == today -> MaterialTheme.colorScheme.surfaceVariant
                                    else -> Color.Transparent
                                }
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(bg),
                                ) {
                                    Text(
                                        text = dayNum.toString(),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = if (dayRides.isNotEmpty() || date == today) FontWeight.Bold else FontWeight.Normal,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Text(
                text = stringResource(R.string.training_calendar_summary, monthCount, monthKm.roundToInt()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * # Jahresrueckblick („Year in Sport“)
 */
@Composable
internal fun YearlyRecapCard(
    rides: List<RideInfo>,
    year: Int = LocalDate.now().year,
    modifier: Modifier = Modifier,
) {
    val recap = remember(rides, year) { YearlyRecap.compute(rides, year) }
    if (recap.totalRides == 0) return

    AtlasCard(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(CardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Eyebrow(stringResource(R.string.training_recap_title, year))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                RecapStat(value = "${recap.totalKm.roundToInt()} km", label = stringResource(R.string.training_recap_distance))
                RecapStat(value = "${recap.totalAscentM.roundToInt()} m", label = stringResource(R.string.training_recap_ascent))
                RecapStat(value = formatDuration(recap.totalMovingS), label = stringResource(R.string.training_recap_time))
                RecapStat(value = "${recap.totalRides}", label = stringResource(R.string.training_recap_rides))
            }

            // 12-Monats-Balken
            val maxM = (recap.monthlyKm.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                for (km in recap.monthlyKm) {
                    val frac = (km / maxM).toFloat().coerceIn(0.06f, 1f)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp * frac)
                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                            .background(
                                if (km > 0.0) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant,
                            ),
                    )
                }
            }
            Text(
                text = stringResource(
                    R.string.training_recap_split,
                    recap.outdoorRides,
                    recap.indoorRides,
                    recap.activeDays,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RecapStat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
