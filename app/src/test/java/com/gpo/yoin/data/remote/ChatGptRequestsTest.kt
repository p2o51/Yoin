package com.gpo.yoin.data.remote

import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.ai.AiProviderPrefs
import com.gpo.yoin.data.remote.ai.AiSettings
import com.gpo.yoin.data.remote.chatgpt.BrowserPage
import com.gpo.yoin.data.remote.chatgpt.ChatGptActivity
import com.gpo.yoin.data.remote.chatgpt.ChatGptConnection
import com.gpo.yoin.data.remote.chatgpt.ChatGptException
import com.gpo.yoin.data.remote.chatgpt.ChatGptPrefs
import com.gpo.yoin.data.remote.chatgpt.ChatGptProblem
import com.gpo.yoin.data.remote.chatgpt.ChatGptSignIn
import com.gpo.yoin.data.remote.chatgpt.ChatGptState
import com.gpo.yoin.data.remote.chatgpt.FakeOpenAi
import com.gpo.yoin.data.remote.chatgpt.Fixture
import com.gpo.yoin.data.remote.chatgpt.KeepAlive
import com.gpo.yoin.data.remote.chatgpt.XorBox
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Every request Yoin's online AI makes, with ChatGPT as the service in use: what goes out, and to whom. */
class ChatGptRequestsTest {
    private val fake = FakeOpenAi()
    private val app = Fixture(fake)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = MutableStateFlow(ChatGptPrefs())
    private val json = Json { ignoreUnknownKeys = true }
    private val connection = ChatGptConnection(
        scope = scope,
        directory = app.directory,
        box = XorBox(),
        prefs = { prefs.value },
        updatePrefs = { prefs.update(it) },
        keepAlive = object : KeepAlive {
            override fun start() = Unit
            override fun stop() = Unit
        },
        bringToFront = {},
        page = { BrowserPage("", "", "") },
        config = app.config,
    )

    /** Any request that isn't ChatGPT's ends here: with ChatGPT in use no other service may be asked, or paid. */
    private val elsewhere = OkHttpClient.Builder().addInterceptor { error("asked ${it.request().url.host}") }.build()
    private val service = GeminiService(elsewhere, json, chatGpt = { connection })

    // The person's other keys are there and must stay unused.
    private val ai
        get() = AiSettings(
            AiProviderPrefs(
                provider = AiProvider.ChatGpt,
                geminiKey = "g",
                deepSeekKey = "d",
                searchKeyExa = "e",
                chatGpt = prefs.value,
            ),
        )

    @Before
    fun signIn() = runBlocking {
        fake.api = {
            FakeOpenAi.json("""{"models":[{"slug":"m-1","visibility":"list"},{"slug":"m-2","visibility":"list"}]}""")
        }
        connection.signIn(ChatGptSignIn.Account, fake.browser())
        withTimeout(10_000) { prefs.first { it.models.size == 2 } }
        withTimeout(10_000) { connection.activity.first { it == ChatGptActivity() } }
        fake.bodies.clear()
        fake.requests.clear()
    }

    @After
    fun close() {
        scope.cancel()
        fake.close()
    }

    private fun reply(text: String) {
        fake.api = { sse(text) }
    }

    private fun sse(text: String): MockResponse =
        FakeOpenAi.sse("""{"type":"response.output_text.delta","delta":${JsonPrimitive(text)}}""", FakeOpenAi.COMPLETED)

    /** The one request that went out, held against what the plan's route takes. */
    private fun sent(search: Boolean): String {
        assertEquals(listOf("/v1/responses"), fake.requests.map { it.first })
        return checked(fake.bodies.single(), search).also {
            fake.bodies.clear()
            fake.requests.clear()
        }
    }

    private fun checked(body: String, search: Boolean): String {
        val sent: JsonObject = json.parseToJsonElement(body).jsonObject
        val allowed = setOf("model", "input", "reasoning", "store", "stream") + if (search) setOf("tools") else emptySet()
        assertEquals(allowed, sent.keys)
        // The plan is the person's: little thinking unless asked for more.
        assertEquals("low", sent.getValue("reasoning").jsonObject.getValue("effort").jsonPrimitive.content)
        assertEquals("m-1", sent.getValue("model").jsonPrimitive.content)
        assertFalse(sent.getValue("store").jsonPrimitive.boolean)
        assertTrue(sent.getValue("stream").jsonPrimitive.boolean)
        if (search) assertEquals("""[{"type":"web_search"}]""", (sent["tools"] as JsonArray).toString())
        val message = sent.getValue("input").jsonArray.single().jsonObject
        assertEquals("user", message.getValue("role").jsonPrimitive.content)
        return message.getValue("content").jsonPrimitive.content
    }

