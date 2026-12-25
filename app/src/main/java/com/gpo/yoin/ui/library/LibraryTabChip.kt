@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.elasticPress
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.matchedAmongCjk
import com.gpo.yoin.ui.tips.LocalDemoTargets
import com.gpo.yoin.ui.tips.demoTarget
import kotlinx.coroutines.launch

/** A view's chip at rest: its height, and its corners (the split pill's are full). */
internal val LibraryTabChipHeight = 44.dp
private val ChipCorner = 18.dp
private val SplitCorner = 22.dp

/** Between the split pill's edge and its parts, and between the parts. */
private val PartsInset = 6.dp
private val PartsGap = 2.dp

/** A part picked comes this far clear of the row's ends: past its scroll-aware edge fade (24dp). */
private val PartRevealMargin = 24.dp

/**
 * A view's own sub-views (YOI-92): Playlists' All | By You, Albums' kinds, Favorites' groups, the Inbox's kinds.
 * [labels] in order, [selected] the one in use, [onSelect] what picking another does. [tag] names the parts for the
 * tips' demos (`<tag>-<index>`).
 */
@Immutable
class LibraryTabParts(
    val labels: List<String>,
    val selected: Int,
    val onSelect: (Int) -> Unit,
    val tag: String,
)

/**
 * One of Library's view chips (YOI-92, owner's option 2). At rest the tonal chip; the one on takes the ink
 * (primary). The one on with [parts] grows into a split pill, its name then its parts inside — 专辑 › ✓全部 | 专辑 |
 * 单曲与 EP — each part an M3 Expressive filter chip (12dp corners that become a pill when on, a check on the one
 * in use), the one in use in the ink on the pill's primary container. The parts unfold and fold on the spatial
 * spring ([partsVisibility], which the row reads to keep the pill in view while it grows); reduced motion snaps.
 *
 * The name and the parts are each a tab to accessibility services: the name the view's (selected while it is on,
 * a tap turns it off again, as today's chips), the parts a group of their own.
 *
 * @param restContainer the chip's fill at rest where the surface under it is not Library's page (search's surface is
 *   a step brighter, so its chips are too); unspecified is Library's.
 * @param trailing drawn after the name, inside its tap area (the Inbox's full mark); [trailingShown] says whether
 *   it takes room now, for the name's end padding.
 */
@Composable
internal fun LibraryTabChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    parts: LibraryTabParts? = null,
    partsVisibility: MutableTransitionState<Boolean> = remember { MutableTransitionState(selected && parts != null) },
    trailing: (@Composable RowScope.() -> Unit)? = null,
    trailingShown: Boolean = false,
    restContainer: Color = Color.Unspecified,
    // How much of the accent's container it takes for a moment (a cover from the Inbox landing in it), 0 to 1.
    glow: () -> Float = { 0f },
) {
    val split = selected && parts != null
    partsVisibility.targetState = split
    // The parts last shown stay while they fold away.
    var shownParts by remember { mutableStateOf(parts) }
    if (parts != null) shownParts = parts
    val scheme = MaterialTheme.colorScheme
    val container by animateColorAsState(
        targetValue = when {
            split -> scheme.primaryContainer
            selected -> scheme.primary
            else -> restContainer.takeOrElse { scheme.surfaceContainerHigh }
        },
        animationSpec = YoinMotion.effectsSpring(),
        label = "libraryTabContainer",
    )
    val content by animateColorAsState(
        targetValue = when {
            split -> scheme.onPrimaryContainer
            selected -> scheme.onPrimary
            else -> scheme.onSurfaceVariant
        },
        animationSpec = YoinMotion.effectsSpring(),
        label = "libraryTabContent",
    )
    // Reduced motion: the pill takes its shape at once, in the frame its parts come in (a snap would be a frame
    // late), and keeps it until the frame they leave, one after the tap; its colours still cross-fade.
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val splitShape = split || (reduced && partsVisibility.currentState)
    val cornerTarget = if (splitShape) SplitCorner else ChipCorner
    val nameEndTarget = when {
        splitShape -> 4.dp
        trailingShown -> 8.dp
        else -> 16.dp
    }
    val corner by animateDpAsState(
        targetValue = cornerTarget,
        animationSpec = if (reduced) snap() else YoinMotion.spatialSpring(),
        label = "libraryTabCorner",
    )
    val nameEnd by animateDpAsState(
        targetValue = nameEndTarget,
        animationSpec = if (reduced) snap() else YoinMotion.spatialSpring(),
        label = "libraryTabNameEnd",
    )
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(if (reduced) cornerTarget else corner)
    Surface(
        shape = shape,
        color = lerp(container, scheme.primaryContainer, glow().coerceIn(0f, 1f)),
        contentColor = lerp(content, scheme.onPrimaryContainer, glow().coerceIn(0f, 1f)),
        // A 48dp touch target around the 44dp chip, as the buttons the chips were before.
        modifier = modifier.minimumInteractiveComponentSize().heightIn(min = LibraryTabChipHeight),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .heightIn(min = LibraryTabChipHeight)
                    .clip(shape)
                    .elasticPress(interaction)
                    .selectable(
                        selected = selected,
                        interactionSource = interaction,
                        indication = ripple(),
                        role = Role.Tab,
                        onClick = onClick,
                    )
                    .handPointer()
                    .padding(start = 16.dp, end = if (reduced) nameEndTarget else nameEnd),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    // A Latin name among CJK ones (Blend between 收件箱 and 播放列表) is set to their size by eye.
                    style = MaterialTheme.typography.labelLarge.matchedAmongCjk(label),
                    fontWeight = if (splitShape) FontWeight.SemiBold else null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                trailing?.invoke(this)
            }
            AnimatedVisibility(
                visibleState = partsVisibility,
                enter = if (reduced) {
                    EnterTransition.None
                } else {
                    YoinMotion.expandHorizontally(role = YoinMotionRole.Standard, expandFrom = Alignment.Start)
                },
                exit = if (reduced) {
                    ExitTransition.None
                } else {
                    YoinMotion.shrinkHorizontally(role = YoinMotionRole.Standard, shrinkTowards = Alignment.Start)
                },
            ) {
                // The parts fade with the fold by their own colours' alpha. fadeOut would draw them through a layer
                // of its own, made on the first frame of the fade: inside the row's edge-fade layer that frame
                // showed the pill empty.
                // Reduced motion has no fade at all: a snap from 0 would still leave the open pill empty for a frame.
                val partsFade = if (reduced) {
                    Modifier
                } else {
                    val partsAlpha = transition.animateFloat(
                        { YoinMotion.defaultEffectsSpec(role = YoinMotionRole.Standard) },
                        label = "libraryTabPartsAlpha",
                    ) { state -> if (state == EnterExitState.Visible) 1f else 0f }
                    Modifier.graphicsLayer {
                        alpha = partsAlpha.value
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
                }
                shownParts?.let {
                    // The check opening in one part and closing in another moves the pill's end: without a bounce.
                    MaterialTheme(motionScheme = MotionScheme.standard()) {
                        LibraryTabPartsRow(parts = it, modifier = partsFade)
                    }
                }
            }
        }
    }
}

