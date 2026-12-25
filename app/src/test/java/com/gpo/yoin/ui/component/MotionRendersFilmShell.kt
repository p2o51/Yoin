package com.gpo.yoin.ui.component

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.desktop.DesktopTitleRow
import com.gpo.yoin.ui.desktop.DesktopTitleRowState
import com.gpo.yoin.ui.experience.EdgeSplitSegments
import com.gpo.yoin.ui.experience.EdgeSplitSide
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.navigation.YoinSection
import com.gpo.yoin.ui.settings.ScreenCornerControl
import com.gpo.yoin.ui.settings.ScreenCornersPageContent
import com.gpo.yoin.ui.theme.ScreenCorners
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review frames of the shell's small movements (not a check: skipped unless YOIN_RENDER_OUT names a folder): a row
 * let go in a reorder list, the screen corner's page, bar and line, the Home and Library icons filling as they are
 * chosen, and the library button's signs. Every second frame until it is still, one folder per spot:
 * `<YOIN_RENDER_OUT>/<spot>/<spot>-<NN>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*MotionRendersFilmShell'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MotionRendersFilmShell {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("FilmShell")

    @After
    fun forgetTheCorner() = ScreenCorners.select(RuntimeEnvironment.getApplication(), null)

    // Reorder list

    private var order by mutableStateOf(listOf("QQ Music", "NetEase", "LRCLIB", "Musixmatch"))

    private fun reorderList() = open {
        Box(Modifier.fillMaxSize().padding(16.dp)) {
            ReorderColumn(
                keys = order,
                onMove = { from, to -> order = order.toMutableList().apply { add(to, removeAt(from)) } },
            ) { index, lifted, modifier, handleModifier ->
                ReorderSegment(index == 0, index == order.lastIndex, lifted, modifier) {
                    Row(Modifier.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(handleModifier.size(60.dp).testTag(order[index]), Alignment.Center) {
                            Icon(YoinSymbols.DragHandle, null, Modifier.size(24.dp))
                        }
                        Text(order[index], style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }

    private fun Shots.dragDown(key: String, moves: Int) {
        rule.onNodeWithTag(key).performTouchInput { down(center) }
        repeat(moves) {
            rule.onNodeWithTag(key).performTouchInput { moveBy(Offset(0f, 6f)) }
            rule.mainClock.advanceTimeByFrame()
            if (it % 2 == 1) shoot()
        }
    }

    @Config(qualifiers = "w400dp-h290dp-notnight-mdpi")
    @Test fun reorderDrop() {
        val shots = shots("reorder-drop")
        reorderList()
        shots.dragDown("QQ Music", 17)
        rule.onNodeWithTag("QQ Music").performTouchInput { up() }
        shots.untilStill()
    }

    @Config(qualifiers = "w400dp-h290dp-notnight-mdpi")
    @Test fun reorderGrabbedAgain() {
        val shots = shots("reorder-grabbed-again")
        reorderList()
        shots.dragDown("QQ Music", 17)
        rule.onNodeWithTag("QQ Music").performTouchInput { up() }
        shots.frames(1)
        // The row it just passed, still on its way up; then the first one again.
        shots.dragDown("NetEase", 8)
        rule.onNodeWithTag("NetEase").performTouchInput { up() }
        shots.frames(1)
        shots.dragDown("QQ Music", 8)
        rule.onNodeWithTag("QQ Music").performTouchInput { up() }
        shots.untilStill()
    }

    // Screen corners

    private var corner by mutableFloatStateOf(12f)
    private var following by mutableStateOf(false)

    private fun cornersPage() = open {
        ScreenCornersPageContent(
            value = corner,
            following = following,
            reported = 48f,
            onValueChange = {
                following = false
                corner = it
            },
            onInteractionChange = {},
            onFollow = {
                following = true
                corner = 48f
            },
            onBackClick = {},
            examplesPlaying = false,
            barModifier = Modifier.testTag("bar"),
        )
    }

    private fun bar(): SemanticsNodeInteraction = rule.onNodeWithTag("bar")

    private fun SemanticsNodeInteraction.tapDp(dp: Float) = performTouchInput {
        down(Offset(height / 2f + (width - height) * dp / 64f, height / 2f))
        up()
    }

    @Config(qualifiers = "w400dp-h500dp-notnight-mdpi")
    @Test fun cornersTap() {
        val shots = shots("corners-tap")
        cornersPage()
        shots.shoot()
        bar().tapDp(40f)
        shots.untilStill()
    }

    @Config(qualifiers = "w400dp-h500dp-notnight-mdpi")
    @Test fun cornersMatchScreenThenATapHalfWay() {
        val shots = shots("corners-match-interrupted")
        cornersPage()
        shots.shoot()
        rule.onNodeWithText("Match screen").performClick()
        shots.frames(3)
        bar().tapDp(4f)
        shots.untilStill()
    }

    @Config(qualifiers = "w400dp-h500dp-notnight-mdpi")
    @Test fun cornersDrag() {
        val shots = shots("corners-drag")
        cornersPage()
        bar().performTouchInput { down(Offset(width * 0.45f, height / 2f)) }
        repeat(30) {
            bar().performTouchInput { moveBy(Offset(if (it < 20) 5f else 1f, 0f)) }
            rule.mainClock.advanceTimeByFrame()
            if (it % 2 == 1) shots.shoot()
        }
        bar().performTouchInput { up() }
        shots.untilStill()
    }

    @Config(qualifiers = "w400dp-h500dp-notnight-mdpi")
    @Test fun landingCornerLine() {
        val shots = shots("landing-corner-line")
        ScreenCorners.select(RuntimeEnvironment.getApplication(), 12.dp)
        open {
            Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) { ScreenCornerControl() }
        }
        shots.shoot()
        rule.onNodeWithTag("landing").tapBarAt(56f)
        shots.frames(14)
    }

    /** The landing's bar has no tag of its own: it sits in the middle of the window, between the row and the hint. */
    private fun SemanticsNodeInteraction.tapBarAt(dp: Float) = performTouchInput {
        val inset = 24f
        val knob = 56f
        val bar = width - inset * 2
        down(Offset(inset + knob / 2f + (bar - knob) * dp / 64f, height / 2f))
        up()
    }

    // Home / Library

    private var section by mutableStateOf(YoinSection.HOME)

    @Composable
    private fun BottomBar() {
        Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
            YoinButtonGroup(
                selectedSection = section,
                currentTrackId = "subsonic:1",
                currentTrackTitle = "Lantern",
                currentTrackArtist = "The Meridians",
                currentTrackCoverArtUrl = null,
                isPlaybackReady = true,
                connectionErrorMessage = null,
                onHomeClick = {},
                onNowPlayingClick = {},
                onLibraryClick = {},
            )
        }
    }

    @Config(qualifiers = "w400dp-h110dp-notnight-xhdpi")
    @Test fun navFill() {
        val shots = shots("nav-fill")
        open { BottomBar() }
        shots.shoot()
        set { section = YoinSection.LIBRARY }
        shots.untilStill()
    }

    @Config(qualifiers = "w400dp-h110dp-notnight-xhdpi")
    @Test fun navFillTurnedBack() {
        val shots = shots("nav-fill-interrupted")
        open { BottomBar() }
        set { section = YoinSection.LIBRARY }
        shots.frames(3)
        set { section = YoinSection.HOME }
        shots.untilStill()
    }

    @Config(qualifiers = "w400dp-h110dp-notnight-xhdpi")
    @Test fun navFillReducedMotion() {
        val shots = shots("nav-fill-reduced")
        open(MotionProfile.AdaptiveReduced) { BottomBar() }
        shots.shoot()
        set { section = YoinSection.LIBRARY }
        shots.untilStill()
    }

    @Config(qualifiers = "w120dp-h400dp-notnight-xhdpi")
    @Test fun navFillEdge() {
        val shots = shots("nav-fill-edge")
        open {
            YoinEdgeSplitGroup(
                selectedSection = section,
                currentTrackId = null,
                currentTrackTitle = null,
                currentTrackArtist = null,
                currentTrackCoverArtUrl = null,
                connectionErrorMessage = null,
                onHomeClick = {},
                onNowPlayingClick = {},
                onLibraryClick = {},
                segmentsOverride = EdgeSplitSegments(
                    upperTop = 12.dp,
                    upperBottom = 182.dp,
                    lowerTop = 210.dp,
                    lowerBottom = 380.dp,
                    hasLeftCutout = true,
                ),
                sideOverride = EdgeSplitSide.Left,
            )
        }
        shots.shoot()
        set { section = YoinSection.LIBRARY }
        shots.untilStill()
    }

    @Config(qualifiers = "w800dp-h56dp-notnight-xhdpi")
    @Test fun navFillTitleRow() {
        val shots = shots("nav-fill-title-row")
        open {
            DesktopTitleRow(
                state = DesktopTitleRowState(
                    canGoBack = false,
                    canGoForward = false,
                    homeSelected = section == YoinSection.HOME,
                    librarySelected = section == YoinSection.LIBRARY,
                    greeting = null,
                ),
                onBack = {},
                onForward = {},
                onHome = {},
                onLibrary = {},
                onSearch = {},
                onShortcuts = {},
                onSettings = {},
                account = {},
            )
        }
        shots.shoot()
        set { section = YoinSection.LIBRARY }
        shots.untilStill()
    }

    // The library button

    private var working by mutableStateOf(false)
    private var membership by mutableStateOf(LibraryMembership.NotAdded)

    private fun libraryButton() = open {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            TrackLibraryButton(membership, onClick = {}, isWorking = working)
        }
    }

    @Config(qualifiers = "w64dp-h64dp-notnight-xxhdpi")
    @Test fun libraryAdd() {
        val shots = shots("library-add")
        libraryButton()
        shots.shoot()
        set { working = true }
        shots.frames(12)
        set {
            working = false
            membership = LibraryMembership.Added
        }
        shots.untilStill()
    }

    @Config(qualifiers = "w64dp-h64dp-notnight-xxhdpi")
    @Test fun libraryAddQuickAnswer() {
        val shots = shots("library-add-quick")
        libraryButton()
        shots.shoot()
        set { working = true }
        shots.frames(2)
        set {
            working = false
            membership = LibraryMembership.Added
        }
        shots.untilStill()
    }

    private fun open(profile: MotionProfile = MotionProfile.Full, content: @Composable () -> Unit) {
        rule.setContent {
            YoinTheme {
                CompositionLocalProvider(LocalMotionProfile provides profile) {
                    ProvidePreviewWindow(widthDp = 400, heightDp = 500) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer).testTag("landing")) {
                            content()
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
    }

    private fun set(change: () -> Unit) = rule.runOnIdle(change)

    private fun shots(spot: String): Shots {
        assumeTrue("YOIN_RENDER_OUT not set (or not a golden run)", out != null)
        return Shots(File(out!!, spot).also { it.mkdirs() }, spot)
    }

    private inner class Shots(private val dir: File, private val spot: String) {
        private var index = 0

        fun shoot(): Bitmap {
            val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
            Goldens.saveRender(bitmap, File(dir, "%s-%02d.png".format(spot, index++)), golden = null)
            return bitmap
        }

        fun frames(count: Int) = repeat(count) {
            repeat(2) { rule.mainClock.advanceTimeByFrame() }
            shoot()
        }

        /** Until three frames in a row are the same (40 at most). */
        fun untilStill() {
            var last: Bitmap? = null
            var same = 0
            repeat(40) {
                repeat(2) { rule.mainClock.advanceTimeByFrame() }
                val now = shoot()
                same = if (last?.sameAs(now) == true) same + 1 else 0
                if (same == 3) return
                last = now
            }
        }
    }
}
