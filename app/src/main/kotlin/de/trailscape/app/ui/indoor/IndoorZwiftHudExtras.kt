package de.trailscape.app.ui.indoor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.trailscape.app.R
import de.trailscape.app.i18n.LocalAppFormats
import de.trailscape.app.i18n.LocalAppLanguage
import de.trailscape.app.indoor.IndoorActiveSegment
import de.trailscape.app.indoor.draftingDisplaySavingsW
import de.trailscape.app.ui.theme.LocalCockpitColors
import de.trailscape.app.ui.theme.tabular
import de.trailscape.core.i18n.AppLanguage
import de.trailscape.core.indoor.ActiveMiniChallenge
import de.trailscape.core.indoor.AmbientChaseTarget
import de.trailscape.core.indoor.ErgState
import de.trailscape.core.indoor.ErgWorkout
import de.trailscape.core.indoor.NearbyRiderInfo
import de.trailscape.core.indoor.PacerTier
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * # Zwift-Extras fuer das Indoor-Fahr-HUD
 *
 *  * [DraftingHudBadge] — leuchtende Windschatten-Anzeige („Windschatten · −24 W“)
 *  * [SegmentProgressPill] — kompaktes Anstieg-/Sprint-Fortschrittsbanner oben mittig
 *  * [NearbyRidersHudPanel] — Fahrerliste rechts mit W/kg und Abstand
 *  * [IndoorRouteMinimap] — kompakte 2D-Streckenkarte mit Fahrer-, Geist- und Pacer-Punkt
 *  * [ErgWorkoutHudBar] — farbiges Intervall-Balkenprofil mit Spielkopf & Ueberspringen-Knopf
 *  * [PacerSelectorRow] — Auswahl der Tempomacher-Gruppe (1,5..4,0 W/kg)
 */

@Composable
internal fun DraftingHudBadge(
    savingsW: Int,
    modifier: Modifier = Modifier,
) {
    val shownW = draftingDisplaySavingsW(savingsW) ?: return
    val cockpit = LocalCockpitColors.current
    Surface(
        color = cockpit.hudBar.copy(alpha = 0.90f),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, Color(0xFF0EA5E9).copy(alpha = 0.72f)),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Air,
                contentDescription = null,
                tint = Color(0xFF38BDF8),
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = stringResource(R.string.indoor_app_draft_watts_pill, shownW),
                style = hudStyle(MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), cockpit.ink).tabular(),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
