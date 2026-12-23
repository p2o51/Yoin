package com.gpo.yoin.ui.nowplaying

import com.gpo.yoin.shared.nowplaying.NowPlayingChrome
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.gpo.yoin.shared.tokens.YoinTokens

/*
 * Now Playing's height budget (adaptive-principles §6): every fixed-height
 * Now Playing body resolves its slots HERE, from measured content minimums
 * plus compressible gaps — never from hand-summed reserves in the layout.
 *
 * One ladder for every family; recovery runs it backwards:
 *  0. the elastic remainder (lyric window above its minimum, centring weights)
 *  1. LOWER gaps (the air under the cover: transport / title / pills)
 *  2. UPPER gaps (top bar, cover gap, tab air, the one-line row's air)
 *  3. compact forms (the column's hero → one row; DualPane title 2 → 1 line)
 *  4. the lyric frame steps down (list → one tappable line)
 *  5. the cover shrinks from its cap to its floor
 *  6. the identity folds into the top bar (DualPane)
 * Never yields: the two transport rows, the three pills, one title line, the
 * lyric entry, 48dp touch targets.
 *
 * Tapping the cover is FOCUS (the shared Immersive stage): the top bar, the
 * rating, the tabs and the pills give way; the title stays as it rests and
 * the lyrics keep three clean lines, or two where three would cost the
 * cover its equal margins, printed larger and with the current line pinned
 * to the top (owner 2026-11-04). On the enlarged column the equal margin
 * only sizes the cover; the gap over it and the one under the title are
 * evened out, so the stage never hangs low (owner 2026-11-14). A short window (one resting lyric line)
 * keeps its resting order and sizes: the cover keeps its size, centred, the
 * transport folds to one row and the freed height opens the lyrics, which
 * line up with the cover and run on in dots under the transport (owner
 * 2026-11-05). Focus is always offered, and its cover is never smaller than
 * the resting one (layout v4); a song with no lyrics focuses on a big centred
 * cover over the controls and the title.
 *
 * Pure Dp math, JVM-tested (NowPlayingBudgetTest).
 */

/** A gap with a resting [nominal] and the [min] it compresses to. */
@Immutable
data class NpGap(val nominal: Dp, val min: Dp) {
    val slack: Dp get() = (nominal - min).coerceAtLeast(0.dp)

    /** 0 = nominal, 1 = fully compressed. */
    fun at(squeeze: Float): Dp = lerp(nominal, min, squeeze.coerceIn(0f, 1f))
}

/**
 * The lyric window's own geometry (LyricsDisplay): the active line sits at
 * [LyricsAnchorFraction] of the viewport, below a [LyricsListPadding] inset,
 * and the bottom [LyricsFadeBottom] dissolves. "N clean lines" = the active
 * line plus N − 1 following lines, none of them inside the bottom fade.
 */
@Immutable
data class LyricWindowMetrics(
    val activeLine: Dp,
    val inactiveLine: Dp,
    /** Where the active line sits; focus pins it to the top ([FocusLyricsAnchorFraction]). */
    val anchorFraction: Float = LyricsAnchorFraction,
    /** Whole lines kept above the active one (focus: [FocusLinesAbove]). */
    val linesAbove: Int = 0,
) {
    fun cleanLines(n: Int): Dp {
        val following = (n - 1).coerceAtLeast(0) + linesAbove
        val lines = activeLine + (inactiveLine + LyricsListLineGap) * following
        return (LyricsListPadding + lines + LyricsFadeBottom) / (1f - anchorFraction)
    }
}

/** What the lyric slot shows. */
enum class LyricFrame {
    /** The scrolling lyric window. */
    List,

    /** 16:9 rest: one tappable current line; the tabs fold away. */
    OneLine,

    /** Focus: the current line under the grown cover (never dropped). */
    Preview,
}

/** Content minimums of the single column, measured at the current font scale. */
@Immutable
data class StageColumnMetrics(
    /** Text-tab row text height (labelLarge line). */
    val tabText: Dp,
    /** The two transport rows (+ the time-label row when it drops below the wave). */
    val transport: Dp,
    /** Artist + 2 + title lines. */
    val hero: Dp,
    /** Title and artist on one row: the title's line. */
    val heroOneLine: Dp,
    /** The pill row (44, 48 with the Cast button). */
    val pills: Dp,
    /** The one-line lyric's text box (bold bodyLarge line + its 4dp pads). */
    val oneLineContent: Dp,
    val lyric: LyricWindowMetrics,
    /**
     * Short windows' focus transport: PREVIOUS up in the play row, the
     * progress bar on its own row. Null = the window keeps both rows.
     */
    val compactTransport: Dp? = null,
    /**
     * The stacked hero's height by its line heights: what one row or two is decided by. A larger system type sets
     * the two rows a little taller ([hero]); that much the lyrics give, not the title its row.
     */
    val heroForm: Dp = hero,
)

/** Resting / focus geometry of the single column. Every slot is exact: they sum to the height. */
@Immutable
data class StageColumnPose(
    val topBar: Dp,
    val cover: Dp,
    val coverGap: Dp,
    val tabs: Dp,
    val tabGap: Dp,
    val lyricSlot: Dp,
    val lyricFrame: LyricFrame,
    val controls: Dp,
    val hero: Dp,
    val accessory: Dp,
    /** Lower / upper gap compression of this pose, 0..1 (QA + tests). */
    val lower: Float,
    val upper: Float,
) {
    val total: Dp get() = topBar + cover + coverGap + tabs + tabGap + lyricSlot + controls + hero + accessory
}

