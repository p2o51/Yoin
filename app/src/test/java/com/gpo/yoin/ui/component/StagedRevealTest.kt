package com.gpo.yoin.ui.component

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createComposeRule
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StagedRevealTest {

    @get:Rule
    val rule = createComposeRule()

    private var there by mutableStateOf(true)
    private var ready by mutableStateOf(true)
    private lateinit var reveal: StagedReveal

    private fun page(latch: StagedRevealLatch?) {
        rule.mainClock.autoAdvance = false
        rule.setContent { YoinTheme { if (there) reveal = rememberStagedReveal("page", ready, latch) } }
        rule.mainClock.advanceTimeByFrame()
    }

    private fun set(change: () -> Unit) {
        change()
        Snapshot.sendApplyNotifications()
    }

    private fun leaveAndComeBack() {
        set { there = false }
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        set { there = true }
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
    }

    @Test
    fun should_beSimplyThere_when_aPageThatHasPlayedComesBack() {
        page(StagedRevealLatch())
        assertTrue("it plays the first time", reveal.hero < 1f)
        rule.mainClock.advanceTimeBy(2_000)
        assertEquals(1f, reveal.hero, 0f)
        val first = reveal
        leaveAndComeBack()
        assertNotSame("the page is another one", first, reveal)
        assertEquals(1f, reveal.hero, 0f)
        assertEquals(1f, reveal.payload, 0f)
    }

    @Test
    fun should_playStill_when_thePageLeftBeforeItWasReady() {
        ready = false
        page(StagedRevealLatch())
        leaveAndComeBack()
        assertEquals(0f, reveal.hero, 0f)
        set { ready = true }
        rule.mainClock.advanceTimeBy(2_000)
        assertEquals(1f, reveal.hero, 0f)
    }
}
