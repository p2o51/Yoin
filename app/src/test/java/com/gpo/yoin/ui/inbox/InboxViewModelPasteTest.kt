package com.gpo.yoin.ui.inbox

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.inbox.InboxCoordinator
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxLibraryWriter
import com.gpo.yoin.data.inbox.InboxMatcher
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.inbox.ShareToInboxState
import com.gpo.yoin.data.inbox.image.ImageNameReader
import com.gpo.yoin.data.inbox.image.ImageSong
import com.gpo.yoin.data.inbox.image.InboxImages
import com.gpo.yoin.data.inbox.image.InboxPictureCode
import com.gpo.yoin.data.inbox.image.InboxPictureCodeReader
import com.gpo.yoin.data.inbox.image.NamesBy
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.remote.musicbrainz.BarcodeRelease
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.tidecode.TideCodeItem
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.tidecode.TideCodeContent
import com.gpo.yoin.shared.tidecode.TideCodeKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.ui.common.AppNotices
import java.io.ByteArrayInputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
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
 * 链接和文本 in the Inbox's "+" sheet (YOI-63, YOI-146): pasted or typed text goes through Share to Yoin's pipeline (a
 * fake here), the sheet showing its receipt; a song list its confirm page; other words the songs they name, or Yoin's
 * search for them; an empty clipboard says so; the services line follows Magic links. And 图像: a photo or a single
 * pick is read for a barcode first, else kept as a picture.
 */
