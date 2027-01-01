package com.gpo.yoin.shared.portability.memories

import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.notes.NoteBacklinkKind
import com.gpo.yoin.shared.notes.NoteBacklinkTarget
import com.gpo.yoin.shared.notes.NoteBacklinkWriting
import com.gpo.yoin.shared.notes.NoteBacklinks
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.shared.notes.NoteMention
import com.gpo.yoin.shared.sync.testing.assertEquals
import com.gpo.yoin.shared.sync.testing.assertTrue
import kotlin.test.Test
import kotlin.test.assertNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest

/** The portioned transfer (YOI-248) from a Spotify account to an Apple Music one, on fakes. */
@OptIn(ExperimentalCoroutinesApi::class)
class TransferRunTest {
    private val store = FakeTransferStore()
    private val ledger = LinkedHashMap<String, String>()
    private val catalog = FakeCatalog()
    private val source = TransferAccount("s-spot", "spotify", "Old Spotify", null, "spot")
    private val target = TransferAccount("s-apple", "applemusic", "Apple Music", null, "apple")
    private val reports = ArrayList<TransferProgress>()

    private fun spot(id: String) = SourceRef("spotify", id)

    private fun apple(id: String) = TargetRef("applemusic", id)

    private inner class Sink(private val from: TransferAccount = source) : TransferSink {
        private val applier = MemoryTransferApplier(store)

        override suspend fun write(
            items: MemoryItems,
            tracks: List<TrackPick>,
            albums: List<AlbumPick>,
            ledger: Map<String, String>,
            mentions: TransferMentions,
            settled: Map<String, String>,
        ): Map<String, String> =
            (applier.applyPart(from, target, items, tracks, albums, ledger, mentions) { 99_000 }.ledgerEntries + settled)
                .also { this@TransferRunTest.ledger += it }

        override suspend fun relink(items: MemoryItems, ledger: Map<String, String>, mentions: TransferMentions) =
            applier.relink(from, target, items, ledger, mentions).ledgerEntries.also { this@TransferRunTest.ledger += it }

        override suspend fun albumOf(track: TargetRef) = store.links[listOf("apple", track.provider, track.id)]?.albumId
    }

    private class FakeCatalog : TransferCatalog {
        val tracks = mutableListOf<CatalogTrack>()
        val albums = mutableListOf<CatalogAlbum>()
        val artists = mutableListOf<CatalogArtist>()
        val described = HashMap<String, CatalogTrack>()
        val failures = ArrayDeque<Exception>()
        val searched = mutableListOf<String>()

        private fun answer() {
            failures.removeFirstOrNull()?.let { throw it }
        }

        private fun has(words: String, title: String?) = title != null && words.contains(title.substringBefore(" ("))

        override suspend fun describeTrack(ref: SourceRef) = described[ref.id]

        override suspend fun tracksByIsrc(isrcs: List<String>): Map<String, List<CatalogTrack>> {
            answer()
            return isrcs.associateWith { code -> tracks.filter { it.isrc == code } }
        }

        override suspend fun searchTracks(query: String): List<CatalogTrack> {
            searched += query
            answer()
            return tracks.filter { has(query, it.title) }
        }

        override suspend fun searchAlbums(query: String): List<CatalogAlbum> {
            searched += query
            answer()
            return albums.filter { has(query, it.name) }
        }

        override suspend fun searchArtists(query: String): List<CatalogArtist> = artists.filter { it.name == query }
    }

    private fun song(id: String, title: String, album: String? = null, albumName: String? = null, artist: String = "Artist", isrc: String? = null) =
        CatalogTrack(apple(id), title, artist, artistId = "ar-$artist", album = albumName, albumId = album, durationSec = 200, isrc = isrc)

    private fun note(id: String, track: String, text: String, title: String = "Song $track", at: Long = 1_000) =
        SourceNote(id, spot(track), text, at, at, title, "Artist", null)

