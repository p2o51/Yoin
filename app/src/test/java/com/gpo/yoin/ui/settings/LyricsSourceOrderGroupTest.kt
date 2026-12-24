package com.gpo.yoin.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings › Smart assist › Lyrics › Lyrics source order: drag, long press, TalkBack and keyboard moves. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp")
class LyricsSourceOrderGroupTest {

    @get:Rule
    val rule = createComposeRule()

    private var sources by mutableStateOf(listOf("qq", "netease", "lrclib"))
    private val saved = mutableListOf<List<String>>()

    private fun show() {
        rule.setContent {
            YoinTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    AssistLyricsPageBody(
                        state = SmartAssistState(lyricsSources = sources),
                        actions = object : SmartAssistActions {
                            override fun setLyricsSources(names: List<String>) {
                                saved += names
                                sources = names
                            }
                        },
                    )
                }
            }
        }
    }

    private fun row(name: String) = rule.onNodeWithText(name)

    private fun namesTopDown(): List<String> =
        listOf("QQ Music", "NetEase", "LRCLIB").sortedBy { row(it).fetchSemanticsNode().boundsInRoot.top }

    /** From the handle (its centre is 36dp in) or the name, [rows] rows down, in steps a finger would make. */
    private fun drag(name: String, rows: Float, fromHandle: Boolean = true, holdMs: Long = 0L, release: Boolean = true) {
        row(name).performTouchInput {
            down(if (fromHandle) Offset(36.dp.toPx(), centerY) else Offset(centerX, centerY))
            if (holdMs > 0L) advanceEventTime(holdMs)
            repeat(20) {
                moveBy(Offset(0f, height * rows / 20f))
            }
            if (release) up()
        }
        rule.waitForIdle()
    }

    @Test
    fun should_listTheAutomaticSourcesOnly_when_thePageOpens() {
        show()

        row("Lyrics source order").assertIsDisplayed()
        assertEquals(listOf("QQ Music", "NetEase", "LRCLIB"), namesTopDown())
        rule.onNodeWithText("Huawei Music").assertDoesNotExist()
        row("NetEase").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2 of 3"))
    }

    @Test
    fun should_saveTheOrderOnce_when_aRowIsDraggedPastTwoOthers() {
        show()

        drag("LRCLIB", rows = -2.2f)

        assertEquals(listOf(listOf("lrclib", "qq", "netease")), saved)
        assertEquals(listOf("LRCLIB", "QQ Music", "NetEase"), namesTopDown())
    }

    @Test
    fun should_saveNothing_when_theRowIsStillHeldOrDroppedWhereItWas() {
        show()

        drag("QQ Music", rows = 1.2f, release = false)
        assertEquals("not before the drop", emptyList<List<String>>(), saved)
        row("QQ Music").performTouchInput {
            repeat(20) { moveBy(Offset(0f, -height * 1.2f / 20f)) }
            up()
        }
        rule.waitForIdle()

        assertEquals(emptyList<List<String>>(), saved)
        assertEquals(listOf("QQ Music", "NetEase", "LRCLIB"), namesTopDown())
    }

    @Test
    fun should_moveTheRow_when_itIsLongPressedAndDragged() {
        show()

        drag("QQ Music", rows = 1.2f, fromHandle = false, holdMs = 700L)

        assertEquals(listOf(listOf("netease", "qq", "lrclib")), saved)
    }

    @Test
    fun should_moveTheRow_when_theHandleIsHeldAWhileFirst() {
        show()

        drag("QQ Music", rows = 1.2f, holdMs = 700L)

        assertEquals(listOf(listOf("netease", "qq", "lrclib")), saved)
    }

    @Test
    fun should_keepHoldOfTheNextRow_when_itIsLiftedWhileTheLastOneSettles() {
        show()
        rule.mainClock.autoAdvance = false
        drag("QQ Music", rows = 1.2f)
        rule.mainClock.advanceTimeBy(32L)
        assertEquals(1, saved.size)

        drag("QQ Music", rows = -0.4f, release = false)
        rule.mainClock.advanceTimeBy(2_000L)
        row("QQ Music").performTouchInput {
            repeat(20) { moveBy(Offset(0f, -height * 0.9f / 20f)) }
            up()
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        assertEquals(listOf(listOf("netease", "qq", "lrclib"), listOf("qq", "netease", "lrclib")), saved)
    }

    @Test
    fun should_offerOnlyTheMovesThatExist_when_readByTalkBack() {
        show()

        assertEquals(listOf("Move down"), actions("QQ Music"))
        assertEquals(listOf("Move up", "Move down"), actions("NetEase"))
        assertEquals(listOf("Move up"), actions("LRCLIB"))

        val up = row("LRCLIB").fetchSemanticsNode().config[SemanticsActions.CustomActions].single()
        rule.runOnIdle { up.action() }
        rule.waitForIdle()

        assertEquals(listOf(listOf("qq", "lrclib", "netease")), saved)
        row("LRCLIB").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2 of 3"))
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land")
    fun should_moveTheRowAndKeepFocus_when_theArrowKeysArePressedOnItsHandle() {
        show()
        row("QQ Music").performSemanticsAction(SemanticsActions.RequestFocus)
        rule.waitForIdle()

        rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()

        assertEquals(listOf(listOf("netease", "qq", "lrclib"), listOf("netease", "lrclib", "qq")), saved)
        rule.onNode(isFocused()).assert(hasText("QQ Music"))
    }

    private fun actions(name: String): List<String> =
        row(name).fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty().map { it.label }
}
