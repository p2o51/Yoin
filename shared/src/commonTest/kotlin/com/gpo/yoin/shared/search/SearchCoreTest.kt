package com.gpo.yoin.shared.search

import com.gpo.yoin.shared.data.model.MediaRef
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.shared.memory.MemoryLedgerEntry
import com.gpo.yoin.shared.memory.MemoryLedgerKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/**
 * The shared search core (Android's SearchMatchTest / MemorySearchTest / SearchPageTest cases), run on the
 * JVM and the iOS simulator: folding there goes through NSString's NFKD, so these pin that it folds the same.
 */
class SearchCoreTest {

    private fun strength(query: String, text: String) = SearchQuery(query).match(text).strength

    @Test
    fun should_gradeExactPrefixWordPrefixAndContains() {
        assertEquals(MatchStrength.Exact, strength("ヨルシカ", "ヨルシカ"))
        assertEquals(MatchStrength.Prefix, strength("ヨル", "ヨルシカ"))
        assertEquals(MatchStrength.WordPrefix, strength("dark", "The Dark Side of the Moon"))
        assertEquals(MatchStrength.Contains, strength("ark", "The Dark Side"))
        assertEquals(MatchStrength.None, strength("swim", "ヨルシカ"))
    }

    @Test
    fun should_foldCaseWidthAccentsAndSpacing_but_keepKanaVoicingAndHangul() {
        assertEquals("bjork", FoldedText.of("BJÖRK").text)
        assertEquals("radwimps", FoldedText.of("Ｒａｄｗｉｍｐｓ").text)
        assertEquals(FoldedText.of("ガール").text, FoldedText.of("ｶﾞｰﾙ").text)
        assertEquals("the band", FoldedText.of("  The   Band \n").text)
        assertEquals("five", FoldedText.of("ﬁve").text)
        assertEquals("creme brulee", FoldedText.of("Crème Brûlée").text)
        assertEquals("москва елка", FoldedText.of("Москва Ёлка").text)
        assertEquals("パピプペポ".length + 5, FoldedText.of("ﾊﾟﾋﾟﾌﾟﾍﾟﾎﾟ").text.length)
        assertEquals(MatchStrength.Exact, strength("ｶﾞｰﾙ", "ガール"))
        assertEquals(MatchStrength.None, strength("か", "が"))
        assertEquals(MatchStrength.None, strength("가", "각"))
        assertEquals("🎧 music 🌧️", FoldedText.of("🎧 Music 🌧️").text)
    }

    @Test
    fun should_equateChineseScriptsAndApostrophes_and_highlightTheOriginal() {
        assertEquals(MatchStrength.Exact, strength("告白气球", "告白氣球"))
        assertEquals(MatchStrength.Exact, strength("告白氣球", "告白气球"))
        listOf("dont stop", "don't stop", "don’t stop").forEach { typed ->
            listOf("Dont Stop", "Don't Stop", "Don’t Stop").forEach { assertEquals(MatchStrength.Exact, strength(typed, it)) }
        }
        val match = SearchQuery("dont stop").match("Please Don’t Stop!")
        assertEquals(7..16, match.originalRange)
        assertEquals(1..3, SearchQuery("周杰伦").match("《周杰倫》").originalRange)
    }

    /** What [query] lights in each of [fields], as the words lit. */
    private fun lit(query: String, vararg fields: String): List<List<String>> =
        SearchQuery(query).marks(*fields).mapIndexed { i, marks -> marks.map { fields[i].substring(it) } }

