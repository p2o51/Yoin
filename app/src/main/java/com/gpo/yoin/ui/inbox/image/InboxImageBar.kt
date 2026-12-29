@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox.image

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.addpanel.AddLoader
import com.gpo.yoin.ui.addpanel.AddPanelSymbols
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.inbox.KeyShape
import com.gpo.yoin.ui.inbox.isSubmitKey
import com.gpo.yoin.ui.inbox.rememberInboxSprings
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * The page's bar: its keys ([imageKeys]), the first the widest; the field they turn into while words or a new
 * playlist's name are typed, with a way back beside it; a loader while the picture is read.
 */
@Composable
internal fun BoxScope.ImageBar(
    state: InboxImageScreenState,
    live: LivePlan,
    actions: InboxImageActions,
    onLens: () -> Unit,
    onPaste: () -> String?,
) {
    val springs = rememberInboxSprings()
    val typing = state.mode != ImageMode.Songs
    val field = remember { Animatable(if (typing) 1f else 0f) }
    LaunchedEffect(typing) { field.animateTo(if (typing) 1f else 0f, springs.place) }
    // 搜索 on a picture without words: there is nothing to tap, so the field is ready to be typed in.
    var type by remember { mutableStateOf(false) }
    Box(
        Modifier
            .align(AbsoluteAlignment.TopLeft)
            .at({ live.columnLeft.value }, { live.barTop.value }, { live.columnWidth.value }, { ImageBarHeight }),
    ) {
        BarLoader(state.busy)
        BarKeys(state, imageKeys(state), typing, { field.value }) { key ->
            when (key) {
                ImageKey.Play -> actions.playAll()
                ImageKey.SaveAll -> actions.saveAll()
                ImageKey.ToPlaylist -> actions.openPlaylists()
                ImageKey.PickWords -> actions.openWords(null)
                ImageKey.TypeWords -> {
                    type = true
                    actions.openWords(null)
                }
                ImageKey.Lens -> onLens()
                ImageKey.Reread -> actions.reread()
                ImageKey.LookAgain -> actions.lookAgain()
                ImageKey.Reconnect -> actions.reconnect()
                ImageKey.AddAccount -> actions.addAccount()
                ImageKey.Archive -> actions.archive()
                ImageKey.Downloading -> Unit
            }
        }
        if (typing || field.value > .01f) BarField(state, { field.value }, typing, type, { type = false }, actions, onPaste)
    }
}

@Composable
private fun BoxScope.BarLoader(busy: Boolean) {
    val springs = rememberInboxSprings()
    val there = remember { Animatable(0f) }
    LaunchedEffect(busy) { there.animateTo(if (busy) 1f else 0f, springs.quick) }
    if (!busy && there.value < .01f) return
    Box(
        Modifier.align(Alignment.Center).graphicsLayer {
            scaleX = there.value.coerceAtLeast(0f)
            scaleY = scaleX
        },
    ) { AddLoader(size = 44.dp) }
}

@Composable
private fun BarKeys(state: InboxImageScreenState, keys: List<ImageKey>, typing: Boolean, field: () -> Float, onKey: (ImageKey) -> Unit) {
    if (keys.isEmpty()) return
    val sources = remember { ImageKey.entries.associateWith { MutableInteractionSource() } }
    val presses = keys.map { key(it) { rememberPress(sources.getValue(it)) } }
    val scheme = MaterialTheme.colorScheme
    Layout(
        modifier = Modifier
            .fillMaxSize()
            // On its way into the field and back it still stands under it.
            .graphicsLayer { alpha = if (field() > .99f) 0f else 1f }
            .then(if (typing) Modifier.clearAndSetSemantics {} else Modifier),
        content = {
            keys.forEachIndexed { i, key ->
                key(key) {
                    BarKey(
                        state = state,
                        key = key,
                        first = i == 0,
                        last = i == keys.lastIndex,
                        index = i,
                        source = sources.getValue(key),
                        press = presses[i],
                        shown = { 1f - field().coerceIn(0f, 1f) },
                        enabled = !typing,
                        ground = if (i == 0 && key != ImageKey.Downloading) scheme.primary else scheme.imageQuiet,
                        onClick = { onKey(key) },
                    )
                }
            }
        },
    ) { measurables, constraints ->
        val n = measurables.size
        val gap = KeyGap.dp.toPx()
        val whole = constraints.maxWidth.toFloat()
        val small = minOf(ImageBarHeight.dp.toPx(), (whole - gap * (n - 1)) / n)
        val sum = presses.sumOf { it().coerceIn(0f, 1f).toDouble() }.toFloat()
        val grow = KeyGrow.dp.toPx()
        var x = 0f
        val placed = measurables.mapIndexed { i, m ->
            val rest = if (i == 0) whole - (n - 1) * (small + gap) else small
            val p = presses[i]().coerceIn(0f, 1f)
            val w = if (n > 1) rest + grow * p - grow * (sum - p) / (n - 1) else rest
            val at = x
            x += w + gap
            m.measure(Constraints.fixed(w.roundToInt().coerceAtLeast(0), constraints.maxHeight)) to at.roundToInt()
        }
        layout(constraints.maxWidth, constraints.maxHeight) { placed.forEach { (p, at) -> p.placeRelative(at, 0) } }
    }
}

