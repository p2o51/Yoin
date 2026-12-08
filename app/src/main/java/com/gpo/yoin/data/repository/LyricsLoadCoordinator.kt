package com.gpo.yoin.data.repository

import android.util.Log
import com.gpo.yoin.BuildConfig
import com.gpo.yoin.data.model.Lyrics
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.repository.YoinRepository.LoadedLyrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** One track's lyrics lookup, as [LyricsLookup] takes it. */
data class LyricsRequest(
    val trackId: MediaId,
    val title: String?,
    val artist: String?,
    val durationMs: Long?,
    val album: String? = null,
)

/**
 * The one thing the loader needs from the data layer: a track's lyrics, cache first (Room
 * `lyrics_cache`, then the providers). The app wires it to [YoinRepository.getLoadedLyrics];
 * the loader never holds the repository itself.
 */
fun interface LyricsLookup {
    suspend fun load(request: LyricsRequest, askAi: Boolean): LoadedLyrics?
}

/** Lyrics held in memory for a track, with the names they were looked up under. */
data class CachedLyrics(
    val title: String,
    val artist: String,
    val loaded: LoadedLyrics,
)

/**
 * The one place a track's lyrics are loaded, shared by every Now Playing (the shell's and each
 * detail Activity's, Focus included, all read the same state) so a song is looked up once:
 *
 * - **Memory** ([memory]): the last [MEMORY_KEPT] tracks' lyrics, read synchronously at a song
 *   change, so a prefetched song opens on its lines with no loading frame. Room's `lyrics_cache`
 *   stays the durable cache underneath ([fetch] reads it first, so a hit there costs no network).
 * - **In-flight dedupe**: one lookup per track at a time. A song that starts while its prefetch
 *   is still running joins that lookup instead of starting the provider chain again.
 * - **Prefetch** ([prefetch]): the next [MAX_PREFETCH] queue items, one after another (never two
 *   provider chains at once), after a [settleMs] pause so skipping through a queue fetches
 *   nothing. A new queue cancels the lookups it no longer wants. A track that came back empty is
 *   not prefetched again for [MISS_RETRY_MS]; a lookup that throws is retried with backoff.
 *
 * [fetch] is the app's cache-first lookup ([LyricsLookup]). Prefetch never asks AI for release names (that
 * may cost the user money for a song they skip); the song's own load still does when the
 * prefetch found nothing.
 */
