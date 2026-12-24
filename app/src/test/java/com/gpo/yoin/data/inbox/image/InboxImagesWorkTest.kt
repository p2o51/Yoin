package com.gpo.yoin.data.inbox.image

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.local.InboxImageRow
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.OcrText
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.testProfile
import com.gpo.yoin.testutil.testTrack
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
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
            Reach.Yes -> block(nav)
            Reach.No -> null
            Reach.Hangs -> awaitCancellation()
        }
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

    private fun images(
        names: ImageNameReader,
        onScreen: MutableStateFlow<Boolean> = MutableStateFlow(true),
        retryDelays: List<Long> = InboxImages.RETRY_DELAYS,
    ) =
        InboxImages(
            dir = tmp.newFolder(),
            repository = repository,
            reader = reader,
            finder = ImageSongFinder(accounts, accountTimeoutMs = 300),
            names = names,
            onScreen = onScreen,
            lookupsAgain = lookupsAgain,
            retryDelays = retryDelays,
        ).also { it.start(scope) }

    private suspend fun state(id: String) = repository.image(id)?.songsState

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
        assertNull("not reached", images.songsInText("Lemon by 米津玄師"))
        reach = Reach.Hangs
        assertNull("not in time", images.songsInText("Lemon by 米津玄師"))
        reach = Reach.Yes
        assertEquals(listOf(ImageSong.FOUND), images.songsInText("Lemon by 米津玄師")?.map { it.state })
    }

    @Test
    fun should_answerNoSongs_forTypedWords_when_thereIsNoAccountToLookIn() = runBlocking {
        profiles = emptyList()
        val images = images(ImageNameReader(device = { lemonNano }, cloud = { null }))
        assertEquals("nothing to look in is no failure to retry", emptyList<ImageSong>(), images.songsInText("Lemon by 米津玄師"))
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
        images.updateSong(id, key) { it?.copy(saved = true) }

        reach = Reach.No
        images.recheck(id)
        waitFor("not reached") { state(id) == InboxImageRow.SONGS_UNREACHED }
        val kept = ImageSong.decode(repository.image(id)!!.songsJson).single()
        assertTrue("saved by hand, still the song found", kept.saved && kept.found)
    }

    @Test
    fun should_keepASongAddedByHand_when_theNamesAreLookedForAgain() = runBlocking {
        val id = keepRead(lemon)
        val images = images(ImageNameReader(device = { lemonNano }, cloud = { null }))
        waitFor("found") { state(id) == InboxImageRow.SONGS_CHECKED }
        val key = ImageSong.handKey(MediaId.subsonic("bluerev"))
        images.updateSong(id, key) {
            ImageSong(key, "Blue Rev", state = ImageSong.FOUND, profileId = "nav", provider = MediaId.PROVIDER_SUBSONIC, mediaId = "bluerev", fixed = true)
        }

        reach = Reach.No
        images.recheck(id)
        waitFor("not reached") { state(id) == InboxImageRow.SONGS_UNREACHED }
        reach = Reach.Yes
        images.recheck(id)
        waitFor("found again") { state(id) == InboxImageRow.SONGS_CHECKED }
        assertEquals(listOf("Lemon", "Blue Rev"), ImageSong.decode(repository.image(id)!!.songsJson).map { it.candidateTitle })
    }

    // ---- A long playlist (the Fold: five songs of a twelve-song screenshot, the rest dropped without a word) ----

    @Test
    fun should_lookForEverySongOfAPlaylist_upToTwelve() = runBlocking {
        val playlist = (1..12).map { AiSongName("Song $it", "Artist $it", null) }
        val nano = SongNameModel { NamesAnswer.Named(playlist) }
        val id = keepRead(playlist.mapIndexed { i, n -> OcrLine("${n.title} - ${n.artist}", 40, 100 + i * 60, 600, 140 + i * 60) })
        images(ImageNameReader(device = { nano }, cloud = { null }))
        waitFor("looked for") { state(id) == InboxImageRow.SONGS_CHECKED }
        val songs = ImageSong.decode(repository.image(id)!!.songsJson)
        assertEquals(playlist.map { it.title }, songs.map { it.candidateTitle })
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
}
