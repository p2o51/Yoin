@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox.image

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.addpanel.AddPanelSymbols
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.inbox.KeyShape
import com.gpo.yoin.ui.inbox.isSubmitKey
import com.gpo.yoin.ui.inbox.rememberArrival
import com.gpo.yoin.ui.inbox.rememberInboxSprings
import com.gpo.yoin.ui.theme.YoinMotion
import kotlin.math.roundToInt

private const val ToolGap = 4f

/** How the keys under the picture lie: one row; or, where the type is too large for that, the second key under the first. */
internal class ImageToolsLook(val key: Float, val stacked: Boolean) {
    val height: Float get() = if (stacked) 2 * key + ToolGap else key
}

@Composable
internal fun rememberToolsLook(narrow: Boolean): ImageToolsLook {
    val density = LocalDensity.current
    val line = with(density) { MaterialTheme.typography.titleMedium.lineHeight.toDp().value }
    return ImageToolsLook(key = maxOf(56f, line + 24f), stacked = narrow && density.fontScale > StackedFrom)
}

/**
 * The keys under the picture: 分词, Google Lens and ⋯. While words are chosen the first is the field they come into and the
 * second ↓, which sends them to the list ([beside]: it, or 完成 that takes them in its place, is at the end side, and so does the arrow point); while one song is
 * put right, its words and the way back. The keys turn into each other where they are, and ⋯ stays.
 *
 * [fieldWidth] is told how wide the field is, for what falls out of it.
 */
