package com.gpo.yoin.ui.nowplaying

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import com.gpo.yoin.R
import com.gpo.yoin.ui.component.pointerPressPreview
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import kotlinx.coroutines.delay

/*
 * The spine laid flat (owner 2026-12-06, YOI-5: 「这个只有一行显示的应该是和书脊一样的啊…就是那个轮播的」):
 * where the two-column player's resting About / Notes has room for one line only, it is the spine's
 * facts on one line, one at a time, instead of the text tabs. Same facts in the same order, the same
 * dwell and landing, the label quiet and the value in the line's ink; a long value ends in an ellipsis
 * (the line is wide, it doesn't pan). A tap opens About, as the About tab did.
 */

/** What the two-column player's resting About / Notes slot shows. */
internal enum class ShelfSlot {
    /**
     * Room for one line and no facts (the song's About not parsed): a faint hint that fades in once per
     * open while the user is idle, a tap opening About / Notes (51, YOI-146 — no About / Note tab row).
     */
    Hint,

    /** Room for one line and the spine has facts: the facts on one line, one at a time. */
    Ticker,

    /** Room for the block: the text tabs over the swipeable resting pages. */
    Block,
}

/**
 * The slot for the budget's [shelf] (null: no shelf, About and Notes stay tabs beside the lyrics) given
 * the facts the ticker would show ([tickerItems]).
 */
internal fun shelfSlot(shelf: DualPaneShelf?, tickerItems: List<SpineItem>): ShelfSlot? = when {
    shelf == null -> null
    !shelf.oneLine -> ShelfSlot.Block
    tickerItems.isNotEmpty() -> ShelfSlot.Ticker
    else -> ShelfSlot.Hint
}

/**
 * What the two-column player's resting About / Notes slot needs from its host (YOI-146): the About
 * hint's song in this open ([hintShownFor], null while it hasn't shown), [claimHint], which takes this
 * open's single showing for a song (false once taken), and [onAboutAtRest], told while the slot shows
 * the song's About at rest so it is loaded as it would be for the About page.
 */
@Immutable
class NowPlayingShelf(
    val hintShownFor: String?,
    val claimHint: (songId: String) -> Boolean,
    val onAboutAtRest: (shown: Boolean) -> Unit = {},
)

/** How long the player sits without a touch before the About hint fades in. */
internal const val ShelfHintIdleMs = 3_000L

/** Whether the About hint may start its idle count: the one-line slot has no facts and nothing else is up. */
internal fun shelfHintEligible(slot: ShelfSlot?, shelf: NowPlayingShelf?, resting: Boolean): Boolean =
    slot == ShelfSlot.Hint && shelf != null && shelf.hintShownFor == null && resting

/** The spine's facts the ticker shows: its labelled lines (the album · artist · title fallback isn't a fact). */
internal fun tickerItems(spineItems: List<SpineItem>): List<SpineItem> = spineItems.filter { it.label.isNotEmpty() }

/**
 * The fact the ticker shows at its [raw] step over [size] facts: the step's own, unless the spine beside
 * the cover shows that one now ([spineCurrent]), then the one after it.
 */
internal fun tickerIndex(raw: Int, size: Int, spineCurrent: Int?): Int {
    val index = raw.mod(size)
    return if (spineCurrent != null && size > 1 && index == spineCurrent.mod(size)) (index + 1).mod(size) else index
}

/**
 * How long the ticker holds a fact: the spine's dwell, twice that with reduced motion (and no landing).
 * Beside the spine the first one holds half as long, so the two never turn at once.
 */
internal fun tickerDwellMs(reduced: Boolean, first: Boolean, besideSpine: Boolean): Long {
    val dwell = if (reduced) SpineDwellMs * 2 else SpineDwellMs
    return if (first && besideSpine) dwell / 2 else dwell
}

/**
 * The spine's [items] on one line, one at a time; [songKey] restarts it at the first. [besideSpine]: the
 * spine shows next to the cover too, [spineCurrent] reads the fact it shows now (null when it doesn't); the
 * ticker starts one fact ahead, half a dwell out of step, and never shows the spine's fact. A tap, or
 * TalkBack's action, calls [onOpen].
 */
@Composable
internal fun NowPlayingSpineTicker(
    items: List<SpineItem>,
    songKey: String,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    besideSpine: Boolean = false,
    spineCurrent: () -> Int? = { null },
) {
    if (items.isEmpty()) return
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val start = if (besideSpine && items.size > 2) 1 else 0
    var raw by remember(songKey, besideSpine) { mutableIntStateOf(start) }
    LaunchedEffect(songKey, raw, items.size, reduced, besideSpine) {
        if (items.size < 2) return@LaunchedEffect
        delay(tickerDwellMs(reduced, first = raw == start, besideSpine = besideSpine))
        raw += 1
    }
    // Read here, so only the line recomposes as the spine turns.
    val shown = tickerIndex(raw, items.size, spineCurrent())
    val item = items[shown]
    val openLabel = stringResource(R.string.np_ticker_open_about)
    val description = if (item.label.isEmpty()) item.value else "${item.label}, ${item.value}"
    val interaction = remember { MutableInteractionSource() }
    val inkSpot = rememberInkSpot()
    val restingInk = rememberRestingInk(inkSpot, MaterialTheme.colorScheme.onSurfaceVariant)
    Box(
        modifier = modifier
            .testTag(SpineTickerTag)
            .inkSpot(inkSpot, LocalRestingInk.current)
            // TalkBack reads the fact now on screen and offers one action: open About.
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick(label = openLabel) {
                    onOpen()
                    true
                }
            }
            .pointerPressPreview(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onOpen),
        contentAlignment = Alignment.CenterStart,
    ) {
        AnimatedContent(
            targetState = TickerFrame(songKey, shown, item),
            contentKey = { it.songKey to it.index },
            transitionSpec = {
                if (reduced) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    oneLineLyricLanding() using SizeTransform(clip = false)
                }
            },
            contentAlignment = Alignment.CenterStart,
            label = "nowPlayingSpineTicker",
            modifier = Modifier.fillMaxWidth(),
        ) { frame ->
            TickerLine(frame.item, restingInk)
        }
    }
}

private data class TickerFrame(val songKey: String, val index: Int, val item: SpineItem)

/** One fact, set as the spine sets it: the label quiet, two spaces, the value in the line's ink. */
@Composable
private fun TickerLine(item: SpineItem, restingInk: Color) {
    // over Focus's pool the pool's own tone, continuous with the stage like the title's (YOI-47)
    val ink = rememberFocusTextColor(restingInk, dim = true)
    val text = remember(item, ink) {
        buildAnnotatedString {
            if (item.label.isNotEmpty()) {
                withStyle(SpanStyle(color = ink.copy(alpha = 0.6f), fontWeight = FontWeight.Normal)) {
                    append(item.label)
                }
                append("  ")
            }
            append(item.value)
        }
    }
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = ink,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Test tag of the one-line ticker. */
internal const val SpineTickerTag = "np_spine_ticker"

