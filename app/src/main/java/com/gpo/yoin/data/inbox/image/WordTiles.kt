package com.gpo.yoin.data.inbox.image

import android.icu.text.BreakIterator
import java.util.Locale

/**
 * One tile of 大爆炸 (Big Bang, after Smartisan's): a word of the text read off a picture, [start]..[end] in it.
 * [line] is the line it is on.
 */
data class WordTile(val index: Int, val text: String, val start: Int, val end: Int, val line: Int)

/**
 * Splits read text into word tiles with the platform's ICU word breaker ([BreakIterator.getWordInstance]: it knows
 * Chinese and Japanese words from its dictionaries), line by line in that line's language. Spaces and marks are
 * left out, and so is noise no one searches for ([ImageNoise]: counts, times, 赞 / 评论). [characters] is 逐字:
 * one tile per Chinese or Japanese character (a Latin word stays whole), for when the breaker cut a name wrong.
 */
object WordTiles {

    fun words(text: String, characters: Boolean = false): List<WordTile> {
        val tiles = ArrayList<WordTile>()
        var lineStart = 0
        text.split('\n').forEachIndexed { lineIndex, line ->
            val pieces = if (characters) characterPieces(line) else wordPieces(line)
            pieces.forEach { (s, e) ->
                val word = line.substring(s, e)
                if (keep(word, characters)) tiles += WordTile(tiles.size, word, lineStart + s, lineStart + e, lineIndex)
            }
            lineStart += line.length + 1
        }
        return tiles
    }

    /** The words a line is made of, by the ICU breaker in the line's language. */
    private fun wordPieces(line: String): List<Pair<Int, Int>> {
        val breaker = BreakIterator.getWordInstance(localeOf(line))
        breaker.setText(line)
        val pieces = ArrayList<Pair<Int, Int>>()
        var start = breaker.first()
        var end = breaker.next()
        while (end != BreakIterator.DONE) {
            if (start < end) pieces += start to end
            start = end
            end = breaker.next()
        }
        return pieces
    }

    /** 逐字: each Chinese or Japanese character alone; a run of Latin letters or digits as one. */
    private fun characterPieces(line: String): List<Pair<Int, Int>> {
        val pieces = ArrayList<Pair<Int, Int>>()
        var i = 0
        while (i < line.length) {
            val c = line.codePointAt(i)
            val n = Character.charCount(c)
            if (isLatinOrDigit(c)) {
                var j = i + n
                while (j < line.length && isLatinOrDigit(line.codePointAt(j))) j += Character.charCount(line.codePointAt(j))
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
        (Character.isLetterOrDigit(c) && Character.UnicodeScript.of(c) == Character.UnicodeScript.LATIN) || Character.isDigit(c)

    private fun keep(word: String, characters: Boolean): Boolean {
        val t = word.trim()
        if (t.isEmpty() || t.none(Char::isLetterOrDigit)) return false
        // A lone character is a word in Chinese and Japanese ("的" aside, it may be a name's part): kept; noise isn't.
        if (t.length == 1) return characters || Character.isLetter(t[0]) && !t[0].isLatinLetter()
        return !ImageNoise.isNoise(t)
    }

    private fun Char.isLatinLetter(): Boolean = this in 'a'..'z' || this in 'A'..'Z'

    /** Japanese when the line has kana, Chinese when it has Chinese characters, else the root (spaces split it). */
    fun localeOf(line: String): Locale = when {
        OcrMerge.hasKana(line) -> Locale.JAPANESE
        line.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN } -> Locale.SIMPLIFIED_CHINESE
        else -> Locale.ROOT
    }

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

    private fun Char.isAsciiWord(): Boolean = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'

    /** The tiles from [from] to [to] (either order): a drag across them. */
    fun range(from: Int, to: Int): Set<Int> = (minOf(from, to)..maxOf(from, to)).toSet()
}
