package com.gpo.yoin.shared.inbox.image

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** "title - artist" however the dash was spaced (YOI-97): one side is enough; a wide or long dash needs none. */
class RuleSongExtractorDashTest {

    private fun read(text: String) =
        RuleSongExtractor.extract(OcrText(listOf(OcrLine(text, 40, 100, 1000, 140))))
            .filter { it.rule == CandidateRule.Dash }
            .map { it.title to it.artist }

    @Test
    fun should_split_when_theDashHasASpaceOnOneSide() {
        assertEquals(listOf("夜曲黄昏" to "周杰伦"), read("夜曲黄昏 -周杰伦"))
        assertEquals(listOf("晴天" to "周杰伦"), read("晴天 -周杰伦"))
        assertEquals(listOf("晴天" to "周杰伦"), read("晴天- 周杰伦"))
        assertEquals(listOf("晴天" to "周杰伦"), read("晴天 －周杰伦"))
        assertEquals(listOf("Lemon" to "米津玄師"), read("Lemon –米津玄師"))
        assertEquals(listOf("Lemon" to "米津玄師"), read("Lemon— 米津玄師"))
        assertEquals(listOf("晴天" to "周杰伦"), read("晴天 - 周杰伦"))
    }

    @Test
    fun should_split_atAWideOrLongDash_withNoSpaces() {
        assertEquals(listOf("花火とカセット" to "米津玄師"), read("花火とカセット－米津玄師"))
        assertEquals(listOf("花火とカセット" to "米津玄師"), read("花火とカセット—米津玄師"))
    }

    @Test
    fun should_split_atAHyphenWithNoSpaces_betweenHanKanaOrHangul() {
        // ML Kit drops the spaces in Chinese lines: "夜曲黄昏 -周杰伦" arrives as "夜曲黄昏-周杰伦".
        assertEquals(listOf("夜曲黄昏" to "周杰伦"), read("夜曲黄昏-周杰伦"))
        assertEquals(listOf("晴天" to "周杰伦"), read("晴天-周杰伦"))
        assertEquals(listOf("花火とカセット" to "米津玄師"), read("花火とカセット-米津玄師"))
        assertEquals(listOf("봄날" to "방탄소년단"), read("봄날-방탄소년단"))
    }

    @Test
    fun should_notSplitAHyphenWithNoSpaces_unlessBothSidesAreCjk() {
        listOf("Spider-Man", "AC-DC", "Jay-Z周杰伦", "周杰伦-Jay", "Lemon-米津玄師").forEach {
            assertEquals(emptyList(), read(it), it)
        }
    }

    @Test
    fun should_notSplitAHyphenInsideAWord() {
        assertEquals(emptyList(), read("Jay-Z"))
        assertEquals(emptyList(), read("K-pop"))
        assertEquals(emptyList(), read("Wi-Fi"))
        assertEquals(emptyList(), read("Jay-Z Empire"))
        val named = read("Empire State of Mind - Jay-Z")
        assertTrue("Empire State of Mind" to "Jay-Z" in named, named.toString())
        val oneSide = read("Run This Town -Jay-Z")
        assertEquals(listOf("Run This Town" to "Jay-Z"), oneSide)
    }
}
