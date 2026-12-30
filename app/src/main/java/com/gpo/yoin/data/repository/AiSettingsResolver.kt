package com.gpo.yoin.data.repository

import com.gpo.yoin.data.local.AiProviderStore
import com.gpo.yoin.data.local.GeminiConfig
import com.gpo.yoin.data.local.GeminiConfigDao
import com.gpo.yoin.data.local.aiSettings
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.ai.AiSettings
import com.gpo.yoin.data.remote.chatgpt.ChatGptException
import com.gpo.yoin.data.remote.chatgpt.ChatGptProblem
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

    /**
     * Ready [AiSettings], or null when the chosen service has no key yet. [byItself]: nobody asked for this
     * request, so it also waits while ChatGPT is paused ([AiSettings.isReadyByItself]).
     */
    fun readyAi(byItself: Boolean = false): AiSettings? =
        settings().takeIf { if (byItself) it.isReadyByItself() else it.isReady }

    /** What keeps ChatGPT from answering when [readyAi] is null; null while another service is in use. */
    fun chatGptProblem(): ChatGptProblem? =
        settings().takeIf { it.provider == AiProvider.ChatGpt }?.prefs?.chatGpt?.problem

    /** The answer without a request: [keyMissing], or what is the matter with ChatGPT where that is the service. */
    fun <R> notReady(keyMissing: R, chatGpt: (ChatGptProblem) -> R): R = chatGptProblem()?.let(chatGpt) ?: keyMissing

    /** The AI service selected in Settings; defaults to [AiProvider.Gemini] when no store is present. */
    fun activeAiProvider(): AiProvider = aiProviderStore?.prefs?.value?.provider ?: AiProvider.Gemini

    /** True when the selected AI service has a configured key. */
    suspend fun isAiReady(byItself: Boolean = false): Boolean = readyAi(byItself) != null
}

/** Why ChatGPT didn't answer, when it was ChatGPT that was asked. */
internal fun Throwable.chatGptProblem(): ChatGptProblem? = (this as? ChatGptException)?.problem
