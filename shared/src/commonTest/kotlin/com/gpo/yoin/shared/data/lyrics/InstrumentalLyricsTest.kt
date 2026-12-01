package com.gpo.yoin.shared.data.lyrics

import com.gpo.yoin.shared.data.model.LyricCredit
import com.gpo.yoin.shared.data.model.LyricCreditRole
import com.gpo.yoin.shared.data.model.LyricLine
import com.gpo.yoin.shared.data.model.Lyrics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The instrumental placeholder (owner 2026-12-01): every golden case gets its stated answer on every target, and
 * the parser hands a placeholder back with no lines (the no-lyrics state) while real lyrics keep theirs.
 */
class InstrumentalLyricsTest {

    @Test
    fun should_answerEveryGoldenCase_when_askedWhetherTheLinesAreAPlaceholder() {
        val wrong = InstrumentalLyricsGolden.cases.filter { case ->
            InstrumentalLyrics.isPlaceholder(case.lines) != case.placeholder
        }
        assertEquals(emptyList(), wrong.map { it.name })
    }

    @Test
    fun should_answerEveryGoldenPhrase_when_askedWhetherALineIsAPlaceholderPhrase() {
        val wrong = InstrumentalLyricsGolden.phrases.filter { phrase ->
            InstrumentalLyrics.isPlaceholderPhrase(phrase.line) != phrase.phrase
        }
        assertEquals(emptyList(), wrong.map { it.line })
    }

    @Test
    fun should_leaveTheGoldenLines_when_eachLrcIsParsed() {
        InstrumentalLyricsGolden.lrcs.forEach { lrc ->
            assertEquals(lrc.lines, LrcParser.parse(lrc.lrc).lines.map { it.text }, lrc.name)
        }
    }

    @Test
    fun should_keepTheComposerForAbout_when_neteaseSendsThePlaceholder() {
        val lyrics = LrcParser.parse("[00:00.000] 作曲 : Ludovico Einaudi\n[99:00.00]纯音乐，请欣赏\n")

        assertTrue(lyrics.lines.isEmpty())
        assertEquals(
            listOf(LyricCredit("作曲", "Ludovico Einaudi", LyricCreditRole.Composer)),
            lyrics.credits?.roles,
        )
    }

    @Test
    fun should_dropThePlaceholder_when_aSubsonicServerSendsIt() {
        val lyrics = LyricCreditsExtractor.extract(
            Lyrics(synced = false, lines = listOf(LyricLine(0L, "Instrumental"))),
        )

        assertTrue(lyrics.lines.isEmpty())
        assertEquals(null, lyrics.credits)
    }

    @Test
    fun should_leaveLyricsUntouched_when_theyAreRealLyricsWithoutCredits() {
        val raw = "[00:10.00]Hello, it's me\n[00:14.00](Instrumental)\n[00:18.00]I was wondering"
        assertEquals(
            listOf("Hello, it's me", "(Instrumental)", "I was wondering"),
            LrcParser.parse(raw).lines.map { it.text },
        )
    }
}
