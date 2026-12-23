@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.addpanel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.inbox.rememberFocusOnReturn
import com.gpo.yoin.ui.navigation.back.AddPanelPredictiveBack
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

/*
 * Library's floating button, which is the whole add panel (Inbox v3): the Inbox's + and the playlists' 新建. It grows into
 * the panel in place, its lower right corner staying where it is, and shrinks back into itself; no system sheet. The
 * panel is drawn over the whole window ([AddPanelHost]), in the page's own window, so nothing changes hands visibly.
 */

/** Where an open panel is drawn: over everything of the window's. */
@Stable
internal class AddPanelHostState {
    var panel by mutableStateOf<AddPanelState?>(null)
        private set
    internal var coords: LayoutCoordinates? = null

    fun show(state: AddPanelState) {
        if (panel !== state) panel?.shown = false
        state.shown = true
        panel = state
    }

    fun hide(state: AddPanelState) {
        state.shown = false
        if (panel === state) panel = null
    }
}

internal val LocalAddPanelHost = staticCompositionLocalOf<AddPanelHostState?> { null }

/** [content], and over it the add panel its button opens. */
@Composable
internal fun AddPanelHost(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val host = remember { AddPanelHostState() }
    Box(modifier.fillMaxSize().onGloballyPositioned { host.coords = it }) {
        CompositionLocalProvider(LocalAddPanelHost provides host) {
            content()
            host.panel?.let { panel -> key(panel) { panel.content(panel) } }
        }
    }
}

/**
 * The button: [label] names it, a tap is [onClick]. While [open] the panel grown out of it shows [panel] (an
 * [AddPanelFrame] with [open] in it), and the button itself waits underneath, unseen, until the panel is back in it.
 */