@Immutable
data class StageColumnBudget(
    /** The column's width (the enlarged stage narrows with a height-bound cover). */
    val stageWidth: Dp,
    val rest: StageColumnPose,
    /** Null when the cover can't grow enough to be worth a tap (it is a plain image). */
    val focus: StageColumnPose?,
    /** Title and artist share one row (short windows); fixed for rest and focus alike. */
    val heroOneLine: Boolean = false,
    /** Focus narrows the column to the cover (+ its 24dp insets), centred in the window. */
    val focusStageWidth: Dp = stageWidth,
    /**
     * Short-window focus (Fold outer, 16:9): the transport folds to one row
     * (PREVIOUS up, the progress bar on its own row) and, with the title,
     * keeps the full width; only the lyrics narrow to the centred cover.
     */
    val compactFocus: Boolean = false,
    /** [compactFocus]: each side's extra inset that lines the lyrics up with the cover. */
    val focusLyricInset: Dp = 0.dp,
) {
    val focusOffered: Boolean get() = focus != null
}

/**
 * The single column: Phone, Panel and (with [enlarged]) the enlarged phone.
 * [width] / [height] are the content box (system bars already removed).
 * [previous] keeps the lyric frame from flapping at the gate. Without
 * [lyrics] (none, or an instrumental) focus is the cover alone over the
 * controls and the title.
 */
