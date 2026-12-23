package com.gpo.yoin.ui.memories.decks

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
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

    /** The rail and the end hint follow the finger in the layout and draw passes. */
    @OptIn(InternalComposeTracingApi::class)
    @Test
    fun a_drag_through_the_stream_and_past_its_end_composes_neither_rail_nor_hint() {
        val deck = MemoryCardSamples.deck(null, null)
        var motion by mutableStateOf(MemoryDeckMotion(t = 1f, position = 2.4f))
        val composed = mutableListOf<String>()
        Composer.setTracer(
            object : CompositionTracer {
                override fun isTraceInProgress() = true

                override fun traceEventEnd() = Unit

                override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                    if ("PageRail" in info || "EndHint" in info) composed += info
                }
            },
        )
        try {
            rule.setContent {
                YoinTheme { Box { MemoryDecksFrame(deck, 0, motion = { motion }, listScroll = { 0f }, pressed = null, actions = null) } }
            }
            rule.waitForIdle()
            assertTrue("they are traced: $composed", composed.any { "PageRail" in it } && composed.any { "EndHint" in it })
            fun composedOver(positions: List<Float>, pulls: List<Int>): List<String> {
                composed.clear()
                positions.forEach { motion = motion.copy(position = it); rule.waitForIdle() }
                pulls.forEach { motion = motion.copy(pull = it.dp); rule.waitForIdle() }
                return composed.toList()
            }
            assertEquals(emptyList<String>(), composedOver(List(6) { 2.4f + it * 0.1f }, emptyList()))
            // The hint is composed once, as the last card comes near.
            val near = composedOver(List(10) { 3.05f + it * 0.1f }, emptyList())
            assertTrue("$near", near.count { "EndHintPill (" in it } <= 1 && near.none { "PageRail" in it })
            assertEquals(emptyList<String>(), composedOver(listOf(4f), List(10) { it * 5 }))
            // ... and again only where it arms.
            val armed = composedOver(emptyList(), List(8) { 50 + it * 5 })
            assertTrue("$armed", armed.count { "EndHintPill (" in it } <= 3)
        } finally {
            Composer.setTracer(null)
        }
    }
}