    @Test
    fun should_lightEachWordWhereItIsMet_when_theQueryIsSplitAcrossNames() {
        assertEquals(listOf(listOf("Blinding Lights"), listOf("Weeknd")), lit("blinding lights weeknd", "Blinding Lights", "The Weeknd"))
        assertEquals(listOf(listOf("Lights"), listOf("Weeknd")), lit("weeknd lights", "Blinding Lights", "The Weeknd"))
        // Two names run together, as Chinese is typed, in either script.
        assertEquals(listOf(listOf("七里香"), listOf("周杰倫")), lit("周杰伦七里香", "七里香", "周杰倫"))
        assertEquals(listOf(listOf("七里香"), listOf("周杰倫")), lit("周杰伦 七里香", "七里香", "周杰倫"))
        // Punctuation the query left out is no gap; a word between is.
        assertEquals(listOf(listOf("Heroes / Helden"), listOf("Bowie")), lit("heroes helden bowie", "Heroes / Helden", "David Bowie"))
        assertEquals(listOf(listOf("Dark", "Moon"), listOf("Floyd")), lit("floyd dark moon", "The Dark Side of the Moon", "Pink Floyd"))
        // Words of up to three letters only where a word starts, as rows are met.
        assertEquals(listOf(listOf("Blinding"), listOf("In")), lit("blinding in", "Blinding", "Men In Hats"))
    }

    @Test
    fun should_lightTheWholeQueryAlone_when_oneNameHasIt() {
        assertEquals(listOf(emptyList(), listOf("The Weeknd")), lit("the weeknd", "The Hills", "The Weeknd"))
        assertEquals(listOf(listOf("Don’t Stop"), emptyList()), lit("dont stop", "Don’t Stop", "Fleetwood Mac"))
        assertEquals(listOf(emptyList(), emptyList()), lit("swim", "Dune", "Ajala"))
        assertEquals(listOf(emptyList()), lit("  ", "Dune"))
    }

    @Test
    fun should_meetARowByItsWordsAcrossItsNames_but_aNoteOnlyByTheWholeQuery() {
        assertTrue(SearchQuery("weeknd blinding").holds("Blinding Lights", "The Weeknd", null))
        assertFalse(SearchQuery("weeknd blinding").holds("Blinding Lights", "Teddy Swims", null))
        assertFalse(SearchQuery("in the end").holds("Blinding", "The Bends", "Weekends"))
        val note = MemoryLedgerEntry(
            "s1", MemoryLedgerKind.SongNote, 1, me, null, text = "the lights went out, blinding", trackTitle = "x",
            songId = "tr-1", songProvider = "subsonic",
        )
        assertTrue(searchMemoryLedger(listOf(note), SearchQuery("blinding lights"), me).isEmpty)
    }

    @Test
    fun should_leadWithTheServicesOriginal_when_aCoverIsSpelledAsTyped() {
        fun songs(vararg rows: Pair<String, String>) = SearchServiceRows(
            songs = rows.mapIndexed { i, (title, artist) -> SearchSongRow(MediaRef("spotify", "$i"), title, artist, null) },
        )
        val cases = listOf(
            "dont stop me now" to songs("Don't Stop Me Now (Remastered 2011)" to "Queen", "DONT STOP ME NOW" to "Boys"),
            "告白气球" to songs("告白氣球" to "周杰倫", "告白气球" to "RosaXing"),
            "blinding lights weeknd" to songs("Blinding Lights" to "The Weeknd", "Blinding Lights Weeknd" to "Covers"),
        )
        cases.forEach { (query, rows) ->
            val page = layoutSearchPage(SearchQuery(query), rows, MemorySearchMatches.Empty, emptyMap(), me)
            assertEquals(SearchPageBest(SearchTileKind.Song, 0), page.best, query)
            assertEquals(rows.songs.indices.toList(), page.sections.single().tiles.map { it.index }, query)
        }
    }

