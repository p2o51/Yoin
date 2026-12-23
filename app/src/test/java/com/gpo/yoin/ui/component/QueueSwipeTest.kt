package com.gpo.yoin.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.golden.rootBitmap
import com.gpo.yoin.player.QueueEdit
import com.gpo.yoin.ui.nowplaying.QueueItem
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlin.math.abs
import kotlin.math.sign
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The queue's rows under a finger (YOI-164): pulled to the start they are removed, once their row has folded, and
 * everything else the list does goes on. With YOIN_RENDER_OUT set, also writes the row's states as
 * `<YOIN_RENDER_OUT>/queue-<theme>-<state>.png`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w412dp-h700dp-notnight-xhdpi")
class QueueSwipeTest {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    private var queue by mutableStateOf(
        listOf("Now" to "e0", "Bell" to "e1", "Cove" to "e2", "Dune" to "e3", "Ember" to "e4")
            .map { (title, id) -> song(title, id) },
    )
    private var open by mutableStateOf(true)
    private val removed = mutableListOf<Pair<Int, String>>()
    private val moved = mutableListOf<Pair<Int, Int>>()

    /** Whether the player takes a song out when asked. */
    private var obeys = true

    private fun song(title: String, id: String) =
        QueueItem(songId = "s-$title", title = title, artist = "Ezra Collective", coverArtUrl = null, entryId = id)

