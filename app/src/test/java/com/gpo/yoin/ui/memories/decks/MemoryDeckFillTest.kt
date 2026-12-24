package com.gpo.yoin.ui.memories.decks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The open deck's fill leaves the deck and comes back to it over many frames, never there or gone in one. */
class MemoryDeckFillTest {

    private fun grown(millis: Int, frame: (Float) -> MemoryDeckMotion) =
        (0..millis / FrameMs).map { fillGrow(frame(it * FrameMs / millis.toFloat()), n = 5) }

    private fun assertSteady(grown: List<Float>) {
        val steps = grown.zipWithNext { a, b -> b - a }
        assertTrue("one way: $grown", steps.all { it >= 0f } || steps.all { it <= 0f })
        assertTrue("no leap: $grown", steps.all { kotlin.math.abs(it) < 0.15f })
        assertTrue("seen near the deck's size: $grown", grown.count { it > 0f && it < 0.25f } >= 3)
    }

    @Test
    fun should_growOutOfTheDeck_when_itOpens() {
        val grown = grown(1150) { MemoryDeckMotion(t = it) }
        assertSteady(grown)
        // The same window as the lift and the fan: started at a tenth, the whole page at six tenths.
        assertEquals(0f, fillGrow(MemoryDeckMotion(t = 0.1f), 5), 0f)
        assertEquals(1f, fillGrow(MemoryDeckMotion(t = 0.6f), 5), 0f)
        // Well ahead of the cards as they fan out.
        assertTrue(fillGrow(MemoryDeckMotion(t = 0.3f), 5) > 0.7f)
    }

    @Test
    fun should_shrinkIntoTheDeck_when_itFolds() {
        for (position in 0..4) {
            assertSteady(grown(1100) { MemoryDeckMotion(t = 1f - it, position = position.toFloat(), closing = true) })
        }
    }

    /** Folding a card on its side, the deck's face is all there when the stream's is dropped, and not in one step. */
    @Test
    fun should_coverTheStreamsFace_when_theFacesAreSwapped() {
        assertEquals(0f, deckFaceShare(0.3f), 0f)
        assertEquals(0f, deckFaceShare(0.25f), 0f)
        assertTrue(deckFaceShare(0.18f) in 0.3f..0.7f)
        assertEquals(1f, deckFaceShare(0.1f), 1e-6f)
    }

    private companion object {
        const val FrameMs = 16
    }
}
