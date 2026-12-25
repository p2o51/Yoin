@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.library

import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.snap
import com.gpo.yoin.ui.component.growsWithRoom
import com.gpo.yoin.ui.component.handPointer
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveSegmentRow
import com.gpo.yoin.ui.component.elasticPress
import com.gpo.yoin.ui.component.measuresRoom
import com.gpo.yoin.ui.component.rememberOpeningRoom
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.inbox.InboxChip
import com.gpo.yoin.ui.inbox.LocalInboxStage
import com.gpo.yoin.ui.inbox.inboxShelf
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.tips.LocalDemoChipRow
import com.gpo.yoin.ui.tips.demoTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch

/** Space between the ✕ and the first chip: the chips' own gap. */
private val ClearChipGap = 8.dp

/** The chips' height ([LibraryTabChip]): the ✕ matches it. */
private val ChipHeight = LibraryTabChipHeight

/**
 * How far clear of the row's ends a chip just turned on comes to rest: past the row's scroll-aware edge fade
 * (24dp), so it lands readable.
 */
private val ChipRevealMargin = 24.dp

/**
 * The Inbox's chip in Library's row (docs/design.md › Inbox): on or off, whether the Inbox is full (its red
 * mark, which opens the capacity page), what turning it on or off does, and its kinds ([parts], YOI-92) while it
 * holds more than one.
 */
@androidx.compose.runtime.Immutable
class LibraryInboxChip(
    val selected: Boolean,
    val full: Boolean,
    val onSelectedChange: (Boolean) -> Unit,
    val onFullClick: () -> Unit,
    val parts: LibraryTabParts? = null,
)

/**
 * The Blend chip in Library's row (YOI-137): present only when Labs Blend is enabled. It turns on
 * [LibraryTab.Blends], a view of the collection as the other chips' are.
 */
@androidx.compose.runtime.Immutable
class LibraryBlendChip(
    val selected: Boolean,
    val onSelectedChange: (Boolean) -> Unit,
)

/**
 * Library's tab row, after Spotify's Your Library: one chip per view, and none on is All, the resting view. With
 * a chip on, a ✕ unfolds in front of the row and turns it off again ([onClear] first, so the view's own sub-view
 * goes back to All too); so does tapping the chip that is on. The ✕ stays put while the chips scroll, so All is
 * always one tap away.
 *
 * Both of Library's levels sit in this one row (YOI-92): the chip on that has sub-views of its own ([parts] —
 * Playlists' All | By You, Albums' kinds, Favorites' groups, the Inbox's kinds) grows into a split pill holding
 * them ([LibraryTabChip]). The pill comes into view as it grows, its start clear of the ✕ and the fades; one wider
 * than the row (a phone's Inbox) lands with its start in view, and the row, not the pill, scrolls on to the rest:
 * a part picked brings itself whole into view.
 *
 * A chip turned on comes into view the same way: the ✕ unfolding in front of the row narrows it and slides every
 * chip over by its width, which would push a chip at the row's end out of sight (a phone's Favorites), and a chip
 * turned on while the row was scrolled could stay half under the pinned ✕.
 *
 * The chip on leads the row, right after the ✕ (YOI-146, owner: the ✕ over the start fade of a half-hidden chip
 * read badly): it slides to the front as it turns on and back to its place as it turns off, the others keeping
 * their order after it, so at rest nothing sits under the ✕ and the start fade (which only shows once the row is
 * scrolled) never cuts into the chip on.
 *
 * Library is a root section: none of this touches system back, which still leaves the app from any chip.
 *
 * @param horizontalPadding the page margin the row's ends keep while resting.
 */