    @Test
    fun should_showEveryRowInTheServicesOrder_when_noNameHoldsTheWords() {
        fun rows(song: String, artist: String) = SearchServiceRows(
            songs = List(20) { SearchSongRow(MediaRef("spotify", "s$it"), "$song $it", artist, null) },
            albums = List(2) { SearchAlbumRow(MediaRef("spotify", "a$it"), "$song $it", artist) },
            artists = listOf(SearchArtistRow(MediaRef("spotify", "r0"), artist)),
            playlists = listOf(SearchPlaylistRow(MediaRef("spotify", "p0"), "This Is $artist", "Spotify")),
        )
        val cases = listOf(
            "tylor swift" to rows("Love Story", "Taylor Swift"),
            "bohemain rapsody" to rows("Bohemian Rhapsody", "Queen"),
            "jay chou" to rows("七里香", "周杰倫"),
            "zhou jielun" to rows("晴天", "周杰倫"),
            "songs for a rainy night" to rows("Clair de Lune", "Debussy"),
        )
        cases.forEach { (query, rows) ->
            val page = layoutSearchPage(SearchQuery(query), rows, MemorySearchMatches.Empty, emptyMap(), me)
            assertEquals(null, page.best, query)
            assertEquals(SearchSection.entries.toList(), page.sections.map { it.section }, "$query: the default order")
            val songs = page.sections.first()
            assertEquals((0 until 20).toList(), songs.tiles.map { it.index }, query)
            assertEquals((0 until 12).toList(), songs.allRows.flatMap { it.tiles }.map { it.index }, query)
            assertEquals(8, songs.more, query)
            assertEquals(listOf(2, 1, 1), page.sections.drop(1).map { it.tiles.size }, query)
        }
    }

    @Test
    fun should_keepTheRowsWithoutTheWords_when_othersHaveThem() {
        val titles = listOf("Rain", "Umbrella", "Purple", "Set Fire", "Rain On Me", "Storm")
        val rows = SearchServiceRows(songs = titles.mapIndexed { i, t -> SearchSongRow(MediaRef("spotify", "$i"), t, "Someone", null) })
        val page = layoutSearchPage(SearchQuery("rain"), rows, MemorySearchMatches.Empty, emptyMap(), me)
        assertEquals(titles.indices.toList(), page.sections.single().allRows.flatMap { it.tiles }.map { it.index })
    }

    @Test
    fun should_mapAHitBackToTheOriginal_throughWidthFolding() {
        val match = SearchQuery("radio").match("Ｍｙ ＲＡＤＩＯ song")
        assertEquals(3..7, match.originalRange)
        val emoji = SearchQuery("falls").match("😀😀 falls")
        assertEquals(5..9, emoji.originalRange)
    }

    @Test
    fun should_cutALongTextAroundTheHit_withEllipses() {
        val text = "a".repeat(100) + " Peter Pan " + "b".repeat(100)
        val query = SearchQuery("peter pan")
        val fragment = query.fragment(query.match(text))!!
        assertTrue(fragment.text.startsWith("…") && fragment.text.endsWith("…"))
        assertEquals("Peter Pan", fragment.text.substring(fragment.highlight.first, fragment.highlight.last + 1))
        val short = query.fragment(SearchQuery("夏").match("あの夏の\n帰り道"))!!
        assertEquals(SearchFragment("あの夏の 帰り道", 2..2), short)
    }

    private val me = "p-me"
    private val other = "p-other"

    private fun album(profile: String, id: String, name: String, artist: String = "ヨルシカ") =
        MemoryLedgerAlbum(profile, "subsonic", id, name, artist, coverKey = null)

    @Test
    fun should_findAnotherAccountsNote_and_rankTitleOverBody() {
        val elsewhere = album(other, "a1", "盗作")
        val mine = album(me, "a2", "だから僕は音楽を辞めた")
        val entries = listOf(
            MemoryLedgerEntry("n1", MemoryLedgerKind.AlbumNote, 1, other, elsewhere, text = "雨の日に聴いた"),
            MemoryLedgerEntry("t", MemoryLedgerKind.Title, 5, me, mine, text = "雨の終わり"),
            MemoryLedgerEntry("r", MemoryLedgerKind.Review, 9, me, mine, text = "**雨**が来るたびに"),
        )
        val result = searchMemoryLedger(entries, SearchQuery("雨"), me)
        assertEquals(listOf("a2", "a1"), result.memories.map { it.album.albumId })
        assertEquals(MemoryHitField.Title, result.memories[0].field)
        assertTrue(result.memories[1].isOtherAccount)
    }

