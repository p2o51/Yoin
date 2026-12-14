package com.gpo.yoin.data.source.applemusic

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient
import com.gpo.yoin.data.remote.applemusic.AppleMusicStorefront
import com.gpo.yoin.data.source.SongLinks
import com.gpo.yoin.data.source.TrackNames
import com.gpo.yoin.data.source.WebLinkKind
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * Bounded LRU caches for Apple Music track metadata lookups: English alternate names for
 * non-English storefronts, song -> album/artist navigation links, and public web URLs.
 */
internal class AppleMusicMetadataCache(
    private val providerId: String,
    private val api: AppleMusicApiClient,
    private val nameRegion: () -> AppleMusicNameRegion,
    private val storefront: suspend () -> String,
    private val storefrontDetails: suspend () -> AppleMusicStorefront,
    private val pathFor: suspend (kind: String, mediaId: MediaId?) -> List<String>,
    private val fetchPage: suspend (
        path: List<String>,
        query: Map<String, String>,
        personal: Boolean?,
    ) -> JsonObject,
) {
    /** Catalog id -> English names (null: same as shown or unavailable). */
    private val alternateNamesByCatalogId = object : LinkedHashMap<String, TrackNames?>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TrackNames?>?) =
            size > ALTERNATE_NAMES_MEMORY
    }

    /** Song rawId -> album and artist links. */
    private val linksBySong = object : LinkedHashMap<String, SongLinks>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SongLinks>?) =
            size > ALTERNATE_NAMES_MEMORY
    }

    /** Fetches English (`en-US`) names for a catalog song on non-English storefronts, cached per id. */
    suspend fun alternateNames(trackId: MediaId): TrackNames? {
        if (trackId.provider != MediaId.PROVIDER_APPLE_MUSIC) return null
        val catalogId = trackId.rawId.takeIf { it.isNotEmpty() && it.all(Char::isDigit) } ?: return null
        synchronized(alternateNamesByCatalogId) {
            if (catalogId in alternateNamesByCatalogId) return alternateNamesByCatalogId[catalogId]
        }
        val shop = storefrontDetails()
        if (ENGLISH !in shop.languages) return null
        if (shop.defaultLanguage?.startsWith("en") == true && nameRegion() == AppleMusicNameRegion.Off) return null
        val song = api.resourcePage(
            segments = listOf("v1", "catalog", shop.id, "songs", catalogId),
            personal = false,
            query = mapOf("l" to ENGLISH),
        )["data"]?.jsonArray?.firstOrNull()?.jsonObject?.get("attributes") as? JsonObject
        val title = (song?.get("name") as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val artist = (song?.get("artistName") as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val names = TrackNames(title, artist).takeIf { title.isNotEmpty() && artist.isNotEmpty() }
        synchronized(alternateNamesByCatalogId) { alternateNamesByCatalogId[catalogId] = names }
        return names
    }

    /** Cached album and artist relationships for [trackId] (catalog or library). */
    suspend fun songLinks(trackId: MediaId): SongLinks? {
        if (trackId.provider != providerId || trackId.rawId.removePrefix("library:").isBlank()) return null
        val key = trackId.rawId
        synchronized(linksBySong) {
            linksBySong[key]?.let { return it }
        }
        val song = fetchPage(pathFor("songs", trackId), mapOf("include" to "albums,artists"), null)
            .resources().firstOrNull()
        fun first(relation: String) =
            song?.related(relation)?.firstOrNull()?.takeIf { it.text("id") != null }?.mediaId()
        val links = SongLinks(albumId = first("albums"), artistId = first("artists"))
        synchronized(linksBySong) { linksBySong[key] = links }
        return links
    }

    /** Public `music.apple.com` link for catalog ids (digits or `pl.` curated playlists). */
    suspend fun webUrl(kind: WebLinkKind, id: MediaId): String? {
        if (id.provider != MediaId.PROVIDER_APPLE_MUSIC) return null
        val rawId = id.rawId
        val catalog = rawId.all(Char::isDigit) || (kind == WebLinkKind.Playlist && rawId.startsWith("pl."))
        if (rawId.isBlank() || !catalog) return null
        val shop = runSuspendCatching { storefront() }.getOrNull() ?: return null
        // Apple's web pages call songs "song" (music.apple.com/us/song/<id>); WebLinkKind.Track's
        // "track" is Spotify's word.
        val path = if (kind == WebLinkKind.Track) "song" else kind.path
        return "https://music.apple.com/$shop/$path/$rawId"
    }

    companion object {
        private const val ENGLISH = "en-US"
        private const val ALTERNATE_NAMES_MEMORY = 256
    }
}
