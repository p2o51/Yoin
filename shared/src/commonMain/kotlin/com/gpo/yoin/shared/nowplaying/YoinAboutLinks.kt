package com.gpo.yoin.shared.nowplaying

import com.gpo.yoin.shared.data.lyrics.urlEncodeForm

/** One site About links to: [id] for tags and tests, [name] as shown (each platform draws the ↗ after it). */
data class YoinAboutLink(val id: String, val name: String, val url: String)

/**
 * The links at the end of a song's 关于 paragraph (YOI-154, YOI-169), in the order shown: Genius, Wikipedia,
 * WhoSampled. Each opens the site's own search in the browser; nothing of theirs is fetched or shown in Yoin.
 * A fourth site needs the row's menu first (at most three stand in the row, 51 2026-12-22). HarmonyOS has the Dart
 * port (`harmony/lib/nowplaying/about_logic.dart`, `aboutLinks`).
 */
object YoinAboutLinks {
    const val GENIUS = "genius"
    const val WIKIPEDIA = "wikipedia"
    const val WHO_SAMPLED = "whosampled"

    /** [language] is the app's, as "en" or "zh-CN". Empty without a title. */
    fun forSong(title: String, artist: String?, language: String): List<YoinAboutLink> {
        val genius = YoinGeniusLink.searchUrl(title, artist) ?: return emptyList()
        val name = YoinGeniusLink.withoutTrailingBrackets(title).ifBlank { title.trim() }
        val by = YoinGeniusLink.artistNames(artist).firstOrNull()
        val chineseApp = language.lowercase().startsWith("zh")
        return listOf(
            YoinAboutLink(GENIUS, "Genius", genius),
            YoinAboutLink(
                WIKIPEDIA,
                if (chineseApp) "维基百科" else "Wikipedia",
                // A song written in Chinese is on the Chinese Wikipedia, whatever the app speaks; the rest are
                // looked up in the app's language.
                "https://${if (chineseApp || isChineseSong(name, by)) "zh" else "en"}.wikipedia.org/w/index.php?search=" +
                    encode(listOfNotNull(name, by).joinToString(" ")),
            ),
            YoinAboutLink(
                WHO_SAMPLED,
                "WhoSampled",
                // It lists most Chinese, Japanese and Korean artists under Latin names, so the title alone. Chinese
                // songs are found, though not every one is there (51 tried 「晴天」, 2026-12-27).
                "https://www.whosampled.com/search/?q=" +
                    encode(listOfNotNull(name, by?.takeUnless { it.any(::isEastAsian) }).joinToString(" ")),
            ),
        )
    }

    /** The title has Chinese characters, and neither it nor the artist any kana or hangul. */
    private fun isChineseSong(title: String, artist: String?): Boolean =
        title.any(::isHan) && (title + artist.orEmpty()).none { isEastAsian(it) && !isHan(it) }

    private fun isHan(c: Char) = c in '\u3400'..'\u4DBF' || c in '\u4E00'..'\u9FFF'

    private fun isEastAsian(c: Char) = isHan(c) || c in '\u3041'..'\u30FF' || c in '\uAC00'..'\uD7A3'

    private fun encode(query: String) = urlEncodeForm(query).replace("+", "%20")
}
