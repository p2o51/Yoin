package com.gpo.yoin.ui.desktop

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.shared.playlist.PlaylistPicks
import com.gpo.yoin.ui.component.YoinSnackbarHost
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.nowplaying.PlaylistPickerActions
import com.gpo.yoin.ui.nowplaying.PlaylistPickerRow
import com.gpo.yoin.ui.nowplaying.PlaylistPickerSheet
import com.gpo.yoin.ui.nowplaying.PlaylistPickerUiState
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The playback bar, bar v3f (YOI-43, owner 2026-12-05): the hold-to-rate gesture on the score ring
 * driven by a finger and by a mouse — rate, clear + Undo, cancel, an unrated song, a click that shows
 * the hint — the ring that never moves; the heart's click that likes and long-press that opens the
 * playlist picker; and the play key's pill / circle. With YOIN_RENDER_OUT set it also writes PNGs of
 * each state, light and dark, at 1280 and 1000dp windows (`bar-v3f-<state>-<theme>-<width>.png`).
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*DesktopPlayerBarUiTest'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1280dp-h800dp-night-hdpi")
class DesktopPlayerBarUiTest {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    private var rating by mutableStateOf<Float?>(9.2f)
    private var liked by mutableStateOf(true)
    private var playing by mutableStateOf(true)
    private var panelOpen by mutableStateOf(false)
    private var pickerOpen by mutableStateOf(false)
    private var canAddToPlaylist by mutableStateOf(true)
    private var playMode by mutableStateOf(PlayMode.RepeatAll)
    private val rated = mutableListOf<Float>()
    private var likes = 0
    private var clears = 0
    private var ringClicks = 0
    private var playlistRequests = 0

