package com.gpo.yoin.data.inbox

import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.OpenInMatcher
import com.gpo.yoin.data.search.toRef
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import kotlin.coroutines.cancellation.CancellationException

/** The listener's accounts as the Inbox reaches them (ProfileManager in the app, fakes in tests). */
interface InboxAccounts {
    /** Every configured account, the one in use first. */
    suspend fun profiles(): List<Profile>

    fun activeProfileId(): String?

    /** Runs [block] against [profileId]'s source (the live one, or one built for the call); null without one. */
    suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T?
}

/** What a search in one account found: the match, and a public cover the entry can borrow if it has none. */
data class InboxFound(val match: InboxMatch, val artworkUrl: String? = null)

/**
 * Finds an Inbox entry in one account with the app's own search and ranking: an ISRC lookup first where the
 * service has one, then the service's search for the link-cleaned keywords (OpenInMatcher, the ranking Open in
 * Yoin's searches use), taking the best hit only when the ranking counts it as the same song or album. Then asks
 * that library, where the service can tell, whether it already holds it.
 */
class InboxMatcher {

    /** Throws when the service can't be reached (the caller keeps no answer then). */
    suspend fun find(entry: InboxEntry, source: MusicSource): InboxFound = when (entry.kind) {
        InboxKind.Song -> findSong(entry, source)
        InboxKind.Album -> findAlbum(entry, source)
        // Never looked for per account (InboxKind.matchable): it opens from its link instead.
        // A picture isn't looked for itself: the songs read off it are (data/inbox/image).
        InboxKind.Playlist, InboxKind.Artist, InboxKind.Image -> InboxFound(InboxMatch(source.id, InboxMatch.State.NotFound))
    }

    private suspend fun findSong(entry: InboxEntry, source: MusicSource): InboxFound {
        val hit = findTrack(metadataOf(entry), source)
            ?: return InboxFound(InboxMatch(source.id, InboxMatch.State.NotFound))
        val inLibrary = trackInLibrary(hit, source)
        return InboxFound(
            match = InboxMatch(
                provider = source.id,
                state = InboxMatch.State.Found(
                    mediaId = hit.id.rawId,
                    title = hit.title ?: entry.title,
                    detail = hit.album,
                    year = hit.year,
                    inLibrary = inLibrary,
                ),
            ),
            artworkUrl = (hit.coverArt as? CoverRef.Url)?.url,
        )
    }

    /**
     * The song [meta] names in [source]: by ISRC where the service can look one up, else the service's search for
     * the cleaned keywords (then the title alone), taking the best hit only when the ranking counts it as the same
     * song. Null when nothing does; throws when the service can't be reached.
     */
    suspend fun findTrack(meta: MusicLinkMetadata, source: MusicSource, log: ((String) -> Unit)? = null): Track? {
        val byIsrc = meta.isrc?.let { isrc ->
            quietly { source.library().tracksByIsrc(listOf(isrc))[isrc]?.firstOrNull() }
                .also { log?.invoke("ISRC $isrc in ${source.id}: ${it?.describe() ?: "none"}") }
        }
        if (byIsrc == null && meta.isrc == null) log?.invoke("no ISRC: searching ${source.id}")
        return byIsrc ?: searchTrack(meta, source, OpenInMatcher.searchKeyword(meta), log)
            ?: OpenInMatcher.titleKeyword(meta)
                ?.takeIf { it != OpenInMatcher.searchKeyword(meta) }
                ?.let { searchTrack(meta, source, it, log) }
    }

    private suspend fun searchTrack(meta: MusicLinkMetadata, source: MusicSource, query: String?, log: ((String) -> Unit)? = null): Track? {
        val q = query?.takeIf(String::isNotBlank) ?: return null
        val ranked = OpenInMatcher.rankResults(meta, source.library().search(q))
        val best = ranked.results.tracks.firstOrNull { "song:${it.id.toRef().key}" in ranked.relevantKeys }
        log?.invoke(
            "search \"$q\" in ${source.id}: ${ranked.results.tracks.size} result(s), ${ranked.relevantKeys.size} the same song; " +
                "top ${ranked.results.tracks.take(3).joinToString { it.describe() }}; taking ${best?.describe() ?: "none"}",
        )
        return best
    }

    private fun Track.describe(): String = "\"$title\" — $artist (${id.rawId}${extras[Track.EXTRA_ISRC]?.let { ", $it" } ?: ""})"

    private suspend fun findAlbum(entry: InboxEntry, source: MusicSource): InboxFound {
        val meta = metadataOf(entry)
        val query = OpenInMatcher.searchKeyword(meta) ?: entry.title
        val ranked = OpenInMatcher.rankResults(meta, source.library().search(query))
        val hit = ranked.results.albums.firstOrNull { "album:${it.id.toRef().key}" in ranked.relevantKeys }
            ?: return InboxFound(InboxMatch(source.id, InboxMatch.State.NotFound))
        return InboxFound(
            match = InboxMatch(
                provider = source.id,
                state = InboxMatch.State.Found(
                    mediaId = hit.id.rawId,
                    title = hit.name,
                    detail = hit.artist,
                    year = hit.year,
                    trackCount = hit.songCount,
                    inLibrary = albumInLibrary(hit, source),
                ),
            ),
            artworkUrl = (hit.coverArt as? CoverRef.Url)?.url,
        )
    }

