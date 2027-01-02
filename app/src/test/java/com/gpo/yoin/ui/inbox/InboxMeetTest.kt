package com.gpo.yoin.ui.inbox

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import com.gpo.yoin.data.inbox.InboxDraft
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.ui.addpanel.AddPanelHost
import com.gpo.yoin.ui.addpanel.AddPanelState
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Where the add panel and the wall meet (Inbox v3): what the panel adds becomes one whole piece at the front, wherever
 * the wall was; the undo pill and an opened card make way for the panel; back closes the panel, then the card, then the page.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp")
class InboxMeetTest {
    @get:Rule
    val rule = createComposeRule()

    private var rows by mutableStateOf(emptyList<InboxRowUi>())
    private var sheet by mutableStateOf(InboxSheetState())
    private var landing by mutableStateOf<InboxLanding?>(null)
    private var kind by mutableStateOf<InboxKind?>(null)
    private var undo by mutableStateOf<InboxUndoUi?>(null)
    private var pageLeft = 0
    private var archivedOnPage by mutableStateOf<String?>(null)
    private val archived = mutableListOf<String>()
    private val scroll = ScrollState(0)
    private val target = InboxLandingTarget()
    private lateinit var stage: InboxStage
    private lateinit var springs: InboxSprings
    private lateinit var back: OnBackPressedDispatcher
    private lateinit var panel: AddPanelState

    @Before
    fun still() {
        InboxInspection.still = true
    }

    private fun row(id: String, title: String, at: Long, image: InboxImageUi? = null) = InboxRowUi(
        id = id, kind = if (image == null) InboxKind.Song else InboxKind.Image, title = title, artist = "Someone", album = null, coverUrl = null,
        origin = InboxOrigin.Searched, originService = null, listedAt = at, accounts = emptyList(), image = image,
    )

    private fun hit(title: String, kind: InboxKind = InboxKind.Song) = InboxHitUi(
        key = "h", kind = kind, title = title, line = "Someone", coverUrl = null, inInbox = false,
        draft = InboxDraft(kind, title, "Someone", origin = InboxOrigin.Searched),
    )

    private fun wall(count: Int) = List(count) { row("e$it", "Song $it", Now - it * Day) }

