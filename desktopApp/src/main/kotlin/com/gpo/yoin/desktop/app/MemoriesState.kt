package com.gpo.yoin.desktop.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.StoreData
import com.gpo.yoin.desktop.data.TrackCollection
import com.gpo.yoin.desktop.data.memories.MacMemories
import com.gpo.yoin.desktop.data.memories.MacMemory
import com.gpo.yoin.desktop.data.memories.MEMORY_DECK_SIZE
import com.gpo.yoin.desktop.data.memories.MEMORY_SCAN
import com.gpo.yoin.desktop.data.memories.MEMORY_SCAN_OTHER
import com.gpo.yoin.desktop.data.memories.MemoryAlbumRef
import com.gpo.yoin.desktop.data.memories.MemoryCandidate
import com.gpo.yoin.desktop.data.memories.MemoryProseLanguage
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * The Memories page's state (Mac 0.8 WP16; Android `MemoriesViewModel` + `MemoriesDeckCoordinator`): the pool of album
 * Memories over every account, the deck dealt from it (kept while the app runs, as Android keeps the session's deck),
 * the page shown, and the albums' songs read for the account in use (once a run). Cards are resolved from the store as
 * it is now, so a title, note or score written anywhere shows at once.
 */
class MemoriesState(private val app: YoinApp, private val random: Random = Random(System.nanoTime())) {
    /** The pool, best first; null until read. */
    var pool by mutableStateOf<List<MemoryCandidate>?>(null)
        private set

    var loading by mutableStateOf(false)
        private set

    var failed by mutableStateOf(false)
        private set

    /** The deck's albums (keys), and the card shown. */
    var deck by mutableStateOf<List<String>>(emptyList())
        private set
    var page by mutableIntStateOf(0)

    /** Which way the last deal went (the new deck slides in from that side). */
    var dealtForward by mutableStateOf(true)
        private set

    /** The pool's account in use when it was read (a switch reads it again). */
    private var readFor: String? = null

    /** What the pool was read from: once these change, [refresh] reads it again. */
    private data class Signals(
        val accounts: List<com.gpo.yoin.desktop.data.Account>,
        val albumRatings: List<com.gpo.yoin.desktop.data.AlbumRatingRecord>,
        val localRatings: List<com.gpo.yoin.desktop.data.LocalRating>,
        val albumNotes: Map<String, List<com.gpo.yoin.desktop.data.Note>>,
        val notes: Map<String, List<com.gpo.yoin.desktop.data.Note>>,
        val plays: List<com.gpo.yoin.desktop.data.PlayRecord>,
    )

    private fun StoreData.signals() = Signals(accounts, albumRatings, localRatings, albumNotes, notes, plays)

    private var readFrom: Signals? = null

    /** Cards of the deck that a [refresh] took out of the pool: they stay until the next deal (Android `refreshDeck`). */
    private var held: List<MemoryCandidate> = emptyList()

    /** Album songs read this run for the account in use (by album item key). */
    private val details = ConcurrentHashMap<String, TrackCollection>()

    /** Albums whose songs couldn't be read: a [refresh] doesn't ask for them again, [open] does once the library was read again. */
    private val missed = ConcurrentHashMap.newKeySet<String>()
    private var readEpoch = 0

    /**
     * Reads the pool when it hasn't been read for the account in use (or [force]), then deals a deck, [focus] first.
     * What was rated or written since the pool was read joins after that, in place ([refresh]).
     */
    suspend fun open(focus: String? = null, force: Boolean = false) {
        val active = app.store.data.value.activeAccount?.id
        // Signed in again or reloaded: the songs that couldn't be read may be there now.
        val again = missed.isNotEmpty() && readEpoch != app.libraryEpoch
        if (pool == null || force || readFor != active || again) {
            if (readFor != active) missed.clear()
            load(askMissed = true)
        }
        val keys = pool.orEmpty().map { it.ref.key }
        when {
            focus != null && focus in keys -> dealNew(keys, focus)
            deck.isEmpty() || deck.any { k -> k !in keys && held.none { it.ref.key == k } } -> dealNew(keys, null)
        }
        refresh()
        val now = pool.orEmpty().map { it.ref.key }
        if (focus != null && focus !in keys && focus in now) dealNew(now, focus)
    }

    private fun dealNew(keys: List<String>, focus: String?) {
        deck = MacMemories.deal(keys, exclude = emptySet(), random = random, focus = focus)
        page = 0
        held = emptyList()
    }

    /** While a page shows Memories: scores, reviews and notes that change (here or by cloud sync) join it ([refresh]). */
    suspend fun follow() {
        app.store.data.map { it.signals() }.distinctUntilChanged().collectLatest {
            delay(REFRESH_AFTER_MS)
            refresh()
        }
    }

    /**
     * Reads the pool again when what it was read from changed. The deck keeps its cards, their order and the one shown;
     * albums that now qualify fill its free places.
     */
    private suspend fun refresh() {
        val d = app.store.data.value
        if (pool == null || readFor != d.activeAccount?.id || readFrom == d.signals()) return
        val before = pool.orEmpty()
        if (!load()) return
        val keys = pool.orEmpty().map { it.ref.key }
        val accounts = app.store.data.value.accounts.mapTo(HashSet()) { it.id }
        val gone = (before + held).filter { it.ref.key !in keys && it.ref.accountId in accounts }.associateBy { it.ref.key }
        val shown = deck.getOrNull(page)
        val kept = deck.filter { it in keys || it in gone }
        held = kept.mapNotNull(gone::get)
        val free = (MEMORY_DECK_SIZE - kept.size).coerceAtLeast(0)
        deck = kept + MacMemories.deal(keys.filterNot { it in kept }, exclude = emptySet(), random = random).take(free)
        page = shown?.let { deck.indexOf(it) }?.coerceAtLeast(0) ?: 0
    }

    /** Past the deck's end (or start): a new deck of the ones not shown, landing on its first (or last) card. */
    fun deal(forward: Boolean) {
        val keys = pool.orEmpty().map { it.ref.key }
        if (keys.size <= deck.size) return
        deck = MacMemories.deal(keys, exclude = deck.toSet(), random = random)
        held = emptyList()
        dealtForward = forward
        page = if (forward) 0 else deck.lastIndex
    }

    /**
     * The pool for every account (Android: the account in use's 48, each other's 24), album songs read for the one in use;
     * those that couldn't be read before only with [askMissed]. False when it failed.
     */
    private suspend fun load(askMissed: Boolean = false): Boolean {
        loading = true
        failed = false
        try {
            val d = app.store.data.value
            val active = d.activeAccount?.id
            val lib = app.library.value
            val epoch = app.libraryEpoch
            // Off the UI thread: the other accounts' albums are files, and every play is looked at for each album.
            val out = withContext(Dispatchers.IO) {
                val albums = app.echoAlbums()
                val gate = Semaphore(6)
                coroutineScope {
                    MacMemories.accounts(d).map { account ->
                        val items = albums[account].orEmpty().filter { it.kind == ItemKind.ALBUM }.associateBy { it.source to it.id }
                        val seeds = MacMemories.seeds(d, account, if (account == active) MEMORY_SCAN else MEMORY_SCAN_OTHER)
                        val candidates = seeds.map { ref ->
                            async {
                                val detail = if (account == active && lib != null && lib.source == ref.source) gate.withPermit { detail(ref, askMissed) } else null
                                MacMemories.candidate(d, ref, detail, items[ref.source to ref.albumId])
                            }
                        }.awaitAll().filterNotNull()
                        MacMemories.pool(candidates, if (account == active) MEMORY_SCAN else MEMORY_SCAN_OTHER)
                    }.flatten()
                }
            }
            pool = out
            readFor = active
            readFrom = d.signals()
            if (askMissed) readEpoch = epoch
            return true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
            return false
        } finally {
            loading = false
        }
    }

    private suspend fun detail(ref: MemoryAlbumRef, askMissed: Boolean): TrackCollection? {
        details[ref.itemKey]?.let { return it }
        if (!askMissed && ref.itemKey in missed) return null
        val lib = app.library.value ?: return null
        return try {
            lib.album(ref.albumId).also {
                details[ref.itemKey] = it
                missed -= ref.itemKey
            }
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            missed += ref.itemKey
            null
        }
    }

    /** [key]'s card as the store says now; null when it isn't in the pool. */
    fun resolve(d: StoreData, key: String, appLanguage: MemoryProseLanguage): MacMemory? {
        val c = pool?.firstOrNull { it.ref.key == key } ?: held.firstOrNull { it.ref.key == key } ?: return null
        // A candidate read before a note or score changed is read again from the store (its songs stay).
        val fresh = MacMemories.candidate(d, c.ref, c.detail, null)?.let { f ->
            f.copy(albumName = c.albumName, artist = c.artist ?: f.artist, year = c.year ?: f.year, coverRef = c.coverRef ?: f.coverRef, totalTracks = c.totalTracks)
        } ?: c
        val other = if (c.ref.accountId == d.activeAccount?.id) null else d.accounts.firstOrNull { it.id == c.ref.accountId }?.label ?: c.ref.accountId
        return MacMemories.resolve(d, fresh, other, app.clock(), app.zone, appLanguage)
    }

    /** The album a card opens: the account in use's opens at once; another's asks to switch first (Android's notice). */
    fun openAlbum(memory: MacMemory, ask: (onConfirm: () -> Unit) -> Unit) {
        val ref = memory.ref
        val go = { app.nav.go(Route.Album(ref.albumId, ref.source)) }
        if (memory.otherAccount == null) go() else ask {
            app.switchAccount(ref.accountId)
            go()
        }
    }

    /** Names (or, blank, restores) the Memory's title in its account; Android's store rules ([com.gpo.yoin.desktop.data.LocalStore.setAlbumMemoryTitle]). */
    fun setTitle(memory: MacMemory, title: String?) {
        val ref = memory.ref
        if (title.isNullOrBlank()) app.store.clearAlbumMemoryTitle(ref.accountId, ref.provider, ref.androidId)
        else app.store.setAlbumMemoryTitle(ref.accountId, ref.provider, ref.androidId, title, now = app.clock())
    }

    /** Writes [memory]'s review from its diary (Android's diary writer): the album's review in its account, synced like one. */
    fun saveReview(memory: MacMemory, text: String) {
        val ref = memory.ref
        app.store.setAlbumReview(ref.accountId, ref.provider, ref.androidId, text, now = app.clock())
    }

    /** The library item for a card (its right-click menu), the account in use's only. */
    fun item(memory: MacMemory): LibraryItem? {
        if (memory.otherAccount != null || app.library.value?.source != memory.ref.source) return null
        return LibraryItem(memory.ref.albumId, ItemKind.ALBUM, memory.ref.source, memory.albumName, memory.artist, app.library.value?.coverUrl(memory.coverRef, 600), memory.coverRef, memory.year)
    }

    /** A card's cover: the account in use's library builds it; another account's only when its reference is already a URL. */
    fun coverUrl(memory: MacMemory, sizePx: Int = 600): String? = coverUrl(memory.coverRef, memory.ref, memory.otherAccount == null, sizePx)

    /** The same for a candidate of the pool, not resolved. */
    fun coverUrl(candidate: MemoryCandidate, sizePx: Int): String? =
        coverUrl(candidate.coverRef, candidate.ref, candidate.ref.accountId == app.store.data.value.activeAccount?.id, sizePx)

    private fun coverUrl(coverRef: String?, album: MemoryAlbumRef, own: Boolean, sizePx: Int): String? {
        val ref = coverRef ?: return null
        val lib = app.library.value
        return when {
            own && lib?.source == album.source -> lib.coverUrl(ref, sizePx)
            else -> com.gpo.yoin.desktop.image.ArtworkUrls.asUrl(ref, sizePx)
        }
    }

    private companion object {
        /** Scores and notes given one after another are read once. */
        const val REFRESH_AFTER_MS = 400L
    }
}
