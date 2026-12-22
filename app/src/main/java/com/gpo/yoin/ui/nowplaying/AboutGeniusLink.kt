package com.gpo.yoin.ui.nowplaying

import com.gpo.yoin.data.integration.neodb.NeoDbVoicesParsing
import java.net.URLEncoder

/**
 * Where About's 「Genius ↗」 goes (YOI-154): Genius's search for the song, its title (without a trailing
 * "(Remastered)") and first credited artist. Only a link: nothing of what Genius says is fetched or shown in Yoin
 * (its terms forbid that), and no API token, so no exact song page either. Null without a title.
 */
internal fun geniusSearchUrl(title: String, artist: String?): String? {
    val name = NeoDbVoicesParsing.withoutTrailingBrackets(title).ifBlank { title.trim() }
    if (name.isEmpty()) return null
    val query = NeoDbVoicesParsing.query(name, NeoDbVoicesParsing.artistNames(artist).firstOrNull())
    return "https://genius.com/search?q=" + URLEncoder.encode(query, "UTF-8").replace("+", "%20")
}

/** About's Genius link (tests find it by this tag). */
internal const val AboutGeniusTag = "aboutGenius"
