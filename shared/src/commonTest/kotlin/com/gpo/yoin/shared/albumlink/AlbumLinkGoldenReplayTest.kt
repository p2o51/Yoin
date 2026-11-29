package com.gpo.yoin.shared.albumlink

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every album-link golden vector answered again from the file's own inputs, on every target (the JVM, and the iOS
 * simulator: Kotlin/Native must answer as the JVM did).
 */
class AlbumLinkGoldenReplayTest {

    @Test
    fun should_answerEveryGoldenVector_when_replayedFromTheFile() {
        val mismatches = AlbumLinkGolden.replay(ALBUM_LINK_GOLDEN)
        assertEquals(emptyList(), mismatches, mismatches.joinToString("\n"))
    }

    @Test
    fun should_coverEverySection() {
        AlbumLinkGolden.sections.forEach { section ->
            assertTrue(ALBUM_LINK_GOLDEN.contains("\"$section\": ["), section)
        }
    }
}
