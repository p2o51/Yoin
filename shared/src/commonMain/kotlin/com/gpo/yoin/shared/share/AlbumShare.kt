package com.gpo.yoin.shared.share

/*
 * The album share sheet's rules (YOI-94, owner 2026-12-15): the album's About and the listener's album review as
 * share images, from the album page. Which tabs an album has, the tab a sheet opens on, the tones, and how
 * long an About paragraph an image carries. Facade: [YoinShareCards.albumTabs], [YoinShareCards.albumOpenTab],
 * [YoinShareCards.albumTone], [YoinShareCards.albumAboutExcerpt]; golden vectors in share-cards.json
 * ("albumTabs", "albumAboutExcerpt").
 */

/** The album share sheet's tabs, in order: 关于 (the album's About) and 评论 (the listener's review). */
enum class AlbumShareTab {
    About,
    Review,
    ;

    /** About is AI / objective text and opens tertiary; the review is the listener's own and opens primary. */
    val role: ShareRole
        get() = when (this) {
            About -> ShareRole.Ai
            Review -> ShareRole.Own
        }
}

internal object AlbumShareRules {

    fun tabs(aboutParagraph: String?, review: String?, hasScore: Boolean): List<AlbumShareTab> = buildList {
        if (!aboutParagraph.isNullOrBlank()) add(AlbumShareTab.About)
        if (!review.isNullOrBlank() || hasScore) add(AlbumShareTab.Review)
    }

    fun excerpt(text: String, budget: Int): String {
        val paragraphs = text.trim().split('\n').map(String::trim).filter(String::isNotEmpty)
        if (paragraphs.isEmpty()) return ""
        val kept = mutableListOf<String>()
        var used = 0
        for (paragraph in paragraphs) {
            val weight = weight(paragraph)
            if (used + weight <= budget) {
                kept += paragraph
                used += weight
            } else {
                if (kept.isEmpty()) kept += cut(paragraph, budget)
                break
            }
        }
        return kept.joinToString("\n\n")
    }

    /** The paragraph's longest prefix in [budget], ended at a sentence, else at a word with "…". */
    private fun cut(paragraph: String, budget: Int): String {
        var used = 0
        var end = 0
        var anyWide = false
        while (end < paragraph.length) {
            val units = unitsAt(paragraph, end)
            val w = weightAt(paragraph, end)
            if (used + w > budget) break
            if (w == 2) anyWide = true
            used += w
            end += units
        }
        val prefix = paragraph.substring(0, end)
        val sentenceEnd = prefix.indices.lastOrNull { i ->
            val c = prefix[i]
            val next = paragraph.getOrNull(i + 1)
            c in CJK_SENTENCE_ENDS || (c in LATIN_SENTENCE_ENDS && (next == null || next.isWhitespace() || next in CLOSERS))
        }
        if (sentenceEnd != null && weight(prefix.substring(0, sentenceEnd + 1)) * 5 >= budget * 2) {
            var stop = sentenceEnd + 1
            while (stop < paragraph.length && paragraph[stop] in CLOSERS) stop++
            return paragraph.substring(0, stop)
        }
        val space = prefix.lastIndexOf(' ')
        val wordEnd = if (!anyWide && space > prefix.length / 2) space else prefix.length
        return prefix.substring(0, wordEnd).trimEnd(*TRAILING) + ELLIPSIS
    }

    fun weight(text: String): Int {
        var total = 0
        var i = 0
        while (i < text.length) {
            total += weightAt(text, i)
            i += unitsAt(text, i)
        }
        return total
    }

    /** A wide character (CJK letters, CJK and fullwidth punctuation) counts 2, the rest 1. */
    private fun weightAt(text: String, index: Int): Int {
        val cp = codePointAt(text, index)
        val wide = ShareScripts.isCjkLetter(cp) || cp in 0x3000..0x303F || cp in 0xFF00..0xFFEF
        return if (wide) 2 else 1
    }

    private fun unitsAt(text: String, index: Int): Int = if (codePointAt(text, index) > 0xFFFF) 2 else 1

    private fun codePointAt(text: String, index: Int): Int {
        val high = text[index]
        if (high.isHighSurrogate() && index + 1 < text.length) {
            val low = text[index + 1]
            if (low.isLowSurrogate()) return ((high.code - 0xD800) shl 10) + (low.code - 0xDC00) + 0x10000
        }
        return high.code
    }

    private const val CJK_SENTENCE_ENDS = "。！？…"
    private const val LATIN_SENTENCE_ENDS = ".!?"
    private const val CLOSERS = "”’\"'）)」』"
    private val TRAILING = charArrayOf(',', '，', '、', ';', '；', ':', '：', ' ')
    private const val ELLIPSIS = "…"
}
