package com.gpo.yoin.shared.search

/*
 * How a query meets a result row of several names: a song's title, artist and album, an album's name and artist.
 * Notes and reviews are not rows: they are met by the whole query as typed ([SearchQuery.match]), so one common
 * word of it doesn't bring up everything written.
 *
 * - A row holds the query when every typed word is somewhere in it, in any order and in any of its names
 *   ("blinding lights weeknd"). Words of up to three letters must start a word ("in" isn't in "blinding");
 *   longer ones, and words in scripts written without spaces, may be anywhere. Punctuation only separates words,
 *   and "&" is "and".
 * - A row is named by the query ([MatchStrength.Exact] on its own name) when the query is its title, or its title
 *   and words of its artist or album. What a title has in brackets or after " - " (Live, Remastered, a subtitle)
 *   may be left out, so an original kept as "Song (Remastered 2011)" is no weaker than a cover called "Song".
 */

/** A name as rows are compared: its words, one space between; the folded text itself when it has none ("!!!"). */
private class RowName(raw: String?) {
    private val folded: String = if (raw.isNullOrBlank()) "" else FoldedText.of(raw).text
    val text: String = wordsText(folded)

    /** [text] without brackets and what follows " - "; the same when nothing is left, or nothing was there. */
    val bare: String by lazy {
        val cut = withoutNotes(folded)
        if (cut.length == folded.length) text else wordsText(cut).ifEmpty { text }
    }
}

/** Whether every word typed is somewhere in [fields] together. */
fun SearchQuery.holds(vararg fields: String?): Boolean =
    !isBlank && names(fields).let { names -> names.any { locate(it.value.text, words) >= 0 } || holdsWords(names) }

/**
 * What to light of this in a row showing [fields], for each of them: the whole query where one of them has it as typed,
 * else every word typed where it is met ("blinding lights weeknd": two in the title, one in the artist).
 */
fun SearchQuery.marks(vararg fields: String?): List<List<IntRange>> {
    if (isBlank) return fields.map { emptyList() }
    val whole = fields.map { match(it).originalRange }
    if (whole.any { !it.isEmpty() }) return whole.map { range -> listOf(range).filterNot(IntRange::isEmpty) }
    val names = names(fields)
    val pieces = wordList.flatMap { word ->
        val cut = if (names.any { holdsWord(it.value.text, word) }) -1 else twoNamesCut(word, names)
        if (cut < 0) listOf(word) else listOf(word.substring(0, cut), word.substring(cut))
    }
    return fields.map { field -> if (field.isNullOrBlank()) emptyList() else wordMarks(FoldedText.of(field), pieces) }
}

/** Where [words] are in [field], best place each; words with nothing but spaces or marks between them are one. */
private fun wordMarks(field: FoldedText, words: List<String>): List<IntRange> {
    val text = field.text
    val met = words.filter { holdsWord(text, it) }
        .map { word -> locate(text, word).let { it to it + word.length } }
        .sortedBy { it.first }
    val joined = mutableListOf<Pair<Int, Int>>()
    met.forEach { (start, end) ->
        val last = joined.lastOrNull()
        if (last != null && (start <= last.second || (last.second until start).none { isWordChar(text[it]) })) {
            joined[joined.lastIndex] = last.first to maxOf(last.second, end)
        } else {
            joined += start to end
        }
    }
    return joined.map { (start, end) -> field.originalRange(start, end) }
}

/** How well this met a row called [name], with [context] (its artist, album, owner) around it. */
fun SearchQuery.scoreRow(name: String?, vararg context: String?): SearchScore {
    if (isBlank) return SearchScore.None
    val title = RowName(name)
    val around = names(context)
    if (isNamed(title, around)) return SearchScore(MatchTier.Primary, MatchStrength.Exact)
    val at = locate(title.text, words)
    if (at >= 0) return SearchScore(MatchTier.Primary, strengthAt(title.text, at, words.length))
    val met = around.maxOfOrNull { name ->
        val start = locate(name.value.text, words)
        if (start < 0) MatchStrength.None else strengthAt(name.value.text, start, words.length)
    } ?: MatchStrength.None
    return when {
        met != MatchStrength.None -> SearchScore(MatchTier.Secondary, met)
        holdsWords(listOf(lazyOf(title))) -> SearchScore(MatchTier.Primary, MatchStrength.Contains)
        holdsWords(listOf(lazyOf(title)) + around) -> SearchScore(MatchTier.Secondary, MatchStrength.Contains)
        else -> SearchScore.None
    }
}

/** Whether this is [name] in full; [name]'s bracketed notes may be missing. */
internal fun SearchQuery.isTitle(name: String?): Boolean = !isBlank && isNamed(RowName(name), emptyList())

/** Whether this is the artist [name] in full, a leading "the" aside ("beatles"). */
internal fun SearchQuery.isArtist(name: String?): Boolean =
    !isBlank && RowName(name).text.removePrefix("the ") == words.removePrefix("the ")

