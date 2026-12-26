@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.gpo.yoin.R
import com.gpo.yoin.ui.component.SeamTop
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.onSecondaryClick
import com.gpo.yoin.ui.component.pagePieceSpot
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamDissolveViewport
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.component.seamRemainingPx
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.tips.demoTarget
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The words under a piece start this far below its square. */
internal val WordsGap = 12.dp

/** What a piece of the wall does (its pull, its tap, TalkBack's actions). */
internal class InboxPieceActions(
    val open: (InboxWallNode) -> Unit,
    /** Let go past the line, or asked for from a button: [direction] -1 adds to the Library, +1 archives. */
    val leave: (node: InboxWallNode, direction: Int, velocity: Float) -> Unit,
    /** Held: what can be done with it ([InboxPieceMenu]); null where nothing is offered. */
    val menu: ((InboxWallNode) -> Unit)? = null,
    val delete: (InboxWallNode) -> Unit = {},
)

/**
 * One piece: its picture and its words. A tap opens it, a pull to the start adds it to the Library (when the account
 * in use has it), to the end archives it; the pieces beside it are squeezed by the pull. Held, it opens its menu.
 * Drawn at its node's place.
 */
@Composable
internal fun InboxWallPiece(
    node: InboxWallNode,
    stage: InboxStage,
    springs: InboxSprings,
    actions: InboxPieceActions,
    rollsOff: Boolean,
    dissolvePhase: () -> Float,
    modifier: Modifier = Modifier,
) {
    val row = node.row
    val scope = stage.scope
    val haptics = rememberYoinHaptics()
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val squeeze = remember { Animatable(0f) }
    LaunchedEffect(pressed) { squeeze.to(if (pressed) 1f else 0f, springs.quick) }
    val focused by press.collectIsFocusedAsState()
    LaunchedEffect(focused) { node.lift.to(if (focused) 1f else 0f, springs.quick) }
    val currentActions by rememberUpdatedState(actions)
    // A playlist with songs still to look at opens them instead: its pill says so.
    val reviews = row.playlistAdd == InboxPlaylistAdd.Review
    val canAdd = row.addable
    SideEffect {
        node.swipe.allowStart = canAdd
        node.swipe.allowEnd = true
    }
    LaunchedEffect(node) {
        var was = false
        snapshotFlow { node.swipe.armed }.collect { now ->
            if (now != was && node.swipe.committed == 0) haptics.performTick()
            was = now
        }
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val title = rowTitle(row)
    val byline = if (row.pending) stringResource(R.string.share_inbox_match_later) else row.artist
    val spoken = listOf(title, byline).filter(String::isNotBlank).joinToString(", ")
    val addLabel = stringResource(if (reviews) R.string.inbox_playlist_check else R.string.inbox_add_to_library)
    val archiveLabel = stringResource(R.string.inbox_archive)
    val deleteLabel = stringResource(R.string.np_note_delete)
    val hasMenu = actions.menu != null
    val density = LocalDensity.current
    val pushSpan = with(density) { 90.dp.toPx() }
    val dissolve = rememberRollOff(rollsOff)
    val peeks = rememberPeeks(row.image?.stickers?.size ?: 0, ready = node.near && !node.awaited)
    val elsewhere = node.away || node.flight != null || node.departure != null || node.awaited
    // Taken out of the hand (scrolled away, opened, the page gone): a drag that is cut off so never says it has ended.
    val pulls = !elsewhere && !node.leaving
    DisposableEffect(node, pulls) {
        onDispose { if (node.held) stage.wall.letGo(scope, node, springs) }
    }
    Column(
        modifier
            .graphicsLayer {
                val k = node.k.value
                translationX = node.x.value + node.push.value + if (node.leaving) node.let else node.drag
                translationY = node.y.value
                transformOrigin = TransformOrigin(0.5f, (k * 0.6f / size.height.coerceAtLeast(1f)).coerceIn(0f, 1f))
                val s = node.grown.value.coerceAtLeast(0f) *
                    (1f + 0.035f * node.lift.value - 0.035f * squeeze.value - 0.06f * (abs(node.push.value) / pushSpan).coerceAtMost(1f))
                scaleX = s
                scaleY = s
                rotationZ = ((if (node.leaving) node.let else node.drag) / k.coerceAtLeast(1f)).coerceIn(-1.5f, 1.5f) * 7f
            }
            .demoTarget("inboxRow-${row.id}")
            .semantics(mergeDescendants = true) {
                contentDescription = spoken
                customActions = listOfNotNull(
                    CustomAccessibilityAction(addLabel) {
                        currentActions.leave(node, -1, 0f)
                        true
                    }.takeIf { canAdd },
                    CustomAccessibilityAction(archiveLabel) {
                        currentActions.leave(node, 1, 0f)
                        true
                    },
                    CustomAccessibilityAction(deleteLabel) {
                        currentActions.delete(node)
                        true
                    }.takeIf { hasMenu },
                )
            }
            .onKeyEvent { event ->
                if (event.key == Key.Delete && event.type == KeyEventType.KeyUp) {
                    currentActions.leave(node, 1, 0f)
                    true
                } else {
                    false
                }
            }
            .draggable(
                orientation = Orientation.Horizontal,
                enabled = pulls,
                reverseDirection = rtl,
                state = rememberDraggableState { delta -> if (node.held) stage.wall.drag(scope, node, delta, springs) },
                onDragStarted = { stage.wall.grab(scope, node, springs) },
                onDragStopped = { velocity ->
                    // Let go already, by whatever took it out of the hand.
                    if (!node.held) return@draggable
                    val direction = node.swipe.releaseDirection(velocity)
                    if (direction != 0) currentActions.leave(node, direction, if (rtl) -velocity else velocity)
                    stage.wall.letGo(scope, node, springs, velocity)
                },
            )
            .handPointer(pulls)
            .then(if (hasMenu && pulls) Modifier.onSecondaryClick { currentActions.menu?.invoke(node) } else Modifier)
            .combinedClickable(
                interactionSource = press,
                indication = null,
                enabled = pulls,
                onLongClickLabel = stringResource(R.string.inbox_song_menu).takeIf { hasMenu },
                onLongClick = if (hasMenu) ({ currentActions.menu?.invoke(node) }) else null,
            ) { currentActions.open(node) },
    ) {
        Box(
            Modifier
                .square(node)
                .graphicsLayer { alpha = if (elsewhere) 0f else 1f }
                .inboxEdgeDissolve(amount = dissolve, phase = dissolvePhase),
        ) {
            InboxPicture(
                row = row,
                shape = { node.shape.value },
                corner = with(density) { InboxCoverCorner.toPx() }.let { px -> remember(px) { { px } } },
                peek = peeks,
                playing = node.playing,
                piece = Modifier.pagePieceSpot(node.id, node.spot),
                modifier = Modifier.matchParentSize().seamDissolve(),
                landed = !node.awaited,
            )
        }
        if (row.image == null) {
            InboxPieceWords(
                title = title,
                byline = byline,
                progress = row.playlistProgress,
                width = { node.k.value },
                big = { node.big.value },
                modifier = Modifier.graphicsLayer {
                    val shown = if (node.away || node.awaited) 0f else node.words.value
                    alpha = shown.coerceIn(0f, 1f)
                    translationY = (1f - shown) * -14.dp.toPx()
                },
            )
        }
    }
}

/** As large as the node's square is now. */
private fun Modifier.square(node: InboxWallNode): Modifier = layout { measurable, _ ->
    val side = node.k.value.roundToInt().coerceAtLeast(1)
    val placeable = measurable.measure(Constraints.fixed(side, side))
    layout(side, side) { placeable.place(0, 0) }
}

/** An entry's picture filling the square it is given: its cover on its shape, or its print. */
@Composable
internal fun InboxPicture(
    row: InboxRowUi,
    shape: () -> Float,
    corner: () -> Float,
    peek: (Int) -> Float,
    modifier: Modifier = Modifier,
    lean: () -> Float = { inboxPrintLean(row) },
    /** On the shape of the one that plays. */
    playing: Boolean = row.playState != InboxPlayState.Idle,
    /** On the cover or the print alone, without the shape or the found covers behind it. */
    piece: Modifier = Modifier,
    /** False while it is on its way: what looks for a print's songs peeks out once it is here. */
    landed: Boolean = true,
) {
    val image = row.image
    if (image != null) {
        InboxPrintArt(image = image, lean = lean, peek = peek, seeking = image.reading.working && landed, piece = piece, modifier = modifier)
    } else {
        InboxCoverArt(
            coverUrl = row.coverUrl,
            kind = row.kind,
            title = row.title,
            shape = shape,
            corner = corner,
            seeking = row.pending && row.coverUrl == null,
            playing = playing,
            piece = piece,
            modifier = modifier,
        ) { InboxCoverPlayMark(row.playState, Modifier.matchParentSize()) }
    }
}

/** The two lines under a square; four squares large ([big] 1), the lines grow with it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun InboxPieceWords(
    title: String,
    byline: String,
    progress: InboxPlaylistProgressUi?,
    width: () -> Float,
    big: () -> Float,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier
            .layout { measurable, _ ->
                val scale = wordsScale(big())
                val w = (width() / scale).roundToInt().coerceAtLeast(1)
                val placeable = measurable.measure(Constraints.fixedWidth(w))
                val top = WordsGap.roundToPx()
                layout(width().roundToInt().coerceAtLeast(1), top + (placeable.height * scale).roundToInt()) {
                    placeable.placeRelativeWithLayer(0, top) {
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(if (layoutDirection == LayoutDirection.Rtl) 1f else 0f, 0f)
                    }
                }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A link that has been read: its name comes in where the link's was.
        AnimatedContent(
            targetState = title to byline,
            transitionSpec = {
                YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith YoinMotion.fadeOut(role = YoinMotionRole.Standard) using null
            },
            label = "inboxPieceWords",
            modifier = Modifier.weight(1f),
        ) { (first, second) ->
            Column(Modifier.fillMaxWidth()) {
                Text(
                    first,
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.seamFade(),
                )
                Text(
                    second,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.seamFade(),
                )
            }
        }
        val arrival = rememberArrival(progress != null)
        if (progress != null) {
            val done = if (progress.total > 0) progress.done.toFloat() / progress.total else 0f
            val spoken = stringResource(R.string.inbox_playlist_progress, progress.done, progress.total)
            CircularWavyProgressIndicator(
                progress = { done },
                color = scheme.primary,
                trackColor = scheme.surfaceContainerHighest,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .size(24.dp)
                    .graphicsLayer {
                        scaleX = arrival.value
                        scaleY = arrival.value
                    }
                    .semantics { contentDescription = spoken },
            )
        }
    }
}

/** A large piece's words are titleLarge's size to the small ones' titleSmall. */
internal fun wordsScale(big: Float): Float = 1f + big * (22f / 14f - 1f)

/** The days' headings at their places: one that comes in fades in, one whose day is empty fades away. */
@Composable
internal fun InboxHeadings(plan: InboxWallPlan, counts: Map<Long, Int>, now: Long, springs: InboxSprings, edge: Dp) {
    val shown = remember { mutableStateListOf<Long>() }
    val days = plan.headings.map { it.day }
    remember(days) { days.filterNot { it in shown }.let(shown::addAll) }
    val starting = remember { booleanArrayOf(true) }
    SideEffect { starting[0] = false }
    shown.toList().forEach { day ->
        key(day) {
            val at = plan.headings.firstOrNull { it.day == day }
            val y = remember { Animatable(at?.y ?: 0f) }
            val alpha = remember { Animatable(if (starting[0]) 1f else 0f) }
            LaunchedEffect(at?.y) { at?.let { y.to(it.y, springs.place) } }
            LaunchedEffect(at != null) {
                alpha.to(if (at != null) 1f else 0f, springs.fade)
                if (at == null) shown.remove(day)
            }
            val label = dayLabel(day, now)
            val count = counts[day] ?: 0
            val spoken = if (count > 0) label + ", " + pluralStringResource(R.plurals.inbox_day_count, count, count) else label
            Text(
                label,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        translationY = y.value
                        this.alpha = alpha.value.coerceIn(0f, 1f)
                    }
                    .padding(horizontal = edge)
                    .semantics {
                        heading()
                        contentDescription = spoken
                    }
                    .seamFade(MaterialTheme.typography.titleLarge.fontSize),
            )
        }
    }
}


