package com.gpo.yoin.ui.inbox

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.inbox.InboxAudioFiles
import com.gpo.yoin.data.inbox.InboxCoordinator
import com.gpo.yoin.data.inbox.InboxDraft
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxLibraryWriter
import com.gpo.yoin.data.inbox.InboxMatch
import com.gpo.yoin.data.inbox.InboxMatcher
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxOriginal
import com.gpo.yoin.data.inbox.InboxOriginalTrack
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.testutil.testProfile
import com.gpo.yoin.ui.common.AppNotices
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Inbox phase 2 on the list: rows that carry their own audio, the cover's play, the playing mark, the file sweep. */
@RunWith(RobolectricTestRunner::class)
class InboxViewModelOriginalTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var database: YoinDatabase
    private val notices = AppNotices()
    private val nowPlaying = MutableStateFlow<InboxNowPlaying?>(null)
    private val calls = ArrayList<String>()
    private val sweeps = ArrayList<Long>()

    private val player = object : InboxRowPlayer {
        override suspend fun playOriginal(entryId: String, startIndex: Int): Boolean {
            calls += "original:$entryId"
            return true
        }

        override suspend fun playOn(entryId: String, profileId: String): Boolean {
            calls += "on:$entryId:$profileId"
            return true
        }

        override fun togglePause() {
            calls += "toggle"
        }
    }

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

    private fun viewModel(scope: kotlinx.coroutines.CoroutineScope, undoMs: Long = InboxViewModel.UNDO_MS): Pair<InboxViewModel, InboxRepository> {
        val repository = InboxRepository(database)
        val coordinator = InboxCoordinator(
            scope = scope,
            repository = repository,
            accounts = object : InboxAccounts {
                override suspend fun profiles(): List<Profile> = emptyList()
                override fun activeProfileId(): String? = "nd"
                override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = null
            },
            matcher = InboxMatcher(),
            writer = InboxLibraryWriter { _, _, _ -> Result.success(Unit) },
        )
        val vm = InboxViewModel(
            coordinator = coordinator,
            profiles = flowOf(listOf(testProfile(id = "nd", provider = MediaId.PROVIDER_SUBSONIC, displayName = "My Navidrome"))),
            activeProfileId = MutableStateFlow("nd"),
            activeSource = MutableStateFlow(null),
            barcodeLookup = { null },
            notices = notices,
            player = player,
            nowPlaying = nowPlaying,
            sweepFiles = { sweeps += it },
            undoMs = { undoMs },
        )
        return vm to repository
    }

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

    private fun original(entryId: String, now: Long) = InboxOriginal(
        entryId = entryId,
        type = InboxOriginal.Type.NavidromeShare,
        pageUrl = "https://music.example.com/share/SoNg000001",
        tracks = listOf(InboxOriginalTrack("Ajala", "Ezra Collective", source = "eyJ.s1")),
        coverUrl = null,
        downloadable = false,
        format = null,
        appName = null,
        filePath = null,
        sizeBytes = null,
        expired = false,
        readAt = now,
    )

    @Test
    fun should_showTheOriginalAndPlayItFromTheCover_when_anEntryCarriesItsOwnAudio() = runTest {
        val (vm, repository) = viewModel(backgroundScope)
        backgroundScope.launch { vm.state.collect {} }
        val share = repository.keepWithOriginal(
            InboxDraft(InboxKind.Song, "Ajala", "Ezra Collective", origin = InboxOrigin.Shared, originService = "Navidrome"),
            ::original,
        )
        val searched = repository.add(InboxDraft(InboxKind.Song, "Image", "Magdalena Bay", origin = InboxOrigin.Searched))
        repository.saveMatch(searched.entryId, "nd", InboxMatch(MediaId.PROVIDER_SUBSONIC, InboxMatch.State.Found("nd-1", "Image", null)))

        val rows = eventually({ vm.state.value.rows }) { rows -> rows.size == 2 && rows.any { it.original != null } }
        val shareRow = rows.first { it.id == share.entryId }
        assertEquals(InboxOriginal.Type.NavidromeShare, shareRow.original?.type)
        assertEquals("music.example.com", shareRow.original?.from)
        assertTrue(shareRow.canPlay)

        // The cover plays: the share's own audio; the searched song, the account in use's version.
        vm.play(share.entryId)
        vm.play(searched.entryId)
        eventually({ calls.toList() }) { it.size == 2 }
        assertEquals(listOf("original:${share.entryId}", "on:${searched.entryId}:nd"), calls)

        // Playing now: its row shows the mark, and the cover pauses.
        nowPlaying.value = InboxNowPlaying(entryId = share.entryId, provider = MediaId.PROVIDER_INBOX, rawId = "${share.entryId}:0", isPlaying = true)
        eventually({ vm.state.value.rows.first { it.id == share.entryId }.playState }) { it == InboxPlayState.Playing }
        vm.play(share.entryId)
        assertEquals("toggle", calls.last())

        // The account's version playing marks the searched row.
        nowPlaying.value = InboxNowPlaying(entryId = null, provider = MediaId.PROVIDER_SUBSONIC, rawId = "nd-1", isPlaying = false)
        val paused = eventually({ vm.state.value.rows.first { it.id == searched.entryId }.playState }) { it == InboxPlayState.Paused }
        assertEquals(InboxPlayState.Paused, paused)
    }

    @Test
    fun should_sweepFilesAfterUndo_when_archiving() = runTest {
        val (vm, repository) = viewModel(backgroundScope)
        backgroundScope.launch { vm.state.collect {} }
        val entry = repository.add(InboxDraft(InboxKind.Song, "Ajala", "Ezra Collective", origin = InboxOrigin.File))
        // Once at start (copies left behind while Yoin wasn't looking).
        assertEquals(listOf(0L), sweeps)

        vm.archive(entry.entryId)
        eventually({ sweeps.toList() }) { it.size == 2 }

        assertTrue(sweeps.last() > InboxAudioFiles.GRACE_MS)
        assertTrue(repository.items.first().isEmpty())
    }

    @Test
    fun should_sweepFilesOnlyAfterTheLongerUndo_when_theListenerAskedForMoreTime() = runTest {
        val (vm, repository) = viewModel(backgroundScope, undoMs = 120_000L)
        backgroundScope.launch { vm.state.collect {} }
        val entry = repository.add(InboxDraft(InboxKind.Song, "Ajala", "Ezra Collective", origin = InboxOrigin.File))

        vm.archive(entry.entryId)
        eventually({ sweeps.toList() }) { it.size == 2 }

        assertTrue(inboxFileGraceMillis(120_000L) > 120_000L)
        assertTrue(sweeps.last() > inboxFileGraceMillis(120_000L))
    }
}
