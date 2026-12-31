package com.gpo.yoin.data.remote.applemusic

import com.gpo.yoin.data.model.ContentRating
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Keeps library identity separate; imported songs may have no catalog counterpart. */
data class AppleMusicSong(
    val resourceId: String,
    val libraryId: String?,
    val catalogId: String?,
    val title: String?,
    val artist: String?,
    val album: String?,
    val durationMs: Int?,
    val artworkTemplate: String?,
    val trackNumber: Int?,
    val albumId: MediaId? = null,
    val artistId: MediaId? = null,
    /**
     * A library song whose `catalog` relationship Apple answered with no catalog song while its
     * play parameters still name a catalog id: the storefront has none for it (a song since
     * pulled, or one from another storefront). MusicKit drops such an id from a queue without a
     * word, so a start index past it lands that many songs further on. An import, which names no
     * catalog id, is never this. A catalog song Apple lists but doesn't stream yet ([isUnreleased])
     * is this too.
     */
    val catalogUnavailable: Boolean = false,
    /**
     * A catalog song that came with its own `library` relationship (the request included it), so
     * [libraryId] says whether it is in the user's library: present, it is; absent, it isn't.
     */
    val libraryChecked: Boolean = false,
    /** A catalog song's ISRC, upper case; library songs carry none. */
    val isrc: String? = null,
    /** The song's first genre (`genreNames`), as its storefront names it. */
    val genre: String? = null,
    /** `contentRating` ("explicit" / "clean"); a library song without one takes its catalog song's. */
    val contentRating: ContentRating? = null,
    /** A catalog song's `releaseDate`: "2018-02-01", or the year alone. */
    val releaseDate: String? = null,
) {
    fun toTrack(): Track = Track(
        id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, catalogId ?: "library:$resourceId"),
        title = title,
        artist = artist,
        artistId = artistId,
        album = album,
        albumId = albumId,
        coverArt = artworkTemplate?.replace("{w}", "600")?.replace("{h}", "600")
            ?.let(CoverRef::Url),
        durationSec = durationMs?.div(1000),
        trackNumber = trackNumber,
        year = null,
        genre = genre,
        userRating = null,
        // Library membership is deliberately not represented as favorite/heart.
        extras = buildMap {
            libraryId?.let { put(EXTRA_LIBRARY_ID, it) }
            catalogId?.let { put(EXTRA_CATALOG_ID, it) }
            if (catalogUnavailable) put(EXTRA_CATALOG_UNAVAILABLE, "true")
            if (libraryChecked) put(EXTRA_LIBRARY_CHECKED, "true")
            isrc?.let { put(Track.EXTRA_ISRC, it) }
        },
        contentRating = contentRating
    )

    companion object {
        const val EXTRA_LIBRARY_ID = "appleMusicLibraryId"
        const val EXTRA_CATALOG_ID = "appleMusicCatalogId"

        /** [catalogUnavailable]: the song can't play, though its catalog id still names it. */
        const val EXTRA_CATALOG_UNAVAILABLE = Track.EXTRA_CATALOG_UNAVAILABLE

        /**
         * "true" when the album load confirmed the row's library membership (the song's own `library`
         * relationship, or the user's copy of the album), so a missing library id means "not added".
         * "false" when the load could ask but nothing answered for the row: unknown, not "not added".
         * Absent from rows loaded without the user's library (and from albums cached before it was).
         */
        const val EXTRA_LIBRARY_CHECKED = "appleMusicLibraryChecked"

        fun fromJson(resource: JsonObject): AppleMusicSong {
            val id = requireNotNull(resource.string("id"))
            val type = resource.string("type")
            require(type == "songs" || type == "library-songs") { "Expected an Apple Music song" }
            val attributes = resource["attributes"]?.jsonObject
            // There only when the request included it, and then empty when Apple has no catalog song.
            val catalogRelationship = resource["relationships"]?.jsonObject?.get("catalog")?.jsonObject
                ?.get("data") as? JsonArray
            val catalog = catalogRelationship?.firstOrNull()?.jsonObject
            val libraryRelationship = resource["relationships"]?.jsonObject?.get("library")?.jsonObject
                ?.get("data") as? JsonArray
            val library = libraryRelationship?.firstOrNull()?.jsonObject
            val catalogId = if (type == "songs") {
                id
            } else {
                catalog?.string("id")
                    ?: attributes?.get("playParams")?.jsonObject?.string("catalogId")
            }
            return AppleMusicSong(
                resourceId = id,
                libraryId = if (type == "library-songs") id else {
                    library?.takeIf { it.string("type") == "library-songs" }?.string("id")
                },
                catalogId = catalogId,
                title = attributes?.string("name"),
                artist = attributes?.string("artistName"),
                album = attributes?.string("albumName"),
                durationMs = attributes?.get("durationInMillis")?.jsonPrimitive?.intOrNull,
                artworkTemplate = attributes?.get("artwork")?.jsonObject?.string("url"),
                trackNumber = attributes?.get("trackNumber")?.jsonPrimitive?.intOrNull,
                albumId = relatedId(resource, "albums") ?: catalog?.let { relatedId(it, "albums") },
                artistId = relatedId(resource, "artists") ?: catalog?.let { relatedId(it, "artists") },
                // An import answers the relationship empty as well, but names no catalog id: it stays an import.
                catalogUnavailable = type == "library-songs" && catalogRelationship?.isEmpty() == true &&
                    catalogId != null ||
                    (if (type == "songs") resource else catalog)?.let(::isUnreleased) == true,
                libraryChecked = type == "songs" && libraryRelationship != null,
                isrc = (attributes?.string("isrc") ?: catalog?.get("attributes")?.jsonObject?.string("isrc"))
                    ?.trim()?.uppercase()?.takeIf(String::isNotEmpty),
                genre = (
                    attributes?.get("genreNames") as? JsonArray
                        ?: catalog?.get("attributes")?.jsonObject?.get("genreNames") as? JsonArray
                    )?.firstOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull }?.takeIf(String::isNotBlank),
                contentRating = ContentRating.fromAppleMusic(attributes?.string("contentRating"))
                    ?: ContentRating.fromAppleMusic(catalog?.get("attributes")?.jsonObject?.string("contentRating")),
                releaseDate = attributes?.string("releaseDate"),
            )
        }

        /**
         * A catalog song Apple lists but won't stream yet: an album's pre-release tracks, or one the storefront
         * holds back. Apple sends its full attributes (`url`, the page it would open) with no `playParams` (and no
         * length). MusicKit leaves such an id out of a queue without a word and starts that many songs further on,
         * so it is treated like a pulled song. A resource without its attributes says nothing either way.
         */
        private fun isUnreleased(song: JsonObject): Boolean {
            val attributes = song["attributes"] as? JsonObject ?: return false
            return attributes.string("url") != null && attributes["playParams"] == null
        }

        private fun relatedId(resource: JsonObject, relation: String): MediaId? {
            val value = resource["relationships"]?.jsonObject?.get(relation)?.jsonObject
                ?.get("data")?.jsonArray?.firstOrNull()?.jsonObject ?: return null
            val id = value.string("id") ?: return null
            val prefix = if (value.string("type")?.startsWith("library-") == true) "library:" else ""
            return MediaId(MediaId.PROVIDER_APPLE_MUSIC, prefix + id)
        }

        private fun JsonObject.string(key: String): String? = get(key)?.jsonPrimitive?.contentOrNull
    }
}
