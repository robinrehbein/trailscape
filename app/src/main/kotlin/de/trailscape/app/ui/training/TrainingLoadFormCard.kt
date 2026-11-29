package de.trailscape.app.ui.training

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.trailscape.app.R
import de.trailscape.app.i18n.LocalAppFormats
import de.trailscape.app.ui.components.AtlasCard
import de.trailscape.app.ui.components.Fact
import de.trailscape.app.ui.components.TrailscapeSecondaryButton
import de.trailscape.app.ui.theme.CardPadding
import de.trailscape.app.ui.theme.LocalSignalColors
import de.trailscape.app.ui.theme.tabular
import kotlin.math.roundToInt

/**
 * Atlas card showing combined Indoor + Outdoor training load (7d acute, 28d chronic
 * weekly baseline, ratio/form badge), the 28-day Indoor vs Outdoor distance & time split,
 * and an optional [EftpEstimateRow] when recent power rides yield an eFTP estimate.
 */
@Composable
fun TrainingLoadFormCard(
    summary: TrainingLoadSummary,
    eftpEstimate: EftpEstimate? = null,
    onApplyEftp: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val theme = MaterialTheme.colorScheme
    val formats = LocalAppFormats.current
    val signals = LocalSignalColors.current
    val stateColor = formStateColor(summary.formState)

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
                    text = stringResource(R.string.training_load_form_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                MetricChip(
                    text = formStateLabel(summary.formState),
                    color = stateColor,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Fact(
                    label = stringResource(R.string.training_load_form_acute_label),
                    value = summary.acuteLoad7d.roundToInt().toString(),
                    modifier = Modifier.weight(1f),
                )
                Fact(
                    label = stringResource(R.string.training_load_form_chronic_label),
                    value = summary.chronicWeeklyLoad28d.roundToInt().toString(),
                    modifier = Modifier.weight(1f),
                )
                Fact(
                    label = stringResource(R.string.training_load_form_ratio_label),
                    value = summary.loadRatio?.let { formats.decimal(it, 2) } ?: "–",
                    valueColor = stateColor,
                    modifier = Modifier.weight(1f),
                )
            }

            Text(
                text = formStateHint(summary.formState),
                style = MaterialTheme.typography.bodySmall,
                color = theme.onSurfaceVariant,
            )

            HorizontalDivider(color = theme.outlineVariant)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.training_load_form_split_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = theme.onSurfaceVariant,
                )
                if (summary.totalRides28d == 0) {
                    Text(
                        text = stringResource(R.string.training_load_form_split_none),
                        style = MaterialTheme.typography.bodySmall,
                        color = theme.onSurfaceVariant,
                    )
                } else {
                    IndoorOutdoorSplitBar(
                        indoorShare = summary.indoorShare28d.toFloat(),
                        outdoorColor = theme.primary,
                        indoorColor = signals.accentBlue,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SplitMetricColumn(
                            dotColor = theme.primary,
                            label = stringResource(R.string.training_load_form_split_outdoor),
                            value = stringResource(
                                R.string.training_load_form_split_value,
                                formats.km(summary.outdoorKm28d),
                                formatMinutesShort(summary.outdoorMinutes28d),
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        SplitMetricColumn(
                            dotColor = signals.accentBlue,
                            label = stringResource(R.string.training_load_form_split_indoor),
                            value = stringResource(
                                R.string.training_load_form_split_value,
                                formats.km(summary.indoorKm28d),
                                formatMinutesShort(summary.indoorMinutes28d),
                            ),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            if (eftpEstimate != null) {
                HorizontalDivider(color = theme.outlineVariant)
                EftpEstimateRow(
                    estimate = eftpEstimate,
                    onApplyEftp = onApplyEftp,
                )
            }
        }
    }
}

/**
 * Displays the automatically estimated eFTP with ride count, source date, delta from
 * configured FTP, and an explicit 1-tap apply button when [EftpEstimate.shouldOfferApply] holds.
 */
@Composable
fun EftpEstimateRow(
    estimate: EftpEstimate,
    onApplyEftp: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val theme = MaterialTheme.colorScheme
    val formats = LocalAppFormats.current
    val signals = LocalSignalColors.current
    val delta = estimate.deltaFromCurrentFtp

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(R.string.training_eftp_title),
            style = MaterialTheme.typography.labelMedium,
            color = theme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.training_eftp_watts, estimate.watts),
                style = MaterialTheme.typography.titleLarge.tabular(),
            )
            if (delta != null && delta != 0) {
                val deltaText = if (delta > 0) {
                    stringResource(R.string.training_eftp_delta_plus, delta)
                } else {
                    stringResource(R.string.training_eftp_delta_minus, -delta)
                }
                val deltaColor = if (delta > 0) signals.good else signals.caution
                Text(
                    text = deltaText,
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    color = deltaColor,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.small)
                        .background(deltaColor.copy(alpha = 0.15f))
                        .heightIn(min = 24.dp)
                        .wrapContentHeight(Alignment.CenterVertically)
                        .padding(horizontal = 10.dp),
                )
            }
        }
        Text(
            text = pluralStringResource(
                R.plurals.training_eftp_source_count,
                estimate.basedOnRides,
                estimate.basedOnRides,
                formats.dateShort(estimate.sourceDateMs),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = theme.onSurfaceVariant,
        )
        if (estimate.shouldOfferApply && onApplyEftp != null) {
            Spacer(modifier = Modifier.height(2.dp))
            TrailscapeSecondaryButton(onClick = { onApplyEftp(estimate.watts) }) {
                Text(stringResource(R.string.training_eftp_apply_action))
            }
        } else if (delta != null) {
            Text(
                text = stringResource(R.string.training_eftp_in_sync),
                style = MaterialTheme.typography.bodySmall,
                color = signals.good,
            )
        }
    }
}

