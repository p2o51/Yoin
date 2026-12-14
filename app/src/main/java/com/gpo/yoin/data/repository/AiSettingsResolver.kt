package com.gpo.yoin.data.repository

import com.gpo.yoin.data.local.AiProviderStore
import com.gpo.yoin.data.local.GeminiConfig
import com.gpo.yoin.data.local.GeminiConfigDao
import com.gpo.yoin.data.local.aiSettings
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.ai.AiSettings
import kotlinx.coroutines.flow.first

/**
 * Resolves the active AI provider and credentials from [AiProviderStore], and the target
 * language from [GeminiConfigDao]. With no [aiProviderStore] (unit tests, previews) no key is set.
 */
internal class AiSettingsResolver(
    private val geminiConfigDao: GeminiConfigDao,
    private val aiProviderStore: AiProviderStore? = null,
) {
    /** Reads the latest stored [GeminiConfig] snapshot. */
    suspend fun currentConfig(): GeminiConfig? = geminiConfigDao.getConfig().first()

    /** The stored [AiSettings], even when credentials are incomplete. */
    fun settings(): AiSettings = aiProviderStore.aiSettings()

    /** Ready [AiSettings], or null when the chosen service has no key yet. */
    fun readyAi(): AiSettings? = settings().takeIf { it.isReady }

    /** The AI service selected in Settings; defaults to [AiProvider.Gemini] when no store is present. */
    fun activeAiProvider(): AiProvider = aiProviderStore?.prefs?.value?.provider ?: AiProvider.Gemini

    /** True when the selected AI service has a configured key. */
    suspend fun isAiReady(): Boolean = readyAi() != null
}
