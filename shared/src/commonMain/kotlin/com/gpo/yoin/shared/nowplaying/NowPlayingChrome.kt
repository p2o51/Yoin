package com.gpo.yoin.shared.nowplaying

/*
 * Now Playing's chrome rules from Android's restructure (PR #377 / #382 / #383, owner 2026-11-27), moved
 * unchanged so iOS (Swift, through YoinShared) and HarmonyOS (the Dart port) place the same pieces the same way:
 *
 *  - the rating bar's number shows at rest only where the bar is long enough ([ratingLabelFits]);
 *  - the time labels sit under the wave in one column, beside it in two ([timeLabelsBeside]);
 *  - the Lyrics / About / Note tabs ride the top bar by height alone: only where the resting lyrics fold to
 *    one line ([tabsInTopBar]);
 *  - the lyrics page's bottom row: Sing · Search · Translate · Back to the current line · Select, keys never
 *    under 44, the lowest-priority keys hidden before they would be ([lyricsVisibleKeys], [lyricsKeyFit]);
 *  - a window under 480 tall is the two-column player's dense form at every width ([isDenseTwoColumn],
 *    [resolveDenseTwoColumn]); its top row drops the tabs to a second line only where one line can't hold
 *    them ([denseTopRowOneLine], [denseTopRowLabelWidth]);
 *  - a spine fact longer than the spine wraps to two lines where the band holds two ([spineFit]).
 *
 * Lengths are dp / pt as Float with exactly the arithmetic Compose's Dp does, so Android's Dp wrappers answer
 * bit-identically. Golden vectors: shared/src/commonTest/resources/golden/now-playing-chrome.json.
 */
object NowPlayingChrome {

    // ── rating column ──────────────────────────────────────────────────────────────────────────────────

    /** The rating column's width in every layout (the enlarged phone too, owner 2026-11-27). */
    const val RATING_COLUMN = 56f

    /** A standing bar shorter than this shows its number only while held (8.4 needs ~31 above its fill). */
    const val RATING_LABEL_MIN_VERTICAL = 196f

    /** A lying bar shorter than this shows its number only while held. */
    const val RATING_LABEL_MIN_HORIZONTAL = 120f

    /** Whether a bar [length] long along its fill axis has room for its number at rest. */
    fun ratingLabelFits(length: Float, vertical: Boolean): Boolean =
        length >= if (vertical) RATING_LABEL_MIN_VERTICAL else RATING_LABEL_MIN_HORIZONTAL

    // ── time labels / tabs / two columns ───────────────────────────────────────────────────────────────

    /**
     * Where the time labels sit: beside the wave in a two-column form (Wide, phone landscape, tabletop), under
     * it in every single column (phone, side panel, enlarged phone). No width threshold (the 360 one is gone).
     */
    fun timeLabelsBeside(twoColumns: Boolean): Boolean = twoColumns

    /** Whether the tabs ride the top bar's end: only where the height budget folds the resting lyrics to one line. */
    fun tabsInTopBar(lyricOneLine: Boolean): Boolean = lyricOneLine

    /** A window this short (a phone on its side) is the dense two-column player, whatever its width. */
    const val DENSE_MAX_HEIGHT = 480f

    fun isDenseTwoColumn(windowHeight: Float): Boolean = windowHeight < DENSE_MAX_HEIGHT

    // ── lyrics page bottom row ─────────────────────────────────────────────────────────────────────────

    /** The lyric tools' keys after Sing, in their order on the row (Select at the far right). */
    enum class LyricsKey { Search, Translate, Recenter, Select }

    const val LYRICS_KEY_GAP = 8f
    const val LYRICS_KEY_MIN_GAP = 4f

    /** No lyric key narrows below this (touch targets never give way). */
    const val LYRICS_KEY_MIN_WIDTH = 44f

    /** The open Sing capsule's natural width beside keys [iconSize] tall. */
    fun singCapsuleWidth(iconSize: Float): Float = if (iconSize >= 50f) 124f else 108f

    /**
     * The keys a row [maxWidth] wide shows: all four while each still gets [LYRICS_KEY_MIN_WIDTH] (or the
     * smaller [iconSize]) with the narrowest gaps and the Sing key at its own size; else Back to the current
     * line goes first, then Translate. Search and Select always stay. [maxWidth] may be infinite.
     */
    fun lyricsVisibleKeys(maxWidth: Float, iconSize: Float, singSupported: Boolean): List<LyricsKey> {
        val minKey = dpMin(LYRICS_KEY_MIN_WIDTH, iconSize)
        val all = LyricsKey.entries.toList()
        val dropOrder = listOf(LyricsKey.Recenter, LyricsKey.Translate)
        var shown = all
        for (drop in listOf(null) + dropOrder) {
            if (drop != null) shown = shown - drop
            val gaps = (shown.size - 1) + if (singSupported) 1 else 0
            val needed = minKey * shown.size + LYRICS_KEY_MIN_GAP * gaps + if (singSupported) iconSize else 0f
            if (needed <= maxWidth) return shown
        }
        return shown
    }