private class KeyLook(val icon: ImageVector, val label: String, val word: String? = null, val said: String? = null, val live: Boolean = true)

@Composable
private fun lookOf(key: ImageKey, state: InboxImageScreenState): KeyLook = when (key) {
    ImageKey.Play -> if (state.playing) {
        KeyLook(YoinSymbols.PauseFilled, stringResource(R.string.inbox_pause))
    } else {
        KeyLook(YoinSymbols.PlayFilled, stringResource(if (state.nowKey == null) R.string.inbox_image_play_all else R.string.inbox_play))
    }
    ImageKey.SaveAll -> stringResource(R.string.inbox_image_save_all).let {
        if (state.allSaved) {
            KeyLook(YoinSymbols.LibraryAdded, it, said = stringResource(R.string.inbox_image_saved), live = false)
        } else {
            KeyLook(YoinSymbols.LibraryAdd, it)
        }
    }
    ImageKey.ToPlaylist -> KeyLook(if (state.listed) YoinSymbols.Check else YoinSymbols.Playlist, stringResource(R.string.inbox_image_add_all))
    ImageKey.PickWords -> worded(AddPanelSymbols.Words, stringResource(R.string.inbox_image_tools_words))
    ImageKey.Lens -> worded(AddPanelSymbols.Lens, stringResource(R.string.inbox_image_tools_lens))
    ImageKey.TypeWords -> worded(YoinSymbols.Search, stringResource(R.string.inbox_image_search))
    ImageKey.Reread -> worded(YoinSymbols.Refresh, stringResource(R.string.inbox_image_reread))
    ImageKey.LookAgain -> worded(YoinSymbols.Refresh, stringResource(R.string.inbox_image_look_again))
    ImageKey.Reconnect -> worded(YoinSymbols.Link, stringResource(R.string.home_account_reconnect))
    ImageKey.AddAccount -> worded(YoinSymbols.PersonAdd, stringResource(R.string.inbox_image_add_account))
    ImageKey.Downloading -> worded(YoinSymbols.Download, stringResource(R.string.inbox_image_downloading))
    ImageKey.Archive -> KeyLook(YoinSymbols.Folder, stringResource(R.string.inbox_archive))
}

/** Said in words where there is room for them: as the first key. */
private fun worded(icon: ImageVector, label: String) = KeyLook(icon, label, word = label)

@Composable
private fun BarKey(
    state: InboxImageScreenState,
    key: ImageKey,
    first: Boolean,
    last: Boolean,
    index: Int,
    source: MutableInteractionSource,
    press: () -> Float,
    shown: () -> Float,
    enabled: Boolean,
    ground: Color,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val springs = rememberInboxSprings()
    val haptics = rememberYoinHaptics()
    val look = lookOf(key, state)
    val waits = key == ImageKey.Downloading
    val there = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (!springs.reduced) delay(40L + index * 36L)
        there.animateTo(1f, springs.place)
    }
    val shape = remember(first, last) { KeyShape(first, last, press) }
    val ink = when {
        first && !waits -> scheme.onPrimary
        key == ImageKey.SaveAll && state.allSaved || key == ImageKey.ToPlaylist && state.listed -> scheme.primary
        else -> scheme.onSurface
    }
    val live = enabled && look.live
    Row(
        Modifier
            .graphicsLayer {
                val v = there.value * shown()
                val s = lerp(.6f, 1f, v)
                scaleX = s
                scaleY = s
                alpha = step(.1f, .7f, v)
            }
            .clip(shape)
            .background(ground)
            .then(
                if (waits) {
                    Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                } else {
                    Modifier
                        .handPointer(enabled = live)
                        .clickable(source, null, enabled = live, role = Role.Button) {
                            haptics.performClick()
                            onClick()
                        }
                        .semantics {
                            contentDescription = look.label
                            if (look.said != null) stateDescription = look.said
                        }
                },
            )
            .padding(horizontal = if (first && look.word != null) 16.dp else 0.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (waits) AddLoader(size = 28.dp) else PoppingIcon(look.icon, ink, size = 28.dp, ground = ground)
        if (first && look.word != null) {
            Text(
                look.word,
                style = MaterialTheme.typography.titleMedium,
                color = ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp).then(if (waits) Modifier else Modifier.clearAndSetSemantics {}),
            )
        }
    }
}

