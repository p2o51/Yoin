package com.gpo.yoin.data.repository

import com.gpo.yoin.data.cache.Cached
import com.gpo.yoin.data.cache.DetailCacheStore
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.ArtistDetail
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiException
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiFailure
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitException
import com.gpo.yoin.perf.YoinPerf
import com.gpo.yoin.util.runSuspendCatching
import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Writes one detail's disk copy; [stillCurrent] is checked under the store's write lock so a
 * concurrent invalidation prevents stale data from landing on disk.
 */
internal typealias DetailDiskWrite<V> =
    suspend (profileId: String, value: V, stillCurrent: () -> Boolean) -> Unit

/**
 * Secondary cache key discovered only once a detail resolves (e.g. an Apple Music library album
 * resolving to its catalog album id). [keyOf] returns the alias key (or null when identical to the
 * requested key); [diskWrite] persists the copy under that alias key.
 */
internal class DetailAlias<V>(
    val keyOf: (V) -> String?,
    val diskWrite: DetailDiskWrite<V>,
)

/** Size-bounded, TTL'd in-memory cache for one detail entity type. Thread-safe. */
internal class DetailMemoryCache<V : Any>(
    maxSize: Int,
    private val ttlMs: Long,
    private val clock: () -> Long,
) {
    /** [fetched] is true when the value came from a network load rather than disk or a fallback. */
    private class Entry<V>(val value: V, val cachedAt: Long, val fetched: Boolean)

    private val lru = Collections.synchronizedMap(
        object : LinkedHashMap<String, Entry<V>>(maxSize, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry<V>>?): Boolean =
                size > maxSize
        },
    )

    /** In-flight loads keyed by profile-scoped cache key so concurrent readers coalesce. */
    val inFlight = ConcurrentHashMap<String, Deferred<DetailLoad<V>>>()

    /** Per-key invalidation generation counter used to guard against stale write-backs. */
    private val generations = ConcurrentHashMap<String, Long>()

    /** Global invalidation counter used to guard alias write-backs whose key is learned late. */
    private val invalidations = AtomicLong()

    fun generationOf(key: String): Long = generations[key] ?: 0L

    fun invalidationCount(): Long = invalidations.get()

    /**
     * Drops the cached entry and detaches any in-flight load so post-edit reads start a fresh fetch
     * and the detached flight skips writing its pre-edit result back.
     */
    fun invalidate(key: String) {
        generations.merge(key, 1L) { old, inc -> old + inc }
        invalidations.incrementAndGet()
        inFlight.remove(key)
        lru.remove(key)
    }

    fun getFresh(key: String): V? {
        val entry = lru[key] ?: return null
        return entry.value.takeIf { clock() - entry.cachedAt <= ttlMs }
    }

    /** Returns the entry only if it came from the network within [maxAgeMs]. */
    fun getFetchedWithin(key: String, maxAgeMs: Long): V? {
        val entry = lru[key]?.takeIf { it.fetched } ?: return null
        return entry.value.takeIf { clock() - entry.cachedAt <= maxAgeMs }
    }

    fun getStale(key: String): V? = lru[key]?.value

    fun put(key: String, value: V, fetched: Boolean) {
        lru[key] = Entry(value, clock(), fetched)
    }

    fun remove(key: String) {
        lru.remove(key)
    }

    fun clear() {
        lru.clear()
    }

    /** Invalidates every cached entry and detaches every active flight. */
    fun invalidateAll() {
        val keys = inFlight.keys.toSet() + synchronized(lru) { lru.keys.toSet() }
        keys.forEach(::invalidate)
    }
}

/** Result of one single-flight detail load, tagged with its source for debug perf marks. */
internal class DetailLoad<V>(
    val value: V?,
    val src: String,
    val fetchError: String? = null,
)

/**
 * Coordinates layered caching (in-memory LRU + persistent [DetailCacheStore]), single-flight
 * coalescing, stale-while-revalidate with concurrency/rate-limit bounds, prefetching, and
 * invalidation for album, artist, and playlist detail pages.
 */
