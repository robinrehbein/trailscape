package de.trailscape.app.ui.rides

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.trailscape.app.R
import de.trailscape.app.i18n.LocalAppLanguage
import de.trailscape.app.ui.components.AtlasCard
import de.trailscape.app.ui.components.Eyebrow
import de.trailscape.app.ui.theme.CardPadding
import de.trailscape.app.ui.theme.LocalSignalColors
import de.trailscape.core.PowerCurve
import de.trailscape.app.ui.theme.CardPadding
import de.trailscape.app.ui.theme.LocalSignalColors
import de.trailscape.core.PowerCurvePoint
import de.trailscape.core.ZoneBucket
import de.trailscape.core.i18n.AppLanguage

/**
 * # Strava-Auswertung: Zeit in Zonen (Leistung Z1–Z7 & Puls Z1–Z5) und Leistungskurve (MMP)
 *
 * Wird in `RideDetailScreen` angezeigt, sobald die Tour Leistungs- oder
 * Herzfrequenzdaten enthaelt.
 */
@Composable
internal fun RideZonesAndPowerCard(
    powerZones: List<ZoneBucket>,
    hrZones: List<ZoneBucket>,
    powerCurve: List<PowerCurvePoint>,
    newPrDurations: Set<Int>,
    modifier: Modifier = Modifier,
) {
    if (powerZones.isEmpty() && hrZones.isEmpty() && powerCurve.isEmpty()) return
    val german = LocalAppLanguage.current == AppLanguage.DE

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (powerZones.isNotEmpty()) {
            AtlasCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(CardPadding),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Eyebrow(stringResource(R.string.rides_zones_power_title))
                    ZoneBarsList(zones = powerZones, german = german)
                }
            }
        }
        if (hrZones.isNotEmpty()) {
            AtlasCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(CardPadding),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Eyebrow(stringResource(R.string.rides_zones_hr_title))
                    ZoneBarsList(zones = hrZones, german = german)
                }
            }
        }
        if (powerCurve.size >= 2) {
            AtlasCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(CardPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Eyebrow(stringResource(R.string.rides_power_curve_title))
                    PowerCurveChart(points = powerCurve)
                    // Kompakte Bestwert-Zeile (5s · 1m · 5m · 20m)
                    val highlights = powerCurve.filter { it.durationS in setOf(5, 60, 300, 1200) }
                    if (highlights.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            for (pt in highlights) {
                                val isPr = pt.durationS in newPrDurations
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = PowerCurve.durationLabel(pt.durationS) + if (isPr) " ★" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isPr) LocalSignalColors.current.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = "${pt.watts} W",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    )
                                    pt.wattsPerKg?.let { wkg ->
                                        Text(
                                            text = "${"%.2f".format(wkg)} W/kg",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoneBarsList(zones: List<ZoneBucket>, german: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (z in zones) {
            val min = z.seconds / 60
            val sec = z.seconds % 60
            val timeStr = "%d:%02d".format(min, sec)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = z.label(german),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.width(104.dp),
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(12.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    val fill = z.fraction.toFloat().coerceIn(0f, 1f)
                    if (fill > 0.005f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fill)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(z.colorHex)),
                        )
                    }
                }
                Text(
                    text = "$timeStr · ${z.percent}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(74.dp),
                )
            }
        }
    }
}

@Composable
internal fun PowerCurveChart(
    points: List<PowerCurvePoint>,
    comparisonPoints: List<PowerCurvePoint>? = null,
    modifier: Modifier = Modifier,
) {
    if (points.size < 2) return
    val maxW = maxOf(
        points.maxOf { it.watts },
        comparisonPoints?.maxOfOrNull { it.watts } ?: 0,
    ).coerceAtLeast(100).toFloat()
    val primaryColor = MaterialTheme.colorScheme.primary
    val compareColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(110.dp),
    ) {
        val padPx = 6.dp.toPx()
        val usableHeight = (size.height - padPx * 2f).coerceAtLeast(1f)
        fun drawSeries(series: List<PowerCurvePoint>, color: Color, strokeWidthPx: Float) {
            if (series.size < 2) return
            val path = Path()
            series.forEachIndexed { idx, pt ->
                val x = (idx.toFloat() / (series.size - 1)) * size.width
                val y = size.height - (pt.watts / maxW) * usableHeight - padPx
                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color = color, style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round))
        }

        comparisonPoints?.let { drawSeries(it, compareColor, 1.5.dp.toPx()) }
        drawSeries(points, primaryColor, 2.5.dp.toPx())
        val dotRadius = 2.5.dp.toPx()
        points.forEachIndexed { idx, pt ->
            val x = (idx.toFloat() / (points.size - 1)) * size.width
            val y = size.height - (pt.watts / maxW) * usableHeight - padPx
            drawCircle(color = primaryColor, radius = dotRadius, center = Offset(x, y))
        }
    }
}
