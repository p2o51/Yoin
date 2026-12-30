@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox.image

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.addpanel.AddLoader
import com.gpo.yoin.ui.addpanel.AddPanelSymbols
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.inbox.InboxAccountEmblem
import com.gpo.yoin.ui.inbox.LiveCorner
import com.gpo.yoin.ui.inbox.rememberInboxSprings
import kotlinx.coroutines.delay

/** What is open over the page: ⋯, or the accounts. */
internal enum class ImagePanel { More, Sources }

/**
 * A panel grown out of its key ([from], dp) and back into it: down where there is room for it, else up. A tap beside it
 * closes it. [content] is given how far it is out.
 */
@Composable
private fun BoxScope.GrownPanel(
    open: Boolean,
    from: () -> Rect,
    space: ImageSpace,
    width: Float,
    title: String,
    onClose: () -> Unit,
    content: @Composable (out: () -> Float) -> Unit,
) {
    val springs = rememberInboxSprings()
    val most = width * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
    val grown = remember { Animatable(0f) }
    LaunchedEffect(open) { grown.animateTo(if (open) 1f else 0f, if (open) springs.place else springs.close) }
    val gone by remember { derivedStateOf { grown.value < .01f } }
    if (gone && !open) return
    if (open) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onClose() } })
    Box(
        Modifier
            .align(AbsoluteAlignment.TopLeft)
            .layout { measurable, _ ->
                val m = grown.value
                val key = from()
                val top = space.top + PanelAir
                val foot = space.height - space.bottom - PanelAir
                val wide = minOf(most, space.width - space.left - space.right - 2 * PanelAir)
                val inner = measurable.measure(
                    Constraints(
                        minWidth = wide.dp.roundToPx(),
                        maxWidth = wide.dp.roundToPx(),
                        maxHeight = maxOf(foot - key.top, key.bottom - top).dp.roundToPx().coerceAtLeast(0),
                    ),
                )
                val high = inner.height.toDp().value
                val down = key.top + high <= foot || foot - key.top >= key.bottom - top
                val w = lerp(key.width, wide, m).coerceAtLeast(0f)
                val h = lerp(key.height, high, m).coerceAtLeast(0f)
                // Towards the side there is more page on.
                val left = if (key.right - wide >= space.left + PanelAir) key.right - w else maxOf(space.left + PanelAir, minOf(key.left, space.width - space.right - PanelAir - wide))
                val y = if (down) key.top else key.bottom - h
                layout(w.dp.roundToPx(), h.dp.roundToPx()) {
                    inner.placeWithLayer(left.dp.roundToPx(), y.dp.roundToPx()) {
                        clip = true
                        shape = PanelShape(w.dp.toPx(), h.dp.toPx(), lerp(minOf(key.height, key.width) / 2, PanelCorner, m.coerceIn(0f, 1f)).dp.toPx())
                        alpha = step(0f, .15f, m)
                        shadowElevation = PanelLift.toPx() * m.coerceIn(0f, 1f)
                    }
                }
            }
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            // Beside a row it is still the panel.
            .pointerInput(Unit) { detectTapGestures { } }
            .semantics { paneTitle = title },
    ) { content { grown.value } }
}

/** The part of the panel that is out, from its first corner. */
private class PanelShape(private val w: Float, private val h: Float, private val r: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        LiveCorner { r }.createOutline(Size(w, h), layoutDirection, density)
}

private class MenuItem(val icon: ImageVector, val label: String, val stays: Boolean = false, val on: Boolean? = null, val onClick: () -> Unit)

/** What the menu asks of the phone. */
internal class ImageMenuDoes(
    val copy: (String) -> Unit,
    val google: (String) -> Unit,
    val savePicture: () -> Unit,
    val sharePicture: () -> Unit,
    val addPictures: () -> Unit = {},
)

/**
 * ⋯, the page's only menu. The picture in view: saved, shared, taken out, and more put beside it; its words: copied, read
 * again, cleared. While words are chosen: what else can be done with those. Under it, where the text went when it went anywhere.
 */
