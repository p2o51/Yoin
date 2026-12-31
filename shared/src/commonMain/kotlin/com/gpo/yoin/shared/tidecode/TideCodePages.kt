package com.gpo.yoin.shared.tidecode

import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.IOException
import kotlinx.serialization.json.JsonObject

/** The Apple Music page of the song or album a tide code names: its [link], and Apple's [resource] of it. */
class TideCodePage(val link: YoinMusicLink, private val attributes: JsonObject, val resource: JsonObject) {
    val title: String get() = attributes.text("name").orEmpty()
    val artist: String? get() = attributes.text("artistName")
}

/**
 * Finds the song or album a read tide code names (YOI-246). A number is one country's: the reader's own store is asked
 * for its counterpart there, then the others for the number itself, so a song the reader's country lacks is still named
 * and looked for in their accounts by its title and artist.
 */
class TideCodePages(
    private val catalog: TideCatalog,
    private val storefront: () -> String,
    /** Off: a code opens nothing. */
    private val enabled: () -> Boolean = { true },
    private val timeoutMs: Long = TIMEOUT_MS,
) {
    /** Null: no store has it. Throws an [IOException] when it couldn't be looked up. */
    suspend fun find(content: TideCodeContent): TideCodePage? {
        if (!enabled()) return null
        val found = withTimeoutOrNull(timeoutMs) { Found(look(content)) } ?: throw IOException("The tide code's look-up took too long")
        return found.page
    }

    private class Found(val page: TideCodePage?)

    private suspend fun look(content: TideCodeContent): TideCodePage? {
        val own = storefront()
        val number = content.number.toString()
        val type = if (content.kind == TideCodeKind.Song) "songs" else "albums"
        page(content.kind, own, catalog.read(listOf(own, type), mapOf("filter[equivalents]" to number)))?.let { return it }
        return (STORES - own).firstNotNullOfOrNull { store ->
            page(content.kind, store, catalog.read(listOf(store, type, number), emptyMap()))
        }
    }

    private fun page(kind: TideCodeKind, store: String, reply: JsonObject?): TideCodePage? {
        val resource = reply?.resources()?.firstOrNull() ?: return null
        val id = resource.text("id") ?: return null
        val attributes = (resource["attributes"] as? JsonObject)?.takeIf { it.text("name") != null } ?: return null
        val linkKind = if (kind == TideCodeKind.Song) YoinMusicLinkKind.Track else YoinMusicLinkKind.Album
        return TideCodePage(YoinMusicLink(YoinMusicLinkService.AppleMusic, linkKind, id, store, url = ""), attributes, resource)
    }

    private companion object {
        const val TIMEOUT_MS = 8_000L

        /** Where cards come from most, the stores whose catalogues differ most from each other. */
        val STORES = listOf("us", "jp", "cn", "tw", "hk", "kr", "gb")
    }
}
