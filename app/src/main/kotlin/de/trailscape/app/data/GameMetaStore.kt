package de.trailscape.app.data

import android.content.Context
import de.trailscape.app.indoor.ProgressionStore
import de.trailscape.core.DailyQuest
import de.trailscape.core.GameQuestsAndShop
import de.trailscape.core.ShopCategory
import de.trailscape.core.ShopItem
import de.trailscape.core.indoor.RiderProgression

/**
 * Lokaler Speicher fuer das gemeinsame Indoor-+Outdoor-Meta-Spiel:
 *  * Eingeloeste Tages-Quests (`claimedQuestIds`)
 *  * Gekaufte & ausgeruestete Drops-Shop-Items (inkl. Neon Tron Concept Bike)
 *  * Gemeinsame XP- & Drops-Verwaltung ueber [ProgressionStore]
 */
class GameMetaStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val progressionStore = ProgressionStore(appContext)

    fun loadProgression(): RiderProgression = progressionStore.load()

    @Synchronized
    fun addReward(xp: Long, drops: Long): RiderProgression {
        val cur = progressionStore.load()
        val updated = cur.copy(
            totalXp = (cur.totalXp + xp.coerceAtLeast(0L)).coerceAtLeast(0L),
            totalDrops = (cur.totalDrops + drops.coerceAtLeast(0L)).coerceAtLeast(0L),
        )
        progressionStore.save(updated)
        return updated
    }

    fun claimedQuestIds(): Set<String> = prefs.getStringSet(KEY_CLAIMED_QUESTS, emptySet()).orEmpty()

    @Synchronized
    fun claimQuest(quest: DailyQuest): RiderProgression {
        if (!quest.completed) return loadProgression()
        val claimed = claimedQuestIds().toMutableSet()
        if (!claimed.add(quest.id)) return loadProgression()
        prefs.edit().putStringSet(KEY_CLAIMED_QUESTS, claimed).apply()
        return addReward(quest.rewardXp, quest.rewardDrops)
    }

    fun ownedItemIds(): Set<String> = prefs.getStringSet(KEY_OWNED_ITEMS, emptySet()).orEmpty()

    fun equippedItemId(category: ShopCategory): String? = prefs.getString("equipped_${category.name}", null)

    fun isTronEquipped(): Boolean = equippedItemId(ShopCategory.SPECIAL) == TRON_ITEM_ID

    fun isUnlockedForFree(item: ShopItem, lifetimeAscentM: Double): Boolean =
        item.freeAtLifetimeAscentM != null && lifetimeAscentM >= item.freeAtLifetimeAscentM!!

    /**
     * Kauft ein Shop-Item (oder schaltet es kostenlos frei, z. B. Tron-Bike ab
     * 50.000 hm) und ruestet es direkt aus. Gibt `true` bei Erfolg zurueck.
     */
    @Synchronized
    fun buyOrEquip(item: ShopItem, lifetimeAscentM: Double): Boolean {
        val owned = ownedItemIds().toMutableSet()
        val alreadyOwned = item.id in owned
        val freeUnlock = isUnlockedForFree(item, lifetimeAscentM)
        var nextProg: RiderProgression? = null
        if (!alreadyOwned && !freeUnlock) {
            val prog = progressionStore.load()
            if (prog.totalDrops < item.priceDrops) return false
            nextProg = prog.copy(totalDrops = prog.totalDrops - item.priceDrops)
        }
        owned.add(item.id)
        prefs.edit()
            .putStringSet(KEY_OWNED_ITEMS, owned)
            .putString("equipped_${item.category.name}", item.id)
            .commit()
        nextProg?.let { progressionStore.save(it) }
        return true
    }

    fun unequipCategory(category: ShopCategory) {
        prefs.edit().remove("equipped_${category.name}").apply()
    }

    companion object {
        private const val PREFS_NAME = "trailscape.game.meta"
        private const val KEY_CLAIMED_QUESTS = "claimed_quests"
        private const val KEY_OWNED_ITEMS = "owned_items"
        const val TRON_ITEM_ID = "bike_tron_neon"
    }
}
