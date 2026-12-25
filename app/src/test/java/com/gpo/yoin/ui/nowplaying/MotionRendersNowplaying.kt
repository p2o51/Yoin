package com.gpo.yoin.ui.nowplaying

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.YoinDevice
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.player.QueueEdit
import com.gpo.yoin.ui.component.DevicesSheet
import com.gpo.yoin.ui.component.QueueContent
import com.gpo.yoin.ui.component.QueueEditActions
import com.gpo.yoin.ui.component.QueueSheet
import com.gpo.yoin.ui.component.SheetPresence
import com.gpo.yoin.ui.component.StarGlyphIcon
import com.gpo.yoin.ui.component.rememberTogglePop
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * Review renders of the player's motion, every second frame of each move until it rests (not a check: skipped
 * unless YOIN_RENDER_OUT names a folder). Files are `<YOIN_RENDER_OUT>/<spot>/<spot>-<NN>.png`; 00 is the rest
 * before the move.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*MotionRendersNowplaying'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w400dp-h640dp-notnight-mdpi")
class MotionRendersNowplaying {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("MotionNowplaying")

    private val titles = listOf("Lantern", "Bell", "Cove", "Dune", "Ember", "Fjord")
    private var queue by mutableStateOf(titles.mapIndexed(::song))
    private var current by mutableStateOf(0)
    private var ask by mutableStateOf<AskBarState>(AskBarState.Idle)

    private fun song(index: Int, title: String, userQueued: Boolean = false) = QueueItem(
        songId = "s$index",
        title = title,
        artist = "Ezra Collective",
        coverArtUrl = null,
        entryId = "e$index",
        userQueued = userQueued,
    )

