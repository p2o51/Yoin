package com.gpo.yoin.ui.blend

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The picker's add button: only the face coming in speaks, and the plus is gone after. */
@RunWith(RobolectricTestRunner::class)
class PickerAddButtonTest {

    @get:Rule
    val rule = createComposeRule()

    private var adding by mutableStateOf(false)
    private var added by mutableStateOf(false)

    @Test
    fun a_quick_add_turns_the_plus_straight_into_the_tick() {
        rule.setContent { YoinTheme { PickerAddButton(isAdding = adding, isAdded = added, onAdd = {}) } }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        adding = true
        repeat(5) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
            rule.onAllNodesWithContentDescription("Add to Blend", useUnmergedTree = true).assertCountEquals(1)
        }
        adding = false
        added = true
        rule.waitForIdle()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        rule.onAllNodesWithContentDescription("Added", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun the_plus_is_silent_while_it_gives_way_to_the_tick() {
        rule.setContent { YoinTheme { PickerAddButton(isAdding = false, isAdded = added, onAdd = {}) } }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        added = true
        rule.waitForIdle()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        rule.onAllNodesWithContentDescription("Add to Blend", useUnmergedTree = true).assertCountEquals(0)
        rule.onAllNodesWithContentDescription("Added", useUnmergedTree = true).assertCountEquals(1)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onAllNodesWithContentDescription("Add to Blend", useUnmergedTree = true).assertCountEquals(0)
    }
}
