package com.gpo.yoin.data.inbox.image

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.inbox.InboxCoordinator
import com.gpo.yoin.data.inbox.InboxLibraryWriter
import com.gpo.yoin.data.inbox.InboxMatcher
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.local.InboxImageRow
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.shared.inbox.image.AccountAsking
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.OcrText
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.testProfile
import com.gpo.yoin.testutil.testTrack
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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

/**
 * The Inbox picture worker (YOI-97, the Fold's device test): what it does with a picture whose words are read, as
 * Gemini Nano and the listener's accounts can or can't answer.
 */
@RunWith(RobolectricTestRunner::class)
class InboxImagesWorkTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var database: YoinDatabase
    private lateinit var repository: InboxRepository

    /** The worker's own scope: Room answers off the test's thread, so the checks wait for what they expect. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), YoinDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        repository = InboxRepository(database)
    }

    @After
    fun tearDown() {
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        database.close()
    }

    private suspend fun waitFor(what: String, check: suspend () -> Boolean) = withTimeout(5_000) {
        while (!check()) delay(10)
        assertTrue(what, check())
    }

    private val nav = FakeMusicSource(id = MediaId.PROVIDER_SUBSONIC, profileId = "nav").apply {
        fakeLibrary.searchResults = SearchResults(tracks = listOf(testTrack(id = MediaId.subsonic("lemon"), title = "Lemon", artist = "米津玄師")))
    }

    /** How the account answers: reached, not reached (no source: signed out, offline), or never (a hung search). */
    private enum class Reach { Yes, No, Hangs }

    @Volatile
    private var reach = Reach.Yes

    /** How many times an account was asked for. */
    private val accountAsked = AtomicInteger()

    /** The listener's accounts (none: signed in nowhere). */
    @Volatile
    private var profiles = listOf(testProfile(id = "nav", provider = MediaId.PROVIDER_SUBSONIC))

    private val accounts = object : InboxAccounts {
        override suspend fun profiles(): List<Profile> = profiles
        override fun activeProfileId(): String = "nav"
        override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = when (reach.also { accountAsked.incrementAndGet() }) {
            Reach.Yes -> {
                gate?.await()
                block(others[profileId] ?: nav)
            }
            Reach.No -> null
            Reach.Hangs -> awaitCancellation()
        }
    }

    /** What accounts besides [nav] have. */
    private val others = HashMap<String, FakeMusicSource>()

    /** Held: an account answers once it opens. */
    @Volatile
    private var gate: CompletableDeferred<Unit>? = null

    private fun other(id: String, vararg songs: com.gpo.yoin.data.model.Track) {
        others[id] = FakeMusicSource(id = MediaId.PROVIDER_SUBSONIC, profileId = id).apply { fakeLibrary.searchResults = SearchResults(tracks = songs.toList()) }
        profiles = profiles + testProfile(id = id, provider = MediaId.PROVIDER_SUBSONIC)
    }

    private val lookupsAgain = MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    /** Nano, counted: it names Lemon by 米津玄師. */
    private val namesAsked = AtomicInteger()
    private val lemonNano = SongNameModel {
        namesAsked.incrementAndGet()
        NamesAnswer.Named(listOf(AiSongName("Lemon", "米津玄師", null)))
    }

    private val reader = object : InboxTextReader {
        override suspend fun read(file: File): InboxTextRead = error("these pictures are read already")
    }

    private val lemon = listOf(OcrLine("Lemon - 米津玄師", 40, 100, 600, 140))

    /** A picture whose words are read, its songs still to be looked for. */
    private suspend fun keepRead(lines: List<OcrLine>): String = repository.keepImage(
        hash = UUID.randomUUID().toString(),
        origin = InboxOrigin.Picked,
        appName = null,
        image = { id ->
            InboxImageRow(
                entryId = id, filePath = tmp.newFile().path, mimeType = "image/png", width = 1080, height = 2400,
                sizeBytes = 1L, contentHash = "h", screenshot = true, appName = null,
                textState = InboxImageRow.TEXT_READ, text = OcrText(lines).text, linesJson = OcrText.encode(lines), readAt = 1L,
                songsState = InboxImageRow.SONGS_PENDING, songsJson = null, checkedAt = null,
            )
        },
        copyExists = { true },
    ).result.entryId

    /** Where the last [images] keep theirs. */
    private lateinit var imageDir: File

    private fun images(
        names: ImageNameReader,
        onScreen: MutableStateFlow<Boolean> = MutableStateFlow(true),
        retryDelays: List<Long> = InboxImages.RETRY_DELAYS,
        reader: InboxTextReader = this.reader,
        finder: ImageSongFinder = ImageSongFinder(accounts, accountTimeoutMs = 300),
    ) =
        InboxImages(
            dir = tmp.newFolder().also { imageDir = it },
            repository = repository,
            reader = reader,
            finder = finder,
            names = names,
            onScreen = onScreen,
            lookupsAgain = lookupsAgain,
            retryDelays = retryDelays,
        ).also { it.start(scope) }

    private suspend fun state(id: String) = repository.image(id)?.songsState

    @Test
    fun should_throwAwayAPhotoNeverSaved_when_theAppStartsAgain() = runBlocking {
        val photos = tmp.newFolder("inbox-camera")
        val left = File(photos, "left.jpg").apply { writeText("a photo") }
        InboxImages(
            dir = tmp.newFolder(),
            repository = repository,
            reader = reader,
            finder = ImageSongFinder(accounts),
            names = ImageNameReader(device = { null }, cloud = { null }),
            onScreen = MutableStateFlow(true),
            photos = photos,
        ).start(scope)
        waitFor("the photo has gone") { !left.exists() }
    }

    @Test
    fun should_leaveAPictureForNano_whileYoinIsOffScreen_andReadItWhenYoinIsBack() = runBlocking {
        val onScreen = MutableStateFlow(false)
        val asked = AtomicInteger()
        val nano = SongNameModel {
            asked.incrementAndGet()
            if (onScreen.value) NamesAnswer.Named(listOf(AiSongName("Lemon", "米津玄師", null))) else NamesAnswer.Later
        }
        val id = keepRead(lemon)
        images(ImageNameReader(device = { nano }, cloud = { null }), onScreen)
        waitFor("Nano was asked") { asked.get() > 0 }

        val waiting = repository.image(id)!!
        assertEquals("not finished with the rules' answer", InboxImageRow.SONGS_PENDING, waiting.songsState)
        assertNull(waiting.namesBy)
        assertNull(waiting.songsJson)

        onScreen.value = true
        waitFor("read once Yoin is back") { repository.image(id)?.songsState == InboxImageRow.SONGS_CHECKED }
        val read = repository.image(id)!!
        assertEquals(InboxImageRow.SONGS_CHECKED, read.songsState)
        assertEquals(NamesBy.Device.code, read.namesBy)
        assertEquals(listOf(ImageSong.FOUND), ImageSong.decode(read.songsJson).map { it.state })
    }

    @Test
    fun should_readWithTheRulesAtOnce_when_thereIsNoNano_evenOffScreen() = runBlocking {
        val id = keepRead(lemon)
        images(ImageNameReader(device = { null }, cloud = { null }), MutableStateFlow(false))
        waitFor("read by the rules") { repository.image(id)?.songsState == InboxImageRow.SONGS_CHECKED }
        val read = repository.image(id)!!
        assertEquals(InboxImageRow.SONGS_CHECKED, read.songsState)
        assertEquals(NamesBy.Rules.code, read.namesBy)
    }

    @Test
    fun should_keepThePictureAsLongAsUndoIsOffered_when_theListenerAskedForMoreTime() = runBlocking {
        val now = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
        val images = InboxImages(
            dir = tmp.newFolder(),
            repository = repository,
            reader = reader,
            finder = ImageSongFinder(accounts, accountTimeoutMs = 300),
            clock = now::get,
            graceMs = { 121_000L },
        )
        val id = keepRead(lemon)
        repository.archive(id)

        now.addAndGet(119_000L)
        images.sweep()
        assertEquals("still there to come back", id, repository.image(id)?.entryId)

        now.addAndGet(5_000L)
        images.sweep()
        assertNull(repository.image(id))
    }

    @Test
    fun should_takeTheHandedCopiesAway_onceTheyAreOld_orTheirPictureIsGone() = runBlocking {
        val now = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
        val cache = tmp.newFolder()
        val shared = File(cache, InboxImages.SHARED_DIR)
        val images = InboxImages(
            dir = tmp.newFolder(),
            repository = repository,
            reader = reader,
            finder = ImageSongFinder(accounts, accountTimeoutMs = 300),
            clock = now::get,
            shared = shared,
        )
        val stays = keepRead(lemon)
        val goes = keepRead(listOf(OcrLine("晴天 - 周杰伦", 40, 100, 600, 140)))
        fun handed(entry: String) = File(shared, "$entry/one/Yoin.jpg").apply { parentFile!!.mkdirs(); writeText("copy") }
        val kept = handed(stays)
        val left = handed(goes)
        val notOurs = File(cache, "shared/lyrics.png").apply { writeText("another share's") }

        repository.archive(goes)
        images.sweep()
        assertTrue("may still be on its way out", left.exists())

        now.addAndGet(InboxImages.SHARED_MS + 1_000)
        images.sweep()
        assertFalse(File(shared, goes).exists())
        assertTrue("its picture is still in the Inbox", kept.exists())

        now.addAndGet(24 * 60 * 60_000L)
        images.sweep()
        assertFalse(kept.exists())
        assertTrue(notOurs.exists())
    }

    // ---- A look-up no account answered (the Fold: 查找歌曲 forever, Nano asked again on every new picture) ----

    @Test
    fun should_showTheNamesNotLookedFor_when_noAccountAnswers_andLookAgainWithoutAskingNano() = runBlocking {
        reach = Reach.No
        val id = keepRead(lemon)
        val images = images(ImageNameReader(device = { lemonNano }, cloud = { null }))
        waitFor("left as not reached") { state(id) == InboxImageRow.SONGS_UNREACHED }
        val unreached = repository.image(id)!!
        val names = ImageSong.decode(unreached.songsJson)
        assertEquals(listOf("Lemon" to "米津玄師"), names.map { it.candidateTitle to it.candidateArtist })
        assertEquals(listOf(ImageSong.UNLOOKED), names.map { it.state })
        assertEquals(NamesBy.Device.code, unreached.namesBy)
        assertEquals(1, namesAsked.get())

        // More pictures in: the one not reached isn't asked of Nano again.
        keepRead(listOf(OcrLine("晴天 - 周杰伦", 40, 100, 600, 140)))
        images.poke()
        waitFor("the new picture asked") { namesAsked.get() == 2 }
        assertEquals(InboxImageRow.SONGS_UNREACHED, state(id))

        // The network back: looked for again with the names kept.
        reach = Reach.Yes
        lookupsAgain.emit(Unit)
        waitFor("found once the account answers") { state(id) == InboxImageRow.SONGS_CHECKED }
        assertEquals(listOf(ImageSong.FOUND), ImageSong.decode(repository.image(id)!!.songsJson).map { it.state })
        assertEquals("Nano isn't asked again for names already known", 2, namesAsked.get())

        // 再找一次: the names kept, Nano not asked.
        images.recheck(id)
        waitFor("looked for again") { state(id) == InboxImageRow.SONGS_CHECKED }
        assertEquals(2, namesAsked.get())
    }

    // ---- Typed words (the "+" sheet's field): a look-up that didn't go through isn't "no song" ----

    @Test
    fun should_answerNull_forTypedWords_when_noAccountAnswersOrInTime() = runBlocking {
        val images = images(ImageNameReader(device = { lemonNano }, cloud = { null }))
        reach = Reach.No
        assertNull("not reached", images.songsInText("Lemon by 米津玄師").songs)
        reach = Reach.Hangs
        assertNull("not in time", images.songsInText("Lemon by 米津玄師").songs)
        reach = Reach.Yes
        assertEquals(listOf(ImageSong.FOUND), images.songsInText("Lemon by 米津玄師").songs?.map { it.state })
    }

    @Test
    fun should_tellWhereTheWordsWereRead() = runBlocking {
        val onDevice = images(ImageNameReader(device = { lemonNano }, cloud = { null })).songsInText("Lemon by 米津玄師")
        assertFalse(onDevice.textSent)
        val byTheAiService = images(ImageNameReader(device = { null }, cloud = { lemonNano })).songsInText("Lemon by 米津玄師")
        assertTrue(byTheAiService.textSent)
    }

    // ---- A photo not kept yet ----

    /** A small picture to look at; what is read off it is [reader]'s to say. */
    private fun aPhoto(): InboxImages.SharedImage {
        val png = java.io.ByteArrayOutputStream().also {
            android.graphics.Bitmap.createBitmap(8, 8, android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        return InboxImages.SharedImage("p.png", "image/png", png.size.toLong()) { png.inputStream() }
    }

    private suspend fun look(read: suspend () -> InboxTextRead, fetched: () -> Unit = {}): InboxImages.Look {
        val images = InboxImages(
            dir = tmp.newFolder(),
            repository = repository,
            reader = object : InboxTextReader {
                override suspend fun read(file: File) = read()
                override suspend fun fetch() = fetched()
            },
            finder = ImageSongFinder(accounts, accountTimeoutMs = 300),
            names = ImageNameReader(device = { lemonNano }, cloud = { null }),
        ).also { it.start(scope) }
        // Its scope is the worker's, there once that runs.
        delay(50)
        return images.look(aPhoto())
    }

    @Test
    fun should_sayThePhotoWasNotRead_andAskForTheReader_when_itIsNotOnTheDeviceYet() = runBlocking {
        val fetched = AtomicInteger()
        val none = look({ throw TextModelsMissing() }) { fetched.incrementAndGet() }
        assertEquals(InboxImages.Unread.Downloading, none.unread)
        assertTrue(none.unreached)
        waitFor("asked for") { fetched.get() == 1 }

        val partly = look({ InboxTextRead(OcrText(emptyList()), missing = setOf(OcrScript.Japanese)) })
        assertEquals("the one missing may read it", InboxImages.Unread.Downloading, partly.unread)
    }

    @Test
    fun should_tellAPhotoThatCouldNotBeRead_fromOneWithNoSongs() = runBlocking {
        val broken = look({ error("no reading this") })
        assertEquals(InboxImages.Unread.Failed, broken.unread)
        assertTrue(broken.unreached)

        val blank = look({ InboxTextRead(OcrText(emptyList())) })
        assertEquals(null, blank.unread)
        assertFalse(blank.unreached)

        assertEquals(listOf(ImageSong.FOUND), look({ InboxTextRead(OcrText(lemon)) }).songs?.map { it.state })
    }

    @Test
    fun should_answerNoSongs_forTypedWords_when_thereIsNoAccountToLookIn() = runBlocking {
        profiles = emptyList()
        val images = images(ImageNameReader(device = { lemonNano }, cloud = { null }))
        assertEquals("nothing to look in is no failure to retry", emptyList<ImageSong>(), images.songsInText("Lemon by 米津玄師").songs)
    }

    @Test
    fun should_giveUpWaitingOnAHungSearch_andTryAgainWhenThePageOpens() = runBlocking {
        reach = Reach.Hangs
        val id = keepRead(lemon)
        val images = images(ImageNameReader(device = { lemonNano }, cloud = { null }))
        waitFor("not reached after the time out") { state(id) == InboxImageRow.SONGS_UNREACHED }

        reach = Reach.Yes
        images.opened(id)
        waitFor("found when its page opens") { state(id) == InboxImageRow.SONGS_CHECKED }
        assertEquals(1, namesAsked.get())
    }

    @Test
    fun should_keepWhatWasDoneByHand_when_aLookUpFails() = runBlocking {
        val id = keepRead(lemon)
        val images = images(ImageNameReader(device = { lemonNano }, cloud = { null }))
        waitFor("found") { state(id) == InboxImageRow.SONGS_CHECKED }
        val key = ImageSong.decode(repository.image(id)!!.songsJson).single().key
        images.updateSong(id, key) { it.copy(saved = true) }

        reach = Reach.No
        images.recheck(id)
        waitFor("not reached") { state(id) == InboxImageRow.SONGS_UNREACHED }
        val kept = ImageSong.decode(repository.image(id)!!.songsJson).single()
        assertTrue("saved by hand, still the song found", kept.saved && kept.found)
    }

    // ---- Songs the listener puts on the list, and what each account has (YOI-226) ----

    private suspend fun songs(id: String) = ImageSong.decode(repository.image(id)!!.songsJson)

    /** A picture looked through, and the page's [InboxImages] over it. */
    private suspend fun checked(reader: InboxTextReader = this.reader): Pair<String, InboxImages> {
        val id = keepRead(lemon)
        val images = images(ImageNameReader(device = { lemonNano }, cloud = { null }), reader = reader)
        waitFor("found") { state(id) == InboxImageRow.SONGS_CHECKED }
        return id to images
    }

    private fun music(id: String, title: String, artist: String) = testTrack(id = MediaId.subsonic(id), title = title, artist = artist)

    @Test
    fun should_putItOnTopAndLookForItAtOnce_when_wordsAreAdded() = runBlocking {
        val (id, images) = checked()
        nav.fakeLibrary.searchResults = SearchResults(tracks = listOf(music("bluerev", "Blue Rev", "Alvvays")))

        val added = images.add(id, ImageSong.added("Blue Rev Alvvays"))
        assertTrue(added.isNew)
        assertEquals(listOf("Blue Rev Alvvays", "Lemon"), songs(id).map { it.candidateTitle })
        assertEquals(ImageSong.UNLOOKED, songs(id).first().state)

        images.lookUp(id, added.key, "nav")
        val song = songs(id).first()
        assertTrue(song.found)
        assertEquals("bluerev", song.mediaId)
        assertEquals(emptySet<InboxImages.LookUp>(), images.looking.value)
    }

    @Test
    fun should_pointAtTheSongThere_when_theSameWordsAreAddedAgain() = runBlocking {
        val (id, images) = checked()
        val first = images.add(id, ImageSong.added("Blue Rev"))

        assertEquals(InboxImages.Added(first.key, isNew = false), images.add(id, ImageSong.added("blue  rev")))
        val lemon = songs(id).last().key
        assertEquals(InboxImages.Added(lemon, isNew = false), images.add(id, ImageSong.added("米津玄師 Lemon")))
        assertEquals(2, songs(id).size)
    }

    @Test
    fun should_keepOneRow_when_theWordsTurnOutToBeASongAlreadyThere() = runBlocking {
        val (id, images) = checked()
        val lemon = songs(id).single().key
        val said = CompletableDeferred<InboxImages.LookUp>()
        val hears = scope.launch { said.complete(images.same.first()) }
        waitFor("listening") { hears.isActive }
        delay(50)

        // A name read wrong the first time, say: the words differ, the song is the same.
        val added = images.add(id, ImageSong.added("lemon single version"))
        nav.fakeLibrary.searchResults = SearchResults(tracks = listOf(music("lemon", "lemon single version", "米津玄師")))
        images.lookUp(id, added.key, "nav", justAdded = true)

        assertEquals(listOf(lemon), songs(id).map { it.key })
        assertEquals(lemon, said.await().key)
    }

    @Test
    fun should_keepBothRows_when_anotherAccountHasOneSongForTheTwo() = runBlocking {
        val (id, images) = checked()
        nav.fakeLibrary.searchResults = SearchResults(tracks = listOf(music("blue", "Blue", "Ann Rivers")))
        val blue = images.add(id, ImageSong.added("Blue Ann Rivers"))
        images.lookUp(id, blue.key, "nav", justAdded = true)
        nav.fakeLibrary.searchResults = SearchResults(tracks = listOf(music("blue11", "Blue Harbour", "Ann Rivers")))
        val other = images.add(id, ImageSong.added("Blue Harbour Ann Rivers"))
        images.lookUp(id, other.key, "nav", justAdded = true)
        assertEquals(3, songs(id).size)

        other("b", music("blue", "Blue Harbour", "Ann Rivers"))
        others.getValue("b").fakeLibrary.searchResults = SearchResults(tracks = listOf(music("one", "Blue", "Ann Rivers"), music("one", "Blue Harbour", "Ann Rivers")))
        images.lookIn(id, "b")

        assertEquals("asking another account takes no row away", setOf(blue.key, other.key, "lemon"), songs(id).map { it.key }.toSet())
        assertEquals("blue11", songs(id).first { it.key == other.key }.answers["nav"]?.mediaId)
        assertEquals("one", songs(id).first { it.key == other.key }.answers["b"]?.mediaId)
    }

    @Test
    fun should_dropALateAnswer_when_theSongWasPutRightMeanwhile() = runBlocking {
        val (id, images) = checked()
        val key = songs(id).single().key
        other("b", music("lemonB", "Lemon", "米津玄師"), music("rainB", "Rain Letters", "Ann Rivers"))
        gate = CompletableDeferred()
        val asked = scope.launch { images.lookIn(id, "b") }
        waitFor("asked") { images.looking.value.isNotEmpty() && accountAsked.get() > 1 }

        images.updateSong(id, key) { it.corrected("nav", music("rain", "Rain Letters", "Ann Rivers")) }
        gate!!.complete(Unit)
        asked.join()
        assertEquals("asked again, for the song it is now", "rainB", songs(id).single().answers["b"]?.mediaId)
        assertEquals("rain", songs(id).single().answers["nav"]?.mediaId)
    }

    @Test
    fun should_notTakeTheOldNamesAnswers_when_theNamesAreLookedForAgain() = runBlocking {
        val (id, images) = checked()
        val key = songs(id).single().key
        images.updateSong(id, key) { it.corrected("nav", music("rain", "Rain Letters", "Ann Rivers")) }
        other("b", music("lemonB", "Lemon", "米津玄師"))
        nav.fakeLibrary.searchResults = SearchResults()
        images.recheck(id)
        waitFor("checked") { state(id) == InboxImageRow.SONGS_CHECKED && accountAsked.get() > 1 }
        delay(50)
        assertEquals(setOf("nav"), songs(id).single().answers.keys)
    }

    @Test
    fun should_putASongBack_when_thePictureWasReadAgainOrClearedSince() = runBlocking {
        val again = object : InboxTextReader {
            override suspend fun read(file: File) = InboxTextRead(OcrText(lemon))
        }
        val (id, images) = checked(again)
        nav.fakeLibrary.searchResults = SearchResults(tracks = listOf(music("bluerev", "Blue Rev", "Alvvays"), music("lemon", "Lemon", "米津玄師")))
        val added = images.add(id, ImageSong.added("Blue Rev"))
        images.lookUp(id, added.key, "nav")

        val removed = images.remove(id, added.key)!!
        images.reread(id)
        waitFor("read again") { state(id) == InboxImageRow.SONGS_CHECKED }
        assertEquals(listOf("lemon"), songs(id).map { it.key })
        images.putBack(id, removed)
        assertEquals(listOf(added.key, "lemon"), songs(id).filterNot { it.dismissed }.map { it.key })
        assertEquals("with what was found for it", "bluerev", songs(id).first().mediaId)

        val twice = images.remove(id, added.key)!!
        images.clear(id)
        images.putBack(id, twice)
        assertEquals(listOf(added.key), songs(id).filterNot { it.dismissed }.map { it.key })
    }

    @Test
    fun should_haveOneRow_when_aSongPutThereIsReadByItselfLater() = runBlocking {
        val again = object : InboxTextReader {
            override suspend fun read(file: File) = InboxTextRead(OcrText(lemon + OcrLine("Blue Rev - Alvvays", 40, 200, 600, 240)))
        }
        val names = SongNameModel { NamesAnswer.Named(listOf(AiSongName("Lemon", "米津玄師", null)) + if ("Blue" in it) listOf(AiSongName("Blue Rev", "Alvvays", null)) else emptyList()) }
        val id = keepRead(lemon)
        nav.fakeLibrary.searchResults = SearchResults(tracks = listOf(music("bluerev", "Blue Rev", "Alvvays"), music("lemon", "Lemon", "米津玄師")))
        val images = images(ImageNameReader(device = { names }, cloud = { null }), reader = again)
        waitFor("checked") { state(id) == InboxImageRow.SONGS_CHECKED }
        val added = images.add(id, ImageSong.added("Blue Rev"))
        images.lookUp(id, added.key, "nav", justAdded = true)

        images.reread(id)
        waitFor("read again") { state(id) == InboxImageRow.SONGS_CHECKED }
        assertEquals("the listener's stays, the one read goes into it", listOf(added.key, "lemon"), songs(id).map { it.key })
        assertEquals(listOf(1), songs(id).first().also.single().lines)
        images.recheck(id)
        delay(100)
        waitFor("looked again") { state(id) == InboxImageRow.SONGS_CHECKED }
        assertEquals(listOf(added.key, "lemon"), songs(id).map { it.key })
        assertEquals(1, songs(id).first().also.size)
    }

    @Test
    fun should_haveOneRow_when_thePictureNamesASongTwice() = runBlocking {
        val names = SongNameModel { NamesAnswer.Named(listOf(AiSongName("また明日の駅 で", null, null), AiSongName("また明日の駅で", "水野ハル", null))) }
        val lines = listOf(OcrLine("歌:「また明日の駅", 40, 100, 600, 140), OcrLine("で」を聴いた", 40, 150, 600, 190), OcrLine("また明日の駅で - 水野ハル", 40, 300, 600, 340))
        nav.fakeLibrary.searchResults = SearchResults(tracks = listOf(music("eki", "また明日の駅で", "水野ハル")))
        val id = keepRead(lines)
        images(ImageNameReader(device = { names }, cloud = { null }))
        waitFor("checked") { state(id) == InboxImageRow.SONGS_CHECKED }
        val song = songs(id).single()
        assertTrue(song.found)
        assertEquals("both places are its own", setOf(0, 1, 2), (song.lines + song.also.flatMap { it.lines }).toSet())
    }

    @Test
    fun should_makeOneRow_onlyOfWhatIsOneSong() {
        val lemonHere = ImageMatch.of(music("lemon", "Lemon", "米津玄師"), ImageSong.FOUND)
        fun read(title: String, artist: String?, vararg answers: Pair<String, ImageMatch>) =
            ImageSong("$title|$artist", title, artist, ImageSong.NOT_FOUND, listOf(title.length)).withAnswers(answers.toMap())
        val found = read("Lemon", "米津玄師", "nav" to lemonHere)
        val likely = lemonHere.copy(state = ImageSong.REVIEW)
        assertEquals("read without its artist", listOf(found.key), listOf(read("LEMON!", null, "nav" to likely), found).oneRowEach().map { it.key })
        assertEquals("by someone else", 2, listOf(found, read("Lemon", "Ann Rivers", "nav" to likely)).oneRowEach().size)
        assertEquals("another title", 2, listOf(found, read("Lemon Tree Harbour", null, "nav" to likely)).oneRowEach().size)
        assertEquals("another version", 2, listOf(found, read("Lemon (Live)", "米津玄師", "nav" to lemonHere)).oneRowEach().size)
        val two = read("Lemon ", null, "nav" to lemonHere, "b" to lemonHere.copy(mediaId = "x"))
        assertEquals("two songs elsewhere", 2, listOf(found.withAnswer("b", lemonHere.copy(mediaId = "y")), two).oneRowEach().size)
        assertEquals("nothing found is nothing in common", 2, listOf(read("A song", null), read("Another", null)).oneRowEach().size)
    }

    @Test
    fun should_keepTwoSongs_when_twoArtistsShareATitle() = runBlocking {
        val (id, images) = checked()
        images.add(id, ImageSong.added("花火 aiko"))
        images.add(id, ImageSong.added("花火 三浦大知"))
        assertEquals(3, songs(id).map { it.key }.distinct().size)
    }

    @Test
    fun should_keepWhatTheListenerAdded_when_thePictureIsReadAgainOrItsReadingCleared() = runBlocking {
        val again = object : InboxTextReader {
            override suspend fun read(file: File) = InboxTextRead(OcrText(listOf(OcrLine("a line above", 40, 40, 600, 80), OcrLine("Blue Rev", 40, 200, 600, 240)) + lemon))
        }
        val (id, images) = checked(again)
        val added = images.add(id, ImageSong.added("Blue Rev", spans = listOf(ImageSpan(7, 0, 8))))

        images.reread(id)
        waitFor("read again") { state(id) == InboxImageRow.SONGS_CHECKED && songs(id).size == 2 }
        assertEquals(listOf(added.key, "lemon"), songs(id).map { it.key })
        assertEquals("where its words are now", listOf(1), songs(id).first().lines)

        images.clear(id)
        assertEquals("the names the app read go", listOf(added.key), songs(id).map { it.key })
    }

    @Test
    fun should_keepASongAddedByHand_when_theNamesAreLookedForAgain() = runBlocking {
        val (id, images) = checked()
        val added = images.add(id, ImageSong.added("Blue Rev"))

        reach = Reach.No
        images.recheck(id)
        waitFor("not reached") { state(id) == InboxImageRow.SONGS_UNREACHED }
        assertEquals("what was found stays found", ImageSong.FOUND, songs(id).last().state)
        reach = Reach.Yes
        images.recheck(id)
        waitFor("found again") { state(id) == InboxImageRow.SONGS_CHECKED }
        assertEquals(listOf(added.key, "lemon"), songs(id).map { it.key })
    }

    @Test
    fun should_leaveTheNamesToBeLookedFor_when_aSongIsAddedMeanwhile() = runBlocking {
        reach = Reach.No
        val id = keepRead(lemon)
        val images = images(ImageNameReader(device = { lemonNano }, cloud = { null }), retryDelays = emptyList())
        waitFor("not reached") { state(id) == InboxImageRow.SONGS_UNREACHED }

        val added = images.add(id, ImageSong.added("Blue Rev"))
        images.lookUp(id, added.key, "nav")
        assertEquals("still to be tried again", InboxImageRow.SONGS_UNREACHED, state(id))
        assertEquals(setOf(InboxImages.LookUp(id, added.key, "nav")), images.unanswered.value)

        // The network back: asked again by itself.
        reach = Reach.Yes
        nav.fakeLibrary.searchResults = SearchResults(tracks = listOf(music("bluerev", "Blue Rev", "Alvvays")))
        lookupsAgain.emit(Unit)
        waitFor("asked again") { songs(id).first().mediaId == "bluerev" }
        assertEquals(emptySet<InboxImages.LookUp>(), images.unanswered.value)
    }

    @Test
    fun should_askOnlyForWhatAnAccountHasNotAnswered_when_itIsChosen() = runBlocking {
        val (id, images) = checked()
        assertEquals(setOf("nav"), songs(id).single().answers.keys)

        images.lookIn(id, "other")
        assertEquals(setOf("nav", "other"), songs(id).single().answers.keys)
        val asked = accountAsked.get()
        images.lookIn(id, "other")
        assertEquals(asked, accountAsked.get())
    }

    // ---- A long playlist (the Fold: five songs of a twelve-song screenshot, the rest dropped without a word) ----

    @Test
    fun should_lookForEverySongOfAPlaylist_thoughNanoNamesTwelve() = runBlocking {
        val playlist = (1..20).map { AiSongName("Song $it", "Artist $it", null) }
        val nano = SongNameModel { NamesAnswer.Named(SongNamePrompt.tidy(playlist)) }
        val id = keepRead(playlist.mapIndexed { i, n -> OcrLine("${n.title} - ${n.artist}", 40, 100 + i * 60, 600, 140 + i * 60) })
        images(ImageNameReader(device = { nano }, cloud = { null }))
        waitFor("looked for") { state(id) == InboxImageRow.SONGS_CHECKED }
        val songs = ImageSong.decode(repository.image(id)!!.songsJson)
        assertEquals(playlist.map { it.title }, songs.map { it.candidateTitle })
    }

    // ---- An account that wants to be left alone (YOI-226: a chart of twenty is twenty searches and more) ----

    private val chart = (1..20).map { "Sketch No. ${'A' + it}" }

    private suspend fun keepChart() = keepRead(
        listOf(OcrLine("冬季单曲榜 TOP 20", 40, 20, 700, 90)) + chart.mapIndexed { i, title -> OcrLine("${i + 1} $title | Kohaku", 40, 100 + i * 60, 600, 140 + i * 60) },
    )

    private val byRules = ImageNameReader(device = { null }, cloud = { null })

    private class TooMany : Exception()

    /** The account's searches: found, but for the [tooMany]th one asked. */
    private fun navAnswers(vararg tooMany: Int) {
        val asked = AtomicInteger()
        nav.fakeLibrary.onSearch = { query ->
            if (asked.incrementAndGet() in tooMany) throw TooMany()
            delay(5)
            hasOnlyTheChart(query, query)
        }
    }

    private fun hasOnlyTheChart(query: String, id: String): SearchResults {
        val title = query.removeSuffix(" Kohaku")
        return SearchResults(tracks = if (title in chart) listOf(music(id, title, "Kohaku")) else emptyList())
    }

    private fun resting(restMs: Long, patienceMs: Long) =
        ImageSongFinder(accounts, accountTimeoutMs = 1_000, asking = AccountAsking(restOf = { restMs.takeIf { _ -> it is TooMany } }, patienceMs = patienceMs))

    @Test
    fun should_findTheWholeChart_when_theAccountAsksForAMomentInBetween() = runBlocking {
        navAnswers(7, 15)
        val id = keepChart()
        images(byRules, finder = resting(restMs = 150, patienceMs = 5_000), retryDelays = emptyList())
        waitFor("looked for") { state(id) == InboxImageRow.SONGS_CHECKED }
        assertEquals(chart.map { it to ImageSong.FOUND }, songs(id).map { it.candidateTitle to it.state })
    }

    @Test
    fun should_keepWhatWasFound_andGoOnByItself_when_theAccountAsksForLonger() = runBlocking {
        navAnswers(9)
        val id = keepChart()
        images(byRules, finder = resting(restMs = 700, patienceMs = 0), retryDelays = emptyList())
        waitFor("left for later") { state(id) == InboxImageRow.SONGS_UNREACHED }
        val states = songs(id).associate { it.candidateTitle to it.state }
        assertEquals(chart, states.keys.toList())
        assertEquals("what was found is there, the others not looked for", setOf(ImageSong.FOUND, ImageSong.UNLOOKED), states.values.toSet())

        waitFor("gone on with") { state(id) == InboxImageRow.SONGS_CHECKED }
        assertEquals(chart.map { ImageSong.FOUND }, songs(id).map { it.state })
        // One question was turned away; none was asked twice but that one.
        val asked = nav.fakeLibrary.searchQueries.filter { it.endsWith(" Kohaku") }
        assertEquals(chart.size + 1, asked.size)
    }

    @Test
    fun should_askAgainByItself_when_theAccountChosenWantsToBeLeftAlone() = runBlocking {
        navAnswers()
        val id = keepChart()
        val images = images(byRules, finder = resting(restMs = 500, patienceMs = 0), retryDelays = emptyList())
        waitFor("looked for") { state(id) == InboxImageRow.SONGS_CHECKED }

        val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
        other("other")
        others.getValue("other").fakeLibrary.onSearch = { query ->
            asked += query
            if (asked.size == 4) throw TooMany()
            delay(5)
            hasOnlyTheChart(query, "other $query")
        }
        images.lookIn(id, "other")
        assertEquals("from the top of the picture", chart.take(3).map { "$it Kohaku" }, asked.take(3).sorted())
        assertTrue(images.unanswered.value.isNotEmpty())
        assertTrue(songs(id).mapNotNull { it.answers["other"] }.all { it.found })

        waitFor("asked again once it was") { songs(id).all { it.answers["other"]?.found == true } }
        assertEquals(emptySet<InboxImages.LookUp>(), images.unanswered.value)
    }

    // ---- Timed retries (the Fold: after five failed rounds in one run of the app, never again) ----

    /** Waits until the account stops being asked (the timed retries ran out); how many times it was. */
    private suspend fun askedOnceSettled(): Int {
        var last: Int
        do {
            last = accountAsked.get()
            delay(400)
        } while (accountAsked.get() != last)
        return last
    }

    @Test
    fun should_startTheTimedRetriesOver_when_theNetworkOrAccountsChange() = runBlocking {
        reach = Reach.No
        val id = keepRead(lemon)
        images(ImageNameReader(device = { lemonNano }, cloud = { null }), retryDelays = listOf(50L))
        waitFor("not reached") { state(id) == InboxImageRow.SONGS_UNREACHED }
        waitFor("tried again once") { accountAsked.get() >= 2 }
        val settled = askedOnceSettled()

        // The network back, still no answer: asked now, and again after the first delay.
        lookupsAgain.emit(Unit)
        waitFor("asked now and on a timer again") { accountAsked.get() >= settled + 2 }
    }

    @Test
    fun should_startTheTimedRetriesOver_after_aRoundThatWentThrough() = runBlocking {
        reach = Reach.No
        val id = keepRead(lemon)
        val images = images(ImageNameReader(device = { lemonNano }, cloud = { null }), retryDelays = listOf(50L))
        waitFor("not reached") { state(id) == InboxImageRow.SONGS_UNREACHED }
        waitFor("tried again once") { accountAsked.get() >= 2 }
        askedOnceSettled()

        // The account answers: found.
        reach = Reach.Yes
        images.opened(id)
        waitFor("found") { state(id) == InboxImageRow.SONGS_CHECKED }
        val found = askedOnceSettled()

        // Then it goes again: the look-up that fails now is tried again on a timer.
        reach = Reach.No
        images.recheck(id)
        waitFor("asked now and on a timer again") { accountAsked.get() >= found + 2 }
    }

    @Test
    fun should_takeThePictureFileWithIt_when_anEntryIsDeleted_andItsUndoIsOver() = runBlocking {
        val images = images(ImageNameReader(device = { lemonNano }, cloud = { null }))
        val coordinator = InboxCoordinator(
            scope = scope,
            repository = repository,
            accounts = accounts,
            matcher = InboxMatcher(),
            writer = InboxLibraryWriter { _, _, _ -> Result.success(Unit) },
            dropFiles = { images.sweep() },
        )
        val id = keepRead(lemon)
        val other = keepRead(listOf(OcrLine("晴天 - 周杰伦", 40, 100, 600, 140)))
        // [keepRead] keeps its files elsewhere: these are where the pictures are.
        val file = File(imageDir, File(repository.image(id)!!.filePath).name).apply { writeText("a picture") }
        val stays = File(imageDir, File(repository.image(other)!!.filePath).name).apply { writeText("another") }

        val deleted = coordinator.delete(id)!!
        images.sweep()
        assertTrue("there for the Undo", file.exists())
        coordinator.undoDelete(deleted)
        assertEquals(2, repository.images.first().size)

        coordinator.delete(id)
        coordinator.purge(id).join()
        assertFalse(file.exists())
        assertTrue(stays.exists())
        assertNull(repository.image(id))
        assertNull(repository.entry(id))
        assertTrue("its words aren't found any more", repository.searchImageWords("Lemon").isEmpty())
    }
}
