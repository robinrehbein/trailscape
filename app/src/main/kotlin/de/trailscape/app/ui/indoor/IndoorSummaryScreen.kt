package de.trailscape.app.ui.indoor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.trailscape.app.R
import de.trailscape.app.data.GameMetaStore
import de.trailscape.app.i18n.LocalAppFormats
import de.trailscape.app.indoor.IndoorGameAudio
import de.trailscape.app.ui.components.AtlasCard
import de.trailscape.app.ui.components.Eyebrow
import de.trailscape.app.ui.components.Fact
import de.trailscape.app.ui.components.NoticeBox
import de.trailscape.app.ui.components.OneUiDialog
import de.trailscape.app.ui.components.TagPill
import de.trailscape.app.ui.components.TrailscapePrimaryButton
import de.trailscape.app.ui.components.TrailscapeSecondaryButton
import de.trailscape.app.ui.theme.LocalSignalColors

/** Unter dieser Dauer wird eine Fahrt nicht gespeichert (docs/indoor.md 10.1). */
const val INDOOR_MIN_SAVE_SECONDS: Int = 60

/** Ab diesem Abstand (Sekunden) gilt die Fahrt gegen den Geist als „gleichauf". */
private const val GHOST_EVEN_SECONDS = 1.0

/**
 * # Auswertung
 *
 * Kennzahlen der Fahrt, Vergleich mit dem Geist, Speichern oder Verwerfen.
 * Fahrten unter 60 Sekunden ([IndoorSummaryUi.tooShort]) lassen sich nicht
 * speichern; ein Fehlschlag beim Speichern ([IndoorSummaryUi.saveFailed])
 * bleibt sichtbar, die Fahrt geht erst mit „Verwerfen" verloren.
 *
 * Nach dem Speichern fuehrt der Hauptknopf „Tour ansehen" ([onOpenTour]) ins
 * Tourdetail der neuen Tour (Seitenkarte, Befund 9: die Auswertung endete
 * frueher nur mit „Fertig" am Ausgangsort); „Fertig" bleibt daneben.
 */
