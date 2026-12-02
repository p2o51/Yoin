package com.gpo.yoin.util

import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs [block] and returns its result as a [Result], catching [Exception]s while rethrowing
 * [CancellationException] and allowing JVM [Error]s to propagate.
 *
 * Replaces Kotlin stdlib [runCatching] in coroutine code, where catching [Throwable] would
 * otherwise swallow structured cancellation and fatal errors.
 */
inline fun <T> runSuspendCatching(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Exception) {
    Result.failure(error)
}
