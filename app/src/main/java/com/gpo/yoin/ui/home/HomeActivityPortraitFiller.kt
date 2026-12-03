package com.gpo.yoin.ui.home

import com.gpo.yoin.data.local.ActivityEntityType
import com.gpo.yoin.data.local.ActivityEvent
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.data.source.spotify.SpotifyPortraitPassEnd
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal const val ACTIVITY_PORTRAIT_SETTLE_MS = 1_500L
internal val ACTIVITY_PORTRAIT_RETRY_DELAYS_MS = longArrayOf(60_000L, 5L * 60_000L, 30L * 60_000L)

/** Returns this event's raw Spotify artist id when it represents a Spotify artist, else null. */
internal fun ActivityEvent.spotifyArtistRawId(): String? =
    if (provider == MediaId.PROVIDER_SPOTIFY && entityType == ActivityEntityType.ARTIST.name) {
        MediaId.storedRawId(MediaId.PROVIDER_SPOTIFY, entityId)
    } else {
        null
    }

/**
 * Backfills missing Spotify artist portraits for visible Activities cards once a Home feed load
 * completes and the feed has been at rest (visible, unobstructed, not scrolling) for [settleMs].
 *
 * Retries passes stopped by transient errors or a closed rate-limit gate using [retryDelaysMs]
 * backoff; never retries after a 429 rate-limit stop.
 */
internal class HomeActivityPortraitFiller(
    private val fillPortraits: suspend (
        artistIds: List<String>,
        awaitTurn: suspend () -> Unit,
        onPortrait: (artistId: String, url: String) -> Unit,
    ) -> SpotifyPortraitPassEnd,
    private val matchesCurrentScope: (providerId: String?, profileId: String?) -> Boolean,
    private val contentOf: (scopeKey: String) -> HomeUiState.Content?,
    private val isSnapshotEndpointFeed: (scopeKey: String) -> Boolean,
    private val onContentUpdated: (
        scopeKey: String,
        providerId: String?,
        profileId: String?,
        content: HomeUiState.Content,
    ) -> Unit,
    private val settleMs: Long = ACTIVITY_PORTRAIT_SETTLE_MS,
    private val retryDelaysMs: LongArray = ACTIVITY_PORTRAIT_RETRY_DELAYS_MS,
) {
    private val shownActivityArtists = MutableStateFlow<List<String>>(emptyList())
    private val feedAtRest = MutableStateFlow(false)

    /** Updates the artist MediaId strings currently pictured in the Activities bento. */
    fun onActivityArtistsShown(artistIds: List<String>) {
        shownActivityArtists.value = artistIds
    }

    /** Updates whether the Home feed is currently at rest (on screen, uncovered, not scrolling). */
    fun onFeedAtRestChanged(atRest: Boolean) {
        feedAtRest.value = atRest
    }

    /**
     * Observes [shownActivityArtists] and [feedAtRest] for [scope] and fetches portraits one
     * request at a time while at rest, splicing each portrait into the active endpoint feed.
     */
    @OptIn(FlowPreview::class)
    suspend fun fill(scope: HomeScope) {
        if (!ServiceFeatureCatalog.forProvider(scope.providerId).activityArtistPortraits) return
        if (scope.profileId.isNullOrBlank()) return
        val scopeKey = homeScopeKey(scope.providerId, scope.profileId)
        val retries = MutableStateFlow(0)
        var stoppedPasses = 0
        coroutineScope {
            var retryWait: Job? = null
            combine(shownActivityArtists, feedAtRest, retries) { shown, atRest, retry ->
                if (atRest) shown to retry else null
            }
                .debounce(settleMs)
                .filterNotNull()
                .map { (shown, retry) -> portraitCandidates(scope, scopeKey, shown) to retry }
                .filter { (artistIds, _) -> artistIds.isNotEmpty() }
                .distinctUntilChanged()
                .collect { (artistIds, _) ->
                    retryWait?.cancel()
                    val end = runSuspendCatching {
                        fillPortraits(
                            artistIds,
                            ::awaitFeedAtRest,
                            { artistId, url -> splicePortrait(scope, scopeKey, artistId, url) },
                        )
                    }.getOrDefault(SpotifyPortraitPassEnd.Error)
                    if (end.retryable) {
                        val wait = retryDelaysMs[stoppedPasses.coerceAtMost(retryDelaysMs.lastIndex)]
                        stoppedPasses++
                        retryWait = launch {
                            delay(wait)
                            retries.update { it + 1 }
                        }
                    } else {
                        stoppedPasses = 0
                    }
                }
        }
    }

    /**
     * Resolves the distinct raw Spotify artist ids from [shown] that belong to [scopeKey]'s live
     * remote Activities feed (excluding snapshots and local activity-log fallbacks).
     */
    internal fun portraitCandidates(scope: HomeScope, scopeKey: String, shown: List<String>): List<String> {
        if (!matchesCurrentScope(scope.providerId, scope.profileId)) return emptyList()
        val content = contentOf(scopeKey) ?: return emptyList()
        if (!content.activitiesFromRemote || isSnapshotEndpointFeed(scopeKey)) return emptyList()
        val inFeed = content.activities.mapNotNullTo(HashSet()) { event -> event.spotifyArtistRawId() }
        return shown.mapNotNull { id -> MediaId.parseOrNull(id)?.takeIf { it.provider == MediaId.PROVIDER_SPOTIFY } }
            .map(MediaId::rawId)
            .filter { rawId -> rawId in inFeed }
            .distinct()
    }

    /** Splices a fetched [url] for [artistId] into [scopeKey]'s live remote Activities feed. */
    internal fun splicePortrait(scope: HomeScope, scopeKey: String, artistId: String, url: String) {
        if (!matchesCurrentScope(scope.providerId, scope.profileId)) return
        val latest = contentOf(scopeKey)?.takeIf { it.activitiesFromRemote } ?: return
        if (latest.activities.none { it.spotifyArtistRawId() == artistId && it.coverArtId != url }) return
        val next = latest.copy(
            activities = latest.activities.map { event ->
                if (event.spotifyArtistRawId() == artistId) event.copy(coverArtId = url) else event
            },
        )
        onContentUpdated(scopeKey, scope.providerId, scope.profileId, next)
    }

    @OptIn(FlowPreview::class)
    private suspend fun awaitFeedAtRest() {
        if (feedAtRest.value) return
        feedAtRest.debounce(settleMs).first { atRest -> atRest }
    }
}
