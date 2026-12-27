package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.experience.resolveYoinWindowInfo
import com.gpo.yoin.ui.theme.YoinTheme
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock

/**
 * PR 3 of the Now Playing review (owner 2026-11-27): a phone on its side is the two-column player in its
 * dense form at every width (no 792dp cliff, no Expanded state) — the controls always under the cover, one
 * top row with the tabs, the page and its action row on the right; the tablet keeps its two columns; the
 * Tabletop hinge is built from the same pieces; the narrow side panel's bar keeps only the album name.
 */
@RunWith(RobolectricTestRunner::class)
class NowPlayingTwoColumnTest {

    @get:Rule
    val rule = createComposeRule()

    private val res get() = ApplicationProvider.getApplicationContext<android.content.Context>().resources

    // ── Phone landscape: one rule at every width ──────────────────────────

    @Config(qualifiers = "w915dp-h412dp-land")
    @Test
    fun should_keepTheControlsAndThePageApart_when_915x412() = assertDense(915, 412)

    @Config(qualifiers = "w851dp-h393dp-land")
    @Test
    fun should_keepTheControlsAndThePageApart_when_851x393() = assertDense(851, 393)

    @Config(qualifiers = "w740dp-h360dp-land")
    @Test
    fun should_keepTheControlsAndThePageApart_when_740x360() = assertDense(740, 360)

    @Config(qualifiers = "w568dp-h320dp-land")
    @Test
    fun should_keepTheControlsAndThePageApart_when_568x320() = assertDense(568, 320)

    @Config(qualifiers = "w915dp-h412dp-land")
    @Test
    fun should_growTheCoverAndLowerTheTitle_when_landscapeFocusIsLeftAtEase() {
        setPlayer(915, 412, NowPlayingPresentation.Landscape, stage = NowPlayingStageMode.Compact)
        val rest = rule.onNodeWithTag(TwoColumnCoverTag).getBoundsInRoot()
        setPlayer(915, 412, NowPlayingPresentation.Landscape, stage = NowPlayingStageMode.Immersive, settle = false)
        rule.mainClock.advanceTimeBy(1_000L)
        val focus = rule.onNodeWithTag(TwoColumnCoverTag).getBoundsInRoot()
        val titleInFocus = rule.onAllNodesWithText("Goodnight, Tokyo").fetchSemanticsNodes().map { it.boundsDp() }
        // In focus, before the count runs out, the keys are all still there.
        assertTransportOnScreen()
        // FocusIdleMs without a touch (the count reads SystemClock, which Robolectric holds still).
        ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
        rule.mainClock.advanceTimeBy(5_000L)
        val ease = rule.onNodeWithTag(TwoColumnCoverTag).getBoundsInRoot()
        assertTrue("focus ${focus.height} < rest ${rest.height}", focus.height >= rest.height - 0.5.dp)
        // The transport gives its room to the artwork. The title stays below the enlarged cover.
        assertTrue("at ease ${ease.height} moved from focus ${focus.height}", ease.height > focus.height + 1.dp)
        val title = rule.onAllNodesWithText("Goodnight, Tokyo").fetchSemanticsNodes().map { it.boundsDp() }
        assertTrue("no title", title.isNotEmpty())
        assertTrue("title did not descend", title.minOf { it.top } > titleInFocus.minOf { it.top })
        assertTrue("title overlaps artwork", title.minOf { it.top } >= ease.bottom - 0.5.dp)
    }

    @Config(qualifiers = "w740dp-h360dp-land")
    @Test
    fun should_hangTheAskCardFromThePageFoot_when_landscapeAsks() {
        setPlayer(740, 360, NowPlayingPresentation.Landscape, page = NowPlayingDetailPage.About, ask = AskBarState.Focused)
        val root = rule.onRoot().getBoundsInRoot()
        val ask = rule.onNodeWithTag(PageAskTag, useUnmergedTree = true).getBoundsInRoot()
        val tabs = tabBounds()
        // Under the top row (never hanging from it over the page), inside the window, in the right column.
        assertTrue("ask top ${ask.top} over the tabs ${tabs.maxOf { it.bottom }}", ask.top >= tabs.maxOf { it.bottom } - 0.5.dp)
        assertTrue("ask bottom ${ask.bottom}", ask.bottom <= root.bottom + 0.5.dp)
        val cover = rule.onNodeWithTag(TwoColumnCoverTag).getBoundsInRoot()
        assertTrue("ask left ${ask.left} on the left column", ask.left >= cover.right)
    }

    @Config(qualifiers = "w740dp-h360dp-land")
    @Test
    fun should_endTheAboutListAboveTheAskBar_when_landscape() {
        setPlayer(740, 360, NowPlayingPresentation.Landscape, page = NowPlayingDetailPage.About)
        val ask = rule.onNodeWithTag(PageAskTag, useUnmergedTree = true).getBoundsInRoot()
        val text = rule.onAllNodesWithText("Mara Quinn").fetchSemanticsNodes().map { it.boundsDp() }
        assertTrue("no About rows", text.isNotEmpty())
        text.forEach { row -> assertTrue("row ${row.bottom} under the Ask bar ${ask.top}", row.bottom <= ask.top + 0.5.dp) }
    }

