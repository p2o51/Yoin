@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.blend

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendBlockDetail
import com.gpo.yoin.data.blend.BlendUnavailableReason
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.CoverSizes
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.symbols.rememberEqualizerSymbolPainter
import com.gpo.yoin.symbols.LocalSymbolMotion
import com.gpo.yoin.symbols.rememberExpandSymbolPainter
import com.gpo.yoin.ui.component.ExplicitBadge
import com.gpo.yoin.ui.component.ExplicitBadgeGap
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.MetaOverflow
import com.gpo.yoin.ui.component.UnavailableTrackAlpha
import com.gpo.yoin.ui.component.YoinFilledTonalButton
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.onSecondaryClick
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.detail.DetailMetaLine
import com.gpo.yoin.ui.detail.PlaylistRowCoverSide
import com.gpo.yoin.ui.detail.PlaylistRowDuration
import com.gpo.yoin.ui.detail.PlaylistRowFrame
import com.gpo.yoin.ui.detail.PlaylistRowTitle
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Set while the list is being reordered: the row's handle, and the two moves a screen reader has instead of it. */
@Immutable
internal class BlendRowMoves(
    val reorder: BlendReorderState,
    val blockId: String,
    val up: (() -> Unit)?,
    val down: (() -> Unit)?,
)

/** A song of the Blend, in the playlist page's row: with its account's mark where the Blend has several. */
@Composable
internal fun BlendSongRow(
    song: BlendSong,
    sources: List<BlendSource>,
    coverResolver: BlendCoverResolver,
    // Null: another song plays. Otherwise whether it plays or rests.
    nowPlaying: Boolean?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    moves: BlendRowMoves? = null,
) {
    var lifted by remember { mutableStateOf(false) }
    PlaylistRowFrame(
        coverUrl = rememberBlendCoverUrl(coverResolver, song.profileId, song.cover, CoverSizes.rowPx),
        onClick = onClick.takeIf { moves == null },
        onLongClick = onLongClick,
        onLongClickLabel = stringResource(R.string.blend_menu_more),
        modifier = modifier.blendMoves(moves, lifted).then(if (moves == null) Modifier.onSecondaryClick(onLongClick) else Modifier),
        faceModifier = if (song.playable) Modifier else Modifier.alpha(UnavailableTrackAlpha),
        title = {
            PlaylistRowTitle(
                text = song.title,
                color = if (nowPlaying != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            if (song.track?.isExplicit == true) {
                ExplicitBadge(
                    textStyle = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = ExplicitBadgeGap),
                )
            }
        },
        credit = {
            // A linked playlist without its account says so once, on its own row.
            val reason = song.unavailableReason.takeIf { song.item == null || song.block.unavailableReason == null }
            val source = sources.markFor(song.block)
            BlendCredit(source = source, named = reason == null) {
                if (reason != null) {
                    add(MetaGroup.Plain(blendUnavailableNote(reason)))
                } else {
                    add(MetaGroup.Plain(song.artist.ifBlank { stringResource(R.string.blend_unknown_artist) }))
                    // An account's name takes the album's room.
                    if (song.album.isNotBlank() && source?.sharesMark != true) add(MetaGroup.Plain(song.album, muted = true))
                }
            }
        },
        trailing = {
            BlendRowEnd(moves = moves, onLift = { lifted = it }) {
                if (nowPlaying != null) {
                    Icon(
                        painter = rememberEqualizerSymbolPainter(playing = nowPlaying),
                        contentDescription = stringResource(R.string.detail_album_cd_now_playing),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    song.durationSec?.let { PlaylistRowDuration(it) }
                }
            }
        },
    )
}

/** A linked playlist: a row like its songs', which follow it a step in ([blendInPlaylist]). A tap opens its sheet. */
@Composable
internal fun BlendPlaylistRow(
    block: BlendBlockDetail,
    sources: List<BlendSource>,
    coverResolver: BlendCoverResolver,
    onOpenMenu: () -> Unit,
    modifier: Modifier = Modifier,
    moves: BlendRowMoves? = null,
) {
    var lifted by remember { mutableStateOf(false) }
    PlaylistRowFrame(
        coverUrl = rememberBlendCoverUrl(coverResolver, block.resolvedProfileId, block.shownCover, CoverSizes.rowPx),
        fallbackIcon = YoinSymbols.Playlist,
        onClick = onOpenMenu.takeIf { moves == null },
        onLongClick = onOpenMenu,
        onLongClickLabel = stringResource(R.string.blend_menu_more),
        modifier = modifier.blendMoves(moves, lifted).then(if (moves == null) Modifier.onSecondaryClick(onOpenMenu) else Modifier),
        faceModifier = if (block.isAvailable) Modifier else Modifier.alpha(UnavailableTrackAlpha),
        title = { PlaylistRowTitle(block.title) },
        credit = {
            val count = block.visibleTrackCount
            val reason = block.unavailableReason
            BlendCredit(source = sources.markFor(block), named = reason == null) {
                if (reason != null) {
                    add(MetaGroup.Plain(blendUnavailableNote(reason)))
                } else {
                    add(MetaGroup.Kind(stringResource(R.string.detail_playlist_kind)))
                    add(MetaGroup.Plain(pluralStringResource(R.plurals.blend_track_count, count, count)))
                }
            }
        },
        trailing = { BlendRowEnd(moves = moves, onLift = { lifted = it }) {} },
    )
}

/** The cover a linked playlist goes by: its own, or its first song's. */
internal val BlendBlockDetail.shownCover: CoverRef?
    get() = coverArt ?: tracks.firstOrNull { !it.isHidden }?.track?.coverArt

/**
 * A credit line, led by the account's mark and, where the mark is not enough, its name. Not [named] where the line
 * says why the row can't be played: that needs the room.
 */
@Composable
private fun BlendCredit(source: BlendSource?, named: Boolean, groups: @Composable MutableList<MetaGroup>.() -> Unit) {
    val line = mutableListOf<MetaGroup>()
    source?.takeIf { named && it.sharesMark }?.let { line += MetaGroup.Plain(it.label) }
    line.groups()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        source?.let { BlendSourceMark(it) }
        DetailMetaLine(groups = line, style = MaterialTheme.typography.bodySmall, overflow = MetaOverflow.Share)
    }
}

@Composable
private fun blendUnavailableNote(reason: BlendUnavailableReason): String = stringResource(
    when (reason) {
        BlendUnavailableReason.PROFILE_MISSING -> R.string.blend_block_unavailable_profile
        BlendUnavailableReason.UNSUPPORTED_PROVIDER -> R.string.blend_block_unavailable_provider
    },
)

/** What ends a row: its own [resting] end, or the handle while the list is reordered. One goes, then the other comes. */
@Composable
private fun BlendRowEnd(
    moves: BlendRowMoves?,
    onLift: (Boolean) -> Unit,
    resting: @Composable () -> Unit,
) {
    AnimatedContent(
        targetState = moves,
        contentKey = { it != null },
        transitionSpec = { blendTick() },
        contentAlignment = Alignment.CenterEnd,
        label = "blendRowEnd",
    ) { shown -> if (shown == null) resting() else BlendDragHandle(shown, onLift) }
}

@Composable
private fun BlendDragHandle(moves: BlendRowMoves, onLift: (Boolean) -> Unit) {
    val reorder = moves.reorder
    val blockId = moves.blockId
    // Scrolled away, or reordering ended, with the row in hand: it lands where it is.
    DisposableEffect(reorder, blockId) {
        onDispose {
            reorder.drop(blockId)
            onLift(false)
        }
    }
    // As tall as the cover, so the rows keep their height; the touch area is a full one.
    Box(modifier = Modifier.width(40.dp).height(PlaylistRowCoverSide), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .requiredSize(48.dp)
                .handPointer()
                .blendDrag(reorder, blockId, onLift),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = YoinSymbols.DragHandle,
                contentDescription = stringResource(R.string.blend_detail_drag_handle),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun Modifier.blendDrag(reorder: BlendReorderState, blockId: String, onLift: (Boolean) -> Unit): Modifier =
    pointerInput(reorder, blockId) {
        // The handle goes with the finger, so the speed is read off the way made, not off its places.
        val speed = VelocityTracker()
        var way = 0f
        var movedAt = 0L
        var liftedAt = 0L
        coroutineScope {
            launch { eachLift { liftedAt = it } }
            detectDragGestures(
                onDragStart = {
                    onLift(true)
                    way = 0f
                    speed.resetTracking()
                    reorder.grab(blockId)
                },
                onDragEnd = {
                    onLift(false)
                    // Held still before it let go, the finger has no speed left to hand over.
                    val stopped = liftedAt - movedAt > FingerStoppedMs
                    reorder.drop(blockId, if (stopped) 0f else speed.calculateVelocity().y)
                },
                onDragCancel = {
                    onLift(false)
                    reorder.drop(blockId)
                },
                onDrag = { change, dragAmount ->
                    change.consume()
                    way += dragAmount.y
                    movedAt = change.uptimeMillis
                    speed.addPosition(change.uptimeMillis, Offset(0f, way))
                    reorder.drag(blockId, dragAmount.y)
                },
            )
        }
    }

/** A finger that has not moved for this long has stopped (Compose's own rule for a fling). */
private const val FingerStoppedMs = 40L

/** Tells [onLift] the time of every finger going up, before the gesture it ends hears of it. */
private suspend fun PointerInputScope.eachLift(onLift: (uptimeMillis: Long) -> Unit) = awaitPointerEventScope {
    while (true) {
        awaitPointerEvent(PointerEventPass.Initial).changes.forEach { if (it.changedToUp()) onLift(it.uptimeMillis) }
    }
}

/** A row that can be moved: brighter in hand, as the queue's, and with its two moves for a screen reader. */
@Composable
private fun Modifier.blendMoves(moves: BlendRowMoves?, lifted: Boolean): Modifier {
    val lift by animateFloatAsState(if (lifted) 1f else 0f, YoinMotion.effectsSpring(), label = "blendRowLift")
    val container = MaterialTheme.colorScheme.surfaceContainerHighest
    val upLabel = stringResource(R.string.blend_detail_move_up)
    val downLabel = stringResource(R.string.blend_detail_move_down)
    val face = clip(YoinContainerShapes.ListRow).drawBehind { if (lift > 0f) drawRect(container, alpha = lift) }
    if (moves == null) return face
    return face.semantics(mergeDescendants = true) {
        customActions = listOfNotNull(
            moves.up?.let { up -> CustomAccessibilityAction(upLabel) { up(); true } },
            moves.down?.let { down -> CustomAccessibilityAction(downLabel) { down(); true } },
        )
    }
}

/** A linked playlist's own rows: a step in from its row, so it shows where the playlist ends. */
internal fun Modifier.blendInPlaylist(): Modifier = padding(start = 24.dp)

/** The songs skipped in a linked playlist, folded away under it: a note on the songs' own text edge, not a row like theirs. */
@Composable
internal fun BlendSkippedToggleRow(
    count: Int,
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
            .handPointer()
            .clickable {
                haptics.performTick()
                onToggle()
            }
            .semantics {
                if (expanded) collapse { onToggle(); true } else expand { onToggle(); true }
            }
            .padding(horizontal = 8.dp)
            .heightIn(min = 40.dp)
            .seamFade(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // In the covers' column.
        Box(modifier = Modifier.width(PlaylistRowCoverSide), contentAlignment = Alignment.Center) {
            Icon(
                painter = rememberExpandSymbolPainter(expanded, symbolMotion),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = pluralStringResource(R.plurals.blend_skipped_count, count, count),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** A skipped song, set back like one that can't play, with the way to bring it back. */
@Composable
internal fun BlendSkippedSongRow(
    song: BlendSong,
    coverResolver: BlendCoverResolver,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    PlaylistRowFrame(
        coverUrl = rememberBlendCoverUrl(coverResolver, song.profileId, song.cover, CoverSizes.rowPx),
        modifier = modifier,
        coverModifier = Modifier.alpha(UnavailableTrackAlpha),
        title = { PlaylistRowTitle(song.title, MaterialTheme.colorScheme.onSurface.copy(alpha = UnavailableTrackAlpha)) },
        credit = { DetailMetaLine(groups = listOf(MetaGroup.Plain(song.artist, muted = true)), style = MaterialTheme.typography.bodySmall) },
        trailing = {
            TextButton(
                onClick = {
                    haptics.performContextClick()
                    onRestore()
                },
                modifier = Modifier.handPointer().seamFade(),
            ) { Text(stringResource(R.string.blend_block_restore_track)) }
        },
    )
}

/** The list's last row: more music. */
@Composable
internal fun BlendAddRow(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberYoinHaptics()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(YoinContainerShapes.ListRow)
            .handPointer()
            .clickable {
                haptics.performContextClick()
                onClick()
            }
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(PlaylistRowCoverSide)
                .seamDissolve()
                .clip(YoinArtworkShapes.Thumb)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(YoinSymbols.Add, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            text = stringResource(R.string.blend_detail_add_music),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.seamFade(),
        )
    }
}

/** Over the list while it is reordered: what to do, and the way out. */
@Composable
internal fun BlendReorderBar(visible: Boolean, onDone: () -> Unit) {
    val haptics = rememberYoinHaptics()
    val fadeIn = YoinMotion.fadeIn(role = YoinMotionRole.Standard)
    val fadeOut = YoinMotion.fadeOut(role = YoinMotionRole.Standard)
    val reduced = blendMotionReduced()
    AnimatedVisibility(
        visible = visible,
        enter = if (reduced) fadeIn else fadeIn + YoinMotion.expandVertically(role = YoinMotionRole.Standard),
        exit = if (reduced) fadeOut else fadeOut + YoinMotion.shrinkVertically(role = YoinMotionRole.Standard),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.blend_detail_reorder_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = {
                    haptics.performContextClick()
                    onDone()
                },
                modifier = Modifier.handPointer(),
            ) { Text(stringResource(R.string.blend_detail_reorder_done)) }
        }
    }
}

/** An empty Blend's line and its one action, under the playlist page's blank cassette. */
@Composable
internal fun BlendEmpty(align: Alignment.Horizontal, onAddClick: () -> Unit) {
    val haptics = rememberYoinHaptics()
    Column(
        horizontalAlignment = align,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(R.string.blend_detail_empty_title),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        YoinFilledTonalButton(
            onClick = {
                haptics.performContextClick()
                onAddClick()
            },
            modifier = Modifier.handPointer(),
        ) { Text(stringResource(R.string.blend_detail_add_music)) }
    }
}
