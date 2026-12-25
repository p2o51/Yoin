@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.blend

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendBlockDetail
import com.gpo.yoin.data.blend.BlendBlockKind
import com.gpo.yoin.data.blend.BlendTrackItem
import com.gpo.yoin.data.blend.BlendUnavailableReason
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.CoverSizes
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.symbols.LocalSymbolMotion
import com.gpo.yoin.symbols.rememberExpandSymbolPainter
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.formatTrackDuration
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.withTabularFigures
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Horizontal divider section header for a followed `PLAYLIST` block:
 * crisp horizontal rule with the playlist name on the line, lightweight source platform/account
 * badge, and overflow menu (unlink to standalone songs / remove playlist block).
 */
@Composable
internal fun BlendPlaylistBlockHeader(
    block: BlendBlockDetail,
    onUnlink: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    var menuExpanded by remember { mutableStateOf(false) }
    val menuPick = rememberBlendMenuPick()
    val unavailable = block.unavailableReason != null

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BlendPlaylistDividerRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 2.dp),
            leftRule = {
                HorizontalDivider(
                    modifier = Modifier.width(14.dp),
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
            },
            icon = {
                Icon(
                    imageVector = YoinSymbols.Playlist,
                    contentDescription = null,
                    tint = if (unavailable) {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.size(16.dp),
                )
            },
            title = {
                Text(
                    text = block.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (unavailable) {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.blendFaceTitle(),
                )
            },
            badge = {
                BlendSourceBadge(
                    provider = block.provider,
                    accountDisplayName = block.accountDisplayName,
                    muted = unavailable,
                )
            },
            rightRule = {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
            },
            menu = {
                Box {
                    IconButton(
                        onClick = {
                            haptics.performTick()
                            menuExpanded = true
                        },
                        modifier = Modifier
                            .width(48.dp)
                            .height(36.dp)
                            .handPointer(),
                    ) {
                        Icon(
                            imageVector = YoinSymbols.MoreVertical,
                            contentDescription = stringResource(R.string.blend_menu_more),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        menuPick.RunsWhenMenuIsGone()
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.blend_block_unlink)) },
                            leadingIcon = { Icon(YoinSymbols.Link, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                menuPick.pick(onUnlink)
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = stringResource(R.string.blend_block_remove_playlist),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    YoinSymbols.Delete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                menuPick.pick(onRemove)
                            },
                        )
                    }
                }
            },
        )

        block.unavailableReason?.let { reason ->
            BlendUnavailableInlineNote(
                reason = reason,
                modifier = Modifier.padding(start = 16.dp, end = 8.dp),
            )
        }
    }
}

/**
 * Single-line playlist block divider layout: measures fixed chrome (`leftRule`, `icon`, `badge`,
 * `menu`), lets `title` wrap tightly or ellipsize only when crowded, and stretches `rightRule`
 * across all remaining width so the trailing `⋮` stays flush-aligned with track rows at every
 * viewport width.
 */
