package com.gpo.yoin.ui.nowplaying

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The images' feet (owner device check 2026-11-25): a Note story's 「写于 …」 keeps its distance from the
 * mark and is never cut, even zoomed in; About is signed by the AI only when the AI wrote something on it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w400dp-h800dp")
class ShareImageTest {

    @get:Rule
    val rule = createComposeRule()

    private var shown by mutableStateOf<Triple<ShareContent, ShareLayout, LyricsShareFormat>?>(null)
    private var brand by mutableStateOf(StoryBrandDefault)
    private var started = false

    private fun draw(
        content: ShareContent,
        layout: ShareLayout,
        format: LyricsShareFormat,
        storyBrand: StoryBrand = StoryBrandDefault,
    ) {
        if (!started) {
            started = true
            rule.setContent {
                YoinTheme {
                    CompositionLocalProvider(LocalStoryBrand provides brand) {
                        shown?.let { (c, l, f) -> ShareImage(content = c, layout = l, format = f, tone = ShareTone.Soft) }
                    }
                }
            }
        }
        rule.runOnIdle {
            shown = Triple(content, layout, format)
            brand = storyBrand
        }
        rule.waitForIdle()
    }

    /** The text's own (unclipped) box lies inside the image: nothing of it is cut off at the card's edge. */
    private fun assertInsideImage(text: String) {
        val image = rule.onNodeWithTag(ShareImageTag).getBoundsInRoot()
        val line = rule.onNode(hasText(text, substring = true)).getUnclippedBoundsInRoot()
        assertTrue("“$text” ends at ${line.right}, image at ${image.right}", line.right <= image.right)
        assertTrue("“$text” starts at ${line.left}", line.left >= image.left)
    }

    @Test
    fun should_keepTheDateOffTheTideCode_andTheWholeDate_when_aNoteStoryIsZoomedIn() =
        assertStoryFeet(written = "Written", from = "From Yoin")

    @Test
    @Config(qualifiers = "zh-rCN-w400dp-h800dp")
    fun should_keepTheDateOffTheTideCode_when_aChineseNoteStoryIsZoomedIn() =
        assertStoryFeet(written = "写于", from = "来自 Yoin")

    /**
     * 51 (2026-12-21): a story's foot drops "Yoin" (or moves it to its own line as "From Yoin"), and the date never
     * runs into the 潮汐码's place after the mark, at the longest dates; a Card keeps "Yoin" beside the mark.
     */
    private fun assertStoryFeet(written: String, from: String) {
        for (storyBrand in StoryBrand.entries) {
            for (createdAt in LongDates) {
                val content = PreviewShareContent.copy(note = PreviewShareContent.note!!.copy(createdAt = createdAt))
                for (layout in listOf(ShareLayout.NoteBig, ShareLayout.NoteTimeline)) {
                    draw(content, layout, LyricsShareFormat.Story, storyBrand)
                    val what = "$layout $storyBrand $createdAt"
                    when (storyBrand) {
                        StoryBrand.MarkOnly -> rule.onAllNodesWithTag(ShareWordmarkTag, useUnmergedTree = true).assertCountEquals(0)
                        StoryBrand.OwnLine -> rule.onNodeWithText(from).assertExists()
                    }
                    rule.onNodeWithText("Yoin").assertDoesNotExist()
                    val mark = rule.onNodeWithTag(ShareMarkTag, useUnmergedTree = true).getBoundsInRoot()
                    val zoom = (mark.right - mark.left) / FootCodeHeight
                    // The code's box: after the mark, as tall as it, its width at the story's zoom (+ the sign's gap).
                    val codeLeft = mark.right + FootCodeGap * zoom
                    val codeRight = mark.right + (FootCodeGap + FootCodeWidth + 16.dp) * zoom
                    val text = rule.onNode(hasText(written, substring = true)).getUnclippedBoundsInRoot()
                    val clear = text.top >= mark.bottom || text.left >= codeRight || text.right <= codeLeft
                    assertTrue("$what: date $text over the code ($codeLeft–$codeRight, mark $mark)", clear)
                    assertInsideImage(written)
                    // The sign's text stays inside its own slot (wrapping, never running under the mark).
                    val sign = rule.onNodeWithTag(ShareSignTag).getBoundsInRoot()
                    assertTrue("$what: text starts ${text.left}, slot ${sign.left}", text.left >= sign.left - 0.5.dp)
                    if (storyBrand == StoryBrand.OwnLine) {
                        // "From Yoin" has its own place: the date is beside it or under it, never over it.
                        val brand = rule.onNodeWithText(from).getBoundsInRoot()
                        val apart = text.top >= brand.bottom || text.left >= brand.right || text.bottom <= brand.top
                        assertTrue("$what: date $text over \"$from\" $brand", apart)
                    }
                }
            }
        }
        draw(PreviewShareContent, ShareLayout.NoteBig, LyricsShareFormat.Card)
        val mark = rule.onNodeWithTag(ShareMarkTag, useUnmergedTree = true).getBoundsInRoot()
        val wordmark = rule.onNodeWithText("Yoin").getBoundsInRoot()
        assertTrue("a Card keeps \"Yoin\" beside the mark", wordmark.left > mark.right && wordmark.top < mark.bottom)
    }

