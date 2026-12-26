package com.gpo.yoin.ui.shareelsewhere

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.shareelsewhere.ServiceResult
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereState
import com.gpo.yoin.data.shareelsewhere.ShareFailure
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** One service's search in the share panel: what it shows changes in one move, and another service's just is. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp")
class RepickMotionTest {

    @get:Rule
    val rule = createComposeRule()

    private val fixtures = ShareElsewhereFixtures { null }
    private val searching = fixtures.filling(arrived = emptySet(), linkReady = true)
    private val none = fixtures.filling(setOf(YoinMusicLinkService.AppleMusic), linkReady = true, notFound = YoinMusicLinkService.AppleMusic)

    private var state by mutableStateOf(searching)
    private var service by mutableStateOf(YoinMusicLinkService.AppleMusic)

    private fun show() {
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    Column(Modifier.fillMaxWidth().testTag("panel")) {
                        RepickContent(service, state, onSearch = {}, onPick = {}, onRetry = {}, bottomPadding = 0.dp)
                    }
                }
            }
        }
        // Its skeleton breathes for ever: the clock is stepped by hand from here.
    }

    private fun height() = rule.onNodeWithTag("panel").getUnclippedBoundsInRoot().let { it.bottom - it.top }.value

    private fun frames(count: Int) = List(count) {
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        height()
    }

    @Test
    fun nothing_found_folds_the_skeleton_away_without_a_jump() {
        rule.mainClock.autoAdvance = false
        show()
        val from = frames(5).last()
        state = none
        val heights = listOf(from) + frames(60)
        val whole = from - heights.last()
        assertTrue("the answer is shorter: $heights", whole > 60f)
        heights.zipWithNext { a, b ->
            assertTrue("one way: $heights", b <= a + 0.5f)
            assertTrue("no jump: $heights", a - b < whole * 0.35f)
        }
    }

    /** Found, searched again, found: the sheet over the keyboard stays where it is, and folds only for less. */
    @Test
    fun searching_again_keeps_the_height_of_the_last_answer() {
        val found = fixtures.filling(setOf(YoinMusicLinkService.AppleMusic), linkReady = true).withRows(5)
        state = found
        rule.mainClock.autoAdvance = false
        show()
        val from = frames(5).last()
        state = searching
        val again = frames(40)
        assertTrue("still while it searches: $from $again", again.all { abs(it - from) < 0.5f })
        state = found
        val back = frames(40)
        assertTrue("still as the answer comes: $from $back", back.all { abs(it - from) < 0.5f })
        state = searching
        frames(40)
        state = none
        assertTrue("less folds", frames(60).last() < from - 60f)
    }

    /** After a line of text the skeleton has its own height: the longer list before it is no longer the last answer. */
    @Test
    fun searching_after_nothing_or_a_failure_makes_no_room_for_the_list_before_it() {
        rule.mainClock.autoAdvance = false
        show()
        val skeleton = frames(5).last()
        val found = fixtures.filling(setOf(YoinMusicLinkService.AppleMusic), linkReady = true).withRows(5)
        val failed = none.copy(
            slots = none.slots.map { if (it.service == YoinMusicLinkService.AppleMusic) it.copy(result = ServiceResult.Failed(ShareFailure.Network)) else it },
        )
        for (line in listOf(none, failed)) {
            state = found
            assertTrue("the list is taller than the skeleton", frames(60).last() > skeleton + 60f)
            state = searching
            frames(40)
            state = line
            assertTrue("a line of text", frames(60).last() < skeleton - 60f)
            state = searching
            val again = frames(60)
            assertTrue("no higher than the skeleton: $skeleton $again", again.all { it <= skeleton + 0.5f })
            assertEquals("the skeleton's own height", skeleton, again.last(), 0.5f)
        }
    }

    private fun ShareElsewhereState.withRows(count: Int) = copy(
        slots = slots.map { slot ->
            val first = (slot.result as? ServiceResult.Found)?.candidates?.first()
            if (slot.service != YoinMusicLinkService.AppleMusic || first == null) return@map slot
            slot.copy(result = ServiceResult.Found(List(count) { first.copy(title = "Row $it", url = "https://example.com/$it") }))
        },
    )

    private fun count(text: String) = rule.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun results_that_leave_keep_the_row_that_was_chosen() {
        val found = fixtures.filling(setOf(YoinMusicLinkService.AppleMusic), linkReady = true)
        val rows = (found.slots.first { it.service == YoinMusicLinkService.AppleMusic }.result as ServiceResult.Found).candidates
        state = found
        rule.mainClock.autoAdvance = false
        show()
        frames(5)
        assertEquals("every row but the chosen one can be used", rows.size - 1, count("Use"))
        state = searching
        val leaving = List(30) {
            frames(1)
            count(rows.last().title) to count("Use")
        }.takeWhile { (row, _) -> row > 0 }
        assertTrue("it fades, it isn't dropped: $leaving", leaving.size in 5..20)
        assertTrue("no row changes on its way out: $leaving", leaving.all { (_, use) -> use == rows.size - 1 })
    }

    /** The skeleton's plates and the results' are the same ones: the place of the second row never goes bare between them. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun the_plates_stay_while_skeleton_and_results_change_places() {
        rule.mainClock.autoAdvance = false
        show()
        val from = frames(5).last()
        // Left of the second row's cover, where there is only plate.
        fun plate() = rule.onNodeWithTag("panel").captureToImage().toPixelMap().let { it[(22 * it.width) / 412, (from * 0.62f * it.width / 412).toInt()] }
        val resting = plate()
        for (next in listOf(fixtures.filling(setOf(YoinMusicLinkService.AppleMusic), linkReady = true), searching)) {
            state = next
            // Until the height is there too: turned back before that, the two may dim for a moment.
            repeat(60) {
                frames(1)
                val now = plate()
                assertTrue("frame $it: $now, not $resting", abs(now.red - resting.red) < 0.012f && abs(now.green - resting.green) < 0.012f)
            }
        }
    }

    @Test
    fun another_service_is_there_at_once() {
        state = none
        rule.mainClock.autoAdvance = false
        show()
        val from = frames(5).last()
        service = YoinMusicLinkService.QQMusic
        val heights = frames(20)
        assertTrue("it is searching, so taller: $from $heights", heights.last() > from + 60f)
        assertEquals("no way between them: $heights", 1, heights.drop(1).distinct().size)
    }
}