class LyricsLoadCoordinator(
    private val scope: CoroutineScope,
    private val fetch: LyricsLookup,
    /** Memory is per account: two Subsonic servers can share a raw song id. */
    private val profileKey: () -> String? = { null },
    private val now: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = ::debugLog,
    private val settleMs: Long = PREFETCH_SETTLE_MS,
) {
    /** Where a [load] answer came from. */
    enum class Source {
        /** Already in memory (prefetched, or loaded before): no lookup at all. */
        Memory,

        /** Joined a lookup that was already running (usually the prefetch). */
        InFlight,

        /** Started its own lookup (Room cache first, then the providers). */
        Fetched,
    }

    data class Result(val loaded: LoadedLyrics?, val source: Source) {
        val fromCache: Boolean get() = source == Source.Memory
    }

    /** Lookups and the prefetch run here: a lookup that fails never takes the host scope down. */
    private val work = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))

    private val lock = Any()
    private val flights = HashMap<String, Flight>()
    private val misses = HashMap<String, Long>()
    private var memoryProfile: String? = null
    private var prefetchJob: Job? = null

    private val _memory = MutableStateFlow<Map<String, CachedLyrics>>(emptyMap())

    /** Lyrics in memory, keyed by `MediaId.toString()`, oldest first. */
    val memory: StateFlow<Map<String, CachedLyrics>> = _memory.asStateFlow()

    private class Flight(val key: String, val askAi: Boolean) {
        lateinit var deferred: Deferred<LoadedLyrics?>
        var waiters = 0
        var prefetchWanted = false
        var pinned = false
    }

    /** The track's lyrics if they are in memory; never suspends, never looks anything up. */
    fun peek(trackId: MediaId): LoadedLyrics? {
        checkProfile()
        return _memory.value[trackId.toString()]?.loaded
    }

    /**
     * The track's lyrics now: memory, else the lookup already running for it, else a new one.
     * Cancelling the caller drops its interest; the lookup itself stops only when nobody else
     * (a prefetch, another screen, the playing song) still wants it.
     */
    suspend fun load(request: LyricsRequest, askAi: Boolean): Result {
        peek(request.trackId)?.let { return Result(it, Source.Memory) }
        val (flight, joined) = synchronized(lock) {
            obtain(request, askAi).also { (flight, _) -> flight.waiters += 1 }
        }
        val loaded = try {
            flight.deferred.await()
        } finally {
            release(flight)
        }
        if (loaded == null && askAi && !flight.askAi) {
            // The joined prefetch found nothing under the names it tried; the song's own load
            // still owes the full lookup (the AI release-name fallback included).
            val (full, _) = synchronized(lock) {
                obtain(request, askAi = true, fresh = true).also { (f, _) -> f.waiters += 1 }
            }
            val retried = try {
                full.deferred.await()
            } finally {
                release(full)
            }
            return Result(retried, Source.Fetched)
        }
        return Result(loaded, if (joined) Source.InFlight else Source.Fetched)
    }

    /**
     * Wants [requests] (the next queue items, in play order) in memory before they play.
     * Replaces the previous wish: lookups for tracks no longer wanted are cancelled unless
     * someone is waiting on them or they belong to [current], the song now playing.
     */
    fun prefetch(requests: List<LyricsRequest>, current: MediaId?) {
        checkProfile()
        val wanted = requests.distinctBy { it.trackId }.filter { it.trackId != current }.take(MAX_PREFETCH)
        val wantedKeys = wanted.mapTo(HashSet()) { it.trackId.toString() }
        val currentKey = current?.toString()
        synchronized(lock) {
            prefetchJob?.cancel()
            prefetchJob = null
            flights.values.toList().forEach { flight ->
                flight.prefetchWanted = flight.key in wantedKeys
                flight.pinned = flight.key == currentKey
                if (!flight.prefetchWanted && !flight.pinned && flight.waiters == 0) {
                    flights.remove(flight.key)
                    flight.deferred.cancel()
                    log("lyrics prefetch cancel track=${flight.key}")
                }
            }
            if (wanted.isEmpty()) return
            prefetchJob = work.launch {
                delay(settleMs)
                for (request in wanted) prefetchOne(request)
            }
        }
    }

    /** Drops what memory holds for the track: its lyrics were just changed by hand. */
    fun forget(trackId: MediaId) {
        val key = trackId.toString()
        synchronized(lock) {
            // A lookup still running for it may answer its waiters, but not refill memory.
            flights.remove(key)
            misses.remove(key)
            if (key in _memory.value) _memory.value = _memory.value - key
        }
    }

    private suspend fun prefetchOne(request: LyricsRequest) {
        val key = request.trackId.toString()
        if (peek(request.trackId) != null) return
        val missedAt = synchronized(lock) { misses[key] }
        if (missedAt != null && now() - missedAt < MISS_RETRY_MS) {
            log("lyrics prefetch skip track=$key reason=recent-miss")
            return
        }
        var attempt = 0
        while (true) {
            val startedAt = now()
            log("lyrics prefetch start track=$key attempt=$attempt")
            val flight = synchronized(lock) {
                obtain(request, askAi = false).first.also { it.prefetchWanted = true }
            }
            val loaded = try {
                flight.deferred.await()
            } catch (e: CancellationException) {
                // This prefetch was replaced (rethrow), or the lookup was dropped under it.
                if (!currentCoroutineContext().isActive) throw e
                return
            } catch (e: Exception) {
                if (attempt < PREFETCH_RETRIES) {
                    attempt += 1
                    log("lyrics prefetch failed track=$key ms=${now() - startedAt} retryIn=${PREFETCH_RETRY_MS * attempt}")
                    delay(PREFETCH_RETRY_MS * attempt)
                    continue
                }
                log("lyrics prefetch done track=$key ms=${now() - startedAt} found=false error=${e.javaClass.simpleName}")
                return
            }
            if (loaded == null) synchronized(lock) { misses[key] = now() }
            log("lyrics prefetch done track=$key ms=${now() - startedAt} found=${loaded != null}")
            return
        }
    }

    /** Must hold [lock]. The running lookup for the track (joined = true), or a new one. */
    private fun obtain(request: LyricsRequest, askAi: Boolean, fresh: Boolean = false): Pair<Flight, Boolean> {
        val key = request.trackId.toString()
        if (!fresh) flights[key]?.let { return it to true }
        val flight = Flight(key, askAi)
        // Lazy: registered before it runs, so an answer that needs no suspension (a memory-fast
        // Room read on an immediate dispatcher) still finds itself in [flights] and is remembered.
        flight.deferred = work.async(start = CoroutineStart.LAZY) {
            try {
                val loaded = fetch.load(request, askAi)
                if (loaded != null && loaded.lyrics.hasLines()) {
                    synchronized(lock) {
                        // forget() (or a fresh lookup) replaced this one: its answer may be stale.
                        if (flights[key] === flight) remember(key, request, loaded)
                    }
                }
                loaded
            } finally {
                synchronized(lock) { if (flights[key] === flight) flights.remove(key) }
            }
        }
        flights[key] = flight
        flight.deferred.start()
        return flight to false
    }

    private fun release(flight: Flight) {
        synchronized(lock) {
            flight.waiters -= 1
            if (flight.waiters == 0 && !flight.prefetchWanted && !flight.pinned && flight.deferred.isActive) {
                if (flights[flight.key] === flight) flights.remove(flight.key)
                flight.deferred.cancel()
            }
        }
    }

    /** Must hold [lock]. */
    private fun remember(key: String, request: LyricsRequest, loaded: LoadedLyrics) {
        misses.remove(key)
        val entry = CachedLyrics(request.title.orEmpty(), request.artist.orEmpty(), loaded)
        val next = LinkedHashMap(_memory.value)
        next.remove(key)
        next[key] = entry
        while (next.size > MEMORY_KEPT) next.remove(next.keys.first())
        _memory.value = next
    }

    private fun checkProfile() {
        val profile = profileKey()
        synchronized(lock) {
            if (profile == memoryProfile) return
            memoryProfile = profile
            misses.clear()
            _memory.value = emptyMap()
        }
    }

    companion object {
        /** How many upcoming queue items are prefetched. */
        const val MAX_PREFETCH = 2

        /** Tracks whose lyrics stay in memory (the playing one, a few behind, the prefetched ones). */
        const val MEMORY_KEPT = 8

        /** Pause before prefetching, so skipping through songs or reshuffling a queue fetches nothing. */
        const val PREFETCH_SETTLE_MS = 2_000L

        /** A prefetch that came back empty isn't asked again for this long (no lyrics is often final). */
        const val MISS_RETRY_MS = 10L * 60L * 1_000L

        /** Retries after a lookup throws (network or database trouble), with linear backoff. */
        const val PREFETCH_RETRIES = 2
        const val PREFETCH_RETRY_MS = 15_000L

        private const val TAG = "YoinLyrics"

        private fun debugLog(message: String) {
            if (BuildConfig.DEBUG) Log.d(TAG, message)
        }
    }
}

private fun Lyrics.hasLines(): Boolean = when (this) {
    is Lyrics.Synced -> lines.isNotEmpty()
    is Lyrics.Unsynced -> text.isNotBlank()
}
