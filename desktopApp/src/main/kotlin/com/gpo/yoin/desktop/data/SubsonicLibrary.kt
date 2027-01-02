package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.shared.data.model.AlbumInfo
import com.gpo.yoin.shared.data.model.ArtistInfo
import com.gpo.yoin.shared.data.model.Lyrics
import com.gpo.yoin.shared.data.model.PlaylistSummary
import com.gpo.yoin.shared.data.model.SongInfo
import com.gpo.yoin.shared.data.subsonic.AlbumListType
import com.gpo.yoin.shared.data.subsonic.SubsonicClient
import com.gpo.yoin.shared.data.subsonic.SubsonicErrorKind
import com.gpo.yoin.shared.data.subsonic.SubsonicException
import com.gpo.yoin.shared.playlist.PlaylistPickerOrder
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * Converts :shared's Subsonic models into the desktop's, with URLs built by the account's client. Pure
 * apart from the URL builders, so the mapping is unit-tested with a client that never goes online.
 */
class SubsonicMapper(private val urls: SubsonicUrls) {
    fun album(a: AlbumInfo) = LibraryItem(
        id = a.id, kind = ItemKind.ALBUM, source = DesktopSource.SUBSONIC,
        title = a.nameWithoutVersion, subtitle = a.artist,
        coverUrl = urls.cover(a.coverArtId, COVER_PX), coverRef = a.coverArtId,
        year = a.year, songCount = a.songCount, durationSec = a.durationSec, artistId = a.artistId,
        addedAt = a.created, playedAt = a.played, playCount = a.playCount, releaseType = a.releaseType,
        starred = a.starred, releaseDate = a.releaseDate,
        explicit = a.contentRating == com.gpo.yoin.shared.release.ContentRating.Explicit,
        clean = a.contentRating == com.gpo.yoin.shared.release.ContentRating.Clean,
    )

    fun artist(a: ArtistInfo) = LibraryItem(
        id = a.id, kind = ItemKind.ARTIST, source = DesktopSource.SUBSONIC, title = a.name,
        subtitle = null,
        coverUrl = a.coverArtId?.let { urls.cover(it, COVER_PX) }, coverRef = a.coverArtId,
        songCount = a.albumCount, starred = a.starred,
    )

    fun playlist(p: PlaylistSummary) = LibraryItem(
        id = p.id, kind = ItemKind.PLAYLIST, source = DesktopSource.SUBSONIC, title = p.name,
        subtitle = p.owner, coverUrl = p.coverArtId?.let { urls.cover(it, COVER_PX) }, coverRef = p.coverArtId,
        songCount = p.songCount, durationSec = p.durationSec, addedAt = p.created, updatedAt = p.changed,
        editable = p.canWrite,
    )

    fun song(s: SongInfo) = TrackItem(
        track = DesktopTrack(
            id = s.id,
            source = DesktopSource.SUBSONIC,
            title = s.title ?: "",
            artist = s.artist ?: "",
            album = s.album,
            coverUrl = s.coverArtId?.let { urls.cover(it, COVER_PX) },
            durationMs = s.durationSec?.let { it * 1000L },
            streamUrl = urls.stream(s.id),
            suffix = s.suffix, contentType = s.contentType, bitRateKbps = s.bitRate?.takeIf { it > 0 },
            replayGain = com.gpo.yoin.desktop.player.TrackReplayGain.of(s.audio),
        ),
        number = s.track, disc = s.disc, albumId = s.albumId, artistId = s.artistId, coverRef = s.coverArtId,
        year = s.year, genre = s.genre, starred = s.starred, serverRating = s.userRating, playCount = s.playCount,
        format = s.suffix?.uppercase(), bitRate = s.bitRate, sampleRate = s.audio?.samplingRate,
        bitDepth = s.audio?.bitDepth, composer = s.composer, addedAt = s.created,
        explicit = s.contentRating == com.gpo.yoin.shared.release.ContentRating.Explicit,
    )

    companion object {
        const val COVER_PX = 600
    }
}

/** The two authenticated URLs a Subsonic account hands out (auth params included). */
interface SubsonicUrls {
    fun cover(coverArtId: String, sizePx: Int?): String
    fun stream(songId: String): String
}

