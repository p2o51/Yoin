package com.gpo.yoin.ui.memories.decks

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.width
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.SeamDissolveTokens
import com.gpo.yoin.ui.component.SeamTop
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamDissolveViewport
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.detail.DetailBackButton
import com.gpo.yoin.ui.detail.DetailBackButtonFace
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.ContinuousRoundedCornerShape
import com.gpo.yoin.ui.theme.GoogleSansFlex
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.tips.demoTarget
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.launch

/*
 * YOI-96: All Memories as month decks (owner, 2026-12-17). Collapsed, the page is a list of decks: each one a
 * month (or a run of quiet months, or a week of a busy one), its newest card on top and the rest behind as
 * cover-coloured edges, the deck's name beside it and the other cards listed under the name. Tapping a deck lifts
 * it, a flat fill of its top cover's colour grows out of it, and the cards fan down into a stream of full-size
 * cards for that deck only, snapping one at a time. Past the last card a hint asks for one more pull up; pulling
 * past it, or back, folds the cards into the deck and it lands in its place in the list.
 *
 * On Medium and Expanded (600 dp and up) the decks stand in two columns and the stream's card lies on its side
 * (the cover a full-height square at the start, the words beside it). Held upright, the card before and the card
 * after both peek at the page's edges.
 *
 * One function draws every moment of that: [MemoryDecksFrame] at expansion [MemoryDeckMotion.t] (0 the list,
 * 1 the stream), stream position [MemoryDeckMotion.position] and overscroll [MemoryDeckMotion.pull].
 * [MemoryDecksPage] drives it from the gestures.
 */

/** What the page's controls do, for touch and for accessibility services alike. Null in the review renders. */
@Immutable
internal class MemoryDecksActions(
    val back: () -> Unit,
    val openDeck: (Int) -> Unit,
    val fold: () -> Unit,
    val openCard: (MemoryCard) -> Unit,
)

internal data class MemoryDeckMotion(
    /** 0 the list at rest, 1 the stream settled. */
    val t: Float = 0f,
    /** The open month's stream position (0 its first card in focus). */
    val position: Float = 0f,
    /** How far past the month's last card it is pulled up, dp. */
    val pull: Dp = 0.dp,
    /**
     * Folding back ([t] running 1 → 0) in two beats: the bar fades and the cards gather into the deck at its
     * place in the list over the still-full fill (the one in focus first, the rest a beat apart, no lift); then
     * the fill shrinks back into the deck and lets go.
     */
    val closing: Boolean = false,
    /**
     * System back's preview, 0..1 (MemoryDeckPredictiveBack): the cards around the one in view draw in toward it
     * ([backPose]). Held through a fold that back started, so the fold leaves from that pose.
     */
    val back: Float = 0f,
)

internal class DeckLayout(
    /** Medium and up: two columns of decks, and the stream's card on its side. */
    val wide: Boolean,
    val columns: Int,
    val listTop: Dp,
    /** Where the first column starts, and each column's width and the gap between them. */
    val side: Dp,
    val colW: Dp,
    val colGap: Dp,
    /** The deck's top card. */
    val cw: Dp,
    val ch: Dp,
    val peek: Dp,
    val sectionGap: Dp,
    /** From the deck's end to the words beside it, and how far they may run. */
    val textGap: Dp,
    val textW: Dp,
    /** A deck of 200 dp or more: the words beside it a size up. */
    val roomy: Boolean,
    val thumb: Dp,
    val compact: CardSpec,
    // the stream
    val fw: Dp,
    val fh: Dp,
    val fx: Dp,
    /** The open month's bar (back, the month, a dot per card). */
    val bar: Dp,
    /** Where the card in focus sits. */
    val top: Dp,
    val gap: Dp,
    val full: CardSpec,
    /**
     * A tall Medium window: the cards before and after the one in focus both show at the page's edges (just under
     * the bar, and at the foot), at the next card's size and veil, so the page reads as a stream.
     */
    val peekBoth: Boolean = false,
) {
    val step: Dp get() = ch * DeckShrink + peek

    fun deckHeight(count: Int): Dp = ch + peek * min(count - 1, 3)
}

private const val DeckShrink = 0.05f

private val PhoneCompact = CardSpec(
    pad = 8.dp, corner = 22.dp, text = 4.dp, title = 15.5f, album = 11.5f, body = 12f, label = 11f,
    emblem = 40.dp, excerptLines = 0, titleLines = 2, textTop = 12.dp,
)
private val RoomyCompact = CardSpec(
    pad = 10.dp, corner = 26.dp, text = 6.dp, title = 19f, album = 13f, body = 13f, label = 12.5f,
    emblem = 48.dp, excerptLines = 0, titleLines = 2, textTop = 16.dp,
)

internal fun deckLayout(width: Dp, height: Dp): DeckLayout {
    if (width < 600.dp) {
        val cw = 172.dp
        val fw = width - 40.dp
        return DeckLayout(
            wide = false, columns = 1, listTop = 92.dp, side = 20.dp, colW = width - 40.dp, colGap = 0.dp,
            cw = cw, ch = cw / 0.59f, peek = 9.dp, sectionGap = 40.dp,
            textGap = 20.dp, textW = min(180.dp, width - 20.dp - cw - 20.dp - 16.dp), roomy = false, thumb = 30.dp,
            compact = PhoneCompact,
            fw = fw, fh = fw / 0.59f, fx = 20.dp, bar = 84.dp, top = 84.dp, gap = 16.dp, full = PhoneCard,
        )
    }
    // two columns of decks; Expanded gets wider margins and a deck a size up
    val expanded = width >= 840.dp
    val side = if (expanded) 56.dp else 28.dp
    val colGap = if (expanded) 48.dp else 24.dp
    val colW = (width - side * 2 - colGap) / 2
    val cw = (colW * 0.44f).coerceIn(168.dp, 232.dp)
    val roomy = cw >= 200.dp
    val textGap = if (roomy) 28.dp else 18.dp
    val bar = 96.dp
    if (height > width) {
        // upright (800 x 1280): a bigger card on its side, 48 dp from each edge (at most 760 wide), its cover a
        // 416 square (440 left the words a column three characters wide: 小城女 / 孩的笨 / 拙勇气; 416 keeps five);
        // the card before peeks 56 dp under the bar, the card after 56 dp at the foot, the one in focus centred
        // between them
        val fw = min(760.dp, width - 96.dp)
        val fh = min(416.dp, fw - 288.dp)
        val peek = 56.dp
        val top = (height - peek - fh + bar + peek) / 2
        return DeckLayout(
            wide = true, columns = 2, listTop = 120.dp, side = side, colW = colW, colGap = colGap,
            cw = cw, ch = cw / (if (roomy) 0.64f else 0.59f), peek = if (roomy) 12.dp else 10.dp,
            sectionGap = if (roomy) 52.dp else 44.dp,
            textGap = textGap, textW = colW - cw - textGap, roomy = roomy, thumb = if (roomy) 40.dp else 30.dp,
            compact = if (roomy) RoomyCompact else PhoneCompact,
            fw = fw, fh = fh, fx = (width - fw) / 2, bar = bar, top = top,
            gap = height - peek - top - fh, full = WideTallCard, peekBoth = true,
        )
    }
    // the stream: one card on its side to a screen, centred on the fill, the next a sliver at the foot
    val fw = min(840.dp, width - 64.dp)
    val fh = min(fw * 0.5f, height - bar - 120.dp)
    val top = max(bar + 16.dp, (height - fh) / 2)
    return DeckLayout(
        wide = true, columns = 2, listTop = 120.dp, side = side, colW = colW, colGap = colGap,
        cw = cw, ch = cw / (if (roomy) 0.64f else 0.59f), peek = if (roomy) 12.dp else 10.dp,
        sectionGap = if (roomy) 52.dp else 44.dp,
        textGap = textGap, textW = colW - cw - textGap, roomy = roomy, thumb = if (roomy) 40.dp else 30.dp,
        compact = if (roomy) RoomyCompact else PhoneCompact,
        fw = fw, fh = fh, fx = (width - fw) / 2, bar = bar, top = top,
        gap = max(32.dp, height - top - fh - 28.dp), full = WideCard,
    )
}

