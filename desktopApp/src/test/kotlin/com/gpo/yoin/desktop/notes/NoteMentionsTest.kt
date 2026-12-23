package com.gpo.yoin.desktop.notes

import androidx.compose.ui.text.SpanStyle
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.AlbumRatingRecord
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryContents
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.PlayRecord
import com.gpo.yoin.desktop.data.SearchHits
import com.gpo.yoin.desktop.data.StoreData
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.TrackSnapshot
import com.gpo.yoin.desktop.pages.highlightRange
import com.gpo.yoin.desktop.pages.localSearch
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.shared.notes.MentionAccountRef
import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.notes.NoteBacklinkKind
import com.gpo.yoin.shared.notes.NoteBacklinkTarget
import com.gpo.yoin.shared.notes.NoteBacklinkTrack
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.shared.notes.NoteMention
import com.gpo.yoin.shared.notes.NoteTool
import com.gpo.yoin.shared.notes.YoinMentionSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The desktop's notes logic around :shared: mentions' ids and landing, the picker's rows, the note field, 被提及, search folding. */
class NoteMentionsTest {
    private val nav = Account("nav", AccountKind.SUBSONIC, "Navidrome", "http://music.local", "demo")
    private val spot = Account("sp", AccountKind.SPOTIFY, "Spotify")

    // ------------------------------------------------------------------ ids and landing

    @Test
    fun mentionFor_keepsAndroidIds_andTheAccountKey() {
        val m = mentionFor(MentionKind.Track, DesktopSource.SPOTIFY_CONNECT, "spotify:track:abc", "Song", "Art", "Alb", "acc-1")
        assertEquals("spotify", m.provider)
        assertEquals("abc", m.id, "a Spotify mention keeps the bare id, as Android")
        assertEquals("acc-1", m.account)
        assertEquals("Alb", m.album)
        assertEquals("spotify:track:abc", macIdOf(MentionKind.Track, DesktopSource.SPOTIFY_CONNECT, m.id))
        val artist = mentionFor(MentionKind.Artist, DesktopSource.SUBSONIC, "ar-1", "Kiri", "ignored", null, null)
        assertNull(artist.artist, "an artist has no second name")
    }

    @Test
    fun subsonicAccountKey_isTheFingerprintId_untilABindingSaysOtherwise() {
        val minted = mentionAccountKey(nav)
        assertNotNull(minted)
        assertEquals(minted, mentionAccountKey(nav.copy(serverUrl = "http://music.local/")), "the same server however it is written")
        assertEquals("bound", mentionAccountKey(nav, "bound"))
        assertNull(mentionAccountKey(spot))
    }

    @Test
    fun resolver_ownIdLandsHere_otherAccountsElsewhere_unknownStaysWords() {
        val here = MentionAccountRef("nav", "subsonic", "k-nav")
        val names = MentionNames(
            songs = listOf(MentionName("t1", "Harbor", "Kiri", "Lights", albumMacId = "al-1")),
            albums = emptyList(), artists = emptyList(),
        )
        val own = NoteMention(MentionKind.Track, "subsonic", "t1", "Harbor", "Kiri", account = "k-nav")
        val landing = MentionResolver.resolve(own, here, names, emptyList())
        assertIs<MentionLanding.Here>(landing)
        assertEquals("al-1", landing.albumMacId, "the song's album comes from what the Mac knows")
        assertTrue(MentionResolver.isOwnAtOnce(own, here))

        val otherServer = NoteMention(MentionKind.Album, "subsonic", "al-9", "Elsewhere", null, account = "k-other")
        val others = listOf(here, MentionAccountRef("nav2", "subsonic", "k-other"))
        val away = MentionResolver.resolve(otherServer, here, MentionNames.Empty, others)
        assertIs<MentionLanding.Elsewhere>(away)
        assertEquals("nav2", away.profileId)

        val spotify = NoteMention(MentionKind.Album, "spotify", "xyz", "Nowhere", null)
        assertIs<MentionLanding.Unresolved>(MentionResolver.resolve(spotify, here, MentionNames.Empty, listOf(here)))
    }

