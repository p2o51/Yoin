package com.gpo.yoin.ui.inbox

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Something just shared in says so (YOI-97: the Fold showed "1 min ago" for a picture shared a second before). */
@RunWith(RobolectricTestRunner::class)
class InboxAgeLabelTest {

    @get:Rule
    val rule = createComposeRule()

    private fun show(vararg minutes: Int) = rule.setContent {
        minutes.forEach { Text(ageLabel(it)) }
    }

    @Test
    @Config(qualifiers = "en")
    fun should_sayJustNow_underAMinute_andCountMinutesFromOne() {
        show(0, 1, 59)
        rule.onNodeWithText("Just now").assertExists()
        rule.onNodeWithText("1 min ago").assertExists()
        rule.onNodeWithText("59 min ago").assertExists()
    }

    @Test
    @Config(qualifiers = "zh-rCN")
    fun should_sayJustNowInChinese_underAMinute() {
        show(0)
        rule.onNodeWithText("刚刚").assertExists()
    }
}
