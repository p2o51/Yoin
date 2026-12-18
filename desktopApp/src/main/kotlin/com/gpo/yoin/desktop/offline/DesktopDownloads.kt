package com.gpo.yoin.desktop.offline

import com.gpo.yoin.desktop.DesktopOs
import com.gpo.yoin.desktop.app.CrashLog
import com.gpo.yoin.desktop.data.AtomicFiles
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.LocalAudio
import com.gpo.yoin.desktop.player.MacStreams
import com.gpo.yoin.shared.data.StreamQuality
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.FileTime
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json

/**
 * This computer's songs (Android `OfflineDownloads`): the downloads the listener keeps ([downloadsDir], nothing evicts
 * them) and the audio cache the songs played lately fill ([cacheDir], the ones played least lately go first past
 * [DownloadSettings.cacheLimitMb]). The player opens a kept song's file instead of the network ([localUri]): a
 * download first, at whatever quality it was kept, then a cached copy of the very stream it would ask for.
 *
 * A download is kept under the song's [StreamKeys.song] (server, user, id), so two accounts never share one and the
 * index (`offline.json`) holds no credential: the stream URL is signed by the active account as each download starts
 * ([attach]). Songs of another account wait until it is active again. A download runs [parallel] at a time; a quit
 * mid-song starts that song again next launch. Null folders: nothing is kept (tests, a build without a data folder).
 */
