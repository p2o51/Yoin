package com.gpo.yoin.ui.inbox

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.inbox.InboxCoordinator
import com.gpo.yoin.data.inbox.InboxItem
import com.gpo.yoin.data.inbox.InboxLibraryWriter
import com.gpo.yoin.data.inbox.InboxMatch
import com.gpo.yoin.data.inbox.InboxMatcher
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.recognition.FakeSongRecognizer
import com.gpo.yoin.data.recognition.RecognitionError
import com.gpo.yoin.data.recognition.RecognitionState
import com.gpo.yoin.data.recognition.RecognizedTrack
import com.gpo.yoin.data.recognition.SongRecognition
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.testutil.FakeMusicLibrary
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.testutil.testProfile
import com.gpo.yoin.testutil.testTrack
import com.gpo.yoin.ui.common.AppNotices
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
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

/**
 * 听歌识曲 in the Inbox's "+" sheet, on the fake recognizer: the sheet's states through a listen, the microphone
 * permission (asked first, refused, lost), and a recognized song resolved into the Inbox like a search hit.
 */
@RunWith(RobolectricTestRunner::class)
class InboxViewModelRecognitionTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var database: YoinDatabase
    private lateinit var repository: InboxRepository
    private val isrcHits = mutableMapOf<String, List<Track>>()
    private val spotify = FakeMusicSource(
        id = MediaId.PROVIDER_SPOTIFY,
        capabilities = ServiceFeatureCatalog.spotify.capabilities,
        fakeLibrary = object : FakeMusicLibrary() {
            override suspend fun tracksByIsrc(isrcs: List<String>): Map<String, List<Track>> =
                isrcs.associateWith { isrcHits[it].orEmpty() }
        },
    )
    private val profiles = listOf(testProfile(id = "sp", provider = MediaId.PROVIDER_SPOTIFY, displayName = "Spotify"))

    private val heard = RecognizedTrack(
        title = "Ajala",
        artist = "Ezra Collective",
        isrc = "GB0000000001",
        appleMusicId = "1640000001",
        artworkUrl = "https://example.invalid/shazam.jpg",
    )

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
    fun tearDown() = database.close()

    private fun viewModel(scope: CoroutineScope, recognition: SongRecognition?): InboxViewModel {
        val coordinator = InboxCoordinator(
            scope = scope,
            repository = repository,
            accounts = object : InboxAccounts {
                override suspend fun profiles(): List<Profile> = profiles
                override fun activeProfileId(): String = "sp"
                override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = block(spotify)
            },
            matcher = InboxMatcher(),
            writer = InboxLibraryWriter { _, _, _ -> Result.success(Unit) },
        )
        return InboxViewModel(
            coordinator = coordinator,
            profiles = flowOf(profiles),
            activeProfileId = MutableStateFlow("sp"),
            activeSource = MutableStateFlow(spotify),
            barcodeLookup = { null },
            notices = AppNotices(),
            recognition = recognition,
        )
    }

    private fun recognition(recognizer: FakeSongRecognizer) = SongRecognition(ready = { true }, newRecognizer = { recognizer })

    /** Moves the fake recognizer's script (it runs on the main test dispatcher) on by [ms]. */
    private fun advance(ms: Long) = mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(ms)

    /** Room and the coordinator answer off the test schedulers: poll on the clock, running due work each turn. */
    private suspend fun <T> TestScope.eventually(read: suspend () -> T, ok: (T) -> Boolean): T = withContext(Dispatchers.Default) {
        withTimeout(5_000) {
            var value = read()
            while (!ok(value)) {
                testScheduler.advanceUntilIdle()
                mainDispatcherRule.dispatcher.scheduler.runCurrent()
                delay(20)
                value = read()
            }
            value
        }
    }

    private suspend fun TestScope.openReady(vm: InboxViewModel) {
        vm.openSheet()
        eventually({ vm.sheet.value }) { it.canRecognize }
    }

    private suspend fun listed(): List<InboxItem> = repository.items.first()

    @Test
    fun should_listenThenMatch_and_addTheAccountsOwnTrack_when_theMicrophoneIsAllowed() = runTest {
        isrcHits[heard.isrc!!] = listOf(
            testTrack(
                id = MediaId.spotify("sp-ajala"),
                title = "Ajala",
                artist = "Ezra Collective",
                album = "Where I'm Meant to Be",
                coverArt = CoverRef.Url("https://example.invalid/spotify.jpg"),
                year = 2022,
            ),
        )
        val recognizer = FakeSongRecognizer(RecognitionState.Match(heard), listenMs = 2_500, matchMs = 800)
        val vm = viewModel(backgroundScope, recognition(recognizer))
        openReady(vm)

        vm.identify(micGranted = true)
        assertEquals(InboxSheetMode.Recognize, vm.sheet.value.mode)
        assertEquals(InboxRecognizeState.Listening, vm.sheet.value.recognize)
        advance(2_600)
        assertEquals(InboxRecognizeState.Matching, vm.sheet.value.recognize)
        advance(900)
        val found = eventually({ vm.sheet.value.recognize }) { it is InboxRecognizeState.Found } as InboxRecognizeState.Found

        assertFalse(found.hit.inInbox)
        assertEquals("Ajala", found.hit.title)
        assertEquals("https://example.invalid/spotify.jpg", found.hit.coverUrl)
        // Found is not added: nothing goes in until 加入收件箱.
        advance(5_000)
        assertTrue(listed().isEmpty())

        vm.addRecognized()
        assertTrue(vm.sheet.value.recognize is InboxRecognizeState.Adding)
        // The entry is written first and matched in the account by its own job after (InboxCoordinator.add →
        // matchMissing): wait for the match, not just the row, or the match may not be there yet.
        val item = eventually({ listed() }) { it.singleOrNull()?.matches?.get("sp")?.state is InboxMatch.State.Found }.single()
        val landing = eventually({ vm.landing.value }) { it != null }!!
        assertEquals(item.entry.id, landing.entryId)
        assertFalse(landing.landed)
        vm.onLandingFlown()
        assertTrue(vm.landing.value!!.landed)
        assertFalse(vm.sheet.value.open)
        vm.onLandingShown()
        assertNull(vm.landing.value)
        assertEquals(InboxOrigin.Recognized, item.entry.origin)
        assertEquals("Where I'm Meant to Be", item.entry.album)
        assertEquals("The account's ISRC is missing, so the recognizer's fills in", heard.isrc, item.entry.isrc)
        assertEquals("https://example.invalid/spotify.jpg", item.entry.artworkUrl)
        val match = item.matches.getValue("sp").state as InboxMatch.State.Found
        assertEquals("sp-ajala", match.mediaId)
        assertEquals(1, recognizer.starts)
    }

    @Test
    fun should_openStraightIntoListening_when_theInboxWidgetsIdentifyIsTapped() = runTest {
        val recognizer = FakeSongRecognizer(RecognitionState.NoMatch, listenMs = 2_500, matchMs = 800)
        val vm = viewModel(backgroundScope, recognition(recognizer))

        vm.openToIdentify(micGranted = true)
        // Listening began (the fake's script may already be past it: it runs on the test clock).
        eventually({ recognizer.starts }) { it == 1 }
        assertTrue(vm.sheet.value.open)
        assertEquals(InboxSheetMode.Recognize, vm.sheet.value.mode)
    }

    @Test
    fun should_askForTheMicrophoneFirst_when_theWidgetsIdentifyIsTappedWithoutIt() = runTest {
        val vm = viewModel(backgroundScope, recognition(FakeSongRecognizer(RecognitionState.NoMatch, 100, 100)))

        vm.openToIdentify(micGranted = false)
        val sheet = eventually({ vm.sheet.value }) { it.mode == InboxSheetMode.Recognize }
        assertEquals(InboxRecognizeState.Rationale, sheet.recognize)
    }

    @Test
    fun should_stayOnTheWaysIn_when_theWidgetsIdentifyIsTappedInABuildWithoutRecognition() = runTest {
        val vm = viewModel(backgroundScope, recognition = null)

        vm.openToIdentify(micGranted = true)
        assertTrue(vm.sheet.value.open)
        assertEquals(InboxSheetMode.Pick, vm.sheet.value.mode)
    }

    @Test
    fun should_addWhatWasHeard_when_theAccountInUseDoesntHaveIt() = runTest {
        val vm = viewModel(backgroundScope, recognition(FakeSongRecognizer(RecognitionState.Match(heard), 100, 100)))
        openReady(vm)

        vm.identify(micGranted = true)
        advance(300)
        val found = eventually({ vm.sheet.value.recognize }) { it is InboxRecognizeState.Found } as InboxRecognizeState.Found

        assertEquals("https://example.invalid/shazam.jpg", found.hit.coverUrl)
        vm.addRecognized()
        val entry = eventually({ listed() }) { it.size == 1 }.single().entry
        assertEquals("Ajala", entry.title)
        assertEquals("Ezra Collective", entry.artist)
        assertEquals(heard.isrc, entry.isrc)
        assertEquals(InboxOrigin.Recognized, entry.origin)
        assertEquals(MediaId.PROVIDER_APPLE_MUSIC, entry.originProvider)
        assertEquals(heard.appleMusicId, entry.originId)
        // The account in use is searched in the background like any new entry: not found there.
        val matches = eventually({ repository.matches(entry.id) }) { "sp" in it }
        assertEquals(InboxMatch.State.NotFound, matches.getValue("sp").state)
    }

    @Test
    fun should_askFirst_and_neverListen_when_theMicrophoneIsRefused() = runTest {
        val recognizer = FakeSongRecognizer()
        val vm = viewModel(backgroundScope, recognition(recognizer))
        openReady(vm)

        vm.identify(micGranted = false)
        assertEquals(InboxRecognizeState.Rationale, vm.sheet.value.recognize)

        vm.onMicPermission(granted = false, canAskAgain = true)
        assertEquals(InboxRecognizeState.Denied(permanent = false), vm.sheet.value.recognize)

        vm.onMicPermission(granted = false, canAskAgain = false)
        assertEquals(InboxRecognizeState.Denied(permanent = true), vm.sheet.value.recognize)
        advance(10_000)
        assertEquals(0, recognizer.starts)
        assertTrue(listed().isEmpty())

        // Allowed after all (the system dialog, or back from Settings): listens.
        vm.onMicPermission(granted = true, canAskAgain = true)
        assertEquals(InboxRecognizeState.Listening, vm.sheet.value.recognize)
        assertEquals(1, recognizer.starts)
    }

    @Test
    fun should_goBackToTheWaysIn_when_theRationaleIsDeclined() = runTest {
        val recognizer = FakeSongRecognizer()
        val vm = viewModel(backgroundScope, recognition(recognizer))
        openReady(vm)

        vm.identify(micGranted = false)
        vm.cancelRecognition()

        assertEquals(InboxSheetMode.Pick, vm.sheet.value.mode)
        assertEquals(InboxRecognizeState.Idle, vm.sheet.value.recognize)
        assertEquals(0, recognizer.starts)
    }

    @Test
    fun should_sayTheMicrophoneIsMissing_when_theRecognizerHasNoPermission() = runTest {
        val vm = viewModel(
            backgroundScope,
            recognition(FakeSongRecognizer(RecognitionState.Error(RecognitionError.PermissionMissing))),
        )
        openReady(vm)

        vm.identify(micGranted = true)

        assertEquals(InboxRecognizeState.Denied(permanent = false), vm.sheet.value.recognize)
        assertTrue(listed().isEmpty())
    }

    @Test
    fun should_offerARetry_when_nothingMatched() = runTest {
        val recognizer = FakeSongRecognizer(RecognitionState.NoMatch, listenMs = 1_000, matchMs = 500)
        val vm = viewModel(backgroundScope, recognition(recognizer))
        openReady(vm)

        vm.identify(micGranted = true)
        advance(1_600)
        assertEquals(InboxRecognizeState.NoMatch, vm.sheet.value.recognize)
        assertTrue(listed().isEmpty())

        vm.identify(micGranted = true)
        assertEquals(InboxRecognizeState.Listening, vm.sheet.value.recognize)
        assertEquals(2, recognizer.starts)
    }

    @Test
    fun should_showTheFailure_when_theServiceCantBeReached() = runTest {
        val vm = viewModel(backgroundScope, recognition(FakeSongRecognizer(RecognitionState.Error(RecognitionError.Network), 100, 100)))
        openReady(vm)

        vm.identify(micGranted = true)
        advance(300)

        assertEquals(InboxRecognizeState.Failed(RecognitionError.Network), vm.sheet.value.recognize)
    }

    @Test
    fun should_closeTheMicrophone_and_addNothing_when_cancelledWhileListening() = runTest {
        val vm = viewModel(backgroundScope, recognition(FakeSongRecognizer(RecognitionState.Match(heard), 2_000, 500)))
        openReady(vm)

        vm.identify(micGranted = true)
        advance(1_000)
        vm.cancelRecognition()
        advance(5_000)

        assertEquals(InboxSheetMode.Pick, vm.sheet.value.mode)
        assertEquals(InboxRecognizeState.Idle, vm.sheet.value.recognize)
        assertTrue(listed().isEmpty())
    }

    @Test
    fun should_stopListening_when_theSheetCloses() = runTest {
        val vm = viewModel(backgroundScope, recognition(FakeSongRecognizer(RecognitionState.Match(heard), 2_000, 500)))
        openReady(vm)

        vm.identify(micGranted = true)
        advance(1_000)
        vm.closeSheet()
        advance(5_000)

        assertFalse(vm.sheet.value.open)
        assertEquals(InboxRecognizeState.Idle, vm.sheet.value.recognize)
        assertTrue(listed().isEmpty())
    }

    @Test
    fun should_neverOffer_when_theBuildHasNoRecognizer() = runTest {
        val vm = viewModel(backgroundScope, recognition = null)
        vm.openSheet()
        vm.identify(micGranted = true)

        assertFalse(vm.sheet.value.canRecognize)
        assertEquals(InboxSheetMode.Pick, vm.sheet.value.mode)
    }

    @Test
    fun should_neverOffer_when_theDeveloperTokenCantBeFetched() = runTest {
        val recognizer = FakeSongRecognizer()
        var asked = 0
        val vm = viewModel(
            backgroundScope,
            SongRecognition(
                ready = {
                    asked++
                    throw IOException("token service down")
                },
                newRecognizer = { recognizer },
            ),
        )
        vm.openSheet()
        eventually({ asked }) { it == 1 }
        vm.identify(micGranted = true)

        assertFalse(vm.sheet.value.canRecognize)
        assertEquals(InboxSheetMode.Pick, vm.sheet.value.mode)
        assertEquals(0, recognizer.starts)
    }

    @Test
    fun should_listenAgain_and_addNothing_when_retryingAFoundSong() = runTest {
        val recognizer = FakeSongRecognizer(RecognitionState.Match(heard), 100, 100)
        val vm = viewModel(backgroundScope, recognition(recognizer))
        openReady(vm)

        vm.identify(micGranted = true)
        advance(300)
        eventually({ vm.sheet.value.recognize }) { it is InboxRecognizeState.Found }
        vm.identify(micGranted = true) // 重试

        assertEquals(InboxRecognizeState.Listening, vm.sheet.value.recognize)
        assertEquals(2, recognizer.starts)
        assertTrue(listed().isEmpty())
    }

    @Test
    fun should_stopTheSession_when_dismissedWhileFound() = runTest {
        val recognizer = FakeSongRecognizer(RecognitionState.Match(heard), 100, 100)
        val vm = viewModel(backgroundScope, recognition(recognizer))
        openReady(vm)

        vm.identify(micGranted = true)
        advance(300)
        eventually({ vm.sheet.value.recognize }) { it is InboxRecognizeState.Found }
        vm.closeSheet() // back, or a tap above the sheet
        vm.addRecognized() // a late tap on a sheet already gone does nothing

        assertFalse(vm.sheet.value.open)
        assertEquals(InboxRecognizeState.Idle, vm.sheet.value.recognize)
        advance(5_000)
        assertTrue(listed().isEmpty())
        assertNull(vm.landing.value)
    }

    @Test
    fun should_hintToComeCloser_afterSilence_and_clearIt_when_theLevelRises() = runTest {
        val recognizer = FakeSongRecognizer(RecognitionState.NoMatch, listenMs = 60_000, matchMs = 100)
        val vm = viewModel(backgroundScope, recognition(recognizer))
        openReady(vm)
        vm.identify(micGranted = true)

        recognizer.level.value = .01f
        advance(InboxViewModel.QUIET_HINT_MS - 500)
        assertFalse(vm.sheet.value.quietHint)
        advance(600)
        assertTrue(vm.sheet.value.quietHint)
        assertEquals(.01f, vm.recognizeLevel.value)

        recognizer.level.value = .3f
        advance(16)
        assertFalse(vm.sheet.value.quietHint)

        // Quiet again: the timer starts over.
        recognizer.level.value = .02f
        advance(InboxViewModel.QUIET_HINT_MS - 500)
        assertFalse(vm.sheet.value.quietHint)
        advance(600)
        assertTrue(vm.sheet.value.quietHint)
    }

    @Test
    fun should_neverHint_when_theRecognizerCantTellItsLevel() = runTest {
        val vm = viewModel(backgroundScope, recognition(FakeSongRecognizer(RecognitionState.NoMatch, listenMs = 60_000, matchMs = 100)))
        openReady(vm)
        vm.identify(micGranted = true)

        advance(20_000)

        assertFalse(vm.sheet.value.quietHint)
        assertNull(vm.recognizeLevel.value)
    }

    @Test
    fun should_markListeningFoundAndLanding_withHaptics() = runTest {
        val vm = viewModel(backgroundScope, recognition(FakeSongRecognizer(RecognitionState.Match(heard), 100, 100)))
        val events = mutableListOf<InboxRecognizeEvent>()
        backgroundScope.launch(mainDispatcherRule.dispatcher) { vm.recognizeEvents.collect { events += it } }
        openReady(vm)

        vm.identify(micGranted = true)
        assertEquals(listOf(InboxRecognizeEvent.ListeningStarted), events)
        advance(300)
        eventually({ vm.sheet.value.recognize }) { it is InboxRecognizeState.Found }
        assertEquals(listOf(InboxRecognizeEvent.ListeningStarted, InboxRecognizeEvent.Found), events)

        vm.addRecognized()
        eventually({ vm.landing.value }) { it != null }
        assertEquals(2, events.size) // nothing until it lands
        vm.onLandingFlown()
        assertEquals(InboxRecognizeEvent.Landed, events.last())
        vm.onLandingFlown() // once only
        assertEquals(3, events.size)
    }

    @Test
    fun should_markNoMatch_withItsOwnHaptic() = runTest {
        val vm = viewModel(backgroundScope, recognition(FakeSongRecognizer(RecognitionState.NoMatch, 100, 100)))
        val events = mutableListOf<InboxRecognizeEvent>()
        backgroundScope.launch(mainDispatcherRule.dispatcher) { vm.recognizeEvents.collect { events += it } }
        openReady(vm)

        vm.identify(micGranted = true)
        advance(300)

        assertEquals(listOf(InboxRecognizeEvent.ListeningStarted, InboxRecognizeEvent.NoMatch), events)
    }

    @Test
    fun should_showTheRecognizersArtwork_when_theAccountsTrackHasNoCover() = runTest {
        isrcHits[heard.isrc!!] = listOf(testTrack(id = MediaId.spotify("sp-ajala"), title = "Ajala", artist = "Ezra Collective", coverArt = null))
        val vm = viewModel(backgroundScope, recognition(FakeSongRecognizer(RecognitionState.Match(heard), 100, 100)))
        openReady(vm)

        vm.identify(micGranted = true)
        advance(300)
        val found = eventually({ vm.sheet.value.recognize }) { it is InboxRecognizeState.Found } as InboxRecognizeState.Found

        assertEquals(heard.artworkUrl, found.hit.coverUrl)
        vm.addRecognized()
        val entry = eventually({ listed() }) { it.size == 1 }.single().entry
        assertEquals(heard.artworkUrl, entry.artworkUrl)
    }
}