    @Test
    fun resolver_anotherServiceMatchesByName() {
        val here = MentionAccountRef("nav", "subsonic", "k-nav")
        val names = MentionNames(emptyList(), listOf(MentionName("al-7", "Blue", "Joni Mitchell")), emptyList())
        val fromSpotify = NoteMention(MentionKind.Album, "spotify", "sp-blue", "Blue", "Joni Mitchell")
        val landing = MentionResolver.resolve(fromSpotify, here, names, listOf(here))
        assertIs<MentionLanding.Here>(landing)
        assertEquals("al-7", landing.macId)
    }

    // ------------------------------------------------------------------ the picker's rows

    @Test
    fun knownRows_putThePlayingSongFirst_thenPlays_notes_andKeptAlbums() {
        val d = StoreData(
            accounts = listOf(nav), activeAccountId = "nav",
            plays = listOf(PlayRecord(TrackSnapshot("t2", DesktopSource.SUBSONIC, "Night Drive", "Kiri", "Lights", "al-1", null, null), "nav")),
            notes = mapOf("subsonic:t3" to listOf(Note(text = "x", accountId = "nav", title = "Noted Song", artist = "Kiri"))),
        )
        val now = TrackItem(DesktopTrack("t1", DesktopSource.SUBSONIC, "Harbor", "Kiri", "Lights"), albumId = "al-1", artistId = "ar-1")
        val kept = listOf(LibraryItem("al-2", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Kept Album", "Kiri"))
        val rows = knownMentionRows(d, nav, now, kept) { null }
        assertEquals(listOf("t1", "t2", "t3"), rows.tracks.map { it.macId })
        assertEquals(YoinMentionSource.Current, rows.tracks.first().origin)
        assertEquals(listOf("al-1", "al-2"), rows.albums.map { it.macId }, "each album once")
        assertEquals(listOf("ar-1"), rows.artists.map { it.macId })
    }

    @Test
    fun ranking_titlePrefixFirst_fivePerKind_bestKindFirst() {
        val tracks = (1..8).map { MentionRow(MentionKind.Track, DesktopSource.SUBSONIC, "t$it", "Song $it", "Someone", origin = YoinMentionSource.Recent) }
        val albums = listOf(
            MentionRow(MentionKind.Album, DesktopSource.SUBSONIC, "a1", "New York", "Lou Reed", origin = YoinMentionSource.Recent),
            MentionRow(MentionKind.Album, DesktopSource.SUBSONIC, "a2", "Not it", "Nobody", origin = YoinMentionSource.Recent),
        )
        val ranked = rankMentionRows("new", MentionRows(tracks, albums))
        assertEquals(listOf("a1"), ranked.albums.map { it.macId }, "a known row that doesn't match drops out")
        assertTrue(ranked.tracks.isEmpty())
        assertEquals(MentionKind.Album, ranked.order.first())
        val all = rankMentionRows("song", MentionRows(tracks, albums))
        assertEquals(MENTION_ROWS_PER_KIND, all.tracks.size)
    }

    @Test
    fun localRows_searchLibraryAtOnce_neverPlaylists() {
        val contents = LibraryContents(
            recent = emptyList(),
            albums = listOf(LibraryItem("al-b", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Björk Live", "Björk")),
            artists = listOf(LibraryItem("ar-b", ItemKind.ARTIST, DesktopSource.SUBSONIC, "Björk")),
            playlists = listOf(LibraryItem("pl", ItemKind.PLAYLIST, DesktopSource.SUBSONIC, "Bjork mix")),
            songs = emptyList(),
            favorites = SearchHits(),
        )
        val rows = localMentionRows("bjork", MentionRows(), contents)
        assertEquals(listOf("al-b"), rows.albums.map { it.macId })
        assertEquals(listOf("ar-b"), rows.artists.map { it.macId })
        assertFalse(rows.all.any { it.macId == "pl" })
    }

    // ------------------------------------------------------------------ the note field

    @Test
    fun field_atOpensThePicker_pickReplacesTheToken_escKeepsItShut() {
        val f = NoteFieldState("")
        f.onEdit(androidx.compose.ui.text.input.TextFieldValue("hi @har", androidx.compose.ui.text.TextRange(7)))
        assertEquals("har", f.trigger?.query)
        f.dismissPicker()
        assertNull(f.trigger, "Esc leaves the @ as typed and the picker shut")
        f.onEdit(androidx.compose.ui.text.input.TextFieldValue("hi @harb", androidx.compose.ui.text.TextRange(8)))
        assertNull(f.trigger, "typing on after it doesn't reopen it")
        f.onEdit(androidx.compose.ui.text.input.TextFieldValue("hi @harb @k", androidx.compose.ui.text.TextRange(11)))
        assertEquals("k", f.trigger?.query, "another @ does")
        val m = NoteMention(MentionKind.Artist, "subsonic", "ar-1", "Kiri")
        f.insert(m)
        assertEquals("hi @harb " + NoteMarkup.serializeMention(m) + " ", f.text)
        assertNull(f.trigger)
    }

    @Test
    fun field_toolsApplyToTheSelection_andReadPressed() {
        val f = NoteFieldState("loud")
        f.onEdit(androidx.compose.ui.text.input.TextFieldValue("loud", androidx.compose.ui.text.TextRange(0, 4)))
        f.apply(NoteTool.Bold)
        assertEquals("**loud**", f.text)
        assertTrue(NoteTool.Bold in f.activeTools)
        f.apply(NoteTool.Checklist)
        assertTrue(f.text.startsWith("- [ ] "), f.text)
        assertTrue(NoteTool.Checklist in f.activeTools)
        f.setText("")
        f.apply(NoteTool.Mention)
        assertEquals("@", f.text)
        assertNotNull(f.trigger, "the bar's @ opens the picker")
    }

    // ------------------------------------------------------------------ read-only notes

    @Test
    fun markup_drawsResolvedMentionsAsSlots_unresolvedAsWords_andFindsTodoBoxes() {
        val a = NoteMention(MentionKind.Album, "subsonic", "al-1", "Lights")
        val b = NoteMention(MentionKind.Album, "subsonic", "al-2", "Gone")
        val text = "- [ ] hear " + NoteMarkup.serializeMention(a) + "\nthen " + NoteMarkup.serializeMention(b) + "\n- [x] done"
        val build = buildNoteMarkup(NoteMarkup.parse(text), SpanStyle(), { it.id == "al-1" }, null)
        assertEquals(1, build.mentions.size)
        assertEquals("Lights", build.mentions.single().mention.title)
        assertEquals(listOf(0, 2), build.todos.map { it.line })
        assertTrue("then Gone" in build.text.text, build.text.text)
        assertEquals("☐", build.text.text.substring(build.todos[0].start, build.todos[0].end))
        assertEquals(text.replace("- [ ] hear", "- [x] hear"), NoteMarkup.toggleChecklist(text, 0))
    }

    @Test
    fun pill_fitsItsNameButNeverTheLine() {
        val natural = mentionPillWidthEm(fontPx = 20f, nameWidthPx = 100, lineWidthPx = 1_000)
        assertEquals((20f * 1.97f + 101f) / 20f, natural, 0.01f)
        val capped = mentionPillWidthEm(fontPx = 20f, nameWidthPx = 2_000, lineWidthPx = 300)
        assertEquals(299f / 20f, capped, 0.01f)
    }

    // ------------------------------------------------------------------ 被提及

    @Test
    fun backlinks_findEveryWritingThatNamesTheAlbumOrItsSongs_newestFirst() {
        val album = NoteMention(MentionKind.Album, "subsonic", "al-1", "Lights", "Kiri")
        val song = NoteMention(MentionKind.Track, "subsonic", "t1", "Harbor", "Kiri")
        val d = StoreData(
            accounts = listOf(nav), activeAccountId = "nav",
            plays = listOf(PlayRecord(TrackSnapshot("t9", DesktopSource.SUBSONIC, "Elsewhere", "Mo", "Other", "al-9", null, "cover-9"), "nav")),
            notes = mapOf("subsonic:t9" to listOf(Note(id = "n1", atMs = 30_000, text = "sounds like " + NoteMarkup.serializeMention(song), createdAt = 2_000, accountId = "nav", title = "Elsewhere", artist = "Mo"))),
            albumNotes = mapOf("subsonic:album:al-9" to listOf(Note(id = "s1", text = "after " + NoteMarkup.serializeMention(album), createdAt = 3_000, accountId = "nav"))),
            albumRatings = listOf(AlbumRatingRecord("nav", "subsonic", "al-8", review = "nothing here", updatedAt = 4_000)),
        )
        val target = NoteBacklinkTarget.Album("subsonic", "al-1", "Lights", "Kiri", listOf(NoteBacklinkTrack("subsonic", "t1", "Harbor", "Kiri")))
        val links = findDeskBacklinks(d, target, "nav", null, BacklinkLookup.fromPlays(d))
        assertEquals(listOf(NoteBacklinkKind.AlbumNote, NoteBacklinkKind.SongNote), links.map { it.writing.kind })
        val songNote = links[1].writing.payload
        assertEquals("t9", songNote.macId)
        assertEquals("al-9", songNote.albumMacId, "the song's album comes from the plays, to open it")
        assertEquals(30_000L, songNote.positionMs)
        assertEquals("sounds like Harbor", links[1].snippet)
        assertEquals("Other", links[0].writing.payload.title, "an album note without a title takes the album's name from the plays")
    }

    @Test
    fun backlinks_markAnotherAccountsWritingAsElsewhere() {
        val album = NoteMention(MentionKind.Album, "spotify", "sp-1", "Blue", "Joni")
        val d = StoreData(
            accounts = listOf(nav, spot), activeAccountId = "nav",
            albumNotes = mapOf("subsonic:album:al-x" to listOf(Note(id = "s1", text = NoteMarkup.serializeMention(album), createdAt = 1, accountId = "nav", title = "X"))),
        )
        val target = NoteBacklinkTarget.Album("spotify", "sp-1", "Blue", "Joni")
        val links = findDeskBacklinks(d, target, "sp", null, BacklinkLookup())
        assertEquals(1, links.size)
        assertTrue(links.single().writing.elsewhere, "written in Navidrome, read on the Spotify album")
    }

    // ------------------------------------------------------------------ search folding

    @Test
    fun librarySearch_foldsAccentsAndWidth_andHighlightsTheOriginal() {
        val contents = LibraryContents(
            recent = emptyList(),
            albums = listOf(LibraryItem("a", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Homogenic", "Björk")),
            artists = listOf(LibraryItem("b", ItemKind.ARTIST, DesktopSource.SUBSONIC, "Björk"), LibraryItem("y", ItemKind.ARTIST, DesktopSource.SUBSONIC, "YOASOBI")),
            playlists = emptyList(),
            songs = listOf(TrackItem(DesktopTrack("s", DesktopSource.SUBSONIC, "Jóga", "Björk", "Homogenic"))),
            favorites = SearchHits(),
        )
        val hits = localSearch("bjork", contents)
        assertEquals(listOf("b"), hits.artists.map { it.id })
        assertEquals(listOf("a"), hits.albums.map { it.id }, "by its artist")
        assertEquals(listOf("s"), hits.songs.map { it.track.id })
        assertEquals(listOf("y"), localSearch("ｙｏａｓｏｂｉ", contents).artists.map { it.id })
        assertEquals(listOf("s"), localSearch("joga", contents).songs.map { it.track.id })
        assertEquals(listOf("s"), localSearch("joga bjork", contents).songs.map { it.track.id }, "title and artist together")
        assertEquals(0..4, highlightRange("Björk", "bjork"))
        assertEquals(4..8, highlightRange("The Björk", "BJÖRK"))
        assertTrue(highlightRange("Björk", "zz").isEmpty())
    }
}
