package com.gpo.yoin.data.inbox.image

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.local.InboxCopiedRow
import com.gpo.yoin.data.local.InboxImageRow
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.shared.openin.YoinCopiedTextReader
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinTextSongRule
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.testProfile
import com.gpo.yoin.testutil.testTrack
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What was copied in another app and came back to a picture (YOI-226): its songs on the list, its links beside them. */
@RunWith(RobolectricTestRunner::class)
class CopiedIntoPicturesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var database: YoinDatabase
    private lateinit var repository: InboxRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), YoinDatabase::class.java)
            .allowMainThreadQueries().setQueryExecutor(Runnable::run).setTransactionExecutor(Runnable::run).build()
        repository = InboxRepository(database)
    }

    @After
    fun tearDown() = database.close()

    private val nav = FakeMusicSource(id = MediaId.PROVIDER_SUBSONIC, profileId = "nav")
    private val spotify = FakeMusicSource(id = MediaId.PROVIDER_SPOTIFY, profileId = "sp")

    @Volatile
    private var online = true
    private val asked = AtomicInteger()

    private val accounts = object : InboxAccounts {
        override suspend fun profiles(): List<Profile> =
            listOf(testProfile(id = "nav", provider = MediaId.PROVIDER_SUBSONIC), testProfile(id = "sp", provider = MediaId.PROVIDER_SPOTIFY))
        override fun activeProfileId() = "nav"
        override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? {
            asked.incrementAndGet()
            return if (online) block(if (profileId == "sp") spotify else nav) else null
        }
    }

    /** What a short link leads to, once [follow] opens. */
    private var leadsTo = YoinMusicLinkKind.Album
    private var follow: CompletableDeferred<Unit>? = null
    private val following = CompletableDeferred<Unit>()

    private val lookup = object : MusicLinkLookup {
        override suspend fun resolve(link: YoinMusicLink): YoinMusicLink? {
            following.complete(Unit)
            follow?.await()
            return link.takeIf { online }?.copy(kind = leadsTo, id = "7g8H9i0JkL1a2B3c4D5e6F")
        }
        override suspend fun metadata(link: YoinMusicLink): MusicLinkMetadata? = if (!online) {
            null
        } else {
            MusicLinkMetadata(link.kind, title = "${link.kind} name", artist = "Otto Vale", artworkUrl = "https://covers.example/${link.id}.jpg")
        }
    }

    private lateinit var images: InboxImages

    private suspend fun picture(vararg songs: ImageSong): String {
        images = InboxImages(
            dir = tmp.newFolder(),
            repository = repository,
            reader = object : InboxTextReader {
                override suspend fun read(file: File): InboxTextRead = error("read already")
            },
            finder = ImageSongFinder(accounts, accountTimeoutMs = 500),
            links = lookup,
        )
        return repository.keepImage(
            hash = "h",
            origin = InboxOrigin.Picked,
            appName = null,
            image = { id ->
                InboxImageRow(
                    entryId = id, filePath = tmp.newFile().path, mimeType = "image/png", width = 1080, height = 2400, sizeBytes = 1L,
                    contentHash = "h", screenshot = true, appName = null, textState = InboxImageRow.TEXT_READ, text = "", linesJson = null, readAt = 1L,
                    songsState = InboxImageRow.SONGS_CHECKED, songsJson = ImageSong.encode(songs.toList()), checkedAt = 1L,
                )
            },
            copyExists = { true },
        ).result.entryId
    }

    private suspend fun names(id: String) = repository.pictures(id).songs.map { it.song.calledTitle to it.song.calledArtist }

    private suspend fun bring(id: String, text: String) = images.copied.bring(id, YoinCopiedTextReader.read(text), text)

    private suspend fun links(id: String) = repository.copiedOf(id).filter { it.kind == InboxCopiedRow.LINK }.map { CopiedLink.decode(it)!! }

    private fun has(vararg songs: Triple<String, String, String>) {
        nav.fakeLibrary.searchResults = SearchResults(tracks = songs.map { (id, title, artist) -> testTrack(id = MediaId.subsonic(id), title = title, artist = artist) })
    }

    private val list = "以下の通りです。\n1. 夜の庭 / 白瀬ナギ\n2. Citron / Otto Vale\n3. Glass Harbour / The Paper Lamps"
    private val album = "https://open.spotify.com/album/1a2B3c4D5e6F7g8H9i0JkL"
    private val track = "https://open.spotify.com/track/7k8L9m0N1o2P3q4R5s6T7u"

    @Test
    fun should_putEverySongOnTheListInOrder_andTakeThemAllBack_when_aTextComesBack() = runBlocking {
        val read = ImageSong("slow tram|", "Slow Tram", state = ImageSong.NOT_FOUND)
        val id = picture(read)
        online = false

        val arrival = bring(id, list)
        assertEquals(
            listOf("夜の庭" to "白瀬ナギ", "Citron" to "Otto Vale", "Glass Harbour" to "The Paper Lamps", "Slow Tram" to null),
            names(id),
        )
        assertEquals(3, arrival.songs.size)
        images.lookUp(arrival.songs.map { InboxImages.LookUp(id, it, "nav") }, justAdded = true)
        assertEquals("no network: they stay, and are looked for later", 3, images.unanswered.value.size)
        assertEquals(4, names(id).size)
        assertEquals(list, CopiedText.decode(repository.copiedOf(id).single())?.text)

        images.copied.takeBack(arrival)
        assertEquals(listOf("Slow Tram" to null), names(id))
        assertEquals(emptyList<InboxCopiedRow>(), repository.copiedOf(id))
    }

    @Test
    fun should_doubleNoSong_when_itIsOnTheListAlready() = runBlocking {
        val found = ImageSong(
            "citron|otto vale", "Citron", "Otto Vale", ImageSong.FOUND, profileId = "nav", provider = MediaId.PROVIDER_SUBSONIC,
            mediaId = "c", title = "Citron", artist = "Otto Vale",
        )
        val id = picture(found)
        val mine = images.add(id, ImageSong.added("Glass Harbour The Paper Lamps"))

        val arrival = bring(id, list)
        assertEquals("the one read is in its place in the text; the listener's own stays where it is", 3, names(id).size)
        assertEquals(listOf(mine.key), arrival.there)
        val songs = repository.pictures(id).songs
        assertEquals("what was found is known still", "c", songs.first { it.song.calledTitle == "Citron" }.song.mediaId)

        assertFalse("the same text again brings nothing", bring(id, list).isNew)
        assertEquals(1, repository.copiedOf(id).size)

        images.copied.takeBack(arrival)
        assertEquals(setOf(mine.key, found.key), repository.pictures(id).songs.mapTo(HashSet()) { it.key })
    }

    @Test
    fun should_takeInTheSongRead_when_theLookUpTellsTheyAreOne() = runBlocking {
        val misread = ImageSong(
            "glas harbor|", "Glas Harbor", null, ImageSong.FOUND, lines = listOf(2), profileId = "nav", provider = MediaId.PROVIDER_SUBSONIC,
            mediaId = "g", title = "Glass Harbour", artist = "The Paper Lamps",
        )
        val id = picture(misread, ImageSong("x|", "Something Else", state = ImageSong.NOT_FOUND))
        has(Triple("g", "Glass Harbour (Live)", "The Paper Lamps"))
        val arrival = bring(id, "1. Citron / Otto Vale\n2. Glass Harbour (Live) / The Paper Lamps")
        images.lookUp(listOf(InboxImages.LookUp(id, arrival.songs[1], "nav")), justAdded = true)

        val songs = repository.pictures(id).songs
        assertEquals(listOf("Citron", "Glass Harbour (Live)", "Something Else"), songs.map { it.song.calledTitle })
        assertEquals("g", songs[1].song.mediaId)
        assertTrue("it is named where the misread one was", songs[1].song.also.any { it.lines == listOf(2) })

        images.copied.takeBack(arrival)
        assertEquals(setOf("Glas Harbor", "Something Else"), repository.pictures(id).songs.mapTo(HashSet()) { it.song.candidateTitle })
    }

    private fun readAs(title: String, artist: String?, found: String, by: String, id: String) = ImageSong(
        "$title|", title, artist, ImageSong.FOUND, lines = listOf(2), profileId = "nav", provider = MediaId.PROVIDER_SUBSONIC,
        mediaId = id, title = found, artist = by,
    )

    @Test
    fun should_beOneSong_when_theOneReadWasFoundAsAnotherRelease() = runBlocking {
        // Read with a letter wrong in the artist, found as a remaster; the text would find the first release.
        val remaster = readAs("Citron", "0tt0 Va1e", "Citron (Remastered 2014)", "Otto Vale", "r")
        // Known by a name in other letters: only the look-up tells.
        val abroad = readAs("Glass Harb0ur", null, "Glass Harbour (Remastered 2019)", "ザ・ペーパーランプス", "m")
        // Another recording, and one by somebody else: songs of their own.
        val live = readAs("Citron (Live)", "Otto Vale", "Citron (Live)", "Otto Vale", "l")
        val other = readAs("Citron cover", null, "Citron", "Mara Lind", "o")
        val id = picture(remaster, abroad, live, other)
        has(Triple("g", "Glass Harbour", "ザ・ペーパーランプス"))

        val arrival = bring(id, "1. Glass Harbour / ザ・ペーパーランプス\n2. Citron / Otto Vale")
        images.lookUp(listOf(InboxImages.LookUp(id, arrival.songs[0], "nav")), justAdded = true)
        val songs = repository.pictures(id).songs
        assertEquals(listOf("Glass Harbour", "Citron", "Citron (Live) Otto Vale", "Citron cover"), songs.map { it.song.calledTitle })
        assertEquals("what was found is known still", "r", songs[1].song.mediaId)

        images.copied.takeBack(arrival)
        assertEquals(setOf("r", "m", "l", "o"), repository.pictures(id).songs.mapTo(HashSet()) { it.song.mediaId })
    }

    @Test
    fun should_beOneSong_when_onlyTheLookUpTellsTheArtistsAreOne() = runBlocking {
        val id = picture(readAs("Glass Harb0ur", null, "Glass Harbour (Remastered 2019)", "Paper Lamps", "m"))
        has(Triple("g", "Glass Harbour", "Paper Lamps"))
        val arrival = bring(id, "1. Glass Harbour / Paper Lamps Trio\n2. Citron / Otto Vale")
        assertEquals("not sure yet", 3, names(id).size)
        images.lookUp(listOf(InboxImages.LookUp(id, arrival.songs[0], "nav")), justAdded = true)
        assertEquals(listOf("Glass Harbour", "Citron"), names(id).map { it.first })
        assertEquals("g", repository.pictures(id).songs[0].song.mediaId)
    }

    @Test
    fun should_lookOnlyForWhatIsNew_when_theTextIsSplitAgain() = runBlocking {
        val id = picture()
        val arrival = bring(id, list)
        has(Triple("n", "夜の庭", "白瀬ナギ"))
        images.lookUp(listOf(InboxImages.LookUp(id, arrival.songs[0], "nav")), justAdded = true)
        val row = repository.copiedOf(id).single()
        val text = CopiedText.decode(row)!!

        // The second turned round, the third left out.
        val now = text.copy(
            lines = text.lines.mapIndexed { i, line ->
                when (i) {
                    2 -> line.copy(title = line.artist, artist = line.title)
                    3 -> line.copy(picked = false)
                    else -> line
                }
            },
        )
        val new = images.copied.split(row.id, now)
        assertEquals(1, new.size)
        assertEquals(listOf("夜の庭" to "白瀬ナギ", "Otto Vale" to "Citron"), names(id))
        assertEquals("n", repository.pictures(id).songs.first().song.mediaId)
        assertEquals(now, CopiedText.decode(repository.copiedOf(id).single()))

        // The text's own order, whenever a line came on.
        images.copied.split(row.id, CopiedText.of(text.text, YoinCopiedTextReader.split(text.text, YoinTextSongRule.Auto), YoinTextSongRule.Auto))
        assertEquals(listOf("夜の庭", "Citron", "Glass Harbour"), names(id).map { it.first })
    }

    @Test
    fun should_leaveTheTextAsTheListenerLeftIt_when_itIsCopiedAgain() = runBlocking {
        val id = picture()
        val arrival = bring(id, list)
        val before = CopiedText.decode(repository.copied(arrival.id!!)!!)!!
        val left = before.lines.indexOfFirst { it.title == "Citron" }
        val turned = before.lines.indexOfFirst { it.title == "Glass Harbour" }
        images.copied.split(arrival.id, before.toggled(left).swapped(turned))
        val songs = names(id)
        val kept = repository.copiedOf(id)
        assertEquals(listOf("夜の庭" to "白瀬ナギ", "The Paper Lamps" to "Glass Harbour"), songs)

        val again = bring(id, list.replace("\n", " \r\n") + "\n")
        assertFalse(again.isNew)
        assertEquals("the text itself is what is there", listOf(arrival.id), again.there)
        assertEquals(songs, names(id))
        assertEquals(kept, repository.copiedOf(id))

        assertTrue("one line more is another text", bring(id, "$list\n4. Slow Tram / June Alder").isNew)
        assertEquals(2, repository.copiedOf(id).size)

        images.copied.removeText(arrival.id)
        assertTrue("taken off, it comes as new", bring(id, list).isNew)
    }

    @Test
    fun should_keepTheAlbumBesideTheSongs_andReadItsName_when_theNetworkIsBack() = runBlocking {
        val id = picture()
        online = false
        val arrival = bring(id, "Listen to this! $album")
        images.copied.read(id)
        assertEquals(emptyList<Pair<String, String?>>(), names(id))
        assertEquals(listOf("open.spotify.com" to null), links(id).map { it.host to it.title })

        online = true
        images.copied.read(id)
        assertEquals("Album name", links(id).single().title)
        assertEquals(YoinMusicLinkKind.Album, links(id).single().music?.kind)
        assertFalse("once", bring(id, album).isNew)

        images.copied.takeBack(arrival)
        assertEquals(0, links(id).size)
    }

    @Test
    fun should_followAShortLink_when_itIsRead() = runBlocking {
        val id = picture()
        bring(id, "https://spotify.link/AbCdEfGh")
        images.copied.read(id)
        assertEquals("$album".substringBeforeLast('/') + "/7g8H9i0JkL1a2B3c4D5e6F", links(id).single().url)
        assertEquals("Album name", links(id).single().title)
    }

    @Test
    fun should_leaveAShortLinkGone_when_itWasTakenBackWhileItWasFollowed() = runBlocking {
        leadsTo = YoinMusicLinkKind.Track
        val gate = CompletableDeferred<Unit>().also { follow = it }
        val id = picture()
        val arrival = bring(id, SHORT)
        val reading = launch { images.copied.read(id) }
        following.await()
        images.copied.takeBack(arrival)
        gate.complete(Unit)
        reading.join()
        assertEquals(emptyList<Pair<String, String?>>(), names(id))
        assertEquals(emptyList<InboxCopiedRow>(), repository.copiedOf(id))
    }

    @Test
    fun should_takeBackTheSongAShortLinkLedTo() = runBlocking {
        leadsTo = YoinMusicLinkKind.Track
        val id = picture()
        val arrival = bring(id, SHORT)
        images.copied.read(id)
        assertEquals(listOf("Track name" to "Otto Vale"), names(id))
        images.copied.takeBack(arrival)
        assertEquals(emptyList<Pair<String, String?>>(), names(id))
    }

    @Test
    fun should_putALineRight_when_itIsJoinedCutOrTurnedRound() {
        val text = CopiedText("", lines = emptyList()).copy(text = list).by(YoinTextSongRule.Auto)
        assertEquals(listOf(null, "夜の庭", "Citron", "Glass Harbour"), text.lines.map { it.title })
        assertEquals("a line about the list is a title once it is taken", "以下の通りです。", text.toggled(0).lines[0].title)
        assertEquals("Otto Vale" to "Citron", text.swapped(2).lines[2].let { it.title to it.artist })
        val torn = CopiedText("Paper Moonrise\nHalf Lantern").let { t -> t.copy(lines = t.text.lines().map { CopiedLine(it, it) }) }
        val joined = torn.joined(0)
        assertEquals("Paper Moonrise" to "Half Lantern", joined.lines.single().let { it.title to it.artist })
        val cut = text.cut(2, text.lines[2].text.indexOf("Otto"))
        assertEquals(5, cut.lines.size)
        assertEquals(listOf("Citron" to null, "Otto Vale" to null), cut.lines.subList(2, 4).map { it.title to it.artist })
        assertEquals("nothing on one side: no cut", text, text.cut(2, 0))
        assertEquals(listOf("Citron / Otto Vale"), text.by(YoinTextSongRule.WholeLine).lines.mapNotNull { it.title }.filter { "Citron" in it })
    }

    @Test
    fun should_beASong_when_aSongsLinkComesBack() = runBlocking {
        val id = picture()
        val arrival = bring(id, "$track?si=1")
        val key = arrival.songs.single()
        assertEquals(listOf("open.spotify.com" to null), names(id))

        images.lookUp(id, key, "sp", justAdded = true)
        val song = repository.pictures(id).songs.single().song
        assertEquals("the account on its service has that very song", "7k8L9m0N1o2P3q4R5s6T7u", song.inAccount("sp").mediaId)
        assertEquals("Track name" to "Otto Vale", song.calledTitle to song.calledArtist)
        assertNull(song.answers["nav"])

        images.copied.takeBack(arrival)
        assertEquals(0, names(id).size)
    }

    private companion object {
        const val SHORT = "https://spotify.link/AbCdEf12"
    }
}