internal fun SegmentProgressPill(
    segment: IndoorActiveSegment,
    modifier: Modifier = Modifier,
    targetSec: Int? = null,
    deltaSec: Int? = null,
    isFinalKick: Boolean = false,
) {
    val cockpit = LocalCockpitColors.current
    val formats = LocalAppFormats.current
    val accent = when {
        isFinalKick -> Color(0xFFEF4444)
        segment.isClimb -> Color(0xFFF97316)
        else -> Color(0xFF10B981)
    }
    val distText = if (segment.remainingM >= 995.0) {
        stringResource(R.string.indoor_app_value_km, formats.decimal(segment.remainingM / 1000.0, 1))
    } else {
        "${segment.remainingM.roundToInt().coerceAtLeast(0)} m"
    }
    val clockText = formatIndoorClock(segment.elapsedSec)
    val bannerText = if (segment.isClimb) {
        stringResource(
            R.string.indoor_app_segment_climb_banner,
            distText,
            formats.decimal(segment.avgGradePct, 1),
            clockText,
        )
    } else {
        stringResource(
            R.string.indoor_app_segment_sprint_banner,
            distText,
            clockText,
        )
    }
    Surface(
        color = cockpit.hudBar.copy(alpha = 0.92f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (isFinalKick) 2.dp else 1.dp, accent.copy(alpha = 0.78f)),
        modifier = modifier.widthIn(min = 210.dp, max = 350.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = if (segment.isClimb) Icons.Filled.Terrain else Icons.Filled.Flag,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = bannerText,
                    style = hudStyle(MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), cockpit.ink).tabular(),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                deltaSec?.let { d ->
                    val dColor = if (d <= 0) Color(0xFF22C55E) else Color(0xFFF59E0B)
                    val sign = if (d <= 0) "−" else "+"
                    Text(
                        text = "$sign${abs(d)}s",
                        style = hudStyle(MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold), dColor).tabular(),
                        maxLines = 1,
                    )
                } ?: targetSec?.let { tgt ->
                    Text(
                        text = formatIndoorClock(tgt),
                        style = hudStyle(MaterialTheme.typography.labelSmall, cockpit.inkMuted).tabular(),
                        maxLines = 1,
                    )
                }
                if (isFinalKick) {
                    Surface(color = Color(0xFFEF4444), shape = RoundedCornerShape(999.dp)) {
                        Text(
                            text = stringResource(R.string.indoor_app_segment_final_kick),
                            style = hudStyle(MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.ExtraBold), Color.White),
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White.copy(alpha = 0.18f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(segment.progress.coerceIn(0.02f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .background(accent),
                )
            }
        }
    }
}

@Composable
internal fun MiniChallengeHudPill(
    challenge: ActiveMiniChallenge,
    modifier: Modifier = Modifier,
) {
    val german = LocalAppLanguage.current == AppLanguage.DE
    val accent = Color(challenge.kind.accentHex)
    val cockpit = LocalCockpitColors.current
    Surface(
        color = cockpit.hudBar.copy(alpha = 0.90f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.5.dp, accent.copy(alpha = if (challenge.inZoneNow) 0.95f else 0.55f)),
        modifier = modifier.widthIn(min = 190.dp, max = 310.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = challenge.title(german),
                    style = hudStyle(MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), Color.White).tabular(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "+${challenge.rewardDrops} 💧",
                    style = hudStyle(MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), accent),
                    maxLines = 1,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White.copy(alpha = 0.18f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(challenge.holdProgress.coerceIn(0.03f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .background(accent),
                )
            }
        }
    }
}

@Composable
internal fun ChaseTargetPill(
    target: AmbientChaseTarget,
    modifier: Modifier = Modifier,
) {
    val cockpit = LocalCockpitColors.current
    Surface(
        color = cockpit.hudBar.copy(alpha = 0.84f),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, Color(0xFFFC6719).copy(alpha = 0.65f)),
        modifier = modifier,
    ) {
        Text(
            text = stringResource(R.string.indoor_app_chase_target_pill, target.name, target.gapM.roundToInt().coerceAtLeast(1)),
            style = hudStyle(MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), Color(0xFFFDBA74)).tabular(),
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

@Composable
internal fun NearbyRidersHudPanel(
    riders: List<NearbyRiderInfo>,
    modifier: Modifier = Modifier,
    maxRows: Int = 6,
    compact: Boolean = false,
) {
    val visibleRiders = selectVisibleNearbyRiders(riders, maxRows)
    if (visibleRiders.isEmpty()) return
    val cockpit = LocalCockpitColors.current
    Surface(
        color = cockpit.hudBar.copy(alpha = 0.82f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, cockpit.border),
        modifier = modifier.widthIn(
            min = if (compact) 136.dp else 148.dp,
            max = if (compact) 176.dp else 196.dp,
        ),
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = if (compact) 8.dp else 10.dp,
                vertical = if (compact) 5.dp else 8.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
        ) {
            Text(
                text = stringResource(R.string.indoor_app_nearby_title),
                style = hudStyle(MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), cockpit.inkMuted),
                maxLines = 1,
            )
            for (r in visibleRiders) {
                val badgeHex = r.badgeColorHex
                val accent = when {
                    r.isSelf -> cockpit.good
                    badgeHex != null -> Color(badgeHex)
                    r.isGhost -> HudColors.ghost
                    else -> cockpit.ink
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val crownPrefix = buildString {
                        if (r.hasKomCrown) append("⛰")
                        if (r.hasSprintCrown) append("⚡")
                        if (isNotEmpty()) append(" ")
                    }
                    Text(
                        text = "$crownPrefix${r.name}",
                        style = hudStyle(
                            MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (r.isSelf || r.isPacer) FontWeight.Bold else FontWeight.Normal,
                            ),
                            accent,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    val wkg = r.wattsPerKg?.let { "${"%.1f".format(it)}" } ?: "–"
                    val gap = when {
                        r.isSelf -> ""
                        abs(r.gapM) < 1.0 -> "0m"
                        r.gapM > 0 -> "+${r.gapM.roundToInt()}m"
                        else -> "${r.gapM.roundToInt()}m"
                    }
                    Text(
                        text = if (gap.isEmpty()) "$wkg W/kg" else "$wkg · $gap",
                        style = hudStyle(MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), cockpit.inkMuted),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** Waehlt bis zu [maxRows] Fahrer um den eigenen Fahrer herum, damit „Du" nie abgeschnitten wird. */
private fun selectVisibleNearbyRiders(riders: List<NearbyRiderInfo>, maxRows: Int): List<NearbyRiderInfo> {
    if (maxRows <= 0) return emptyList()
    if (riders.size <= maxRows) return riders
    val selfIdx = riders.indexOfFirst { it.isSelf }
    if (selfIdx < 0) return riders.take(maxRows)
    val start = (selfIdx - maxRows / 2).coerceIn(0, riders.size - maxRows)
    return riders.subList(start, start + maxRows)
}

/**
 * 2D-Minimap der Strecke aus normierten `(x, y)`-Punkten in `[0..1]`.
 */
@Composable
internal fun IndoorRouteMinimap(
    pointsXY: List<Pair<Float, Float>>,
    riderFraction: Float,
    ghostFraction: Float? = null,
    pacerFraction: Float? = null,
    pacerColor: Color = Color(0xFFF59E0B),
    mapSize: Dp = 104.dp,
    modifier: Modifier = Modifier,
) {
    if (pointsXY.size < 2) return
    val cockpit = LocalCockpitColors.current
    Surface(
        color = cockpit.hudBar.copy(alpha = 0.80f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, cockpit.border),
        modifier = modifier.size(mapSize),
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(10.dp)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val path = Path()
                pointsXY.forEachIndexed { idx, (nx, ny) ->
                    val px = nx * size.width
                    val py = ny * size.height
                    if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                drawPath(
                    path = path,
                    color = Color.White.copy(alpha = 0.32f),
                    style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )

                fun pointAt(frac: Float): Offset {
                    val f = frac.coerceIn(0f, 1f) * (pointsXY.size - 1)
                    val i0 = f.toInt().coerceIn(0, pointsXY.lastIndex)
                    val i1 = (i0 + 1).coerceAtMost(pointsXY.lastIndex)
                    val t = f - i0
                    val x = pointsXY[i0].first + (pointsXY[i1].first - pointsXY[i0].first) * t
                    val y = pointsXY[i0].second + (pointsXY[i1].second - pointsXY[i0].second) * t
                    return Offset(x * size.width, y * size.height)
                }

                // Gefahrener Abschnitt
                val riderIdx = (riderFraction.coerceIn(0f, 1f) * (pointsXY.size - 1)).toInt()
                if (riderIdx > 0) {
                    val riddenPath = Path()
                    for (i in 0..riderIdx) {
                        val (nx, ny) = pointsXY[i]
                        if (i == 0) riddenPath.moveTo(nx * size.width, ny * size.height)
                        else riddenPath.lineTo(nx * size.width, ny * size.height)
                    }
                    drawPath(
                        path = riddenPath,
                        color = cockpit.good,
                        style = Stroke(width = 4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }

                // Geist
                ghostFraction?.let { gf ->
                    drawCircle(color = HudColors.ghost, radius = 5f, center = pointAt(gf))
                }
                // Pacer
                pacerFraction?.let { pf ->
                    val c = pointAt(pf)
                    drawCircle(color = pacerColor.copy(alpha = 0.35f), radius = 8.5f, center = c)
                    drawCircle(color = pacerColor, radius = 5f, center = c)
                }
                // Eigener Fahrer
                val selfPos = pointAt(riderFraction)
                drawCircle(color = Color.White, radius = 6.5f, center = selfPos)
                drawCircle(color = cockpit.good, radius = 4.5f, center = selfPos)
            }
        }
    }
}

/**
 * Zwift-artige ERG-Intervall-Grafik mit Spielkopf und Ueberspringen-Knopf.
 */
@Composable
internal fun ErgWorkoutHudBar(
    workout: ErgWorkout,
    erg: ErgState,
    onSkipStep: () -> Unit,
    modifier: Modifier = Modifier,
    ergStar: de.trailscape.core.indoor.ErgStarState = de.trailscape.core.indoor.ErgStarState(),
) {
    val cockpit = LocalCockpitColors.current
    val currentStep = workout.steps.getOrNull(erg.stepIndex)
    val progressInStep = if (currentStep != null && currentStep.durationS > 0) {
        1f - (erg.stepRemainingS.toFloat() / currentStep.durationS.toFloat()).coerceIn(0f, 1f)
    } else {
        1f
    }
    Surface(
        color = cockpit.hudBar.copy(alpha = 0.86f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, cockpit.border),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // ERG Goldstern & Combo-Badge
            Surface(
                color = if (ergStar.onTarget) Color(0xFFCA8A04).copy(alpha = 0.28f) else Color.White.copy(alpha = 0.08f),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, if (ergStar.onTarget) Color(0xFFFACC15) else cockpit.border),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "\u2605 ${ergStar.starsEarned}",
                        style = hudStyle(MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold), Color(0xFFFACC15)),
                    )
                    if (ergStar.combo >= 2) {
                        Text(
                            text = "×${ergStar.combo}",
                            style = hudStyle(MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold), Color(0xFFFC6719)),
                        )
                    }
                }
            }
            WorkoutProfileGraph(
                steps = workout.steps,
                height = 36.dp,
                activeStepIndex = if (erg.done) null else erg.stepIndex,
                progressInStep = progressInStep,
                referenceLineColor = Color.White.copy(alpha = 0.25f),
                playheadColor = Color.White,
                modifier = Modifier.weight(1f),
            )
            if (!erg.done) {
                IconButton(
                    onClick = onSkipStep,
                ) {
                    Icon(
                        imageVector = Icons.Filled.SkipNext,
                        contentDescription = stringResource(R.string.indoor_app_erg_skip_cd),
                        tint = cockpit.ink,
                    )
                }
            }
        }
    }
}

/**
 * Kompakte Auswahlzeile fuer RoboPacers / Tempomacher (Ohne / 1,5..4,0 W/kg).
 */
@Composable
internal fun PacerSelectorRow(
    selected: PacerTier?,
    onSelect: (PacerTier?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val german = LocalAppLanguage.current == AppLanguage.DE
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FilterChip(
            selected = selected == null,
            onClick = { onSelect(null) },
            label = { Text(stringResource(R.string.indoor_app_pacer_none)) },
        )
        for (tier in PacerTier.entries) {
            FilterChip(
                selected = selected == tier,
                onClick = { onSelect(tier) },
                label = { Text(tier.label(german)) },
            )
        }
    }
}
