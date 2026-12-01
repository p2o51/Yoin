package com.gpo.yoin.wear.stream

import android.net.Uri
import com.gpo.yoin.shared.data.subsonic.SubsonicClient
import com.gpo.yoin.shared.data.subsonic.SubsonicErrorKind
import com.gpo.yoin.shared.data.subsonic.SubsonicException
import com.gpo.yoin.shared.wear.WearEntity
import com.gpo.yoin.shared.wear.WearPlayRules
import com.gpo.yoin.shared.wear.WearSubsonicLogin

/** Why the watch couldn't load or play something from the server. */
enum class StreamFailure {
    /** No network, or the server didn't answer. */
    OFFLINE,

    /** The server refused the token (password changed, user removed): ask the phone again. */
    SIGNED_OUT,

    /** The album or playlist isn't there (anymore), or is empty. */
    NOT_FOUND,

    /** Anything else (a server error, an unreadable answer). */
    FAILED,
}

class StreamException(val failure: StreamFailure, cause: Throwable? = null) : Exception(failure.name, cause)

/**
 * The watch's reads from the Subsonic server (docs/wear.md, P2): the songs of an album or playlist the Library
 * or Memories lists, through the shared Ktor [SubsonicClient] signed with the phone's grant (token + salt).
 * One client per grant, rebuilt when the grant changes.
 */
class StreamCatalog(private val logins: WatchLogins) {
    private var cached: Pair<WearSubsonicLogin, SubsonicClient>? = null

    @Synchronized
    fun client(login: WearSubsonicLogin): SubsonicClient {
        cached?.takeIf { it.first == login }?.let { return it.second }
        cached?.second?.close()
        return SubsonicClient(login.serverUrl, login.username, login.token, login.salt).also { cached = login to it }
    }

    /** The playable songs of [entity] [rawId] for [profileId], in order. */
    suspend fun queue(profileId: String, entity: WearEntity, rawId: String): List<WatchTrack> {
        val login = logins.get(profileId) ?: throw StreamException(StreamFailure.SIGNED_OUT)
        val client = client(login)
        val songs = try {
            when (entity) {
                WearEntity.ALBUM -> client.getAlbum(rawId)?.songs
                WearEntity.PLAYLIST -> client.getPlaylist(rawId)?.entries
            }
        } catch (error: SubsonicException) {
            throw StreamException(failureOf(error), error)
        }
        val tracks = songs.orEmpty().map { WatchTrack.of(profileId, it) }.filter { it.rawId.isNotBlank() }
        if (tracks.isEmpty()) throw StreamException(StreamFailure.NOT_FOUND)
        return tracks
    }

    /** Whether the server still takes the grant (after a playback error): false = signed out. */
    suspend fun stillSignedIn(login: WearSubsonicLogin): Boolean? = try {
        client(login).ping()
        true
    } catch (error: SubsonicException) {
        if (error.isAuthFailure) false else null
    }

    companion object {
        fun failureOf(error: SubsonicException): StreamFailure = when {
            error.isAuthFailure -> StreamFailure.SIGNED_OUT
            error.kind == SubsonicErrorKind.NOT_FOUND -> StreamFailure.NOT_FOUND
            error.kind == SubsonicErrorKind.NETWORK -> StreamFailure.OFFLINE
            else -> StreamFailure.FAILED
        }
    }
}

/**
 * Turns the player's token-free URIs ([WatchMedia]) into signed Subsonic URLs at the moment of loading, from
 * the grant in [logins]: the stream transcoded to [WearPlayRules.STREAM_MAX_BITRATE_KBPS], the cover at
 * [COVER_PX]. A revoked grant resolves to nothing and the load fails (playback stops).
 */
class StreamResolver(private val logins: WatchLogins, private val catalog: StreamCatalog) {
    fun resolve(uri: Uri): Uri {
        val profileId = uri.authority ?: return uri
        val id = uri.lastPathSegment ?: return uri
        return when (uri.scheme) {
            WatchMedia.STREAM_SCHEME -> Uri.parse(
                client(profileId).streamUrl(id, WearPlayRules.STREAM_MAX_BITRATE_KBPS, null),
            )
            WatchMedia.COVER_SCHEME -> Uri.parse(client(profileId).coverArtUrl(id, COVER_PX))
            else -> uri
        }
    }

    private fun client(profileId: String): SubsonicClient {
        val login = logins.get(profileId) ?: throw StreamException(StreamFailure.SIGNED_OUT)
        return catalog.client(login)
    }

    companion object {
        /** The watch's largest cover: a 454 px screen. */
        const val COVER_PX = 454
    }
}
