package com.gpo.yoin.data.repository

import com.gpo.yoin.data.model.LyricLine
import com.gpo.yoin.data.model.Lyrics
import com.gpo.yoin.data.model.MediaId
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shared lyrics loader: prefetch of the next queue items, in-flight dedupe, memory. */
@OptIn(ExperimentalCoroutinesApi::class)
class LyricsLoadCoordinatorTest {

    private val a = request("a")
    private val b = request("b")
    private val c = request("c")
    private val d = request("d")

    /** A fake lookup: counts calls per track, and holds a track while a gate is armed for it. */
    private class FakeFetch {
        val calls = mutableListOf<Pair<String, Boolean>>()
        val gates = mutableMapOf<String, CompletableDeferred<YoinRepository.LoadedLyrics?>>()
        val cancelled = mutableListOf<String>()
        var answer: (String) -> YoinRepository.LoadedLyrics? = { loaded(it) }

        suspend fun fetch(request: LyricsRequest, askAi: Boolean): YoinRepository.LoadedLyrics? {
            val id = request.trackId.rawId
            calls += id to askAi
            val gate = gates[id] ?: return answer(id)
            return try {
                gate.await()
            } catch (e: kotlinx.coroutines.CancellationException) {
                cancelled += id
                throw e
            }
        }

        fun callsFor(id: String) = calls.count { it.first == id }
    }