fun resolveStageColumnBudget(
    width: Dp,
    height: Dp,
    metrics: StageColumnMetrics,
    enlarged: NowPlayingEnlargedSpec? = null,
    previous: LyricFrame? = null,
    lyrics: Boolean = true,
): StageColumnBudget {
    val ratingColumn = enlarged?.ratingColumn ?: PhoneRatingColumn
    val stageMaxWidth = enlarged?.let { minOf(width, it.columnWidth + ColumnPadding * 2) } ?: width
    val coverCap = if (enlarged == null) {
        (width - ColumnPadding * 2 - RatingGap - ratingColumn).coerceIn(0.dp, PhoneCoverMax)
    } else {
        (stageMaxWidth - ColumnPadding * 2 - RatingGap - ratingColumn).coerceAtLeast(0.dp)
    }
    // Slots: nominal = the designed value (or content + min air when the
    // font is larger), min = content + min air.
    val topBar = NpGap(TopBarNominal, TopBarMin)
    val coverGap = NpGap(CoverGapNominal, CoverGapMin)
    // Every column's resting row holds the text tabs alone (the lyric keys live at the expanded
    // page's foot since 2026-11-27), so the enlarged column keeps the same text-tab height too.
    val tabs = NpGap(maxOf(TabRowNominal, metrics.tabText + TabRowAir), metrics.tabText)
    val tabGap = NpGap(TabGapNominal, TabGapNominal)
    val controlsDesigned = ControlsSlotNominal + ((enlarged?.controlSize ?: 56.dp) - 56.dp) * 2
    val controls = slot(controlsDesigned, metrics.transport, ControlsAirMin)
    // The identity block: artist over title, or — when the window is short
    // (the 16:9 gate, or two lyric lines are only a hero away) — title and
    // artist on ONE row.
    val heroStacked = slot(HeroSlotNominal, metrics.hero, HeroAirMin)
    val heroOneLine = NpGap(metrics.heroOneLine + HeroOneLineAir, metrics.heroOneLine + HeroAirMin)
    val accessory = slot(AccessorySlotNominal, metrics.pills, AccessoryAirMin)
    val oneLine = NpGap(
        maxOf(OneLineRowNominal, metrics.oneLineContent + OneLineAirMin * 3),
        metrics.oneLineContent + OneLineAirMin,
    )

    val upperList = listOf(topBar, coverGap, tabs, tabGap)
    val upperOneLine = listOf(topBar, coverGap, oneLine)
    fun lowerGaps(hero: NpGap) = listOf(controls, hero, accessory)

    val listMin = metrics.lyric.cleanLines(if (enlarged != null) EnlargedCleanLines else PhoneCleanLines)

    fun pose(
        frame: LyricFrame,
        cover: Dp,
        hero: NpGap,
        squeeze: Squeeze,
    ): StageColumnPose {
        val oneLineFrame = frame == LyricFrame.OneLine
        val top = topBar.at(squeeze.upper)
        val cg = coverGap.at(squeeze.upper)
        val tb = if (oneLineFrame) 0.dp else tabs.at(squeeze.upper)
        val tg = if (oneLineFrame) 0.dp else tabGap.at(squeeze.upper)
        val ctl = controls.at(squeeze.lower)
        val hr = hero.at(squeeze.lower)
        val acc = accessory.at(squeeze.lower)
        val lyric = (height - top - cover - cg - tb - tg - ctl - hr - acc).coerceAtLeast(0.dp)
        return StageColumnPose(
            topBar = top, cover = cover, coverGap = cg, tabs = tb, tabGap = tg,
            lyricSlot = lyric, lyricFrame = frame,
            controls = ctl, hero = hr, accessory = acc,
            lower = squeeze.lower, upper = squeeze.upper,
        )
    }

    fun nominalSum(gaps: List<NpGap>) = gaps.fold(0.dp) { acc, g -> acc + g.nominal }

    // ── Rest ────────────────────────────────────────────────────────────
    val hysteresis = if (previous == LyricFrame.OneLine) LyricFrameHysteresis else 0.dp

    // The list keeps the full cover by spending every gap first ("间距永远先于
    // 内容换形"), then the stacked hero folds to one row, and only then the
    // lyrics fold to one line. The enlarged phone instead lets its cover go
    // down to the comfort size before the lyric window steps down
    // (lyrics-first, §6).
    val listCoverFloor = if (enlarged != null) minOf(coverCap, EnlargedCoverComfort) else coverCap
    fun listFits(hero: NpGap): Boolean = squeezeGaps(
        (nominalSum(lowerGaps(hero)) + nominalSum(upperList) + listMin + listCoverFloor + hysteresis - height)
            .coerceAtLeast(0.dp),
        lowerGaps(hero),
        upperList,
    ).unmet <= 0.dp
    val stackedFits = listFits(slot(HeroSlotNominal, metrics.heroForm, HeroAirMin))
    val heroCompact: Boolean
    val rest = when {
        stackedFits || listFits(heroOneLine) -> {
            heroCompact = !stackedFits
            val hero = if (heroCompact) heroOneLine else heroStacked
            val listFixed = nominalSum(lowerGaps(hero)) + nominalSum(upperList)
            val cover = if (enlarged != null) {
                // Spend gaps to keep the cover at its cap, but no further than needed.
                val atCap = squeezeGaps(
                    (listFixed + listMin + coverCap - height).coerceAtLeast(0.dp),
                    lowerGaps(hero),
                    upperList,
                )
                if (atCap.unmet <= 0.dp) coverCap else (coverCap - atCap.unmet).coerceAtLeast(listCoverFloor)
            } else {
                coverCap
            }
            val squeeze = squeezeGaps(
                (listFixed + listMin + cover - height).coerceAtLeast(0.dp),
                lowerGaps(hero),
                upperList,
            )
            pose(LyricFrame.List, cover, hero, squeeze)
        }
        else -> {
            // 16:9: one tappable lyric line and a one-row hero; the cover
            // takes what the full ladder leaves.
            heroCompact = true
            val lower = lowerGaps(heroOneLine)
            val oneLineFixed = nominalSum(lower) + nominalSum(upperOneLine)
            val minFixed = oneLineFixed - slackOf(lower) - slackOf(upperOneLine)
            val cover = (height - minFixed).coerceAtMost(coverCap).let { if (it < CoverFloor) 0.dp else it }
            val squeeze = squeezeGaps((oneLineFixed + cover - height).coerceAtLeast(0.dp), lower, upperOneLine)
            pose(LyricFrame.OneLine, cover, heroOneLine, squeeze)
        }
    }
    val hero = if (heroCompact) heroOneLine else heroStacked
    val stageWidth = if (enlarged != null) {
        minOf(stageMaxWidth, rest.cover + RatingGap + ratingColumn + ColumnPadding * 2)
    } else {
        width
    }

    // ── Focus ───────────────────────────────────────────────────────────
    // Clean focus (owner 2026-11-03): the top bar, rating, tabs and the three
    // pills retreat; the title and the two transport rows stay as they rest.
    // Owner 2026-11-04: the lyrics always keep [FocusCleanLines] clean lines
    // (「没必要那么大封面，歌词保证有三行」), and the cover sits with the SAME
    // margin on its left, top (from the safe area) and right; the column
    // narrows to the cover, so the lyrics, title and transport line up with
    // its left and right edges.
    val focusCoverCap = minOf(
        stageMaxWidth - ColumnPadding * 2,
        if (enlarged == null) PhoneFocusCoverMax else stageMaxWidth,
        rest.cover * CoverFocusMaxScale,
    )
    val focusBottom = NpGap(FocusBottomNominal, FocusBottomMin)
    // The single column's time labels sit under the wave at rest and in
    // focus alike (owner 2026-11-27), already in [StageColumnMetrics.transport].
    fun solveFocus(hero: NpGap): StageColumnPose? {
        val focusLower = listOf(controls, hero, focusBottom)
        val focusUpper = listOf(coverGap)
        val focusNominal = nominalSum(focusLower) + nominalSum(focusUpper)
        val focusFixedMin = focusNominal - slackOf(focusLower) - slackOf(focusUpper)
        // Focus prints the lyrics a size up ([FocusLyricScale]), so the current
        // line sits in proportion with the title and the transport, and pins the
        // current line to the top of the window: no half-cut line peeks out
        // under the cover, the lines shown are the current one and what follows.
        val focusLyric = LyricWindowMetrics(
            activeLine = metrics.lyric.activeLine * FocusLyricScale,
            inactiveLine = metrics.lyric.inactiveLine * FocusLyricScale,
            anchorFraction = FocusLyricsAnchorFraction,
            linesAbove = FocusLinesAbove,
        )
        fun focusMargin(cover: Dp): Dp = (width - cover) / 2f

        fun focusPose(cover: Dp, listMin: Dp): StageColumnPose {
            val top = minOf(focusMargin(cover), height - cover - focusFixedMin - listMin)
                .coerceAtLeast(FocusTopMin)
            val squeeze = squeezeGaps(
                (top + cover + focusNominal + listMin - height).coerceAtLeast(0.dp),
                focusLower,
                focusUpper,
            )
            val cg = coverGap.at(squeeze.upper)
            val ctl = controls.at(squeeze.lower)
            val hr = hero.at(squeeze.lower)
            val bottom = focusBottom.at(squeeze.lower)
            val lyric = (height - top - cover - cg - ctl - hr - bottom).coerceAtLeast(0.dp)
            // Owner 2026-11-14 (「平板上…有点太靠下了」;「等边留白规则…很多情况下都没有
            // 办法实现」): on the enlarged column (tablets, the Fold's inner screen)
            // the equal side/top margin still picks the cover's size, but the stage
            // no longer hangs from it: the gap over the cover and the one under the
            // title are evened out, so the cover and the lyrics keep their sizes and
            // the whole stage moves up. Phones keep the equal margins, which fit there.
            val lift = if (enlarged != null) ((top - bottom) / 2f).coerceAtLeast(0.dp) else 0.dp
            return StageColumnPose(
                topBar = top - lift, cover = cover, coverGap = cg, tabs = 0.dp, tabGap = 0.dp,
                lyricSlot = lyric, lyricFrame = LyricFrame.List,
                controls = ctl, hero = hr, accessory = bottom + lift,
                lower = squeeze.lower, upper = squeeze.upper,
            )
        }

        // Owner 2026-11-04: equal margins first; three lyric lines where they
        // fit, else two (「位置不够就显示两行」). The column narrows to the cover, so
        // the cover keeps the transport's narrowest designed width, and never
        // goes under its resting size (layout v4). Where even two lines can't
        // keep equal margins at that floor, the side margins hold and the top
        // margin gives way, down to what still fits two lines.
        val equalFloor = maxOf(rest.cover, FocusMinColumn)
        fun equalCover(lines: Int): Dp =
            minOf(focusCoverCap, (height - focusFixedMin - focusLyric.cleanLines(lines)) * 2f - width)
                .coerceAtLeast(0.dp)
        val freeMin = focusLyric.cleanLines(FocusMinCleanLines)
        val freeCover = minOf(focusCoverCap, (height - focusFixedMin - freeMin - FocusTopMin).coerceAtLeast(0.dp))
        return when {
            rest.cover <= 0.dp -> null
            equalCover(FocusCleanLines) >= equalFloor ->
                focusPose(equalCover(FocusCleanLines), focusLyric.cleanLines(FocusCleanLines))
            equalCover(FocusMinCleanLines) >= equalFloor ->
                focusPose(equalCover(FocusMinCleanLines), freeMin)
            else -> focusPose(minOf(equalFloor, freeCover).coerceAtLeast(rest.cover), freeMin)
        }
    }
    // Short windows (the resting lyrics fold to one line: Fold 8 outer,
    // 16:9). Owner 2026-11-05 (prototype 方案 2 + 居中, then v3): focus keeps
    // the resting order — the cover keeps its size and moves up into the top
    // bar's room, centred; the transport folds to one row (PREVIOUS up, the
    // progress bar on its own row) and, with the title, keeps the full width;
    // everything freed goes to the lyrics, which line up with the cover's
    // left and right edges (「歌词本身是要和封面左右对齐的」). The dotted
    // lines run on 2–3 lines under the transport and fade, so the solid
    // buttons float on them and needn't line up with the cover.
    fun shortWindowFocus(lines: Int, hero: NpGap, force: Boolean = false): StageColumnPose? {
        val shortControls = metrics.compactTransport?.let { NpGap(it, it) } ?: controls
        val lower = listOf(shortControls, hero, focusBottom)
        val upper = listOf(coverGap)
        val nominal = nominalSum(lower) + nominalSum(upper)
        val listMin = LyricWindowMetrics(
            activeLine = metrics.lyric.activeLine * FocusLyricScale,
            inactiveLine = metrics.lyric.inactiveLine * FocusLyricScale,
            anchorFraction = FocusLyricsAnchorFraction,
            linesAbove = FocusLinesAbove,
        ).cleanLines(lines)
        val squeeze = squeezeGaps(
            (FocusTopShort + rest.cover + nominal + listMin - height).coerceAtLeast(0.dp),
            lower,
            upper,
        )
        // The cover keeps its size (layout v4): where even the squeezed gaps
        // can't hold these lines, fewer lines are tried, and the last resort
        // ([force]) keeps whatever is left.
        val cover = rest.cover
        val cg = coverGap.at(squeeze.upper)
        val ctl = shortControls.at(squeeze.lower)
        val hr = hero.at(squeeze.lower)
        val bottom = focusBottom.at(squeeze.lower)
        val lyric = (height - FocusTopShort - cover - cg - ctl - hr - bottom).coerceAtLeast(0.dp)
        if (!force && lyric < listMin - 0.5.dp) return null
        return StageColumnPose(
            topBar = FocusTopShort, cover = cover, coverGap = cg, tabs = 0.dp, tabGap = 0.dp,
            lyricSlot = lyric, lyricFrame = LyricFrame.List,
            controls = ctl, hero = hr, accessory = bottom,
            lower = squeeze.lower, upper = squeeze.upper,
        )
    }
    val shortWindow = rest.lyricFrame == LyricFrame.OneLine && rest.cover > 0.dp
    // Two lyric lines; on the shortest windows (a 16:9 phone with tall bars)
    // the current line alone, the next fading in under it.
    fun focusWith(hero: NpGap): StageColumnPose? = if (shortWindow) {
        shortWindowFocus(FocusMinCleanLines, hero)
            ?: shortWindowFocus(1, hero)
            ?: shortWindowFocus(1, hero, force = true)
    } else {
        solveFocus(hero)
    }
    // No lyrics (layout v4): the cover as big as the column and the height
    // allow, never under its resting size, the stage centred top to bottom;
    // the controls and the title stay as they rest.
    fun noLyricsFocus(): StageColumnPose? {
        if (rest.cover <= 0.dp) return null
        val lower = listOf(controls, hero, focusBottom)
        val nominal = nominalSum(lower) + coverGap.nominal
        val widthCap = stageMaxWidth - ColumnPadding * 2
        val cap = if (enlarged == null) minOf(widthCap, PhoneFocusCoverMax) else widthCap
        val cover = minOf(cap, height - nominal - FocusTopMin * 2).coerceAtLeast(rest.cover)
        val squeeze = squeezeGaps((cover + nominal + FocusTopMin * 2 - height).coerceAtLeast(0.dp), lower, listOf(coverGap))
        val cg = coverGap.at(squeeze.upper)
        val ctl = controls.at(squeeze.lower)
        val hr = hero.at(squeeze.lower)
        val bottom = focusBottom.at(squeeze.lower)
        val air = ((height - cover - cg - ctl - hr - bottom) / 2f).coerceAtLeast(0.dp)
        return StageColumnPose(
            topBar = air, cover = cover, coverGap = cg, tabs = 0.dp, tabGap = 0.dp,
            lyricSlot = 0.dp, lyricFrame = LyricFrame.Preview,
            controls = ctl, hero = hr, accessory = height - air - cover - cg - ctl - hr,
            lower = squeeze.lower, upper = squeeze.upper,
        )
    }
    val focus = if (lyrics) focusWith(hero) else noLyricsFocus()
    val compactFocus = lyrics && shortWindow && focus != null
    return StageColumnBudget(
        stageWidth = stageWidth,
        rest = rest,
        focus = focus,
        heroOneLine = heroCompact,
        // Elsewhere the cover's own width: the transport fits itself to it
        // (PlaybackControls steps down to 48dp below the designed width).
        focusStageWidth = when {
            focus == null || compactFocus -> stageWidth
            else -> focus.cover + ColumnPadding * 2
        },
        compactFocus = compactFocus,
        focusLyricInset = if (compactFocus) {
            ((stageWidth - ColumnPadding * 2 - focus!!.cover) / 2f).coerceAtLeast(0.dp)
        } else {
            0.dp
        },
    )
}

