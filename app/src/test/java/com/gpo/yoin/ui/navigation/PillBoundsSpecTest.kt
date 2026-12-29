package com.gpo.yoin.ui.navigation

import androidx.compose.animation.core.spring
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertSame
import org.junit.Test

class PillBoundsSpecTest {
    private val up = spring<Rect>()
    private val down = spring<Rect>()
    private val pill = Rect(150f, 2170f, 240f, 2260f)
    private val hero = Rect(60f, 240f, 840f, 1020f)

    @Test
    fun out_of_the_pill_its_copy_keeps_the_heros_pace() = assertSame(up, pillBoundsSpec(pill, hero, up, down))

    @Test
    fun back_into_the_pill_it_lands_on_its_own() = assertSame(down, pillBoundsSpec(hero, pill, up, down))
}
