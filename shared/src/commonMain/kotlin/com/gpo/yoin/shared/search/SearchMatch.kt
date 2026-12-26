package com.gpo.yoin.shared.search

/*
 * How a search query meets a piece of text (docs/search.md, "What matches"): case, width, accents,
 * simplified / traditional Chinese and apostrophes don't matter, the same fold on both sides, and a strength
 * saying how well it met. One text is met by the whole query as typed; a result row of several names (a song's
 * title, artist and album) by its words in any order (SearchRowMatch.kt). Local only: the remote services rank
 * their own rows; this ranks the sections around them and the ledger's hits.
 * Shared by Android (data/search) and iOS (YoinMemorySearch); HarmonyOS ports it against
 * shared/src/commonTest/resources/golden/memory-search.json. Offsets are UTF-16 code units.
 */

/** How well a query met one field, weakest first, so a larger ordinal is a better hit. */
enum class MatchStrength {
    None,

    /** Somewhere inside the text, mid-word (and every CJK hit that isn't at the start). */
    Contains,

    /** At the start of a word after the first: "dark" in "The Dark Side". */
    WordPrefix,

    /** At the very start: "ヨル" in "ヨルシカ". */
    Prefix,

    /** The whole text, folded. */
    Exact,
}

/**
 * What kind of field a hit was in. A title-like field outranks the rest whatever the strength
 * (docs/search.md: "a title hit outranks a body hit"); the weights live here and nowhere else.
 */
enum class MatchTier {
    /** What a result is only about: a song note's song name or artist (the note's own words rank above it). */
    Incidental,

    /** Writing: a note, a review, a diary entry. */
    Body,

    /** The thing's context: a song's artist or album, an album's artist, a playlist's owner. */
    Secondary,

    /** The thing's own name: a song or album title, an artist's name, a memory's title. */
    Primary,
}

/** One hit's rank. Compared tier first, then strength; [None] is below every real hit. */
data class SearchScore(val tier: MatchTier, val strength: MatchStrength) : Comparable<SearchScore> {
    val isHit: Boolean get() = strength != MatchStrength.None

    /** Exact or prefix on the thing's own name: what earns the best-match card. */
    val isStrongName: Boolean
        get() = tier == MatchTier.Primary && strength >= MatchStrength.Prefix

    override fun compareTo(other: SearchScore): Int =
        compareValuesBy(this, other, { it.isHit }, { it.tier }, { it.strength })

    companion object {
        val None = SearchScore(MatchTier.Incidental, MatchStrength.None)
    }
}

/**
 * [original] folded for matching, with each folded char's source index so a hit can be shown in the
 * original text. Folding: compatibility forms (full-width Ｙ, half-width ｶ) to their plain forms,
 * lowercase, Latin accents dropped (Björk = Bjork, đ = d), traditional Chinese to simplified (倫 = 伦),
 * apostrophes dropped (don’t = don't = dont), other punctuation's variants to one form (– = -, “ = "),
 * runs of whitespace to one space, ends trimmed. Kana keep their voicing marks: が is not か.
 */
