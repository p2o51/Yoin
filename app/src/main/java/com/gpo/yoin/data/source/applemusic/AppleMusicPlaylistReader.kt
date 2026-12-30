package com.gpo.yoin.data.source.applemusic

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiException
import com.gpo.yoin.data.remote.applemusic.AppleMusicSong
import com.gpo.yoin.data.source.spotify.MadeForYouPlaylist
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Reads Apple Music library/catalog playlists and personal mixes, remembering each library
 * playlist's catalog fallback (`playParams.globalId`) so library read failures fall back cleanly.
 */
internal class AppleMusicPlaylistReader(
    private val providerId: String,
    private val storefront: suspend () -> String,
    private val pathFor: suspend (kind: String, mediaId: MediaId?) -> List<String>,
    private val fetchPage: suspend (
        path: List<String>,
        query: Map<String, String>,
        personal: Boolean?,
    ) -> JsonObject,
    private val fetchAll: suspend (
        path: List<String>,
        query: Map<String, String>,
    ) -> List<JsonObject>,
    /** A whole library list, in the largest pages Apple gives. */
    private val fetchLibrary: suspend (path: List<String>) -> List<JsonObject> = { path -> fetchAll(path, emptyMap()) },
) {
    private val catalogPlaylists = ConcurrentHashMap<String, CatalogPlaylist>()

    suspend fun getPlaylists(): List<Playlist> =
        fetchLibrary(pathFor("playlists", null)).map(::listedPlaylist)

    /** Whether the library lists the catalog playlist [catalogId] as one of its own (`playParams.globalId`). */
    suspend fun libraryLists(catalogId: String): Boolean =
        fetchLibrary(pathFor("playlists", null)).any { it.catalogId() == catalogId }

    /** Personal mixes (`pl.pm-...`) from `/v1/me/recommendations`, hydrating bare entries from the catalog. */
    suspend fun madeForYou(): List<MadeForYouPlaylist> {
        val listed = AppleMusicCatalogMapper.madeForYouMixes(fetchAll(listOf("v1", "me", "recommendations"), emptyMap()))
        val bare = listed.filter { it.title.isBlank() }.map { it.rawId }
        if (bare.isEmpty()) return listed
        val read = fetchPage(
            listOf("v1", "catalog", storefront(), "playlists"),
            mapOf("ids" to bare.joinToString(",")),
            true,
        ).resources().map(AppleMusicCatalogMapper::madeForYouMix).associateBy { it.rawId }
        return listed.mapNotNull { mix -> if (mix.title.isBlank()) read[mix.rawId] else mix }
            .filter { it.title.isNotBlank() }
    }

    /**
     * Reads a playlist, falling back to its remembered catalog playlist (`playParams.globalId`) when
     * Apple refuses a library playlist read with a non-auth/non-429 error.
     */
    suspend fun readPlaylistOrCatalog(id: MediaId): Playlist? {
        if (!id.rawId.startsWith("library:")) return readPlaylist(id)
        return try {
            readPlaylist(id)
        } catch (failure: AppleMusicApiException) {
            if (failure.failsCatalogToo()) throw failure
            val catalog = catalogPlaylists[id.rawId] ?: throw failure
            val read = try {
                readPlaylist(MediaId(providerId, catalog.catalogId))
            } catch (fallbackFailure: Exception) {
                if (fallbackFailure is CancellationException) throw fallbackFailure
                failure.addSuppressed(fallbackFailure)
                throw failure
            } ?: throw failure
            catalog.listed.copy(
                coverArt = catalog.listed.coverArt ?: read.coverArt,
                comment = catalog.listed.comment ?: read.comment,
                tracks = read.tracks,
                unreadable = read.unreadable,
                songCount = read.songCount,
                durationSec = read.durationSec,
            )
        }
    }

    fun listedPlaylist(resource: JsonObject): Playlist {
        val playlist = AppleMusicCatalogMapper.playlist(resource)
        if (resource.text("type") == "library-playlists") {
            val catalogId = resource.catalogId()
            if (catalogId != null && catalogId.startsWith("pl.")) {
                catalogPlaylists[playlist.id.rawId] = CatalogPlaylist(catalogId, playlist)
            }
        }
        return playlist
    }

    private suspend fun readPlaylist(id: MediaId): Playlist? {
        val path = pathFor("playlists", id)
        val resource = fetchPage(path, emptyMap(), null).resources().firstOrNull() ?: return null
        val playlist = listedPlaylist(resource)
        val entries = readEntries(id, path + "tracks")
        val tracks = entries.filter { it.text("type") in SONG_TYPES }.map { entry ->
            val song = AppleMusicSong.fromJson(entry)
            song.copy(albumId = song.albumId ?: entry.albumInUrl()).toTrack()
        }
        return playlist.copy(
            tracks = tracks,
            unreadable = entries.unreadableEntries(),
            songCount = tracks.size,
            durationSec = tracks.sumOf { it.durationSec ?: 0 },
        )
    }

    /**
     * A catalog tracklist is asked for with its artists only: Apple answers 500/504 when songs' albums are included
     * as well (seen 2026-12-26 on every playlist tried), and each song's `url` names its album. When the artists are
     * refused too, and always for personal mixes, it is read bare: rows without artist links, but never no playlist.
     */
    private suspend fun readEntries(id: MediaId, path: List<String>): List<JsonObject> = when {
        id.rawId.startsWith("library:") -> fetchAll(path, mapOf("include" to "catalog"))
        id.rawId.startsWith(PERSONAL_MIX_PREFIX) -> fetchAll(path, emptyMap())
        else -> try {
            fetchAll(path, mapOf("include" to "artists"))
        } catch (error: AppleMusicApiException) {
            if (!error.mayRefuseInclude()) throw error
            fetchAll(path, emptyMap())
        }
    }

    /** The album in a catalog song's `url` (`…/album/{name}/{album id}?i={song id}`). */
    private fun JsonObject.albumInUrl(): MediaId? {
        if (text("type") != "songs") return null
        val url = attributes().text("url")?.toHttpUrlOrNull() ?: return null
        if ("album" !in url.pathSegments || url.queryParameter("i") == null) return null
        return url.pathSegments.last().takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
            ?.let { MediaId(providerId, it) }
    }

    private fun JsonObject.catalogId(): String? = (attributes()["playParams"] as? JsonObject)?.text("globalId")

    private data class CatalogPlaylist(val catalogId: String, val listed: Playlist)
}
