package de.trailscape.app.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import de.trailscape.core.DailyQuest
import de.trailscape.core.GameQuestsAndShop
import de.trailscape.core.QuestKind
import de.trailscape.core.ShopCategory
import de.trailscape.core.indoor.RiderProgression
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class GameMetaStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val quest = DailyQuest("q1", QuestKind.DISTANCE_KM, "", "", target = 1.0, progress = 2.0, rewardXp = 100, rewardDrops = 300)
    private val jersey = GameQuestsAndShop.shopCatalog.first { it.id == "kit_neon_pro" }

    /** Laeuft je [times]-mal gleichzeitig auf zwei eigenen Instanzen. */
    private fun onTwoStores(times: Int, action: (GameMetaStore) -> Unit) {
        val go = CountDownLatch(1)
        listOf(GameMetaStore(context), GameMetaStore(context)).map { store ->
            thread {
                go.await()
                repeat(times) { action(store) }
            }
        }.also { go.countDown() }.forEach { it.join() }
    }

    @Test
    fun gleichzeitigeBelohnungenZweierInstanzenGehenNichtVerloren() {
        onTwoStores(times = 100) { it.addReward(xp = 3, drops = 5) }

        assertEquals(RiderProgression(totalXp = 600, totalDrops = 1_000), GameMetaStore(context).loadProgression())
    }

    @Test
    fun questUndKaufWirkenAuchGleichzeitigNurEinmal() {
        GameMetaStore(context).addReward(xp = 0, drops = 5_000)

        onTwoStores(times = 20) {
            it.claimQuest(quest)
            it.buyOrEquip(jersey, lifetimeAscentM = 0.0)
        }

        val game = GameMetaStore(context).load()
        assertEquals(100, game.progression.totalXp)
        assertEquals(5_000 + 300 - jersey.priceDrops, game.progression.totalDrops)
        assertEquals(setOf(jersey.id), game.ownedItemIds)
        assertEquals(jersey.id, game.equippedItemIds[ShopCategory.KIT])
    }

    @Test
    fun ohneGenugDropsBleibtAllesWieEsWar() {
        val store = GameMetaStore(context)
        store.addReward(xp = 0, drops = jersey.priceDrops - 1)
        val before = store.load()

        assertFalse(store.buyOrEquip(jersey, lifetimeAscentM = 0.0))
        assertEquals(before, store.load())
    }

    /** Ein Prozesstod kann Kauf und Preis nicht trennen, wenn beides in EINEM Wert steht. */
    @Test
    fun kaufUndPreisLandenInEinemSchreibvorgang() {
        val store = GameMetaStore(context)
        store.addReward(xp = 0, drops = 5_000)
        val prefs = context.getSharedPreferences("trailscape.indoor.progression", Context.MODE_PRIVATE)
        val before = prefs.all

        assertTrue(store.buyOrEquip(jersey, lifetimeAscentM = 0.0))

        assertEquals(setOf("game_state"), before.keys)
        assertEquals(before.keys, prefs.all.keys)
    }

    @Test
    fun alterStandWirdGenauEinmalUebernommen() {
        context.getSharedPreferences("trailscape.indoor.progression", Context.MODE_PRIVATE).edit()
            .putLong("total_xp", 1_500).putLong("total_drops", 700)
            .putStringSet("completed_routes", setOf("r1")).commit()
        context.getSharedPreferences("trailscape.game.meta", Context.MODE_PRIVATE).edit()
            .putStringSet("claimed_quests", setOf(quest.id))
            .putStringSet("owned_items", setOf(jersey.id))
            .putString("equipped_KIT", jersey.id).commit()

        repeat(2) {
            val game = GameMetaStore(context).load()
            assertEquals(RiderProgression(1_500, 700, setOf("r1")), game.progression)
            assertEquals(setOf(quest.id), game.claimedQuestIds)
            assertEquals(setOf(jersey.id), game.ownedItemIds)
            assertEquals(jersey.id, game.equippedItemIds[ShopCategory.KIT])
        }
        assertEquals(1_500, GameMetaStore(context).claimQuest(quest).totalXp)
    }

    @Test
    fun beobachterSiehtAenderungenEinerAnderenInstanz() {
        val seen = mutableListOf<Long>()
        val scope = CoroutineScope(Dispatchers.Unconfined)
        try {
            scope.launch { GameMetaStore(context).progress.collect { seen += it.progression.totalXp } }
            GameMetaStore(context).addReward(xp = 40, drops = 0)
        } finally {
            scope.cancel()
        }
        assertEquals(40, seen.last())
    }
}
