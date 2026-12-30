@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox.image

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.addpanel.AddLoader
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.inbox.InboxAccountEmblem
import com.gpo.yoin.ui.inbox.KeyShape
import com.gpo.yoin.ui.inbox.isSubmitKey
import com.gpo.yoin.ui.inbox.rememberArrival
import com.gpo.yoin.ui.inbox.rememberInboxSprings
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Where the bar's keys are, as shares of its width: each on its way to its place on its own. */
@Stable
internal class ImageBarKeys {
    class Slot(val key: ImageKey, left: Float, width: Float) {
        val left = Animatable(left)
        val width = Animatable(width)
        val there = Animatable(0f)
        var leaving by mutableStateOf(false)
    }

    val slots = mutableStateListOf<Slot>()

    /** The account key's place on the page, dp: its panel grows out of it. */
    fun sourceRect(live: LivePlan, rtl: Boolean): Rect {
        val slot = slots.firstOrNull { it.key == ImageKey.Source } ?: return Rect.Zero
        val whole = live.columnWidth.value
        val w = slot.width.value * whole
        val x = if (rtl) whole - slot.left.value * whole - w else slot.left.value * whole
        return Rect(live.columnLeft.value + x, live.barTop.value, live.columnLeft.value + x + w, live.barTop.value + ImageBarHeight)
    }
}

/**
 * The page's bar, under the thumb: its keys ([imageKeys]), the first the widest; the field a new playlist's name is typed
 * in, with the way back beside it; a loader while the picture is read.
 */
@Composable
internal fun BoxScope.ImageBar(
    state: InboxImageScreenState,
    live: LivePlan,
    keys: ImageBarKeys,
    dropping: ImageDropping,
    sourcesOpen: Boolean,
    actions: InboxImageActions,
    onSources: () -> Unit,
) {
    val springs = rememberInboxSprings()
    val naming = state.mode == ImageMode.Playlists
    val field = remember { Animatable(if (naming) 1f else 0f) }
    LaunchedEffect(naming) { field.animateTo(if (naming) 1f else 0f, springs.place) }
    val there = rememberArrival(state.busy)
    val loads by remember { derivedStateOf { there.value > .01f } }
    val typed by remember { derivedStateOf { field.value > .01f } }
    Box(
        Modifier
            .align(AbsoluteAlignment.TopLeft)
            .at({ live.columnLeft.value }, { live.barTop.value }, { live.columnWidth.value }, { ImageBarHeight }),
    ) {
        if (state.busy || loads) {
            Box(
                Modifier.align(Alignment.Center).graphicsLayer {
                    scaleX = there.value.coerceAtLeast(0f)
                    scaleY = scaleX
                },
            ) { AddLoader(size = 44.dp) }
        }
        BarKeys(state, live, keys, dropping, sourcesOpen) { key ->
            when (key) {
                ImageKey.Play -> actions.playAll()
                ImageKey.Source -> onSources()
                ImageKey.SaveAll -> actions.saveAll()
                ImageKey.ToPlaylist -> actions.openPlaylists()
                ImageKey.Done -> actions.done()
                ImageKey.Downloading -> Unit
            }
        }
        if (naming || typed) BarField({ field.value }, naming, state.playlists?.canCreate == true, actions)
    }
}