    /**
     * The bar at the bottom of a window [widthDp] wide, a page room above it; a clear offers Undo, a
     * ring click the hint, a heart long-press the add-to-playlist sheet (as the shell's host does).
     */
    @Composable
    private fun Harness(widthDp: Int) {
        CompositionLocalProvider(LocalMotionProfile provides MotionProfile.Full) {
            YoinTheme {
                val snackbar = remember { SnackbarHostState() }
                val scope = rememberCoroutineScope()
                val colors = desktopShellColors(MaterialTheme.colorScheme)
                Box(
                    modifier = Modifier
                        .testTag(HARNESS)
                        .width(widthDp.dp)
                        .height(HarnessHeight.dp)
                        .background(colors.window),
                ) {
                    Column(Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(start = 8.dp, end = 8.dp, top = 8.dp)
                                .clip(RoundedCornerShape(DesktopShellMetrics.RoomCorner))
                                .background(colors.stageBrush),
                        )
                        Box(
                            modifier = Modifier
                                .padding(DesktopShellMetrics.Gap)
                                .fillMaxWidth()
                                .height(DesktopShellMetrics.BarHeight)
                                .background(colors.room, RoundedCornerShape(DesktopShellMetrics.RoomCorner)),
                        ) {
                            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                                DesktopPlayerBar(
                                    playing = DesktopNowPlaying(
                                        songId = "subsonic:s1",
                                        title = "灯塔",
                                        artist = "林间",
                                        coverUrl = null,
                                        rating = rating,
                                        isStarred = liked,
                                        canLike = true,
                                        isPlaying = playing,
                                        durationMs = 247_000L,
                                        canOpenAlbum = true,
                                        canAddToPlaylist = canAddToPlaylist,
                                    ),
                                    positionMs = { 36_000L },
                                    bufferedMs = { 120_000L },
                                    tools = DesktopBarTools(panelOpen = panelOpen, playMode = playMode),
                                    volume = DesktopVolume(level = 0.64f),
                                    actions = DesktopBarActions(
                                        onTogglePlayPause = { playing = !playing },
                                        onToggleFavorite = {
                                            likes++
                                            liked = !liked
                                        },
                                        onAddToPlaylist = {
                                            playlistRequests++
                                            pickerOpen = true
                                        },
                                        onRate = {
                                            rated += it
                                            rating = it
                                        },
                                        onClearRating = {
                                            clears++
                                            val was = rating
                                            rating = null
                                            scope.launch {
                                                if (snackbar.showDesktopUndo("Rating cleared", "Undo")) rating = was
                                            }
                                        },
                                        onRingClick = {
                                            ringClicks++
                                            scope.launch { snackbar.showSnackbar(RING_HINT) }
                                        },
                                        onTogglePanel = { panelOpen = !panelOpen },
                                        onSetPlayMode = { playMode = it },
                                    ),
                                )
                            }
                        }
                    }
                    YoinSnackbarHost(
                        hostState = snackbar,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = DesktopShellBarReserve),
                    )
                }
                if (pickerOpen) {
                    // Main's Saved in sheet (YOI-49), the one the heart's hold opens in both shells.
                    val rows = listOf(
                        PlaylistPickerRow("42", MediaId.subsonic("42"), "Road Trip", 18, null, null, 0, false),
                        PlaylistPickerRow("43", MediaId.subsonic("43"), "深夜", 31, null, null, 1, false),
                    )
                    PlaylistPickerSheet(
                        state = PlaylistPickerUiState(
                            targets = listOf(MediaId.subsonic("7")),
                            rows = rows.associateBy { it.key },
                            order = rows.map { it.key },
                            list = PlaylistPickerUiState.ListState.Ready,
                            picks = PlaylistPicks(),
                        ),
                        actions = PlaylistPickerActions({}, {}, {}, {}, {}, {}, onDismiss = { pickerOpen = false }),
                    )
                }
            }
        }
    }

    private fun show(widthDp: Int = 1280) {
        rule.mainClock.autoAdvance = false
        rule.setContent { Harness(widthDp) }
        frames(1_500)
    }

    /** Steps the clock by hand: the wave travels forever. */
    private fun frames(ms: Long) {
        var t = 0L
        while (t < ms) {
            rule.mainClock.advanceTimeBy(50L)
            t += 50L
        }
    }

    // The ring's tooltip anchor merges it: find it in the unmerged tree.
    private fun ring(): SemanticsNodeInteraction = rule.onNodeWithTag(DesktopBarTags.RING, useUnmergedTree = true)

    private fun heart(): SemanticsNodeInteraction = rule.onNodeWithTag(DesktopBarTags.HEART)

    private fun SemanticsNodeInteraction.rect(): Rect =
        getBoundsInRoot().let { Rect(it.left.value, it.top.value, it.right.value, it.bottom.value) }

    private fun assertRingAt(before: Rect, what: String) {
        val now = ring().rect()
        assertTrue(
            "$what: the ring moved ($before → $now)",
            abs(now.left - before.left) < 0.5f && abs(now.top - before.top) < 0.5f && abs(now.width - before.width) < 0.5f,
        )
    }

    /** dp from the ring's top-left corner → px in the ring node's own coordinates. */
    private fun at(x: Float, y: Float): Offset = with(rule.density) { Offset(x.dp.toPx(), y.dp.toPx()) }

    private val g = DesktopRateGeometry
    private val inBar86 get() = at(g.RING / 2 + 16f, g.BAR_BOTTOM - 0.86f * g.BAR_HEIGHT)
    private val inBar40 get() = at(g.RING / 2, g.BAR_BOTTOM - 0.4f * g.BAR_HEIGHT)
    private val onRing get() = at(g.RING / 2 + 3f, g.RING / 2 + 3f)
    private val faraway get() = at(-220f, -60f)

    private fun rateLabel(): String? = runCatching {
        rule.onNodeWithTag(DesktopBarTags.RATE_LABEL).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].first()
    }.getOrNull()

    private fun rateBarShown(): Boolean = runCatching { rule.onNodeWithTag(DesktopBarTags.RATE_BAR).fetchSemanticsNode() }.isSuccess

    private fun pickerShown(): Boolean = runCatching { rule.onNodeWithText("Road Trip").fetchSemanticsNode() }.isSuccess

    // A pointer, finger or mouse, pressed on a node and moved to dp offsets from its corner.
    private abstract class Pointer {
        lateinit var target: () -> SemanticsNodeInteraction
        abstract fun hold()
        abstract fun moveTo(offset: Offset)
        abstract fun release()
        abstract fun click()
    }

    private fun finger(on: () -> SemanticsNodeInteraction = ::ring) = object : Pointer() {
        init {
            target = on
        }

        override fun hold() {
            target().performTouchInput { down(center) }
            frames(g.HOLD_MS + 150)
        }

        override fun moveTo(offset: Offset) {
            target().performTouchInput { moveTo(offset) }
            frames(500)
        }

        override fun release() {
            target().performTouchInput { up() }
            frames(600)
        }

        override fun click() {
            target().performTouchInput {
                down(center)
                up()
            }
            frames(600)
        }
    }

    private fun mouse(on: () -> SemanticsNodeInteraction = ::ring) = object : Pointer() {
        init {
            target = on
        }

        override fun hold() {
            target().performMouseInput {
                moveTo(center)
                press()
            }
            frames(g.HOLD_MS + 150)
        }

        override fun moveTo(offset: Offset) {
            target().performMouseInput { moveTo(offset) }
            frames(500)
        }

        override fun release() {
            target().performMouseInput { release() }
            frames(600)
        }

        override fun click() {
            target().performMouseInput {
                moveTo(center)
                press()
                release()
            }
            frames(600)
        }
    }

    // ------------------------------------------------------------------------------- the ring's hold

    private fun rateIntoTheBar(pointer: Pointer, name: String) {
        rating = 9.2f
        show()
        val before = ring().rect()
        pointer.hold()
        assertRingAt(before, "held")
        assertTrue("the bar rose", rateBarShown())
        assertEquals("Drag up to rate", rateLabel())
        save("bar-v3f-ring-held-$name")
        pointer.moveTo(inBar86)
        assertRingAt(before, "dragging")
        assertEquals("Release to rate", rateLabel())
        save("bar-v3f-long-press-rate-8.6-$name")
        assertTrue("nothing written until release", rated.isEmpty())
        pointer.release()
        // No scale may skew the drag: 8.6, not 10.
        assertEquals(listOf(8.6f), rated)
        assertEquals("a hold doesn't like", 0, likes)
        assertEquals("nor open the picker", 0, playlistRequests)
        assertFalse("the bar went away", rateBarShown())
        assertRingAt(before, "after")
    }

    @Test
    fun should_rateTheScoreUnderTheFinger_when_theRingIsHeldAndDraggedUp() = rateIntoTheBar(finger(), "touch")

    @Test
    fun should_rateTheScoreUnderTheMouse_when_theRingIsHeldAndDraggedUp() = rateIntoTheBar(mouse(), "mouse")

    private fun clearAndUndo(pointer: Pointer, name: String) {
        rating = 8.6f
        show()
        val before = ring().rect()
        pointer.hold()
        pointer.moveTo(inBar40)
        pointer.moveTo(onRing)
        assertEquals("Release to clear", rateLabel())
        assertRingAt(before, "over clear")
        save("bar-v3f-pointer-over-clear-$name")
        pointer.release()
        assertEquals(1, clears)
        assertNull(rating)
        assertTrue(rated.isEmpty())
        frames(800)
        save("bar-v3f-cleared-undo-$name")
        rule.onNodeWithText("Undo").performClick()
        frames(800)
        assertEquals(8.6f, rating)
        assertRingAt(before, "after undo")
    }

    @Test
    fun should_clearWithUndo_when_theFingerComesBackAndLiftsOnTheRing() = clearAndUndo(finger(), "touch")

    @Test
    fun should_clearWithUndo_when_theMouseComesBackAndIsReleasedOnTheRing() = clearAndUndo(mouse(), "mouse")

    @Test
    fun should_notClear_when_theHoldIsLetGoWhereItBegan() {
        rating = 9.2f
        show()
        for (pointer in listOf(finger(), mouse())) {
            pointer.hold()
            pointer.moveTo(onRing)
            // The ring shows the clear button but isn't live: the press began on it.
            assertEquals("Drag up to rate", rateLabel())
            pointer.release()
        }
        assertEquals(0, clears)
        assertEquals(9.2f, rating)
        assertEquals("a hold isn't a click", 0, ringClicks)
    }

    @Test
    fun should_dropUndo_when_fiveSecondsPass() {
        rating = 8.6f
        show()
        val finger = finger()
        finger.hold()
        finger.moveTo(faraway)
        finger.moveTo(onRing)
        finger.release()
        frames(DesktopUndoSnackbarMs + 1_000)
        assertTrue(runCatching { rule.onNodeWithText("Undo").fetchSemanticsNode() }.isFailure)
        assertNull(rating)
    }

    @Test
    fun should_cancel_when_releasedAwayFromTheBarAndTheRing() {
        rating = 9.2f
        show()
        for (pointer in listOf(finger(), mouse())) {
            pointer.hold()
            pointer.moveTo(inBar40)
            pointer.moveTo(faraway)
            assertEquals("Drag up to rate", rateLabel())
            pointer.release()
            // Down onto the heart: still a cancel, not a like.
            pointer.hold()
            pointer.moveTo(at(g.RING / 2, g.HEART_TOP + g.HEART / 2))
            pointer.release()
        }
        assertTrue(rated.isEmpty())
        assertEquals(0, clears)
        assertEquals(0, likes)
        assertEquals(9.2f, rating)
        assertFalse(rateBarShown())
    }

    @Test
    fun should_neverMorphTheRing_when_theSongIsUnrated() {
        rating = null
        liked = false
        show()
        save("bar-v3f-idle-unrated")
        val finger = finger()
        finger.hold()
        finger.moveTo(inBar40)
        finger.moveTo(onRing)
        // Back on the ring: still a ring (nothing to clear), so letting go there cancels.
        assertEquals("Drag up to rate", rateLabel())
        save("bar-v3f-unrated-pointer-on-ring")
        finger.release()
        assertEquals(0, clears)
        assertNull(rating)
        // And it rates from scratch.
        val mouse = mouse()
        mouse.hold()
        mouse.moveTo(inBar86)
        mouse.release()
        assertEquals(8.6f, rating)
    }

    @Test
    fun should_showTheHint_when_theRingIsClickedOrTapped() {
        show()
        finger().click()
        mouse().click()
        assertEquals(2, ringClicks)
        assertFalse("no bar on a click", rateBarShown())
        assertTrue(rated.isEmpty())
        assertEquals(0, likes)
        frames(400)
        rule.onNodeWithText(RING_HINT).assertExists()
        save("bar-v3f-ring-click-hint")
    }

    @Test
    fun should_showTheScoreTip_when_theMouseRestsOnTheRing_but_notMidHold() {
        rating = 9.2f
        show()
        val tip = "Your score 9.2\nLong-press to rate or clear"
        fun tipShown() = runCatching { rule.onNodeWithText(tip).fetchSemanticsNode() }.isSuccess
        ring().performMouseInput { moveTo(center) }
        frames(900)
        assertTrue("the tip on hover", tipShown())
        save("bar-v3f-ring-hover-tip")
        ring().performMouseInput { press() }
        frames(g.HOLD_MS + 300)
        assertTrue(rateBarShown())
        assertFalse("no tip mid-hold", tipShown())
        ring().performMouseInput { moveTo(faraway) }
        frames(300)
        ring().performMouseInput { release() }
        frames(600)
        assertTrue(rated.isEmpty())
    }

    @Test
    fun should_dropTheHold_when_theFingerIsCancelled() {
        rating = 9.2f
        show()
        finger().hold()
        ring().performTouchInput { cancel() }
        frames(600)
        assertFalse(rateBarShown())
        assertTrue(rated.isEmpty())
        assertEquals(0, clears)
    }

    // ------------------------------------------------------------------------------------- the heart

    @Test
    fun should_like_when_theHeartIsClickedOrTapped() {
        liked = false
        show()
        finger(::heart).click()
        assertEquals(1, likes)
        assertTrue(liked)
        mouse(::heart).click()
        assertEquals(2, likes)
        assertFalse(liked)
        assertTrue(rated.isEmpty())
        assertEquals(0, playlistRequests)
        assertFalse("no bar on a click", rateBarShown())
        assertFalse("no picker on a click", pickerShown())
    }

    private fun heldHeartOpensThePicker(pointer: Pointer) {
        liked = true
        show()
        rule.onNodeWithContentDescription("Unlike\nLong-press to add to a playlist").assertExists()
        val before = heart().rect()
        pointer.hold()
        assertEquals(1, playlistRequests)
        assertFalse("the heart's hold isn't the ring's", rateBarShown())
        pointer.release()
        frames(800)
        assertTrue("the add-to-playlist sheet", pickerShown())
        assertEquals("a hold doesn't like", 0, likes)
        assertTrue(liked)
        assertTrue(rated.isEmpty())
        val now = heart().rect()
        assertTrue("the heart moved", abs(now.left - before.left) < 0.5f && abs(now.top - before.top) < 0.5f)
    }

    @Test
    fun should_openThePlaylistPicker_when_theHeartIsHeldByAFinger() = heldHeartOpensThePicker(finger(::heart))

    @Test
    fun should_openThePlaylistPicker_when_theHeartIsHeldByTheMouse() = heldHeartOpensThePicker(mouse(::heart))

    @Test
    fun should_neitherLikeNorOpenThePicker_when_theAccountCantAddToPlaylists() {
        canAddToPlaylist = false
        liked = false
        show()
        rule.onNodeWithContentDescription("Like").assertExists()
        for (pointer in listOf(finger(::heart), mouse(::heart))) {
            pointer.hold()
            pointer.release()
        }
        frames(800)
        assertEquals(0, playlistRequests)
        assertFalse(pickerShown())
        assertEquals("a hold still doesn't like", 0, likes)
        assertFalse(liked)
        // A click still likes.
        finger(::heart).click()
        assertEquals(1, likes)
    }

    @Test
    fun should_doNothing_when_theHeartHoldSlidesOffFirst() {
        show()
        val finger = finger(::heart)
        finger.target().performTouchInput { down(center) }
        frames(100)
        finger.target().performTouchInput { moveTo(center + Offset(0f, -200f)) }
        frames(g.HOLD_MS + 300)
        finger.release()
        assertEquals(0, playlistRequests)
        assertEquals(0, likes)
    }

    // ---------------------------------------------------------------------------- the play key

    @Test
    fun should_beAPillWhilePlaying_and_aCircleWhilePaused() {
        playing = true
        show()
        fun playWidth() = rule.onNodeWithTag(DesktopBarTags.PLAY).getBoundsInRoot().let { it.right - it.left }
        assertEquals(DesktopShellMetrics.BarPlayPillWidth.value, playWidth().value, 1f)
        rule.onNodeWithTag(DesktopBarTags.PLAY).performClick()
        frames(1_200)
        assertFalse(playing)
        assertEquals(DesktopShellMetrics.BarPlaySize.value, playWidth().value, 1f)
    }

    @Test
    fun should_toggleThePanel_when_theCoverIsClicked() {
        show()
        rule.onNodeWithTag(DesktopBarTags.COVER).performClick()
        frames(800)
        assertTrue(panelOpen)
        rule.onNodeWithTag(DesktopBarTags.COVER).performClick()
        frames(800)
        assertFalse(panelOpen)
    }

    // ------------------------------------------------------------------------ shuffle and repeat

    @Test
    fun should_stepOneAxisEach_when_theShuffleAndRepeatKeysAreClicked() {
        playMode = PlayMode.RepeatAll
        show(960)
        val shuffle = rule.onNodeWithTag(DesktopBarTags.SHUFFLE).getBoundsInRoot()
        val repeat = rule.onNodeWithTag(DesktopBarTags.REPEAT).getBoundsInRoot()
        assertEquals(32f, (shuffle.right - shuffle.left).value, 0.5f)
        assertEquals(32f, (repeat.right - repeat.left).value, 0.5f)
        assertTrue("shuffle, then repeat, one row", shuffle.right <= repeat.left && abs((shuffle.top - repeat.top).value) < 0.5f)
        rule.onNodeWithTag(DesktopBarTags.SHUFFLE)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
        rule.onNodeWithTag(DesktopBarTags.REPEAT).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Repeat all"))

        rule.onNodeWithTag(DesktopBarTags.SHUFFLE).performClick()
        frames(400)
        assertEquals(PlayMode.Shuffle, playMode)
        rule.onNodeWithTag(DesktopBarTags.SHUFFLE)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
        // Repeat: all → one → off → all, shuffle kept.
        rule.onNodeWithTag(DesktopBarTags.REPEAT).performClick()
        frames(400)
        assertEquals(PlayMode.ShuffleRepeatOne, playMode)
        rule.onNodeWithTag(DesktopBarTags.REPEAT).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Repeat one"))
        rule.onNodeWithTag(DesktopBarTags.REPEAT).performClick()
        frames(400)
        assertEquals(PlayMode.ShuffleRepeatOff, playMode)
        rule.onNodeWithTag(DesktopBarTags.SHUFFLE).performClick()
        frames(400)
        assertEquals(PlayMode.RepeatOff, playMode)
        rule.onNodeWithTag(DesktopBarTags.REPEAT).performClick()
        frames(400)
        assertEquals(PlayMode.RepeatAll, playMode)
    }

    /** Repeat off draws the phone's line through the loop, in the resting colour, and draws it out again. */
    @Test
    fun should_strikeTheRepeatKeyThrough_when_repeatIsOff() {
        playMode = PlayMode.RepeatAll
        show(960)
        assertFalse("repeat all: no line", struck())
        playMode = PlayMode.RepeatOff
        frames(600)
        assertTrue("repeat off: struck through", struck())
        rule.onNodeWithTag(DesktopBarTags.REPEAT).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Repeat off"))
        save("bar-v3f-repeat-off-dark-960")
        playMode = PlayMode.RepeatOne
        frames(600)
        assertFalse("repeat one: the line is gone", struck())
    }

    /** Whether the repeat key has ink 7.5dp down and right of its centre: past the loop, only the line is there. */
    private fun struck(): Boolean {
        val px = rule.onNodeWithTag(DesktopBarTags.REPEAT).captureToImage().toPixelMap()
        val at = (px.width * (0.5f + 7.5f / 32f)).toInt()
        val behind = px[px.width / 2, 2]
        return abs(px[at, at].luminance() - behind.luminance()) > 0.1f
    }

    // ------------------------------------------------------------------------------------ renders

    @Test fun rendersDark1280() = renders(1280, "dark")

    @Config(qualifiers = "w1280dp-h800dp-notnight-hdpi")
    @Test fun rendersLight1280() = renders(1280, "light")

    @Test fun rendersDark1000() = renders(1000, "dark")

    @Config(qualifiers = "w1280dp-h800dp-notnight-hdpi")
    @Test fun rendersLight1000() = renders(1000, "light")

    /** Idle playing and paused, the ring held, the hold in the bar at 8.6, and back over the clear button. */
    private fun renders(widthDp: Int, theme: String) {
        if (out == null) return
        rating = 9.2f
        show(widthDp)
        save("bar-v3f-idle-playing-$theme-$widthDp")
        playing = false
        frames(1_200)
        save("bar-v3f-paused-$theme-$widthDp")
        playing = true
        frames(1_200)
        val mouse = mouse()
        mouse.hold()
        save("bar-v3f-ring-held-$theme-$widthDp")
        mouse.moveTo(inBar86)
        save("bar-v3f-long-press-rate-8.6-$theme-$widthDp")
        mouse.moveTo(onRing)
        save("bar-v3f-pointer-over-clear-$theme-$widthDp")
        mouse.moveTo(faraway)
        mouse.release()
        panelOpen = true
        frames(800)
        save("bar-v3f-panel-open-$theme-$widthDp")
    }

    private fun save(name: String) {
        val dir = out ?: return
        dir.mkdirs()
        val bitmap = rule.onNodeWithTag(HARNESS).captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val RING_HINT = "Long-press the ring, then drag up into the bar to rate"
        const val HARNESS = "harness"
        const val HarnessHeight = 340
    }
}
