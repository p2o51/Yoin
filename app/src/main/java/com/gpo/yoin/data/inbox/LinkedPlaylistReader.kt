package com.gpo.yoin.data.inbox

import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.PlaylistUnreadableItem
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.openin.OpenInRouting
import com.gpo.yoin.data.openin.SharedPlaylist
import com.gpo.yoin.data.openin.SharedPlaylistTrack
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiException
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiFailure
import com.gpo.yoin.data.source.spotify.SpotifyAuthException
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitException
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import kotlin.coroutines.cancellation.CancellationException

/** What asking for the songs of a Spotify or Apple Music playlist's link came to. */
sealed interface LinkedPlaylistRead {
    /** Every song of it. */
    data class Whole(val playlist: SharedPlaylist) : LinkedPlaylistRead

    /**
     * The service won't give its songs to these accounts: no account there, a private or deleted playlist, one the
     * API keeps to its owner, or fewer entries than it says it holds.
     */
    data object Refused : LinkedPlaylistRead

    /** Longer than the Inbox keeps ([LinkedPlaylistReader.MAX_TRACKS]). */
    data object TooLong : LinkedPlaylistRead

    /** Not now (offline, the service failing); [waitMs]: how long the service asked to be left alone. */
    data class Later(val waitMs: Long? = null) : LinkedPlaylistRead
}

/**
 * Reads a playlist kept as its Spotify or Apple Music link whole, through the listener's accounts on that service
 * ([com.gpo.yoin.data.source.MusicLibrary.getPlaylistInFull], the read a playlist backup makes), the one in use
 * first. An Apple Music playlist no account gives is read from the public catalogue ([publicAppleMusic], as its title
 * is); Spotify has no such read. Part of a playlist is never given as the whole.
 */