    @Config(qualifiers = "w851dp-h393dp-land")
    @Test
    fun should_keepTheErrorAndItsWayOutOnScreen_when_851Landscape() = assertPendingFits(851, 393, error = true)

    @Config(qualifiers = "w740dp-h360dp-land")
    @Test
    fun should_keepTheTitleOnScreen_when_740LandscapeLaunching() = assertPendingFits(740, 360, error = false)

    // ── Tablet landscape ──────────────────────────────────────────────────

    @Config(qualifiers = "w1280dp-h800dp-land")
    @Test
    fun should_keepTheTwoColumns_when_tabletLandscape() {
        setPlayer(1280, 800, NowPlayingPresentation.DualPane, sing = true)
        val keys = lyricKeys()
        assertKeys(keys)
        assertClear(keys, tabBounds())
        assertTransportOnScreen()
        // The top bar still carries the write icon here (only the dense row gives it up).
        assertTrue(rule.onAllNodes(hasContentDescription(res.getString(R.string.np_pill_write))).fetchSemanticsNodes().isNotEmpty())
    }

    @Config(qualifiers = "w1280dp-h800dp-land")
    @Test
    fun should_turnTheSpinesFactsOverTheControlsOnOneLine_when_tabletLandscape() {
        // (no bar outside the window: the columns keep a tablet bar's air themselves)
        setPlayer(1280, 800, NowPlayingPresentation.DualPane, bottom = 0.dp)
        val cover = rule.onNodeWithTag(TwoColumnCoverTag).getBoundsInRoot()
        val shelf = rule.onNodeWithTag(TwoColumnShelfTag).getBoundsInRoot()
        val transport = assertTransportOnScreen()
        // About and Notes left the right column: no Lyrics tab over the lyrics, the lyric keys stay.
        assertTrue(rule.onAllNodesWithText(res.getString(R.string.np_text_tab_lyrics)).fetchSemanticsNodes().isEmpty())
        assertKeys(lyricKeys(optional = true))
        // The cover keeps its size on main: half the 776dp frame, up to 440.
        assertTrue("cover ${cover.height}", cover.height >= 380.dp)
        // Where the phone sets its page: under the cover, over the controls.
        assertTrue("shelf ${shelf.top} into the cover ${cover.bottom}", shelf.top >= cover.bottom - 0.5.dp)
        transport.forEach { key -> assertTrue("key ${key.top} over the shelf ${shelf.bottom}", key.top >= shelf.bottom - 0.5.dp) }
        // One line (YOI-5): the spine's facts turning on it in place of the text tabs, read as the fact
        // with one action, Open About.
        assertTrue("tabs ${tabBounds()}", tabBounds().isEmpty())
        val ticker = rule.onNodeWithTag(SpineTickerTag).getBoundsInRoot()
        assertTrue("ticker $ticker outside the shelf $shelf", ticker.top >= shelf.top - 0.5.dp && ticker.bottom <= shelf.bottom + 0.5.dp)
        assertTrue("ticker ${ticker.height} too short to tap", ticker.height >= 44.dp - 0.5.dp)
        rule.onNodeWithTag(SpineTickerTag).assert(hasContentDescription("Lyricist, Mara Quinn"))
        rule.onNodeWithTag(SpineTickerTag).assert(
            SemanticsMatcher("open About") {
                it.config.getOrNull(SemanticsActions.OnClick)?.label == res.getString(R.string.np_ticker_open_about)
            },
        )
    }

    /** A desktop window and the upper half of a split have no navigation bar: the title used to sit on their edge. */
    @Config(qualifiers = "w921dp-h528dp-land")
    @Test
    fun should_keepTheTitleOffTheEdge_when_theWindowHasNoNavigationBar() {
        for (stage in listOf(NowPlayingStageMode.Compact, NowPlayingStageMode.Immersive)) {
            setPlayer(921, 528, NowPlayingPresentation.DualPane, stage = stage, top = 0.dp, bottom = 0.dp)
            val title = rule.onAllNodesWithText(playing().songTitle, useUnmergedTree = true).fetchSemanticsNodes()
                .maxOf { it.boundsInRoot.bottom / it.layoutInfo.density.density }
            assertTrue("$stage: the title ends ${528 - title} dp over the window's edge", 528 - title >= 32f - 0.5f)
        }
    }

    /** The air under the title is never bought by moving the title up into the bar. */
    @Config(qualifiers = "w1200dp-h452dp-land")
    @Test
    fun should_keepTheTitleInItsStack_when_aShortWindowHasNoNavigationBar() {
        setPlayer(1200, 452, NowPlayingPresentation.DualPane, stage = NowPlayingStageMode.Immersive, top = 0.dp, bottom = 0.dp)
        val title = rule.onAllNodesWithText(playing().songTitle, useUnmergedTree = true).fetchSemanticsNodes()
            .maxOf { it.boundsInRoot.bottom / it.layoutInfo.density.density }
        assertTrue("the title ends at $title of 452 dp", title in 400f..452f - 15.5f)
    }

