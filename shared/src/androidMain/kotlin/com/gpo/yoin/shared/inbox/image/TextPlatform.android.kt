package com.gpo.yoin.shared.inbox.image

import android.icu.text.BreakIterator
import java.util.Locale

internal actual fun scriptOf(codePoint: Int): TextScript = when (Character.UnicodeScript.of(codePoint)) {
    Character.UnicodeScript.HAN -> TextScript.Han
    Character.UnicodeScript.HANGUL -> TextScript.Hangul
    Character.UnicodeScript.LATIN -> TextScript.Latin
    else -> TextScript.Other
}

internal actual fun isLetterOrDigitCodePoint(codePoint: Int): Boolean = Character.isLetterOrDigit(codePoint)

internal actual fun isDigitCodePoint(codePoint: Int): Boolean = Character.isDigit(codePoint)

/** ICU's word breaker, in the line's language: what Android's 选词 always cut with. */
actual val platformWordBreaker: WordBreaker = WordBreaker { line, language ->
    val breaker = BreakIterator.getWordInstance(localeOf(language))
    breaker.setText(line)
    val pieces = ArrayList<Pair<Int, Int>>()
    var start = breaker.first()
    var end = breaker.next()
    while (end != BreakIterator.DONE) {
        if (start < end) pieces += start to end
        start = end
        end = breaker.next()
    }
    pieces
}

private fun localeOf(language: String): Locale = when (language) {
    WordTiles.JAPANESE -> Locale.JAPANESE
    WordTiles.CHINESE -> Locale.SIMPLIFIED_CHINESE
    else -> Locale.ROOT
}
