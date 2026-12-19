package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * YOI-5 (owner 2026-12-06): where the two-column player's resting About / Notes has one line, it is the
 * spine's facts turning on it — tabs only without facts, the block unchanged where there's room.
 */
@RunWith(RobolectricTestRunner::class)
class NowPlayingSpineTickerTest {

    @get:Rule
    val rule = createComposeRule()

    private val facts = listOf(
        SpineItem("Lyricist", "Annie Clark"),
        SpineItem("Composer", "Annie Clark, Jack Antonoff"),
        SpineItem("Producer", "Jack Antonoff"),
    )

    // ── The slot, by the room the budget leaves ───────────────────────────

    @Test
    fun should_turnTheFactsOnOneLine_when_theTabletOnItsSideHasRoomForOneLine() {
        // 1280 × 800 less the frame: the budget folds the shelf to one line.
        val shelf = resolveDualPaneBudget(1232.dp, 776.dp, 48.dp, dualMetrics(), wide = true, shelf = true).shelf
        assertEquals(ShelfSlot.Ticker, shelfSlot(shelf, facts))
    }

    @Test
    fun should_showTheHint_when_oneLineAndNoFacts() {
        val shelf = resolveDualPaneBudget(1232.dp, 776.dp, 48.dp, dualMetrics(), wide = true, shelf = true).shelf
        assertEquals(ShelfSlot.Hint, shelfSlot(shelf, emptyList()))
        // The spine's album · artist · title fallback is not a fact: still the hint (YOI-146: no tab row).
        assertEquals(ShelfSlot.Hint, shelfSlot(shelf, tickerItems(listOf(SpineItem("", "Glass Orchard   The Meridians")))))
    }

    @Test
    fun should_keepTheBlock_when_theLeftColumnHasRoomForIt() {
        val shelf = resolveDualPaneBudget(1052.dp, 876.dp, 48.dp, dualMetrics(), shelf = true).shelf
        assertEquals(ShelfSlot.Block, shelfSlot(shelf, facts))
        assertEquals(ShelfSlot.Block, shelfSlot(shelf, emptyList()))
    }

    @Test
    fun should_haveNoSlot_when_theWindowIsTooShortForTheShelf() {
        val shelf = resolveDualPaneBudget(852.dp, 420.dp, 48.dp, dualMetrics(), shelf = true).shelf
        assertNull(shelfSlot(shelf, facts))
    }

    @Test
    fun should_pickBySlotForm_when_givenTheShelfDirectly() {
        assertEquals(ShelfSlot.Ticker, shelfSlot(DualPaneShelf(ShelfGap, ShelfOneLine, oneLine = true), facts))
        assertEquals(ShelfSlot.Hint, shelfSlot(DualPaneShelf(ShelfGap, ShelfOneLine, oneLine = true), emptyList()))
        assertEquals(ShelfSlot.Block, shelfSlot(DualPaneShelf(ShelfGap, ShelfPageMin, oneLine = false), facts))
    }

    // ── Beside the spine ──────────────────────────────────────────────────

    @Test
    fun should_neverShowTheSpinesFact_when_bothTurn() {
        for (spine in 0 until 3) {
            for (raw in 0 until 6) {
                val shown = tickerIndex(raw, 3, spine)
                assertTrue("raw $raw shows the spine's $spine", shown != spine)
            }
        }
        // Alone, it keeps its own step; with one fact there is nothing to step to.
        assertEquals(2, tickerIndex(5, 3, null))
        assertEquals(0, tickerIndex(4, 1, 0))
    }

    @Test
    fun should_holdLikeTheSpine_when_turning() {
        assertEquals(SpineDwellMs, tickerDwellMs(reduced = false, first = false, besideSpine = false))
        assertEquals(SpineDwellMs, tickerDwellMs(reduced = false, first = true, besideSpine = false))
        // Beside the spine, half a dwell out of step.
        assertEquals(SpineDwellMs / 2, tickerDwellMs(reduced = false, first = true, besideSpine = true))
        // Reduced motion: slower, a cut.
        assertEquals(SpineDwellMs * 2, tickerDwellMs(reduced = true, first = false, besideSpine = false))
    }

    // ── The line itself ───────────────────────────────────────────────────

