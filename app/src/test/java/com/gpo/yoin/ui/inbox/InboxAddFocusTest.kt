package com.gpo.yoin.ui.inbox

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Focus around the "+" sheet with a hardware keyboard (YOI-146, the Pixel's device check: Enter in the sheet's field
 * opened Library's search under it, and the cursor sat there once the sheet had gone).
 */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
class InboxAddFocusTest {
    @get:Rule
    val rule = createComposeRule()

    /** A screen as Library's: its search field first, then the Inbox's "+", there while [sheetUp] isn't. */
    private fun screen(sheetUp: () -> Boolean) = rule.setContent {
        val inputMode = LocalInputModeManager.current
        // A hardware key pressed: out of touch mode, where buttons take focus.
        LaunchedEffect(Unit) { inputMode.requestInputMode(InputMode.Keyboard) }
        Column {
            Box(Modifier.unfocusableWhile(sheetUp())) {
                BasicTextField(value = "", onValueChange = {}, modifier = Modifier.testTag("search"))
            }
            val plusFocus = rememberFocusOnReturn(!sheetUp())
            AnimatedVisibility(visible = !sheetUp()) {
                Button(onClick = {}, modifier = Modifier.focusRequester(plusFocus).testTag("plus")) { Text("+") }
            }
            Button(onClick = {}, modifier = Modifier.testTag("other")) { Text("other") }
        }
    }

    // Leaving touch mode, Android hands focus to the first focusable on screen (Compose's own initial focus).

    @Test
    fun should_keepFocusOutOfSearch_when_aKeyLeavesTouchMode_whileTheSheetIsUp() {
        screen { true }
        rule.waitForIdle()
        rule.onNodeWithTag("search").assertIsNotFocused()
    }

    @Test
    fun should_letSearchTakeFocus_withNoSheetUp() {
        // The control: with no sheet up, the first focusable (search) is what Android gives focus to.
        screen { false }
        rule.waitForIdle()
        rule.onNodeWithTag("search").assertIsFocused()
    }

    @Test
    fun should_giveFocusBackToThePlus_once_theSheetHasGone() {
        var sheetUp by mutableStateOf(true)
        screen { sheetUp }
        rule.waitForIdle()

        sheetUp = false
        rule.waitForIdle()
        rule.onNodeWithTag("plus").assertIsFocused()
        rule.onNodeWithTag("search").assertIsNotFocused()
    }

    @Test
    fun should_notTakeFocus_forThePlus_whenItFirstShows() {
        var sheetUp by mutableStateOf(false)
        screen { sheetUp }
        rule.waitForIdle()
        rule.onNodeWithTag("plus").assertIsNotFocused()
    }
}
