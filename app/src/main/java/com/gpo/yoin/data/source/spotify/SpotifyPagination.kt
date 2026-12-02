package com.gpo.yoin.data.source.spotify

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Follows sequential `next` links for offset-paged responses up to [maxItems]. */
internal suspend fun <T> collectOffsetPages(
    initialUrl: HttpUrl,
    maxItems: Int,
    fetchPage: suspend (HttpUrl) -> SpotifyPagingObject<T>,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
): List<T> = withContext(dispatcher) {
    val results = mutableListOf<T>()
    var nextUrl: HttpUrl? = initialUrl
    while (nextUrl != null && results.size < maxItems) {
        val page = fetchPage(nextUrl)
        results += page.items
        nextUrl = page.next?.toHttpUrlOrNull()
    }
    results.take(maxItems)
}

/**
 * Collects offset-paged items up to [maxItems] in list order.
 *
 * Reuses [firstPage] when already embedded (ignoring bare `{href, total}` stubs with no `limit`
 * and no items). When the first page reports `total`, remaining offsets are fetched concurrently;
 * otherwise `next` links are followed sequentially via [collectOffsetPages].
 */
internal suspend fun <T> collectOffsetPagesConcurrently(
    firstPage: SpotifyPagingObject<T>?,
    pageUrl: (offset: Int) -> HttpUrl,
    pageSize: Int,
    maxItems: Int,
    fetchPage: suspend (HttpUrl) -> SpotifyPagingObject<T>,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
): List<T> = withContext(dispatcher) {
    require(pageSize > 0) { "pageSize must be positive, was $pageSize" }
    val first = firstPage?.takeIf { page -> page.limit != null || page.items.isNotEmpty() }
        ?: fetchPage(pageUrl(0))
    val next = first.next?.toHttpUrlOrNull()
    if (next == null || first.items.size >= maxItems) return@withContext first.items.take(maxItems)
    val total = first.total
        ?: return@withContext first.items + collectOffsetPages(
            initialUrl = next,
            maxItems = maxItems - first.items.size,
            fetchPage = fetchPage,
            dispatcher = dispatcher,
        )
    // Continue from `next`'s offset because an embedded first page can differ in size from [pageSize].
    val start = next.queryParameter("offset")?.toIntOrNull() ?: first.items.size
    val rest = coroutineScope {
        (start until minOf(total, maxItems) step pageSize)
            .map { offset -> async { fetchPage(pageUrl(offset)).items } }
            .awaitAll()
    }
    (first.items + rest.flatten()).take(maxItems)
}

/** Follows cursor-paged responses up to [maxItems]. */
internal suspend fun <P, T> collectCursorPages(
    initialUrl: HttpUrl,
    maxItems: Int,
    fetchPage: suspend (HttpUrl) -> P,
    items: (P) -> List<T>,
    next: (P) -> String?,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
): List<T> = withContext(dispatcher) {
    val results = mutableListOf<T>()
    var nextUrl: HttpUrl? = initialUrl
    while (nextUrl != null && results.size < maxItems) {
        val page = fetchPage(nextUrl)
        results += items(page)
        nextUrl = next(page)?.toHttpUrlOrNull()
    }
    results.take(maxItems)
}