    @Config(qualifiers = "w1280dp-h800dp-land")
    @Test
    fun should_openAboutOnTheLeft_when_theTickerIsTapped() {
        var page: NowPlayingDetailPage? = null
        var stage: NowPlayingStageMode? = null
        setPlayer(
            1280, 800, NowPlayingPresentation.DualPane,
            onDetailPageChange = { page = it },
            onStageModeChange = { stage = it },
        )
        rule.onNodeWithTag(SpineTickerTag).performClick()
        rule.mainClock.advanceTimeBy(100L)
        assertEquals(NowPlayingDetailPage.About, page)
        assertEquals(NowPlayingStageMode.Expanded, stage)
    }

    // YOI-146 (51): no About facts on the one line → never the About / Note tab row; a faint hint fades in
    // once per open after a while without a touch, a tap opening About.

    @Config(qualifiers = "w1280dp-h800dp-land")
    @Test
    fun should_showNoTabRow_when_theSpineHasNoFacts() {
        setPlayer(1280, 800, NowPlayingPresentation.DualPane, about = false)
        rule.onNodeWithTag(TwoColumnShelfTag).getBoundsInRoot()
        assertTrue(rule.onAllNodesWithTag(SpineTickerTag).fetchSemanticsNodes().isEmpty())
        assertEquals(0, tabBounds().size)
        // Not shown yet (no claim in this open): nothing there, nothing to tap.
        assertTrue(rule.onAllNodesWithTag(ShelfHintTag).fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodesWithText("Mara Quinn").fetchSemanticsNodes().isEmpty())
    }

