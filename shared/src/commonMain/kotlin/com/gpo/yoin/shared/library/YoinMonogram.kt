package com.gpo.yoin.shared.library

import com.gpo.yoin.shared.inbox.image.isLetterOrDigitCodePoint

/**
 * The one letter that stands for a name: an account's avatar (Android AccountIdentity.kt, iOS AccountIdentity.swift)
 * and the cover of a playlist with no artwork (LetterCover on each platform), so a name reads the same everywhere.
 */
object YoinMonogram {
    /**
     * The first letter or digit of [title] (so "@home" → "H", "陈" → "陈"), title-cased one code point to one. A
     * leading [serviceName] is skipped ("Spotify · 31x…" → "3"), so unnamed accounts don't all read the service's
     * initial. Empty when there is none (e.g. only emoji).
     */
    fun of(title: String, serviceName: String? = null): String {
        val name = serviceName
            ?.takeIf { title.startsWith(it, ignoreCase = true) && title.length > it.length }
            ?.let { title.substring(it.length) }
            ?.takeIf { rest -> rest.any(Char::isLetterOrDigit) }
            ?: title
        var index = 0
        while (index < name.length) {
            val high = name[index]
            val low = name.getOrNull(index + 1)
            if (high.isHighSurrogate() && low?.isLowSurrogate() == true) {
                val codePoint = 0x10000 + ((high.code - 0xD800) shl 10) + (low.code - 0xDC00)
                // Past the BMP every letter's title case is its upper case, one code point to one.
                if (isLetterOrDigitCodePoint(codePoint)) return name.substring(index, index + 2).uppercase()
                index += 2
            } else {
                if (isLetterOrDigitCodePoint(high.code)) return high.titlecaseChar().toString()
                index++
            }
        }
        return ""
    }
}
