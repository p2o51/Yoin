package com.gpo.yoin.ui.home

import com.gpo.yoin.data.home.HomeLayoutStore
import com.gpo.yoin.data.home.HomeNetworkBlock
import com.gpo.yoin.data.home.HomeSnapshot
import com.gpo.yoin.data.home.HomeSnapshotStore
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.perf.YoinPerf
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

internal const val HOME_COVER_SIZE = 480
internal const val SNAPSHOT_READ_WAIT_MS = 400L

internal fun homeScopeKey(providerId: String?, profileId: String?): String =
    "${providerId.orEmpty()}|${profileId.orEmpty()}"

/**
 * Process-scoped cache shared across [HomeViewModel] instances so returning to Home paints
 * immediately and snapshot provenance survives Activity recreation.
 */
internal class HomeProcessCache {
    val content: MutableMap<String, HomeUiState.Content> = mutableMapOf()
    val layout: MutableMap<String, HomeLayout> = mutableMapOf()

    /** Scopes displaying only a disk snapshot with no fresh read merged yet; not persisted back. */
    val snapshotOnlyScopes: MutableSet<String> = mutableSetOf()

    /** Scopes whose Activities still come from a snapshot's Spotify endpoint feed. */
    val snapshotEndpointFeeds: MutableSet<String> = mutableSetOf()

    /** Per-scope network blocks not yet populated by a live read, preserved across disk writes. */
    val unreadBlocks: MutableMap<String, Set<HomeNetworkBlock>> = mutableMapOf()

    fun clear() {
        content.clear()
        layout.clear()
        snapshotOnlyScopes.clear()
        snapshotEndpointFeeds.clear()
        unreadBlocks.clear()
    }
}

private class SnapshotRead(val snapshot: HomeSnapshot, val layout: HomeLayout)

/**
 * Coordinates disk snapshot prefetching, layout co-loading, deferred cover resolution,
 * and write-back tracking for Home feeds.
 */
