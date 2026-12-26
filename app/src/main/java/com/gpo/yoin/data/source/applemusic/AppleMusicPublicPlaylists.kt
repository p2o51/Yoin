package com.gpo.yoin.data.source.applemusic

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiException
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiFailure
import com.gpo.yoin.shared.openin.YoinMusicLink
import kotlinx.serialization.json.JsonObject

/**
 * An Apple Music playlist read whole from the public catalogue, with no account: [api] carries Yoin's developer token
 * only, as [com.gpo.yoin.data.openin.MusicLinkResolver] reads its title. A listener's personal mix (`pl.pm-`) is no
 * part of that catalogue.
 */
class AppleMusicPublicPlaylists(private val api: AppleMusicApiClient) {

    /** Null when no storefront asked has it; throws when it can't be read now. */
    suspend fun read(link: YoinMusicLink): Playlist? {
        if (link.id.startsWith(PERSONAL_MIX_PREFIX)) return null
        for (storefront in listOfNotNull(link.storefront?.lowercase(), YoinMusicLink.DEFAULT_STOREFRONT).distinct()) {
            try {
                readerIn(storefront).readPlaylistOrCatalog(MediaId(MediaId.PROVIDER_APPLE_MUSIC, link.id))?.let { return it }
            } catch (error: AppleMusicApiException) {
                if (error.failure != AppleMusicApiFailure.Http(404)) throw error
            }
        }
        return null
    }

    private fun readerIn(storefront: String) = AppleMusicPlaylistReader(
        providerId = MediaId.PROVIDER_APPLE_MUSIC,
        storefront = { storefront },
        pathFor = { kind, id -> listOf("v1", "catalog", storefront, kind) + listOfNotNull(id?.rawId) },
        fetchPage = { path, query, _ -> api.resourcePage(path, personal = false, query = query) },
        fetchAll = ::all,
    )

    private suspend fun all(path: List<String>, query: Map<String, String>): List<JsonObject> {
        val result = mutableListOf<JsonObject>()
        val visited = mutableSetOf<String>()
        var next: String? = null
        do {
            val page = api.resourcePage(path, personal = false, query = query, next = next)
            result += page.resources()
            next = page.text("next")
            check(next == null || visited.add(next)) { "Apple Music repeated a pagination link" }
        } while (next != null)
        return result
    }
}
