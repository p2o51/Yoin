package com.gpo.yoin.shared.data.plex

import com.gpo.yoin.shared.data.model.AlbumInfo
import com.gpo.yoin.shared.data.model.ArtistInfo
import com.gpo.yoin.shared.data.model.MediaRef
import com.gpo.yoin.shared.data.model.PlaylistSummary
import com.gpo.yoin.shared.data.model.SongInfo

/** A Plex token. Prints as REDACTED, so a model that holds one can be logged; [value] is for storing it. */
class PlexToken(val value: String) {
    override fun equals(other: Any?): Boolean = other is PlexToken && other.value == value
    override fun hashCode(): Int = value.hashCode()
    override fun toString(): String = "PlexToken(REDACTED)"
}

/**
 * Who asks, as Plex lists it under Authorized Devices. [clientIdentifier] is a random string made once per install
 * and kept: Plex ties the sign-in and the playback session to it.
 */
data class PlexIdentity(
    val clientIdentifier: String,
    val version: String,
    /** "Android", "iOS", "macOS". */
    val platform: String,
    val platformVersion: String?,
    /** The device's model, e.g. "Pixel Tablet". */
    val device: String?,
    /** The name the user gave the device. */
    val deviceName: String?,
) {
    internal val headers: Map<String, String> = buildMap {
        fun add(name: String, value: String?) {
            // OkHttp throws on a header value outside printable ASCII; a device called 平板 must not break every call.
            val clean = value.orEmpty().filter { it in ' '..'~' }.trim()
            if (clean.isNotEmpty()) put(name, clean)
        }
        add(CLIENT_IDENTIFIER, clientIdentifier)
        add("X-Plex-Product", PRODUCT)
        add("X-Plex-Version", version)
        add("X-Plex-Platform", platform)
        add("X-Plex-Platform-Version", platformVersion)
        add("X-Plex-Device", device)
        add("X-Plex-Device-Name", deviceName)
    }

    companion object {
        const val PRODUCT: String = "Yoin"
        internal const val CLIENT_IDENTIFIER = "X-Plex-Client-Identifier"
    }
}

// ------------------------------------------------------------------- account

/** A sign-in under way: open [PlexAccountClient.authUrl], then wait with [PlexAccountClient.awaitToken]. */
class PlexPin(
    val id: Long,
    /** Goes into the address the user opens; whoever has it can finish this sign-in. */
    val code: String,
    val expiresInSec: Int,
) {
    override fun toString(): String = "PlexPin(id=$id, expiresInSec=$expiresInSec)"
}

/** The signed-in account. plex.tv also sends the e-mail address, which Yoin has no use for and doesn't read. */
data class PlexUser(
    /** Stays the same when the user renames the account. */
    val uuid: String,
    val username: String?,
    /** The name to show. */
    val title: String?,
    val thumb: String?,
    /** Plex Pass; null when plex.tv didn't say. */
    val hasPass: Boolean?,
)

/** How a server is reached, in the order to prefer them. */
enum class PlexConnectionKind {
    LOCAL,
    REMOTE,

    /** Through Plex's relay: bandwidth is limited. */
    RELAY,
}

data class PlexConnection(
    /** The server's root, e.g. `https://192-0-2-10.0123abc.plex.direct:32400`, without a trailing slash. */
    val uri: String,
    val kind: PlexConnectionKind,
) {
    val isSecure: Boolean get() = PlexAddressRules.isHttps(uri)
}

data class PlexServer(
    /** The server's `machineIdentifier`. */
    val id: String,
    val name: String,
    /** False for a server someone shared with the user. */
    val owned: Boolean,
    val version: String?,
    /** This server's own token, not the account's. */
    val accessToken: PlexToken,
    val connections: List<PlexConnection>,
)

// ------------------------------------------------------------------- library

/**
 * An item's identity. [ratingKey] is what the server's calls take, but it is only unique on one server and changes
 * when the file is deleted and added again; [guid] stays the same for an item Plex matched (`plex://track/…`), and is
 * how to find it again ([PlexClient.trackByGuid]).
 */
