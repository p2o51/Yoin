package com.gpo.yoin.ui.inbox

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import com.gpo.yoin.ui.component.SheetPresence
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.shareelsewhere.FriendsAppsChips
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Inbox's replace sheet and the friends' app chips move one way and in one go, a frame at a time. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp")
class InboxMotionTest {

    @get:Rule
    val rule = createComposeRule()

    private fun show(reduced: Boolean = false, content: @Composable () -> Unit) {
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    CompositionLocalProvider(
                        LocalMotionProfile provides if (reduced) MotionProfile.AdaptiveReduced else MotionProfile.Full,
                        content = content,
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
    }

    private fun frames(count: Int = 60, read: () -> Float): List<Float> = List(count) {
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        read()
    }

    private fun SemanticsNodeInteraction.top() = getUnclippedBoundsInRoot().top.value

    /** From [from] to the last value one way only, no step taking more than [share] of the whole way. */
    private fun assertOneSmoothWay(from: Float, values: List<Float>, share: Float = 0.35f) {
        val all = listOf(from) + values
        val whole = all.last() - from
        assertTrue("it moves: $all", kotlin.math.abs(whole) > 8f)
        all.zipWithNext { a, b ->
            assertTrue("one way: $all", (b - a) * whole >= -0.5f * kotlin.math.abs(whole))
            assertTrue("no jump: $all", kotlin.math.abs(b - a) <= share * kotlin.math.abs(whole))
        }
    }

    // ---- Replace song ----

    private var search by mutableStateOf(InboxMotionScenes.replace(loading = true, results = 0))

    private fun replaceSheet(reduced: Boolean = false) =
        show(reduced) { InboxPlaylistReplaceSheet(search, onQueryChange = {}, onPick = {}, onDismiss = {}) }

    @Test
    fun the_replace_sheet_grows_to_its_results_and_shrinks_to_none_without_a_jump() {
        replaceSheet()
        val title = rule.onNodeWithText("Replace song")
        val searching = title.top()
        search = InboxMotionScenes.replace(loading = false, results = 8)
        val growing = frames { title.top() }
        assertOneSmoothWay(searching, growing)
        assertEquals(160f, searching - growing.last(), 1f)

        search = InboxMotionScenes.replace(loading = false, results = 0)
        val shrinking = frames { title.top() }
        assertOneSmoothWay(growing.last(), shrinking)
        assertEquals(200f, shrinking.last() - growing.last(), 1f)
    }

    @Test
    fun an_answer_that_comes_half_way_turns_the_sheet_where_it_is() {
        replaceSheet()
        val title = rule.onNodeWithText("Replace song")
        search = InboxMotionScenes.replace(loading = false, results = 8)
        val before = frames(count = 5) { title.top() }.last()
        search = InboxMotionScenes.replace(loading = true, results = 0)
        val after = frames(count = 60) { title.top() }
        assertTrue("no jump at the turn: $before ${after.first()}", kotlin.math.abs(after.first() - before) < 40f)
    }

    @Test
    fun a_quick_answer_while_typing_is_one_change() {
        search = InboxMotionScenes.replace(loading = false, results = 8)
        replaceSheet()
        val title = rule.onNodeWithText("Replace song")
        val full = title.top()
        search = InboxMotionScenes.replace(loading = true, results = 0)
        val waiting = frames(count = 5) { title.top() }
        assertTrue("the results stay: $full $waiting", waiting.all { it == full })
        search = InboxMotionScenes.replace(loading = false, results = 0)
        assertOneSmoothWay(full, frames { title.top() })
    }

    @Test
    fun a_quick_answer_to_another_query_starts_at_its_top() {
        search = InboxMotionScenes.replace(loading = false, results = 40)
        replaceSheet()
        val list = rule.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(20)
        frames(count = 5) { 0f }
        rule.onNodeWithText("Lantern 0").assertDoesNotExist()
        // The same songs still, in a new list: an answer that changes nothing leaves the list where it is.
        search = InboxMotionScenes.replace(loading = false, results = 40)
        frames(count = 5) { 0f }
        rule.onNodeWithText("Lantern 0").assertDoesNotExist()
        search = search.copy(loading = true)
        frames(count = 5) { 0f }
        rule.onNodeWithText("Lantern 0").assertDoesNotExist()
        search = InboxMotionScenes.replace(loading = false, results = 30)
        frames(count = 5) { 0f }
        rule.onNodeWithText("Lantern 0").assertIsDisplayed()
    }

    @Test
    fun with_motion_reduced_the_replace_sheet_has_its_height_at_once() {
        replaceSheet(reduced = true)
        val title = rule.onNodeWithText("Replace song")
        val searching = title.top()
        search = InboxMotionScenes.replace(loading = false, results = 8)
        val tops = frames(count = 10) { title.top() }
        assertTrue("only its two heights: $searching $tops", tops.all { it == searching || it == tops.last() })
        assertEquals(160f, searching - tops.last(), 1f)
    }

    @Test
    fun an_answer_that_comes_while_the_sheet_rises_does_not_hold_it_up() {
        var shown by mutableStateOf(false)
        show { if (shown) InboxPlaylistReplaceSheet(search, onQueryChange = {}, onPick = {}, onDismiss = {}) }
        shown = true
        frames(count = 8) { 0f }
        val title = rule.onNodeWithText("Replace song")
        val before = title.top()
        search = InboxMotionScenes.replace(loading = false, results = 0)
        val rising = frames(count = 60) { title.top() }
        val left = before - rising.last()
        assertTrue("it was still on its way: $before $rising", left > 60f)
        // The answer's own frames, then half of what was left within a tenth of a second or so.
        assertTrue("it keeps going: $before $rising", before - rising[9] > left * 0.5f)
    }

    @Test
    fun a_picked_song_takes_the_keyboard_with_it() {
        search = InboxMotionScenes.replace(loading = false, results = 8)
        var open by mutableStateOf<InboxPlaylistReplaceSearch?>(search)
        show { SheetPresence(open) { InboxPlaylistReplaceSheet(it, onQueryChange = {}, onPick = { open = null }, onDismiss = {}) } }
        frames { 0f }
        val field = rule.onNode(hasSetTextAction())
        field.performTouchInput { click() }
        frames(count = 5) { 0f }
        field.assertIsFocused()
        rule.onNodeWithText("Lantern 1").performTouchInput { click() }
        frames(count = 3) { 0f }
        // Still there, on its way down, and nothing in it holds the keyboard.
        field.assertIsNotFocused()
    }

    // ---- Friends' apps ----

    @Test
    fun a_friends_app_chip_widens_for_its_check_without_a_jump() {
        var picked by mutableStateOf(emptyList<YoinMusicLinkService>())
        show { FriendsAppsChips(selected = picked, onToggle = {}) }
        val chip = rule.onNodeWithText("TIDAL")
        fun width() = chip.getUnclippedBoundsInRoot().let { it.right - it.left }.value
        val plain = width()
        picked = listOf(YoinMusicLinkService.Tidal)
        val widening = frames { width() }
        assertOneSmoothWay(plain, widening)
        assertEquals(24f, widening.last() - plain, 1f)
        picked = emptyList()
        assertOneSmoothWay(widening.last(), frames { width() })
        assertEquals(plain, width(), 0.5f)
    }
}
