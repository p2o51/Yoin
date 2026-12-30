package com.gpo.yoin.shared.inbox.image

import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/**
 * How the listener's accounts are asked for a picture's songs (YOI-226: up to thirty of them). An account is one server:
 * [atOnce] questions go to it at a time, in the order they came. When it answers that there were too many ([restOf]: how
 * long it wants to be left alone), it is, and is asked again. [now] is any clock in milliseconds.
 */
class AccountAsking(
    private val restOf: (Throwable) -> Long? = { null },
    private val atOnce: Int = AT_ONCE,
    private val patienceMs: Long = PATIENCE_MS,
    private val now: () -> Long = TimeSource.Monotonic.markNow().let { start -> { start.elapsedNow().inWholeMilliseconds } },
) {
    sealed interface Answer<out T> {
        class Given<T>(val value: T) : Answer<T>

        /** No answer in time, or nothing there to ask. */
        data object Silent : Answer<Nothing>

        /** This question failed; another may not. */
        data object Failed : Answer<Nothing>

        /** Not asked: it is to be left alone for [waitMs] more, longer than a question waits here ([patienceMs]). */
        class Resting(val waitMs: Long) : Answer<Nothing>
    }

    private class Account(atOnce: Int) {
        val gate = Semaphore(atOnce)
        var restsUntil = Long.MIN_VALUE
    }

    private val lock = Mutex()
    private val accounts = HashMap<Any, Account>()

    private suspend fun <T> with(id: Any, block: (Account) -> T): T = lock.withLock { block(accounts.getOrPut(id) { Account(atOnce) }) }

    /** How long the account [id] is still to be left alone; 0: it can be asked. */
    suspend fun restMs(id: Any): Long = with(id) { left(it) }

    private fun left(account: Account): Long = if (account.restsUntil == Long.MIN_VALUE) 0 else (account.restsUntil - now()).coerceAtLeast(0)

    /** Asks the account [id]; [timeoutMs] is the question's own, without the wait for its turn or a rest. */
    suspend fun <T : Any> ask(id: Any, timeoutMs: Long, question: suspend () -> T?): Answer<T> = with(id) { it.gate }.withPermit {
        var patience = patienceMs
        var answer: Answer<T>? = null
        // Those behind keep their places: a rest is waited out where the question stands.
        while (answer == null) {
            val rest = restMs(id)
            when {
                rest > patience -> answer = Answer.Resting(rest)
                rest > 0 -> {
                    patience -= rest
                    delay(rest)
                }
                else -> answer = try {
                    withTimeoutOrNull(timeoutMs) { question() }?.let { Answer.Given(it) } ?: Answer.Silent
                } catch (c: CancellationException) {
                    throw c
                } catch (e: Exception) {
                    val asked = restOf(e)?.coerceAtLeast(1)
                    if (asked != null) with(id) { it.restsUntil = maxOf(it.restsUntil, now() + asked) }
                    if (asked == null) Answer.Failed else null
                }
            }
        }
        answer
    }

    companion object {
        const val AT_ONCE = 3

        /** How long a question waits for an account to be ready again before it is left for later. */
        const val PATIENCE_MS = 30_000L
    }
}

/** Where in a picture whose lines are [read] a song called [title] stands, named in [lines] (its artist's, too). */
fun placeOf(title: String, lines: List<Int>, read: List<String>): Int {
    val name = ImageNoise.fold(title)
    return lines.firstOrNull { name in ImageNoise.fold(read.getOrElse(it) { "" }) } ?: lines.minOrNull() ?: Int.MAX_VALUE
}