/**
 * A stacked window from 600dp wide keeps the phone column (full width, cover ≤ 312, the spine in the
 * gap) unless the enlarged centred column gives a strictly bigger cover (layout v4: widening a window
 * never shrinks the cover).
 */
fun enlargedColumnWins(width: Dp, height: Dp, metrics: StageColumnMetrics, enlarged: NowPlayingEnlargedSpec): Boolean =
    resolveStageColumnBudget(width, height, metrics, enlarged).rest.cover >
        resolveStageColumnBudget(width, height, metrics).rest.cover

// ── DualPane ────────────────────────────────────────────────────────────

/** How the DualPane identity block is set. Decided per window, never per song. */
enum class DualPaneTitleForm { TwoLines, OneLine, TopBar }

/** Content minimums of the DualPane left stack (measured at [DualPaneStackWidth]). */
@Immutable
data class DualPaneMetrics(
    val transport: Dp,
    /** Artist line + 2 + one / two title lines. */
    val titleOneLine: Dp,
    val titleTwoLines: Dp,
    /** Bottom system inset the title clears. */
    val navBottom: Dp,
)

@Immutable
data class DualPanePose(
    /** The left stack's width: the cover with the rating column at its side. */
    val slot: Dp,
    val cover: Dp,
    /** The rating column beside the cover with its gap: 0 when it retreats (focus). */
    val ratingSide: Dp,
    val coverToTransport: Dp,
    /** The least room between the transport and the bottom-set title. */
    val transportToTitle: Dp,
    /** 0 when the title folded into the top bar. */
    val title: Dp,
)

