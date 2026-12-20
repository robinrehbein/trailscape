package de.trailscape.app.ui.training

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.trailscape.app.R
import de.trailscape.app.i18n.LocalAppFormats
import de.trailscape.app.ui.components.AtlasCard
import de.trailscape.app.ui.theme.CardPadding
import de.trailscape.app.ui.theme.LocalSignalColors
import de.trailscape.app.ui.theme.tabular
import de.trailscape.core.PowerCurve
import de.trailscape.core.PowerCurvePoint
import de.trailscape.core.PowerCurveSummary
import de.trailscape.core.RiderPhenotype

private val HIGHLIGHT_DURATIONS_S = listOf(5, 60, 300, 1200)

/**
 * Atlas card displaying the 90-day peak power curve across key durations
 * (`5s`, `15s`, `1min`, `5min`, `20min`, `60min`), key duration pills for
 * `5 s`, `1 min`, `5 min`, `20 min` with W & W/kg, rider phenotype pill,
 * and an empty state when no power data has been recorded yet.
 */
@Composable
fun PowerCurveCard(
    summary: PowerCurveSummary,
    modifier: Modifier = Modifier,
) {
    val theme = MaterialTheme.colorScheme
    val formats = LocalAppFormats.current

    AtlasCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.training_power_curve_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                summary.phenotype?.let { phenotype ->
                    MetricChip(
                        text = phenotypeLabel(phenotype),
                        color = phenotypeColor(phenotype),
                    )
                }
            }

            if (!summary.hasData) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.training_power_curve_empty_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = stringResource(R.string.training_power_curve_empty_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = theme.onSurfaceVariant,
                    )
                }
            } else {
                PowerCurveCanvas(
                    points = summary.points,
                    lineColor = theme.primary,
                    gridColor = theme.outlineVariant,
                    nodeFillColor = theme.surfaceContainerHighest,
                )

                HorizontalDivider(color = theme.outlineVariant)

                val pointByDur = summary.points.associateBy { it.durationS }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (pair in HIGHLIGHT_DURATIONS_S.chunked(2)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (durS in pair) {
                                val pt = pointByDur[durS]
                                PowerDurationPill(
                                    durationLabel = durationDisplayLabel(durS),
                                    wattsText = pt?.let {
                                        stringResource(R.string.training_power_curve_watts, it.watts)
                                    } ?: stringResource(R.string.training_power_curve_no_value),
                                    wkgText = pt?.wattsPerKg?.let { wkg ->
                                        stringResource(
                                            R.string.training_power_curve_wkg,
                                            formats.decimal(wkg, 2),
                                        )
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = pluralStringResource(
                            R.plurals.training_power_curve_rides_count,
                            summary.rideCount,
                            summary.rideCount,
                            summary.windowDays,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = theme.onSurfaceVariant,
                    )
                    if (summary.hasEstimatedFallback) {
                        Text(
                            text = stringResource(R.string.training_power_curve_summary_note),
                            style = MaterialTheme.typography.labelSmall,
                            color = theme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PowerCurveCanvas(
    points: List<PowerCurvePoint>,
    lineColor: Color,
    gridColor: Color,
    nodeFillColor: Color,
) {
    val slots = PowerCurve.KEY_DURATIONS_S
    val byDur = points.associateBy { it.durationS }
    val maxWatts = (points.maxOfOrNull { it.watts } ?: 300).coerceAtLeast(100).toFloat()

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(108.dp),
        ) {
            val padTop = 10.dp.toPx()
            val padBottom = 8.dp.toPx()
            val padH = 12.dp.toPx()
            val plotW = (size.width - padH * 2).coerceAtLeast(1f)
            val plotH = (size.height - padTop - padBottom).coerceAtLeast(1f)

            // Subtle horizontal reference grid (25%, 50%, 75%, 100%).
            for (frac in listOf(0.25f, 0.5f, 0.75f, 1.0f)) {
                val y = padTop + plotH * (1f - frac)
                drawLine(
                    color = gridColor.copy(alpha = 0.65f),
                    start = Offset(padH, y),
                    end = Offset(size.width - padH, y),
                    strokeWidth = 1.dp.toPx(),
                )
            }

            val coords = slots.indices.mapNotNull { idx ->
                val dur = slots[idx]
                val pt = byDur[dur] ?: return@mapNotNull null
                val x = if (slots.size <= 1) padH + plotW / 2f else padH + (idx.toFloat() / (slots.size - 1)) * plotW
                val normY = (pt.watts.toFloat() / maxWatts).coerceIn(0f, 1f)
                val y = padTop + plotH * (1f - normY)
                Offset(x, y)
            }

            if (coords.size >= 2) {
                val fillPath = Path().apply {
                    moveTo(coords.first().x, padTop + plotH)
                    for (c in coords) {
                        lineTo(c.x, c.y)
                    }
                    lineTo(coords.last().x, padTop + plotH)
                    close()
                }
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(lineColor.copy(alpha = 0.22f), lineColor.copy(alpha = 0.0f)),
                        startY = padTop,
                        endY = padTop + plotH,
                    ),
                )

                val strokePath = Path().apply {
                    moveTo(coords.first().x, coords.first().y)
                    for (i in 1 until coords.size) {
                        lineTo(coords[i].x, coords[i].y)
                    }
                }
                drawPath(
                    path = strokePath,
                    color = lineColor,
                    style = Stroke(
                        width = 2.5.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }

            for (c in coords) {
                drawCircle(color = lineColor, radius = 4.5.dp.toPx(), center = c)
                drawCircle(color = nodeFillColor, radius = 2.dp.toPx(), center = c)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            for (durS in slots) {
                Text(
                    text = durationDisplayLabel(durS),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun PowerDurationPill(
    durationLabel: String,
    wattsText: String,
    wkgText: String?,
    modifier: Modifier = Modifier,
) {
    val theme = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.small,
        color = theme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, theme.outlineVariant),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = durationLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = theme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (wkgText != null) {
                    Text(
                        text = wkgText,
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = theme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                text = wattsText,
                style = MaterialTheme.typography.titleMedium.tabular(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun durationDisplayLabel(durationS: Int): String = stringResource(
    when (durationS) {
        5 -> R.string.training_power_curve_dur_5s
        15 -> R.string.training_power_curve_dur_15s
        60 -> R.string.training_power_curve_dur_1m
        300 -> R.string.training_power_curve_dur_5m
        1200 -> R.string.training_power_curve_dur_20m
        else -> R.string.training_power_curve_dur_60m
    },
)

@Composable
private fun phenotypeLabel(phenotype: RiderPhenotype): String = stringResource(
    when (phenotype) {
        RiderPhenotype.SPRINTER -> R.string.training_power_curve_phenotype_sprinter
        RiderPhenotype.PUNCHEUR -> R.string.training_power_curve_phenotype_puncheur
        RiderPhenotype.ALL_ROUNDER -> R.string.training_power_curve_phenotype_all_rounder
        RiderPhenotype.CLIMBER -> R.string.training_power_curve_phenotype_climber
        RiderPhenotype.ENDURANCE -> R.string.training_power_curve_phenotype_endurance
    },
)

@Composable
private fun phenotypeColor(phenotype: RiderPhenotype): Color {
    val signals = LocalSignalColors.current
    return when (phenotype) {
        RiderPhenotype.SPRINTER -> signals.warning
        RiderPhenotype.PUNCHEUR -> signals.caution
        RiderPhenotype.ALL_ROUNDER -> signals.accentBlue
        RiderPhenotype.CLIMBER -> signals.good
        RiderPhenotype.ENDURANCE -> signals.accentGreen
    }
}