class SubsonicLibrary(
    private val client: SubsonicClient,
    override val label: String,
) : MusicLibrary {
    override val source = DesktopSource.SUBSONIC
    private val map = SubsonicMapper(object : SubsonicUrls {
        override fun cover(coverArtId: String, sizePx: Int?) = client.coverArtUrl(coverArtId, sizePx)
        override fun stream(songId: String) = client.streamUrl(songId, null, null)
    })

    private suspend fun <T> io(block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: SubsonicException) {
        throw LibraryException(
            when {
                e.isAuthFailure -> LibraryException.Reason.SIGN_IN_AGAIN
                e.kind == SubsonicErrorKind.NETWORK -> LibraryException.Reason.UNREACHABLE
                e.kind == SubsonicErrorKind.NOT_FOUND -> LibraryException.Reason.NOT_FOUND
                else -> LibraryException.Reason.OTHER
            },
            e.message ?: e.kind.name,
            e,
        )
    }

    private suspend fun list(type: AlbumListType, count: Int, offset: Int = 0) =
        io { client.getAlbumList2(type, count, offset) }.map(map::album)

    override suspend fun recentlyAdded(count: Int) = list(AlbumListType.NEWEST, count)
    override suspend fun recentlyPlayed(count: Int) = list(AlbumListType.RECENT, count)
    override suspend fun frequent(count: Int) = list(AlbumListType.FREQUENT, count)
    override suspend fun albums(offset: Int, count: Int) = list(AlbumListType.ALPHABETICAL_BY_NAME, count, offset)
    override suspend fun artists() = io { client.getArtists() }.flatMap { it.artists }.map(map::artist)
    override suspend fun playlists() = io { client.getPlaylists() }.map(map::playlist)
    override suspend fun songs(count: Int) = io { client.getRandomSongs(count.coerceAtMost(500)) }.map(map::song)

    /** Android's Songs filter on Subsonic: the newest albums' songs, album by album ([NewestAlbumSongsPager]). */
    override fun songPager(): SongPager = NewestAlbumSongsPager(
        loadAlbums = { offset, size -> list(AlbumListType.NEWEST, size, offset) },
        loadAlbum = { id ->
            try {
                album(id).tracks
            } catch (e: LibraryException) {
                if (e.reason == LibraryException.Reason.NOT_FOUND) null else throw e
            }
        },
    )

    override val findsSongs: Boolean get() = true

    /** `search3`: reading every album's songs would take a request per album. Servers fold accents, not letter width. */
    override fun songSearch(query: String): SongPager {
        val plain = java.text.Normalizer.normalize(query, java.text.Normalizer.Form.NFKC)
        return SongSearchPager { offset, count -> io { client.searchSongs(plain, count, offset) }.map(map::song) }
    }

    override fun restoreTrack(track: DesktopTrack): DesktopTrack = track.copy(streamUrl = client.streamUrl(track.id, null, null))

    override val songDetailsAtOnce: Int get() = 50

    override suspend fun songDetails(ids: List<String>): Map<String, TrackItem?> =
        detailsOfEach(ids) { id -> io { client.getSong(id) }?.let(map::song) }

    override suspend fun favorites(): SearchHits {
        val s = io { client.getStarred2() }
        return SearchHits(s.songs.map(map::song), s.albums.map(map::album), s.artists.map(map::artist))
    }

    override suspend fun album(id: String): TrackCollection {
        val a = io { client.getAlbum(id) } ?: throw LibraryException(LibraryException.Reason.NOT_FOUND, "album $id")
        return TrackCollection(
            head = map.album(a),
            tracks = a.songs.sortedWith(compareBy({ it.disc ?: 1 }, { it.track ?: Int.MAX_VALUE })).map(map::song),
            releaseDate = a.releaseDate,
            genre = a.genre,
            labels = a.recordLabels,
        )
    }

    override suspend fun playlist(id: String): TrackCollection {
        val p = io { client.getPlaylist(id) } ?: throw LibraryException(LibraryException.Reason.NOT_FOUND, "playlist $id")
        return TrackCollection(head = map.playlist(p.summary), tracks = p.entries.map(map::song))
    }

    override suspend fun artist(id: String): ArtistPage {
        val a = io { client.getArtist(id) } ?: throw LibraryException(LibraryException.Reason.NOT_FOUND, "artist $id")
        val albums = a.albums.map(map::album).sortedByDescending { it.year ?: 0 }
        val head = map.artist(a).let { if (it.coverUrl == null) it.copy(coverUrl = albums.firstOrNull()?.coverUrl) else it }
        val top = runCatching { io { client.search3(a.name, 0, 0, 20) } }.getOrNull()
            ?.songs?.filter { it.artistId == id || it.artist == a.name }?.map(map::song).orEmpty()
        return ArtistPage(head, albums, top)
    }

    override suspend fun search(query: String): SearchHits = coroutineScope {
        val searchDeferred = async { io { client.search3(query, 8, 20, 30) } }
        val playlistsDeferred = async {
            runCatching { playlists() }.getOrDefault(emptyList())
                .filter { PlaylistPickerOrder.matches(it.title, query) }
        }
        val r = searchDeferred.await()
        SearchHits(r.songs.map(map::song), r.albums.map(map::album), r.artists.map(map::artist), playlistsDeferred.await())
    }

    override suspend fun lyrics(track: TrackItem): Lyrics? = try {
        io { client.lyricsFor(track.track.id, track.track.artist, track.track.title) }
    } catch (e: LibraryException) {
        // Out of reach (or a proxy answering for a server that is down) or a sign-in it no longer takes is no answer; any
        // other refusal means it has none to give.
        val down = ((e.cause as? SubsonicException)?.httpStatus ?: 0) >= 500
        if (down || e.reason == LibraryException.Reason.UNREACHABLE || e.reason == LibraryException.Reason.SIGN_IN_AGAIN) throw e
        null
    }

    override fun coverUrl(coverRef: String?, sizePx: Int): String? = coverRef?.let { client.coverArtUrl(it, sizePx) }

    // Android SubsonicMusicSource.writeActions: setRating 0–5, star / unstar through the song id.
    override val heart = HeartKind.FAVORITE

    override suspend fun setRating(songId: String, stars: Int) = io { client.setRating(songId, stars.coerceIn(0, 5)) }

    override suspend fun setStarred(track: TrackItem, starred: Boolean) = io {
        if (starred) client.star(track.track.id, null, null) else client.unstar(track.track.id, null, null)
    }

    override suspend fun isStarred(track: TrackItem): Boolean? = io { client.getSong(track.track.id) }?.starred

    // Artist and album favorites (Android `SubsonicMusicSource.setFavorite` / `setArtistFollowed`: star with artistId / albumId).
    override val favoriteItems: Boolean get() = true

    override suspend fun setFavorite(kind: ItemKind, id: String, on: Boolean) = io {
        val albumId = id.takeIf { kind == ItemKind.ALBUM }
        val artistId = id.takeIf { kind == ItemKind.ARTIST }
        val songId = id.takeIf { kind == ItemKind.SONG }
        if (on) client.star(songId, albumId, artistId) else client.unstar(songId, albumId, artistId)
    }

    // Playlists (Android `SubsonicMusicSource.addTracksToPlaylist` / `createPlaylist`).
    override val playlistWrites: Boolean get() = true

    override suspend fun writablePlaylists() = io { client.getPlaylists() }.filter { it.canWrite }.map(map::playlist)

    override suspend fun addToPlaylist(playlistId: String, songIds: List<String>) {
        if (songIds.isEmpty()) return
        io { client.updatePlaylist(playlistId, null, null, null, songIds, emptyList()) }
    }

    override suspend fun createPlaylist(name: String, songIds: List<String>): String {
        // As Android: create it empty, then add (so "created but not filled" is told apart).
        val created = io { client.createPlaylist(name, null, emptyList()) }
            ?: io { client.getPlaylists() }.lastOrNull { it.name == name && it.canWrite }?.let { com.gpo.yoin.shared.data.model.PlaylistDetail(it, emptyList()) }
            ?: throw LibraryException(LibraryException.Reason.OTHER, "createPlaylist returned no playlist")
        try {
            addToPlaylist(created.summary.id, songIds)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw PlaylistCreatedButNotFilled(e)
        }
        return created.summary.id
    }

    override suspend fun removeFromPlaylist(playlistId: String, songIds: List<String>, lastCopyOnly: Boolean) {
        if (songIds.isEmpty()) return
        // As Android: indexes from the playlist as the server holds it now (updatePlaylist checks nothing).
        val current = io { client.getPlaylist(playlistId) }?.entries.orEmpty().map { it.id }
        val wanted = songIds.toSet()
        val indexes = if (lastCopyOnly) {
            wanted.mapNotNull { id -> current.lastIndexOf(id).takeIf { it >= 0 } }
        } else {
            current.indices.filter { current[it] in wanted }
        }
        if (indexes.isEmpty()) return
        io { client.updatePlaylist(playlistId, null, null, null, emptyList(), indexes) }
    }

    override suspend fun deletePlaylist(playlistId: String) = io { client.deletePlaylist(playlistId) }

    /** Android `renamePlaylist`: `updatePlaylist` with the new name (the comment left as it is). */
    override suspend fun renamePlaylist(playlistId: String, name: String) =
        io { client.updatePlaylist(playlistId, name, null, null, emptyList(), emptyList()) }

    /**
     * Android `removeTracksFromPlaylist`: the index from the playlist as the server holds it now (`updatePlaylist`
     * checks nothing), the copy of [songId] nearest the page's row; already gone → nothing sent.
     */
    override suspend fun removePlaylistRow(playlistId: String, index: Int, songId: String): Int {
        val current = io { client.getPlaylist(playlistId) }?.entries.orEmpty().map { it.id }
        val at = nearestIndexOf(current, songId, index)
        if (at < 0) return -1
        io { client.updatePlaylist(playlistId, null, null, null, emptyList(), listOf(at)) }
        return at
    }

    /**
     * Undo: Subsonic only appends, so the songs from [position] on are taken off and put back after [songId] in one
     * `updatePlaylist` (servers remove before they add, Navidrome included); past the end it is a plain append.
     */
    override suspend fun restorePlaylistRow(playlistId: String, songId: String, position: Int) {
        val current = io { client.getPlaylist(playlistId) }?.entries.orEmpty().map { it.id }
        if (position >= current.size) {
            io { client.updatePlaylist(playlistId, null, null, null, listOf(songId), emptyList()) }
            return
        }
        val tail = current.drop(position)
        io { client.updatePlaylist(playlistId, null, null, null, listOf(songId) + tail, (position until current.size).toList()) }
    }

    // ---- links (Android `SubsonicMusicSource.createShareLink`): no public page; a share made on the server

    /** A server that refused for good (sharing off, no permission, no createShare): not asked again this session. */
    @Volatile
    private var sharesRefused = false

    override fun canShareLink(kind: ItemKind): Boolean = !sharesRefused && kind != ItemKind.ARTIST

    /**
     * `createShare` for the song / album / playlist (a playlist the server won't take is shared as its songs). Each call
     * makes a new share on the server, so it runs only on Copy link. A Subsonic error or HTTP 400 / 404 / 405 / 501
     * marks shares refused; a network failure or a 5xx doesn't.
     */
    override suspend fun createShareLink(kind: ItemKind, id: String, description: String?): String {
        if (!canShareLink(kind)) throw LibraryException(LibraryException.Reason.NOT_AVAILABLE, "shares refused")
        try {
            return try {
                client.createShare(listOf(id), description)
            } catch (refused: SubsonicException) {
                if (kind != ItemKind.PLAYLIST || refused.kind == SubsonicErrorKind.NETWORK || refused.kind == SubsonicErrorKind.HTTP) throw refused
                val songIds = client.getPlaylist(id)?.entries.orEmpty().map { it.id }
                if (songIds.isEmpty()) throw refused
                client.createShare(songIds, description)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SubsonicException) {
            if (isPermanentShareRefusal(e)) sharesRefused = true
            throw LibraryException(LibraryException.Reason.NOT_AVAILABLE, e.message ?: "createShare failed", e)
        }
    }

    private fun isPermanentShareRefusal(e: SubsonicException): Boolean = when (e.kind) {
        SubsonicErrorKind.NETWORK -> false
        SubsonicErrorKind.HTTP -> e.httpStatus in setOf(400, 404, 405, 501)
        else -> true
    }

    /**
     * Play reporting (Android `SubsonicApi.scrobble`): [submission] false = "now playing", true = a play heard at
     * [timeMs]. A song the server doesn't know throws [LibraryException] with [LibraryException.Reason.NOT_FOUND].
     */
    suspend fun scrobble(songId: String, submission: Boolean, timeMs: Long?) = io { client.scrobble(songId, submission, timeMs) }

    @Volatile private var playbackReport: Pair<Boolean, Long>? = null

    /**
     * Whether the server lists OpenSubsonic's `playbackReport` (Android `supportsPlaybackStateReport`). A yes is kept for
     * the session; a no (a plain Subsonic server, or no answer while offline) is asked again after ten minutes.
     */
    suspend fun supportsPlaybackReport(nowMs: Long = System.currentTimeMillis()): Boolean {
        playbackReport?.let { (yes, at) -> if (yes || nowMs - at < PLAYBACK_REPORT_RECHECK_MS) return yes }
        val yes = io { client.getOpenSubsonicExtensions() }.contains("playbackReport")
        playbackReport = yes to nowMs
        return yes
    }

    /** OpenSubsonic `reportPlayback` ([state] starting / playing / paused / stopped); never counts a play (`ignoreScrobble`). */
    suspend fun reportPlayback(songId: String, state: String, positionMs: Long) = io { client.reportPlayback(songId, state, positionMs) }

    override suspend fun playlistContains(playlistId: String, songId: String): Boolean =
        io { client.getPlaylist(playlistId) }?.entries.orEmpty().any { it.id == songId }

    override fun close() = client.close()

    private companion object {
        const val PLAYBACK_REPORT_RECHECK_MS = 10L * 60 * 1_000
    }
}
