package com.gpo.yoin.desktop.pages

import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.MemoryCopyRecord
import com.gpo.yoin.desktop.data.SearchHits
import com.gpo.yoin.desktop.data.StoreData
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.androidAlbumId
import com.gpo.yoin.desktop.data.androidSongId
import com.gpo.yoin.desktop.data.macAlbumId
import com.gpo.yoin.desktop.data.macTrackId
import com.gpo.yoin.desktop.data.provider
import com.gpo.yoin.desktop.data.sourceOfProvider
import com.gpo.yoin.desktop.player.DesktopPlayer
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.shared.data.model.MediaRef
import com.gpo.yoin.shared.memory.MemoryLedgerEntry
import com.gpo.yoin.shared.memory.ledgerAlbumKey
import com.gpo.yoin.shared.search.NOTE_SEEK_TIMEOUT_MS
import com.gpo.yoin.shared.search.NoteOpenAction
import com.gpo.yoin.shared.search.SearchAlbumRow
import com.gpo.yoin.shared.search.SearchArtistRow
import com.gpo.yoin.shared.search.SearchFilter
import com.gpo.yoin.shared.search.SearchPageLayout
import com.gpo.yoin.shared.search.SearchPageTile
import com.gpo.yoin.shared.search.SearchPlaylistRow
import com.gpo.yoin.shared.search.SearchQuery
import com.gpo.yoin.shared.search.SearchSection
import com.gpo.yoin.shared.search.SearchServiceRows
import com.gpo.yoin.shared.search.SearchSongRow
import com.gpo.yoin.shared.search.SearchTileKind
import com.gpo.yoin.shared.search.layoutSearchPage
import com.gpo.yoin.shared.search.noteOpenTarget
import com.gpo.yoin.shared.search.noteSeekReady
import com.gpo.yoin.shared.search.searchMemoryLedger
import com.gpo.yoin.shared.search.searchFilters
import com.gpo.yoin.shared.search.shownRows
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/*
 * Search's notes and memories on the Mac (YOI-81): :shared's search (com.gpo.yoin.shared.search, docs/search.md), the
 * same Android runs through data/search (MemorySearchService → searchMemoryLedger over its Room ledger, layoutSearchPage,
 * noteOpenTarget) and iOS through the YoinMemorySearch facade. The Mac hands it MacMemoryLedger's entries (every account's song notes, album notes,
 * reviews, Memory titles and scores, Android's ids) and its search's rows in Android's ids, and gets back the hits and
 * where each one opens. Matching (NFKD folding, case, width, accents), ranking and what a hit opens are :shared's.
 */

/** Search's type chips (Android's, :shared [searchFilters]). The Mac's search also reads the library's saved playlists on every service, so Playlists is always offered. */
fun desktopSearchFilters(): List<SearchFilter> = searchFilters(canSearchPlaylists = true, canReadPlaylists = true, savedLibrary = false)

/** The part of [this] [filter] lists ([shownRows]): All at most 40 of each type, a type all of its own, Memories none. */
fun SearchHits.shownFor(filter: SearchFilter): SearchHits = SearchHits(
    songs = songs.take(filter.shownRows(SearchSection.Songs, songs.size)),
    albums = albums.take(filter.shownRows(SearchSection.Albums, albums.size)),
    artists = artists.take(filter.shownRows(SearchSection.Artists, artists.size)),
    playlists = playlists.take(filter.shownRows(SearchSection.Playlists, playlists.size)),
)

/** The phone's AI Memory titles (synced `memory_title`), by ledger album key: a Memory without a title of yours is found by it. */
fun memoryAiTitles(d: StoreData): Map<String, String> = d.memoryCopies
    .filter { it.entityType == MemoryCopyRecord.ALBUM && !it.title.isNullOrBlank() }
    .associate { ledgerAlbumKey(it.accountId, it.provider, it.entityId) to it.title!! }

/** The search's rows as :shared reads them, in Android's ids (the ledger's), so a note joins the song it was written on. */
fun SearchHits.serviceRows(): SearchServiceRows = SearchServiceRows(
    songs = songs.map { t -> SearchSongRow(songRef(t), t.track.title, t.track.artist, t.track.album) },
    albums = albums.map { a -> SearchAlbumRow(MediaRef(a.source.provider(), androidAlbumId(a.source, a.id)), a.title, a.subtitle) },
    artists = artists.map { a -> SearchArtistRow(MediaRef(a.source.provider(), a.id), a.title) },
    playlists = playlists.map { p -> SearchPlaylistRow(MediaRef(p.source.provider(), p.id), p.title, p.subtitle) },
)

private fun songRef(t: TrackItem) = MediaRef(t.track.source.provider(), androidSongId(t.track.source, t.track.id))

