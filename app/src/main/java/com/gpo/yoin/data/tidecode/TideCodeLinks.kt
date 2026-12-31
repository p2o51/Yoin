package com.gpo.yoin.data.tidecode

import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient
import com.gpo.yoin.shared.tidecode.TideCodeContent
import com.gpo.yoin.shared.tidecode.TideCodePages

/** What a read code opens: the item's Apple Music page ([url]), kept as if it had been pasted, and what it names. */
data class TideCodeItem(val url: String, val metadata: MusicLinkMetadata)

/** The song or album a read tide code names (YOI-246; [TideCodePages]), as a music link. */
class TideCodeLinks(
    catalog: AppleMusicApiClient,
    storefront: () -> String,
    /** Settings › Smart assist › Magic links › Apple Music: off, a code opens nothing, as such a link doesn't. */
    enabled: () -> Boolean,
) {
    private val pages = TideCodePages(tideCatalog(catalog), storefront, enabled)

    /** Null: no store has it (or Apple Music's links are off). Throws when it couldn't be looked up. */
    suspend fun find(content: TideCodeContent): TideCodeItem? {
        val page = pages.find(content) ?: return null
        val metadata = MusicLinkMetadata.fromAppleMusicResource(page.link.kind, page.resource) ?: return null
        return TideCodeItem(page.link.canonicalUrl, metadata)
    }
}