data class PlexItemId(
    val serverId: String,
    val ratingKey: String,
    val guid: String?,
) {
    /** What Yoin stores as the item's raw id, and what [PlexClient]'s calls take: server and [ratingKey]. */
    val rawId: String get() = "$serverId$SEPARATOR$ratingKey"

    val ref: MediaRef get() = MediaRef(PROVIDER, rawId)

    /** False for `local://…` (an item Plex didn't match): that guid is made anew with the [ratingKey]. */
    val hasLastingGuid: Boolean get() = isLasting(guid)

    companion object {
        /** Plex's id among the providers ([MediaRef.provider]). */
        const val PROVIDER: String = "plex"

        // A server id is hex digits and dashes, so the first underscore always ends it.
        private const val SEPARATOR = '_'

        /** [rawId] read back, without a guid; null when it isn't one. */
        fun parse(rawId: String): PlexItemId? {
            val cut = rawId.indexOf(SEPARATOR)
            if (cut <= 0 || cut == rawId.length - 1) return null
            return PlexItemId(rawId.substring(0, cut), rawId.substring(cut + 1), guid = null)
        }

        internal fun isLasting(guid: String?): Boolean = guid != null && guid.startsWith("plex://")
    }
}

/** A library of type `artist`. [id] is what [PlexClient]'s list calls take. */
data class PlexLibrary(val id: String, val title: String)

/** One page of a list. */
data class PlexPage<T : Any>(
    val items: List<T>,
    /** Where the next page starts; null at the end. */
    val nextStart: Int?,
    /** How many the server has in all, when it says. */
    val total: Int?,
)

data class PlexTrack(
    val id: PlexItemId,
    /** The song in Yoin's own terms. `starred` is always false: Plex has no hearts. */
    val song: SongInfo,
    /** The user's rating on Yoin's 0–10 scale; null when not rated. `song.userRating` is the same in whole stars. */
    val rating: Float?,
    /** The file's address on the server, for [PlexClient.stream]. */
    internal val partKey: String?,
)

data class PlexAlbum(
    val id: PlexItemId,
    val album: AlbumInfo,
    val rating: Float?,
    /** The same songs as `album.songs`, with their Plex ids. Filled by [PlexClient.album]; empty in lists. */
    val tracks: List<PlexTrack>,
)

data class PlexArtist(
    val id: PlexItemId,
    val artist: ArtistInfo,
    /** The name the server sorts by ("Beatles" for "The Beatles"). */
    val sortName: String,
    /** The same albums as `artist.albums`. Filled by [PlexClient.artist]; empty in lists. */
    val albums: List<PlexAlbum>,
)

data class PlexPlaylist(
    val id: PlexItemId,
    /** `canWrite` is always false: Yoin only reads Plex playlists. */
    val summary: PlaylistSummary,
    /** A smart playlist's songs are a saved search, not a list. */
    val smart: Boolean,
    /** Filled by [PlexClient.playlist]; empty in lists. */
    val tracks: List<PlexTrack>,
)

data class PlexSearchResult(
    val artists: List<PlexArtist>,
    val albums: List<PlexAlbum>,
    val tracks: List<PlexTrack>,
    /** Whether the server has more of each than it was asked for. */
    val moreArtists: Boolean,
    val moreAlbums: Boolean,
    val moreTracks: Boolean,
)

/** Orders for [PlexClient.albums]; the names are Subsonic's `getAlbumList2` types, which the apps ask by. */
enum class PlexAlbumOrder(internal val sort: String) {
    NEWEST("addedAt:desc"),
    RECENT("lastViewedAt:desc"),
    FREQUENT("viewCount:desc"),
    HIGHEST("userRating:desc"),
    RANDOM("random"),
    ALPHABETICAL_BY_NAME("titleSort"),
    ALPHABETICAL_BY_ARTIST("artist.titleSort,titleSort"),
}

/** Orders for [PlexClient.tracks]. */
enum class PlexTrackOrder(internal val sort: String) {
    TITLE("titleSort"),
    NEWEST("addedAt:desc"),
    RECENT("lastViewedAt:desc"),
    FREQUENT("viewCount:desc"),
    HIGHEST("userRating:desc"),
    RANDOM("random"),
}
