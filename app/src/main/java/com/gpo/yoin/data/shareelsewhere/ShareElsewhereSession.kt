package com.gpo.yoin.data.shareelsewhere

import com.gpo.yoin.shared.openin.YoinMusicLinkService
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * One open panel's searches (docs/share-elsewhere.md): every service in [services] is searched at once and fills
 * its own slot as it answers ([ServiceResult.Loading] → Found / Empty / Failed / SearchOnWeb); a failed service
 * retries alone ([retry]); a new query ([search]) searches every service again. song.link runs beside them:
 * from the subject's own link when it has one, else from the first search result that is the same recording
 * on Spotify or Apple Music (a server's song), never for an artist.
 *
 * Services Yoin can't search ([ShareElsewhereState.unsearchable], fixed when the panel opens) are never searched:
 * from the first frame they offer their own search page, as rows under the tiles ("用不了就放到最底下，而且改成那种
 * 长条的", owner 2026-12-16, YOI-99). song.link's page in the banner still opens in them. A searchable service that
 * found nothing takes song.link's link for it when song.link lists one (read through [ShareElsewhereSearcher.describe]).
 */
class ShareElsewhereSession(
    private val subject: ShareSubject,
    private val services: List<YoinMusicLinkService>,
    private val searcher: ShareElsewhereSearcher,
    private val aggregate: AggregateLinkClient?,
    private val scope: CoroutineScope,
    private val region: String,
    private val storefront: String = region.lowercase(),
    private val serviceTimeoutMs: Long = SERVICE_TIMEOUT_MS,
    private val aggregateTimeoutMs: Long = AGGREGATE_TIMEOUT_MS,
    friends: Set<YoinMusicLinkService> = emptySet(),
) {
    /** The services Yoin can't search, as the panel opened: their rows never search and never move. */
    private val unsearchable: Set<YoinMusicLinkService> =
        services.filterTo(mutableSetOf()) { !searcher.canSearch(it, subject.kind) }

    /** The services searched, in order. */
    private val searched: List<YoinMusicLinkService> = services.filter { it !in unsearchable }

    private val _state = MutableStateFlow(
        ShareElsewhereState(
            subject = subject,
            query = subject.defaultQuery,
            slots = services.map { ServiceSlot(it, initialResult(it, subject.defaultQuery)) },
            aggregate = if (aggregateEligible()) AggregateState.Loading else AggregateState.Unavailable,
            friends = friends,
            unsearchable = unsearchable,
        ),
    )
    val state: StateFlow<ShareElsewhereState> = _state.asStateFlow()

    private val jobs = mutableMapOf<YoinMusicLinkService, Job>()
    private var aggregateJob: Job? = null
    private var started = false

    /** song.link's links once read (null when there is none); what services without a search draw from. */
    private val aggregateLinks = CompletableDeferred<AggregateLinks?>()

    /** A link song.link can read for a subject without one: the first same-recording result on a seed service. */
    private val seed = CompletableDeferred<String?>()
    private val seedsPending = mutableSetOf<YoinMusicLinkService>()

    fun start() {
        if (started) return
        started = true
        val seeding = subject.sourceUrl == null
        if (seeding) {
            seedsPending += services.filter { it in SEED_SERVICES && searcher.canSearch(it, subject.kind) }
            if (seedsPending.isEmpty()) seed.complete(null)
        }
        if (aggregateEligible()) {
            aggregateJob = scope.launch { runAggregate() }
        } else {
            aggregateLinks.complete(null)
        }
        searched.forEach { launchService(it, subject.defaultQuery) }
    }

    /** Search [service] again after it failed (with the words it was last searched for). */
    fun retry(service: YoinMusicLinkService) {
        if (service !in searched) return
        val query = _state.value.queryFor(service)
        setSlot(service, ServiceResult.Loading)
        launchService(service, query)
    }

    /**
     * A card's 搜索: search [service] alone for [query] (the re-pick sheet). Its card keeps what it shows until the
     * listener [pick]s one of the new results.
     */
    fun searchService(service: YoinMusicLinkService, query: String) {
        val trimmed = query.trim()
        if (service !in searched || trimmed.isEmpty()) return
        _state.update { current ->
            current.copy(
                serviceQueries = current.serviceQueries + (service to trimmed),
                slots = current.slots.map { if (it.service == service) it.copy(result = ServiceResult.Loading) else it },
            )
        }
        launchService(service, trimmed)
    }

    /** The listener chose [candidate] for [service]'s card: what its 分享 sends from now on. */
    fun pick(service: YoinMusicLinkService, candidate: ShareCandidate) {
        _state.update { it.copy(picks = it.picks + (service to candidate)) }
    }

    /** Search every service for [query] (the listener edited the search). */
    fun search(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || trimmed == _state.value.query) return
        jobs.values.forEach(Job::cancel)
        jobs.clear()
        // The subject's own searches stop here: song.link reads what it already has, or nothing.
        seed.complete(null)
        _state.update { current ->
            current.copy(
                query = trimmed,
                serviceQueries = emptyMap(),
                picks = emptyMap(),
                slots = current.slots.map { it.copy(result = initialResult(it.service, trimmed)) },
            )
        }
        searched.forEach { launchService(it, trimmed) }
    }

    fun close() {
        jobs.values.forEach(Job::cancel)
        aggregateJob?.cancel()
    }

    /** What [service]'s slot holds before any answer: its own search page if Yoin can't search it, else Loading. */
    private fun initialResult(service: YoinMusicLinkService, query: String): ServiceResult =
        if (service in unsearchable) ServiceResult.SearchOnWeb(webUrl(service, query)) else ServiceResult.Loading

    private fun aggregateEligible(): Boolean =
        aggregate != null && subject.kind != ShareKind.Artist &&
            (subject.sourceUrl != null || services.any { it in SEED_SERVICES })

    private suspend fun runAggregate() {
        val client = aggregate ?: return
        val sourceUrl = subject.sourceUrl ?: seed.await()
        if (sourceUrl == null) {
            aggregateLinks.complete(null)
            _state.update { it.copy(aggregate = AggregateState.Unavailable) }
            return
        }
        val offline = AggregateLinkClient.pageUrlFor(sourceUrl, subject.kind)
        val links = try {
            withTimeout(aggregateTimeoutMs) { client.links(sourceUrl, subject.kind, region) }
        } catch (cancelled: CancellationException) {
            if (cancelled !is TimeoutCancellationException) throw cancelled
            null
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }
        aggregateLinks.complete(links)
        val ready = when {
            links != null -> AggregateState.Ready(links.pageUrl, links.platforms.size.takeIf { it > 0 })
            offline != null -> AggregateState.Ready(offline, null)
            else -> AggregateState.Unavailable
        }
        _state.update { it.copy(aggregate = ready) }
    }

    private fun launchService(service: YoinMusicLinkService, query: String) {
        jobs[service]?.cancel()
        jobs[service] = scope.launch {
            val result = runService(service, query)
            if (_state.value.queryFor(service) == query) setSlot(service, result)
        }
    }

    private suspend fun runService(service: YoinMusicLinkService, query: String): ServiceResult {
        val aboutSubject = query == subject.defaultQuery
        // The searcher lost its way in (Spotify's account switched while the panel was open): its own search page.
        if (!searcher.canSearch(service, subject.kind)) return ServiceResult.SearchOnWeb(webUrl(service, query))
        val found = try {
            withTimeout(serviceTimeoutMs) { searcher.search(service, subject, query) }
        } catch (cancelled: CancellationException) {
            if (cancelled !is TimeoutCancellationException) throw cancelled
            seedDone(service, null)
            return ServiceResult.Failed(ShareFailure.Timeout)
        } catch (_: ShareRateLimitedException) {
            seedDone(service, null)
            return ServiceResult.Failed(ShareFailure.RateLimited)
        } catch (_: IOException) {
            seedDone(service, null)
            return ServiceResult.Failed(ShareFailure.Network)
        } catch (_: RuntimeException) {
            seedDone(service, null)
            return ServiceResult.Failed(ShareFailure.Network)
        }
        val ranked = ShareElsewhereMatcher.rank(subject, found).take(MAX_CANDIDATES)
        if (aboutSubject) {
            seedDone(service, ranked.firstOrNull()?.takeIf { it.match == ShareMatch.SameRecording || it.isStrong() }?.url)
        }
        if (ranked.isNotEmpty()) return ServiceResult.Found(ranked)
        val linked = if (aboutSubject) linkedCandidate(service) else null
        return if (linked != null) ServiceResult.Found(listOf(linked)) else ServiceResult.Empty
    }

    private fun ShareCandidate.isStrong(): Boolean =
        match == ShareMatch.Likely && score >= STRONG_SCORE && subject.kind != ShareKind.Artist

    private fun seedDone(service: YoinMusicLinkService, url: String?) {
        if (seed.isCompleted || subject.sourceUrl != null || service !in SEED_SERVICES) return
        if (url != null) {
            seed.complete(url)
            return
        }
        seedsPending -= service
        if (seedsPending.isEmpty()) seed.complete(null)
    }

    private suspend fun linkedCandidate(service: YoinMusicLinkService): ShareCandidate? {
        if (!aggregateEligible()) return null
        val url = aggregateLinks.await()?.urlFor(service) ?: return null
        val described = try {
            withTimeout(serviceTimeoutMs) { searcher.describe(service, subject.kind, url) }
        } catch (cancelled: CancellationException) {
            if (cancelled !is TimeoutCancellationException) throw cancelled
            null
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }
        // Unreadable page: still the link song.link paired, shown by its service and the subject's own name.
        val candidate = described ?: ShareCandidate(
            service = service,
            kind = subject.kind,
            title = subject.title,
            artist = subject.artist,
            url = url,
            viaAggregate = true,
        )
        return ShareElsewhereMatcher.rate(subject, candidate.copy(viaAggregate = true))
    }

    private fun webUrl(service: YoinMusicLinkService, query: String) =
        ShareElsewhereServices.webSearchUrl(service, query, storefront)

    private fun setSlot(service: YoinMusicLinkService, result: ServiceResult) {
        _state.update { current ->
            current.copy(slots = current.slots.map { if (it.service == service) it.copy(result = result) else it })
        }
    }

    companion object {
        const val SERVICE_TIMEOUT_MS = 10_000L
        const val AGGREGATE_TIMEOUT_MS = 12_000L
        const val MAX_CANDIDATES = 5
        private const val STRONG_SCORE = 0.9

        /** Services whose link song.link reads best (a server's song finds its card through them). */
        val SEED_SERVICES = setOf(YoinMusicLinkService.Spotify, YoinMusicLinkService.AppleMusic)
    }
}
