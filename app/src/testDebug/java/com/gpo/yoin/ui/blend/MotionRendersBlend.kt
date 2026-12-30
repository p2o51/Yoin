package com.gpo.yoin.ui.blend

import android.graphics.Bitmap
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendSummary
import com.gpo.yoin.data.memory.MemoryGrid
import com.gpo.yoin.data.memory.MemoryGridScale
import com.gpo.yoin.data.memory.memoryLedgerStats
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.shared.memory.MemoryLedgerEntry
import com.gpo.yoin.shared.memory.MemoryLedgerKind
import com.gpo.yoin.ui.detail.DetailHostMode
import com.gpo.yoin.ui.detail.LocalDetailHostMode
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.landing.AppleTokenOptions
import com.gpo.yoin.ui.landing.ErrorLine
import com.gpo.yoin.ui.landing.RedirectUris
import com.gpo.yoin.ui.landing.ServiceCta
import com.gpo.yoin.ui.memories.decks.MemoryCardSamples
import com.gpo.yoin.ui.memories.decks.MemoryDeckMotion
import com.gpo.yoin.ui.memories.decks.MemoryDecksFrame
import com.gpo.yoin.ui.memories.decks.MemoryDecksHands
import com.gpo.yoin.ui.memories.decks.MemoryDecksPage
import com.gpo.yoin.ui.memories.decks.MemoryDecksScreen
import com.gpo.yoin.ui.memories.ledger.MemoryLedgerState
import com.gpo.yoin.ui.settings.service.SetupService
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders (not a check: skipped unless YOIN_RENDER_OUT names a folder) of the motion on the Blend page, its
 * two sheets, the landing's connect button and All Memories: a folder per spot, every second frame (32 ms) from
 * the change to rest. `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*MotionRendersBlend'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h720dp-notnight-mdpi")
class MotionRendersBlend {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("MotionBlend")

    private val covers = BlendCoverResolver { _, _, _ -> null }
    private val list = arrayOf(
        blendSong("First song"),
        blendPlaylist("Playlist", blendItem("One"), blendItem("Two"), blendItem("Three")),
        blendSong("Second song"),
        blendSong("Third song"),
    )
    private var detail by mutableStateOf<BlendDetailUiState>(blendContent(*list))

    @Before
    fun onlyWhenAsked() {
        assumeTrue("YOIN_RENDER_OUT not set", System.getenv("YOIN_RENDER_OUT") != null)
        rule.mainClock.autoAdvance = false
    }

    @Test fun detailLoads() = detailChange("detail-load", BlendDetailUiState.Loading) { blendContent(*list) }

    /** There before the spinner is due. */
    @Test
    fun detailLoadsQuickly() {
        var there by mutableStateOf(false)
        detail = BlendDetailUiState.Loading
        show(700, 1000) { if (there) Detail() }
        val shots = Shots("detail-load-quick")
        there = true
        shots.next(count = 3, frames = 1)
        detail = blendContent(*list)
        shots.next(count = 12, frames = 1)
    }

    @Test fun detailMoveUp() {
        detail = blendContent(*list, reordering = true)
        showDetail()
        detail = blendContent(list[0], list[2], list[1], list[3], reordering = true)
        Shots("detail-move-up").untilStill()
    }

    @Test fun detailFirstSong() = detailChange("detail-first-song", blendContent()) { blendContent(list[0]) }

    @Test fun detailSecondSong() = detailChange("detail-second-song", blendContent(list[0])) {
        blendContent(list[0], list[2])
    }

    @Test fun detailRemove() = detailChange("detail-remove", blendContent(*list)) {
        blendContent(list[1], list[2], list[3])
    }

    @Test fun detailSkip() = detailChange("detail-skip-song", blendContent(*list)) { skipped(expanded = false) }

    @Test fun detailSkippedOpen() = detailChange("detail-skipped-open", skipped(expanded = false)) {
        skipped(expanded = true)
    }

    @Test fun detailRestore() = detailChange("detail-restore-song", skipped(expanded = true)) { blendContent(*list) }

    @Test fun detailSkipWithTheListOpen() = detailChange(
        "detail-skip-song-list-open",
        blendContent(
            list[0],
            blendPlaylist("Playlist", blendItem("One"), blendItem("Two"), blendItem("Three", hidden = true)),
            list[2],
            list[3],
            expanded = setOf("Playlist"),
        ),
    ) {
        blendContent(
            list[0],
            blendPlaylist("Playlist", blendItem("One", hidden = true), blendItem("Two"), blendItem("Three", hidden = true)),
            list[2],
            list[3],
            expanded = setOf("Playlist"),
        )
    }

    @Test fun detailReorderOn() = detailChange("detail-reorder-on", blendContent(*list)) {
        blendContent(*list, reordering = true)
    }

    @Test fun detailReorderOff() = detailChange("detail-reorder-off", blendContent(*list, reordering = true)) {
        blendContent(*list)
    }

    @Test
    fun detailDrag() {
        detail = blendContent(*list, reordering = true)
        showDetail()
        val shots = Shots("detail-drag")
        val handle = hasContentDescription("Drag to reorder")
        rule.onAllNodes(handle, useUnmergedTree = true)[0].performTouchInput {
            down(center)
            moveBy(Offset(0f, 24f))
        }
        repeat(14) {
            rule.onAllNodes(handle, useUnmergedTree = true)[0].performTouchInput { moveBy(Offset(0f, 5f)) }
            rule.mainClock.advanceTimeByFrame()
            rule.onAllNodes(handle, useUnmergedTree = true)[0].performTouchInput { moveBy(Offset(0f, 5f)) }
            shots.next(frames = 1)
        }
        rule.onAllNodes(handle, useUnmergedTree = true)[0].performTouchInput { up() }
        shots.untilStill()
    }

    @Test
    fun picker() {
        var state by mutableStateOf(
            BlendPickerUiState(selectedProfileId = "home", selectedTab = BlendPickerTab.SONGS, isLoading = true),
        )
        show {
            BlendPickerSheetBody(state, emptyList(), {}, {}, {}, {}, {}, {}, {})
        }
        val songs = listOf("One", "Two", "Three").map { BlendPickerTrackItem(blendTrack(it), coverUrl = null) }
        val key = trackPickerKey("home", songs[0].track.id)
        state = state.copy(isLoading = false, songs = songs)
        Shots("picker-load").untilStill()
        val add = Shots("picker-add")
        state = state.copy(addingKeys = setOf(key))
        add.next(count = 14)
        state = state.copy(addingKeys = emptySet(), addedKeys = setOf(key))
        add.untilStill()
    }

    @Test
    fun addToBlend() {
        var blends by mutableStateOf(emptyList<BlendSummary>())
        var working by mutableStateOf<String?>(null)
        show {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(16.dp),
                ) {
                    Text("Add to Blend", style = MaterialTheme.typography.titleLarge)
                    AddToBlendList(blends, working, covers, onPick = {})
                }
            }
        }
        blends = listOf(summary("Night drive"))
        Shots("add-to-blend-first").untilStill()
        blends = listOf(summary("Morning"), summary("Night drive"))
        Shots("add-to-blend-second").untilStill()
        working = "Morning"
        Shots("add-to-blend-working").next(count = 16)
    }

    @Test
    fun connect() {
        var busy by mutableStateOf<String?>(null)
        var done by mutableStateOf(false)
        show {
            Column(Modifier.padding(24.dp)) {
                ServiceCta(SetupService.Subsonic, R.string.settings_setup_connect, busy, done, onClick = {})
            }
        }
        val shots = Shots("landing-connect")
        busy = "Reaching the server\u2026"
        shots.next(count = 14)
        busy = "Connecting\u2026"
        shots.next(count = 16)
        busy = null
        done = true
        shots.untilStill()
    }

    @Test
    fun connectError() {
        var error by mutableStateOf<String?>(null)
        show {
            Column(Modifier.padding(24.dp)) {
                Text("Password")
                ErrorLine(error)
                ServiceCta(SetupService.Subsonic, R.string.settings_setup_connect, null, false, onClick = {})
            }
        }
        val shots = Shots("landing-error")
        error = "The server did not answer."
        shots.untilStill()
        error = null
        shots.untilStill()
    }

    @Test
    fun appleTokenOptions() {
        var own by mutableStateOf(false)
        show {
            Column(Modifier.background(MaterialTheme.colorScheme.primaryContainer).padding(24.dp)) {
                AppleTokenOptions(own, onOwnService = { own = it }) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(120.dp)
                            .background(MaterialTheme.colorScheme.surfaceBright),
                    )
                }
            }
        }
        val shots = Shots("landing-token")
        own = true
        shots.untilStill()
        own = false
        shots.untilStill()
    }

    @Test
    fun redirectUris() {
        var open by mutableStateOf(false)
        show { Column(Modifier.padding(24.dp)) { RedirectUris(open, onToggle = { open = !open }) } }
        val shots = Shots("landing-uris")
        open = true
        shots.untilStill()
        open = false
        shots.untilStill()
    }

    @Test
    fun memoriesLoad() {
        var state by mutableStateOf<MemoryLedgerState?>(null)
        show { MemoryDecksScreen(state, onBack = {}, onOpenCard = {}) }
        state = ledger()
        Shots("memories-load").untilStill()
    }

    @Test
    @Config(qualifiers = "zh-rCN-w400dp-h720dp-notnight-mdpi")
    fun memoriesOpen() {
        val deck = MemoryCardSamples.deck(null, null)
        show { MemoryDecksPage(deck, onBack = {}, onOpenCard = {}) }
        rule.onAllNodes(hasContentDescription("12 月", substring = true))[0].performClick()
        Shots("memories-open").untilStill()
    }

    /** Under a status bar, the fill runs up behind it; then folded. */
    @Test
    @Config(qualifiers = "zh-rCN-w400dp-h720dp-notnight-mdpi")
    fun memoriesUnderTheStatusBar() {
        val hands = showDecember(topInset = 40)
        hands.tapDeck(0)
        val shots = Shots("memories-inset")
        shots.next(count = 40)
        rule.runOnUiThread { checkNotNull(back).onBackPressedDispatcher.onBackPressed() }
        shots.untilStill()
    }

    /** December opened at its last card, pulled up past the arm point and let go moving up. */
    @Test
    @Config(qualifiers = "zh-rCN-w400dp-h720dp-notnight-mdpi")
    fun memoriesFold() {
        val deck = MemoryCardSamples.deck(null, null)
        val hands = MemoryDecksHands()
        show { MemoryDecksPage(deck, onBack = {}, onOpenCard = {}, hands = hands) }
        hands.tapDeck(0)
        rule.mainClock.advanceTimeBy(2_000)
        repeat(4) {
            hands.startDrag()
            hands.dragBy(-300f)
            hands.endDrag(-1_500f)
            rule.mainClock.advanceTimeBy(1_500)
        }
        val shots = Shots("memories-fold")
        hands.startDrag()
        repeat(6) {
            hands.dragBy(-28f)
            shots.next(frames = 1)
        }
        hands.endDrag(-700f)
        shots.next(count = 20, frames = 1)
        shots.untilStill()
    }

    /** Turned back half way: the opening runs back from where it is. */
    @Test
    @Config(qualifiers = "zh-rCN-w400dp-h720dp-notnight-mdpi")
    fun memoriesOpenAndBack() {
        showDecember()
        rule.onAllNodes(hasContentDescription("12 月", substring = true))[0].performClick()
        rule.mainClock.advanceTimeBy(540)
        val shots = Shots("memories-open-back")
        shots.next(count = 2, frames = 1)
        rule.runOnUiThread { checkNotNull(back).onBackPressedDispatcher.onBackPressed() }
        shots.untilStill()
    }

    /** Folded with the back button from the middle of the stream. */
    @Test
    @Config(qualifiers = "zh-rCN-w400dp-h720dp-notnight-mdpi")
    fun memoriesFoldFromTheMiddle() = foldFrom("memories-fold-middle", card = 2)

    @Test
    @Config(qualifiers = "zh-rCN-w400dp-h720dp-notnight-mdpi")
    fun memoriesFoldFromTheTop() = foldFrom("memories-fold-top", card = 0)

    @Test
    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-mdpi")
    fun memoriesWideUpright() = openAndFoldWide("memories-wide-upright", 800, 1280)

    @Test
    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-land-notnight-mdpi")
    fun memoriesWide() = openAndFoldWide("memories-wide", 1280, 800)

    /** Let go of system back at its fullest preview, from the middle of the stream. */
    @Test
    @Config(qualifiers = "zh-rCN-w400dp-h720dp-notnight-mdpi")
    fun memoriesFoldFromBacksPreview() {
        val deck = MemoryCardSamples.deck(null, null)
        var motion by mutableStateOf(MemoryDeckMotion(t = 1f, position = 2f, back = 1f))
        show { MemoryDecksFrame(deck, open = 0, motion = motion) }
        val shots = Shots("memories-fold-preview")
        shots.next()
        for (frame in 0..36) {
            motion = motion.copy(t = 1f - frame * 16f / 1100f, closing = true)
            shots.next(frames = 1)
        }
    }

    private fun foldFrom(spot: String, card: Int) {
        val hands = showDecember()
        hands.tapDeck(0)
        rule.mainClock.advanceTimeBy(2_000)
        repeat(card) {
            hands.startDrag()
            hands.dragBy(-300f)
            hands.endDrag(-1_500f)
            rule.mainClock.advanceTimeBy(1_500)
        }
        rule.runOnUiThread { checkNotNull(back).onBackPressedDispatcher.onBackPressed() }
        val shots = Shots(spot)
        shots.next(count = 36, frames = 1)
        shots.untilStill()
    }

    private fun openAndFoldWide(spot: String, width: Int, height: Int) {
        showDecember(width, height).tapDeck(0)
        val shots = Shots(spot)
        shots.next(count = 40)
        rule.runOnUiThread { checkNotNull(back).onBackPressedDispatcher.onBackPressed() }
        shots.untilStill()
    }

    private var back: OnBackPressedDispatcherOwner? = null

    private fun showDecember(width: Int = 400, height: Int = 720, topInset: Int = 0): MemoryDecksHands {
        val deck = MemoryCardSamples.deck(null, null)
        val hands = MemoryDecksHands()
        show(width, height) {
            back = LocalOnBackPressedDispatcherOwner.current
            MemoryDecksPage(deck, onBack = {}, onOpenCard = {}, hands = hands, topInset = topInset.dp)
        }
        return hands
    }

    private fun detailChange(spot: String, from: BlendDetailUiState, to: () -> BlendDetailUiState) {
        detail = from
        showDetail()
        detail = to()
        Shots(spot).untilStill()
    }

    private fun skipped(expanded: Boolean) = blendContent(
        list[0],
        blendPlaylist("Playlist", blendItem("One"), blendItem("Two", hidden = true), blendItem("Three")),
        list[2],
        list[3],
        expanded = if (expanded) setOf("Playlist") else emptySet(),
    )

    private fun show(width: Int = 400, height: Int = 720, content: @Composable () -> Unit) {
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) { content() }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
    }

    /** A window wide enough to have the rows on the page at once (a phone has them under the hero). */
    private fun showDetail() = show(700, 1000) { Detail() }

    /** In a host that brings the page in itself: there at once, without a window's entrance. */
    @Composable
    private fun Detail() = CompositionLocalProvider(LocalDetailHostMode provides DetailHostMode.Nav3) { Page() }

    @Composable
    private fun Page() = BlendDetailScreen(
        uiState = detail,
        coverResolver = covers,
        currentTrackId = null,
        nowMs = 0L,
        onBackClick = {},
        onPlayAll = {},
        onShufflePlay = {},
        onRefresh = {},
        onRename = {},
        onDelete = {},
        onToggleReorderMode = {},
        onMoveBlockByDelta = { _, _ -> },
        onPlayTrackBlock = {},
        onPlayPlaylistTrack = { _, _ -> },
        onUnavailableClick = {},
        onRemoveBlock = {},
        onUnlinkPlaylistBlock = {},
        onSetPlaylistTrackHidden = { _, _ -> },
        onToggleHiddenTracksVisible = {},
    )

    /** Numbered frames of one [spot]. */
    private inner class Shots(private val spot: String) {
        private var index = 0

        fun next(count: Int = 1, frames: Int = 2) = repeat(count) { shoot(frames) }

        /** Until three frames in a row are the same, or [MaxFrames]. */
        fun untilStill() {
            var last: Bitmap? = null
            var still = 0
            var taken = 0
            while (still < 3 && taken++ < MaxFrames) {
                val frame = shoot(frames = 2)
                // The change needs a frame or two to be composed: standing still before it is not the end.
                still = if (last?.sameAs(frame) == true && taken > 6) still + 1 else 0
                last = frame
            }
        }

        private fun shoot(frames: Int): Bitmap {
            repeat(frames) { rule.mainClock.advanceTimeByFrame() }
            val frame = rule.onRoot().captureToImage().asAndroidBitmap()
            Goldens.saveRender(frame, File(out!!, "$spot/$spot-%02d.png".format(index++)), golden = null)
            return frame
        }
    }

    private fun summary(title: String) = BlendSummary(title, title, 2, 24, emptyList(), emptySet(), 0L, 0L, 0L)

    private fun ledger(): MemoryLedgerState {
        val today = LocalDate.of(2026, 12, 20)
        val entries = (0 until 18).map { i ->
            MemoryLedgerEntry(
                id = "note-$i",
                kind = MemoryLedgerKind.Review,
                at = today.minusDays(i * 9L).atTime(21, 0).toInstant(ZoneOffset.UTC).toEpochMilli(),
                profileId = "home",
                album = MemoryLedgerAlbum("home", "subsonic", "album-$i", "Album $i", "Artist", coverKey = null),
                text = "A few words about it.",
            )
        }
        return MemoryLedgerState(
            entries = entries,
            stats = memoryLedgerStats(entries),
            grid = MemoryGrid(MemoryGridScale.Week, emptyList()),
            coverUrls = emptyMap(),
            profiles = emptyList(),
            activeProfileId = "home",
            today = today,
            zone = ZoneOffset.UTC,
        )
    }

    private companion object {
        const val MaxFrames = 60
    }
}
