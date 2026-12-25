package com.gpo.yoin.ui.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text widths
@Config(qualifiers = "w320dp-h700dp")
class YoinSearchFieldTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun should_emptyTheFieldAndTheModel_when_clearIsTapped() {
        var query by mutableStateOf("Harbour")
        rule.setContent {
            YoinTheme { YoinSearchField(query = query, onQueryChange = { query = it }, placeholder = "Find a playlist") }
        }

        rule.onNodeWithContentDescription(CLEAR).performClick()
        rule.waitForIdle()

        assertEquals("", query)
        rule.onNodeWithText("Find a playlist", useUnmergedTree = true).assertExists()
        rule.onNodeWithContentDescription(CLEAR).assertDoesNotExist()
    }

    @Test
    fun should_hideTheKeyboardAndSearch_when_theKeyboardsSearchKeyIsPressed() {
        var hidden = 0
        val searched = mutableListOf<String>()
        val keyboard = object : SoftwareKeyboardController {
            override fun show() = Unit

            override fun hide() {
                hidden++
            }
        }
        rule.setContent {
            CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                YoinTheme { YoinSearchField(TextFieldState(), placeholder = "Search", onSearch = { searched += it }) }
            }
        }

        rule.onNode(hasSetTextAction()).performTextInput("Harbour")
        rule.waitForIdle()
        val before = hidden
        rule.onNode(hasSetTextAction()).performImeAction()
        rule.waitForIdle()

        assertEquals(1, hidden - before)
        assertEquals(listOf("Harbour"), searched)
    }

    @Test
    fun should_keepThePlaceholderOneLine_when_theFieldIsNarrowAndTheFontLarge() {
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.3f)) {
                YoinTheme {
                    Column(Modifier.width(320.dp)) {
                        YoinSearchField(TextFieldState(), placeholder = "Search", modifier = Modifier.testTag("short"))
                        YoinSearchField(TextFieldState(), placeholder = LONG, modifier = Modifier.testTag("long"))
                    }
                }
            }
        }

        val layouts = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(LONG, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertEquals(
            rule.onNodeWithTag("short").getUnclippedBoundsInRoot().height,
            rule.onNodeWithTag("long").getUnclippedBoundsInRoot().height,
        )
    }

    private companion object {
        const val CLEAR = "Clear search"
        const val LONG = "Search all the albums, artists and playlists of Apple Music"
    }
}
