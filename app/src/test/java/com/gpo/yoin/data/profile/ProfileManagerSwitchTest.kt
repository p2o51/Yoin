package com.gpo.yoin.data.profile

import com.gpo.yoin.data.local.Profile
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A switch's stages say what it is doing — Connecting while the target's
 * server is asked (the ping); the warm-up runs after the switch is done,
 * never in front of it (a switch stood ~8 s on Spotify's) — and the target's
 * source is built off the caller's thread (a switch begun from a tap runs on
 * the main thread; its credentials are a file and a Keystore decrypt).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProfileManagerSwitchTest {

    private val server = MockWebServer()
    private val pingAsked = CountDownLatch(1)
    private val answerPing = CountDownLatch(1)
    private val warmUpAsked = CountDownLatch(1)
    private val answerWarmUp = CountDownLatch(1)
    private val caller = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, CALLER) }

    @After
    fun tearDown() {
        answerPing.countDown()
        answerWarmUp.countDown()
        server.shutdown()
        caller.shutdownNow()
    }

    @Test
    fun should_connectWhileTheServerIsAskedAndPrimeAfterTheSwitch_when_switching() = runTest {
        server.dispatcher = heldServer()
        server.start()
        val scope = TestScope(StandardTestDispatcher(testScheduler))
        val store = InMemoryProfileCredentialsStore()
        val manager = manager(scope, store)
        scope.advanceUntilIdle()

        val switch = async(caller.asCoroutineDispatcher()) { manager.switchTo(TARGET) }

        // The ping is out and unanswered: still connecting, not warming caches.
        assertTrue(pingAsked.await(WAIT_S, TimeUnit.SECONDS))
        assertEquals(
            ProfileManager.SwitchState.Switching(TARGET, ProfileManager.SwitchState.Stage.Connecting),
            manager.switchingState.value
        )

        // The server answered: the switch is done, the warm-up still unanswered behind it.
        answerPing.countDown()
        switch.await()
        assertEquals(ProfileManager.SwitchState.Idle, manager.switchingState.value)
        assertEquals(TARGET, manager.activeProfileId.value)
        assertTrue(warmUpAsked.await(WAIT_S, TimeUnit.SECONDS))

        answerWarmUp.countDown()
        scope.cancelChildren()
    }

    @Test
    fun should_readTheTargetsCredentialsOffTheCallersThread_when_switching() = runTest {
        server.dispatcher = heldServer()
        server.start()
        answerPing.countDown()
        answerWarmUp.countDown()
        val scope = TestScope(StandardTestDispatcher(testScheduler))
        val store = ThreadRecordingStore()
        val manager = manager(scope, store)
        scope.advanceUntilIdle()

        async(caller.asCoroutineDispatcher()) { manager.switchTo(TARGET) }.await()

        assertEquals(TARGET, manager.activeProfileId.value)
        val readOn = store.readThreads(TARGET)
        assertTrue("the target's credentials were read", readOn.isNotEmpty())
        // (A thread's name carries the coroutine running on it in tests: "caller @coroutine#n".)
        assertFalse("read on the caller's thread: $readOn", readOn.any { it.startsWith(CALLER) })
        scope.cancelChildren()
    }

    /** YOI-234: an account that turns the sign-in down leaves what plays alone (an expired Spotify paused Apple Music). */
    @Test
    fun should_leavePlaybackAndSourceAlone_when_theNewAccountIsRefused() = runTest {
        server.dispatcher = answering(MockResponse().setBody(PING_REFUSED))
        server.start()
        val scope = TestScope(StandardTestDispatcher(testScheduler))
        val steps = mutableListOf<String>()
        val manager = manager(scope, InMemoryProfileCredentialsStore(), steps)
        scope.advanceUntilIdle()
        val inUse = manager.activeSource.value

        manager.switchInRealTime()

        assertTrue("the switch says it failed", manager.switchingState.value is ProfileManager.SwitchState.Error)
        assertEquals(emptyList<String>(), steps)
        assertSame(inUse, manager.activeSource.value)
        assertEquals(IN_USE, manager.activeProfileId.value)
        scope.cancelChildren()
    }

    @Test
    fun should_leavePlaybackAndSourceAlone_when_theNewAccountNeverAnswers() = runTest {
        server.dispatcher = heldServer()
        server.start()
        val scope = TestScope(StandardTestDispatcher(testScheduler))
        val steps = mutableListOf<String>()
        val manager = manager(scope, InMemoryProfileCredentialsStore(), steps)
        scope.advanceUntilIdle()
        val inUse = manager.activeSource.value

        // The ping is held; the test's clock runs on to the timeout.
        manager.switchTo(TARGET)

        assertTrue("the switch says it failed", manager.switchingState.value is ProfileManager.SwitchState.Error)
        assertEquals(emptyList<String>(), steps)
        assertSame(inUse, manager.activeSource.value)
        assertEquals(IN_USE, manager.activeProfileId.value)
        scope.cancelChildren()
    }

    @Test
    fun should_leavePlaybackAndSourceAlone_when_theSwitchIsCancelledWhileConnecting() = runTest {
        server.dispatcher = heldServer()
        server.start()
        val scope = TestScope(StandardTestDispatcher(testScheduler))
        val steps = mutableListOf<String>()
        val manager = manager(scope, InMemoryProfileCredentialsStore(), steps)
        scope.advanceUntilIdle()
        val inUse = manager.activeSource.value

        val switch = async(caller.asCoroutineDispatcher()) { manager.switchTo(TARGET) }
        assertTrue(pingAsked.await(WAIT_S, TimeUnit.SECONDS))
        switch.cancelAndJoin()

        assertEquals(ProfileManager.SwitchState.Idle, manager.switchingState.value)
        assertEquals(emptyList<String>(), steps)
        assertSame(inUse, manager.activeSource.value)
        assertEquals(IN_USE, manager.activeProfileId.value)
        scope.cancelChildren()
    }

    @Test
    fun should_leavePlaybackAlone_when_theNewAccountsCredentialsCantBeRead() = runTest {
        server.start()
        val scope = TestScope(StandardTestDispatcher(testScheduler))
        val store = InMemoryProfileCredentialsStore()
        val steps = mutableListOf<String>()
        val manager = manager(scope, store, steps)
        scope.advanceUntilIdle()
        val inUse = manager.activeSource.value
        store.delete(TARGET)

        manager.switchTo(TARGET)

        assertTrue(manager.switchingState.value is ProfileManager.SwitchState.Error)
        assertEquals(emptyList<String>(), steps)
        assertSame(inUse, manager.activeSource.value)
        scope.cancelChildren()
    }

    @Test
    fun should_endPlaybackOnlyOnceTheNewAccountHasAnswered_when_theSwitchGoesThrough() = runTest {
        server.dispatcher = answering(MockResponse().setBody(PING_OK))
        server.start()
        val scope = TestScope(StandardTestDispatcher(testScheduler))
        val steps = mutableListOf<String>()
        val manager = manager(scope, InMemoryProfileCredentialsStore(), steps)
        scope.advanceUntilIdle()

        manager.switchInRealTime()

        // The outgoing account is still the one in use while its playback ends.
        assertEquals(listOf("prepare: pings=1 active=$IN_USE stage=Preparing", "commit: active=$TARGET"), steps)
        assertEquals(ProfileManager.SwitchState.Idle, manager.switchingState.value)
        scope.cancelChildren()
    }

    /** Playback that can't be ended (a speaker that won't confirm it stopped) keeps the account it plays from. */
    @Test
    fun should_stayOnTheAccountInUse_when_itsPlaybackCantBeEnded() = runTest {
        server.dispatcher = answering(MockResponse().setBody(PING_OK))
        server.start()
        val scope = TestScope(StandardTestDispatcher(testScheduler))
        val steps = mutableListOf<String>()
        val manager = manager(
            scope,
            InMemoryProfileCredentialsStore(),
            steps,
            onPrepare = { withTimeout(50) { awaitCancellation() } },
        )
        scope.advanceUntilIdle()
        val inUse = manager.activeSource.value

        manager.switchInRealTime()

        assertEquals("asked to end, never committed", 1, steps.size)
        assertTrue("told as a failure", manager.switchingState.value is ProfileManager.SwitchState.Error)
        assertSame(inUse, manager.activeSource.value)
        assertEquals(IN_USE, manager.activeProfileId.value)
        scope.cancelChildren()
    }

    /** Its playback is over by then: leaving the screen the switch began on must not strand it between two accounts. */
    @Test
    fun should_finishTheSwitch_when_cancelledOncePlaybackIsBeingEnded() = runTest {
        server.dispatcher = answering(MockResponse().setBody(PING_OK))
        server.start()
        val scope = TestScope(StandardTestDispatcher(testScheduler))
        val ending = CompletableDeferred<Unit>()
        val ended = CompletableDeferred<Unit>()
        val manager = manager(
            scope,
            InMemoryProfileCredentialsStore(),
            onPrepare = {
                ending.complete(Unit)
                ended.await()
            },
        )
        scope.advanceUntilIdle()

        val switch = launch(caller.asCoroutineDispatcher()) { manager.switchTo(TARGET) }
        ending.await()
        switch.cancel()
        ended.complete(Unit)
        switch.join()

        assertEquals(TARGET, manager.activeProfileId.value)
        assertEquals(TARGET, manager.activeSource.value?.profileId)
        assertEquals(ProfileManager.SwitchState.Idle, manager.switchingState.value)
        scope.cancelChildren()
    }

    /** The ping is a real request: on the test's own clock its timeout would be over before the answer. */
    private suspend fun ProfileManager.switchInRealTime() =
        withContext(caller.asCoroutineDispatcher()) { switchTo(TARGET) }

    private fun manager(
        scope: CoroutineScope,
        store: ProfileCredentialsStore,
        steps: MutableList<String> = mutableListOf(),
        onPrepare: suspend () -> Unit = {},
    ): ProfileManager {
        val dao = InMemoryProfileDao()
        val url = server.url("/").toString().trimEnd('/')
        listOf(IN_USE, TARGET).forEachIndexed { index, id ->
            store.write(id, ProfileCredentials.Subsonic(serverUrl = url, username = id, password = "pw"))
            dao.rows[id] = Profile(
                id = id,
                provider = "subsonic",
                displayName = id,
                credentialsJson = ProfileManager.STORE_MARKER_V1,
                createdAt = index.toLong()
            )
        }
        lateinit var manager: ProfileManager
        manager = ProfileManager(
            profileDao = dao,
            activeIdStore = InMemoryActiveIdStore(IN_USE),
            credentialsStore = store,
            legacyCodec = PlaintextProfileCredentialsCodec(),
            scope = scope,
            onSwitchPrepare = {
                val stage = (manager.switchingState.value as? ProfileManager.SwitchState.Switching)?.stage
                steps += "prepare: pings=${server.requestCount} active=${manager.activeProfileId.value} stage=$stage"
                onPrepare()
            },
            onSwitchCommit = { steps += "commit: active=${manager.activeProfileId.value}" },
        )
        return manager
    }

    private fun answering(ping: MockResponse) = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse =
            if (request.requestUrl?.encodedPath.orEmpty().endsWith("/ping.view")) ping else MockResponse().setResponseCode(404)
    }

    /** The ping waits for [answerPing]; the warm-up's first read for [answerWarmUp]. */
    private fun heldServer() = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.requestUrl?.encodedPath.orEmpty()
            return if (path.endsWith("/ping.view")) {
                pingAsked.countDown()
                answerPing.await(WAIT_S, TimeUnit.SECONDS)
                MockResponse().setBody(PING_OK)
            } else {
                warmUpAsked.countDown()
                answerWarmUp.await(WAIT_S, TimeUnit.SECONDS)
                MockResponse().setResponseCode(404)
            }
        }
    }

    private fun CoroutineScope.cancelChildren() {
        coroutineContext[Job]?.children?.forEach { it.cancel() }
    }

    // ── fakes ──────────────────────────────────────────────────────────

    /** Remembers the threads each profile's credentials were read on. */
    private class ThreadRecordingStore : ProfileCredentialsStore {
        private val inner = InMemoryProfileCredentialsStore()
        private val reads = mutableMapOf<String, MutableList<String>>()

        fun readThreads(profileId: String): List<String> = synchronized(reads) { reads[profileId].orEmpty().toList() }

        override fun write(profileId: String, credentials: ProfileCredentials) = inner.write(profileId, credentials)

        override fun read(profileId: String): ProfileCredentials? {
            synchronized(reads) { reads.getOrPut(profileId) { mutableListOf() } += Thread.currentThread().name }
            return inner.read(profileId)
        }

        override fun delete(profileId: String) = inner.delete(profileId)

        override fun storedProfileIds(): Set<String> = inner.storedProfileIds()
    }

    private companion object {
        const val IN_USE = "in-use"
        const val TARGET = "target"
        const val CALLER = "caller"
        const val WAIT_S = 10L
        const val PING_REFUSED = """{"subsonic-response":{"status":"failed","version":"1.16.1",""" +
            """"error":{"code":40,"message":"Wrong username or password"}}}"""
        const val PING_OK = """{"subsonic-response":{"status":"ok","version":"1.16.1"}}"""
    }
}
