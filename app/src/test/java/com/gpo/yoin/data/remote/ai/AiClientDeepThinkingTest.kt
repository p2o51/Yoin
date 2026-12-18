package com.gpo.yoin.data.remote.ai

import com.gpo.yoin.data.remote.AskContext
import com.gpo.yoin.data.remote.AskNote
import com.gpo.yoin.data.remote.GeminiService
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Deep thinking for an Ask question with lyrics or notes attached (YOI-94): what each service is sent with
 * it and without it, and that attaching is what turns it on.
 */
class AiClientDeepThinkingTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val server = MockWebServer()

    @Before
    fun setup() = server.start()

    @After
    fun cleanup() = server.shutdown()

    private fun settings(
        provider: AiProvider,
        tier: AiTier = AiTier.Good,
        format: AiApiFormat = AiApiFormat.OpenAi,
        thinking: AiThinking = AiThinking.Off,
    ) = AiSettings(
        AiProviderPrefs(
            provider = provider,
            tier = tier,
            geminiKey = "g",
            deepSeekKey = "d",
            qwenKey = "q",
            customFormat = format,
            customBaseUrl = server.url("/").toString(),
            customKey = "sk",
            customModel = "model-1",
            customThinking = thinking,
            searchService = AiSearchService.None,
        ),
    )

    private fun body(ai: AiSettings, deep: Boolean): JsonObject =
        AiClient.requestBody(ai, prompt = "p", temperature = 0.8f, useSearch = true, deepThinking = deep)

    private fun JsonObject.obj(key: String): JsonObject = getValue(key).jsonObject
    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    @Test
    fun should_leaveGeminiAtItsDefault_when_nothingIsAttached_andThinkHigh_when_somethingIs() {
        val gemini = settings(AiProvider.Gemini)
        assertFalse(body(gemini, deep = false).obj("generationConfig").containsKey("thinkingConfig"))
        val deep = body(gemini, deep = true).obj("generationConfig")
        assertEquals("high", deep.obj("thinkingConfig").text("thinkingLevel"))
        // Temperature and search are as ever.
        assertEquals(0.8, deep.getValue("temperature").jsonPrimitive.content.toDouble(), 0.001)
        assertTrue(body(gemini, deep = true).containsKey("tools"))
        // 「最佳」 is a Gemini 3 model too.
        assertEquals(
            "high",
            body(settings(AiProvider.Gemini, AiTier.Best), deep = true)
                .obj("generationConfig").obj("thinkingConfig").text("thinkingLevel"),
        )
    }

    @Test
    fun should_giveGemini25ABudget_andGemini3ALevel() {
        assertEquals(
            AiClient.GEMINI_THINKING_BUDGET,
            AiClient.geminiThinkingConfig("gemini-2.5-flash").getValue("thinkingBudget").jsonPrimitive.int,
        )
        assertFalse(AiClient.geminiThinkingConfig("gemini-2.5-flash").containsKey("thinkingLevel"))
        assertEquals("high", AiClient.geminiThinkingConfig(AiSettings.GEMINI_GOOD).text("thinkingLevel"))
        assertEquals("high", AiClient.geminiThinkingConfig(AiSettings.GEMINI_BEST).text("thinkingLevel"))
    }

    @Test
    fun should_switchDeepSeeksAndQwensThinkingOn_only_when_somethingIsAttached() {
        val deepSeek = settings(AiProvider.DeepSeek)
        assertEquals("disabled", body(deepSeek, deep = false).obj("thinking").text("type"))
        assertEquals("enabled", body(deepSeek, deep = true).obj("thinking").text("type"))

        val qwen = settings(AiProvider.Qwen)
        assertFalse(body(qwen, deep = false).getValue("enable_thinking").jsonPrimitive.boolean)
        assertTrue(body(qwen, deep = true).getValue("enable_thinking").jsonPrimitive.boolean)
        assertTrue(body(qwen, deep = true).getValue("enable_search").jsonPrimitive.boolean)
    }

    @Test
    fun should_raiseCustomToHigh_when_somethingIsAttached_andKeepTheSetLevel_otherwise() {
        val openAi = settings(AiProvider.Custom, thinking = AiThinking.Low)
        assertEquals("low", body(openAi, deep = false).text("reasoning_effort"))
        assertEquals("high", body(openAi, deep = true).text("reasoning_effort"))
        assertFalse(body(settings(AiProvider.Custom), deep = false).containsKey("reasoning_effort"))

        val anthropic = settings(AiProvider.Custom, format = AiApiFormat.Anthropic)
        assertFalse(body(anthropic, deep = false).containsKey("thinking"))
        val deep = body(anthropic, deep = true)
        assertEquals("adaptive", deep.obj("thinking").text("type"))
        assertEquals("high", deep.obj("output_config").text("effort"))
        assertEquals(16000, deep.getValue("max_tokens").jsonPrimitive.int)
    }

    @Test
    fun should_askAgainWithoutThinking_when_theModelRefusesIt() {
        server.enqueue(
            MockResponse().setResponseCode(400)
                .setBody("""{"error":{"message":"reasoning_effort is not supported with this model"}}"""),
        )
        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"content":"hi"}}]}"""))

        val answer = runBlocking {
            AiClient(OkHttpClient(), json).generate(
                settings(AiProvider.Custom),
                prompt = "p",
                temperature = 0.8f,
                useSearch = false,
                deepThinking = true,
            )
        }

        assertEquals("hi", answer)
        assertEquals("high", sent().text("reasoning_effort"))
        assertFalse(sent().containsKey("reasoning_effort"))
    }

    @Test
    fun should_askWithThinking_onlyForAQuestionWithSomethingAttached() {
        val reply = """{"choices":[{"message":{"content":"[TITLE]T[/TITLE][ANSWER]A[/ANSWER]"}}]}"""
        server.enqueue(MockResponse().setBody(reply))
        server.enqueue(MockResponse().setBody(reply))
        val service = GeminiService(OkHttpClient(), json)
        val ai = settings(AiProvider.Custom)

        runBlocking {
            service.askAboutSong(ai, "Lemon", "Kenshi Yonezu", "STRAY SHEEP", "Why?", "English")
            service.askAboutSong(
                ai,
                "Lemon",
                "Kenshi Yonezu",
                "STRAY SHEEP",
                "Why?",
                "English",
                context = AskContext(notes = listOf(AskNote("mine", positionMs = null, updatedAt = 1))),
            )
        }

        val plain = sent()
        assertFalse(plain.containsKey("reasoning_effort"))
        assertFalse(plain.prompt().contains("<notes>"))
        val attached = sent()
        assertEquals("high", attached.text("reasoning_effort"))
        assertTrue(attached.prompt().contains("<notes>\n"))
    }

    private fun sent(): JsonObject = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject

    private fun JsonObject.prompt(): String =
        getValue("messages").let { it as kotlinx.serialization.json.JsonArray }.first().jsonObject.text("content")
}
