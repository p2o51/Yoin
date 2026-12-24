package com.gpo.yoin.ui.nowplaying

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.model.LyricCredit
import com.gpo.yoin.data.model.LyricCreditRole
import com.gpo.yoin.data.model.LyricCredits
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.LyricsDisplay
import com.gpo.yoin.ui.component.RatingClearTarget
import com.gpo.yoin.ui.component.SongInfoDisplay
import com.gpo.yoin.ui.component.SwipePillAction
import com.gpo.yoin.ui.component.SwipePillFrame
import com.gpo.yoin.ui.component.SwipePillState
import com.gpo.yoin.ui.component.YoinSnackbarHost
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
 * Review renders of the player's smaller parts in motion, every frame of each move until it rests (not a check: skipped
 * unless YOIN_RENDER_OUT names a folder). Files are `<YOIN_RENDER_OUT>/<spot>/<spot>-<NN>.png`; 00 is the rest
 * before the move.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*MotionRendersPlayerParts'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w400dp-h640dp-notnight-mdpi")
class MotionRendersPlayerParts {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("MotionPlayerParts")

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

    /** The rest, then [act], then every frame until six in a row are the same. */
    private fun film(spot: String, max: Int = 60, act: () -> Unit) {
        val dir = File(out!!, spot).apply { mkdirs() }
        fun save(index: Int, bitmap: Bitmap) = Goldens.saveRender(bitmap, File(dir, "%s-%02d.png".format(spot, index)), null)
        var last = shot()
        save(0, last)
        act()
        var same = 0
        for (index in 1..max) {
            if (step in 0 until 30) {
                step++
                rule.onNodeWithTag(RowTag).performTouchInput { moveBy(Offset(9f, 0f)) }
            }
            run(16)
            // The first capture of a frame can still draw a layer as it was: the second is the frame.
            shot()
            val now = shot()
            save(index, now)
            same = if (now.sameAs(last)) same + 1 else 0
            last = now
            if (same == 6) return
        }
    }

    @Test
    fun lyricsLine() {
        val lines = listOf("Hold on to the light", "Carry me home", "Let them drift", "Stay a while", "Until the morning")
        var position by mutableLongStateOf(5_100L)
        show {
            LyricsDisplay(
                lyrics = lines.mapIndexed { i, text -> LyricLine(startMs = i * 5_000L, text = text) },
                positionMs = { position },
                modifier = Modifier.align(Alignment.Center).width(320.dp).height(180.dp),
            )
        }
        film("lyrics-line") { position = 10_100L }
        film("lyrics-line-back") { position = 5_100L }
    }

    @Test
    fun askWords() {
        var state by mutableStateOf<AskBarState>(AskBarState.Idle)
        show {
            AskGeminiBar(
                askState = state,
                onSubmit = { _, _ -> },
                onFocus = {},
                onCollapseRequest = {},
                onDismissError = {},
                attachable = AskAttachment.entries.toSet(),
                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
            )
        }
        film("ask-words-open") { state = AskBarState.Focused }
        film("ask-words-close") { state = AskBarState.Idle }
    }

    @Test
    fun pillsPressed() {
        show {
            BottomPills(
                onQueueClick = {},
                onDevicesClick = {},
                onWriteClick = {},
                modifier = Modifier.align(Alignment.Center).padding(16.dp),
            )
        }
        val devices = rule.onNodeWithText("Devices", useUnmergedTree = true)
        film("pills-press", max = 24) { devices.performTouchInput { down(center) } }
        film("pills-release", max = 30) { devices.performTouchInput { up() } }
    }

    @Test
    fun swipeLabel() {
        val swipe = SwipePillState()
        show {
            val colors = MaterialTheme.colorScheme
            SwipePillFrame(
                swipe = swipe,
                toStart = null,
                toEnd = SwipePillAction(
                    icon = YoinSymbols.Close,
                    armedIcon = YoinSymbols.Close,
                    label = "Play next",
                    doneLabel = "Playing next",
                    container = colors.surfaceContainerHigh,
                    onContainer = colors.onSurfaceVariant,
                    armedContainer = colors.primaryContainer,
                    onArmedContainer = colors.onPrimaryContainer,
                    onCommit = {},
                ),
                modifier = Modifier.align(Alignment.Center),
            ) { _, _ ->
                Text("Cove", Modifier.fillMaxWidth().height(64.dp).background(colors.surface).testTag(RowTag))
            }
        }
        rule.onNodeWithTag(RowTag).performTouchInput { down(Offset(20f, centerY)) }
        film("swipe-label", max = 45) { step = 0 }
    }

    /** Frames of the pull that [film] has moved the finger through. */
    private var step = -1

    @Test
    fun ratingClears() {
        var stored by mutableStateOf<Float?>(3f)
        val target = RatingClearTarget()
        show {
            Column(Modifier.align(Alignment.Center).width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                NowPlayingRatingBar(
                    songId = "s0",
                    rating = stored,
                    onRatingCommit = {},
                    clear = target,
                    onRatingClear = { stored = null },
                    modifier = Modifier.height(240.dp).testTag(RowTag),
                )
                Spacer(Modifier.height(12.dp))
                RatingClearSlot(target = target, starred = true) {
                    Box(Modifier.size(44.dp)) { FavoriteButton(isStarred = true, onClick = {}) }
                }
            }
        }
        val bar = rule.onNodeWithTag(RowTag)
        film("rate-heart-to-bin", max = 40) {
            bar.performTouchInput {
                down(center)
                moveBy(Offset(0f, 30f))
            }
        }
        bar.performTouchInput { moveBy(Offset(0f, 120f)) }
        film("rate-clear", max = 60) { bar.performTouchInput { up() } }
    }

    @Test
    fun aboutStatus() {
        var about by mutableStateOf<AboutUiState>(AboutUiState.Idle)
        show {
            SongInfoDisplay(
                aboutUiState = about,
                onRetry = {},
                credits = LyricCredits(
                    roles = listOf(
                        LyricCredit("Composer", "Mira Kade", LyricCreditRole.Composer),
                        LyricCredit("Guitar", "Kiri Ono"),
                        LyricCredit("Mixing", "Lin Chuan"),
                    ),
                ),
                modifier = Modifier.fillMaxWidth().height(400.dp).padding(16.dp),
            )
        }
        film("about-status") { about = AboutUiState.ApiKeyMissing }
    }

    @Test
    fun snackbar() {
        val host = SnackbarHostState()
        var said by mutableStateOf(false)
        show {
            Text("Under it", Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp))
            LaunchedEffect(said) { if (said) host.showSnackbar("Added to your queue", duration = SnackbarDuration.Indefinite) }
            YoinSnackbarHost(host, Modifier.align(Alignment.BottomCenter).padding(16.dp))
        }
        film("snackbar", max = 30) { said = true }
    }

    private companion object {
        const val PageTag = "page"
        const val RowTag = "row"
    }
}
