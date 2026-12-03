package com.gpo.yoin.util

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CoroutinesTest {

    @Test
    fun should_returnSuccess_when_blockCompletesNormally() {
        val result = runSuspendCatching { 42 }

        assertTrue(result.isSuccess)
        assertEquals(42, result.getOrNull())
    }

    @Test
    fun should_returnSuccessWithNull_when_suspendBlockReturnsNull() = runTest {
        val result = runSuspendCatching {
            delay(10)
            null as String?
        }

        assertTrue(result.isSuccess)
        assertNull(result.getOrNull())
    }

    @Test
    fun should_returnFailure_when_blockThrowsStandardException() {
        val boom = IOException("network unavailable")

        val result = runSuspendCatching<String> { throw boom }

        assertTrue(result.isFailure)
        assertSame(boom, result.exceptionOrNull())
    }

    @Test
    fun should_returnFailure_when_suspendBlockThrowsRuntimeException() = runTest {
        val boom = IllegalStateException("bad state")

        val result = runSuspendCatching<Int> {
            delay(10)
            throw boom
        }

        assertTrue(result.isFailure)
        assertSame(boom, result.exceptionOrNull())
    }

    @Test
    fun should_rethrowCancellationException_when_blockThrowsCancellation() {
        val cancelled = CancellationException("cancelled")

        try {
            runSuspendCatching { throw cancelled }
            fail("Expected CancellationException to be rethrown")
        } catch (caught: CancellationException) {
            assertSame(cancelled, caught)
        }
    }

    @Test
    fun should_propagateCoroutineCancellation_when_parentJobIsCancelled() = runTest {
        val started = CompletableDeferred<Unit>()
        var swallowed = false

        val job = launch {
            runSuspendCatching {
                started.complete(Unit)
                awaitCancellation()
            }
            swallowed = true
        }

        started.await()
        job.cancel()
        job.join()

        assertTrue(job.isCancelled)
        assertFalse(swallowed)
    }

    @Test
    fun should_rethrowTimeoutCancellation_when_insideWithTimeoutOrNull() = runTest {
        val timedOut = withTimeoutOrNull(50) {
            runSuspendCatching {
                delay(1_000)
                "value"
            }
        }

        assertNull(timedOut)
    }

    @Test
    fun should_notCatchError_when_blockThrowsJvmError() {
        val fatal = AssertionError("invariant broken")

        try {
            runSuspendCatching { throw fatal }
            fail("Expected AssertionError not to be caught")
        } catch (caught: AssertionError) {
            assertSame(fatal, caught)
        }
    }
}
