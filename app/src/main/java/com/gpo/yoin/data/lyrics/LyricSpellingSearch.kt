package com.gpo.yoin.data.lyrics

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Candidates for the automatic match from a provider that [LyricProvider.tellsSpellingsApart]: the query as written,
 * and when that has no exact title and artist ([isEnough]) or is slow to answer, the same query in Simplified
 * characters too. A provider that hangs costs one timeout, not two. The written query's rows are all kept and
 * come first; a failed request (null) leaves the other one's rows.
 */
internal suspend fun <T> searchBothSpellings(
    query: String,
    idOf: (T) -> String,
    isEnough: (List<T>) -> Boolean,
    fold: (String) -> String = TraditionalToSimplified,
    find: suspend (String) -> List<T>?,
): List<T>? {
    val simplified = fold(query)
    if (simplified == query) return find(query)
    return coroutineScope {
        val written = async { find(query) }
        withTimeoutOrNull(LyricsProviderRegistry.HEDGE_DELAY_MS) { written.join() }
        if (written.isCompleted && isEnough(written.await().orEmpty())) return@coroutineScope written.await()
        val other = async { find(simplified) }
        val rows = written.await()
        if (isEnough(rows.orEmpty())) {
            other.cancel()
            return@coroutineScope rows
        }
        val more = other.await()
        if (rows == null && more == null) null else (rows.orEmpty() + more.orEmpty()).distinctBy(idOf)
    }
}
