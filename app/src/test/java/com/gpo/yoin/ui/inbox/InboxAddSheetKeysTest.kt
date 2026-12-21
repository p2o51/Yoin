package com.gpo.yoin.ui.inbox

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.AnnotatedString
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The "+" sheet with a hardware keyboard and after a look-up (YOI-146, the Pixel's device check): Enter in 链接和文本
 * is the keyboard's Done; the barcode page offers again the way its picture came; a look-up that didn't go through
 * says it couldn't connect, with 重试, rather than "nothing found".
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class InboxAddSheetKeysTest {
    @get:Rule
    val rule = createComposeRule()

    private val submitted = mutableListOf<String>()
    private var picks = 0
    private var photos = 0
    private var retriedTyped = 0
    private var retriedBarcode = 0

    private fun sheet(state: InboxSheetState, initialText: String = "") = rule.setContent {
        YoinTheme {
            InboxAddSheetContent(
                state = state,
                onPaste = {},
                onPasteText = { submitted += it },
                onAdd = {},
                onModeChange = {},
                autoFocus = false,
                onPickImages = { picks++ },
                onTakePhoto = { photos++ },
                onRetryTyped = { retriedTyped++ },
                onRetryBarcode = { retriedBarcode++ },
                initialText = initialText,
            )
        }
    }

    private fun fieldHolds(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(text))

    // ── Enter in 链接和文本 ───────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_submitTheWords_onEnter_withoutBreakingTheLine() {
        sheet(InboxSheetState(open = true), initialText = "that Ajala song")
        val field = rule.onNode(hasSetTextAction())
        field.requestFocus()
        field.performKeyInput { pressKey(Key.Enter) }
        rule.waitForIdle()
        assertEquals(listOf("that Ajala song"), submitted)
        field.assert(fieldHolds("that Ajala song"))

        field.performKeyInput { pressKey(Key.NumPadEnter) }
        rule.waitForIdle()
        assertEquals("the number pad's Enter too", 2, submitted.size)
    }

    @Test
    fun should_breakTheLine_onShiftEnter() {
        sheet(InboxSheetState(open = true), initialText = "Ajala")
        val field = rule.onNode(hasSetTextAction())
        field.requestFocus()
        field.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Enter) } }
        rule.waitForIdle()
        assertEquals(emptyList<String>(), submitted)
        // The line broken where the cursor is (at the start: the words were put in, not typed).
        field.assert(fieldHolds("\nAjala"))
    }

    @Test
    fun should_submitNothing_onEnter_inAnEmptyField() {
        sheet(InboxSheetState(open = true))
        val field = rule.onNode(hasSetTextAction())
        field.requestFocus()
        field.performKeyInput { pressKey(Key.Enter) }
        rule.waitForIdle()
        assertEquals(emptyList<String>(), submitted)
        field.assert(fieldHolds(""))
    }

    // ── the barcode page's way to another picture ──────────────────────────────────────────────────────

    private fun barcode(barcode: InboxBarcodeState, origin: InboxOrigin?) =
        sheet(InboxSheetState(open = true, mode = InboxSheetMode.Barcode, barcode = barcode, barcodeOrigin = origin))

    @Test
    fun should_offerPickingAgain_when_thePictureWasPicked() {
        barcode(InboxBarcodeState.None("0602445789011"), InboxOrigin.Picked)
        rule.onNodeWithText("Take another").assertDoesNotExist()
        rule.onNodeWithText("Pick pictures").assertIsDisplayed().performClick()
        assertEquals(1, picks)
        assertEquals(0, photos)
    }

    @Test
    fun should_offerAnotherPhoto_when_thePictureWasTaken() {
        barcode(InboxBarcodeState.None("0602445789011"), InboxOrigin.Camera)
        rule.onNodeWithText("Pick pictures").assertDoesNotExist()
        rule.onNodeWithText("Take another").assertIsDisplayed().performClick()
        assertEquals(1, photos)
        assertEquals(0, picks)
    }

    @Test
    @Config(qualifiers = "zh-rCN")
    fun should_offerPickingAgain_inChinese_too() {
        barcode(InboxBarcodeState.None("0602445789011"), InboxOrigin.Picked)
        rule.onNodeWithText("重新拍照").assertDoesNotExist()
        rule.onNodeWithText("选图片").assertIsDisplayed()
    }

    // ── a look-up that didn't go through ──────────────────────────────────────────────────────────────

    @Test
    fun should_sayItCouldntConnect_withRetry_when_musicBrainzFailed() {
        barcode(InboxBarcodeState.Failed("0602445789011"), InboxOrigin.Camera)
        rule.onNodeWithText("No album found for this barcode").assertDoesNotExist()
        rule.onNodeWithText("Couldn't connect. Try again.").assertIsDisplayed()
        rule.onNodeWithText("Retry").performClick()
        assertEquals(1, retriedBarcode)
        rule.onNodeWithText("Take another").assertIsDisplayed()
    }

    @Test
    fun should_sayItCouldntConnect_withRetry_when_theWordsLookUpFailed() {
        sheet(InboxSheetState(open = true, mode = InboxSheetMode.Text, text = InboxTextState.Failed("that Ajala song")))
        rule.onNodeWithText("No song found").assertDoesNotExist()
        rule.onNodeWithText("Couldn't connect. Try again.").assertIsDisplayed()
        rule.onNodeWithText("Retry").performClick()
        assertEquals(1, retriedTyped)
    }

    @Test
    @Config(qualifiers = "zh-rCN")
    fun should_sayItCouldntConnect_inChinese_too() {
        barcode(InboxBarcodeState.Failed("0602445789011"), InboxOrigin.Picked)
        rule.onNodeWithText("无法连接，请重试。").assertIsDisplayed()
        rule.onNodeWithText("重试").assertIsDisplayed()
        rule.onNodeWithText("未找到此条形码对应的专辑").assertDoesNotExist()
    }
}
