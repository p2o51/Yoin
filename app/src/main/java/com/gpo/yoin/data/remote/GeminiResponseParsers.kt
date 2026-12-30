package com.gpo.yoin.data.remote

import com.gpo.yoin.data.local.SongAboutEntry

/** Tagged response parsers and text cleaners shared by [GeminiService]. */
internal object GeminiResponseParsers {

    private val TAG_MARKER_REGEX = Regex(
        // A `[word](https://…)` is a source, not a marker.
        pattern = """\[\s*/?\s*[A-Z][A-Z0-9_]*\s*\](?!\()""",
        option = RegexOption.IGNORE_CASE,
    )
    private val LINE_TRANSLATION_REGEX = Regex(
        pattern = """\[\s*L(\d+)\s*\](.*?)\[\s*/\s*L\1\s*\]""",
        options = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val LEADING_LINE_MARKER_REGEX = Regex(
        pattern = """^(?:[-*•]\s*)?(?:(?:[\[【(]\s*\d+\s*[]】)])(?:[.)：:、])?|\d+[.)：:、])\s*""",
    )

    /** An opening `[TAG]` (not `[/TAG]`): where the next field starts. */
    private val OPEN_TAG_REGEX = Regex(
        pattern = """\[\s*[A-Z][A-Z0-9_]+\s*\](?!\()""",
        option = RegexOption.IGNORE_CASE,
    )

    private const val LINK = """\[([^\]\n]*)]\(https?://[^\s)]+\)"""
    private val CITATION_REGEX = Regex("""\s*\($LINK(?:[,;]?\s*$LINK)*\)""")
    private val LINK_REGEX = Regex(LINK)
    private val CREDITS_BLOCK_REGEX = Regex("""(?is)\[CREDITS].*?\[/CREDITS]""")

    /** Drops the ` ([site](https://…))` sources ChatGPT's web search writes behind a statement. For facts, not prose. */
    internal fun withoutCitations(text: String): String =
        text.replace(CITATION_REGEX, "").replace(LINK_REGEX, "$1").trim()

    /** The same inside an album About's credits alone: its paragraph keeps the sources. */
    internal fun creditsWithoutCitations(rawText: String): String =
        rawText.replace(CREDITS_BLOCK_REGEX) { withoutCitations(it.value) }

    /**
     * Extracts content between `[tag]` and `[/tag]`, tolerating case/whitespace variants and
     * missing closing tags on truncated responses. Returns null when open tag is absent or empty.
     * A field whose closing tag is missing or misspelt ends where the next field opens, so it
     * never takes in the fields after it (About credits showing other fields' text).
     */
    internal fun extractTagContent(text: String, tag: String): String? {
        val escaped = Regex.escape(tag)
        val openRegex = Regex("""\[\s*$escaped\s*\]""", RegexOption.IGNORE_CASE)
        val closeRegex = Regex("""\[\s*/\s*$escaped\s*\]""", RegexOption.IGNORE_CASE)
        val openMatch = openRegex.find(text) ?: return null
        val contentStart = openMatch.range.last + 1
        // Only without its own closing tag: a closed field keeps any bracketed text inside it.
        val contentEnd = closeRegex.find(text, contentStart)?.range?.first
            ?: OPEN_TAG_REGEX.find(text, contentStart)?.range?.first
            ?: text.length
        return text.substring(contentStart, contentEnd)
            .let(::stripTagMarkers)
            .takeIf { it.isNotEmpty() }
    }

    /** Strips any leftover `[TAG]` / `[/TAG]` markers from fallback prose. */
    internal fun stripTagMarkers(text: String): String =
        text.replace(TAG_MARKER_REGEX, "").trim()

    /** Parses `[NARRATION]...[/NARRATION]` + `[QUESTION]...[/QUESTION]`; requires a trailing `?` / `？`. */
    fun parseMemoryNarration(rawText: String): GeminiService.MemoryNarrationText? {
        fun clean(text: String?): String? = text
            ?.replace(Regex("""\s*\n\s*"""), " ")
            ?.trim()
            ?.trim('"', '“', '”')
            ?.trim()
            ?.takeIf(String::isNotEmpty)
        val narration = clean(extractTagContent(rawText, "NARRATION")) ?: return null
        val question = clean(extractTagContent(rawText, "QUESTION")) ?: return null
        if (!question.endsWith("?") && !question.endsWith("？")) return null
        return GeminiService.MemoryNarrationText(narration = narration, question = question)
    }

    /** Serializes a [GeminiService.MemoryNarrationText] into the cached tagged format. */
    fun encodeMemoryNarration(text: GeminiService.MemoryNarrationText): String =
        "[NARRATION]${text.narration}[/NARRATION]\n[QUESTION]${text.question}[/QUESTION]"

    /** Parses `[TITLE]` / `[ARTIST]` original release names; returns null on N/A or unchanged names. */
    fun parseReleaseNames(rawText: String, shownTitle: String, shownArtist: String): Pair<String, String>? {
        fun extract(tag: String): String? = extractTagContent(rawText, tag)
            ?.lineSequence()?.firstOrNull()?.trim()
            ?.trim('"', '“', '”', '《', '》', '「', '」')
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("N/A", ignoreCase = true) }
            ?.takeIf { !it.equals("null", ignoreCase = true) }
        val title = extract("TITLE") ?: return null
        val artist = extract("ARTIST") ?: return null
        val sameTitle = title.equals(shownTitle.trim(), ignoreCase = true)
        if (sameTitle && artist.equals(shownArtist.trim(), ignoreCase = true)) return null
        return title to artist
    }