class FoldedText private constructor(
    val original: String,
    val text: String,
    private val equate: Boolean,
) {
    /** Each folded char's index in [original]; only a highlight asks for it. */
    private val origins: IntArray by lazy {
        val out = IntArray(text.length)
        fold(original, equate, out)
        out
    }

    /** The original chars behind folded [start] until [endExclusive]. */
    fun originalRange(start: Int, endExclusive: Int): IntRange {
        if (start >= endExclusive || text.isEmpty()) return IntRange.EMPTY
        val from = origins[start]
        val last = origins[endExclusive - 1]
        val to = last + codePointWidth(original, last)
        return from until to
    }

    companion object {
        fun of(original: String): FoldedText = FoldedText(original, fold(original, equate = true, null), equate = true)

        /**
         * The fold without the Chinese and punctuation pairs: what Android's Inbox index has its words stored in
         * (`InboxWords.document`). Both sides of that search must stay on it until the index is rebuilt.
         */
        internal fun ofIndexed(original: String): FoldedText =
            FoldedText(original, fold(original, equate = false, null), equate = false)

        /** The folded text; [origins], when given, receives each folded char's source index. */
        private fun fold(original: String, equate: Boolean, origins: IntArray?): String {
            val out = StringBuilder(original.length + 8)
            val piece = StringBuilder(8)
            var pendingSpace = false
            var i = 0
            while (i < original.length) {
                val width = codePointWidth(original, i)
                piece.setLength(0)
                foldCodePoint(original, i, width, equate, piece)
                for (ch in piece) {
                    if (ch.isWhitespace()) {
                        pendingSpace = out.isNotEmpty()
                        continue
                    }
                    if (pendingSpace) {
                        origins?.set(out.length, i)
                        out.append(' ')
                        pendingSpace = false
                    }
                    origins?.set(out.length, i)
                    out.append(ch)
                }
                i += width
            }
            return out.toString()
        }

        // Decomposed, so a code point folds the same alone as inside a word: ｶﾞ and ガ both become カ + ゛.
        // Hangul syllables stay whole, or 가 would match inside 각.
        private fun foldCodePoint(source: String, at: Int, width: Int, equate: Boolean, out: StringBuilder) {
            val ch = source[at]
            if (width == 1) {
                val plain = if (equate) equated(ch) else ch
                when {
                    plain == DROPPED -> return
                    plain.code < 0x80 -> {
                        out.append(if (plain in 'A'..'Z') plain + 32 else plain)
                        return
                    }
                    plain != ch -> {
                        out.append(plain)
                        return
                    }
                    ch.code in 0xAC00..0xD7A3 -> {
                        out.append(ch)
                        return
                    }
                    // Unified ideographs have no decomposition and no case.
                    ch.code in 0x4E00..0x9FFF -> {
                        if (equate) HanFold.appendTo(out, ch) else out.append(ch)
                        return
                    }
                }
            }
            val decomposed = normalizeNfkd(source.substring(at, at + width)).lowercase()
            val latin = decomposed.all(::isLatinLike)
            for (c in decomposed) {
                when {
                    latin && c.category == CharCategory.NON_SPACING_MARK -> Unit
                    equate -> HanFold.appendTo(out, unstroked(c))
                    else -> out.append(c)
                }
            }
        }

        // Latin, Greek, Cyrillic and their combining marks: where dropping an accent is what people expect.
        // Kana voicing marks (U+3099, U+309A) are outside it, so が stays apart from か.
        private fun isLatinLike(ch: Char): Boolean = ch.code < 0x0530 || ch.code in 0x1E00..0x1FFF

        /** Letters whose stroke isn't an accent to Unicode, though people type them without it. */
        private fun unstroked(ch: Char): Char = when (ch) {
            'đ' -> 'd'
            'ø' -> 'o'
            'ł' -> 'l'
            'ħ' -> 'h'
            else -> ch
        }

        /** Punctuation typed one way and stored another, as one form; an apostrophe is nothing ([DROPPED]). */
        private fun equated(ch: Char): Char = when (ch) {
            '\'', '’', '‘', '‛', 'ʼ', 'ʻ', '′', '＇', '`', '´' -> DROPPED
            '‐', '‑', '‒', '–', '—', '―', '−' -> '-'
            '“', '”', '„', '‟', '″' -> '"'
            '〜' -> '~'
            '·', '•', '‧', '∙', '⋅', '･' -> '・'
            else -> ch
        }

        private const val DROPPED = '\u0000'
    }
}

/** UTF-16 units of the code point at [index]: 2 for a surrogate pair, else 1 (a lone surrogate is one). */
private fun codePointWidth(text: String, index: Int): Int =
    if (text[index].isHighSurrogate() && index + 1 < text.length && text[index + 1].isLowSurrogate()) 2 else 1

/** Where and how well a query met one field ([source], folded). */
data class FieldMatch(val strength: MatchStrength, val source: FoldedText?, val start: Int = -1, val length: Int = 0) {
    /** The hit's chars in the field's original text; empty without a hit. */
    val originalRange: IntRange
        get() = if (source == null || start < 0) IntRange.EMPTY else source.originalRange(start, start + length)

    companion object {
        val None = FieldMatch(MatchStrength.None, null)
    }
}

/** A query, folded once, matched against many fields. Blank queries match nothing. */
class SearchQuery(raw: String) {
    val folded: String = FoldedText.of(raw).text

    /** The words typed, one space between them: what a row's names are met by (SearchRowMatch.kt). */
    internal val words: String = wordsText(folded)

    internal val wordList: List<String> = words.split(' ')

    val isBlank: Boolean get() = folded.isEmpty()

