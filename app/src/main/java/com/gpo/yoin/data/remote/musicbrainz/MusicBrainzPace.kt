package com.gpo.yoin.data.remote.musicbrainz

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * MusicBrainz's one request a second, kept across the callers that share it: the "别人怎么说" page asks for its
 * reference score and for its links elsewhere at the same time, and two requests in the same second can be
 * turned away (503). Each caller waits its turn here.
 */
class MusicBrainzPace(
    private val minGapMs: Long = MIN_GAP_MS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val turn = Mutex()
    private var lastRequestAt = 0L

    suspend fun <T> take(request: suspend () -> T): T = turn.withLock {
        val wait = lastRequestAt + minGapMs - clock()
        if (wait > 0) delay(wait)
        try {
            request()
        } finally {
            lastRequestAt = clock()
        }
    }

    companion object {
        private const val MIN_GAP_MS = 1_100L

        /** The app's one pace for the page's MusicBrainz reads. */
        val Shared = MusicBrainzPace()
    }
}
