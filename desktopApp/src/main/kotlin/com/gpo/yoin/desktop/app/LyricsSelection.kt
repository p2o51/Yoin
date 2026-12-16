package com.gpo.yoin.desktop.app

import com.gpo.yoin.shared.data.model.LyricLine
import com.gpo.yoin.shared.share.YoinShareCards

/*
 * Picking lyric lines (Android `LyricsSelection.kt`, the rules unchanged; the desktop adds ranges for shift-click and a
 * drag across lines): at most [MAX_SELECTED_LYRIC_LINES], copied as text with the song's credit, or made into a card.
 */

/** Most lines one pick holds (Android `MaxSelectedLyricLines`, spotoolfy's poster cap): past it a card stops reading as a quote. */
const val MAX_SELECTED_LYRIC_LINES = 15

/** One step of a pick: the lines now picked, and whether the cap refused part of the step. */
data class LyricPickStep(val selected: Set<Int>, val hitLimit: Boolean = false)

/** A click on line [line] in select mode (Android `nextLyricSelection`): a picked line lets go, another joins unless the pick is full. */
fun toggleLyricLine(current: Set<Int>, line: Int, max: Int = MAX_SELECTED_LYRIC_LINES): LyricPickStep = when {
    line in current -> LyricPickStep(current - line)
    current.size >= max -> LyricPickStep(current, hitLimit = true)
    else -> LyricPickStep(current + line)
}

/**
 * Shift-click or a drag: [base] plus every line from [anchor] to [to] (either way), added from the anchor outwards until
 * the pick holds [max] lines.
 */
fun lyricRange(anchor: Int, to: Int, base: Set<Int> = emptySet(), max: Int = MAX_SELECTED_LYRIC_LINES): LyricPickStep {
    val out = LinkedHashSet(base)
    val step = if (to >= anchor) 1 else -1
    var i = anchor
    while (true) {
        if (i !in out) {
            if (out.size >= max) return LyricPickStep(out, hitLimit = true)
            out += i
        }
        if (i == to) break
        i += step
    }
    return LyricPickStep(out)
}

/** The picked lines' indices in lyric order; indices past [lineCount] (the lyrics were replaced) drop out. */
fun pickedInOrder(selected: Set<Int>, lineCount: Int): List<Int> = selected.filter { it in 0 until lineCount }.sorted()

/**
 * The clipboard text of a pick (Android `lyricsClipboardText`): one line each, its [translations] line under it while
 * they show, a blank line where the pick skips part of the song, then a blank line and "— Title", the artist on the next
 * line (no credit without a title).
 */
fun lyricsClipboardText(
    lines: List<LyricLine>,
    selected: Set<Int>,
    translations: Map<Int, String> = emptyMap(),
    includeTranslation: Boolean = false,
    title: String? = null,
    artist: String? = null,
): String {
    val picked = pickedInOrder(selected, lines.size)
    val starts = YoinShareCards.passageStarts(picked, lines.size).toSet()
    val body = picked.withIndex().joinToString("\n") { (pos, i) ->
        val t = translations[i]?.takeIf { includeTranslation && it.isNotBlank() }
        val text = if (t == null) lines[i].text else "${lines[i].text}\n$t"
        if (pos in starts) "\n$text" else text
    }
    val credit = lyricsCredit(title, artist) ?: return body
    return "$body\n\n— $credit"
}

/** The title, then the artist on its own line (or the title alone); null without a title (Android `lyricsCredit`). */
fun lyricsCredit(title: String?, artist: String?): String? {
    val t = title?.trim().orEmpty()
    if (t.isEmpty()) return null
    val by = artist?.trim().orEmpty()
    return if (by.isEmpty()) t else "$t\n$by"
}

/** The lyrics as Edit lyrics opens them (Android `toEditableLyricsText`): `[mm:ss.xx]` before each line of synced lyrics. */
fun editableLyricsText(lines: List<LyricLine>, synced: Boolean): String =
    lines.joinToString("\n") { line -> if (synced) lrcTimestamp(line.timeMs) + line.text else line.text }

private fun lrcTimestamp(ms: Long): String {
    val t = ms.coerceAtLeast(0L)
    val s = t / 1_000L
    return "[%02d:%02d.%02d]".format(s / 60L, s % 60L, (t % 1_000L) / 10L)
}
