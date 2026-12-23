package de.trailscape.app.data

import android.content.Context
import android.content.SharedPreferences
import de.trailscape.core.DailyQuest
import de.trailscape.core.GameCredit
import de.trailscape.core.GameProgress
import de.trailscape.core.ShopCategory
import de.trailscape.core.ShopItem
import de.trailscape.core.indoor.RiderProgression
import java.util.UUID
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Lokaler Speicher fuer das gemeinsame Indoor-+Outdoor-Meta-Spiel: XP, Drops,
 * absolvierte Strecken, eingeloeste Quests, gekaufte und ausgeruestete Teile
 * ([GameProgress]).
 *
 * ## Mehrere Instanzen, ein Stand
 * Jeder Aufrufer darf sich eine eigene Instanz bauen. Alle teilen sich dieselbe
 * Datei und dieselbe prozessweite Sperre ([LOCK]); geschrieben wird nur als
 * Aenderung am aktuellen Stand, nie als vorher gelesene Summe. Wer den Stand
 * anzeigt, beobachtet [progress].
 *
 * ## Ein Schreibvorgang je Aenderung
 * Der ganze Stand liegt unter EINEM Schluessel: Belohnung und Einloesung, Kauf
 * und Preis landen auch bei Prozesstod immer zusammen oder gar nicht auf der
 * Platte.
 */
class GameMetaStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private class Stored(val deviceId: String, val progress: GameProgress)

    /** Der Stand jetzt und nach jeder Aenderung, egal ueber welche Instanz. */
    val progress: Flow<GameProgress> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(Unit) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(Unit)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate().map { load() }.distinctUntilChanged()

    fun load(): GameProgress = synchronized(LOCK) { read().progress }

    fun loadProgression(): RiderProgression = load().progression

    /** Schreibt einen Zuwachs gut und liefert den Stand danach. */
    fun addReward(xp: Long, drops: Long, routes: Set<String> = emptySet()): RiderProgression =
        update { id, cur -> cur.rewarded(id, xp, drops, routes) }.progression

    fun claimedQuestIds(): Set<String> = load().claimedQuestIds

    /** Loest [quest] ein — jede hoechstens einmal. */
    fun claimQuest(quest: DailyQuest): RiderProgression =
        update { id, cur -> cur.questClaimed(id, quest) }.progression

    fun ownedItemIds(): Set<String> = load().ownedItemIds

    fun equippedItemId(category: ShopCategory): String? = load().equippedItemIds[category]

    fun isTronEquipped(): Boolean = equippedItemId(ShopCategory.SPECIAL) == TRON_ITEM_ID

    fun isUnlockedForFree(item: ShopItem, lifetimeAscentM: Double): Boolean =
        item.freeAtLifetimeAscentM != null && lifetimeAscentM >= item.freeAtLifetimeAscentM!!

    /**
     * Kauft ein Shop-Item (oder schaltet es kostenlos frei, z. B. Tron-Bike ab
     * 50.000 hm) und ruestet es direkt aus. Gibt `true` bei Erfolg zurueck.
     */
    fun buyOrEquip(item: ShopItem, lifetimeAscentM: Double): Boolean {
        var done = false
        update { id, cur ->
            val next = cur.itemEquipped(id, item, free = isUnlockedForFree(item, lifetimeAscentM))
            done = next != null
            next ?: cur
        }
        return done
    }

    fun unequipCategory(category: ShopCategory) {
        update { _, cur -> cur.copy(equippedItemIds = cur.equippedItemIds - category) }
    }

    /** Fuehrt den Spielstand einer Sicherung mit dem hiesigen zusammen, siehe [GameProgress.mergedWith]. */
    fun restore(backup: GameProgress) {
        update { id, cur -> cur.mergedWith(backup, id) }
    }

    private fun update(change: (deviceId: String, current: GameProgress) -> GameProgress): GameProgress =
        synchronized(LOCK) {
            val stored = read()
            val next = change(stored.deviceId, stored.progress)
            if (next != stored.progress) prefs.edit().putString(KEY_STATE, encode(stored.deviceId, next)).commit()
            next
        }

    /** Nur unter [LOCK]: Der erste Zugriff legt den Stand an und uebernimmt den alten. */
    private fun read(): Stored {
        prefs.getString(KEY_STATE, null)?.let(::decode)?.let { return it }
        val deviceId = UUID.randomUUID().toString()
        val stored = Stored(deviceId, legacy(deviceId))
        prefs.edit()
            .putString(KEY_STATE, encode(stored.deviceId, stored.progress))
            .remove(LEGACY_XP)
            .remove(LEGACY_DROPS)
            .remove(LEGACY_ROUTES)
            .commit()
        legacyMeta().edit().clear().apply()
        return stored
    }

    private fun legacyMeta(): SharedPreferences =
        appContext.getSharedPreferences(LEGACY_META_PREFS_NAME, Context.MODE_PRIVATE)

    /** Der Stand aelterer App-Versionen: Summen hier, Quests und Teile in einer zweiten Datei. */
    private fun legacy(deviceId: String): GameProgress {
        val meta = legacyMeta()
        val credit = GameCredit(
            xp = prefs.getLong(LEGACY_XP, 0L).coerceAtLeast(0L),
            dropsEarned = prefs.getLong(LEGACY_DROPS, 0L).coerceAtLeast(0L),
        )
        return GameProgress(
            credits = if (credit == GameCredit()) emptyMap() else mapOf(deviceId to credit),
            completedRoutes = prefs.getStringSet(LEGACY_ROUTES, null).orEmpty().toSet(),
            claimedQuestIds = meta.getStringSet(LEGACY_CLAIMED_QUESTS, null).orEmpty().toSet(),
            ownedItemIds = meta.getStringSet(LEGACY_OWNED_ITEMS, null).orEmpty().toSet(),
            equippedItemIds = ShopCategory.entries.mapNotNull { category ->
                meta.getString("equipped_${category.name}", null)?.let { category to it }
            }.toMap(),
        )
    }

    private fun encode(deviceId: String, progress: GameProgress): String = buildJsonObject {
        put("device", deviceId)
        put("game", progress.toJson())
    }.toString()

    private fun decode(raw: String): Stored? {
        val obj = runCatching { Json.parseToJsonElement(raw) }.getOrNull() as? JsonObject ?: return null
        val deviceId = (obj["device"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: return null
        return Stored(deviceId, GameProgress.fromJson(obj["game"]))
    }

    companion object {
        /** Eine Sperre fuer alle Instanzen im Prozess. */
        private val LOCK = Any()

        private const val PREFS_NAME = "trailscape.indoor.progression"
        private const val KEY_STATE = "game_state"

        private const val LEGACY_META_PREFS_NAME = "trailscape.game.meta"
        private const val LEGACY_XP = "total_xp"
        private const val LEGACY_DROPS = "total_drops"
        private const val LEGACY_ROUTES = "completed_routes"
        private const val LEGACY_CLAIMED_QUESTS = "claimed_quests"
        private const val LEGACY_OWNED_ITEMS = "owned_items"
        const val TRON_ITEM_ID = "bike_tron_neon"
    }
}
