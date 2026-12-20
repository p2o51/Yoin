package com.gpo.yoin.data.local

import com.gpo.yoin.data.remote.ai.AiApiFormat
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.ai.AiProviderPrefs
import com.gpo.yoin.data.remote.ai.AiSearchService
import com.gpo.yoin.data.remote.ai.AiThinking
import com.gpo.yoin.data.remote.ai.AiTier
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
}
