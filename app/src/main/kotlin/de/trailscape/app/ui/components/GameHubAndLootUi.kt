package de.trailscape.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.trailscape.app.R
import de.trailscape.app.data.AppServices
import de.trailscape.app.data.GameMetaStore
import de.trailscape.app.data.PrefsKeyValueStore
import de.trailscape.app.data.trailscapePrefs
import de.trailscape.app.i18n.LocalAppLanguage
import de.trailscape.app.indoor.IndoorGameAudio
import de.trailscape.app.indoor.SegmentLeaderboardStore
import de.trailscape.app.indoor.godot.GodotWorldBridge
import de.trailscape.app.ui.theme.tabular
import de.trailscape.core.DailyQuest
import de.trailscape.core.EverestProgress
import de.trailscape.core.FamiliarRouteGroup
import de.trailscape.core.GameQuestsAndShop
import de.trailscape.core.RideInfo
import de.trailscape.core.RideLootSummary
import de.trailscape.core.RouteMastery
import de.trailscape.core.ShopCategory
import de.trailscape.core.ShopItem
import de.trailscape.core.TrailscapeBadge
import de.trailscape.core.garage.RiderAvatar
import de.trailscape.core.garage.RiderAvatarStore
import de.trailscape.core.i18n.AppLanguage
import de.trailscape.core.indoor.RiderProgression
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * 3-Tab-Dialog fuer **Tages-Quests**, **Abzeichen** (Route-Badges & Everest)
 * und den **Drops-Shop** (verbunden mit dem echten 3D-Avatar & Neon Tron Bike)
 * — nutzbar im Indoor-Hub, in der Garage und auf „Heute“.
 */
@Composable
fun DailyQuestsAndShopDialog(
    rides: List<RideInfo>,
    onDismiss: () -> Unit,
    initialTab: Int = 0,
    familiarGroups: List<FamiliarRouteGroup> = emptyList(),
    uniqueTilesCount: Int = 0,
    onProgressionChanged: ((RiderProgression) -> Unit)? = null,
    onAvatarChanged: ((RiderAvatar) -> Unit)? = null,
) {
    val context = LocalContext.current
    val appCtx = context.applicationContext ?: context
    val store = remember(appCtx) { GameMetaStore(appCtx) }
    val avatarStore = remember(appCtx) { RiderAvatarStore(PrefsKeyValueStore(trailscapePrefs(appCtx))) }
    val isGerman = LocalAppLanguage.current == AppLanguage.DE
    var tab by rememberSaveable { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var revision by remember { mutableIntStateOf(0) }

    val progression = remember(revision) { store.loadProgression() }
    val claimedIds = remember(revision) { store.claimedQuestIds() }
    val ownedIds = remember(revision) { store.ownedItemIds() }
    val lifetimeAscentM = remember(rides) { rides.filter { !it.planned }.sumOf { it.stats.ascentM } }
    val quests = remember(rides, claimedIds) {
        GameQuestsAndShop.dailyQuestsFor(
            date = LocalDate.now(),
            rides = rides,
            claimedIds = claimedIds,
        )
    }
    val totalCrowns = remember(revision) {
        runCatching { SegmentLeaderboardStore.read(AppServices.keyValueStore).entries.size }.getOrDefault(0)
    }
    val badges = remember(rides, progression, totalCrowns, uniqueTilesCount, familiarGroups) {
        RouteMastery.evaluateBadges(
            rides = rides,
            progression = progression,
            totalCrowns = totalCrowns,
            uniqueTilesCount = uniqueTilesCount,
            familiarGroups = familiarGroups,
        )
    }
    val unlockedBadgeCount = remember(badges) { badges.count { it.unlocked } }
    val everestProgress = remember(rides) { RouteMastery.everestProgress(rides) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.indoor_app_game_hub_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = stringResource(
                        R.string.indoor_app_game_hub_balance,
                        progression.level,
                        progression.totalXp,
                        progression.totalDrops,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PillSegments(
                    options = listOf(
                        stringResource(R.string.indoor_app_game_tab_quests),
                        stringResource(R.string.indoor_app_game_tab_badges),
                        stringResource(R.string.indoor_app_game_tab_shop),
                    ),
                    selectedIndex = tab,
                    onSelect = { tab = it },
                    role = Role.Tab,
                )

                when (tab) {
                    0 -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 340.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(quests, key = { it.id }) { quest ->
                                QuestCardRow(
                                    quest = quest,
                                    german = isGerman,
                                    onClaim = {
                                        val nextProg = store.claimQuest(quest)
                                        onProgressionChanged?.invoke(nextProg)
                                        IndoorGameAudio.playXpChime()
                                        revision++
                                    },
                                )
                            }
                        }
                    }
                    1 -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 340.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            item(key = "badges_header") {
                                Text(
                                    text = stringResource(
                                        R.string.indoor_app_game_badges_summary,
                                        unlockedBadgeCount,
                                        badges.size,
                                        progression.completedRoutes.size,
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFFC6719),
                                )
                            }
                            item(key = "everest_progress") {
                                EverestProgressCard(progress = everestProgress, german = isGerman)
                            }
                            items(badges, key = { it.id }) { badge ->
                                BadgeCardRow(badge = badge, german = isGerman)
                            }
                        }
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 340.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(GameQuestsAndShop.shopCatalog, key = { it.id }) { item ->
                                val isOwned = item.id in ownedIds || store.isUnlockedForFree(item, lifetimeAscentM)
                                val isEquipped = store.equippedItemId(item.category) == item.id
                                ShopItemCardRow(
                                    item = item,
                                    german = isGerman,
                                    lifetimeAscentM = lifetimeAscentM,
                                    userDrops = progression.totalDrops,
                                    owned = isOwned,
                                    equipped = isEquipped,
                                    onAction = {
                                        if (isEquipped && item.isTron) {
                                            store.unequipCategory(ShopCategory.SPECIAL)
                                            GodotWorldBridge.enqueueTronMode(false)
                                            onProgressionChanged?.invoke(store.loadProgression())
                                            revision++
                                        } else if (store.buyOrEquip(item, lifetimeAscentM)) {
                                            if (item.isTron) {
                                                GodotWorldBridge.enqueueTronMode(true, item.accentHex)
                                            } else {
                                                val currentAvatar = runCatching { avatarStore.load() }.getOrDefault(RiderAvatar.DEFAULT)
                                                val updatedAvatar = GameQuestsAndShop.applyShopItemToAvatar(item, currentAvatar)
                                                runCatching { avatarStore.save(updatedAvatar) }
                                                GodotWorldBridge.enqueueAvatar(updatedAvatar)
                                                onAvatarChanged?.invoke(updatedAvatar)
                                            }
                                            onProgressionChanged?.invoke(store.loadProgression())
                                            IndoorGameAudio.playPowerUpSound()
                                            revision++
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.indoor_app_game_close))
            }
        },
    )
}

