package com.gpo.yoin.ui.nowplaying

import com.gpo.yoin.shared.nowplaying.YoinGeniusLink

/** Where About's 「Genius ↗」 goes (YOI-154), the rule every platform shares; null without a title. */
internal fun geniusSearchUrl(title: String, artist: String?): String? = YoinGeniusLink.searchUrl(title, artist)

/** About's Genius link (tests find it by this tag). */
internal const val AboutGeniusTag = "aboutGenius"
