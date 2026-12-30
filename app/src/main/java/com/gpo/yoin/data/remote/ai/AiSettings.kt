package com.gpo.yoin.data.remote.ai

import com.gpo.yoin.data.remote.chatgpt.ChatGptPrefs

/**
 * Which online AI writes the About fields, answers Ask and translates lyrics
 * (owner 2026-11-12, AI settings v2). The user only picks a service, one of
 * its tiers where it has two, and pastes a key; Custom adds an endpoint, a
 * model, a thinking level and a search service. ChatGPT (YOI-236) has
 * no key: the person signs in, and requests use their plan.
 *
 * Search is two kinds: the service's own (Gemini's Google Search, Qwen's
 * enable_search, ChatGPT's web_search), or Yoin calling a search API first and putting the pages in
 * the prompt (DeepSeek, Custom). The second kind works with any model.
 */
enum class AiProvider {
    ChatGpt,
    Gemini,
    DeepSeek,
    Qwen,
    Custom,
    ;

    /**
     * The tiers this service offers. Qwen has one (owner 2026-11-13): on the 500-song benchmark
     * qwen-flash was more accurate, faster and cheaper than qwen-plus and qwen3.8-flash, so there
     * was nothing for a second tier to be. Custom has none: its model is typed. ChatGPT has none: its
     * model is picked from the account's own list.
     */
    val tiers: List<AiTier>
        get() = when (this) {
            Gemini, DeepSeek -> AiTier.entries
            Qwen -> listOf(AiTier.Good)
            Custom, ChatGpt -> emptyList()
        }
}

/** 「好」/「最佳」. What each means per service is in [AiSettings.modelId] / [AiSettings.searchQueries]. */
enum class AiTier { Good, Best }

enum class AiApiFormat { OpenAi, Anthropic }

enum class AiThinking { Off, Low, Medium, High }

/** Custom's search choices, in the order the menu lists them (owner 2026-11-14 added Brave and 豆包). */
enum class AiSearchService { DeepSeek, Exa, Tavily, Brave, Doubao, None }

/**
 * What the user set: the service, its tier and every key (Gemini's too since v46), and whether the song's About
 * writes itself when shown ([aboutAutoGenerate], 51, YOI-146: on by default; off, About offers a button instead).
 */
data class AiProviderPrefs(
    val provider: AiProvider = AiProvider.Gemini,
    val tier: AiTier = AiTier.Good,
    val geminiKey: String = "",
    val deepSeekKey: String = "",
    val qwenKey: String = "",
    val customFormat: AiApiFormat = AiApiFormat.OpenAi,
    val customBaseUrl: String = "",
    val customKey: String = "",
    val customModel: String = "",
    val customThinking: AiThinking = AiThinking.Off,
    val searchService: AiSearchService = AiSearchService.DeepSeek,
    // One key per search service: a key typed for one is never sent to another.
    val searchKeyDeepSeek: String = "",
    val searchKeyExa: String = "",
    val searchKeyTavily: String = "",
    val searchKeyBrave: String = "",
    val searchKeyDoubao: String = "",
    val aboutAutoGenerate: Boolean = true,
    val chatGpt: ChatGptPrefs = ChatGptPrefs(),
) {
    /**
     * The tier in use: [tier] where [provider] offers it, otherwise the one it has. [tier] itself
     * is kept as chosen, so going to Qwen and back to Gemini does not lose 「最佳」.
     */
    val activeTier: AiTier
        get() = if (tier in provider.tiers) tier else provider.tiers.firstOrNull() ?: tier

    /** The key Custom's search [service] was given. */
    fun searchKeyFor(service: AiSearchService): String = when (service) {
        AiSearchService.DeepSeek -> searchKeyDeepSeek
        AiSearchService.Exa -> searchKeyExa
        AiSearchService.Tavily -> searchKeyTavily
        AiSearchService.Brave -> searchKeyBrave
        AiSearchService.Doubao -> searchKeyDoubao
        AiSearchService.None -> ""
    }

    fun withSearchKey(service: AiSearchService, key: String): AiProviderPrefs = when (service) {
        AiSearchService.DeepSeek -> copy(searchKeyDeepSeek = key)
        AiSearchService.Exa -> copy(searchKeyExa = key)
        AiSearchService.Tavily -> copy(searchKeyTavily = key)
        AiSearchService.Brave -> copy(searchKeyBrave = key)
        AiSearchService.Doubao -> copy(searchKeyDoubao = key)
        AiSearchService.None -> this
    }
}