@Composable
internal fun LibraryFilterRow(
    tabs: List<LibraryTab>,
    selectedTab: LibraryTab,
    label: (LibraryTab) -> String,
    onTabSelected: (LibraryTab) -> Unit,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 16.dp,
    parts: (LibraryTab) -> LibraryTabParts? = { null },
    onClear: () -> Unit = {},
    inbox: LibraryInboxChip? = null,
    blend: LibraryBlendChip? = null,
) {
    val chips = remember(tabs) { tabs.filter { it != LibraryTab.All } }
    // The Inbox chip is a view of its own: the regular view chips read off, the ✕ turns it off.
    val inboxOn = inbox?.selected == true
    val blendOn = !inboxOn && blend?.selected == true
    val filtered = selectedTab != LibraryTab.All || inboxOn || blendOn
    val onEntry = when {
        inboxOn -> RowEntryInbox
        blendOn -> RowEntryBlend
        selectedTab != LibraryTab.All -> selectedTab.name
        else -> null
    }
    val haptics = rememberYoinHaptics()
    // The ✕ brings its own page margin; the chips' inset gives way to the gap
    // after it, so the first chip slides over by the ✕'s width and no more.
    // The ✕'s own state and the row's width, for the reveals: from All the ✕
    // unfolds in front of the row while the chip on grows, narrowing the row
    // under it. Only the reveals read them, so a frame of the unfold
    // recomposes nothing.
    val clearChipVisibility = remember { MutableTransitionState(filtered) }
    clearChipVisibility.targetState = filtered
    // Reduced motion: the ✕ has its room at once and fades in; going, it and its room are gone at once.
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val cleared = if (reduced && clearChipVisibility.currentState) false else !filtered
    val chipsStartTarget = if (cleared) horizontalPadding else ClearChipGap
    val chipsStartSprung by animateDpAsState(
        targetValue = chipsStartTarget,
        animationSpec = if (reduced) snap() else YoinMotion.spatialSpring(),
    )
    val chipsStart = if (reduced) chipsStartTarget else chipsStartSprung
    val clearRoom = rememberOpeningRoom()
    var rowWidth by remember { mutableIntStateOf(0) }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AnimatedVisibility(
            visibleState = clearChipVisibility,
            modifier = Modifier.measuresRoom(clearRoom),
            enter = if (reduced) {
                YoinMotion.fadeIn(role = YoinMotionRole.Standard)
            } else {
                YoinMotion.expandHorizontally(role = YoinMotionRole.Standard, expandFrom = Alignment.Start) +
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard)
            },
            exit = if (reduced) {
                ExitTransition.None
            } else {
                YoinMotion.shrinkHorizontally(role = YoinMotionRole.Standard, shrinkTowards = Alignment.Start) +
                    YoinMotion.fadeOut(role = YoinMotionRole.Standard)
            },
        ) {
            LibraryClearFilterChip(
                onClick = {
                    haptics.performTick()
                    onClear()
                    if (inboxOn) inbox?.onSelectedChange?.invoke(false)
                    onTabSelected(LibraryTab.All)
                },
                modifier = Modifier
                    // As large as its room: the room's edge never cuts the circle.
                    .growsWithRoom(clearRoom)
                    .padding(start = horizontalPadding)
                    .demoTarget("libraryClearChip")
            )
        }
        ExpressiveSegmentRow(
            modifier = Modifier
                .weight(1f)
                .onSizeChanged { rowWidth = it.width }
                .selectableGroup(),
            contentPadding = PaddingValues(start = chipsStart, end = horizontalPadding),
            scrollState = LocalDemoChipRow.current ?: rememberScrollState(),
        ) {
            // The chip on leads the row, right after the ✕ (YOI-146): it never sits half under the ✕ behind
            // the row's start fade; the rest keep their order after it. It slides there, and back, on the
            // spatial spring ([slideOnReorder]).
            val order = remember(chips, inbox != null, blend != null, onEntry) {
                val all = buildList {
                    if (inbox != null) add(RowEntryInbox)
                    chips.forEach { add(it.name) }
                    // Beside the playlists it is made like (YOI-162).
                    if (blend != null) add(indexOf(LibraryTab.Playlists.name).takeIf { it >= 0 }?.plus(1) ?: if (inbox != null) 1 else 0, RowEntryBlend)
                }
                if (onEntry != null && onEntry in all) listOf(onEntry) + (all - onEntry) else all
            }
            // A cover added from the Inbox flies into its category's chip, which hops as it takes it.
            val stage = LocalInboxStage.current
            order.forEach { entry ->
                key(entry) {
                    val slide = Modifier.slideOnReorder(onEntry, leading = entry == onEntry).inboxShelf(stage, entry)
                    when (entry) {
                        // The Inbox first at rest: the one view with something to do (docs/design.md › Inbox).
                        RowEntryInbox -> if (inbox != null) {
                            val partsVisibility = remember { MutableTransitionState(inboxOn && inbox.parts != null) }
                            val reveal = if (inboxOn) {
                                rememberRevealOnArrival(
                                    arriving = { !clearChipVisibility.isIdle || !partsVisibility.isIdle },
                                    rowWidth = { rowWidth }
                                )
                            } else {
                                Modifier
                            }
                            InboxChip(
                                selected = inboxOn,
                                full = inbox.full,
                                onClick = {
                                    haptics.performTick()
                                    if (!inboxOn && selectedTab != LibraryTab.All) onTabSelected(LibraryTab.All)
                                    inbox.onSelectedChange(!inboxOn)
                                },
                                onFullClick = {
                                    haptics.performContextClick()
                                    inbox.onFullClick()
                                },
                                parts = inbox.parts,
                                partsVisibility = partsVisibility,
                                modifier = slide.then(reveal).demoTarget("libraryChip-Inbox")
                            )
                        }
                        RowEntryBlend -> if (blend != null) {
                            val reveal = if (blendOn) {
                                rememberRevealOnArrival(
                                    arriving = { !clearChipVisibility.isIdle },
                                    rowWidth = { rowWidth },
                                )
                            } else {
                                Modifier
                            }
                            LibraryTabChip(
                                label = stringResource(R.string.blend_tab),
                                selected = blendOn,
                                onClick = {
                                    haptics.performTick()
                                    if (!blendOn && inboxOn) inbox?.onSelectedChange?.invoke(false)
                                    blend.onSelectedChange(!blendOn)
                                },
                                modifier = slide.then(reveal).demoTarget("libraryChip-Blend"),
                            )
                        }
                        else -> {
                            val tab = chips.first { it.name == entry }
                            // All is no chip, so with All on none of them is selected; nor with Inbox or Blend on.
                            val selected = tab == selectedTab && !inboxOn && !blendOn
                            val tabParts = parts(tab)
                            val partsVisibility = remember { MutableTransitionState(selected && tabParts != null) }
                            // The chip on comes into view as it turns on (a fresh reveal each time), following the
                            // row while the ✕ unfolds and the pill grows.
                            val reveal = if (selected) {
                                rememberRevealOnArrival(
                                    arriving = { !clearChipVisibility.isIdle || !partsVisibility.isIdle },
                                    rowWidth = { rowWidth }
                                )
                            } else {
                                Modifier
                            }
                            LibraryTabChip(
                                label = label(tab),
                                selected = selected,
                                onClick = {
                                    haptics.performTick()
                                    if (inboxOn) inbox?.onSelectedChange?.invoke(false)
                                    onTabSelected(if (selected) LibraryTab.All else tab)
                                },
                                parts = tabParts,
                                partsVisibility = partsVisibility,
                                glow = { stage?.shelf(entry)?.hop?.value ?: 0f },
                                modifier = slide.then(reveal).demoTarget("libraryChip-${tab.name}")
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The row's own entries beside the views ([LibraryTab.name]s): the Inbox's and Blend's chips. */
private const val RowEntryInbox = "inbox"
private const val RowEntryBlend = "blend"

/**
 * Slides a chip from where it stood to where the row now puts it when the chip on changes ([onEntry]) and the
 * row reorders: the jump is played back from the old place to the new on the spatial spring (FLIP), drawn only
 * (the chip's layout, its reveal and its taps are at the new place at once). Any other move — the ✕ unfolding,
 * a pill growing before it — it follows as it happens. The chip [leading] the row draws over the ones it passes.
 * Reduced motion: it just moves.
 */
@Composable
private fun Modifier.slideOnReorder(onEntry: String?, leading: Boolean): Modifier {
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val spec = YoinMotion.spatialSpring<Float>()
    val scope = rememberCoroutineScope()
    val holder = remember { ReorderHolder(onEntry) }
    // The row reorders in the layout that follows this composition (side effects run before it). A chip the
    // reorder left where it was may not be placed again, so the jump is only looked for on those first frames.
    SideEffect {
        if (holder.onEntry != onEntry) {
            holder.onEntry = onEntry
            holder.reordering = !reduced
        }
    }
    LaunchedEffect(onEntry) {
        withFrameNanos { }
        withFrameNanos { }
        holder.reordering = false
    }
    return this
        .zIndex(if (leading) 1f else 0f)
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            // The shell looks ahead for its shared covers: there a split pill already stands unfolded, and a jump
            // taken from that pass threw every chip after it aside by the pill's whole width.
            val ahead = isLookingAhead
            layout(placeable.width, placeable.height) {
                val x = if (ahead) null else coordinates?.positionInParent()?.x
                if (x != null) {
                    val last = holder.x
                    holder.x = x
                    if (holder.reordering && last != null && last != x) {
                        holder.reordering = false
                        // Drawn where it stood on this very frame, then let go toward its new place.
                        val from = holder.offset.floatValue + last - x
                        holder.offset.floatValue = from
                        holder.slide?.cancel()
                        holder.slide = scope.launch {
                            animate(from, 0f, animationSpec = spec) { value, _ -> holder.offset.floatValue = value }
                        }
                    }
                }
                placeable.placeWithLayer(0, 0) { translationX = holder.offset.floatValue }
            }
        }
}

/**
 * Where a chip was last placed, the chip on it was placed for, whether the row is reordering around it now, and
 * the slide playing back its jump.
 */
private class ReorderHolder(var onEntry: String?) {
    var x: Float? = null
    var reordering = false
    val offset = mutableFloatStateOf(0f)
    var slide: Job? = null
}

/** What a reveal asks again on: the chip's size, the row's width, and whether it is still arriving. */
private data class RevealFrame(val chip: IntSize, val rowWidth: Int, val arriving: Boolean)

/**
 * Scrolls the chip it is on into the row's view as it arrives, [ChipRevealMargin]
 * clear of either end, with as much of the [leadingPx] before it as the row
 * has room for (By You brings Playlists along). It asks for the chip's final
 * bounds: an unfolding chip measures full size while it unfolds, and the
 * chips after it give the row room to reach them, so the scroll runs
 * alongside the unfold instead of after it.
 *
 * It asks again each time the row's width changes while the chip is
 * [arriving], and once more as it lands: from All, the ✕ unfolds in front of
 * the row on the same frames and narrows it, so a chip that was in view when
 * it first asked could come to rest under the far end's fade (a Wide column
 * the detail pane narrows to 840dp). An ask that is already met returns at
 * once. Past the arrival the row is the user's: a later resize or a drag
 * never pulls the chip back.
 */
@Composable
internal fun rememberRevealOnArrival(
    arriving: () -> Boolean,
    rowWidth: () -> Int,
    leadingPx: () -> Int = { 0 }
): Modifier {
    val requester = remember { BringIntoViewRequester() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val marginPx = with(LocalDensity.current) { ChipRevealMargin.toPx() }
    val isArriving by rememberUpdatedState(arriving)
    val currentRowWidth by rememberUpdatedState(rowWidth)
    val currentLeading by rememberUpdatedState(leadingPx)
    LaunchedEffect(requester) {
        snapshotFlow { RevealFrame(size, currentRowWidth(), isArriving()) }
            .filter { it.chip.width > 0 }
            // Through the arrival, then the frame it lands on.
            .transformWhile { frame ->
                emit(frame)
                frame.arriving
            }
            .collect { frame ->
                // The row before the chip comes along only as far as the row
                // has room for it: the chip itself lands whole either way.
                val room = (frame.rowWidth - frame.chip.width - 2 * marginPx).coerceAtLeast(0f)
                val leading = currentLeading().toFloat().coerceIn(0f, room)
                // A chip wider than the row (a phone's Inbox pill) lands with its start in view.
                val end = minOf(frame.chip.width + marginPx, frame.rowWidth - marginPx)
                val clear = Rect(-(leading + marginPx), 0f, end, frame.chip.height.toFloat())
                try {
                    requester.bringIntoView(clear)
                } catch (stopped: CancellationException) {
                    // A drag on the row, or a row with no more room, ends the
                    // scroll early; the chip has unfolded all the same.
                    // Leaving composition still cancels this effect.
                    currentCoroutineContext().ensureActive()
                }
            }
    }
    return remember(requester) {
        Modifier
            .bringIntoViewRequester(requester)
            .onSizeChanged { size = it }
    }
}

@Composable
internal fun LibraryClearFilterChip(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    restContainer: Color = Color.Unspecified,
) {
    val interactionSource = remember { MutableInteractionSource() }
    FilledTonalIconButton(
        onClick = onClick,
        modifier = modifier
            .size(ChipHeight)
            .elasticPress(interactionSource)
            .handPointer(),
        interactionSource = interactionSource,
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = restContainer.takeOrElse { MaterialTheme.colorScheme.surfaceContainerHigh },
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    ) {
        Icon(
            imageVector = YoinSymbols.Close,
            contentDescription = stringResource(R.string.library_cd_clear_filter),
            modifier = Modifier.size(20.dp)
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun LibraryFilterRowPreview() {
    YoinTheme {
        var selected by remember { mutableStateOf(LibraryTab.Albums) }
        var kind by remember { mutableIntStateOf(0) }
        LibraryFilterRow(
            tabs = LibraryTab.Chips,
            selectedTab = selected,
            label = { it.name },
            onTabSelected = { selected = it },
            parts = { tab ->
                if (tab == LibraryTab.Albums) {
                    LibraryTabParts(listOf("All", "Albums", "Singles & EPs"), kind, { kind = it }, "preview")
                } else {
                    null
                }
            }
        )
    }
}