    private suspend fun trackInLibrary(track: Track, source: MusicSource): Boolean {
        if (track.isStarred) return true
        val caps = source.capabilities
        return when {
            Capability.LIBRARY_ADD in caps ->
                quietly { source.writeActions().libraryMembership(track.id).getOrNull() } == LibraryMembership.Added
            source.id == MediaId.PROVIDER_SPOTIFY && Capability.FAVORITES in caps ->
                quietly { source.writeActions().favoriteStates(listOf(track)).getOrNull()?.get(track.id) } == true
            else -> false
        }
    }

    private suspend fun albumInLibrary(album: Album, source: MusicSource): Boolean {
        if (album.isStarred) return true
        return if (Capability.ALBUM_SAVE in source.capabilities) {
            quietly {
                source.writeActions().favoriteStates(emptyList(), albums = listOf(album.id)).getOrNull()?.get(album.id)
            } == true
        } else {
            false
        }
    }

    private fun metadataOf(entry: InboxEntry) = MusicLinkMetadata(
        kind = if (entry.kind == InboxKind.Album) YoinMusicLinkKind.Album else YoinMusicLinkKind.Track,
        title = entry.title,
        artist = entry.artist,
        album = entry.album,
        isrc = entry.isrc,
        durationSec = entry.durationSec,
    )

    /** A read that may fail without failing the match (a library check, an ISRC lookup). */
    private suspend fun <T> quietly(block: suspend () -> T?): T? = try {
        block()
    } catch (c: CancellationException) {
        throw c
    } catch (_: Exception) {
        null
    }
}

/**
 * How 加入资料库 lands in one service (owner 2026-12-04: a song is favorited, an album is saved), by what the
 * service can do: a song is favorited ([Favorite]: Spotify's Liked Songs, Subsonic's star) or, on a service
 * whose songs go into a library instead, added ([AddToLibrary]: Apple Music); an album is saved ([SaveAlbum]:
 * Spotify), starred ([Favorite]: Subsonic stars albums) or, where only songs can be added, has its songs added
 * ([AddAlbumTracks]: Apple Music).
 */
enum class InboxLibraryRoute { Favorite, AddToLibrary, SaveAlbum, AddAlbumTracks, Unsupported }

fun inboxLibraryRoute(kind: InboxKind, capabilities: Set<Capability>): InboxLibraryRoute = when (kind) {
    InboxKind.Song -> when {
        Capability.FAVORITES in capabilities -> InboxLibraryRoute.Favorite
        Capability.LIBRARY_ADD in capabilities -> InboxLibraryRoute.AddToLibrary
        else -> InboxLibraryRoute.Unsupported
    }
    InboxKind.Album -> when {
        Capability.ALBUM_SAVE in capabilities -> InboxLibraryRoute.SaveAlbum
        Capability.FAVORITES in capabilities -> InboxLibraryRoute.Favorite
        Capability.LIBRARY_ADD in capabilities -> InboxLibraryRoute.AddAlbumTracks
        else -> InboxLibraryRoute.Unsupported
    }
    // A playlist or an artist kept from a link opens from the row; it isn't added to a library from there.
    InboxKind.Playlist, InboxKind.Artist, InboxKind.Image -> InboxLibraryRoute.Unsupported
}

/** Puts a found entry into one account's library (see [inboxLibraryRoute]). */
fun interface InboxLibraryWriter {
    suspend fun add(profileId: String, kind: InboxKind, id: MediaId): Result<Unit>
}

/** The write straight on a [source] (an account not in use: no caches of its own to keep in step). */
suspend fun MusicSource.addInboxEntry(kind: InboxKind, id: MediaId): Result<Unit> {
    val writes = writeActions()
    return when (inboxLibraryRoute(kind, capabilities)) {
        InboxLibraryRoute.Favorite -> writes.setFavorite(id, true)
        InboxLibraryRoute.AddToLibrary -> writes.addToLibrary(id).asInboxWrite()
        InboxLibraryRoute.SaveAlbum -> {
            val album = library().getAlbum(id) ?: Album(id, "", null, null, null, null, null, null, null)
            writes.setAlbumSaved(album, true)
        }
        InboxLibraryRoute.AddAlbumTracks ->
            addEveryTrack(library().getAlbum(id)?.tracks.orEmpty()) { writes.addToLibrary(it.id) }
        InboxLibraryRoute.Unsupported ->
            Result.failure(UnsupportedOperationException("This service can't add it to its library"))
    }
}

/**
 * A library add's answer as the Inbox reads it: in the library ([LibraryMembership.Added]) or on its way there
 * ([LibraryMembership.Pending]: Apple Music confirms later) is done; anything else the service said
 * ([LibraryMembership.NotAdded], [LibraryMembership.Unknown]) is a failure, so the entry comes back to the list.
 */
internal fun Result<LibraryMembership>.asInboxWrite(): Result<Unit> = fold(
    onSuccess = { membership ->
        if (membership == LibraryMembership.Added || membership == LibraryMembership.Pending) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException("The service didn't add it ($membership)"))
        }
    },
    onFailure = { Result.failure(it) },
)

/**
 * Adds an album's [tracks] one by one where only songs can be added (Apple Music), stopping at the first that
 * fails ([asInboxWrite]): an expired login or a lost connection on the first song doesn't send the rest.
 */
internal suspend fun <T> addEveryTrack(tracks: List<T>, add: suspend (T) -> Result<LibraryMembership>): Result<Unit> {
    if (tracks.isEmpty()) return Result.failure(IllegalStateException("The album has no songs to add"))
    for (track in tracks) {
        val result = add(track).asInboxWrite()
        if (result.isFailure) return result
    }
    return Result.success(Unit)
}
