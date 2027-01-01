package com.gpo.yoin.data.transfer.memories

import com.gpo.yoin.data.memory.LedgerAlbumLookup
import com.gpo.yoin.data.memory.MemoryLedgerRead
import com.gpo.yoin.data.memory.MemoryLedgerRows
import com.gpo.yoin.data.memory.readMemoryLedger
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.notes.BacklinkSource
import com.gpo.yoin.data.notes.BacklinkTarget
import com.gpo.yoin.data.notes.LocalMentionResolver
import com.gpo.yoin.data.notes.MentionAccount
import com.gpo.yoin.data.notes.MentionResolution
import com.gpo.yoin.data.notes.NoteBacklinkRepository
import com.gpo.yoin.data.notes.RoomMentionNameLookup
import com.gpo.yoin.data.search.MemorySearchSource
import com.gpo.yoin.data.sync.ActiveBinding
import com.gpo.yoin.data.sync.SyncKinds
import com.gpo.yoin.data.sync.backup.BackupTestDevice
import com.gpo.yoin.data.sync.engine.SyncEngine
import com.gpo.yoin.data.sync.engine.toWire
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.shared.notes.MentionAccountRef
import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.shared.notes.NoteMention
import com.gpo.yoin.shared.portability.memories.CatalogAlbum
import com.gpo.yoin.shared.portability.memories.CatalogTrack
import com.gpo.yoin.shared.portability.memories.InMemoryTransferLedger
import com.gpo.yoin.shared.portability.memories.LeftChoice
import com.gpo.yoin.shared.portability.memories.LeftItem
import com.gpo.yoin.shared.portability.memories.MatchStatus
import com.gpo.yoin.shared.portability.memories.MemoryItems
import com.gpo.yoin.shared.portability.memories.MigrationIds
import com.gpo.yoin.shared.portability.memories.SourceRef
import com.gpo.yoin.shared.portability.memories.TargetRef
import com.gpo.yoin.shared.portability.memories.TransferAccount
import com.gpo.yoin.shared.portability.memories.TransferCatalog
import com.gpo.yoin.shared.portability.memories.TransferLedger
import com.gpo.yoin.shared.portability.memories.TransferProgress
import com.gpo.yoin.shared.portability.memories.TransferRules
import com.gpo.yoin.shared.portability.memories.TransferRun
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MemoryTransferTest {
    private val device = BackupTestDevice()
    private val ledger = InMemoryTransferLedger()
    private val dao get() = device.db.syncDomainDao()

    @After
    fun tearDown() = device.close()

    private fun account(profile: String?, scope: String, provider: String, server: String? = null, name: String = scope) =
        TransferAccount(scope, provider, name, server, profile)

    /** One run from [src]'s Memories into [dst], with what earlier runs left in the ledger. */
    private suspend fun transfer(
        src: TransferAccount,
        dst: TransferAccount,
        catalog: TransferCatalog = FakeCatalog(),
        items: MemoryItems? = null,
        settle: Map<LeftItem, LeftChoice>? = null,
    ): TransferProgress {
        val run = TransferRun(
            source = src,
            target = dst,
            items = items ?: MemoryItems.fromProfile(device.db, src.localProfileId!!),
            sourceKey = null,
            ledger = ledger.read(src.scope, dst.localProfileId!!),
            catalog = catalog,
            sink = RoomTransferSink(device.db, src, dst, locked = { write -> write(ledger) }, clock = { 99_000 }),
            clock = { 99_000 },
        )
        return if (settle == null) run.run() else run.settle(settle)
    }

    private suspend fun seedSubsonic(profile: String) {
        device.note(profile, "n1", "t1", "first listen", at = 2_000)
        device.rate(profile, "t1", 9f, at = 2_100)
        device.rate(profile, "t2", 6f, at = 2_150)
        device.albumRating(profile, "al1", 8f, "Source review.", at = 2_300)
        device.albumNote(profile, "an1", "al1", "album note", at = 2_400)
        device.albumTitle(profile, "al1", "My Title", at = 2_500)
        device.memory(profile, "al1", "AI copy", "AI Title", at = 2_600)
        device.link(profile, "t1", "al1", at = 2_700)
    }

    // ---------------------------------------------------------------- same id space

    @Test
    fun should_copyEveryKindWithKeysAsIs_when_bothAccountsAreOnOneSubsonicServer() = runTest {
        device.addSubsonic("old", "https://music.example.com", "alice")
        device.addSubsonic("new", "https://music.example.com", "alice2")
        seedSubsonic("old")
        val src = account("old", "s-old", "subsonic", "music.example.com", "Old account")
        val dst = account("new", "s-new", "subsonic", "music.example.com")

        val catalog = FakeCatalog()
        val end = transfer(src, dst, catalog)

        assertEquals("nothing to match", 0, catalog.searches)
        assertEquals(0, end.stays)
        val note = dao.notesForProfile("new").single()
        assertEquals(MigrationIds.derive("s-old", "n1", "s-new"), note.id)
        assertTrue(note.id.startsWith("mig-") && note.id.length == 20)
        assertEquals("t1", note.trackId)
        assertEquals("the original stays", "old", dao.noteById("n1")?.profileId)
        assertEquals(9f, dao.trackRating("new", "t1", "subsonic")?.rating)
        assertFalse(dao.trackRating("new", "t1", "subsonic")!!.needsSync)
        val album = dao.albumRating("new", "al1", "subsonic")!!
        assertEquals(8f, album.rating)
        assertEquals("Source review.", album.review)
        assertFalse(album.ratingNeedsSync || album.reviewNeedsSync)
        assertEquals(MigrationIds.derive("s-old", "an1", "s-new"), dao.albumNotesForProfile("new").single().id)
        assertEquals("My Title", device.db.albumMemoryTitleDao().get("new", "subsonic", "al1")?.title)
        val memory = dao.memoryCopy("new", "subsonic", "album", "al1")!!
        assertEquals("AI Title", memory.title)
        assertEquals("AI copy", memory.copy)
        assertEquals("al1", dao.trackAlbumLink("new", "subsonic", "t1")?.albumId)
        assertEquals("source untouched", 1, dao.notesForProfile("old").size)
    }

    @Test
    fun should_skipWhatWasCopied_when_runAgain() = runTest {
        device.addSubsonic("old", "https://music.example.com", "alice")
        device.addSubsonic("new", "https://music.example.com", "alice2")
        seedSubsonic("old")
        val src = account("old", "s-old", "subsonic", "music.example.com")
        val dst = account("new", "s-new", "subsonic", "music.example.com")
        transfer(src, dst)
        // Changed there since: a second run leaves it alone.
        device.rate("new", "t2", 1f, at = 99_500)
        device.note("old", "n2", "t3", "written later", at = 5_000)

        transfer(src, dst)

        assertEquals(listOf("first listen", "written later"), dao.notesForProfile("new").map { it.content }.sorted())
        assertEquals(1f, dao.trackRating("new", "t2", "subsonic")?.rating)
    }

    @Test
    fun should_resolveConflictsByTheRules_when_theTargetAlreadyHasMemories() = runTest {
        device.addSubsonic("old", "https://music.example.com", "alice")
        device.addSubsonic("new", "https://music.example.com", "alice2")
        seedSubsonic("old")
        device.note("new", "own", "t1", "target's own note", at = 1_000)
        device.rate("new", "t1", 4f, at = 9_000) // newer: stays
        device.rate("new", "t2", 2f, at = 1_000) // older: replaced
        device.albumRating("new", "al1", 3f, "Target review.", at = 1_000)
        val src = account("old", "s-old", "subsonic", "music.example.com", "Old account")
        val dst = account("new", "s-new", "subsonic", "music.example.com")

        transfer(src, dst)

        assertEquals("notes are all kept", 2, dao.notesForProfile("new").size)
        assertEquals(4f, dao.trackRating("new", "t1", "subsonic")?.rating)
        assertEquals(6f, dao.trackRating("new", "t2", "subsonic")?.rating)
        val album = dao.albumRating("new", "al1", "subsonic")!!
        assertEquals(8f, album.rating)
        assertEquals("Target review.\n\n— 来自 Old account\nSource review.", album.review)
        assertFalse(album.ratingNeedsSync || album.reviewNeedsSync)
    }

    // ---------------------------------------------------------------- matching

    private val target = "spotify"

    private fun track(id: String, title: String, artist: String, album: String?, albumName: String? = null, isrc: String? = null, duration: Int? = 200) =
        CatalogTrack(TargetRef(target, id), title, artist, null, albumName, album, duration, isrc)

    private class FakeCatalog : TransferCatalog {
        val tracks = mutableListOf<CatalogTrack>()
        val albums = mutableListOf<CatalogAlbum>()
        val described = HashMap<String, CatalogTrack>()
        var searches = 0

        override suspend fun describeTrack(ref: SourceRef): CatalogTrack? = described[ref.id]

        override suspend fun tracksByIsrc(isrcs: List<String>): Map<String, List<CatalogTrack>> =
            isrcs.associateWith { isrc -> tracks.filter { it.isrc == isrc } }

        // A loose search: anything sharing a title word with the query (the matcher has to pick).
        private fun words(text: String) = text.lowercase().split(Regex("\\W+")).filter { it.length > 1 && it != "artist" }.toSet()

        override suspend fun searchTracks(query: String): List<CatalogTrack> {
            searches++
            return tracks.filter { words(it.title!!).intersect(words(query)).isNotEmpty() }
        }

        override suspend fun searchAlbums(query: String): List<CatalogAlbum> {
            searches++
            return albums.filter { words(it.name).intersect(words(query)).isNotEmpty() }
        }
    }

    @Test
    fun should_matchSongsAndInferAlbums_when_copyingToAnotherService() = runTest {
        device.addSubsonic("old", "https://music.example.com", "alice")
        device.addProfile("spot", "spotify", "Spotify")
        val p = "old"
        device.played(p, "t1", "Rain Song", "al1", "Rain Album", at = 1)
        device.played(p, "t2", "Sun Song", "al1", "Rain Album", at = 1)
        device.played(p, "t3", "Wind Song", "al2", "Wind Album", at = 1)
        device.played(p, "t4", "Obscure", "al3", "Nobody's Album", at = 1)
        device.rate(p, "t1", 9f, at = 2_000)
        device.rate(p, "t2", 8f, at = 2_000)
        device.rate(p, "t3", 7f, at = 2_000)
        device.rate(p, "t4", 5f, at = 2_000)
        device.note(p, "n-isrc", "t5", "matched by isrc", at = 2_000)
        device.albumRating(p, "al1", 9f, null, at = 2_000) // inferred from its matched songs
        device.albumRating(p, "al4", 6f, null, at = 2_000) // found by album search
        device.albumNote(p, "an4", "al4", "note on al4", at = 2_000)
        device.albumRating(p, "al5", 4f, null, at = 2_000) // unknown album: unmatched
        val catalog = FakeCatalog().apply {
            tracks += track("sp1", "Rain Song", "Artist", "spA", "Rain Album")
            tracks += track("sp2", "Sun Song", "Artist", "spA", "Rain Album")
            tracks += track("sp3a", "Wind Song (Live)", "Artist", "spW1")
            tracks += track("sp5", "Totally Different Name", "Artist", "spX", isrc = "ISRC5")
            described["t5"] = track("t5", "Fifth", "Artist", null, isrc = "ISRC5")
            albums += CatalogAlbum(TargetRef(target, "spAl4"), "Album al4", "Artist")
        }
        val src = account(p, "s-old", "subsonic", "music.example.com", "Navidrome")
        val dst = account("spot", "s-spot", "spotify")

        val end = transfer(src, dst, catalog)

        fun left(id: String) = end.left.single { it.ref.id == id }
        assertTrue("a live take is only offered", "sp3a" in left("t3").choices.map { it.ref.id })
        assertEquals(MatchStatus.Unmatched, left("t4").status)
        assertEquals(MatchStatus.Unmatched, left("al5").status)
        assertEquals(setOf("t3", "t4", "al5"), end.left.map { it.ref.id }.toSet())
        assertEquals(3, end.stays)
        assertEquals(9f, dao.trackRating("spot", "sp1", target)?.rating)
        assertEquals(8f, dao.trackRating("spot", "sp2", target)?.rating)
        assertNull("uncertain isn't copied unasked", dao.trackRating("spot", "sp3a", target))
        assertEquals("sp5", dao.notesForProfile("spot").single().trackId)
        assertEquals("by its ISRC", "Totally Different Name", dao.notesForProfile("spot").single().title)
        assertEquals(9f, dao.albumRating("spot", "spA", target)?.rating)
        assertEquals(6f, dao.albumRating("spot", "spAl4", target)?.rating)
        assertEquals("spAl4", dao.albumNotesForProfile("spot").single().albumId)
        assertEquals("matching teaches the album", "spA", dao.trackAlbumLink("spot", target, "sp1")?.albumId)
    }

    @Test
    fun should_pointMentionsAtTheTargetsIds_when_tracksAndAlbumsAreRematched() = runTest {
        device.addSubsonic("old", "https://music.example.com", "alice")
        device.addProfile("spot", "spotify", "Spotify")
        val p = "old"
        device.played(p, "t1", "Rain Song", "al1", "Rain Album", at = 1)
        device.played(p, "t2", "Sun Song", "al1", "Rain Album", at = 1)
        device.rate(p, "t2", 8f, at = 2_000)
        val sun = NoteMarkup.serializeMention(NoteMention(MentionKind.Track, "subsonic", "t2", "Sun Song", "Artist"))
        val rain = NoteMarkup.serializeMention(NoteMention(MentionKind.Album, "subsonic", "al1", "Rain Album", "Artist"))
        val unknown = NoteMarkup.serializeMention(NoteMention(MentionKind.Track, "subsonic", "t-gone", "Gone"))
        val artist = NoteMarkup.serializeMention(NoteMention(MentionKind.Artist, "subsonic", "ar1", "Artist"))
        device.note(p, "n1", "t1", "like $sun on $rain, not $unknown, by $artist", at = 2_000)
        device.albumNote(p, "an1", "al1", "**see** $sun", at = 2_000)
        device.albumRating(p, "al1", 9f, "the $sun moment", at = 2_001)
        val catalog = FakeCatalog().apply {
            tracks += track("sp1", "Rain Song", "Artist", "spA", "Rain Album")
            tracks += track("sp2", "Sun Song", "Artist", "spA", "Rain Album")
        }
        val src = account(p, "s-old", "subsonic", "music.example.com", "Navidrome")
        val dst = account("spot", "s-spot", "spotify")

        transfer(src, dst, catalog)

        val sp2 = NoteMarkup.serializeMention(NoteMention(MentionKind.Track, target, "sp2", "Sun Song", "Artist"))
        val spA = NoteMarkup.serializeMention(NoteMention(MentionKind.Album, target, "spA", "Rain Album", "Artist"))
        // remapped items point at the target; an unmapped track and the artist stay as written
        assertEquals("like $sp2 on $spA, not $unknown, by $artist", dao.notesForProfile("spot").single().content)
        assertEquals("**see** $sp2", dao.albumNotesForProfile("spot").single().content)
        assertEquals("the $sp2 moment", dao.albumRating("spot", "spA", target)?.review)
    }

    @Test
    fun should_copyAlbumNotesOnce_andSkipThemOnARerun() = runTest {
        device.addSubsonic("old", "https://music.example.com", "alice")
        device.addSubsonic("new", "https://music.example.com", "alice2")
        device.albumNote("old", "an1", "al1", "first", at = 2_000)
        device.albumNote("old", "an2", "al1", "second", at = 2_100)
        val src = account("old", "s-old", "subsonic", "music.example.com")
        val dst = account("new", "s-new", "subsonic", "music.example.com")

        transfer(src, dst)
        transfer(src, dst)

        assertEquals(
            setOf(MigrationIds.derive("s-old", "an1", "s-new"), MigrationIds.derive("s-old", "an2", "s-new")),
            dao.albumNotesForProfile("new").map { it.id }.toSet(),
        )
    }

    @Test
    fun should_retryUnmatchedAndReusePicks_when_runAgain() = runTest {
        device.addSubsonic("old", "https://music.example.com", "alice")
        device.addProfile("spot", "spotify", "Spotify")
        device.played("old", "t3", "Wind Song", "al2", "Wind Album", at = 1)
        device.played("old", "t4", "Obscure", "al3", "Nobody's Album", at = 1)
        device.rate("old", "t3", 7f, at = 2_000)
        device.rate("old", "t4", 5f, at = 2_000)
        val catalog = FakeCatalog().apply { tracks += track("sp3a", "Wind Song (Live)", "Artist", "spW1") }
        val src = account("old", "s-old", "subsonic", "music.example.com")
        val dst = account("spot", "s-spot", "spotify")
        val first = transfer(src, dst, catalog)
        val unsure = first.left.single { it.status == MatchStatus.Uncertain }
        transfer(src, dst, settle = mapOf(unsure to unsure.choices.first()))
        assertEquals(7f, dao.trackRating("spot", "sp3a", target)?.rating)

        catalog.tracks += track("sp4", "Obscure", "Artist", "spO")
        val again = transfer(src, dst, catalog)

        assertEquals(0, again.stays)
        assertEquals(5f, dao.trackRating("spot", "sp4", target)?.rating)
        assertEquals(TransferLedger.CHOSEN + "spotify:sp3a", ledger.read("s-old", "spot")["track:subsonic:t3"])
    }

    @Test
    fun should_copyFromTheReplica_when_theSourceIsOnlyInTheCloud() = runTest {
        device.addSubsonic("cloud", "https://music.example.com", "alice")
        device.addSubsonic("new", "https://music.example.com", "bob")
        seedSubsonic("cloud")
        // Publish "cloud" into the replica, then forget the profile: an account only in the cloud.
        val engine = SyncEngine(device.syncDb, device.adapters, "dev-a", { "Pixel 9" }, { 5_000 })
        engine.capture(listOf(ActiveBinding("cloud", "s-cloud", "subsonic")))
        val records = device.syncDb.syncDao().recordsInScope("s-cloud").map { it.toWire() }
        val items = MemoryItems.fromRecords(records, "s-cloud")

        transfer(
            account(null, "s-cloud", "subsonic", "music.example.com", "Alice"),
            account("new", "s-new", "subsonic", "music.example.com"),
            items = items,
        )

        // Track→album links aren't synced; album notes are (a sync kind since the notes revamp), once each.
        assertEquals(MigrationIds.derive("s-cloud", "an1", "s-new"), dao.albumNotesForProfile("new").single().id)
        assertEquals("first listen", dao.notesForProfile("new").single().content)
        assertEquals(8f, dao.albumRating("new", "al1", "subsonic")?.rating)
        assertEquals("AI Title", dao.memoryCopy("new", "subsonic", "album", "al1")?.title)
    }

    @Test
    fun should_bePublishedAsTheTargetsOwnChanges_when_syncCapturesAfterATransfer() = runTest {
        device.addSubsonic("old", "https://music.example.com", "alice")
        device.addSubsonic("new", "https://music.example.com", "alice2")
        seedSubsonic("old")
        transfer(account("old", "s-old", "subsonic", "music.example.com"), account("new", "s-new", "subsonic", "music.example.com"))
        val engine = SyncEngine(device.syncDb, device.adapters, "dev-a", { "Pixel 9" }, { 50_000 })

        val capture = engine.capture(listOf(ActiveBinding("new", "s-new", "subsonic")))

        val versions = capture.newVersions["s-new"].orEmpty()
        assertEquals(1, versions[SyncKinds.SONG_NOTE])
        assertEquals(2, versions[SyncKinds.TRACK_RATING])
        assertEquals(1, versions[SyncKinds.ALBUM_RATING])
        assertEquals(1, versions[SyncKinds.ALBUM_REVIEW])
        assertEquals(1, versions[SyncKinds.ALBUM_TITLE])
        assertEquals(1, versions[SyncKinds.MEMORY_TITLE])
        assertEquals(1, versions[SyncKinds.MEMORY_COPY])
    }

    @Test
    fun should_tellWhichIdsCanBeCopied() {
        val sub = account("a", "s-a", "subsonic", "music.example.com")
        val sameServer = account("b", "s-b", "subsonic", "MUSIC.example.com")
        val otherServer = account("c", "s-c", "subsonic", "other.example.com")
        val apple1 = account("x", "a-1", "applemusic")
        val apple2 = account("y", "a-2", "applemusic")
        val spotify1 = account("s1", "s-s1", "spotify")
        val spotify2 = account("s2", "s-s2", "spotify")

        assertTrue(TransferRules.compatible(sub, sameServer, SourceRef("subsonic", "1")))
        assertFalse(TransferRules.compatible(sub, otherServer, SourceRef("subsonic", "1")))
        assertTrue("catalog ids", TransferRules.compatible(apple1, apple2, SourceRef("applemusic", "1440857781")))
        assertFalse("library ids are per listener", TransferRules.compatible(apple1, apple2, SourceRef("applemusic", "library:i.abc")))
        assertFalse(TransferRules.compatible(apple1, apple2, SourceRef("applemusic", "i.abc")))
        assertFalse(TransferRules.compatible(apple1, apple2, SourceRef("applemusic", "l.abc")))
        assertTrue(TransferRules.compatible(spotify1, spotify2, SourceRef("spotify", "4uLU6hMCjMI75M1A2tKUQC")))
        assertFalse(TransferRules.compatible(sub, spotify1, SourceRef("subsonic", "1")))
        assertNotEquals(MigrationIds.derive("s-a", "n1", "s-b"), MigrationIds.derive("s-a", "n1", "s-c"))
        assertEquals(MigrationIds.derive("s-a", "n1", "s-b"), MigrationIds.derive("s-a", "n1", "s-b"))
    }

    @Test
    fun should_carryAlbumsOnlyPlaysKnow_when_copyingDirectly() = runTest {
        device.addSubsonic("old", "https://music.example.com", "alice")
        device.addSubsonic("new", "https://music.example.com", "alice2")
        device.rate("old", "t2", 6f, at = 2_000)
        device.played("old", "t2", "Second Song", "al1", "Rain Album", at = 1_500)
        device.played("old", "t9", "Never Rated", "al9", "Other Album", at = 1_500)

        transfer(account("old", "s-old", "subsonic", "music.example.com"), account("new", "s-new", "subsonic", "music.example.com"))

        assertEquals("al1", dao.trackAlbumLink("new", "subsonic", "t2")?.albumId)
        assertNull("only songs with Memories get a link", dao.trackAlbumLink("new", "subsonic", "t9"))
    }

    @Test
    fun should_mapTheLinksAlbumOnItsOwn_when_theAlbumIdIsLibraryOnly() = runTest {
        device.addProfile("apple1", "applemusic", "Apple 1")
        device.addProfile("apple2", "applemusic", "Apple 2")
        device.rate("apple1", "1440857781", 8f, at = 2_000, provider = "applemusic")
        device.link("apple1", "1440857781", "library:l.abc", at = 2_000, provider = "applemusic")
        device.link("apple1", "1440857782", "1440857700", at = 2_000, provider = "applemusic")
        device.rate("apple1", "1440857782", 7f, at = 2_000, provider = "applemusic")

        transfer(account("apple1", "a-1", "applemusic"), account("apple2", "a-2", "applemusic"))

        assertEquals("catalog song copied as is", 8f, dao.trackRating("apple2", "1440857781", "applemusic")?.rating)
        assertNull("a library album id isn't another listener's", dao.trackAlbumLink("apple2", "applemusic", "1440857781"))
        assertEquals("1440857700", dao.trackAlbumLink("apple2", "applemusic", "1440857782")?.albumId)
    }

    /** Notes of two songs that mention each other, an album and something the target doesn't have. */
    @Test
    fun should_keepLinksAndBacklinksRight_when_spotifyNotesGoToAppleMusic() = runTest {
        device.addProfile("spot", "spotify", "Spotify")
        device.addProfile("apple", "applemusic", "Apple Music")
        fun link(kind: MentionKind, provider: String, id: String, title: String) =
            NoteMarkup.serializeMention(NoteMention(kind, provider, id, title, "Artist"))
        device.note("spot", "na", "sA", "after ${link(MentionKind.Track, "spotify", "sB", "Title sB")}", at = 2_000, provider = "spotify")
        val gone = link(MentionKind.Track, "spotify", "sGone", "Nowhere else")
        val record = link(MentionKind.Album, "spotify", "sAl", "Only Mentioned")
        device.note("spot", "nb", "sB", "before ${link(MentionKind.Track, "spotify", "sA", "Title sA")}, $record, $gone", at = 2_000, provider = "spotify")
        fun apple(id: String, title: String) = CatalogTrack(TargetRef("applemusic", id), title, "Artist")
        val catalog = FakeCatalog().apply {
            tracks += apple("1001", "Title sA")
            tracks += apple("1002", "Title sB")
            albums += CatalogAlbum(TargetRef("applemusic", "2001"), "Only Mentioned", "Artist")
        }

        transfer(account("spot", "s-spot", "spotify"), account("apple", "s-apple", "applemusic"), catalog)

        val notes = dao.notesForProfile("apple").associateBy { it.trackId }
        assertEquals("after ${link(MentionKind.Track, "applemusic", "1002", "Title sB")}", notes.getValue("1001").content)
        assertEquals(
            "before ${link(MentionKind.Track, "applemusic", "1001", "Title sA")}, ${link(MentionKind.Album, "applemusic", "2001", "Only Mentioned")}, $gone",
            notes.getValue("1002").content,
        )
        // Both directions, read as the app reads them with the Apple Music account in use.
        suspend fun backlinks(target: BacklinkTarget) =
            NoteBacklinkRepository(device.db.noteMentionDao(), MutableStateFlow("apple")).observe(target).first()
                .map { it.source as BacklinkSource.SongNote }
                .filter { it.profileId == null }
                .map { it.noteId }
        val (copyA, copyB) = listOf("na", "nb").map { MigrationIds.derive("s-spot", it, "s-apple") }
        assertEquals(listOf(copyB), backlinks(BacklinkTarget.Track(MediaId("applemusic", "1001"), "Title sA", "Artist")))
        assertEquals(listOf(copyA), backlinks(BacklinkTarget.Track(MediaId("applemusic", "1002"), "Title sB", "Artist")))
        // What isn't on Apple Music opens in the old account.
        val resolver = LocalMentionResolver(
            account = { MentionAccount("apple", "applemusic") },
            names = RoomMentionNameLookup(device.db.noteMentionDao()),
            accounts = { listOf(MentionAccountRef("apple", "applemusic", null), MentionAccountRef("spot", "spotify", null)) },
        )
        val mention = NoteMarkup.mentions(notes.getValue("1002").content).last()
        assertEquals(MentionResolution.Elsewhere(mention, "spot", MediaId("spotify", "sGone")), resolver.resolve(mention))
        assertEquals("the source is as it was", 2, dao.notesForProfile("spot").count { it.content.contains("spotify") })
    }

    /** 全部 Memories, search and backlinks after a run, from the synced rows alone: no ledger, as on a second device. */
    @Test
    fun should_showEachMemoryOnce_when_bothAccountsAreShownTogether() = runTest {
        device.addProfile("spot", "spotify", "Spotify")
        device.addProfile("apple", "applemusic", "Apple Music")
        fun album(provider: String) = NoteMarkup.serializeMention(NoteMention(MentionKind.Album, provider, if (provider == "spotify") "sX" else "2002", "Other", "Artist"))
        device.note("spot", "na", "sA", "a note on ${album("spotify")}", at = 2_000, provider = "spotify")
        device.note("spot", "nb", "sB", "stays behind", at = 2_000, provider = "spotify")
        device.rate("spot", "sA", 9f, at = 2_100, provider = "spotify")
        device.rate("spot", "sB", 9f, at = 2_100, provider = "spotify")
        device.played("spot", "sA", "Title sA", "sAl", "Record", at = 1_500, provider = "spotify")
        device.played("spot", "sB", "Title sB", "sAl", "Record", at = 1_500, provider = "spotify")
        val record = TargetRef("applemusic", "2001")
        val catalog = FakeCatalog().apply {
            tracks += CatalogTrack(TargetRef("applemusic", "1001"), "Title sA", "Artist", album = "Record", albumId = record.id)
            albums += CatalogAlbum(record, "Record", "Artist")
            albums += CatalogAlbum(TargetRef("applemusic", "2002"), "Other", "Artist")
        }
        transfer(account("spot", "s-spot", "spotify"), account("apple", "s-apple", "applemusic"), catalog)
        val copy = MigrationIds.derive("s-spot", "na", "s-apple")
        val lookup = LedgerAlbumLookup { profile, provider, id ->
            MemoryLedgerAlbum(profile, provider, id, "Record", "Artist", null).takeIf { id == "2001" }
        }

        suspend fun ledger(): MemoryLedgerRead {
            val ledgerDao = device.db.memoryLedgerDao()
            val rows = MemoryLedgerRows(
                songNotes = ledgerDao.songNotes(),
                trackRatings = ledgerDao.trackRatings(),
                albumFacts = ledgerDao.albumFacts(),
            )
            return readMemoryLedger(rows, setOf("spot", "apple"), lookup = lookup)
        }
        fun MemoryLedgerRead.ids() = together.map { it.id }.toSet()

        assertEquals(
            setOf("song-note:$copy", "song-note:nb", "track-rating:apple|applemusic|1001", "track-rating:spot|spotify|sB"),
            ledger().ids(),
        )
        assertEquals("the source alone is whole", 4, ledger().all.count { it.profileId == "spot" })

        val search = MemorySearchSource(device.db.memoryLedgerDao(), { setOf("spot", "apple") }, lookup)
        assertEquals(listOf("song-note:$copy"), search.search("a note on", "apple").let { found -> found.memories.mapNotNull { it.entryId } + found.notes.map { it.entryId } }.distinct())

        // The mentioned album's page, in either account: the note once, this account's own.
        suspend fun backlinks(active: String, id: MediaId) =
            NoteBacklinkRepository(device.db.noteMentionDao(), MutableStateFlow(active))
                .observe(BacklinkTarget.Album(id, "Other", "Artist")).first()
                .map { (it.source as BacklinkSource.SongNote).noteId }
        assertEquals(listOf(copy), backlinks("apple", MediaId("applemusic", "2002")))
        assertEquals(listOf("na"), backlinks("spot", MediaId("spotify", "sX")))

        // Edited in the old account since: both say something of their own.
        dao.writeNote(dao.noteById("na")!!.copy(content = "a note, thought over", updatedAt = 900_000))
        assertTrue(setOf("song-note:na", "song-note:$copy").all { it in ledger().ids() })
    }

    @Test
    fun should_showANoteOnceAmongBacklinks_when_itsCopyStillNamesTheOldAccountsItem() = runTest {
        device.addProfile("spot", "spotify", "Spotify")
        device.addProfile("apple", "applemusic", "Apple Music")
        val gone = NoteMarkup.serializeMention(NoteMention(MentionKind.Album, "spotify", "sGone", "Nowhere else", "Artist"))
        device.note("spot", "na", "sA", "see $gone", at = 2_000, provider = "spotify")
        val catalog = FakeCatalog().apply { tracks += CatalogTrack(TargetRef("applemusic", "1001"), "Title sA", "Artist") }
        transfer(account("spot", "s-spot", "spotify"), account("apple", "s-apple", "applemusic"), catalog)

        val links = NoteBacklinkRepository(device.db.noteMentionDao(), MutableStateFlow("spot"))
            .observe(BacklinkTarget.Album(MediaId("spotify", "sGone"), "Nowhere else", "Artist")).first()

        assertEquals(listOf("na"), links.map { (it.source as BacklinkSource.SongNote).noteId })
    }

    @Test
    fun should_keepTheLedgerInTheSyncDatabase() = runTest {
        val stored = SyncMetaTransferLedger(device.syncDb)
        stored.write("s-a", "p1", mapOf("note:n1" to "copied|mig-1", "track:subsonic:1" to "unmatched"))
        stored.write("s-a", "p2", mapOf("note:n1" to "copied|mig-2"))

        assertEquals(mapOf("note:n1" to "copied|mig-1", "track:subsonic:1" to "unmatched"), stored.read("s-a", "p1"))
        assertEquals(mapOf("note:n1" to "copied|mig-2"), stored.read("s-a", "p2"))
        assertTrue(stored.read("s-b", "p1").isEmpty())
    }
}
