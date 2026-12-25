package com.gpo.yoin.ui.inbox

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where an opened card lies, at any width and display size: a phone's card is the window less its two margins. */
class InboxCardPlacesTest {
    private fun ground(widthPx: Int, dpi: Int, middle: Boolean = false) = Density(dpi / 160f).run {
        val size = Size(widthPx.toFloat(), widthPx * 2f)
        val center = Offset(size.width / 2, size.height / 2).takeIf { middle }
        cardPlaces(InboxCardRoom(size, top = 100f, bottom = size.height - 100f, middle = center), textHeight = 200f, rtl = false).ground
    }

    @Test
    fun should_layTheCardBetweenItsMargins_when_theDisplaySizeRoundsTheOtherWay() {
        // The windows a larger Display size gives, and the 360dp phone in the Inbox tip.
        for ((width, dpi) in listOf(1008 to 456, 1280 to 532, 1344 to 672, 1440 to 612, 801 to 356)) {
            val inset = CardInset.value * dpi / 160f
            val ground = ground(width, dpi)
            assertEquals("$width px at $dpi", inset, ground.left, 0.01f)
            assertEquals("$width px at $dpi", width - inset, ground.right, 0.01f)
        }
    }

    @Test
    fun should_stayInTheWindow_atEveryDisplaySize() {
        for (dpi in 120..800) {
            for (width in listOf(720, 801, 1008, 1080, 1280, 1344, 1440, 1600, 2560)) {
                for (middle in listOf(false, true)) {
                    val ground = ground(width, dpi, middle)
                    assertTrue("$width px at $dpi: $ground", ground.left >= 0f && ground.right <= width + 0.01f)
                }
            }
        }
    }
}
