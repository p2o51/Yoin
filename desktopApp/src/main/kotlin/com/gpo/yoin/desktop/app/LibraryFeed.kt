package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.LibraryCache
import com.gpo.yoin.desktop.data.LibraryContents
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.MusicLibrary
import com.gpo.yoin.desktop.data.SearchHits
import com.gpo.yoin.desktop.data.SongPager
import com.gpo.yoin.desktop.data.TrackItem
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What Library shows now: the lists (or none yet), and whether they are being read again. */
data class LibraryView(
    val contents: LibraryContents? = null,
    /** The lists are being read from the service (a first read, or stale-while-revalidate over the kept ones). */
    val refreshing: Boolean = false,
    /** The last read failed (the kept lists, if any, stay). */
    val error: Throwable? = null,
    /** [contents] came from the snapshot on disk and haven't been read again this run yet. */
    val fromDisk: Boolean = false,
    /** When [contents] were read. */
    val readAt: Long? = null,
    /** Albums so far while a first read (nothing kept) is under way, for the "N albums" line. */
    val albumsSoFar: Int = 0,
    val songsLoading: Boolean = false,
    val songsEnd: Boolean = false,
    val songsError: Throwable? = null,
    /** Pages of songs read on demand so far: a page that brought no row to show still changes the state. */
    val songPages: Int = 0,
    /** What the service found for the Songs view's filter ([LibraryFeed.findSongs]); null: not looked up. */
    val found: FoundSongs? = null,
)

/** The songs the service found for [query] so far, page after page. */
data class FoundSongs(
    val query: String,
    val songs: List<TrackItem> = emptyList(),
    val pages: Int = 0,
    val loading: Boolean = false,
    val end: Boolean = false,
    val error: Throwable? = null,
)

/**
 * Library's lists for the active account (Mac 0.8 WP4): stale-while-revalidate over [LibraryCache]. Opening Library
 * shows the kept lists at once (this run's, or the snapshot from the last run) and reads them again only when they are
 * older than [staleMs] or came from disk; Reload reads them again now. A first read with nothing kept shows the albums
 * as their pages arrive. The Songs view pages on demand ([loadMoreSongs]) through the library's [SongPager]; its filter
 * asks the service where that can search its songs ([findSongs]), and reads on through the same pager elsewhere.
 */