@Immutable
data class DualPaneBudget(
    /** Outer frame: top padding, the gap under the top bar, bottom padding. */
    val frameTop: Dp,
    val barGap: Dp,
    val frameBottom: Dp,
    val titleForm: DualPaneTitleForm,
    val rest: DualPanePose,
    val focus: DualPanePose,
    /**
     * Focus on a wide window, or with no lyrics: the room over the left stack (and as much under it),
     * which centres it with the title [WideFocusTitleGap] under the transport. 0 elsewhere (the title
     * stays at the foot).
     */
    val focusLift: Dp = 0.dp,
    /** The About / Notes shelf under the controls ([DualPaneShelf]); null where the left column has no room. */
    val shelf: DualPaneShelf? = null,
)

/**
 * The About / Notes shelf of the two-column player (owner 2026-12-03): the phone column's resting
 * page block between the cover and the controls, [gap] over the controls. Where it holds the page
 * ([oneLine] false) it is the text tabs over the swipeable page; short of room, the text tabs alone,
 * one line. [height] is the least it takes; it grows into whatever the stack leaves.
 */
@Immutable
data class DualPaneShelf(val gap: Dp, val height: Dp, val oneLine: Boolean)

/**
 * The two-column player's left stack (owner 2026-11-06, prototype v10): the
 * cover with the standard rating column at its right, the transport under
 * them, the title set at the bottom; the queue / devices / write pills live
 * in the top bar. The controls are measured at [DualPaneStackWidth] at the
 * least — the cover never narrows them (the 170dp stack that dropped Next
 * and Write). [contentHeight] is the window minus the top system inset;
 * [barHeight] the top bar; [rowWidth] the width both columns share. A [wide]
 * window (layout v4, ≥ 1104) lifts the 312 cover cap with its height and, like
 * a song with no [lyrics], centres the left stack in focus.
 *
 * [shelf] asks for the About / Notes shelf between the cover and the controls, as the phone column
 * sets its page. It never costs the cover (owner 2026-12-03): it takes the room the stack leaves,
 * after the gaps, then the title's second line, then the page folds to one line (the phone's
 * ladder). A window that can't give it even one line without shrinking the cover keeps About and
 * Notes as tabs beside the lyrics (null [DualPaneBudget.shelf]).
 */
