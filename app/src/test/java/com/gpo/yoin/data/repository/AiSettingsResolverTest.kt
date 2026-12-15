package com.gpo.yoin.data.repository

import com.gpo.yoin.data.local.AiProviderStore
import com.gpo.yoin.data.local.GeminiConfig
import com.gpo.yoin.data.local.GeminiConfigDao
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.ai.AiProviderPrefs
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiSettingsResolverTest {

    @Test
    fun should_defaultToGemini_when_providerStoreIsNull() {
        val dao = mockk<GeminiConfigDao>()
        val resolver = AiSettingsResolver(geminiConfigDao = dao, aiProviderStore = null)

        assertEquals(AiProvider.Gemini, resolver.activeAiProvider())
    }

    @Test
    fun should_returnNullAndNotReady_when_geminiKeyIsMissingOrBlank() = runTest {
        val dao = mockk<GeminiConfigDao>()
        every { dao.getConfig() } returns flowOf(GeminiConfig())
        listOf(null, AiProviderStore.InMemory(AiProviderPrefs(geminiKey = "   "))).forEach { store ->
            val resolver = AiSettingsResolver(geminiConfigDao = dao, aiProviderStore = store)

            assertNull(resolver.readyAi())
            assertFalse(resolver.isAiReady())
        }
    }

    @Test
    fun should_returnReadyAi_when_geminiKeyIsConfigured() = runTest {
        val dao = mockk<GeminiConfigDao>()
        every { dao.getConfig() } returns flowOf(GeminiConfig())
        val store = AiProviderStore.InMemory(AiProviderPrefs(geminiKey = "gem-key-123"))
        val resolver = AiSettingsResolver(geminiConfigDao = dao, aiProviderStore = store)

        val settings = resolver.readyAi()
        assertNotNull(settings)
        assertEquals(AiProvider.Gemini, settings?.provider)
        assertEquals("gem-key-123", settings?.apiKey)
        assertTrue(resolver.isAiReady())
    }

    @Test
    fun should_resolveSelectedProviderFromStore_when_nonGeminiProviderConfigured() = runTest {
        val dao = mockk<GeminiConfigDao>()
        every { dao.getConfig() } returns flowOf(null)
        val store = AiProviderStore.InMemory(
            AiProviderPrefs(
                provider = AiProvider.DeepSeek,
                deepSeekKey = "ds-key-456",
            ),
        )
        val resolver = AiSettingsResolver(geminiConfigDao = dao, aiProviderStore = store)

        assertEquals(AiProvider.DeepSeek, resolver.activeAiProvider())
        val settings = resolver.readyAi()
        assertNotNull(settings)
        assertEquals(AiProvider.DeepSeek, settings?.provider)
        assertEquals("ds-key-456", settings?.apiKey)
        assertTrue(resolver.isAiReady())
    }

    @Test
    fun should_reportNotReady_when_selectedProviderHasNoKeyDespiteGeminiKeyPresent() = runTest {
        val dao = mockk<GeminiConfigDao>()
        every { dao.getConfig() } returns flowOf(GeminiConfig())
        val store = AiProviderStore.InMemory(
            AiProviderPrefs(
                provider = AiProvider.Qwen,
                geminiKey = "gem-key-123",
                qwenKey = "",
            ),
        )
        val resolver = AiSettingsResolver(geminiConfigDao = dao, aiProviderStore = store)

        assertEquals(AiProvider.Qwen, resolver.activeAiProvider())
        assertNull(resolver.readyAi())
        assertFalse(resolver.isAiReady())
        assertEquals(AiProvider.Qwen, resolver.settings().provider)
    }
}
