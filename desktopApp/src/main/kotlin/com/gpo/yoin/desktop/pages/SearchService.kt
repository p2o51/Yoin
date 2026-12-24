package com.gpo.yoin.desktop.pages

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.MusicLibrary
import com.gpo.yoin.desktop.data.SearchHits
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.home_section_failed
import com.gpo.yoin.desktop.res.retry
import com.gpo.yoin.desktop.shell.desktopClickable
import com.gpo.yoin.desktop.shell.failureText
import com.gpo.yoin.shared.search.SearchFilter
import kotlin.coroutines.cancellation.CancellationException
import org.jetbrains.compose.resources.stringResource

/**
 * What [library]'s service answered the Search page: its last answer, kept until the next one is in, and the pages read
 * after it as a type's chip scrolls (Android `LibrarySearchCoordinator.loadMoreSearchResults`).
 */
@Stable
internal class ServiceSearch(val library: MusicLibrary?) {
    class Answer(val query: String, val hits: SearchHits)

    var answer by mutableStateOf<Answer?>(null)
        private set

    /** Why the last ask failed; it stands until the next answer or [tryAgain]. */
    var failure by mutableStateOf<Throwable?>(null)
        private set

    /** The rows of the pages after [answer]'s. */
    var paged by mutableStateOf(SearchHits())
        private set

    var loadingMore by mutableStateOf<ItemKind?>(null)
        private set

    var moreFailure by mutableStateOf<Pair<ItemKind, Throwable>?>(null)
        private set

    /** Try again's count, part of a round. */
    var attempt by mutableIntStateOf(0)
        private set

    private var more by mutableStateOf(emptySet<ItemKind>())
    private var lastPages by mutableStateOf(emptyMap<ItemKind, Int>())

    /** The [round] the answer was asked in. */
    private var answeredIn: Any? = null

    /** Asks for [query], unless its answer is in already; another [round] (the library read again, Try again) always asks. */
    suspend fun ask(query: String, round: Any) {
        if (query.isEmpty()) {
            take(null, null, null)
            return
        }
        if (answer?.query == query && failure == null && answeredIn == round) return
        try {
            take(Answer(query, library?.search(query) ?: SearchHits()), null, round)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            take(null, e, round)
        }
    }

    private fun take(answer: Answer?, failure: Throwable?, round: Any?) {
        this.answer = answer
        this.failure = failure
        answeredIn = round
        paged = SearchHits()
        more = answer?.hits?.more.orEmpty()
        lastPages = emptyMap()
        moreFailure = null
    }

    fun tryAgain() {
        failure = null
        attempt++
    }

    fun forgetMoreFailure() {
        moreFailure = null
    }

    /** The page of [kind] to read next for [query]; null when there is none, one is on its way, or the last try failed. */
    fun nextPage(query: String, kind: ItemKind): Int? = ((lastPages[kind] ?: 0) + 1)
        .takeIf { answer?.query == query && kind in more && loadingMore == null && moreFailure?.first != kind }

    suspend fun loadMore(query: String, kind: ItemKind) {
        val page = nextPage(query, kind) ?: return
        val from = answer
        loadingMore = kind
        moreFailure = null
        try {
            val next = library?.searchMore(query, kind, page) ?: SearchHits()
            if (answer !== from) return
            paged = mergeSearchHits(local = next, remote = paged)
            lastPages = lastPages + (kind to page)
            if (kind !in next.more) more = more - kind
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (answer === from) moreFailure = kind to e
        } finally {
            loadingMore = null
        }
    }
}

/**
 * The rows for [query]: the service's, then what only the library's own search ([local]) found, then the [paged] ones
 * (last, so a page coming in never moves the rows above it). While [answer] is still an earlier query's its rows stay
 * (the page doesn't shrink and grow at every key), behind the local hits when the two queries have nothing in common.
 */
internal fun shownSearchHits(query: String, local: SearchHits, answer: ServiceSearch.Answer?, paged: SearchHits): SearchHits {
    if (answer == null) return local
    val sameWords = query.startsWith(answer.query, ignoreCase = true) || answer.query.startsWith(query, ignoreCase = true)
    return if (sameWords) {
        mergeSearchHits(local = paged, remote = mergeSearchHits(local, answer.hits))
    } else {
        mergeSearchHits(local = mergeSearchHits(local = paged, remote = answer.hits), remote = local)
    }
}

/** The one kind a type's chip lists, which its scrolling pages; null for All and Memories. */
internal fun SearchFilter.itemKind(): ItemKind? = when (this) {
    SearchFilter.Songs -> ItemKind.SONG
    SearchFilter.Albums -> ItemKind.ALBUM
    SearchFilter.Artists -> ItemKind.ARTIST
    SearchFilter.Playlists -> ItemKind.PLAYLIST
    SearchFilter.All, SearchFilter.Memories -> null
}

/** How far from its end a type's list asks for the next page. */
private val NEAR_END = 240.dp

/** Reads [kind]'s next page as [scroll] nears its end, one at a time; another query or chip stops it. */
@Composable
internal fun SearchPaging(service: ServiceSearch, query: String, kind: ItemKind, scroll: ScrollState) {
    val near = with(LocalDensity.current) { NEAR_END.toPx() }
    LaunchedEffect(service, query, kind, scroll, near) {
        fun due(): Int? = service.nextPage(query, kind)?.takeIf { scroll.maxValue - scroll.value <= near }
        // With its answer: the same page of a newer answer is due again.
        snapshotFlow { due()?.let { service.answer to it } }.collect { next ->
            if (next == null) return@collect
            // Two frames on, the rows that just came in are laid out and the end is where it will be.
            repeat(2) { withFrameNanos {} }
            if (due() != null) service.loadMore(query, kind)
        }
    }
}

/** Under a type's rows: the next page on its way, as the Library's songs show it, or its failure. */
@Composable
internal fun SearchPagingFooter(service: ServiceSearch, kind: ItemKind) {
    val failure = service.moreFailure?.takeIf { it.first == kind }?.second
    if (failure == null && service.loadingMore != kind) return
    Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.Center) {
        if (failure != null) {
            SearchFailedLine(failure, service::forgetMoreFailure)
        } else {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        }
    }
}

/** The service's rows couldn't be read: one line and Try again, as a Home section's failure (YOI-95). */
@Composable
internal fun SearchFailedLine(error: Throwable, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val again = stringResource(Res.string.retry)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(failureText(error, other = Res.string.home_section_failed)),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            again, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).desktopClickable(onClickLabel = again) { onRetry() }
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
