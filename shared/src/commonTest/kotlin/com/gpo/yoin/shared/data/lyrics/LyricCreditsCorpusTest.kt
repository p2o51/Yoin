package com.gpo.yoin.shared.data.lyrics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Holds [LyricCreditsExtractor] to every hand mark in [LyricCreditsCorpus] (YOI-42). */
class LyricCreditsCorpusTest {

    @Test
    fun should_leaveExactlyTheSungLines_when_eachCorpusLyricIsParsed() {
        assertTrue(LyricCreditsCorpus.cases.size >= 30)
        LyricCreditsCorpus.cases.forEach { case ->
            val left = LrcParser.parse(case.lrc).lines.map { it.text.trim() }.filter(String::isNotEmpty)
            assertEquals(case.kept, left, case.name)
        }
    }

    @Test
    fun should_giveAboutTheExpectedCredits_when_eachCorpusLyricIsParsed() {
        LyricCreditsCorpus.cases.forEach { case ->
            val credits = LrcParser.parse(case.lrc).credits
            case.headlines.forEach { (role, names) ->
                assertEquals(names, credits?.namesFor(role), "${case.name}: $role")
            }
            case.others?.let { assertEquals(it, credits?.others.orEmpty().map { c -> c.role }, "${case.name}: others") }
            case.notices?.let { assertEquals(it, credits?.notices.orEmpty(), "${case.name}: notices") }
        }
    }
}