    private fun mention(kind: MentionKind, id: String, title: String, provider: String = "spotify", artist: String? = "Artist") =
        NoteMarkup.serializeMention(NoteMention(kind, provider, id, title, artist))

    private fun TestScope.run(items: MemoryItems, seen: List<LeftItem> = emptyList()) =
        TransferRun(source, target, items, "key-spot", ledger.toMap(), catalog, Sink(), { currentTime }, seen) { reports += it }

    private fun copied(id: String) = store.songNotes[MigrationIds.derive("s-spot", id, "s-apple")]

    @Test
    fun should_copyWhatIsSureAndLeaveTheRest_when_nobodyIsAsked() = runTest {
        catalog.tracks += song("a1", "Song one", "al", "Album")
        catalog.tracks += song("a2", "Song two (Live)")
        val items = MemoryItems(
            songNotes = listOf(note("n1", "one", "sure"), note("n2", "two", "a live take is only offered"), note("n3", "three", "nowhere")),
            trackRatings = listOf(SourceTrackRating(spot("one"), 9f, 1_000), SourceTrackRating(spot("two"), 7f, 1_000)),
        )

        val end = run(items).run()

        assertEquals(5, end.total)
        assertEquals(2, end.moved)
        assertEquals(2, end.unsure)
        assertEquals(1, end.notFound)
        assertEquals(3, end.stays)
        assertEquals("a1", copied("n1")?.trackId)
        assertNull(copied("n2"))
        val unsure = end.left.single { it.status == MatchStatus.Uncertain }
        assertEquals(spot("two"), unsure.ref)
        assertEquals(listOf(apple("a2")), unsure.choices.map { it.ref })
        assertEquals("the song is placed on its album", "al", store.links[listOf("apple", "applemusic", "a1")]?.albumId)
    }

    @Test
    fun should_copyAnUnsureSongsMemories_when_thePersonPicksOne() = runTest {
        catalog.tracks += song("a2", "Song two (Live)", "al", "Album")
        val items = MemoryItems(
            songNotes = listOf(note("n2", "two", "text"), note("n1", "one", "like ${mention(MentionKind.Track, "two", "Song two")}")),
            trackRatings = listOf(SourceTrackRating(spot("two"), 7f, 1_000)),
        )
        catalog.tracks += song("a1", "Song one")
        val first = run(items).run()
        val unsure = first.left.single()

        val end = run(items, first.left).settle(mapOf(unsure to unsure.choices.single()))

        assertEquals(3, end.moved)
        assertEquals(0, end.stays)
        assertTrue(end.left.isEmpty())
        assertEquals("a2", copied("n2")?.trackId)
        assertEquals(TransferTrackRating(7f, 1_000), store.trackRatings[listOf("apple", "applemusic", "a2")])
        assertEquals("the link follows the pick", "like ${mention(MentionKind.Track, "a2", "Song two", "applemusic")}", copied("n1")?.content)
        assertEquals(TransferLedger.CHOSEN + "applemusic:a2", ledger["track:spotify:two"])
    }

    @Test
    fun should_writeInPortions_when_thereAreManySongs() = runTest {
        repeat(45) { catalog.tracks += song("a$it", "Song number$it") }
        val items = MemoryItems(songNotes = List(45) { note("n$it", "t$it", "text", title = "Song number$it", at = 1_000L + it) })

        val end = run(items).run()

        assertEquals(45, end.moved)
        assertEquals(listOf(0, 20, 40, 45), reports.map { it.moved }.distinct())
        assertEquals("the latest written first", "Song number44 Artist", catalog.searched.first())
    }

    @Test
    fun should_waitAndAskAgain_when_theServiceLimitsSearches() = runTest {
        catalog.tracks += song("a1", "Song one")
        catalog.failures += TransferPause(PauseReason.Limited)
        catalog.failures += TransferPause(PauseReason.Limited)

        val end = run(MemoryItems(songNotes = listOf(note("n1", "one", "text")))).run()

        assertEquals("a limit is never 'not found'", 1, end.moved)
        assertEquals(15_000L, currentTime)
        assertTrue(reports.any { it.waiting == PauseReason.Limited })
        assertNull(end.waiting)
    }