    @Test
    fun should_turnToTheNextFactAtTheSpinesPace_when_resting() {
        set(MotionProfile.Full)
        rule.onNodeWithTag(SpineTickerTag).assert(hasContentDescription("Lyricist, Annie Clark"))
        rule.mainClock.advanceTimeBy(SpineDwellMs - 500L)
        rule.onNodeWithTag(SpineTickerTag).assert(hasContentDescription("Lyricist, Annie Clark"))
        rule.mainClock.advanceTimeBy(1_500L)
        rule.onNodeWithTag(SpineTickerTag).assert(hasContentDescription("Composer, Annie Clark, Jack Antonoff"))
        rule.mainClock.advanceTimeBy(SpineDwellMs)
        rule.onNodeWithTag(SpineTickerTag).assert(hasContentDescription("Producer, Jack Antonoff"))
        rule.mainClock.advanceTimeBy(SpineDwellMs)
        rule.onNodeWithTag(SpineTickerTag).assert(hasContentDescription("Lyricist, Annie Clark"))
    }

    @Test
    fun should_turnSlowerWithoutTheLanding_when_motionIsReduced() {
        set(MotionProfile.AdaptiveReduced)
        rule.mainClock.advanceTimeBy(SpineDwellMs + 1_000L)
        rule.onNodeWithTag(SpineTickerTag).assert(hasContentDescription("Lyricist, Annie Clark"))
        rule.mainClock.advanceTimeBy(SpineDwellMs)
        rule.onNodeWithTag(SpineTickerTag).assert(hasContentDescription("Composer, Annie Clark, Jack Antonoff"))
    }

    @Test
    fun should_stepAroundTheSpinesFact_when_theSpineShowsIt() {
        var spine by mutableStateOf<Int?>(0)
        set(MotionProfile.Full, besideSpine = true, spineCurrent = { spine })
        // Three facts beside the spine: one ahead of it.
        rule.onNodeWithTag(SpineTickerTag).assert(hasContentDescription("Composer, Annie Clark, Jack Antonoff"))
        // The spine swiped onto it: the ticker steps on.
        spine = 1
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeBy(100L)
        rule.onNodeWithTag(SpineTickerTag).assert(hasContentDescription("Producer, Jack Antonoff"))
    }

    @Test
    fun should_openAbout_when_tappedOrActivatedByTalkBack() {
        var opened = 0
        set(MotionProfile.Full, onOpen = { opened++ })
        rule.onNodeWithTag(SpineTickerTag).performClick()
        assertEquals(1, opened)
        rule.onNodeWithTag(SpineTickerTag).assert(
            SemanticsMatcher("labelled action") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open About" },
        )
        rule.onNodeWithTag(SpineTickerTag).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(2, opened)
    }

    private fun set(
        profile: MotionProfile,
        besideSpine: Boolean = false,
        spineCurrent: () -> Int? = { null },
        onOpen: () -> Unit = {},
    ) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                CompositionLocalProvider(LocalMotionProfile provides profile) {
                    NowPlayingSpineTicker(
                        items = facts,
                        songKey = "s1",
                        onOpen = onOpen,
                        besideSpine = besideSpine,
                        spineCurrent = spineCurrent,
                        modifier = Modifier.width(360.dp),
                    )
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
    }

    private fun dualMetrics() = DualPaneMetrics(
        transport = 136.dp,
        titleOneLine = 24.dp + 2.dp + 36.dp,
        titleTwoLines = 24.dp + 2.dp + 72.dp,
        navBottom = 24.dp,
    )

    // ── The About hint (YOI-146) ──────────────────────────────────────────

    @Test
    fun should_countTowardTheHint_when_theOneLineSlotHasNoFactsAndTheHintIsUnclaimed() {
        val hint = NowPlayingShelf(hintShownFor = null, claimHint = { true })
        assertTrue(shelfHintEligible(ShelfSlot.Hint, hint, resting = true))
    }

    @Test
    fun should_notCountTowardTheHint_when_itAlreadyShowedInThisOpen() {
        val hint = NowPlayingShelf(hintShownFor = "subsonic:so-1", claimHint = { false })
        assertFalse(shelfHintEligible(ShelfSlot.Hint, hint, resting = true))
    }

    @Test
    fun should_notCountTowardTheHint_when_theSlotShowsFactsOrThePlayerIsBusy() {
        val hint = NowPlayingShelf(hintShownFor = null, claimHint = { true })
        assertFalse(shelfHintEligible(ShelfSlot.Ticker, hint, resting = true))
        assertFalse(shelfHintEligible(ShelfSlot.Block, hint, resting = true))
        assertFalse(shelfHintEligible(null, hint, resting = true))
        assertFalse(shelfHintEligible(ShelfSlot.Hint, hint, resting = false))
        assertFalse(shelfHintEligible(ShelfSlot.Hint, null, resting = true))
    }
}
