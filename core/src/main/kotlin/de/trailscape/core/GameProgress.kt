package de.trailscape.core

import de.trailscape.core.indoor.RiderProgression
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** Was EIN Geraet verdient und ausgegeben hat. Alle drei Zaehler wachsen nur. */
data class GameCredit(
    val xp: Long = 0L,
    val dropsEarned: Long = 0L,
    val dropsSpent: Long = 0L,
)

/**
 * Der ganze Spielstand (Indoor und Outdoor gemeinsam) — unveraenderlich, jede
 * Aenderung liefert einen neuen Stand. So laesst sie sich in einem Zug
 * speichern: Quest und Belohnung, Kauf und Preis gehoeren immer zusammen.
 *
 * XP und Drops stehen nicht als Summe, sondern je Geraet als wachsende Zaehler
 * ([credits]) — nur so laesst sich eine Sicherung sauber einspielen, siehe
 * [mergedWith].
 */
data class GameProgress(
    /** Zufaellige Geraete-ID → was dort verdient und ausgegeben wurde. */
    val credits: Map<String, GameCredit> = emptyMap(),
    val completedRoutes: Set<String> = emptySet(),
    val claimedQuestIds: Set<String> = emptySet(),
    val ownedItemIds: Set<String> = emptySet(),
    val equippedItemIds: Map<ShopCategory, String> = emptyMap(),
) {
    /** XP, verfuegbare Drops und Strecken, wie Anzeige und Shop sie brauchen. */
    val progression: RiderProgression
        get() = RiderProgression(
            totalXp = credits.values.sumOf { it.xp },
            totalDrops = credits.values.sumOf { it.dropsEarned - it.dropsSpent }.coerceAtLeast(0L),
            completedRoutes = completedRoutes,
        )

    /** Schreibt [xp], [drops] und [routes] dem Geraet [deviceId] gut; Negatives zaehlt nicht. */
    fun rewarded(deviceId: String, xp: Long, drops: Long, routes: Set<String> = emptySet()): GameProgress =
        withCredit(deviceId) {
            it.copy(xp = grow(it.xp, xp), dropsEarned = grow(it.dropsEarned, drops))
        }.copy(completedRoutes = completedRoutes + routes)

    /** Loest [quest] ein; unveraendert, wenn sie unerfuellt oder schon eingeloest ist. */
    fun questClaimed(deviceId: String, quest: DailyQuest): GameProgress =
        if (!quest.completed || quest.id in claimedQuestIds) {
            this
        } else {
            rewarded(deviceId, quest.rewardXp, quest.rewardDrops)
                .copy(claimedQuestIds = claimedQuestIds + quest.id)
        }

    /**
     * Ruestet [item] aus und kauft es vorher, wenn es weder im Besitz noch
     * ([free]) kostenlos ist. `null`, wenn die Drops nicht reichen.
     */
    fun itemEquipped(deviceId: String, item: ShopItem, free: Boolean): GameProgress? {
        val price = if (free || item.id in ownedItemIds) 0L else item.priceDrops
        if (progression.totalDrops < price) return null
        val paid = if (price > 0L) withCredit(deviceId) { it.copy(dropsSpent = grow(it.dropsSpent, price)) } else this
        return paid.copy(
            ownedItemIds = ownedItemIds + item.id,
            equippedItemIds = equippedItemIds + (item.category to item.id),
        )
    }

    /**
     * Fuehrt diesen Stand mit dem einer Sicherung ([backup]) zusammen, auf dem
     * Geraet [deviceId].
     *
     * Je Geraet und Zaehler gewinnt der hoehere Wert; Strecken, Quests und
     * Teile werden vereinigt, die eigene Ausruestung bleibt. Daraus folgt:
     *  * **Neues Geraet:** Der alte Stand kommt zum hier schon Verdienten dazu.
     *  * **Dieselbe Datei zweimal:** aendert beim zweiten Mal nichts.
     *  * **Ausgegebene Drops** kommen nicht zurueck: Eine eigene Sicherung von
     *    vor dem Kauf kennt dieselben Einnahmen, aber weniger Ausgaben — die
     *    hoeheren hiesigen gelten weiter.
     *  * **Nie weniger als vorher:** Kennt die Sicherung mehr Ausgaben als
     *    Einnahmen dieses Bestands (auf einem dritten Geraet ausgegeben), wird
     *    die Differenz hier gutgeschrieben, statt Drops abzuziehen.
     */
    fun mergedWith(backup: GameProgress, deviceId: String): GameProgress {
        val merged = GameProgress(
            credits = (credits.keys + backup.credits.keys).associateWith { id ->
                val a = credits[id] ?: GameCredit()
                val b = backup.credits[id] ?: GameCredit()
                GameCredit(
                    xp = maxOf(a.xp, b.xp),
                    dropsEarned = maxOf(a.dropsEarned, b.dropsEarned),
                    dropsSpent = maxOf(a.dropsSpent, b.dropsSpent),
                )
            },
            completedRoutes = completedRoutes + backup.completedRoutes,
            claimedQuestIds = claimedQuestIds + backup.claimedQuestIds,
            ownedItemIds = ownedItemIds + backup.ownedItemIds,
            equippedItemIds = backup.equippedItemIds.filterValues { it in backup.ownedItemIds } + equippedItemIds,
        )
        val balance = merged.credits.values.sumOf { it.dropsEarned - it.dropsSpent }
        return merged.rewarded(deviceId, xp = 0L, drops = progression.totalDrops - balance)
    }

    private fun withCredit(deviceId: String, change: (GameCredit) -> GameCredit): GameProgress {
        val before = credits[deviceId] ?: GameCredit()
        val after = change(before)
        return if (after == before) this else copy(credits = credits + (deviceId to after))
    }

    fun toJson(): JsonObject = buildJsonObject {
        put(
            "credits",
            JsonObject(
                credits.mapValues { (_, c) ->
                    buildJsonObject {
                        put("xp", c.xp)
                        put("dropsEarned", c.dropsEarned)
                        put("dropsSpent", c.dropsSpent)
                    }
                },
            ),
        )
        put("completedRoutes", strings(completedRoutes))
        put("claimedQuests", strings(claimedQuestIds))
        put("ownedItems", strings(ownedItemIds))
        put("equippedItems", JsonObject(equippedItemIds.entries.associate { it.key.name to JsonPrimitive(it.value) }))
    }

    companion object {
        /** Deckel je Zaehler: Summen laufen auch mit verfaelschten Dateien nicht ueber. */
        private const val MAX_COUNT = 1_000_000_000_000L

        private fun grow(value: Long, by: Long): Long =
            (value + by.coerceIn(0L, MAX_COUNT)).coerceAtMost(MAX_COUNT)

        private fun strings(values: Set<String>): JsonArray = buildJsonArray { values.forEach { add(JsonPrimitive(it)) } }

        /** Tolerant: Fehlendes oder Unlesbares bleibt leer. */
        fun fromJson(element: JsonElement?): GameProgress {
            val obj = element as? JsonObject ?: return GameProgress()
            fun text(el: JsonElement?): String? =
                (el as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
            fun texts(key: String): Set<String> =
                (obj[key] as? JsonArray).orEmpty().mapNotNullTo(LinkedHashSet()) { text(it) }
            return GameProgress(
                credits = (obj["credits"] as? JsonObject).orEmpty().mapNotNull { (id, el) ->
                    val credit = el as? JsonObject ?: return@mapNotNull null
                    fun count(key: String): Long =
                        ((credit[key] as? JsonPrimitive)?.longOrNull ?: 0L).coerceIn(0L, MAX_COUNT)
                    id to GameCredit(xp = count("xp"), dropsEarned = count("dropsEarned"), dropsSpent = count("dropsSpent"))
                }.toMap(),
                completedRoutes = texts("completedRoutes"),
                claimedQuestIds = texts("claimedQuests"),
                ownedItemIds = texts("ownedItems"),
                equippedItemIds = (obj["equippedItems"] as? JsonObject).orEmpty().mapNotNull { (key, el) ->
                    val category = ShopCategory.entries.firstOrNull { it.name == key } ?: return@mapNotNull null
                    text(el)?.let { category to it }
                }.toMap(),
            )
        }
    }
}
