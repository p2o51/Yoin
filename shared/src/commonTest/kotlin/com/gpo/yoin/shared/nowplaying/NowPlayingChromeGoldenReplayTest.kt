package com.gpo.yoin.shared.nowplaying

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Every Now Playing chrome golden vector answered again from the file's own inputs, on the JVM and the iOS simulator. */
class NowPlayingChromeGoldenReplayTest {

    @Test
    fun should_answerEveryGoldenVector_when_replayedFromTheFile() {
        val mismatches = NowPlayingChromeGolden.replay(NOW_PLAYING_CHROME_GOLDEN)
        assertEquals(emptyList(), mismatches, mismatches.joinToString("\n"))
    }

    @Test
    fun should_coverEverySection() {
        NowPlayingChromeGolden.sections.forEach { section ->
            assertTrue(NOW_PLAYING_CHROME_GOLDEN.contains("\"$section\": ["), section)
        }
    }
}