fun resolveDualPaneBudget(
    rowWidth: Dp,
    contentHeight: Dp,
    barHeight: Dp,
    metrics: DualPaneMetrics,
    wide: Boolean = false,
    lyrics: Boolean = true,
    shelf: Boolean = false,
): DualPaneBudget {
    val plain = dualPaneBudget(rowWidth, contentHeight, barHeight, metrics, wide, lyrics, shelfRoom = 0.dp, form = null)
    if (!shelf) return plain
    // The phone's ladder: the title folds to one line before the page folds to one line.
    val tries = when (plain.titleForm) {
        DualPaneTitleForm.TwoLines -> listOf(
            DualPaneTitleForm.TwoLines to false,
            DualPaneTitleForm.OneLine to false,
            DualPaneTitleForm.TwoLines to true,
            DualPaneTitleForm.OneLine to true,
        )
        DualPaneTitleForm.OneLine -> listOf(DualPaneTitleForm.OneLine to false, DualPaneTitleForm.OneLine to true)
        DualPaneTitleForm.TopBar -> emptyList()
    }
    for ((form, oneLine) in tries) {
        val room = if (oneLine) ShelfOneLine else ShelfPageMin
        val withShelf = dualPaneBudget(
            rowWidth, contentHeight, barHeight, metrics, wide, lyrics, shelfRoom = ShelfGap + room, form = form,
        )
        if (withShelf.rest.cover >= plain.rest.cover - 0.5.dp) {
            return withShelf.copy(shelf = DualPaneShelf(gap = ShelfGap, height = room, oneLine = oneLine))
        }
    }
    return plain
}

/**
 * One pass of the budget. [shelfRoom] reserves the shelf (and its gap) over the controls; [form] pins
 * the title's form (null: the ladder).
 */
private fun dualPaneBudget(
    rowWidth: Dp,
    contentHeight: Dp,
    barHeight: Dp,
    metrics: DualPaneMetrics,
    wide: Boolean,
    lyrics: Boolean,
    shelfRoom: Dp,
    form: DualPaneTitleForm?,
): DualPaneBudget {
    val frameTop = NpGap(WideFrameNominal, WideFrameMin)
    val barGap = NpGap(WideBarGapNominal, WideBarGapMin)
    val frameBottom = NpGap(WideFrameNominal, WideFrameMin)
    val coverToTransport = NpGap(WideCoverToTransportNominal, WideCoverToTransportMin)
    val transportToTitle = NpGap(WideTransportToTitleNominal, WideTransportToTitleMin)
    val lower = listOf(transportToTitle, frameBottom)
    val upper = listOf(frameTop, barGap, coverToTransport)
    val fixedContent = barHeight + metrics.transport + metrics.navBottom + shelfRoom
    val gapsNominal = (lower + upper).fold(0.dp) { acc, g -> acc + g.nominal }
    val gapsSlack = slackOf(lower) + slackOf(upper)
    // The right column keeps its minimum beside the cover and its rating.
    val widthCap = rowWidth - WideColumnGapToken - WideRightColumnMinToken - DualPaneRatingSide
    val restCap = if (wide) (contentHeight * WideCoverHeightShare).coerceIn(DualPaneStackWidth, WideRestCoverMax) else DualPaneStackWidth

    fun coverFor(title: Dp, squeezeAll: Boolean): Dp {
        val gaps = if (squeezeAll) gapsNominal - gapsSlack else gapsNominal
        return contentHeight - fixedContent - title - gaps
    }

    fun budgetFor(form: DualPaneTitleForm, title: Dp): DualPaneBudget {
        val restCover = coverFor(title, squeezeAll = true)
            .coerceAtMost(restCap)
            .coerceAtMost(widthCap)
            .coerceAtLeast(DualPaneCoverFloor)
        val restSqueeze = squeezeGaps(
            (fixedContent + title + gapsNominal + restCover - contentHeight).coerceAtLeast(0.dp),
            lower,
            upper,
        )
        val restPose = DualPanePose(
            slot = maxOf(DualPaneStackWidth, restCover + DualPaneRatingSide),
            cover = restCover,
            ratingSide = DualPaneRatingSide,
            coverToTransport = coverToTransport.at(restSqueeze.upper),
            transportToTitle = transportToTitle.at(restSqueeze.lower),
            title = title,
        )
        // Focus: the rating column retreats, the gap under the cover closes
        // and the cover grows (≤ 1.5×, the lyrics keep 320) into the stack's
        // width and, where the bar steps away, its height (layout v4). The
        // title stays as it rests (owner 2026-11-03). Always offered, never
        // smaller than at rest.
        val barRoom = if (title > 0.dp) barHeight + barGap.at(restSqueeze.upper) else 0.dp
        val focusColumn = contentHeight - barHeight - barGap.at(restSqueeze.upper) + barRoom - metrics.navBottom -
            frameTop.at(restSqueeze.upper) - frameBottom.at(restSqueeze.lower)
        val focusCover = minOf(
            restCover * CoverFocusMaxScale,
            FocusCoverMax,
            rowWidth - WideColumnGapToken - WideRightColumnMinToken,
            focusColumn - metrics.transport - WideCoverToTransportMin - restPose.transportToTitle - restPose.title,
        ).coerceAtLeast(restCover)
        val focusPose = DualPanePose(
            slot = maxOf(DualPaneStackWidth, focusCover),
            cover = focusCover,
            ratingSide = 0.dp,
            coverToTransport = WideCoverToTransportMin,
            transportToTitle = restPose.transportToTitle,
            title = restPose.title,
        )
        val focusGroup = focusCover + WideCoverToTransportMin + metrics.transport + WideFocusTitleGap + restPose.title
        return DualPaneBudget(
            frameTop = frameTop.at(restSqueeze.upper),
            barGap = barGap.at(restSqueeze.upper),
            frameBottom = frameBottom.at(restSqueeze.lower),
            titleForm = form,
            rest = restPose,
            focus = focusPose,
            focusLift = if ((wide || !lyrics) && title > 0.dp) {
                ((focusColumn - focusGroup) / 2f).coerceAtLeast(0.dp)
            } else {
                0.dp
            },
        )
    }

    when (form) {
        DualPaneTitleForm.TwoLines -> return budgetFor(form, metrics.titleTwoLines)
        DualPaneTitleForm.OneLine -> return budgetFor(form, metrics.titleOneLine)
        DualPaneTitleForm.TopBar -> return budgetFor(form, 0.dp)
        null -> Unit
    }
    // Ladder: gaps → two-line title → one-line → cover shrinks → title to the
    // top bar.
    return when {
        coverFor(metrics.titleTwoLines, squeezeAll = true) >= DualPaneStackWidth ->
            budgetFor(DualPaneTitleForm.TwoLines, metrics.titleTwoLines)
        coverFor(metrics.titleOneLine, squeezeAll = true) >= DualPaneCoverMin ->
            budgetFor(DualPaneTitleForm.OneLine, metrics.titleOneLine)
        else -> budgetFor(DualPaneTitleForm.TopBar, 0.dp)
    }
}

