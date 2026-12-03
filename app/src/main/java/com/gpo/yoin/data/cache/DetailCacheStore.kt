package com.gpo.yoin.data.cache

import com.gpo.yoin.data.local.DetailCacheDao
import com.gpo.yoin.data.local.DetailCacheEntry
import com.gpo.yoin.data.local.DetailCacheSize
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.ArtistDetail
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.perf.YoinPerf
import com.gpo.yoin.util.runSuspendCatching
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * A cached disk row. [cachedAt] is available immediately so callers can judge
 * freshness before paying the JSON decode; [value] decodes lazily (off the
 * caller's thread), so a row that is never served is never decoded. Only a
 * successfully decoded row is LRU-touched (in the background: serving a row
 * never waits on that write); a corrupt one is deleted instead.
 */
class Cached<out V>(val cachedAt: Long, private val load: suspend () -> V?) {
    /** Decode and return the row's value, or null when the JSON is corrupt. */
    suspend fun value(): V? = load()
}

/**
 * Persistent (Room) cache for album / artist / playlist DETAIL responses,
 * stored as JSON and bounded by a byte budget — like Spotify's on-device cache.
 *
 * Eviction is LRU by `accessedAt` (oldest-touched dropped first) once the total
 * JSON size exceeds [maxBytes], down to [trimTargetBytes] — the lyrics cache's
 * hysteresis: trimming only back to the cap would leave the next write over it
 * again, paying the table scans on nearly every write once the cache is full.
 * Entries older than [maxAgeMs] are never served and get purged, save those
 * [keeps] holds (downloaded albums and playlists). Profile-scoped
 * via the key, so it survives account switches without leaking one account's
 * data into another.
 */
class DetailCacheStore(
    private val dao: DetailCacheDao,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val maxAgeMs: Long = DEFAULT_MAX_AGE_MS,
    // Where a trim stops once the cap is crossed, so the next writes have room:
    // 5/6 of the cap (~20 MB of the default 24 MB). It follows the cap, so a
    // smaller maxBytes alone can't leave the target above it — a trim would
    // then stop before deleting anything.
    private val trimTargetBytes: Long = maxBytes * 5 / 6,
    // Where the LRU touch of a served row runs, off the read path.
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    // Where the JSON encodes and decodes run, off the caller's thread.
    private val codecDispatcher: CoroutineDispatcher = Dispatchers.Default,
    // Rows that never age out or get trimmed while this says so: an album or
    // playlist downloaded for offline play, whose page must still open with no
    // network long after its last visit. Kinds are [KIND_ALBUM] / [KIND_PLAYLIST].
    private val keeps: suspend (profileId: String, kind: String, entityId: String) -> Boolean = { _, _, _ -> false },
) {
    init {
        require(trimTargetBytes in 0..maxBytes) { "trimTargetBytes must be within 0..maxBytes" }
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    /**
     * Running total of stored JSON length so writes don't pay a full-table SUM
     * each time: seeded lazily (one SUM on the first write), adjusted per
     * upsert/delete, resynced by [trimToBudget], and dropped back to null
     * ("unknown", re-seed on next write) after bulk deletes. Guarded by
     * [sizeLock].
     */
    private var totalBytesEstimate: Long? = null
    private val sizeLock = Mutex()

    /**
     * Rows served whose LRU touch hasn't landed yet (it runs in the background).
     * A trim skips them: until the touch lands a row read a moment ago still
     * carries its old `accessedAt`, and the oldest is what a trim deletes first.
     */
    private val touchesPending: MutableSet<Triple<String, String, String>> = ConcurrentHashMap.newKeySet()

    suspend fun readAlbum(profileId: String, id: String): Cached<Album>? =
        read(profileId, KIND_ALBUM, id) { row ->
            val dto = json.decodeFromString(AlbumDto.serializer(), row)
            // A row from before albums kept their release date fails like an incompatible one: a miss, read again.
            check(dto.formatVersion >= DetailCacheFormat.DATED) { "album row predates release dates" }
            // Likewise a row from before albums kept their label and the service's notes (album About): the
            // credits line and Apple Music's paragraph would be missing for the cache's week.
            check(dto.credited) { "album row predates labels and editorial notes" }
            // And (Apple Music, Spotify) a row from before tracks and albums kept their explicit mark.
            check(DetailCacheFormat.serves(dto.formatVersion, MediaId.parse(dto.id).provider)) {
                "album row predates explicit marks"
            }
            dto.toDomain()
        }

    /** [stillCurrent] guards a background write; see [write]. */
    suspend fun writeAlbum(profileId: String, id: String, value: Album, stillCurrent: () -> Boolean = { true }) =
        write(profileId, KIND_ALBUM, id, stillCurrent) {
            json.encodeToString(AlbumDto.serializer(), AlbumDto.from(value))
        }

    suspend fun readArtist(profileId: String, id: String): Cached<ArtistDetail>? =
        read(profileId, KIND_ARTIST, id) { row ->
            val dto = json.decodeFromString(ArtistDetailDto.serializer(), row)
            // Its releases' explicit marks: an Apple Music artist row from before them is read again.
            check(DetailCacheFormat.serves(dto.format, MediaId.parse(dto.id).provider)) {
                "artist row predates explicit marks"
            }
            dto.toDomain()
        }

    suspend fun writeArtist(
        profileId: String,
        id: String,
        value: ArtistDetail,
        stillCurrent: () -> Boolean = { true }
    ) = write(profileId, KIND_ARTIST, id, stillCurrent) {
        json.encodeToString(ArtistDetailDto.serializer(), ArtistDetailDto.from(value))
    }

    suspend fun readPlaylist(profileId: String, id: String): Cached<Playlist>? =
        read(profileId, KIND_PLAYLIST, id) {
            json.decodeFromString(PlaylistDto.serializer(), it).toDomain()
        }

    suspend fun writePlaylist(profileId: String, id: String, value: Playlist, stillCurrent: () -> Boolean = { true }) =
        write(profileId, KIND_PLAYLIST, id, stillCurrent) {
            json.encodeToString(PlaylistDto.serializer(), PlaylistDto.from(value))
        }

    /**
     * Library's Songs as last read for [profileId]'s [provider] account, one row per account
     * (kind [KIND_LIBRARY_SONGS], keyed by the provider). Ages out, trims and goes with the
     * account's other rows ([removeProfile]: a name-region change) like a detail row.
     */
    suspend fun readLibrarySongs(profileId: String, provider: String): Cached<List<Track>>? =
        read(profileId, KIND_LIBRARY_SONGS, provider) { row ->
            val dto = json.decodeFromString(LibrarySongsDto.serializer(), row)
            check(dto.format >= DetailCacheFormat.CURRENT) { "library songs row predates its format" }
            dto.toDomain()
        }

    /** [stillCurrent] guards a background write; see [write]. */
    suspend fun writeLibrarySongs(
        profileId: String,
        provider: String,
        tracks: List<Track>,
        stillCurrent: () -> Boolean = { true },
    ) = write(profileId, KIND_LIBRARY_SONGS, provider, stillCurrent) {
        json.encodeToString(LibrarySongsDto.serializer(), LibrarySongsDto.from(tracks))
    }

    /** Drop an album's cached copy (e.g. after a track favorite changes it). */
    suspend fun removeAlbum(profileId: String, id: String) =
        deleteTracked(profileId, KIND_ALBUM, id)

    /** Drop an artist's cached copy after a follow toggle. */
    suspend fun removeArtist(profileId: String, id: String) =
        deleteTracked(profileId, KIND_ARTIST, id)

    /** Drop a playlist's cached copy after the user edits it. */
    suspend fun removePlaylist(profileId: String, id: String) =
        deleteTracked(profileId, KIND_PLAYLIST, id)

    /** Every entry of [profileId]: what it holds was read under settings it no longer has. */
    suspend fun removeProfile(profileId: String) {
        runSuspendCatching { dao.deleteProfile(profileId) }
        sizeLock.withLock { totalBytesEstimate = null }
    }

    /** Hygiene pass (call once on startup): age out anything past [maxAgeMs]. */
    suspend fun purgeExpired() {
        runSuspendCatching {
            val cutoff = clock() - maxAgeMs
            val victims = dao.cachedBefore(cutoff)
                .filter { row -> !keeps(row.profileId, row.kind, row.entityId) }
            deleteRowsBatched(victims, cutoff = cutoff)
        }
        // Bulk delete of unknown size: drop the running total; the next write
        // re-seeds it with one SUM.
        sizeLock.withLock { totalBytesEstimate = null }
    }

    private suspend fun <V> read(
        profileId: String,
        kind: String,
        id: String,
        decode: (String) -> V,
    ): Cached<V>? {
        val entry = dao.get(profileId, kind, id) ?: return null
        if (clock() - entry.cachedAt > maxAgeMs && !keeps(profileId, kind, id)) {
            deleteTracked(profileId, kind, id)
            return null
        }
        return Cached(entry.cachedAt) {
            // Corrupt / incompatible JSON → treat as a miss rather than crash.
            val decoded = withContext(codecDispatcher) {
                runCatching { decode(entry.json) }.getOrNull()
            }
            if (decoded != null) {
                // LRU-touch only rows we actually serve — in the background: it
                // is a Room write, and the page has nothing to wait for in it.
                // Trims leave the row alone until it lands (completion, not a
                // finally: it fires even if the touch never got to run) …
                val now = clock()
                val key = Triple(profileId, kind, id)
                touchesPending += key
                scope.launch { runSuspendCatching { dao.touch(profileId, kind, id, now) } }
                    .invokeOnCompletion { touchesPending -= key }
            } else {
                // … never a corrupt one: delete it, or it would sit
                // LRU-protected in the cache forever.
                deleteTracked(profileId, kind, id)
            }
            decoded
        }
    }

    /**
     * Upsert one row. [stillCurrent] is asked under [sizeLock], right before the
     * upsert, and a false answer skips the write: a caller persisting in the
     * background (YoinRepository) passes its profile + invalidation check, so an
     * edit that drops the entry meanwhile always wins — its remove* either came
     * first (this write is skipped) or queues behind this write on the same lock.
     */
    private suspend fun write(
        profileId: String,
        kind: String,
        id: String,
        stillCurrent: () -> Boolean,
        encode: () -> String,
    ) {
        // Debug-only `detail.diskWrite` (encode + lock wait + upsert + any trim).
        val perf = YoinPerf.begin("detail.diskWrite")
        var chars = -1
        var skipped = false
        val result = runSuspendCatching {
            val encoded = withContext(codecDispatcher) { encode() }
            chars = encoded.length
            val now = clock()
            sizeLock.withLock {
                if (!stillCurrent()) {
                    skipped = true
                    return@withLock
                }
                // Code points, not String.length: SQLite LENGTH() counts code
                // points on TEXT (the old row's length comes straight from it),
                // so the new JSON must be measured in the same unit or non-BMP
                // characters drift the estimate low.
                val oldLen = dao.jsonLength(profileId, kind, id) ?: 0L
                val before = totalBytesEstimate ?: dao.totalBytes()
                // Unknown while mutating: stays null if anything below throws.
                totalBytesEstimate = null
                dao.upsert(DetailCacheEntry(profileId, kind, id, encoded, now, now))
                var total = (before - oldLen + encoded.codePointLength()).coerceAtLeast(0)
                if (total > maxBytes) total = trimToBudget(keepProfileId = profileId, keepKind = kind, keepId = id)
                totalBytesEstimate = total
            }
        }
        if (perf != null) {
            YoinPerf.end(
                perf,
                "kind" to kind,
                "chars" to chars,
                "ok" to result.isSuccess,
                "skipped" to skipped.takeIf { it }
            )
        }
    }

    /**
     * Delete one row, keeping [totalBytesEstimate] in step. The length lookup
     * runs only while a total is being tracked, and only a confirmed-present
     * row adjusts it (so a repeated delete can't skew the estimate).
     */
    private suspend fun deleteTracked(profileId: String, kind: String, id: String) {
        sizeLock.withLock {
            val len = if (totalBytesEstimate != null) {
                runSuspendCatching { dao.jsonLength(profileId, kind, id) }.getOrNull()
            } else {
                null
            }
            runSuspendCatching { dao.delete(profileId, kind, id) }.onSuccess {
                if (len != null) {
                    totalBytesEstimate = totalBytesEstimate?.minus(len)?.coerceAtLeast(0)
                }
            }
        }
    }

    /**
     * Once over [maxBytes], evict oldest-accessed entries until back under
     * [trimTargetBytes]; returns the post-eviction total (one fresh SUM, adjusted
     * per deletion), which the caller stores as the new running total. The row
     * just written (the keep* key) is never evicted by its own write, nor a row
     * served whose touch is still pending ([touchesPending]). Called with
     * [sizeLock] held.
     */
    private suspend fun trimToBudget(keepProfileId: String, keepKind: String, keepId: String): Long {
        // Debug-only `detail.diskTrim` (the SUM, the scan and every delete).
        val perf = YoinPerf.begin("detail.diskTrim")
        var rows = 0
        try {
            var total = dao.totalBytes()
            if (total <= maxBytes) return total
            // SQLite (minSdk 26) has no guaranteed window functions, so accumulate
            // victims in Kotlin and delete them in batched SQL statements per (profileId, kind).
            val victims = mutableListOf<DetailCacheSize>()
            for (row in dao.sizesOldestFirst()) {
                if (total <= trimTargetBytes) break
                if (row.profileId == keepProfileId && row.kind == keepKind && row.entityId == keepId) continue
                if (Triple(row.profileId, row.kind, row.entityId) in touchesPending) continue
                if (keeps(row.profileId, row.kind, row.entityId)) continue
                victims += row
                total -= row.bytes
                rows++
            }
            deleteRowsBatched(victims)
            return total
        } finally {
            if (perf != null) YoinPerf.end(perf, "rows" to rows)
        }
    }

    private suspend fun deleteRowsBatched(victims: List<DetailCacheSize>, cutoff: Long? = null) {
        if (victims.isEmpty()) return
        victims.groupBy { it.profileId to it.kind }.forEach { (groupKey, groupRows) ->
            val (profileId, kind) = groupKey
            groupRows.map { it.entityId }.chunked(DELETE_BATCH_SIZE).forEach { batch ->
                if (cutoff != null) {
                    dao.deleteExpiredBatch(profileId, kind, batch, cutoff)
                } else {
                    dao.deleteBatch(profileId, kind, batch)
                }
            }
        }
    }

    /** Same unit as SQLite LENGTH() on TEXT: code points, not UTF-16 units. */
    private fun String.codePointLength(): Long = codePointCount(0, length).toLong()

    companion object {
        const val KIND_ALBUM = "ALBUM"
        private const val KIND_ARTIST = "ARTIST"
        const val KIND_PLAYLIST = "PLAYLIST"
        private const val KIND_LIBRARY_SONGS = "LIBRARY_SONGS"

        /** ~24 MB on-disk cap (JSON char count proxy). */
        const val DEFAULT_MAX_BYTES = 24L * 1024 * 1024

        /** Max `entityId IN (...)` parameters per batch delete statement (plus profileId and kind). */
        internal const val DELETE_BATCH_SIZE = 200

        /** Entries older than this are never served and get purged (30 days). */
        const val DEFAULT_MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
    }
}
