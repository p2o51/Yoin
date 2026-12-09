package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.LibraryItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext

/**
 * Hover prefetch (YOI-61 phase 2): a card or rail row the pointer rests on for [dwellMs] has its page read into the
 * [com.gpo.yoin.desktop.data.DetailCache] before the click, so the click draws the whole page at once.
 *
 * The policy, so hovering never turns into a storm of reads:
 * - **Dwell**: nothing happens until the pointer has rested [dwellMs] on the item. Passing over it does nothing.
 * - **Leaving cancels**: [exit] (or the item leaving the screen) cancels the wait, and a read still queued for a slot.
 *   A read already on the wire finishes into the cache (its cost is paid; Back and the click can use it).
 * - **Not while scrolling**: a wheel or trackpad event in the last [scrollQuietMs] ([lastScrollAt]) holds the read
 *   until scrolling has been quiet that long (rows slide under a still pointer while scrolling).
 * - **Bounded**: at most [maxConcurrent] reads at a time, and at most [budget] started per [budgetWindowMs].
 * - **Only what's missing**: [wanted] says no for a page that's kept or being read, songs, and another account's items.
 *
 * Hover events arrive on the UI thread; [prefetch] runs the read and returns when it's done (errors are its own).
 */
class HoverPrefetch(
    private val scope: CoroutineScope,
    private val wanted: (LibraryItem) -> Boolean,
    private val prefetch: suspend (LibraryItem) -> Unit,
    private val lastScrollAt: () -> Long = { 0L },
    private val clock: () -> Long = System::currentTimeMillis,
    val dwellMs: Long = DWELL_MS,
    val scrollQuietMs: Long = SCROLL_QUIET_MS,
    val maxConcurrent: Int = MAX_CONCURRENT,
    val budget: Int = BUDGET,
    val budgetWindowMs: Long = BUDGET_WINDOW_MS,
) {
    private val lock = Any()
    private val waiting = HashMap<String, Job>()
    private val slots = Semaphore(maxConcurrent)
    private val started = ArrayDeque<Long>()

    /** Reads started so far (tests, the latency probe). */
    @Volatile var startedCount = 0
        private set

    /** Items whose dwell or slot is still being waited for. */
    val pendingCount: Int get() = synchronized(lock) { waiting.size }

    /** The pointer entered [item]. */
    fun enter(item: LibraryItem) {
        if (!wanted(item)) return
        val key = item.key
        synchronized(lock) {
            waiting.remove(key)?.cancel()
            waiting[key] = scope.launch {
                try {
                    delay(dwellMs)
                    // Rows slide under a still pointer while the list scrolls: wait until scrolling has been quiet.
                    while (true) {
                        val quiet = clock() - lastScrollAt()
                        if (quiet >= scrollQuietMs) break
                        delay(scrollQuietMs - quiet)
                    }
                    slots.acquire()
                    try {
                        if (!wanted(item) || !takeBudget()) return@launch
                        // From here the read isn't cancelled by the pointer leaving: it lands in the cache.
                        withContext(NonCancellable) { runCatching { prefetch(item) } }
                    } finally {
                        slots.release()
                    }
                } finally {
                    synchronized(lock) { if (waiting[key] === coroutineContext[Job]) waiting.remove(key) }
                }
            }
        }
    }

    /** The pointer left [item] (or it left the screen). */
    fun exit(item: LibraryItem) {
        val job = synchronized(lock) { waiting.remove(item.key) } ?: return
        job.cancel()
    }

    private fun takeBudget(): Boolean = synchronized(lock) {
        val now = clock()
        while (started.isNotEmpty() && now - started.first() >= budgetWindowMs) started.removeFirst()
        if (started.size >= budget) return false
        started.addLast(now)
        startedCount++
        true
    }

    companion object {
        const val DWELL_MS = 150L
        const val SCROLL_QUIET_MS = 150L
        const val MAX_CONCURRENT = 2
        const val BUDGET = 8
        const val BUDGET_WINDOW_MS = 5_000L
    }
}

/**
 * When the last wheel or trackpad scroll reached the app (ms, [System.currentTimeMillis]): [HoverPrefetch] holds its
 * reads while the user scrolls. Main.kt installs the AWT listener.
 */
object ScrollActivity {
    @Volatile var lastAt: Long = 0L
        private set

    fun install() {
        java.awt.Toolkit.getDefaultToolkit().addAWTEventListener({ lastAt = System.currentTimeMillis() }, java.awt.AWTEvent.MOUSE_WHEEL_EVENT_MASK)
    }
}