// ── Dense two columns ──────────────────────────────────────────────────

/**
 * The two-column player on a short window (TwoColumnForm.Dense: any window under 480dp tall, a
 * phone on its side, owner 2026-11-27). One rule for every width — no wide / narrow cliff: the left
 * column is the cover with the rating column at its right over the controls (title row, progress
 * row, one row of keys), the right column the page. [leftWidth] is what the cover and its rating
 * column ask for, never less than the controls need ([DenseTransportMin]) and, short of that,
 * never more than NowPlayingChrome.DENSE_LEFT_MAX_SHARE of the row or than leaves the page DENSE_RIGHT_MIN.
 */
@Immutable
data class DenseTwoColumn(
    val leftWidth: Dp,
    /** The cover at rest, the rating column at its right. */
    val restCover: Dp,
    /** Focus: the rating column has stepped away. */
    val focusCover: Dp,
    /** Focus at ease: the row of keys has folded away under the progress row too. */
    val easeCover: Dp,
)

/**
 * [rowWidth] × [height] is the frame inside the system bars; [controls] the left column's controls
 * (title row + progress row + keys), [controlsAtEase] the same without the keys.
 */
fun resolveDenseTwoColumn(rowWidth: Dp, height: Dp, controls: Dp, controlsAtEase: Dp): DenseTwoColumn {
    // :shared NowPlayingChrome (golden now-playing-chrome.json, replayed by iOS and HarmonyOS).
    val d = NowPlayingChrome.resolveDenseTwoColumn(rowWidth.value, height.value, controls.value, controlsAtEase.value)
    return DenseTwoColumn(
        leftWidth = d.leftWidth.dp,
        restCover = d.restCover.dp,
        focusCover = d.focusCover.dp,
        easeCover = d.easeCover.dp,
    )
}

// ── Shared ──────────────────────────────────────────────────────────────

/**
 * The column's bottom edge: the system inset, but never less than
 * [ColumnBottomFloor]. Windows that report no navigation bar — a bubble, a
 * desktop window, a cover screen with the gesture hint hidden — otherwise
 * set the pills flush on the rounded window edge, which cuts them.
 */
fun stageColumnBottomInset(systemBottom: Dp): Dp = maxOf(systemBottom, ColumnBottomFloor)

/** How far each tier compresses (0..1) and what is still missing after both. */
@Immutable
data class Squeeze(val lower: Float, val upper: Float, val unmet: Dp)

/** Spend [deficit] from the LOWER gaps first, then the UPPER ones, each tier on one shared fraction. */
fun squeezeGaps(deficit: Dp, lower: List<NpGap>, upper: List<NpGap>): Squeeze {
    if (deficit <= 0.dp) return Squeeze(0f, 0f, 0.dp)
    val lowerSlack = slackOf(lower)
    val upperSlack = slackOf(upper)
    if (deficit <= lowerSlack) {
        return Squeeze(lower = if (lowerSlack > 0.dp) deficit / lowerSlack else 0f, upper = 0f, unmet = 0.dp)
    }
    val rest = deficit - lowerSlack
    return if (rest <= upperSlack) {
        Squeeze(lower = 1f, upper = if (upperSlack > 0.dp) rest / upperSlack else 0f, unmet = 0.dp)
    } else {
        Squeeze(lower = 1f, upper = 1f, unmet = rest - upperSlack)
    }
}

