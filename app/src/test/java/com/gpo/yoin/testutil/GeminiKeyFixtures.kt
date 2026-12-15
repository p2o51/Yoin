package com.gpo.yoin.testutil

import com.gpo.yoin.data.local.AiProviderStore
import com.gpo.yoin.data.local.GeminiConfig

/**
 * A `gemini_config` row as a test stubs it, with its Gemini key put where the app keeps it since v46:
 * [store] ([AiProviderStore]), not the row.
 */
fun geminiConfigWithKey(
    store: AiProviderStore,
    key: String,
    targetLanguage: String = GeminiConfig.DEFAULT_TARGET_LANGUAGE,
): GeminiConfig {
    store.update { it.copy(geminiKey = key) }
    return GeminiConfig(targetLanguage = targetLanguage)
}
