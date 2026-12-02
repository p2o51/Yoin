package com.gpo.yoin.data.lyrics

/**
 * The question put to Gemini Nano for masks no other source could restore, and the check on its answer.
 *
 * The rules are the ones found in NetEase's masks (see [LyricMasks]). Nano names each hidden word or says
 * UNKNOWN; an answer that doesn't fit the mask (wrong length, bleep marks, visible letters changed) is
 * dropped, so the worst a bad answer can do is leave the asterisks. A filled word is a guess and must be
 * shown as one. Pure Kotlin, unit-tested; not wired to the lyrics view yet (it needs a trial on a device).
 */
object LyricMaskPrompt {

    /** Answers are one short line per mask. */
    const val MAX_OUTPUT_TOKENS = 48

    const val UNKNOWN = "UNKNOWN"

    val RULES: String = """
        A lyrics site hid some words with asterisks. Name each hidden word.
        Rules:
        - Each * is usually one hidden letter, sometimes one more or one fewer.
        - Letters next to the stars belong to the word: b***h is bitch, ****ing is fucking, ****ed is fucked.
        - Hidden words are almost always swear words (fuck, shit, damn), insults (bitch), sexual words
          (pussy, dick, ass, tits) or drugs (molly). Pick the one that fits the sentence.
        - The filter sometimes hits a normal word (hu**and is husband). If a normal word fits, answer it.
        - Answer one line per mask: the number, a colon, the whole word. Write UNKNOWN if unsure.
        - Do not repeat the lyrics or explain.
    """.trimIndent()

    /** The prompt for one masked [line], with its neighbours for context. */
    fun build(
        title: String,
        artist: String,
        line: String,
        masks: List<LyricMasks.Mask>,
        previous: String? = null,
        next: String? = null,
    ): String = buildString {
        appendLine(RULES)
        appendLine()
        appendLine("Song: $title — $artist")
        previous?.takeIf(String::isNotBlank)?.let { appendLine("Line before: $it") }
        appendLine("Line: $line")
        next?.takeIf(String::isNotBlank)?.let { appendLine("Line after: $it") }
        appendLine("Masks:")
        masks.forEachIndexed { index, mask ->
            val word = line.substring(mask.wordStart, mask.wordEnd)
            appendLine("${index + 1}. $word (${mask.length} stars)")
        }
        append("Answer:")
    }

    /**
     * The fills Nano's [answer] gives for [masks] in [line]: `1: bitch` style lines, each checked by
     * [LyricMasks.hiddenPart]. UNKNOWN, unparsable and unfitting answers are left out.
     */
    fun parse(answer: String, line: String, masks: List<LyricMasks.Mask>): List<LyricMasks.Fill> =
        answer.lineSequence().mapNotNull { row ->
            val match = ANSWER_ROW.matchEntire(row.trim()) ?: return@mapNotNull null
            val mask = masks.getOrNull(match.groupValues[1].toInt() - 1) ?: return@mapNotNull null
            val word = match.groupValues[2].trim()
            if (word.equals(UNKNOWN, ignoreCase = true)) return@mapNotNull null
            LyricMasks.hiddenPart(line, mask, word)?.let { LyricMasks.Fill(mask, it) }
        }.distinctBy { it.mask }.toList()

    private val ANSWER_ROW = Regex("""^(\d{1,2})\s*[.:)：]\s*(.+)$""")
}
