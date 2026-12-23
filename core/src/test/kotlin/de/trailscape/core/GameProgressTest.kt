package de.trailscape.core

import de.trailscape.core.indoor.RiderProgression
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class GameProgressTest {
    private val jersey = GameQuestsAndShop.shopCatalog.first { it.id == "kit_neon_pro" } // 2.000 Drops
    private val wheels = GameQuestsAndShop.shopCatalog.first { it.id == "wheels_60mm" } // 3.500 Drops

    private fun earned(device: String, xp: Long, drops: Long) = GameProgress().rewarded(device, xp, drops)

    @Test
    fun `ein Kauf zieht genau den Preis ab, erneutes Ausruesten ist frei`() {
        val bought = assertNotNull(earned("a", 0, 2_500).itemEquipped("a", jersey, free = false))
        assertEquals(500, bought.progression.totalDrops)
        assertEquals(bought, bought.itemEquipped("a", jersey, free = false))
        assertNull(bought.itemEquipped("a", wheels, free = false))
        assertEquals(500, assertNotNull(bought.itemEquipped("a", wheels, free = true)).progression.totalDrops)
    }

    @Test
    fun `der alte Stand kommt auf dem neuen Geraet dazu, auch bei zweimal Einspielen nur einmal`() {
        val old = assertNotNull(earned("alt", 9_000, 5_000).itemEquipped("alt", jersey, free = false))
        val local = earned("neu", 300, 400)

        val once = local.mergedWith(old, "neu")

        assertEquals(RiderProgression(totalXp = 9_300, totalDrops = 3_400), once.progression)
        assertEquals(setOf(jersey.id), once.ownedItemIds)
        assertEquals(jersey.id, once.equippedItemIds[ShopCategory.KIT])
        assertEquals(once, once.mergedWith(old, "neu"))
        // Auch dann nicht, wenn dazwischen verdient und ausgegeben wurde.
        val later = assertNotNull(once.rewarded("neu", 10, 200).itemEquipped("neu", wheels, free = false))
        assertEquals(later, later.mergedWith(old, "neu"))
    }

    @Test
    fun `eine eigene Sicherung von vor dem Kauf bringt die Drops nicht zurueck`() {
        val before = earned("a", 100, 2_500)
        val after = assertNotNull(before.itemEquipped("a", jersey, free = false))
        assertEquals(after, after.mergedWith(before, "a"))
    }

    @Test
    fun `der Import senkt nie den hiesigen Stand`() {
        // „a" hat den Stand von „b" uebernommen; „c" gab ebendiese Drops aus.
        val shared = earned("b", 50, 4_000)
        val local = GameProgress().mergedWith(shared, "a")
        val spentElsewhere = assertNotNull(GameProgress().mergedWith(shared, "c").itemEquipped("c", wheels, free = false))

        val merged = local.mergedWith(spentElsewhere, "a")

        assertEquals(4_000, merged.progression.totalDrops)
        assertEquals(merged, merged.mergedWith(spentElsewhere, "a"))
    }

    @Test
    fun `die eigene Ausruestung und eingeloeste Quests bleiben`() {
        val quest = DailyQuest("q", QuestKind.DISTANCE_KM, "", "", target = 1.0, progress = 1.0, rewardXp = 5, rewardDrops = 5)
        val local = GameProgress(ownedItemIds = setOf("eigen"), equippedItemIds = mapOf(ShopCategory.KIT to "eigen"))
        val backup = assertNotNull(earned("b", 0, 2_000).itemEquipped("b", jersey, free = false)).questClaimed("b", quest)

        val merged = local.mergedWith(backup, "a")

        assertEquals("eigen", merged.equippedItemIds[ShopCategory.KIT])
        assertEquals(setOf("eigen", jersey.id), merged.ownedItemIds)
        assertEquals(merged, merged.questClaimed("a", quest))
    }
}