private val PartLabelGap = 6.dp
private val PartPadding = 10.dp

/** The check of a part takes 4dp less than it is wide, the blank of its glyph either side ([PartLabelGap]). */
private fun Modifier.partCheckRoom(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val room = 14.dp.roundToPx()
    layout(room, placeable.height) { placeable.place((room - placeable.width) / 2, 0) }
}

/** The pill's parts after a ›: M3 Expressive filter chips, the one in use in the ink. */
@Composable
private fun LibraryTabPartsRow(parts: LibraryTabParts, modifier: Modifier = Modifier) {
    val haptics = rememberYoinHaptics()
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val revealMarginPx = with(LocalDensity.current) { PartRevealMargin.toPx() }
    // The tip page's phone (null in the app) picks a part without a click: it comes into view all the same.
    val demo = LocalDemoTargets.current
    val firstShown = remember { parts.selected }
    Row(
        modifier = modifier.padding(end = PartsInset),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(YoinSymbols.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp))
        Row(
            modifier = Modifier.padding(start = PartsGap).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(PartsGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            parts.labels.forEachIndexed { index, label ->
                val on = index == parts.selected
                // A part picked comes whole into the row's view, clear of its edge fades (a phone's Inbox pill is
                // wider than the row).
                val requester = remember { BringIntoViewRequester() }
                var size by remember { mutableStateOf(IntSize.Zero) }
                if (demo != null && on && index != firstShown) {
                    LaunchedEffect(size) {
                        requester.bringIntoView(
                            Rect(-revealMarginPx, 0f, size.width + revealMarginPx, size.height.toFloat()),
                        )
                    }
                }
                // The ink goes from one part to the next as the chips' own does; the chip itself would swap it at once.
                val ink by animateColorAsState(
                    targetValue = if (on) scheme.primary else scheme.primary.copy(alpha = 0f),
                    animationSpec = YoinMotion.effectsSpring(),
                    label = "libraryPartInk",
                )
                val onInk by animateColorAsState(
                    targetValue = if (on) scheme.onPrimary else scheme.onPrimaryContainer,
                    animationSpec = YoinMotion.effectsSpring(),
                    label = "libraryPartOnInk",
                )
                val colors = FilterChipDefaults.filterChipColors(
                    containerColor = ink,
                    labelColor = onInk,
                    iconColor = onInk,
                    selectedContainerColor = ink,
                    selectedLabelColor = onInk,
                    selectedLeadingIconColor = onInk,
                )
                FilterChip(
                    selected = on,
                    onClick = {
                        if (!on) {
                            haptics.performSegmentTick()
                            parts.onSelect(index)
                        }
                        scope.launch {
                            requester.bringIntoView(
                                Rect(-revealMarginPx, 0f, size.width + revealMarginPx, size.height.toFloat()),
                            )
                        }
                    },
                    label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    shapes = FilterChipDefaults.shapes(),
                    leadingIcon = if (on) {
                        {
                            Icon(
                                YoinSymbols.Check,
                                contentDescription = null,
                                modifier = Modifier.partCheckRoom().size(FilterChipDefaults.IconSize),
                            )
                        }
                    } else {
                        null
                    },
                    colors = colors,
                    // The chip's own gap before the label is 8dp without a check and 4dp with one, and changes at
                    // once while the check's room opens: the label hopped. One gap for both; the check's room and
                    // the start padding make up for it, so both come to rest where M3 puts them.
                    horizontalArrangement = FilterChipDefaults.horizontalArrangement(PartLabelGap),
                    contentPadding = PaddingValues(horizontal = PartPadding),
                    // Flat on the pill: no lift on hover or press.
                    elevation = null,
                    border = null,
                    // Outermost, so the part reads as a tab, not the chip's own checkbox.
                    modifier = Modifier
                        .semantics { role = Role.Tab }
                        .bringIntoViewRequester(requester)
                        .onSizeChanged { size = it }
                        .handPointer()
                        .demoTarget("${parts.tag}-$index"),
                )
            }
        }
    }
}