    private fun show(direction: LayoutDirection = LayoutDirection.Ltr, edit: QueueEdit = QueueEdit.Full) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
                        if (open) {
                            QueueContent(
                                queue = queue,
                                currentIndex = 0,
                                upcoming = emptyList(),
                                activityContext = ActivityContext.None,
                                isPlaying = false,
                                edit = edit,
                                shuffling = false,
                                onItemClick = {},
                                editor = QueueEditActions(
                                    onMove = { from, to -> moved += from to to },
                                    onRemove = { index, item ->
                                        removed += index to item.title
                                        if (obeys) queue = queue.filterIndexed { i, _ -> i != index }
                                    },
                                    onClearQueued = {},
                                ),
                            )
                        }
                    }
                }
            }
        }
        run(500)
    }

    private fun run(ms: Long) {
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    private fun touch(title: String, block: TouchInjectionScope.() -> Unit) {
        rule.onNodeWithText(title).performTouchInput(block)
        run(50)
    }

    /** Pulls [title]'s row by [share] of the screen's width (negative: to the left), the finger still down. */
    private fun pull(title: String, share: Float) = touch(title) {
        down(center)
        val px = share * 412.dpPx()
        repeat(10) { moveBy(Offset(px / 10f, 0f), delayMillis = 40) }
        // Held still before it is let go: the distance decides, not a fling.
        repeat(5) { move(delayMillis = 40) }
    }

    private fun Int.dpPx() = this * 2f

    private fun top(title: String) = rule.onNodeWithText(title).getUnclippedBoundsInRoot().top.value

    @Test
    fun should_removeAfterTheFold_when_pulledToTheStart() {
        show()
        pull("Cove", -0.6f)
        assertEquals(emptyList<Pair<Int, String>>(), removed)
        touch("Cove") { up() }
        rule.onNodeWithText("Removed").assertIsDisplayed()
        assertEquals(emptyList<Pair<Int, String>>(), removed)
        run(1_500)
        assertEquals(listOf(2 to "Cove"), removed)
        rule.onNodeWithText("Cove").assertDoesNotExist()
        run(3_000)
        assertEquals(1, removed.size)
    }

    @Test
    fun should_springBack_when_letGoBeforeTheLine_orPulledToTheEnd() {
        show()
        pull("Cove", -0.25f)
        touch("Cove") { up() }
        pull("Cove", 0.6f)
        touch("Cove") { up() }
        run(4_000)
        assertEquals(emptyList<Pair<Int, String>>(), removed)
        rule.onNodeWithText("Cove").assertIsDisplayed()
    }

    @Test
    fun should_pullTheOtherWay_when_theLayoutIsRightToLeft() {
        show(LayoutDirection.Rtl)
        val before = rule.onNodeWithText("Cove").getUnclippedBoundsInRoot().left
        pull("Cove", -0.6f)
        assertEquals(before, rule.onNodeWithText("Cove").getUnclippedBoundsInRoot().left)
        touch("Cove") { up() }
        run(1_500)
        assertEquals(emptyList<Pair<Int, String>>(), removed)

        pull("Cove", 0.6f)
        // The row goes with the finger.
        assertTrue(rule.onNodeWithText("Cove").getUnclippedBoundsInRoot().left > before)
        touch("Cove") { up() }
        run(1_500)
        assertEquals(listOf(2 to "Cove"), removed)
    }

    @Test
    fun should_notPull_when_theQueueIsReadOnly() {
        show(edit = QueueEdit.None)
        pull("Cove", -0.6f)
        touch("Cove") { up() }
        run(1_500)
        assertEquals(emptyList<Pair<Int, String>>(), removed)
    }

    @Test
    fun should_removeBoth_when_twoGoQuickly() {
        show()
        pull("Bell", -0.6f)
        touch("Bell") { up() }
        pull("Dune", -0.6f)
        touch("Dune") { up() }
        run(2_000)
        assertEquals(setOf("Bell", "Dune"), removed.map { it.second }.toSet())
        assertEquals(listOf("Now", "Cove", "Ember"), queue.map { it.title })
    }

    @Test
    fun should_comeBackAtRest_when_thePlayerRefuses() {
        obeys = false
        show()
        val place = top("Cove")
        val below = top("Dune")
        pull("Cove", -0.6f)
        touch("Cove") { up() }
        run(1_500)
        assertEquals(1, removed.size)
        assertTrue("the row below moved up", top("Dune") < below)
        run(QueueRemovalAnswerMs + 1_000)
        assertEquals(place, top("Cove"), 0.6f)
        assertEquals(below, top("Dune"), 0.6f)
        rule.onNodeWithText("Cove").assertIsDisplayed()
    }

    @Test
    fun should_moveTheRowsBelowWithTheFoldAlone() {
        show()
        val start = top("Dune")
        pull("Cove", -0.6f)
        touch("Cove") { up() }
        // Only ever up, never past its new place or back.
        var last = start
        repeat(120) {
            run(16)
            val now = top("Dune")
            assertTrue("$now after $last", now <= last + 0.6f && now >= start - 64.6f)
            last = now
        }
        assertEquals(start - 64f, last, 0.6f)
        assertEquals(listOf("Now", "Bell", "Dune", "Ember"), queue.map { it.title })
    }

    @Test
    fun should_stillRemove_when_theSheetClosesMidFold() {
        show()
        pull("Cove", -0.6f)
        touch("Cove") { up() }
        assertEquals(emptyList<Pair<Int, String>>(), removed)
        open = false
        run(50)
        assertEquals(listOf(2 to "Cove"), removed)
    }

    /** Down on [title]'s handle (at the row's end: the row merges its label) and [rows] slots down, still held. */
    private fun holdHandle(title: String, rows: Int) {
        touch(title) { down(Offset(width - 32.dpPx(), centerY)) }
        // One slot at a time, each with its frames: the drag has to survive the row lifting off.
        touch(title) { moveBy(Offset(0f, rows.sign * (viewConfiguration.touchSlop + 1f))) }
        repeat(abs(rows)) { touch(title) { moveBy(Offset(0f, rows.sign * 64.dpPx())) } }
        run(300)
    }

    @Test
    fun should_stillReorder_byTheHandle() {
        show()
        val place = top("Bell")
        holdHandle("Bell", rows = 2)
        assertTrue("the row is in the hand", top("Bell") > place + 120f)
        assertEquals(emptyList<Pair<Int, Int>>(), moved)
        // Another row doesn't pull while one is held.
        touch("Ember") {
            down(1, center)
            repeat(10) { moveBy(1, Offset(-0.06f * 412.dpPx(), 0f), delayMillis = 40) }
            up(1)
        }
        touch("Bell") { up() }
        run(2_000)
        assertEquals(listOf(1 to 3), moved)
        assertEquals(emptyList<Pair<Int, String>>(), removed)
    }

    @Test
    fun should_removeOnlyAfterTheDrop_when_aRowIsHeldDuringAFold() {
        show()
        pull("Cove", -0.6f)
        touch("Cove") { up() }
        holdHandle("Ember", rows = -1)
        run(1_500)
        assertEquals(emptyList<Pair<Int, String>>(), removed)
        touch("Ember") { up() }
        run(500)
        // Up by the one row it could see, and then the folded one goes.
        assertEquals(listOf(4 to 3), moved)
        assertEquals(listOf("Cove"), removed.map { it.second })
    }

    /** What TalkBack offers on [title]'s row: the actions of the node its focus lands on (the merged tree's). */
    private fun rowActions(title: String): List<CustomAccessibilityAction> {
        val row = rule.onNodeWithText(title).assertHasClickAction().fetchSemanticsNode()
        assertTrue("the row takes the focus", row.config.isMergingSemanticsOfDescendants)
        return row.config.getOrElse(SemanticsActions.CustomActions) { emptyList() }
    }

    @Test
    fun should_offerTheRemovalWhereTalkBackLands() {
        show()
        val action = rowActions("Cove").single()
        assertEquals("Remove from queue", action.label)
        rule.runOnIdle { assertTrue(action.action()) }
        run(1_500)
        assertEquals(listOf(2 to "Cove"), removed)
        // The song playing isn't removed.
        assertEquals(
            emptyList<CustomAccessibilityAction>(),
            rule.onNodeWithText("Now").fetchSemanticsNode().config.getOrElse(SemanticsActions.CustomActions) { emptyList() },
        )
    }

    @Test
    fun should_offerNoRemoval_when_theQueueIsReadOnly() {
        show(edit = QueueEdit.None)
        assertEquals(emptyList<CustomAccessibilityAction>(), rowActions("Cove"))
    }

    @Test
    fun rendersLight() = renders("light")

    @Config(qualifiers = "en-w412dp-h700dp-night-xhdpi")
    @Test
    fun rendersDark() = renders("dark")

    private fun renders(theme: String) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        show()
        shot(dir!!, "$theme-1-rest")
        pull("Cove", -0.25f)
        run(600)
        shot(dir, "$theme-2-half")
        touch("Cove") { moveBy(Offset(-0.35f * 412.dpPx(), 0f)) }
        run(600)
        shot(dir, "$theme-3-armed")
        repeat(5) { touch("Cove") { move(delayMillis = 40) } }
        rule.onNodeWithText("Cove").performTouchInput { up() }
        var frames = 0
        while (frames++ < 60 && rule.onNodeWithText("Cove").getUnclippedBoundsInRoot().right.value > 0f) run(16)
        run(48)
        shot(dir, "$theme-4-committed")
        run(180)
        shot(dir, "$theme-5-folding")
        run(2_000)
        shot(dir, "$theme-6-gone")
    }

    private fun shot(dir: File, name: String) {
        dir.mkdirs()
        File(dir, "queue-$name.png").outputStream().use {
            rule.rootBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