/**
 * The notes and memories [query] meets, laid out against [hits] (:shared [layoutSearchPage]): [SearchPageLayout.memories]
 * is what the Memories chip lists, best first — a returned song with this account's note on it, a note on a song that
 * isn't returned, a returned album whose memory's words met the query, a memory on an album that isn't. Blank finds
 * nothing. Local and synchronous ([searchMemoryLedger], what Android's MemorySearchService runs over its ledger), so the
 * page shows these hits on the keystroke's frame, as it does the library's.
 */
fun searchMemories(
    query: String,
    hits: SearchHits,
    entries: List<MemoryLedgerEntry>,
    aiTitles: Map<String, String>,
    activeProfileId: String?,
): SearchPageLayout {
    val parsed = SearchQuery(query)
    if (parsed.isBlank || entries.isEmpty()) return SearchPageLayout.Empty
    val matches = searchMemoryLedger(entries, parsed, activeProfileId, aiTitles)
    if (matches.isEmpty) return SearchPageLayout.Empty
    return layoutSearchPage(parsed, hits.serviceRows(), matches, attachments = emptyMap(), activeProfileId = activeProfileId)
}

/**
 * Play-from-a-note's second half (Android SearchNotePlayback): once [macTrackId] is current and its length known
 * (:shared [noteSeekReady]), seek to [positionMs]. Gives up after [timeoutMs] (a provider that never reports it).
 */
suspend fun DesktopPlayer.seekWhenCurrent(macTrackId: String, positionMs: Long, timeoutMs: Long = NOTE_SEEK_TIMEOUT_MS) {
    if (positionMs <= 0L) return
    val ready = withTimeoutOrNull(timeoutMs) {
        state.first { s -> noteSeekReady(s.current?.id, s.durationMs ?: 0L, macTrackId) }
    }
    if (ready != null) seekTo(positionMs)
}

/** Where a note or memory hit leads on the Mac. */
sealed interface SearchHitOpen {
    /** Play [index] of the search's songs, then seek to [seekToMs] once it is current (:shared noteSeekReady), and show the Note panel. */
    data class PlaySong(val index: Int, val seekToMs: Long?) : SearchHitOpen

    /**
     * Open an album's page with its scrapbook ([focusTrackId]: on that song's entries), in [profileId]'s account; another
     * account's ([switchAccount]) after the switch notice, which names [subject].
     */
    data class OpenAlbum(
        val source: DesktopSource,
        val albumId: String,
        val profileId: String,
        val switchAccount: Boolean,
        val focusTrackId: String?,
        val subject: String,
        /** The returned album, when it is one: its page draws its head from it at once. */
        val item: LibraryItem? = null,
    ) : SearchHitOpen

    /** Nothing to open: a note whose song isn't returned and whose album the Mac can't tell. */
    data object None : SearchHitOpen
}

/**
 * Where [tile] (one of [SearchPageLayout.memories]) opens: a note by :shared's [noteOpenTarget] (on a returned song it
 * plays from the note's second; otherwise its album's scrapbook at the song), a memory its album's scrapbook (Android's
 * search opens the scrapbook too). [hits] are the rows the layout was made from.
 */
fun searchHitOpen(tile: SearchPageTile, hits: SearchHits, activeProfileId: String?): SearchHitOpen {
    fun album(provider: String, albumId: String, profileId: String, focusSong: String?, subject: String): SearchHitOpen {
        val source = sourceOfProvider(provider) ?: return SearchHitOpen.None
        return SearchHitOpen.OpenAlbum(
            source = source, albumId = macAlbumId(source, albumId), profileId = profileId,
            switchAccount = profileId != activeProfileId, focusTrackId = focusSong?.let { macTrackId(source, it) }, subject = subject,
        )
    }
    return when (tile.kind) {
        SearchTileKind.Song, SearchTileKind.Note -> {
            val note = tile.note ?: return SearchHitOpen.None
            val returned = if (tile.kind == SearchTileKind.Song) hits.songs.getOrNull(tile.index)?.let { songRef(it) } else null
            val target = noteOpenTarget(note, returned, activeProfileId)
            when (target.action) {
                NoteOpenAction.PlaySong -> SearchHitOpen.PlaySong(tile.index, target.seekToMs)
                NoteOpenAction.OpenAlbum -> {
                    val a = target.album ?: return SearchHitOpen.None
                    val focus = target.song?.takeIf { it.provider == a.provider }?.rawId
                    album(a.provider, a.rawId, target.profileId, focus, target.subject.orEmpty())
                }
                NoteOpenAction.None -> SearchHitOpen.None
            }
        }
        SearchTileKind.Album -> {
            val a = hits.albums.getOrNull(tile.index) ?: return SearchHitOpen.None
            SearchHitOpen.OpenAlbum(a.source, a.id, activeProfileId.orEmpty(), switchAccount = false, focusTrackId = null, subject = a.title, item = a)
        }
        SearchTileKind.Memory -> {
            val hit = tile.hit ?: return SearchHitOpen.None
            album(hit.album.provider, hit.album.albumId, hit.album.profileId, null, hit.album.name)
        }
        SearchTileKind.Artist, SearchTileKind.Playlist -> SearchHitOpen.None
    }
}
