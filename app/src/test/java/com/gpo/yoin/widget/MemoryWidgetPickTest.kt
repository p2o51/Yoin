package com.gpo.yoin.widget

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.component.ScoreEmblemKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Memories: the day's memory, Shuffle, the timeline tap, Spotify's no-overlay rule, the excerpt that fits. */
class MemoryWidgetPickTest {

    @Test
    fun should_moveOnByOne_when_theDayChanges() {
        val day = 20_000L
        val today = MemoryWidgetPick.index(count = 5, epochDay = day, offset = 0)
        val tomorrow = MemoryWidgetPick.index(count = 5, epochDay = day + 1, offset = 0)
        assertEquals((today + 1) % 5, tomorrow)
    }

    @Test
    fun should_walkTheWholePool_before_aMemoryComesBack() {
        val seen = (0 until 7).map { MemoryWidgetPick.index(count = 7, epochDay = 123L + it, offset = 3) }
        assertEquals(7, seen.toSet().size)
    }

    @Test
    fun should_showAnotherMemory_when_shuffled() {
        val day = 777L
        var offset = 0
        repeat(10) {
            val before = MemoryWidgetPick.index(4, day, offset)
            offset = MemoryWidgetPick.shuffled(offset)
            assertNotEquals(before, MemoryWidgetPick.index(4, day, offset))
        }
    }

    @Test
    fun should_showTheTappedMemory_when_aTimelineItemIsTapped() {
        val day = 19_999L
        for (target in 0 until 6) {
            val offset = MemoryWidgetPick.offsetFor(target, count = 6, epochDay = day)
            assertEquals(target, MemoryWidgetPick.index(6, day, offset))
        }
    }

    @Test
    fun should_returnNothing_when_thePoolIsEmpty() {
        assertEquals(-1, MemoryWidgetPick.index(0, 1L, 0))
    }

    @Test
    fun should_keepTheDaysOrder_when_thePoolArrivesInAnotherOrder() {
        val pool = listOf(5L, 1L, 9L, 3L, 7L)
        val a = MemoryWidgetPick.dailyOrder(pool) { it }
        val b = MemoryWidgetPick.dailyOrder(pool.reversed()) { it }
        assertEquals(a, b)
        assertEquals(pool.toSet(), a.toSet())
    }

    // ── Spotify's artwork rules ──────────────────────────────────────────────────────────────────────

    @Test
    fun should_neverOverlaySpotifyCovers() {
        assertFalse(widgetCoverTakesOverlay(MediaId.PROVIDER_SPOTIFY))
        assertTrue(widgetCoverTakesOverlay(MediaId.PROVIDER_SUBSONIC))
        assertTrue(widgetCoverTakesOverlay(MediaId.PROVIDER_APPLE_MUSIC))
        assertFalse(card(MediaId.PROVIDER_SPOTIFY).coverTakesOverlay)
    }

    @Test
    fun should_keepTheEmblemOffASpotifyCover_when_laidOut2x2() {
        val layout = MemoryAnchorLayout.of(overlayAllowed = false)
        assertTrue("gap ${layout.gap}", layout.gap >= MEMORY_ANCHOR_GAP)
    }

    @Test
    fun should_keepTheShipped2x2_when_theCoverTakesTheEmblem() {
        val layout = MemoryAnchorLayout.of(overlayAllowed = true)
        assertEquals(AnchorRect(0f, 64f, 120f), layout.cover)
        assertEquals(AnchorRect(74f, 0f, 110f), layout.emblem)
        assertTrue("the emblem bites the cover's corner", layout.gap < 0f)
    }

    // ── the excerpt ──────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_pickTheFirstExcerptThatFits_and_neverCutOne() {
        val long = "吉他像一层雾，人声在雾里说话。整张专辑都是这样，一直到最后一首才肯散开。"
        val short = "吉他像一层雾，人声在雾里说话。"
        val memory = card(MediaId.PROVIDER_SUBSONIC).copy(excerpts = listOf(long, short))
        assertEquals(long, memory.excerptFor(widthDp = 300f, fontSp = 15f, lines = 3))
        assertEquals(short, memory.excerptFor(widthDp = 186f, fontSp = 13f, lines = 2))
        assertNull(memory.excerptFor(widthDp = 60f, fontSp = 13f, lines = 1))
    }

    @Test
    fun should_keepMemoryWideExcerptWithinSafeCjkHeight_when_titleWrapsToTwoLines() {
        // 4×2 / 3×2 cell (~148dp inner height) with 2-line title + album line fits at most 1 safe excerpt line.
        val lines4x2 = memoryWideExcerptLines(
            availableHeightDp = 148f,
            topRowHeightDp = 34f,
            titleLines = 2,
            titleSizeSp = 18f,
            hasAlbumLine = true,
        )
        assertEquals(1, lines4x2)

        // Single-line title leaves room for 2 lines cleanly.
        val linesOneLineTitle = memoryWideExcerptLines(
            availableHeightDp = 148f,
            topRowHeightDp = 34f,
            titleLines = 1,
            titleSizeSp = 18f,
            hasAlbumLine = true,
        )
        assertEquals(2, linesOneLineTitle)
    }

    private fun card(provider: String) = MemoryCard(
        sessionId = 1L,
        albumId = MediaId(provider, "a"),
        title = "雾里说话的人",
        titled = true,
        albumName = "Heaven or Las Vegas",
        artistName = "Cocteau Twins",
        coverUrl = null,
        score = 9.2f,
        scoreKind = ScoreEmblemKind.Album,
        trackRated = List(10) { true },
        lastHeardAt = null,
        excerpts = emptyList(),
    )
}