@Composable
private fun EverestProgressCard(
    progress: EverestProgress,
    german: Boolean,
) {
    val ascentInt = progress.lifetimeAscentM.roundToInt()
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val badgePillText = if (isDarkSurface) Color(0xFFFBBF24) else Color(0xFFB45309)
    val crownPillText = if (isDarkSurface) Color(0xFFF87171) else Color(0xFFDC2626)
    val dropsTextColor = if (isDarkSurface) Color(0xFF38BDF8) else Color(0xFF0284C7)

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0A1628)),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Everest & Tron Challenge",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF00F0FF),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (german) "$ascentInt hm" else "$ascentInt m",
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
            LinearProgressIndicator(
                progress = { progress.tronFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = Color(0xFF00F0FF),
                trackColor = Color.White.copy(alpha = 0.2f),
                drawStopIndicator = {},
            )
            Text(
                text = stringResource(
                    R.string.indoor_app_game_tron_progress,
                    ascentInt,
                    EverestProgress.TRON_UNLOCK_ASCENT_M.roundToInt(),
                ),
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFBAE6FD),
            )
        }
    }
}

@Composable
private fun BadgeCardRow(
    badge: TrailscapeBadge,
    german: Boolean,
) {
    val accent = if (badge.unlocked) Color(0xFFFC6719) else MaterialTheme.colorScheme.outline
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val badgePillText = if (isDarkSurface) Color(0xFFFBBF24) else Color(0xFFB45309)
    val crownPillText = if (isDarkSurface) Color(0xFFF87171) else Color(0xFFDC2626)
    val dropsTextColor = if (isDarkSurface) Color(0xFF38BDF8) else Color(0xFF0284C7)

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (badge.unlocked) {
                Color(0xFFFC6719).copy(alpha = 0.12f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            },
        ),
        border = if (badge.unlocked) BorderStroke(1.dp, Color(0xFFFC6719).copy(alpha = 0.45f)) else null,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = if (badge.unlocked) Icons.Filled.CheckCircle else Icons.Filled.EmojiEvents,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = badge.title(german),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    text = if (badge.unlocked) stringResource(R.string.indoor_app_game_badge_unlocked) else badge.progressLabel,
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = if (badge.unlocked) Color(0xFF16A34A) else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = badge.description(german),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!badge.unlocked) {
                LinearProgressIndicator(
                    progress = { badge.progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    drawStopIndicator = {},
                )
            }
        }
    }
}

