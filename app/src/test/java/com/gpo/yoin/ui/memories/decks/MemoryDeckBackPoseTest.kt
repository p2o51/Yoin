package com.gpo.yoin.ui.memories.decks

import androidx.compose.ui.unit.dp
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.ui.memories.emblem.GrooveKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** YOI-96: back's preview of an open deck draws the cards in toward the one in view, and never up the page. */
class MemoryDeckBackPoseTest {

    private val h = 600.dp
    private val gap = 16.dp

    @Test
    fun should_leaveEveryCardAlone_when_backIsAtRest() {
        listOf(-2f, -1f, -0.4f, 0f, 0.5f, 1f, 2f).forEach { d ->
            assertEquals(BackPose(1f, 0.dp), backPose(d, 0f, h, gap))
        }
    }

    @Test
    fun should_shrinkTheNeighboursMoreThanTheCardInView_when_backIsFullyIn() {
        val focus = backPose(0f, 1f, h, gap)
        val before = backPose(-1f, 1f, h, gap)
        val after = backPose(1f, 1f, h, gap)
        assertEquals(1f - BackFocusShrink, focus.scale, 1e-6f)
        assertEquals(1f - BackNeighbourShrink, before.scale, 1e-6f)
        assertEquals(1f - BackNeighbourShrink, after.scale, 1e-6f)
        assertTrue(focus.scale > before.scale)
    }

    @Test
    fun should_neverMoveACardUp_when_backScrubs() {
        for (step in 0..20) {
            val b = step / 20f
            for (d in listOf(-3f, -1f, -0.5f, 0f, 0.3f, 1f, 2f)) {
                assertTrue("d=$d b=$b", backPose(d, b, h, gap).drop.value >= 0f)
            }
        }
    }

    @Test
    fun should_keepTheCardInViewsFoot_when_itShrinks() {
        val pose = backPose(0f, 1f, h, gap)
        // the height it loses comes off its top, so its foot stays where it was
        assertEquals((h * BackFocusShrink).value, pose.drop.value, 1e-3f)
        assertEquals(h.value, (pose.drop + h * pose.scale).value, 1e-3f)
    }

    @Test
    fun should_keepTheNextCardsTop_when_itShrinks() {
        assertEquals(0f, backPose(1f, 1f, h, gap).drop.value, 1e-6f)
        assertEquals(0f, backPose(2f, 0.6f, h, gap).drop.value, 1e-6f)
    }

    @Test
    fun should_bringTheCardBeforeDownOntoTheOneInView_when_backIsFullyIn() {
        val pose = backPose(-1f, 1f, h, gap)
        // its foot comes down by most of the gap (plus the hair the card in view sinks), and no further
        val foot = pose.drop - h * (1f - pose.scale)
        assertEquals((gap * BackGapClose + h * BackFocusShrink).value, foot.value, 1e-3f)
        assertTrue(foot < gap + h * BackFocusShrink)
    }

    @Test
    fun should_growWithBack_when_scrubbed() {
        var last = backPose(-1f, 0f, h, gap)
        for (step in 1..10) {
            val pose = backPose(-1f, step / 10f, h, gap)
            assertTrue(pose.scale <= last.scale)
            assertTrue(pose.drop >= last.drop)
            last = pose
        }
    }

    // --- the widget's card: which deck and card a focus key opens on ---

    private fun album(id: String) = MemoryLedgerAlbum("p1", "spotify", id, "Album $id", "Artist", null)

    private fun card(album: MemoryLedgerAlbum, song: String? = null) = MemoryCard(
        album = album,
        song = song,
        title = null,
        titleSource = CardTitleSource.None,
        score = null,
        scoreKind = GrooveKind.Unrated,
        trackRated = emptyList(),
        excerpt = null,
        songs = emptyList(),
        writings = 0,
        at = 0L,
    )

    private val a = album("a")
    private val b = album("b")
    private val c = album("c")
    private val months = listOf(
        Month("12月", listOf(card(a), card(b, "One"), card(b, "Two")), 0.dp, 0.dp),
        Month("11月", listOf(card(album("x")), card(c)), 0.dp, 400.dp),
    )

    @Test
    fun should_openOnTheCard_when_theKeyIsACards() {
        assertEquals(1 to 1, focusedCard(months, c.key))
        assertEquals(0 to 2, focusedCard(months, "${b.key}|Two"))
    }

    @Test
    fun should_openOnTheAlbumsNewestCard_when_theKeyIsAnAlbumOfSingles() {
        // the widget sends an album's key; an album of song scores only is a card per song
        assertEquals(0 to 1, focusedCard(months, b.key))
    }

    @Test
    fun should_openNothing_when_noCardIsOfIt() {
        assertNull(focusedCard(months, album("zzz").key))
    }
}