    @Test
    fun `song About searches, and its facts come without the sources' links`() = runBlocking {
        reply(
            "[CREATION_TIME]\n2018 ([Wiki](https://en.wikipedia.org/x))\n[/CREATION_TIME]\n" +
                "[LYRICIST]\nKenshi Yonezu\n[/LYRICIST]\n" +
                "[REVIEW]\nWritten for a TV drama ([Wiki](https://en.wikipedia.org/x)).\n[/REVIEW]",
        )
        val run = service.runCanonicalAbout(ai, "Lemon", "Kenshi Yonezu", "STRAY SHEEP", "English")
        assertTrue("Lemon" in sent(search = true))
        val values = run.values.associate { it.entryKey to it.answer }
        assertEquals("2018", values[SongAboutEntry.CANON_CREATION_TIME])
        assertEquals("Kenshi Yonezu", values[SongAboutEntry.CANON_LYRICIST])
        // "you must show inline citations as prominent, clickable links": prose keeps them.
        assertTrue(values.values.any { "[Wiki](https://en.wikipedia.org/x)" in it })
        assertEquals(AiSettings.SearchKind.BuiltIn, run.searchKind)
    }

    @Test
    fun `a question searches, its heading doesn't`() = runBlocking {
        reply("[TITLE]Lemon[/TITLE]\n[ANSWER]It is about loss.[/ANSWER]")
        service.askAboutSong(ai, "Lemon", "Kenshi Yonezu", "STRAY SHEEP", "What is it about?", "English")
        assertTrue("What is it about?" in sent(search = true))

        reply("Its meaning")
        val title = service.generateAskTitle(ai, "Lemon", "K", "S", "What is it about?", "English")
        sent(search = false)
        assertEquals("Its meaning", title)
    }

    @Test
    fun `memories, titles and picture names ask without search`() = runBlocking {
        reply("A quiet line.")
        service.generateAlbumMemoryCopy(ai, "Album", "Artist", 2020, 8f, 3, 10)
        sent(search = false)
        service.generateAlbumMemoryTitle(ai, "Album", "Artist", 2020, "review", "words")
        sent(search = false)
        // The Inbox's names from a picture: the text read on the device, never the picture.
        assertEquals("A quiet line.", service.complete(ai, "names?", timeoutSeconds = 8))
        assertEquals("names?", sent(search = false))
    }

    @Test
    fun `lyrics go out for translation without search`() = runBlocking {
        reply("[L0]你好[/L0]\n[L1]再见[/L1]")
        val lines = runCatching { service.translateLyricLines(ai, "T", "A", listOf("Hello", "Bye"), "Chinese") }
        assertTrue("Hello" in checked(fake.bodies.first(), search = false))
        assertTrue(lines.isSuccess || lines.exceptionOrNull() is GeminiException)
    }

    @Test
    fun `the release's names are looked up with search`() = runBlocking {
        reply("""{"title":"Lemon","artist":"Kenshi Yonezu"}""")
        service.resolveReleaseNames(ai, "柠檬", "米津玄师", null, 255_000)
        sent(search = true)
        Unit
    }

    @Test
    fun `without web search the same question goes out once more, written for a model that can't`() = runBlocking {
        fake.api = {
            if ("web_search" in fake.bodies.last()) {
                val code = "subscription_sharing_unsupported_capability"
                FakeOpenAi.json("""{"error":{"code":"$code","param":"tools[0].type"}}""", 400)
            } else {
                sse("[LYRICIST]\nKenshi Yonezu\n[/LYRICIST]")
            }
        }
        val run = service.runCanonicalAbout(ai, "Lemon", "Kenshi Yonezu", "STRAY SHEEP", "English")
        assertEquals(2, fake.requests.size)
        assertEquals(AiSettings.SearchKind.None, run.searchKind)
        val (first, second) = fake.bodies.map { json.parseToJsonElement(it).jsonObject.getValue("input").toString() }
        assertTrue(first != second)

        // Known from here on: no second try, and never another service's search in its place.
        fake.requests.clear()
        service.runCanonicalAbout(ai, "Lemon", "Kenshi Yonezu", "STRAY SHEEP", "English")
        assertEquals(1, fake.requests.size)
    }

    @Test
    fun `a reached limit is told as such and falls back to nobody`() = runBlocking {
        fake.api = { FakeOpenAi.json("""{"error":{"code":"subscription_sharing_usage_limit_exceeded"}}""", 429) }
        val failure = runCatching { service.complete(ai, "q", timeoutSeconds = 8) }.exceptionOrNull()
        assertEquals(ChatGptProblem.UsageLimit, (failure as ChatGptException).problem)
        assertEquals(1, fake.requests.size)
        assertEquals(ChatGptState.LimitReached, prefs.value.state)
        assertTrue(ai.isReady)
        assertFalse(ai.isReadyByItself())
        assertTrue(ai.isReadyByItself(System.currentTimeMillis() + ChatGptConnection.LIMIT_PAUSE_MS + 1_000))
        assertNotNull(ai.prefs.chatGpt.modelInUse)
    }
}
