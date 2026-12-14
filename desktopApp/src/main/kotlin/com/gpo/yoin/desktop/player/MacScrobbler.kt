package com.gpo.yoin.desktop.player

import com.gpo.yoin.shared.scrobble.ScrobbleEvent
import com.gpo.yoin.shared.scrobble.ScrobbleRule
import com.gpo.yoin.shared.scrobble.ScrobbleSnapshot
import com.gpo.yoin.shared.scrobble.ScrobbleTracker
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** One play the server hasn't heard yet (Android `PendingScrobble`). [timeMs] is when it was listened to (epoch ms). */
@Serializable
data class PendingScrobble(
    val profileId: String,
    val songId: String,
    val timeMs: Long,
)

/** The account plays are reported to: a Subsonic server (Android `ScrobbleTarget`, without OpenSubsonic reportPlayback). */
interface ScrobbleTarget {
    /** The account (the store's account id); a play is only ever sent to the account it was heard on. */
    val profileId: String

    /** "Now playing": `scrobble` with submission=false. Not kept when it fails. */
    suspend fun nowPlaying(songId: String)

    /** One play: `scrobble` with submission=true and its time. Throws [ScrobbleRejectedException] when refused for good. */
    suspend fun submit(play: PendingScrobble)
}

/** The server refused a play for good (a song it no longer has): retrying won't help, the play is dropped. */
class ScrobbleRejectedException(message: String?, cause: Throwable? = null) : Exception(message, cause)

/**
 * Tells the Subsonic server what this Mac plays, as Android's `ScrobbleReporter` does, so the phone's server-driven
 * Home (Jump back in, recently played, play counts) shows Mac listening too. The rule is :shared's
 * [ScrobbleTracker] (the Last.fm one Subsonic servers follow: a song over 30 s counts once listened to for half its
 * length or 4 minutes): "now playing" as a song starts, the play itself once it counts.
 *
 * Plays go into a queue kept in the store ([savePending]) and are sent from there, oldest first, so a play heard
 * offline or while the server was down is sent later, dated when it was heard. The queue is sent again on every new
 * play and on [flush] (the app calls it when an account connects). Call [onState] on every player change.
 */
class MacScrobbler(
    private val scope: CoroutineScope,
    private val loadPending: () -> List<PendingScrobble>,
    private val savePending: (List<PendingScrobble>) -> Unit,
    private val target: () -> ScrobbleTarget?,
    monotonicMs: () -> Long,
    wallMs: () -> Long,
    rule: ScrobbleRule = ScrobbleRule(),
    private val log: (String) -> Unit = {},
) {
    private sealed interface Work {
        data class Report(val event: ScrobbleEvent) : Work
        data object Flush : Work
    }

    private val tracker = ScrobbleTracker(rule, monotonicMs, wallMs)
    private val work = Channel<Work>(Channel.UNLIMITED)
    private var lastSnapshot: ScrobbleSnapshot? = null
    private var dueJob: Job? = null
    private val lock = Any()

    init {
        scope.launch {
            for (item in work) {
                try {
                    when (item) {
                        is Work.Report -> handle(item.event)
                        Work.Flush -> flushQueue()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Reporting must never take playback down with it.
                    log("scrobble work failed: ${e::class.simpleName}")
                }
            }
        }
    }

    /** The player now; null when nothing a Subsonic server should hear about plays. */
    fun onState(snapshot: ScrobbleSnapshot?) {
        synchronized(lock) {
            if (snapshot == lastSnapshot) return
            lastSnapshot = snapshot
            evaluate()
        }
    }

    /** Sends the queued plays the active account can take. */
    fun flush() {
        work.trySend(Work.Flush)
    }

    private fun evaluate() {
        tracker.update(lastSnapshot).forEach { work.trySend(Work.Report(it)) }
        dueJob?.cancel()
        val wait = tracker.msUntilSubmit() ?: return
        // Count the play on time even when nothing else changes while the song plays.
        dueJob = scope.launch {
            delay(wait)
            synchronized(lock) {
                dueJob = null
                evaluate()
            }
        }
    }

    private suspend fun handle(event: ScrobbleEvent) {
        when (event) {
            is ScrobbleEvent.Submit -> {
                savePending(add(loadPending(), PendingScrobble(event.profileId, event.songId, event.startedAtMs)))
                flushQueue()
            }
            is ScrobbleEvent.Started -> {
                val account = target()?.takeIf { it.profileId == event.profileId } ?: return
                // Now playing is live or nothing: a failure (offline) is dropped, never queued.
                try {
                    account.nowPlaying(event.songId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("now playing not sent: ${e::class.simpleName}")
                }
            }
            is ScrobbleEvent.StateChanged -> Unit // OpenSubsonic reportPlayback: not on the Mac
        }
    }

    private suspend fun flushQueue() {
        val account = target() ?: return
        while (true) {
            val play = loadPending().firstOrNull { it.profileId == account.profileId } ?: return
            try {
                account.submit(play)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ScrobbleRejectedException) {
                log("play dropped: ${e.message}")
            } catch (e: Exception) {
                log("plays kept for later: ${e::class.simpleName}")
                return
            }
            savePending(loadPending().filterNot { it == play })
        }
    }

    companion object {
        /** Months of offline listening; past this the oldest plays go first (Android `PendingScrobbles.MAX_PENDING`). */
        const val MAX_PENDING = 2_000

        fun add(queue: List<PendingScrobble>, play: PendingScrobble): List<PendingScrobble> =
            if (play in queue) queue else (queue + play).takeLast(MAX_PENDING)
    }
}
