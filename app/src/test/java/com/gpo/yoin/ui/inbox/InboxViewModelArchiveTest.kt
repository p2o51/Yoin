package com.gpo.yoin.ui.inbox

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.inbox.InboxCoordinator
import com.gpo.yoin.data.inbox.InboxDraft
import com.gpo.yoin.data.inbox.InboxEntitlement
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxLibraryWriter
import com.gpo.yoin.data.inbox.InboxMatcher
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.ui.common.AppNotice
import com.gpo.yoin.ui.common.AppNotices
import com.gpo.yoin.ui.common.UiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
                override fun activeProfileId(): String? = null
                override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = null
            },
            matcher = InboxMatcher(),
            writer = InboxLibraryWriter { _, _, _ -> Result.success(Unit) },
        )
        val vm = InboxViewModel(
            coordinator = coordinator,
            profiles = flowOf(emptyList()),
            activeProfileId = MutableStateFlow(null),
            activeSource = MutableStateFlow(null),
            barcodeLookup = { null },
            notices = notices,
            archiveNoteSeen = { noteSeen },
            markArchiveNoteSeen = { noteSeen = true },
        )
        return vm to repository
    }

    /** Room answers off the test scheduler: poll on the clock, running the scheduler's due work (the search debounce) each turn. */
    private suspend fun <T> TestScope.eventually(read: suspend () -> T, ok: (T) -> Boolean): T = withContext(Dispatchers.Default) {
        withTimeout(5_000) {
            var value = read()
            while (!ok(value)) {
                testScheduler.advanceUntilIdle()
                mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()
                delay(20)
                value = read()
            }
            value
        }
    }

    private suspend fun nextNotice(): AppNotice = withTimeout(5_000) { notices.notices.first() }

    @Test
    fun should_showTheNoteOnce_and_offerUndo_when_archivingOnTheFreeInbox() = runTest {
        val (vm, repository) = viewModel(backgroundScope)
        backgroundScope.launch { vm.state.collect {} }
        val first = repository.add(InboxDraft(InboxKind.Song, "Ajala", "Ezra Collective", origin = InboxOrigin.Searched))
        repository.add(InboxDraft(InboxKind.Song, "Image", "Magdalena Bay", origin = InboxOrigin.Searched))

        vm.archive(first.entryId)
        val notice = nextNotice()
        assertEquals(UiText.Res(R.string.inbox_archived), notice.message)
        assertNotNull(notice.action)
        val shown = eventually({ vm.state.value }) { it.archiveNote && it.rows.size == 1 }
        assertTrue(shown.archived.isEmpty())

        // Undo brings it back.
        notice.action!!.onClick()
        eventually({ repository.items.first().size }) { it == 2 }

        // Read once, it doesn't come back.
        vm.dismissArchiveNote()
        assertTrue(noteSeen)
        assertFalse(vm.state.value.archiveNote)
        vm.archive(first.entryId)
        nextNotice()
        eventually({ vm.state.value.rows.size }) { it == 1 }
        assertFalse(vm.state.value.archiveNote)
    }

    @Test
    fun should_listAndFindArchived_onTheUnlimitedInbox_withoutTheNote() = runTest {
        unlimited.value = true
        val (vm, repository) = viewModel(backgroundScope)
        backgroundScope.launch { vm.state.collect {} }
        val blueRev = repository.add(InboxDraft(InboxKind.Album, "Blue Rev", "Alvvays", origin = InboxOrigin.Scanned))

        vm.archive(blueRev.entryId)
        nextNotice()

        val state = eventually({ vm.state.value }) { it.archived.size == 1 }
        assertEquals("Blue Rev", state.archived.single().title)
        assertFalse(state.archiveNote)
        assertTrue(state.rows.isEmpty())
        assertFalse(state.isEmpty)

        vm.openSheet()
        vm.search("blue rev")
        val sheet = eventually({ vm.sheet.value }) { it.archivedHits.isNotEmpty() }
        assertEquals(blueRev.entryId, sheet.archivedHits.single().archivedId)

        // Adding the archived hit puts it back on top of the list.
        vm.add(sheet.archivedHits.single())
        val rows = runCatching {
            eventually({ repository.items.first().map { it.entry.title } }) { it == listOf("Blue Rev") }
        }
        assertEquals("state ${database.inboxDao().all().map { it.state }}", listOf("Blue Rev"), rows.getOrNull())
    }
}