@Composable
private fun IndoorOutdoorSplitBar(
    indoorShare: Float,
    outdoorColor: Color,
    indoorColor: Color,
) {
    val clampedIndoor = indoorShare.coerceIn(0f, 1f)
    val clampedOutdoor = (1f - clampedIndoor).coerceIn(0f, 1f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        when {
            clampedOutdoor >= 0.999f -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(outdoorColor),
                )
            }
            clampedIndoor >= 0.999f -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(indoorColor),
                )
            }
            else -> {
                val outWeight = clampedOutdoor.coerceIn(0.05f, 0.95f)
                val inWeight = (1f - outWeight).coerceAtLeast(0.05f)
                Box(
                    modifier = Modifier
                        .weight(outWeight)
                        .fillMaxHeight()
                        .background(outdoorColor),
                )
                Box(
                    modifier = Modifier
                        .weight(inWeight)
                        .fillMaxHeight()
                        .background(indoorColor),
                )
            }
        }
    }
}

@Composable
private fun SplitMetricColumn(
    dotColor: Color,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.tabular(),
        )
    }
}

@Composable
private fun formatMinutesShort(minutes: Int): String {
    val safe = minutes.coerceAtLeast(0)
    return if (safe >= 60) {
        stringResource(
            R.string.training_load_form_duration_hm,
            safe / 60,
            (safe % 60).toString().padStart(2, '0'),
        )
    } else {
        stringResource(R.string.common_value_minutes, safe)
    }
}

@Composable
private fun formStateColor(state: TrainingFormState): Color {
    val signals = LocalSignalColors.current
    return when (state) {
        TrainingFormState.FRESH -> signals.good
        TrainingFormState.PRODUCTIVE -> signals.accentBlue
        TrainingFormState.HIGH_LOAD -> signals.warning
        TrainingFormState.BUILDING -> Color.Unspecified
    }
}

@Composable
private fun formStateLabel(state: TrainingFormState): String = stringResource(
    when (state) {
        TrainingFormState.FRESH -> R.string.training_load_form_state_fresh
        TrainingFormState.PRODUCTIVE -> R.string.training_load_form_state_productive
        TrainingFormState.HIGH_LOAD -> R.string.training_load_form_state_high
        TrainingFormState.BUILDING -> R.string.training_load_form_state_building
    },
)

@Composable
private fun formStateHint(state: TrainingFormState): String = stringResource(
    when (state) {
        TrainingFormState.FRESH -> R.string.training_load_form_state_fresh_hint
        TrainingFormState.PRODUCTIVE -> R.string.training_load_form_state_productive_hint
        TrainingFormState.HIGH_LOAD -> R.string.training_load_form_state_high_hint
        TrainingFormState.BUILDING -> R.string.training_load_form_state_building_hint
    },
)