internal class DetailCacheCoordinator(
    private val activeProfileId: StateFlow<String?>,
    private val detailCacheStore: DetailCacheStore?,
    private val repositoryScope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val albumDetailCache =
        DetailMemoryCache<Album>(maxSize = 96, ttlMs = DETAIL_MEMORY_TTL_MS, clock = clock)
    private val artistDetailCache =
        DetailMemoryCache<ArtistDetail>(maxSize = 64, ttlMs = DETAIL_MEMORY_TTL_MS, clock = clock)
    private val playlistDetailCache =
        DetailMemoryCache<Playlist>(maxSize = 48, ttlMs = DETAIL_MEMORY_TTL_MS, clock = clock)

    /** Bounds concurrent stale-while-revalidate background fetches to prevent rate-limit bursts. */
    private val revalidationPermits = Semaphore(DETAIL_REVALIDATE_PARALLELISM)

    /** Per-profile timestamp until which background revalidations pause after a 429 response. */
    private val revalidationPausedUntil = ConcurrentHashMap<String, Long>()

    /** Launches one-time background cleanup of expired persistent disk cache entries. */
    fun purgeExpiredAsync() {
        detailCacheStore?.let { store -> repositoryScope.launch { store.purgeExpired() } }
    }

    /** Clears all in-memory detail caches (typically on profile switch). */
    fun clearInMemory() {
        albumDetailCache.clear()
        artistDetailCache.clear()
        playlistDetailCache.clear()
    }

    suspend fun getAlbum(id: MediaId, fetch: suspend () -> Album?): Album? = loadCachedDetail(
        kind = "album",
        mem = albumDetailCache,
        baseKey = id.toString(),
        diskFreshMs = DETAIL_DISK_FRESH_MS,
        diskRead = { profileId ->
            detailCacheStore?.readAlbum(profileId, id.toString())?.let { cached ->
                if (id.provider == MediaId.PROVIDER_APPLE_MUSIC) {
                    Cached(cached.cachedAt) { cached.value()?.takeUnless(::isPreMembershipAppleAlbum) }
                } else {
                    cached
                }
            }
        },
        diskWrite = { profileId, value, stillCurrent ->
            detailCacheStore?.writeAlbum(profileId, id.toString(), value, stillCurrent)
        },
        fetch = fetch,
        alias = DetailAlias(
            keyOf = { album -> album.id.toString().takeIf { it != id.toString() } },
            diskWrite = { profileId, album, stillCurrent ->
                detailCacheStore?.writeAlbum(profileId, album.id.toString(), album, stillCurrent)
            },
        ),
    )

    suspend fun getArtist(id: MediaId, fetch: suspend () -> ArtistDetail?): ArtistDetail? = loadCachedDetail(
        kind = "artist",
        mem = artistDetailCache,
        baseKey = id.toString(),
        diskFreshMs = DETAIL_DISK_FRESH_MS,
        diskRead = { profileId -> detailCacheStore?.readArtist(profileId, id.toString()) },
        diskWrite = { profileId, value, stillCurrent ->
            detailCacheStore?.writeArtist(profileId, id.toString(), value, stillCurrent)
        },
        fetch = fetch,
    )

    suspend fun getPlaylist(id: MediaId, fetch: suspend () -> Playlist?): Playlist? = loadCachedDetail(
        kind = "playlist",
        mem = playlistDetailCache,
        baseKey = id.toString(),
        diskFreshMs = 0L,
        diskRead = { profileId -> detailCacheStore?.readPlaylist(profileId, id.toString()) },
        diskWrite = { profileId, value, stillCurrent ->
            detailCacheStore?.writePlaylist(profileId, id.toString(), value, stillCurrent)
        },
        fetch = fetch,
    )

    /** Reads a disk-cached album for [profileId] without hitting the network. */
    suspend fun getCachedAlbumFor(profileId: String, id: MediaId): Album? =
        runSuspendCatching { detailCacheStore?.readAlbum(profileId, id.toString())?.value() }.getOrNull()

    /** Library's Songs as last kept for [profileId]'s [provider] account, or null (none, or unreadable). */
    suspend fun readLibrarySongs(profileId: String, provider: String): List<Track>? =
        runSuspendCatching { detailCacheStore?.readLibrarySongs(profileId, provider)?.value() }.getOrNull()

    /**
     * Keeps [songs] as [profileId]'s Library Songs on [repositoryScope], off the caller's path; skipped
     * when another account is active by the time the write runs.
     */
    fun keepLibrarySongs(profileId: String, provider: String, songs: List<Track>) {
        val store = detailCacheStore ?: return
        repositoryScope.launch {
            runSuspendCatching {
                store.writeLibrarySongs(profileId, provider, songs) { activeProfileId.value == profileId }
            }
        }
    }

    /**
     * Forgets all album, artist, and playlist detail caches (and the kept Library Songs) for
     * [profileId] across memory and disk.
     */
    suspend fun forgetDetails(profileId: String) {
        if (profileId == activeProfileId.value) {
            albumDetailCache.invalidateAll()
            artistDetailCache.invalidateAll()
            playlistDetailCache.invalidateAll()
        }
        detailCacheStore?.removeProfile(profileId)
    }

    /** Drops the cached album detail (memory and disk) so its next read re-fetches. */
    fun invalidateAlbum(id: MediaId) {
        val profileId = activeProfileId.value
        albumDetailCache.invalidate(memKey(id.toString(), profileId))
        profileId?.let { p -> repositoryScope.launch { detailCacheStore?.removeAlbum(p, id.toString()) } }
    }

    /** Drops the cached artist detail (memory and disk), e.g. after a follow toggle. */
    fun invalidateArtist(id: MediaId) {
        val profileId = activeProfileId.value
        artistDetailCache.invalidate(memKey(id.toString(), profileId))
        profileId?.let { p -> repositoryScope.launch { detailCacheStore?.removeArtist(p, id.toString()) } }
    }

    /** Drops the cached playlist detail (memory and disk) after a playlist edit. */
    suspend fun invalidatePlaylist(id: MediaId) {
        val profileId = activeProfileId.value
        playlistDetailCache.invalidate(memKey(id.toString(), profileId))
        profileId?.let { detailCacheStore?.removePlaylist(it, id.toString()) }
    }

    /**
     * Warms the cache on [repositoryScope] when the detail would not already be answered from
     * memory. Concurrent page loads coalesce onto the same single-flight request.
     */
    fun prefetchAlbum(id: MediaId, load: suspend () -> Album?) =
        prefetchDetail(albumDetailCache, id.toString(), DETAIL_DISK_FRESH_MS, load)

    fun prefetchArtist(id: MediaId, load: suspend () -> ArtistDetail?) =
        prefetchDetail(artistDetailCache, id.toString(), DETAIL_DISK_FRESH_MS, load)

    fun prefetchPlaylist(id: MediaId, load: suspend () -> Playlist?) =
        prefetchDetail(playlistDetailCache, id.toString(), diskFreshMs = 0L, load)

    /**
     * Profile-scoped in-memory key separated by NUL (`\u0000`) so different accounts never collide.
     */
    private fun memKey(baseKey: String, profileId: String? = activeProfileId.value): String =
        if (profileId != null) "$profileId\u0000$baseKey" else baseKey

    /**
     * Layered read: in-memory fresh -> disk-fresh -> network (write both layers) -> stale fallback
     * on error. Concurrent loads of the same key share one flight on [repositoryScope].
     *
     * When [diskFreshMs] is `0` (playlists), only a network fetch within [DETAIL_HANDOFF_MS] is
     * served from memory so external edits are not masked; disk acts purely as an offline fallback.
     * For trusted entries (albums/artists), disk hits older than [DETAIL_REVALIDATE_AFTER_MS]
     * trigger background stale-while-revalidate.
     */
    private suspend fun <V : Any> loadCachedDetail(
        kind: String,
        mem: DetailMemoryCache<V>,
        baseKey: String,
        diskFreshMs: Long,
        diskRead: suspend (profileId: String) -> Cached<V>?,
        diskWrite: DetailDiskWrite<V>,
        fetch: suspend () -> V?,
        alias: DetailAlias<V>? = null,
    ): V? {
        val perf = YoinPerf.begin("detail.load")
        val profileId = activeProfileId.value
        val key = memKey(baseKey, profileId)
        memHit(mem, key, diskFreshMs)?.let {
            if (perf != null) YoinPerf.end(perf, "kind" to kind, "id" to baseKey, "src" to "mem")
            return it
        }
        var startedFlight = false
        val shared = mem.inFlight.computeIfAbsent(key) {
            startedFlight = true
            repositoryScope.async {
                loadDetailFromDiskOrNetwork(mem, key, profileId, diskFreshMs, diskRead, diskWrite, fetch, alias)
            }.also { deferred ->
                deferred.invokeOnCompletion { mem.inFlight.remove(key, deferred) }
            }
        }
        if (perf == null) return shared.await().value
        val loaded = try {
            shared.await()
        } catch (e: Throwable) {
            YoinPerf.end(perf, "kind" to kind, "id" to baseKey, "src" to "err", "err" to e.javaClass.simpleName)
            throw e
        }
        YoinPerf.end(
            perf,
            "kind" to kind,
            "id" to baseKey,
            "src" to loaded.src,
            "provider" to baseKey.substringBefore(':').takeIf { loaded.src == "net" },
            "joined" to (!startedFlight).takeIf { it },
            "err" to loaded.fetchError,
        )
        return loaded.value
    }

    private fun <V : Any> memHit(mem: DetailMemoryCache<V>, key: String, diskFreshMs: Long): V? =
        if (diskFreshMs > 0L) mem.getFresh(key) else mem.getFetchedWithin(key, DETAIL_HANDOFF_MS)

    private suspend fun <V : Any> loadDetailFromDiskOrNetwork(
        mem: DetailMemoryCache<V>,
        key: String,
        profileId: String?,
        diskFreshMs: Long,
        diskRead: suspend (profileId: String) -> Cached<V>?,
        diskWrite: DetailDiskWrite<V>,
        fetch: suspend () -> V?,
        alias: DetailAlias<V>? = null,
    ): DetailLoad<V> {
        suspend fun diskRow(): Cached<V>? =
            profileId?.let { runSuspendCatching { diskRead(it) }.getOrNull() }

        val generation = mem.generationOf(key)
        val invalidations = mem.invalidationCount()
        fun canWriteBack(): Boolean =
            activeProfileId.value == profileId && mem.generationOf(key) == generation

        fun canWriteAlias(): Boolean = canWriteBack() && mem.invalidationCount() == invalidations

        val disk = if (diskFreshMs > 0L) diskRow() else null
        if (disk != null && clock() - disk.cachedAt <= diskFreshMs) {
            disk.value()?.let { value ->
                if (canWriteBack()) mem.put(key, value, fetched = false)
                if (clock() - disk.cachedAt > DETAIL_REVALIDATE_AFTER_MS) {
                    revalidateDetail(mem, key, profileId, diskWrite, fetch, alias)
                }
                return DetailLoad(value, src = "disk")
            }
        }
        return try {
            val fetched = fetch()?.also { value ->
                if (canWriteBack()) {
                    mem.put(key, value, fetched = true)
                    persistDetail(profileId, value, diskWrite, ::canWriteBack)
                }
                putAlias(mem, key, profileId, value, alias, canWrite = ::canWriteAlias)
            }
            DetailLoad(fetched, src = "net")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val fallback = (disk ?: diskRow())?.value()
                ?.also { if (canWriteBack()) mem.put(key, it, fetched = false) }
                ?: mem.getStale(key) ?: throw e
            DetailLoad(fallback, src = "stale", fetchError = e.javaClass.simpleName)
        }
    }

    /** Persists a fetched detail on [repositoryScope] off the caller's critical path. */
    private fun <V : Any> persistDetail(
        profileId: String?,
        value: V,
        diskWrite: DetailDiskWrite<V>,
        stillCurrent: () -> Boolean,
    ) {
        if (profileId == null) return
        repositoryScope.launch { runSuspendCatching { diskWrite(profileId, value, stillCurrent) } }
    }

    /** Stores a fetched value under its resolved [alias] key in memory and asynchronously on disk. */
    private fun <V : Any> putAlias(
        mem: DetailMemoryCache<V>,
        key: String,
        profileId: String?,
        value: V,
        alias: DetailAlias<V>?,
        canWrite: () -> Boolean,
    ) {
        val aliasKey = alias?.keyOf?.invoke(value)?.let { memKey(it, profileId) } ?: return
        if (aliasKey == key || !canWrite()) return
        mem.put(aliasKey, value, fetched = true)
        persistDetail(profileId, value, alias.diskWrite, canWrite)
    }

    /**
     * Refreshes an already-served stale disk entry in the background, bounded by
     * [revalidationPermits] and skipped while [revalidationPausedUntil] is active for the profile.
     */
    private fun <V : Any> revalidateDetail(
        mem: DetailMemoryCache<V>,
        key: String,
        profileId: String?,
        diskWrite: DetailDiskWrite<V>,
        fetch: suspend () -> V?,
        alias: DetailAlias<V>? = null,
    ) {
        val generation = mem.generationOf(key)
        val invalidations = mem.invalidationCount()
        val pauseKey = profileId.orEmpty()
        fun paused() = clock() < (revalidationPausedUntil[pauseKey] ?: 0L)
        fun stillCurrent() = activeProfileId.value == profileId && mem.generationOf(key) == generation
        fun aliasStillCurrent() = stillCurrent() && mem.invalidationCount() == invalidations
        if (paused()) return
        repositoryScope.launch {
            revalidationPermits.withPermit {
                if (paused() || !stillCurrent()) return@withPermit
                val value = try {
                    fetch()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    error.rateLimitPauseMs()?.let { pauseMs ->
                        revalidationPausedUntil.merge(pauseKey, clock() + pauseMs) { a, b -> maxOf(a, b) }
                    }
                    null
                } ?: return@withPermit
                if (stillCurrent()) {
                    mem.put(key, value, fetched = true)
                    if (profileId != null) runSuspendCatching { diskWrite(profileId, value, ::stillCurrent) }
                }
                putAlias(mem, key, profileId, value, alias, canWrite = ::aliasStillCurrent)
            }
        }
    }

    private fun <V : Any> prefetchDetail(
        cache: DetailMemoryCache<V>,
        baseKey: String,
        diskFreshMs: Long,
        load: suspend () -> V?,
    ) {
        if (memHit(cache, memKey(baseKey), diskFreshMs) != null) return
        repositoryScope.launch { runSuspendCatching { load() } }
    }

    private fun isPreMembershipAppleAlbum(album: Album): Boolean =
        album.tracks.isNotEmpty() && album.tracks.none { it.extras.containsKey("appleMusicLibraryChecked") }
}

private const val DETAIL_MEMORY_TTL_MS = 20L * 60 * 1000
private const val DETAIL_DISK_FRESH_MS = 7L * 24 * 60 * 60 * 1000
private const val DETAIL_REVALIDATE_AFTER_MS = 2L * 60 * 60 * 1000
private const val DETAIL_HANDOFF_MS = 5_000L
private const val DETAIL_REVALIDATE_PARALLELISM = 2
private const val DETAIL_REVALIDATE_RATE_LIMIT_PAUSE_MS = 5L * 60 * 1000

/**
 * Duration background refreshes pause after a rate-limit error, or null for non-rate-limit errors.
 */
private fun Throwable.rateLimitPauseMs(): Long? = when {
    this is SpotifyRateLimitException -> retryAfterSeconds.coerceAtLeast(1L) * 1000
    this is AppleMusicApiException && failure == AppleMusicApiFailure.RateLimited ->
        DETAIL_REVALIDATE_RATE_LIMIT_PAUSE_MS
    else -> null
}
