package com.gpo.yoin.ui.memories

import android.content.Context
import android.graphics.Bitmap
import android.os.Looper
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.Uri
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.memory.MemoryCache
import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.album.AlbumScrapbookSource
import com.gpo.yoin.data.memory.AlbumMemoryCandidate
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.ui.detail.AlbumDetailScreen
import com.gpo.yoin.ui.detail.AlbumDetailViewModel
import com.gpo.yoin.ui.experience.ExperienceSessionStore
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.experience.rememberRevealState
import com.gpo.yoin.ui.home.AccountSwitcherViewModel
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.theme.clearCoverColorSchemes
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.LockSupport
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/**
 * YOI-157: "Go to album" on another account's memory, frame by frame, from the tap through the album page's
 * entrance. The path is the app's own — [rememberMemoryAlbumOpen], the switch gate, [AccountSwitcherViewModel],
 * the deck and the album page with their ViewModels — over a fake account switch the test holds open and a fake
 * image loader (with a memory cache, a decode that takes a while). The album page is composed over the deck
 * here; in the app it is a window of its own.
 *
 * With `YOIN_RENDER_OUT` set the frames are written there too.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w393dp-h852dp-notnight-mdpi")
class MemoryAlbumOpenFramesTest {

    @get:Rule
    val rule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var originalLoader: ImageLoader? = null
    private var loader: ImageLoader? = null

    private val activeProfile = MutableStateFlow<String?>(Mine)
    private val switching = MutableStateFlow<ProfileManager.SwitchState>(ProfileManager.SwitchState.Idle)

    /** The switch ProfileManager runs: held open until the test lets it end. */
    private val switchEnds = CompletableDeferred<() -> Unit>()
    private val profiles = mockk<ProfileManager>().also { manager ->
        every { manager.activeProfileId } returns activeProfile
        every { manager.switchingState } returns switching
        every { manager.acknowledgeSwitchError() } answers { switching.value = ProfileManager.SwitchState.Idle }
        coEvery { manager.switchTo(any()) } coAnswers {
            switching.value = ProfileManager.SwitchState.Switching(firstArg(), ProfileManager.SwitchState.Stage.Connecting)
            switchEnds.await().invoke()
        }
    }
    private val repository = mockk<YoinRepository>(relaxed = true)
    private val sessionStore = ExperienceSessionStore()

    /** How the notice stands: seen already, unless a test says otherwise. */
    private var noticeSeen = true
    private lateinit var gate: MemorySwitchGate
    private lateinit var memories: MemoriesViewModel
    private lateinit var openAlbum: (MemoryEntry) -> Unit
    private var openedAlbum by mutableStateOf<String?>(null)
    private lateinit var window: View
    private var themePrimary = 0
    private var themeSecondary = 0

    @Before
    fun setUp() {
        clearCoverColorSchemes()
        originalLoader = SingletonImageLoader.get(context)
        loader = ImageLoader.Builder(context)
            .memoryCache { MemoryCache.Builder().maxSizeBytes(64L * 1024 * 1024).build() }
            .diskCache(null)
            .components {
                add(
                    Fetcher.Factory<Uri> { _, _, _ ->
                        Fetcher {
                            delay(DecodeMs)
                            ImageFetchResult(cover().asImage(), isSampled = true, dataSource = DataSource.DISK)
                        }
                    },
                )
            }
            .build()
            .also(SingletonImageLoader::setUnsafe)

        coEvery { repository.awaitActiveSource(any()) } returns mockk<MusicSource>()
        every { repository.activeProviderId } returns flowOf(MediaId.PROVIDER_SPOTIFY)
        every { repository.currentProfileId() } answers { activeProfile.value.orEmpty() }
        every { repository.observeMemorySignalStamp() } returns MutableStateFlow(0L)
        coEvery { repository.isNeoDBConfigured() } returns false
        coEvery { repository.getAlbumMemoryCandidates(any(), any()) } answers {
            candidates.filter { it.profileId == activeProfile.value }
        }
        coEvery { repository.getOtherProfileAlbumMemoryCandidates(any(), any(), any(), any()) } answers {
            candidates.filter { it.profileId == firstArg<String>() }
        }
        coEvery { repository.withoutTransferCopies(any()) } answers { firstArg() }
        coEvery { repository.getAlbum(any()) } answers { album(firstArg()) }
        coEvery { repository.getCachedAlbumFor(any(), any()) } answers { album(secondArg()) }
        coEvery { repository.getRatings(any(), any()) } returns emptyMap()
        coEvery { repository.getAlbumRatingRow(any(), any()) } returns null
        coEvery { repository.getAlbumNotesOnce(any(), any()) } returns emptyList()
        coEvery { repository.getSongNotesOnce(any(), any()) } returns emptyList()
        coEvery { repository.getCachedAlbumMemoryTitle(any(), any()) } returns null
        coEvery { repository.getOrGenerateAlbumMemoryTitle(any(), any(), any()) } returns null
        every { repository.resolveCoverUrl(any(), any()) } answers { (firstArg<CoverRef?>() as? CoverRef.Url)?.url }
        every { repository.favoriteOverrides } returns MutableStateFlow(emptyMap())
        every { repository.trackLibraryStates } returns flowOf(emptyMap())
        every { repository.observeAlbumRating(any()) } returns flowOf(null)
        every { repository.observeTracksWithNotes(any()) } returns flowOf(emptySet())
    }

    @After
    fun tearDown() {
        originalLoader?.let(SingletonImageLoader::setUnsafe)
        loader?.shutdown()
    }

    @Test
    fun should_showTheAlbumsOwnCoverAndColours_fromThePagesFirstFrame_when_theSwitchLands() {
        openDeckOnTheOthersMemory()
        val deckRevision = sessionStore.state.value.memories.deckId

        rule.runOnUiThread { openAlbum(shownMemory()) }
        // The switch takes a while (a source built, a server pinged): the deck stays as it is.
        val waiting = frames("switching", SwitchFrames)
        assertNull("nothing opens before the switch lands", openedAlbum)

        land()
        val opening = frames("opening", OpenFrames)

        val problems = mutableListOf<String>()
        waiting.forEach { frame -> if (!frame.deckUp) problems += "${frame.name}: the deck left before the switch landed" }
        opening.forEach { frame -> if (!frame.deckUp) problems += "${frame.name}: the deck gave way to its spinner" }
        val page = opening.filter { it.pageUp }
        assertTrue("the page never came up", page.isNotEmpty())
        page.forEach { frame ->
            if (frame.themeInk > StrayInk) problems += "${frame.name}: ${frame.themeInk}px of the theme's colours on the album's page"
            if (!frame.coverOpaque) problems += "${frame.name}: the cover shows what is behind it (${frame.coverInk})"
        }
        assertEquals("", problems.joinToString("\n"))

        // Back finds the same card, in the same deck, now this account's own.
        assertEquals("spotify:theirs", openedAlbum)
        assertEquals(deckRevision, sessionStore.state.value.memories.deckId)
        val card = shownMemory()
        assertEquals("theirs", card.entityId)
        assertNull("the memory is the account in use's own now", card.otherProfile)
        val content = memories.uiState.value as MemoriesUiState.Content
        assertEquals(
            "every other card says it is the account just left's",
            content.memories.filter { it.entityId != "theirs" }.map { Mine },
            content.memories.filter { it.entityId != "theirs" }.map { it.otherProfile?.id },
        )
    }

    @Test
    fun should_stayOnTheCard_when_theSwitchFails() {
        openDeckOnTheOthersMemory()
        val before = memories.uiState.value

        rule.runOnUiThread { openAlbum(shownMemory()) }
        frames("switching", 3)
        switchEnds.complete { switching.value = ProfileManager.SwitchState.Error(Theirs, "Server did not respond") }
        val after = frames("failed", 20)

        assertNull(openedAlbum)
        assertEquals(before, memories.uiState.value)
        assertTrue(after.all { it.deckUp && !it.pageUp })
        assertEquals("theirs", shownMemory().entityId)
        assertNotNull(shownMemory().otherProfile)
    }

    @Test
    fun should_askFirst_when_theNoticeHasNotBeenSeen() {
        noticeSeen = false
        openDeckOnTheOthersMemory()

        rule.runOnUiThread { openAlbum(shownMemory()) }
        frames("asking", 3)
        assertNotNull("the one-off notice waits", gate.pending)
        assertEquals(ProfileManager.SwitchState.Idle, switching.value)

        rule.runOnUiThread { gate.confirm() }
        assertTrue(noticeSeen)
        frames("switching", 3)
        land()
        frames("agreed", 20)
        assertEquals("spotify:theirs", openedAlbum)
    }

    /** The deck, at rest on the other account's memory with its cover and colours read. */
    private fun openDeckOnTheOthersMemory() {
        rule.mainClock.autoAdvance = false
        gate = MemorySwitchGate(seen = { noticeSeen }, markSeen = { noticeSeen = true })
        memories = MemoriesViewModel(
            deckCoordinator = MemoriesDeckCoordinator(
                repository = repository,
                sessionStore = sessionStore,
                randomSeed = 42L,
            ).also { coordinator ->
                coordinator.otherProfiles = OtherMemoryProfiles {
                    listOf(Mine, Theirs).filter { it != activeProfile.value }.map { id ->
                        MemoryProfileSource(MemoryOtherProfile(id, id), MediaId.PROVIDER_SPOTIFY) { ref, _ ->
                            (ref as? CoverRef.Url)?.url
                        }
                    }
                }
            },
            sessionStore = sessionStore,
            repository = repository,
            activeProfileId = activeProfile,
        )
        val switcher = AccountSwitcherViewModel(profiles, flowOf(emptyList()), flowOf(false))
        sessionStore.requestMemoriesFocus(candidates.single { it.profileId == Theirs }.sessionId)

        rule.setContent {
            YoinTheme {
                val scheme = MaterialTheme.colorScheme
                window = LocalView.current
                SideEffect {
                    themePrimary = scheme.primary.toArgb()
                    themeSecondary = scheme.secondary.toArgb()
                }
                ProvidePreviewWindow(widthDp = 393, heightDp = 852) {
                    openAlbum = rememberMemoryAlbumOpen(repository, switcher, gate) { memory ->
                        openedAlbum = "${memory.entityProvider}:${memory.entityId}"
                    }
                    Box(Modifier.fillMaxSize()) {
                        MemoriesScreen(
                            viewModel = memories,
                            revealState = rememberRevealState(initialFraction = 0f),
                            onDismissed = {},
                            onPlayMemoryTrack = { _, _ -> },
                            onOpenAlbum = openAlbum,
                        )
                        openedAlbum?.let { id ->
                            val page = remember(id) {
                                AlbumDetailViewModel(
                                    albumId = id,
                                    repository = repository,
                                    scrapbookSource = AlbumScrapbookSource { flowOf(AlbumScrapbookData.Empty) },
                                )
                            }
                            val state by page.uiState.collectAsState()
                            AlbumDetailScreen(
                                uiState = state,
                                onBackClick = {},
                                onSongClick = {},
                                onToggleStar = {},
                                onRetry = {},
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
        repeat(90) { frame() }
        assertEquals("theirs", shownMemory().entityId)
        assertEquals(Theirs, shownMemory().otherProfile?.id)
    }

    private fun shownMemory(): MemoryEntry {
        val content = memories.uiState.value as MemoriesUiState.Content
        return content.memories[sessionStore.state.value.memories.currentPage]
    }

    private fun land() = switchEnds.complete {
        activeProfile.value = Theirs
        switching.value = ProfileManager.SwitchState.Idle
    }

    private class Frame(
        val name: String,
        val deckUp: Boolean,
        val pageUp: Boolean,
        /** Pixels of the cover's band in the app theme's primary or secondary. */
        val themeInk: Int,
        val coverOpaque: Boolean,
        val coverInk: String,
    )

    /** One 60 Hz frame. Covers are decoded on real threads, so a frame also takes its real time. */
    private fun frame() {
        shadowOf(Looper.getMainLooper()).idleFor(FrameMs, TimeUnit.MILLISECONDS)
        rule.mainClock.advanceTimeByFrame()
        reportFrameCommitted()
        LockSupport.parkNanos(FrameMs * 1_000_000)
        shadowOf(Looper.getMainLooper()).idle()
    }

    /**
     * The album page waits for its first frame to be on the display before it slides (DetailEnterIntro);
     * nothing is displayed under Robolectric, so nothing would ever say so.
     */
    private fun reportFrameCommitted() {
        val committed: List<Runnable>? =
            ReflectionHelpers.callInstanceMethod(window.viewTreeObserver, "captureFrameCommitCallbacks")
        committed?.forEach(Runnable::run)
    }

    private val out: File? = Goldens.renderOut("MemoryAlbumOpen")

    private fun frames(label: String, count: Int): List<Frame> = (0 until count).map { index ->
        frame()
        val shot = rule.onRoot().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
        val name = "%s-%02d".format(label, index)
        out?.let { dir ->
            dir.mkdirs()
            File(dir, "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val pageUp = openedAlbum != null && pageComposed()
        // Inside the hero cover all through its slide in, clear of its corners, rise and scale.
        val spots = listOf(0.5f, 0.65f, 0.8f).flatMap { x -> listOf(0.22f, 0.27f, 0.32f).map { y -> x to y } }
        val inks = spots.map { (x, y) -> shot.getPixel((shot.width * x).toInt(), (shot.height * y).toInt()) }
        Frame(
            name = name,
            deckUp = memories.uiState.value is MemoriesUiState.Content,
            pageUp = pageUp,
            themeInk = if (pageUp) countInk(shot, themePrimary, themeSecondary) else 0,
            coverOpaque = inks.all { near(it, CoverInk) },
            coverInk = inks.joinToString { "%08x".format(it) },
        )
    }

    /** The page's hero cover is named after the album; the deck's has no name of its own. */
    private fun pageComposed(): Boolean =
        rule.onAllNodesWithContentDescription("Album theirs").fetchSemanticsNodes().isNotEmpty()

    private fun countInk(shot: Bitmap, vararg inks: Int): Int {
        var found = 0
        for (y in shot.height / 8 until shot.height * 6 / 10) {
            for (x in 0 until shot.width) {
                val pixel = shot.getPixel(x, y)
                if (inks.any { near(pixel, it) }) found++
            }
        }
        return found
    }

    private fun near(a: Int, b: Int, slack: Int = 6): Boolean =
        intArrayOf(16, 8, 0).all { shift -> abs((a shr shift and 0xFF) - (b shr shift and 0xFF)) <= slack }

    private fun cover(): Bitmap = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888).apply { eraseColor(CoverInk) }

    private val candidates = listOf(candidate(Mine, "mine-1"), candidate(Mine, "mine-2"), candidate(Theirs, "theirs"))

    private fun candidate(profileId: String, albumId: String) = AlbumMemoryCandidate(
        profileId = profileId,
        provider = MediaId.PROVIDER_SPOTIFY,
        albumId = albumId,
        albumName = "Album $albumId",
        artistName = "Artist",
        totalTracks = 10,
        ratedTrackCount = 7,
        ratingCoverage = 0.7f,
        averageSongRating = 7f,
        albumRating = 8.1f,
        hasAlbumReview = false,
        noteCount = 0,
        askAiCount = 0,
        firstPlayedAt = 1_000L,
        lastPlayedAt = 2_000L,
        playCount = 1,
        neoDbSynced = false,
        isMemoryEligible = true,
        year = 2017,
        durationSeconds = null,
        coverArtUrl = coverUrl(albumId),
    )

    private fun coverUrl(albumId: String) = "https://covers.example/yoi157/$albumId.jpg"

    private fun album(id: MediaId) = Album(
        id = id,
        name = "Album ${id.rawId}",
        artist = "Artist",
        artistId = null,
        coverArt = CoverRef.Url(coverUrl(id.rawId)),
        songCount = 10,
        durationSec = 2_000,
        year = 2017,
        genre = null,
        tracks = (1..10).map { n ->
            Track(
                id = MediaId(id.provider, "${id.rawId}-t$n"),
                title = "Song $n",
                artist = "Artist",
                artistId = null,
                album = "Album ${id.rawId}",
                albumId = id,
                coverArt = null,
                durationSec = 200,
                trackNumber = n,
                year = 2017,
                genre = null,
                userRating = null,
            )
        },
    )

    private companion object {
        const val Mine = "mine"
        const val Theirs = "theirs-account"
        const val FrameMs = 16L

        /** A cover's read off the disk, on a busy device. */
        const val DecodeMs = 30L
        const val SwitchFrames = 16

        /** The blurred edges of type can pass through a theme colour: a handful of pixels, no shape. */
        const val StrayInk = 50
        const val OpenFrames = 40

        /** The cover: one flat red, nothing like the theme's colours. */
        const val CoverInk = 0xFFC03A2B.toInt()
    }
}
