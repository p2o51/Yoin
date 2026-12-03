package com.gpo.yoin.data.shareelsewhere

import com.gpo.yoin.shared.openin.YoinMusicLinkService

/**
 * Which services the panel searches: the ones on in Settings › Smart assist › Music links (owner 2026-12-02: all on
 * by default). A service that is off is neither shown nor asked.
 */
fun interface LinkServiceSwitches {
    fun enabled(): Set<YoinMusicLinkService>

    companion object {
        val AllOn = LinkServiceSwitches { YoinMusicLinkService.entries.toSet() }
    }
}
