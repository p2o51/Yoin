package com.gpo.yoin.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ScrapAboutExitTest {

    private val receipt = ScrapPiece.Receipt(header = "In Yoin", lines = emptyList(), tilt = 0f)
    private val pending = ScrapPiece.AlbumAbout(text = null, pending = true, tilt = 0f)

    @Test
    fun should_keepThePendingCardInPlace_when_itLeavesTheBook() {
        val exit = ScrapAboutExit()
        exit.step(listOf(pending, receipt))

        val shown = exit.step(listOf(receipt))

        assertEquals(listOf(pending, receipt), shown)
        assertSame(pending, exit.leaving)
    }

    @Test
    fun should_dropTheCard_when_itHasFolded() {
        val exit = ScrapAboutExit()
        exit.step(listOf(pending, receipt))
        exit.step(listOf(receipt))

        exit.finish()

        assertEquals(listOf(receipt), exit.step(listOf(receipt)))
        assertNull(exit.leaving)
    }

    @Test
    fun should_notHoldACard_when_aWrittenAboutLeaves() {
        val exit = ScrapAboutExit()
        exit.step(listOf(ScrapPiece.AlbumAbout(text = "Written.", pending = false, tilt = 0f), receipt))

        assertEquals(listOf(receipt), exit.step(listOf(receipt)))
        assertNull(exit.leaving)
    }

    @Test
    fun should_stopLeaving_when_theAboutComesBack() {
        val exit = ScrapAboutExit()
        exit.step(listOf(pending, receipt))
        exit.step(listOf(receipt))

        val again = ScrapPiece.AlbumAbout(text = null, pending = true, tilt = 0f)
        assertEquals(listOf(again, receipt), exit.step(listOf(again, receipt)))
        assertNull(exit.leaving)
    }
}
