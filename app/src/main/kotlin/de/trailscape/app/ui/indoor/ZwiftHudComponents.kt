package de.trailscape.app.ui.indoor

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.trailscape.app.R
import de.trailscape.app.i18n.LocalAppFormats
import de.trailscape.app.i18n.LocalAppLanguage
import de.trailscape.app.indoor.IndoorGameAudio
import de.trailscape.app.ui.components.AtlasCard
import de.trailscape.app.ui.components.Eyebrow
import de.trailscape.app.ui.theme.LocalCockpitColors
import de.trailscape.app.ui.theme.tabular
import de.trailscape.core.FamiliarRouteGroup
import de.trailscape.core.RideInfo
import de.trailscape.core.garage.RiderAvatar
import de.trailscape.core.i18n.AppLanguage
import de.trailscape.core.indoor.PacerTier
import de.trailscape.core.indoor.PowerUpKind
import de.trailscape.core.indoor.PowerUpState
import de.trailscape.core.indoor.RideProgressionState
import de.trailscape.core.indoor.RiderProgression
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private val ZwiftOrange = Color(0xFFFC6719)
private val ZwiftBlue = Color(0xFF0EA5E9)

/**
 * # Zwift-Typische Level-, XP- & Drops-Leiste oben im Fahr-HUD
 *
 * Zeigt Level-Badge, den charakteristischen orangefarbenen XP-Fortschrittsbalken,
 * den laufenden Drops-Zaehler und — bei aktiver Tempomacher-Gruppe — den
 * leuchtenden Pacer-Multiplikator (`×1.2` .. `×2.5`).
 */