    /** Parses the 6 canonical About tags in [SongAboutEntry.CANONICAL_ORDER], omitting N/A/null fields. */
    fun parseTaggedResponse(rawText: String): List<GeminiService.CanonicalAboutValue> {
        fun extract(tag: String): String? {
            val content = extractTagContent(rawText, tag) ?: return null
            return content.takeIf {
                !it.equals("N/A", ignoreCase = true) &&
                    !it.equals("null", ignoreCase = true) &&
                    it != "无法获取"
            }
        }
        val pairs = listOf(
            SongAboutEntry.CANON_CREATION_TIME to extract("CREATION_TIME"),
            SongAboutEntry.CANON_CREATION_LOCATION to extract("CREATION_LOCATION"),
            SongAboutEntry.CANON_LYRICIST to extract("LYRICIST"),
            SongAboutEntry.CANON_COMPOSER to extract("COMPOSER"),
            SongAboutEntry.CANON_PRODUCER to extract("PRODUCER"),
            SongAboutEntry.CANON_REVIEW to extract("REVIEW"),
        )
        return pairs.mapNotNull { (key, value) ->
            value?.let { GeminiService.CanonicalAboutValue(entryKey = key, answer = it) }
        }
    }

    /** Parses `[TITLE]` + `[ANSWER]` for Q&A, falling back cleanly when tags are missing or truncated. */
    fun parseAskResponse(rawText: String, fallbackQuestion: String): GeminiService.AskAnswer {
        val title = extractTagContent(rawText, "TITLE")
        val answer = extractTagContent(rawText, "ANSWER")
        return when {
            title != null && answer != null -> GeminiService.AskAnswer(title, answer)
            answer != null -> GeminiService.AskAnswer(fallbackQuestion.trim(), answer)
            title != null -> GeminiService.AskAnswer(title, stripTagMarkers(rawText))
            else -> GeminiService.AskAnswer(fallbackQuestion.trim(), stripTagMarkers(rawText))
        }
    }

    fun cleanAskTitle(rawText: String, fallbackQuestion: String): String =
        stripTagMarkers(rawText)
            .lines()
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            ?.trim('"', '\'', '“', '”', '‘', '’')
            ?.removeSuffix(".")
            ?.removeSuffix("?")
            ?.removeSuffix("!")
            ?.removeSuffix("。")
            ?.removeSuffix("？")
            ?.removeSuffix("！")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: fallbackQuestion.trim()

    fun parseLineTranslations(rawText: String, lineCount: Int): Map<Int, String> {
        val tagged = LINE_TRANSLATION_REGEX.findAll(rawText)
            .mapNotNull { match ->
                val index = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                val text = cleanLineTranslation(match.groupValues[2])
                if (index in 0 until lineCount && text.isNotBlank()) {
                    index to text
                } else {
                    null
                }
            }
            .toMap()
        if (tagged.isNotEmpty()) return tagged

        val plainLines = rawText.lines()
            .map(::cleanLineTranslation)
            .filter { it.isNotEmpty() }
        if (plainLines.size != lineCount) return emptyMap()
        return plainLines.mapIndexed { index, line -> index to cleanLineTranslation(line) }
            .filter { (_, line) -> line.isNotBlank() }
            .toMap()
    }

    fun cleanLineTranslation(text: String): String {
        var cleaned = stripTagMarkers(text).trim()
        repeat(3) {
            cleaned = cleaned.replace(LEADING_LINE_MARKER_REGEX, "").trim()
        }
        return cleaned
    }
}
