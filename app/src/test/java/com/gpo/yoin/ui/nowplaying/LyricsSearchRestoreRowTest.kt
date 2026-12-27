package com.gpo.yoin.ui.nowplaying

import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.material3.rememberContainedSearchBarState
import androidx.compose.material3.SearchBarState
import androidx.compose.animation.core.snap
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import com.gpo.yoin.R
import com.gpo.yoin.data.lyrics.LyricsCachePolicy
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** YOI-159: the lyrics search list: the way back to the automatic lyrics, the source in use, a source's other rows. */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(RobolectricTestRunner::class)
class LyricsSearchRestoreRowTest {

    @get:Rule
    val rule = createComposeRule()

    private var state by mutableStateOf(LyricsSearchState(isOpen = true, query = "Harbour Lights"))
    private var restores = 0
    private val picked = mutableListOf<String>()
    private val results = listOf("qq", "netease").map { provider ->
        LyricsSearchProviderUi(
            providerName = provider,
            results = List(12) { LyricsSearchResultUi(provider, "$it", "Take $it", "Night Band") },
        )
    }

    @Test
    fun should_restoreOnTap_when_theLyricsAreAPick() {
        state = state.copy(canRestoreOriginal = true)
        show()

        rule.onNodeWithText(ROW).assertIsEnabled().performClick()
        rule.waitForIdle()

        assertEquals(1, restores)
    }

    @Test
    fun should_stayDisabled_when_aRestoreIsRunning() {
        state = state.copy(
            canRestoreOriginal = true,
            applyingCandidateKey = LyricsSearchState.RESTORE_ORIGINAL_KEY,
        )
        show()

        rule.onNodeWithText(ROW).assertIsNotEnabled()
    }

    @Test
    fun should_notShowTheRow_when_theLyricsAreAlreadyTheOriginal() {
        show()

        rule.onNodeWithText(ROW).assertDoesNotExist()
    }

    @Test
    fun should_showTheMessage_when_theOriginalIsNotFound() {
        // The message goes in above the rows: a list that keeps its first row in place hides it.
        state = state.copy(canRestoreOriginal = true, providers = results)
        show()

        rule.runOnIdle { state = state.copy(errorMessage = UiText.Res(R.string.np_lyrics_none_found)) }

        rule.onNodeWithText("No lyrics found.").assertIsDisplayed()
        rule.onNodeWithText(ROW).assertIsDisplayed()
    }

    @Test
    fun should_showTheMessage_when_aResultFurtherDownCannotBeApplied() {
        state = state.copy(providers = results)
        show()
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(7)

        rule.runOnIdle { state = state.copy(errorMessage = UiText.Res(R.string.np_msg_couldnt_apply)) }

        rule.onNodeWithText("Couldn't apply lyrics").assertIsDisplayed()
    }