// ── The page ────────────────────────────────────────────────────────────────────────────────────────

/** Under the last piece: the add button (64dp) and the air above and below it. */
private val WallSpare = 88.dp
private val WallEdge = 16.dp
private val WallLane = 12.dp
private val WallLaneWide = 24.dp
private val WallRowGap = 28.dp
private val WallDayGap = 40.dp
private val WallTop = 28.dp

/** The wall closes up a beat after a piece has been let go. */
private const val CloseUpMs = 110L

/** An entry let go of that the list still has after this long didn't leave after all. */
private const val GoneForMs = 3_000L

/** What the page around the wall's pieces says and does: the free Inbox's note, its count, the archive. */
internal class InboxWallExtras(
    val note: (@Composable () -> Unit)?,
    /** At the end of the first day's line (已归档). */
    val tool: (@Composable () -> Unit)?,
    val foot: (@Composable () -> Unit)?,
)

/**
 * The Inbox's wall in [width]: days of covers, newest first, in columns that keep their pieces. Everything that moves
 * a piece is here: the plan it follows, the pull that squeezes its neighbours, the way it leaves and comes back.
 */
@Composable
internal fun InboxWall(
    rows: List<InboxRowUi>,
    oldest: String?,
    now: Long,
    stage: InboxStage,
    springs: InboxSprings,
    scroll: ScrollState,
    width: Dp,
    height: Dp,
    bottom: Dp,
    extras: InboxWallExtras,
    onLeft: (node: InboxWallNode, direction: Int) -> Unit,
    onOpen: (InboxWallNode) -> Unit,
    /** A held piece's menu; null: nothing is offered. */
    onMenu: ((InboxWallNode) -> Unit)?,
    onDelete: (InboxWallNode) -> Unit,
    landing: InboxLanding?,
    landingTarget: InboxLandingTarget?,
    onLandingShown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val window = LocalYoinWindowInfo.current
    val haptics = rememberYoinHaptics()
    val type = MaterialTheme.typography
    val scope = stage.scope
    val wall = stage.wall
    val open = stage.open
    val roomy = window.layoutMode != LayoutMode.Compact && !window.isCompactHeight && width >= 560.dp
    val words = with(density) { WordsGap + type.titleSmall.lineHeight.toDp() + type.bodySmall.lineHeight.toDp() }
    val lane = if (roomy) WallLaneWide else WallLane
    val columns = inboxWallColumns((width - WallEdge * 2).value, lane.value, height.value, words.value, window.isCompactHeight)
    val metrics = with(density) {
        val heading = max(44f, type.titleLarge.lineHeight.toDp().value + 16f).dp
        InboxWallMetrics(
            width = width.toPx(),
            edge = WallEdge.toPx(),
            lane = lane.toPx(),
            columns = columns,
            cell = (width - WallEdge * 2 - lane * (columns - 1)).toPx() / columns,
            words = words.toPx(),
            rowGap = WallRowGap.toPx(),
            dayGap = WallDayGap.toPx(),
            dayHeading = heading.toPx(),
            top = WallTop.toPx(),
            hero = roomy,
            rtl = rtl,
        )
    }
    val gone = wall.gone.keys.toSet()
    val today = inboxDayOf(now)
    val shown = remember(rows, gone) { rows.filter { it.id !in gone } }
    val days = remember(shown) { inboxDays(shown).map { day -> day.key to day.rows.map { it.id } } }
    val counts = remember(shown) { inboxDays(shown).associate { it.key to it.rows.size } }
    val plan = remember(metrics, days, today) { inboxWallPlan(metrics, days, today, wall.shelves) }
    val byId = remember(rows) { rows.associateBy { it.id } }

    // The new plan taken over: what is new gets its node in this very frame, what is gone starts to leave.
    val before = remember { WallBefore() }
    val still = before.plan == null || before.width != width
    val coming = landing?.takeUnless { it.landed }?.entryId
    val change = remember(plan) {
        wall.take(plan, byId, still).also { new -> new.fresh.firstOrNull { it.id == coming }?.awaited = true }
    }
    val seen = { scroll.value - ReachPx..scroll.value + with(density) { height.toPx() } + ReachPx }
    LaunchedEffect(plan) {
        val leavingNow = wall.pulled?.leaving == true
        // A pane sliding in takes the width a bit at a time; a turned window is another one at once.
        val sliding = still && before.plan != null && abs(width.value - before.width.value) < before.width.value * SlidePart
        val regrouped = sliding && before.plan?.metrics?.columns != columns
        wall.follow(scope, plan, springs, still, if (leavingNow && !springs.reduced) CloseUpMs else 0L, seen(), regrouped, sliding)
        wall.settle(plan)
        before.plan = plan
        before.width = width
        change.fresh.forEachIndexed { i, node ->
            val from = wall.originOf(node.id)
            when {
                node.awaited || still -> Unit
                from != null -> scope.launch { stage.fly(node, from, springs) }
                else -> scope.launch {
                    delay(18L * i.coerceAtMost(8))
                    launch { node.grown.animateTo(1f, springs.place) }
                    node.shape.animateTo(1f, springs.quick)
                }
            }
        }
        change.left.forEach { node ->
            // Gone from the list in the middle of a pull: what made way for it comes back.
            if (node.departure == null) wall.push(scope, node, 0f, springs.place)
            if (node.departure == null && !node.leaving) {
                node.leaving = true
                wall.leave(node, scope) { node.grown.animateTo(0f, springs.close) }
            }
        }
    }
    // What the add panel sends here: its place is on top, kept free, and followed until it is there.
    LaunchedEffect(landing?.entryId, landing?.landed) {
        val id = landing?.entryId
        wall.all.forEach { if (it.awaited && it.id != id) scope.launch { it.arrive(met = false, springs) } }
        if (id == null) return@LaunchedEffect
        val target = landingTarget
        if (landing.landed) {
            // Outlives this landing: the next one may be on its way already.
            wall[id]?.takeIf { it.awaited || it.grown.targetValue < 1f }?.let { node ->
                scope.launch(start = CoroutineStart.UNDISPATCHED) { node.arrive(target?.met == true, springs) }
            }
            onLandingShown()
            return@LaunchedEffect
        }
        target?.met = false
        // On the way to the top the flight makes for the place as it will be there, not after one that is moving.
        var rising = scroll.value > 0
        target?.place = place@{
            val slot = wall[id]?.also { target.lean = inboxPrintLean(it.row) }?.slot ?: return@place null
            val at = stage.wallAt?.takeIf { it.isAttached }?.positionOnScreen() ?: return@place null
            Rect(at + Offset(slot.x, slot.y + if (rising) scroll.value else 0), Size(slot.k, slot.k))
        }
        // Let go of a moment ago, and added again.
        wall.gone.remove(id)
        if (rising) {
            launch {
                try {
                    scroll.animateScrollTo(0, springs.place)
                } finally {
                    rising = false
                }
            }
        }
        // Here already: it draws in, and comes back from the panel at the front.
        wall[id]?.takeUnless { it.awaited }?.let { node ->
            node.grown.animateTo(0f, springs.close)
            node.awaited = true
        }
    }
    // Rows change without the plan changing too (a cover found, a song read): the pieces follow.
    LaunchedEffect(byId) { wall.all.forEach { node -> byId[node.id]?.let { if (node.row != it) node.row = it } } }
    LaunchedEffect(byId.keys, gone) {
        gone.filterNot(byId::containsKey).forEach(wall.gone::remove)
        if (gone.isEmpty()) return@LaunchedEffect
        delay(GoneForMs)
        wall.gone.keys.retainAll { it !in gone }
    }
    // A new piece on top is brought into view when the wall was already near its top.
    val top = rows.firstOrNull()?.id
    val near = with(density) { 240.dp.toPx() }
    val scrollSpec = springs.place
    LaunchedEffect(top) {
        if (top != null && scroll.value in 1..near.roundToInt()) scroll.animateScrollTo(0, scrollSpec)
    }

    fun leave(node: InboxWallNode, direction: Int, velocity: Float) {
        if (node.leaving || node.flight != null) return
        if (direction < 0 && node.row.playlistAdd == InboxPlaylistAdd.Review) {
            // Its songs open; the piece springs home under them.
            haptics.performTick()
            onOpen(node)
            return
        }
        haptics.performConfirm()
        val from = stage.seen(node)
        val turn = (node.drag / node.k.value.coerceAtLeast(1f)).coerceIn(-1.5f, 1.5f) * 7f
        val pill: suspend () -> Unit = { node.swipe.commit(direction, springs.place, springs.close) {} }
        node.side = direction
        wall.swing(node)
        // Let go from a button or by TalkBack: its pill was never laid out, and opens all the same.
        node.swipe.widthPx = node.k.value.coerceAtLeast(1f)
        if (direction < 0) {
            val departure = InboxDeparture(node.row.kind.shelfName(), from, turn, small = with(density) { 30.dp.toPx() }) { it.shelfOr(node.row.kind.shelfName()) }
            stage.depart(node, departure, { shelve(node, departure, springs, velocity) }, springs.close, pill)
        } else {
            val departure = InboxDeparture(null, from, turn, small = from.width * 0.12f) { on ->
                on.fromWall(Offset(node.x.value + node.k.value / 2, node.y.value + node.k.value / 2))
            }
            stage.depart(node, departure, { sink(node, departure, springs) }, springs.close, pill)
        }
        wall.gone[node.id] = true
        scope.launch {
            if (!springs.reduced) delay(CloseUpMs)
            wall.push(scope, node, 0f, springs.place)
        }
        onLeft(node, direction)
    }
    val actions = InboxPieceActions(
        open = { node ->
            haptics.performTick()
            onOpen(node)
        },
        leave = ::leave,
        menu = onMenu,
        delete = onDelete,
    )
    val currentLeave by rememberUpdatedState(::leave)
    SideEffect {
        stage.leaveFromWall = { id, direction -> wall[id]?.let { currentLeave(it, direction, 0f) } }
        stage.pullOnWall = { id, share ->
            wall[id]?.takeUnless { it.leaving }?.let { node ->
                node.swipe.widthPx = node.k.value.coerceAtLeast(1f)
                node.side = if (share < 0) -1 else 1
                wall.swing(node)
                scope.launch {
                    node.swipe.offset.snapTo(share * node.k.value)
                    wall.push(scope, node, node.drag, springs.close)
                }
            }
        }
    }

    // The page is as long as the wall will be; it shortens with it, so the view never jumps.
    val long = remember { Animatable(plan.height) }
    LaunchedEffect(plan.height, still) {
        if (still || plan.height > long.value) long.snapTo(plan.height) else long.animateTo(plan.height, springs.place)
    }
    val foot = remember { Animatable(plan.height) }
    val footless = remember { booleanArrayOf(plan.slots.isEmpty()) }
    LaunchedEffect(plan.height, still) {
        when {
            // Nothing left over it: it fades where it is, and comes in where it belongs.
            plan.slots.isEmpty() -> footless[0] = true
            still || footless[0] -> {
                footless[0] = false
                foot.snapTo(plan.height)
            }
            else -> foot.to(plan.height, springs.place)
        }
    }
    val phase = rememberInboxDissolvePhase()
    val inView by remember(plan) {
        derivedStateOf {
            val range = seen()
            plan.slots.mapNotNull { slot ->
                val node = wall[slot.id] ?: return@mapNotNull null
                val span = slot.k + metrics.words
                node.takeIf { slot.y + span > range.start && slot.y < range.endInclusive || node.y.value + span > range.start && node.y.value < range.endInclusive }
            }
        }
    }
    Column(
        modifier
            .fillMaxSize()
            .seamDissolveViewport(top = SeamTop.Chrome, remainingPx = scroll::seamRemainingPx) { scroll.value.toFloat() }
            .verticalScroll(scroll)
            .then(if (open != null) Modifier.clearAndSetSemantics { } else Modifier),
    ) {
        extras.note?.invoke()
        Box(
            // The plan's places are the screen's own, mirrored already where the layout reads the other way.
            contentAlignment = AbsoluteAlignment.TopLeft,
            modifier = Modifier
                .fillMaxWidth()
                .layout { measurable, constraints ->
                    val h = long.value.roundToInt().coerceAtLeast(0)
                    // Taller pieces than what is left of the wall lie where they are, they are not centred on it.
                    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                    layout(placeable.width, h) { placeable.place(0, 0) }
                }
                .onGloballyPositioned { stage.wallAt = it },
        ) {
            InboxHeadings(plan, counts, now, springs, WallEdge)
            val first = plan.headings.firstOrNull()
            if (extras.tool != null) {
                Box(
                    contentAlignment = Alignment.CenterEnd,
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { translationY = (first?.y ?: WallTop.toPx()) - 8.dp.toPx() }
                        .padding(horizontal = WallEdge),
                ) { extras.tool.invoke() }
            }
            // Pills lie under every piece: a pulled one opens the room for its own.
            val pills = wall.swung + wall.leaving.filter { it !in wall.swung }
            pills.forEach { node -> key(node) { InboxPill(node) } }
            val pieces = inView + wall.leaving.filter { it !in inView && !it.away }
            pieces.forEach { node ->
                key(node) {
                    InboxWallPiece(
                        node = node,
                        stage = stage,
                        springs = springs,
                        actions = actions,
                        rollsOff = node.id == oldest,
                        dissolvePhase = phase,
                        modifier = Modifier.zIndex(if (node === wall.pulled) 1f else 0f),
                    )
                }
            }
        }
        // The wall takes a longer length at once; what lies under it goes there on the pieces' own spring.
        Box(Modifier.onPlaced { stage.footAt = it.positionInParent().y }.fillMaxWidth().graphicsLayer { translationY = foot.value - long.value }) {
            Column { extras.foot?.invoke() }
        }
        Spacer(Modifier.height(bottom + WallSpare))
    }
}

/** This far past the view, pieces are kept ready (px). */
private const val ReachPx = 600f

/** The largest part of its width a wall changes by in one frame while something slides in beside it. */
private const val SlidePart = 0.2f

private class WallBefore {
    var plan: InboxWallPlan? = null
    var width: Dp = 0.dp
}

/** The day an instant falls on, as [inboxDays] names it. */
internal fun inboxDayOf(at: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Long =
    java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalDate().toEpochDay()