@Composable
private fun BarKeys(state: InboxImageScreenState, live: LivePlan, keys: ImageBarKeys, dropping: ImageDropping, sourcesOpen: Boolean, onKey: (ImageKey) -> Unit) {
    val now = imageKeys(state)
    val springs = rememberInboxSprings()
    val scope = rememberCoroutineScope()
    val slots = keys.slots
    val whole = live.columnWidth.targetValue
    LaunchedEffect(now, whole) {
        val here = slots.filterNot { it.leaving }.associateBy { it.key }
        val small = minOf(ImageBarHeight, (whole - KeyGap * (now.size - 1)) / now.size.coerceAtLeast(1)) / whole.coerceAtLeast(1f)
        val gap = KeyGap / whole.coerceAtLeast(1f)
        // Another set altogether: the ones before are gone before these come.
        val first = now.none { it in here }
        var x = 0f
        now.forEachIndexed { i, key ->
            val w = if (i == 0) 1f - (now.size - 1) * (small + gap) else small
            val at = x
            x += w + gap
            val old = here[key]
            if (old != null) {
                if (old.left.targetValue != at) scope.launch { old.left.animateTo(at, springs.place) }
                if (old.width.targetValue != w) scope.launch { old.width.animateTo(w, springs.place) }
            } else {
                val slot = ImageBarKeys.Slot(key, at, w)
                slots += slot
                scope.launch {
                    if (!springs.reduced) delay(FirstKeyMs + (if (first) i else 0) * NextKeyMs)
                    slot.there.animateTo(1f, springs.place)
                }
            }
        }
        here.values.filter { it.key !in now }.forEach { slot ->
            slot.leaving = true
            scope.launch {
                slot.there.animateTo(0f, springs.close)
                slots.remove(slot)
            }
        }
    }
    val sources = remember { ImageKey.entries.associateWith { MutableInteractionSource() } }
    val presses = ImageKey.entries.associateWith { rememberPress(sources.getValue(it)) }
    val alone = now.size < 2
    Layout(
        modifier = Modifier.fillMaxSize(),
        content = {
            slots.forEach { slot ->
                key(slot) {
                    val at = now.indexOf(slot.key)
                    // On its way out it is still what it was.
                    val held = remember { arrayOf(state, at == 0, at == now.lastIndex) }
                    if (at >= 0) {
                        held[0] = state
                        held[1] = at == 0
                        held[2] = at == now.lastIndex
                    }
                    BarKey(
                        state = held[0] as InboxImageScreenState,
                        key = slot.key,
                        dropping = dropping,
                        first = held[1] as Boolean,
                        last = held[2] as Boolean,
                        source = sources.getValue(slot.key),
                        press = presses.getValue(slot.key),
                        shown = { slot.there.value },
                        enabled = at >= 0,
                        open = sourcesOpen && slot.key == ImageKey.Source,
                        onClick = { onKey(slot.key) },
                    )
                }
            }
        },
    ) { measurables, constraints ->
        val wide = constraints.maxWidth.toFloat()
        val n = slots.count { !it.leaving }
        val grow = KeyGrow.dp.toPx()
        val pressed = slots.map { if (alone) 0f else presses.getValue(it.key)().coerceIn(0f, 1f) }
        val sum = pressed.sum()
        // A pressed key takes a little of the others, and those after it move on.
        var moved = 0f
        val placed = measurables.mapIndexed { i, m ->
            val slot = slots[i]
            val by = if (n > 1 && !slot.leaving) grow * pressed[i] - grow * (sum - pressed[i]) / (n - 1) else 0f
            val at = slot.left.value * wide + moved
            moved += by
            m.measure(Constraints.fixed((slot.width.value * wide + by).roundToInt().coerceAtLeast(0), constraints.maxHeight)) to at.roundToInt()
        }
        layout(constraints.maxWidth, constraints.maxHeight) { placed.forEach { (p, at) -> p.placeRelative(at, 0) } }
    }
}

private class KeyLook(val icon: ImageVector, val label: String, val word: String? = null, val said: String? = null, val live: Boolean = true)

@Composable
private fun lookOf(key: ImageKey, state: InboxImageScreenState, added: Int): KeyLook = when (key) {
    ImageKey.Play -> if (state.playing && state.fromHere) {
        worded(YoinSymbols.PauseFilled, stringResource(R.string.inbox_pause))
    } else {
        worded(YoinSymbols.PlayFilled, stringResource(R.string.inbox_image_play_all))
    }
    ImageKey.Source -> KeyLook(YoinSymbols.Person, stringResource(R.string.inbox_image_source), word = state.account?.name, said = state.account?.name)
    ImageKey.SaveAll -> stringResource(R.string.inbox_image_save_all).let {
        if (state.allSaved) {
            KeyLook(YoinSymbols.LibraryAdded, it, said = stringResource(R.string.inbox_image_saved), live = false)
        } else {
            KeyLook(YoinSymbols.LibraryAdd, it)
        }
    }
    ImageKey.ToPlaylist -> KeyLook(if (state.listed) YoinSymbols.Check else YoinSymbols.Playlist, stringResource(R.string.inbox_image_add_all))
    ImageKey.Done -> worded(
        YoinSymbols.Check,
        if (added > 0) pluralStringResource(R.plurals.inbox_image_done_with, added, added) else stringResource(R.string.inbox_image_done),
    )
    ImageKey.Downloading -> worded(YoinSymbols.Download, stringResource(R.string.inbox_image_downloading))
}

/** Said in words where there is room for them: as the first key. */
private fun worded(icon: ImageVector, label: String) = KeyLook(icon, label, word = label)

