package com.gpo.yoin.shared.nowplaying

import com.gpo.yoin.shared.data.lyrics.urlEncodeForm

/**
 * Where About's 「Genius ↗」 goes (YOI-154): Genius's search for the song, its title (without a trailing
 * "(Remastered)") and first credited artist. Only a link: nothing of what Genius says is fetched or shown in Yoin
 * (its terms forbid that), and no API token, so no exact song page either. Android, iOS and the desktop call this;
 * HarmonyOS has the Dart port (`harmony/lib/nowplaying/about_logic.dart`, `geniusSearchUrl`).
 */
object YoinGeniusLink {
    /** Null without a title. */
    fun searchUrl(title: String, artist: String?): String? {
        val name = withoutTrailingBrackets(title).ifBlank { title.trim() }
        if (name.isEmpty()) return null
        val query = listOfNotNull(name, artistNames(artist).firstOrNull()).joinToString(" ")
        return "https://genius.com/search?q=" + urlEncodeForm(query).replace("+", "%20")
    }

    /** "OK Computer (Remastered) [Deluxe]" → "OK Computer"; a title that is only brackets stays as it is. */
    fun withoutTrailingBrackets(title: String): String {
        var t = title.trim()
        while (true) {
            val stripped = t.replace(TrailingBracket, "")
            if (stripped == t || stripped.isBlank()) break
            t = stripped
        }
        return t
    }

    /** "A, B & C feat. D" → "A", "B", "C", "D", as written. */
    fun artistNames(artistName: String?): List<String> =
        artistName.orEmpty()
            .split(ArtistSeparators)
            .map(String::trim)
            .filter(String::isNotEmpty)

    private val TrailingBracket = Regex("""\s*[(\[（【][^()\[\]（）【】]*[)\]）】]\s*$""")

    private val ArtistSeparators =
        Regex("""\s*(?:,|&|/|、|;|＆|，|\bfeat\.?|\bft\.|\bwith\b|\bx\b)\s*""", RegexOption.IGNORE_CASE)
}