    fun match(text: String?): FieldMatch {
        if (isBlank || text.isNullOrBlank()) return FieldMatch.None
        val field = FoldedText.of(text)
        val at = locate(field.text, folded)
        return if (at < 0) FieldMatch.None else FieldMatch(strengthAt(field.text, at, folded.length), field, at, folded.length)
    }

    fun score(text: String?, tier: MatchTier): SearchScore = SearchScore(tier, match(text).strength)
}

/** Where [needle] is best met in [haystack] (both folded): its start, else a word's, else anywhere; -1 for nowhere. */
internal fun locate(haystack: String, needle: String): Int {
    var first = -1
    var from = 0
    while (true) {
        val at = haystack.indexOf(needle, from)
        if (at < 0) return first
        from = at + 1
        // A hit that stops inside a decomposed char (か before the ゛ of が) is no hit.
        val end = at + needle.length
        if (end < haystack.length && haystack[end].category == CharCategory.NON_SPACING_MARK) continue
        if (at == 0 || startsWord(haystack, at)) return at
        if (first < 0) first = at
    }
}

/** The strength of a hit [locate] found at [at]. */
internal fun strengthAt(haystack: String, at: Int, length: Int): MatchStrength = when {
    at == 0 && length == haystack.length -> MatchStrength.Exact
    at == 0 -> MatchStrength.Prefix
    startsWord(haystack, at) -> MatchStrength.WordPrefix
    else -> MatchStrength.Contains
}

private fun startsWord(text: String, at: Int): Boolean = !text[at - 1].isLetterOrDigit() && text[at].isLetterOrDigit()

/** A piece of text to show for a hit: the text and, inside it, the chars to highlight (inclusive UTF-16 indexes). */
data class SearchFragment(val text: String, val highlight: IntRange)

/**
 * The part of [match]'s field worth showing: the hit with a little before it, up to [maxChars],
 * line breaks as spaces, an ellipsis where text was cut. The whole text when it fits.
 *
 * A cut never falls inside a surrogate pair (an emoji is two UTF-16 units): a cut that would is moved
 * inward to the whole code point, so the text stays within [maxChars] and the highlight, which always
 * covers whole code points, stays intact. (Android before parity p3 could start a fragment on the
 * pair's second half; fixed on purpose here, docs/search.md.)
 */
fun SearchQuery.fragment(match: FieldMatch, maxChars: Int = FRAGMENT_MAX_CHARS): SearchFragment? {
    val original = match.source?.original ?: return null
    val flat = original.map { if (it == '\n' || it == '\r' || it == '\t') ' ' else it }.joinToString("")
    val hit = match.originalRange
    if (flat.length <= maxChars || hit.isEmpty()) {
        var keep = minOf(maxChars, flat.length)
        if (keep in 1 until flat.length && flat[keep - 1].isHighSurrogate() && flat[keep].isLowSurrogate()) keep--
        val text = flat.take(keep).trimEnd()
        val cut = if (flat.length > maxChars) "$text…" else text
        return SearchFragment(cut, if (hit.last < text.length) hit else IntRange.EMPTY)
    }
    var start = (hit.first - FRAGMENT_LEAD_CHARS).coerceAtLeast(0)
    if (start > 0 && flat[start].isLowSurrogate()) start--
    var end = (start + maxChars).coerceAtMost(flat.length)
    if (end < flat.length && flat[end - 1].isHighSurrogate()) end--
    if (end - start < maxChars) start = (end - maxChars).coerceAtLeast(0)
    // Pulled back from the end, the start can land on a pair's second half: step in past it. The hit
    // starts on a whole code point after it, so it stays whole.
    if (start > 0 && flat[start].isLowSurrogate() && flat[start - 1].isHighSurrogate()) start++
    val lead = if (start > 0) "…" else ""
    val tail = if (end < flat.length) "…" else ""
    val body = flat.substring(start, end).trim()
    val trimmedLead = flat.substring(start, end).length - flat.substring(start, end).trimStart().length
    val offset = lead.length - start - trimmedLead
    val from = (hit.first + offset).coerceAtLeast(lead.length)
    val to = (hit.last + offset).coerceAtMost(lead.length + body.length - 1)
    return SearchFragment(lead + body + tail, if (from <= to) from..to else IntRange.EMPTY)
}

/** A fragment's longest text, ellipses aside: about two lines in a result row. */
const val FRAGMENT_MAX_CHARS = 80

/** How much text a fragment keeps before its hit. */
private const val FRAGMENT_LEAD_CHARS = 24