@Composable
private fun BarKey(
    state: InboxImageScreenState,
    key: ImageKey,
    dropping: ImageDropping,
    first: Boolean,
    last: Boolean,
    source: MutableInteractionSource,
    press: () -> Float,
    shown: () -> Float,
    enabled: Boolean,
    /** Its panel is out of it. */
    open: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    val added = if (key == ImageKey.Done) dropping.count else 0
    val look = lookOf(key, state, added)
    val waits = key == ImageKey.Downloading
    // While words are chosen it is ↓ that is wanted most; 完成 once there are none.
    val filled = key == ImageKey.Play || key == ImageKey.Done && state.words?.query.isNullOrBlank()
    val ground by animateColorAsState(if (filled) scheme.primary else scheme.imageQuiet, YoinMotion.effectsSpring(), label = "inboxImageKey")
    val ink = when {
        filled -> scheme.onPrimary
        key == ImageKey.SaveAll && state.allSaved || key == ImageKey.ToPlaylist && state.listed -> scheme.primary
        else -> scheme.onSurface
    }
    val live = enabled && look.live
    Row(
        Modifier
            .graphicsLayer {
                val v = shown()
                val s = lerp(.6f, 1f, v) * if (key == ImageKey.Done) 1f - .04f * dropping.stir.value else 1f
                scaleX = s
                scaleY = s
                alpha = step(.1f, .7f, v)
            }
            .clip(remember(first, last) { KeyShape(first, last, press) })
            .drawBehind { drawRect(ground) }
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
                            // Said as the number goes up.
                            if (added > 0) liveRegion = LiveRegionMode.Polite
                            if (look.said != null) stateDescription = look.said
                        }
                },
            )
            .then(if (enabled) Modifier else Modifier.clearAndSetSemantics {})
            .padding(horizontal = if (first && look.word != null) 16.dp else 0.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val account = state.account
        when {
            waits -> AddLoader(size = 28.dp)
            key == ImageKey.Source && account != null -> {
                val out = animateFloatAsState(if (open) 0f else 1f, rememberInboxSprings().close, label = "inboxImageEmblem")
                InboxAccountEmblem(account.provider, account.face, ground, Modifier.graphicsLayer { alpha = out.value.coerceIn(0f, 1f) }, size = 36.dp)
            }
            else -> PoppingIcon(look.icon, ink, size = 28.dp, ground = ground)
        }
        if (first && look.word != null) {
            CountedText(look.word, added, ink, Modifier.padding(start = 8.dp).then(if (waits) Modifier else Modifier.clearAndSetSemantics {}))
        }
    }
}

/** [words], the number [count] in them stepping up where it stands. */
@Composable
private fun CountedText(words: String, count: Int, ink: Color, modifier: Modifier) {
    val style = MaterialTheme.typography.titleMedium
    val at = if (count > 0 && LocalDensity.current.fontScale <= OneLineTo) words.indexOf(count.toString()) else -1
    if (at < 0) {
        Text(words, style = style, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = modifier)
        return
    }
    val reduced = rememberInboxSprings().reduced
    Row(modifier) {
        Text(words.substring(0, at), style = style, color = ink, maxLines = 1)
        AnimatedContent(
            targetState = count,
            transitionSpec = {
                val up = if (targetState > initialState) 1 else -1
                val enter = YoinMotion.fadeIn(YoinMotionRole.Expressive)
                val exit = YoinMotion.fadeOut(YoinMotionRole.Expressive)
                if (reduced) {
                    enter togetherWith exit
                } else {
                    enter + YoinMotion.slideInVertically(YoinMotionRole.Expressive) { up * it } togetherWith
                        exit + YoinMotion.slideOutVertically(YoinMotionRole.Expressive) { -up * it }
                } using SizeTransform(clip = false)
            },
            label = "inboxImageCount",
        ) { Text(it.toString(), style = style, color = ink, maxLines = 1) }
        Text(words.substring(at + count.toString().length), style = style, color = ink, maxLines = 1)
    }
}

/** The bar as a field, grown from its middle: a new playlist's name; and the round key back to the songs. */
@Composable
private fun BoxScope.BarField(open: () -> Float, enabled: Boolean, canCreate: Boolean, actions: InboxImageActions) {
    val scheme = MaterialTheme.colorScheme
    val keyboard = LocalFocusManager.current
    val style = MaterialTheme.typography.bodyLarge
    var text by remember { mutableStateOf(TextFieldValue("")) }
    fun submit() {
        keyboard.clearFocus()
        if (text.text.isBlank()) return
        actions.newPlaylist(text.text)
        text = TextFieldValue("")
    }
    LaunchedEffect(enabled) { if (!enabled) keyboard.clearFocus() }
    val hint = stringResource(R.string.cmp_playlist_new)
    Box(
        Modifier
            .fillMaxSize()
            .then(if (enabled) Modifier else Modifier.clearAndSetSemantics {}),
    ) {
        if (canCreate) {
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
                    YoinSymbols.Add,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 20.dp).size(24.dp),
                )
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    enabled = enabled,
                    singleLine = true,
                    textStyle = style.copy(color = scheme.onSurface),
                    cursorBrush = SolidColor(scheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    decorationBox = { inner ->
                        Box(Modifier.fillMaxSize().padding(start = 56.dp, end = 60.dp), contentAlignment = Alignment.CenterStart) {
                            if (text.text.isEmpty()) Text(hint, style = style, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            inner()
                        }
                    },
                    modifier = Modifier.fillMaxSize().semantics { contentDescription = hint }.onPreviewKeyEvent { event ->
                        if (!event.isSubmitKey()) return@onPreviewKeyEvent false
                        if (event.type == KeyEventType.KeyUp) submit()
                        true
                    },
                )
                FieldKey(
                    icon = YoinSymbols.Check,
                    label = stringResource(R.string.library_playlist_create),
                    enabled = enabled,
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 8.dp),
                ) { submit() }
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

/** Larger type may need two lines, and the number is among them then. */
private const val OneLineTo = 1.3f
private const val FirstKeyMs = 40L
private const val NextKeyMs = 36L

/** What a pressed key takes from the others. */
private const val KeyGrow = 14f
