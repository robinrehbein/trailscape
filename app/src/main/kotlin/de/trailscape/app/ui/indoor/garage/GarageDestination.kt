package de.trailscape.app.ui.indoor.garage

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import de.trailscape.app.data.AppServices
import de.trailscape.app.data.GameMetaStore
import de.trailscape.app.data.PrefsKeyValueStore
import de.trailscape.app.data.trailscapePrefs
import de.trailscape.app.indoor.render.RenderGuard
import de.trailscape.app.ui.components.DailyQuestsAndShopDialog
import de.trailscape.core.RideSummary
import de.trailscape.core.garage.BikePhysicsPrefs
import de.trailscape.core.garage.RiderAvatarStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Ziel `indoor/garage` im `NavHost`: liest den Avatar aus den Einstellungen,
 * speichert jede Wahl sofort ([RiderAvatarStore]) und zeigt [GarageScreen]
 * inklusive direktem Drops-Shop-Zugang.
 */
@Composable
fun GarageDestination(onBack: () -> Unit) {
    val context = LocalContext.current
    val appCtx = context.applicationContext ?: context
    val kv = remember { PrefsKeyValueStore(trailscapePrefs(appCtx)) }
    val store = remember(kv) { RiderAvatarStore(kv) }
    val metaStore = remember(appCtx) { GameMetaStore(appCtx) }
    var avatar by remember { mutableStateOf(store.load()) }
    var realisticBikePhysics by remember { mutableStateOf(BikePhysicsPrefs.read(kv)) }
    var dropsBalance by remember { mutableLongStateOf(metaStore.loadProgression().totalDrops) }
    var shopOpen by rememberSaveable { mutableStateOf(false) }
    var rides by remember { mutableStateOf<List<RideSummary>>(emptyList()) }
    LaunchedEffect(Unit) {
        rides = withContext(Dispatchers.IO) {
            runCatching { AppServices.rideStorage.listSummaries().summaries }.getOrDefault(emptyList())
        }
    }
    val safeMode = remember { runCatching { RenderGuard.isSafeMode(context) }.getOrDefault(false) }
    GarageScreen(
        avatar = avatar,
        onChange = {
            avatar = it
            store.save(it)
        },
        onBack = onBack,
        progress = null,
        safeMode = safeMode,
        realisticBikePhysics = realisticBikePhysics,
        onRealisticBikePhysicsChange = { enabled ->
            realisticBikePhysics = enabled
            BikePhysicsPrefs.write(kv, enabled)
        },
        dropsBalance = dropsBalance,
        onOpenShop = { shopOpen = true },
    )
    if (shopOpen) {
        DailyQuestsAndShopDialog(
            rides = rides,
            onDismiss = { shopOpen = false },
            initialTab = 2,
            onProgressionChanged = { dropsBalance = it.totalDrops },
            onAvatarChanged = { updated ->
                avatar = updated
                store.save(updated)
            },
        )
    }
}