@Composable
private fun BlendPlaylistDividerRow(
    leftRule: @Composable () -> Unit,
    icon: @Composable () -> Unit,
    title: @Composable () -> Unit,
    badge: @Composable () -> Unit,
    rightRule: @Composable () -> Unit,
    menu: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(
        modifier = modifier,
        content = {
            leftRule()
            icon()
            title()
            badge()
            rightRule()
            menu()
        },
    ) { measurables, constraints ->
        val gapPx = 8.dp.roundToPx()
        val trailingGapPx = 4.dp.roundToPx()
        val minRightRulePx = 16.dp.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)

        val leftPlaceable = measurables[0].measure(loose)
        val iconPlaceable = measurables[1].measure(loose)
        val badgePlaceable = measurables[3].measure(loose)
        val menuPlaceable = measurables[5].measure(loose)

        val totalWidth = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            constraints.minWidth
        }
        val fixedWidth = leftPlaceable.width + iconPlaceable.width + badgePlaceable.width +
            menuPlaceable.width + gapPx * 4 + trailingGapPx
        val maxTitleWidth = (totalWidth - fixedWidth - minRightRulePx).coerceAtLeast(0)
        val titlePlaceable = measurables[2].measure(
            loose.copy(maxWidth = maxTitleWidth),
        )
        val rightRuleWidth = (totalWidth - fixedWidth - titlePlaceable.width).coerceAtLeast(0)
        val rightRulePlaceable = measurables[4].measure(
            Constraints.fixedWidth(rightRuleWidth).copy(minHeight = 0, maxHeight = loose.maxHeight),
        )

        val height = maxOf(
            leftPlaceable.height,
            iconPlaceable.height,
            titlePlaceable.height,
            badgePlaceable.height,
            rightRulePlaceable.height,
            menuPlaceable.height,
        )
        val layoutWidth = if (constraints.hasBoundedWidth) {
            totalWidth
        } else {
            (fixedWidth + titlePlaceable.width + rightRulePlaceable.width).coerceAtLeast(constraints.minWidth)
        }
        layout(layoutWidth, height) {
            var x = 0
            fun placeCentered(p: Placeable, gapAfter: Int) {
                p.placeRelative(x, (height - p.height) / 2)
                x += p.width + gapAfter
            }
            placeCentered(leftPlaceable, gapPx)
            placeCentered(iconPlaceable, gapPx)
            placeCentered(titlePlaceable, gapPx)
            placeCentered(badgePlaceable, gapPx)
            placeCentered(rightRulePlaceable, trailingGapPx)
            menuPlaceable.placeRelative(layoutWidth - menuPlaceable.width, (height - menuPlaceable.height) / 2)
        }
    }
}

/** Track row inside a followed `PLAYLIST` block, with "Skip in this Blend" action. */
@Composable
internal fun BlendPlaylistTrackRow(
    item: BlendTrackItem,
    coverResolver: BlendCoverResolver,
    isCurrentTrack: Boolean,
    onClick: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    var menuExpanded by remember { mutableStateOf(false) }
    val menuPick = rememberBlendMenuPick()
    val unavailable = item.unavailableReason != null || !item.isPlayable

    BlendTrackRowFrame(
        title = item.track.title.orEmpty(),
        artist = item.track.artist.orEmpty().ifBlank { stringResource(R.string.blend_unknown_artist) },
        durationSec = item.track.durationSec,
        coverRef = item.track.coverArt,
        profileId = item.resolvedProfileId,
        coverResolver = coverResolver,
        isCurrentTrack = isCurrentTrack,
        muted = unavailable,
        badge = null,
        unavailableReason = null,
        onClick = {
            haptics.performTick()
            onClick()
        },
        trailing = {
            Box {
                IconButton(
                    onClick = {
                        haptics.performTick()
                        menuExpanded = true
                    },
                    modifier = Modifier.handPointer(),
                ) {
                    Icon(
                        imageVector = YoinSymbols.MoreVertical,
                        contentDescription = stringResource(R.string.blend_menu_more),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    menuPick.RunsWhenMenuIsGone()
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.blend_block_skip_track)) },
                        leadingIcon = { Icon(YoinSymbols.VisibilityOff, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            menuPick.pick(onSkip)
                        },
                    )
                }
            }
        },
        modifier = modifier,
    )
}

