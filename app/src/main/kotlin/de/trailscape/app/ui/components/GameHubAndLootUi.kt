package de.trailscape.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.trailscape.app.R
import de.trailscape.app.data.GameMetaStore
import de.trailscape.app.indoor.IndoorGameAudio
import de.trailscape.app.indoor.godot.GodotWorldBridge
import de.trailscape.core.DailyQuest
import de.trailscape.core.GameQuestsAndShop
import de.trailscape.core.RideInfo
import de.trailscape.core.RideLootSummary
import de.trailscape.core.ShopCategory
import de.trailscape.core.ShopItem
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 2-Tab-Dialog fuer **Tages-Quests** und den **Drops-Shop** (inkl. Neon Tron
 * Concept Bike) — nutzbar sowohl im Indoor-Hub als auch im Outdoor-Training.
 */
@Composable
fun DailyQuestsAndShopDialog(
    rides: List<RideInfo>,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val store = remember(context) { GameMetaStore(context) }
    val isGerman = remember { Locale.getDefault().language.startsWith("de", ignoreCase = true) }
    var tab by remember { mutableIntStateOf(0) }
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
                TabRow(selectedTabIndex = tab) {
                    Tab(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        text = { Text(stringResource(R.string.indoor_app_game_tab_quests)) },
                    )
                    Tab(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        text = { Text(stringResource(R.string.indoor_app_game_tab_shop)) },
                    )
                }

                if (tab == 0) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(quests, key = { it.id }) { quest ->
                            QuestCardRow(
                                quest = quest,
                                german = isGerman,
                                onClaim = {
                                    store.claimQuest(quest)
                                    IndoorGameAudio.playXpChime()
                                    revision++
                                },
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp),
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
                                        revision++
                                    } else if (store.buyOrEquip(item, lifetimeAscentM)) {
                                        if (item.isTron) GodotWorldBridge.enqueueTronMode(true, item.accentHex)
                                        IndoorGameAudio.playPowerUpSound()
                                        revision++
                                    }
                                },
                            )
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
private fun QuestCardRow(
    quest: DailyQuest,
    german: Boolean,
    onClaim: () -> Unit,
) {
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
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = quest.title(german),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "+${quest.rewardXp} XP · +${quest.rewardDrops} \uD83D\uDCA7",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFFC6719),
                    fontWeight = FontWeight.Bold,
                )
            }
            LinearProgressIndicator(
                progress = { quest.fraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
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
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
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
                    )
                }
                Text(
                    text = "A:${"★".repeat(item.aeroStars)} W:${"★".repeat(item.weightStars)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (item.isTron) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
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
 * Post-Ride RPG-Loot-Karte fuer Indoor- und Outdoor-Zusammenfassungen.
 */
@Composable
fun PostRideLootCard(
    loot: RideLootSummary,
    modifier: Modifier = Modifier,
) {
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.indoor_app_loot_xp_gain, loot.totalXpGained),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.indoor_app_loot_drops_gain, loot.dropsGained),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF0284C7),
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
        }
    }
}
