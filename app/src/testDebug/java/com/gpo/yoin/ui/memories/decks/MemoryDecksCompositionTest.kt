package com.gpo.yoin.ui.memories.decks

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A deck in flight moves in the layout and draw passes: its cards are composed as they change face, not on each frame. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "zh-rCN-w411dp-h891dp-notnight-mdpi")
class MemoryDecksCompositionTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun most_frames_of_the_flight_compose_no_card() {
        val sample = MemoryCardSamples.deck(null, null)
        // Every card asks for its art as it is composed.
        var asked = 0
        val art = object : Map<String, CardArt> by sample.art {
            override fun get(key: String): CardArt? {
                asked++
                return sample.art[key]
            }
        }
        val deck = MemoryCardSet(sample.memories, art, sample.today, sample.zone, sample.serif)
        var motion by mutableStateOf(MemoryDeckMotion(t = 0.01f))
        rule.setContent {
            YoinTheme { Box { MemoryDecksFrame(deck, 0, motion = { motion }, listScroll = { 0f }, pressed = null, actions = null) } }
        }
        rule.waitForIdle()
        for (closing in listOf(false, true)) {
            val composing = mutableListOf<Int>()
            for (frame in 1..70) {
                val before = asked
                motion = motion.copy(t = if (closing) 1f - frame / 72f else frame / 72f, closing = closing)
                rule.waitForIdle()
                if (asked > before) composing += frame
            }
            // Each of the five cards changes face once and those far below come in or go once; as the fold starts, the
            // scroll edge running off the page goes over the cards' frames for its first tenth (their faces stay).
            assertTrue("closing $closing: frames $composing compose", composing.size <= if (closing) 16 else 8)
        }
    }
}