/** Subtle expandable toggle showing skipped tracks inside a followed playlist block. */
@Composable
internal fun BlendHiddenTracksToggleRow(
    hiddenCount: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    // The chevron folds over without the symbol's own bounce: this is a tool row.
    val symbolMotion = LocalSymbolMotion.current.copy(spatial = YoinMotion.spatialSpring())
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(YoinContainerShapes.ListRow)
            .clickable {
                haptics.performTick()
                onToggle()
            }
            .handPointer()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            painter = rememberExpandSymbolPainter(expanded, symbolMotion),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = pluralStringResource(R.plurals.blend_skipped_count, hiddenCount, hiddenCount),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Skipped track inside a playlist block: muted with strikethrough and a one-tap Restore button. */
@Composable
internal fun BlendHiddenTrackRow(
    item: BlendTrackItem,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = YoinSymbols.VisibilityOff,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.size(16.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.track.title.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                textDecoration = TextDecoration.LineThrough,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            item.track.artist?.takeIf { it.isNotBlank() }?.let { artist ->
                Text(
                    text = artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        TextButton(
            onClick = {
                haptics.performContextClick()
                onRestore()
            },
            modifier = Modifier.handPointer(),
        ) {
            Text(stringResource(R.string.blend_block_restore_track))
        }
    }
}

/** Standalone `TRACK` block row with source badge, unavailable note if needed, and Remove menu. */
@Composable
internal fun BlendStandaloneTrackRow(
    block: BlendBlockDetail,
    coverResolver: BlendCoverResolver,
    isCurrentTrack: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    var menuExpanded by remember { mutableStateOf(false) }
    val menuPick = rememberBlendMenuPick()
    val unavailable = !block.isAvailable

    BlendTrackRowFrame(
        title = block.title,
        artist = block.subtitle.orEmpty().ifBlank { stringResource(R.string.blend_unknown_artist) },
        durationSec = block.durationSec,
        coverRef = block.coverArt,
        profileId = block.resolvedProfileId,
        coverResolver = coverResolver,
        isCurrentTrack = isCurrentTrack,
        muted = unavailable,
        badge = {
            BlendSourceBadge(
                provider = block.provider,
                accountDisplayName = block.accountDisplayName,
                muted = unavailable,
            )
        },
        unavailableReason = block.unavailableReason,
        onClick = {
            haptics.performTick()
            onClick()
        },
        trailing = {
            Box {
                IconButton(
                    onClick = {
                        haptics.performTick()
                        menuExpanded = true
                    },
                    modifier = Modifier.handPointer(),
                ) {
                    Icon(
                        imageVector = YoinSymbols.MoreVertical,
                        contentDescription = stringResource(R.string.blend_menu_more),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    menuPick.RunsWhenMenuIsGone()
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(R.string.blend_block_remove_track),
                                color = MaterialTheme.colorScheme.error,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                YoinSymbols.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            menuPick.pick(onRemove)
                        },
                    )
                }
            }
        },
        modifier = modifier,
    )
}

/** A finger that has not moved for this long has stopped (Compose's own rule for a fling). */
private const val FingerStoppedMs = 40L

/** Tells [onLift] the time of every finger going up, before the gesture it ends hears of it. */
private suspend fun PointerInputScope.eachLift(onLift: (uptimeMillis: Long) -> Unit) = awaitPointerEventScope {
    while (true) {
        awaitPointerEvent(PointerEventPass.Initial).changes.forEach { if (it.changedToUp()) onLift(it.uptimeMillis) }
    }
}

/**
 * Compact block card used in Reorder mode (`歌单 — 歌曲 — 歌曲 — 歌单`).
 * Supports both vertical drag on the drag handle and one-tap up/down arrow controls,
 * using flat tonal emphasis (no drop shadows while dragging). [reorder] owns the drag: the list item
 * around the card moves, not the card in it.
 */
@Composable
internal fun BlendReorderBlockCard(
    block: BlendBlockDetail,
    reorder: BlendReorderState,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    var held by remember(block.id) { mutableStateOf(false) }
    // Scrolled away, or reorder mode closed, with the card in hand: it lands where it is.
    DisposableEffect(reorder, block.id) { onDispose { reorder.drop(block.id) } }
    val container by animateColorAsState(
        targetValue = if (held) {
            MaterialTheme.colorScheme.surfaceContainerHighest
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = YoinMotion.fastEffectsSpec(),
        label = "blendReorderCard",
    )

    val subtitle = when (block.kind) {
        BlendBlockKind.PLAYLIST -> pluralStringResource(
            R.plurals.blend_track_count,
            block.visibleTrackCount,
            block.visibleTrackCount,
        )
        BlendBlockKind.TRACK -> block.subtitle.orEmpty().ifBlank { stringResource(R.string.blend_unknown_artist) }
    }

    Surface(
        shape = YoinContainerShapes.Card,
        color = container,
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .pointerInput(reorder, block.id) {
                        // The handle goes with the finger, so the speed is read off the way made, not off its places.
                        val speed = VelocityTracker()
                        var way = 0f
                        var movedAt = 0L
                        var liftedAt = 0L
                        coroutineScope {
                            launch { eachLift { liftedAt = it } }
                            detectDragGestures(
                                onDragStart = {
                                    held = true
                                    way = 0f
                                    speed.resetTracking()
                                    reorder.grab(block.id)
                                },
                                onDragEnd = {
                                    held = false
                                    // Held still before it let go, the finger has no speed left to hand over.
                                    val stopped = liftedAt - movedAt > FingerStoppedMs
                                    reorder.drop(block.id, if (stopped) 0f else speed.calculateVelocity().y)
                                },
                                onDragCancel = {
                                    held = false
                                    reorder.drop(block.id)
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    way += dragAmount.y
                                    movedAt = change.uptimeMillis
                                    speed.addPosition(change.uptimeMillis, Offset(0f, way))
                                    reorder.drag(block.id, dragAmount.y)
                                },
                            )
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YoinSymbols.DragHandle,
                    contentDescription = stringResource(R.string.blend_detail_drag_handle),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }

            Icon(
                imageVector = if (block.kind == BlendBlockKind.PLAYLIST) {
                    YoinSymbols.Playlist
                } else {
                    YoinSymbols.MusicNote
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = block.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.blendFaceTitle(),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BlendSourceBadge(
                        provider = block.provider,
                        accountDisplayName = block.accountDisplayName,
                        muted = !block.isAvailable,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            IconButton(
                onClick = {
                    haptics.performTick()
                    onMoveUp()
                },
                enabled = canMoveUp,
                modifier = Modifier
                    .size(36.dp)
                    .handPointer(enabled = canMoveUp),
            ) {
                Icon(
                    imageVector = YoinSymbols.ChevronUp,
                    contentDescription = stringResource(R.string.blend_detail_move_up),
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(
                onClick = {
                    haptics.performTick()
                    onMoveDown()
                },
                enabled = canMoveDown,
                modifier = Modifier
                    .size(36.dp)
                    .handPointer(enabled = canMoveDown),
            ) {
                Icon(
                    imageVector = YoinSymbols.ChevronDown,
                    contentDescription = stringResource(R.string.blend_detail_move_down),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun BlendTrackRowFrame(
    title: String,
    artist: String,
    durationSec: Int?,
    coverRef: CoverRef?,
    profileId: String?,
    coverResolver: BlendCoverResolver,
    isCurrentTrack: Boolean,
    muted: Boolean,
    badge: (@Composable () -> Unit)?,
    unavailableReason: BlendUnavailableReason?,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val coverUrl = rememberBlendCoverUrl(coverResolver, profileId, coverRef, CoverSizes.rowPx)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(YoinContainerShapes.ListRow)
            .clickable(onClick = onClick)
            .handPointer()
            .padding(start = 8.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (muted) 0.52f else 1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExpressiveMediaArtwork(
                model = coverUrl,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                shape = YoinArtworkShapes.Thumb,
                fallbackIcon = YoinSymbols.MusicNote,
                tonalElevation = 0.dp,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isCurrentTrack) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isCurrentTrack && !muted) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.blendFaceTitle(),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (badge != null) {
                        badge()
                    }
                    Text(
                        text = artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
            durationSec?.takeIf { it > 0 }?.let { sec ->
                Text(
                    text = formatTrackDuration(sec),
                    style = MaterialTheme.typography.labelMedium.withTabularFigures(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            trailing()
        }
        if (unavailableReason != null) {
            BlendUnavailableInlineNote(
                reason = unavailableReason,
                modifier = Modifier.padding(start = 60.dp, top = 2.dp),
            )
        }
    }
}

@Composable
private fun BlendUnavailableInlineNote(
    reason: BlendUnavailableReason,
    modifier: Modifier = Modifier,
) {
    val textRes = when (reason) {
        BlendUnavailableReason.PROFILE_MISSING -> R.string.blend_block_unavailable_profile
        BlendUnavailableReason.UNSUPPORTED_PROVIDER -> R.string.blend_block_unavailable_provider
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = YoinSymbols.Info,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = stringResource(textRes),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