class LibraryFeed(
    private val scope: CoroutineScope,
    private val cache: LibraryCache,
    private val clock: () -> Long = System::currentTimeMillis,
    private val staleMs: Long = 10 * 60_000L,
) {
    private val _state = MutableStateFlow(LibraryView())
    val state: StateFlow<LibraryView> = _state.asStateFlow()

    private var accountId: String? = null
    private var library: MusicLibrary? = null
    private var refreshJob: Job? = null
    private var songsJob: Job? = null
    private var pager: SongPager? = null
    private var diskJob: Job? = null
    private var finder: SongPager? = null
    private var findJob: Job? = null

    /** Bumped on every account change: work for an earlier account never lands. */
    @Volatile
    private var generation = 0

    /** The active account changed (or signed out): the kept lists for the new one, if any, show straight away. */
    @Synchronized
    fun attach(accountId: String?, library: MusicLibrary?) {
        generation++
        refreshJob?.cancel()
        songsJob?.cancel()
        diskJob?.cancel()
        findJob?.cancel()
        pager = null
        finder = null
        this.accountId = accountId
        this.library = library
        _state.value = LibraryView()
        if (accountId == null || library == null) return
        // Fast path: if this account's library is already in memory, expose it synchronously on frame 0.
        cache.peekMemory(accountId)?.let { mem ->
            _state.value = LibraryView(contents = mem.contents, fromDisk = mem.fromDisk, readAt = mem.readAt.takeUnless { outdated.remove(accountId) })
            return
        }
        val gen = generation
        diskJob = scope.launch {
            val entry = withContext(Dispatchers.IO) { runCatching { cache.read(accountId, library) }.getOrNull() } ?: return@launch
            synchronized(this@LibraryFeed) {
                if (gen != generation || _state.value.contents != null) return@launch
                _state.update { it.copy(contents = entry.contents, fromDisk = entry.fromDisk, readAt = entry.readAt) }
            }
        }
    }

    /** The Songs view's filter is looked up by the service ([findSongs]). */
    val findsSongs: Boolean get() = library?.findsSongs == true

    /** Library opened: read the lists again when there are none, they came from disk, or they are stale; [force]: now. */
    @Synchronized
    fun open(force: Boolean = false) {
        val lib = library ?: return
        val id = accountId ?: return
        if (refreshJob?.isActive == true) return
        // The kept lists are still being read from disk: decide once they are in.
        diskJob?.takeIf { it.isActive }?.let { pending ->
            scope.launch {
                pending.join()
                open(force)
            }
            return
        }
        val s = _state.value
        val kept = s.contents
        // The snapshot from disk may still be on its way: a beat later this is called again by the page.
        val stale = kept == null || s.fromDisk || (s.readAt?.let { clock() - it > staleMs } ?: true)
        if (!force && !stale && s.error == null) return
        refresh(id, lib)
    }

    /** Reload (Settings): read everything again now. */
    fun reload() = open(force = true)

    /** A playlist renamed or deleted here: the kept list changes at once (the next read brings the service's own). */
    fun editPlaylists(transform: (List<LibraryItem>) -> List<LibraryItem>) {
        _state.update { v -> v.contents?.let { c -> v.copy(contents = c.copy(playlists = transform(c.playlists))) } ?: v }
    }

    /** Accounts whose library changed here while another was in use: read again when they are next. */
    private val outdated = HashSet<String>()

    /** The library of [accountId] has something new in it: read again now, or when the account is next in use. */
    @Synchronized
    fun changed(accountId: String) {
        if (accountId != this.accountId) {
            outdated += accountId
            return
        }
        val gen = generation
        // Lists being read already may have been asked for before the change.
        val before = refreshJob?.takeIf { it.isActive }
        if (before == null) return open(force = true)
        scope.launch {
            before.join()
            if (gen == generation) open(force = true)
        }
    }

    private fun refresh(id: String, lib: MusicLibrary) {
        val gen = generation
        _state.update { it.copy(refreshing = true, error = null) }
        refreshJob = scope.launch {
            try {
                val keptSongs = _state.value.contents?.songs?.size ?: 0
                val fresh = coroutineScope {
                    val recent = async { soft { lib.recentlyPlayed(60) } }
                    val artists = async { soft { lib.artists() } }
                    val playlists = async { soft { lib.playlists() } }
                    val favorites = async { runCatching { lib.favorites() }.getOrDefault(SearchHits()) }
                    val songs = async { firstSongs(lib, keptSongs) }
                    val albums = lib.allAlbums { soFar ->
                        // Nothing kept: show the albums as they come.
                        if (gen == generation && (_state.value.contents == null || _state.value.albumsSoFar > 0)) {
                            _state.update {
                                it.copy(
                                    albumsSoFar = soFar.size,
                                    contents = LibraryContents(emptyList(), soFar, emptyList(), emptyList(), emptyList(), SearchHits()),
                                )
                            }
                        }
                    }
                    val (songList, newPager) = songs.await()
                    pager = newPager
                    LibraryContents(recent.await(), albums, artists.await(), playlists.await(), songList, favorites.await()) to newPager.reachedEnd
                }
                if (gen != generation) return@launch
                val entry = withContext(Dispatchers.IO) { cache.write(id, lib.source, fresh.first) }
                if (gen != generation) return@launch
                _state.update {
                    it.copy(
                        contents = entry.contents, refreshing = false, error = null, fromDisk = false, readAt = entry.readAt,
                        albumsSoFar = 0, songsEnd = fresh.second, songsError = null,
                    )
                }
                findAgain()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                CrashLog.warn("library", "library read failed: ${com.gpo.yoin.desktop.data.LibraryException.describe(e)}")
                if (gen == generation) _state.update { it.copy(refreshing = false, error = e, albumsSoFar = 0) }
            }
        }
    }

    /** The Songs view's first pages: at least as many songs as were kept, so a refresh doesn't shorten the list. */
    private suspend fun firstSongs(lib: MusicLibrary, atLeast: Int): Pair<List<TrackItem>, SongPager> {
        val p = lib.songPager()
        val out = ArrayList<TrackItem>()
        runCatching {
            do {
                out += p.next()
            } while (!p.reachedEnd && out.size < atLeast.coerceAtMost(LibraryCache.SNAPSHOT_SONGS))
        }.onFailure { if (it is CancellationException) throw it }
        return out to p
    }

    /** The Songs view scrolled near its end: the next page, once at a time. */
    @Synchronized
    fun loadMoreSongs() {
        val s = _state.value
        if (s.songsEnd || s.songsLoading || s.refreshing) return
        // Kept songs from disk: the refresh brings a pager. Kept ones that needed no refresh, or whose refresh failed: a new one.
        if (pager == null && s.fromDisk && s.error == null) return
        val p = pager ?: library?.songPager()?.also { pager = it } ?: return
        val gen = generation
        _state.update { it.copy(songsLoading = true, songsError = null) }
        songsJob = scope.launch {
            try {
                val page = p.next()
                if (gen != generation) return@launch
                _state.update { v ->
                    val c = v.contents
                    v.copy(
                        contents = c?.copy(songs = (c.songs + page).distinctBy { it.key }),
                        // A page read across a refresh says nothing about the new list's end.
                        songsLoading = false, songsEnd = if (pager === p) p.reachedEnd else v.songsEnd, songPages = v.songPages + 1,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (gen == generation) _state.update { it.copy(songsLoading = false, songsError = e) }
            }
        }
    }

    /**
     * The Songs view is filtered by [query] (blank: no more). Where the service can search its songs, it is asked; the
     * search before is dropped.
     */
    @Synchronized
    fun findSongs(query: String) {
        val q = query.trim()
        if (_state.value.found?.query.orEmpty() == q) return
        findJob?.cancel()
        val p = if (q.isEmpty()) null else library?.takeIf { it.findsSongs }?.songSearch(q)
        finder = p
        _state.update { it.copy(found = if (p == null) null else FoundSongs(q)) }
        loadMoreFound()
    }

    /** The filtered Songs view is near its end: the search's next page, once at a time. */
    @Synchronized
    fun loadMoreFound() {
        val p = finder ?: return
        val f = _state.value.found ?: return
        if (f.loading || f.end) return
        _state.update { it.copy(found = f.copy(loading = true, error = null)) }
        readFound(p, f)
    }

    /** The lists were read again: so is what the service found, whose rows stay until the new ones are in. */
    @Synchronized
    private fun findAgain() {
        val f = _state.value.found ?: return
        val p = library?.takeIf { it.findsSongs }?.songSearch(f.query) ?: return
        findJob?.cancel()
        finder = p
        _state.update { it.copy(found = f.copy(loading = true, error = null)) }
        readFound(p, FoundSongs(f.query))
    }

    private fun readFound(p: SongPager, f: FoundSongs) {
        findJob = scope.launch {
            val next = try {
                val page = p.next()
                f.copy(songs = f.songs + page, pages = f.pages + 1, end = p.reachedEnd, error = null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                f.copy(error = e)
            }
            synchronized(this@LibraryFeed) {
                if (finder === p) _state.update { it.copy(found = next) }
            }
        }
    }

    /** The footer's "try again" after a page of songs failed. */
    fun retrySongs() {
        if (_state.value.found?.error != null) return loadMoreFound()
        _state.update { it.copy(songsError = null) }
        loadMoreSongs()
    }

    /** A signed-out account's kept lists go. */
    fun forget(accountId: String) = cache.forget(accountId)

    private suspend fun soft(block: suspend () -> List<LibraryItem>): List<LibraryItem> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        emptyList()
    }
}