/** A deck in the list: its name, its cards (newest first) and where it sits. */
internal class Month(val label: String, val cards: List<MemoryCard>, val x: Dp, val y: Dp)

/** The decks newest first, a row at a time (reading order across the columns). */
internal fun months(deck: MemoryCardSet, l: DeckLayout, locale: Locale = Locale.getDefault()): List<Month> {
    var y = l.listTop
    return groupMemoryDecks(deck.memories, { dateOf(it.at, deck) }).chunked(l.columns).flatMap { row ->
        row.mapIndexed { i, group ->
            Month(memoryDeckLabel(group.span, deck.today, locale), group.items, l.side + (l.colW + l.colGap) * i, y)
        }.also { y += it.maxOf { m -> l.deckHeight(m.cards.size) } + l.sectionGap }
    }
}

/**
 * A deck's name that may only wrap after its dash: 「2024 年 7 月–」 / 「2025 年 12 月」, never inside 「7 月」.
 * Word joiners hold each side together (spaces become no-break spaces); a zero-width space after the dash is the
 * one place a line may end.
 */
internal fun breakAtDashOnly(label: String): String = label.split('–').joinToString("–\u200B") { part ->
    part.replace(' ', '\u00A0').toList().joinToString("\u2060")
}

/** The foot of the list's last row. */
internal fun listBottom(all: List<Month>, l: DeckLayout): Dp = all.maxOf { it.y + l.deckHeight(it.cards.size) }

private fun clamp01(x: Float) = x.coerceIn(0f, 1f)

/*
 * The frames sample the curves the app animates on (YoinMotion): positions and sizes on the spatial spring
 * (expressive: damping .8, a hair of overshoot), colour and fades on M3's emphasized-decelerate curve. Nothing
 * moves linearly.
 */

/** The spatial spring's step response over x 0…1 (settled by 1). */
private fun springStep(x: Float): Float {
    if (x <= 0f) return 0f
    if (x >= 1f) return 1f
    val zeta = 0.8
    val omega = 9.0
    val wd = omega * kotlin.math.sqrt(1 - zeta * zeta)
    val tau = x.toDouble()
    val r = 1 - kotlin.math.exp(-zeta * omega * tau) *
        (kotlin.math.cos(wd * tau) + zeta / kotlin.math.sqrt(1 - zeta * zeta) * kotlin.math.sin(wd * tau))
    return r.toFloat()
}

/** cubic-bezier(.05, .7, .1, 1): M3 emphasized decelerate. */
private fun emphasized(x: Float): Float {
    val c = clamp01(x)
    if (c == 0f || c == 1f) return c
    fun bez(a: Double, b: Double, u: Double) = 3 * a * u * (1 - u) * (1 - u) + 3 * b * u * u * (1 - u) + u * u * u
    var lo = 0.0
    var hi = 1.0
    repeat(30) {
        val mid = (lo + hi) / 2
        if (bez(0.05, 0.1, mid) < c) lo = mid else hi = mid
    }
    return bez(0.7, 1.0, (lo + hi) / 2).toFloat()
}

private fun phase(t: Float, start: Float, length: Float) = clamp01((t - start) / length)

/*
 * The fold's clock, u 0 → 1 (t falling 1 → 0). Each card gathers on the spatial spring, the one in focus first and
 * the rest [FoldStagger] apart (about 36 ms each); the fill shrinks into the deck's own shape and finishes as the
 * last card lands; the list comes back underneath only then; and the deck settles with a small bounce.
 */
private const val FoldStart = 0.03f

/** How long the scroll edge takes to leave as a fold starts, on the same clock (about 90 ms). */
private const val EdgeOff = 0.08f
private const val FoldStagger = 0.03f

/** One card's spring window; the spring has all but arrived (97 %) [SpringLands] of the way through it. */
private const val FoldCard = 0.9f
private const val SpringLands = 0.42f

/** When the last card of a fold lands: [n] cards, folded from stream position [position]. */
private fun foldLandsAt(n: Int, position: Float): Float {
    val far = max(position, (n - 1) - position).coerceIn(0f, 4f)
    return FoldStart + FoldStagger * far + FoldCard * SpringLands
}

/**
 * The landing, as a spring rings: out to about +0.45 at x ≈ .17, a smaller swing back, settled by the end (0 before it
 * lands and at 1). Scaled by [LandOvershoot] that is a 3.6 % overshoot on the deck.
 */
private fun landBounce(x: Float): Float =
    if (x <= 0f || x >= 1f) 0f else (kotlin.math.exp(-4.5f * x) * kotlin.math.sin(2.4f * Math.PI.toFloat() * x))

private const val LandOvershoot = 0.08f

/**
 * Where in its flight (f) a card trades one face for the other: outright, about at the deck card's own size and
 * shape. Their words are of other sizes and break elsewhere: a crossfade shows two titles and two scores.
 */
