package com.gpo.yoin.data.local

import com.gpo.yoin.data.remote.ai.AiApiFormat
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.ai.AiProviderPrefs
import com.gpo.yoin.data.remote.ai.AiSearchService
import com.gpo.yoin.data.remote.ai.AiThinking
import com.gpo.yoin.data.remote.ai.AiTier
import com.gpo.yoin.data.remote.chatgpt.ChatGptModel
import com.gpo.yoin.data.remote.chatgpt.ChatGptPrefs
import com.gpo.yoin.data.remote.chatgpt.ChatGptState
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AiProviderStoreTest {
    @Test
    fun should_roundTrip_everyField() {
        val prefs = AiProviderPrefs(
            provider = AiProvider.Custom,
            tier = AiTier.Best,
            geminiKey = "g",
            deepSeekKey = "d",
            qwenKey = "q",
            customFormat = AiApiFormat.Anthropic,
            customBaseUrl = "https://x",
            customKey = "c",
            customModel = "m",
            customThinking = AiThinking.High,
            searchService = AiSearchService.Exa,
            searchKeyDeepSeek = "sd",
            searchKeyExa = "se",
            searchKeyTavily = "st",
            searchKeyBrave = "sb",
            searchKeyDoubao = "sdb",
            aboutAutoGenerate = false,
        )
        assertEquals(prefs, FileAiProviderStore.decode(FileAiProviderStore.encode(prefs)))
    }

    @Test
    fun should_autoGenerateAbout_when_theFileIsFromBeforeTheSwitch() {
        val before = JSONObject().put("provider", "Gemini").put("geminiKey", "g")

        assertEquals(true, FileAiProviderStore.decode(before).aboutAutoGenerate)
    }

    @Test
    fun should_giveTheSharedSearchKeyToTheServiceChosenThen_when_theFileIsFromBeforePerServiceKeys() {
        val old = JSONObject().put("searchService", "Tavily").put("searchKey", "tv-key")

        val decoded = FileAiProviderStore.decode(old)

        assertEquals("tv-key", decoded.searchKeyTavily)
        assertEquals("", decoded.searchKeyDeepSeek)
        assertEquals("", decoded.searchKeyExa)
        // Written back, the shared key is gone and the Tavily one stays.
        val rewritten = FileAiProviderStore.encode(decoded)
        assertFalse(rewritten.has("searchKey"))
        assertEquals(decoded, FileAiProviderStore.decode(rewritten))
    }

    @Test
    fun should_loadAFileWrittenBeforeBraveAndDoubao_withTheirKeysEmpty() {
        val before = AiProviderPrefs(
            provider = AiProvider.Custom,
            searchService = AiSearchService.Exa,
            searchKeyDeepSeek = "sd",
            searchKeyExa = "se",
            searchKeyTavily = "st",
        )
        val file = FileAiProviderStore.encode(before).apply {
            remove("searchKeyBrave")
            remove("searchKeyDoubao")
        }

        assertEquals(before, FileAiProviderStore.decode(file))
    }

    @Test
    fun should_keepTheNewSearchServices_when_writtenAndReadBack() {
        listOf(AiSearchService.Brave, AiSearchService.Doubao).forEach { service ->
            val prefs = AiProviderPrefs(searchService = service).withSearchKey(service, "k-$service")
            val decoded = FileAiProviderStore.decode(FileAiProviderStore.encode(prefs))
            assertEquals(service, decoded.searchService)
            assertEquals("k-$service", decoded.searchKeyFor(service))
        }
    }

    @Test
    fun should_fallBack_on_unknownOrMissingValues() {
        val decoded = FileAiProviderStore.decode(JSONObject().put("provider", "Removed").put("tier", "Best"))
        assertEquals(AiProviderPrefs(tier = AiTier.Best), decoded)
    }

    @Test
    fun should_readAnEmptyGeminiKey_when_theFileIsFromBeforeTheKeyMovedIn() {
        // Files written before v46 carry no Gemini key: it was in Room until the migration hands it over.
        val old = FileAiProviderStore.encode(AiProviderPrefs(qwenKey = "q")).apply { remove("geminiKey") }
        val read = FileAiProviderStore.decode(old)
        assertEquals("", read.geminiKey)
        assertEquals("q", read.qwenKey)
    }

    @Test
    fun should_keepTheGeminiKeyInTheNoBackupDirectory_when_written() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        FileAiProviderStore(context).update { it.copy(geminiKey = "kept-off-backup") }

        val file = java.io.File(context.noBackupFilesDir, "ai_provider.json")
        assertEquals("kept-off-backup", org.json.JSONObject(file.readText()).getString("geminiKey"))
        assertEquals("kept-off-backup", FileAiProviderStore(context).prefs.value.geminiKey)
        file.delete()
    }

    @Test
    fun should_readEverythingAsItWas_when_theFileIsFromBeforeChatGpt() {
        // Written by the last release: no "chatGpt" in it.
        val file = JSONObject()
            .put("provider", "DeepSeek").put("tier", "Best")
            .put("geminiKey", "g").put("deepSeekKey", "d").put("qwenKey", "q")
            .put("customFormat", "Anthropic").put("customBaseUrl", "https://x").put("customKey", "c")
            .put("customModel", "m").put("customThinking", "Low").put("searchService", "Exa").put("searchKeyExa", "se")

        assertEquals(
            AiProviderPrefs(
                provider = AiProvider.DeepSeek,
                tier = AiTier.Best,
                geminiKey = "g",
                deepSeekKey = "d",
                qwenKey = "q",
                customFormat = AiApiFormat.Anthropic,
                customBaseUrl = "https://x",
                customKey = "c",
                customModel = "m",
                customThinking = AiThinking.Low,
                searchService = AiSearchService.Exa,
                searchKeyExa = "se",
            ),
            FileAiProviderStore.decode(file),
        )
        // Gemini is still what a new install starts with, though ChatGPT stands first in the list.
        assertEquals(AiProvider.Gemini, FileAiProviderStore.decode(JSONObject()).provider)
    }

    @Test
    fun should_keepTheChatGptAccount_inEveryState() {
        ChatGptState.entries.forEach { state ->
            val prefs = AiProviderPrefs(
                provider = AiProvider.ChatGpt,
                chatGpt = ChatGptPrefs(
                    state = state,
                    email = "alex@example.com",
                    model = "b",
                    models = listOf(ChatGptModel("a", "A"), ChatGptModel("b", "B")),
                    pausedUntil = 42,
                    noSearch = setOf("a"),
                    welcomed = true,
                ),
            )
            val file = JSONObject(FileAiProviderStore.encode(prefs).toString())
            assertEquals(prefs, FileAiProviderStore.decode(file))
        }
    }

    @Test
    fun should_useTheDocumentedModel_when_thePickedOneIsGone() {
        val listed = listOf(ChatGptModel("a", "A"), ChatGptModel(ChatGptPrefs.DOCS_MODEL, "Sol"))

        assertEquals("a", ChatGptPrefs(model = "a", models = listed).modelInUse?.slug)
        assertEquals(ChatGptPrefs.DOCS_MODEL, ChatGptPrefs(model = "gone", models = listed).modelInUse?.slug)
        // A light one before it: the plan is the person's.
        val luna = ChatGptModel("gpt-6-luna", "Luna")
        assertEquals("gpt-6-luna", ChatGptPrefs(models = listed + luna).modelInUse?.slug)
        assertEquals("a", ChatGptPrefs(model = "a", models = listed + luna).modelInUse?.slug)
        assertEquals("a", ChatGptPrefs(models = listed.take(1)).modelInUse?.slug)
        assertEquals(null, ChatGptPrefs(model = "a").modelInUse)
    }
}
