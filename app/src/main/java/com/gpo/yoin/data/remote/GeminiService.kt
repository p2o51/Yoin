package com.gpo.yoin.data.remote

import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.remote.ai.AiClient
import com.gpo.yoin.data.remote.ai.AiSettings
import com.gpo.yoin.data.remote.chatgpt.ChatGptConnection
import com.gpo.yoin.data.remote.chatgpt.ChatGptException
import com.gpo.yoin.data.remote.chatgpt.ChatGptProblem
import com.gpo.yoin.shared.albumabout.AlbumAboutGrounding
import com.gpo.yoin.shared.albumabout.AlbumAiCredits
import com.gpo.yoin.shared.albumabout.YoinAlbumAbout
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

/**
 * Online AI facade for About, Ask, Memories copy/narration/titling, release-name lookup, and
 * lyric translation. Routes all requests through [AiClient] using the active [AiSettings].
 */
class GeminiService(
    client: OkHttpClient,
    json: Json,
    chatGpt: (() -> ChatGptConnection)? = null,
) {
    private val ai = AiClient(client, json, chatGpt)

    /** Result of a canonical About call together with search metadata for diagnostics. */
    data class AboutRun(
        val values: List<CanonicalAboutValue>,
        val rawText: String,
        val searchKind: AiSettings.SearchKind,
        val searchQueries: List<String>,
        val pagesRead: Int,
    )

    /**
     * Fetches the 6 canonical song About fields in one searched call, dropping N/A/blank fields
     * while preserving [SongAboutEntry.CANONICAL_ORDER].
     */
    suspend fun generateCanonicalAbout(
        ai: AiSettings,
        title: String,
        artist: String,
        album: String,
        targetLanguage: String,
    ): List<CanonicalAboutValue> = runCanonicalAbout(ai, title, artist, album, targetLanguage).values

    /** Runs [generateCanonicalAbout] and returns search metadata alongside the raw model reply. */
    suspend fun runCanonicalAbout(
        ai: AiSettings,
        title: String,
        artist: String,
        album: String,
        targetLanguage: String,
    ): AboutRun = searched(ai) { settings ->
        val queries = buildList {
            add("$title $artist ${AiClient.creditsKeywords(title, artist)}")
            if (settings.searchQueries > 1) add("$title $artist $album")
        }.take(settings.searchQueries)
        val searched = searchFor(settings, queries)
        val prompt = GeminiPrompts.canonicalAbout(
            title = title,
            artist = artist,
            album = album,
            targetLanguage = targetLanguage,
            searchLead = searchLead(settings, searched),
        ) + searched.appendix
        val rawText = this.ai.generate(settings, prompt, temperature = 0.8f, useSearch = true)
        AboutRun(
            values = parseTaggedResponse(rawText).map { value ->
                // The paragraph keeps its sources as links; a fact's line is the fact alone.
                if (value.entryKey == SongAboutEntry.CANON_REVIEW) value else value.copy(answer = GeminiResponseParsers.withoutCitations(value.answer))
            }.filter { it.answer.isNotBlank() },
            rawText = rawText,
            searchKind = settings.searchKind,
            searchQueries = if (settings.searchKind == AiSettings.SearchKind.External) queries else emptyList(),
            pagesRead = searched.pages,
        )
    }

    /** Searched free-form Q&A about a song returning a concise heading and plain-prose answer. */
    suspend fun askAboutSong(
        ai: AiSettings,
        title: String,
        artist: String,
        album: String,
        question: String,
        targetLanguage: String,
        context: AskContext = AskContext.None,
    ): AskAnswer = searched(ai) { settings ->
        val searched = searchFor(settings, listOf("$title $artist $question"))
        val prompt = GeminiPrompts.askAboutSong(
            title = title,
            artist = artist,
            album = album,
            question = question,
            targetLanguage = targetLanguage,
            searchLead = searchLead(settings, searched),
            context = context,
        ) + searched.appendix
        val rawText = this.ai.generate(
            settings,
            prompt,
            temperature = 0.8f,
            useSearch = true,
            deepThinking = context.wantsDeepThinking,
        )
        parseAskResponse(rawText, fallbackQuestion = question)
    }

    /** Result of an album About call alongside the raw reply and external search queries. */
    data class AlbumAboutRun(
        val credits: AlbumAiCredits,
        val blurb: String?,
        val rawText: String,
        val searchQueries: List<String>,
    )

    /**
     * Fetches album credits and editorial blurb in one searched call via `:shared` [YoinAlbumAbout].
     * Throws [GeminiException] if the model returns an empty or off-format answer.
     */
    suspend fun runAlbumAbout(
        ai: AiSettings,
        grounding: AlbumAboutGrounding,
        targetLanguage: String,
    ): AlbumAboutRun = searched(ai) { settings ->
        val queries = YoinAlbumAbout.searchQueries(grounding, settings.searchQueries)
        val searched = searchFor(settings, queries)
        val prompt = YoinAlbumAbout.aboutPrompt(grounding, targetLanguage, searchLead(settings, searched)) +
            searched.appendix
        val rawText = this.ai.generate(settings, prompt, temperature = ALBUM_ABOUT_TEMPERATURE, useSearch = true)
        val reply = YoinAlbumAbout.storedReply(GeminiResponseParsers.creditsWithoutCitations(rawText), hasServiceNotes = grounding.serviceNotes != null)
        if (!reply.answered) throw GeminiException("No album About in AI response")
        AlbumAboutRun(
            credits = reply.credits,
            blurb = reply.blurb,
            rawText = rawText,
            searchQueries = if (settings.searchKind == AiSettings.SearchKind.External) queries else emptyList(),
        )
    }

    /** Searched free-form Q&A about an album using the same tagged format as [askAboutSong]. */
    suspend fun askAboutAlbum(
        ai: AiSettings,
        grounding: AlbumAboutGrounding,
        question: String,
        targetLanguage: String,
    ): AskAnswer = searched(ai) { settings ->
        val searched = searchFor(settings, listOf("${grounding.album} ${grounding.artist} $question"))
        val prompt = YoinAlbumAbout.askPrompt(grounding, question, targetLanguage, searchLead(settings, searched)) +
            searched.appendix
        val rawText = this.ai.generate(settings, prompt, temperature = 0.8f, useSearch = true)
        parseAskResponse(rawText, fallbackQuestion = question)
    }

    /** Fast heading-only call used while the full searched Ask answer is loading. */
    suspend fun generateAskTitle(
        ai: AiSettings,
        title: String,
        artist: String,
        album: String,
        question: String,
        targetLanguage: String,
    ): String {
        val prompt = GeminiPrompts.askTitle(title, artist, album, question, targetLanguage)
        val rawText = this.ai.generate(ai, prompt, temperature = 0.2f, useSearch = false)
        return cleanAskTitle(rawText, fallbackQuestion = question)
    }

    /**
     * Generates a single poetic reflection line from album metadata and aggregate rating signals
     * only (never sends private notes or reviews).
     */
    suspend fun generateAlbumMemoryCopy(
        ai: AiSettings,
        albumName: String,
        artist: String?,
        year: Int?,
        averageRating: Float?,
        ratedSongCount: Int,
        totalSongCount: Int,
    ): String {
        val prompt = GeminiPrompts.memoryCopy(
            albumName = albumName,
            artist = artist,
            year = year,
            averageRating = averageRating,
            ratedSongCount = ratedSongCount,
            totalSongCount = totalSongCount,
        )
        return this.ai.generate(ai, prompt, temperature = 0.8f, useSearch = false)
            .trim()
            .removeSurrounding("\"")
            .takeIf { it.isNotEmpty() }
            ?: throw GeminiException("No content in AI response")
    }

    /**
     * Generates a grounded Memories diary narration and follow-up question from local listening
     * [facts] only (never sends user notes or reviews). Bump [MEMORY_NARRATION_PROMPT_VERSION]
     * whenever the prompt contract changes to invalidate cached entries.
     */
    suspend fun generateAlbumMemoryNarration(
        ai: AiSettings,
        languageName: String,
        facts: List<String>,
        alreadySaid: String?,
    ): MemoryNarrationText {
        val prompt = buildMemoryNarrationPrompt(
            languageName = languageName,
            facts = facts,
            alreadySaid = alreadySaid,
        )
        val rawText = this.ai.generate(
            ai,
            prompt,
            temperature = 0.4f,
            useSearch = false,
            timeoutSeconds = MEMORY_NARRATION_TIMEOUT_SECONDS,
        )
        return parseMemoryNarration(rawText)
            ?: throw GeminiException("No usable narration in AI response")
    }

    /** Generates a concise title (<=14 CJK or <=34 Latin chars) for a user's album review or note. */
    suspend fun generateAlbumMemoryTitle(
        ai: AiSettings,
        albumName: String,
        artist: String?,
        year: Int?,
        writingKind: String,
        writingText: String,
    ): String {
        val prompt = GeminiPrompts.memoryTitle(
            albumName = albumName,
            artist = artist,
            year = year,
            writingKind = writingKind,
            writingText = writingText,
        )
        return this.ai.generate(ai, prompt, temperature = 0.2f, useSearch = false)
            .trim()
            .removeSurrounding("\"")
            .replace("\n", " ")
            .takeIf { it.isNotEmpty() }
            ?: throw GeminiException("No content in AI response")
    }

    /** Translates lyric lines inline without web search to preserve line count and singability. */
    suspend fun translateLyricLines(
        ai: AiSettings,
        title: String,
        artist: String,
        lines: List<String>,
        targetLanguage: String = "English",
    ): Map<Int, String> {
        val prompt = GeminiPrompts.lyricsTranslation(title, artist, lines, targetLanguage)
        val rawText = this.ai.generate(ai, prompt, temperature = 0.8f, useSearch = false)
        val first = parseLineTranslations(rawText, lines.size)
            .takeIf { it.isNotEmpty() }
            ?: throw GeminiException("No usable lyric translations in AI response")
        // The model sometimes skips lines or stops early: ask once more for just the lines it left out,
        // so the song doesn't stay half translated (the result is cached as it is).
        val missing = missingLyricLines(lines, first)
        if (missing.isEmpty()) return first
        val retry = runSuspendCatching {
            val missingLines = missing.map { lines[it] }
            val retryPrompt = GeminiPrompts.lyricsTranslation(title, artist, missingLines, targetLanguage)
            val retryText = this.ai.generate(ai, retryPrompt, temperature = 0.8f, useSearch = false)
            parseLineTranslations(retryText, missing.size)
        }.getOrNull().orEmpty()
        return first + retry.mapKeys { (i, _) -> missing[i] }
    }

    /**
     * Resolves a track's original release title and artist when streaming metadata is localized
     * or transliterated. Returns null if uncertain or identical to the displayed names.
     */
    suspend fun resolveReleaseNames(
        ai: AiSettings,
        title: String,
        artist: String,
        album: String?,
        durationMs: Long?,
        otherNames: List<Pair<String, String>> = emptyList(),
    ): Pair<String, String>? = searched(ai) { settings ->
        val searched = searchFor(settings, listOf(listOfNotNull(title, artist, album).joinToString(" ")))
        val prompt = GeminiPrompts.releaseNames(
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            otherNames = otherNames,
            searchLead = searchLead(settings, searched),
        ) + searched.appendix
        val rawText = this.ai.generate(
            settings,
            prompt,
            temperature = 0.1f,
            useSearch = true,
            timeoutSeconds = RELEASE_NAMES_TIMEOUT_SECONDS,
        )
        parseReleaseNames(GeminiResponseParsers.withoutCitations(rawText), shownTitle = title, shownArtist = artist)
    }

    /** One plain text-in, text-out call with no search (the Inbox's song names from a picture's text). */
    suspend fun complete(ai: AiSettings, prompt: String, timeoutSeconds: Long): String =
        this.ai.generate(ai, prompt, temperature = 0.1f, useSearch = false, timeoutSeconds = timeoutSeconds)

    /** Lists model ids offered by a configured Custom endpoint. */
    suspend fun listCustomModels(ai: AiSettings): List<String> =
        this.ai.listModels(ai.prefs.customFormat, ai.prefs.customBaseUrl, ai.prefs.customKey)

    /**
     * Runs a searched question, and once more where ChatGPT's model or workspace has no web search: with a
     * prompt that says to answer from what is known, not with another service's search.
     */
    private suspend fun <T> searched(ai: AiSettings, block: suspend (AiSettings) -> T): T = try {
        block(ai)
    } catch (error: ChatGptException) {
        if (error.problem != ChatGptProblem.NoSearch) throw error
        block(ai.withoutChatGptSearch())
    }

    private class Searched(val appendix: String, val pages: Int)

    private suspend fun searchFor(ai: AiSettings, queries: List<String>): Searched {
        if (ai.searchKind != AiSettings.SearchKind.External) return Searched("", 0)
        val hits = coroutineScope {
            queries.map { query -> async { this@GeminiService.ai.search(ai, query) } }.awaitAll().flatten()
        }
        val block = AiClient.contextBlock(hits)
        if (block.isEmpty()) return Searched("", 0)
        return Searched(
            appendix = "\n\nSearch results:\n$block",
            pages = hits.distinctBy { it.url }.size.coerceAtMost(AiClient.MAX_PAGES_IN_PROMPT),
        )
    }

    private fun searchLead(ai: AiSettings, searched: Searched): String = YoinAlbumAbout.searchLead(
        builtInSearch = ai.searchKind == AiSettings.SearchKind.BuiltIn,
        searchedPages = searched.pages,
    )

    /** One canonical About field returned by [generateCanonicalAbout]. */
    data class CanonicalAboutValue(
        val entryKey: String,
        val answer: String,
    )

    /** Title + answer pair returned by [askAboutSong] and [askAboutAlbum]. */
    data class AskAnswer(
        val title: String,
        val answer: String,
    )

    /** Narration + closing question returned by [generateAlbumMemoryNarration]. */
    data class MemoryNarrationText(
        val narration: String,
        val question: String,
    )

    companion object {
        internal const val MODEL = AiSettings.GEMINI_GOOD

        /** Narration cache-key version; bump whenever [GeminiPrompts.memoryNarration] changes. */
        const val MEMORY_NARRATION_PROMPT_VERSION = 2
        private const val MEMORY_NARRATION_TIMEOUT_SECONDS = 8L

        internal const val ALBUM_ABOUT_TEMPERATURE = 0.4f
        private const val RELEASE_NAMES_TIMEOUT_SECONDS = 20L

        internal fun buildMemoryNarrationPrompt(
            languageName: String,
            facts: List<String>,
            alreadySaid: String?,
        ): String = GeminiPrompts.memoryNarration(languageName, facts, alreadySaid)

        fun parseMemoryNarration(rawText: String): MemoryNarrationText? =
            GeminiResponseParsers.parseMemoryNarration(rawText)

        fun encodeMemoryNarration(text: MemoryNarrationText): String =
            GeminiResponseParsers.encodeMemoryNarration(text)

        fun parseReleaseNames(rawText: String, shownTitle: String, shownArtist: String): Pair<String, String>? =
            GeminiResponseParsers.parseReleaseNames(rawText, shownTitle, shownArtist)

        fun parseTaggedResponse(rawText: String): List<CanonicalAboutValue> =
            GeminiResponseParsers.parseTaggedResponse(rawText)

        fun parseAskResponse(rawText: String, fallbackQuestion: String): AskAnswer =
            GeminiResponseParsers.parseAskResponse(rawText, fallbackQuestion)

        fun cleanAskTitle(rawText: String, fallbackQuestion: String): String =
            GeminiResponseParsers.cleanAskTitle(rawText, fallbackQuestion)

        fun parseLineTranslations(rawText: String, lineCount: Int): Map<Int, String> =
            GeminiResponseParsers.parseLineTranslations(rawText, lineCount)

        /** Indices of [lines] with words in them that [translated] has no translation for. */
        internal fun missingLyricLines(lines: List<String>, translated: Map<Int, String>): List<Int> =
            lines.indices.filter { lines[it].isNotBlank() && translated[it].isNullOrBlank() }

        internal fun cleanLineTranslation(text: String): String =
            GeminiResponseParsers.cleanLineTranslation(text)
    }
}

/** [httpCode] is populated when the upstream AI endpoint returned an HTTP error status. */
class GeminiException(message: String, val httpCode: Int? = null) : Exception(message)