    @Test
    fun should_keepTheRowUnderTheFinger_when_betterRowsArriveDuringATap() {
        fun found(vararg titles: String) = listOf(
            LyricsSearchProviderUi("qq", titles.map { LyricsSearchResultUi("qq", it, it, "Night Band") }),
        )
        state = state.copy(providers = found("Harbour"))
        show()

        rule.onNodeWithText("Harbour").performTouchInput { down(center) }
        rule.runOnIdle { state = state.copy(providers = found("Harbour at Night", "Harbour")) }
        rule.onNodeWithText("Harbour at Night").assertDoesNotExist()
        rule.onNodeWithText("Harbour").performTouchInput { up() }
        rule.waitForIdle()

        assertEquals(listOf("Harbour"), picked)
        rule.onNodeWithText("Harbour at Night").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w400dp-h1600dp")
    fun should_markOnlyTheSourceInUse_when_showingResults() {
        state = state.copy(providers = results, providerInUse = "netease")
        show()

        rule.onNodeWithText("NetEase").assert(inUse)
        rule.onNodeWithText("QQ Music").assert(inUse.not())
    }

    @Test
    @Config(qualifiers = "w400dp-h1600dp")
    fun should_markNoSource_when_theLyricsComeFromNoneOfThem() {
        state = state.copy(providers = results)
        show()

        // None at all, text the user pasted, the server's own.
        for (source in listOf(null, LyricsCachePolicy.MANUAL_PROVIDER, "subsonic")) {
            rule.runOnIdle { state = state.copy(providerInUse = source) }
            rule.onNodeWithText("QQ Music").assertExists()
            rule.onAllNodes(inUse).assertCountEquals(0)
        }
    }

    @Test
    fun should_showItsLoaderInTheRow_when_aResultIsApplied() {
        state = state.copy(providers = results)
        show()
        rule.onAllNodes(loader, useUnmergedTree = true).assertCountEquals(0)

        rule.runOnIdle { state = state.copy(applyingCandidateKey = "qq:1") }
        rule.waitForIdle()

        rule.onAllNodes(loader, useUnmergedTree = true).assertCountEquals(1)
        rule.onNode(loader and hasAnyAncestor(hasAnyDescendant(hasText("Take 1"))), useUnmergedTree = true).assertExists()
        rule.onAllNodesWithText("Take 2").onFirst().assertIsNotEnabled()
    }

    @Test
    @Config(qualifiers = "w400dp-h1600dp")
    fun should_openTheRestOfOneSourceInPlace_when_tappingMore() {
        state = state.copy(providers = longSources())
        show()
        rule.onNodeWithText("qq 3").assertDoesNotExist()
        rule.onAllNodesWithText("More").assertCountEquals(2)

        rule.onAllNodesWithText("More").onFirst().performClick()
        rule.waitForIdle()

        rule.onNodeWithText("qq 3").assertExists()
        rule.onNodeWithText("netease 3").assertDoesNotExist()
        rule.onAllNodesWithText("More").assertCountEquals(1)
    }

    @Test
    @Config(qualifiers = "w400dp-h1600dp")
    fun should_showEverySourceShortAgain_when_anotherSearchAnswers() {
        state = state.copy(providers = longSources(), resultsQuery = "Harbour Lights")
        show()
        rule.onAllNodesWithText("More").onFirst().performClick()
        rule.waitForIdle()

        // While the new search looks, what the last one found stays as it was left.
        rule.runOnIdle { state = state.copy(query = "Harbour", loading = true) }
        rule.waitForIdle()
        rule.onNodeWithText("qq 3").assertExists()

        // Its rows take the place of the old ones: the list is never empty in between.
        rule.runOnIdle { state = state.copy(providers = longSources(), resultsQuery = "Harbour") }
        rule.waitForIdle()
        rule.onNodeWithText("qq 3").assertDoesNotExist()
        rule.onAllNodesWithText("More").assertCountEquals(2)
    }

    /** Two sources with more than shows at first, one without. */
    private fun longSources() = listOf("qq" to 4, "netease" to 4, "lrclib" to 3).map { (provider, count) ->
        LyricsSearchProviderUi(
            provider,
            List(count) { LyricsSearchResultUi(provider, "$it", "$provider $it", "Night Band") },
        )
    }

    /** YOI-178: portrait and landscape each lay out their own sheet, so turning the tablet makes a new one. */
    @Test
    fun should_stayOpen_when_theTabletTurns() {
        state = state.copy(canRestoreOriginal = true, providers = results)
        var landscape by mutableStateOf(false)
        var dismissals = 0
        lateinit var bar: SearchBarState
        rule.setContent {
            YoinTheme {
                key(landscape) {
                    bar = rememberContainedSearchBarState()
                    LyricsSearchSheet(
                        state = state,
                        searchBarState = bar,
                        onQueryChange = {},
                        onSearch = {},
                        onSelect = {},
                        onDismiss = {
                            dismissals++
                            state = state.copy(isOpen = false)
                        },
                    )
                }
            }
        }
        rule.onNodeWithText(ROW).assertIsDisplayed()

        rule.runOnIdle { landscape = true }
        rule.waitForIdle()

        rule.onNodeWithText(ROW).assertIsDisplayed()
        rule.onNodeWithText("Harbour Lights").assertIsDisplayed()
        assertEquals(0, dismissals)
        // What M3 saves is how far the page and its results are shown; a "displayed" row can still be invisible.
        val saver = SearchBarState.Saver(snap(), snap())
        assertEquals(listOf(1f, 1f), with(saver) { SaverScope { true }.save(bar) })

        // Closing it still says so, once.
        rule.onNodeWithContentDescription("Close lyrics search").performClick()
        rule.waitForIdle()
        assertEquals(1, dismissals)
    }

    private fun show() {
        rule.setContent {
            YoinTheme {
                LyricsSearchSheet(
                    state = state,
                    onQueryChange = {},
                    onSearch = {},
                    onSelect = { picked += it.title },
                    onRestoreOriginal = { restores++ },
                    onDismiss = {},
                )
            }
        }
        rule.waitForIdle()
    }

    private companion object {
        const val ROW = "Use automatic lyrics"
        val inUse = hasStateDescription("In use")
        val loader = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
    }
}
