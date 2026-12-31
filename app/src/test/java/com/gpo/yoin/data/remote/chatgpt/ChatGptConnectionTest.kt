package com.gpo.yoin.data.remote.chatgpt

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The account in Yoin: its six states, what leads from one to another, and what a request does to them. */
class ChatGptConnectionTest {
    private val fake = FakeOpenAi()
    private val app = Fixture(fake)
    private val process = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = MutableStateFlow(ChatGptPrefs())
    private val fronted = AtomicInteger()
    private val chosen = AtomicInteger()

    @Volatile private var alive = false

    @Volatile private var clock = 0L

    @After
    fun close() {
        process.cancel()
        fake.close()
    }

    private fun connection(scope: CoroutineScope = process, abandonAfterMs: Long = 200) = ChatGptConnection(
        scope = scope,
        directory = app.directory,
        box = XorBox(),
        prefs = { prefs.value },
        updatePrefs = { prefs.update(it) },
        keepAlive = object : KeepAlive {
            override fun start() {
                alive = true
            }

            override fun stop() {
                alive = false
            }
        },
        bringToFront = { fronted.incrementAndGet() },
        page = { BrowserPage("t", "x", "b") },
        onFirstSignIn = { chosen.incrementAndGet() },
        config = app.config,
        now = { System.currentTimeMillis() + clock },
        abandonAfterMs = abandonAfterMs,
        log = { app.log += it },
    )

    private suspend fun ChatGptConnection.rest(): ChatGptActivity =
        withTimeout(10_000) { activity.first { it.phase == ChatGptActivity.Phase.Idle && !it.listing } }

    private suspend fun ChatGptConnection.signInAnd(
        kind: ChatGptSignIn = ChatGptSignIn.Account,
        browser: suspend (String) -> Unit = fake.browser(),
    ): ChatGptProblem? {
        signIn(kind, browser)
        return withTimeout(10_000) { activity.first { it.phase == ChatGptActivity.Phase.Idle } }.problem
    }

    private suspend fun ChatGptConnection.ask(search: Boolean = false, hard: Boolean = false) =
        answer("q", webSearch = search, thinkHard = hard, timeoutSeconds = null)

    private suspend fun ChatGptConnection.problemOfAsking(search: Boolean = false): ChatGptProblem =
        (runCatching { ask(search) }.exceptionOrNull() as ChatGptException).problem

    private fun answering(response: (body: String) -> MockResponse) {
        fake.api = { request ->
            if (request.path == "/v1/models") FakeOpenAi.json(MODELS) else response(fake.bodies.last())
        }
    }

    private fun failing(code: String, status: Int, param: String? = null) = answering {
        FakeOpenAi.json("""{"error":{"code":"$code"${param?.let { ""","param":"$it"""" }.orEmpty()}}}""", status)
    }

    private fun questions() = fake.requests.count { it.first == "/v1/responses" }

    @Test
    fun `an answer loses its italic marks and keeps everything else`() {
        assertEquals("On First Love (1999), **her** debut.", "On *First Love* (1999), **her** debut.".withoutItalics())
        assertEquals("收录于《First Love》。", "收录于《*First Love*》。".withoutItalics())
        listOf("**bold**", "***both***", "2 * 3 * 4", "* one\n* two", "M*A*S*H").forEach {
            assertEquals(it, it.withoutItalics())
        }
    }

