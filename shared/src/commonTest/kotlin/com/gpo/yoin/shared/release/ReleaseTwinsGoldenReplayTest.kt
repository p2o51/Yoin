package com.gpo.yoin.shared.release

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Every explicit / clean twin golden vector answered again from the file's own inputs, on every target. */
class ReleaseTwinsGoldenReplayTest {

    @Test
    fun should_answerEveryGoldenVector_when_replayedFromTheFile() {
        val mismatches = ReleaseTwinsGolden.replay(RELEASE_TWINS_GOLDEN)
        assertEquals(emptyList(), mismatches, mismatches.joinToString("\n"))
    }

    @Test
    fun should_coverEverySection() {
        ReleaseTwinsGolden.sections.forEach { section ->
            assertTrue(RELEASE_TWINS_GOLDEN.contains("\"$section\": ["), section)
        }
    }
}
