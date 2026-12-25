package com.gpo.yoin.ui.inbox.image

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.inbox.image.ImageSongFinder
import com.gpo.yoin.data.inbox.image.InboxImages
import com.gpo.yoin.data.inbox.image.InboxTextRead
import com.gpo.yoin.data.inbox.image.InboxTextReader
import com.gpo.yoin.data.local.InboxImageRow
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.ui.common.AppNotices
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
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
 * YOI-97: a picture's page has no search of its own. The light field, 选词's 「Yoin 搜索」 and the words copied in Lens
 * all hand their words to Library's one search (searched at once) and the page goes.
 */
@RunWith(RobolectricTestRunner::class)
class InboxImageSearchHandoffTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var database: YoinDatabase
    private val searched = mutableListOf<String>()
    private var archivedHere = 0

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

    /** A screenshot already read, kept as an Inbox entry; its id. */
    private suspend fun keptPicture(repository: InboxRepository): String = repository.keepImage(
        hash = "hash-1",
        origin = InboxOrigin.Shared,
        appName = "微博",
        image = { id ->
            InboxImageRow(
                entryId = id,
                filePath = File(folder.root, "pic.png").path,
                mimeType = "image/png",
                width = 1080,
                height = 2400,
                sizeBytes = 1L,
                contentHash = "hash-1",
                screenshot = true,
                appName = "微博",
                textState = InboxImageRow.TEXT_READ,
                text = "さよーならまたいつか 米津玄師",
                linesJson = null,
                readAt = 1L,
                songsState = InboxImageRow.SONGS_CHECKED,
                songsJson = null,
                checkedAt = 1L,
            )
        },
        copyExists = { true },
    ).result.entryId

    private suspend fun viewModel(archiveOnWall: (() -> Unit)? = null): InboxImageViewModel {
        val repository = InboxRepository(database)
        val entryId = keptPicture(repository)
        val accounts = object : InboxAccounts {
            override suspend fun profiles(): List<Profile> = emptyList()
            override fun activeProfileId(): String? = null
            override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = null
        }
        val images = InboxImages(
            dir = folder.newFolder("inbox"),
            repository = repository,
            reader = object : InboxTextReader {
                override suspend fun read(file: File): InboxTextRead = error("not read here")
            },
            finder = ImageSongFinder(accounts),
        )
        return InboxImageViewModel(
            entryId = entryId,
            repository = repository,
            images = images,
            profiles = flowOf(emptyList()),
            activeProfileId = MutableStateFlow(null),
            activeSource = MutableStateFlow(null),
            addSong = { _, _ -> Result.success(Unit) },
            playSong = { _, _, _ -> true },
            searchInYoin = { searched += it },
            archiveEntry = {
                archivedHere++
                true
            },
            archiveOnWall = archiveOnWall,
            notices = AppNotices(),
        )
    }

    /** Room answers off the test scheduler: wait on the clock, running the page's due work each turn, until [ok]. */
    private suspend fun until(ok: () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(5_000) {
            while (true) {
                mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()
                if (ok()) break
                delay(20)
            }
        }
    }

    private suspend fun InboxImageViewModel.showing() = until { state.value.loaded && !state.value.gone }

    @Test
    fun should_searchInLibrary_and_leave_when_wordsAreHandedOver() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel()
        var left = 0
        backgroundScope.launch(mainDispatcherRule.dispatcher) { vm.state.collect {} }
        backgroundScope.launch(mainDispatcherRule.dispatcher) { vm.leave.collect { left++ } }
        vm.showing()

        vm.setQuery("  さよーならまたいつか 米津玄師 ")
        until { vm.state.value.query.isNotEmpty() }
        vm.searchElsewhere(vm.state.value.query)
        until { left > 0 }

        assertEquals(listOf("さよーならまたいつか 米津玄師"), searched)
        assertEquals(1, left)
    }

    @Test
    fun should_doNothing_when_theWordsAreBlank() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel()
        var left = 0
        backgroundScope.launch(mainDispatcherRule.dispatcher) { vm.leave.collect { left++ } }

        vm.searchElsewhere("   ")

        assertTrue(searched.isEmpty())
        assertEquals(0, left)
    }

    @Test
    fun should_clearTheClipboardPrompt_when_lensWordsAreSearched() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel()
        backgroundScope.launch(mainDispatcherRule.dispatcher) { vm.state.collect {} }
        backgroundScope.launch(mainDispatcherRule.dispatcher) { vm.leave.collect {} }
        vm.showing()

        vm.onClipboard("夜に駆ける")
        until { vm.state.value.clipboardPrompt != null }
        assertEquals("夜に駆ける", vm.state.value.clipboardPrompt)
        vm.searchElsewhere("夜に駆ける")
        until { vm.state.value.clipboardPrompt == null }

        assertEquals(listOf("夜に駆ける"), searched)
        assertNull(vm.state.value.clipboardPrompt)
    }

    @Test
    fun should_leaveArchivingToTheWall_when_itLiesUnderThePage() = runTest(UnconfinedTestDispatcher()) {
        var onWall = 0
        val vm = viewModel(archiveOnWall = { onWall++ })
        var left = 0
        backgroundScope.launch(mainDispatcherRule.dispatcher) { vm.leave.collect { left++ } }

        vm.archive()
        until { left > 0 }

        assertEquals(1, onWall)
        assertEquals("the wall does it, with its undo", 0, archivedHere)
    }

    @Test
    fun should_archiveItself_when_thereIsNoWallUnderIt() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel()
        var left = 0
        backgroundScope.launch(mainDispatcherRule.dispatcher) { vm.leave.collect { left++ } }

        vm.archive()
        until { left > 0 }

        assertEquals(1, archivedHere)
    }
}