class DesktopDownloads(
    val downloadsDir: Path?,
    cacheDir: Path?,
    private val fetcher: AudioFetcher = JdkAudioFetcher(),
    /** What this computer's player decodes as it is: AVFoundation on the Mac, libVLC elsewhere ([MacStreams]). */
    val playable: (suffix: String?, contentType: String?) -> Boolean = if (DesktopOs.isMac) MacStreams::avPlayable else MacStreams::vlcPlayable,
    private val clock: () -> Long = System::currentTimeMillis,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val parallel: Int = 2,
    private val saveDelayMs: Long = 500,
) : LocalAudio {
    /** The audio cache's folder; null when there is none. */
    val cacheDir: Path? = cacheDir

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val lock = Any()
    private val saveLock = Any()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val indexFile = downloadsDir?.resolve(INDEX_FILE)

    /** Whether this build keeps downloads at all. */
    val available: Boolean get() = downloadsDir != null

    private val _index = MutableStateFlow(OfflineIndex())

    /** Every account's downloads and the settings. */
    val index: StateFlow<OfflineIndex> = _index.asStateFlow()

    private val _progress = MutableStateFlow<Map<String, Float>>(emptyMap())

    /** Songs downloading now: key → 0…1. */
    val progress: StateFlow<Map<String, Float>> = _progress.asStateFlow()

    private val _doneKeys = MutableStateFlow<Set<String>>(emptySet())

    /** The keys of the songs wholly downloaded (every account): what a song row's mark reads. */
    val doneKeys: StateFlow<Set<String>> = _doneKeys.asStateFlow()

    private val _cacheBytes = MutableStateFlow(0L)

    /** What the audio cache holds, bytes. */
    val cacheBytes: StateFlow<Long> = _cacheBytes.asStateFlow()

    private val jobs = HashMap<String, Job>()
    private val slots = Semaphore(parallel)
    private var saveJob: Job? = null

    @Volatile private var activeAccount: () -> String? = { null }

    @Volatile private var signer: (accountId: String, songId: String) -> String? = { _, _ -> null }

    /** The audio cache: file name ([StreamKeys.fileName] of the stream key) → its file, size and last use. */
    private class Cached(val file: Path, val bytes: Long, var used: Long)

    private val cache = LinkedHashMap<String, Cached>()
    private val caching = HashSet<String>()
    private val cacheSlot = Semaphore(1)

    init {
        _index.value = load()
        refreshDone(_index.value)
        loadCache()
    }

    /**
     * Ties downloads to the accounts: [activeAccount] is the Subsonic account the library shows (null: none), [signer]
     * a signed stream URL for one of its songs (null while that account isn't active). Starts what was waiting.
     */
    fun attach(activeAccount: () -> String?, signer: (accountId: String, songId: String) -> String?) {
        this.activeAccount = activeAccount
        this.signer = signer
        kick()
    }

    val settings: DownloadSettings get() = _index.value.settings

    fun setQuality(quality: StreamQuality) = update { it.copy(settings = it.settings.copy(quality = quality.key)) }

    fun setCacheLimit(mb: Int) {
        update { it.copy(settings = it.settings.copy(cacheLimitMb = mb)) }
        scope.launch { pruneCache() }
    }

    /** [accountId]'s downloads as albums, playlists and songs. */
    fun libraryOf(accountId: String?, index: OfflineIndex = _index.value, progress: Map<String, Float> = _progress.value): OfflineLibrary =
        OfflineLibrary(if (accountId == null) emptyList() else index.songs.filter { it.accountId == accountId }, progress)

    /** The download of [track] (any state), or null. */
    fun songOf(track: DesktopTrack): DownloadedSong? {
        if (track.source != DesktopSource.SUBSONIC) return null
        val key = track.streamUrl?.let(StreamKeys::song) ?: return null
        return _index.value.songs.firstOrNull { it.key == key }
    }

    /** Every account's finished downloads on disk, bytes. */
    fun downloadBytes(index: OfflineIndex = _index.value): Long = index.songs.sumOf { if (it.state == DownloadState.DONE) it.bytes else 0L }

    // ---------------------------------------------------------------- downloads

    /**
     * Downloads [tracks] (their Subsonic songs) as [collection] for [accountId] at the quality Settings names. Songs
     * already kept stay as they are and are now held by [collection] too; a song that failed is tried again. Returns
     * how many songs [collection] now holds.
     */
    fun download(accountId: String, tracks: List<TrackItem>, collection: OfflineCollection): Int {
        if (!available) return 0
        val quality = settings.downloadQuality
        val now = clock()
        var held = 0
        update { idx ->
            val byKey = LinkedHashMap<String, DownloadedSong>()
            idx.songs.forEach { byKey[it.key] = it }
            tracks.forEachIndexed { i, t ->
                if (t.track.source != DesktopSource.SUBSONIC) return@forEachIndexed
                val key = t.track.streamUrl?.let(StreamKeys::song) ?: return@forEachIndexed
                val old = byKey[key]
                val collections = old?.collections.orEmpty().filterNot { it.key == collection.key } + collection
                val positions = old?.positions.orEmpty() + (collection.key to i)
                byKey[key] = old?.copy(
                    collections = collections,
                    positions = positions,
                    state = if (old.state == DownloadState.FAILED) DownloadState.QUEUED else old.state,
                ) ?: newSong(t, key, accountId, quality, now).copy(collections = collections, positions = positions)
                held++
            }
            idx.copy(songs = byKey.values.toList())
        }
        kick()
        return held
    }

    /** Takes [collectionKey] away from [accountId]'s downloads: its songs go unless another download still holds them. */
    fun remove(accountId: String, collectionKey: String) {
        val gone = ArrayList<DownloadedSong>()
        update { idx ->
            idx.copy(
                songs = idx.songs.mapNotNull { s ->
                    if (s.accountId != accountId || !s.holds(collectionKey)) return@mapNotNull s
                    val rest = s.collections.filterNot { it.key == collectionKey }
                    if (rest.isEmpty()) {
                        gone += s
                        null
                    } else {
                        s.copy(collections = rest, positions = s.positions - collectionKey)
                    }
                },
            )
        }
        gone.forEach(::discard)
    }

    /** Every account's downloads. */
    fun removeAll() {
        val all = _index.value.songs
        update { it.copy(songs = emptyList()) }
        all.forEach(::discard)
        // Anything left behind (a file from an index that was lost).
        downloadsDir?.let { dir ->
            runCatching {
                Files.list(dir).use { s -> s.filter { !it.fileName.toString().startsWith(INDEX_FILE) }.toList() }.forEach { runCatching { Files.deleteIfExists(it) } }
            }
        }
    }

    /** Starts the active account's waiting downloads (after an account switch, a sign-in, a new download). */
    fun kick() {
        if (!available) return
        val account = activeAccount() ?: return
        val todo = synchronized(lock) {
            _index.value.songs.filter { it.accountId == account && it.state == DownloadState.QUEUED && jobs[it.key]?.isActive != true }
        }
        todo.forEach(::start)
    }

    private fun start(song: DownloadedSong) {
        synchronized(lock) {
            if (jobs[song.key]?.isActive == true) return
            val job = scope.launch {
                try {
                    slots.withPermit { run(song.key) }
                } finally {
                    synchronized(lock) { if (jobs[song.key] === coroutineContext[Job]) jobs.remove(song.key) }
                }
            }
            jobs[song.key] = job
        }
    }

    private suspend fun run(key: String) {
        val dir = downloadsDir ?: return
        val s = _index.value.songs.firstOrNull { it.key == key } ?: return
        if (s.state != DownloadState.QUEUED) return
        // Another account's song waits for it; so does one whose account can't sign now.
        if (s.accountId != activeAccount()) return
        val signed = signer(s.accountId, s.songId) ?: return
        if (StreamKeys.song(signed) != key) return
        val quality = StreamQuality.fromKey(s.quality) ?: DownloadSettings.DEFAULT_QUALITY
        val plan = MacStreams.plan(quality, s.sourceSuffix, s.sourceKbps, s.sourceContentType, playable)
        val url = MacStreams.urlFor(signed, plan, s.sourceKbps)
        setState(key) { it.copy(state = DownloadState.DOWNLOADING) }
        val name = StreamKeys.fileName(key)
        val part = dir.resolve("$name.part")
        // Without a length (a transcode), the song's length at the cap stands in for it.
        val estimate = s.durationMs?.let { ms -> (plan.maxBitRateKbps ?: s.sourceKbps)?.let { kbps -> ms / 1000 * kbps * 125L } }
        try {
            Files.createDirectories(dir)
            val type = fetcher.fetch(url, part) { bytes, total ->
                val whole = total ?: estimate
                val f = if (whole != null && whole > 0) (bytes.toFloat() / whole).coerceIn(0f, 0.99f) else 0f
                _progress.value = _progress.value + (key to f)
            }
            val suffix = keptSuffix(plan.format, s.sourceSuffix, type)
            val file = dir.resolve(if (suffix != null) "$name.$suffix" else name)
            Files.move(part, file, StandardCopyOption.REPLACE_EXISTING)
            val bytes = Files.size(file)
            var kept = false
            update { idx ->
                idx.copy(
                    songs = idx.songs.map {
                        if (it.key != key) {
                            it
                        } else {
                            kept = true
                            it.copy(state = DownloadState.DONE, file = file.fileName.toString(), suffix = suffix, bytes = bytes)
                        }
                    },
                )
            }
            // Removed while it downloaded.
            if (!kept) runCatching { Files.deleteIfExists(file) }
        } catch (e: CancellationException) {
            runCatching { Files.deleteIfExists(part) }
            setState(key) { if (it.state == DownloadState.DOWNLOADING) it.copy(state = DownloadState.QUEUED) else it }
            throw e
        } catch (e: Throwable) {
            runCatching { Files.deleteIfExists(part) }
            CrashLog.warn("downloads", "a download failed: ${e.javaClass.simpleName}")
            setState(key) { it.copy(state = DownloadState.FAILED) }
        } finally {
            _progress.value = _progress.value - key
        }
    }

    /** A song no download holds any more: stop it, delete its file. */
    private fun discard(song: DownloadedSong) {
        synchronized(lock) { jobs.remove(song.key) }?.cancel()
        val dir = downloadsDir ?: return
        song.file?.let { runCatching { Files.deleteIfExists(dir.resolve(it)) } }
        runCatching { Files.deleteIfExists(dir.resolve(StreamKeys.fileName(song.key) + ".part")) }
        _progress.value = _progress.value - song.key
    }

    private fun newSong(t: TrackItem, key: String, accountId: String, quality: StreamQuality, now: Long) = DownloadedSong(
        key = key,
        accountId = accountId,
        songId = t.track.id,
        title = t.track.title,
        artist = t.track.artist,
        album = t.track.album,
        albumId = t.albumId,
        artistId = t.artistId,
        coverRef = t.coverRef,
        durationMs = t.track.durationMs,
        number = t.number,
        disc = t.disc,
        sourceSuffix = t.track.suffix,
        sourceContentType = t.track.contentType,
        sourceKbps = t.track.bitRateKbps,
        replayGain = StoredGain.of(t.track.replayGain),
        quality = quality.key,
        addedAt = now,
    )

    // ---------------------------------------------------------------- playing from disk

    override fun localUri(track: DesktopTrack, streamUrl: String, playable: (suffix: String?, contentType: String?) -> Boolean): String? {
        if (track.source != DesktopSource.SUBSONIC) return null
        downloadedFile(track)?.let { (file, suffix) ->
            if (suffix != null && playable(suffix, null)) return file.toUri().toString()
        }
        return cachedFile(streamUrl, playable)?.toUri()?.toString()
    }

    /** [track]'s downloaded file and its suffix, when it is wholly on disk. */
    fun downloadedFile(track: DesktopTrack): Pair<Path, String?>? {
        val dir = downloadsDir ?: return null
        val key = track.streamUrl?.let(StreamKeys::song) ?: return null
        if (key !in _doneKeys.value) return null
        val song = _index.value.songs.firstOrNull { it.key == key && it.state == DownloadState.DONE } ?: return null
        val file = dir.resolve(song.file ?: return null)
        return if (Files.isRegularFile(file)) file to song.suffix else null
    }

    // ---------------------------------------------------------------- the audio cache

    /** The cached copy of [streamUrl] (this transcode of this song), when it is kept and the engine plays it. */
    fun cachedFile(streamUrl: String, playable: (suffix: String?, contentType: String?) -> Boolean = this.playable): Path? {
        val key = StreamKeys.stream(streamUrl) ?: return null
        val name = StreamKeys.fileName(key)
        val hit = synchronized(lock) { cache[name] } ?: return null
        val suffix = hit.file.fileName.toString().substringAfterLast('.', "").ifEmpty { null } ?: return null
        if (!playable(suffix, null) || !Files.isRegularFile(hit.file)) return null
        val now = clock()
        hit.used = now
        scope.launch { runCatching { Files.setLastModifiedTime(hit.file, FileTime.fromMillis(now)) } }
        return hit.file
    }

    /**
     * Keeps a copy of [streamUrl] ([track] playing from the network) in the audio cache, so it plays from disk next
     * time. Nothing happens when the cache is off, the song is downloaded or already kept.
     */
    fun cacheFill(track: DesktopTrack, streamUrl: String) {
        val dir = cacheDir ?: return
        if (track.source != DesktopSource.SUBSONIC || settings.cacheLimitMb <= 0) return
        if (downloadedFile(track) != null) return
        val parts = StreamKeys.parts(streamUrl) ?: return
        val key = StreamKeys.stream(streamUrl) ?: return
        val name = StreamKeys.fileName(key)
        synchronized(lock) {
            if (name in cache || !caching.add(name)) return
        }
        scope.launch {
            cacheSlot.withPermit {
                val part = dir.resolve("$name.part")
                try {
                    Files.createDirectories(dir)
                    val type = fetcher.fetch(streamUrl, part) { _, _ -> }
                    val suffix = keptSuffix(parts.format, track.suffix, type) ?: return@withPermit
                    val file = dir.resolve("$name.$suffix")
                    Files.move(part, file, StandardCopyOption.REPLACE_EXISTING)
                    val entry = Cached(file, Files.size(file), clock())
                    synchronized(lock) { cache[name] = entry }
                    pruneCache()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    CrashLog.warn("audio-cache", "a song wasn't cached: ${e.javaClass.simpleName}")
                } finally {
                    runCatching { Files.deleteIfExists(part) }
                    synchronized(lock) { caching.remove(name) }
                }
            }
        }
    }

    /** Empties the audio cache. */
    fun clearCache() {
        val all = synchronized(lock) { cache.values.toList().also { cache.clear() } }
        all.forEach { runCatching { Files.deleteIfExists(it.file) } }
        refreshCacheBytes()
    }

    /** Drops the songs played least lately until the cache fits its size. */
    private fun pruneCache() {
        val limit = settings.cacheLimitMb.toLong() * 1024 * 1024
        val dropped = synchronized(lock) {
            var total = cache.values.sumOf { it.bytes }
            val out = ArrayList<Cached>()
            cache.entries.sortedBy { it.value.used }.forEach { (name, c) ->
                if (total <= limit) return@forEach
                cache.remove(name)
                total -= c.bytes
                out += c
            }
            out
        }
        dropped.forEach { runCatching { Files.deleteIfExists(it.file) } }
        refreshCacheBytes()
    }

    private fun refreshCacheBytes() {
        _cacheBytes.value = synchronized(lock) { cache.values.sumOf { it.bytes } }
    }

    private fun loadCache() {
        val dir = cacheDir ?: return
        runCatching {
            if (!Files.isDirectory(dir)) return
            Files.list(dir).use { s -> s.toList() }.forEach { f ->
                val n = f.fileName.toString()
                when {
                    n.endsWith(".part") -> runCatching { Files.deleteIfExists(f) }
                    Files.isRegularFile(f) -> cache[n.substringBefore('.')] = Cached(f, Files.size(f), Files.getLastModifiedTime(f).toMillis())
                }
            }
        }
        refreshCacheBytes()
    }

    // ---------------------------------------------------------------- the index

    private fun setState(key: String, change: (DownloadedSong) -> DownloadedSong) =
        update { idx -> idx.copy(songs = idx.songs.map { if (it.key == key) change(it) else it }) }

    private fun update(change: (OfflineIndex) -> OfflineIndex) {
        synchronized(lock) {
            val next = change(_index.value)
            _index.value = next
            refreshDone(next)
        }
        scheduleSave()
    }

    private fun refreshDone(idx: OfflineIndex) {
        val done = idx.songs.mapNotNullTo(HashSet()) { if (it.state == DownloadState.DONE) it.key else null }
        if (done != _doneKeys.value) _doneKeys.value = done
    }

    private fun scheduleSave() {
        indexFile ?: return
        synchronized(lock) {
            if (saveJob?.isActive == true) return
            saveJob = scope.launch {
                delay(saveDelayMs)
                save()
            }
        }
    }

    /** Writes the index now (also on [close]). */
    fun save() {
        val file = indexFile ?: return
        // One write at a time, of the index as it is then: close() can save while a scheduled save is still writing,
        // and both go through the same temporary file.
        synchronized(saveLock) {
            val text = synchronized(lock) { json.encodeToString(OfflineIndex.serializer(), _index.value) }
            runCatching {
                Files.createDirectories(file.parent)
                AtomicFiles.write(file, text.toByteArray())
            }.onFailure { CrashLog.warn("downloads", "the download list wasn't saved: ${it.javaClass.simpleName}") }
        }
    }

    /**
     * The index as it was left: a song that was downloading is queued again (its part file goes), and one whose file
     * was finished but not yet written down (a quit right then) is done.
     */
    private fun load(): OfflineIndex {
        val file = indexFile ?: return OfflineIndex()
        val dir = file.parent
        val read = runCatching { if (Files.isRegularFile(file)) json.decodeFromString(OfflineIndex.serializer(), Files.readString(file)) else null }
            .onFailure { CrashLog.warn("downloads", "the download list couldn't be read: ${it.javaClass.simpleName}") }
            .getOrNull() ?: OfflineIndex()
        val files = runCatching { if (Files.isDirectory(dir)) Files.list(dir).use { s -> s.toList() } else emptyList() }.getOrDefault(emptyList())
        files.filter { it.fileName.toString().endsWith(".part") }.forEach { runCatching { Files.deleteIfExists(it) } }
        val byName = files.filterNot { it.fileName.toString().endsWith(".part") || it.fileName.toString() == INDEX_FILE }
            .associateBy { it.fileName.toString().substringBefore('.') }
        return read.copy(
            songs = read.songs.map { s ->
                val name = StreamKeys.fileName(s.key)
                val onDisk = byName[name]
                when {
                    s.state == DownloadState.DONE && (s.file == null || !Files.isRegularFile(dir.resolve(s.file))) ->
                        s.copy(state = DownloadState.QUEUED, file = null, bytes = 0)
                    s.state != DownloadState.DONE && s.state != DownloadState.FAILED && onDisk != null -> {
                        val suffix = onDisk.fileName.toString().substringAfter('.', "").ifEmpty { null }
                        s.copy(state = DownloadState.DONE, file = onDisk.fileName.toString(), suffix = suffix, bytes = Files.size(onDisk))
                    }
                    s.state == DownloadState.DOWNLOADING -> s.copy(state = DownloadState.QUEUED)
                    else -> s
                }
            },
        )
    }

    /** Stops the downloads (they go on next launch) and writes the index. */
    fun close() {
        scope.cancel()
        save()
    }

    companion object {
        const val INDEX_FILE = "offline.json"

        /**
         * `Downloads` beside store.json, except on Windows: there `%LOCALAPPDATA%\Yoin\Downloads`, not the roaming
         * `%APPDATA%` store.json lives in. A data folder set for tests and screenshots (-Dyoin.desktop.dataDir) keeps
         * them beside store.json everywhere.
         */
        fun defaultDownloadsDir(
            storeFile: Path,
            local: Boolean = DesktopOs.isWindows && !dataDirOverridden(),
            localDataDir: () -> Path = DesktopOs::localDataDir,
        ): Path = if (local) localDataDir().resolve("Downloads") else storeFile.parent.resolve("Downloads")

        /** `<cache folder>/audio` (Library/Caches on the Mac, %LOCALAPPDATA% on Windows: not backed up, not roamed). */
        fun defaultCacheDir(cacheRoot: Path): Path = cacheRoot.resolve("audio")

        private fun dataDirOverridden() = (System.getProperty("yoin.desktop.dataDir") ?: System.getenv("YOIN_DESKTOP_DATADIR")) != null

        /**
         * Moves downloads kept in [from] (a build that put them in the roaming `%APPDATA%`) into [to], once: each file
         * [to] hasn't got, then the two lists merged ([to]'s entry wins) and [from] removed. Returns the folder to use:
         * [to], or [from] while any file couldn't be moved (it's tried again next launch), so no download is lost.
         */
        fun migrateDownloads(from: Path, to: Path): Path {
            if (from == to || !Files.isDirectory(from)) return to
            return runCatching {
                Files.createDirectories(to)
                val entries = Files.list(from).use { it.toList() }
                var failed = 0
                entries.filter { it.fileName.toString() != INDEX_FILE }.forEach { f ->
                    val n = f.fileName.toString()
                    val target = to.resolve(n)
                    when {
                        n.endsWith(".part") || n.endsWith(".tmp") -> runCatching { Files.deleteIfExists(f) }
                        Files.exists(target) -> runCatching { Files.deleteIfExists(f) }
                        else -> runCatching { Files.move(f, target) }.onFailure { failed++ }
                    }
                }
                if (failed > 0) {
                    CrashLog.warn("downloads", "$failed downloads couldn't move to the local folder; using the old one")
                    return from
                }
                val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
                fun read(p: Path) = runCatching { json.decodeFromString(OfflineIndex.serializer(), Files.readString(p)) }.getOrNull()
                val oldIndex = from.resolve(INDEX_FILE)
                val old = if (Files.exists(oldIndex)) read(oldIndex) else null
                if (old != null) {
                    val target = to.resolve(INDEX_FILE)
                    val now = if (Files.exists(target)) read(target) else null
                    val merged = if (now == null) old else now.copy(songs = now.songs + old.songs.filter { o -> now.songs.none { it.key == o.key } })
                    AtomicFiles.write(target, json.encodeToString(OfflineIndex.serializer(), merged).toByteArray())
                }
                Files.deleteIfExists(oldIndex)
                runCatching { Files.delete(from) }
                to
            }.getOrElse {
                CrashLog.warn("downloads", "downloads stay in the old folder: ${it.javaClass.simpleName}")
                from
            }
        }
    }
}
