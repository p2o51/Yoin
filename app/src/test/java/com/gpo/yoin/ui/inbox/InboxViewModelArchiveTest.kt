package com.gpo.yoin.ui.inbox

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.inbox.InboxCoordinator
import com.gpo.yoin.data.inbox.InboxDraft
import com.gpo.yoin.data.inbox.InboxEntitlement
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxKnownMatch
import com.gpo.yoin.data.inbox.InboxLibraryWriter
import com.gpo.yoin.data.inbox.InboxMatch
import com.gpo.yoin.data.inbox.InboxMatcher
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxPlaylistMatch
import com.gpo.yoin.data.inbox.InboxPlaylistTrack
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.inbox.image.InboxPictureCode
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.remote.musicbrainz.BarcodeRelease
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.testutil.testProfile
import com.gpo.yoin.ui.common.AppNotices
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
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

@RunWith(RobolectricTestRunner::class)
class InboxViewModelArchiveTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var database: YoinDatabase
    private val unlimited = MutableStateFlow(false)
    private var noteSeen = false
    private val notices = AppNotices()
    private var account: String? = null
    private val writes = mutableListOf<String>()
    private var release: BarcodeRelease? = null
    private var source: MusicSource? = null
    private var signedIn = emptyList<Profile>()
    private val queued = mutableListOf<String>()
    private var dropped = 0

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

    private fun viewModel(scope: kotlinx.coroutines.CoroutineScope): Pair<InboxViewModel, InboxRepository> {
        val repository = InboxRepository(
            database,
            entitlement = object : InboxEntitlement {
                override fun isUnlimited() = unlimited.value
                override fun unlimitedChanges() = unlimited
            },
        )
        val coordinator = InboxCoordinator(
            scope = scope,
            repository = repository,
            accounts = object : InboxAccounts {
                override suspend fun profiles(): List<Profile> = emptyList()
                override fun activeProfileId(): String? = account
                override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = null
            },
            matcher = InboxMatcher(),
            writer = InboxLibraryWriter { _, _, id ->
                writes += id.rawId
                Result.success(Unit)
            },
            dropFiles = { dropped++ },
        )
        val vm = InboxViewModel(
            coordinator = coordinator,
            profiles = flowOf(signedIn),
            activeProfileId = MutableStateFlow(account),
            activeSource = MutableStateFlow(source),
            barcodeLookup = { release },
            notices = notices,
            archiveNoteSeen = { noteSeen },
            markArchiveNoteSeen = { noteSeen = true },
            enqueuePlaylistMatch = { queued += it },
        )
        return vm to repository
    }

    /**
     * Room answers off the test scheduler: poll, its clock going no faster than the real one. It blocks, or [runTest]
     * would run ahead to the end of the undo's five seconds meanwhile.
     */
    private fun <T> TestScope.eventually(read: suspend () -> T, ok: (T) -> Boolean): T = runBlocking {
        withTimeout(5_000) {
            var value = read()
            while (!ok(value)) {
                testScheduler.advanceTimeBy(POLL_MS)
                mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(POLL_MS)
                delay(POLL_MS)
                value = read()
            }
            value
        }
    }

    @Test
    fun should_showTheNoteOnce_and_offerUndo_when_archivingOnTheFreeInbox() = runTest {
        val (vm, repository) = viewModel(backgroundScope)
        backgroundScope.launch { vm.state.collect {} }
        val first = repository.add(InboxDraft(InboxKind.Song, "Ajala", "Ezra Collective", origin = InboxOrigin.Searched))
        repository.add(InboxDraft(InboxKind.Song, "Image", "Magdalena Bay", origin = InboxOrigin.Searched))
        eventually({ vm.state.value.rows.size }) { it == 2 }

        vm.archive(first.entryId)
        val undo = eventually({ vm.undo.value }) { it != null }!!
        assertEquals("Ajala", undo.row.title)
        assertFalse(undo.added)
        val shown = eventually({ vm.state.value }) { it.archiveNote && it.rows.size == 1 }
        assertTrue(shown.archived.isEmpty())

        // Undo brings it back.
        vm.undoLast()
        assertNull(vm.undo.value)
        eventually({ repository.items.first().size }) { it == 2 }

        // Read once, it doesn't come back.
        vm.dismissArchiveNote()
        assertTrue(noteSeen)
        assertFalse(vm.state.value.archiveNote)
        vm.archive(first.entryId)
        eventually({ vm.state.value.rows.size }) { it == 1 }
        assertFalse(vm.state.value.archiveNote)
    }

    @Test
    fun should_askTheServerForACoverAsLargeAsTheOpenedCard() = runTest {
        account = "nav"
        source = FakeMusicSource(profileId = "nav", coverUrlResolver = { _, size -> "https://test.invalid/cover?size=$size" })
        val (vm, repository) = viewModel(backgroundScope)
        backgroundScope.launch { vm.state.collect {} }
        val key = CoverRef.toStorageKey(CoverRef.SourceRelative("al-1"))
        repository.add(InboxDraft(InboxKind.Song, "Ajala", "Ezra Collective", coverKey = key, coverProfileId = "nav", origin = InboxOrigin.Searched))
        val row = eventually({ vm.state.value.rows }) { it.size == 1 }.single()
        assertEquals("https://test.invalid/cover?size=1024", row.coverUrl)
    }

    @Test
    fun should_matchAPlaylistOn_when_theLastRunWasCutShort() = runTest {
        signedIn = listOf(testProfile(id = "sp", provider = MediaId.PROVIDER_SPOTIFY))
        val (vm, repository) = viewModel(backgroundScope)
        val tracks = List(3) { InboxPlaylistTrack("Song $it", listOf("Mira Sol"), null, null) }
        suspend fun keep(name: String, checked: Int): String {
            val id = repository.keepTextPlaylist(name, "", tracks).entry.id
            repository.savePlaylistMatch(InboxPlaylistMatch(id, "sp", MediaId.PROVIDER_SPOTIFY, checked, 3, emptyList(), completed = checked == 3, updatedAt = 0))
            return id
        }
        keep("Whole", checked = 3)
        val cut = keep("Cut short", checked = 1)
        backgroundScope.launch { vm.state.collect {} }
        eventually({ vm.state.value.rows.size }) { it == 2 }
        assertEquals(listOf(cut), queued)
    }

    @Test
    fun should_leaveNothingToCallBack_when_whatLeftIsAddedAgain() = runTest {
        release = BarcodeRelease("Blue Rev", "Alvvays", 2022, 14, null)
        val (vm, repository) = viewModel(backgroundScope)
        backgroundScope.launch { vm.state.collect {} }
        val album = repository.add(InboxDraft(InboxKind.Album, "Blue Rev", "Alvvays", origin = InboxOrigin.Scanned))
        eventually({ vm.state.value.rows.size }) { it == 1 }
        vm.archive(album.entryId)
        eventually({ vm.undo.value }) { it != null }

        vm.openSheet(InboxSheetMode.Camera)
        vm.onSight(InboxPictureCode.Barcode("0602445789011"))
        eventually({ vm.sheet.value.sight }) { it is InboxSight.Found }
        vm.takeSight()

        assertEquals(album.entryId, eventually({ vm.landing.value }) { it != null }!!.entryId)
        assertNull(vm.undo.value)
        assertEquals(1, eventually({ repository.items.first() }) { it.isNotEmpty() }.size)
    }

    private fun found(title: String, id: String) = InboxDraft(
        InboxKind.Song, title, "Ezra Collective", origin = InboxOrigin.Searched,
        known = InboxKnownMatch("sp", InboxMatch(MediaId.PROVIDER_SPOTIFY, InboxMatch.State.Found(id, title, null))),
    )

    @Test
    fun should_tellTheAccountNothing_when_anAddIsTakenBack() = runTest {
        account = "sp"
        val (vm, repository) = viewModel(backgroundScope)
        backgroundScope.launch { vm.state.collect {} }
        val ajala = repository.add(found("Ajala", "t1"))
        eventually({ vm.state.value.rows.size }) { it == 1 }

        vm.addToLibrary(ajala.entryId)
        assertTrue(vm.undo.value!!.added)
        vm.undoLast()

        assertNull(vm.undo.value)
        eventually({ vm.state.value.rows.map { it.title } }) { it == listOf("Ajala") }
        assertTrue(writes.isEmpty())
    }

    @Test
    fun should_tellTheAccount_when_somethingElseLeaves_beforeTheTimeIsUp() = runTest {
        account = "sp"
        val (vm, repository) = viewModel(backgroundScope)
        backgroundScope.launch { vm.state.collect {} }
        val ajala = repository.add(found("Ajala", "t1"))
        val image = repository.add(found("Image", "t2"))
        eventually({ vm.state.value.rows.size }) { it == 2 }

        vm.addToLibrary(ajala.entryId)
        vm.archive(image.entryId)

        eventually({ writes.toList() }) { it == listOf("t1") }
        assertEquals(0, eventually({ repository.items.first().size }) { it == 0 })
    }

    @Test
    fun should_listAndRestoreArchived_onTheUnlimitedInbox_withoutTheNote() = runTest {
        unlimited.value = true
        val (vm, repository) = viewModel(backgroundScope)
        backgroundScope.launch { vm.state.collect {} }
        val blueRev = repository.add(InboxDraft(InboxKind.Album, "Blue Rev", "Alvvays", origin = InboxOrigin.Scanned))

        eventually({ vm.state.value.rows.size }) { it == 1 }
        vm.archive(blueRev.entryId)

        val state = eventually({ vm.state.value }) { it.archived.size == 1 }
        assertEquals("Blue Rev", state.archived.single().title)
        assertFalse(state.archiveNote)
        assertTrue(state.rows.isEmpty())
        assertFalse(state.isEmpty)

        // 回到收件箱 puts it back on top of the list.
        vm.unarchive(blueRev.entryId)
        val rows = runCatching {
            eventually({ repository.items.first().map { it.entry.title } }) { it == listOf("Blue Rev") }
        }
        assertEquals("state ${database.inboxDao().all().map { it.state }}", listOf("Blue Rev"), rows.getOrNull())
    }

    private companion object {
        const val POLL_MS = 20L
    }

    @Test
    fun should_bringItBack_when_aDeleteIsUndone() = runTest {
        val (vm, repository) = viewModel(backgroundScope)
        backgroundScope.launch { vm.state.collect {} }
        val first = repository.add(InboxDraft(InboxKind.Song, "Ajala", "Ezra Collective", origin = InboxOrigin.Searched))
        eventually({ vm.state.value.rows.size }) { it == 1 }

        vm.delete(first.entryId)
        val undo = eventually({ vm.undo.value }) { it != null }!!
        assertTrue(undo.deleted)
        assertFalse(undo.added)
        eventually({ vm.state.value.rows.size }) { it == 0 }
        assertFalse("the archive's note is not a delete's", vm.state.value.archiveNote)

        vm.undoLast()
        eventually({ vm.state.value.rows.size }) { it == 1 }
        assertEquals(0, dropped)
    }

    @Test
    fun should_beGoneWithItsFiles_when_aDeletesUndoIsOver() = runTest {
        val (vm, repository) = viewModel(backgroundScope)
        backgroundScope.launch { vm.state.collect {} }
        val first = repository.add(InboxDraft(InboxKind.Song, "Ajala", "Ezra Collective", origin = InboxOrigin.Searched))
        eventually({ vm.state.value.rows.size }) { it == 1 }

        vm.delete(first.entryId)
        eventually({ vm.undo.value }) { it != null }
        assertEquals("deleted", database.inboxDao().byId(first.entryId)?.state)

        vm.settleUndo()
        eventually({ dropped }) { it == 1 }
        assertNull(database.inboxDao().byId(first.entryId))
    }
}
