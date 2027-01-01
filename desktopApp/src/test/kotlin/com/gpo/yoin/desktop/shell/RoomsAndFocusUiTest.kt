@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package com.gpo.yoin.desktop.shell

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.ported.component.LyricsTags
import com.gpo.yoin.desktop.theme.ReduceMotion
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** YOI-250 with the mouse in the real window: the Library's gap, Focus over the shell, and what resizing keeps. */
class RoomsAndFocusUiTest {
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        savedLocale = Locale.getDefault()
        ReduceMotion.setForTest(false)
        Locale.setDefault(Locale.ENGLISH)
    }

    @AfterTest
    fun tearDown() = Locale.setDefault(savedLocale)

    private fun stage(w: Int, h: Int, maxW: Int = w, maxH: Int = h, steps: RoomsAndFocusStage.Window.() -> Unit) =
        RoomsAndFocusStage().use { s -> s.run(s.app(queue = listOf(s.track(), s.track(1, "Low Tide"))), w, h, maxW = maxW, maxH = maxH, scale = 1f, steps = steps) }

    private fun RoomsAndFocusStage.Window.enterFocus() {
        until("the page") { exists(RailTags.RAIL) }
        settle(800)
        app.focusMode = true
        until("the lines") { exists(LyricsTags.line(4)) }
        frames(600)
    }

    /** One click on the gap opens the Library, one more folds it; a double-click is one; a drag still sizes it. */
    @Test
    fun aClickOnTheGapOpensTheLibraryAndFoldsIt() = stage(1440, 900) {
        until("the rail") { exists(RailTags.RAIL) }
        settle(800)
        fun open() = bounds(ShellTags.LIBRARY).width > ShellLayout.RAIL_COLLAPSED + 1f
        // The rail's own key stands under the covers, on none.
        val handle = bounds(RailTags.HANDLE)
        assertTrue(bounds(RailTags.LIST).bottom <= handle.top + 0.5f, "the handle lies over the covers")
        for (x in listOf(0f, ShellLayout.GAP / 2, ShellLayout.GAP + 4f)) {
            val at = bounds(ShellTags.GUTTER).left + x
            clickAt(at, 400f)
            frames(900)
            assertTrue(open(), "a click $x into the gap opens it")
            clickAt(bounds(ShellTags.GUTTER).left + x, 300f)
            frames(900)
            assertFalse(open(), "a click $x into the gap folds it")
        }
        val gap = bounds(ShellTags.GUTTER).center.x
        clickAt(gap, 400f)
        clickAt(gap, 400f)
        frames(900)
        assertTrue(open(), "the second click of a double-click doesn't fold it again")
        assertEquals(Route.Home, app.nav.current, "nor opens what came under the pointer")
    }

    @Test
    fun memoriesIsAKeyInTheTopRow() = stage(1000, 700) {
        until("the key") { exists(TitleTags.MEMORIES) }
        assertTrue(bounds(TitleTags.SEARCH_OVAL).let { it.width > it.height })
        click(TitleTags.MEMORIES)
        until("Memories") { app.nav.current is Route.Memories }
        frames(200)
        click(TitleTags.MEMORIES)
        frames(200)
        assertEquals(Route.Home, app.nav.current)
    }

    /** 51's steps: in Focus the keys hide by themselves, the mouse brings them back; they came back narrow on HarmonyOS. */
    @Test
    fun theBarComesBackAsWideAsItWas() = stage(1040, 1060, maxW = 1440) {
        enterFocus()
        frames(600)
        point(500f, 400f)
        point(500f, height - 30f)
        frames(700)
        until("the bar") { readable(BarTags.BAR) }
        val before = bounds(BarTags.BAR)
        assertEquals(1040f - 16f, before.width, 1f)
        repeat(3) {
            point(500f, 400f)
            frames(6_000)
            assertFalse(readable(BarTags.BAR), "the keys are hidden")
            point(510f + it, height - 30f)
            frames(700)
            assertEquals(before, bounds(BarTags.BAR))
        }
        // Resized while it was away, and in the middle of coming back.
        point(500f, 400f)
        frames(6_000)
        width = 1440f
        frames(300)
        point(500f, height - 30f)
        frames(48)
        width = 1100f
        frames(700)
        assertEquals(1100f - 16f, bounds(BarTags.BAR).width, 1f)
        // Another song, and out of Focus and in again at another width.
        app.player.next()
        frames(700)
        assertEquals(1100f - 16f, bounds(BarTags.BAR).width, 1f)
        app.focusMode = false
        frames(300)
        width = 1040f
        app.focusMode = true
        frames(1_500)
        point(500f, 400f)
        point(500f, height - 30f)
        frames(700)
        assertEquals(before, bounds(BarTags.BAR))
    }

    @Test
    fun nothingUnderFocusTakesAClick() = stage(1440, 900) {
        enterFocus()
        frames(6_000)
        // Along the hidden top row and bar, the rail and the page.
        for (x in listOf(40f, 130f, 500f, 720f, 800f, 1320f, 1360f, 1400f)) clickAt(x, 26f)
        for (y in listOf(120f, 300f, 600f)) clickAt(40f, y)
        for (y in listOf(200f, 500f)) clickAt(300f, y)
        assertEquals(Route.Home, app.nav.current)
        assertTrue(app.focusMode)
        assertEquals(null, app.menu)
        assertEquals(null, app.popover)
    }

    /** Focus opens with no keys; each edge brings its own, they go 3 s after the pointer left and never while it is on them. */
    @Test
    fun eachEdgeBringsItsKeysAndTheyGoAgain() = stage(1040, 1060) {
        fun shown() = readable(BarTags.BAR) to readable(LyricsToolTags.PILL)
        until("the rail") { exists(RailTags.RAIL) }
        settle(800)
        // The click that opens it is made where the bar will be: a tremble of the hand doesn't bring it.
        point(700f, height - 30f)
        app.focusMode = true
        frames(200)
        point(703f, height - 31f)
        frames(600)
        assertEquals(false to false, shown(), "Focus opens bare")
        frames(600)
        point(700f, 500f)
        point(600f, 480f)
        assertEquals(false to false, shown(), "the middle of the window brings nothing")
        point(600f, height - 20f)
        frames(600)
        assertEquals(true to false, shown())
        frames(8_000)
        assertEquals(true to false, shown(), "it stays while the pointer is on it")
        point(600f, 500f)
        frames(2_700)
        assertEquals(true to false, shown())
        frames(1_500)
        assertEquals(false to false, shown())
        point(900f, 20f)
        frames(600)
        assertEquals(false to true, shown())
        point(600f, 500f)
        frames(4_500)
        assertEquals(false to false, shown())
        // The keyboard brings the bar and keeps it.
        press(Key.Tab)
        frames(600)
        assertEquals(true to false, shown())
        frames(6_000)
        assertEquals(true to false, shown(), "it stays while the keyboard is in it")
        point(600f, height - 20f)
        frames(300)
        click(FocusTags.LEAVE)
        frames(300)
        assertFalse(app.focusMode)
    }

    /** What was opened or chosen in the lyrics is open in Focus, and the other way round. */
    @Test
    fun theTranslationIsOneStateForThePanelAndFocus() = stage(1440, 900) {
        until("the rail") { exists(RailTags.RAIL) }
        if (!app.store.data.value.settings.panelOpen) app.togglePanel()
        until("the lyrics") { exists(LyricsTags.line(4)) }
        app.translateLyrics()
        until("the translation in the panel") { app.showTranslation && exists(LyricsTags.TRANSLATION) }
        app.focusMode = true
        until("the translation in Focus") { test.onAllNodesWithTag(LyricsTags.TRANSLATION).fetchSemanticsNodes().isNotEmpty() }
        app.lyricTools.showTranslation = false
        frames(900)
        app.focusMode = false
        frames(900)
        assertFalse(exists(LyricsTags.TRANSLATION))
    }

    /** Another width keeps Focus, the translation and the sung line's place, both ways. */
    @Test
    fun anotherWidthKeepsFocusAndThePlace() = stage(1440, 900, maxH = 1060) {
        enterFocus()
        app.translateLyrics()
        until("the translation") { app.showTranslation }
        settle(1_200)
        fun place() = place(LyricsTags.line(4))!!.first
        val before = place()
        // Each width shows the line on its own seat in the first frame it is drawn at, and is the same coming back.
        for ((w, h) in listOf(1040f to 1060f, 960f to 620f, 1440f to 900f)) {
            width = w
            height = h
            frames(32)
            val first = place()
            frames(900)
            assertTrue(app.focusMode && app.showTranslation && app.lyricTools.following)
            assertEquals(first, place(), 1f, "the line moved after the window was $w x $h")
        }
        assertEquals(before, place(), 1f)
    }

    /** The panel folded by a narrow window comes back where its lyrics were scrolled to. */
    @Test
    fun aNarrowWindowGivesThePanelBackWhereItWas() = stage(1440, 900) {
        until("the rail") { exists(RailTags.RAIL) }
        if (!app.store.data.value.settings.panelOpen) app.togglePanel()
        until("the lyrics") { exists(LyricsTags.line(4)) }
        settle(800)
        val list = bounds(LyricsTags.line(4)).center
        repeat(3) { test.onNodeWithTag(RoomsAndFocusStage.STAGE).performMouseInput { moveTo(Offset(list.x, list.y)); scroll(2f) }; frames(64) }
        frames(900)
        assertFalse(app.lyricTools.following)
        fun tops() = lines().mapValues { it.value.first }
        val before = tops()
        width = 960f
        frames(1_200)
        width = 1440f
        frames(1_200)
        val shared = tops().filterKeys { it in before }
        assertTrue(shared.isNotEmpty())
        shared.forEach { (i, y) -> assertEquals(before.getValue(i), y, 1f, "line $i") }
    }

    @Test
    fun hiddenKeysAreOutOfTabsReach() = stage(1440, 900) {
        enterFocus()
        frames(6_000)
        assertFalse(readable(TitleTags.HOME) || readable(RailTags.RAIL), "the window under Focus is still there for VoiceOver")
        // Tab walks the bar and the tools, never what is underneath.
        val seen = mutableListOf<Rect>()
        repeat(45) {
            press(Key.Tab)
            frames(64)
            seen += focused().filter { it.width < width - 1f }
        }
        assertTrue(seen.toSet().size > 5, "Tab reaches the bar's keys: ${seen.toSet()}")
        seen.forEach { r ->
            assertTrue(r.top >= height - ShellLayout.BAR_BAND - 1f || r.bottom <= FocusEdges.TOP && r.left > width - 260f, "Tab went under Focus: $r")
        }
        assertEquals(Route.Home, app.nav.current)
    }
}
