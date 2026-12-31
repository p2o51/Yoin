package com.gpo.yoin.data.tidecode

import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiException
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiFailure
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.shared.tidecode.TideCodeContent
import com.gpo.yoin.shared.tidecode.TideCodeKind
import java.io.IOException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** What a read code opens: the item's Apple Music page ([url]), kept as if it had been pasted, and what it names. */
data class TideCodeItem(val url: String, val metadata: MusicLinkMetadata)

/**
 * Finds the song or album a read tide code names (YOI-246). A number is one country's: the reader's own store is asked
 * for its counterpart there, then the others for the number itself, so a song the reader's country lacks is still named
 * and looked for in their accounts by its title and artist.
 */
class TideCodeLinks(
    private val catalog: AppleMusicApiClient,
    private val storefront: () -> String,
    /** Settings › Smart assist › Magic links › Apple Music: off, a code opens nothing, as such a link doesn't. */
    private val enabled: () -> Boolean,
    private val timeoutMs: Long = TIMEOUT_MS,
) {
    /** Null: no store has it (or Apple Music's links are off). Throws when it couldn't be looked up. */
    suspend fun find(content: TideCodeContent): TideCodeItem? {
        if (!enabled()) return null
        val found = withTimeoutOrNull(timeoutMs) { Found(look(content)) } ?: throw IOException("The tide code's look-up took too long")
        return found.item
    }

    private class Found(val item: TideCodeItem?)

    private suspend fun look(content: TideCodeContent): TideCodeItem? {
        val own = storefront()
        val number = content.number.toString()
        val type = if (content.kind == TideCodeKind.Song) "songs" else "albums"
        orNullWithoutStore {
            catalog.resourcePage(listOf("v1", "catalog", own, type), personal = false, query = mapOf("filter[equivalents]" to number))
        }?.let { item(content.kind, own, it) }?.let { return it }
        return (STORES - own).firstNotNullOfOrNull { store ->
            orNullWithoutStore { catalog.resourcePage(listOf("v1", "catalog", store, type, number), personal = false) }
                ?.let { item(content.kind, store, it) }
        }
    }

    private fun item(kind: TideCodeKind, store: String, page: JsonObject): TideCodeItem? {
        val resource = (page["data"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val id = (resource["id"] as? JsonPrimitive)?.contentOrNull ?: return null
        val linkKind = if (kind == TideCodeKind.Song) YoinMusicLinkKind.Track else YoinMusicLinkKind.Album
        val metadata = MusicLinkMetadata.fromAppleMusicResource(linkKind, resource)?.takeUnless { it.isEmpty } ?: return null
        return TideCodeItem(YoinMusicLink(YoinMusicLinkService.AppleMusic, linkKind, id, store, url = "").canonicalUrl, metadata)
    }

    private companion object {
        const val TIMEOUT_MS = 8_000L

        /** Where cards come from most, the stores whose catalogues differ most from each other. */
        val STORES = listOf("us", "jp", "cn", "tw", "hk", "kr", "gb")
    }
}

/** [read], or null where Apple has no such store (400) or item (404). Being offline or refused still throws. */
internal suspend fun <T> orNullWithoutStore(read: suspend () -> T): T? = try {
    read()
} catch (error: AppleMusicApiException) {
    val status = (error.failure as? AppleMusicApiFailure.Http)?.status
    if (status != 400 && status != 404) throw error
    null
}
