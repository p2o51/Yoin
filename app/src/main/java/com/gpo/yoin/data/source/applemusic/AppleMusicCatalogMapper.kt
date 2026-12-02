package com.gpo.yoin.data.source.applemusic

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.ArtistCredit
import com.gpo.yoin.data.model.ContentRating
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.PlaylistUnreadableItem
import com.gpo.yoin.data.model.ReleaseDate
import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.model.orMorePrecise
import com.gpo.yoin.data.remote.applemusic.AppleMusicSong
import com.gpo.yoin.data.source.spotify.MadeForYouKind
import com.gpo.yoin.data.source.spotify.MadeForYouPlaylist
import com.gpo.yoin.shared.albumabout.YoinAlbumAbout
import com.gpo.yoin.shared.release.YoinReleaseMarks
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Apple Music's personal mixes are catalog playlists with this id prefix (`pl.pm-...`). */
internal const val PERSONAL_MIX_PREFIX = "pl.pm-"

internal val SONG_TYPES = setOf("songs", "library-songs")
internal val ALBUM_TYPES = setOf("albums", "library-albums")

/** The relationships a tracklist's songs carry as navigation targets. */
internal val SONG_RELATIONSHIPS = listOf("albums", "artists")
internal val SONG_RELATIONSHIPS_INCLUDE = SONG_RELATIONSHIPS.joinToString(",")

/** Pure JSON resource mappers from Apple Music API payloads into neutral domain models. */
internal object AppleMusicCatalogMapper {

    fun album(resource: JsonObject): Album {
        val a = resource.attributes()
        val artist = resource.related("artists").firstOrNull()
        val catalog = resource.related("catalog").firstOrNull { it.text("type") == "albums" }
        val releaseDate = releaseDate(a.text("releaseDate"), catalog?.attributes()?.text("releaseDate"))
        return Album(
            id = catalog?.mediaId() ?: resource.mediaId(),
            name = a.text("name").orEmpty(),
            artist = a.text("artistName"),
            artistId = artist?.mediaId(),
            coverArt = a.cover(),
            songCount = a["trackCount"]?.jsonPrimitive?.intOrNull,
            durationSec = null,
            year = releaseDate?.year,
            genre = (a["genreNames"] ?: catalog?.attributes()?.get("genreNames"))
                ?.jsonArray?.firstOrNull()?.jsonPrimitive?.contentOrNull,
            addedAt = a.text("dateAdded"),
            libraryAddedAt = a.text("dateAdded"),
            releaseDate = releaseDate,
            // Catalog albums expose recordLabel, editorialNotes, and contentRating directly;
            // library albums inherit them from their catalog relationship when present.
            recordLabels = listOfNotNull(
                (a.text("recordLabel") ?: catalog?.attributes()?.text("recordLabel"))
                    ?.trim()?.takeIf(String::isNotEmpty),
            ),
            editorialNotes = editorialNotes(a["editorialNotes"] as? JsonObject)
                ?: editorialNotes(catalog?.attributes()?.get("editorialNotes") as? JsonObject),
            contentRating = ContentRating.fromAppleMusic(a.text("contentRating"))
                ?: ContentRating.fromAppleMusic(catalog?.attributes()?.text("contentRating")),
            releaseType = releaseType(a, catalog?.attributes()),
            artistCredits = artistCredits(resource),
        )
    }

    /**
     * Named artist credits from the album's `artists` relationship when there are multiple artists.
     * Single-artist albums already carry [Album.artistId].
     */
    fun artistCredits(resource: JsonObject): List<ArtistCredit> {
        val artists = resource.related("artists").filter { it.text("id") != null }
        if (artists.size < 2) return emptyList()
        return artists.mapNotNull { artist ->
            val name = artist.attributes().text("name")?.trim()?.takeIf(String::isNotEmpty)
                ?: return@mapNotNull null
            ArtistCredit(name, artist.mediaId())
        }.takeIf { it.size > 1 }.orEmpty()
    }

