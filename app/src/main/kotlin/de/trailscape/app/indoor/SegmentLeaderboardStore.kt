package de.trailscape.app.indoor

import de.trailscape.core.KeyValueStore
import de.trailscape.core.indoor.SegmentLeaderboard

/**
 * Persists local top-5 segment times per route/segment in [KeyValueStore]
 * without any cloud or user account dependency.
 */
object SegmentLeaderboardStore {
    const val KEY: String = "trailscape.indoor.segment_leaderboard"

    private val lock = Any()

    fun read(store: KeyValueStore): SegmentLeaderboard =
        runCatching { SegmentLeaderboard.fromJson(store.getString(KEY)) }.getOrDefault(SegmentLeaderboard())

    fun update(store: KeyValueStore, change: (SegmentLeaderboard) -> SegmentLeaderboard): SegmentLeaderboard {
        synchronized(lock) {
            val next = runCatching { change(read(store)) }.getOrNull() ?: return read(store)
            runCatching { store.setString(KEY, next.toJson()) }
            return next
        }
    }
}
