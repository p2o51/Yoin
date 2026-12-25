package com.gpo.yoin.ui.component

import org.junit.Assert.assertEquals
import org.junit.Test

/** What leaves a list stays where it stood until it has folded. */
class HeldItemsTest {

    private data class Piece(val id: String, val words: String = id)

    private val held = HeldItems<Piece> { it.id }

    private fun List<HeldItem<Piece>>.read() = joinToString(" ") { item ->
        (if (item.leaving) "-" else if (item.arriving) "+" else "") + item.value.words
    }

    @Test
    fun the_first_list_is_simply_there() {
        assertEquals("a b", held.step(listOf(Piece("a"), Piece("b"))).read())
    }

    @Test
    fun one_gone_keeps_its_place_and_its_last_words_until_dropped() {
        held.step(listOf(Piece("a"), Piece("b", "old"), Piece("c")))
        held.step(listOf(Piece("a"), Piece("b", "last"), Piece("c")))

        assertEquals("a -last c", held.step(listOf(Piece("a"), Piece("c"))).read())
        held.drop("b")
        assertEquals("a c", held.step(listOf(Piece("a"), Piece("c"))).read())
    }

    @Test
    fun one_that_comes_back_is_no_longer_leaving() {
        held.step(listOf(Piece("a"), Piece("b")))
        held.step(listOf(Piece("a")))

        assertEquals("a b", held.step(listOf(Piece("a"), Piece("b"))).read())
        held.drop("b")
        assertEquals("a late drop takes nothing away", "a b", held.step(listOf(Piece("a"), Piece("b"))).read())
    }

    @Test
    fun one_swapped_for_another_opens_beside_it() {
        held.step(listOf(Piece("a"), Piece("b"), Piece("c")))

        assertEquals("a -b +x c", held.step(listOf(Piece("a"), Piece("x"), Piece("c"))).read())
        assertEquals("a -b -x c", held.step(listOf(Piece("a"), Piece("c"))).read().replace("+", ""))
    }

    @Test
    fun out_of_sight_nothing_is_held_and_nothing_opens() {
        held.step(listOf(Piece("a"), Piece("b")), animate = false)

        assertEquals("a c", held.step(listOf(Piece("a"), Piece("c")), animate = false).read())
    }

    @Test
    fun a_gap_belongs_to_the_pieces_on_both_sides_of_it() {
        assertEquals("the first has none", 0f, foldGap(0f, 1f), 0f)
        assertEquals(1f, foldGap(1f, 1f), 0f)
        assertEquals("the second closes with itself", 0.25f, foldGap(1f, 0.25f), 0f)
        assertEquals("and with the first folding above it", 0.25f, foldGap(0.25f, 1f), 0f)
    }
}
