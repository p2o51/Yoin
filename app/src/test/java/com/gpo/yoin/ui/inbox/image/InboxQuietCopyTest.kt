package com.gpo.yoin.ui.inbox.image

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.image.NamesBy
import com.gpo.yoin.ui.addpanel.AddPanelButton
import com.gpo.yoin.ui.addpanel.AddPanelHost
import com.gpo.yoin.ui.inbox.InboxAddActions
import com.gpo.yoin.ui.inbox.InboxAddPanel
import com.gpo.yoin.ui.inbox.InboxImageReading
import com.gpo.yoin.ui.inbox.InboxSheetState
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Inbox says what's there and leaves the explaining out (YOI-97, the Fold's device test): the "+" sheet's ways
 * in are each a name and a few words (YOI-146: the drop area's 选图片 moved there); a picture's page has no "read on this device" line and no "Check these" explainer; the
 * words picker has no how-to line once there are words. Only the text sent to the AI service is said, in the ⋯ menu.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w412dp-h915dp")
class InboxQuietCopyTest {

    @get:Rule
    val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val removed = listOf(
        "inbox_drop_body",
        // YOI-146: the drop area is gone (the "+" FAB opens the sheet).
        "inbox_drop_title",
        "inbox_drop_more",
        "inbox_image_privacy",
        "inbox_image_section_review",
        "inbox_image_section_review_body",
        "inbox_bigbang_hint",
        "share_inbox_image_body",
        // YOI-226: the field under the picture needs no hint.
        "inbox_image_pick_hint",
    )

    @Test
    fun should_haveNoExplainerStringsLeft() {
        removed.forEach { key ->
            assertEquals(key, 0, context.resources.getIdentifier(key, "string", context.packageName))
        }
    }

    @Test
    fun should_offerPicturesInTheAddPanel_byNameAlone() {
        rule.setContent {
            YoinTheme {
                AddPanelHost {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
                        AddPanelButton(open = true, label = "+", onClick = {}, modifier = Modifier.padding(16.dp)) {
                            InboxAddPanel(state = it, sheet = InboxSheetState(open = true), actions = InboxAddActions(pickImages = {}))
                        }
                    }
                }
            }
        }
        rule.onNodeWithText(context.getString(R.string.inbox_add_photos)).assertExists()
        rule.onNodeWithText(context.getString(R.string.inbox_add_text_hint)).assertExists()
        rule.onNodeWithText("Song names in a screenshot", substring = true).assertDoesNotExist()
    }

    private fun page(namesBy: NamesBy) = InboxImageScreenState(
        loaded = true,
        pictures = listOf(ImagePictureUi(OnePicture, "/nowhere.png", 1080, 2400, screenshot = true, text = "糸 中島みゆき", namesBy = namesBy)),
        reading = InboxImageReading.Done,
        songs = listOf(
            ImageSongUi("ito", ImageSongState.Review, "糸", "中島みゆき", "糸", "菅田将暉", null, saved = false).on(listOf(0)),
        ),
    )

    private fun show(state: InboxImageScreenState) = rule.setContent {
        YoinTheme { InboxImageScreen(state, object : InboxImageActions {}, onBack = {}, onLens = {}, does = ImageMenuDoes({}, {}, {}, {})) }
    }

    private fun openMenu() = rule.onNodeWithContentDescription(context.getString(R.string.inbox_image_more)).performClick()

    @Test
    fun should_showTheSongsToCheck_withoutExplainingThem_orSayingTheWordsStayedHere() {
        show(page(NamesBy.Device))
        rule.onNodeWithContentDescription("菅田将暉", substring = true).assertExists()
        rule.onNodeWithText("another song by that name", substring = true).assertDoesNotExist()
        openMenu()
        rule.onNodeWithText("never uploaded", substring = true).assertDoesNotExist()
        rule.onNodeWithText(context.getString(R.string.inbox_image_privacy_cloud)).assertDoesNotExist()
    }

    /** Said in the ⋯ menu, off the page itself. */
    @Test
    fun should_sayTheTextWentToTheAiService_when_itDid() {
        show(page(NamesBy.Cloud))
        rule.onNodeWithText(context.getString(R.string.inbox_image_privacy_cloud)).assertDoesNotExist()
        openMenu()
        rule.onNodeWithText(context.getString(R.string.inbox_image_privacy_cloud)).assertExists()
    }
}