@Composable
internal fun BoxScope.ImageTools(
    state: InboxImageScreenState,
    live: LivePlan,
    look: ImageToolsLook,
    beside: Boolean,
    more: Boolean,
    actions: InboxImageActions,
    onLens: () -> Unit,
    onMore: () -> Unit,
    fieldWidth: (Float) -> Unit,
) {
    val mode = state.mode
    val up = !state.busy && mode != ImageMode.Playlists
    val there = rememberArrival(up)
    val gone by remember { derivedStateOf { there.value < .01f } }
    if (!up && gone) return
    val springs = rememberInboxSprings()
    val scheme = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    val typing = state.words != null
    val field = animateFloatAsState(if (typing) 1f else 0f, springs.close, label = "inboxImageField")
    val keys by remember { derivedStateOf { field.value < .99f } }
    val fields by remember { derivedStateOf { field.value > .01f } }
    val wordless = state.picture?.wordless != false
    // How wide the second key is, a share of what the two have (0 … 1), or fixed, dp.
    val part = animateFloatAsState(
        targetValue = when {
            look.stacked -> 0f
            mode == ImageMode.Words -> -look.key * 1.7f
            mode == ImageMode.Fix -> -look.key
            wordless -> 1f
            else -> LensPart
        }.let { if (it < 0f) -it else it * (live.toolsWidth.targetValue - look.key - 2 * ToolGap - if (it == 1f) look.key else 0f) },
        animationSpec = springs.place,
        label = "inboxImageSecond",
    )
    val sources = remember { List(3) { MutableInteractionSource() } }
    val presses = sources.map { rememberPress(it) }
    val lead = leadingTool(state)
    val full = !state.words?.query.isNullOrBlank()
    val quiet = scheme.imageQuiet
    val first by animateColorAsState(
        if (typing) scheme.surfaceContainerHighest else if (lead == ImageTool.Words) scheme.primary else quiet,
        YoinMotion.effectsSpring(),
        label = "inboxImageFirst",
    )
    val secondFilled = mode == ImageMode.Words && full || lead == ImageTool.Lens
    val second by animateColorAsState(if (secondFilled) scheme.primary else quiet, YoinMotion.effectsSpring(), label = "inboxImageSecondGround")
    val secondInk by animateColorAsState(if (secondFilled) scheme.onPrimary else scheme.onSurface, YoinMotion.effectsSpring(), label = "inboxImageSecondInk")
    val moreLabel = stringResource(R.string.inbox_image_more)
    // A picture without words: the name is typed, so the field is ready for it.
    var type by remember { mutableStateOf(false) }
    Layout(
        modifier = Modifier
            .align(AbsoluteAlignment.TopLeft)
            .at({ live.toolsLeft.value }, { live.toolsTop.value }, { live.toolsWidth.value }, { live.toolsHeight.value })
            .graphicsLayer {
                val v = there.value.coerceAtLeast(0f)
                scaleX = .9f + .1f * v
                scaleY = scaleX
                alpha = v.coerceIn(0f, 1f)
            }
            .then(if (up) Modifier else Modifier.clearAndSetSemantics {}),
        content = {
            Box(
                Modifier
                    .clip(remember { KeyShape(first = true, last = false) { presses[0]() } })
                    .drawBehind { drawRect(first) },
            ) {
                if (keys) {
                    ToolKey(
                        icon = if (wordless) YoinSymbols.Edit else AddPanelSymbols.Words,
                        word = stringResource(R.string.inbox_image_tools_words).takeUnless { wordless },
                        label = stringResource(if (wordless) R.string.inbox_image_type_name else R.string.inbox_image_tools_words),
                        ink = if (lead == ImageTool.Words) scheme.onPrimary else scheme.onSurface,
                        source = sources[0],
                        enabled = !typing,
                        shown = { 1f - step(0f, .6f, field.value) },
                    ) {
                        type = wordless
                        actions.openWords(null)
                    }
                }
                if (typing || fields) {
                    WordsField(state, { step(.4f, 1f, field.value) }, typing, focus, type, { type = false }, actions)
                }
            }
            Box(
                Modifier
                    .clip(remember(look.stacked) { KeyShape(first = look.stacked, last = look.stacked) { presses[1]() } })
                    .drawBehind { drawRect(second) },
            ) {
                if (keys) {
                    ToolKey(
                        icon = AddPanelSymbols.Lens,
                        word = stringResource(R.string.inbox_image_tools_lens),
                        label = stringResource(R.string.inbox_image_tools_lens),
                        ink = secondInk,
                        source = sources[1],
                        enabled = !typing,
                        shown = { 1f - step(0f, .6f, field.value) },
                        onClick = onLens,
                    )
                }
                if (typing || fields) {
                    // On its way out it is still what it was.
                    var fixing by remember { mutableStateOf(mode == ImageMode.Fix) }
                    if (typing) fixing = mode == ImageMode.Fix
                    val down = if (beside) AddPanelSymbols.Next else AddPanelSymbols.Down
                    ToolKey(
                        icon = if (fixing) YoinSymbols.Close else down,
                        word = null,
                        label = stringResource(if (fixing) R.string.inbox_rename_cancel else R.string.inbox_image_add_to_list),
                        ink = secondInk,
                        source = sources[1],
                        enabled = typing && (fixing || full),
                        shown = { step(.4f, 1f, field.value) },
                    ) { if (fixing) actions.showSongs() else actions.drop() }
                }
            }
            Box(
                Modifier
                    .clip(remember { KeyShape(first = false, last = true) { presses[2]() } })
                    .drawBehind { drawRect(quiet) },
            ) {
                // The menu grows out of it, and is it while it is open.
                ToolKey(YoinSymbols.MoreHorizontal, null, moreLabel, scheme.onSurface, sources[2], enabled = !more, shown = { 1f }, onClick = onMore)
            }
        },
    ) { measurables, constraints ->
        val gap = ToolGap.dp.toPx()
        val key = look.key.dp.toPx()
        val whole = constraints.maxWidth.toFloat()
        // A pressed key takes a little of its neighbour.
        val give = ToolGive.dp.toPx()
        val p = presses.map { it().coerceIn(0f, 1f) }
        val high = if (look.stacked) ((constraints.maxHeight - gap) / 2).roundToInt().coerceAtLeast(0) else constraints.maxHeight
        val end = (key + give * (p[2] - p[0].coerceAtLeast(if (look.stacked) 0f else p[1]))).coerceAtLeast(0f)
        val b = if (look.stacked) whole else (part.value.dp.toPx() + give * (p[1] - p[0])).coerceAtLeast(0f)
        val a = if (look.stacked) whole - end - gap else (whole - end - b - 2 * gap).coerceAtLeast(0f)
        fieldWidth(a.toDp().value)
        fun fixed(w: Float) = Constraints.fixed(w.roundToInt().coerceAtLeast(0), high)
        val placed = listOf(measurables[0].measure(fixed(a)), measurables[1].measure(fixed(b)), measurables[2].measure(fixed(end)))
        layout(constraints.maxWidth, constraints.maxHeight) {
            placed[0].placeRelative(0, 0)
            if (look.stacked) placed[1].placeRelative(0, high + gap.roundToInt()) else placed[1].placeRelative((a + gap).roundToInt(), 0)
            placed[2].placeRelative((whole - end).roundToInt(), 0)
        }
    }
}

