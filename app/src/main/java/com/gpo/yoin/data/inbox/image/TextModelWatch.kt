package com.gpo.yoin.data.inbox.image

import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Waits for the text recognizers Play services is still fetching. On a fresh install each is an optional module
 * fetched on first use, one after another (a minute or two in all). The watch asks for all of them at once
 * ([InboxTextReader.fetch]), then looks again ([InboxTextReader.ready]) after [delays], longer each time it finds
 * nothing new and short again once it does. Each time more are here it calls [onMore] with what is here and whether
 * that's all of them; once all are, or after [maxWaitMs], it stops.
 */
internal class TextModelWatch(
    private val reader: InboxTextReader,
    private val onMore: suspend (ready: Set<OcrScript>, all: Boolean) -> Unit,
    private val delays: List<Long> = DELAYS,
    private val maxWaitMs: Long = MAX_WAIT_MS,
) {
    private var job: Job? = null

    val watching: Boolean get() = job?.isActive == true

    /** Starts watching from [ready] (what the read that came short had), unless it is already. */
    @Synchronized
    fun start(scope: CoroutineScope, ready: Set<OcrScript>) {
        if (watching) return
        job = scope.launch { watch(ready) }
    }

    /** The watch itself: returns once every recognizer is here, or after [maxWaitMs]. */
    suspend fun watch(ready: Set<OcrScript>) {
        runSuspendCatching { reader.fetch() }
        var known = ready
        var waited = 0L
        var step = 0
        while (waited < maxWaitMs) {
            val pause = delays[step.coerceAtMost(delays.lastIndex)]
            delay(pause)
            waited += pause
            step++
            val now = runSuspendCatching { reader.ready() }.getOrNull() ?: continue
            if (!known.containsAll(now)) {
                known = known + now
                val all = known.containsAll(OcrScript.entries)
                onMore(known, all)
                if (all) return
                step = 0
            } else if (now.containsAll(OcrScript.entries)) {
                // All here already (what came short was something else): let what waited be read again.
                onMore(now, true)
                return
            }
        }
    }

    companion object {
        /** 2 s, 4 s, 8 s, 15 s, then every 30 s. */
        val DELAYS: List<Long> = listOf(2_000L, 4_000L, 8_000L, 15_000L, 30_000L)

        /** Long enough for a slow connection; past it the next picture, the page opened or the next run tries again. */
        const val MAX_WAIT_MS: Long = 20L * 60 * 1000
    }
}