    @Test
    fun should_stopAndGoOnLater_when_theNetworkIsGone() = runTest {
        repeat(25) { catalog.tracks += song("a$it", "Song number$it") }
        val items = MemoryItems(
            songNotes = List(25) { note("n$it", "t$it", "text", title = "Song number$it", at = 1_000L - it) } + note("gone", "gone", "x", at = 5_000),
        )
        var asked = 0
        val flaky = object : TransferCatalog by catalog {
            override suspend fun searchTracks(query: String): List<CatalogTrack> =
                if (++asked > 24) throw TransferPause(PauseReason.Offline) else catalog.searchTracks(query)
        }
        val stopped = runCatching {
            TransferRun(source, target, items, null, ledger.toMap(), flaky, Sink(), { currentTime }) { reports += it }.run()
        }.exceptionOrNull()

        assertEquals(PauseReason.Offline, (stopped as? TransferStopped)?.reason)
        assertEquals("the first portion is there", 19, store.songNotes.size)
        val last = reports.last()
        assertEquals(1, last.notFound)

        catalog.searched.clear()
        val end = run(items, seen = last.left).run()

        assertEquals(25, end.moved)
        assertEquals(25, store.songNotes.size)
        assertEquals("only what was still open is looked for", 6, catalog.searched.size)
    }

    @Test
    fun should_notOfferSomethingElse_when_theAccountIsSignedOut() = runTest {
        catalog.failures += TransferPause(PauseReason.SignedOut)
        val stopped = runCatching { run(MemoryItems(songNotes = listOf(note("n1", "one", "text")))).run() }.exceptionOrNull()
        assertEquals(PauseReason.SignedOut, (stopped as? TransferStopped)?.reason)
        assertTrue(store.songNotes.isEmpty())
    }

    @Test
    fun should_findBySongCode_when_theNamesDoNotSettleIt() = runTest {
        catalog.tracks += song("a1", "七里香", isrc = "TWK970400001", artist = "周杰伦")
        catalog.described["one"] = CatalogTrack(apple("x"), "Common Jasmin Orange", "Jay Chou", durationSec = 200, isrc = "TWK970400001")
        val end = run(MemoryItems(trackRatings = listOf(SourceTrackRating(spot("one"), 9f, 1_000)))).run()
        assertEquals(1, end.moved)
        assertEquals(TransferTrackRating(9f, 1_000), store.trackRatings[listOf("apple", "applemusic", "a1")])
    }

    /** Nobody looks at a match before it is copied: another number in the title is another song. */
    @Test
    fun should_onlyOfferIt_when_theTitleIsClose() = runTest {
        catalog.tracks += song("a5", "Etude No. 5")
        catalog.albums += CatalogAlbum(apple("v1"), "Anthology 1", "Artist")
        val items = MemoryItems(
            songNotes = listOf(note("n55", "e55", "on the other one", title = "Etude No. 55")),
            trackRatings = listOf(SourceTrackRating(spot("e56"), 9f, 1_000)),
            albumReviews = listOf(SourceAlbumReview(spot("v12"), "A review", 1_000, 1_000)),
            trackFacts = mapOf(spot("e56") to SourceTrackFacts("Etude No. 56", "Artist", null, null, 200)),
            albumFacts = mapOf(spot("v12") to SourceAlbumFacts("Anthology 12", "Artist")),
        )

        val end = run(items).run()

        assertEquals(0, end.moved)
        assertEquals(3, end.left.count { it.status == MatchStatus.Uncertain })
        assertTrue(store.songNotes.isEmpty() && store.trackRatings.isEmpty() && store.albums.isEmpty())
    }

    // ---------------------------------------------------------------- albums

    private fun facts(title: String, album: String, albumId: String) = SourceTrackFacts(title, "Artist", album, albumId, 200)

