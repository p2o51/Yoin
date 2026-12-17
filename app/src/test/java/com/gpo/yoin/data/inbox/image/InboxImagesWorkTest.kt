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
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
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

    private val accounts = object : InboxAccounts {
        override suspend fun profiles(): List<Profile> = listOf(testProfile(id = "nav", provider = MediaId.PROVIDER_SUBSONIC))
        override fun activeProfileId(): String = "nav"
        override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = block(nav)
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

    private fun images(names: ImageNameReader, onScreen: MutableStateFlow<Boolean> = MutableStateFlow(true)) =
        InboxImages(
            dir = tmp.newFolder(),
            repository = repository,
            reader = reader,
            finder = ImageSongFinder(accounts),
            names = names,
            onScreen = onScreen,
        ).also { it.start(scope) }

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
}
