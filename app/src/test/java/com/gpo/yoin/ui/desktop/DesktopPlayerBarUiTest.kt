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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.component.YoinSnackbarHost
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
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
 * The playback bar, bar v3e (YOI-18): the hold-to-rate gesture driven by a finger and by a mouse —
 * rate, clear + Undo, cancel, an unrated song, a click that likes — the heart that never moves, and
 * the play key's pill / circle. With YOIN_RENDER_OUT set it also writes PNGs of each state, light
 * and dark, at 1280 and 1000dp windows (`bar-v3e-<state>-<theme>-<width>.png`).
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
    private val rated = mutableListOf<Float>()
    private var likes = 0
    private var clears = 0

    /** The bar at the bottom of a window [widthDp] wide, a page room above it; a clear offers Undo. */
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
                                    ),
                                    positionMs = { 36_000L },
                                    bufferedMs = { 120_000L },
                                    tools = DesktopBarTools(panelOpen = panelOpen, playMode = PlayMode.RepeatAll),
                                    volume = DesktopVolume(level = 0.64f),
                                    actions = DesktopBarActions(
                                        onTogglePlayPause = { playing = !playing },
                                        onToggleFavorite = {
                                            likes++
                                            liked = !liked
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
                                        onTogglePanel = { panelOpen = !panelOpen },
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

    private fun heart(): SemanticsNodeInteraction = rule.onNodeWithTag(DesktopBarTags.HEART)

    private fun heartBounds(): Rect = heart().getBoundsInRoot().let { Rect(it.left.value, it.top.value, it.right.value, it.bottom.value) }

    private fun assertHeartAt(before: Rect, what: String) {
        val now = heartBounds()
        assertTrue(
            "$what: the heart moved ($before → $now)",
            abs(now.left - before.left) < 0.5f && abs(now.top - before.top) < 0.5f && abs(now.width - before.width) < 0.5f,
        )
    }

    /** dp from the heart's top-left corner → px in the heart node's own coordinates. */
    private fun at(x: Float, y: Float): Offset = with(rule.density) { Offset(x.dp.toPx(), y.dp.toPx()) }

    private val inBar86 get() = at(DesktopRateGeometry.HEART / 2 + 16f, DesktopRateGeometry.BAR_BOTTOM - 0.86f * DesktopRateGeometry.BAR_HEIGHT)
    private val onRing get() = at(DesktopRateGeometry.HEART / 2 + 3f, DesktopRateGeometry.RING_TOP + DesktopRateGeometry.RING / 2 + 3f)
    private val faraway get() = at(-220f, -60f)

    private fun rateLabel(): String? = runCatching {
        rule.onNodeWithTag(DesktopBarTags.RATE_LABEL).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].first()
    }.getOrNull()

    private fun rateBarShown(): Boolean = runCatching { rule.onNodeWithTag(DesktopBarTags.RATE_BAR).fetchSemanticsNode() }.isSuccess

    // A pointer, finger or mouse, held on the heart and moved to dp offsets from its corner.
    private interface Pointer {
        fun hold()
        fun moveTo(offset: Offset)
        fun release()
        fun click()
    }

    private val finger = object : Pointer {
        override fun hold() {
            heart().performTouchInput { down(center) }
            frames(DesktopRateGeometry.HOLD_MS + 150)
        }

        override fun moveTo(offset: Offset) {
            heart().performTouchInput { moveTo(offset) }
            frames(500)
        }

        override fun release() {
            heart().performTouchInput { up() }
            frames(600)
        }

        override fun click() {
            heart().performTouchInput {
                down(center)
                up()
            }
            frames(600)
        }
    }

    private val mouse = object : Pointer {
        override fun hold() {
            heart().performMouseInput {
                moveTo(center)
                press()
            }
            frames(DesktopRateGeometry.HOLD_MS + 150)
        }

        override fun moveTo(offset: Offset) {
            heart().performMouseInput { moveTo(offset) }
            frames(500)
        }

        override fun release() {
            heart().performMouseInput { release() }
            frames(600)
        }

        override fun click() {
            heart().performMouseInput {
                moveTo(center)
                press()
                release()
            }
            frames(600)
        }
    }

    // ------------------------------------------------------------------------------------ the hold

    private fun rateIntoTheBar(pointer: Pointer, name: String) {
        rating = 9.2f
        show()
        val before = heartBounds()
        pointer.hold()
        assertHeartAt(before, "held")
        assertTrue("the bar rose", rateBarShown())
        assertEquals("Drag up to rate", rateLabel())
        pointer.moveTo(inBar86)
        assertHeartAt(before, "dragging")
        assertEquals("Release to rate", rateLabel())
        save("bar-v3e-long-press-rate-8.6-$name")
        assertTrue("nothing written until release", rated.isEmpty())
        pointer.release()
        // The heart's press scale must not skew the drag: 8.6, not 10.
        assertEquals(listOf(8.6f), rated)
        assertEquals("a hold doesn't like", 0, likes)
        assertFalse("the bar went away", rateBarShown())
        assertHeartAt(before, "after")
    }

    @Test
    fun should_rateTheScoreUnderTheFinger_when_theHeartIsHeldAndDraggedUp() = rateIntoTheBar(finger, "touch")

    @Test
    fun should_rateTheScoreUnderTheMouse_when_theHeartIsHeldAndDraggedUp() = rateIntoTheBar(mouse, "mouse")

    private fun clearAndUndo(pointer: Pointer, name: String) {
        rating = 8.6f
        show()
        val before = heartBounds()
        pointer.hold()
        pointer.moveTo(onRing)
        assertEquals("Release to clear", rateLabel())
        assertHeartAt(before, "over clear")
        save("bar-v3e-pointer-over-clear-$name")
        pointer.release()
        assertEquals(1, clears)
        assertNull(rating)
        assertTrue(rated.isEmpty())
        frames(800)
        save("bar-v3e-cleared-undo-$name")
        rule.onNodeWithText("Undo").performClick()
        frames(800)
        assertEquals(8.6f, rating)
        assertHeartAt(before, "after undo")
    }

    @Test
    fun should_clearWithUndo_when_theFingerLiftsOnTheMorphedRing() = clearAndUndo(finger, "touch")

    @Test
    fun should_clearWithUndo_when_theMouseIsReleasedOnTheMorphedRing() = clearAndUndo(mouse, "mouse")

    @Test
    fun should_dropUndo_when_fiveSecondsPass() {
        rating = 8.6f
        show()
        finger.hold()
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
        for (pointer in listOf(finger, mouse)) {
            pointer.hold()
            pointer.moveTo(at(14f, DesktopRateGeometry.BAR_BOTTOM - 0.3f * DesktopRateGeometry.BAR_HEIGHT))
            pointer.moveTo(faraway)
            assertEquals("Drag up to rate", rateLabel())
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
        save("bar-v3e-idle-unrated")
        finger.hold()
        finger.moveTo(onRing)
        // Over the ring: still a ring (nothing to clear), so letting go there cancels.
        assertEquals("Drag up to rate", rateLabel())
        save("bar-v3e-unrated-pointer-on-ring")
        finger.release()
        assertEquals(0, clears)
        assertNull(rating)
        // And it rates from scratch.
        mouse.hold()
        mouse.moveTo(inBar86)
        mouse.release()
        assertEquals(8.6f, rating)
    }

    @Test
    fun should_like_when_theHeartIsClickedOrTapped() {
        liked = false
        show()
        finger.click()
        assertEquals(1, likes)
        assertTrue(liked)
        mouse.click()
        assertEquals(2, likes)
        assertFalse(liked)
        assertTrue(rated.isEmpty())
        assertFalse("no bar on a click", rateBarShown())
    }

    @Test
    fun should_dropTheHold_when_theFingerIsCancelled() {
        rating = 9.2f
        show()
        finger.hold()
        heart().performTouchInput { cancel() }
        frames(600)
        assertFalse(rateBarShown())
        assertTrue(rated.isEmpty())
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

    // ------------------------------------------------------------------------------------ renders

    @Test fun rendersDark1280() = renders(1280, "dark")

    @Config(qualifiers = "w1280dp-h800dp-notnight-hdpi")
    @Test fun rendersLight1280() = renders(1280, "light")

    @Test fun rendersDark1000() = renders(1000, "dark")

    @Config(qualifiers = "w1280dp-h800dp-notnight-hdpi")
    @Test fun rendersLight1000() = renders(1000, "light")

    /** Idle playing and paused, the hold in the bar at 8.6, and over the clear button, at one width. */
    private fun renders(widthDp: Int, theme: String) {
        if (out == null) return
        rating = 9.2f
        show(widthDp)
        save("bar-v3e-idle-playing-$theme-$widthDp")
        playing = false
        frames(1_200)
        save("bar-v3e-paused-$theme-$widthDp")
        playing = true
        frames(1_200)
        mouse.hold()
        mouse.moveTo(inBar86)
        save("bar-v3e-long-press-rate-8.6-$theme-$widthDp")
        mouse.moveTo(onRing)
        save("bar-v3e-pointer-over-clear-$theme-$widthDp")
        mouse.moveTo(faraway)
        mouse.release()
        panelOpen = true
        frames(800)
        save("bar-v3e-panel-open-$theme-$widthDp")
    }

    private fun save(name: String) {
        val dir = out ?: return
        dir.mkdirs()
        val bitmap = rule.onNodeWithTag(HARNESS).captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val HARNESS = "harness"
        const val HarnessHeight = 340
    }
}