@Composable
internal fun BoxScope.ImageMenu(
    open: Boolean,
    from: () -> Rect,
    space: ImageSpace,
    state: InboxImageScreenState,
    actions: InboxImageActions,
    does: ImageMenuDoes,
    onClose: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (!copied) return@LaunchedEffect
        delay(CopiedMs)
        onClose()
        delay(CopiedMs)
        copied = false
    }
    // What it showed when it was open: 清除 and 重新识别 change the picture at once, and its rows would go while it is
    // still fading.
    val held = remember { arrayOf(state) }
    if (open) held[0] = state
    val said = held[0]
    val copy = if (copied) YoinSymbols.Check else YoinSymbols.Copy
    val picture = listOf(
        MenuItem(YoinSymbols.Download, stringResource(R.string.inbox_image_save_picture), onClick = does.savePicture),
        MenuItem(YoinSymbols.Share, stringResource(R.string.inbox_image_share_picture), onClick = does.sharePicture),
    )
    val items = buildList {
        val words = said.words
        if (words != null) {
            if (words.tiles.isNotEmpty()) {
                add(MenuItem(AddPanelSymbols.Words, stringResource(R.string.inbox_image_by_letter), on = words.letters) { actions.byLetter(!words.letters) })
            }
            val query = words.query.trim()
            if (query.isNotEmpty()) {
                add(
                    MenuItem(copy, stringResource(R.string.inbox_bigbang_copy), stays = true) {
                        does.copy(query)
                        copied = true
                    },
                )
                add(MenuItem(YoinSymbols.Search, stringResource(R.string.inbox_image_google_search)) { does.google(query) })
            }
            addAll(picture)
        } else {
            addAll(picture)
            add(MenuItem(YoinSymbols.Add, stringResource(R.string.inbox_image_add_pictures), onClick = does.addPictures))
            add(MenuItem(YoinSymbols.Close, stringResource(R.string.inbox_image_take_out), onClick = actions::takeOut))
            val text = said.text?.takeIf(String::isNotBlank)
            if (text != null) {
                add(
                    MenuItem(copy, stringResource(R.string.inbox_image_copy_text), stays = true) {
                        does.copy(text)
                        copied = true
                    },
                )
            }
            add(MenuItem(YoinSymbols.Refresh, stringResource(R.string.inbox_image_reread), onClick = actions::reread))
            if (text != null || said.songs.isNotEmpty()) {
                add(MenuItem(YoinSymbols.Delete, stringResource(R.string.inbox_image_clear), onClick = actions::clearReading))
            }
        }
    }
    GrownPanel(open, from, space, MenuWidth, stringResource(R.string.inbox_image_more), onClose) { out ->
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            items.forEachIndexed { i, item ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .arrives(i, out)
                        .handPointer()
                        .clickable(enabled = open, role = if (item.on == null) Role.Button else Role.Switch) {
                            haptics.performClick()
                            item.onClick()
                            if (!item.stays) onClose()
                        }
                        .semantics(mergeDescendants = true) { if (item.on != null) toggleableState = if (item.on) ToggleableState.On else ToggleableState.Off }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(item.icon, contentDescription = null, tint = scheme.onSurface, modifier = Modifier.size(24.dp))
                    Text(
                        item.label,
                        style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onSurface,
                        modifier = Modifier.weight(1f).padding(start = 12.dp),
                    )
                    if (item.on == true) Icon(YoinSymbols.Check, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(24.dp))
                }
            }
            if (said.textSent && said.words == null) {
                Text(
                    stringResource(R.string.inbox_image_privacy_cloud),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)
                        .graphicsLayer { alpha = step(.6f, 1f, out()) },
                )
            }
        }
    }
}

/** The accounts, each with how many of the songs it has: the one chosen is what the list shows, and what plays. */
@Composable
internal fun BoxScope.ImageSources(
    open: Boolean,
    from: () -> Rect,
    space: ImageSpace,
    state: InboxImageScreenState,
    onChoose: (String) -> Unit,
    onClose: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    GrownPanel(open, from, space, SourcesWidth, stringResource(R.string.inbox_image_source), onClose) { out ->
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(8.dp).selectableGroup()) {
            state.sources.forEachIndexed { i, source ->
                val account = source.account
                val on = account.profileId == state.source
                val press = remember { MutableInteractionSource() }
                val looking = stringResource(R.string.inbox_image_looking_one)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .arrives(i, out)
                        .clip(CircleShape)
                        .background(if (on) scheme.primaryContainer else scheme.surfaceContainerHighest)
                        .handPointer()
                        .selectable(selected = on, interactionSource = press, indication = null, enabled = open, role = Role.RadioButton) {
                            if (!on) haptics.performConfirm()
                            onChoose(account.profileId)
                            onClose()
                        }
                        .semantics(mergeDescendants = true) { if (source.asking) stateDescription = looking }
                        .padding(start = 12.dp, end = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val ink = if (on) scheme.onPrimaryContainer else scheme.onSurface
                    InboxAccountEmblem(account.provider, account.face, if (on) scheme.primaryContainer else scheme.surfaceContainerHighest, size = 40.dp)
                    Text(
                        account.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                    )
                    if (source.asking) {
                        AddLoader(size = 24.dp)
                    } else {
                        Text(
                            pluralStringResource(R.plurals.inbox_image_songs, source.songs, source.songs),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (on) ink else scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** One after the other, as the panel opens. */
private fun Modifier.arrives(index: Int, out: () -> Float): Modifier = graphicsLayer {
    alpha = step(.35f + minOf(index, 5) * .07f, .8f + minOf(index, 5) * .04f, out())
    translationY = (1f - out()) * -10.dp.toPx() * minOf(index, 5)
}

private const val PanelAir = 8f
private val PanelLift = 6.dp
private const val PanelCorner = 28f
private const val MenuWidth = 232f
private const val SourcesWidth = 304f
private const val CopiedMs = 700L