@Composable
private fun QuestCardRow(
    quest: DailyQuest,
    german: Boolean,
    onClaim: () -> Unit,
) {
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val badgePillText = if (isDarkSurface) Color(0xFFFBBF24) else Color(0xFFB45309)
    val crownPillText = if (isDarkSurface) Color(0xFFF87171) else Color(0xFFDC2626)
    val dropsTextColor = if (isDarkSurface) Color(0xFF38BDF8) else Color(0xFF0284C7)

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = quest.title(german),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "+${quest.rewardXp} XP · +${quest.rewardDrops} \uD83D\uDCA7",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = Color(0xFFFC6719),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
            LinearProgressIndicator(
                progress = { quest.fraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                drawStopIndicator = {},
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${quest.progress.roundToInt()} / ${quest.target.roundToInt()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when {
                    quest.claimed -> Text(
                        text = stringResource(R.string.indoor_app_game_quest_claimed),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFF16A34A),
                        fontWeight = FontWeight.Bold,
                    )
                    quest.completed -> Button(
                        onClick = onClaim,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFC6719)),
                    ) {
                        Text(stringResource(R.string.indoor_app_game_quest_claim))
                    }
                    else -> Text(
                        text = "${(quest.fraction * 100).roundToInt()} %",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ShopItemCardRow(
    item: ShopItem,
    german: Boolean,
    lifetimeAscentM: Double,
    userDrops: Long,
    owned: Boolean,
    equipped: Boolean,
    onAction: () -> Unit,
) {
    val accent = Color(item.accentHex)
    val canAfford = owned || userDrops >= item.priceDrops
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val badgePillText = if (isDarkSurface) Color(0xFFFBBF24) else Color(0xFFB45309)
    val crownPillText = if (isDarkSurface) Color(0xFFF87171) else Color(0xFFDC2626)
    val dropsTextColor = if (isDarkSurface) Color(0xFF38BDF8) else Color(0xFF0284C7)

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (item.isTron) {
                Color(0xFF0A1628)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            },
        ),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(accent),
                    )
                    Text(
                        text = item.name(german),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (item.isTron) Color(0xFF00F0FF) else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val starsCd = if (german) {
                    "Aero ${item.aeroStars} von 5, Gewicht ${item.weightStars} von 5"
                } else {
                    "Aero ${item.aeroStars} of 5, weight ${item.weightStars} of 5"
                }
                Text(
                    text = "A:${"★".repeat(item.aeroStars)} W:${"★".repeat(item.weightStars)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (item.isTron) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.semantics { contentDescription = starsCd },
                )
            }

            if (item.freeAtLifetimeAscentM != null) {
                val frac = (lifetimeAscentM / item.freeAtLifetimeAscentM!!).toFloat().coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { frac },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = Color(0xFF00F0FF),
                    drawStopIndicator = {},
                )
                Text(
                    text = stringResource(
                        R.string.indoor_app_game_tron_progress,
                        lifetimeAscentM.roundToInt(),
                        item.freeAtLifetimeAscentM!!.roundToInt(),
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFBAE6FD),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (owned) {
                        stringResource(R.string.indoor_app_game_shop_owned)
                    } else {
                        "${item.priceDrops} \uD83D\uDCA7"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (item.isTron) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (equipped) {
                    OutlinedButton(onClick = onAction) {
                        Text(stringResource(R.string.indoor_app_game_shop_equipped))
                    }
                } else {
                    Button(
                        onClick = onAction,
                        enabled = canAfford,
                    ) {
                        Text(
                            if (owned) {
                                stringResource(R.string.indoor_app_game_shop_equip)
                            } else {
                                stringResource(R.string.indoor_app_game_shop_buy)
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Animierte Post-Ride RPG-Loot-Karte fuer Indoor- und Outdoor-Zusammenfassungen
 * inkl. Count-up, XP-Balken-Animation, Route-Badge-/Kronen-Feier & 1-Tipp Quest-Claim.
 */
@Composable
fun PostRideLootCard(
    loot: RideLootSummary,
    modifier: Modifier = Modifier,
    xpProgressBefore: Float = 0f,
    xpProgressAfter: Float = 0f,
    routeBadgeUnlockedName: String? = null,
    crownsEarned: List<String> = emptyList(),
    claimableQuests: List<DailyQuest> = emptyList(),
    onClaimQuest: ((DailyQuest) -> Unit)? = null,
) {
    val german = LocalAppLanguage.current == AppLanguage.DE
    val animProgress = remember(loot) { Animatable(0f) }
    val animXpBar = remember(loot, xpProgressBefore, xpProgressAfter) { Animatable(xpProgressBefore.coerceIn(0f, 1f)) }

    LaunchedEffect(loot) {
        animProgress.snapTo(0f)
        animProgress.animateTo(1f, animationSpec = tween(durationMillis = 850, easing = FastOutSlowInEasing))
    }
    LaunchedEffect(loot, xpProgressAfter) {
        if (xpProgressAfter > 0f || xpProgressBefore > 0f) {
            val target = if (loot.leveledUp) 1f else xpProgressAfter.coerceIn(0f, 1f)
            animXpBar.animateTo(target, animationSpec = tween(durationMillis = 900, easing = FastOutSlowInEasing))
            if (loot.leveledUp) {
                animXpBar.snapTo(0f)
                animXpBar.animateTo(xpProgressAfter.coerceIn(0f, 1f), animationSpec = tween(durationMillis = 600))
            }
        }
    }

    val shownXp = (loot.totalXpGained * animProgress.value).roundToLong()
    val shownDrops = (loot.dropsGained * animProgress.value).roundToLong()

    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val badgePillText = if (isDarkSurface) Color(0xFFFBBF24) else Color(0xFFB45309)
    val crownPillText = if (isDarkSurface) Color(0xFFF87171) else Color(0xFFDC2626)
    val dropsTextColor = if (isDarkSurface) Color(0xFF38BDF8) else Color(0xFF0284C7)

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.indoor_app_loot_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "LVL ${loot.levelAfter}",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFFFC6719),
                    fontWeight = FontWeight.ExtraBold,
                )
            }
            if (xpProgressAfter > 0f || xpProgressBefore > 0f) {
                LinearProgressIndicator(
                    progress = { animXpBar.value.coerceIn(0.02f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = Color(0xFFFC6719),
                    drawStopIndicator = {},
                )
            }
            if (loot.leveledUp) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFFFC6719).copy(alpha = 0.18f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.indoor_app_loot_level_up, loot.levelBefore, loot.levelAfter),
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFFFC6719),
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            if (routeBadgeUnlockedName != null || crownsEarned.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    routeBadgeUnlockedName?.let { name ->
                        Surface(
                            color = Color(0xFFD97706).copy(alpha = 0.18f),
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, Color(0xFFD97706).copy(alpha = 0.55f)),
                        ) {
                            Text(
                                text = stringResource(R.string.indoor_app_loot_route_badge, name),
                                style = MaterialTheme.typography.labelSmall,
                                color = badgePillText,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                    if (crownsEarned.isNotEmpty()) {
                        Surface(
                            color = Color(0xFFDC2626).copy(alpha = 0.14f),
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, Color(0xFFDC2626).copy(alpha = 0.45f)),
                        ) {
                            Text(
                                text = stringResource(R.string.indoor_app_loot_crowns, crownsEarned.joinToString(" · ")),
                                style = MaterialTheme.typography.labelSmall,
                                color = crownPillText,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.indoor_app_loot_xp_gain, shownXp),
                    style = MaterialTheme.typography.bodyMedium.tabular(),
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.indoor_app_loot_drops_gain, shownDrops),
                    style = MaterialTheme.typography.bodyMedium.tabular(),
                    color = dropsTextColor,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(
                    R.string.indoor_app_loot_breakdown,
                    loot.distanceXp,
                    loot.ascentXp,
                    loot.newTilesXp,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (claimableQuests.isNotEmpty() && onClaimQuest != null) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.indoor_app_loot_quests_ready),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFFC6719),
                        fontWeight = FontWeight.Bold,
                    )
                    for (q in claimableQuests) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${q.title(german)} (+${q.rewardDrops} 💧)",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            Button(
                                onClick = { onClaimQuest(q) },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFC6719)),
                            ) {
                                Text(stringResource(R.string.indoor_app_game_quest_claim))
                            }
                        }
                    }
                }
            }
        }
    }
}
