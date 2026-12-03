package com.gpo.yoin.ui.component

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.Button
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LongPressAlsoTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun should_runLongPressAndNotTap_when_buttonIsHeld() {
        var taps = 0
        var holds = 0
        rule.setContent {
            Button(onClick = { taps++ }, modifier = Modifier.testTag("share").alsoOnLongPress("Share elsewhere") { holds++ }) {
                Text("Share")
            }
        }
        rule.onNodeWithTag("share").performTouchInput { longClick() }
        rule.waitForIdle()
        assertEquals(1, holds)
        assertEquals(0, taps)

        rule.onNodeWithTag("share").performClick()
        rule.waitForIdle()
        assertEquals(1, taps)
        assertEquals(1, holds)
    }

    /**
     * The track menu's Share: a toggle button that recomposes while pressed (its shape morph) and hands a new
     * lambda each time. The hold must survive the recomposition (device bug 2026-12-02: the tap fired instead).
     */
    @Test
    fun should_runLongPress_when_buttonRecomposesWhilePressed() {
        var taps = 0
        var holds = 0
        rule.setContent {
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val pressedLabel = if (pressed) "Pressed" else "Share"
            Button(
                onClick = { taps++ },
                interactionSource = interaction,
                modifier = Modifier.testTag("share").alsoOnLongPress("Share elsewhere") { holds += if (pressed) 1 else 1 },
            ) {
                Text(pressedLabel)
            }
        }
        rule.onNodeWithTag("share").performTouchInput { longClick() }
        rule.waitForIdle()
        assertEquals(1, holds)
        assertEquals(0, taps)
    }
}
