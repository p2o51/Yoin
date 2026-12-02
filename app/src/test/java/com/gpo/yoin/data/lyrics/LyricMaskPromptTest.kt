package com.gpo.yoin.data.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Made-up lines; the answers stand in for what Gemini Nano might say.
class LyricMaskPromptTest {

    private val line = "that b***h said ****, it's ****ing cold"
    private val masks = LyricMasks.find(line)

    @Test
    fun should_listEveryMaskWithItsStarCount_when_buildingPrompt() {
        val prompt = LyricMaskPrompt.build("Cold Song", "Someone", line, masks, previous = "before", next = "after")
        assertTrue(prompt.contains("1. b***h (3 stars)"))
        assertTrue(prompt.contains("2. **** (4 stars)"))
        assertTrue(prompt.contains("3. ****ing (4 stars)"))
        assertTrue(prompt.contains("Line before: before"))
        assertTrue(prompt.contains("Line after: after"))
        assertTrue(prompt.endsWith("Answer:"))
    }

    @Test
    fun should_fillFittingAnswers_when_modelNamesWords() {
        val fills = LyricMaskPrompt.parse("1: bitch\n2: damn\n3: fucking", line, masks)
        assertEquals(listOf("itc", "damn", "fuck"), fills.map { it.text })
        assertEquals("that bitch said damn, it's fucking cold", LyricMasks.apply(line, fills))
    }

    @Test
    fun should_leaveMasks_when_answerIsUnknownOrDoesNotFit() {
        val fills = LyricMaskPrompt.parse("1: UNKNOWN\n2: d-mn\n3. going", line, masks)
        assertTrue(fills.isEmpty())
    }

    @Test
    fun should_ignoreChatter_when_modelExplains() {
        val fills = LyricMaskPrompt.parse("Sure! Here you go:\n2) shit\n9: extra\n2: damn", line, masks)
        assertEquals(listOf("shit"), fills.map { it.text })
    }
}