    /**
     * Resolves [ReleaseType] using `:shared`'s [YoinReleaseMarks] rule (golden parity with iOS and HarmonyOS).
     * Library albums lack `isCompilation` / `isSingle` flags and fall back to their catalog relationship.
     */
    fun releaseType(own: JsonObject, catalog: JsonObject?): ReleaseType? {
        val name = own.text("name") ?: catalog?.text("name")
        fun flag(key: String) = (own[key] ?: catalog?.get(key))?.jsonPrimitive?.booleanOrNull
        return YoinReleaseMarks.appleMusicReleaseType(name, flag("isCompilation"), flag("isSingle"))
    }

    /** Plain-text editorial notes (`standard`, else `short`) via `:shared` [YoinAlbumAbout]. */
    fun editorialNotes(notes: JsonObject?): String? {
        notes ?: return null
        return YoinAlbumAbout.editorialNotes(standard = notes.text("standard"), short = notes.text("short"))
    }

    /**
     * Parses `releaseDate` ("YYYY-MM-DD" or "YYYY"), preferring a more precise catalog date only when
     * the library album's date is missing or shares the same year.
     */
    fun releaseDate(own: String?, catalog: String?): ReleaseDate? {
        val mine = ReleaseDate.parseIso(own)
        val theirs = ReleaseDate.parseIso(catalog)
        return when {
            mine == null -> theirs
            theirs == null || theirs.year != mine.year -> mine
            else -> mine.orMorePrecise(theirs)
        }
    }

    /**
     * Maps a catalog or library artist. Library artists keep their library id and take their portrait
     * from the included `catalog` relationship when available.
     */
    fun artist(resource: JsonObject): Artist {
        val a = resource.attributes()
        val portrait = a.cover() ?: resource.related("catalog")
            .firstOrNull { it.text("type") == "artists" }
            ?.attributes()
            ?.cover()
        return Artist(resource.mediaId(), a.text("name").orEmpty(), null, portrait)
    }

    fun artistHint(resource: JsonObject): AppleMusicNameResolver.ArtistHint {
        val type = resource.text("type")
        val catalog = if (type == "library-artists") {
            resource.related("catalog").firstOrNull { it.text("type") == "artists" }
        } else {
            resource
        }
        val catalogId = catalog?.text("id")
        val genre = (resource.attributes()["genreNames"] ?: catalog?.attributes()?.get("genreNames"))
            ?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }?.joinToString(", ")?.ifBlank { null }
        return AppleMusicNameResolver.ArtistHint(catalogId = catalogId, genre = genre)
    }

    /** Personal mixes among recommendation [groups], deduplicated in Apple's order. */
    fun madeForYouMixes(groups: List<JsonObject>): List<MadeForYouPlaylist> = groups
        .flatMap { group -> group.related("contents") }
        .filter { it.text("type") == "playlists" && it.text("id")?.startsWith(PERSONAL_MIX_PREFIX) == true }
        .map(::madeForYouMix)
        .distinctBy { it.rawId }

    /** One personal mix; title is blank when recommendations listed it without attributes. */
    fun madeForYouMix(resource: JsonObject): MadeForYouPlaylist {
        val a = resource.attributes()
        return MadeForYouPlaylist(
            rawId = requireNotNull(resource.text("id")),
            title = a.text("name").orEmpty(),
            subtitle = a["description"]?.jsonObject?.text("short")
                ?: a["description"]?.jsonObject?.text("standard")
                ?: a.text("curatorName").orEmpty(),
            imageUrl = (a.cover() as? CoverRef.Url)?.url,
            kind = MadeForYouKind.AppleMix,
            provider = MediaId.PROVIDER_APPLE_MUSIC,
        )
    }

    fun playlist(resource: JsonObject): Playlist {
        val a = resource.attributes()
        return Playlist(
            id = resource.mediaId(),
            name = a.text("name").orEmpty(),
            owner = a.text("curatorName"),
            coverArt = a.cover(),
            songCount = null,
            durationSec = null,
            canWrite = false,
            comment = a["description"]?.jsonObject?.text("standard"),
            libraryAddedAt = a.text("dateAdded"),
            // Apple exposes editability only on library playlists via `canEdit`.
            ownedByMe = if (resource.text("type") == "library-playlists") {
                a["canEdit"]?.jsonPrimitive?.booleanOrNull
            } else {
                null
            },
        )
    }
}

