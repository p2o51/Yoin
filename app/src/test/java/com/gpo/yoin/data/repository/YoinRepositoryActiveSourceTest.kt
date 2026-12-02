package com.gpo.yoin.data.repository

import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.testutil.testYoinRepository
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class YoinRepositoryActiveSourceTest {

    // What ProfileManager builds asynchronously at launch: null until then.
    private val activeSource = MutableStateFlow<MusicSource?>(null)

    // ProfileManager.activeSourceSettled: false while that build is in flight.
    private val settled = MutableStateFlow(false)
    private val repositoryScope = CoroutineScope(SupervisorJob())

    private val repository = testYoinRepository(
        repositoryScope = repositoryScope,
        activeSource = activeSource,
        activeProfileId = MutableStateFlow("profile-a"),
        activeSourceSettled = settled,
    )

    @After
    fun tearDown() {
        repositoryScope.cancel()
    }

    @Test
    fun should_returnNull_when_noSourceArrivesBeforeTimeout() = runTest {
        val waiting = async { repository.awaitActiveSource(timeoutMs = 4_000L) }

        advanceTimeBy(3_999L)
        assertFalse(waiting.isCompleted)

        advanceTimeBy(2L)
        assertTrue(waiting.isCompleted)
        assertNull(waiting.await())
    }

    @Test
    fun should_returnSource_when_itArrivesBeforeTimeout() = runTest {
        val source = mockk<MusicSource>()
        val waiting = async { repository.awaitActiveSource(timeoutMs = 4_000L) }

        advanceTimeBy(1_000L)
        assertFalse(waiting.isCompleted)

        activeSource.value = source
        runCurrent()

        assertTrue(waiting.isCompleted)
        assertSame(source, waiting.await())
    }

    @Test
    fun should_returnNull_when_profileManagerSettlesWithoutSource() = runTest {
        // Unreadable credentials: the build finishes without a source, and the
        // wait ends there rather than at the timeout.
        val waiting = async { repository.awaitActiveSource(timeoutMs = 4_000L) }

        advanceTimeBy(1_000L)
        assertFalse(waiting.isCompleted)

        settled.value = true
        runCurrent()

        assertTrue(waiting.isCompleted)
        assertNull(waiting.await())
    }

    @Test
    fun should_returnAtOnce_when_sourceIsAlreadyActive() = runTest {
        val source = mockk<MusicSource>()
        activeSource.value = source

        assertSame(source, repository.awaitActiveSource(timeoutMs = 4_000L))
    }
}