@Composable
private fun ToolKey(
    icon: ImageVector,
    word: String?,
    label: String,
    ink: Color,
    source: MutableInteractionSource,
    enabled: Boolean,
    shown: () -> Float,
    onClick: () -> Unit,
) {
    val haptics = rememberYoinHaptics()
    Row(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = shown() }
            .handPointer(enabled = enabled)
            .clickable(source, null, enabled = enabled, role = Role.Button) {
                haptics.performClick()
                onClick()
            }
            .semantics { contentDescription = label }
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PoppingIcon(icon, ink)
        if (word != null) {
            Text(
                word,
                style = MaterialTheme.typography.titleMedium,
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp).clearAndSetSemantics {},
            )
        }
    }
}

/** The words chosen, or typed. */
@Composable
private fun WordsField(
    state: InboxImageScreenState,
    shown: () -> Float,
    enabled: Boolean,
    focus: FocusRequester,
    type: Boolean,
    onTyping: () -> Unit,
    actions: InboxImageActions,
) {
    val scheme = MaterialTheme.colorScheme
    val keyboard = LocalFocusManager.current
    val style = MaterialTheme.typography.titleMedium
    var text by remember { mutableStateOf(state.words?.query.orEmpty().let { TextFieldValue(it, TextRange(it.length)) }) }
    // Typed here and still on its way back: letters follow each other faster than that.
    val sent = remember { ArrayDeque<String>() }
    val query = state.words?.query
    val adding = state.mode == ImageMode.Words
    LaunchedEffect(query) {
        if (query == null) return@LaunchedEffect
        val back = sent.indexOf(query)
        if (back >= 0) {
            repeat(back + 1) { sent.removeFirst() }
        } else {
            // Not typed here: chosen on the picture, or gone to the list.
            sent.clear()
            if (query != text.text) text = TextFieldValue(query, TextRange(query.length))
        }
    }
    fun change(to: TextFieldValue) {
        val changed = to.text != text.text
        text = to
        if (changed) {
            sent.addLast(to.text)
            actions.setQuery(to.text)
        }
    }
    fun submit() {
        // One name after another can be typed: the keyboard stays.
        if (adding) actions.drop() else keyboard.clearFocus()
    }
    LaunchedEffect(enabled) { if (!enabled) keyboard.clearFocus() }
    // Another song's words: they are looked for already, and the keyboard would come up over what they find.
    LaunchedEffect(adding, state.words?.target) { if (!type) keyboard.clearFocus() }
    LaunchedEffect(type) {
        if (type) {
            focus.requestFocus()
            onTyping()
        }
    }
    val label = stringResource(R.string.inbox_image_words_chosen)
    val full = text.text.isNotBlank()
    val clears = adding && full
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = shown() }
            .then(if (enabled) Modifier else Modifier.clearAndSetSemantics {}),
    ) {
        BasicTextField(
            value = text,
            onValueChange = ::change,
            enabled = enabled,
            singleLine = true,
            textStyle = style.copy(color = scheme.onSurface),
            cursorBrush = SolidColor(scheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = if (adding) ImeAction.Done else ImeAction.Search),
            keyboardActions = KeyboardActions(onDone = { submit() }, onSearch = { submit() }),
            decorationBox = { inner -> Box(Modifier.fillMaxSize().padding(start = 24.dp, end = if (clears) 52.dp else 16.dp), contentAlignment = Alignment.CenterStart) { inner() } },
            modifier = Modifier.fillMaxSize().focusRequester(focus).semantics { contentDescription = label }.onPreviewKeyEvent { event ->
                if (!event.isSubmitKey()) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyUp) submit()
                true
            },
        )
        val clearing = rememberArrival(clears)
        val clear by remember { derivedStateOf { clearing.value > .01f } }
        if (clears || clear) {
            Box(
                Modifier.align(Alignment.CenterEnd).padding(end = 4.dp).size(48.dp).graphicsLayer {
                    scaleX = clearing.value.coerceAtLeast(0f)
                    scaleY = scaleX
                }
                    .clip(CircleShape)
                    .handPointer()
                    .clickable(enabled = clears, role = Role.Button) { change(TextFieldValue("")) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(YoinSymbols.Close, contentDescription = stringResource(R.string.inbox_bigbang_none), tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** Google Lens has the longer name. */
private const val LensPart = .56f
private const val StackedFrom = 1.3f
private const val ToolGive = 10f
