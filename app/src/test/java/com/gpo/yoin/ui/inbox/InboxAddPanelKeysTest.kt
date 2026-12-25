package com.gpo.yoin.ui.inbox

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.inbox.InboxDraft
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.image.ImageNameReader
import com.gpo.yoin.data.inbox.image.InboxImages
import com.gpo.yoin.data.inbox.image.InboxPictureCode
import com.gpo.yoin.data.inbox.image.NamesBy
import com.gpo.yoin.data.recognition.RecognitionError
import com.gpo.yoin.ui.addpanel.AddPanelButton
import com.gpo.yoin.ui.addpanel.AddPanelHost
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The add panel's keys, by touch, by a hardware keyboard and by name (Inbox v3; YOI-146's rules with it): Enter in the
 * field is the keyboard's Done, a look-up that didn't go through says it couldn't connect with 重试, and nothing found is
 * added before it is said.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp")
class InboxAddPanelKeysTest {
    @get:Rule
    val rule = createComposeRule()

    private val calls = mutableListOf<String>()
    private var sheet by mutableStateOf(InboxSheetState())

    private fun said(what: String): () -> Unit = { calls += what }

    private fun panel(state: InboxSheetState, initialText: String = "", keyboard: Boolean = false) {
        sheet = state
        rule.setContent {
            val input = LocalInputModeManager.current
            // Out of touch mode, where buttons take focus.
            LaunchedEffect(Unit) { if (keyboard) input.requestInputMode(InputMode.Keyboard) }
            YoinTheme {
                AddPanelHost {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
                            AddPanelButton(open = sheet.open, label = "+", onClick = said("plus"), modifier = Modifier.testTag("plus")) {
                                InboxAddPanel(
                                    state = it,
                                    sheet = sheet,
                                    actions = InboxAddActions(
                                        close = {
                                            calls += "close"
                                            sheet = sheet.copy(open = false)
                                        },
                                        openCamera = said("camera"),
                                        pickImages = said("pictures"),
                                        pickAudio = said("audio"),
                                        identify = { calls += "listen" },
                                        pasteText = { text, typed -> calls += "$text/$typed" },
                                        add = { hit -> calls += "add ${hit.key}" },
                                        retryTyped = said("typed again"),
                                        retryBarcode = said("barcode again"),
                                        takeSight = said("take"),
                                        openShotPage = said("results"),
                                        closeShotPage = said("back to the photo"),
                                        saveShot = said("save"),
                                        addRecognized = said("add heard"),
                                    ),
                                    finder = StillFinder.of { null },
                                    initialText = initialText,
                                )
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private val hit = InboxHitUi(
        key = "h",
        kind = InboxKind.Song,
        title = "Ajala",
        line = "Ezra Collective",
        coverUrl = null,
        inInbox = false,
        draft = InboxDraft(InboxKind.Song, "Ajala", "Ezra Collective", origin = InboxOrigin.Searched),
    )

    private fun shot(origin: InboxOrigin, hits: List<InboxHitUi> = emptyList(), page: Boolean = false, failed: Boolean = false, look: InboxImages.Look? = null) = InboxShot(
        image = InboxImages.SharedImage("p.jpg", "image/jpeg", 3L) { ByteArrayInputStream(byteArrayOf(1, 2, 3)) },
        model = null,
        origin = origin,
        hits = hits,
        page = page,
        failed = failed,
        look = look,
    )

    private fun fieldHolds(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(text))

    // ── the ways in ──

    @Test
    fun should_offerEachWayIn_byName() {
        panel(InboxSheetState(open = true, canRecognize = true))
        rule.onNodeWithText("Photos").performClick()
        rule.onNodeWithText("Take photo").performClick()
        rule.onNodeWithText("Audio").performClick()
        rule.onNodeWithText("Identify song").performClick()
        assertEquals(listOf("pictures", "camera", "audio", "listen"), calls)
    }

    @Test
    fun should_leaveOutListening_when_noRecognizerIsReady() {
        panel(InboxSheetState(open = true, canRecognize = false))
        rule.onNodeWithText("Identify song").assertDoesNotExist()
        rule.onNodeWithText("Photos").assertIsDisplayed()
    }

    @Test
    fun should_close_onEsc_andGiveTheButtonBack() {
        panel(InboxSheetState(open = true))
        val field = rule.onNode(hasSetTextAction())
        field.requestFocus()
        field.performKeyInput { pressKey(Key.Escape) }
        rule.waitForIdle()
        assertEquals(listOf("close"), calls)
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
        rule.onNodeWithContentDescription("+").performClick()
        assertEquals("plus", calls.last())
        rule.onNodeWithContentDescription("Close").assertDoesNotExist()
    }

    // ── Enter in the field ──

    @Test
    fun should_submitTheWords_onEnter_withoutBreakingTheLine() {
        panel(InboxSheetState(open = true), initialText = "that Ajala song")
        val field = rule.onNode(hasSetTextAction())
        field.requestFocus()
        field.performKeyInput { pressKey(Key.Enter) }
        rule.waitForIdle()
        assertEquals(listOf("that Ajala song/true"), calls)
        field.assert(fieldHolds("that Ajala song"))

        field.performKeyInput { pressKey(Key.NumPadEnter) }
        rule.waitForIdle()
        assertEquals("the number pad's Enter too", 2, calls.size)
    }

    @Test
    fun should_breakTheLine_onShiftEnter() {
        panel(InboxSheetState(open = true), initialText = "Ajala")
        val field = rule.onNode(hasSetTextAction())
        field.requestFocus()
        field.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Enter) } }
        rule.waitForIdle()
        assertEquals(emptyList<String>(), calls)
        val held = field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        assertEquals("Ajala", held.replace("\n", ""))
        assertEquals("one line more", 1, held.count { it == '\n' })
    }

    @Test
    fun should_submitNothing_onEnter_inAnEmptyField() {
        panel(InboxSheetState(open = true))
        val field = rule.onNode(hasSetTextAction())
        field.requestFocus()
        field.performKeyInput { pressKey(Key.Enter) }
        rule.waitForIdle()
        assertEquals(emptyList<String>(), calls)
        field.assert(fieldHolds(""))
    }

    // ── a picture ──

    @Test
    fun should_offerSavingAndTheResults_withoutWaiting_onAPhoto() {
        // The shape that is looking never rests.
        rule.mainClock.autoAdvance = false
        panel(InboxSheetState(open = true, mode = InboxSheetMode.Shot, shot = shot(InboxOrigin.Camera).copy(looking = true)))
        rule.mainClock.advanceTimeBy(1_500)
        rule.onNodeWithText("Save").performClick()
        rule.onNodeWithContentDescription("Results").performClick()
        assertEquals(listOf("save", "results"), calls)
    }

    @Test
    fun should_addAFoundSong_fromUnderThePhoto_onlyWhenItIsSaid() {
        panel(InboxSheetState(open = true, mode = InboxSheetMode.Shot, shot = shot(InboxOrigin.Camera, listOf(hit))))
        rule.onNodeWithText("Ajala").assertIsDisplayed()
        assertEquals(emptyList<String>(), calls)
        rule.onNodeWithContentDescription("Add to Inbox Ajala").performClick()
        assertEquals(listOf("add h"), calls)
    }

    @Test
    fun should_goBackToThePhoto_onEsc_fromTheResults() {
        panel(InboxSheetState(open = true, mode = InboxSheetMode.Shot, shot = shot(InboxOrigin.Camera, listOf(hit), page = true)), keyboard = true)
        rule.onNodeWithText("Ajala").assertIsDisplayed()
        // The page behind closes it too: the ✕ is the one on top.
        val close = rule.onAllNodesWithContentDescription("Close").onLast()
        close.requestFocus()
        close.performKeyInput { pressKey(Key.Escape) }
        assertEquals(listOf("back to the photo"), calls)
    }

    @Test
    fun should_offerPickingAgain_when_thePickedPictureHasNoAlbum() {
        panel(barcode(InboxBarcodeState.None("0602445789011")))
        rule.onNodeWithText("No album found for this barcode").assertIsDisplayed()
        rule.onNodeWithContentDescription("Pick pictures").performClick()
        assertEquals(listOf("pictures"), calls)
    }

    private fun barcode(barcode: InboxBarcodeState) = InboxSheetState(
        open = true,
        mode = InboxSheetMode.Barcode,
        barcode = barcode,
        barcodeOrigin = InboxOrigin.Picked,
        shot = shot(InboxOrigin.Picked),
    )

    // ── the shutter ──

    @Test
    fun should_makeTheShutterTheAction_once_theCodeIsKnown() {
        val code = InboxPictureCode.Barcode("0602445789011")
        panel(InboxSheetState(open = true, mode = InboxSheetMode.Camera))
        rule.onNodeWithContentDescription("Take photo").assertExists()
        rule.onNodeWithContentDescription("Add to Inbox Ajala").assertDoesNotExist()

        sheet = sheet.copy(sight = InboxSight.Found(code, hit))
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Add to Inbox Ajala").performClick()
        assertEquals(listOf("take"), calls)
    }

    @Test
    fun should_sayWhatToDo_when_theCameraIsRefused() {
        panel(InboxSheetState(open = true, mode = InboxSheetMode.Camera, camera = InboxCameraAccess.Denied))
        rule.onNodeWithText("Allow camera").performClick()
        assertEquals(listOf("camera"), calls)
        rule.onNodeWithContentDescription("Take photo").assertDoesNotExist()
    }

    // ── listening ──

    @Test
    fun should_addWhatWasHeard_onlyWhenItIsSaid_orListenAgain() {
        panel(InboxSheetState(open = true, mode = InboxSheetMode.Recognize, canRecognize = true, recognize = InboxRecognizeState.Found(hit)))
        assertEquals(emptyList<String>(), calls)
        rule.onNodeWithText("Add to Inbox").performClick()
        rule.onNodeWithContentDescription("Retry").performClick()
        assertEquals(listOf("add heard", "listen"), calls)
    }

    @Test
    fun should_offerOnlyAnotherTry_when_nothingWasHeard() {
        panel(InboxSheetState(open = true, mode = InboxSheetMode.Recognize, canRecognize = true, recognize = InboxRecognizeState.NoMatch))
        rule.onNodeWithText("Add to Inbox").assertDoesNotExist()
        rule.onNodeWithText("Retry").performClick()
        assertEquals(listOf("listen"), calls)
    }

    @Test
    fun should_sayItCouldntConnect_when_theSongServiceDidntAnswer() {
        panel(
            InboxSheetState(
                open = true,
                mode = InboxSheetMode.Recognize,
                canRecognize = true,
                recognize = InboxRecognizeState.Failed(RecognitionError.Network),
            ),
        )
        rule.onNodeWithText("Retry").assertIsDisplayed()
    }

    // ── where the words were read, and whether they were ──

    private val byTheAiService = InboxImages.Look(null, ImageNameReader.Read(emptyList(), NamesBy.Cloud), emptyList())

    @Test
    fun should_sayTheWordsWentToTheAiService_when_itReadTheTypedOnes() {
        val text = InboxSheetState(open = true, mode = InboxSheetMode.Text, text = InboxTextState.Found("ajala", listOf(hit)))
        panel(text.copy(textSent = true))
        rule.onNodeWithText("The words read here go to the AI service you set up").assertIsDisplayed()
        sheet = text
        rule.waitForIdle()
        rule.onNodeWithText("The words read here go to the AI service you set up").assertDoesNotExist()
    }

    @Test
    fun should_sayTheWordsWentToTheAiService_onAPhotoNotKept() {
        panel(InboxSheetState(open = true, mode = InboxSheetMode.Shot, shot = shot(InboxOrigin.Camera, listOf(hit), look = byTheAiService)))
        rule.onNodeWithText("The words read here go to the AI service you set up").assertIsDisplayed()
    }

    @Test
    fun should_sayTheWordsWentToTheAiService_onThePhotosResults() {
        panel(InboxSheetState(open = true, mode = InboxSheetMode.Shot, shot = shot(InboxOrigin.Camera, page = true, look = byTheAiService)))
        rule.onNodeWithText("No song found").assertIsDisplayed()
        rule.onAllNodesWithText("The words read here go to the AI service you set up").onLast().assertIsDisplayed()
    }

    @Test
    fun should_sayTheReaderIsStillComing_notNoSong_when_thePhotoWasNotRead() {
        val unread = InboxImages.Look(null, null, null, InboxImages.Unread.Downloading)
        panel(InboxSheetState(open = true, mode = InboxSheetMode.Shot, shot = shot(InboxOrigin.Camera, page = true, failed = true, look = unread)))
        rule.onNodeWithText("No song found").assertDoesNotExist()
        rule.onAllNodesWithText("Downloading the text reader…").onLast().assertIsDisplayed()
    }

    // ── a look-up that didn't go through ──

    @Test
    fun should_sayItCouldntConnect_withRetry_when_theAlbumLookUpFailed() {
        panel(barcode(InboxBarcodeState.Failed("0602445789011")))
        rule.onNodeWithText("No album found for this barcode").assertDoesNotExist()
        rule.onNodeWithText("Couldn't connect. Try again.").assertIsDisplayed()
        rule.onNodeWithContentDescription("Retry").performClick()
        assertEquals(listOf("barcode again"), calls)
    }

    @Test
    fun should_sayItCouldntConnect_withRetry_when_theWordsLookUpFailed() {
        panel(InboxSheetState(open = true, mode = InboxSheetMode.Text, text = InboxTextState.Failed("that Ajala song")))
        rule.onNodeWithText("No song found").assertDoesNotExist()
        rule.onNodeWithText("Couldn't connect. Try again.").assertIsDisplayed()
        rule.onNodeWithContentDescription("Retry").performClick()
        assertEquals(listOf("typed again"), calls)
    }

    @Test
    @Config(qualifiers = "zh-rCN-w412dp-h915dp")
    fun should_sayItCouldntConnect_inChinese_too() {
        panel(barcode(InboxBarcodeState.Failed("0602445789011")))
        rule.onNodeWithText("无法连接，请重试。").assertIsDisplayed()
        rule.onNodeWithContentDescription("重试").assertIsDisplayed()
        rule.onNodeWithText("未找到此条形码对应的专辑").assertDoesNotExist()
    }
}
