package com.gpo.yoin.ui.inbox

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The found song's words on a ground its cover has coloured. */
class InboxListenInkTest {
    @Test
    fun should_stayReadable_onAnyGround() {
        val inks = listOf(Color(0xFF006161), Color(0xFF9CF1F0), Color.Gray)
        val grounds = listOf(Color(0xFF749E92), Color(0xFF2C230D), Color(0xFFA6FBFA), Color.Gray, Color.Black, Color.White)
        for (ink in inks) for (ground in grounds) {
            val read = ink.readableOn(ground, 4.5f)
            assertTrue("$ink on $ground", read.contrastWith(ground) >= 4.5f)
        }
    }

    @Test
    fun should_beLeftAsItIs_whenItReadsAlready() {
        val ink = Color(0xFF002020)
        assertEquals(ink, ink.readableOn(Color(0xFF9CF1F0), 6f))
    }
}