internal class HomeSnapshotCoordinator(
    private val scope: CoroutineScope,
    private val snapshotStore: HomeSnapshotStore?,
    private val homeLayoutStore: HomeLayoutStore,
    private val currentProviderId: () -> String?,
    private val resolveCoverUrl: (CoverRef, Int) -> String?,
    private val adoptLayout: (profileId: String, layout: HomeLayout) -> Unit,
    private val cache: HomeProcessCache = HomeProcessCache(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val readWaitMs: Long = SNAPSHOT_READ_WAIT_MS,
) {
    private val snapshotReads = mutableMapOf<String, Deferred<SnapshotRead?>>()

    /**
     * Prefetches [profileId]'s disk snapshot and persisted layout in parallel off the main thread.
     * No-op if no snapshot store is configured or a read is already in flight for [profileId].
     */
    fun prefetch(profileId: String) {
        val store = snapshotStore ?: return
        if (profileId in snapshotReads) return
        snapshotReads[profileId] = scope.async(ioDispatcher) {
            runSuspendCatching {
                coroutineScope {
                    val layout = async { readLayoutOrDefault(profileId) }
                    val snapshot = store.read(profileId)
                    if (snapshot == null) {
                        layout.cancel()
                        null
                    } else {
                        SnapshotRead(snapshot, layout.await())
                    }
                }
            }.getOrNull()
        }
    }

    /** Cancels and discards any prefetched snapshot read for [profileId]. */
    fun cancelPrefetch(profileId: String) {
        snapshotReads.remove(profileId)?.cancel()
    }

    /** Reads [profileId]'s layout once, falling back to [HomeLayout.Default] on failure. */
    suspend fun readLayoutOrDefault(profileId: String): HomeLayout =
        runSuspendCatching { HomeLayout.fromDocument(homeLayoutStore.readDocument(profileId)) }
            .getOrDefault(HomeLayout.Default)

    /**
     * Returns [profileId]'s disk snapshot as paintable content paired with its provider scope key,
     * adopting the account's layout before returning. Returns null if no snapshot exists, its
     * provider disagrees with [providerId], or the read exceeds [readWaitMs].
     */
    suspend fun paintableSnapshot(
        providerId: String?,
        profileId: String?,
    ): Pair<String, HomeUiState.Content>? {
        val id = profileId?.takeIf(String::isNotBlank) ?: return null
        prefetch(id)
        val read = snapshotReads[id] ?: return null
        val found = withTimeoutOrNull(readWaitMs) { read.await() }
        // Consume the entry only after await settles; cancellation leaves it for the next load.
        snapshotReads.remove(id)
        if (!read.isCompleted) read.cancel()
        val paintable = found?.takeIf { providerId == null || it.snapshot.provider == providerId }
        if (YoinPerf.enabled) {
            val result = when {
                paintable != null -> "paint"
                found != null -> "provider"
                read.isCancelled -> "late"
                else -> "none"
            }
            YoinPerf.mark("home.snapshot.paint", "result" to result)
        }
        if (paintable == null) return null
        val snapshot = paintable.snapshot
        adoptLayout(id, paintable.layout)
        val content = snapshot.feed.toHomeContent { key -> snapshotCoverUrl(key, snapshot.provider) }
        val snapshotScopeKey = homeScopeKey(snapshot.provider, id)
        markSnapshotPainted(snapshotScopeKey, content.activitiesFromRemote)
        return snapshotScopeKey to content
    }

    /**
     * Resolves any cover keys on [content] that remained unresolved while waiting for [providerId]'s
     * source. Returns the same instance when no cover URL changes.
     */
    fun resolveSnapshotCovers(
        content: HomeUiState.Content,
        providerId: String,
    ): HomeUiState.Content = content.withResolvedCovers { key -> snapshotCoverUrl(key, providerId) }

    /**
     * Resolves a stored cover [key] for [provider]: delegates to the active source when it matches
     * [provider], otherwise returns direct URL keys as-is and defers source-relative keys.
     */
    fun snapshotCoverUrl(key: String, provider: String): String? {
        val ref = CoverRef.fromStorageKey(key) ?: return null
        if (currentProviderId() == provider) return resolveCoverUrl(ref, HOME_COVER_SIZE)
        return (ref as? CoverRef.Url)?.url
    }

    /**
     * Keeps [content] in the process cache and queues a disk snapshot write once this process has
     * merged at least one live read into [scopeKey]. Preserves any still-unread network blocks.
     */
    fun persistSnapshot(
        scopeKey: String,
        providerId: String?,
        profileId: String?,
        content: HomeUiState.Content,
    ) {
        cache.content[scopeKey] = content
        val store = snapshotStore ?: return
        if (scopeKey in cache.snapshotOnlyScopes) return
        if (providerId == null || profileId.isNullOrBlank()) return
        store.save(profileId, providerId, unread = cache.unreadBlocks[scopeKey].orEmpty()) {
            content.toSnapshotFeed()
        }
    }

    fun cachedContent(scopeKey: String): HomeUiState.Content? = cache.content[scopeKey]

    fun cachedLayout(profileId: String): HomeLayout? = cache.layout[profileId]

    fun recordLayout(profileId: String, layout: HomeLayout) {
        cache.layout[profileId] = layout
    }

    fun markFresh(scopeKey: String) {
        cache.snapshotOnlyScopes -= scopeKey
    }

    fun markSnapshotPainted(scopeKey: String, activitiesFromRemote: Boolean) {
        cache.snapshotOnlyScopes += scopeKey
        cache.unreadBlocks -= scopeKey
        if (activitiesFromRemote) {
            cache.snapshotEndpointFeeds += scopeKey
        } else {
            cache.snapshotEndpointFeeds -= scopeKey
        }
    }

    fun markSourcelessSeed(scopeKey: String, profileId: String, providerId: String) {
        cache.snapshotOnlyScopes += scopeKey
        cache.snapshotEndpointFeeds -= scopeKey
        val unreadSourceless = cache.unreadBlocks[homeScopeKey(null, profileId)]
            ?: HomeNetworkBlock.unreadFromNothing(endpointActivities = false)
        cache.unreadBlocks[scopeKey] = if (providerId == MediaId.PROVIDER_SPOTIFY) {
            unreadSourceless + HomeNetworkBlock.Activities
        } else {
            unreadSourceless
        }
    }

    fun initUnreadFromNothing(scopeKey: String, endpointActivities: Boolean) {
        cache.unreadBlocks[scopeKey] = HomeNetworkBlock.unreadFromNothing(endpointActivities = endpointActivities)
    }

    fun markNetworkBlockFilled(scopeKey: String, block: HomeNetworkBlock): Boolean {
        val unread = cache.unreadBlocks[scopeKey] ?: return false
        if (block !in unread) return false
        cache.unreadBlocks[scopeKey] = unread - block
        return true
    }

    fun isSnapshotEndpointFeed(scopeKey: String): Boolean = scopeKey in cache.snapshotEndpointFeeds

    fun clearSnapshotEndpointFeed(scopeKey: String) {
        cache.snapshotEndpointFeeds -= scopeKey
    }
}
