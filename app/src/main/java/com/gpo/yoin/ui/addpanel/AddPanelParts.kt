@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase
@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.gpo.yoin.ui.addpanel

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.inbox.isSubmitKey
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What is being looked for: one shape turning into the next, until the cover grows out of it. */
@Composable
internal fun AddLoader(modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val shapes = remember {
        listOf(
            MaterialShapes.Cookie12Sided,
            MaterialShapes.Cookie4Sided,
            MaterialShapes.Clover4Leaf,
            MaterialShapes.Cookie9Sided,
            MaterialShapes.Circle,
        )
    }
    // M3 draws the shape at 38/48 of its box.
    LoadingIndicator(modifier = modifier.size(size * (48f / 38f)), color = MaterialTheme.colorScheme.primary, polygons = shapes)
}

/** A line of what the panel found, under the photo or over the field. */
@Immutable
internal sealed interface AddRow {
    /** Still being looked for. */
    data object Seeking : AddRow

    data class Song(
        val key: String,
        val title: String,
        val line: String,
        val coverUrl: String?,
        val round: Boolean = false,
        /** In the Inbox already: the plus is a check. */
        val added: Boolean = false,
        /** What the plus says to TalkBack, and what the check does. */
        val addLabel: String,
        val addedLabel: String,
        val onAdd: (() -> Unit)? = null,
    ) : AddRow

    /** What went wrong, or another way on: words, with [action] at their end. */
    data class Words(val text: String, val icon: ImageVector? = null, val action: ImageVector? = null, val actionLabel: String? = null, val onClick: (() -> Unit)? = null) : AddRow
}

/** [AddPanelState.startOf]'s name for the row still looking. */
internal const val SeekingStart = "seeking"

/** A row's height, dp: the prototype's 64, more once its two lines need it. */
@Composable
internal fun addRowHeight(): Float {
    val type = MaterialTheme.typography
    return with(LocalDensity.current) { (type.titleSmall.lineHeight.toDp() + type.bodySmall.lineHeight.toDp()).value + 20f }.coerceAtLeast(64f)
}

@Stable
private class RowSlot(val id: Int, row: AddRow) {
    var row by mutableStateOf(row)
    var leaving by mutableStateOf(false)
}

/**
 * [rows], each coming in and going out on its own: the first keeps its place as what was looked for turns into what was
 * found, the cover growing out of the shape that was looking. [flightKey] names a row's cover for what flies from it.
 */
@Composable
internal fun BoxScope.AddRows(state: AddPanelState, rows: List<AddRow>) {
    val slots = remember { mutableStateListOf<RowSlot>() }
    var next by remember { mutableStateOf(0) }
    LaunchedEffect(rows) {
        val live = slots.filter { !it.leaving }
        rows.forEachIndexed { i, row ->
            val slot = live.getOrNull(i)
            if (slot != null) slot.row = row else slots += RowSlot(next++, row)
        }
        live.drop(rows.size).forEach { it.leaving = true }
    }
    val height = addRowHeight()
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        slots.forEachIndexed { index, slot ->
            key(slot.id) { Slot(state, slot, index, height) { slots.remove(slot) } }
        }
    }
}

