package com.gpo.yoin.data.inbox

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.ArtistDetail
import com.gpo.yoin.data.model.ArtistIndex
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.Lyrics
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.PlaybackHandle
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.PlaylistItemRef
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.MusicLibrary
import com.gpo.yoin.data.source.MusicMetadata
import com.gpo.yoin.data.source.MusicPlayback
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.MusicWriteActions

/**
 * The player's read-only "temporary source" (Inbox phase 2): what plays an Inbox entry's own audio ([InboxOriginal])
 * through the same queue, session and lock-screen controls as any account. Not an account: never a profile, never
 * in Settings › Sources or any library-wide list, and it declares no [Capability] (no favourites, ratings, play
 * reports, downloads or Sing). A track's stream rides in its extras ([Track.EXTRA_INBOX_STREAM]), so its media
 * item plays anywhere in a queue, beside another account's songs.
 */
object InboxTemporarySource : MusicSource {
    override val id: String = MediaId.PROVIDER_INBOX
    override val capabilities: Set<Capability> = emptySet()

    override fun library(): MusicLibrary = Library
    override fun metadata(): MusicMetadata = Metadata
    override fun writeActions(): MusicWriteActions = WriteActions
    override fun playback(): MusicPlayback = Playback

    override fun resolveCoverUrl(ref: CoverRef, size: Int?): String? = (ref as? CoverRef.Url)?.url

    private object Playback : MusicPlayback {
        override suspend fun handleFor(track: Track): PlaybackHandle {
            val stream = track.extras[Track.EXTRA_INBOX_STREAM]
            require(track.isTemporary && !stream.isNullOrBlank()) { "Not a temporary Inbox track" }
            return PlaybackHandle.DirectStream(stream)
        }
    }

    private object Metadata : MusicMetadata {
        override suspend fun getLyrics(trackId: MediaId): Lyrics? = null
    }

    private object Library : MusicLibrary {
        override suspend fun ping(): Boolean = true
        override suspend fun getAlbumList(type: String, size: Int, offset: Int): List<Album> = emptyList()
        override suspend fun getAlbum(id: MediaId): Album? = null
        override suspend fun getArtists(): List<ArtistIndex> = emptyList()
        override suspend fun getArtist(id: MediaId): ArtistDetail? = null
        override suspend fun getPlaylists(): List<Playlist> = emptyList()
        override suspend fun getPlaylist(id: MediaId): Playlist? = null
        override suspend fun getStarred(): Starred = Starred()
        override suspend fun getRandomSongs(size: Int): List<Track> = emptyList()
        override suspend fun search(query: String): SearchResults = SearchResults()
    }

    private object WriteActions : MusicWriteActions {
        private fun <T> readOnly(): Result<T> = Result.failure(UnsupportedOperationException("The Inbox's own audio is read-only"))
        override suspend fun setFavorite(id: MediaId, favorite: Boolean): Result<Unit> = readOnly()
        override suspend fun setRating(trackId: MediaId, rating: Int): Result<Unit> = readOnly()
        override suspend fun createPlaylist(name: String, description: String?): Result<Playlist> = readOnly()
        override suspend fun renamePlaylist(id: MediaId, name: String, description: String?): Result<Unit> = readOnly()
        override suspend fun deletePlaylist(id: MediaId): Result<Unit> = readOnly()
        override suspend fun addTracksToPlaylist(playlistId: MediaId, tracks: List<MediaId>): Result<String?> = readOnly()
        override suspend fun removeTracksFromPlaylist(
            playlistId: MediaId,
            items: List<PlaylistItemRef>,
            snapshotId: String?,
        ): Result<String?> = readOnly()
    }
}
