package com.gpo.yoin.data.lyrics

import com.gpo.yoin.data.model.LyricLine
import kotlin.math.abs

/**
 * Words a lyrics source hid behind asterisks, and how to put them back.
 *
 * NetEase runs a word filter over its lyrics (and titles). From 234 masks in 27 songs (2026-12-02):
 * - Half-width `*` only (no `＊` seen), always two or more in a row.
 * - Usually one `*` per hidden letter: `****` fuck / shit, `b***h`, `ni**a`, `a**`, `****ing`. Some songs
 *   are off by one (`******` for "bitch", `*********in` for "motherfuckin").
 * - Either the whole word (`****`) or its middle (`b***h`, `p**sy`); inflections stay visible (`****ed`).
 * - Almost all English swearing, slurs, sexual words and drugs (`m***y`). The filter also matches inside
 *   innocent words (`hu**and` hides "sb", Chinese slang), so a mask isn't always censorship.
 * - Masked Chinese lyrics are rare: one in about 50 Chinese songs tried.
 *
 * QQ Music masks the same way (`f**k`, `B**ch`); LRCLIB is mostly clean but sometimes bleeps with `-`,
 * so a censored other source must never fill a mask. Pure Kotlin, unit-tested.
 */
object LyricMasks {

    /** A run of asterisks at [start] until [end] (exclusive), inside the word [wordStart] until [wordEnd]. */
    data class Mask(val start: Int, val end: Int, val wordStart: Int, val wordEnd: Int) {
        val length: Int get() = end - start
    }

    /** What fills one [mask]: the hidden letters only, never the visible part of the word. */
    data class Fill(val mask: Mask, val text: String)

    /** A masked line, as restored from another source. */
    data class Repair(val index: Int, val text: String, val fills: List<Fill>)

    /** Runs longer than this are decoration, not a word. */
    const val MAX_MASK = 12

    /** Visible letters a masked line needs before another source's line can be trusted to be the same line. */
    const val MIN_CONTEXT_LETTERS = 6

    /** Other-source lines this close in time are tried first; then the whole song, if the answer is unique. */
    const val NEAR_WINDOW_MS = 5_000L

    private val RUN = Regex("[*＊]{2,}")

    private const val WIDE = """[\p{IsHan}\p{IsHiragana}\p{IsKatakana}\p{IsHangul}]"""
    private const val NARROW = """[\p{L}&&[^\p{IsHan}\p{IsHiragana}\p{IsKatakana}\p{IsHangul}]]"""
    private val WIDE_REGEX = Regex(WIDE)
    private val NARROW_REGEX = Regex(NARROW)

    /** Characters other sources use to bleep a word: never part of a fill, never skipped over as punctuation. */
    private const val CENSOR_MARKS = "*＊?#-–—_"

    /**
     * The masks in [line]. None for lines with no letters outside the asterisks (`***` separators), runs longer
     * than [MAX_MASK], and words written with asterisks in the song's own [title] (`F**kin' Perfect`).
     */
    fun find(line: String, title: String? = null): List<Mask> {
        if (!line.contains("**") && !line.contains("＊＊")) return emptyList()
        if (line.replace(RUN, "").none(Char::isLetter)) return emptyList()
        val styled = title?.let(::maskedWords).orEmpty()
        return RUN.findAll(line).mapNotNull { run ->
            if (run.value.length > MAX_MASK) return@mapNotNull null
            var from = run.range.first
            while (from > 0 && line[from - 1].isWordPart()) from--
            var to = run.range.last + 1
            while (to < line.length && line[to].isWordPart()) to++
            val word = line.substring(from, to).trim('\'')
            if (word.lowercase() in styled) return@mapNotNull null
            Mask(start = run.range.first, end = run.range.last + 1, wordStart = from, wordEnd = to)
        }.toList()
    }

    fun hasMasks(line: String, title: String? = null): Boolean = find(line, title).isNotEmpty()

    /**
     * The hidden letters if [answer] can stand behind [mask] in [line]: the whole word (`bitch` for `b***h`) or
     * just the hidden part (`itc`). Letters only, no bleep marks, one per asterisk give or take one (a CJK
     * character may take two). Null when it doesn't fit.
     */
    fun hiddenPart(line: String, mask: Mask, answer: String): String? {
        val word = answer.trim().trim('"', '\'', '“', '”', '.', ',', '!', '?')
        if (word.isEmpty() || word.any { it in CENSOR_MARKS || it.isWhitespace() }) return null
        val prefix = line.substring(mask.wordStart, mask.start).trimStart('\'')
        val suffix = line.substring(mask.end, mask.wordEnd).trimEnd('\'')
        val hidden = if (
            word.length > prefix.length + suffix.length &&
            word.startsWith(prefix, ignoreCase = true) &&
            word.endsWith(suffix, ignoreCase = true)
        ) {
            word.substring(prefix.length, word.length - suffix.length)
        } else {
            word
        }
        return hidden.takeIf { it.all(Char::isLetter) && fitsLength(it, mask.length) }
    }