@Composable
private fun Slot(state: AddPanelState, slot: RowSlot, index: Int, height: Float, onGone: () -> Unit) {
    val here = remember { Animatable(0f) }
    val loader = remember { Animatable(0f) }
    val cover = remember { Animatable(0f) }
    val words = remember { Animatable(0f) }
    val plus = remember { Animatable(0f) }
    val row = slot.row
    val kind = row::class
    LaunchedEffect(kind, slot.leaving) {
        suspend fun Animatable<Float, *>.go(target: Float, after: Long = 0) {
            if (state.reduced) return snapTo(target)
            delay(after)
            animateTo(target, if (this === here || this === words) AddSprings.move() else AddSprings.fast())
        }
        if (slot.leaving) {
            launch { loader.go(0f) }
            if (state.reduced) here.snapTo(0f) else here.animateTo(0f, AddSprings.fade())
            onGone()
            return@LaunchedEffect
        }
        // Several found at once come one after another.
        val turn = if (row is AddRow.Seeking) 0L else index * 90L
        launch { here.go(1f, turn) }
        launch { loader.go(if (row is AddRow.Seeking) 1f else 0f, if (row is AddRow.Seeking) 90 else turn) }
        launch { cover.go(if (row is AddRow.Song) 1f else 0f, turn + 60) }
        launch { words.go(if (row is AddRow.Seeking) 0f else 1f, turn + 110) }
        launch { plus.go(if (row is AddRow.Seeking) 0f else 1f, turn + 170) }
    }
    Box(
        Modifier.fillMaxWidth().height(height.dp).graphicsLayer {
            alpha = ramp(.05f, .7f, here.value)
            translationY = (1f - here.value) * 24.dp.toPx()
        },
    ) {
        Box(
            with(state) { Modifier.flightStart(SeekingStart) }.width(64.dp).fillMaxSize().padding(8.dp).graphicsLayer {
                scaleX = loader.value.coerceAtLeast(0f)
                scaleY = scaleX
                // What was looked for is on its way out of the panel already.
                alpha = if (loader.value < .01f || state.taken != null) 0f else 1f
            },
            contentAlignment = Alignment.Center,
        ) {
            if (row is AddRow.Seeking || loader.value > .01f) AddLoader()
        }
        when (row) {
            AddRow.Seeking -> Unit
            is AddRow.Song -> {
                val shape = if (row.round) CircleShape else YoinArtworkShapes.Thumb
                ExpressiveMediaArtwork(
                    model = row.coverUrl,
                    contentDescription = null,
                    shape = shape,
                    fallbackIcon = YoinSymbols.MusicNote,
                    tonalElevation = 0.dp,
                    requestSizePx = 160,
                    modifier = with(state) { Modifier.flightStart(row.key) }
                        .align(Alignment.CenterStart)
                        .padding(start = 8.dp)
                        .size(48.dp)
                        .graphicsLayer {
                            alpha = if (state.taken == row.key) 0f else 1f
                            scaleX = cover.value.coerceAtLeast(0f)
                            scaleY = scaleX
                        },
                )
                RowWords(row.title, row.line, 72, { words.value })
                PlusKey(row, { plus.value }, Modifier.align(Alignment.CenterEnd).padding(end = 8.dp))
            }
            is AddRow.Words -> {
                val haptics = rememberYoinHaptics()
                val tap = row.onClick
                Row(
                    Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .then(
                            if (tap != null) {
                                Modifier.handPointer().clickable(onClickLabel = row.actionLabel, role = Role.Button) {
                                    haptics.performClick()
                                    tap()
                                }
                            } else {
                                Modifier
                            },
                        )
                        .graphicsLayer {
                            alpha = ramp(.1f, .9f, words.value)
                            translationX = (1f - words.value) * -16.dp.toPx()
                        }
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (row.icon != null) {
                        Icon(row.icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
                        Box(Modifier.width(24.dp))
                    }
                    Text(
                        row.text,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (row.action != null) {
                        Icon(row.action, contentDescription = row.actionLabel, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                    }
                }
            }
        }
    }
}

/** A title over its line, [start] dp in, coming in from the left behind its cover. */
@Composable
internal fun BoxScope.RowWords(title: String, line: String, start: Int, shown: () -> Float, end: Int = 64) {
    Column(
        Modifier
            .align(Alignment.CenterStart)
            .fillMaxWidth()
            .padding(start = start.dp, end = end.dp)
            .graphicsLayer {
                alpha = ramp(.1f, .9f, shown())
                translationX = (1f - shown()) * -16.dp.toPx()
            }
            .semantics(mergeDescendants = true) {},
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (line.isNotBlank()) {
            Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The plus of a found song; once it is in, a check on the primary colour. */
@Composable
internal fun PlusKey(row: AddRow.Song, shown: () -> Float, modifier: Modifier = Modifier) {
    val haptics = rememberYoinHaptics()
    val colors = addPanelColors()
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 1f else 0f, AddSprings.fast(), label = "addPlusPress")
    val on by animateFloatAsState(if (row.added) 1f else 0f, AddSprings.slowFade(), label = "addPlusOn")
    val pop = remember { Animatable(1f) }
    val before = remember { mutableStateOf(row.added) }
    LaunchedEffect(row.added) {
        if (row.added == before.value) return@LaunchedEffect
        before.value = row.added
        pop.snapTo(.7f)
        pop.animateTo(1f, AddSprings.fast())
    }
    val live = !row.added && row.onAdd != null
    Box(
        modifier
            .size(48.dp)
            .graphicsLayer {
                val scale = (shown() * pop.value * (1f - .06f * press)).coerceAtLeast(0f)
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .drawBehind { drawRect(lerp(colors.button, colors.primary, on)) }
            .handPointer(enabled = live)
            .clickable(source, null, enabled = live, role = Role.Button) {
                haptics.performConfirm()
                row.onAdd?.invoke()
            }
            .semantics {
                contentDescription = "${row.addLabel} ${row.title}"
                if (row.added) stateDescription = row.addedLabel
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (row.added) YoinSymbols.Check else YoinSymbols.Add,
            contentDescription = null,
            tint = lerp(colors.onButton, colors.onPrimary, on),
            modifier = Modifier.size(24.dp),
        )
    }
}

/**
 * The panel's field: [placeholder] while empty with [onPaste] at its end; with words, the round key that hands them on
 * ([submitIcon], [submitLabel]; the keyboard's Done and a hardware Enter too).
 */
@Composable
internal fun AddField(
    state: AddPanelState,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    submitIcon: ImageVector,
    submitLabel: String,
    onSubmit: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    leading: ImageVector? = null,
    onPaste: (() -> Unit)? = null,
    pasteLabel: String = "",
    focus: FocusRequester = remember { FocusRequester() },
    multiline: Boolean = false,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    pasteModifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val go by animateFloatAsState(if (value.isNotBlank()) 1f else 0f, AddSprings.fast(), label = "addFieldGo")
    val style = MaterialTheme.typography.bodyLarge
    val lines = if (multiline && LocalDensity.current.fontScale < 1.3f) 2 else 1
    Box(
        modifier.fillMaxSize().graphicsLayer {
            alpha = ramp(.4f, .9f, state.open.value) * (1f - ramp(0f, .3f, state.shutter.value)) *
                (1f - ramp(0f, .3f, state.hush.value)) * (1f - ramp(0f, .3f, state.split.value))
        }.then(if (enabled) Modifier else Modifier.clearAndSetSemantics {}),
    ) {
        if (leading != null) {
            Icon(
                leading,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 20.dp).size(24.dp),
            )
        }
        Box(
            Modifier.align(Alignment.CenterStart).fillMaxWidth().padding(start = if (leading != null) 60.dp else 24.dp, end = 64.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) {
                Text(placeholder, style = style, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = !multiline,
                maxLines = lines,
                textStyle = style.copy(color = scheme.onSurface),
                cursorBrush = SolidColor(scheme.primary),
                keyboardOptions = KeyboardOptions(capitalization = capitalization, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSubmit() }),
                // A hardware Enter is the keyboard's Done (Shift+Enter still breaks the line). Both its edges are used
                // up here and it runs on the release, so the release can't land on the page under a panel just closed.
                modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = placeholder }.onPreviewKeyEvent { event ->
                    if (!event.isSubmitKey()) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyUp) onSubmit()
                    true
                },
            )
        }
        if (onPaste != null && go < .99f) {
            RoundKey(
                icon = AddPanelSymbols.Paste,
                label = pasteLabel,
                onClick = onPaste,
                enabled = enabled && value.isBlank(),
                scale = { 1f - go },
                modifier = pasteModifier.align(Alignment.CenterEnd).padding(end = 8.dp),
            )
        }
        if (go > .01f) {
            RoundKey(
                icon = submitIcon,
                label = submitLabel,
                onClick = onSubmit,
                enabled = enabled && value.isNotBlank(),
                filled = true,
                scale = { go },
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 8.dp),
            )
        }
    }
}

/** A round 48dp key; [filled] on the primary colour. */
@Composable
internal fun RoundKey(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    filled: Boolean = false,
    scale: () -> Float = { 1f },
) {
    val scheme = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 1f else 0f, AddSprings.fast(), label = "addRoundPress")
    Box(
        modifier
            .size(48.dp)
            .graphicsLayer {
                val s = (scale() * (1f - .06f * press)).coerceAtLeast(0f)
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .then(if (filled) Modifier.background(scheme.primary) else Modifier)
            .handPointer(enabled = enabled)
            .clickable(source, null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = if (filled) scheme.onPrimary else scheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
    }
}

/** One of the bar's two halves: a capsule with an icon and a word, or a round key with an icon. */
@Immutable
internal class AddAction(val icon: ImageVector, val label: String, val onClick: () -> Unit)

/**
 * The bar in two: [first] a capsule with its word on the primary colour, [second] a round key beside it, both drawn out of
 * the bar as it parts ([AddPanelState.split]).
 */
@Composable
internal fun SplitBar(state: AddPanelState, first: AddAction, second: AddAction?, enabled: Boolean) {
    val colors = addPanelColors()
    val density = LocalDensity.current
    Layout(
        modifier = Modifier.fillMaxSize().then(if (enabled) Modifier else Modifier.clearAndSetSemantics {}),
        content = {
            Half(state, first, enabled, wide = true, colors, beside = second != null)
            if (second != null) Half(state, second, enabled, wide = false, colors)
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val part = state.split.value
        if (part < .01f || width == 0) return@Layout layout(width, height) {}
        val full = state.places?.bar?.let { (it.w * density.density).roundToInt() } ?: width
        // Both draw in with the bar (back's preview), and neither leaves it.
        val share = (width / full.coerceAtLeast(1).toFloat()).coerceAtMost(1f)
        val whole = 64.dp.roundToPx()
        val round = (whole * share).roundToInt()
        val gap = (8.dp.roundToPx() * share).roundToInt()
        val room = full - if (second != null) whole + 8.dp.roundToPx() else 0
        val word = (measurables[0].maxIntrinsicWidth(64.dp.roundToPx()).coerceIn(128.dp.roundToPx(), max(room, 128.dp.roundToPx())) * share).roundToInt()
        val half = if (second == null) width else width / 2
        val one = mix(half.toFloat(), word.toFloat(), part).roundToInt().coerceAtLeast(0)
        val left = measurables[0].measure(Constraints.fixed(one, height))
        val right = measurables.getOrNull(1)?.measure(Constraints.fixed(mix(half.toFloat(), round.toFloat(), part).roundToInt().coerceAtLeast(0), height))
        layout(width, height) {
            left.placeRelative(0, 0)
            right?.placeRelative(mix(half.toFloat(), (word + gap).toFloat(), part).roundToInt(), 0)
        }
    }
}

@Composable
private fun Half(state: AddPanelState, action: AddAction, enabled: Boolean, wide: Boolean, colors: AddPanelColors, beside: Boolean = false) {
    val haptics = rememberYoinHaptics()
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 1f else 0f, AddSprings.fast(), label = "addHalfPress")
    Box(
        Modifier
            .graphicsLayer {
                shape = CornersShape(mix(32f, 20f, press.coerceIn(0f, 1f)))
                clip = true
            }
            .drawBehind { drawRect(if (wide) lerp(colors.button, colors.primary, state.split.value.coerceIn(0f, 1f)) else colors.button) }
            .handPointer(enabled = enabled)
            .clickable(source, null, enabled = enabled, role = Role.Button) {
                haptics.performClick()
                action.onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        val tint = if (wide) colors.onPrimary else colors.onButton
        // At the largest fonts the word takes the air around it.
        val large = LocalDensity.current.fontScale >= 1.6f
        val word = MaterialTheme.typography.titleMedium
        Row(
            Modifier.graphicsLayer { alpha = ramp(.45f, .95f, state.split.value) * ramp(.35f, .85f, state.open.value) }.wordAtRest(state, beside).padding(horizontal = if (!wide) 0.dp else if (large) 14.dp else 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(action.icon, contentDescription = action.label.takeUnless { wide }, tint = tint, modifier = Modifier.size(24.dp))
            if (wide) {
                Text(
                    action.label,
                    style = if (large) word.copy(fontSize = word.fontSize * .88f) else word,
                    color = tint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = if (large) 4.dp else 8.dp),
                )
            }
        }
    }
}

/** A key's word laid out as it is at rest, in its middle: it isn't cut short in the moment the key swings under its size. */
private fun Modifier.wordAtRest(state: AddPanelState, beside: Boolean) = layout { measurable, constraints ->
    val bar = state.places?.bar
    if (bar == null || !constraints.hasBoundedWidth) {
        val placeable = measurable.measure(constraints)
        return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
    val room = (bar.w * density).roundToInt() - if (beside) (64.dp + 8.dp).roundToPx() else 0
    val width = maxOf(constraints.maxWidth, minOf(measurable.maxIntrinsicWidth(constraints.maxHeight), room))
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = width))
    val seen = placeable.width.coerceAtMost(constraints.maxWidth)
    layout(seen, placeable.height) { placeable.place((seen - placeable.width) / 2, 0) }
}

/** What went wrong, or what has to be decided, in the stage: words and what to do about them, nothing else. */
@Composable
internal fun StageWords(text: String, modifier: Modifier = Modifier, body: String? = null, icon: ImageVector? = null, actions: @Composable () -> Unit = {}) {
    val here = remember { Animatable(0f) }
    LaunchedEffect(Unit) { here.animateTo(1f, AddSprings.move()) }
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier
            .graphicsLayer {
                alpha = ramp(.05f, .7f, here.value)
                translationY = (1f - here.value) * 24.dp.toPx()
            }
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = scheme.onPrimaryContainer, modifier = Modifier.padding(bottom = 12.dp).size(32.dp))
        }
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            color = scheme.onPrimaryContainer,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 320.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (body != null) {
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onPrimaryContainer.copy(alpha = .8f),
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 320.dp).padding(top = 8.dp),
            )
        }
        actions()
    }
}
