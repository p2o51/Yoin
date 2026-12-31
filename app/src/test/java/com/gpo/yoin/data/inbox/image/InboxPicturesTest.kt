package com.gpo.yoin.data.inbox.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.inbox.InboxCapacity
import com.gpo.yoin.data.inbox.InboxCoordinator
import com.gpo.yoin.data.inbox.InboxEntitlement
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxLibraryWriter
import com.gpo.yoin.data.inbox.InboxMatcher
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.inbox.ShareToInbox
import com.gpo.yoin.data.inbox.ShareToInboxState
import com.gpo.yoin.data.local.InboxImageRow
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.OcrText
import com.gpo.yoin.shared.openin.YoinCopiedTextReader
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.testProfile
import com.gpo.yoin.testutil.testTrack
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * Several pictures in one Inbox entry (YOI-226): shared together they are one, each is read by itself, their songs make one
 * list, and a picture comes and goes with what it names.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InboxPicturesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var database: YoinDatabase
    private lateinit var repository: InboxRepository
    private lateinit var images: InboxImages
    private lateinit var dir: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Moves by itself, and by [later]. */
    private val now = AtomicLong(1_000L)
    private var unlimited = true

    /** What is written on the picture this wide. */
    private val said = HashMap<Int, List<String>>()
    private val reads = AtomicInteger()
    private val asked = AtomicInteger()

    /** Held: a picture is read, an account answers, once they open. */
    @Volatile
    private var readGate: CompletableDeferred<Unit>? = null

    @Volatile
    private var askGate: CompletableDeferred<Unit>? = null

    private val nav = FakeMusicSource(id = MediaId.PROVIDER_SUBSONIC, profileId = "nav").apply {
        fakeLibrary.searchResults = com.gpo.yoin.data.model.SearchResults(
            tracks = listOf(
                testTrack(id = MediaId.subsonic("lemon"), title = "Lemon", artist = "米津玄師"),
                testTrack(id = MediaId.subsonic("sunny"), title = "晴天", artist = "周杰伦"),
                testTrack(id = MediaId.subsonic("bluerev"), title = "Blue Rev", artist = "Alvvays"),
            ),
        )
    }

    private val accounts = object : InboxAccounts {
        override suspend fun profiles(): List<Profile> = listOf(testProfile(id = "nav", provider = MediaId.PROVIDER_SUBSONIC))
        override fun activeProfileId(): String = "nav"
        override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? {
            asked.incrementAndGet()
            askGate?.await()
            return block(nav)
        }
    }

    private val reader = object : InboxTextReader {
        override suspend fun read(file: File): InboxTextRead {
            reads.incrementAndGet()
            readGate?.await()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            return InboxTextRead(OcrText(said[bounds.outWidth].orEmpty().mapIndexed { i, line -> OcrLine(line, 10, 100 + i * 80, 600, 140 + i * 80) }))
        }
    }

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), YoinDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        repository = InboxRepository(database, InboxEntitlement { unlimited }, clock = now::incrementAndGet)
        dir = tmp.newFolder()
        images = InboxImages(
            dir = dir,
            repository = repository,
            reader = reader,
            finder = ImageSongFinder(accounts),
            clock = now::incrementAndGet,
            graceMs = { GRACE },
        )
    }

    @After
    fun tearDown() {
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        database.close()
    }

    /** The picture [n], with [lines] on it. */
    private fun picture(n: Int, vararg lines: String): InboxImages.SharedImage {
        said[n] = lines.toList()
        val bytes = ByteArrayOutputStream().also { Bitmap.createBitmap(n, 40, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        return InboxImages.SharedImage("Screenshot_$n.png", "image/png", bytes.size.toLong()) { bytes.inputStream() }
    }

    private suspend fun share(vararg shared: InboxImages.SharedImage, into: String? = null): List<InboxImages.Imported.Kept> =
        images.importTogether(shared.toList(), InboxOrigin.Shared, "Weibo", into = into).map { it as InboxImages.Imported.Kept }

    private suspend fun waitFor(what: String, check: suspend () -> Boolean) = withTimeout(10_000) {
        while (!check()) delay(10)
        assertTrue(what, check())
    }

    /** Every picture of [id] read, and its names looked for. */
    private suspend fun read(id: String) {
        if (scope.coroutineContext.job.children.none()) images.start(scope)
        images.poke()
        waitFor("read") {
            repository.pictures(id).shown.all { it.textState == InboxImageRow.TEXT_NONE || it.songsState == InboxImageRow.SONGS_CHECKED }
        }
    }

    private suspend fun songs(id: String): List<String> = repository.pictures(id).songs.map { it.song.title ?: it.song.candidateTitle }

    private suspend fun widths(id: String): List<Int> = repository.pictures(id).shown.map { it.width }

    private fun later(ms: Long) {
        now.addAndGet(ms)
    }

    @Test
    fun should_beOneEntry_inTheirOrder_howeverManyAreSharedTogether() = runBlocking {
        listOf(1, 5, 20).forEach { count ->
            val from = 50 * count
            val kept = share(*Array(count) { picture(from + it, "page $it") })
            assertEquals("one entry", 1, kept.map { it.entryId }.toSet().size)
            assertEquals(List(count) { from + it }, widths(kept.first().entryId))
            assertEquals("each its own copy", count, kept.map { it.filePath }.toSet().size)
        }
        assertEquals(3, repository.items.first().size)
        assertEquals("nothing else in the folder", 26, dir.listFiles()!!.size)
    }

    private fun shareToInbox(tideLink: suspend (InboxImages.SharedImage) -> String? = { null }) = ShareToInbox(
        scope = scope,
        repository = repository,
        coordinator = InboxCoordinator(scope, repository, accounts, InboxMatcher(), InboxLibraryWriter { _, _, _ -> Result.success(Unit) }),
        lookup = object : MusicLinkLookup {
            override suspend fun resolve(link: YoinMusicLink): YoinMusicLink = link
            override suspend fun metadata(link: YoinMusicLink) = MusicLinkMetadata(link.kind, "Lemon", "米津玄師")
        },
        serviceName = { it.name },
        images = { images },
        tideLink = tideLink,
    )

    private suspend fun ShareToInbox.receipt(vararg shared: InboxImages.SharedImage) = withTimeout(10_000) {
        shareImages(shared.toList(), "Weibo", null).first { it is ShareToInboxState.Kept && !it.resolving } as ShareToInboxState.Kept
    }

    @Test
    fun should_sayHowManyWereKept_onTheReceiptOfTheOneEntry() = runBlocking {
        val share = shareToInbox()
        val broken = InboxImages.SharedImage("notes.txt", "text/plain", 3L) { "abc".byteInputStream() }
        val first = share.receipt(picture(100), broken, picture(101), picture(100))
        assertEquals("one that isn't a picture keeps none of the others out", 2, first.count)
        assertFalse(first.alreadyListed)
        assertEquals(listOf(100, 101), widths(first.entryId))
        val again = share.receipt(picture(101), picture(100))
        assertEquals(first.entryId, again.entryId)
        assertTrue(again.alreadyListed)
        assertEquals(1, repository.items.first().size)
    }

    @Test
    fun should_keepTheSong_when_theOnePictureSharedHasATideCode() = runBlocking {
        val url = "https://music.apple.com/jp/song/9001"
        val kept = shareToInbox { url }.receipt(picture(100))
        assertEquals("Lemon", kept.title)
        assertEquals(url, repository.entry(kept.entryId)?.linkUrl)
        assertEquals("the picture isn't kept beside it", 0, dir.listFiles()!!.size)
    }

    @Test
    fun should_keepThePictures_when_severalAreShared_orTheTideCodeOpensNothing() = runBlocking {
        val several = shareToInbox { "https://music.apple.com/jp/song/9001" }.receipt(picture(100), picture(101))
        assertEquals(InboxKind.Image, several.kind)
        val offline = shareToInbox { throw java.io.IOException("offline") }.receipt(picture(102))
        assertEquals(InboxKind.Image, offline.kind)
    }

    @Test
    fun should_makeOneList_inTheOrderOfThePicturesAndTheirLines() = runBlocking {
        val id = share(
            picture(100, "Blue Rev - Alvvays", "Lemon - 米津玄師"),
            picture(101, "Lemon - 米津玄師", "晴天 - 周杰伦"),
        ).first().entryId
        read(id)

        assertEquals(listOf("Blue Rev", "Lemon", "晴天"), songs(id))
        assertEquals("each read by itself", 2, reads.get())
        val pictures = repository.pictures(id)
        val (first, second) = pictures.shown.map { it.id }
        val lemon = pictures.songs[1]
        assertEquals("marked on both", listOf(1), lemon.placesOn(first).single().lines)
        assertEquals(listOf(0), lemon.placesOn(second).single().lines)
        assertTrue(pictures.songs[0].placesOn(second).isEmpty())
        assertEquals("found by the words of any", setOf(id), repository.searchImageWords("晴天").keys)
    }

    @Test
    fun should_changeASongOnEveryPictureThatNamesIt() = runBlocking {
        val id = share(picture(100, "Lemon - 米津玄師"), picture(101, "Lemon - 米津玄師", "晴天 - 周杰伦")).first().entryId
        read(id)
        val lemon = repository.pictures(id).songs.first().key

        images.updateSong(id, lemon) { it.changed("nav") { own -> own.copy(saved = true) } }
        assertTrue(repository.pictures(id).songs.first().copies.all { it.song.answers.getValue("nav").saved })

        val torn = images.remove(id, lemon)!!
        assertEquals(listOf("晴天"), songs(id))
        images.putBack(id, torn)
        assertEquals(listOf("Lemon", "晴天"), songs(id))
    }

    @Test
    fun should_takeItsSongsWithIt_butForThoseNamedElsewhereOrAddedByHand_when_aPictureIsTakenOut() = runBlocking {
        val id = share(picture(100, "Lemon - 米津玄師"), picture(101, "Lemon - 米津玄師", "晴天 - 周杰伦", "糸")).first().entryId
        read(id)
        val second = repository.pictures(id).shown[1]
        images.add(id, ImageSong.added("糸 中島みゆき", spans = listOf(ImageSpan(2, 0, 1))), mapOf(second.id to listOf(ImageSpan(2, 0, 1))))
        val all = songs(id)
        assertEquals(listOf("糸 中島みゆき", "Lemon", "晴天"), all)

        assertTrue(images.takePictureOut(second.id))
        assertEquals(listOf(100), widths(id))
        assertEquals(listOf("糸 中島みゆき", "Lemon"), songs(id))
        assertTrue("its words aren't found", repository.searchImageWords("晴天").isEmpty())

        assertTrue("one undo", images.putPictureBack(second.id))
        assertEquals(listOf(100, 101), widths(id))
        assertEquals(all, songs(id))
        assertEquals(setOf(id), repository.searchImageWords("晴天").keys)

        // Taken out and left so: the copy goes, and what the listener put on the list while looking at it stays.
        assertTrue(images.takePictureOut(second.id))
        images.sweep()
        assertTrue("there for the undo", File(second.filePath).exists())
        later(GRACE)
        images.sweep()
        assertFalse(File(second.filePath).exists())
        assertNull(repository.image(second.id))
        assertFalse(images.putPictureBack(second.id))
        assertEquals(listOf("糸 中島みゆき", "Lemon"), songs(id))
    }

    @Test
    fun should_leaveTheSongPutOnFromAPictureThatGoes_when_itWasTornOffAnotherBefore() = runBlocking {
        val id = share(picture(100), picture(101)).first().entryId
        read(id)
        val (first, second) = repository.pictures(id).shown.map { it.id }
        val song = ImageSong.added("First Love")
        images.add(id, song, mapOf(first to emptyList()))
        images.remove(id, song.key)
        images.add(id, song, mapOf(second to emptyList()))

        images.takePictureOut(second)
        assertEquals(listOf("First Love"), songs(id))
        later(GRACE)
        images.sweep()
        assertEquals(listOf("First Love"), songs(id))
        assertEquals("not torn off and there at once", listOf(false), ImageSong.decode(repository.image(first)?.songsJson).map { it.dismissed })
    }

    @Test
    fun should_keepWhatIsKnownOfAPicture_when_itComesAgainAfterItsCopyHasGone() = runBlocking {
        val kept = share(picture(100, "Lemon - 米津玄師")).single()
        val id = kept.entryId
        read(id)
        images.add(id, ImageSong.added("糸 中島みゆき"))
        val text = "1. 夜の庭 / 白瀬ナギ\n2. Citron / Otto Vale"
        images.copied.bring(id, YoinCopiedTextReader.read(text), text)
        val before = songs(id)
        assertEquals(4, before.size)

        assertTrue(File(kept.filePath).delete())
        val again = share(picture(100, "Lemon - 米津玄師")).single()
        assertEquals(id, again.entryId)
        read(id)
        assertEquals(before, songs(id))
        assertEquals(1, repository.copiedOf(id).size)
        assertTrue(File(repository.image(kept.picture)!!.filePath).exists())
        assertEquals("not read again", 1, reads.get())
    }

    @Test
    fun should_readAPicture_when_itsCopyIsBack() = runBlocking {
        val kept = share(picture(100, "Lemon - 米津玄師")).single()
        assertTrue(File(kept.filePath).delete())
        images.start(scope)
        waitFor("failed") { repository.image(kept.picture)?.textState == InboxImageRow.TEXT_FAILED }
        share(picture(100, "Lemon - 米津玄師"))
        read(kept.entryId)
        assertEquals(listOf("Lemon"), songs(kept.entryId))
    }

    @Test
    fun should_bringNothingBack_when_theReadingWasClearedWhileItWasLookedUp() = runBlocking {
        val gate = CompletableDeferred<Unit>().also { askGate = it }
        val kept = share(picture(100, "Lemon - 米津玄師")).single()
        images.start(scope)
        waitFor("asked") { asked.get() > 0 }
        images.clear(kept.picture)
        gate.complete(Unit)
        // The one after it is done: so is this one.
        read(share(picture(101, "晴天 - 周杰伦")).single().entryId)
        val row = repository.image(kept.picture)!!
        assertEquals(InboxImageRow.TEXT_CLEARED, row.textState)
        assertNull(row.namesJson)
        assertEquals(emptyList<String>(), songs(kept.entryId))
    }

    @Test
    fun should_leaveItCleared_when_thePictureWasBeingRead() = runBlocking {
        val gate = CompletableDeferred<Unit>().also { readGate = it }
        val kept = share(picture(100, "Lemon - 米津玄師")).single()
        images.start(scope)
        waitFor("being read") { reads.get() > 0 }
        images.clear(kept.picture)
        gate.complete(Unit)
        read(share(picture(101, "晴天 - 周杰伦")).single().entryId)
        val row = repository.image(kept.picture)!!
        assertEquals(InboxImageRow.TEXT_CLEARED, row.textState)
        assertNull(row.text)
        assertEquals(emptyList<String>(), songs(kept.entryId))
    }

    @Test
    fun should_notTakeOutTheOnlyPicture() = runBlocking {
        val (one, two) = share(picture(100), picture(101))
        assertTrue(images.takePictureOut(one.picture))
        assertFalse("that is the entry's to archive", images.takePictureOut(two.picture))
        assertEquals(listOf(101), widths(one.entryId))
    }

    @Test
    fun should_beThereOnce_when_theSamePictureComesTwice() = runBlocking {
        val id = share(picture(100), picture(101), picture(100)).first().entryId
        assertEquals(listOf(100, 101), widths(id))
        assertEquals("no copy left over", 2, dir.listFiles()!!.size)

        val again = share(picture(101), picture(102), into = id)
        assertEquals(listOf(100, 101, 102), widths(id))
        assertEquals(listOf(false, true), again.map { it.isNew })
        assertEquals(3, dir.listFiles()!!.size)
    }

    @Test
    fun should_comeToTheTop_when_theSameOnesOrSomeOfThemAreSharedAgain() = runBlocking {
        val id = share(picture(100, "Lemon - 米津玄師"), picture(101, "晴天 - 周杰伦")).first().entryId
        read(id)
        share(picture(200))

        val some = share(picture(101)).single()
        assertEquals(id, some.entryId)
        assertTrue(some.wasListed)
        assertEquals("all of it", listOf(100, 101), widths(id))
        assertEquals(id, repository.items.first().first().entry.id)
        assertEquals(id, share(picture(101), picture(100)).first().entryId)
        assertEquals(2, repository.items.first().size)
        assertEquals(listOf("Lemon", "晴天"), songs(id))
    }

    @Test
    fun should_leaveTheOtherEntryAlone_andNotReadItAgain_when_aPictureOfItIsSharedWithNewOnes() = runBlocking {
        val first = share(picture(100, "Lemon - 米津玄師")).single().entryId
        read(first)
        images.add(first, ImageSong.added("糸 中島みゆき"))

        val second = share(picture(100, "Lemon - 米津玄師"), picture(101, "晴天 - 周杰伦")).first().entryId
        assertNotEquals(first, second)
        read(second)
        assertEquals("read once each", 2, reads.get())
        assertEquals(listOf("糸 中島みゆき", "Lemon"), songs(first))
        assertEquals("not what was put on the other's list by hand", listOf("Lemon", "晴天"), songs(second))
        assertNotEquals(repository.pictures(first).shown[0].filePath, repository.pictures(second).shown[0].filePath)
    }

    @Test
    fun should_addPicturesAfterTheOnesThere_andTheirSongsToTheList() = runBlocking {
        val id = share(picture(100, "Lemon - 米津玄師")).single().entryId
        read(id)
        val lemon = repository.pictures(id).songs.single().key
        images.remove(id, lemon)

        share(picture(101, "晴天 - 周杰伦", "Lemon - 米津玄師"), into = id)
        read(id)
        assertEquals(listOf(100, 101), widths(id))
        assertEquals("torn off, it stays away", listOf("晴天"), songs(id))

        // Read again, the listener wants what it names after all.
        images.reread(repository.pictures(id).shown[0].id)
        read(id)
        waitFor("back") { songs(id) == listOf("Lemon", "晴天") }
    }

    @Test
    fun should_beAsItWas_when_anArchivedEntryComesBack() = runBlocking {
        images.start(scope)
        val id = share(picture(100, "Lemon - 米津玄師"), picture(101, "晴天 - 周杰伦")).first().entryId
        read(id)
        images.add(id, ImageSong.added("糸 中島みゆき"))
        val before = repository.pictures(id)

        repository.archive(id)
        later(GRACE * 100)
        images.sweep()
        assertTrue(repository.items.first().isEmpty())
        assertEquals("shown in the archive", setOf(id), repository.archivedImages.first().keys)

        repository.unarchive(id)
        assertEquals(before.rows, repository.pictures(id).rows)
        assertTrue(before.rows.all { File(it.filePath).exists() })
        assertEquals(listOf("糸 中島みゆき", "Lemon", "晴天"), songs(id))
    }

    @Test
    fun should_letThePicturesGo_when_theFreeInboxLetsTheEntryGo() = runBlocking {
        unlimited = false
        val kept = share(picture(100), picture(101))
        repository.archive(kept.first().entryId)
        later(GRACE)
        images.sweep()
        assertTrue(repository.pictures(kept.first().entryId).rows.isEmpty())
        assertTrue(dir.listFiles()!!.isEmpty())
    }

    @Test
    fun should_countAsOneOfTheFreeInbox_howeverManyPicturesItHas() = runBlocking {
        unlimited = false
        repeat(InboxCapacity.FREE_LIMIT) { share(picture(100 + it * 2), picture(101 + it * 2)) }
        assertEquals(InboxCapacity.FREE_LIMIT, repository.items.first().size)
    }

    private companion object {
        const val GRACE = 60_000L
    }
}
