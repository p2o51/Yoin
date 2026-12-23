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

/** The picker's add button: the plus gives way to the tick over a few frames, and is gone after. */
@RunWith(RobolectricTestRunner::class)
class PickerAddButtonTest {

    @get:Rule
    val rule = createComposeRule()

    private var added by mutableStateOf(false)

    @Test
    fun the_plus_fades_under_the_tick() {
        rule.setContent { YoinTheme { PickerAddButton(isAdding = false, isAdded = added, onAdd = {}) } }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        added = true
        rule.waitForIdle()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        rule.onAllNodesWithContentDescription("Add to Blend", useUnmergedTree = true).assertCountEquals(1)
        rule.onAllNodesWithContentDescription("Added", useUnmergedTree = true).assertCountEquals(1)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onAllNodesWithContentDescription("Add to Blend", useUnmergedTree = true).assertCountEquals(0)
    }
}
