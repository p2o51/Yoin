package com.gpo.yoin.data.lyrics

import com.gpo.yoin.data.model.LyricCredit
import com.gpo.yoin.data.model.LyricCreditRole
import com.gpo.yoin.data.model.LyricCredits
import com.gpo.yoin.data.model.Lyrics
import com.gpo.yoin.shared.data.lyrics.InstrumentalLyrics
import com.gpo.yoin.shared.data.model.LyricCreditRole as SharedRole
import com.gpo.yoin.shared.data.model.LyricCredits as SharedCredits
import com.gpo.yoin.shared.data.lyrics.LyricCreditsExtractor as SharedExtractor

/**
 * Takes the production credits out of a song's lyrics (owner 2026-11-05: they
 * read badly in the lyrics view and belong in About).
 *
 * The rule lives in :shared ([SharedExtractor], also iOS's; HarmonyOS replays
 * its corpus): each line is weighed by its shape, the parts of its label
 * ("合成器/吉他/音乐编程Synth &Electric Guitars &All Programming by" is six
 * role parts), its names, its place at the head or tail of the lyrics and, for
 * synced lyrics, its time. This adapts it to the app's [Lyrics].
 *
 * - Synced lyrics lose the credit lines; their start times go to the rule.
 * - Unsynced lyrics lose the credit text lines, blank lines kept as they were.
 * - Lyrics that are only a no-lyrics placeholder (「纯音乐，请欣赏」, "Instrumental",
 *   nothing but credits; :shared [InstrumentalLyrics], owner 2026-12-01) lose
 *   every line: the song shows its no-lyrics state. Their credits still go to About.
 *
 * Parsing calls this, and the cache keeps the raw text, so a rule change
 * applies to cached songs too.
 */
object LyricCreditsExtractor {

    /** [lyrics] without its credit lines, carrying them in [Lyrics.credits]. */
    fun extract(lyrics: Lyrics): Lyrics = withoutPlaceholder(lyrics) ?: when (lyrics) {
        is Lyrics.Synced -> {
            val found = SharedExtractor.scan(lyrics.lines.map { it.text }, lyrics.lines.map { it.startMs })
            if (found == null) {
                lyrics
            } else {
                lyrics.copy(
                    lines = lyrics.lines.filterIndexed { index, _ -> index !in found.removed },
                    credits = found.credits?.toApp(),
                )
            }
        }
        is Lyrics.Unsynced -> {
            val all = lyrics.text.lines()
            val textIndices = all.indices.filter { all[it].isNotBlank() }
            val found = SharedExtractor.scan(textIndices.map { all[it].trim() })
            if (found == null) {
                lyrics
            } else {
                val removed = found.removed.map { textIndices[it] }.toSet()
                lyrics.copy(
                    text = all.filterIndexed { index, _ -> index !in removed }.joinToString("\n").trim(),
                    credits = found.credits?.toApp(),
                )
            }
        }
    }

    /** No lines when [lyrics] are only a no-lyrics placeholder ([InstrumentalLyrics]); null otherwise. */
    private fun withoutPlaceholder(lyrics: Lyrics): Lyrics? {
        val texts = when (lyrics) {
            is Lyrics.Synced -> lyrics.lines.map { it.text }
            is Lyrics.Unsynced -> lyrics.text.lines()
        }.map(String::trim).filter(String::isNotEmpty)
        if (!InstrumentalLyrics.isPlaceholder(texts)) return null
        val credits = SharedExtractor.scan(texts, minLinesLeft = 0)?.credits?.toApp()
        return when (lyrics) {
            is Lyrics.Synced -> lyrics.copy(lines = emptyList(), credits = credits)
            is Lyrics.Unsynced -> lyrics.copy(text = "", credits = credits)
        }
    }

    private fun SharedCredits.toApp(): LyricCredits = LyricCredits(
        roles = roles.map { LyricCredit(it.role, it.names, it.headline?.toApp()) },
        notices = notices,
    )

    private fun SharedRole.toApp(): LyricCreditRole = when (this) {
        SharedRole.Lyricist -> LyricCreditRole.Lyricist
        SharedRole.Composer -> LyricCreditRole.Composer
        SharedRole.Arranger -> LyricCreditRole.Arranger
        SharedRole.Producer -> LyricCreditRole.Producer
    }
}
