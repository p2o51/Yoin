package com.gpo.yoin.wear.data

import com.gpo.yoin.shared.wear.WearEntity
import com.gpo.yoin.shared.wear.WearTrackList
import com.gpo.yoin.shared.wear.WearTrackListRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TrackListCacheTest {

    private fun key(id: String, profile: String = "p1") = TrackListCache.Key(profile, WearEntity.ALBUM, id)

    private fun entry(id: String, at: Long) = TrackListCache.Entry(WearTrackList(WearEntity.ALBUM, id), at)

    @Test
    fun should_showAListAgainAtOnce_onlyWhileFresh() {
        val cache = TrackListCache()
        cache.put(key("a"), entry("a", 1_000))
        assertNotNull(cache.fresh(key("a"), 1_000 + WearTrackListRules.FRESH_MS - 1))
        assertNull(cache.fresh(key("a"), 1_000 + WearTrackListRules.FRESH_MS))
        // A stale one is still there to show while it is read again.
        assertNotNull(cache.get(key("a")))
    }

    @Test
    fun should_keepAccountsApart_when_theSameIdIsListed() {
        val cache = TrackListCache()
        cache.put(key("a"), entry("a", 0))
        assertNull(cache.get(key("a", profile = "p2")))
    }

    @Test
    fun should_dropTheOldestRead_when_full() {
        val cache = TrackListCache(capacity = 2)
        cache.put(key("a"), entry("a", 0))
        cache.put(key("b"), entry("b", 0))
        cache.put(key("a"), entry("a", 5)) // read again: newest now
        cache.put(key("c"), entry("c", 0))
        assertNull(cache.get(key("b")))
        assertEquals(5L, cache.get(key("a"))?.fetchedAtMs)
        assertNotNull(cache.get(key("c")))
    }
}