    @Config(qualifiers = "w1280dp-h800dp-land")
    @Test
    fun should_claimTheHint_when_thePlayerSitsIdle() {
        val claimed = mutableListOf<String>()
        setPlayer(
            1280, 800, NowPlayingPresentation.DualPane, about = false,
            shelf = NowPlayingShelf(hintShownFor = null, claimHint = { claimed += it; true }),
        )
        assertTrue(claimed.isEmpty())
        // In steps, the system clock with the frame clock: the idle count reads the former.
        repeat(((ShelfHintIdleMs + 1_000L) / 100L).toInt()) {
            org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(100L))
            rule.mainClock.advanceTimeBy(100L)
        }
        rule.waitForIdle()
        assertEquals(listOf("subsonic:1"), claimed)
    }

    @Config(qualifiers = "w1280dp-h800dp-land")
    @Test
    fun should_openAboutFromTheHint_when_itShowsForThisSong() {
        var page: NowPlayingDetailPage? = null
        var stage: NowPlayingStageMode? = null
        setPlayer(
            1280, 800, NowPlayingPresentation.DualPane, about = false,
            shelf = NowPlayingShelf(hintShownFor = "subsonic:1", claimHint = { false }),
            onDetailPageChange = { page = it },
            onStageModeChange = { stage = it },
        )
        val shelf = rule.onNodeWithTag(TwoColumnShelfTag).getBoundsInRoot()
        val hint = rule.onNodeWithTag(ShelfHintTag).getBoundsInRoot()
        assertTrue("hint $hint outside the shelf $shelf", hint.top >= shelf.top - 0.5.dp && hint.bottom <= shelf.bottom + 0.5.dp)
        assertTrue(rule.onAllNodesWithText(res.getString(R.string.np_shelf_hint)).fetchSemanticsNodes().isNotEmpty())
        assertEquals(0, tabBounds().size)
        rule.onNodeWithTag(ShelfHintTag).performClick()
        rule.mainClock.advanceTimeBy(100L)
        assertEquals(NowPlayingDetailPage.About, page)
        assertEquals(NowPlayingStageMode.Expanded, stage)
    }

    @Config(qualifiers = "w1280dp-h800dp-land")
    @Test
    fun should_leaveTheHintAway_when_itShowedForAnotherSongInThisOpen() {
        setPlayer(
            1280, 800, NowPlayingPresentation.DualPane, about = false,
            shelf = NowPlayingShelf(hintShownFor = "subsonic:0", claimHint = { false }),
        )
        assertTrue(rule.onAllNodesWithTag(ShelfHintTag).fetchSemanticsNodes().isEmpty())
    }

    @Config(qualifiers = "w1100dp-h900dp-land")
    @Test
    fun should_setThePhonesTabsOverTheRestingPage_when_theLeftColumnHasRoom() {
        setPlayer(1100, 900, NowPlayingPresentation.DualPane, page = NowPlayingDetailPage.About)
        val shelf = rule.onNodeWithTag(TwoColumnShelfTag).getBoundsInRoot()
        val transport = assertTransportOnScreen()
        transport.forEach { key -> assertTrue("key ${key.top} over the shelf ${shelf.bottom}", key.top >= shelf.bottom - 0.5.dp) }
        val tabs = tabBounds()
        assertEquals(2, tabs.size)
        // The block keeps its tabs and pages: no ticker.
        assertTrue(rule.onAllNodesWithTag(SpineTickerTag).fetchSemanticsNodes().isEmpty())
        // The resting About (its receipt) under the tabs, inside the shelf.
        val credit = rule.onAllNodesWithText("Mara Quinn").fetchSemanticsNodes().map { it.boundsDp() }
            .filter { it.height > 1.dp }
        assertTrue("no About rows", credit.isNotEmpty())
        credit.forEach { row ->
            assertTrue("$row over the tabs", row.top >= tabs.maxOf { it.bottom } - 0.5.dp)
            assertTrue("$row under the shelf $shelf", row.top <= shelf.bottom)
        }
    }

    @Config(qualifiers = "w1280dp-h800dp-land")
    @Test
    fun should_changeWhatStandsOnThePillAndKeepShare_when_noteFollowsAbout() {
        var page by androidx.compose.runtime.mutableStateOf(NowPlayingDetailPage.About)
        setPlayer(1280, 800, NowPlayingPresentation.DualPane, stage = NowPlayingStageMode.Expanded, page = page, pageNow = { page })
        val left = rule.onNodeWithTag(TwoColumnLeftPageTag).getBoundsInRoot()
        fun asks() = rule.onAllNodesWithTag(PageAskTag, useUnmergedTree = true).fetchSemanticsNodes().size
        assertEquals(1, asks())
        fun share() = rule.onNodeWithTag(PageShareTag, useUnmergedTree = true).getBoundsInRoot()
        val shareAt = share()
        page = NowPlayingDetailPage.Note
        repeat(4) {
            rule.mainClock.advanceTimeByFrame()
            assertEquals("one Share, where it was", shareAt, share())
        }
        assertEquals("the Ask bar is still leaving", 1, asks())
        assertTrue(rule.onNodeWithTag(PageAskTag, useUnmergedTree = true).getBoundsInRoot().bottom <= left.bottom + 0.5.dp)
        rule.mainClock.advanceTimeBy(1_500)
        assertEquals(0, asks())
    }

    @Config(qualifiers = "w1280dp-h800dp-land-notnight-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun should_neverShowTheWritePill_when_anEmptyOpenCardLeavesForAbout() {
        var page by androidx.compose.runtime.mutableStateOf(NowPlayingDetailPage.Note)
        setPlayer(1280, 800, NowPlayingPresentation.DualPane, stage = NowPlayingStageMode.Expanded, page = page, pageNow = { page })
        fun field() = rule.onNode(hasSetTextAction()).getBoundsInRoot()
        val resting = field()
        rule.onNode(hasSetTextAction()).performClick()
        rule.mainClock.advanceTimeBy(1_500)
        val open = field()
        assertTrue("the card did not open: $resting, $open", open.top < resting.top - 40.dp)
        // Inside the card, clear of any words, the formatting row and Share.
        val x = (open.left + open.right) / 2
        val y = resting.top + 4.dp
        page = NowPlayingDetailPage.About
        repeat(14) { frame ->
            rule.mainClock.advanceTimeByFrame()
            val shot = rule.onRoot().captureToImage().toPixelMap()
            val light = with(rule.density) { shot[x.roundToPx(), y.roundToPx()] }.luminance()
            assertTrue("frame $frame is dark: $light", light > 0.5f)
        }
    }

    @Config(qualifiers = "w1280dp-h800dp-land")
    @Test
    fun should_openThePhonesAboutPageOnTheLeft_when_tabletLandscape() {
        setPlayer(1280, 800, NowPlayingPresentation.DualPane, stage = NowPlayingStageMode.Expanded, page = NowPlayingDetailPage.About)
        val root = rule.onRoot().getBoundsInRoot()
        val left = rule.onNodeWithTag(TwoColumnLeftPageTag).getBoundsInRoot()
        // The lyrics and their keys keep the right column.
        val keys = lyricKeys(optional = true)
        assertKeys(keys)
        keys.forEach { assertTrue("lyric key ${it.left} on the left page", it.left >= left.right) }
        assertTrue(rule.onAllNodesWithText("Paper lanterns, carry me home").fetchSemanticsNodes().isNotEmpty())
        // About reads inside the left page; Ask sits at its foot, bottom-left.
        val credit = rule.onAllNodesWithText("Mara Quinn").fetchSemanticsNodes().map { it.boundsDp() }
        assertTrue("no About rows", credit.isNotEmpty())
        credit.forEach { row -> assertTrue("$row outside $left", row.left >= left.left - 0.5.dp && row.right <= left.right + 0.5.dp) }
        val ask = rule.onNodeWithTag(PageAskTag, useUnmergedTree = true).getBoundsInRoot()
        assertTrue("ask ${ask.right} beside the lyrics", ask.right <= left.right + 0.5.dp)
        assertTrue("ask ${ask.bottom} off the window", ask.bottom <= root.bottom + 0.5.dp)
        assertTrue("ask ${ask.top} not at the foot", ask.top >= left.bottom - 120.dp)
        // Two tabs, About and Note (no Lyrics), and the phone's header with its back arrow.
        assertTrue(rule.onAllNodesWithText(res.getString(R.string.np_tab_lyrics)).fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodesWithText(res.getString(R.string.np_tab_note)).fetchSemanticsNodes().isNotEmpty())
        assertTrue(
            rule.onAllNodes(hasContentDescription(res.getString(R.string.np_cd_stage_back_now_playing)))
                .fetchSemanticsNodes().isNotEmpty(),
        )
    }

    // YOI-180 (51): 「点击about那一块没有展开动画」. The page opens out of the shelf's line, the cover flying
    // between its place and the header's; before, the whole column only cross-faded.
    @Config(qualifiers = "w1280dp-h800dp-land")
    @Test
    fun should_flyTheCoverToTheHeader_when_theLeftPageOpensAndCloses() {
        val progress = NowPlayingStageProgress(initialDetail = 0f, initialImmersive = 0f)
        val stage = androidx.compose.runtime.mutableStateOf(NowPlayingStageMode.Compact)
        setPlayer(
            1280, 800, NowPlayingPresentation.DualPane,
            page = NowPlayingDetailPage.About,
            progress = progress,
            stageNow = { stage.value },
        )
        val rest = rule.onNodeWithTag(TwoColumnCoverTag).getBoundsInRoot()
        fun at(detail: Float) {
            kotlinx.coroutines.runBlocking { progress.snapDetail(detail) }
            rule.mainClock.advanceTimeBy(64L)
        }
        fun flight(): DpRect = rule.onNodeWithTag(CoverFlightTag, useUnmergedTree = true).getBoundsInRoot()
        stage.value = NowPlayingStageMode.Expanded
        at(0.02f)
        val start = flight()
        at(1f)
        val docked = rule.onNodeWithTag(StageDockedCoverTag, useUnmergedTree = true).getBoundsInRoot()
        assertTrue(rule.onAllNodesWithTag(CoverFlightTag, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        at(0.98f)
        val end = flight()
        assertEquals("starts at the cover", rest.left.value, start.left.value, 3f)
        assertEquals("starts at the cover", rest.top.value, start.top.value, 4f)
        assertEquals("starts at its size", rest.width.value, start.width.value, 10f)
        assertEquals("lands on the header's", docked.left.value, end.left.value, 3f)
        assertEquals("lands on the header's", docked.top.value, end.top.value, 4f)
        assertEquals("lands at its size", docked.width.value, end.width.value, 10f)
        // Closing takes the same way back.
        stage.value = NowPlayingStageMode.Compact
        at(0.5f)
        val half = flight()
        assertTrue("$half between $rest and $docked", half.width in docked.width..rest.width)
        at(0f)
        assertTrue(rule.onAllNodesWithTag(CoverFlightTag, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun should_openFromTheLineToTheWholePage_when_thePageGrows() {
        val line = 500f..540f
        assertEquals(line, leftPageWindow(line, height = 700f, feather = 32f, opened = 0f))
        val spans = (0..20).map { leftPageWindow(line, height = 700f, feather = 32f, opened = it / 20f) }
        spans.zipWithNext { a, b -> assertTrue("$b inside $a", b.start <= a.start && b.endInclusive >= a.endInclusive) }
        assertTrue(spans.last().start <= -32f && spans.last().endInclusive >= 732f)
        // What rests has gone before the page's text is half there.
        assertEquals(1f, leftPageRestAway(0.5f))
        assertTrue(leftPageCame(0.5f) < 0.5f)
        assertEquals(0f, leftPageCame(0f))
        assertEquals(1f, leftPageCame(1f))
    }

    @Config(qualifiers = "w860dp-h500dp-land")
    @Test
    fun should_keepAboutAndNotesAsTabs_when_theWindowIsTooShortForTheShelf() {
        setPlayer(860, 500, NowPlayingPresentation.DualPane)
        assertEquals(3, tabBounds().size)
        assertTrue(rule.onAllNodesWithTag(TwoColumnShelfTag).fetchSemanticsNodes().isEmpty())
        assertTransportOnScreen()
    }

    // ── Tabletop ──────────────────────────────────────────────────────────

    @Config(qualifiers = "w841dp-h701dp")
    @Test
    fun should_buildTheHingeFromTheStandardPieces_when_tabletop() {
        setPlayer(841, 701, NowPlayingPresentation.Tabletop, page = NowPlayingDetailPage.About, hingeAt = 350)
        val hinge = 350.dp
        // Above the fold: the cover, the rating column and the tabs; About and Note one tap away.
        val cover = rule.onNodeWithTag(TwoColumnCoverTag).getBoundsInRoot()
        assertTrue("cover ${cover.bottom} past the hinge", cover.bottom <= hinge + 0.5.dp)
        val rating = rule.onNode(ratingBar).getBoundsInRoot()
        assertTrue("rating ${rating.bottom} past the hinge", rating.bottom <= hinge + 0.5.dp)
        assertTrue("rating beside the cover", rating.left >= cover.right - 0.5.dp)
        tabBounds().forEach { assertTrue("tab $it past the hinge", it.bottom <= hinge + 0.5.dp) }
        // Below it: the standard 56dp keys (not 72) and the page's actions, Share included.
        val prev = rule.onNodeWithContentDescription(res.getString(R.string.np_cd_skip_previous)).getBoundsInRoot()
        assertTrue("prev ${prev.top} above the hinge", prev.top >= hinge - 0.5.dp)
        assertEquals(56f, prev.width.value, 0.5f)
        val share = onScreen(PageShareTag)
        assertTrue("share ${share.top} above the hinge", share.top >= hinge - 0.5.dp)
        val ask = rule.onNodeWithTag(PageAskTag, useUnmergedTree = true).getBoundsInRoot()
        assertTrue("ask ${ask.top} above the hinge", ask.top >= hinge - 0.5.dp)
        assertTrue("ask ${ask.right} over the share key", ask.right <= share.left + 0.5.dp)
    }

    @Config(qualifiers = "w841dp-h701dp")
    @Test
    fun should_keepTheLyricKeysBelowTheHinge_when_tabletopSings() {
        setPlayer(841, 701, NowPlayingPresentation.Tabletop, sing = true, hingeAt = 350)
        val keys = lyricKeys()
        assertKeys(keys)
        keys.forEach { assertTrue("key ${it.top} above the hinge", it.top >= 350.dp - 0.5.dp) }
    }

    // ── The narrow phone column's bar ─────────────────────────────────────

    @Config(qualifiers = "w360dp-h640dp")
    @Test
    fun should_keepThePlayingFromLabel_when_theOneLineBarRests() {
        setPlayer(360, 640, NowPlayingPresentation.Phone, top = 24.dp, bottom = 24.dp)
        // No tabs up here at rest any more (owner 2026-11-30): the label keeps its kind line.
        assertEquals(0, tabBounds().size)
        assertTrue(rule.onAllNodesWithText(res.getString(R.string.np_from_album)).fetchSemanticsNodes().isNotEmpty())
        assertTrue(rule.onAllNodesWithText("Glass Orchard").fetchSemanticsNodes().isNotEmpty())
    }

    // The narrow column's resting one-line lyric: midway between the cover and the PLAY row (owner 2026-11-30).
    @Config(qualifiers = "w360dp-h640dp")
    @Test
    fun should_centreTheOneLineLyric_when_theNarrowColumnRests() {
        setPlayer(360, 640, NowPlayingPresentation.Phone, top = 24.dp, bottom = 24.dp)
        val cover = rule.onNodeWithTag(StageCoverTag, useUnmergedTree = true).getBoundsInRoot()
        val line = rule.onNodeWithTag(OneLineLyricTag, useUnmergedTree = true).getBoundsInRoot()
        val play = rule.onNodeWithTag(TransportPlayTag, useUnmergedTree = true).getBoundsInRoot()
        val centre = (line.top + line.bottom) / 2
        val above = centre - cover.bottom
        val below = play.top - centre
        assertTrue("above $above, below $below", (above - below).value in -1.5f..1.5f)
    }

    @Config(qualifiers = "w360dp-h640dp")
    @Test
    fun should_keepThePlayingFromLabel_when_theOneLineBarHasNoToggle() {
        setPlayer(360, 640, NowPlayingPresentation.Phone, top = 32.dp, bottom = 24.dp)
        assertTrue(rule.onAllNodesWithText(res.getString(R.string.np_from_album)).fetchSemanticsNodes().isNotEmpty())
    }

    // ── helpers ───────────────────────────────────────────────────────────

    private fun assertDense(width: Int, height: Int) {
        for (page in NowPlayingDetailPage.entries) {
            setPlayer(width, height, NowPlayingPresentation.Landscape, page = page)
            val root = rule.onRoot().getBoundsInRoot()
            val cover = rule.onNodeWithTag(TwoColumnCoverTag).getBoundsInRoot()
            // The controls never leave, whatever the page.
            val transport = assertTransportOnScreen()
            transport.forEach { key ->
                assertTrue("$width $page: key ${key.top} into the cover ${cover.bottom}", key.top >= cover.bottom - 0.5.dp)
                assertTrue("$width $page: key ${key.bottom} off the window", key.bottom <= root.bottom + 0.5.dp)
            }
            val leftEdge = transport.maxOf { it.right }
            // One top row on the right: the tabs, clear of the back arrow and the icons.
            val tabs = tabBounds()
            assertEquals("$width $page: tabs", 3, tabs.size)
            val icons = listOf(R.string.np_pill_queue, R.string.np_pill_devices, R.string.np_cd_wide_close)
                .map { rule.onNodeWithContentDescription(res.getString(it)).getBoundsInRoot() }
            assertClear(icons, tabs)
            (tabs + icons).forEach { item ->
                assertTrue("$width $page: $item over the left column ($leftEdge)", item.left >= leftEdge - 0.5.dp)
                assertTrue("$width $page: $item off the window", item.right <= root.right + 0.5.dp)
            }
            // The page's actions at the right column's foot.
            when (page) {
                NowPlayingDetailPage.Lyrics -> {
                    val keys = lyricKeys(optional = true)
                    assertKeys(keys)
                    assertClear(keys, tabs)
                    keys.forEach { assertTrue("$width: lyric key over the left column", it.left >= leftEdge - 0.5.dp) }
                }
                NowPlayingDetailPage.About, NowPlayingDetailPage.Note -> {
                    val share = onScreen(PageShareTag)
                    assertTrue("$width $page: share ${share.width}", share.width >= 44.dp - 0.5.dp)
                    assertTrue("$width $page: share off the window", share.bottom <= root.bottom + 0.5.dp)
                    assertTrue("$width $page: share over the left column", share.left >= leftEdge - 0.5.dp)
                }
            }
        }
    }

    /** Previous, play / pause and next, each whole and on screen. */
    private fun assertTransportOnScreen(): List<DpRect> {
        val keys = listOf(R.string.np_cd_skip_previous, R.string.np_cd_skip_next)
            .map { rule.onNodeWithContentDescription(res.getString(it)).getBoundsInRoot() }
        keys.forEach { key ->
            assertTrue("transport key ${key.width}", key.width >= 44.dp - 0.5.dp)
            assertTrue("transport key ${key.height}", key.height >= 44.dp - 0.5.dp)
        }
        return keys
    }

    private val ratingBar = SemanticsMatcher("the rating bar") { node ->
        val info = if (SemanticsProperties.ProgressBarRangeInfo in node.config) {
            node.config[SemanticsProperties.ProgressBarRangeInfo]
        } else {
            null
        }
        info?.range?.endInclusive == 10f
    }

    private fun lyricKeys(optional: Boolean = false): List<DpRect> = listOf(
        R.string.np_cd_search_lyrics,
        R.string.np_cd_translate_lyrics,
        R.string.np_cd_return_current_line,
        R.string.np_cd_select_lyrics,
    ).mapNotNull { id ->
        val nodes = rule.onAllNodes(hasContentDescription(res.getString(id)))
            .fetchSemanticsNodes()
        if (nodes.isEmpty() && optional) null else nodes.first().boundsDp()
    }

    private fun assertKeys(keys: List<DpRect>) {
        assertTrue("no lyric keys", keys.size >= 2)
        keys.forEach { key ->
            assertTrue("key width ${key.width}", key.width >= 44.dp - 0.5.dp)
            assertTrue("key height ${key.height}", key.height >= 44.dp - 0.5.dp)
        }
        keys.sortedBy { it.left }.zipWithNext().forEach { (a, b) ->
            assertTrue("keys overlap: ${a.right} > ${b.left}", a.right <= b.left + 0.5.dp)
        }
    }

    /** The one node with [tag] inside the window (the pager keeps its neighbour pages composed off screen). */
    private fun onScreen(tag: String): DpRect {
        val root = rule.onRoot().getBoundsInRoot()
        return rule.onAllNodesWithTag(tag).fetchSemanticsNodes().map { it.boundsDp() }
            // Off-screen neighbours report bounds clipped to nothing at the pager's edge.
            .single { it.width > 1.dp && it.left >= root.left - 0.5.dp && it.right <= root.right + 0.5.dp }
    }

    private fun tabBounds(): List<DpRect> =
        rule.onAllNodesWithTag(TextTabTag).fetchSemanticsNodes().map { it.boundsDp() }

    private fun assertClear(items: List<DpRect>, others: List<DpRect>) {
        for (a in items) {
            for (b in others) {
                val overlaps = a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom
                assertFalse("$a on $b", overlaps)
            }
        }
    }

    private fun androidx.compose.ui.semantics.SemanticsNode.boundsDp(): DpRect = with(rule.density) {
        val b = boundsInRoot
        DpRect(b.left.toDp(), b.top.toDp(), b.right.toDp(), b.bottom.toDp())
    }

    private fun assertPendingFits(width: Int, height: Int, error: Boolean) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            Frame(width, height, top = 24.dp, bottom = 16.dp, hingeAt = null) {
                NowPlayingScreen(
                    uiState = if (error) {
                        NowPlayingUiState.ConnectError(
                            songTitle = "Goodnight, Tokyo",
                            artist = "The Meridians",
                            coverArtUrl = null,
                            message = com.gpo.yoin.ui.common.UiText.Res(R.string.np_msg_couldnt_start),
                            opensSpotify = true,
                        )
                    } else {
                        NowPlayingUiState.Launching(
                            songTitle = "Goodnight, Tokyo",
                            artist = "The Meridians",
                            albumName = "Glass Orchard",
                            coverArtUrl = null,
                            durationMs = 240_000L,
                            hint = com.gpo.yoin.ui.common.UiText.Res(R.string.np_msg_connecting_spotify),
                        )
                    },
                    positionMs = { 0L },
                    bufferedMs = { 0L },
                    hasAudioSpectrum = false,
                    onTogglePlayPause = {},
                    onSkipNext = {},
                    onSkipPrevious = {},
                    onSeek = {},
                    onRatingChange = {},
                    onToggleFavorite = {},
                    onAddCurrentToPlaylist = {},
                    onSkipToQueueItem = {},
                    presentation = NowPlayingPresentation.Landscape,
                )
            }
        }
        rule.mainClock.advanceTimeBy(1_000L)
        val root = rule.onRoot().getBoundsInRoot()
        val back = rule.onNodeWithTag(PendingBackTag).getBoundsInRoot()
        assertTrue("back at ${back.left},${back.top}", back.left < 72.dp && back.top < 40.dp)
        val title = rule.onAllNodesWithText("Goodnight, Tokyo").fetchSemanticsNodes().first().boundsDp()
        assertTrue("title $title outside $root", title.bottom <= root.bottom + 0.5.dp && title.right <= root.right + 0.5.dp)
        if (error) {
            val open = rule.onNodeWithTag(PendingOpenSpotifyTag)
            open.performScrollTo()
            val b = open.getBoundsInRoot()
            assertTrue("open Spotify $b outside $root", b.bottom <= root.bottom + 0.5.dp && b.right <= root.right + 0.5.dp)
        }
    }

    private fun setPlayer(
        width: Int,
        height: Int,
        presentation: NowPlayingPresentation,
        stage: NowPlayingStageMode = NowPlayingStageMode.Compact,
        page: NowPlayingDetailPage = NowPlayingDetailPage.Lyrics,
        ask: AskBarState = AskBarState.Idle,
        sing: Boolean = false,
        hingeAt: Int? = null,
        top: Dp = 24.dp,
        bottom: Dp = 16.dp,
        settle: Boolean = true,
        about: Boolean = true,
        shelf: NowPlayingShelf? = null,
        // The page as it changes in place, for its motion.
        pageNow: () -> NowPlayingDetailPage = { page },
        stageNow: () -> NowPlayingStageMode = { stage },
        progress: NowPlayingStageProgress? = null,
        onDetailPageChange: (NowPlayingDetailPage) -> Unit = {},
        onStageModeChange: (NowPlayingStageMode) -> Unit = {},
    ) {
        rule.mainClock.autoAdvance = false
        content.value = {
            Frame(width, height, top = top, bottom = bottom, hingeAt = hingeAt) {
                val singUi = if (sing) {
                    NowPlayingSingUi(
                        mode = com.gpo.yoin.player.sing.SingMode.Ready,
                        vocalLevel = com.gpo.yoin.player.sing.VocalLevel(0.12f),
                        isSupported = true,
                        onEnter = {},
                        onExit = {},
                        onSetVocalLevel = {},
                    )
                } else {
                    null
                }
                CompositionLocalProvider(LocalNowPlayingSing provides singUi) {
                    androidx.compose.runtime.key(presentation, stage, page, ask, sing) {
                        NowPlayingScreen(
                            uiState = playing(),
                            positionMs = { 147_000L },
                            bufferedMs = { 180_000L },
                            hasAudioSpectrum = false,
                            onTogglePlayPause = {},
                            onSkipNext = {},
                            onSkipPrevious = {},
                            onSeek = {},
                            onRatingChange = {},
                            onToggleFavorite = {},
                            onAddCurrentToPlaylist = {},
                            onSkipToQueueItem = {},
                            aboutUiState = if (about) AboutUiState.Ready(listOf(about())) else AboutUiState.Idle,
                            askState = ask,
                            stageMode = stageNow(),
                            stageProgress = progress,
                            detailPage = pageNow(),
                            onDetailPageChange = onDetailPageChange,
                            onStageModeChange = onStageModeChange,
                            presentation = presentation,
                            shelf = shelf,
                        )
                    }
                }
            }
        }
        if (!contentSet) {
            contentSet = true
            rule.setContent { content.value() }
        }
        if (settle) rule.mainClock.advanceTimeBy(3_000L) else rule.mainClock.advanceTimeBy(16L)
    }

    private val content = androidx.compose.runtime.mutableStateOf<@Composable () -> Unit>({})
    private var contentSet = false

    @Composable
    private fun Frame(width: Int, height: Int, top: Dp, bottom: Dp, hingeAt: Int?, body: @Composable () -> Unit) {
        YoinTheme {
            ProvidePreviewWindow(widthDp = width, heightDp = height) {
                val density = LocalDensity.current
                val window = LocalYoinWindowInfo.current
                val info = if (hingeAt == null) {
                    window
                } else {
                    // Half folded on a horizontal hinge hingeAt dp down the window.
                    val y = with(density) { hingeAt.dp.toPx() }
                    resolveYoinWindowInfo(
                        width = width.dp,
                        height = height.dp,
                        isTabletop = true,
                        hingeBounds = Rect(0f, y, with(density) { width.dp.toPx() }, y),
                    )
                }
                CompositionLocalProvider(LocalYoinWindowInfo provides info) {
                    // The system bars a phone keeps over the player (Robolectric draws none).
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .padding(top = top, bottom = bottom),
                    ) { body() }
                }
            }
        }
    }

    private fun playing() = NowPlayingUiState.Playing(
        songTitle = "Goodnight, Tokyo",
        artist = "The Meridians",
        albumName = "Glass Orchard",
        coverArtUrl = null,
        isPlaying = true,
        durationMs = 240_000L,
        songId = "subsonic:1",
        rating = 8.4f,
        isStarred = true,
        lyrics = listOf(
            "Hold on to the afterglow", "Paper lanterns, carry me home", "I folded the evening into paper lanterns",
            "Let them drift where the harbor meets the sky", "Every word a place where you and I",
            "Every light a word I never said", "Could stand a little longer in the glow",
        ).mapIndexed { i, text -> LyricLine(startMs = i * 18_000L + 30_000L, text = text) },
        showLyricsTranslation = false,
        lyricsActionInFlight = null,
        lyricsLoading = false,
        queue = listOf(QueueItem("1", "Goodnight, Tokyo", "The Meridians", null)),
        currentQueueIndex = 0,
        playMode = PlayMode.RepeatAll,
        albumId = "a1",
        artistId = "ar1",
        activityContext = ActivityContext.Album(albumId = "a1", albumName = "Glass Orchard"),
    )

    private fun about() = SongAboutEntry(
        titleKey = "goodnight tokyo",
        artistKey = "the meridians",
        albumKey = "glass orchard",
        titleDisplay = "Goodnight, Tokyo",
        artistDisplay = "The Meridians",
        albumDisplay = "Glass Orchard",
        kind = SongAboutEntry.KIND_CANONICAL,
        entryKey = SongAboutEntry.CANON_LYRICIST,
        promptText = null,
        titleText = null,
        answerText = "Mara Quinn",
        createdAt = 1L,
        updatedAt = 1L,
    )
}
