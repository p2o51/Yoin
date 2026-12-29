package com.gpo.yoin.shared.inbox.image

import kotlin.math.abs

/**
 * One tile of 大爆炸 (Big Bang, after Smartisan's): a word of the text read off a picture, [start]..[end] in it.
 * [line] is the line it is on.
 */
data class WordTile(val index: Int, val text: String, val start: Int, val end: Int, val line: Int)

/**
 * Where a word breaker cuts [line], written in [language] (a BCP 47 tag from [WordTiles.languageOf]; "" for none):
 * each word's start..end, spaces and marks included as pieces of their own.
 */
fun interface WordBreaker {
    fun pieces(line: String, language: String): List<Pair<Int, Int>>
}

/**
 * Splits read text into word tiles with a word breaker ([platformWordBreaker] by default: on Android ICU's
 * BreakIterator, which knows Chinese and Japanese words from its dictionaries), line by line in that line's language.
 * Spaces and marks are left out, and so is noise no one searches for ([ImageNoise]: counts, times, 赞 / 评论).
 * [characters] is 逐字: one tile per Chinese or Japanese character (a Latin word stays whole), for when the breaker
 * cut a name wrong. Android's 选词, moved here so the desktop lays out the same tiles.
 */
object WordTiles {

    fun words(text: String, characters: Boolean = false, breaker: WordBreaker = platformWordBreaker): List<WordTile> {
        val tiles = ArrayList<WordTile>()
        var lineStart = 0
        text.split('\n').forEachIndexed { lineIndex, line ->
            val pieces = if (characters) characterPieces(line) else breaker.pieces(line, languageOf(line))
            pieces.forEach { (s, e) ->
                val word = line.substring(s, e)
                if (keep(word, characters)) tiles += WordTile(tiles.size, word, lineStart + s, lineStart + e, lineIndex)
            }
            lineStart += line.length + 1
        }
        return tiles
    }

    /** 逐字: each Chinese or Japanese character alone; a run of Latin letters or digits as one. */
    private fun characterPieces(line: String): List<Pair<Int, Int>> {
        val pieces = ArrayList<Pair<Int, Int>>()
        var i = 0
        while (i < line.length) {
            val c = codePointAt(line, i)
            val n = charCount(c)
            if (isLatinOrDigit(c)) {
                var j = i + n
                while (j < line.length && isLatinOrDigit(codePointAt(line, j))) j += charCount(codePointAt(line, j))
                pieces += i to j
                i = j
            } else {
                pieces += i to i + n
                i += n
            }
        }
        return pieces
    }

    private fun isLatinOrDigit(c: Int): Boolean =
        (isLetterOrDigitCodePoint(c) && scriptOf(c) == TextScript.Latin) || isDigitCodePoint(c)

    private fun keep(word: String, characters: Boolean): Boolean {
        val t = word.trim()
        if (t.isEmpty() || t.none(Char::isLetterOrDigit)) return false
        // A lone character is a word in Chinese and Japanese ("的" aside, it may be a name's part): kept; noise isn't.
        if (t.length == 1) return characters || t[0].isLetter() && !t[0].isLatinLetter()
        return !ImageNoise.isNoise(t)
    }

    private fun Char.isLatinLetter(): Boolean = this in 'a'..'z' || this in 'A'..'Z'

    /**
     * Japanese ("ja") when the line has kana, Chinese ("zh-CN") when it has Chinese characters, else none ("": the
     * root, where spaces split it).
     */
    fun languageOf(line: String): String = when {
        OcrMerge.hasKana(line) -> JAPANESE
        line.any { scriptOf(it.code) == TextScript.Han } -> CHINESE
        else -> ROOT
    }

    const val JAPANESE = "ja"
    const val CHINESE = "zh-CN"
    const val ROOT = ""

    /** The code point at [i] in [text] (a surrogate pair read as one). */
    private fun codePointAt(text: String, i: Int): Int {
        val high = text[i]
        if (high.isHighSurrogate() && i + 1 < text.length) {
            val low = text[i + 1]
            if (low.isLowSurrogate()) return ((high.code - 0xD800) shl 10) + (low.code - 0xDC00) + 0x10000
        }
        return high.code
    }

    private fun charCount(codePoint: Int): Int = if (codePoint >= 0x10000) 2 else 1

    /**
     * The picked tiles as one search: in reading order; tiles next to each other in the text joined as they were
     * written (no space between Chinese or Japanese words, a space where the text had one), others with a space.
     * A drag across neighbours ([range]) is how over-split kana come back together.
     */
    fun join(text: String, tiles: List<WordTile>, picked: Set<Int>): String {
        val chosen = tiles.filter { it.index in picked }.sortedBy { it.start }
        val out = StringBuilder()
        chosen.forEachIndexed { i, tile ->
            if (i > 0) {
                val prev = chosen[i - 1]
                val neighbours = tile.index == prev.index + 1
                val gap = text.substring(prev.end, tile.start)
                when {
                    neighbours && gap.isEmpty() -> Unit
                    neighbours && gap.isBlank() && gap.contains('\n') && !(prev.text.last().isAsciiWord() && tile.text.first().isAsciiWord()) -> Unit
                    else -> out.append(' ')
                }
            }
            out.append(tile.text)
        }
        return out.toString().trim()
    }

    /**
     * Whether the words [above], picked in one line, go on with those picked in the next, [below]: nothing but the line's
     * end stands between them, and it is running text — a bracket still open, or a line that is full while not both are
     * picked whole. A title over its artist isn't: those are two names.
     */
    fun goesOn(lines: List<OcrLine>, text: String, tiles: List<WordTile>, above: Set<Int>, below: Set<Int>): Boolean {
        val last = tiles.filter { it.index in above }.maxByOrNull { it.start } ?: return false
        val first = tiles.filter { it.index in below }.minByOrNull { it.start } ?: return false
        val a = lines.getOrNull(last.line) ?: return false
        val b = lines.getOrNull(first.line) ?: return false
        if (first.index != last.index + 1 || first.line != last.line + 1 || last.text.last().isAsciiWord() && first.text.first().isAsciiWord()) return false
        if (text.substring(last.end, first.start).any { !it.isWhitespace() }) return false
        if (abs(a.height - b.height) > minOf(a.height, b.height) / 4) return false
        val open = a.text.indexOfLast { it in OPEN }
        if (open >= 0 && a.text.indexOfLast { it in CLOSE } < open) return true
        val whole = tiles.none { it.line == last.line && it.index !in above || it.line == first.line && it.index !in below }
        return !whole && a.right >= lines.maxOf { it.right } - 2 * a.height
    }

    private const val OPEN = "《「『“〈【（("
    private const val CLOSE = "》」』”〉】）)"

    private fun Char.isAsciiWord(): Boolean = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'

    /** The tiles from [from] to [to] (either order): a drag across them. */
    fun range(from: Int, to: Int): Set<Int> = (minOf(from, to)..maxOf(from, to)).toSet()
}