    @Test
    fun should_notTrustOneSongOnAnotherAlbum_when_placingAnAlbumsReview() = runTest {
        catalog.tracks += song("a1", "Song one", "best", "The Very Best")
        val items = MemoryItems(
            trackRatings = listOf(SourceTrackRating(spot("one"), 9f, 1_000)),
            albumReviews = listOf(SourceAlbumReview(spot("al"), "A review", 1_000, 1_000)),
            trackFacts = mapOf(spot("one") to facts("Song one", "First Album", "al")),
        )
        val first = run(items).run()
        assertEquals("the best-of isn't it", MatchStatus.Uncertain, first.left.single().status)
        assertTrue(store.albums.isEmpty())

        catalog.albums += CatalogAlbum(apple("right"), "First Album", "Artist")
        run(items).run()
        assertEquals("A review", store.albums[listOf("apple", "applemusic", "right")]?.review)
    }

    @Test
    fun should_followItsSongs_when_theAlbumHasAnotherNameThere() = runTest {
        catalog.tracks += song("a1", "Song one", "fantasy", "范特西")
        catalog.tracks += song("a2", "Song two", "fantasy", "范特西")
        val items = MemoryItems(
            trackRatings = listOf(SourceTrackRating(spot("one"), 9f, 1_000), SourceTrackRating(spot("two"), 9f, 1_000)),
            albumRatings = listOf(SourceAlbumRating(spot("al"), 8f, 1_000)),
            trackFacts = mapOf(spot("one") to facts("Song one", "Fantasy", "al"), spot("two") to facts("Song two", "Fantasy", "al")),
        )
        assertEquals(3, run(items).run().moved)
        assertEquals(8f, store.albums[listOf("apple", "applemusic", "fantasy")]?.rating)
    }

    // ---------------------------------------------------------------- links in notes

    private fun writings() = store.songNotes.values.map {
        NoteBacklinkWriting(NoteBacklinkKind.SongNote, it.provider, it.trackId, null, it.content, it.createdAt, false, it.id)
    }

    private fun backlinksOf(id: String, title: String) =
        NoteBacklinks.find(writings(), NoteBacklinkTarget.Track("applemusic", id, title, "Artist"), "key-apple").map { it.writing.itemId }

    @Test
    fun should_linkBothWays_when_twoNotesMentionEachOther() = runTest {
        catalog.tracks += song("a1", "Song one")
        catalog.tracks += song("a2", "Song two")
        val items = MemoryItems(
            songNotes = listOf(
                note("n1", "one", "see ${mention(MentionKind.Track, "two", "Song two")}"),
                note("n2", "two", "see ${mention(MentionKind.Track, "one", "Song one")}"),
            ),
        )
        run(items).run()
        assertEquals("see ${mention(MentionKind.Track, "a2", "Song two", "applemusic")}", copied("n1")?.content)
        assertEquals("see ${mention(MentionKind.Track, "a1", "Song one", "applemusic")}", copied("n2")?.content)
        assertEquals(listOf("a2"), backlinksOf("a1", "Song one"))
        assertEquals(listOf("a1"), backlinksOf("a2", "Song two"))
    }

    @Test
    fun should_moveLinksToThingsWithoutMemories_and_keepTheOnesNotFound() = runTest {
        catalog.tracks += song("a1", "Song one")
        catalog.tracks += song("a9", "Just mentioned")
        catalog.albums += CatalogAlbum(apple("al9"), "Some Album", "Artist")
        catalog.artists += CatalogArtist(apple("ar9"), "Somebody")
        catalog.artists += CatalogArtist(apple("tw1"), "Twins")
        catalog.artists += CatalogArtist(apple("tw2"), "Twins")
        fun text(provider: String, track: String, album: String, somebody: String, singer: String) = listOf(
            mention(MentionKind.Track, track, "Just mentioned", provider),
            mention(MentionKind.Album, album, "Some Album", provider),
            mention(MentionKind.Artist, somebody, "Somebody", provider, null),
            mention(MentionKind.Artist, singer, "Artist", provider, null),
        ).joinToString(" ")
        val kept = mention(MentionKind.Track, "lost", "Lost") + mention(MentionKind.Artist, "tw", "Twins", artist = null) +
            mention(MentionKind.Track, "own", "Elsewhere", "subsonic")
        val items = MemoryItems(songNotes = listOf(note("n1", "one", text("spotify", "s9", "sal9", "sar9", "sar1") + " not " + kept)))

        val end = run(items).run()

        // The singer through the matched song, the other one by the exact name.
        assertEquals(text("applemusic", "a9", "al9", "ar9", "ar-Artist") + " not " + kept, copied("n1")?.content)
        assertEquals("mentions aren't Memories", 1, end.total)
        assertTrue(end.left.isEmpty())
        assertTrue(store.links.isEmpty())
    }