    /** Puts [fills] into [line], last first so the earlier offsets stay right. */
    fun apply(line: String, fills: List<Fill>): String =
        fills.sortedByDescending { it.mask.start }.fold(line) { text, fill ->
            text.replaceRange(fill.mask.start, fill.mask.end, fill.text)
        }

    /**
     * Restores masked [lines] from [other] (the same song from another source). A line is restored only when
     * all of its visible text appears in one of the other lines, with real letters where the asterisks are, and
     * every matching line agrees. Lines near in time are tried first, then the whole song. Lines that stay
     * masked are left out.
     */
    fun repairFrom(lines: List<LyricLine>, other: List<LyricLine>, title: String? = null): List<Repair> {
        if (other.isEmpty()) return emptyList()
        return lines.mapIndexedNotNull { index, line ->
            val masks = find(line.text, title).takeIf { it.isNotEmpty() } ?: return@mapIndexedNotNull null
            val near = other.filter { abs(it.startMs - line.startMs) <= NEAR_WINDOW_MS }.map(LyricLine::text)
            val fills = fillsFrom(line.text, masks, near)
                ?: fillsFrom(line.text, masks, other.map(LyricLine::text))
                ?: return@mapIndexedNotNull null
            Repair(index = index, text = apply(line.text, fills), fills = fills)
        }
    }

    /** One line against candidate lines: the fills every match agrees on, or null. */
    fun fillsFrom(line: String, masks: List<Mask>, candidates: List<String>): List<Fill>? {
        if (masks.isEmpty()) return null
        val visibleLetters = masks.fold(line) { text, mask -> text.replaceRange(mask.start, mask.end, " ".repeat(mask.length)) }
            .count(Char::isLetterOrDigit)
        if (visibleLetters < MIN_CONTEXT_LETTERS) return null
        val pattern = patternFor(line, masks)
        val answers = candidates.mapNotNull { candidate ->
            pattern.find(candidate)?.groupValues?.drop(1)
        }.distinctBy { groups -> groups.map(String::lowercase) }
        val groups = answers.singleOrNull() ?: return null
        return masks.zip(groups).map { (mask, text) -> Fill(mask, text) }
    }

    /**
     * The masked line as a pattern: its letters literally (any case), its spaces and punctuation loosely (but
     * never over a bleep mark), and each mask a run of letters of about its length.
     */
    private fun patternFor(line: String, masks: List<Mask>): Regex {
        val out = StringBuilder()
        var at = 0
        var looseOpen = false
        fun loose() {
            if (!looseOpen) out.append("""[^\p{L}\p{N}\Q$CENSOR_MARKS\E]*""")
            looseOpen = true
        }
        for (mask in masks) {
            appendVisible(out, line.substring(at, mask.start), ::loose) { looseOpen = false }
            val wordStart = mask.start == mask.wordStart || !line[mask.start - 1].isLetterOrDigit()
            val wordEnd = mask.end == mask.wordEnd || !line[mask.end].isLetterOrDigit()
            if (wordStart) out.append("""(?<![\p{L}\p{N}])""")
            val n = mask.length
            out.append("(").append(NARROW).append("{${n - 1},${n + 1}}|").append(WIDE).append("{${(n + 1) / 2},$n})")
            if (wordEnd) out.append("""(?![\p{L}\p{N}])""")
            looseOpen = false
            at = mask.end
        }
        appendVisible(out, line.substring(at), ::loose) { looseOpen = false }
        return Regex(out.toString(), RegexOption.IGNORE_CASE)
    }

    private inline fun appendVisible(out: StringBuilder, text: String, loose: () -> Unit, literal: () -> Unit) {
        for (char in text) {
            if (char.isLetterOrDigit()) {
                out.append(Regex.escape(char.toString()))
                literal()
            } else {
                loose()
            }
        }
    }

    /** One letter per `*`, give or take one; a CJK character may take two `*`. */
    private fun fitsLength(hidden: String, stars: Int): Boolean =
        if (hidden.all { WIDE_REGEX.matches(it.toString()) }) {
            hidden.length in (stars + 1) / 2..stars
        } else {
            hidden.length in stars - 1..stars + 1 && hidden.all { NARROW_REGEX.matches(it.toString()) }
        }

    private fun Char.isWordPart(): Boolean = isLetterOrDigit() || this == '*' || this == '＊' || this == '\''

    private fun maskedWords(title: String): Set<String> =
        title.split(Regex("""[^\p{L}\p{N}*＊']+"""))
            .map { it.trim('\'').lowercase() }
            .filter { RUN.containsMatchIn(it) }
            .toSet()
}
