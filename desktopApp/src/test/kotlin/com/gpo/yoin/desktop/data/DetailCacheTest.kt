package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class DetailCacheTest {
    private fun album(id: String) = TrackCollection(LibraryItem(id, ItemKind.ALBUM, DesktopSource.SUBSONIC, "Album $id"), emptyList())
    private fun key(id: String, kind: ItemKind = ItemKind.ALBUM) = DetailCache.Key(kind, id)

    private fun TestScope.cache(capacity: Int = 3, freshMs: Long = 1_000, now: () -> Long = { testScheduler.currentTime }) =
        DetailCache(backgroundScope, capacity, freshMs, now).also { it.switchAccount("a") }

    @Test
    fun aReadIsKeptAndAnsweredAtOnceTheNextTime() = runTest {
        val c = cache()
        var reads = 0
        val first = c.load(key("1")) { reads++; album("1") }.await()
        val second = c.load(key("1")) { reads++; album("1") }
        assertTrue(second.isCompleted, "a kept page answers without a read")
        assertSame(first, second.await())
        assertSame(first, c.peek<TrackCollection>(key("1")))
        assertEquals(1, reads)
    }

    @Test
    fun theLeastRecentlyUsedPageGoesFirst() = runTest {
        val c = cache(capacity = 3)
        for (id in listOf("1", "2", "3")) c.load(key(id)) { album(id) }.await()
        c.peek<TrackCollection>(key("1")) // 1 is used again: 2 is now the oldest
        c.load(key("4")) { album("4") }.await()
        assertEquals(3, c.size)
        assertNull(c.peek<TrackCollection>(key("2")))
        assertTrue(c.has(key("1")) && c.has(key("3")) && c.has(key("4")))
    }

    @Test
    fun oneReadPerPageAtATime() = runTest {
        val c = cache()
        val gate = CompletableDeferred<Unit>()
        var reads = 0
        val a = c.load(key("1")) { reads++; gate.await(); album("1") }
        val b = c.load(key("1")) { reads++; album("1") }
        assertTrue(c.has(key("1")), "a read under way counts as had (no second prefetch)")
        gate.complete(Unit)
        assertSame(a.await(), b.await())
        assertEquals(1, reads)
    }

    @Test
    fun aFailedReadIsNotKept() = runTest {
        val c = cache()
        val failed = c.load<TrackCollection>(key("1")) { throw LibraryException(LibraryException.Reason.UNREACHABLE, "down") }
        assertTrue(runCatching { failed.await() }.isFailure)
        assertFalse(c.has(key("1")))
        assertEquals("1", c.load(key("1")) { album("1") }.await().head.id)
    }

    @Test
    fun theWaiterLeavingDoesNotThrowTheReadAway() = runTest {
        val c = cache()
        val gate = CompletableDeferred<Unit>()
        val read = c.load(key("1")) { gate.await(); album("1") }
        val page = backgroundScope.launch { read.await() }
        settle()
        page.cancel() // the page closed (Back) while its read was on the wire
        gate.complete(Unit)
        settle()
        assertTrue(c.peek<TrackCollection>(key("1")) != null, "the read lands in the cache for Back / Forward")
    }

    @Test
    fun anotherAccountSeesNothingOfTheFirst() = runTest {
        val c = cache()
        c.load(key("1")) { album("1") }.await()
        c.rememberItem(album("1").head)
        c.switchAccount("b")
        assertEquals("b", c.accountId)
        assertNull(c.peek<TrackCollection>(key("1")))
        assertNull(c.item(DesktopSource.SUBSONIC, ItemKind.ALBUM, "1"))
        // Coming back to the first account doesn't bring its pages back either: they were forgotten.
        c.switchAccount("a")
        assertNull(c.peek<TrackCollection>(key("1")))
    }

    @Test
    fun aReadUnderWayWhenTheAccountChangesIsDroppedNotKept() = runTest {
        val c = cache()
        val gate = CompletableDeferred<Unit>()
        val read = c.load(key("1")) { gate.await(); album("1") }
        c.switchAccount("b")
        gate.complete(Unit)
        settle()
        assertTrue(read.isCancelled)
        assertNull(c.peek<TrackCollection>(key("1")))
        // Same id under the new account: a fresh read, not the old one.
        var reads = 0
        c.load(key("1")) { reads++; album("1") }.await()
        assertEquals(1, reads)
    }

    @Test
    fun theSameAccountAgainKeepsItsPages() = runTest {
        val c = cache()
        c.load(key("1")) { album("1") }.await()
        c.switchAccount("a")
        assertTrue(c.has(key("1")))
    }

    @Test
    fun clearForgetsEverything() = runTest {
        val c = cache()
        c.load(key("1")) { album("1") }.await()
        c.clear()
        assertFalse(c.has(key("1")))
        assertEquals("a", c.accountId, "a reload keeps the account")
    }

    @Test
    fun aPlaylistWriteForgetsPlaylistsOnly() = runTest {
        val c = cache(capacity = 10)
        c.load(key("p", ItemKind.PLAYLIST)) { album("p") }.await()
        c.load(key("1")) { album("1") }.await()
        c.invalidate(ItemKind.PLAYLIST)
        assertFalse(c.has(key("p", ItemKind.PLAYLIST)))
        assertTrue(c.has(key("1")))
    }

    @Test
    fun anOldPageIsStaleAndARefreshReadsItAgain() = runTest {
        var now = 0L
        val c = cache(freshMs = 1_000, now = { now })
        var reads = 0
        c.load(key("1")) { reads++; album("1") }.await()
        assertFalse(c.isStale(key("1")))
        now = 1_001
        assertTrue(c.isStale(key("1")))
        assertTrue(c.isStale(key("2")), "a page not kept is as good as stale")
        c.load(key("1"), refresh = true) { reads++; album("1") }.await()
        assertEquals(2, reads)
        assertFalse(c.isStale(key("1")))
    }

    @Test
    fun theItemAPageWasOpenedFromIsKeptForItsHead() = runTest {
        val c = cache()
        val item = album("1").head
        c.rememberItem(item)
        assertEquals(item, c.item(DesktopSource.SUBSONIC, ItemKind.ALBUM, "1"))
        assertNull(c.item(DesktopSource.SPOTIFY_CONNECT, ItemKind.ALBUM, "1"), "another service's album with the same id")
        c.rememberItem(item.copy(kind = ItemKind.SONG))
        assertNull(c.item(DesktopSource.SUBSONIC, ItemKind.SONG, "1"), "songs have no page")
    }

    /** Runs everything due, background work included (advanceUntilIdle stops at foreground idleness). */
    private fun TestScope.settle() {
        repeat(20) {
            advanceTimeBy(1_000)
            runCurrent()
        }
    }
}
