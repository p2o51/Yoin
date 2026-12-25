package com.gpo.yoin.ui.newname

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** YOI-146: sheet A closes as Yoin's other sheets do, on a tap of the scrim, and on Esc from a hardware keyboard. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp")
class NewNameSheetDismissTest {

    @get:Rule
    val rule = createComposeRule()

    private var open by mutableStateOf(true)
    private var dismissed = false
    private val created = mutableListOf<String>()

    private fun show(name: String = "") {
        rule.setContent {
            YoinTheme {
                if (open) {
                    NewNameSheet(
                        kind = NewNameKind.Playlist,
                        onDismiss = {
                            dismissed = true
                            open = false
                        },
                        onCreate = {
                            created += it
                            open = false
                        },
                        initialName = name,
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
    }

    @Test
    fun should_dismiss_when_theScrimAboveTheSheetIsTapped() {
        show()
        // High on the screen, within the sheet's own height from the top: the band a modifier before M3's offset
        // used to take.
        rule.onNode(isRoot() and hasAnyDescendant(hasSetTextAction()))
            .performTouchInput { click(Offset(centerX, height * 0.1f)) }
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
        assertTrue("a tap on the scrim closes the sheet", dismissed)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun should_dismiss_when_escIsPressed() {
        show()
        rule.onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Escape) }
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
        assertTrue("Esc closes the sheet", dismissed)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun should_createOnce_when_doneIsPressedTwiceAndTheScrimTapped() {
        show(name = "Night drive")
        rule.mainClock.autoAdvance = false
        val field = rule.onNode(hasSetTextAction())
        field.performImeAction()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        field.performImeAction()
        field.performKeyInput { pressKey(Key.Escape) }
        rule.onNode(isRoot() and hasAnyDescendant(hasSetTextAction()))
            .performTouchInput { click(Offset(centerX, height * 0.05f)) }
        assertEquals("still on its way down", emptyList<String>(), created)
        rule.mainClock.advanceTimeBy(2_000)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(listOf("Night drive"), created)
        assertFalse("made, not dismissed", dismissed)
    }
}
