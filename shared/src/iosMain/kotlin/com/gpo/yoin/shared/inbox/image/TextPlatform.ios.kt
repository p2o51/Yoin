package com.gpo.yoin.shared.inbox.image

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.Foundation.NSCharacterSet
import platform.Foundation.NSMakeRange
import platform.Foundation.NSString
import platform.Foundation.NSStringEnumerationByWords
import platform.Foundation.enumerateSubstringsInRange

// Unicode's script blocks for the three scripts the rules tell apart (Java's table on Android and the JVM).
internal actual fun scriptOf(codePoint: Int): TextScript = when (codePoint) {
    in 0x2E80..0x2FDF, 0x3005, 0x3007, in 0x3021..0x3029, in 0x3038..0x303B, in 0x3400..0x4DBF, in 0x4E00..0x9FFF,
    in 0xF900..0xFAFF, in 0x20000..0x3FFFF,
    -> TextScript.Han
    in 0x1100..0x11FF, in 0x3131..0x318E, in 0xA960..0xA97F, in 0xAC00..0xD7FF, in 0xFFA0..0xFFDC -> TextScript.Hangul
    in 0x41..0x5A, in 0x61..0x7A, 0xAA, 0xBA, in 0xC0..0x24F, in 0x1E00..0x1EFF, in 0xFF21..0xFF3A, in 0xFF41..0xFF5A,
    -> TextScript.Latin
    else -> TextScript.Other
}

// Past the BMP Kotlin/Native has no categories: Foundation's letters (L* and M*) less the marks, and its decimal digits.
internal actual fun isLetterOrDigitCodePoint(codePoint: Int): Boolean {
    if (codePoint < 0x10000) return codePoint.toChar().isLetterOrDigit()
    val c = codePoint.toUInt()
    return NSCharacterSet.decimalDigitCharacterSet.longCharacterIsMember(c) ||
        (NSCharacterSet.letterCharacterSet.longCharacterIsMember(c) && !NSCharacterSet.nonBaseCharacterSet.longCharacterIsMember(c))
}

internal actual fun isDigitCodePoint(codePoint: Int): Boolean = codePoint < 0x10000 && codePoint.toChar().isDigit()

/** Foundation's word enumeration (ICU underneath), in the device's language. */
@OptIn(ExperimentalForeignApi::class)
@Suppress("CAST_NEVER_SUCCEEDS")
actual val platformWordBreaker: WordBreaker = WordBreaker { line, _ ->
    val pieces = ArrayList<Pair<Int, Int>>()
    val text = line as NSString
    text.enumerateSubstringsInRange(NSMakeRange(0u, text.length), NSStringEnumerationByWords) { _, range, _, _ ->
        range.useContents { pieces += location.toInt() to (location + length).toInt() }
    }
    pieces
}
