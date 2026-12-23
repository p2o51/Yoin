package com.gpo.yoin.ui.nowplaying

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.gpo.yoin.data.album.aboutRef
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.model.LyricCredit
import com.gpo.yoin.data.model.LyricCredits
import com.gpo.yoin.golden.rootBitmap
import com.gpo.yoin.ui.assertGlides
import com.gpo.yoin.ui.compositionsOf
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.framesOf
import com.gpo.yoin.ui.framesStillAskedForMs
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/** Now Playing's About: a new answer opens its own room, and "N more" pushes what is below it along. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp-xhdpi")
class AboutArrivalTest {

    @get:Rule
    val rule = createComposeRule()

    private fun row(kind: String, key: String, answer: String, song: String = "t") = SongAboutEntry(
        titleKey = song, artistKey = "a", albumKey = "al",
        titleDisplay = "T", artistDisplay = "A", albumDisplay = "AL",
        kind = kind, entryKey = key, promptText = "q-$key", titleText = "Title $key",
        answerText = answer, createdAt = 0L, updatedAt = 0L,
    )

    private val review = row(SongAboutEntry.KIND_CANONICAL, SongAboutEntry.CANON_REVIEW, "The review.")
    private val older = row(SongAboutEntry.KIND_ASK, "older", "The older answer.")
    private val oldest = row(SongAboutEntry.KIND_ASK, "oldest", "The oldest answer.")
    private val new = row(SongAboutEntry.KIND_ASK, "new", "The new answer.")

    @Test
    fun should_knowOnlyTheOneNewAnswerAsArriving_when_theRowsChange() {
        val had = listOf(review, older)
        assertEquals(new.aboutRef(), arrivedAnswer(had, listOf(review, new, older)))
        // The page's first rows, another song's, the same again, two at once, a row of the page itself, a blank one.
        assertNull(arrivedAnswer(null, listOf(review, new)))
        assertNull(arrivedAnswer(emptyList(), listOf(new)))
        assertNull(arrivedAnswer(had, listOf(row(SongAboutEntry.KIND_ASK, "x", "Else.", song = "other"))))
        assertNull(arrivedAnswer(had, had.toList()))
        assertNull(arrivedAnswer(had, listOf(review, new, older, oldest)))
        assertNull(arrivedAnswer(listOf(older), had))
        assertNull(arrivedAnswer(had, listOf(review, new.copy(answerText = " "), older)))
    }

    private var entries by mutableStateOf(emptyList<SongAboutEntry>())

    private fun setPane(first: List<SongAboutEntry>, profile: MotionProfile = MotionProfile.Full) {
        entries = first
        rule.setContent {
            CompositionLocalProvider(LocalMotionProfile provides profile) {
                YoinTheme { AboutFullscreenPane(aboutUiState = AboutUiState.Ready(entries), onRetryCanonical = {}) }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
    }

    private fun top(text: String) = rule.onNodeWithText(text).getUnclippedBoundsInRoot().top.value

    @Test
    fun should_glideTheOlderAnswersDown_when_aNewOneArrives() {
        setPane(listOf(review, older, oldest))
        val reviewTop = top("The review.")
        val section = top("The oldest answer.") - top("The older answer.")

        entries = listOf(review, new, older, oldest)
        val tops = rule.framesOf(frames = 70) { top("The older answer.") }

        assertGlides(tops, travel = section)
        assertEquals(reviewTop, top("The review."), 0f)
        // Landed: every section is as far from the next as before.
        assertEquals(section, top("The older answer.") - top("The new answer."), 0.6f)
    }

    @Test
    fun should_keepGoingFromWhereItIs_when_asecondAnswerArrivesOnTheWay() {
        setPane(listOf(review, older, oldest))
        val section = top("The oldest answer.") - top("The older answer.")
        val second = row(SongAboutEntry.KIND_ASK, "second", "The second answer.")

        entries = listOf(review, new, older, oldest)
        val first = rule.framesOf(frames = 6) { top("The older answer.") }
        entries = listOf(review, second, new, older, oldest)
        val rest = rule.framesOf(frames = 80) { top("The older answer.") }

        assertGlides(first.dropLast(1) + rest, travel = section * 2)
    }

    @Test
    fun should_composeTheSectionsOnlyAsItStartsAndLands_when_aNewAnswerArrives() {
        setPane(listOf(review, older, oldest))
        entries = listOf(review, new, older, oldest)
        // Four sections, over seventy frames.
        val composed = compositionsOf("AboutParagraphSection") { rule.framesOf(frames = 70) { 0f } }
        assertTrue("composed $composed times", composed in 1..12)
        assertEquals("a frame is still asked for", 0L, rule.framesStillAskedForMs())

        // The check itself: under way, frames are asked for.
        entries = listOf(review, row(SongAboutEntry.KIND_ASK, "more", "More."), new, older, oldest)
        rule.framesOf(frames = 4) { 0f }
        assertTrue(rule.framesStillAskedForMs() > 100L)
    }

    /** How strongly the rule over [heading]'s section is drawn (the page is at 2 px per dp). */
    private fun ruleInk(heading: String): Float {
        val bitmap = rule.rootBitmap()
        val under = ((top(heading) - 14f) * 2f).toInt()
        // Its two rows of pixels, or the one row it takes while its own room is still shut.
        fun ink(x: Int, y: Int): Int {
            val a = bitmap.getPixel(x, y)
            val b = bitmap.getPixel(1, y)
            return listOf(0, 8, 16).sumOf { abs((a shr it and 0xFF) - (b shr it and 0xFF)) }
        }
        return (40 until 120).maxOf { x -> maxOf(ink(x, under - 1), ink(x, under)) }.toFloat()
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun should_bringTheRuleInWithTheRoom_when_theFirstAnswerArrivesOnAPageWithoutAReview() {
        setPane(listOf(older))
        entries = listOf(new, older)
        val inks = mutableListOf<Float>()
        val tops = rule.framesOf(frames = 60) {
            inks += ruleInk("Title older")
            top("Title older")
        }
        val whole = inks.last()
        assertTrue("there is a rule: $inks", whole > 20f)
        val travel = tops.last() - tops.first()
        tops.forEachIndexed { i, at ->
            val share = (at - tops.first()) / travel
            if (share >= 0.9f) assertTrue("frame $i at $share: $inks", inks[i] >= whole * 0.75f)
        }
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun should_keepTheRulesStrengthGoing_when_aSecondAnswerArrivesOnTheWay() {
        setPane(listOf(older))
        entries = listOf(new, older)
        val inks = rule.framesOf(frames = 5) { ruleInk("Title older") }.toMutableList()
        entries = listOf(row(SongAboutEntry.KIND_ASK, "second", "The second answer."), new, older)
        inks += rule.framesOf(frames = 60) { ruleInk("Title older") }.drop(1)
        val step = inks.zipWithNext { a, b -> b - a }.max()
        assertTrue("jumps: $inks", step <= inks.last() * 0.35f)
    }

    @Test
    fun should_simplyShowAgain_when_theSongChangedDuringAnArrivalAndComesBack() {
        val answered = listOf(review, new, older)
        setPane(listOf(review, older))
        entries = answered
        rule.framesOf(frames = 5) { 0f }
        entries = listOf(
            row(SongAboutEntry.KIND_CANONICAL, SongAboutEntry.CANON_REVIEW, "Other review.", song = "other"),
        )
        rule.framesOf(frames = 5) { 0f }
        entries = answered.toList()
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        val tops = rule.framesOf(frames = 40) { top("The older answer.") }
        assertEquals("$tops", 1, tops.distinct().size)
    }

    @Test
    fun should_simplyShow_when_theSongChanges() {
        setPane(listOf(review, older))
        entries = listOf(
            row(SongAboutEntry.KIND_CANONICAL, SongAboutEntry.CANON_REVIEW, "Other review.", song = "other"),
            row(SongAboutEntry.KIND_ASK, "x", "Other answer.", song = "other"),
        )
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        val tops = rule.framesOf(frames = 40) { top("Other answer.") }
        assertEquals(1, tops.distinct().size)
    }

    @Test
    fun should_takeItsRoomAtOnce_when_motionIsReduced() {
        setPane(listOf(review, older, oldest), profile = MotionProfile.AdaptiveReduced)
        val from = top("The older answer.")
        val section = top("The oldest answer.") - from
        entries = listOf(review, new, older, oldest)
        rule.waitForIdle()
        repeat(4) { rule.mainClock.advanceTimeByFrame() }
        assertEquals(section, top("The older answer.") - from, 0.6f)
    }

    private fun setReceipt() {
        rule.setContent {
            YoinTheme {
                AboutReceipt(
                    rows = listOf(ReceiptRow("Label", "Value")),
                    credits = LyricCredits(
                        roles = listOf(LyricCredit("Guitar", "One"), LyricCredit("Bass", "Two"), LyricCredit("Drums", "Three")),
                        notices = listOf("A notice"),
                    ),
                    modifier = Modifier.testTag("card"),
                )
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
    }

    @Test
    fun should_moveTheToggleTheNoticeAndTheCardAsOne_when_moreIsOpenedAndClosed() {
        setReceipt()
        fun noticeTop() = top("A notice")
        fun under() = rule.onNodeWithTag("card").getUnclippedBoundsInRoot().bottom.value - noticeTop()
        val closed = noticeTop()
        val under = under()

        listOf("3 more" to 1, "Less" to -1).forEach { (label, sign) ->
            rule.onNodeWithText(label, substring = true, ignoreCase = true).performClick()
            val gaps = mutableListOf<Float>()
            val tops = rule.framesOf(frames = 60) {
                gaps += under()
                noticeTop()
            }
            val travel = tops.last() - tops.first()
            assertTrue("$label moves $travel", travel * sign > 60f)
            assertGlides(tops, travel = travel)
            // The card's edge rides with it: no second spring around the first.
            gaps.forEach { assertEquals("card edge in $gaps", under, it, 0.6f) }
        }
        assertEquals(closed, noticeTop(), 0f)
        assertEquals("a frame is still asked for", 0L, rule.framesStillAskedForMs())
    }

    @Test
    fun should_composeTheMoreRowsOnce_when_theyOpen() {
        setReceipt()
        rule.onNodeWithText("3 more", substring = true).performClick()
        val composed = compositionsOf("OtherCreditLine") { rule.framesOf(frames = 60) { 0f } }
        assertTrue("composed $composed times", composed in 3..6)
    }
}
