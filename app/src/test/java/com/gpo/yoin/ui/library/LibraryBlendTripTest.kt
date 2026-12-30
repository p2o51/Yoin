package com.gpo.yoin.ui.library

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import com.gpo.yoin.data.blend.BlendSummary
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.navigation.DetailNav3Transitions
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * YOI-234 (owner: "I open a Blend, go back to Apple Music, and it is loading again"): a library that was listed since
 * the app started is there at once when it is gone back to, where it was left, with nothing answered since.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w412dp-h915dp")
class LibraryBlendTripTest {

    @get:Rule
    val rule = createComposeRule()

    @get:Rule
    val temp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @Before
    fun detailPagesOff() = DetailNav3Transitions.resetForTest(enabled = false)

    @After
    fun tearDown() {
        DetailNav3Transitions.resetLoadedForTest()
        scope.cancel()
    }

    @Test
    fun should_stayAsItWasLeft_when_aBlendIsOpenedAndLeft() {
        val stage = show()
        val before = scrollTo("Album 060")
        val reads = stage.reads
        stage.answering = false

        repeat(2) {
            rule.runOnUiThread(stage::openBlend)
            settle()
            rule.onNodeWithText(LibraryBlendTripStage.BLEND_PAGE).assertIsDisplayed()
            rule.runOnUiThread(stage::back)
            settle()
            assertEquals(before, top("Album 060"), 1f)
        }

        assertEquals("nothing is read again", reads, stage.reads)
        assertEquals("the same Library", 1, stage.viewModelsMade)
    }

    @Test
    fun should_stayAsItWasLeft_when_theBlendsViewIsOpenedAndLeft() {
        val stage = show()
        val before = scrollTo("Album 060")
        val reads = stage.reads
        stage.answering = false

        rule.runOnUiThread { stage.library.selectTab(LibraryTab.Blends) }
        settle()
        rule.onNodeWithText("Mix").assertIsDisplayed()
        rule.runOnUiThread { stage.library.selectTab(LibraryTab.All) }
        settle()

        assertEquals(before, top("Album 060"), 1f)
        assertEquals("nothing is read again", reads, stage.reads)
    }

    @Test
    fun should_comeBackAsItWasLeft_when_anotherAccountWasInUseMeanwhile() {
        val stage = show()
        val before = scrollTo("Album 060")

        rule.runOnUiThread { stage.switchTo("second") }
        settle()
        rule.onNodeWithText("Alice Coltrane").assertIsDisplayed()
        stage.answering = false
        rule.runOnUiThread { stage.switchTo("first") }
        settle()

        assertEquals(before, top("Album 060"), 1f)
    }

    @Test
    fun should_comeBackToItsView_when_anotherAccountWasInUseMeanwhile() {
        val stage = show()
        rule.runOnUiThread { stage.library.selectTab(LibraryTab.Albums) }
        settle()
        val before = scrollTo("Album 060")

        rule.runOnUiThread { stage.switchTo("second") }
        settle()
        rule.runOnUiThread { stage.switchTo("first") }
        settle()

        assertEquals(LibraryTab.Albums, (stage.library.uiState.value as LibraryUiState.Content).selectedTab)
        assertEquals("and read again there", before, top("Album 060"), 1f)
    }

    private fun show(): LibraryBlendTripStage {
        val stage = LibraryBlendTripStage(scope, temp.root, blends = listOf(MIX))
        rule.setContent {
            YoinTheme { ProvidePreviewWindow(widthDp = 412, heightDp = 915) { stage.Content() } }
        }
        settle()
        return stage
    }

    private fun settle() {
        repeat(4) {
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
        }
    }

    private fun scrollTo(name: String): Float {
        rule.onNode(
            hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
        ).performScrollToNode(hasText(name))
        settle()
        return top(name)
    }

    private fun top(name: String): Float = rule.onNodeWithText(name).assertIsDisplayed().getBoundsInRoot().top.value

    private companion object {
        val MIX = BlendSummary(
            id = "mix",
            title = "Mix",
            blockCount = 0,
            trackCount = 0,
            coverRefs = emptyList(),
            providers = emptySet(),
            createdAt = 1L,
            updatedAt = 1L,
            lastRefreshedAt = 0L,
        )
    }
}
