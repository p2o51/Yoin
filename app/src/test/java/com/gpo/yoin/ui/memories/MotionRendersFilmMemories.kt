package com.gpo.yoin.ui.memories

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.golden.rootBitmap
import com.gpo.yoin.testutil.TestLifecycleOwner
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.home.LocalMemoryBubbleChainChance
import com.gpo.yoin.ui.home.LocalMemoryBubbleChatterDwellMs
import com.gpo.yoin.ui.home.LocalMemoryBubbleIdleMs
import com.gpo.yoin.ui.home.MemoryBubbleController
import com.gpo.yoin.ui.home.MemoryBubbleOverlay
import com.gpo.yoin.ui.home.MemoryBubbleSprings
import com.gpo.yoin.ui.home.memoryBubbleFreeSpan
import com.gpo.yoin.ui.home.memoryBubblePage
import com.gpo.yoin.ui.home.memoryBubbleTitle
import com.gpo.yoin.ui.home.settle
import com.gpo.yoin.ui.memories.MemoryDeckDirection.Backward
import com.gpo.yoin.ui.memories.MemoryDeckDirection.Forward
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.tips.InMemoryTipReadStore
import com.gpo.yoin.ui.tips.LocalTipReadStore
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of Memories' deck turn, the pull past a deck's end and Home's bubble folding back, as frame
 * sequences (not a check: skipped unless YOIN_RENDER_OUT names a folder). Every 2nd 60 Hz frame (every one
 * where the bar text rides a turn), a folder per spot: `<YOIN_RENDER_OUT>/<spot>/<spot>-NN.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*MotionRendersFilmMemories'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h800dp-notnight-mdpi")
class MotionRendersFilmMemories {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("MotionFilmMemories")

    @Test fun deckForward() = deck("deck-forward") { turn(1, Forward) }

    @Test fun deckBackward() = deck("deck-backward") { turn(1, Backward) }

    @Test fun deckDiary() = deck("deck-diary", diaryOpen = true, everyFrame = true) { turn(1, Forward) }

    @Test fun deckDiaryBackward() =
        deck("deck-diary-backward", diaryOpen = true, everyFrame = true) { turn(1, Backward) }

    @Test fun deckReduced() = deck("deck-reduced", reduced = true) { turn(1, Forward) }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-notnight-mdpi")
    fun deckSpread() = deck("deck-spread", MemoriesDeckStage(1280, 800), everyFrame = true) { turn(1, Forward) }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-notnight-mdpi")
    fun deckSpreadBackward() =
        deck("deck-spread-backward", MemoriesDeckStage(1280, 800), everyFrame = true) { turn(1, Backward) }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-notnight-mdpi")
    fun deckMedium() = deck("deck-medium", MemoriesDeckStage(800, 1280)) { turn(1, Forward) }

    /** Turned back when the first turn is half-way. */
    @Test
    fun deckInterrupted() {
        val shots = shots("deck-interrupted")
        val stage = open(MemoriesDeckStage(400, 800))
        shots.take()
        rule.runOnIdle { stage.turn(1, Forward) }
        shots.frames(3)
        rule.runOnIdle { stage.turn(2, Backward) }
        shots.frames(18)
    }

    /** Pulled past the last card and let go short of the trigger. */
    @Test
    fun pullReleased() {
        val shots = shots("pull-released")
        open(MemoriesDeckStage(400, 800))
        shots.take()
        press()
        repeat(4) {
            pull()
            shots.take()
        }
        rule.onRoot().performTouchInput {
            advanceEventTime(300)
            move()
            up()
        }
        shots.frames(14)
    }

    /** Pulled to the trigger, the next deck there two frames later. */
    @Test
    fun pullTurns() {
        val shots = shots("pull-turns")
        val stage = open(MemoriesDeckStage(400, 800))
        shots.take()
        press()
        while (rule.runOnIdle { stage.asked.isEmpty() }) {
            pull()
            shots.take()
        }
        shots.frames(1)
        rule.runOnIdle { stage.turn(1, Forward) }
        shots.frames(18)
    }

    /** The arriving deck flicked on to its next card while it still slides in. */
    @Test
    fun deckSwiped() {
        val shots = shots("deck-swiped")
        val stage = open(MemoriesDeckStage(400, 800))
        shots.take()
        rule.runOnIdle { stage.turn(1, Forward) }
        shots.frames(4, step = 1)
        press()
        repeat(4) {
            pull(-30f)
            shots.take()
        }
        rule.onRoot().performTouchInput { up() }
        shots.frames(24, step = 1)
    }

    /** Asked for, then half-way back to the card before when the next deck comes. */
    @Test
    fun deckBetweenPages() = betweenPages("deck-between-pages", Forward)

    @Test
    fun deckBetweenPagesBackward() = betweenPages("deck-between-pages-backward", Backward)

    private fun betweenPages(spot: String, direction: MemoryDeckDirection) {
        val shots = shots(spot)
        val stage = open(MemoriesDeckStage(400, 800))
        val sign = if (direction == Forward) 1f else -1f
        if (direction == Backward) {
            press(right = true)
            repeat(6) { pull(30f) }
            rule.onRoot().performTouchInput { up() }
            repeat(60) { rule.mainClock.advanceTimeByFrame() }
        }
        press(right = direction == Backward)
        while (rule.runOnIdle { stage.asked.isEmpty() }) pull(-sign * 12f)
        repeat(10) { pull(sign * 20f) }
        shots.take()
        rule.onRoot().performTouchInput { up() }
        shots.frames(3, step = 1)
        rule.runOnIdle { stage.turn(1, direction) }
        shots.frames(32, step = 1)
    }

    @Test fun bubbleTuck() = bubble("bubble-tuck", backAfter = null)

    @Test fun bubbleCalledBack() = bubble("bubble-called-back", backAfter = 6)

    @Test fun bubbleOpens() = bubble("bubble-opens", backAfter = null, opens = true)

    private fun deck(
        spot: String,
        stage: MemoriesDeckStage = MemoriesDeckStage(400, 800),
        diaryOpen: Boolean = false,
        reduced: Boolean = false,
        everyFrame: Boolean = false,
        change: MemoriesDeckStage.() -> Unit,
    ) {
        val shots = shots(spot)
        open(stage, diaryOpen, reduced)
        shots.take()
        rule.runOnIdle { stage.change() }
        if (everyFrame) shots.frames(32, step = 1) else shots.frames(18)
    }

    private fun open(stage: MemoriesDeckStage, diaryOpen: Boolean = false, reduced: Boolean = false): MemoriesDeckStage {
        rule.mainClock.autoAdvance = false
        rule.setContent { stage.Content(diaryOpen, reduced) }
        repeat(30) { rule.mainClock.advanceTimeByFrame() }
        return stage
    }

    private fun press(right: Boolean = false) = rule.onRoot().performTouchInput {
        down(Offset(width * (if (right) 0.2f else 0.8f), height * 0.4f))
        moveBy(Offset(if (right) 24f else -24f, 0f))
    }

    private fun pull(dx: Float = -12f) {
        rule.onRoot().performTouchInput { moveBy(Offset(dx, 0f)) }
        rule.mainClock.advanceTimeByFrame()
    }

    /** A bubble folding back beside the title, as a tip does; spoken again [backAfter] shots in. */
    private fun bubble(spot: String, backAfter: Int?, opens: Boolean = false) {
        val shots = shots(spot)
        val controller = MemoryBubbleController()
        val owner = TestLifecycleOwner(Lifecycle.State.RESUMED)
        var speaking by mutableStateOf<Boolean?>(null)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 400, heightDp = 200) {
                    Box(Modifier.fillMaxWidth().height(200.dp).background(MaterialTheme.colorScheme.surface)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .memoryBubblePage(controller)
                                .padding(start = 16.dp, top = 40.dp, end = 64.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Home",
                                style = MaterialTheme.typography.headlineLarge,
                                modifier = Modifier.memoryBubbleTitle(controller),
                            )
                            Box(Modifier.weight(1f).height(48.dp).memoryBubbleFreeSpan(controller))
                        }
                        // a tip: the kind that folds back; it stays out until the test calls it in
                        CompositionLocalProvider(
                            LocalLifecycleOwner provides owner,
                            LocalWindowInfo provides FocusedWindow,
                            LocalTipReadStore provides InMemoryTipReadStore(),
                            LocalMemoryBubbleIdleMs provides 100L,
                            LocalMemoryBubbleChatterDwellMs provides 600_000L,
                            LocalMemoryBubbleChainChance provides 0f,
                        ) {
                            MemoryBubbleOverlay(
                                pill = null,
                                controller = controller,
                                hintProgress = { 0f },
                                revealProgress = { 1f },
                                scrolledPx = { 0f },
                                covered = false,
                                extractBackdropColors = false,
                                onOpenMemoryFocus = {},
                                onNavigateToMemories = {},
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
                val springs = MemoryBubbleSprings(
                    out = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive),
                    back = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Standard),
                    fly = YoinMotion.slowSpatialSpec(role = YoinMotionRole.Standard),
                    title = YoinMotion.fastEffectsSpec(),
                )
                LaunchedEffect(speaking) {
                    val speaks = speaking ?: return@LaunchedEffect
                    controller.settle(speaking = speaks, reduced = false, springs = springs, flyHome = false)
                }
            }
        }
        repeat(300) { rule.mainClock.advanceTimeByFrame() }
        if (opens) {
            speaking = false
            Snapshot.sendApplyNotifications()
            repeat(120) { rule.mainClock.advanceTimeByFrame() }
            speaking = true
            Snapshot.sendApplyNotifications()
            // the mark blooms and stands beside the title most of its beat
            repeat(50) { rule.mainClock.advanceTimeByFrame() }
            shots.frames(40, step = 1)
            return
        }
        shots.take()
        speaking = false
        shots.frames(backAfter ?: 14)
        if (backAfter != null) {
            speaking = true
            shots.frames(30)
        }
    }

    private object FocusedWindow : WindowInfo {
        override val isWindowFocused = true
    }

    private fun shots(spot: String): Shots {
        assumeTrue("YOIN_RENDER_OUT not set", out != null)
        return Shots(spot)
    }

    private inner class Shots(private val spot: String) {
        private var index = 0

        fun take() {
            val name = "%s-%02d.png".format(spot, index++)
            Goldens.saveRender(rule.rootBitmap(), File(File(out, spot), name), golden = null)
        }

        /** [count] shots, [step] frames apart. */
        fun frames(count: Int, step: Int = 2) = repeat(count) {
            repeat(step) { rule.mainClock.advanceTimeByFrame() }
            take()
        }
    }
}
