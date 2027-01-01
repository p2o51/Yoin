package com.gpo.yoin.ui.inbox

import androidx.room.Room
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.inbox.InboxCoordinator
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxLibraryWriter
import com.gpo.yoin.data.inbox.InboxMatcher
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.inbox.ShareToInboxState
import com.gpo.yoin.data.inbox.image.ImageSong
import com.gpo.yoin.data.inbox.image.InboxImages
import com.gpo.yoin.data.inbox.image.InboxPictureCode
import com.gpo.yoin.data.inbox.image.InboxPictureCodeReader
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.remote.musicbrainz.BarcodeRelease
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.tidecode.TideCodeItem
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.tidecode.TideCodeContent
import com.gpo.yoin.shared.tidecode.TideCodeKind
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.ui.common.AppNotices
import java.io.ByteArrayInputStream
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 拍照 in the add panel (Inbox v3): what the viewfinder rests on is looked up without a press and the press adds it; a
 * photo stays, its songs under it, and is kept only by 保存; nothing goes in before it is said.
 */
@RunWith(RobolectricTestRunner::class)
class InboxViewModelCameraTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var database: YoinDatabase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), YoinDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
    }

    @After
    fun tearDown() = database.close()

    private val asked = mutableListOf<String>()
    private var release: suspend (String) -> BarcodeRelease? = { BarcodeRelease("Blue Rev", "Alvvays", 2022, 14, null) }
    private var look: suspend () -> InboxImages.Look = { InboxImages.Look(null, null, emptyList()) }
    private var codeOnPhoto: InboxPictureCode? = null
    private var looks = 0
    private var tideItem: suspend (TideCodeContent) -> TideCodeItem? = { ajala }
    private val keptWith = mutableListOf<InboxImages.Look?>()
    private val shared = mutableListOf<String>()
    private var discarded = 0
    private var refused: ShareToInboxState.Refused.Reason? = null
    private var sharing: MutableStateFlow<ShareToInboxState>? = null

    private fun viewModel(scope: CoroutineScope): InboxViewModel {
        val coordinator = InboxCoordinator(
            scope = scope,
            repository = InboxRepository(database),
            accounts = object : InboxAccounts {
                override suspend fun profiles(): List<Profile> = emptyList()
                override fun activeProfileId(): String? = null
                override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = null
            },
            matcher = InboxMatcher(),
            writer = InboxLibraryWriter { _, _, _ -> Result.success(Unit) },
        )
        return InboxViewModel(
            coordinator = coordinator,
            profiles = flowOf(emptyList()),
            activeProfileId = MutableStateFlow(null),
            activeSource = MutableStateFlow(null),
            barcodeLookup = { code ->
                asked += code
                release(code)
            },
            notices = AppNotices(),
            shareLink = { text ->
                shared += text
                sharing ?: refused?.let { MutableStateFlow(ShareToInboxState.Refused(text, it)) } ?: MutableStateFlow(ShareToInboxState.Kept("link", link = null, kind = InboxKind.Song, title = "Ajala", resolving = false))
            },
            pictureCodes = InboxPictureCodeReader { codeOnPhoto },
            tideItem = { tideItem(it) },
            lookAtPicture = {
                looks++
                look()
            },
            keepPhoto = { image, _, read ->
                keptWith += read
                InboxImages.Imported.Kept(entryId = "photo", wasListed = false, filePath = "/kept/${image.name}", screenshot = false)
            },
        ).also { vm ->
            scope.launch { vm.sheet.collect {} }
            scope.launch { vm.landing.collect {} }
            vm.openSheet()
            vm.openCamera(InboxCameraAccess.Granted)
        }
    }

    /** The coordinator writes in the background scope, which [advanceUntilIdle] alone leaves waiting. */
    private fun TestScope.settle() = repeat(4) {
        runCurrent()
        advanceUntilIdle()
    }

    private suspend fun listed() = InboxRepository(database).items.first().map { it.entry.title }

    private val photo = InboxImages.SharedImage("photo.jpg", "image/jpeg", 3L) { ByteArrayInputStream(byteArrayOf(1, 2, 3)) }
    private fun song(key: String, title: String) =
        ImageSong(key, title, "Ezra Collective", ImageSong.FOUND, profileId = "p1", provider = "subsonic", mediaId = key, title = title, artist = "Ezra Collective")

    private val barcode = InboxPictureCode.Barcode("0602445789011")
    private val tide = InboxPictureCode.Tide(TideCodeContent(TideCodeKind.Song, 1440316771))
    private val ajala = TideCodeItem(
        "https://music.apple.com/jp/song/9001",
        MusicLinkMetadata(YoinMusicLinkKind.Track, "Ajala", "Ezra Collective", artworkUrl = "https://art.example/ajala.jpg"),
    )

    // ── the viewfinder ──

    @Test
    fun should_showTheAlbumWithoutAPress_and_addItOnlyOnOne() = runTest {
        val answer = CompletableDeferred<BarcodeRelease?>()
        release = { answer.await() }
        val vm = viewModel(backgroundScope)
        vm.onSight(barcode)
        assertEquals(InboxSight.Looking(barcode), vm.sheet.value.sight)
        answer.complete(BarcodeRelease("Blue Rev", "Alvvays", 2022, 14, null))
        advanceUntilIdle()
        assertEquals("Blue Rev", (vm.sheet.value.sight as InboxSight.Found).hit.title)
        assertTrue("nothing in before the press", listed().isEmpty())

        vm.takeSight()
        settle()
        assertEquals(listOf("Blue Rev"), listed())
        assertTrue(vm.sheet.value.leaving)
        assertEquals("Blue Rev", vm.landing.value?.hit?.title)
    }

    @Test
    fun should_letGo_and_notAskTwice_when_theCodeIsSeenAgain() = runTest {
        val vm = viewModel(backgroundScope)
        vm.onSight(barcode)
        advanceUntilIdle()
        vm.onSight(null)
        assertEquals(InboxSight.None, vm.sheet.value.sight)
        vm.onSight(barcode)
        assertTrue(vm.sheet.value.sight is InboxSight.Found)
        assertEquals(1, asked.size)
    }

    @Test
    fun should_nameATideCodesSong_and_keepItOnAPress_asPastingItsLinkDoes() = runTest {
        val answer = CompletableDeferred<TideCodeItem?>()
        tideItem = { answer.await() }
        val vm = viewModel(backgroundScope)
        vm.onSight(tide)
        assertEquals(InboxSight.Looking(tide), vm.sheet.value.sight)
        answer.complete(ajala)
        advanceUntilIdle()
        val found = vm.sheet.value.sight as InboxSight.Found
        assertEquals("Ajala", found.hit.title)
        assertEquals("Ezra Collective", found.hit.line)
        assertEquals("https://art.example/ajala.jpg", found.hit.coverUrl)
        assertTrue("nothing in before the press", shared.isEmpty())
        vm.takeSight()
        advanceUntilIdle()
        assertEquals(listOf("https://music.apple.com/jp/song/9001"), shared)
        assertTrue(vm.sheet.value.leaving)
    }

    private val reading = ShareToInboxState.Kept("link", link = null, kind = InboxKind.Song, title = null, resolving = true)

    /** The link, read, joined the entry its song was kept as before: its own is gone. */
    private val joined = reading.copy(entryId = "before", title = "Ajala", resolving = false, alreadyListed = true)

    @Test
    fun should_flyToThePieceKeptBefore_when_theLinkJoinsItOnTheWay() = runTest {
        val share = MutableStateFlow<ShareToInboxState>(reading)
        sharing = share
        val vm = viewModel(backgroundScope)
        vm.onSight(tide)
        advanceUntilIdle()
        vm.takeSight()
        advanceUntilIdle()
        val flying = vm.landing.value
        assertEquals("link", flying?.entryId)
        assertTrue("it flies before the link is read", vm.sheet.value.leaving)

        share.value = joined
        advanceUntilIdle()
        assertEquals("before", vm.landing.value?.entryId)
        assertEquals("the same cover, still on its way", flying?.hit to false, vm.landing.value?.hit to vm.landing.value?.landed)
        vm.onLandingFlown()
        assertFalse(vm.sheet.value.open)
    }

    @Test
    fun should_notFlyAgain_when_theLinkJoinsAPieceKeptBefore_afterTheLanding() = runTest {
        val share = MutableStateFlow<ShareToInboxState>(reading)
        sharing = share
        val vm = viewModel(backgroundScope)
        vm.onSight(tide)
        advanceUntilIdle()
        vm.takeSight()
        advanceUntilIdle()
        vm.onLandingFlown()
        share.value = joined
        advanceUntilIdle()
        assertEquals("link", vm.landing.value?.entryId)
        assertEquals(true, vm.landing.value?.landed)
        vm.onLandingShown()
        advanceUntilIdle()
        assertNull(vm.landing.value)
    }

    @Test
    fun should_onlyRecognise_aTideCode_thatNoStoreKnows() = runTest {
        tideItem = { null }
        val vm = viewModel(backgroundScope)
        vm.onSight(tide)
        advanceUntilIdle()
        assertEquals(InboxSight.Seen(tide), vm.sheet.value.sight)
        vm.takeSight()
        advanceUntilIdle()
        assertTrue(listed().isEmpty() && shared.isEmpty())
        assertFalse(vm.sheet.value.leaving)
    }

    @Test
    fun should_tryATideCodeAgain_onAPress_when_offline() = runTest {
        tideItem = { throw IOException("offline") }
        val vm = viewModel(backgroundScope)
        vm.onSight(tide)
        advanceUntilIdle()
        assertEquals(InboxSight.Failed(tide), vm.sheet.value.sight)
        tideItem = { ajala }
        vm.takeSight()
        advanceUntilIdle()
        assertTrue(vm.sheet.value.sight is InboxSight.Found)
    }

    @Test
    fun should_stayAShutter_when_noAlbumHasTheBarcode() = runTest {
        release = { null }
        val vm = viewModel(backgroundScope)
        vm.onSight(barcode)
        advanceUntilIdle()
        assertEquals(InboxSight.Seen(barcode), vm.sheet.value.sight)
    }

    @Test
    fun should_askAgain_onAPress_when_theLookUpDidntGoThrough() = runTest {
        release = { throw IOException("503") }
        val vm = viewModel(backgroundScope)
        vm.onSight(barcode)
        advanceUntilIdle()
        assertEquals(InboxSight.Failed(barcode), vm.sheet.value.sight)
        release = { BarcodeRelease("Blue Rev", "Alvvays", 2022, 14, null) }
        vm.takeSight()
        advanceUntilIdle()
        assertTrue(vm.sheet.value.sight is InboxSight.Found)
        assertTrue(listed().isEmpty())
    }

    @Test
    fun should_keepAQrCodesLink_asPastingItDoes() = runTest {
        val vm = viewModel(backgroundScope)
        val text = "https://open.spotify.com/track/2374M0fQpWi3dLnB54qaLX"
        vm.onSight(InboxPictureCode.Link(text))
        advanceUntilIdle()
        assertTrue(shared.isEmpty())
        vm.takeSight()
        advanceUntilIdle()
        assertEquals(listOf(text), shared)
        assertEquals("link", vm.landing.value?.entryId)
        assertTrue(vm.sheet.value.leaving)
    }

    @Test
    fun should_sayWhy_when_aQrCodesLinkIsRefused() = runTest {
        refused = ShareToInboxState.Refused.Reason.ShareExpired
        val vm = viewModel(backgroundScope)
        vm.onSight(InboxPictureCode.Link("https://music.example/share/abc"))
        advanceUntilIdle()
        vm.takeSight()
        advanceUntilIdle()
        // Over the ways in, where the reason can be read.
        assertEquals(InboxSheetMode.Pick, vm.sheet.value.mode)
        assertEquals(InboxPasteProblem.ShareExpired, vm.sheet.value.pasteProblem)
        assertEquals(InboxSight.None, vm.sheet.value.sight)
        assertFalse(vm.sheet.value.leaving)
    }

    // ── the photo ──

    @Test
    fun should_takeTheTideCodesWord_overTheTextBesideIt() = runTest {
        codeOnPhoto = tide
        look = { InboxImages.Look(null, null, listOf(song("b", "A line of the lyrics"))) }
        val vm = viewModel(backgroundScope)
        vm.onPhoto(photo, null)
        advanceUntilIdle()
        val shot = vm.sheet.value.shot!!
        assertEquals(listOf("Ajala"), shot.hits.map { it.title })
        assertFalse(shot.looking)
        assertEquals("the lyrics are not looked for", 0, looks)
    }

    @Test
    fun should_readThePhotosText_when_itsTideCodeOpensNothing() = runTest {
        codeOnPhoto = tide
        look = { InboxImages.Look(null, null, listOf(song("b", "Victory Dance"))) }
        for (answer in listOf<suspend (TideCodeContent) -> TideCodeItem?>({ null }, { throw IOException("offline") })) {
            tideItem = answer
            val vm = viewModel(backgroundScope)
            vm.onPhoto(photo, null)
            advanceUntilIdle()
            assertEquals(listOf("Victory Dance"), vm.sheet.value.shot!!.hits.map { it.title })
        }
    }

    @Test
    fun should_offerTheSongThatMayBeMeant_afterTheOnesFound() = runTest {
        look = { InboxImages.Look(null, null, listOf(ImageSong("b", "Ajalla", null, ImageSong.REVIEW, title = "Ajala (Live)"), song("a", "Ajala"))) }
        val vm = viewModel(backgroundScope)
        vm.onPhoto(photo, null)
        advanceUntilIdle()
        assertEquals(listOf("Ajala", "Ajala (Live)"), vm.sheet.value.shot!!.hits.map { it.title })
    }

    @Test
    fun should_notSayNothingWasFound_when_thePhotoWasNotRead_andReadItAgain() = runTest {
        look = { InboxImages.Look(null, null, null, InboxImages.Unread.Downloading) }
        val vm = viewModel(backgroundScope)
        vm.onPhoto(photo, null)
        advanceUntilIdle()
        assertTrue(vm.sheet.value.shot!!.failed)
        assertEquals(InboxImages.Unread.Downloading, vm.sheet.value.shot!!.unread)

        look = { InboxImages.Look(null, null, listOf(song("a", "Ajala"))) }
        vm.retryShot()
        advanceUntilIdle()
        assertFalse(vm.sheet.value.shot!!.failed)
        assertEquals(listOf("Ajala"), vm.sheet.value.shot!!.hits.map { it.title })
    }

    @Test
    fun should_stayOnThePhoto_showWhatIsOnIt_and_keepNothing() = runTest {
        val read = CompletableDeferred<InboxImages.Look>()
        look = { read.await() }
        val vm = viewModel(backgroundScope)
        vm.onPhoto(photo, null) { discarded++ }
        assertEquals(InboxSheetMode.Shot, vm.sheet.value.mode)
        assertTrue(vm.sheet.value.shot!!.looking)
        read.complete(InboxImages.Look(null, null, listOf(song("a", "Ajala"), ImageSong("b", "Nope", null, ImageSong.NOT_FOUND))))
        advanceUntilIdle()
        val shot = vm.sheet.value.shot!!
        assertEquals(listOf("Ajala"), shot.hits.map { it.title })
        assertFalse(shot.looking)

        vm.openShotPage()
        assertTrue(vm.sheet.value.shot!!.page)
        vm.closeShotPage()
        assertFalse(vm.sheet.value.shot!!.page)
        assertTrue("the results keep nothing", keptWith.isEmpty() && listed().isEmpty())

        vm.closeSheet()
        assertEquals("the photo's file is gone with the panel", 1, discarded)
    }

    @Test
    fun should_saveWithoutWaiting_forWhatIsOnThePhoto() = runTest {
        val never = CompletableDeferred<InboxImages.Look>()
        look = { never.await() }
        val vm = viewModel(backgroundScope)
        vm.onPhoto(photo, null) { discarded++ }
        advanceUntilIdle()
        vm.saveShot()
        advanceUntilIdle()
        assertEquals(listOf<InboxImages.Look?>(null), keptWith)
        assertEquals("photo", vm.landing.value?.entryId)
        assertTrue(vm.sheet.value.leaving)
        assertEquals(1, discarded)
    }

    @Test
    fun should_close_once_everythingFoundIsIn() = runTest {
        look = { InboxImages.Look(null, null, listOf(song("a", "Ajala"), song("b", "Victory Dance"))) }
        val vm = viewModel(backgroundScope)
        vm.onPhoto(photo, null)
        advanceUntilIdle()
        val (one, two) = vm.sheet.value.shot!!.hits
        vm.add(one)
        settle()
        assertFalse("one still to go", vm.sheet.value.leaving)
        vm.add(two)
        settle()
        assertTrue(vm.sheet.value.leaving)
        assertEquals("Victory Dance", vm.landing.value?.hit?.title)
        assertTrue("the photo itself wasn't asked for", keptWith.isEmpty())
    }

    @Test
    fun should_keepTheLastOnesPlaceFree_fromTheMomentItIsIn() = runTest {
        look = { InboxImages.Look(null, null, listOf(song("a", "Ajala"))) }
        val vm = viewModel(backgroundScope)
        vm.onPhoto(photo, null)
        advanceUntilIdle()
        vm.add(vm.sheet.value.shot!!.hits.single())
        var turns = 0
        while (vm.landing.value == null && turns++ < 400) advanceTimeBy(1)
        assertEquals("Ajala", vm.landing.value?.hit?.title)
        assertFalse("the panel still shows it is in", vm.sheet.value.leaving)
        assertFalse(vm.landing.value!!.landed)

        // Closed in that moment: nothing flies, and its place isn't left waiting.
        vm.closeSheet()
        assertTrue(vm.landing.value!!.landed)
    }

    @Test
    fun should_throwAwayAPhoto_thatComesAfterThePanelClosed() = runTest {
        val vm = viewModel(backgroundScope)
        vm.closeSheet()
        vm.onPhoto(photo, null) { discarded++ }
        advanceUntilIdle()
        assertEquals(1, discarded)
        assertNull(vm.sheet.value.shot)
    }

    @Test
    fun should_throwAwayAPhotoNotSaved_when_theInboxGoes() = runTest {
        val vm = viewModel(backgroundScope)
        val store = ViewModelStore().apply { put("inbox", vm) }
        look = { awaitCancellation() }
        vm.onPhoto(photo, null) { discarded++ }
        settle()
        store.clear()
        assertEquals(1, discarded)
    }

    @Test
    fun should_flyAPastedPicture_toItsPlace() = runTest {
        val vm = viewModel(backgroundScope)
        vm.backToPick()
        vm.pastePicture(photo)
        advanceUntilIdle()
        assertEquals("photo", vm.landing.value?.entryId)
        assertTrue(vm.sheet.value.leaving)
    }

    @Test
    fun should_keepThePastedPictureItself_when_itsCodeIsAnAlbumsOrALink() = runTest {
        codeOnPhoto = barcode
        val vm = viewModel(backgroundScope)
        vm.backToPick()
        vm.pastePicture(photo)
        advanceUntilIdle()
        assertEquals(1, keptWith.size)
        assertTrue(asked.isEmpty())
    }

    @Test
    fun should_openAPastedPicturesTideCode() = runTest {
        codeOnPhoto = tide
        val vm = viewModel(backgroundScope)
        vm.backToPick()
        vm.pastePicture(photo)
        advanceUntilIdle()
        assertEquals(listOf(ajala.url), shared)
        assertTrue(keptWith.isEmpty())
    }
}
