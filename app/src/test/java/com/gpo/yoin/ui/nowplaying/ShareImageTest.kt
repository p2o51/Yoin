package com.gpo.yoin.ui.nowplaying

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.font.FontWeight
import com.gpo.yoin.shared.share.YoinShareCards
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The images' feet (owner device check 2026-11-25): a Note story's 「写于 …」 is never cut, even zoomed in, and
 * the brand sits on the backdrop under the card (2026-12-21); About is signed by the AI only when the AI wrote
 * something on it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w400dp-h800dp")
class ShareImageTest {

    @get:Rule
    val rule = createComposeRule()

    private var shown by mutableStateOf<Triple<ShareContent, ShareLayout, LyricsShareFormat>?>(null)
    private var brand by mutableStateOf(StoryBrandDefault)
    private var code by mutableStateOf<Long?>(null)
    private var started = false

    /** Told the dot paper's dots' colour as it comes out on the paper. */
    private var shownInk: (Color) -> Unit = {}

    private fun draw(
        content: ShareContent,
        layout: ShareLayout,
        format: LyricsShareFormat,
        storyBrand: StoryBrand = StoryBrandDefault,
        tideCode: Long? = null,
    ) {
        if (!started) {
            started = true
            rule.setContent {
                YoinTheme {
                    val scheme = MaterialTheme.colorScheme
                    SideEffect { shownInk(scheme.outlineVariant.copy(alpha = DotPaperAlpha).compositeOver(scheme.surface)) }
                    CompositionLocalProvider(LocalStoryBrand provides brand, LocalShareTideCode provides code) {
                        shown?.let { (c, l, f) -> ShareImage(content = c, layout = l, format = f, tone = ShareTone.Soft) }
                    }
                }
            }
        }
        rule.runOnIdle {
            shown = Triple(content, layout, format)
            brand = storyBrand
            code = tideCode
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
    fun should_putTheBrandOnTheBackdrop_andTheDateOnItsOwnLine_when_aNoteStoryIsZoomedIn() =
        assertStoryFeet(written = "Written", from = "From Yoin")

    @Test
    @Config(qualifiers = "zh-rCN-w400dp-h800dp")
    fun should_putTheBrandOnTheBackdrop_when_aChineseNoteStoryIsZoomedIn() =
        assertStoryFeet(written = "写于", from = "来自 Yoin")

    /**
     * 51 (2026-12-21): a story's brand leaves the card for the backdrop under it, the code (or the mark) at the
     * bottom left, "From Yoin" at the bottom right, inside the frame's chrome margin; the card keeps only its date,
     * on its own line at the right, whole at the longest dates. A Card keeps its foot: the code, or the mark + "Yoin".
     */
    private fun assertStoryFeet(written: String, from: String) {
        for (storyBrand in StoryBrand.entries) {
            for (tideCode in listOf(null, SomeCode)) {
                for (createdAt in LongDates) {
                    val content = PreviewShareContent.copy(note = PreviewShareContent.note!!.copy(createdAt = createdAt))
                    for (layout in listOf(ShareLayout.NoteBig, ShareLayout.NoteTimeline)) {
                        draw(content, layout, LyricsShareFormat.Story, storyBrand, tideCode)
                        assertStoryFoot("$layout $storyBrand $tideCode $createdAt", written, from, storyBrand, tideCode)
                    }
                }
            }
        }
        draw(PreviewShareContent, ShareLayout.NoteBig, LyricsShareFormat.Card)
        val mark = rule.onNodeWithTag(ShareMarkTag, useUnmergedTree = true).getBoundsInRoot()
        val wordmark = rule.onNodeWithText("Yoin").getBoundsInRoot()
        assertTrue("a Card keeps \"Yoin\" beside the mark", wordmark.left > mark.right && wordmark.top < mark.bottom)
        draw(PreviewShareContent, ShareLayout.NoteBig, LyricsShareFormat.Card, tideCode = SomeCode)
        val codeBox = rule.onNodeWithTag(ShareTideCodeTag, useUnmergedTree = true).getBoundsInRoot()
        rule.onNodeWithText("Yoin").assertDoesNotExist()
        assertTrue("a Card's code is 22dp tall", ((codeBox.bottom - codeBox.top) - FootCodeHeight).value in -0.5f..0.5f)
        val date = rule.onNode(hasText(written, substring = true)).getUnclippedBoundsInRoot()
        assertTrue("a Card's date $date clear of its code $codeBox", date.left >= codeBox.right)
    }

    /** YOI-246: a shared image of any layout carries its song's code, whole, once; without a code the mark alone, as before. */
    @Test
    fun should_printTheCode_onEveryLayout_asCardAndAsStory() {
        for (layout in ShareLayout.entries) {
            for (format in LyricsShareFormat.entries) {
                draw(PreviewShareContent, layout, format, tideCode = SomeCode)
                rule.onAllNodesWithTag(ShareTideCodeTag, useUnmergedTree = true).assertCountEquals(1)
                val image = rule.onNodeWithTag(ShareImageTag).getBoundsInRoot()
                val box = rule.onNodeWithTag(ShareTideCodeTag, useUnmergedTree = true).getUnclippedBoundsInRoot()
                val inside = box.left >= image.left && box.right <= image.right && box.top >= image.top && box.bottom <= image.bottom
                assertTrue("$layout $format: the code $box in the image $image", inside)
                rule.onAllNodesWithTag(ShareMarkTag, useUnmergedTree = true).assertCountEquals(0)
                draw(PreviewShareContent, layout, format)
                rule.onAllNodesWithTag(ShareTideCodeTag, useUnmergedTree = true).assertCountEquals(0)
                rule.onAllNodesWithTag(ShareMarkTag, useUnmergedTree = true).assertCountEquals(1)
            }
        }
    }

    /** The clipping's dot paper has no dots where the code stands: a reader can't tell them from the code's at a chat's size. */
    @Test
    @Config(qualifiers = "en-w400dp-h800dp-xxhdpi")
    fun should_leaveThePaperBlankBehindTheCode_when_aClippingPrintsOne() {
        var ink = Color.Unspecified
        shownInk = { ink = it }
        for (format in LyricsShareFormat.entries) {
            /** How many of the paper dots' pixels lie in [area] (the code's place), and in the whole image. */
            fun paperDots(area: DpRect?): Pair<Int, Int> {
                val image = rule.onNodeWithTag(ShareImageTag)
                val origin = image.getBoundsInRoot()
                val pixels = image.captureToImage().toPixelMap()
                val scale = pixels.width / (origin.right - origin.left).value
                var inside = 0
                var all = 0
                for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
                    val pixel = pixels[x, y]
                    val off = maxOf(abs(pixel.red - ink.red), abs(pixel.green - ink.green), abs(pixel.blue - ink.blue))
                    if (off > 0.01f) continue
                    all++
                    val at = DpOffset(origin.left + (x / scale).dp, origin.top + (y / scale).dp)
                    if (area != null && at.x in area.left..area.right && at.y in area.top..area.bottom) inside++
                }
                return inside to all
            }
            draw(PreviewShareContent, ShareLayout.NoteClipping, format, tideCode = SomeCode)
            val code = rule.onNodeWithTag(ShareTideCodeTag, useUnmergedTree = true).getBoundsInRoot()
            val (behind, elsewhere) = paperDots(code)
            assertEquals("$format: paper dots behind the code", 0, behind)
            assertTrue("$format: the paper keeps its dots elsewhere ($elsewhere)", elsewhere > 200)
            draw(PreviewShareContent, ShareLayout.NoteClipping, format)
            assertTrue("$format: without a code the paper is whole", paperDots(code).first > 0)
        }
    }

    /** A poster's code stands where the mark stands; a title that needs that room is not cut for it, the code goes under it. */
    @Test
    fun should_putThePostersCodeUnderTheSong_when_theTitleNeedsTheRoom() {
        for (format in LyricsShareFormat.entries) {
            fun boxes(title: String) = PreviewShareContent.copy(song = PreviewShareContent.song.copy(title = title)).let { content ->
                draw(content, ShareLayout.LyricsPoster, format, tideCode = SomeCode)
                rule.onNodeWithText(title).getBoundsInRoot() to
                    rule.onNodeWithTag(ShareTideCodeTag, useUnmergedTree = true).getBoundsInRoot()
            }
            val (short, beside) = boxes("Short")
            assertTrue("$format: $beside beside $short", beside.left >= short.right && beside.top < short.bottom + 22.dp)
            val (long, under) = boxes("A title far too long for half a row")
            assertTrue("$format: $under under $long", under.top >= long.bottom && under.left < long.left)
        }
    }

    @Test
    fun should_keepTheSignOnOneLineClearOfTheCode_when_theDateIsLongAndTheSystemFontLarge() =
        assertCodedFeet(written = "Written", ai = "By Gemini")

    @Test
    @Config(qualifiers = "zh-rCN-w400dp-h800dp")
    fun should_keepTheSignOnOneLineClearOfTheCode_inChinese() =
        assertCodedFeet(written = "写于", ai = "Gemini")

    /** The code is wider since the mark grew (2026-12-22): every signed layout's foot still has room, Card and Story (a clipping has no sign). */
    private fun assertCodedFeet(written: String, ai: String) {
        RuntimeEnvironment.setFontScale(2f)
        val signs = listOf(
            written to listOf(ShareLayout.NoteBig, ShareLayout.NoteTimeline),
            ai to listOf(ShareLayout.AboutReceipt, ShareLayout.AboutQuote, ShareLayout.AboutLiner),
        )
        for (createdAt in LongDates) {
            val content = PreviewShareContent.copy(note = PreviewShareContent.note!!.copy(createdAt = createdAt))
            for ((text, layouts) in signs) {
                for (layout in layouts) {
                    for (format in LyricsShareFormat.entries) {
                        val what = "$layout $format $createdAt"
                        draw(content, layout, format, tideCode = SomeCode)
                        val image = rule.onNodeWithTag(ShareImageTag).getBoundsInRoot()
                        val code = rule.onNodeWithTag(ShareTideCodeTag, useUnmergedTree = true).getBoundsInRoot()
                        val slot = hasAnyAncestor(hasTestTag(ShareSignTag))
                        val sign = rule.onNode(hasText(text, substring = true) and slot, useUnmergedTree = true).getUnclippedBoundsInRoot()
                        val clear = sign.left >= code.right + 8.dp || sign.bottom <= code.top || sign.top >= code.bottom
                        assertTrue("$what: sign $sign clear of the code $code", clear)
                        assertTrue("$what: sign $sign inside $image", sign.left >= image.left && sign.right <= image.right)
                        // One line of labelMedium (16dp), zoomed at most 1.4×; two would be 32dp or more.
                        assertTrue("$what: sign $sign on one line", (sign.bottom - sign.top) < 26.dp)
                    }
                }
            }
        }
    }

    private fun assertStoryFoot(what: String, written: String, from: String, storyBrand: StoryBrand, tideCode: Long?) {
        val image = rule.onNodeWithTag(ShareImageTag).getBoundsInRoot()
        val row = rule.onNodeWithTag(StoryBrandRowTag, useUnmergedTree = true).getBoundsInRoot()
        // The row is on the backdrop, inside the frame: clear of the chrome a story app draws at the edges.
        val margin = (YoinShareCards.storyMarginVerticalDp - 0.5f).dp
        assertTrue("$what: row $row in the frame of $image", row.bottom <= image.bottom - margin && row.top >= image.top + margin)
        assertTrue("$what: row $row inside the side margins", row.left >= image.left + 27.5.dp && row.right <= image.right - 27.5.dp)
        // The code (or the mark) at the start of the row; "From Yoin" at its end, not bold but its brand.
        val brandMark = rule.onAllNodesWithTag(if (tideCode != null) ShareTideCodeTag else ShareMarkTag, useUnmergedTree = true)
        brandMark.assertCountEquals(1)
        val markBox = brandMark.onFirst().getBoundsInRoot()
        assertTrue("$what: brand $markBox starts the row $row", (markBox.left - row.left).value in -0.5f..0.5f)
        // The code is larger on the backdrop than a card's; the mark alone is not, and the row is as tall either way.
        val brandHeight = if (tideCode != null) StoryCodeHeight else FootCodeHeight
        assertTrue("$what: brand $markBox is $brandHeight tall", ((markBox.bottom - markBox.top) - brandHeight).value in -0.5f..0.5f)
        assertTrue("$what: row $row is $StoryCodeHeight tall", ((row.bottom - row.top) - StoryCodeHeight).value in -0.5f..0.5f)
        rule.onAllNodesWithTag(ShareWordmarkTag, useUnmergedTree = true).assertCountEquals(0)
        when (storyBrand) {
            StoryBrand.MarkOnly -> rule.onAllNodesWithTag(ShareFromBrandTag, useUnmergedTree = true).assertCountEquals(0)
            StoryBrand.OwnLine -> {
                val brand = rule.onNodeWithText(from).getBoundsInRoot()
                assertTrue("$what: \"$from\" $brand ends the row $row", (brand.right - row.right).value in -0.5f..0.5f)
                assertTrue("$what: \"$from\" $brand clear of $markBox", brand.left >= markBox.right + 15.5.dp)
            }
        }
        // The date: in the card above the row, at the right, whole, on a line of its own.
        val date = rule.onNode(hasText(written, substring = true)).getUnclippedBoundsInRoot()
        assertTrue("$what: date $date above the row $row", date.bottom <= row.top)
        assertTrue("$what: date $date on the right", date.right > (image.left + image.right) / 2)
        assertInsideImage(written)
        val sign = rule.onNodeWithTag(ShareSignTag).getBoundsInRoot()
        assertTrue("$what: date starts ${date.left}, slot ${sign.left}", date.left >= sign.left - 0.5.dp)
    }

    @Test
    fun should_setOnlyTheBrandAsTheWordmark_inFromYoin() {
        // 51 (2026-12-21): 「来自」 / "From" regular; only "Yoin" is the bold rounded wordmark. The translation places it.
        for ((template, text, at) in listOf(Triple("From %1\$s", "From Yoin", 5), Triple("来自 %1\$s", "来自 Yoin", 3))) {
            val styled = fromBrandText(template, "Yoin")
            assertEquals(text, styled.text)
            val span = styled.spanStyles.single()
            assertEquals(at until at + 4, span.start until span.end)
            assertEquals(FontWeight.SemiBold, span.item.fontWeight)
        }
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

        /** A code ID to print. */
        const val SomeCode = 123_456_789L
    }
}
