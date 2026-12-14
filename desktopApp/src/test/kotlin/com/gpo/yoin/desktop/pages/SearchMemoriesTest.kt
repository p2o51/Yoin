package com.gpo.yoin.desktop.pages

import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.AlbumRatingRecord
import com.gpo.yoin.desktop.data.AlbumTitleRecord
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.MemoryCopyRecord
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.PlayRecord
import com.gpo.yoin.desktop.data.SearchHits
import com.gpo.yoin.desktop.data.StoreData
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.TrackSnapshot
import com.gpo.yoin.desktop.data.memories.MacMemoryLedger
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.shared.memory.MemoryLedgerEntry
import com.gpo.yoin.shared.memory.MemoryLedgerKind
import com.gpo.yoin.shared.search.MemoryHitField
import com.gpo.yoin.shared.search.SearchFilter
import com.gpo.yoin.shared.search.SearchTileKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * YOI-81: Search's notes and memories on the Mac are :shared's search over MacMemoryLedger — folded like Android and
 * iOS (case, width, accents), reaching album notes, reviews and Memory titles, not only song notes —, Android's type
 * chips, and each hit's target by :shared's noteOpenTarget (play from the note's second; else the album's scrapbook,
 * another account's after a switch).
 */
class SearchMemoriesTest {
    private val day = 86_400_000L
    private val now = 1_790_000_000_000L
    private val nav = Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", "http://x", "demo")
    private val mika = Account("nav2", AccountKind.SUBSONIC, "Navidrome · Mika", "http://y", "mika")

    private fun play(album: String, n: Int, title: String) =
        PlayRecord(TrackSnapshot("$album-t$n", DesktopSource.SUBSONIC, title, "Kiri Ono", "Harbor Lights", album, null, "cov-$album"), "nav", now - day)

    private val store = StoreData(
        accounts = listOf(nav, mika), activeAccountId = "nav",
        notes = mapOf("subsonic:h-t2" to listOf(Note(id = "sn", atMs = 74_000, text = "The kick finally lands at the bridge", accountId = "nav", createdAt = now - day, title = "Paper Lanterns"))),
        albumNotes = mapOf("subsonic:album:lt" to listOf(Note(id = "an", text = "Tidepools in Björk's light", accountId = "nav2", createdAt = now - 4 * day, title = "Low Tide", artist = "Mika"))),
        albumRatings = listOf(AlbumRatingRecord("nav", "subsonic", "h", 8.7f, "Walk home along the harbour", now - 3 * day, now - 3 * day)),
        albumMemoryTitles = listOf(AlbumTitleRecord("nav", "subsonic", "h", "Harbor at dusk", now - 2 * day)),
        memoryCopies = listOf(MemoryCopyRecord("nav2", "subsonic", MemoryCopyRecord.ALBUM, "lt", title = "Salt and slow water")),
        plays = listOf(play("h", 2, "Paper Lanterns")),
    )
    private val ledger = MacMemoryLedger.entries(store, emptyMap())
    private val aiTitles = memoryAiTitles(store)

    private val lanterns = TrackItem(DesktopTrack("h-t2", DesktopSource.SUBSONIC, "Paper Lanterns", "Kiri Ono", "Harbor Lights"), albumId = "h")
    private val harborAlbum = LibraryItem("h", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Harbor Lights", "Kiri Ono")

    private fun search(q: String, hits: SearchHits = SearchHits()) = searchMemories(q, hits, ledger, aiTitles, "nav").memories

    @Test
    fun should_findAlbumNotesReviewsAndTitles_foldedLikeAndroid() {
        // Accents and case: "BJORK" meets "Björk's" in another account's album note (the old substring search read
        // song notes only, and "bjork" never met "Björk").
        val bjork = search("BJORK").single()
        assertEquals(SearchTileKind.Memory, bjork.kind)
        assertEquals(MemoryHitField.AlbumNote, bjork.hit!!.field)
        assertTrue(bjork.hit!!.isOtherAccount)
        assertEquals("Salt and slow water", bjork.hit!!.title, "the phone's AI title names a Memory without your own")
        assertEquals("Björk", bjork.hit!!.fragment.text.substring(bjork.hit!!.fragment.highlight))

        // Width: full-width "ｋｉｃｋ" meets the song note.
        val kick = search("ｋｉｃｋ").single()
        assertEquals(SearchTileKind.Note, kick.kind)
        assertEquals(74_000L, kick.note!!.positionMs)

        // A review and a Memory title, both on album h.
        assertEquals(MemoryHitField.Review, search("along the harbour").single().hit!!.field)
        val dusk = search("dusk").single()
        assertEquals(MemoryHitField.Title, dusk.hit!!.field)
        assertEquals(8.7f, dusk.hit!!.albumScore)

        assertTrue(search("  ").isEmpty())
        assertTrue(search("kick", SearchHits()).isNotEmpty())
        assertTrue(searchMemories("kick", SearchHits(), emptyList(), emptyMap(), "nav").isEmpty)
    }

    @Test
    fun should_playFromTheNotesSecond_when_itsSongIsReturned_elseOpenTheScrapbookAtTheSong() {
        val hits = SearchHits(songs = listOf(TrackItem(DesktopTrack("x", DesktopSource.SUBSONIC, "Other", "A", "B")), lanterns))
        val joined = search("kick", hits).single()
        assertEquals(SearchTileKind.Song, joined.kind, "this account's note joins the returned song")
        assertEquals(SearchHitOpen.PlaySong(index = 1, seekToMs = 74_000L), searchHitOpen(joined, hits, "nav"))

        val loose = search("kick").single()
        assertEquals(
            SearchHitOpen.OpenAlbum(DesktopSource.SUBSONIC, "h", "nav", switchAccount = false, focusTrackId = "h-t2", subject = "Paper Lanterns"),
            searchHitOpen(loose, SearchHits(), "nav"),
        )
    }

    @Test
    fun should_openTheAlbumsScrapbook_forAMemory_andSwitchFirst_forAnotherAccounts() {
        val other = search("tidepools").single()
        assertEquals(
            SearchHitOpen.OpenAlbum(DesktopSource.SUBSONIC, "lt", "nav2", switchAccount = true, focusTrackId = null, subject = "Low Tide"),
            searchHitOpen(other, SearchHits(), "nav"),
        )
        val hits = SearchHits(albums = listOf(harborAlbum))
        val onReturned = search("along the harbour", hits).single()
        assertEquals(SearchTileKind.Album, onReturned.kind, "a memory's words on a returned album join it")
        val open = searchHitOpen(onReturned, hits, "nav") as SearchHitOpen.OpenAlbum
        assertEquals("h", open.albumId)
        assertFalse(open.switchAccount)
        assertEquals(harborAlbum, open.item)
        val standalone = search("along the harbour").single()
        assertEquals(SearchTileKind.Memory, standalone.kind)
        assertEquals(SearchHitOpen.OpenAlbum(DesktopSource.SUBSONIC, "h", "nav", false, null, "Harbor Lights"), searchHitOpen(standalone, SearchHits(), "nav"))
    }

    @Test
    fun should_matchTheMacsIdsToTheLedgersAndroidIds_when_joiningANoteToASpotifySong() {
        val album = MemoryLedgerAlbum("sp", "spotify", "alb1", "Night Drive", "Neon", null)
        val note = MemoryLedgerEntry(
            id = "song-note:1", kind = MemoryLedgerKind.SongNote, at = now, profileId = "sp", album = album,
            text = "the synth swell", trackTitle = "Overpass", songId = "abc", songProvider = "spotify", positionMs = 30_000,
        )
        val song = TrackItem(DesktopTrack("spotify:track:abc", DesktopSource.SPOTIFY_CONNECT, "Overpass", "Neon", "Night Drive"))
        val hits = SearchHits(songs = listOf(song))
        val tile = searchMemories("swell", hits, listOf(note), emptyMap(), "sp").memories.single()
        assertEquals(SearchTileKind.Song, tile.kind)
        assertEquals(SearchHitOpen.PlaySong(0, 30_000L), searchHitOpen(tile, hits, "sp"))
        val loose = searchMemories("swell", SearchHits(), listOf(note), emptyMap(), "sp").memories.single()
        assertEquals("spotify:track:abc", (searchHitOpen(loose, SearchHits(), "sp") as SearchHitOpen.OpenAlbum).focusTrackId)
        val noAlbum = searchMemories("swell", SearchHits(), listOf(note.copy(album = null)), emptyMap(), "sp").memories.single()
        assertEquals(SearchHitOpen.None, searchHitOpen(noAlbum, SearchHits(), "sp"), "nothing to open: no song returned, no album known")
    }

    @Test
    fun should_offerAndroidsChips_andListWhatEachShows() {
        assertEquals(listOf(SearchFilter.All, SearchFilter.Songs, SearchFilter.Albums, SearchFilter.Memories, SearchFilter.Artists, SearchFilter.Playlists), desktopSearchFilters())
        val many = SearchHits(
            songs = (1..50).map { TrackItem(DesktopTrack("s$it", DesktopSource.SUBSONIC, "S$it", "A", null)) },
            albums = listOf(harborAlbum),
            artists = listOf(LibraryItem("ar", ItemKind.ARTIST, DesktopSource.SUBSONIC, "Kiri Ono")),
        )
        assertEquals(40, many.shownFor(SearchFilter.All).songs.size)
        assertEquals(1, many.shownFor(SearchFilter.All).albums.size)
        assertEquals(SearchHits(songs = many.songs), many.shownFor(SearchFilter.Songs))
        assertEquals(SearchHits(albums = many.albums), many.shownFor(SearchFilter.Albums))
        assertTrue(many.shownFor(SearchFilter.Memories).isEmpty)
    }

    @Test
    fun should_seekOnceTheSongIsCurrent_andGiveUpOtherwise() = runBlocking {
        val player = FakeDesktopPlayer()
        val t = lanterns.track.copy(durationMs = 200_000)
        player.play(listOf(t), 0, 0)
        player.seekWhenCurrent("h-t2", 74_000)
        assertTrue("seekTo(74000)" in player.calls, "${player.calls}")
        player.calls.clear()
        player.seekWhenCurrent("not-playing", 10_000, timeoutMs = 50)
        player.seekWhenCurrent("h-t2", 0)
        assertTrue(player.calls.none { it.startsWith("seekTo") }, "${player.calls}")
    }
}