    @Test
    fun should_updateTheCopysLinks_when_aMentionedSongIsFoundLater() = runTest {
        catalog.tracks += song("a1", "Song one")
        catalog.tracks += song("a3", "Song three")
        val link = mention(MentionKind.Track, "two", "Song two")
        val items = MemoryItems(
            songNotes = listOf(
                note("n1", "one", "see $link"),
                note("n2", "two", "see ${mention(MentionKind.Track, "one", "Song one")}"),
                note("n3", "three", "and $link"),
                note("n4", "three", "or $link"),
            ),
            albumReviews = listOf(SourceAlbumReview(spot("al"), "with $link", 1_000, 1_000)),
        ).copy(albumFacts = mapOf(spot("al") to SourceAlbumFacts("Album", "Artist")))
        catalog.albums += CatalogAlbum(apple("al1"), "Album", "Artist")
        store.albums[listOf("apple", "applemusic", "al1")] = TransferAlbumRow(0f, "My own $link", 500, 500)
        run(items).run()
        assertEquals("not found: as written", "see $link", copied("n1")?.content)
        // The person edits one copy and deletes another.
        store.songNotes[copied("n3")!!.id] = copied("n3")!!.copy(content = "mine now, $link", updatedAt = 50_000)
        store.songNotes.remove(copied("n4")!!.id)

        catalog.tracks += song("a2", "Song two")
        run(items).run()

        val there = mention(MentionKind.Track, "a2", "Song two", "applemusic")
        assertEquals("see $there", copied("n1")?.content)
        assertEquals("an edited copy is the person's", "mine now, $link", copied("n3")?.content)
        assertNull(copied("n4"))
        assertEquals(
            "only the copied half of a joined review",
            "My own $link\n\n— 来自 Old Spotify\nwith $there",
            store.albums[listOf("apple", "applemusic", "al1")]?.review,
        )
        // The edited copy still counts: on Apple Music a link by the same name is the same song.
        assertEquals(listOf("a1", "a3"), backlinksOf("a2", "Song two"))
        assertEquals(listOf("a2"), backlinksOf("a1", "Song one"))

        // And once more: nothing left to do, nothing touched.
        val before = store.songNotes.toMap()
        run(items).run()
        assertEquals(before, store.songNotes.toMap())
    }

    @Test
    fun should_nameTheOldServer_when_aLinkStaysOnIt() = runTest {
        // A Subsonic id means something on its own server only: the copied link has to say which.
        val server = TransferAccount("s-sub", "subsonic", "Navidrome", "music.example.com", "sub")
        catalog.tracks += song("a1", "Song one")
        val link = mention(MentionKind.Track, "lost", "Lost", "subsonic")
        val items = MemoryItems(songNotes = listOf(SourceNote("n1", SourceRef("subsonic", "one"), "see $link", 1, 1, "Song one", "Artist", null)))

        TransferRun(server, target, items, "key-sub", ledger.toMap(), catalog, Sink(server), { currentTime }).run()

        val copy = store.songNotes.values.single()
        assertEquals("key-sub", NoteMarkup.mentions(copy.content).single().account)
        assertEquals("lost", NoteMarkup.mentions(copy.content).single().id)
    }
}
