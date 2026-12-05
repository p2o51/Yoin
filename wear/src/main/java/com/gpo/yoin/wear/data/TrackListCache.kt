package com.gpo.yoin.wear.data

import com.gpo.yoin.shared.wear.WearEntity
import com.gpo.yoin.shared.wear.WearTrackList
import com.gpo.yoin.shared.wear.WearTrackListRules
import com.gpo.yoin.wear.stream.WatchTrack

/**
 * The track lists the watch read lately, kept for [WearTrackListRules.FRESH_MS] (reopening one shows it at
 * once without asking the phone or the server again) and at most [capacity] of them, the oldest read dropped
 * first. Memory only: a list is cheap to read again and may change on the phone. [queue] is the server's own
 * song list when the watch read it there (P2): a start on the watch from the list plays exactly it.
 */
class TrackListCache(private val capacity: Int = 8) {

    data class Key(val profileId: String, val entity: WearEntity, val id: String)

    data class Entry(val list: WearTrackList, val fetchedAtMs: Long, val queue: List<WatchTrack>? = null)

    private val entries = LinkedHashMap<Key, Entry>()

    /** The entry for [key], fresh or not (a stale one shows while the list is read again). */
    @Synchronized
    fun get(key: Key): Entry? = entries[key]

    @Synchronized
    fun fresh(key: Key, nowMs: Long): Entry? =
        entries[key]?.takeIf { WearTrackListRules.fresh(it.fetchedAtMs, nowMs) }

    @Synchronized
    fun put(key: Key, entry: Entry) {
        entries.remove(key)
        entries[key] = entry
        while (entries.size > capacity) entries.remove(entries.keys.first())
    }

    @Synchronized
    fun clear() = entries.clear()
}