@Composable
fun IndoorSummaryScreen(
    ui: IndoorSummaryUi,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onDone: () -> Unit,
    onOpenTour: (() -> Unit)? = null,
    onApplyFtp: ((Int) -> Unit)? = null,
    onProgressionChanged: ((de.trailscape.core.indoor.RiderProgression) -> Unit)? = null,
) {
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val saved = ui.savedRideId != null

    IndoorPage(
        title = stringResource(R.string.indoor_app_summary_title),
        onBack = null,
        bottomBar = {
            when {
                saved && onOpenTour != null -> {
                    TrailscapePrimaryButton(onClick = onOpenTour, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.indoor_app_summary_open_tour_action))
                    }
                    TrailscapeSecondaryButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.indoor_app_action_done))
                    }
                }
                saved || ui.tooShort || ui.recordMissing -> {
                    TrailscapePrimaryButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.indoor_app_action_done))
                    }
                }
                else -> {
                    TrailscapePrimaryButton(onClick = onSave, enabled = !ui.saving, modifier = Modifier.fillMaxWidth()) {
                        if (ui.saving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = LocalContentColor.current,
                            )
                            Text(
                                text = stringResource(R.string.indoor_app_summary_saving),
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        } else {
                            Text(stringResource(R.string.indoor_app_summary_save_action))
                        }
                    }
                    TrailscapeSecondaryButton(
                        onClick = { confirmDiscard = true },
                        enabled = !ui.saving,
                        destructive = true,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.indoor_app_summary_discard_action))
                    }
                }
            }
        },
    ) {
        if (ui.routeName.isNotBlank()) {
            Text(
                text = ui.routeName,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TagPill(text = stringResource(R.string.indoor_app_tag_indoor))
            TagPill(text = modeLabel(ui.mode))
            ui.startKm?.let { km ->
                TagPill(text = stringResource(R.string.indoor_app_summary_start_tag, LocalAppFormats.current.decimal(km, 1)))
            }
        }

        when {
            saved -> NoticeBox(
                icon = Icons.Filled.CheckCircle,
                color = LocalSignalColors.current.good,
                text = stringResource(R.string.indoor_app_summary_saved),
            )
            ui.recordMissing -> {
                NoticeBox(
                    icon = Icons.Filled.Warning,
                    color = LocalSignalColors.current.warning,
                    title = stringResource(R.string.indoor_app_summary_record_missing_title),
                    text = stringResource(R.string.indoor_app_summary_record_missing_body),
                )
                ui.recordProblem?.let { MutedText(problemText(it)) }
            }
            ui.tooShort -> NoticeBox(
                icon = Icons.Filled.Info,
                color = MaterialTheme.colorScheme.tertiary,
                text = stringResource(R.string.indoor_app_summary_too_short, INDOOR_MIN_SAVE_SECONDS),
            )
            ui.saveFailed -> NoticeBox(
                icon = Icons.Filled.Warning,
                color = LocalSignalColors.current.warning,
                title = stringResource(R.string.indoor_app_summary_save_failed_title),
                text = stringResource(R.string.indoor_app_summary_save_failed_body),
            )
        }

        val hasMetrics = hasRecordedMetrics(ui)
        when {
            hasMetrics -> SummaryFacts(ui)
            !ui.recordMissing -> EmptyRideSummaryCard()
        }
        ui.lootSummary?.let { loot ->
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val metaStore = remember(ctx) { GameMetaStore(ctx) }
            var questRevision by rememberSaveable { mutableStateOf(0) }
            val claimable = remember(questRevision, ui.distanceKm, ui.ascentM, ui.movingS) {
                val claimed = metaStore.claimedQuestIds()
                val now = java.time.LocalDate.now()
                val pseudoRide = de.trailscape.core.RideSummary(
                    id = ui.savedRideId ?: "indoor_summary_preview",
                    name = ui.routeName,
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                    pointCount = 2,
                    stats = de.trailscape.core.RideStats(
                        distanceKm = ui.distanceKm,
                        ascentM = ui.ascentM,
                        descentM = ui.ascentM,
                        durationS = ui.movingS,
                        movingTimeS = ui.movingS,
                    ),
                    indoor = true,
                )
                de.trailscape.core.GameQuestsAndShop.dailyQuestsFor(
                    date = now,
                    rides = listOf(pseudoRide),
                    claimedIds = claimed,
                ).filter { it.completed && !it.claimed }
            }
            de.trailscape.app.ui.components.PostRideLootCard(
                loot = loot,
                xpProgressBefore = ui.xpProgressBefore,
                xpProgressAfter = ui.xpProgressAfter,
                routeBadgeUnlockedName = ui.routeBadgeUnlockedName,
                crownsEarned = ui.crownsEarned,
                claimableQuests = claimable,
                onClaimQuest = { q ->
                    val nextProg = metaStore.claimQuest(q)
                    onProgressionChanged?.invoke(nextProg)
                    IndoorGameAudio.playXpChime()
                    questRevision++
                },
            )
        }
        if (ui.challengeOpponent != null) {
            // Gegen eine geteilte Herausforderung: „x s vor/hinter <Name>" (docs/herausforderung.md).
            ChallengeResultCard(opponent = ui.challengeOpponent, gapS = ui.ghostGapS)
        } else if (ui.ghostOutdoor) {
            // Mit der eigenen Aussenfahrt als Mitfahrer: der Vergleich mit ihr (IndoorOutdoorComparison.kt).
            OutdoorComparison(ui)
        } else {
            GhostComparison(ui)
        }
        // Geteilt wird nicht hier, sondern im Blatt „Teilen" der gespeicherten Tour
        // (docs/ux/umbau.md); „Tour ansehen" fuehrt dorthin.
        if (ui.canShareChallenge) {
            MutedText(
                stringResource(
                    if (ui.challengeOpponent != null) R.string.spiel3_result_share_hint_reply else R.string.spiel3_result_share_hint,
                ),
            )
        }
        IndoorTrailClimbs(ui.climbs)
        ui.ftpTestResult?.let { ftp ->
            var applied by rememberSaveable(ftp.estimatedFtpW) { mutableStateOf(false) }
            val windowMin = (ftp.windowSeconds / 60).coerceAtLeast(1)
            val factorPct = if (ftp.windowSeconds >= 1200) 95 else 75
            NoticeBox(
                icon = Icons.Filled.CheckCircle,
                color = LocalSignalColors.current.good,
                title = stringResource(R.string.indoor_app_ftp_result_title, ftp.estimatedFtpW),
                text = stringResource(
                    R.string.indoor_app_ftp_result_body,
                    windowMin,
                    ftp.peakWindowPowerW,
                    factorPct,
                    ftp.estimatedFtpW,
                ),
                action = when {
                    onApplyFtp != null && !applied -> {
                        {
                            TextButton(
                                onClick = {
                                    onApplyFtp(ftp.estimatedFtpW)
                                    applied = true
                                },
                            ) {
                                Text(stringResource(R.string.indoor_app_ftp_result_apply))
                            }
                        }
                    }
                    applied -> {
                        {
                            Text(
                                text = stringResource(R.string.indoor_app_ftp_result_applied),
                                style = MaterialTheme.typography.labelLarge,
                                color = LocalSignalColors.current.good,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                    else -> null
                },
            )
        }
    }

    if (confirmDiscard) {
        OneUiDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.indoor_app_summary_discard_confirm_title)) },
            text = { Text(stringResource(R.string.indoor_app_summary_discard_confirm_body)) },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) {
                    Text(stringResource(R.string.indoor_app_action_cancel))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDiscard = false
                        onDiscard()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(R.string.indoor_app_summary_discard_action))
                }
            },
        )
    }
}