    private fun show(list: List<InboxRowUi>) {
        rows = list
        rule.setContent {
            back = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            BackHandler { pageLeft++ }
            YoinTheme {
                AddPanelHost {
                    Box(Modifier.fillMaxSize()) {
                        stage = rememberInboxStage()
                        springs = rememberInboxSprings()
                        CompositionLocalProvider(LocalInboxStage provides stage) {
                            InboxPane(
                                state = InboxUiState(rows, loaded = true),
                                onAddToLibrary = { _, _ -> },
                                onResearch = { _, _ -> },
                                onAddClick = {},
                                onCapacityClick = {},
                                now = Now,
                                scrollState = scroll,
                                landing = landing,
                                landingTarget = target,
                                onLandingShown = { landing = null },
                                addOpen = sheet.open,
                                addPanel = {
                                    panel = it
                                    InboxAddPanel(
                                        state = it,
                                        sheet = sheet,
                                        actions = InboxAddActions(
                                            close = { sheet = sheet.copy(open = false, leaving = false) },
                                            landed = {
                                                landing = landing?.copy(landed = true)
                                                sheet = sheet.copy(open = false, leaving = false)
                                            },
                                        ),
                                        landing = landing,
                                        landingTarget = target,
                                        finder = StillFinder.of { null },
                                    )
                                },
                                undo = undo,
                                onArchive = { archived += it },
                                archivedOnPage = archivedOnPage,
                                onArchivedOnPageTaken = { archivedOnPage = null },
                                kindFilter = kind,
                            )
                        }
                        InboxStageLayer(stage)
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun words(title: String) = InboxSheetState(open = true, mode = InboxSheetMode.Text, text = InboxTextState.Found(title, listOf(hit(title))))

    private fun add(row: InboxRowUi) {
        rule.runOnIdle {
            rows = listOf(row) + rows.filterNot { it.id == row.id }
            landing = InboxLanding(row.id, hit(row.title, row.kind))
            sheet = sheet.copy(leaving = true)
        }
        rule.waitForIdle()
    }

    private fun assertWhole(id: String) {
        val node = stage.wall[id]!!
        assertFalse(node.awaited)
        assertEquals(1f, node.grown.value, .001f)
        assertEquals(1f, node.shape.value, .001f)
        assertEquals(1f, node.words.value, .001f)
        assertNull(landing)
        assertFalse(sheet.open)
    }

    // ── what is added lands ──

    @Test
    fun should_becomeOnePieceAtTheFront_when_somethingNewIsAdded() {
        show(wall(3))
        rule.runOnIdle { sheet = words("New") }
        rule.waitForIdle()
        add(row("new", "New", Now))

        assertWhole("new")
        assertEquals("new", stage.wall.plan!!.slots.first().id)
        rule.onAllNodesWithText("New").assertCountEquals(1)
        assertTrue("the flight reached its piece", target.met)
    }

    @Test
    fun should_moveToTheFront_and_notDouble_when_itIsOnTheWallAlready() {
        show(wall(4))
        rule.runOnIdle { sheet = words("Song 2") }
        rule.waitForIdle()
        add(rows[2].copy(listedAt = Now + 1))

        assertWhole("e2")
        assertEquals("e2", stage.wall.plan!!.slots.first().id)
        assertEquals(4, stage.wall.plan!!.slots.size)
        rule.onAllNodesWithText("Song 2").assertCountEquals(1)
    }

    @Test
    fun should_landOnThePieceKeptBefore_when_theLinkJoinsItInFlight() {
        show(wall(4))
        rule.runOnIdle { sheet = words("Song 2") }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.runOnIdle {
            rows = listOf(row("link", "Song 2", Now)) + rows
            landing = InboxLanding("link", hit("Song 2"))
            sheet = sheet.copy(leaving = true)
        }
        fun frames(ms: Int) = repeat(ms / 16) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
        }
        frames(480)
        // The link's own piece goes, the older one comes to the front; that it is the one to land on is told a moment later.
        rule.runOnIdle { rows = listOf(rows[3].copy(listedAt = Now + 1)) + rows.filterNot { it.id == "link" || it.id == "e2" } }
        frames(200)
        assertFalse("still on its way", landing!!.landed)
        rule.runOnIdle { landing = landing!!.copy(entryId = "e2") }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        assertTrue("the flight reached its piece", target.met)
        assertWhole("e2")
        assertEquals("e2", stage.wall.plan!!.slots.first().id)
        assertEquals(4, stage.wall.plan!!.slots.size)
        rule.onAllNodesWithText("Song 2").assertCountEquals(1)
    }

    @Test
    fun should_comeToTheTop_when_theWallWasScrolledDown() {
        show(wall(12))
        rule.runOnIdle { scroll.dispatchRawDelta(1_500f) }
        rule.runOnIdle {
            assertTrue(scroll.value > 1_000)
            sheet = words("New")
        }
        rule.waitForIdle()
        add(row("new", "New", Now))

        assertEquals(0, scroll.value)
        assertWhole("new")
    }

    @Test
    fun should_landWhereThePieceIs_andLeanAsItDoes_when_aPhotoIsKept() {
        show(wall(2))
        val image = InboxImageUi("/none.png", 900, 1_200, screenshot = false, appName = null, reading = InboxImageReading.Done, stickers = emptyList())
        val print = row("img", "", Now, image)
        rule.runOnIdle { sheet = words("New") }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread {
            rows = listOf(print) + rows
            landing = InboxLanding("img", hit("", InboxKind.Image))
            sheet = sheet.copy(leaving = true)
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(48)

        val slot = stage.wall["img"]!!.slot
        assertTrue(stage.wall["img"]!!.awaited)
        assertEquals(inboxPrintLean(print), run { target.bounds; target.lean }, 0f)
        assertEquals(Rect(stage.wallAt!!.positionOnScreen() + Offset(slot.x, slot.y), Size(slot.k, slot.k)), target.bounds)

        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertWhole("img")
    }

    @Test
    fun should_growIn_when_nothingFliesThere() {
        show(wall(1))
        // The panel is gone by the time its entry is known: landed at once.
        rule.runOnIdle {
            landing = InboxLanding("new", hit("New"))
            rows = listOf(row("new", "New", Now)) + rows
        }
        rule.runOnIdle { landing = landing?.copy(landed = true) }
        rule.waitForIdle()
        assertWhole("new")
        assertFalse(target.met)
    }

    @Test
    fun should_putTheDrawingAway_when_theFirstThingLands() {
        show(emptyList())
        rule.onNodeWithTag(InboxEmptyTag).assertExists()
        rule.runOnIdle { sheet = words("New") }
        rule.waitForIdle()
        add(row("new", "New", Now))

        rule.onNodeWithTag(InboxEmptyTag).assertDoesNotExist()
        assertWhole("new")
    }

    @Test
    fun should_showTheFootnoteOnlyOnceTheDrawingHasLeft_when_theFirstThingLands() {
        show(emptyList())
        rule.runOnIdle { sheet = words("New") }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread {
            rows = listOf(row("new", "New", Now))
            landing = InboxLanding("new", hit("New"))
            sheet = sheet.copy(leaving = true)
        }
        fun there(matcher: SemanticsMatcher) = rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
        val footnote = hasText("1/10")
        var together = 0
        repeat(180) {
            rule.waitForIdle()
            if (there(footnote) && there(hasTestTag(InboxEmptyTag))) together++
            rule.mainClock.advanceTimeByFrame()
        }
        rule.waitForIdle()
        assertEquals("frames with both", 0, together)
        assertTrue("the footnote comes after all", there(footnote))
        rule.mainClock.autoAdvance = true
    }

    // ── what makes way for the panel ──

    @Test
    fun should_putTheUndoBehindThePanel_and_bringItBackAfter() {
        show(wall(2))
        rule.runOnIdle { undo = InboxUndoUi("gone", row("gone", "Gone", Now), added = false, serial = 1) }
        rule.waitForIdle()
        val pill = hasContentDescription("Undo", substring = true)
        rule.onNode(pill).assertIsEnabled()

        rule.runOnIdle { sheet = InboxSheetState(open = true) }
        rule.waitForIdle()
        rule.onNode(pill).assertIsNotEnabled()

        rule.runOnIdle { sheet = InboxSheetState() }
        rule.waitForIdle()
        rule.onNode(pill).assertIsEnabled()
    }

    @Test
    fun should_closeThePanel_thenTheCard_thenThePage_when_goingBack() {
        show(wall(2))
        rule.runOnIdle { stage.wall["e0"]!!.let { stage.open(InboxCard(it.row, it), springs) } }
        rule.waitForIdle()
        rule.runOnIdle { back.onBackPressed() }
        rule.runOnIdle { assertNull(stage.open) }
        assertEquals(0, pageLeft)

        // Asked for from outside while a card is open: the card goes back first, then the panel is what back closes.
        rule.runOnIdle { stage.wall["e0"]!!.let { stage.open(InboxCard(it.row, it), springs) } }
        rule.waitForIdle()
        rule.runOnIdle { sheet = InboxSheetState(open = true) }
        rule.waitForIdle()
        assertNull(stage.open)
        rule.runOnIdle { back.onBackPressed() }
        rule.runOnIdle { assertFalse(sheet.open) }
        assertEquals(0, pageLeft)

        rule.runOnIdle { back.onBackPressed() }
        assertEquals(1, pageLeft)
    }

    @Test
    fun should_goAwayAndComeBackOnASpring_when_aSongIsOpened() {
        show(wall(2))
        // Once, for the button's own state.
        rule.runOnIdle { sheet = InboxSheetState(open = true) }
        rule.waitForIdle()
        rule.runOnIdle { sheet = InboxSheetState() }
        rule.waitForIdle()
        val plus = hasContentDescription("Add")
        rule.onNode(plus).assertIsEnabled()

        rule.mainClock.autoAdvance = false
        fun steps(change: () -> Unit): List<Float> {
            rule.runOnUiThread(change)
            return List(60) {
                rule.waitForIdle()
                rule.mainClock.advanceTimeByFrame()
                panel.away.value
            }
        }

        fun assertSmooth(steps: List<Float>) =
            assertTrue("no jump in $steps", steps.zipWithNext().all { (a, b) -> kotlin.math.abs(b - a) < .3f })
        val out = steps { stage.wall["e0"]!!.let { stage.open(InboxCard(it.row, it), springs) } }
        assertSmooth(out)
        assertEquals(1f, out.last(), .01f)
        rule.onAllNodes(plus).assertCountEquals(0)

        // Asked for from outside now: the button is back before anything grows out of it.
        val shown = mutableListOf<Boolean>()
        rule.runOnUiThread { sheet = InboxSheetState(open = true) }
        val back = List(90) {
            rule.waitForIdle()
            shown += panel.shown
            rule.mainClock.advanceTimeByFrame()
            panel.away.value
        }
        assertSmooth(back)
        assertTrue(shown.last())
        assertTrue(back[shown.indexOf(true)] < .1f)
        rule.mainClock.autoAdvance = true
    }

    @Test
    fun should_letGoOnTheWall_asAPullDoes_when_archivedOnItsPage() {
        show(wall(3))
        rule.runOnIdle { archivedOnPage = "e1" }
        rule.waitForIdle()
        assertEquals(listOf("e1"), archived)
        assertNull(archivedOnPage)
        assertEquals("the wall has closed up", listOf("e0", "e2"), stage.wall.plan!!.slots.map { it.id })
    }

    @Test
    fun should_archiveAllTheSame_when_itsPieceIsNotShown() {
        kind = InboxKind.Album
        show(wall(3))
        rule.runOnIdle { archivedOnPage = "e1" }
        rule.waitForIdle()
        assertEquals(listOf("e1"), archived)
    }

    private companion object {
        const val Day = 86_400_000L
        const val Now = 1_790_000_000_000L
    }
}