@Composable
internal fun AddPanelButton(
    open: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    // Away for now (an opened song's card). Asked to open meanwhile, it comes back first.
    hidden: Boolean = false,
    panel: @Composable (AddPanelState) -> Unit,
) {
    val host = LocalAddPanelHost.current
    val scope = rememberCoroutineScope()
    val state = remember { AddPanelState(scope, hidden) }
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    // Open before the window was made anew (a rotation): it is simply there, not opened again.
    var wasOpen by rememberSaveable { mutableStateOf(false) }
    val content by rememberUpdatedState(panel)
    val back by remember { derivedStateOf { state.away.value < .02f } }
    SideEffect {
        state.reduced = reduced
        state.ground = host?.coords
        state.content = { content(it) }
        if (open && !state.shown && !hidden && back && host != null) {
            if (wasOpen) state.restore()
            host.show(state)
        }
        wasOpen = open && state.shown
    }
    DisposableEffect(host, state) { onDispose { host?.hide(state) } }
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    LaunchedEffect(pressed) { state.to(state.buttonPressed, if (pressed) 1f else 0f, AddSprings.fast()) }
    LaunchedEffect(hidden) {
        state.fade(state.away, if (hidden) 1f else 0f, if (state.reduced) AddSprings.fade() else AddSprings.move())
    }
    val colors = addPanelColors()
    val away = state.shown || hidden
    Box(
        modifier
            // The panel gone, a keyboard's focus is back on what opened it.
            .focusRequester(rememberFocusOnReturn(!away))
            .size(ButtonSize.dp)
            .onGloballyPositioned { coords ->
                val root = host?.coords?.takeIf { it.isAttached } ?: return@onGloballyPositioned
                val at = root.localPositionOf(coords, Offset.Zero) / density.density
                val width = root.size.width / density.density
                state.mirrored = rtl
                state.button = AddRect(at.x, at.y, ButtonSize, ButtonSize, ButtonCorner).let { if (rtl) it.mirrored(width) else it }
            }
            .graphicsLayer {
                // Under reduced motion the panel fades where the button is: they cross, so the corner is never empty.
                val gone = state.away.value.coerceIn(0f, 1f)
                alpha = if (!state.shown) 1f - gone else if (state.reduced) 1f - state.veil.value.coerceIn(0f, 1f) else 0f
                val scale = (1f - .07f * state.buttonPressed.value) * (1f - (if (state.reduced) 0f else .6f) * gone)
                scaleX = scale
                scaleY = scale
                shape = CornersShape(ButtonCorner + 8f * state.buttonPressed.value)
                clip = true
            }
            .background(colors.button)
            .then(if (away) Modifier.clearAndSetSemantics {} else Modifier)
            .handPointer()
            .clickable(source, indication = null, enabled = !away, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(YoinSymbols.Add, contentDescription = label, tint = colors.onButton, modifier = Modifier.size(28.dp))
    }
}

/** A key's face: what it is and what it does. */
@Immutable
internal class AddKeyFace(val icon: ImageVector, val name: String, val onClick: () -> Unit)

@Immutable
internal class AddPanelColors(
    val button: Color,
    val onButton: Color,
    val ground: Color,
    val onGround: Color,
    /** The field's well. */
    val well: Color,
    /** 音频's quieter colour. */
    val quiet: Color,
    val wash: Color,
    val primary: Color,
    val onPrimary: Color,
    val dark: Boolean,
) {
    fun on(ground: Color) = AddPanelColors(button, onButton, ground, onGround, well, quiet, wash, primary, onPrimary, dark)
}

@Composable
internal fun addPanelColors(): AddPanelColors {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < .4f
    return AddPanelColors(
        button = scheme.primaryContainer,
        onButton = scheme.onPrimaryContainer,
        ground = scheme.surfaceContainerHigh,
        onGround = scheme.onSurface,
        well = if (dark) lerp(scheme.surfaceContainerHigh, scheme.surface, .7f) else scheme.surfaceContainerLowest,
        quiet = lerp(scheme.surfaceContainerHigh, scheme.primaryContainer, if (dark) .16f else .5f),
        wash = scheme.surfaceContainerLow,
        primary = scheme.primary,
        onPrimary = scheme.onPrimary,
        dark = dark,
    )
}

/**
 * The panel grown out of its button. [layout] says what it holds; [grown] the key the stage grows out of (null: none);
 * [act] the shutter widened into its action, [split] the bar in its two halves. The slots are its pieces: [bar] in the
 * bar's place (the frame gives it its colour and corners), [stage] in the grown key at the stage's full size with how far
 * it has come, [rows] and [note] over the bar, [page] a page of its own, [cover] the new list's, [behind] between the page
 * and the panel, [front] over it all. [onClose]: ✕, a tap outside, a pull down, back, Esc; [onBack] instead of it where
 * back only goes a step back. [onClosed]: the panel is its button again.
 */
@Composable
internal fun AddPanelFrame(
    state: AddPanelState,
    title: String,
    open: Boolean,
    layout: AddLayout,
    onClose: () -> Unit,
    faces: List<AddKeyFace?> = NoFaces,
    grown: AddKey? = null,
    act: Boolean = false,
    split: Boolean = false,
    // The bar is drawn together into the ✕: a stage with nothing to press.
    hushed: Boolean = layout.stage == AddStage.Listen || layout.stage == AddStage.Page || layout.stage == AddStage.Print,
    // The bar is the camera's shutter (and what it widens into).
    shutter: Boolean = layout.stage == AddStage.Camera || layout.stage == AddStage.Shot,
    // Something is still flying from the panel: it stays drawn until that has landed.
    busy: Boolean = false,
    // The panel's own colour once it isn't the theme's (a found song's).
    ground: Color? = null,
    onBack: (() -> Unit)? = null,
    onClosed: () -> Unit = {},
    bar: @Composable BoxScope.() -> Unit = {},
    stage: (@Composable BoxScope.() -> Unit)? = null,
    // The stage's own colour as the key grows into it; null keeps the key's.
    stageColor: Color? = null,
    // The stage content's height where it is taller than the stage (the photo keeps its size as rows come under it).
    stageHeight: Float? = null,
    rows: (@Composable BoxScope.() -> Unit)? = null,
    note: (@Composable BoxScope.() -> Unit)? = null,
    page: (@Composable BoxScope.() -> Unit)? = null,
    cover: (@Composable BoxScope.() -> Unit)? = null,
    behind: @Composable BoxScope.() -> Unit = {},
    front: @Composable BoxScope.() -> Unit = {},
) {
    val host = LocalAddPanelHost.current
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val haptics = rememberYoinHaptics()
    val colors = addPanelColors().let { if (ground == null) it else it.on(ground) }
    val closeNow by rememberUpdatedState(onClose)
    val close = {
        if (open) {
            haptics.performTick()
            closeNow()
        }
    }

    // The room: the window, its safe edges, and the keyboard's top as it comes.
    val safe = WindowInsets.safeDrawing
    val ime = WindowInsets.ime
    Box(
        Modifier.fillMaxSize().layout { measurable, constraints ->
            val d = this.density
            val next = AddSpace(
                width = constraints.maxWidth / d,
                height = constraints.maxHeight / d,
                top = safe.getTop(this) / d,
                start = (if (state.mirrored) safe.getRight(this, layoutDirection) else safe.getLeft(this, layoutDirection)) / d,
                floor = (constraints.maxHeight - ime.getBottom(this)) / d,
            )
            if (state.space != next) state.space = next
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        },
    )

    SideEffect { state.lay(layout) }
    LaunchedEffect(open, layout.stage, grown, act, split, hushed, shutter, state.keysFit) {
        if (state.reduced && !open) {
            // Nothing shrinks: the panel fades as it is, and is put back in the button once it can't be seen.
            state.fade(state.veil, 0f, AddSprings.fade())
            return@LaunchedEffect
        }
        val at = layout.stage
        val keys = open && (state.keysFit || grown != null) &&
            (at == AddStage.Menu || at == AddStage.Camera || at == AddStage.Shot || at == AddStage.Listen || at == AddStage.Print)
        // Closing, the keys go back into the button with it; from the rows or a new list they never were out.
        if (open || at == AddStage.Menu) {
            val target = if (keys || !open) 1f else 0f
            if (state.open.value < .02f) state.set(state.menu, target) else state.to(state.menu, target)
        }
        AddKey.entries.forEach { state.to(state.grow[it.ordinal], if (open && it == grown && at != AddStage.Menu) 1f else 0f) }
        state.to(state.hush, if (!open) state.hush.targetValue else if (hushed) 1f else 0f)
        state.to(state.shutter, if (open && shutter) 1f else 0f)
        state.to(state.act, if (open && shutter && (at == AddStage.Shot || act)) 1f else 0f)
        state.to(state.split, if (open && split) 1f else 0f)
        state.to(state.naming, if (open && at == AddStage.New) 1f else 0f)
        state.to(state.page, if (open && at == AddStage.Page) 1f else 0f)
        // Closing from the results page, the panel is its ✕ already.
        if (open) state.to(state.shrunk, if (at == AddStage.Print) 1f else 0f)
        state.to(state.peek, 0f)
        state.to(state.drag, 0f)
        state.to(state.open, if (open) 1f else 0f)
        state.fade(state.tone, if (open) 1f else 0f)
        state.fade(state.wash, if (!open) 0f else if (at == AddStage.Print) 1.33f else 1f)
        state.fade(state.veil, if (open) 1f else 0f, AddSprings.fade())
    }
    val closed by rememberUpdatedState(onClosed)
    val flying by rememberUpdatedState(busy)
    LaunchedEffect(open) {
        if (open) return@LaunchedEffect
        snapshotFlow { !flying && state.atRest && (if (state.reduced) state.veil.value else state.open.value) < .01f }.first { it }
        if (state.reduced) state.gone()
        // From the results page the panel closed on its ✕: the round key takes the button's shape before it is the button.
        state.to(state.shrunk, 0f, AddSprings.fast())
        snapshotFlow { state.shrunk.value == 0f && !state.shrunk.isRunning }.first { it }
        state.hush.snapTo(0f)
        state.taken = null
        closed()
        host?.hide(state)
    }
    AddPanelPredictiveBack(
        enabled = open,
        onProgress = { p -> if (state.reduced) Unit else if (onBack != null) state.peek.snapTo(p) else state.open.snapTo(1f - BackShrink * p) },
        onBack = { if (onBack != null) onBack() else close() },
        onCancel = {
            state.to(state.peek, 0f)
            state.to(state.open, 1f)
        },
    )

    // A hardware keyboard: focus comes into the panel and stays in it.
    val focus = remember { FocusRequester() }
    val input = LocalInputModeManager.current
    LaunchedEffect(open) { if (open && input.inputMode == InputMode.Keyboard) runCatching { focus.requestFocus() } }

    val closeLabel = stringResource(R.string.inbox_cd_close_sheet)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        val inside: @Composable (@Composable () -> Unit) -> Unit = { it ->
            CompositionLocalProvider(LocalLayoutDirection provides direction, content = it)
        }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = if (state.reduced) state.veil.value.coerceIn(0f, 1f) else 1f }
                .onPreviewKeyEvent { event ->
                    if (event.key != Key.Escape || !open) return@onPreviewKeyEvent false
                    // Both edges used up, the panel closing on the release: it can't reach the page underneath.
                    if (event.type == KeyEventType.KeyUp) if (onBack != null) onBack() else close()
                    true
                }
                .focusProperties { onExit = { if (open) cancelFocusChange() } }
                .focusGroup(),
        ) {
            // The page fades back; a tap on it closes the panel. It covers the page for TalkBack as well.
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        drawRect(colors.wash, alpha = (.7f * state.wash.value * state.open.value.coerceIn(0f, 1f)).coerceIn(0f, 1f))
                    }
                    .then(
                        if (open) {
                            Modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = closeLabel, onClick = close)
                                .semantics { contentDescription = closeLabel }
                                .focusProperties { canFocus = false }
                        } else {
                            Modifier
                        },
                    ),
            )
            inside { Box(Modifier.fillMaxSize()) { behind() } }
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val ground = state.frame?.ground?.let(state::facing)
                        shape = RectShape(ground)
                        clip = true
                    }
                    .drawBehind { drawRect(lerp(colors.button, colors.ground, state.tone.value.coerceIn(0f, 1f))) }
                    .semantics { paneTitle = title }
                    .draggable(
                        orientation = Orientation.Vertical,
                        enabled = open && layout.stage != AddStage.Print,
                        state = rememberDraggableState { by ->
                            val now = state.drag.value
                            val dp = by / density.density
                            state.set(state.drag, if (now + dp > 0f) now + dp else now + dp * .15f)
                        },
                        onDragStopped = { velocity ->
                            val pulled = state.drag.value
                            val speed = velocity / density.density
                            if (pulled > 72f || (pulled > 24f && speed > 500f)) {
                                state.to(state.drag, 0f, velocity = 0f)
                                close()
                            } else {
                                state.to(state.drag, 0f, velocity = speed)
                            }
                        },
                    ),
            ) {
                AddKey.entries.forEach { key -> faces[key.ordinal]?.let { Key(state, key, it, open && layout.stage == AddStage.Menu, colors, stageColor, inside) } }
                if (stage != null) {
                    Box(
                        Modifier.placed(state) { f -> f.keys.getOrNull(f.up) }.framed(state) { f -> f.keys.getOrNull(f.up) },
                        contentAlignment = Alignment.Center,
                    ) {
                        val at = state.stageSize
                        if (at != null) {
                            Box(Modifier.requiredSize(at.width.dp, (stageHeight ?: at.height).dp)) { inside { stage() } }
                        }
                    }
                }
                if (page != null) {
                    Box(
                        Modifier
                            .placed(state) { f -> f.page }
                            .framed(state) { f -> f.page }
                            .drawBehind { drawRect(colors.well, alpha = ramp(0f, .1f, state.page.value)) },
                        contentAlignment = Alignment.Center,
                    ) {
                        val at = state.stageSize
                        if (at != null) {
                            Box(Modifier.requiredSize(at.width.dp, at.height.dp).graphicsLayer { alpha = ramp(.35f, .9f, state.page.value) }) {
                                inside { page() }
                            }
                        }
                    }
                }
                if (rows != null) {
                    Box(Modifier.placed(state) { f -> f.rows }.graphicsLayer {
                            alpha = ramp(.35f, .85f, state.open.value) * (1f - ramp(0f, .35f, state.shrunk.value))
                        }.then(if (layout.stage == AddStage.Print) Modifier.clearAndSetSemantics {} else Modifier)) { inside { rows() } }
                }
                if (note != null) {
                    Box(Modifier.placed(state) { f -> f.note }.graphicsLayer { alpha = ramp(.35f, .85f, state.open.value) }) { inside { note() } }
                }
                if (cover != null) {
                    Box(
                        Modifier.placed(state) { f -> f.cover }.graphicsLayer { alpha = if (state.naming.value < .01f) 0f else 1f },
                        contentAlignment = Alignment.TopStart,
                    ) {
                        Box(
                            Modifier.wrapAtStart().requiredSize(NewCover.dp).graphicsLayer {
                                val scale = (state.frame?.cover?.w ?: 0f) / NewCover
                                transformOrigin = TransformOrigin(0f, 0f)
                                scaleX = scale
                                scaleY = scale
                            },
                        ) { inside { cover() } }
                    }
                }
                Box(
                    Modifier
                        .placed(state) { f -> f.bar }
                        .framed(state) { f -> f.bar }
                        .drawBehind { drawRect(barColor(state, colors)) },
                ) { inside { bar() } }
                CloseKey(state, closeLabel, open, close, colors, Modifier.focusRequester(focus))
            }
            inside { Box(Modifier.fillMaxSize()) { front() } }
        }
    }
}

