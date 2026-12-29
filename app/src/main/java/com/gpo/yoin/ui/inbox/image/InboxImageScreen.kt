@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox.image

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.addpanel.AddPanelSymbols
import com.gpo.yoin.ui.addpanel.addRowHeight
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.experience.topBars
import com.gpo.yoin.ui.inbox.LiveCorner
import com.gpo.yoin.ui.inbox.rememberArrival
import com.gpo.yoin.ui.inbox.rememberInboxSprings
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * An Inbox picture, opened (the owner's prototype of 2026-12): the picture itself on top, the songs found on it under it,
 * and under the thumb what is done most. There is one place for each thing; choosing words or a playlist only changes
 * what is in the rows and in the bar.
 *
 * [onPaste]: the clipboard's words, read as it is called.
 */
@Composable
fun InboxImageScreen(
    state: InboxImageScreenState,
    actions: InboxImageActions,
    onBack: () -> Unit,
    onLens: () -> Unit,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
    onGoogle: (String) -> Unit = {},
    onPaste: () -> String? = { null },
) {
    var menu by remember { mutableStateOf(false) }
    ImageModeBack(enabled = menu || state.mode != ImageMode.Songs) { if (menu) menu = false else actions.showSongs() }
    BoxWithConstraints(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        val space = rememberImageSpace(maxWidth.value, maxHeight.value)
        if (state.loaded && !state.gone) {
            ImagePage(state, actions, space, onLens, onCopy, onGoogle, onPaste)
        } else if (state.gone) {
            Text(
                stringResource(R.string.inbox_image_gone),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
            )
        }
        val y = space.top + if (space.wide) 8f else 6f
        val start = space.start(48f)
        ImageRoundButton(
            YoinSymbols.Back,
            stringResource(R.string.inbox_full_back),
            Modifier.align(AbsoluteAlignment.TopLeft).at({ start }, { y }, { 48f }, { 48f }),
        ) { if (state.mode != ImageMode.Songs) actions.showSongs() else onBack() }
        if (state.loaded && !state.gone) {
            ImageMenu(
                open = menu,
                shown = !state.busy && state.mode != ImageMode.Words,
                right = space.end(),
                top = y,
                state = state,
                onOpen = { menu = it },
                onCopy = onCopy,
                onLens = onLens,
                onReread = actions::reread,
                onClear = actions::clearReading,
            )
        }
    }
}

@Composable
private fun BoxScope.ImagePage(
    state: InboxImageScreenState,
    actions: InboxImageActions,
    space: ImageSpace,
    onLens: () -> Unit,
    onCopy: (String) -> Unit,
    onGoogle: (String) -> Unit,
    onPaste: () -> String?,
) {
    var big by rememberSaveable { mutableStateOf(false) }
    // Where the picture was tapped to be enlarged, a share of its height: that stays in sight.
    var looked by remember { mutableFloatStateOf(-1f) }
    LaunchedEffect(state.mode) { if (state.mode != ImageMode.Songs) big = false }
    val rows = rowsOf(state)
    val rowHeight = addRowHeight()
    val ratio = if (state.width > 0) state.height.toFloat() / state.width else 1f
    val plan = placeImage(
        space = space,
        ratio = ratio,
        rows = rows.size,
        rowHeight = rowHeight,
        big = big && state.mode == ImageMode.Songs,
        resting = state.mode == ImageMode.Songs,
    )
    val marks = rememberMarks(state)
    val spots = remember(state.lines, state.words?.tiles) { state.words?.let { wordSpots(state.lines, it.tiles) }.orEmpty() }
    val scale = if (state.width > 0) plan.pictureWidth / state.width else 1f
    val seen: List<Float>? = when {
        big && looked >= 0f -> listOf(looked * plan.imageHeight)
        state.words != null -> spots.filter { it.index in state.words.picked }.map { it.box.center.y * scale }.ifEmpty { null }
        else -> marks.filter { (state.nowKey == null || !state.playing || it.key == state.nowKey) }
            .flatMap { mark -> mark.boxes.map { it.center.y * scale } }
            .ifEmpty { marks.flatMap { mark -> mark.boxes.map { it.center.y * scale } }.ifEmpty { null } }
    }
    val live = rememberLivePlan(plan, space, seen)
    var landedFrom by remember { mutableFloatStateOf(0f) }
    ImagePicture(
        state = state,
        plan = plan,
        live = live,
        marks = marks,
        spots = spots,
        big = big,
        onSwap = actions::openWords,
        onBig = { at ->
            looked = at
            big = !big
        },
        onPick = actions::pickWords,
    )
    ImageRows(rows, live, rowHeight, landed = state.landed?.let(::songKey), landedFrom = { landedFrom }) { row, shown, swipe, scope ->
        when (row) {
            is ImageRow.Song -> ImageSongRow(row, shown, swipe, scope, actions)
            is ImageRow.Hit -> ImageHitRow(row.hit, shown) {
                landedFrom = rows.indexOf(row).coerceAtLeast(0).toFloat()
                actions.pickHit(row.hit)
            }
            is ImageRow.List -> ImageListRow(row.list, shown) { actions.addToPlaylist(row.list.key) }
            is ImageRow.Said -> ImageSaidRow(row.text, shown)
            ImageRow.Seeking -> ImageSeekingRow(shown)
            ImageRow.Tools -> state.words?.query?.let { words ->
                ImageToolsRow(shown, onGoogle = { onGoogle(words.trim()) }, onCopy = { onCopy(words.trim()) })
            }
        }
    }
    ImageBar(state, live, actions, onLens, onPaste)
    // 选词 on the picture's own corner, once there are names (without any it is the bar's first key).
    val pickable = !state.busy && state.mode == ImageMode.Songs && state.songs.isNotEmpty()
    ImageRoundButton(
        AddPanelSymbols.Words,
        stringResource(R.string.inbox_image_tools_words),
        Modifier.align(AbsoluteAlignment.TopLeft).at(
            { live.left.value + live.width.value - 56f },
            { live.top.value + live.height.value - 56f },
            { 48f },
            { 48f },
        ),
        shown = pickable,
    ) { actions.openWords(null) }
}

/** The page's parts on their way to where [ImagePlan] has them, dp. */
@Stable
internal class LivePlan(plan: ImagePlan, var space: ImageSpace) {
    val left = Animatable(plan.pictureLeft)
    val top = Animatable(plan.pictureTop)
    val width = Animatable(plan.pictureWidth)
    val height = Animatable(plan.pictureHeight)
    val columnLeft = Animatable(plan.columnLeft)
    val columnWidth = Animatable(plan.columnWidth)
    val rowsTop = Animatable(plan.rowsTop)
    val rowsHeight = Animatable(plan.rowsHeight)
    val barTop = Animatable(plan.barTop)

    /** How far the picture is moved up in its window, ≤ 0. */
    val pan = Animatable(0f)

    suspend fun go(plan: ImagePlan, spec: FiniteAnimationSpec<Float>?) = coroutineScope {
        fun Animatable<Float, *>.go(to: Float) = launch { if (spec == null) snapTo(to) else if (targetValue != to || value != to) animateTo(to, spec) }
        left.go(plan.pictureLeft)
        top.go(plan.pictureTop)
        width.go(plan.pictureWidth)
        height.go(plan.pictureHeight)
        columnLeft.go(plan.columnLeft)
        columnWidth.go(plan.columnWidth)
        rowsTop.go(plan.rowsTop)
        rowsHeight.go(plan.rowsHeight)
        barTop.go(plan.barTop)
    }
}

@Composable
private fun rememberLivePlan(plan: ImagePlan, space: ImageSpace, seen: List<Float>?): LivePlan {
    val springs = rememberInboxSprings()
    val live = remember { LivePlan(plan, space) }
    LaunchedEffect(plan) {
        // Another window (turned, folded, resized): everything is there at once. The keyboard is not one.
        val moved = live.space.copy(bottom = 0f) != space.copy(bottom = 0f)
        live.space = space
        live.go(plan, if (moved) null else springs.place)
    }
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(plan.pictureHeight, plan.imageHeight, seen) {
        val to = panFor(plan, seen, live.pan.targetValue)
        if (placed) live.pan.animateTo(to, springs.place) else live.pan.snapTo(to)
        placed = true
    }
    return live
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun rememberImageSpace(width: Float, height: Float): ImageSpace {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val window = LocalYoinWindowInfo.current
    val sides = WindowInsets.safeDrawing
    val bars = WindowInsets.topBars
    val foot = maxOf(WindowInsets.navigationBars.getBottom(density), WindowInsets.imeAnimationTarget.getBottom(density))
    return with(density) {
        ImageSpace(
            width = width,
            height = height,
            top = bars.getTop(density).toDp().value,
            bottom = foot.toDp().value,
            left = sides.getLeft(density, direction).toDp().value,
            right = sides.getRight(density, direction).toDp().value,
            low = window.isCompactHeight,
            hinge = window.hingeBounds?.takeIf { window.layoutMode == LayoutMode.Tabletop }?.let { it.top.toDp().value..it.bottom.toDp().value },
        )
    }
}

/** Where something [width] wide stands at the page's start. */
@Composable
private fun ImageSpace.start(width: Float): Float =
    if (LocalLayoutDirection.current == LayoutDirection.Rtl) this.width - right - edge() - width else left + edge()

/** The page's end, from its left. */
@Composable
private fun ImageSpace.end(): Float =
    if (LocalLayoutDirection.current == LayoutDirection.Rtl) left + edge() + 48f else width - right - edge()

/** Exactly here and this large, dp, read as it is laid out. */
internal fun Modifier.at(x: () -> Float, y: () -> Float, width: () -> Float, height: () -> Float): Modifier = layout { measurable, _ ->
    val placeable = measurable.measure(
        Constraints.fixed(width().dp.roundToPx().coerceAtLeast(0), height().dp.roundToPx().coerceAtLeast(0)),
    )
    layout(placeable.width, placeable.height) { placeable.place(x().dp.roundToPx(), y().dp.roundToPx()) }
}

/** What is pressed on the page without being asked for first: the prototype's quiet primary. */
internal val ColorScheme.imageQuiet: Color
    get() = lerp(surfaceContainerLow, primaryContainer, if (surface.luminance() < .5f) .34f else .6f)

/** 0 until [from], 1 from [to] on, smoothly between. */
internal fun step(from: Float, to: Float, at: Float): Float {
    val t = ((at - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** 1 while pressed. */
@Composable
internal fun rememberPress(source: MutableInteractionSource): () -> Float {
    val springs = rememberInboxSprings()
    val pressed by source.collectIsPressedAsState()
    val value = animateFloatAsState(if (pressed) 1f else 0f, springs.quick, label = "inboxImagePress")
    return { value.value }
}

@Composable
internal fun ImageRoundButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    shown: Boolean = true,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    val there = rememberArrival(shown)
    val source = remember { MutableInteractionSource() }
    val press = rememberPress(source)
    if (!shown && there.value < .01f) return
    Box(
        modifier
            .graphicsLayer {
                val s = (there.value * (1f - .08f * press())).coerceAtLeast(0f)
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .background(scheme.surfaceContainerHigh)
            .handPointer(enabled = shown)
            .clickable(source, null, enabled = shown, role = Role.Button) {
                haptics.performClick()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = scheme.onSurface, modifier = Modifier.size(24.dp))
    }
}

private class MenuItem(val icon: ImageVector, val label: String, val stays: Boolean = false, val onClick: () -> Unit)

/** What is seldom needed, grown out of its button; under it, where the text went when it went anywhere. */
@Composable
private fun BoxScope.ImageMenu(
    open: Boolean,
    shown: Boolean,
    right: Float,
    top: Float,
    state: InboxImageScreenState,
    onOpen: (Boolean) -> Unit,
    onCopy: (String) -> Unit,
    onLens: () -> Unit,
    onReread: () -> Unit,
    onClear: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val springs = rememberInboxSprings()
    val haptics = rememberYoinHaptics()
    val grown = remember { Animatable(0f) }
    LaunchedEffect(open) { grown.animateTo(if (open) 1f else 0f, springs.place) }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (!copied) return@LaunchedEffect
        delay(CopiedMs)
        onOpen(false)
        delay(CopiedMs)
        copied = false
    }
    LaunchedEffect(shown) { if (!shown) onOpen(false) }
    ImageRoundButton(
        YoinSymbols.MoreVertical,
        stringResource(R.string.inbox_image_more),
        Modifier.align(AbsoluteAlignment.TopLeft).at({ right - 48f }, { top }, { 48f }, { 48f }),
        shown = shown,
    ) { onOpen(true) }
    if (grown.value < .01f && !open) return
    if (open) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onOpen(false) } })
    // What it showed when it was open: 清除 and 重新识别 change the picture at once, and its rows would go while it is
    // still fading.
    val held = remember { arrayOf(state) }
    if (open) held[0] = state
    val said = held[0]
    val text = said.text?.takeIf(String::isNotBlank)
    val items = buildList {
        if (text != null) {
            add(
                MenuItem(if (copied) YoinSymbols.Check else YoinSymbols.Copy, stringResource(R.string.inbox_image_copy_text), stays = true) {
                    onCopy(text)
                    copied = true
                },
            )
        }
        add(MenuItem(AddPanelSymbols.Lens, stringResource(R.string.inbox_image_tools_lens), onClick = onLens))
        add(MenuItem(YoinSymbols.Refresh, stringResource(R.string.inbox_image_reread), onClick = onReread))
        if (text != null || said.songs.isNotEmpty()) {
            add(MenuItem(YoinSymbols.Delete, stringResource(R.string.inbox_image_clear), onClick = onClear))
        }
    }
    val title = stringResource(R.string.inbox_image_more)
    Box(
        Modifier
            .align(AbsoluteAlignment.TopLeft)
            .layout { measurable, constraints ->
                val m = grown.value
                val wide = MenuWidth.dp.roundToPx()
                val inner = measurable.measure(Constraints(minWidth = wide, maxWidth = wide, maxHeight = constraints.maxHeight))
                val button = 48.dp.roundToPx()
                val w = lerp(button.toFloat(), wide.toFloat(), m).roundToInt().coerceAtLeast(0)
                val h = lerp(button.toFloat(), inner.height.toFloat(), m).roundToInt().coerceAtLeast(0)
                val x = if (right < MenuWidth) (right - 48f).dp.roundToPx() else right.dp.roundToPx() - w
                layout(w, h) {
                    inner.placeWithLayer(x, top.dp.roundToPx()) {
                        clip = true
                        shape = MenuShape(w.toFloat(), h.toFloat(), lerp(24f, 28f, m.coerceIn(0f, 1f)).dp.toPx())
                    }
                }
            }
            .background(scheme.surfaceContainerHighest)
            .semantics { paneTitle = title },
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            items.forEachIndexed { i, item ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .graphicsLayer {
                            alpha = step(.35f + i * .08f, .8f + i * .05f, grown.value)
                            translationY = (1f - grown.value) * -10.dp.toPx() * i
                        }
                        .handPointer()
                        .clickable(enabled = open, role = Role.Button) {
                            haptics.performClick()
                            item.onClick()
                            if (!item.stays) onOpen(false)
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(item.icon, contentDescription = null, tint = scheme.onSurface, modifier = Modifier.size(24.dp))
                    Text(item.label, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface, modifier = Modifier.padding(start = 12.dp))
                }
            }
            if (said.textSent) {
                Text(
                    stringResource(R.string.inbox_image_privacy_cloud),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)
                        .graphicsLayer { alpha = step(.6f, 1f, grown.value) },
                )
            }
        }
    }
}

/** The part of the menu that is out, from its corner by the button. */
private class MenuShape(private val w: Float, private val h: Float, private val r: Float) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ) = LiveCorner { r }.createOutline(Size(w, h), layoutDirection, density)
}

private const val MenuWidth = 208f
private const val CopiedMs = 700L