    @Test
    fun `signed out, signed in, asked, signed out again`() = runBlocking {
        answering { FakeOpenAi.sse(FakeOpenAi.delta("爵"), FakeOpenAi.delta("士"), FakeOpenAi.COMPLETED) }
        val connection = connection()
        assertFalse(prefs.value.usable)

        assertNull(connection.signInAnd())
        assertEquals(ChatGptState.SignedIn, prefs.value.state)
        assertEquals(FakeOpenAi.EMAIL, prefs.value.email)
        assertFalse(prefs.value.welcomed)
        assertEquals(1, fronted.get())
        assertEquals(1, chosen.get())
        assertFalse(alive)

        assertEquals("爵士", connection.ask())
        withTimeout(10_000) { prefs.first { it.models.isNotEmpty() } }
        // Not the first listed: the documented one, until the person picks.
        assertEquals("gpt-6.2-sol", prefs.value.modelInUse!!.slug)
        connection.selectModel("z")
        connection.ask()
        assertTrue(""""model":"z"""" in fake.bodies.last())

        connection.dismissWelcome()
        connection.rest()
        connection.signOut()
        connection.rest()
        // Nothing of the account is left but that the message was read.
        assertEquals(ChatGptPrefs(welcomed = true), prefs.value)
        assertEquals(ChatGptProblem.NotSignedIn, connection.problemOfAsking())
        assertFalse(app.log.any { it.contains("SECRET") || it.contains("@") })
    }

    @Test
    fun `without the plan's permission it stays signed in, and allowing it later is enough`() = runBlocking {
        answering { FakeOpenAi.sse(FakeOpenAi.delta("a"), FakeOpenAi.COMPLETED) }
        fake.scope = "openid profile email offline_access"
        val connection = connection()
        assertNull(connection.signInAnd())
        assertEquals(ChatGptState.NoPlanPermission, prefs.value.state)
        assertEquals(FakeOpenAi.EMAIL, prefs.value.email)
        assertEquals(0, chosen.get())

        fake.scope = SiwcConfig.SCOPES
        var url = ""
        val browser = fake.browser()
        assertNull(connection.signInAnd(ChatGptSignIn.PlanPermission) { url = it; browser(it) })
        assertTrue("prompt=consent" in url)
        assertEquals(ChatGptState.SignedIn, prefs.value.state)
        // Choosing the service was the person's, when it had no plan yet; nothing is switched behind them.
        assertEquals(0, chosen.get())
    }

    @Test
    fun `a sign-in the moment the last one is over is not lost`() = runBlocking {
        val connection = connection()
        repeat(40) {
            var opened = 0
            val browser = fake.browser()
            assertNull(connection.signInAnd(ChatGptSignIn.PlanPermission) { url -> opened++; browser(url) })
            assertEquals(1, opened)
        }
    }

    @Test
    fun `a reached limit keeps the background quiet, not the person, and an answer ends it`() = runBlocking {
        val connection = connection()
        connection.signInAnd()
        connection.rest()
        failing("subscription_sharing_usage_limit_exceeded", 429)
        assertEquals(ChatGptProblem.UsageLimit, connection.problemOfAsking())
        assertEquals(ChatGptState.LimitReached, prefs.value.state)
        assertTrue(prefs.value.usable)
        val now = System.currentTimeMillis()
        assertTrue(prefs.value.pausedAt(now))
        assertFalse(prefs.value.pausedAt(now + ChatGptConnection.LIMIT_PAUSE_MS + 60_000))

        answering { FakeOpenAi.sse(FakeOpenAi.delta("a"), FakeOpenAi.COMPLETED) }
        connection.ask()
        assertEquals(ChatGptState.SignedIn, prefs.value.state)
        assertFalse(prefs.value.pausedAt(now))
    }

    @Test
    fun `an outage pauses the background for minutes and changes nothing else`() = runBlocking {
        val connection = connection()
        connection.signInAnd()
        connection.rest()
        failing("server_error", 503)
        assertEquals(ChatGptProblem.Unavailable, connection.problemOfAsking())
        assertEquals(ChatGptState.SignedIn, prefs.value.state)
        assertTrue(prefs.value.pausedAt(System.currentTimeMillis()))
        assertFalse(prefs.value.pausedAt(System.currentTimeMillis() + ChatGptConnection.OUTAGE_PAUSE_MS + 60_000))
    }

    @Test
    fun `an account that may not share its plan is told once and asked no more`() = runBlocking {
        val connection = connection()
        connection.signInAnd()
        connection.rest()
        failing("subscription_sharing_user_not_eligible", 403)
        assertEquals(ChatGptProblem.NotEligible, connection.problemOfAsking())
        assertEquals(ChatGptState.NotEligible, prefs.value.state)
        assertFalse(prefs.value.usable)
    }

    @Test
    fun `a login that ended asks for a new one and the new one brings it back`() = runBlocking {
        val connection = connection()
        connection.signInAnd()
        connection.rest()
        clock = 2 * 3_600_000L
        fake.refreshFailure = FakeOpenAi.json("""{"error":"invalid_grant"}""", 400)
        assertEquals(ChatGptProblem.LoginEnded, connection.problemOfAsking())
        assertEquals(ChatGptState.LoginEnded, prefs.value.state)
        // Who it was stays on screen.
        assertEquals(FakeOpenAi.EMAIL, prefs.value.email)

        fake.refreshFailure = null
        clock = 0
        assertNull(connection.signInAnd())
        assertEquals(ChatGptState.SignedIn, prefs.value.state)
    }

    @Test
    fun `the saved login and the settings are set right by each other`() = runBlocking {
        connection().run {
            signInAnd()
            rest()
        }
        // The process ended before the settings were written.
        prefs.value = ChatGptPrefs()
        connection().open()
        withTimeout(10_000) { prefs.first { it.state == ChatGptState.SignedIn && it.email == FakeOpenAi.EMAIL } }

        // Another device's file, or a Keystore key that is gone.
        app.file.writeBytes(byteArrayOf(1, 2, 3))
        connection().open()
        withTimeout(10_000) { prefs.first { it.state == ChatGptState.LoginEnded } }
        Unit
    }

    @Test
    fun `a model without web search is remembered and the question is not sent again`() = runBlocking {
        val connection = connection()
        connection.signInAnd()
        connection.rest()
        failing("subscription_sharing_unsupported_capability", 400, "tools[0].type")
        val before = questions()
        assertEquals(ChatGptProblem.NoSearch, connection.problemOfAsking(search = true))
        assertEquals(before + 1, questions())
        assertEquals(setOf("gpt-6.2-sol"), prefs.value.noSearch)
    }

    @Test
    fun `a model that can't think harder answers without`() = runBlocking {
        val connection = connection()
        connection.signInAnd()
        connection.rest()
        answering { body ->
            if ("reasoning" in body) {
                val code = "subscription_sharing_unsupported_capability"
                FakeOpenAi.json("""{"error":{"code":"$code","param":"reasoning.effort"}}""", 400)
            } else {
                FakeOpenAi.sse(FakeOpenAi.delta("a"), FakeOpenAi.COMPLETED)
            }
        }
        assertEquals("a", connection.ask(hard = true))
    }

    @Test
    fun `signing out stops the question on its way`() = runBlocking {
        val connection = connection()
        connection.signInAnd()
        connection.rest()
        val asked = CountDownLatch(1)
        answering {
            asked.countDown()
            FakeOpenAi.sse(FakeOpenAi.delta("late"), FakeOpenAi.COMPLETED).setBodyDelay(5, TimeUnit.SECONDS)
        }
        val answer = async(Dispatchers.IO) { runCatching { connection.ask() } }
        assertTrue(asked.await(10, TimeUnit.SECONDS))
        connection.signOut()
        val failure = withTimeout(4_000) { answer.await() }.exceptionOrNull() as ChatGptException
        assertEquals(ChatGptProblem.NotSignedIn, failure.problem)
        connection.rest()
        // The question's end came after the sign-out and must not bring the account back.
        assertEquals(ChatGptState.SignedOut, prefs.value.state)
    }

    @Test
    fun `another account takes the place of the old one with models of its own`() = runBlocking {
        answering { FakeOpenAi.sse(FakeOpenAi.delta("a"), FakeOpenAi.COMPLETED) }
        val connection = connection()
        connection.signInAnd()
        withTimeout(10_000) { prefs.first { it.models.isNotEmpty() } }
        connection.selectModel("z")
        connection.dismissWelcome()
        fake.subject = "SUBJECT_SECRET_2"
        // The same registration belongs to the first account.
        assertEquals(ChatGptProblem.OtherAccount, connection.signInAnd())
        assertNull(connection.signInAnd(ChatGptSignIn.AnotherAccount))
        connection.rest()
        assertEquals("", prefs.value.model)
        assertTrue(prefs.value.welcomed)
    }

    @Test
    fun `a sign-out nobody confirms is told, and the account is gone all the same`() = runBlocking {
        val connection = connection()
        connection.signInAnd()
        connection.rest()
        fake.revokeStatuses += listOf(500, 500, 500)
        connection.signOut()
        assertEquals(ChatGptProblem.SignOutUnconfirmed, connection.rest().problem)
        assertEquals(ChatGptState.SignedOut, prefs.value.state)
    }

    @Test
    fun `a second tap changes nothing and cancelling tidies up`() = runBlocking {
        val connection = connection()
        val opened = AtomicInteger()
        val open = MutableStateFlow(false)
        connection.signIn(ChatGptSignIn.Account) {
            opened.incrementAndGet()
            open.value = true
        }
        connection.signIn(ChatGptSignIn.Account) { opened.incrementAndGet() }
        withTimeout(10_000) { open.first { it } }
        assertTrue(alive)
        assertTrue(connection.returnExpected)
        connection.cancelSignIn()
        assertEquals(ChatGptProblem.Cancelled, connection.rest().problem)
        assertEquals(1, opened.get())
        assertFalse(alive)
        FakeOpenAi.awaitPortFree(app.config.loopbackPort)
        assertEquals(ChatGptState.SignedOut, prefs.value.state)
    }

    @Test
    fun `a closed browser ends the sign-in, going back to it doesn't`() = runBlocking {
        val connection = connection(abandonAfterMs = 60_000)
        connection.signIn(ChatGptSignIn.Account) {}
        connection.onVisible()
        assertTrue(connection.activity.value.leaving)
        connection.onHidden()
        assertFalse(connection.activity.value.leaving)
        assertEquals(ChatGptActivity.Phase.WaitingBrowser, connection.activity.value.phase)
        connection.cancelSignIn()
        connection.rest()

        val hasty = connection(abandonAfterMs = 1)
        hasty.signIn(ChatGptSignIn.Account) {}
        hasty.onVisible()
        assertEquals(ChatGptProblem.Cancelled, hasty.rest().problem)
    }

    @Test
    fun `a sign-in cancelled before it got a thread ends all the same`() = runBlocking {
        val gate = CountDownLatch(1)
        val busy = Executors.newSingleThreadExecutor()
        val scope = CoroutineScope(SupervisorJob() + busy.asCoroutineDispatcher())
        busy.execute { gate.await(10, TimeUnit.SECONDS) }
        val connection = connection(scope)

        var opened = false
        connection.signIn(ChatGptSignIn.Account) { opened = true }
        connection.cancelSignIn()
        gate.countDown()

        assertEquals(ChatGptProblem.Cancelled, connection.rest().problem)
        assertFalse(opened)
        assertFalse(alive)
        scope.cancel()
        busy.shutdown()
    }

    @Test
    fun `a sign-in the system killed is told the next time`() = runBlocking {
        val first = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val marker = File(app.directory, "sign_in_unfinished")
        val open = MutableStateFlow(false)
        val killed = connection(first)
        killed.signIn(ChatGptSignIn.Account) { open.value = true }
        withTimeout(10_000) { open.first { it } }
        assertTrue(marker.exists())
        first.cancel()
        withTimeout(10_000) { first.coroutineContext.job.children.toList().forEach { job: Job -> job.join() } }
        // A kill runs no finally blocks: put back what ending the scope tidied away.
        marker.createNewFile()

        val again = connection()
        again.open()
        withTimeout(10_000) { again.activity.first { it.problem == ChatGptProblem.Interrupted } }
        assertFalse(marker.exists())
    }

    @Test
    fun `every code of the docs has words of its own`() {
        val expected = mapOf(
            SiwcException("subscription_sharing_usage_unavailable", 503) to ChatGptProblem.Unavailable,
            SiwcException("no_error_code", 403) to ChatGptProblem.Restricted,
            SiwcException("no_error_code", 429) to ChatGptProblem.Unavailable,
            SiwcException("no_error_code", 401) to ChatGptProblem.LoginEnded,
            SiwcException("network_io") to ChatGptProblem.Offline,
            SiwcException("stream_interrupted") to ChatGptProblem.CutOff,
            SiwcException("incomplete_content_filter") to ChatGptProblem.CutOff,
            SiwcException("access_denied") to ChatGptProblem.Declined,
            SiwcException("browser_missing") to ChatGptProblem.NoBrowser,
            SiwcException("sign_in_timeout") to ChatGptProblem.TimedOut,
            SiwcException("id_token_signature") to ChatGptProblem.NotVerified,
            SiwcException("something_new") to ChatGptProblem.Unknown,
        )
        expected.forEach { (failure, problem) -> assertEquals(failure.code, problem, ChatGptProblem.of(failure)) }
    }

    private companion object {
        const val MODELS = """{"models":[{"slug":"z","display_name":"Z","visibility":"list"},""" +
            """{"slug":"gpt-6.2-sol","display_name":"GPT-6.2 Sol","visibility":"list"}]}"""
    }
}

/** The other platforms take this package over: nothing of Android in it. */
class ChatGptPackageTest {
    @Test
    fun `the package is free of Android`() {
        val directory = File("src/main/java/com/gpo/yoin/data/remote/chatgpt")
        val files = directory.listFiles { file -> file.extension == "kt" }.orEmpty()
        assertTrue(files.size >= 8)
        val imports = files.flatMap { it.readLines() }.filter { it.startsWith("import ") }
        assertEquals(emptyList<String>(), imports.filter { it.startsWith("import android") || "com.gpo.yoin" in it })
    }
}