@RunWith(RobolectricTestRunner::class)
class InboxViewModelPasteTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var database: YoinDatabase
    private val shared = mutableListOf<String>()

    /** What the fake pipeline answers for the next share. */
    private var answer: (String) -> StateFlow<ShareToInboxState> = { MutableStateFlow(ShareToInboxState.NoLink(it)) }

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

    /** The songs the fake reader finds in typed words (null: the reader isn't there). */
    private var songsInText: (suspend (String) -> List<ImageSong>?)? = null
    private var namesBy: NamesBy? = null
    private val searchedInYoin = mutableListOf<String>()
    private var pictureCode: InboxPictureCode? = null
    private var tideItem: suspend (TideCodeContent) -> TideCodeItem? = { null }
    private val kept = mutableListOf<Pair<Int, InboxOrigin>>()
    private val barcodes = mutableListOf<String>()

    /** What MusicBrainz answers for a barcode (null: no album; a throw: not reached). */
    private var release: suspend (String) -> BarcodeRelease? = { null }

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
                barcodes += code
                release(code)
            },
            notices = AppNotices(),
            shareLink = { text ->
                shared += text
                answer(text)
            },
            keepImages = { images, origin ->
                kept += images.size to origin
                images.map { InboxImages.Imported.Kept(entryId = "p", wasListed = false, filePath = "/kept/${it.name}", screenshot = false) }
            },
            songsInText = songsInText?.let { find -> { text -> InboxImages.Look(null, namesBy?.let { ImageNameReader.Read(emptyList(), it) }, find(text)) } },
            pictureCodes = InboxPictureCodeReader { pictureCode },
            tideItem = { tideItem(it) },
            searchInYoin = { searchedInYoin += it },
        )
    }

    private fun picture(name: String) = InboxImages.SharedImage(name, "image/jpeg", 3L) { ByteArrayInputStream(byteArrayOf(1, 2, 3)) }

    private val playlist = YoinMusicLinkParser.parse("https://open.spotify.com/playlist/37i9dQZF1DXdbXrPNafg9d")!!

    private fun kept(resolving: Boolean) = ShareToInboxState.Kept(
        entryId = "e1",
        link = playlist,
        kind = InboxKind.Playlist,
        title = "City Pop Essentials".takeUnless { resolving },
        resolving = resolving,
    )

    @Test
    fun should_openTheField_when_theClipboardHoldsNothing() = runTest {
        val vm = viewModel(backgroundScope)
        backgroundScope.launch { vm.sheet.collect {} }
        vm.openSheet()

        vm.pasteLink(null)
        advanceUntilIdle()

        val sheet = vm.sheet.value
        assertEquals(InboxSheetMode.Pick, sheet.mode)
        assertTrue(sheet.pasteField)
        assertEquals(InboxPasteProblem.ClipboardEmpty, sheet.pasteProblem)
        assertTrue("nothing to share", shared.isEmpty())

        vm.clearPasteProblem()
        advanceUntilIdle()
        assertNull(vm.sheet.value.pasteProblem)
    }

    // ── words typed or pasted (YOI-146) ────────────────────────────────────────────────────────────────

    @Test
    fun should_offerYoinSearch_when_theWordsAreNoLinkAndNameNoSong() = runTest {
        val vm = viewModel(backgroundScope)
        backgroundScope.launch { vm.sheet.collect {} }
        vm.openSheet()

        vm.pasteLink("  a band I heard last night  ", fromField = true)
        advanceUntilIdle()
        assertEquals(listOf("a band I heard last night"), shared)
        assertEquals(InboxSheetMode.Text, vm.sheet.value.mode)
        assertEquals(InboxTextState.None("a band I heard last night"), vm.sheet.value.text)
        assertNull("words are no error", vm.sheet.value.pasteProblem)

        vm.searchTyped()
        advanceUntilIdle()
        assertEquals(listOf("a band I heard last night"), searchedInYoin)
        assertFalse(vm.sheet.value.open)
    }

    @Test
    fun should_listTheSongsTheWordsName_and_addOneAsTyped() = runTest {
        val asked = mutableListOf<String>()
        songsInText = { text ->
            asked += text
            listOf(
                ImageSong("k1", "Ajala", "Ezra Collective", ImageSong.FOUND, profileId = "p1", provider = "subsonic", mediaId = "t1", title = "Ajala", artist = "Ezra Collective", album = "Where I'm Meant to Be"),
                ImageSong("k2", "Nope", null, ImageSong.NOT_FOUND),
            )
        }
        val vm = viewModel(backgroundScope)
        backgroundScope.launch { vm.state.collect {} }
        backgroundScope.launch { vm.sheet.collect {} }
        vm.openSheet()

        vm.pasteLink("that Ajala song by Ezra Collective", fromField = true)
        advanceUntilIdle()
        assertEquals(listOf("that Ajala song by Ezra Collective"), asked)
        val found = vm.sheet.value.text as InboxTextState.Found
        val hit = found.hits.single()
        assertEquals("Ajala", hit.title)
        assertEquals(InboxOrigin.Typed, hit.draft.origin)
        assertEquals("p1", hit.draft.known?.profileId)

        vm.add(hit)
        advanceUntilIdle()
        val entry = InboxRepository(database).items.first().single().entry
        assertEquals("Ajala", entry.title)
        assertEquals(InboxOrigin.Typed, entry.origin)
        // Room tells the list on its own thread: wait for it in real time.
        val listed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            kotlinx.coroutines.withTimeoutOrNull(5_000) {
                vm.sheet.first { (it.text as? InboxTextState.Found)?.hits?.single()?.inInbox == true }
            }
        }
        assertTrue("已在收件箱", listed != null)

        vm.backToPick()
        assertEquals(InboxSheetMode.Pick, vm.sheet.value.mode)
    }

    @Test
    fun should_sayItCouldntConnect_notNoSong_when_theLookUpDidntGoThrough_and_retry() = runTest {
        val asked = mutableListOf<String>()
        songsInText = { text ->
            asked += text
            when (asked.size) {
                // Offline, a server error: a throw.
                1 -> throw java.io.IOException("offline")
                // No account answered, or not in time: null.
                2 -> null
                else -> emptyList()
            }
        }
        val vm = viewModel(backgroundScope)
        backgroundScope.launch { vm.sheet.collect {} }
        vm.openSheet()

        vm.pasteLink("that Ajala song", fromField = true)
        advanceUntilIdle()
        assertEquals(InboxTextState.Failed("that Ajala song"), vm.sheet.value.text)

        vm.retryTyped()
        advanceUntilIdle()
        assertEquals(InboxTextState.Failed("that Ajala song"), vm.sheet.value.text)

        vm.retryTyped()
        advanceUntilIdle()
        assertEquals(listOf("that Ajala song", "that Ajala song", "that Ajala song"), asked)
        assertEquals("reached, nothing found", InboxTextState.None("that Ajala song"), vm.sheet.value.text)
    }

    @Test
    fun should_sayTheWordsWentToTheAiService_onlyWhenItReadThem() = runTest {
        songsInText = { emptyList() }
        namesBy = NamesBy.Cloud
        val vm = viewModel(backgroundScope)
        backgroundScope.launch { vm.sheet.collect {} }
        vm.openSheet()
        vm.pasteLink("that Ajala song", fromField = true)
        advanceUntilIdle()
        assertTrue(vm.sheet.value.textSent)

        namesBy = NamesBy.Rules
        vm.pasteLink("another song", fromField = true)
        advanceUntilIdle()
        assertFalse(vm.sheet.value.textSent)
    }

    @Test
    fun should_stillOfferYoinSearch_after_aLookUpThatDidntGoThrough() = runTest {
        songsInText = { null }
        val vm = viewModel(backgroundScope)
        backgroundScope.launch { vm.sheet.collect {} }
        vm.openSheet()

        vm.pasteLink("that Ajala song", fromField = true)
        advanceUntilIdle()
        assertEquals(InboxTextState.Failed("that Ajala song"), vm.sheet.value.text)
        vm.searchTyped()
        assertEquals(listOf("that Ajala song"), searchedInYoin)
        assertFalse(vm.sheet.value.open)
    }

    // ── pictures from the sheet (YOI-146) ──────────────────────────────────────────────────────────────

    @Test
    fun should_sayItCouldntConnect_notNoAlbum_when_musicBrainzFails_and_retry() = runTest {
        pictureCode = InboxPictureCode.Barcode("0602445789011")
        release = { throw java.io.IOException("MusicBrainz 503") }
        val vm = viewModel(backgroundScope)
        backgroundScope.launch { vm.sheet.collect {} }
        vm.openSheet()

        vm.takePictures(listOf(picture("pick.jpg")), InboxOrigin.Picked)
        advanceUntilIdle()
        assertEquals(InboxBarcodeState.Failed("0602445789011"), vm.sheet.value.barcode)
        assertEquals(InboxOrigin.Picked, vm.sheet.value.barcodeOrigin)

        release = { null }
        vm.retryBarcode()
        advanceUntilIdle()
        assertEquals(listOf("0602445789011", "0602445789011"), barcodes)
        assertEquals("reached, no album", InboxBarcodeState.None("0602445789011"), vm.sheet.value.barcode)
        assertEquals("the retry keeps where the picture came from", InboxOrigin.Picked, vm.sheet.value.barcodeOrigin)
    }

    @Test
    fun should_rememberThatTheBarcodeCameFromAPhoto() = runTest {
        pictureCode = InboxPictureCode.Barcode("0602445789011")
        val vm = viewModel(backgroundScope)
        backgroundScope.launch { vm.sheet.collect {} }
        vm.openSheet()

        vm.takePictures(listOf(picture("photo.jpg")), InboxOrigin.Camera)
        advanceUntilIdle()
        assertEquals(InboxBarcodeState.None("0602445789011"), vm.sheet.value.barcode)
        assertEquals(InboxOrigin.Camera, vm.sheet.value.barcodeOrigin)
    }

    @Test
    fun should_lookTheAlbumUp_when_aPhotoHoldsABarcode() = runTest {
        pictureCode = InboxPictureCode.Barcode("0602445789011")
        val vm = viewModel(backgroundScope)
        backgroundScope.launch { vm.sheet.collect {} }
        vm.openSheet()

        vm.takePictures(listOf(picture("photo.jpg")), InboxOrigin.Camera)
        advanceUntilIdle()
        assertEquals(listOf("0602445789011"), barcodes)
        assertEquals(InboxSheetMode.Barcode, vm.sheet.value.mode)
        assertTrue("not kept as a picture", kept.isEmpty())
        assertFalse(vm.sheet.value.leaving)
    }

    @Test
    fun should_pasteTheLinkOfAPickedPicturesTideCode() = runTest {
        pictureCode = InboxPictureCode.Tide(TideCodeContent(TideCodeKind.Song, 1440316771))
        val url = "https://music.apple.com/jp/song/9001"
        tideItem = { TideCodeItem(url, MusicLinkMetadata(YoinMusicLinkKind.Track, "Ajala", "Ezra Collective")) }
        answer = { MutableStateFlow(ShareToInboxState.Kept("e1", link = null, kind = InboxKind.Song, title = "Ajala", resolving = false)) }
        val vm = viewModel(backgroundScope)
        backgroundScope.launch { vm.sheet.collect {} }
        vm.openSheet()

        vm.takePictures(listOf(picture("card.jpg")), InboxOrigin.Picked)
        advanceUntilIdle()
        assertEquals(listOf(url), shared)
        assertEquals(InboxSheetMode.Link, vm.sheet.value.mode)
        assertTrue("not kept as a picture", kept.isEmpty())
    }

    @Test
    fun should_keepThePicture_when_itsTideCodeOpensNothing_orCouldntBeLookedUp() = runTest {
        pictureCode = InboxPictureCode.Tide(TideCodeContent(TideCodeKind.Song, 1440316771))
        for (none in listOf<suspend (TideCodeContent) -> TideCodeItem?>({ null }, { throw java.io.IOException("offline") })) {
            kept.clear()
            tideItem = none
            val vm = viewModel(backgroundScope)
            backgroundScope.launch { vm.sheet.collect {} }
            vm.openSheet()
            vm.takePictures(listOf(picture("card.jpg")), InboxOrigin.Picked)
            advanceUntilIdle()
            assertEquals(listOf(1 to InboxOrigin.Picked), kept)
            assertTrue(shared.isEmpty())
        }
    }

    @Test
    fun should_keepThePhotoAsAPicture_and_leave_when_itHoldsNoCode() = runTest {
        val vm = viewModel(backgroundScope)
        backgroundScope.launch { vm.sheet.collect {} }
        vm.openSheet()

        vm.takePictures(listOf(picture("photo.jpg")), InboxOrigin.Camera)
        advanceUntilIdle()
        assertEquals(listOf(1 to InboxOrigin.Camera), kept)
        assertTrue(vm.sheet.value.leaving)
        assertTrue(barcodes.isEmpty())

        vm.closeSheet()
        assertFalse(vm.sheet.value.leaving)
    }

    @Test
    fun should_keepSeveralPicksAsPictures_withoutReadingCodes() = runTest {
        pictureCode = InboxPictureCode.Barcode("0602445789011")
        val vm = viewModel(backgroundScope)
        backgroundScope.launch { vm.sheet.collect {} }
        vm.openSheet()

        vm.takePictures(listOf(picture("a.jpg"), picture("b.jpg")), InboxOrigin.Picked)
        advanceUntilIdle()
        assertEquals(listOf(2 to InboxOrigin.Picked), kept)
        assertTrue(barcodes.isEmpty())
        assertTrue(vm.sheet.value.leaving)
    }

    @Test
    fun should_keepTheLinkAsSharingDoes_and_showItsReceipt() = runTest {
        val vm = viewModel(backgroundScope)
        backgroundScope.launch { vm.sheet.collect {} }
        val flow = MutableStateFlow<ShareToInboxState>(ShareToInboxState.Saving)
        answer = { flow }
        vm.openSheet()
        vm.pasteLink(null)
        advanceUntilIdle()

        vm.pasteLink("Listen: https://open.spotify.com/playlist/37i9dQZF1DXdbXrPNafg9d?si=x", fromField = true)
        advanceUntilIdle()
        assertEquals(InboxSheetMode.Pick, vm.sheet.value.mode)

        flow.value = kept(resolving = true)
        advanceUntilIdle()
        assertEquals(InboxSheetMode.Link, vm.sheet.value.mode)
        assertFalse(vm.sheet.value.pasteField)
        assertNull(vm.sheet.value.pasteProblem)

        flow.value = kept(resolving = false)
        advanceUntilIdle()
        val receipt = vm.sheet.value.shared as ShareToInboxState.Kept
        assertEquals("City Pop Essentials", receipt.title)
        assertEquals(InboxKind.Playlist, receipt.kind)

        // Seen long enough: it goes to the wall.
        vm.leaveWithLink()
        advanceUntilIdle()
        assertTrue(!vm.sheet.value.open || vm.sheet.value.leaving)
    }

    @Test
    fun should_keepThePicture_when_theLinkInItsCodeIsRefused() = runTest {
        pictureCode = InboxPictureCode.Link("https://music.home.example/share/abc")
        answer = { MutableStateFlow(ShareToInboxState.Refused(it, ShareToInboxState.Refused.Reason.OwnServer)) }
        val vm = viewModel(backgroundScope)
        backgroundScope.launch { vm.sheet.collect {} }
        vm.openSheet()

        vm.takePictures(listOf(picture("pick.jpg")), InboxOrigin.Picked)
        advanceUntilIdle()
        assertEquals(listOf(1 to InboxOrigin.Picked), kept)
        assertTrue(vm.sheet.value.leaving)
    }

    // ── text split into a song list (#yoin:#120) ──────────────────────────────────────────────────────────

    @Test
    fun should_keepANewLinksPlaceFree_untilItFliesThere() = runTest {
        val pipeline = MutableStateFlow<ShareToInboxState>(ShareToInboxState.Saving)
        answer = { pipeline }
        val vm = viewModel(backgroundScope)
        vm.openSheet()
        vm.pasteLink("https://open.spotify.com/playlist/x")
        pipeline.value = kept(resolving = true)
        advanceUntilIdle()
        assertEquals("e1", vm.landing.value?.entryId)
        assertFalse("nothing flies yet", vm.landing.value!!.landed || vm.sheet.value.leaving)

        pipeline.value = kept(resolving = false)
        advanceUntilIdle()
        assertEquals("City Pop Essentials", vm.landing.value?.hit?.title)
        vm.leaveWithLink()
        assertTrue(vm.sheet.value.leaving)
        assertFalse(vm.landing.value!!.landed)
    }

    @Test
    fun should_leaveNoPlaceWaiting_when_somethingElseIsAskedAfterALink() = runTest {
        answer = { MutableStateFlow(kept(resolving = false)) }
        val vm = viewModel(backgroundScope)
        vm.openSheet()
        vm.pasteLink("https://open.spotify.com/playlist/x")
        advanceUntilIdle()
        vm.backToPick()
        assertTrue(vm.landing.value!!.landed)
    }

    @Test
    fun should_showTheConfirmPage_when_thePastedTextIsASongList() = runTest {
        val vm = viewModel(backgroundScope)
        backgroundScope.launch { vm.sheet.collect {} }
        vm.openSheet()

        vm.pasteLink("周末循环\n晴天 - 周杰伦\n后来 - 刘若英\n红豆 - 王菲")
        advanceUntilIdle()

        val sheet = vm.sheet.value
        assertEquals(InboxSheetMode.TextList, sheet.mode)
        assertNull(sheet.pasteProblem)
        val draft = sheet.textList!!
        assertEquals("周末循环", draft.name)
        assertEquals(listOf("晴天", "后来", "红豆"), draft.songs.map { it.title })
        assertEquals(3, draft.picked)
    }

    @Test
    fun should_keepThePickedSongsAsOnePlaylist_when_theListIsSaved() = runTest {
        val vm = viewModel(backgroundScope)
        backgroundScope.launch { vm.sheet.collect {} }
        vm.openSheet()
        vm.pasteLink("周杰伦 - 晴天\n刘若英 - 后来\n王菲 - 红豆")
        advanceUntilIdle()

        vm.changeTextList(vm.sheet.value.textList!!.text.swapped().toggled(2))
        vm.saveTextList("周末循环", "周杰伦、刘若英")
        advanceUntilIdle()

        val repository = InboxRepository(database)
        val entry = repository.items.first().single().entry
        assertEquals(InboxKind.Playlist, entry.kind)
        assertEquals(InboxOrigin.Text, entry.origin)
        assertEquals("周末循环", entry.title)
        assertTrue(entry.keepsSongs)
        val songs = repository.playlist(entry.id)!!.tracks
        assertEquals(listOf("晴天" to listOf("周杰伦"), "后来" to listOf("刘若英")), songs.map { it.title to it.artists })
        assertEquals(false, vm.sheet.value.open)
    }
}
