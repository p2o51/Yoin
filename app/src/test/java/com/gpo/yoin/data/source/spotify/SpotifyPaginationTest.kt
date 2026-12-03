package com.gpo.yoin.data.source.spotify

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpotifyPaginationTest {

    private fun pageUrl(offset: Int): HttpUrl = "https://api.spotify.com/v1/items?offset=$offset".toHttpUrl()

    @Test
    fun should_followSequentialNextLinksAndCapAtMaxItems_when_collectingOffsetPages() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val requestedOffsets = mutableListOf<Int>()
        val pages = mapOf(
            0 to SpotifyPagingObject(items = listOf("a", "b"), next = pageUrl(2).toString()),
            2 to SpotifyPagingObject(items = listOf("c", "d"), next = pageUrl(4).toString()),
            4 to SpotifyPagingObject(items = listOf("e", "f"), next = null),
        )

        val result = collectOffsetPages(
            initialUrl = pageUrl(0),
            maxItems = 3,
            fetchPage = { url ->
                val offset = url.queryParameter("offset")!!.toInt()
                requestedOffsets += offset
                pages.getValue(offset)
            },
            dispatcher = dispatcher,
        )

        assertEquals(listOf("a", "b", "c"), result)
        assertEquals(listOf(0, 2), requestedOffsets)
    }

    @Test
    fun should_returnEmptyListWithoutFetching_when_offsetMaxItemsIsZero() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var calls = 0

        val result = collectOffsetPages<String>(
            initialUrl = pageUrl(0),
            maxItems = 0,
            fetchPage = {
                calls++
                SpotifyPagingObject(items = listOf("x"))
            },
            dispatcher = dispatcher,
        )

        assertTrue(result.isEmpty())
        assertEquals(0, calls)
    }

    @Test
    fun should_reuseEmbeddedFirstPageWithoutFetching_when_firstPageHasNoNext() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var calls = 0
        val embedded = SpotifyPagingObject(items = listOf("a", "b"), limit = 50, total = 2, next = null)

        val result = collectOffsetPagesConcurrently(
            firstPage = embedded,
            pageUrl = ::pageUrl,
            pageSize = 50,
            maxItems = 100,
            fetchPage = {
                calls++
                error("should not fetch")
            },
            dispatcher = dispatcher,
        )

        assertEquals(listOf("a", "b"), result)
        assertEquals(0, calls)
    }

    @Test
    fun should_fetchFirstPage_when_embeddedStubLacksLimitAndItems() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val requestedOffsets = mutableListOf<Int>()
        val stub = SpotifyPagingObject<String>(items = emptyList(), total = 2, limit = null, next = null)

        val result = collectOffsetPagesConcurrently(
            firstPage = stub,
            pageUrl = ::pageUrl,
            pageSize = 50,
            maxItems = 10,
            fetchPage = { url ->
                requestedOffsets += url.queryParameter("offset")!!.toInt()
                SpotifyPagingObject(items = listOf("fetched-1", "fetched-2"), total = 2, limit = 50, next = null)
            },
            dispatcher = dispatcher,
        )

        assertEquals(listOf("fetched-1", "fetched-2"), result)
        assertEquals(listOf(0), requestedOffsets)
    }

    @Test
    fun should_fetchRemainingOffsetsConcurrentlyInOrder_when_totalIsKnown() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val startedOffsets = CopyOnWriteArrayList<Int>()
        val first = SpotifyPagingObject(
            items = listOf("i0", "i1"),
            total = 8,
            limit = 2,
            next = pageUrl(2).toString(),
        )

        val result = collectOffsetPagesConcurrently(
            firstPage = first,
            pageUrl = ::pageUrl,
            pageSize = 3,
            maxItems = 7,
            fetchPage = { url ->
                val offset = url.queryParameter("offset")!!.toInt()
                startedOffsets += offset
                // Complete later offset faster to verify output preserves logical offset order.
                delay(if (offset == 2) 50L else 10L)
                val items = when (offset) {
                    2 -> listOf("i2", "i3", "i4")
                    5 -> listOf("i5", "i6", "i7")
                    else -> error("unexpected offset $offset")
                }
                SpotifyPagingObject(items = items, total = 8, limit = 3, offset = offset)
            },
            dispatcher = dispatcher,
        )

        assertEquals(listOf("i0", "i1", "i2", "i3", "i4", "i5", "i6"), result)
        assertEquals(setOf(2, 5), startedOffsets.toSet())
    }

    @Test
    fun should_fallbackToSequentialNextLinks_when_totalIsNull() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val requested = mutableListOf<Int>()
        val first = SpotifyPagingObject(
            items = listOf("p0"),
            total = null,
            limit = 1,
            next = pageUrl(1).toString(),
        )

        val result = collectOffsetPagesConcurrently(
            firstPage = first,
            pageUrl = ::pageUrl,
            pageSize = 1,
            maxItems = 3,
            fetchPage = { url ->
                val offset = url.queryParameter("offset")!!.toInt()
                requested += offset
                when (offset) {
                    1 -> SpotifyPagingObject(items = listOf("p1"), next = pageUrl(2).toString())
                    2 -> SpotifyPagingObject(items = listOf("p2", "p3"), next = null)
                    else -> error("unexpected offset $offset")
                }
            },
            dispatcher = dispatcher,
        )

        assertEquals(listOf("p0", "p1", "p2"), result)
        assertEquals(listOf(1, 2), requested)
    }

    @Test
    fun should_skipAdditionalPages_when_firstPageAlreadySatisfiesMaxItems() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var calls = 0
        val first = SpotifyPagingObject(
            items = listOf("a", "b", "c"),
            total = 20,
            limit = 3,
            next = pageUrl(3).toString(),
        )

        val result = collectOffsetPagesConcurrently(
            firstPage = first,
            pageUrl = ::pageUrl,
            pageSize = 3,
            maxItems = 2,
            fetchPage = {
                calls++
                error("should not fetch")
            },
            dispatcher = dispatcher,
        )

        assertEquals(listOf("a", "b"), result)
        assertEquals(0, calls)
    }

    @Test
    fun should_propagateCancellation_when_concurrentFetchIsCancelled() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val first = SpotifyPagingObject(items = listOf("a"), total = 4, limit = 1, next = pageUrl(1).toString())

        val deferred = async(dispatcher) {
            collectOffsetPagesConcurrently(
                firstPage = first,
                pageUrl = ::pageUrl,
                pageSize = 1,
                maxItems = 4,
                fetchPage = {
                    started.complete(Unit)
                    gate.await()
                    SpotifyPagingObject(items = listOf("b"))
                },
                dispatcher = dispatcher,
            )
        }

        advanceUntilIdle()
        started.await()
        deferred.cancel()
        var caught: Throwable? = null
        try {
            deferred.await()
        } catch (t: CancellationException) {
            caught = t
        }
        assertTrue(caught is CancellationException)
    }

    @Test
    fun should_followCursorLinksAndCapAtMaxItems_when_collectingCursorPages() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        data class CursorPage(val entries: List<String>, val nextUrl: String?)

        val url0 = "https://api.spotify.com/v1/me/following?type=artist".toHttpUrl()
        val url1 = "https://api.spotify.com/v1/me/following?type=artist&after=a2".toHttpUrl()
        val url2 = "https://api.spotify.com/v1/me/following?type=artist&after=a4".toHttpUrl()
        val visited = mutableListOf<String>()

        val result = collectCursorPages(
            initialUrl = url0,
            maxItems = 3,
            fetchPage = { url ->
                visited += url.toString()
                when (url) {
                    url0 -> CursorPage(listOf("a1", "a2"), url1.toString())
                    url1 -> CursorPage(listOf("a3", "a4"), url2.toString())
                    else -> error("unexpected cursor fetch: $url")
                }
            },
            items = CursorPage::entries,
            next = CursorPage::nextUrl,
            dispatcher = dispatcher,
        )

        assertEquals(listOf("a1", "a2", "a3"), result)
        assertEquals(listOf(url0.toString(), url1.toString()), visited)
    }
}