@Composable
internal fun ZwiftXpDropsBar(
    progression: RideProgressionState,
    modifier: Modifier = Modifier,
    routeBadgeProgress: Float? = null,
    hasKomCrown: Boolean = false,
    hasSprintCrown: Boolean = false,
) {
    val cockpit = LocalCockpitColors.current
    val formats = LocalAppFormats.current
    val animatedXpFill by animateFloatAsState(
        targetValue = progression.levelProgress.coerceIn(0.03f, 1f),
        animationSpec = tween(durationMillis = 450),
        label = "xp-bar",
    )
    val multBoosted = progression.pacerMultiplier > 1.01 || progression.inPacerZone
    val dropPulseScale by animateFloatAsState(
        targetValue = if (multBoosted) 1.08f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "drops-pulse",
    )
    Surface(
        color = cockpit.hudBar.copy(alpha = 0.86f),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, ZwiftOrange.copy(alpha = 0.55f)),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Level-Badge
            Surface(
                color = ZwiftOrange,
                shape = RoundedCornerShape(999.dp),
            ) {
                Text(
                    text = "LVL ${progression.level}",
                    style = hudStyle(MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold), Color.White),
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
            // Orange XP-Balken
            Box(
                modifier = Modifier
                    .width(68.dp)
                    .height(7.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White.copy(alpha = 0.18f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedXpFill)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .background(ZwiftOrange),
                )
            }
            // Drops-Zaehler
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.scale(dropPulseScale),
            ) {
                Icon(
                    imageVector = Icons.Filled.WaterDrop,
                    contentDescription = null,
                    tint = ZwiftBlue,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = "${progression.totalDrops}",
                    style = hudStyle(MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), Color.White).tabular(),
                    maxLines = 1,
                )
            }
            // Pacer-Multiplikator (wenn > 1.0x oder in der Pacer-Zone)
            if (multBoosted) {
                Surface(
                    color = if (progression.inPacerZone) Color(0xFF10B981) else Color(0xFFF59E0B),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = "×${formats.decimal(progression.pacerMultiplier, 1)}",
                        style = hudStyle(MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold), Color.White).tabular(),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
            // Route-Badge-Fortschritt (nur bei noch nicht eroberter Strecke)
            if (routeBadgeProgress != null) {
                val pct = (routeBadgeProgress * 100f).roundToInt().coerceIn(0, 99)
                Surface(
                    color = Color(0xFFEAB308).copy(alpha = 0.24f),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = stringResource(R.string.indoor_app_route_badge_pill, pct),
                        style = hudStyle(MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), Color(0xFFFDE047)),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
            // Verdiente KOM-/Sprint-Kronen
            if (hasKomCrown) {
                Icon(
                    imageVector = Icons.Filled.EmojiEvents,
                    contentDescription = "KOM",
                    tint = Color(0xFFEF4444),
                    modifier = Modifier.size(14.dp),
                )
            }
            if (hasSprintCrown) {
                Icon(
                    imageVector = Icons.Filled.Bolt,
                    contentDescription = "Sprint",
                    tint = Color(0xFF10B981),
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

/**
 * # Zwift Power-Up-Knopf mit Roulette-Spin & Countdown + Ride-On-Daumen
 */
@Composable
internal fun ZwiftActionCluster(
    powerUp: PowerUpState,
    onActivatePowerUp: () -> Unit,
    onRideOn: () -> Unit,
    rideOnActive: Boolean,
    modifier: Modifier = Modifier,
    powerUpAwardCount: Int = 0,
) {
    val german = LocalAppLanguage.current == AppLanguage.DE
    var rouletteSpinning by remember { mutableStateOf(false) }
    var rouletteIndex by remember { mutableIntStateOf(0) }
    var lastSpunAwardCount by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(powerUpAwardCount) {
        if (powerUpAwardCount > lastSpunAwardCount && powerUp.held != null && powerUp.active == null) {
            lastSpunAwardCount = powerUpAwardCount
            rouletteSpinning = true
            repeat(6) { step ->
                rouletteIndex = step
                IndoorGameAudio.playPowerUpRoulette()
                delay(130L)
            }
            rouletteSpinning = false
        }
    }
    val rideOnScale by animateFloatAsState(
        targetValue = if (rideOnActive) 1.16f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "rideon-pop",
    )

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Power-Up-Slot (Feder, Aero, Windschatten, Amboss)
        val shown = powerUp.active ?: if (rouletteSpinning) {
            PowerUpKind.entries[rouletteIndex % PowerUpKind.entries.size]
        } else {
            powerUp.held
        }
        if (shown != null) {
            val accent = Color(shown.colorHex)
            val isActive = powerUp.active != null
            Surface(
                color = if (isActive) accent.copy(alpha = 0.92f) else Color.Black.copy(alpha = 0.72f),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(2.dp, accent),
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(enabled = !isActive && powerUp.held != null && !rouletteSpinning) { onActivatePowerUp() },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (isActive) Icons.Filled.Bolt else Icons.Filled.Air,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (isActive) "${shown.title(german)} · ${powerUp.remainingWholeS}s" else shown.title(german),
                            style = hudStyle(MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), Color.White),
                            maxLines = 1,
                        )
                        if (isActive) {
                            Box(
                                modifier = Modifier
                                    .width(86.dp)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color.White.copy(alpha = 0.28f)),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(powerUp.activeProgress.coerceIn(0.03f, 1f))
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(Color.White),
                                )
                            }
                        } else {
                            Text(
                                text = shown.effect(german),
                                style = hudStyle(MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), Color.White.copy(alpha = 0.85f)),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // Zwift Ride-On 👍 Knopf
        Surface(
            color = if (rideOnActive) ZwiftOrange else ZwiftBlue.copy(alpha = 0.88f),
            shape = CircleShape,
            border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.7f)),
            modifier = Modifier
                .size(48.dp)
                .scale(rideOnScale)
                .clip(CircleShape)
                .clickable(role = Role.Button) { onRideOn() },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Filled.ThumbUp,
                    contentDescription = stringResource(R.string.indoor_app_ride_on_cd),
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

/**
 * # Zwift Live-Leistungs- & Puls-Verlaufsgrafik am unteren Rand
 *
 * Zeichnet die letzten ~180 Sekunden als farbig nach Coggan-Leistungszonen
 * kodierte Balken mit roter Pulslinie darueber — genau wie die Live-Grafik
 * am unteren Bildschirmrand von Zwift.
 */
@Composable
internal fun ZwiftPowerTimelineGraph(
    powerHistoryW: List<Int>,
    hrHistoryBpm: List<Int?>,
    ftpW: Double,
    modifier: Modifier = Modifier,
) {
    if (powerHistoryW.size < 4) return
    val safeFtp = ftpW.coerceAtLeast(100.0)
    val maxW = maxOf(powerHistoryW.maxOrNull() ?: 250, (safeFtp * 1.35).toInt()).coerceAtLeast(150).toFloat()

    Surface(
        color = Color.Black.copy(alpha = 0.56f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 4.dp)) {
            val n = powerHistoryW.size
            val barW = (size.width / n).coerceAtLeast(1.5f)
            for (i in 0 until n) {
                val w = powerHistoryW[i].coerceAtLeast(0)
                val h = ((w / maxW) * size.height).coerceIn(2f, size.height)
                val col = ergZoneColor(w / safeFtp)
                drawRect(
                    color = col.copy(alpha = 0.85f),
                    topLeft = Offset(i * barW, size.height - h),
                    size = Size((barW - 0.6f).coerceAtLeast(1f), h),
                )
            }
            // Rote Pulslinie ueberlagert
            val validHrs = hrHistoryBpm.filterNotNull()
            if (validHrs.size >= 2) {
                val hrPath = Path()
                var started = false
                for (i in hrHistoryBpm.indices) {
                    val hr = hrHistoryBpm[i] ?: continue
                    val x = (i.toFloat() / (n - 1).coerceAtLeast(1)) * size.width
                    val norm = ((hr - 80f) / 120f).coerceIn(0.05f, 0.95f)
                    val y = size.height * (1f - norm)
                    if (!started) {
                        hrPath.moveTo(x, y)
                        started = true
                    } else {
                        hrPath.lineTo(x, y)
                    }
                }
                drawPath(
                    path = hrPath,
                    color = Color(0xFFFF3B5C),
                    style = Stroke(width = 2.5f, cap = StrokeCap.Round),
                )
            }
        }
    }
}

/**
 * # Zwift-Startkarte direkt auf der Indoor-Startseite
 *
 * Macht Level/XP/Drops, RoboPacer-Tempogruppen und die Workout-Bibliothek
 * (inkl. FTP-Stufentest & `.zwo`-Import) mit einem Tipp erreichbar — genau wie
 * die Zwift-Startseite.
 */
@Composable
internal fun ZwiftHomeHubCard(
    progression: RiderProgression,
    selectedPacer: PacerTier?,
    selectedWorkoutTitle: String?,
    onSelectPacer: (PacerTier?) -> Unit,
    onOpenWorkouts: () -> Unit,
    modifier: Modifier = Modifier,
    rides: List<RideInfo> = emptyList(),
    familiarGroups: List<FamiliarRouteGroup> = emptyList(),
    onProgressionChanged: ((RiderProgression) -> Unit)? = null,
    onAvatarChanged: ((RiderAvatar) -> Unit)? = null,
) {
    val german = LocalAppLanguage.current == AppLanguage.DE
    AtlasCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(IndoorCardPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Kopfzeile: Level, XP-Balken & Drops
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(color = ZwiftOrange, shape = RoundedCornerShape(999.dp)) {
                        Text(
                            text = "LVL ${progression.level}",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                    Column {
                        Text(
                            text = "${progression.totalXp} XP",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Box(
                            modifier = Modifier
                                .width(100.dp)
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progression.levelProgress.coerceIn(0.04f, 1f))
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(ZwiftOrange),
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(
                        imageVector = Icons.Filled.WaterDrop,
                        contentDescription = null,
                        tint = ZwiftBlue,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "${progression.totalDrops} Drops",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    )
                }
            }

            // RoboPacers (1-Tipp-Beitritt)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Eyebrow(stringResource(R.string.indoor_app_pacer_section_title))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PacerPillChip(
                        label = stringResource(R.string.indoor_app_pacer_none),
                        dotColor = null,
                        selected = selectedPacer == null,
                        onClick = { onSelectPacer(null) },
                    )
                    for (tier in PacerTier.entries) {
                        PacerPillChip(
                            label = tier.label(german),
                            dotColor = Color(tier.badgeColorHex),
                            selected = selectedPacer == tier,
                            onClick = { onSelectPacer(if (selectedPacer == tier) null else tier) },
                        )
                    }
                }
            }

            // Workout-Bibliothek & FTP-Stufentest (1-Tipp)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onOpenWorkouts() },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.FitnessCenter,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = selectedWorkoutTitle ?: stringResource(R.string.indoor_app_workouts_title),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(R.string.indoor_app_workouts_hub_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Tages-Quests & Drops-Shop (inkl. Neon Tron Bike & offene-Quest-Badge)
            var showQuestsShop by rememberSaveable { mutableStateOf(false) }
            val ctx = LocalContext.current
            val readyQuestCount = remember(rides, progression, showQuestsShop) {
                val claimed = runCatching { de.trailscape.app.data.GameMetaStore(ctx).claimedQuestIds() }.getOrDefault(emptySet())
                de.trailscape.core.GameQuestsAndShop.dailyQuestsFor(
                    date = java.time.LocalDate.now(),
                    rides = rides,
                    claimedIds = claimed,
                ).count { it.completed && !it.claimed }
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ZwiftOrange.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, ZwiftOrange.copy(alpha = 0.40f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { showQuestsShop = true },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.indoor_app_game_hub_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = ZwiftOrange,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (readyQuestCount > 0) {
                        Surface(
                            color = ZwiftOrange,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = pluralStringResource(R.plurals.indoor_app_today_quest_ready_count, readyQuestCount, readyQuestCount),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    } else {
                        Text(
                            text = "Tron · Quests →",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (showQuestsShop) {
                de.trailscape.app.ui.components.DailyQuestsAndShopDialog(
                    rides = rides,
                    familiarGroups = familiarGroups,
                    onProgressionChanged = onProgressionChanged,
                    onAvatarChanged = onAvatarChanged,
                    onDismiss = { showQuestsShop = false },
                )
            }
        }
    }
}

@Composable
private fun PacerPillChip(
    label: String,
    dotColor: Color?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) (dotColor ?: MaterialTheme.colorScheme.primary).copy(alpha = 0.22f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) (dotColor ?: MaterialTheme.colorScheme.primary)
            else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable { onClick() },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                ),
                maxLines = 1,
            )
        }
    }
}
