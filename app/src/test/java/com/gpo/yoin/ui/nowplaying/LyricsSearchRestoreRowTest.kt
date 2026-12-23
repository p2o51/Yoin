package com.gpo.yoin.ui.nowplaying

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import com.gpo.yoin.R
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** YOI-159: a song on the user's own lyrics pick has a way back to its automatic lyrics in the search list. */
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

        rule.onNodeWithText("NetEase").assertIsSelected()
        rule.onNodeWithText("QQ Music").assert(isSelected().not())
    }

    @Test
    @Config(qualifiers = "w400dp-h1600dp")
    fun should_openTheRestOfOneSourceInPlace_when_tappingMore() {
        state = state.copy(
            providers = listOf("qq", "netease").map { provider ->
                LyricsSearchProviderUi(
                    provider,
                    List(4) { LyricsSearchResultUi(provider, "$it", "$provider $it", "Night Band") },
                )
            } + LyricsSearchProviderUi("lrclib", List(3) { LyricsSearchResultUi("lrclib", "$it", "l$it", "") }),
        )
        show()
        rule.onNodeWithText("qq 3").assertDoesNotExist()
        rule.onAllNodesWithText("More").assertCountEquals(2)

        rule.onAllNodesWithText("More").onFirst().performClick()
        rule.waitForIdle()

        rule.onNodeWithText("qq 3").assertExists()
        rule.onNodeWithText("netease 3").assertDoesNotExist()

        // A new search is short again.
        val found = state.providers
        rule.runOnIdle { state = state.copy(providers = found.map { it.copy(results = emptyList()) }) }
        rule.waitForIdle()
        rule.runOnIdle { state = state.copy(providers = found) }
        rule.onNodeWithText("qq 3").assertDoesNotExist()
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
    }
}
