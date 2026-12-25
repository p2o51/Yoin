package com.gpo.yoin.desktop.theme

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.gpo.yoin.ui.theme.GoogleSansFlexDisplay
import com.gpo.yoin.ui.theme.GoogleSansFlexRounded
import com.gpo.yoin.ui.theme.GoogleSansFlexRoundedDisplay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** The variable file's cuts share a weight; on the desktop they must not draw as whichever was laid out first. */
@OptIn(ExperimentalTestApi::class)
class YoinFontCutsTest {
    private val text = "Rounded and display, 0123456789"

    @Test
    fun cutsOfOneWeight_keepTheirOwnAxes_whicheverComesFirst() = runComposeUiTest {
        setContent {}
        val cuts = listOf(GoogleSansFlexRounded, GoogleSansFlexRoundedDisplay, GoogleSansFlexDisplay)
        val alone = cuts.map { widths(listOf(it)).single() }
        assertEquals(alone, widths(cuts))
        assertEquals(alone.reversed(), widths(cuts.reversed()))
        // The optical size sets the advances: the text cut is wider than the 72 pt display cut.
        assertNotEquals(alone[0], alone[1])
    }

    /** The families' line widths, laid out in this order by one resolver (one font cache, as in a running app). */
    private fun widths(families: List<FontFamily>): List<Int> {
        val measurer = TextMeasurer(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr, cacheSize = 0)
        return families.map {
            measurer.measure(text, TextStyle(fontFamily = it, fontWeight = FontWeight.SemiBold, fontSize = 100.sp)).size.width
        }
    }
}
