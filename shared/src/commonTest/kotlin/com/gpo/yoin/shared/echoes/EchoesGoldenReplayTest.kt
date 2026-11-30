package com.gpo.yoin.shared.echoes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every 回响 / Echoes golden vector answered again from the file's own inputs, on every target (the JVM, and the
 * iOS simulator: Kotlin/Native's date arithmetic and float printing must answer as the JVM's did).
 */
class EchoesGoldenReplayTest {

    @Test
    fun should_answerEveryGoldenVector_when_replayedFromTheFile() {
        val mismatches = EchoesGolden.replay(ECHOES_GOLDEN)
        assertEquals(emptyList(), mismatches, mismatches.joinToString("\n"))
    }

    @Test
    fun should_coverEverySection() {
        EchoesGolden.sections.forEach { section ->
            assertTrue(ECHOES_GOLDEN.contains("\"$section\": ["), section)
        }
    }
}