internal fun JsonObject.text(key: String): String? = get(key)?.jsonPrimitive?.contentOrNull

internal fun JsonObject.resources(): List<JsonObject> =
    get("data")?.jsonArray.orEmpty().map { it.jsonObject }

internal fun JsonObject.related(name: String): List<JsonObject> =
    get("relationships")?.jsonObject?.get(name)?.jsonObject?.resources().orEmpty()

/** Whether the response carries the [name] relationship's answer, even an empty one. */
internal fun JsonObject.answers(name: String): Boolean =
    ((get("relationships") as? JsonObject)?.get(name) as? JsonObject)?.get("data") is JsonArray

/**
 * The album's complete tracklist as embedded in its response (at most 300 tracks), or null when
 * tracks must be fetched separately (paginated, missing, empty, or lacking attributes/relationships).
 */
internal fun JsonObject.embeddedTracks(): List<JsonObject>? {
    val tracks = (get("relationships") as? JsonObject)?.get("tracks") as? JsonObject ?: return null
    if ((tracks["next"] as? JsonPrimitive)?.contentOrNull != null) return null
    val data = (tracks["data"] as? JsonArray)?.map { it as? JsonObject ?: return null }
    if (data.isNullOrEmpty()) return null
    val songsComplete = data.filter { it.text("type") == "songs" }.all { song ->
        val relationships = song["relationships"] as? JsonObject
        song["attributes"] is JsonObject &&
            SONG_RELATIONSHIPS.all { name ->
                (relationships?.get(name) as? JsonObject)?.get("data") is JsonArray
            }
    }
    return data.takeIf { songsComplete }
}

internal fun JsonObject.attributes(): JsonObject = get("attributes")?.jsonObject ?: JsonObject(emptyMap())

internal fun JsonObject.mediaId(): MediaId = MediaId(
    MediaId.PROVIDER_APPLE_MUSIC,
    (if (text("type")?.startsWith("library-") == true) "library:" else "") + requireNotNull(text("id")),
)

internal fun JsonObject.cover(): CoverRef.Url? = get("artwork")
    ?.jsonObject?.text("url")
    ?.replace("{w}", "600")
    ?.replace("{h}", "600")
    ?.let(CoverRef::Url)

internal fun List<JsonObject>.songTracks(): List<Track> = filter {
    it.text("type") in SONG_TYPES
}.map { AppleMusicSong.fromJson(it).toTrack() }

internal fun List<JsonObject>.albumResources(): List<Album> = filter {
    it.text("type") in ALBUM_TYPES
}.map(AppleMusicCatalogMapper::album)

/** Non-song playlist entries (such as music videos) preserved at their original indices for backups. */
internal fun List<JsonObject>.unreadableEntries(): List<PlaylistUnreadableItem> =
    mapIndexedNotNull { index, entry ->
        val type = entry.text("type")
        if (type in SONG_TYPES) return@mapIndexedNotNull null
        val attributes = entry["attributes"] as? JsonObject
        PlaylistUnreadableItem(
            position = index,
            title = attributes?.text("name"),
            artist = attributes?.text("artistName"),
            reason = if (type?.contains("music-videos") == true) {
                PlaylistUnreadableItem.Reason.Video
            } else {
                PlaylistUnreadableItem.Reason.Unavailable
            },
        )
    }

internal fun Album.withTracks(tracks: List<Track>): Album = copy(
    tracks = tracks,
    songCount = tracks.size,
    durationSec = tracks.sumOf { it.durationSec ?: 0 },
)
