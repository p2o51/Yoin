package com.gpo.yoin.data.repository

import com.gpo.yoin.data.local.AiProviderStore
import com.gpo.yoin.data.local.GeminiConfig
import com.gpo.yoin.data.local.GeminiConfigDao
import com.gpo.yoin.data.local.settingsFor
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.ai.AiSettings
import kotlinx.coroutines.flow.first

/**
 * Resolves the active AI provider and credentials from [AiProviderStore] and [GeminiConfigDao].
 *
 * When [aiProviderStore] is null (unit tests or previews), falls back to legacy Gemini-only
 * configuration stored in [geminiConfigDao].
 */
internal class AiSettingsResolver(
    private val geminiConfigDao: GeminiConfigDao,
    private val aiProviderStore: AiProviderStore? = null,
) {
    /** Reads the latest stored [GeminiConfig] snapshot. */
    suspend fun currentConfig(): GeminiConfig? = geminiConfigDao.getConfig().first()

    /** Resolves [AiSettings] for [config], even when credentials are incomplete. */
    fun settingsFor(config: GeminiConfig?): AiSettings = aiProviderStore.settingsFor(config)

    /** Returns ready [AiSettings] for [config], or null when the chosen service has no key yet. */
    fun readyAi(config: GeminiConfig?): AiSettings? =
        settingsFor(config).takeIf { it.isReady }

    /** Reads the stored config and returns ready [AiSettings], or null when unconfigured. */
    suspend fun readyAi(): AiSettings? = readyAi(currentConfig())

    /** The AI service selected in Settings; defaults to [AiProvider.Gemini] when no store is present. */
    fun activeAiProvider(): AiProvider = aiProviderStore?.prefs?.value?.provider ?: AiProvider.Gemini

    /** True when the selected AI service has a configured key. */
    suspend fun isAiReady(): Boolean = readyAi() != null
}