private const val FaceSwapAt = 0.1f

/** Opening on a wide page, where the two covers are of one size: at [FaceSwapAt] the cover grew by a third in one frame. */
private const val WideOpenSwapAt = 0.23f

/**
 * Folding a card on its side, the deck's face comes over the stream's from here to [FaceSwapAt]: by now the frame
 * is upright and all cover, so there is one title, and the cover doesn't change its crop in one frame. Short: the
 * two covers are not of one size.
 */
private const val FaceFadeFrom = 0.16f

/** How much of the deck's face lies over the stream's, [f] of the way out. */
internal fun deckFaceShare(f: Float): Float = clamp01((FaceFadeFrom - f) / (FaceFadeFrom - FaceSwapAt))

/**
 * How far the open deck's fill has grown, 0 (the deck's own bounds) to 1 (the whole page). Folding, it shrinks
 * into the deck's bounds and corners, done as the last card lands. Both ways it starts and ends slowly: it covers so
 * much of the page that a steep start shows it already there (or already gone) in one frame.
 */
internal fun fillGrow(motion: MemoryDeckMotion, n: Int): Float = if (motion.closing) {
    1f - FastOutSlowInEasing.transform(phase(1f - motion.t, 0.08f, foldLandsAt(n, motion.position) - 0.08f))
} else {
    FillOpens.transform(phase(motion.t, 0.1f, 0.5f))
}

/** M3's standard curve: the fill is seen leaving the deck, and is ahead of the cards by the time they fan out. */
private val FillOpens = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/** A resting deck's cards are not quite square to each other: the k-th from the top turns this many degrees. */
internal fun deckTilt(k: Int): Float = when (k) {
    1 -> -1.4f
    2 -> 1.1f
    3 -> -0.8f
    4 -> 0.6f
    else -> 0f
}

/**
 * The page. [open] is the month being opened (index into the months, newest first); null draws the list alone.
 * [listScroll] is how far the list is scrolled, px (read in the draw layer, so scrolling never recomposes it).
 * [pressed] is the deck under a finger that has not let go yet. [actions] makes the controls work (and speak);
 * null draws them inert. [topInset] is the status bar's height above the page: the open deck's fill grows up behind it.
 */
@Composable
internal fun MemoryDecksFrame(
    deck: MemoryCardSet,
    open: Int? = null,
    motion: MemoryDeckMotion = MemoryDeckMotion(),
    listScroll: () -> Float = { 0f },
    pressed: Int? = null,
    actions: MemoryDecksActions? = null,
) {
    val current by rememberUpdatedState(motion)
    MemoryDecksFrame(deck, open, motion = { current }, listScroll, pressed, actions)
}

/** The same with [motion] read where it is used, in the layout and draw passes: a frame of it composes nothing. */
@Composable
internal fun MemoryDecksFrame(
    deck: MemoryCardSet,
    open: Int?,
    motion: () -> MemoryDeckMotion,
    listScroll: () -> Float,
    pressed: Int?,
    actions: MemoryDecksActions?,
    topInset: Dp = 0.dp,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f
    BoxWithConstraints(Modifier.fillMaxSize().background(scheme.surface)) {
        val width = maxWidth
        val l = remember(width, maxHeight) { deckLayout(width, maxHeight) }
        val locale = LocalConfiguration.current.locales[0]
        val all = remember(deck, l, locale) { months(deck, l, locale) }
        // only the decks near the screen are composed: the window moves a screen at a time as the list scrolls
        val screen = with(LocalDensity.current) { maxHeight.toPx() }
        val window by remember(screen) { derivedStateOf { (listScroll() / screen).toInt() } }
        val opened = open?.let(all::get)
        val lifted by remember(motion) { derivedStateOf { motion().t > 0f } }
        val first = opened?.let { stageColors(deck.art(it.cards.first()).palette, dark, scheme) }

        // opening, the list fades under the growing fill; folding, it comes back (a fade and a short rise) only as
        // the deck lands. The open deck's own cards are drawn in flight.
        fun shown(now: MemoryDeckMotion): Float = when {
            opened == null || now.t <= 0f -> 1f
            now.closing -> {
                val lands = foldLandsAt(opened.cards.size, now.position)
                emphasized(phase(1f - now.t, lands - 0.1f, 0.3f))
            }
            else -> 1f - emphasized(phase(now.t, 0.05f, 0.3f))
        }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = shown(motion())
                    translationY = (1f - alpha) * 18.dp.toPx()
                }
                // a deck open, the list under it is out of reach
                .then(if (opened != null) Modifier.clearAndSetSemantics {} else Modifier),
        ) {
            // the bar is see-through: the decks meet it at the app's scroll edge (Settings › Motion › Scroll
            // edge, as Library and Settings do), not under a band of page colour
            Box(
                Modifier
                    .fillMaxSize()
                    .seamDissolveViewport(top = SeamTop.Chrome, topInset = listBarHeight(l)) { listScroll() },
            ) {
                Box(Modifier.fillMaxSize().graphicsLayer { translationY = -listScroll() }) {
                    val density = LocalDensity.current
                    all.forEachIndexed { i, m ->
                        val top = with(density) { m.y.toPx() }
                        val bottom = with(density) { (m.y + l.deckHeight(m.cards.size)).toPx() }
                        if (bottom < (window - 1) * screen || top > (window + 2) * screen) return@forEachIndexed
                        key(m.label, m.cards.first().key) {
                            MonthSection(
                                m, deck, l, dark,
                                cardsHidden = m === opened && lifted,
                                pressed = pressed == i,
                                onOpen = actions?.let { a -> { a.openDeck(i) } },
                            )
                        }
                    }
                }
            }
            ListBar(deck, l, actions?.back)
        }
        if (opened != null && lifted) {
            // the deck where it sits on screen now (the list does not scroll while a month is open)
            val scrolled = with(LocalDensity.current) { listScroll().toDp() }
            val here = Month(opened.label, opened.cards, opened.x, opened.y - scrolled)
            OpenDeck(here, deck, l, motion, dark, width, maxHeight, topInset, first!!, actions)
        }
    }
}

/** Where the list's scroll edge runs: just under the bar's back button (the decks start below it at rest). */
private fun listBarHeight(l: DeckLayout): Dp = if (l.wide) 88.dp else 76.dp

