package com.gpo.yoin.data.remote

import com.gpo.yoin.data.local.SongAboutEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiResponseParsersTest {

    @Test
    fun should_parseCanonicalAboutInOrderAndDropPlaceholders_when_responseIsPartial() {
        val raw = """
            [ creation_time ]
            1997
            [/creation_time]
            [CREATION_LOCATION]N/A[/CREATION_LOCATION]
            [LYRICIST]null[/LYRICIST]
            [COMPOSER]无法获取[/COMPOSER]
            [PRODUCER] Nigel Godrich [/PRODUCER]
            [REVIEW]
            A landmark art-rock track.
            [/REVIEW]
        """.trimIndent()

        val parsed = GeminiResponseParsers.parseTaggedResponse(raw)

        assertEquals(
            listOf(
                GeminiService.CanonicalAboutValue(SongAboutEntry.CANON_CREATION_TIME, "1997"),
                GeminiService.CanonicalAboutValue(SongAboutEntry.CANON_PRODUCER, "Nigel Godrich"),
                GeminiService.CanonicalAboutValue(SongAboutEntry.CANON_REVIEW, "A landmark art-rock track."),
            ),
            parsed,
        )
    }

    @Test
    fun should_stopAtNextField_when_aClosingTagIsMissingOrMisspelt() {
        val raw = """
            [CREATION_TIME]
            2026
            [CREATION_LOCATION]台北[/CREATION_LOCATION]
            [LYRICIST]徐佳莹、葛大为[/LYRICIST_]
            [COMPOSER]徐佳莹[/COMPOSER]
            [PRODUCER]N/A[/PRODUCER]
            [REVIEW]一首关于留白的歌。[/REVIEW]
        """.trimIndent()

        val parsed = GeminiResponseParsers.parseTaggedResponse(raw).associate { it.entryKey to it.answer }

        assertEquals("2026", parsed[SongAboutEntry.CANON_CREATION_TIME])
        assertEquals("台北", parsed[SongAboutEntry.CANON_CREATION_LOCATION])
        assertEquals("徐佳莹、葛大为", parsed[SongAboutEntry.CANON_LYRICIST])
        assertEquals("徐佳莹", parsed[SongAboutEntry.CANON_COMPOSER])
        assertNull(parsed[SongAboutEntry.CANON_PRODUCER])
        assertEquals("一首关于留白的歌。", parsed[SongAboutEntry.CANON_REVIEW])
    }

    @Test
    fun should_extractTagContentToEnd_when_closingTagIsTruncated() {
        val raw = "[TITLE]Opening riff[/TITLE]\n[ANSWER]Recorded in one live take"

        val parsed = GeminiResponseParsers.parseAskResponse(raw, fallbackQuestion = "How was it recorded?")

        assertEquals("Opening riff", parsed.title)
        assertEquals("Recorded in one live take", parsed.answer)
    }

    @Test
    fun should_fallbackCleanlyAndStripStrayTags_when_askResponseOmitsTags() {
        val answerOnly = GeminiResponseParsers.parseAskResponse(
            rawText = "[ANSWER]It samples an old jazz record.[/ANSWER]",
            fallbackQuestion = "  What sample is used? ",
        )
        val titleOnly = GeminiResponseParsers.parseAskResponse(
            rawText = "[TITLE]Jazz sample[/TITLE] It samples an old jazz record.",
            fallbackQuestion = "What sample is used?",
        )
        val plain = GeminiResponseParsers.parseAskResponse(
            rawText = "[BOGUS]Plain prose answer.[/BOGUS]",
            fallbackQuestion = "  Fallback question ",
        )

        assertEquals(GeminiService.AskAnswer("What sample is used?", "It samples an old jazz record."), answerOnly)
        assertEquals("Jazz sample", titleOnly.title)
        assertTrue(titleOnly.answer.contains("It samples an old jazz record."))
        assertEquals(GeminiService.AskAnswer("Fallback question", "Plain prose answer."), plain)
    }

    @Test
    fun should_stripQuotesPunctuationAndTags_when_cleaningAskTitle() {
        assertEquals(
            "关于副歌的采样",
            GeminiResponseParsers.cleanAskTitle("[TITLE]“关于副歌的采样？”[/TITLE]\nSecond line", "Fallback"),
        )
        assertEquals(
            "Fallback",
            GeminiResponseParsers.cleanAskTitle("[TITLE]   [/TITLE]", "  Fallback  "),
        )
    }

    @Test
    fun should_ignoreOutOfRangeOrBlankIndices_when_parsingTaggedLineTranslations() {
        val raw = """
            [L0] - (1) First translated line [/L0]
            [L1]   [/L1]
            [L2]2. Second kept line[/L2]
            [L9]Out of bounds[/L9]
        """.trimIndent()

        val parsed = GeminiResponseParsers.parseLineTranslations(raw, lineCount = 3)

        assertEquals(mapOf(0 to "First translated line", 2 to "Second kept line"), parsed)
    }

    @Test
    fun should_stripBracketsAndRejectMatchingOrUnknownNames_when_parsingReleaseNames() {
        val parsed = GeminiResponseParsers.parseReleaseNames(
            rawText = "[TITLE]「夜に駆ける」\nextra line[/TITLE]\n[ARTIST]\"YOASOBI\"[/ARTIST]",
            shownTitle = "Into The Night",
            shownArtist = "YOASOBI",
        )
        val sameCaseInsensitive = GeminiResponseParsers.parseReleaseNames(
            rawText = "[TITLE]hello[/TITLE][ARTIST]adele[/ARTIST]",
            shownTitle = "Hello",
            shownArtist = "Adele",
        )
        val nullMarker = GeminiResponseParsers.parseReleaseNames(
            rawText = "[TITLE]null[/TITLE][ARTIST]Artist[/ARTIST]",
            shownTitle = "Other",
            shownArtist = "Other",
        )

        assertEquals("夜に駆ける" to "YOASOBI", parsed)
        assertNull(sameCaseInsensitive)
        assertNull(nullMarker)
    }

    @Test
    fun should_collapseNewlinesAndRoundTrip_when_parsingMemoryNarration() {
        val parsed = GeminiResponseParsers.parseMemoryNarration(
            "[NARRATION]\"12 plays across autumn,\nthe latest yesterday.\"[/NARRATION]\n" +
                "[QUESTION]Which track brought you back?[/QUESTION]",
        )

        assertEquals(
            GeminiService.MemoryNarrationText(
                narration = "12 plays across autumn, the latest yesterday.",
                question = "Which track brought you back?",
            ),
            parsed,
        )
        assertEquals(parsed, GeminiResponseParsers.parseMemoryNarration(GeminiResponseParsers.encodeMemoryNarration(parsed!!)))
    }
}