    /** How the row spends its width: each key's width, the gap, and the most the open Sing capsule may take. */
    data class LyricsKeyFit(val keyWidth: Float, val gap: Float, val capsuleMax: Float)

    /** The gaps give first (to 4), then the keys (to 44), then the open capsule (never less than a key). */
    fun lyricsKeyFit(
        maxWidth: Float,
        iconSize: Float,
        keyCount: Int,
        singSupported: Boolean,
        singExpanded: Boolean,
    ): LyricsKeyFit {
        val minKey = dpMin(LYRICS_KEY_MIN_WIDTH, iconSize)
        val desiredCapsule = singCapsuleWidth(iconSize)
        val singSlot = when {
            !singSupported -> 0f
            singExpanded -> desiredCapsule
            else -> iconSize
        }
        val gapCount = (keyCount - 1).coerceAtLeast(0) + if (singSupported) 1 else 0
        val natural = iconSize * keyCount + LYRICS_KEY_GAP * gapCount + singSlot
        if (maxWidth >= natural) return LyricsKeyFit(iconSize, LYRICS_KEY_GAP, desiredCapsule)
        val extraNeeded = natural - maxWidth
        val gap = if (gapCount == 0) {
            LYRICS_KEY_GAP
        } else {
            (LYRICS_KEY_GAP - extraNeeded / (gapCount * 2f)).coerceIn(LYRICS_KEY_MIN_GAP, LYRICS_KEY_GAP)
        }
        val roomForKeys = maxWidth - gap * gapCount - singSlot
        val keyWidth = if (keyCount == 0) iconSize else (roomForKeys / keyCount.toFloat()).coerceIn(minKey, iconSize)
        val capsuleMax = (maxWidth - keyWidth * keyCount - gap * gapCount).coerceIn(iconSize, desiredCapsule)
        return LyricsKeyFit(keyWidth, gap, capsuleMax)
    }

    // ── dense two columns (phone landscape) ────────────────────────────────────────────────────────────

    /** The standard rating column (56) and its 12 gap at the cover's right. */
    const val DUAL_PANE_RATING_SIDE = 68f

    /** The least the dense left column takes: its controls' row of keys (a 320 phone's column less insets). */
    const val DENSE_TRANSPORT_MIN = 272f

    /** The dense left column's widest share of the row, and the least the page keeps beside it. */
    const val DENSE_LEFT_MAX_SHARE = 0.46f
    const val DENSE_RIGHT_MIN = 200f

    /** The gap between the dense columns, and the air between the cover and the title row. */
    const val DENSE_COLUMN_GAP = 20f
    const val DENSE_COVER_TO_CONTROLS = 8f

    /** The dense right column's top row: its height, its gaps and the least room the album name takes. */
    const val DENSE_TOP_ROW_HEIGHT = 44f
    const val DENSE_TOP_ROW_GAP = 8f
    const val DENSE_LABEL_MIN_WIDTH = 56f

    /** The dense frame inside the system bars, and the gap between its left column's rows. */
    const val DENSE_FRAME_PADDING = 16f
    const val DENSE_FRAME_VERTICAL = 8f
    const val DENSE_ROW_GAP = 6f

    /** The dense left column's row of keys (48, never under the 44 line). */
    const val DENSE_CONTROL_SIZE = 48f

    /** Focus left this long without a touch folds the dense controls to the progress row and the title. */
    const val FOCUS_IDLE_MS = 4_000L

    data class DenseTwoColumn(
        val leftWidth: Float,
        /** The cover at rest, the rating column at its right. */
        val restCover: Float,
        /** Focus: the rating column has stepped away. */
        val focusCover: Float,
        /** Focus at ease: the row of keys has folded away under the progress row too. */
        val easeCover: Float,
    )