private fun hasRecordedMetrics(ui: IndoorSummaryUi): Boolean =
    ui.movingS > 0 ||
        (ui.distanceKm.isFinite() && ui.distanceKm > 0.001) ||
        (ui.ascentM.isFinite() && ui.ascentM >= 0.5) ||
        ui.avgPowerW != null ||
        ui.normalizedPowerW != null ||
        ui.avgCadenceRpm != null ||
        ui.avgHrBpm != null ||
        ui.workKj > 0

@Composable
private fun EmptyRideSummaryCard() {
    AtlasCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(IndoorCardPadding),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.indoor_app_summary_empty_title),
                style = MaterialTheme.typography.titleMedium,
            )
            MutedText(stringResource(R.string.indoor_app_summary_empty_body))
        }
    }
}

/** Kennzahlen in zwei Spalten; fehlende Sensorwerte erscheinen als „–". */
@Composable
private fun SummaryFacts(ui: IndoorSummaryUi) {
    val formats = LocalAppFormats.current
    val none = INDOOR_NO_VALUE
    val noValueCd = stringResource(R.string.indoor_app_summary_no_value_cd)
    val safeDistanceKm = ui.distanceKm.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
    val safeAscentM = ui.ascentM.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
    val safeSpeedKmh = ui.avgSpeedKmh.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
    val facts = buildList {
        add(stringResource(R.string.indoor_app_summary_time) to formatIndoorClock(ui.movingS))
        add(
            stringResource(R.string.indoor_app_summary_distance) to
                stringResource(R.string.indoor_app_value_km, formats.km(safeDistanceKm)),
        )
        add(
            stringResource(R.string.indoor_app_summary_ascent) to
                stringResource(R.string.indoor_app_value_elevation, formats.indoorAscent(safeAscentM)),
        )
        add(
            stringResource(R.string.indoor_app_summary_speed) to
                stringResource(R.string.indoor_app_value_kmh, formats.decimal(safeSpeedKmh, 1)),
        )
        add(
            stringResource(R.string.indoor_app_summary_power) to
                (ui.avgPowerW?.let { stringResource(R.string.indoor_app_value_watts, it) } ?: none),
        )
        add(
            stringResource(R.string.indoor_app_summary_np) to
                (ui.normalizedPowerW?.let { stringResource(R.string.indoor_app_value_watts, it) } ?: none),
        )
        add(
            stringResource(R.string.indoor_app_summary_cadence) to
                (ui.avgCadenceRpm?.let { stringResource(R.string.indoor_app_value_rpm, it) } ?: none),
        )
        add(
            stringResource(R.string.indoor_app_summary_heart_rate) to
                (ui.avgHrBpm?.let { stringResource(R.string.indoor_app_value_bpm, it) } ?: none),
        )
        add(stringResource(R.string.indoor_app_summary_work) to stringResource(R.string.indoor_app_value_kj, ui.workKj.coerceAtLeast(0)))
        if (ui.laps > 1) {
            add(stringResource(R.string.indoor_app_summary_laps) to ui.laps.toString())
        }
    }
    AtlasCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(IndoorCardPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            facts.chunked(2).forEach { pair ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { (label, value) ->
                        val desc = if (value == none) "$label: $noValueCd" else null
                        Fact(
                            label = label,
                            value = value,
                            modifier = Modifier
                                .weight(1f)
                                .semantics(mergeDescendants = true) {
                                    if (desc != null) contentDescription = desc
                                },
                        )
                    }
                    if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/** „Der Geist war am Ende 0:12 vor dir." */
@Composable
private fun GhostComparison(ui: IndoorSummaryUi) {
    val gap = ui.ghostGapS ?: return
    val name = ui.ghostLabel ?: stringResource(R.string.indoor_app_hud_ghost_default)
    Eyebrow(stringResource(R.string.indoor_app_summary_ghost_eyebrow))
    AtlasCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(IndoorCardPadding), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text = name, style = MaterialTheme.typography.titleSmall)
            val time = formatIndoorGapSeconds(gap)
            Text(
                text = when {
                    kotlin.math.abs(gap) < GHOST_EVEN_SECONDS -> stringResource(R.string.indoor_app_summary_ghost_even)
                    gap > 0.0 -> stringResource(R.string.indoor_app_summary_ghost_ahead, time)
                    else -> stringResource(R.string.indoor_app_summary_ghost_behind, time)
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