@Composable
private fun ListBar(deck: MemoryCardSet, l: DeckLayout, onBack: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 24.dp, top = if (l.wide) 28.dp else 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BackButton(
            onBack = onBack,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.demoTarget("ledgerBack"),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.memory_ledger_title),
            style = style(GoogleSansFlex, FontWeight.SemiBold, if (l.wide) 24f else 20f, 1.2f),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = pluralStringResource(R.plurals.memory_decks_cards, deck.memories.size, deck.memories.size),
            style = style(GoogleSansFlex, FontWeight.Medium, if (l.wide) 15f else 13f, 1.2f),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * One month: its deck at the start side, and beside it the month, its count and what else is in the deck.
 * Under a finger the deck sinks a little on the fast spatial spring, and comes back up if the finger leaves.
 */
@Composable
private fun MonthSection(
    m: Month,
    deck: MemoryCardSet,
    l: DeckLayout,
    dark: Boolean,
    cardsHidden: Boolean,
    pressed: Boolean,
    onOpen: (() -> Unit)?,
) {
    val press by animateFloatAsState(if (pressed) 1f else 0f, YoinMotion.fastSpatialSpec(), label = "deck press")
    // one node for the deck and the words beside it: its name, its count and what is on it; tapping opens it
    val count = pluralStringResource(R.plurals.memory_decks_cards, m.cards.size, m.cards.size)
    val description = stringResource(R.string.memory_decks_deck_description, m.label, count) +
        m.cards.take(4).joinToString(prefix = ": ") { it.headline }
    val openLabel = stringResource(R.string.memory_decks_open)
    if (!cardsHidden) {
        Box(
            Modifier
                .offset(x = m.x, y = m.y)
                .size(l.cw, l.deckHeight(m.cards.size))
                .clearAndSetSemantics {
                    contentDescription = description
                    role = Role.Button
                    if (onOpen != null) {
                        onClick(label = openLabel) {
                            onOpen()
                            true
                        }
                    }
                }
                .seamDissolve()
                .graphicsLayer {
                    val s = 1f - 0.05f * press
                    scaleX = s
                    scaleY = s
                },
        ) {
            m.cards.take(5).indices.reversed().forEach { k ->
                DeckCard(m.cards[k], deck, l, dark, k, Modifier)
            }
        }
    }
    val onSurface = MaterialTheme.colorScheme.onSurface
    val variant = MaterialTheme.colorScheme.onSurfaceVariant
    val big = l.roomy
    Column(Modifier.offset(x = m.x + l.cw + l.textGap, y = m.y + 2.dp).width(l.textW).clearAndSetSemantics {}) {
        // a long name (a range across years, a week) steps down a size and may take two lines
        val long = m.label.length > 7
        Column {
            val nameSize = if (big) (if (long) 28f else 34f) else (if (long) 21f else 27f)
            Text(
                text = breakAtDashOnly(m.label),
                // a section header in the sans (owner 2026-12-18: the serif is for the listener's words only)
                style = style(GoogleSansFlex, FontWeight.SemiBold, nameSize, 1.2f, -0.2f),
                color = onSurface,
                modifier = Modifier.seamFade(nameSize.sp),
            )
            Text(
                text = pluralStringResource(R.plurals.memory_decks_cards, m.cards.size, m.cards.size),
                style = style(GoogleSansFlex, FontWeight.Medium, if (big) 15f else 13f, 1.2f),
                color = variant,
                modifier = Modifier.padding(top = 4.dp).seamFade(),
            )
        }
        Spacer(Modifier.height(if (big) 24.dp else 18.dp))
        val rest = m.cards.drop(1)
        rest.take(3).forEach { memory ->
            Row(
                Modifier.padding(bottom = if (big) 14.dp else 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val art = deck.art(memory)
                Box(
                    Modifier
                        .size(l.thumb)
                        .seamDissolve()
                        .clip(ContinuousRoundedCornerShape(if (big) 10.dp else 8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                ) {
                    // the decoded cover (samples, renders), else the cover's URL as the deck's own cards load it
                    // (the live page only has the URL: a bitmap-only thumbnail stayed an empty square)
                    val bitmap = art.cover
                    if (bitmap != null) {
                        Image(bitmap, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    } else if (art.url != null) {
                        AsyncImage(
                            model = art.url,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                Spacer(Modifier.width(if (big) 14.dp else 10.dp))
                Column {
                    Text(
                        text = memory.headline,
                        // written or not, a title is in the sans (the serif is for the listener's words)
                        style = style(GoogleSansFlex, FontWeight.SemiBold, if (big) 16f else 13f, 1.25f),
                        color = onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.seamFade(),
                    )
                    Text(
                        text = memory.album.artist,
                        style = style(GoogleSansFlex, FontWeight.Medium, if (big) 13.5f else 11.5f, 1.25f),
                        color = variant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.seamFade(),
                    )
                }
            }
        }
        if (rest.size > 3) {
            Text(
                text = stringResource(R.string.memory_decks_more, rest.size - 3),
                style = style(GoogleSansFlex, FontWeight.Medium, if (big) 14f else 12f, 1.2f),
                color = variant,
                modifier = Modifier.seamFade(),
            )
        }
        if (rest.isEmpty()) {
            Text(
                text = dayLabel(dateOf(m.cards.first().at, deck), deck.today),
                style = style(GoogleSansFlex, FontWeight.Medium, if (big) 15f else 13f, 1.2f),
                color = variant,
                modifier = Modifier.seamFade(),
            )
        }
    }
}

/** A card of a resting deck: the k-th from the top, a step lower and smaller, veiled toward its own colour. */
@Composable
private fun DeckCard(memory: MemoryCard, deck: MemoryCardSet, l: DeckLayout, dark: Boolean, k: Int, modifier: Modifier) {
    val depth = min(k.toFloat(), 3.4f)
    val colors = cardColors(deck.art(memory).palette, dark)
    val scale = 1f - DeckShrink * depth
    Box(
        modifier
            .zIndex(-k.toFloat())
            .offset(y = l.step * depth)
            .size(l.cw, l.ch)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationZ = deckTilt(k)
                transformOrigin = TransformOrigin(0.5f, 0f)
            },
    ) {
        MemoryPortraitCard(memory, deck, colors, l.compact, l.cw, l.ch, foot = false)
        DeckVeil({ k.toFloat() }, colors, l.compact, l.cw, l.ch, dark, MaterialTheme.colorScheme.surface)
    }
}

@Composable
private fun DeckVeil(depth: () -> Float, colors: CardColors, spec: CardSpec, w: Dp, h: Dp, dark: Boolean, page: Color) {
    val veil = lerp(page, colors.ink, if (dark) 0.22f else 0.55f)
    Box(
        Modifier
            .size(w, h)
            .clip(ContinuousRoundedCornerShape(spec.corner))
            .drawBehind {
                val at = depth()
                if (at <= 0f) return@drawBehind
                val shade = (0.64f * min(at, 1f) + 0.06f * (min(at, 3.4f) - 1f).coerceAtLeast(0f)).coerceAtMost(0.8f)
                drawRect(veil.copy(alpha = shade))
            },
    )
}

/**
 * A frame's bounds, read in the layout pass: what is in it is measured again, never composed. [above]: how much
 * taller than the page it may be.
 */
private fun Modifier.bounds(above: Dp = 0.dp, at: () -> DpRect): Modifier = layout { measurable, constraints ->
    val to = at()
    val placeable = measurable.measure(
        constraints.offset(vertical = above.roundToPx()).constrain(
            Constraints.fixed(to.width.roundToPx().coerceAtLeast(0), to.height.roundToPx().coerceAtLeast(0)),
        ),
    )
    layout(placeable.width, constraints.constrainHeight(placeable.height)) { placeable.placeRelative(to.left.roundToPx(), to.top.roundToPx()) }
}

private fun dpRect(x: Dp, y: Dp, w: Dp, h: Dp) = DpRect(x, y, x + w, y + h)

/** The open deck's bar, rail and hint: gone early in a fold, there once the stream is up. */
private fun chromeAlpha(motion: MemoryDeckMotion): Float =
    if (motion.closing) 1f - emphasized(phase(1f - motion.t, 0f, 0.2f)) else emphasized(phase(motion.t, 0.68f, 0.32f))

/** How much of the stream's scroll edge is there, 0..1. */
private fun edgeShare(motion: MemoryDeckMotion): Float =
    if (motion.closing) 1f - phase(1f - motion.t, 0f, EdgeOff) else chromeAlpha(motion)

/** The deck, landed, overshoots a few per cent on the spring and settles. */
private fun deckBounce(motion: MemoryDeckMotion, n: Int): Float =
    if (motion.closing) 1f + LandOvershoot * landBounce(phase(1f - motion.t, foldLandsAt(n, motion.position) - 0.04f, 0.4f)) else 1f

/** One of the open month's cards at one moment of the flight: see [cardPose]. */
private data class CardPose(
    val x: Dp,
    val y: Dp,
    val w: Dp,
    val h: Dp,
    val corner: Dp,
    val alpha: Float,
    /** The share of its turn in the resting deck it has. */
    val turned: Float,
    val veil: Float,
    /** The deck's face, not the stream's. */
    val small: Boolean,
    /** How much of the deck's face is there: over the stream's just before [FaceSwapAt], folding on a wide page. */
    val portrait: Float,
    /** Settled in the stream and well off screen: not drawn. */
    val culled: Boolean,
)

/**
 * The open month's cards in flight between the deck (t 0) and the stream (t 1): the deck lifts first, then
 * each card fans down to its place in the stream a beat after the one above it. A card in flight is one frame
 * whose width, height and corners move from the deck card's to the stream card's; inside it is one face, the small
 * one near the deck and the full one from [FaceSwapAt] on, scaled to fill the frame (on Medium the portrait face
 * opens into the card on its side, cover into cover).
 */
@Composable
private fun OpenDeck(
    m: Month,
    deck: MemoryCardSet,
    l: DeckLayout,
    motion: () -> MemoryDeckMotion,
    dark: Boolean,
    width: Dp,
    height: Dp,
    topInset: Dp,
    tint: CardColors,
    actions: MemoryDecksActions?,
) {
    val n = m.cards.size
    val closing by remember(motion) { derivedStateOf { motion().closing } }
    // settled, each card in reach speaks for itself: what it is, where it is in the deck, open it or fold the deck
    val settled by remember(motion) { derivedStateOf { motion().t >= 1f && !motion().closing } }
    Box(Modifier.fillMaxSize()) {
        // the deck's colour grows out of the deck's own bounds until it is the whole page: a flat fill
        val filled by remember(motion, n) { derivedStateOf { fillGrow(motion(), n) > 0f } }
        if (filled) {
            Box(
                Modifier
                    .zIndex(-100f)
                    .bounds(above = topInset) {
                        val grow = fillGrow(motion(), n)
                        val pad = 10.dp * grow
                        dpRect(
                            x = lerp(m.x - pad, 0.dp, grow),
                            y = lerp(m.y - pad, -topInset, grow),
                            w = lerp(l.cw + pad * 2, width, grow),
                            h = lerp(l.deckHeight(n) + pad * 2, height + topInset, grow),
                        )
                    }
                    .graphicsLayer {
                        val grow = fillGrow(motion(), n)
                        // it comes in (and goes) as a fade at the deck's size, never a pop; going, it is gone with
                        // the last cards, not left standing around them
                        alpha = clamp01(grow * if (motion().closing) grow else 12f)
                        clip = true
                        shape = ContinuousRoundedCornerShape(lerp(l.compact.corner, 0.dp, grow))
                    }
                    .background(tint.page),
            )
        }
        // the stream meets the bar at the app's scroll edge, as the list does (no band of page colour over the card
        // before). Only once the stream is up: the edge comes in with the bar. As the fold starts it runs up off the page
        // over [EdgeOff] (the bar it runs under goes with it, or it would stop there), ahead of the cards that fly in
        // from above: at once, a card pulled up under the bar would jump over the month in one frame; any later, it
        // would cut the ones in flight.
        val stepPx = with(LocalDensity.current) { (l.fh + l.gap).toPx() }
        val edgePx = with(LocalDensity.current) { SeamDissolveTokens.RevealDistance.toPx() }
        val inset by remember(motion, l) {
            derivedStateOf { if (motion().closing) listBarHeight(l) * edgeShare(motion()) else listBarHeight(l) }
        }
        Box(
            Modifier
                .fillMaxSize()
                .seamDissolveViewport(top = SeamTop.Chrome, topInset = inset) {
                    val now = motion()
                    (now.position.coerceAtLeast(0f) * stepPx).coerceAtMost(edgePx) * edgeShare(now)
                },
        ) {
            for (k in n - 1 downTo 0) {
                FlightCard(m, k, deck, l, motion, dark, tint, actions.takeIf { settled })
            }
        }
        val chrome by remember(motion) { derivedStateOf { chromeAlpha(motion()) > 0f } }
        if (chrome) {
            val alpha = { chromeAlpha(motion()) }
            // folding, the bar fades under the cards (never over them: they would look cut at the top)
            OpenBar(m, l, tint, alpha, z = if (closing) -50f else 30f, onBack = actions?.fold?.takeIf { !closing })
            PageRail(m, l, tint, { motion().position }, alpha, z = if (closing) -50f else 30f, width = width)
            // the hint is the gesture's; the fold is each card's action and the bar's back button
            Box(Modifier.clearAndSetSemantics {}) { EndHint(m, l, tint, motion, alpha, width) }
        }
    }
}

/** The [k]-th card of the open month at [motion]: between its place in the deck and its place in the stream. */
private fun cardPose(m: Month, k: Int, l: DeckLayout, motion: MemoryDeckMotion): CardPose {
    val t = motion.t
    val p = motion.position
    val closing = motion.closing
    // folding runs on its own clock, u 0 → 1 as t falls 1 → 0
    val u = 1f - t
    val edge = if (closing) edgeShare(motion) else 1f
    // the tap: the deck rises a little on the spring, and settles back into the fan (no lift on the way back)
    val lift = if (closing) 0f else springStep(phase(t, 0f, 0.22f)) * (1f - emphasized(phase(t, 0.3f, 0.3f)))
    val bounce = deckBounce(motion, m.cards.size)
    // the deck
    val depth = min(k.toFloat(), 3.4f)
    val ds = (1f - DeckShrink * depth) * (1f + 0.05f * lift) * bounce
    val dw = l.cw * ds
    val dh = l.ch * ds
    val dx = m.x + (l.cw - dw) / 2
    val dy = m.y + l.step * depth * bounce - 14.dp * lift
    // the stream
    val d = k - p
    val ahead = max(d, 0f)
    val gone = clamp01(-d)
    // the stream shrinks the next card a little; a card leaving shrinks more and fades, unless the page shows
    // both neighbours, where the one before waits like the one after
    val ss0 = if (l.peekBoth) 1f - 0.06f * min(kotlin.math.abs(d), 1f) else 1f - 0.06f * min(ahead, 1f) - 0.1f * gone
    // back's preview: the cards around the one in view draw in toward it, never up the page
    val pose = backPose(d, motion.back, l.fh * ss0, l.gap)
    val ss = ss0 * pose.scale
    val sw = l.fw * ss
    val sh = l.fh * ss
    val sx = l.fx + (l.fw - sw) / 2
    // a card leaving the top shrinks toward its own foot
    val inStream = l.top + (l.fh + l.gap) * d - motion.pull + (if (d < 0f) l.fh - l.fh * ss0 else 0.dp) + pose.drop
    // folding, a card above the screen starts from just above it (it was out of sight either way). One whose
    // foot is under the bar goes up there with the scroll edge that hides it, and comes in whole
    val sy = when {
        !closing || d >= 0f -> inStream
        l.peekBoth -> max(inStream, -l.fh)
        else -> lerp(inStream, -sh - listBarHeight(l), gone * (1f - edge))
    }
    // fan: each card a beat after the one above; folding, the one in focus goes first and the rest a beat
    // apart by how far they are from it
    val f = if (closing) {
        // no further than the deck: the way is many times the step between two of its cards, so the spring's
        // overshoot would push the pile behind the top one (the deck as a whole has its own, [deckBounce])
        (1f - springStep(phase(u, FoldStart + FoldStagger * min(kotlin.math.abs(d), 4f), FoldCard))).coerceAtLeast(0f)
    } else {
        springStep(phase(t, 0.24f + 0.065f * min(k, 6), 0.6f))
    }
    // settled in the stream and well off screen: not drawn
    val culled = f >= 0.999f && (d < -1.5f || d > 2.5f)
    // folding a card on its side into an upright deck, it narrows first, so it is upright (and never so short
    // that the next card's title shows under it) before it lands
    val across = if (closing && l.wide) f * f else f
    val x = lerp(dx, sx, across)
    val y = lerp(dy, sy, f)
    val w = lerp(dw, sw, across)
    val h = lerp(dh, sh, f)
    val corner = lerp(l.compact.corner * ds, l.full.corner * ss, clamp01(f))
    val small = f < if (!closing && l.wide) WideOpenSwapAt else FaceSwapAt
    val portrait = when {
        small -> 1f
        closing && l.wide -> deckFaceShare(f)
        else -> 0f
    }
    // a card that has left the top fades only once it is nearly there (and is solid all the flight back)
    val alpha = when {
        l.peekBoth -> 1f
        // folding, a card that had left the top is solid again once it is off the page with the scroll edge
        closing -> if (edge > 0f) 1f - 0.85f * gone else 1f
        f >= 0.999f -> 1f - 0.85f * gone
        else -> 1f
    }
    // veiled as deep as it sits in the deck, then only as much as the stream's neighbours
    val near = if (l.peekBoth) min(kotlin.math.abs(d), 1f) else min(ahead, 1f)
    val veilDepth = lerp(depth, 0.3f * near, emphasized(f))
    return CardPose(x, y, w, h, corner, alpha, turned = 1f - clamp01(f), veil = veilDepth, small = small, portrait = portrait, culled = culled)
}

/** One card in flight. Its pose is read in the layout and draw passes; only which face it wears is composed. */
@Composable
private fun FlightCard(
    m: Month,
    k: Int,
    deck: MemoryCardSet,
    l: DeckLayout,
    motion: () -> MemoryDeckMotion,
    dark: Boolean,
    tint: CardColors,
    actions: MemoryDecksActions?,
) {
    val pose = remember(m, k, l, motion) { derivedStateOf { cardPose(m, k, l, motion()) } }
    val culled by remember(pose) { derivedStateOf { pose.value.culled } }
    if (culled) return
    val small by remember(pose) { derivedStateOf { pose.value.small } }
    val portrait by remember(pose) { derivedStateOf { pose.value.portrait > 0f } }
    val memory = m.cards[k]
    val colors = cardColors(deck.art(memory).palette, dark)
    val description = cardDescription(memory, deck)
    val where = stringResource(R.string.memory_decks_card_position, k + 1, m.cards.size)
    val foldLabel = stringResource(R.string.memory_decks_fold)
    val openLabel = stringResource(R.string.memory_decks_open_album)
    Box(
        Modifier
            .zIndex(-k.toFloat())
            .bounds { pose.value.run { dpRect(x, y, w, h) } }
            .then(
                if (actions != null) {
                    Modifier.clearAndSetSemantics {
                        contentDescription = description
                        stateDescription = where
                        onClick(label = openLabel) {
                            actions.openCard(memory)
                            true
                        }
                        customActions = listOf(
                            CustomAccessibilityAction(foldLabel) {
                                actions.fold()
                                true
                            },
                        )
                    }
                } else {
                    Modifier.clearAndSetSemantics {}
                },
            )
            .seamDissolve()
            .graphicsLayer {
                val now = pose.value
                alpha = now.alpha
                clip = true
                shape = ContinuousRoundedCornerShape(now.corner)
                // it takes on its turn in the deck as it gathers (about its top centre, as the deck's)
                rotationZ = deckTilt(k) * now.turned
                transformOrigin = TransformOrigin(0.5f, 0f)
            },
    ) {
        val veil = { pose.value.veil }
        if (!small) {
            FaceIn(l.fw, l.fh, pose, middle = if (l.wide) l.fh else l.fw) {
                MemoryStreamCard(memory, deck, streamColors(memory, colors), l.full, l.fw, l.fh, l.wide)
                DeckVeil(veil, colors, l.full, l.fw, l.fh, dark, tint.page)
            }
        }
        if (portrait) {
            FaceIn(l.cw, l.ch, pose, alpha = { pose.value.portrait }) {
                MemoryPortraitCard(memory, deck, colors, l.compact, l.cw, l.ch, foot = false)
                DeckVeil(veil, colors, l.compact, l.cw, l.ch, dark, MaterialTheme.colorScheme.surface)
            }
        }
    }
}

/**
 * A face laid out at its own size ([fw] × [fh]) and scaled to fill the frame of its [pose] from the top start. The
 * first [middle] of its width (the cover of a card on its side) stays centred in a frame narrower than that, as the
 * deck's cover is cropped.
 */
@Composable
private fun FaceIn(
    fw: Dp,
    fh: Dp,
    pose: State<CardPose>,
    middle: Dp = fw,
    alpha: () -> Float = { 1f },
    content: @Composable () -> Unit,
) {
    Box(
        Modifier
            .wrapContentSize(Alignment.TopStart, unbounded = true)
            .requiredSize(fw, fh)
            .graphicsLayer {
                val s = pose.value.run { max(w / fw, h / fh) }
                scaleX = s
                scaleY = s
                translationX = min(0.dp, (pose.value.w - middle * s) / 2).toPx()
                this.alpha = alpha()
                transformOrigin = TransformOrigin(0f, 0f)
            },
    ) { content() }
}

/** The open month's bar: close, the month and its count. */
@Composable
private fun OpenBar(
    m: Month,
    l: DeckLayout,
    tint: CardColors,
    alpha: () -> Float,
    z: Float,
    onBack: (() -> Unit)?,
) {
    // see-through: the stream meets it at the scroll edge (OpenDeck), not under a band of the stage's colour
    Row(
        Modifier
            .zIndex(z + 1f)
            .fillMaxWidth()
            .graphicsLayer { this.alpha = alpha() }
            .padding(start = 12.dp, end = 24.dp, top = if (l.wide) 28.dp else 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BackButton(onBack = onBack, containerColor = tint.card, contentColor = tint.text)
        Spacer(Modifier.width(8.dp))
        Text(
            text = m.label,
            style = style(GoogleSansFlex, FontWeight.SemiBold, if (l.wide) 26f else 22f, 1.2f, -0.2f),
            color = tint.text,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = pluralStringResource(R.plurals.memory_decks_cards, m.cards.size, m.cards.size),
            style = style(GoogleSansFlex, FontWeight.Medium, if (l.wide) 15f else 13f, 1.2f),
            color = tint.ink.copy(alpha = 0.72f),
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * Where the stream is in the open month: a dot per card down the page's end edge, centred on the card in focus,
 * the one in view drawn long. The stream runs down the page, so its marker does too (owner 2026-12-19: not a row
 * in the bar's corner). A long month packs its dots closer so the rail stays within the card's height.
 */
@Composable
private fun PageRail(m: Month, l: DeckLayout, tint: CardColors, position: () -> Float, alpha: () -> Float, z: Float, width: Dp) {
    val n = m.cards.size
    if (n < 2) return
    // a dot and the gap after it; the one in view is two units longer
    val unit = min(RailUnit, (l.fh - RailUnit * 2) / (n + 1))
    val dot = unit / 2
    val length = dot * n + dot * (n - 1) + unit * 2
    // in the margin beside the card, at most [RailInset] from the page's edge
    val margin = width - (l.fx + l.fw)
    val x = width - min(margin / 2, RailInset) - dot / 2
    val y = l.top + l.fh / 2 - length / 2
    val muted = tint.muted.copy(alpha = 0.55f)
    // drawn, not composed: the stream's position moves with every frame of a drag. At rest each dot is whole pixels.
    Box(
        Modifier
            .zIndex(z)
            .offset(x = x, y = y)
            .graphicsLayer { this.alpha = alpha() }
            .size(width = dot, height = length)
            .drawBehind {
                val short = dot.roundToPx().toFloat()
                val long = (dot + unit * 2).roundToPx().toFloat()
                val at = position()
                var top = 0f
                for (i in 0 until n) {
                    val near = clamp01(1f - kotlin.math.abs(i - at))
                    val tall = lerp(short, long, near)
                    drawRoundRect(
                        color = lerp(muted, tint.ink, near),
                        topLeft = Offset(0f, top),
                        size = Size(short, tall),
                        cornerRadius = CornerRadius(short / 2),
                    )
                    top += tall + short
                }
            }
            .clearAndSetSemantics {},
    )
}

/** The rail's dot plus the gap after it, for a month that fits; a longer one packs them closer. */
private val RailUnit = 12.dp

/** How far the rail sits in from the page's end edge, at most (a phone's margin is narrower: it centres in it). */
private val RailInset = 24.dp

/**
 * Under the month's last card: the way back to the list. Pulled past [CollapseAt] it turns solid and says
 * let go: the fill changes over on the fast effects spring, and on the same value the words go and the others come,
 * one after the other in their own colour, so two lines never lie on each other.
 */
@Composable
private fun EndHint(m: Month, l: DeckLayout, tint: CardColors, motion: () -> MemoryDeckMotion, alpha: () -> Float, width: Dp) {
    val last = m.cards.lastIndex
    // the stream and the pull move with every frame of a drag: only what turns on or off here is composed
    val near by remember(motion, last) { derivedStateOf { endShare(motion(), last) > 0f } }
    if (near) EndHintPill(last, l, tint, motion, alpha, width)
}

/** How near the month's [last] card is: 0 a card or more away, 1 in view. */
private fun endShare(motion: MemoryDeckMotion, last: Int): Float = clamp01(1f - (last - motion.position))

@Composable
private fun EndHintPill(last: Int, l: DeckLayout, tint: CardColors, motion: () -> MemoryDeckMotion, alpha: () -> Float, width: Dp) {
    val isArmed by remember(motion) { derivedStateOf { motion().pull >= CollapseAt } }
    val armed = animateFloatAsState(if (isArmed) 1f else 0f, YoinMotion.fastEffectsSpec(), label = "fold hint")
    // it grows with the pull (1 → 1.12 by the arm point, a rubber band past it), smoothed on the fast spatial spring;
    // let go short of the arm point, the pull springs back and so does it
    val growSpec by rememberUpdatedState(YoinMotion.fastSpatialSpec<Float>())
    val grown = remember { Animatable(hintScale(Snapshot.withoutReadObservation { motion().pull })) }
    LaunchedEffect(motion) {
        // launched, not cancelled first: each new size takes over at the speed of the one before
        snapshotFlow { hintScale(motion().pull) }.collect { size ->
            launch { if (size != grown.targetValue) grown.animateTo(size, growSpec) }
        }
    }
    // arming, a pop: a kick on a loose spatial spring (damping .6) that overshoots and settles
    val pop = remember { Animatable(0f) }
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    LaunchedEffect(isArmed) {
        if (isArmed && !motion().closing && !reduced) {
            pop.snapTo(0f)
            pop.animateTo(0f, YoinMotion.memoryFoldHintPopSpring(), initialVelocity = 1.4f)
        }
    }
    val turned by remember { derivedStateOf { armed.value >= 0.5f } }
    val pulling = { clamp01(1f - 2f * armed.value) }
    val letGo = { clamp01(2f * armed.value - 1f) }
    Box(
        Modifier
            .zIndex(5f)
            .offset {
                val now = motion()
                val under = l.fh + (if (l.wide) 28.dp else 22.dp)
                val y = l.top + (l.fh + l.gap) * (last - now.position) + under - now.pull * 0.6f
                IntOffset(0, y.roundToPx())
            }
            .width(width),
        contentAlignment = Alignment.TopCenter,
    ) {
        Row(
            Modifier
                .graphicsLayer {
                    val s = grown.value * (1f + pop.value)
                    scaleX = s
                    scaleY = s
                    // on the pill's own layer: a fading box around it would cut the grown pill at its edges
                    this.alpha = alpha() * endShare(motion(), last)
                }
                .drawBehind {
                    drawRoundRect(lerp(tint.card, tint.ink, armed.value), cornerRadius = CornerRadius(size.minDimension / 2))
                }
                .padding(start = 14.dp, end = 18.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                YoinSymbols.UnfoldLess,
                contentDescription = null,
                tint = if (turned) tint.card else tint.text,
                modifier = Modifier.size(22.dp).graphicsLayer { this.alpha = pulling() + letGo() },
            )
            val words = style(GoogleSansFlex, FontWeight.SemiBold, if (l.wide) 15f else 14f, 1.2f)
            // both lines are laid out, so the pill keeps the longer one's width while they change
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.memory_decks_keep_pulling),
                    style = words,
                    color = tint.text,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.graphicsLayer { this.alpha = pulling() },
                )
                Text(
                    text = stringResource(R.string.memory_decks_let_go),
                    style = words,
                    color = tint.card,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.graphicsLayer { this.alpha = letGo() },
                )
            }
        }
    }
}

internal val CollapseAt = 56.dp

/** Back's preview at its fullest: the cards before and after the one in view scale to 1 − this. */
internal const val BackNeighbourShrink = 0.16f

/** ... and the one in view, a hair (about its foot, so it only gives downward). */
internal const val BackFocusShrink = 0.03f

/** How much of the gap to the card in view a card above it closes. */
internal const val BackGapClose = 0.75f

/** A stream card's pose under back's preview: its scale, and how far it moves down. */
internal data class BackPose(val scale: Float, val drop: Dp)

/**
 * Back's preview ([MemoryDeckMotion.back] = [back], 0..1) for a stream card [d] cards from the one in view, whose
 * height in the stream is [h] and whose gap to the next is [gap]. The one in view shrinks a hair about its foot;
 * the cards after it shrink about their top (toward it) and stay where they start; the cards before it shrink
 * about their foot and come down to close most of the gap. Nothing moves up the page: [BackPose.drop] is never
 * negative, and a card's top only goes up where it shrinks below a card that stays.
 */
internal fun backPose(d: Float, back: Float, h: Dp, gap: Dp): BackPose {
    val b = clamp01(back)
    if (b == 0f) return BackPose(1f, 0.dp)
    val near = min(kotlin.math.abs(d), 1f)
    val shrink = b * lerp(BackFocusShrink, BackNeighbourShrink, near)
    // what goes from the height: taken off the top for the card in view and those before it (their foot stays),
    // off the foot for those after it (their top stays); between the two, a mix
    val footPivot = if (d <= 0f) 1f else clamp01(1f - d)
    val fromTop = h * shrink * footPivot
    // the cards before come down onto the one in view, which itself sinks a hair
    val above = if (d < 0f) (gap * BackGapClose + h * BackFocusShrink) * b * near else 0.dp
    return BackPose(1f - shrink, fromTop + above)
}

/** The hint's size for a pull: 1 at rest, 1.12 at [CollapseAt] (eased in), then a rubber band toward 1.18. */
internal fun hintScale(pull: Dp): Float {
    val x = pull / CollapseAt
    return if (x <= 1f) {
        1f + 0.12f * (1f - (1f - x.coerceAtLeast(0f)) * (1f - x.coerceAtLeast(0f)))
    } else {
        1.12f + 0.06f * (1f - kotlin.math.exp(-(x - 1f) * 1.2f))
    }
}

/** The bar's back arrow: a real button when it does something, else its face alone (the review renders). */
@Composable
private fun BackButton(onBack: (() -> Unit)?, containerColor: Color, contentColor: Color, modifier: Modifier = Modifier) {
    if (onBack != null) {
        DetailBackButton(onClick = onBack, containerColor = containerColor, contentColor = contentColor, modifier = modifier)
    } else {
        DetailBackButtonFace(containerColor = containerColor, contentColor = contentColor)
    }
}
