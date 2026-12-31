package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

/**
 * The album / playlist / artist pages read this session (YOI-61 phase 2): Back, Forward and a second open draw at once
 * instead of fetching again, and a card hovered for a moment is read before the click ([HoverPrefetch]).
 *
 * - An LRU of [capacity] pages, for one account at a time: [switchAccount] (sign-in, account switch, sign-out) forgets
 *   everything and drops reads still under way, so a late answer never lands under another account.
 * - One read per page at a time ([load]): a page that opens while its hover read is on the wire waits for that read.
 *   Reads run in the cache's scope (a child of the app's), not in the page that asked, so leaving the page doesn't throw the answer away.
 * - Failures aren't kept. An entry older than [freshMs] is still shown, and the page reads it again quietly
 *   ([isStale]).
 * - [rememberItem] keeps the [LibraryItem] a page was opened or hovered from (title, cover, artist): the page draws its
 *   head from it at once while the rest loads.
 */
class DetailCache(
    parent: CoroutineScope,
    val capacity: Int = DEFAULT_CAPACITY,
    private val freshMs: Long = DEFAULT_FRESH_MS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** One page: an album or playlist ([TrackCollection]) or an artist ([ArtistPage]). */
    data class Key(val kind: ItemKind, val id: String)

    private class Entry(val value: Any, val at: Long)

    /** Reads fail on their own: a failed one never cancels the others (or [parent]). */
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]))

    private val lock = Any()
    private var account: String? = null

    /** Bumped on every [switchAccount] / [clear]: a read started before it isn't kept. */
    private var generation = 0L
    private val entries = object : LinkedHashMap<Key, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Entry>?): Boolean = size > capacity
    }
    private val flights = HashMap<Key, Deferred<Any>>()
    private val items = object : LinkedHashMap<String, LibraryItem>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LibraryItem>?): Boolean = size > ITEM_CAPACITY
    }

    /** The account whose pages are kept (null: none). */
    val accountId: String? get() = synchronized(lock) { account }

    /** How many pages are kept now. */
    val size: Int get() = synchronized(lock) { entries.size }

    /**
     * The library now belongs to [id]: a different account forgets every page and every item, and drops the reads
     * under way.
     */
    fun switchAccount(id: String?) {
        val dropped = synchronized(lock) {
            if (id == account) return
            account = id
            forgetLocked()
        }
        dropped.forEach { it.cancel() }
    }

    /** Forgets everything (Settings › Reload library): the next open reads the service again. */
    fun clear() {
        val dropped = synchronized(lock) { forgetLocked() }
        dropped.forEach { it.cancel() }
    }

    private fun forgetLocked(): List<Job> {
        generation++
        entries.clear()
        items.clear()
        val out = flights.values.toList()
        flights.clear()
        return out
    }

    /** Forgets the pages of one [kind] (a playlist write: every playlist page is read again on its next open). */
    fun invalidate(kind: ItemKind) {
        synchronized(lock) { entries.keys.removeAll { it.kind == kind } }
    }

    /** Forgets one page. */
    fun invalidate(key: Key) {
        synchronized(lock) { entries.remove(key) }
    }

    /** One page has changed on the service: what is kept is shown, and read again quietly ([isStale]). */
    fun expire(key: Key) {
        synchronized(lock) { entries[key]?.let { entries[key] = Entry(it.value, Long.MIN_VALUE / 2) } }
    }

    /** The page kept for [key] (and marks it recently used), or null. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> peek(key: Key): T? = synchronized(lock) { entries[key]?.value as T? }

    /** Kept, but read more than [freshMs] ago: show it, then read it again quietly. */
    fun isStale(key: Key): Boolean = synchronized(lock) { entries[key]?.let { clock() - it.at > freshMs } ?: true }

    /** Kept, or a read of it is under way. */
    fun has(key: Key): Boolean = synchronized(lock) { key in entries || key in flights }

    /** Puts a page read elsewhere (a playlist's quiet re-read after a write). */
    fun put(key: Key, value: Any) {
        synchronized(lock) { entries[key] = Entry(value, clock()) }
    }

    /**
     * The read of [key]: the one under way if there is one, else a new one started in its own scope with [fetch]. A read
     * that succeeds is kept, unless the account changed (or [clear]) while it ran. With [refresh] a kept page is read
     * again (the stale-while-revalidate path); without it a kept page answers at once.
     */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> load(key: Key, refresh: Boolean = false, fetch: suspend () -> T): Deferred<T> {
        synchronized(lock) {
            if (!refresh) entries[key]?.let { return CompletableDeferred(it.value as T) }
            flights[key]?.let { return it as Deferred<T> }
            val gen = generation
            val d = scope.async(start = CoroutineStart.LAZY) {
                val v: Any = fetch()
                synchronized(lock) { if (generation == gen) entries[key] = Entry(v, clock()) }
                v
            }
            flights[key] = d
            d.invokeOnCompletion { synchronized(lock) { if (flights[key] === d) flights.remove(key) } }
            d.start()
            return d as Deferred<T>
        }
    }

    /** Keeps [item] as the head its page draws before the page is read. */
    fun rememberItem(item: LibraryItem) {
        if (item.kind == ItemKind.SONG) return
        synchronized(lock) { items[item.key] = item }
    }

    /** The item [rememberItem] kept for this page, or null. */
    fun item(source: DesktopSource, kind: ItemKind, id: String): LibraryItem? = synchronized(lock) { items[itemKey(source, kind, id)] }

    companion object {
        /** About 50 pages (the audit's figure): a few MB of rows at most, a long evening of Back / Forward. */
        const val DEFAULT_CAPACITY = 48
        const val ITEM_CAPACITY = 512

        /** A page read more than this long ago is shown, then read again in the background. */
        const val DEFAULT_FRESH_MS = 2 * 60_000L
    }
}
