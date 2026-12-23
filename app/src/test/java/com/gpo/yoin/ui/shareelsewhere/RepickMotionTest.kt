package com.gpo.yoin.ui.shareelsewhere

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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