/** Whether [credit] ("Queen & Adam Lambert") has this as one of its names. */
internal fun SearchQuery.isCredited(credit: String?): Boolean = holdsWord(RowName(credit).text, words.removePrefix("the "))

private fun names(fields: Array<out String?>): List<Lazy<RowName>> =
    fields.map { lazy(LazyThreadSafetyMode.NONE) { RowName(it) } }

private fun SearchQuery.isNamed(title: RowName, around: List<Lazy<RowName>>): Boolean =
    title.text == words || title.bare == words ||
        isTitleAndMore(title.text, around) || (title.bare != title.text && isTitleAndMore(title.bare, around))

/** The query is [title] with other words before or after it, all of them in [around]. */
private fun SearchQuery.isTitleAndMore(title: String, around: List<Lazy<RowName>>): Boolean {
    if (title.isEmpty() || around.isEmpty() || title.length >= words.length) return false
    val at = locate(words, title)
    if (at < 0) return false
    val before = words.substring(0, at)
    val after = words.substring(at + title.length)
    // Cut out of a longer word: only where a script without spaces allows it ("周杰伦七里香"), and into two
    // characters or more each side, or it means nothing.
    val left = before.takeLastWhile { it != ' ' }
    val right = after.takeWhile { it != ' ' }
    if (left.isNotEmpty() && !canPart(left, title)) return false
    if (right.isNotEmpty() && !canPart(title, right)) return false
    return (before.split(' ') + after.split(' ')).all { word -> word.isEmpty() || around.any { holdsWord(it.value.text, word) } }
}

private fun canPart(left: String, right: String): Boolean =
    left.length >= 2 && right.length >= 2 && (isUnspaced(left.last()) || isUnspaced(right.first()))

private fun SearchQuery.holdsWords(names: List<Lazy<RowName>>): Boolean = wordList.all { word ->
    names.any { holdsWord(it.value.text, word) } || twoNamesCut(word, names) >= 0
}

/**
 * Where an unspaced word that is two names run together ("周杰伦七里香") parts: two characters or more of each, in
 * different fields; -1 when it isn't.
 */
private fun twoNamesCut(word: String, names: List<Lazy<RowName>>): Int {
    if (names.size < 2 || word.length < 4 || word.none(::isUnspaced)) return -1
    return (2..word.length - 2).firstOrNull { cut ->
        if (word[cut].category == CharCategory.NON_SPACING_MARK) return@firstOrNull false
        val head = word.substring(0, cut)
        val tail = word.substring(cut)
        names.any { a -> holdsWord(a.value.text, head) && names.any { b -> b !== a && holdsWord(b.value.text, tail) } }
    } ?: -1
}

/** Whether [word] is in [text]: where a word starts, or anywhere for a longer word or an unspaced script. */
private fun holdsWord(text: String, word: String): Boolean {
    if (word.isEmpty()) return false
    val at = locate(text, word)
    return at >= 0 && (at == 0 || word.length > SHORT_WORD || isUnspaced(word[0]) || isUnspaced(text[at - 1]) || !isWordChar(text[at - 1]))
}

/** Scripts written without spaces between words: Thai and Lao, and everything from the CJK blocks up. */
private fun isUnspaced(ch: Char): Boolean = ch.code >= 0x2E80 || ch.code in 0x0E00..0x0EFF

/** [folded]'s words with one space between them ("&" is "and"); [folded] itself when it has none. */
internal fun wordsText(folded: String): String {
    if (folded.all { it == ' ' || isWordChar(it) }) return folded.trim()
    val out = StringBuilder(folded.length)
    var gap = false
    for (ch in folded) {
        if (ch == '&') {
            if (out.isNotEmpty()) out.append(' ')
            out.append("and")
            gap = true
            continue
        }
        if (!isWordChar(ch)) {
            gap = out.isNotEmpty()
            continue
        }
        if (gap) out.append(' ')
        gap = false
        out.append(ch)
    }
    return if (out.isEmpty()) folded else out.toString()
}

private fun isWordChar(ch: Char): Boolean =
    ch.isLetterOrDigit() || ch.isSurrogate() || ch.category == CharCategory.NON_SPACING_MARK

/** [folded] without its bracketed parts, up to a " - ". */
private fun withoutNotes(folded: String): String {
    val dash = folded.indexOf(" - ")
    val head = if (dash > 0) folded.substring(0, dash) else folded
    if (head.none { it in OPENING }) return head
    val out = StringBuilder(head.length)
    var depth = 0
    for (ch in head) {
        when {
            ch in OPENING -> depth++
            ch in CLOSING -> if (depth > 0) depth--
            depth == 0 -> out.append(ch)
        }
    }
    return out.toString()
}

private const val OPENING = "([【"
private const val CLOSING = ")]】"

/** Words up to this long are too common inside others to count there. */
private const val SHORT_WORD = 3