    private fun show(content: @Composable BoxScope.() -> Unit) {
        assumeTrue("YOIN_RENDER_OUT not set", out != null)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                Box(Modifier.fillMaxSize().testTag(PageTag).background(MaterialTheme.colorScheme.surface), content = content)
            }
        }
        // In steps: a sheet's window comes, and its rise starts, only once the clock has been let go of.
        repeat(30) { run(50) }
    }

    private fun run(ms: Long) {
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    /** The page, and a sheet over it: a window of its own, which captureToImage does not reach. */
    private fun shot(): Bitmap {
        val page = rule.onNode(isRoot() and hasAnyDescendant(hasTestTag(PageTag))).captureToImage().asAndroidBitmap()
            .copy(Bitmap.Config.ARGB_8888, true)
        ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView?.draw(Canvas(page))
        return page
    }

    /** The rest, then [act], then every second frame until six in a row are the same. */
    private fun film(spot: String, max: Int = 40, act: () -> Unit) {
        val dir = File(out!!, spot).apply { mkdirs() }
        fun save(index: Int, bitmap: Bitmap) = Goldens.saveRender(bitmap, File(dir, "%s-%02d.png".format(spot, index)), null)
        var last = shot()
        save(0, last)
        act()
        var same = 0
        for (index in 1..max) {
            run(32)
            val now = shot()
            save(index, now)
            same = if (now.sameAs(last)) same + 1 else 0
            last = now
            if (same == 6) return
        }
    }

    @Composable
    private fun BoxScope.Queue() {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
        ) {
            QueueContent(
                queue = queue,
                currentIndex = current,
                upcoming = emptyList(),
                activityContext = ActivityContext.None,
                isPlaying = false,
                edit = QueueEdit.Full,
                shuffling = false,
                onItemClick = {},
                editor = queueEditor(),
            )
        }
    }

    private fun queueEditor() = QueueEditActions(
        onMove = { from, to -> queue = queue.toMutableList().apply { add(to, removeAt(from)) } },
        onRemove = { index, _ -> queue = queue.filterIndexed { i, _ -> i != index } },
        onClearQueued = { queue = queue.filterNot { it.userQueued } },
    )

    @Test
    fun queueNextSong() {
        show { Queue() }
        film("queue-next-song") { current = 1 }
    }

    @Test
    fun queueCleared() {
        queue = titles.mapIndexed { i, title -> song(i, title, userQueued = i in 1..2) }
        show { Queue() }
        film("queue-clear") { rule.onNodeWithText("Clear").performClick() }
    }

    @Test
    fun queueDrop() {
        show { Queue() }
        rule.onNodeWithText("Bell").performTouchInput {
            down(Offset(width - 32.dp.toPx(), centerY))
            moveBy(Offset(0f, viewConfiguration.touchSlop + 1f))
        }
        repeat(10) {
            rule.onNodeWithText("Bell").performTouchInput { moveBy(Offset(0f, 15.dp.toPx())) }
            run(32)
        }
        run(500)
        film("queue-drop") { rule.onNodeWithText("Bell").performTouchInput { up() } }
    }

    @Test
    fun queueSwipe() {
        show { Queue() }
        rule.onNodeWithText("Cove").performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(-0.06f * 400.dp.toPx(), 0f), delayMillis = 40) }
            repeat(5) { move(delayMillis = 40) }
        }
        run(400)
        film("queue-swipe") { rule.onNodeWithText("Cove").performTouchInput { up() } }
    }

    /** Here on the page: a row fading out of a list is missing where a sheet's window is drawn in software. */
    @Test
    fun queueLastRowGone() {
        show { Queue() }
        film("queue-last-gone") { queue = queue.dropLast(1) }
    }

    @Test
    fun queueSheetTap() {
        var open by mutableStateOf(true)
        show {
            SheetPresence(queue.takeIf { open }) { shown ->
                QueueSheet(
                    queue = shown,
                    currentIndex = 0,
                    upcoming = emptyList(),
                    activityContext = ActivityContext.None,
                    isPlaying = false,
                    edit = QueueEdit.Full,
                    shuffling = false,
                    onItemClick = {
                        current = it.index
                        open = false
                    },
                    editor = queueEditor(),
                    onDismiss = { open = false },
                )
            }
        }
        film("queue-sheet-tap") { rule.onNodeWithText("Dune").performClick() }
    }

    @Test
    fun devicesFound() {
        val local = YoinDevice.LocalPlayback(isActive = true)
        fun speaker(name: String) = YoinDevice.Dlna(id = name, name = name, isActive = false)
        var devices by mutableStateOf<List<YoinDevice>>(listOf(local))
        var loading by mutableStateOf(false)
        var busy by mutableStateOf<String?>(null)
        show {
            DevicesSheet(
                providerId = MediaId.PROVIDER_SUBSONIC,
                devices = devices,
                loading = loading,
                busyDeviceId = busy,
                onRefresh = {},
                onSelect = {},
                onDismiss = {},
            )
        }
        film("devices-refresh", max = 20) { loading = true }
        film("devices-found", max = 24) {
            devices = listOf(local, speaker("Kitchen"), speaker("Study"))
            loading = false
        }
        film("devices-pick", max = 16) { busy = "Kitchen" }
        film("devices-moved", max = 16) {
            busy = null
            devices = listOf(
                YoinDevice.LocalPlayback(isActive = false),
                YoinDevice.Dlna(id = "Kitchen", name = "Kitchen", isActive = true),
                speaker("Study"),
            )
        }
        film("devices-lost", max = 24) { devices = devices.dropLast(1) }
    }

    /** Opened for the first time: the devices come while the sheet rises. */
    @Test
    fun devicesFoundOnTheWayUp() {
        var open by mutableStateOf(false)
        var devices by mutableStateOf<List<YoinDevice>>(emptyList())
        show {
            SheetPresence(open) {
                DevicesSheet(
                    providerId = MediaId.PROVIDER_SUBSONIC,
                    devices = devices,
                    loading = devices.isEmpty(),
                    onRefresh = {},
                    onSelect = {},
                    onDismiss = {},
                )
            }
        }
        film("devices-on-the-way-up", max = 3) { open = true }
        film("devices-on-the-way-up-found", max = 30) {
            devices = listOf(
                YoinDevice.LocalPlayback(isActive = true),
                YoinDevice.Dlna(id = "Kitchen", name = "Kitchen", isActive = false),
                YoinDevice.Dlna(id = "Study", name = "Study", isActive = false),
            )
        }
    }

    @Test
    fun askBar() {
        var state by mutableStateOf<AskBarState>(AskBarState.Idle)
        show {
            AskGeminiBar(
                askState = state,
                onSubmit = { _, _ -> },
                onFocus = { state = AskBarState.Focused },
                onCollapseRequest = {},
                onDismissError = {},
                attachable = AskAttachment.entries.toSet(),
                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
            )
        }
        film("ask-open") { state = AskBarState.Focused }
        rule.onNode(hasSetTextAction()).performTextInput("Who wrote this?")
        run(800)
        film("ask-send") { state = AskBarState.Loading("Who wrote this?") }
        film("ask-answered") { state = AskBarState.Idle }
        state = AskBarState.Focused
        run(1_500)
        film("ask-close") { state = AskBarState.Idle }
        state = AskBarState.Loading("Who wrote this?")
        run(1_500)
        film("ask-failed") { state = AskBarState.Error(UiText.Raw("No answer")) }
    }

    @Test
    fun keepSheet() {
        fun found(id: String, provider: String) = TemporaryKeepDestination(
            profileId = id,
            name = id,
            title = "Lantern",
            provider = provider,
            inLibrary = false,
        )
        var keep by mutableStateOf(TemporaryKeepUi(entryId = "e", destinations = emptyList(), searching = true))
        show {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            ) {
                TemporaryKeepContent(keep, onKeep = {}, modifier = Modifier.padding(vertical = 24.dp))
            }
        }
        film("keep-first") { keep = keep.copy(destinations = listOf(found("Home server", MediaId.PROVIDER_SUBSONIC))) }
        film("keep-second") {
            keep = keep.copy(destinations = keep.destinations + found("Spotify", MediaId.PROVIDER_SPOTIFY), searching = false)
        }
    }

    @Test
    fun heartAndStar() {
        var on by mutableStateOf(false)
        lateinit var star: () -> Unit
        show {
            // Large, so the few pixels of the pop can be seen.
            Row(
                horizontalArrangement = Arrangement.spacedBy(48.dp),
                modifier = Modifier.align(Alignment.Center).graphicsLayer { scaleX = 3f; scaleY = 3f },
            ) {
                FavoriteButton(isStarred = on, onClick = {})
                Column {
                    val pop = rememberTogglePop()
                    star = { pop.pop(filling = !on) }
                    StarGlyphIcon(
                        filled = on,
                        quiet = false,
                        contentDescription = "Follow",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(10.dp).graphicsLayer {
                            scaleX = pop.scale
                            scaleY = pop.scale
                        },
                    )
                }
            }
        }
        val tap = {
            rule.onNode(androidx.compose.ui.test.hasClickAction()).performClick()
            star()
            on = !on
        }
        film("heart-on") { tap() }
        film("heart-off") { tap() }
    }

    @Test
    @Config(qualifiers = "en-w400dp-h800dp-notnight-mdpi")
    fun textTabs() {
        var page by mutableStateOf(NowPlayingDetailPage.About)
        show { Player(400, 800, NowPlayingStageMode.Compact, NowPlayingPresentation.Phone) { page } }
        film("text-tabs", max = 16) { page = NowPlayingDetailPage.Note }
    }

    @Test
    @Config(qualifiers = "en-w1280dp-h800dp-land-notnight-mdpi")
    fun leftPageActions() {
        var page by mutableStateOf(NowPlayingDetailPage.About)
        show { Player(1280, 800, NowPlayingStageMode.Expanded, NowPlayingPresentation.DualPane) { page } }
        film("left-page-actions", max = 20) { page = NowPlayingDetailPage.Note }
        film("left-page-actions-back", max = 20) { page = NowPlayingDetailPage.About }
        ask = AskBarState.Focused
        run(1_500)
        film("left-page-actions-ask-open", max = 24) { page = NowPlayingDetailPage.Note }
        rule.onNode(hasSetTextAction()).performClick()
        run(1_500)
        film("left-page-actions-note-open", max = 24) { page = NowPlayingDetailPage.About }
    }

    @Composable
    private fun Player(
        width: Int,
        height: Int,
        stage: NowPlayingStageMode,
        presentation: NowPlayingPresentation,
        page: () -> NowPlayingDetailPage,
    ) {
        ProvidePreviewWindow(widthDp = width, heightDp = height) {
            NowPlayingScreen(
                uiState = NowPlayingUiState.Playing(
                    songTitle = "Lantern",
                    artist = "Ezra Collective",
                    albumName = "Harbour",
                    coverArtUrl = null,
                    isPlaying = false,
                    durationMs = 240_000L,
                    songId = "s0",
                    rating = 8f,
                    isStarred = true,
                    lyrics = listOf("Hold on", "Carry me home", "Let them drift").mapIndexed { i, text ->
                        LyricLine(startMs = i * 18_000L + 30_000L, text = text)
                    },
                    showLyricsTranslation = false,
                    lyricsActionInFlight = null,
                    lyricsLoading = false,
                    queue = queue,
                    currentQueueIndex = 0,
                    playMode = PlayMode.RepeatAll,
                    albumId = "a1",
                    artistId = "ar1",
                    activityContext = ActivityContext.Album(albumId = "a1", albumName = "Harbour"),
                ),
                positionMs = { 47_000L },
                bufferedMs = { 180_000L },
                hasAudioSpectrum = false,
                onTogglePlayPause = {},
                onSkipNext = {},
                onSkipPrevious = {},
                onSeek = {},
                onRatingChange = {},
                onToggleFavorite = {},
                onAddCurrentToPlaylist = {},
                onSkipToQueueItem = {},
                stageMode = stage,
                detailPage = page(),
                askState = ask,
                onAskBarCollapseRequested = { ask = AskBarState.Idle },
                presentation = presentation,
            )
        }
    }

    private companion object {
        const val PageTag = "page"
    }
}
