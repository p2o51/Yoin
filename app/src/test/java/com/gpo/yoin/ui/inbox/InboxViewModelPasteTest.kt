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
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.OpenInWay
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.ui.common.AppNotices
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
 * 粘贴链接 in the Inbox's "+" sheet (YOI-63): the clipboard's text goes through Share to Yoin's pipeline (a fake
 * here), the sheet showing its receipt; no link opens the field and says why; the services line follows Magic links.
 */
@RunWith(RobolectricTestRunner::class)
class InboxViewModelPasteTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var database: YoinDatabase
    private val shared = mutableListOf<String>()
    private val opened = mutableListOf<YoinMusicLink>()
    private val disabled = MutableStateFlow<Set<String>>(emptySet())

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
            barcodeLookup = { null },
            notices = AppNotices(),
            shareLink = { text ->
                shared += text
                answer(text)
            },
            openSharedLink = { link: YoinMusicLink, _: MusicLinkMetadata? ->
                opened += link
                OpenInWay.Routed
            },
            disabledLinkServices = disabled,
        )
    }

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
        assertEquals(InboxPasteProblem.ClipboardHasNoLink, sheet.pasteProblem)
        assertTrue("nothing to share", shared.isEmpty())
    }

    @Test
    fun should_sayNoLink_when_thePastedTextHasNone() = runTest {
        val vm = viewModel(backgroundScope)
        backgroundScope.launch { vm.sheet.collect {} }
        vm.openSheet()

        vm.pasteLink("  a note, not a link  ")
        advanceUntilIdle()
        assertEquals(listOf("a note, not a link"), shared)
        assertEquals(InboxPasteProblem.ClipboardHasNoLink, vm.sheet.value.pasteProblem)

        vm.clearPasteProblem()
        advanceUntilIdle()
        assertNull(vm.sheet.value.pasteProblem)
        assertTrue(vm.sheet.value.pasteField)

        vm.pasteLink("still not a link", fromField = true)
        advanceUntilIdle()
        assertEquals(InboxPasteProblem.NoLink, vm.sheet.value.pasteProblem)
        assertEquals(InboxSheetMode.Pick, vm.sheet.value.mode)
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

        vm.openShared()
        advanceUntilIdle()
        assertEquals(listOf(playlist), opened)
        assertFalse(vm.sheet.value.open)
    }

    @Test
    fun should_listTheParsersServices_lessThoseTurnedOff() = runTest {
        val vm = viewModel(backgroundScope)
        backgroundScope.launch { vm.sheet.collect {} }
        vm.openSheet()
        advanceUntilIdle()
        assertEquals(YoinMusicLinkService.entries, vm.sheet.value.linkServices)

        disabled.value = setOf(YoinMusicLinkService.Qobuz.name)
        advanceUntilIdle()
        assertEquals(YoinMusicLinkService.entries - YoinMusicLinkService.Qobuz, vm.sheet.value.linkServices)
    }

    // ── text split into a song list (#yoin:#120) ──────────────────────────────────────────────────────────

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

        vm.swapAllTextSongs()
        vm.toggleTextSong(2)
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