    @Test
    fun should_searchANotesWords_notItsMentionLinks() {
        val link = "[@晴天](yoin:track/subsonic:tr-1?a=%E5%91%A8)"
        val entry = MemoryLedgerEntry(
            "s1", MemoryLedgerKind.SongNote, 1, me, null, text = "with $link again", trackTitle = "x",
            songId = "tr-1", songProvider = "subsonic", positionMs = 84_000L,
        )
        val hit = searchMemoryLedger(listOf(entry), SearchQuery("晴天"), me).notes.single()
        assertEquals(SearchFragment("with 晴天 again", 5..6), hit.fragment)
        assertTrue(searchMemoryLedger(listOf(entry), SearchQuery("yoin"), me).isEmpty)
    }

    @Test
    fun should_attachOnlyOnTheExactAlbumInTheAccountInUse() {
        val mine = album(me, "a1", "x")
        val entries = listOf(
            MemoryLedgerEntry("t", MemoryLedgerKind.Title, 5, me, mine, text = "Title"),
            MemoryLedgerEntry("o", MemoryLedgerKind.Title, 5, other, album(other, "a1", "x"), text = "Other"),
        )
        val refs = listOf(MediaRef("subsonic", "a1"), MediaRef("subsonic", "a9"))
        val attached = memoryAttachments(refs, entries, me)
        assertEquals(setOf(MediaRef("subsonic", "a1")), attached.keys)
        assertEquals("Title", attached.values.single().title)
        assertTrue(memoryAttachments(refs, entries, null).isEmpty())
    }

    @Test
    fun should_joinThisAccountsNoteToItsSong_and_leadWithTheStrongName() {
        val song = SearchSongRow(MediaRef("subsonic", "s1"), "Ame", "Someone", "Record")
        val note = NoteSearchHit(
            "n1", me, "subsonic", "s1", "Ame", null, 1_000L, SearchFragment("雨", 0..0),
            SearchScore(MatchTier.Body, MatchStrength.Exact), 0L, false,
        )
        val artist = SearchArtistRow(MediaRef("subsonic", "r1"), "雨")
        val page = layoutSearchPage(
            SearchQuery("雨"), SearchServiceRows(songs = listOf(song), artists = listOf(artist)),
            MemorySearchMatches(notes = listOf(note)), emptyMap(), me,
        )
        val songs = page.sections.single { it.section == SearchSection.Songs }
        assertEquals("n1", songs.tiles.single().note?.entryId)
        assertTrue(songs.tiles.single().wide)
        assertEquals(SearchPageBest(SearchTileKind.Artist, 0), page.best)
        assertEquals(listOf("song:subsonic:s1"), page.memories.map { it.key })
        assertTrue(layoutSearchPage(SearchQuery(" "), SearchServiceRows(), MemorySearchMatches.Empty, emptyMap(), me).isEmpty)
    }

    @Test
    fun should_packALeadingFullRow_and_alternateWideSides() {
        val rows = packSearchTiles("ssssww".toList(), 3) { it == 'w' }
        assertEquals(listOf("ws", "ws", "ss"), rows.map { it.tiles.joinToString("") })
        assertEquals(listOf(false, true, false), rows.map { it.wideAtEnd })
    }

    /** The rows of [singles] numbered results and one note, read as the page is; the note itself left out. */
    private fun packedOrder(singles: Int, columns: Int, maxRows: Int): List<Int> =
        packSearchTiles((1..singles).toList() + 0, columns, maxRows) { it == 0 }.flatMap { it.tiles }.filter { it != 0 }

    @Test
    fun should_keepTheResultsInOrder_when_aNoteSitsAmongThem() {
        assertEquals((1..12).toList(), packedOrder(singles = 12, columns = 3, maxRows = 0))
        // What the page has no room for is the end of the list, not its middle.
        assertEquals((1..10).toList(), packedOrder(singles = 20, columns = 3, maxRows = 4))
        assertEquals((1..18).toList(), packedOrder(singles = 30, columns = 5, maxRows = 4))
    }

