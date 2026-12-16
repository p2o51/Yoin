package com.gpo.yoin.data.shareelsewhere

import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.shared.openin.YoinMusicLinkService.AmazonMusic
import com.gpo.yoin.shared.openin.YoinMusicLinkService.AppleMusic
import com.gpo.yoin.shared.openin.YoinMusicLinkService.NetEaseMusic
import com.gpo.yoin.shared.openin.YoinMusicLinkService.QQMusic
import com.gpo.yoin.shared.openin.YoinMusicLinkService.Qobuz
import com.gpo.yoin.shared.openin.YoinMusicLinkService.Spotify
import com.gpo.yoin.shared.openin.YoinMusicLinkService.Tidal
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ShareElsewhereSessionTest {

    private val spotifySubject = ShareSubject(
        kind = ShareKind.Track,
        title = "夜に駆ける",
        artist = "YOASOBI",
        durationSec = 261,
        isrc = "JPP301900716",
        sourceName = "Spotify",
        sourceService = Spotify.name,
        sourceUrl = "https://open.spotify.com/track/3dPtXHP0oXQ4HCWHsOA9js",
    )

    private fun candidate(service: YoinMusicLinkService, title: String = "夜に駆ける", isrc: String? = null, url: String? = null) =
        ShareCandidate(service, ShareKind.Track, title, "YOASOBI", url ?: "https://${service.name}/$title", durationSec = 261, isrc = isrc)

    /** A searcher whose answers the test hands out one by one. */
    private class FakeSearcher(
        private val searchable: Set<YoinMusicLinkService>,
    ) : ShareElsewhereSearcher {
        val pending = mutableMapOf<YoinMusicLinkService, CompletableDeferred<List<ShareCandidate>>>()
        val calls = mutableListOf<Pair<YoinMusicLinkService, String>>()
        val described = mutableListOf<String>()

        fun answer(service: YoinMusicLinkService, results: List<ShareCandidate>) = pending.getValue(service).complete(results)
        fun fail(service: YoinMusicLinkService, error: Throwable) = pending.getValue(service).completeExceptionally(error)

        override fun canSearch(service: YoinMusicLinkService, kind: ShareKind) = service in searchable

        override suspend fun search(service: YoinMusicLinkService, subject: ShareSubject, query: String): List<ShareCandidate> {
            calls += service to query
            val deferred = CompletableDeferred<List<ShareCandidate>>()
            pending[service] = deferred
            return deferred.await()
        }

        override suspend fun describe(service: YoinMusicLinkService, kind: ShareKind, url: String): ShareCandidate? {
            described += url
            return ShareCandidate(service, kind, "夜に駆ける", "YOASOBI", url, artworkUrl = "https://art/$url")
        }
    }

    private class FakeAggregate(private val answer: suspend (String) -> AggregateLinks?) : AggregateLinkClient {
        val asked = mutableListOf<String>()
        override suspend fun links(sourceUrl: String, kind: ShareKind, region: String): AggregateLinks? {
            asked += sourceUrl
            return answer(sourceUrl)
        }
    }

    private fun TestScope.session(
        subject: ShareSubject,
        services: List<YoinMusicLinkService>,
        searcher: ShareElsewhereSearcher,
        aggregate: AggregateLinkClient?,
        friends: Set<YoinMusicLinkService> = emptySet(),
    ) = ShareElsewhereSession(subject, services, searcher, aggregate, backgroundScope, region = "JP", friends = friends)

    private fun ShareElsewhereState.result(service: YoinMusicLinkService) = slots.first { it.service == service }.result

    @Test
    fun should_fillEachServiceAsItAnswers_when_searchesReturnAtDifferentTimes() = runTest {
        val searcher = FakeSearcher(setOf(AppleMusic, QQMusic))
        val aggregate = FakeAggregate { AggregateLinks("https://song.link/s/3dPt", mapOf("tidal" to "https://listen.tidal.com/track/1")) }
        val session = session(spotifySubject, listOf(AppleMusic, QQMusic, Tidal, Qobuz), searcher, aggregate)

        assertEquals(SharePhase.Loading, session.state.value.phase)
        // Yoin can't search TIDAL or Qobuz: their own search pages from the first frame (rows under the tiles).
        assertTrue(session.state.value.result(Tidal) is ServiceResult.SearchOnWeb)
        assertTrue(session.state.value.result(Qobuz) is ServiceResult.SearchOnWeb)
        session.start()
        runCurrent()

        // song.link answered at once: its page is the banner's; TIDAL's row stays as it was, its link never read.
        assertEquals(AggregateState.Ready("https://song.link/s/3dPt", 1), session.state.value.aggregate)
        assertTrue(session.state.value.result(Tidal) is ServiceResult.SearchOnWeb)
        assertTrue(searcher.described.isEmpty())
        assertEquals(listOf(AppleMusic, QQMusic), searcher.calls.map { it.first })
        assertEquals(ServiceResult.Loading, session.state.value.result(AppleMusic))
        // No searched service has answered yet: the rows don't count.
        assertEquals(SharePhase.Loading, session.state.value.phase)

        searcher.answer(AppleMusic, listOf(candidate(AppleMusic, isrc = "JPP301900716")))
        runCurrent()
        val apple = session.state.value.result(AppleMusic) as ServiceResult.Found
        assertEquals(ShareMatch.SameRecording, apple.candidates.first().match)
        assertEquals(SharePhase.Partial, session.state.value.phase)

        searcher.answer(QQMusic, emptyList())
        runCurrent()
        assertEquals(ServiceResult.Empty, session.state.value.result(QQMusic))
        assertEquals(SharePhase.Done, session.state.value.phase)
        assertEquals(listOf(QQMusic), session.state.value.empty)
        assertEquals(listOf(Tidal, Qobuz), session.state.value.webOnly.map { it.service })
        assertEquals(listOf(Tidal, Qobuz), session.state.value.rows.map { it.service })
    }

    @Test
    fun should_retryOneServiceOnly_when_itFailed() = runTest {
        val searcher = FakeSearcher(setOf(AppleMusic, NetEaseMusic))
        val session = session(spotifySubject, listOf(AppleMusic, NetEaseMusic), searcher, aggregate = null)
        session.start()
        runCurrent()
        searcher.answer(AppleMusic, listOf(candidate(AppleMusic)))
        searcher.fail(NetEaseMusic, IOException("offline"))
        runCurrent()
        assertEquals(ServiceResult.Failed(ShareFailure.Network), session.state.value.result(NetEaseMusic))

        session.retry(NetEaseMusic)
        runCurrent()
        assertEquals(ServiceResult.Loading, session.state.value.result(NetEaseMusic))
        assertTrue(session.state.value.result(AppleMusic) is ServiceResult.Found)
        searcher.answer(NetEaseMusic, listOf(candidate(NetEaseMusic)))
        runCurrent()
        assertTrue(session.state.value.result(NetEaseMusic) is ServiceResult.Found)
        assertEquals(2, searcher.calls.count { it.first == NetEaseMusic })
        assertEquals(1, searcher.calls.count { it.first == AppleMusic })
    }

    @Test
    fun should_failWithTimeout_when_serviceNeverAnswers() = runTest {
        val searcher = object : ShareElsewhereSearcher {
            override fun canSearch(service: YoinMusicLinkService, kind: ShareKind) = true
            override suspend fun search(service: YoinMusicLinkService, subject: ShareSubject, query: String): List<ShareCandidate> =
                awaitCancellation()
            override suspend fun describe(service: YoinMusicLinkService, kind: ShareKind, url: String): ShareCandidate? = null
        }
        val session = session(spotifySubject, listOf(QQMusic), searcher, aggregate = null)
        session.start()
        advanceTimeBy(ShareElsewhereSession.SERVICE_TIMEOUT_MS + 1)
        runCurrent()
        assertEquals(ServiceResult.Failed(ShareFailure.Timeout), session.state.value.result(QQMusic))
    }

    @Test
    fun should_reportRateLimit_when_serviceAnswers429() = runTest {
        val searcher = FakeSearcher(setOf(QQMusic))
        val session = session(spotifySubject, listOf(QQMusic), searcher, aggregate = null)
        session.start()
        runCurrent()
        searcher.fail(QQMusic, ShareRateLimitedException())
        runCurrent()
        assertEquals(ServiceResult.Failed(ShareFailure.RateLimited), session.state.value.result(QQMusic))
    }

    @Test
    fun should_searchEveryServiceAgainAndHideAggregate_when_queryEdited() = runTest {
        val searcher = FakeSearcher(setOf(AppleMusic, QQMusic))
        val aggregate = FakeAggregate { AggregateLinks("https://song.link/s/3dPt", emptyMap()) }
        val session = session(spotifySubject, listOf(AppleMusic, QQMusic, Tidal), searcher, aggregate)
        session.start()
        runCurrent()
        searcher.answer(AppleMusic, listOf(candidate(AppleMusic)))
        searcher.answer(QQMusic, listOf(candidate(QQMusic)))
        runCurrent()
        assertTrue(session.state.value.aggregateCard != null)

        session.search("Into The Night YOASOBI")
        runCurrent()
        val state = session.state.value
        assertTrue(state.queryEdited)
        assertNull(state.aggregateCard)
        assertEquals(ServiceResult.Loading, state.result(AppleMusic))
        // A service Yoin can't search gets its own search page for the new words, not song.link's old link.
        val tidal = state.result(Tidal) as ServiceResult.SearchOnWeb
        assertTrue(tidal.url.contains("Into%20The%20Night"))
        assertEquals("Into The Night YOASOBI", searcher.calls.last().second)
    }

    @Test
    fun should_ignoreStaleAnswer_when_queryChangedMeanwhile() = runTest {
        val searcher = FakeSearcher(setOf(QQMusic))
        val session = session(spotifySubject, listOf(QQMusic), searcher, aggregate = null)
        session.start()
        runCurrent()
        val first = searcher.pending.getValue(QQMusic)
        session.search("First Love")
        runCurrent()
        first.complete(listOf(candidate(QQMusic, title = "stale")))
        runCurrent()
        assertEquals(ServiceResult.Loading, session.state.value.result(QQMusic))
    }

    @Test
    fun should_seedSongLinkFromSameRecording_when_subjectHasNoLink() = runTest {
        val library = spotifySubject.copy(sourceName = "Lyra", sourceService = null, sourceUrl = null)
        val searcher = FakeSearcher(setOf(AppleMusic, QQMusic))
        val aggregate = FakeAggregate { url -> AggregateLinks("https://song.link/i/1", mapOf("tidal" to "https://listen.tidal.com/track/9")) }
        val session = session(library, listOf(AppleMusic, QQMusic, Tidal), searcher, aggregate)
        session.start()
        runCurrent()
        assertEquals(AggregateState.Loading, session.state.value.aggregate)
        assertTrue(aggregate.asked.isEmpty())

        searcher.answer(AppleMusic, listOf(candidate(AppleMusic, isrc = "JPP301900716", url = "https://music.apple.com/jp/song/1")))
        runCurrent()
        assertEquals(listOf("https://music.apple.com/jp/song/1"), aggregate.asked)
        assertTrue(session.state.value.aggregate is AggregateState.Ready)
        // TIDAL is a "去平台里搜" row: song.link's page carries it, its own link isn't read.
        assertTrue(session.state.value.result(Tidal) is ServiceResult.SearchOnWeb)
    }

    @Test
    fun should_giveUpOnSongLink_when_noSeedServiceFindsTheRecording() = runTest {
        val library = spotifySubject.copy(sourceService = null, sourceUrl = null)
        val searcher = FakeSearcher(setOf(AppleMusic))
        val aggregate = FakeAggregate { error("never asked") }
        val session = session(library, listOf(AppleMusic, Tidal), searcher, aggregate)
        session.start()
        runCurrent()
        searcher.answer(AppleMusic, emptyList())
        runCurrent()
        assertEquals(AggregateState.Unavailable, session.state.value.aggregate)
        assertTrue(session.state.value.result(Tidal) is ServiceResult.SearchOnWeb)
        assertTrue(aggregate.asked.isEmpty())
        assertEquals(SharePhase.Done, session.state.value.phase)
    }

    @Test
    fun should_keepOfflineSongLinkPage_when_readFails() = runTest {
        val aggregate = FakeAggregate { throw IOException("401") }
        val session = session(spotifySubject, listOf(Tidal), FakeSearcher(emptySet()), aggregate)
        session.start()
        runCurrent()
        assertEquals(AggregateState.Ready("https://song.link/s/3dPtXHP0oXQ4HCWHsOA9js", null), session.state.value.aggregate)
        assertTrue(session.state.value.result(Tidal) is ServiceResult.SearchOnWeb)
    }

    @Test
    fun should_skipSongLink_when_sharingAnArtist() = runTest {
        val artist = ShareSubject(kind = ShareKind.Artist, title = "YOASOBI", sourceUrl = "https://open.spotify.com/artist/64t")
        val aggregate = FakeAggregate { error("never asked") }
        val session = session(artist, listOf(AmazonMusic), FakeSearcher(emptySet()), aggregate)
        assertEquals(AggregateState.Unavailable, session.state.value.aggregate)
        session.start()
        runCurrent()
        assertTrue(aggregate.asked.isEmpty())
        assertTrue(session.state.value.result(AmazonMusic) is ServiceResult.SearchOnWeb)
    }

    @Test
    fun should_reportNothingFound_when_everyServiceIsEmpty() = runTest {
        val library = spotifySubject.copy(sourceService = null, sourceUrl = null)
        val searcher = FakeSearcher(setOf(AppleMusic, QQMusic))
        val session = session(library, listOf(AppleMusic, QQMusic, Qobuz), searcher, aggregate = null)
        session.start()
        runCurrent()
        assertFalse(session.state.value.nothingFound)
        searcher.answer(AppleMusic, emptyList())
        searcher.answer(QQMusic, emptyList())
        runCurrent()
        assertTrue(session.state.value.nothingFound)
    }

    @Test
    fun should_leaveOutSubjectsOwnAndSwitchedOffServices() {
        val services = ShareElsewhereServices.forSubject(spotifySubject, setOf(Spotify, AppleMusic, QQMusic, Tidal))
        assertEquals(listOf(AppleMusic, QQMusic, Tidal), services)
    }

    @Test
    fun should_researchOneServiceAndKeepCardUntilPicked_when_cardSearchUsed() = runTest {
        val searcher = FakeSearcher(setOf(AppleMusic, QQMusic))
        val session = session(spotifySubject, listOf(AppleMusic, QQMusic), searcher, aggregate = null)
        session.start()
        runCurrent()
        searcher.answer(AppleMusic, listOf(candidate(AppleMusic)))
        searcher.answer(QQMusic, listOf(candidate(QQMusic, title = "夜に駆ける (伴奏)")))
        runCurrent()
        assertEquals("夜に駆ける (伴奏)", session.state.value.shown(QQMusic)?.title)

        session.searchService(QQMusic, "夜に駆ける YOASOBI THE BOOK")
        runCurrent()
        assertEquals(ServiceResult.Loading, session.state.value.result(QQMusic))
        assertTrue(session.state.value.result(AppleMusic) is ServiceResult.Found)
        assertEquals("夜に駆ける YOASOBI THE BOOK", searcher.calls.last().second)
        assertEquals("夜に駆ける YOASOBI THE BOOK", session.state.value.queryFor(QQMusic))
        assertFalse(session.state.value.queryEdited)

        val better = candidate(QQMusic, title = "夜に駆ける", url = "https://y.qq.com/n/ryqq/songDetail/better")
        searcher.answer(QQMusic, listOf(better))
        runCurrent()
        session.pick(QQMusic, better)
        assertEquals(better.url, session.state.value.shown(QQMusic)?.url)
    }

    @Test
    fun should_keepTheServiceOrder_whateverAnswersFirst() = runTest {
        val services = listOf(AppleMusic, QQMusic, NetEaseMusic, Qobuz)
        val searcher = FakeSearcher(setOf(AppleMusic, QQMusic, NetEaseMusic))
        val session = session(spotifySubject, services, searcher, aggregate = null)
        session.start()
        runCurrent()
        // Every tile is there from the start, in the listener's order, and stays in it as answers come in.
        assertEquals(services, session.state.value.cards.map { it.service })
        searcher.answer(NetEaseMusic, listOf(candidate(NetEaseMusic)))
        runCurrent()
        assertEquals(services, session.state.value.cards.map { it.service })
        searcher.fail(AppleMusic, IOException("offline"))
        runCurrent()
        assertEquals(services, session.state.value.cards.map { it.service })
        searcher.answer(QQMusic, emptyList())
        runCurrent()
        // Found nothing, or can't be searched: still a tile, still in its place.
        assertEquals(ServiceResult.Empty, session.state.value.result(QQMusic))
        assertTrue(session.state.value.result(Qobuz) is ServiceResult.SearchOnWeb)
        assertEquals(services, session.state.value.cards.map { it.service })
    }

    @Test
    fun should_placeUnsearchableServicesLast_fromTheFirstFrame() = runTest {
        // The listener's order (friends' apps first, as forSubject gives it) puts TIDAL and Qobuz ahead of searchable ones.
        val services = listOf(Tidal, QQMusic, Qobuz, AppleMusic, NetEaseMusic)
        val searcher = FakeSearcher(setOf(AppleMusic, QQMusic, NetEaseMusic))
        val link = CompletableDeferred<AggregateLinks?>()
        val session = session(spotifySubject, services, searcher, FakeAggregate { link.await() }, friends = setOf(Tidal, QQMusic))
        val expected = listOf(QQMusic, AppleMusic, NetEaseMusic, Tidal, Qobuz)

        // Before anything is searched: Yoin can't search TIDAL or Qobuz, so they are already rows at the bottom,
        // each already offering its own search; the searchable tiles wait for their answers.
        val first = session.state.value
        assertEquals(setOf(Tidal, Qobuz), first.unsearchable)
        assertEquals(expected, first.cards.map { it.service })
        assertEquals(listOf(QQMusic, AppleMusic, NetEaseMusic), first.tiles.map { it.service })
        assertEquals(listOf(Tidal, Qobuz), first.rows.map { it.service })
        assertTrue(first.rows.all { it.result is ServiceResult.SearchOnWeb })
        assertTrue(first.tiles.all { it.result == ServiceResult.Loading })
        assertEquals(SharePhase.Loading, first.phase)
        session.start()
        runCurrent()
        assertEquals(first.rows, session.state.value.rows)

        // song.link lists TIDAL: the rows don't change at all.
        link.complete(AggregateLinks("https://song.link/s/3dPt", mapOf("tidal" to "https://listen.tidal.com/track/1")))
        runCurrent()
        assertEquals(first.rows, session.state.value.rows)
        assertEquals(expected, session.state.value.cards.map { it.service })

        searcher.answer(NetEaseMusic, listOf(candidate(NetEaseMusic)))
        runCurrent()
        assertEquals(expected, session.state.value.cards.map { it.service })
        searcher.answer(QQMusic, emptyList())
        searcher.fail(AppleMusic, IOException("offline"))
        runCurrent()
        assertEquals(SharePhase.Done, session.state.value.phase)
        assertEquals(expected, session.state.value.cards.map { it.service })
        assertEquals(first.rows, session.state.value.rows)

        // A new search: every searchable tile reloads, the rows search the new words at once; still in place.
        session.search("Into The Night")
        assertTrue((session.state.value.result(Tidal) as ServiceResult.SearchOnWeb).url.contains("Into%20The%20Night"))
        runCurrent()
        assertEquals(expected, session.state.value.cards.map { it.service })
        assertFalse(searcher.calls.any { it.first == Tidal || it.first == Qobuz })
    }

    @Test
    fun should_orderTilesByServiceOrderAlone_forEveryArrivalOrder() {
        val services = listOf(Tidal, AppleMusic, QQMusic, NetEaseMusic, YoinMusicLinkService.Deezer)
        val answers: Map<YoinMusicLinkService, ServiceResult> = mapOf(
            AppleMusic to ServiceResult.Found(listOf(candidate(AppleMusic))),
            QQMusic to ServiceResult.Empty,
            NetEaseMusic to ServiceResult.Failed(ShareFailure.Timeout),
            YoinMusicLinkService.Deezer to ServiceResult.Found(listOf(candidate(YoinMusicLinkService.Deezer))),
            Tidal to ServiceResult.SearchOnWeb("https://tidal.com/search?q=x"),
        )
        // TIDAL can't be searched: last, even as a friend's app; the searchable ones keep the listener's order.
        listOf(
            emptySet<YoinMusicLinkService>() to listOf(AppleMusic, QQMusic, NetEaseMusic, YoinMusicLinkService.Deezer, Tidal),
            setOf(NetEaseMusic, Tidal) to listOf(NetEaseMusic, AppleMusic, QQMusic, YoinMusicLinkService.Deezer, Tidal),
        ).forEach { (friends, expected) ->
            permutations(services).forEach { arrival ->
                var state = ShareElsewhereState(
                    subject = spotifySubject,
                    query = spotifySubject.defaultQuery,
                    slots = services.map { ServiceSlot(it, ServiceResult.Loading) },
                    aggregate = AggregateState.Unavailable,
                    friends = friends,
                    unsearchable = setOf(Tidal),
                )
                assertEquals(expected, state.cards.map { it.service })
                arrival.forEach { service ->
                    state = state.copy(slots = state.slots.map { if (it.service == service) it.copy(result = answers.getValue(service)) else it })
                    assertEquals("after $service in $arrival", expected, state.cards.map { it.service })
                }
            }
        }
    }

    @Test
    fun should_keepUnsearchableServicesInTheirOwnOrder_atTheBottom() {
        val services = listOf(YoinMusicLinkService.LineMusic, AppleMusic, Qobuz, QQMusic, AmazonMusic)
        val state = ShareElsewhereState(
            subject = spotifySubject,
            query = spotifySubject.defaultQuery,
            slots = services.map { ServiceSlot(it, ServiceResult.Loading) },
            aggregate = AggregateState.Unavailable,
            unsearchable = setOf(YoinMusicLinkService.LineMusic, Qobuz, AmazonMusic),
        )
        assertEquals(
            listOf(AppleMusic, QQMusic, YoinMusicLinkService.LineMusic, Qobuz, AmazonMusic),
            state.cards.map { it.service },
        )
    }

    private fun <T> permutations(items: List<T>): List<List<T>> =
        if (items.size <= 1) listOf(items) else items.flatMap { head -> permutations(items - head).map { listOf(head) + it } }
}