class LinkedPlaylistReader(
    private val accounts: InboxAccounts,
    private val publicAppleMusic: (suspend (YoinMusicLink) -> Playlist?)? = null,
) {
    suspend fun read(link: YoinMusicLink): LinkedPlaylistRead {
        if (link.kind != YoinMusicLinkKind.Playlist) return LinkedPlaylistRead.Refused
        val provider = OpenInRouting.providerOf(link.service) ?: return LinkedPlaylistRead.Refused
        var later: LinkedPlaylistRead.Later? = null
        for (profile in accounts.profiles().filter { it.provider == provider }) {
            val read = attempt(link, profile.id) {
                accounts.withSource(profile.id) { it.library().getPlaylistInFull(MediaId(provider, link.id)) }
            }
            when (read) {
                is LinkedPlaylistRead.Whole, LinkedPlaylistRead.TooLong -> return read
                // The service asked to be left alone: not by another way in either.
                is LinkedPlaylistRead.Later -> if (read.waitMs != null) return read else later = read
                LinkedPlaylistRead.Refused -> Unit
            }
        }
        if (link.service == YoinMusicLinkService.AppleMusic && publicAppleMusic != null) {
            val read = attempt(link, profileId = null) { publicAppleMusic.invoke(link) }
            if (read != LinkedPlaylistRead.Refused) return read
        }
        return later ?: LinkedPlaylistRead.Refused
    }

    private suspend fun attempt(link: YoinMusicLink, profileId: String?, read: suspend () -> Playlist?): LinkedPlaylistRead =
        try {
            wholeOf(link, profileId, read())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            when {
                rateLimitWaitMs(error) != null -> LinkedPlaylistRead.Later(rateLimitWaitMs(error))
                refuses(error) -> LinkedPlaylistRead.Refused
                else -> LinkedPlaylistRead.Later()
            }
        }

    companion object {
        /** The most songs kept with an entry: they are one row of the database, and so are their matches. */
        const val MAX_TRACKS = 2_000

        /** How long Apple Music is left alone after a 429: it names no time itself. */
        private const val APPLE_MUSIC_REST_MS = 15 * 60_000L
        private const val DESCRIPTION_MAX = 300
        private val TAG = Regex("<[^>]*>")
        private val SPACES = Regex("\\s+")

        /** How long the service asked to be left alone when [error] is its rate limit; null for any other failure. */
        fun rateLimitWaitMs(error: Throwable): Long? = when {
            error is SpotifyRateLimitException -> error.retryAfterSeconds.coerceAtLeast(1) * 1_000
            error is AppleMusicApiException && error.failure == AppleMusicApiFailure.RateLimited -> APPLE_MUSIC_REST_MS
            else -> null
        }

        /** The service answered, and the answer is no: asking again soon changes nothing. */
        private fun refuses(error: Exception): Boolean = when (error) {
            is SpotifyAuthException -> error.code == 403 || error.code == 404
            is AppleMusicApiException -> when (val failure = error.failure) {
                AppleMusicApiFailure.AccessDenied, AppleMusicApiFailure.UserAuthorizationRequired -> true
                is AppleMusicApiFailure.Http -> failure.status in 400..499
                else -> false
            }
            else -> false
        }

        private fun wholeOf(link: YoinMusicLink, profileId: String?, playlist: Playlist?): LinkedPlaylistRead {
            if (playlist == null || playlist.tracksUnavailable || playlist.tracks.isEmpty()) return LinkedPlaylistRead.Refused
            val read = playlist.tracks.size + playlist.unreadable.size
            if (read < (playlist.entryCount ?: 0)) return LinkedPlaylistRead.Refused
            val songs = songsOf(playlist, profileId).filter { it.title.isNotEmpty() || it.id != null || it.isrc != null }
            if (songs.size > MAX_TRACKS) return LinkedPlaylistRead.TooLong
            return LinkedPlaylistRead.Whole(
                SharedPlaylist(
                    service = link.service,
                    title = playlist.name.trim(),
                    owner = playlist.owner?.trim()?.takeIf(String::isNotEmpty),
                    artworkUrl = (playlist.coverArt as? CoverRef.Url)?.url,
                    description = playlist.comment?.replace(TAG, "")?.replace(SPACES, " ")?.trim()
                        ?.take(DESCRIPTION_MAX)?.takeIf(String::isNotEmpty),
                    totalTracks = songs.size,
                    tracks = songs,
                ),
            )
        }

        /**
         * Its songs in order. An entry that is no song of the service but has a name (a file of the owner's own, a
         * video, an episode) stays in its place, to be looked for by that name; one without (removed from the
         * service) leaves nothing to look for.
         */
        private fun songsOf(playlist: Playlist, profileId: String?): List<SharedPlaylistTrack> {
            val named = playlist.unreadable.associateBy { it.position }
            val tracks = playlist.tracks.iterator()
            return buildList {
                var position = 0
                while (tracks.hasNext()) {
                    val other = named[position++]
                    if (other == null) add(songOf(tracks.next(), profileId)) else nameOnly(other)?.let(::add)
                }
                playlist.unreadable.filter { it.position >= position }.sortedBy { it.position }.mapNotNullTo(this, ::nameOnly)
            }
        }

        private fun songOf(track: Track, profileId: String?): SharedPlaylistTrack {
            // An Apple Music id is its storefront's: sure only in the account that gave it. Spotify's are everyone's.
            val everywhere = track.id.provider == MediaId.PROVIDER_SPOTIFY
            val playable = track.extras[Track.EXTRA_CATALOG_UNAVAILABLE] != "true"
            return SharedPlaylistTrack(
                title = track.title?.trim().orEmpty(),
                artists = track.creditedArtists,
                album = track.album?.trim()?.takeIf(String::isNotEmpty),
                durationSec = track.durationSec?.takeIf { it > 0 },
                isrc = track.extras[Track.EXTRA_ISRC]?.trim()?.takeIf(String::isNotEmpty),
                id = track.id.takeIf { profileId != null && playable },
                idProfile = profileId.takeUnless { everywhere || !playable },
                coverKey = (track.coverArt as? CoverRef.Url)?.url,
            )
        }

        private fun nameOnly(entry: PlaylistUnreadableItem): SharedPlaylistTrack? =
            entry.title?.trim()?.takeIf(String::isNotEmpty)?.let { title ->
                SharedPlaylistTrack(title = title, artists = listOfNotNull(entry.artist?.trim()?.takeIf(String::isNotEmpty)))
            }
    }
}