    @Test
    fun should_signTheAi_only_when_theImageCarriesItsWords() {
        val creditsOnly = PreviewShareContent.copy(
            about = AboutSharePick(
                credits = listOf(ShareCredit("Composer", "Wu Qingfeng"), ShareCredit("Year", "2009", fact = true)),
                heading = "About",
                paragraph = null,
            ),
        )
        draw(creditsOnly, ShareLayout.AboutReceipt, LyricsShareFormat.Card)
        rule.onNode(hasText("By ", substring = true)).assertDoesNotExist()

        draw(PreviewShareContent, ShareLayout.AboutReceipt, LyricsShareFormat.Card)
        rule.onNode(hasText("By Gemini")).assertExists()
    }

    @Test
    fun should_setTheAisBoldBold_notPrintItsAsterisks_onEveryAboutLayout() {
        // iOS #352: the AI's **bold** printed as literal asterisks. Each About layout draws it as NP's About page does.
        val bold = PreviewShareContent.copy(
            about = AboutSharePick(
                credits = listOf(ShareCredit("Producer", "**Jay Chou**", ai = true)),
                heading = "About",
                paragraph = "Written for his **grandmother** in 2003.",
            ),
        )
        for (layout in listOf(ShareLayout.AboutReceipt, ShareLayout.AboutQuote, ShareLayout.AboutLiner)) {
            draw(bold, layout, LyricsShareFormat.Card)
            rule.onNode(hasText("**", substring = true)).assertDoesNotExist()
            rule.onNode(hasText("Written for his grandmother in 2003.")).assertExists()
            rule.onNode(hasText("Jay Chou")).assertExists()
        }
    }

    @Test
    fun should_drawEveryStory_when_theNoteHasAMentionChip() {
        // A mention's pill holds a SubcomposeLayout: the story's fit must not ask it for intrinsics.
        for (layout in ShareLayout.entries) {
            draw(RichShareContent, layout, LyricsShareFormat.Story)
            val image = rule.onNodeWithTag(ShareImageTag).getBoundsInRoot()
            assertTrue("$layout story is 640 tall", ((image.bottom - image.top) - 640.dp).value in -0.5f..0.5f)
        }
        draw(RichShareContent, ShareLayout.NoteBig, LyricsShareFormat.Story)
        rule.onNode(hasText("南北寻光", substring = true)).assertExists()
    }

    private companion object {
        /** The longest dates: September 30, 2026 (en) and 2026年12月31日 (zh), noon UTC. */
        val LongDates = listOf(1_790_769_600_000L, 1_798_718_400_000L)
    }
}