/** Everything one AI call needs. Built per call from the stored config. */
data class AiSettings(
    val prefs: AiProviderPrefs,
    val geminiKey: String = prefs.geminiKey,
) {
    val provider: AiProvider get() = prefs.provider

    val apiKey: String
        get() = when (provider) {
            AiProvider.Gemini -> geminiKey
            AiProvider.DeepSeek -> prefs.deepSeekKey
            AiProvider.Qwen -> prefs.qwenKey
            AiProvider.Custom -> prefs.customKey
            AiProvider.ChatGpt -> ""
        }.trim()

    /** A call can be made: the key (and for Custom the endpoint and model) is set, or ChatGPT is signed in. */
    val isReady: Boolean get() = isReady(provider)

    /** The same for any [service], in use or not. */
    fun isReady(service: AiProvider): Boolean = when (service) {
        AiProvider.ChatGpt -> prefs.chatGpt.usable
        AiProvider.Gemini -> geminiKey.isNotBlank()
        AiProvider.DeepSeek -> prefs.deepSeekKey.isNotBlank()
        AiProvider.Qwen -> prefs.qwenKey.isNotBlank()
        AiProvider.Custom ->
            prefs.customKey.isNotBlank() && prefs.customBaseUrl.isNotBlank() && prefs.customModel.isNotBlank()
    }

    /**
     * [isReady], for a request nobody asked for (About writing itself, Memories, a lyrics search, names in a
     * picture). After ChatGPT's usage limit or an outage these stay out until [ChatGptPrefs.pausedUntil].
     */
    fun isReadyByItself(now: Long = System.currentTimeMillis()): Boolean =
        isReady && !(provider == AiProvider.ChatGpt && prefs.chatGpt.pausedAt(now))

    /** These settings, with ChatGPT's model in use taken as one that can't search ([ChatGptPrefs.noSearch]). */
    fun withoutChatGptSearch(): AiSettings =
        copy(prefs = prefs.copy(chatGpt = prefs.chatGpt.let { it.copy(noSearch = it.noSearch + modelId) }))

    val modelId: String
        get() = when (provider) {
            AiProvider.Gemini -> if (prefs.activeTier == AiTier.Best) GEMINI_BEST else GEMINI_GOOD
            AiProvider.DeepSeek -> DEEPSEEK_MODEL
            AiProvider.Qwen -> QWEN_MODEL
            AiProvider.Custom -> prefs.customModel.trim()
            AiProvider.ChatGpt -> prefs.chatGpt.modelInUse?.slug.orEmpty()
        }

    /** Where search comes from for a call that wants it. */
    val searchKind: SearchKind
        get() = when (provider) {
            AiProvider.Gemini, AiProvider.Qwen -> SearchKind.BuiltIn
            // Never another service's paid search instead: a model without one answers from what it knows.
            AiProvider.ChatGpt -> if (modelId in prefs.chatGpt.noSearch) SearchKind.None else SearchKind.BuiltIn
            AiProvider.DeepSeek -> SearchKind.External
            AiProvider.Custom ->
                if (prefs.searchService == AiSearchService.None || searchApiKey.isEmpty()) {
                    SearchKind.None
                } else {
                    SearchKind.External
                }
        }

    val searchService: AiSearchService
        get() = if (provider == AiProvider.DeepSeek) AiSearchService.DeepSeek else prefs.searchService

    val searchApiKey: String
        get() = if (provider == AiProvider.DeepSeek) {
            prefs.deepSeekKey.trim()
        } else {
            prefs.searchKeyFor(prefs.searchService).trim()
        }

    /**
     * How many searches Yoin runs per About. 35-song test (2026-11-12): one
     * search reading full pages in the song's own language got most of the
     * gain; DeepSeek's 「最佳」 adds a second query on the album.
     */
    val searchQueries: Int
        get() = if (provider == AiProvider.DeepSeek && prefs.activeTier == AiTier.Best) 2 else 1

    enum class SearchKind { BuiltIn, External, None }

    companion object {
        const val GEMINI_GOOD = "gemini-3.1-flash-lite"
        const val GEMINI_BEST = "gemini-3.5-flash-lite"
        const val DEEPSEEK_MODEL = "deepseek-flash"
        const val QWEN_MODEL = "qwen-flash"
        const val DEEPSEEK_BASE_URL = "https://api.deepseek.com"
        const val QWEN_BASE_URL = "https://dashscope.aliyuncs.com/compatible-mode/v1"

        /** The settings every install had before v2: Gemini 3.1 Flash-Lite with Google Search. */
        fun geminiOnly(apiKey: String): AiSettings = AiSettings(AiProviderPrefs(geminiKey = apiKey))
    }
}