private fun slackOf(gaps: List<NpGap>): Dp = gaps.fold(0.dp) { acc, g -> acc + g.slack }

/** A content slot: the designed height, or content + [minAir] when the content is taller. */
private fun slot(designed: Dp, content: Dp, minAir: Dp): NpGap =
    NpGap(maxOf(designed, content + minAir), content + minAir)

// ── Tokens ──────────────────────────────────────────────────────────────

/** LyricsDisplay geometry (kept in step with LyricsDisplay.kt). */
internal val LyricsListPadding = 12.dp
internal val LyricsListLineGap = 2.dp
internal val LyricsFadeBottom = 24.dp
internal const val LyricsAnchorFraction = 0.22f

/** Focus pins the current line to the top of the lyric window (LyricsDisplay anchor). */
const val FocusLyricsAnchorFraction = 0f

/**
 * Focus keeps the line just sung above the current one, whole (owner
 * 2026-11-05: 「歌词应该上面也漏出来一行」); the anchor itself stays at the top.
 */
const val FocusLinesAbove = 1

/** Phone / panel list: two clean lines; enlarged: three (= four visible). */
private const val PhoneCleanLines = 2
internal const val EnlargedCleanLines = 3

private val ColumnPadding = 24.dp
private val ColumnBottomFloor = 16.dp
private val RatingGap = 12.dp
private val PhoneRatingColumn = 56.dp
private val PhoneCoverMax = 312.dp
private val PhoneFocusCoverMax = 420.dp
private val CoverFloor = 96.dp
private val EnlargedCoverComfort = 168.dp

private val TopBarNominal = 56.dp
private val TopBarMin = 48.dp
private val CoverGapNominal = 16.dp
private val CoverGapMin = 8.dp
private val TabRowNominal = 30.dp
private val TabRowAir = 10.dp
private val TabGapNominal = 4.dp
private val ControlsSlotNominal = 148.dp
private val ControlsAirMin = 8.dp
private val HeroSlotNominal = 86.dp
internal val HeroAirMin = 4.dp
private val HeroOneLineAir = 12.dp
private val AccessorySlotNominal = 68.dp
private val AccessoryAirMin = 8.dp
private val OneLineRowNominal = 44.dp
private val OneLineAirMin = 4.dp
private val LyricFrameHysteresis = 8.dp
private val FocusTopMin = 12.dp

/** A short window's focus: the cover's top once the top bar retreats. */
private val FocusTopShort = 16.dp

private val FocusBottomNominal = 20.dp
private val FocusBottomMin = 8.dp

/** Focus keeps the current line and two more, clean of the bottom fade… */
internal const val FocusCleanLines = 3

/** …or, where that costs the equal margins, the current line and one more. */
internal const val FocusMinCleanLines = 2

/**
 * Focus prints the lyric list this much larger: the current line lands at
 * about three quarters of the title (owner 2026-11-04: 「至少跟 title 协调」).
 */
const val FocusLyricScale = 1.6f


/** The narrowest content width the transport is designed for (a 320dp phone less its 24dp insets). */
private val FocusMinColumn = 272.dp

val CoverFocusMaxScale = YoinTokens.NowPlaying.COVER_FOCUS_MAX_SCALE.toFloat()

/** The DualPane left stack's measuring width (TabletNP: the 312dp cover side). */
val DualPaneStackWidth = YoinTokens.NowPlaying.DUAL_PANE_STACK_WIDTH.dp
private val DualPaneCoverMin = 168.dp
private val DualPaneCoverFloor = 140.dp
private val WideFrameNominal = 16.dp
private val WideFrameMin = 8.dp
private val WideBarGapNominal = 8.dp
private val WideBarGapMin = 4.dp
private val WideCoverToTransportNominal = 12.dp
private val WideCoverToTransportMin = 8.dp

/** The standard rating column (56) and its 12dp gap at the cover's right. */
val DualPaneRatingSide = 68.dp
private val WideTransportToTitleNominal = 16.dp
private val WideTransportToTitleMin = 8.dp

/** A wide window's resting cover: half its height, from the 312 stack up to this. */
private const val WideCoverHeightShare = 0.5f
private val WideRestCoverMax = 440.dp

/** The two-column focus cover's cap (a wide window's 440 grows to it). */
private val FocusCoverMax = 520.dp

/** Wide focus: the title this far under the transport, the left stack centred. */
private val WideFocusTitleGap = 24.dp
private val WideColumnGapToken = 24.dp
private val WideRightColumnMinToken = 320.dp

/**
 * The About / Notes shelf: the one-line form (the text tabs in the phone's one-line row), the least
 * the page form takes (its tabs and a few lines), and its gap over the controls.
 */
val ShelfOneLine = 44.dp
val ShelfPageMin = 136.dp
val ShelfGap = 12.dp

/** Dense two columns: the least the controls take (a 320dp phone's column less its insets). */
internal val DenseTransportMin = NowPlayingChrome.DENSE_TRANSPORT_MIN.dp

// The rest of the dense column's tokens (its widest share, the page's least, the column gap, the cover's air)
// live with the rule in :shared NowPlayingChrome.