    /**
     * The loader's own scope on the test clock. Not backgroundScope: advanceUntilIdle() leaves
     * background work (the settle pause, the lookups) unrun.
     */
    private fun TestScope.loaderScope() = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))

    private fun TestScope.coordinator(
        fake: FakeFetch,
        now: () -> Long = { testScheduler.currentTime },
    ) = LyricsLoadCoordinator(
        scope = loaderScope(),
        fetch = fake::fetch,
        now = now,
        log = {},
    )

    @Test
    fun should_prefetchTheNextItemsOneAfterAnother_when_aSongStarts() = runTest {
        val fake = FakeFetch()
        fake.gates["b"] = CompletableDeferred()
        val loader = coordinator(fake)

        loader.prefetch(listOf(b, c, d), current = a.trackId)
        advanceTimeBy(LyricsLoadCoordinator.PREFETCH_SETTLE_MS - 1)
        runCurrent()
        assertTrue("nothing before the settle pause", fake.calls.isEmpty())

        advanceTimeBy(2)
        runCurrent()
        assertEquals("one provider chain at a time", listOf("b" to false), fake.calls)

        fake.gates.getValue("b").complete(loaded("b"))
        advanceUntilIdle()
        assertEquals("only the next two, in play order", listOf("b" to false, "c" to false), fake.calls)
        assertNotNull(loader.peek(b.trackId))
        assertNotNull(loader.peek(c.trackId))
        assertNull(loader.peek(d.trackId))
    }

    @Test
    fun should_loadFromMemoryWithoutALookup_when_theSongWasPrefetched() = runTest {
        val fake = FakeFetch()
        val loader = coordinator(fake)
        loader.prefetch(listOf(b), current = a.trackId)
        advanceUntilIdle()

        val result = loader.load(b, askAi = true)

        assertEquals(LyricsLoadCoordinator.Source.Memory, result.source)
        assertTrue(result.fromCache)
        assertEquals(loaded("b"), result.loaded)
        assertEquals("the prefetch was the only lookup", 1, fake.callsFor("b"))
    }

    @Test
    fun should_joinTheRunningPrefetch_when_theSongStartsBeforeItFinishes() = runTest {
        val fake = FakeFetch()
        fake.gates["b"] = CompletableDeferred()
        val loader = coordinator(fake)
        loader.prefetch(listOf(b), current = a.trackId)
        advanceUntilIdle()

        // b starts playing: the queue ahead moves on, b is now the current song.
        loader.prefetch(listOf(c), current = b.trackId)
        val shown = async { loader.load(b, askAi = true) }
        runCurrent()
        fake.gates.getValue("b").complete(loaded("b"))
        advanceUntilIdle()

        val result = shown.await()
        assertEquals(LyricsLoadCoordinator.Source.InFlight, result.source)
        assertEquals(loaded("b"), result.loaded)
        assertEquals("deduped: one lookup for b", 1, fake.callsFor("b"))
        assertTrue(fake.cancelled.isEmpty())
    }

    @Test
    fun should_shareOneLookup_when_twoScreensLoadTheSameSong() = runTest {
        val fake = FakeFetch()
        fake.gates["a"] = CompletableDeferred()
        val loader = coordinator(fake)

        val first = async { loader.load(a, askAi = true) }
        val second = async { loader.load(a, askAi = true) }
        runCurrent()
        fake.gates.getValue("a").complete(loaded("a"))
        advanceUntilIdle()

        assertEquals(loaded("a"), first.await().loaded)
        assertEquals(loaded("a"), second.await().loaded)
        assertEquals(1, fake.callsFor("a"))
    }

    @Test
    fun should_cancelThePrefetch_when_theQueueChanges() = runTest {
        val fake = FakeFetch()
        fake.gates["b"] = CompletableDeferred()
        val loader = coordinator(fake)
        loader.prefetch(listOf(b), current = a.trackId)
        advanceUntilIdle()
        assertEquals(listOf("b" to false), fake.calls)

        // The user replaced what comes next: b is no longer wanted by anyone.
        loader.prefetch(listOf(d), current = a.trackId)
        advanceUntilIdle()

        assertEquals(listOf("b"), fake.cancelled)
        assertEquals(listOf("b" to false, "d" to false), fake.calls)
        assertNull(loader.peek(b.trackId))
        assertNotNull(loader.peek(d.trackId))
    }

    @Test
    fun should_fetchNothing_when_theQueueChangesDuringTheSettlePause() = runTest {
        val fake = FakeFetch()
        val loader = coordinator(fake)
        loader.prefetch(listOf(b), current = a.trackId)
        advanceTimeBy(LyricsLoadCoordinator.PREFETCH_SETTLE_MS / 2)
        loader.prefetch(listOf(c), current = a.trackId)
        advanceUntilIdle()

        assertEquals(listOf("c" to false), fake.calls)
    }

    @Test
    fun should_keepTheLookupAlive_when_aWaiterLeavesButThePrefetchStillWantsIt() = runTest {
        val fake = FakeFetch()
        fake.gates["b"] = CompletableDeferred()
        val loader = coordinator(fake)
        loader.prefetch(listOf(b), current = a.trackId)
        advanceUntilIdle()

        val impatient = async { loader.load(b, askAi = true) }
        runCurrent()
        impatient.cancel()
        runCurrent()
        fake.gates.getValue("b").complete(loaded("b"))
        advanceUntilIdle()

        assertTrue(fake.cancelled.isEmpty())
        assertNotNull(loader.peek(b.trackId))
    }

    @Test
    fun should_stopTheLookup_when_theOnlyWaiterLeaves() = runTest {
        val fake = FakeFetch()
        fake.gates["a"] = CompletableDeferred()
        val loader = coordinator(fake)

        val shown = async { loader.load(a, askAi = true) }
        runCurrent()
        shown.cancel()
        advanceUntilIdle()

        assertEquals(listOf("a"), fake.cancelled)
    }

    @Test
    fun should_runTheFullLookup_when_theJoinedPrefetchFoundNothing() = runTest {
        val fake = FakeFetch()
        val gate = CompletableDeferred<YoinRepository.LoadedLyrics?>()
        fake.gates["b"] = gate
        val loader = coordinator(fake)
        loader.prefetch(listOf(b), current = a.trackId)
        advanceUntilIdle()

        val shown = async { loader.load(b, askAi = true) }
        runCurrent()
        // The prefetch (no AI) misses; the song's own load still owes the AI fallback.
        fake.gates.remove("b")
        gate.complete(null)
        advanceUntilIdle()

        assertEquals(listOf("b" to false, "b" to true), fake.calls)
        assertEquals(loaded("b"), shown.await().loaded)
        assertNotNull(loader.peek(b.trackId))
    }

    @Test
    fun should_notAskProvidersAgain_when_aRecentPrefetchFoundNothing() = runTest {
        var clock = 0L
        val fake = FakeFetch()
        fake.answer = { null }
        val loader = coordinator(fake, now = { clock })
        loader.prefetch(listOf(b), current = a.trackId)
        advanceUntilIdle()
        loader.prefetch(emptyList(), current = a.trackId)
        loader.prefetch(listOf(b), current = a.trackId)
        advanceUntilIdle()
        assertEquals(1, fake.callsFor("b"))

        clock += LyricsLoadCoordinator.MISS_RETRY_MS
        loader.prefetch(emptyList(), current = a.trackId)
        loader.prefetch(listOf(b), current = a.trackId)
        advanceUntilIdle()
        assertEquals(2, fake.callsFor("b"))
    }

    @Test
    fun should_retryThePrefetchWithBackoff_when_theLookupThrows() = runTest {
        val fake = FakeFetch()
        var failures = 1
        fake.answer = { id -> if (failures-- > 0) throw IOException("offline") else loaded(id) }
        val loader = coordinator(fake)
        loader.prefetch(listOf(b), current = a.trackId)
        advanceTimeBy(LyricsLoadCoordinator.PREFETCH_SETTLE_MS + 1)
        runCurrent()
        assertNull(loader.peek(b.trackId))

        advanceTimeBy(LyricsLoadCoordinator.PREFETCH_RETRY_MS)
        runCurrent()
        assertNotNull(loader.peek(b.trackId))
        assertEquals(2, fake.callsFor("b"))
    }

    @Test
    fun should_dropTheSong_when_itsLyricsAreReplacedByHand() = runTest {
        val fake = FakeFetch()
        val loader = coordinator(fake)
        loader.prefetch(listOf(b), current = a.trackId)
        advanceUntilIdle()

        loader.forget(b.trackId)

        assertNull(loader.peek(b.trackId))
        assertEquals(LyricsLoadCoordinator.Source.Fetched, loader.load(b, askAi = true).source)
    }

    @Test
    fun should_clearMemory_when_theAccountChanges() = runTest {
        var profile = "one"
        val fake = FakeFetch()
        val loader = LyricsLoadCoordinator(
            scope = loaderScope(),
            fetch = fake::fetch,
            profileKey = { profile },
            log = {},
        )
        loader.prefetch(listOf(b), current = a.trackId)
        advanceUntilIdle()
        assertNotNull(loader.peek(b.trackId))

        profile = "two"

        assertNull(loader.peek(b.trackId))
    }

    @Test
    fun should_skipTheCurrentSongAndDuplicates_when_planningThePrefetch() = runTest {
        val fake = FakeFetch()
        val loader = coordinator(fake)
        loader.prefetch(listOf(a, b, b, c), current = a.trackId)
        advanceUntilIdle()

        assertEquals(listOf("b" to false, "c" to false), fake.calls)
    }

    // ── Source order ─────────────────────────────────────────────────────────

    @Test
    fun should_keepShowingButLookUpAgain_when_theSourceOrderChanges() = runTest {
        val fake = FakeFetch()
        val loader = coordinator(fake)
        loader.load(a, askAi = true)
        fake.answer = { loaded(it).copy(providerName = "lrclib") }

        loader.onSourceOrderChanged { it.providerName == "qq" }

        assertEquals("still there to show", loaded("a"), loader.peek(a.trackId))
        assertFalse(loader.isCurrent(a.trackId))
        assertEquals("nothing is fetched by the change itself", 1, fake.callsFor("a"))
        assertEquals("lrclib", loader.load(a, askAi = true).loaded?.providerName)
        assertTrue(loader.isCurrent(a.trackId))
        assertEquals(LyricsLoadCoordinator.Source.Memory, loader.load(a, askAi = true).source)
    }

    @Test
    fun should_leaveLyricsAlone_when_theyDontDependOnTheOrder() = runTest {
        val fake = FakeFetch()
        fake.answer = { loaded(it).copy(userChosen = true) }
        val loader = coordinator(fake)
        loader.load(a, askAi = true)

        loader.onSourceOrderChanged { !it.userChosen }

        assertTrue(loader.isCurrent(a.trackId))
        loader.load(a, askAi = true)
        assertEquals(1, fake.callsFor("a"))
    }

    @Test
    fun should_startTheLookupOver_when_theOrderChangesWhileItRuns() = runTest {
        val fake = FakeFetch()
        fake.gates["a"] = CompletableDeferred()
        val loader = coordinator(fake)
        val waiting = async { loader.load(a, askAi = true) }
        runCurrent()
        assertEquals(1, fake.callsFor("a"))
        fake.gates.clear()

        loader.onSourceOrderChanged { true }
        advanceUntilIdle()

        assertEquals("the old lookup is stopped", listOf("a"), fake.cancelled)
        assertEquals(loaded("a"), waiting.await().loaded)
        assertEquals(2, fake.callsFor("a"))
        assertTrue(loader.isCurrent(a.trackId))
    }

    @Test
    fun should_prefetchTheUpcomingSongsAgain_when_theOrderChanges() = runTest {
        val fake = FakeFetch()
        val loader = coordinator(fake)
        loader.prefetch(listOf(b, c), current = a.trackId)
        advanceUntilIdle()
        fake.answer = { loaded(it).copy(providerName = "lrclib") }

        // Two drops in a row are one round of lookups: the settle pause holds the first.
        loader.onSourceOrderChanged { true }
        loader.onSourceOrderChanged { true }
        advanceUntilIdle()

        assertEquals("lrclib", loader.peek(b.trackId)?.providerName)
        assertEquals("lrclib", loader.peek(c.trackId)?.providerName)
        assertEquals("the next two only", listOf("b", "c", "b", "c"), fake.calls.map { it.first })
    }

    private companion object {
        fun request(id: String) = LyricsRequest(
            trackId = MediaId.spotify(id),
            title = "Song $id",
            artist = "Artist",
            durationMs = 200_000L,
        )

        fun loaded(id: String) = YoinRepository.LoadedLyrics(
            lyrics = Lyrics.Synced(listOf(LyricLine(startMs = 1_000L, text = "$id line"))),
            providerName = "qq",
            providerSongId = id,
        )
    }
}