    /**
     * [rowWidth] × [height] is the frame inside the system bars; [controls] the left column's controls
     * (title row + progress row + keys), [controlsAtEase] the same without the keys. The left column is what
     * the cover and its rating column ask for, never less than [DENSE_TRANSPORT_MIN] and, short of that, never
     * more than [DENSE_LEFT_MAX_SHARE] of the row or than leaves the page [DENSE_RIGHT_MIN]. No breakpoint.
     */
    fun resolveDenseTwoColumn(rowWidth: Float, height: Float, controls: Float, controlsAtEase: Float): DenseTwoColumn {
        val coverRoom = (height - DENSE_COVER_TO_CONTROLS - controls).coerceAtLeast(0f)
        val leftCap = dpMax(
            dpMin(rowWidth * DENSE_LEFT_MAX_SHARE, rowWidth - DENSE_COLUMN_GAP - DENSE_RIGHT_MIN),
            DENSE_TRANSPORT_MIN,
        )
        val left = (coverRoom + DUAL_PANE_RATING_SIDE).coerceIn(DENSE_TRANSPORT_MIN, leftCap)
        val rest = dpMin(coverRoom, left - DUAL_PANE_RATING_SIDE).coerceAtLeast(0f)
        val focus = dpMin(coverRoom, left).coerceAtLeast(rest)
        val ease = dpMin((height - DENSE_COVER_TO_CONTROLS - controlsAtEase).coerceAtLeast(0f), left)
            .coerceAtLeast(focus)
        return DenseTwoColumn(leftWidth = left, restCover = rest, focusCover = focus, easeCover = ease)
    }

    /** Whether back + tabs + icons fit one top row [width] wide (else the tabs drop to a second line). */
    fun denseTopRowOneLine(width: Float, back: Float, tabs: Float, icons: Float): Boolean =
        back + DENSE_TOP_ROW_GAP + tabs + DENSE_TOP_ROW_GAP + icons <= width

    /** The room the album name gets on the top row; null where it is under [DENSE_LABEL_MIN_WIDTH] (not shown). */
    fun denseTopRowLabelWidth(width: Float, back: Float, tabs: Float, icons: Float): Float? {
        val label = if (denseTopRowOneLine(width, back, tabs, icons)) {
            width - back - tabs - icons - DENSE_TOP_ROW_GAP * 3
        } else {
            width - back - icons - DENSE_TOP_ROW_GAP * 2
        }
        return if (label >= DENSE_LABEL_MIN_WIDTH) label else null
    }

    // ── spine ──────────────────────────────────────────────────────────────────────────────────────────

    /** How a fact sits on the spine. */
    enum class SpineFit {
        /** One line, whole. */
        OneLine,

        /** Two lines, whole: the label on the first, the value on the second (each fits its line). */
        LabelOverValue,

        /** Two lines, whole: longer than the spine, wrapping where it must. */
        TwoLines,

        /** One line that pans: two lines can't hold it, or the band is too thin for two. */
        Pan,
    }

    /** The air a two-line spine keeps beyond its two lines. */
    const val SPINE_TWO_LINE_AIR = 4f

    /** Whether a spine band [thickness] across holds two lines of [lineHeight] (475 × 751: ~47 holds two). */
    fun spineTwoLineRoom(thickness: Float, lineHeight: Float): Boolean = spineLines(thickness, lineHeight) >= 2

    /**
     * How many lines of [lineHeight] a spine band [thickness] across holds (at least one): a wide band between
     * the cover and the rating column fills with a block of text, never a thin ribbon (layout v4).
     */
    fun spineLines(thickness: Float, lineHeight: Float): Int =
        if (lineHeight <= 0f) 1 else ((thickness - SPINE_TWO_LINE_AIR) / lineHeight).toInt().coerceAtLeast(1)

    /**
     * How a fact [oneLineWidth] wide on one line sits on a spine [usable] long whose band does or doesn't have
     * [twoLineRoom]: whole on one line; else, where the band holds two, the label over the value
     * ([labelOverValueFits]) or wrapped where it must ([twoLinesFit]); else it pans. Static once on two lines.
     */
    fun spineFit(
        oneLineWidth: Float,
        usable: Float,
        twoLineRoom: Boolean,
        twoLinesFit: Boolean,
        labelOverValueFits: Boolean,
    ): SpineFit = when {
        oneLineWidth <= usable -> SpineFit.OneLine
        twoLineRoom && labelOverValueFits -> SpineFit.LabelOverValue
        twoLineRoom && twoLinesFit -> SpineFit.TwoLines
        else -> SpineFit.Pan
    }

    private fun dpMax(a: Float, b: Float): Float = if (a >= b) a else b
    private fun dpMin(a: Float, b: Float): Float = if (a <= b) a else b
}