/** The bar as a field, grown from its middle, and the round key back to the songs. */
@Composable
private fun BoxScope.BarField(
    state: InboxImageScreenState,
    open: () -> Float,
    enabled: Boolean,
    type: Boolean,
    onTyping: () -> Unit,
    actions: InboxImageActions,
    onPaste: () -> String?,
) {
    val scheme = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    val keyboard = LocalFocusManager.current
    val style = MaterialTheme.typography.bodyLarge
    // On its way out it is still what it was.
    var naming by remember { mutableStateOf(state.mode == ImageMode.Playlists) }
    if (enabled) naming = state.mode == ImageMode.Playlists
    var text by remember(naming) { mutableStateOf(state.words?.query.orEmpty().let { TextFieldValue(it, TextRange(it.length)) }) }
    var sent by remember(naming) { mutableStateOf(text.text) }
    val query = state.words?.query
    LaunchedEffect(query) {
        // Picked on the picture, or pasted: not what was typed here, coming back.
        if (query != null && query != sent) {
            text = TextFieldValue(query, TextRange(query.length))
            sent = query
        }
    }
    fun change(to: TextFieldValue) {
        val changed = to.text != text.text
        text = to
        if (changed && !naming) {
            sent = to.text
            actions.setQuery(to.text)
        }
    }
    fun submit() {
        keyboard.clearFocus()
        if (naming && text.text.isNotBlank()) {
            actions.newPlaylist(text.text)
            text = TextFieldValue("")
        }
    }
    LaunchedEffect(enabled) { if (!enabled) keyboard.clearFocus() }
    LaunchedEffect(type) {
        if (type) {
            focus.requestFocus()
            onTyping()
        }
    }
    val hint = stringResource(
        when {
            naming -> R.string.cmp_playlist_new
            state.lines.isEmpty() || state.words?.target != null -> R.string.inbox_image_search
            else -> R.string.inbox_image_pick_hint
        },
    )
    val full = text.text.isNotBlank()
    Box(
        Modifier
            .fillMaxSize()
            .then(if (enabled) Modifier else Modifier.clearAndSetSemantics {}),
    ) {
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val room = constraints.maxWidth - (ImageBarHeight + 8f).dp.roundToPx()
                    val w = lerp(constraints.maxHeight.toFloat(), room.toFloat(), open()).roundToInt().coerceAtLeast(0)
                    val placeable = measurable.measure(Constraints.fixed(w, constraints.maxHeight))
                    layout(room.coerceAtLeast(0), constraints.maxHeight) { placeable.placeRelative((room - w) / 2, 0) }
                }
                .graphicsLayer { alpha = step(0f, .3f, open()) }
                .clip(CircleShape)
                .background(scheme.surfaceContainerHighest)
                .graphicsLayer { alpha = step(.4f, .9f, open()) },
        ) {
            Icon(
                if (naming) YoinSymbols.Add else YoinSymbols.Search,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 20.dp).size(24.dp),
            )
            Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().padding(start = 56.dp, end = 60.dp), contentAlignment = Alignment.CenterStart) {
                if (text.text.isEmpty()) Text(hint, style = style, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicTextField(
                    value = text,
                    onValueChange = ::change,
                    enabled = enabled,
                    singleLine = true,
                    textStyle = style.copy(color = scheme.onSurface),
                    cursorBrush = SolidColor(scheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = if (naming) ImeAction.Done else ImeAction.Search),
                    keyboardActions = KeyboardActions(onDone = { submit() }, onSearch = { submit() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = hint }.onPreviewKeyEvent { event ->
                        if (!event.isSubmitKey()) return@onPreviewKeyEvent false
                        if (event.type == KeyEventType.KeyUp) submit()
                        true
                    },
                )
            }
            if (!naming || full) {
                FieldKey(
                    icon = if (naming) YoinSymbols.Check else if (full) YoinSymbols.Close else AddPanelSymbols.Paste,
                    label = stringResource(if (naming) R.string.library_playlist_create else if (full) R.string.inbox_bigbang_none else R.string.inbox_add_paste),
                    enabled = enabled,
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 8.dp),
                ) {
                    when {
                        naming -> submit()
                        full -> change(TextFieldValue(""))
                        else -> onPaste()?.trim()?.takeIf(String::isNotEmpty)?.let { change(TextFieldValue(it, TextRange(it.length))) }
                    }
                }
            }
        }
        val source = remember { MutableInteractionSource() }
        val press = rememberPress(source)
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .size(ImageBarHeight.dp)
                .graphicsLayer {
                    val s = lerp(.4f, 1f, open().coerceAtLeast(0f)) * (1f - .06f * press())
                    scaleX = s
                    scaleY = s
                    alpha = step(.1f, .7f, open())
                }
                .clip(CircleShape)
                .background(scheme.imageQuiet)
                .handPointer()
                .clickable(source, null, enabled = enabled, role = Role.Button) { actions.showSongs() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(YoinSymbols.Close, contentDescription = stringResource(R.string.inbox_rename_cancel), tint = scheme.onSurface, modifier = Modifier.size(28.dp))
        }
    }
}

@Composable
private fun FieldKey(icon: ImageVector, label: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val haptics = rememberYoinHaptics()
    val source = remember { MutableInteractionSource() }
    val press = rememberPress(source)
    Box(
        modifier
            .size(48.dp)
            .graphicsLayer {
                val s = 1f - .06f * press()
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .handPointer()
            .clickable(source, null, enabled = enabled, role = Role.Button) {
                haptics.performClick()
                onClick()
            }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { PoppingIcon(icon, MaterialTheme.colorScheme.onSurfaceVariant) }
}

private const val KeyGap = 4f

/** What a pressed key takes from the others. */
private const val KeyGrow = 14f