private val NoFaces = List<AddKeyFace?>(AddKey.entries.size) { null }

/** How far back's preview shrinks the panel, at the gesture's end. */
private const val BackShrink = .45f

/** Opened with nothing to grow from (the window was made anew with the panel open). */
private fun AddPanelState.restore() {
    set(open, 1f)
    set(tone, 1f)
    set(wash, 1f)
    set(veil, 1f)
}

/** The bar's colour: the button's, the field's well, the ground as it hushes, the shutter's, and the ground between 保存 and the arrow. */
private fun barColor(state: AddPanelState, colors: AddPanelColors): Color {
    fun Float.at() = coerceIn(0f, 1f)
    val ground = lerp(colors.button, colors.ground, state.tone.value.at())
    var color = lerp(colors.button, colors.well, (state.open.value * state.tone.value).at())
    color = lerp(color, ground, (state.hush.value * 2f).at())
    color = lerp(color, colors.button, state.shutter.value.at())
    return lerp(color, ground, (state.split.value * 4f).at())
}

/** One of the ways in: its icon and its name on its part of the panel. */
@Composable
private fun Key(
    state: AddPanelState,
    key: AddKey,
    face: AddKeyFace,
    enabled: Boolean,
    colors: AddPanelColors,
    stageColor: Color?,
    inside: @Composable (@Composable () -> Unit) -> Unit,
) {
    val index = key.ordinal
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    LaunchedEffect(pressed) { state.to(state.pressed[index], if (pressed) 1f else 0f, AddSprings.fast()) }
    val haptics = rememberYoinHaptics()
    val quiet = key == AddKey.Audio
    Box(
        Modifier
            .placed(state) { it.keys[index] }
            .framed(state) { it.keys[index] }
            .graphicsLayer {
                // Lying in the button's corner while the panel holds only rows, or behind what another one has grown into.
                val others = state.grow.maxOf { if (it === state.grow[index]) 0f else it.value }
                val own = state.grow[index].value
                alpha = maxOf(ramp(0f, .3f, state.menu.value), ramp(0f, .1f, own)) * (1f - ramp(.7f, .98f, others - own))
            }
            .drawBehind {
                val rest = if (quiet) lerp(colors.button, colors.quiet, (state.open.value * state.menu.value).coerceIn(0f, 1f)) else colors.button
                drawRect(if (stageColor == null) rest else lerp(rest, stageColor, state.grow[index].value.coerceIn(0f, 1f)))
            }
            .then(
                if (enabled) {
                    Modifier.handPointer().clickable(source, null, role = Role.Button) {
                        haptics.performClick()
                        face.onClick()
                    }
                } else {
                    Modifier.clearAndSetSemantics {}
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        val at = state.keySizes.getOrNull(index)?.takeIf { it.width > 0f } ?: return@Box
        val fontScale = LocalDensity.current.fontScale
        val iconSize = if (quiet) 28 else 32
        Box(
            Modifier.requiredSize(at.width.dp, at.height.dp).graphicsLayer {
                alpha = (state.frame?.names?.get(index) ?: 0f).coerceIn(0f, 1f)
                val scale = mix(.3f, 1f, state.open.value * state.menu.value)
                scaleX = scale
                scaleY = scale
            },
            contentAlignment = Alignment.Center,
        ) {
            inside {
                val tint = if (quiet) colors.onGround else colors.onButton
                val name: @Composable () -> Unit = {
                    Text(
                        face.name,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                        color = tint,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val tall = at.height >= iconSize + 8 + 20 * fontScale + 16
                when {
                    tall -> Column(
                        Modifier.padding(horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(face.icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize.dp))
                        name()
                    }
                    // Low: beside each other where there is width, the icon alone where there isn't.
                    at.width > 150f -> Row(
                        Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(face.icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize.dp))
                        name()
                    }
                    else -> Icon(face.icon, contentDescription = face.name, tint = tint, modifier = Modifier.size(iconSize.dp))
                }
            }
        }
    }
}

/** The plus, turned into the panel's ✕. */
@Composable
private fun CloseKey(state: AddPanelState, label: String, open: Boolean, close: () -> Unit, colors: AddPanelColors, modifier: Modifier) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    LaunchedEffect(pressed) { state.to(state.buttonPressed, if (pressed) 1f else 0f, AddSprings.fast()) }
    Box(
        Modifier.placed(state) { it.close }
            .then(modifier)
            .handPointer()
            .clickable(source, null, enabled = open, role = Role.Button, onClick = close)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            YoinSymbols.Add,
            contentDescription = null,
            tint = lerp(colors.onButton, colors.onGround, state.tone.value.coerceIn(0f, 1f)),
            modifier = Modifier.size(28.dp).graphicsLayer {
                rotationZ = 45f * state.open.value
                val scale = 1f - .1f * state.buttonPressed.value * state.open.value.coerceIn(0f, 1f)
                scaleX = scale
                scaleY = scale
            },
        )
    }
}

/** At [rect] this frame, exactly its size; nowhere when there is none. */
internal fun Modifier.placed(state: AddPanelState, rect: (AddFrame) -> AddRect?): Modifier = layout { measurable, _ ->
    val at = state.frame?.let(rect)?.let(state::facing)
    if (at == null || at.w < .5f || at.h < .5f) return@layout layout(0, 0) {}
    val left = (at.x * density).roundToInt()
    val top = (at.y * density).roundToInt()
    val width = ((at.x + at.w) * density).roundToInt() - left
    val height = ((at.y + at.h) * density).roundToInt() - top
    val placeable = measurable.measure(Constraints.fixed(width.coerceAtLeast(0), height.coerceAtLeast(0)))
    layout(width, height) { placeable.place(left, top) }
}

/** Cut to [rect]'s corners this frame. */
internal fun Modifier.framed(state: AddPanelState, rect: (AddFrame) -> AddRect?): Modifier = graphicsLayer {
    shape = CornersShape(state.frame?.let(rect)?.let(state::facing))
    clip = true
}

/** Lets a child larger than its place start at its corner instead of being centred on it. */
private fun Modifier.wrapAtStart(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(Constraints())
    layout(constraints.minWidth, constraints.minHeight) { placeable.place(0, 0) }
}

/** A rectangle's own corners, whatever the size it is drawn at. */
@Immutable
internal data class CornersShape(val tl: Float, val tr: Float, val br: Float, val bl: Float) : Shape {
    constructor(all: Float) : this(all, all, all, all)
    constructor(rect: AddRect?) : this(rect?.tl ?: 0f, rect?.tr ?: 0f, rect?.br ?: 0f, rect?.bl ?: 0f)

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val most = size.minDimension / 2
        fun corner(r: Float) = CornerRadius((r * density.density).coerceIn(0f, most))
        return Outline.Rounded(RoundRect(0f, 0f, size.width, size.height, corner(tl), corner(tr), corner(br), corner(bl)))
    }
}

/** A rounded rectangle inside a layer of any size: the panel, cut out of the window-sized layer it is drawn in. */
@Immutable
private data class RectShape(val rect: AddRect?) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        rect?.let { Outline.Rounded(it.roundRect(density.density)) } ?: Outline.Rectangle(Rect.Zero)
}