    @Test
    fun should_offerPlaylistsOnlyWhereTheyCanBeSearched() {
        assertFalse(SearchFilter.Playlists in searchFilters(canSearchPlaylists = false, canReadPlaylists = true, savedLibrary = false))
        assertFalse(SearchFilter.Playlists in searchFilters(canSearchPlaylists = true, canReadPlaylists = false, savedLibrary = true))
        assertEquals(SearchFilter.entries, searchFilters(canSearchPlaylists = true, canReadPlaylists = false, savedLibrary = false))
        assertEquals(40, SearchFilter.All.shownRows(SearchSection.Songs, 45))
        assertEquals(45, SearchFilter.Songs.shownRows(SearchSection.Songs, 45))
        assertEquals(0, SearchFilter.Memories.shownRows(SearchSection.Songs, 45))
    }

    @Test
    fun should_playAReturnedSongFromTheNotesSecond_or_openTheAlbumElsewhere() {
        val ledgerAlbum = album(other, "al-1", "盗作")
        val note = NoteSearchHit(
            "n1", other, "applemusic", "am-3", "雨とカプチーノ", ledgerAlbum, 84_000L, SearchFragment("x", IntRange.EMPTY),
            SearchScore.None, 0L, true,
        )
        val play = noteOpenTarget(note, MediaRef("applemusic", "am-3"), me)
        assertEquals(NoteOpenAction.PlaySong, play.action)
        assertEquals(84_000L, play.seekToMs)
        val open = noteOpenTarget(note, null, me)
        assertEquals(NoteOpenAction.OpenAlbum, open.action)
        assertEquals(MediaRef("subsonic", "al-1"), open.album)
        assertEquals(MediaRef("applemusic", "am-3"), open.song)
        assertTrue(open.switchAccount)
        assertEquals("雨とカプチーノ", open.subject)
        assertNull(noteOpenTarget(note.copy(positionMs = 0L), MediaRef("applemusic", "am-3"), me).seekToMs)
        assertEquals(NoteOpenAction.None, noteOpenTarget(note.copy(album = null), null, me).action)
        assertTrue(noteSeekReady("am-3", 1L, "am-3"))
        assertFalse(noteSeekReady("am-3", 0L, "am-3"))
    }

    @Test
    fun should_readNothing_when_theQueryIsBlank() = runTest {
        var reads = 0
        val service = MemorySearchService(
            object : MemorySearchPort {
                override suspend fun ledger(): List<MemoryLedgerEntry> {
                    reads++
                    return emptyList()
                }

                override suspend fun aiTitles(): Map<String, String> = emptyMap()
            },
        )
        assertTrue(service.search("  ", me).isEmpty)
        assertTrue(service.attachments(listOf(MediaRef("subsonic", "a")), null).isEmpty())
        assertEquals(0, reads)
        service.search("x", me)
        assertEquals(1, reads)
    }

    @Test
    fun should_keepPinnedBestMatchAsTopResult_when_queryCombinesTitleAndArtist() {
        val real = SearchSongRow(MediaRef("applemusic", "am-real"), "Blinding Lights", "The Weeknd", "After Hours")
        val cover = SearchSongRow(MediaRef("applemusic", "am-cover"), "Blinding Lights The Weeknd", "Pancadão GD Som", "Covers")
        val rows = SearchServiceRows(songs = listOf(real, cover))
        val page = layoutSearchPage(
            query = SearchQuery("Blinding Lights The Weeknd"),
            rows = rows,
            memories = MemorySearchMatches.Empty,
            attachments = emptyMap(),
            activeProfileId = me,
            pinnedBest = SearchPageBest(SearchTileKind.Song, 0),
            pinnedRelevantKeys = setOf("song:applemusic:am-real"),
        )
        assertEquals(SearchPageBest(SearchTileKind.Song, 0), page.best)
        val songsSection = page.sections.single { it.section == SearchSection.Songs }
        assertEquals(listOf(0, 1), songsSection.tiles.map { it.index })
        assertEquals("song:applemusic:am-real", songsSection.allRows.first().tiles.first().key)
    }
}
