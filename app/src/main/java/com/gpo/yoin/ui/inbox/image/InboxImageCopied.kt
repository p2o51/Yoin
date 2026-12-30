@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox.image

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.horizontalEdgeFadeOnScroll
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.inbox.rememberArrival
import com.gpo.yoin.ui.inbox.rememberInboxSprings
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion

/** How high the texts and links over the songs are: a cover, or two lines where the type is larger. */
@Composable
internal fun imageCopiedHeight(): Float {
    val type = MaterialTheme.typography
    val words = with(LocalDensity.current) { (type.titleSmall.lineHeight.toDp() + type.bodySmall.lineHeight.toDp()).value }
    return maxOf(56f, words + 16f)
}

/**
 * What came back from another app and is no song (YOI-226), between the keys and the songs, all in one shape: a text opens
 * to be split another way, an album, an artist or a playlist opens where it is. Held, each has its menu.
 */
@Composable
internal fun BoxScope.ImageCopiedRow(
    things: List<ImageCopiedUi>,
    live: LivePlan,
    nudged: ImageBeat?,
    onOpen: (ImageCopiedUi) -> Unit,
    onMenu: (ImageCopiedUi) -> Unit,
) {
    val list = rememberLazyListState()
    val there = rememberArrival(things.isNotEmpty())
    // On their way out they are still what they were.
    val held = remember { arrayOf(things) }
    if (things.isNotEmpty()) held[0] = things
    val shown = held[0]
    // The newest stands first: it comes in sight.
    val front = remember { arrayOf(shown.firstOrNull()?.id) }
    val first = shown.firstOrNull()?.id
    if (front[0] != first) {
        front[0] = first
        list.requestScrollToItem(0)
    }
    LaunchedEffect(nudged) {
        val at = things.indexOfFirst { it.id == nudged?.key }
        if (at >= 0) list.animateScrollToItem(at)
    }
    if (things.isEmpty() && there.value < .01f) return
    LazyRow(
        state = list,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        userScrollEnabled = things.isNotEmpty(),
        modifier = Modifier
            .align(AbsoluteAlignment.TopLeft)
            .at({ live.columnLeft.value }, { live.copiedTop.value }, { live.columnWidth.value }, { live.copiedHeight.value })
            .graphicsLayer { alpha = there.value.coerceIn(0f, 1f) }
            .horizontalEdgeFadeOnScroll(list),
    ) {
        items(shown, key = { it.id }) { thing ->
            CopiedThing(
                thing = thing,
                nudged = nudged?.takeIf { it.key == thing.id },
                enabled = things.isNotEmpty(),
                onOpen = { onOpen(thing) },
                onMenu = { onMenu(thing) },
                modifier = Modifier.animateItem(
                    fadeInSpec = YoinMotion.effectsSpring(),
                    placementSpec = YoinMotion.spatialSpring(),
                    fadeOutSpec = YoinMotion.effectsSpring(),
                ),
            )
        }
    }
}

@Composable
private fun CopiedThing(
    thing: ImageCopiedUi,
    nudged: ImageBeat?,
    enabled: Boolean,
    onOpen: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val springs = rememberInboxSprings()
    val haptics = rememberYoinHaptics()
    val source = remember { MutableInteractionSource() }
    val press = rememberPress(source)
    val quiet = scheme.imageQuiet
    val stir = remember { Animatable(0f) }
    val seen = remember { intArrayOf(nudged?.n ?: 0) }
    LaunchedEffect(nudged) {
        if (nudged == null || nudged.n <= seen[0]) return@LaunchedEffect
        seen[0] = nudged.n
        if (springs.reduced) return@LaunchedEffect
        stir.animateTo(1f, springs.quick)
        stir.animateTo(0f, springs.place)
    }
    val text = thing.kind == ImageCopiedKind.Text
    Row(
        modifier
            .fillMaxHeight()
            .graphicsLayer {
                scaleX = 1f - .04f * press() - .06f * stir.value
                scaleY = scaleX
            }
            .clip(ThingShape)
            .drawBehind { drawRect(lerp(quiet, scheme.onSurface, .06f * press())) }
            .handPointer(enabled = enabled)
            .combinedClickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onLongClickLabel = stringResource(R.string.inbox_image_link_menu),
                onLongClick = {
                    haptics.performLongPress()
                    onMenu()
                },
            ) {
                haptics.performClick()
                onOpen()
            }
            .padding(start = 8.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CopiedCover(thing, Modifier.size(40.dp))
        Column(Modifier.widthIn(max = 200.dp)) {
            Text(
                if (text) stringResource(R.string.inbox_image_text) else thing.name,
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (text) pluralStringResource(R.plurals.inbox_image_songs, thing.songs, thing.songs) else stringResource(thing.kind.word),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Round the cover's own corners, with the air between them. */
private val ThingShape = RoundedCornerShape(20.dp)

/** An artist's is round, as everywhere; a text and a page Yoin doesn't know have a mark of their own. */
@Composable
internal fun CopiedCover(thing: ImageCopiedUi, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val mark = when (thing.kind) {
        ImageCopiedKind.Text -> YoinSymbols.Article
        ImageCopiedKind.Other -> YoinSymbols.Link
        else -> null
    }
    if (mark != null) {
        Box(modifier.clip(CircleShape).background(scheme.surfaceContainerLow), contentAlignment = Alignment.Center) {
            Icon(mark, contentDescription = null, tint = scheme.onSurface, modifier = Modifier.size(24.dp))
        }
        return
    }
    ExpressiveMediaArtwork(
        model = thing.coverUrl,
        contentDescription = null,
        shape = if (thing.kind == ImageCopiedKind.Artist) CircleShape else YoinArtworkShapes.Thumb,
        fallbackIcon = when (thing.kind) {
            ImageCopiedKind.Artist -> YoinSymbols.Artist
            ImageCopiedKind.Playlist -> YoinSymbols.Playlist
            else -> YoinSymbols.Album
        },
        fallbackName = thing.name.takeIf { thing.kind == ImageCopiedKind.Playlist },
        tonalElevation = 0.dp,
        requestSizePx = 160,
        modifier = modifier,
    )
}

internal val ImageCopiedKind.word: Int
    get() = when (this) {
        ImageCopiedKind.Text -> R.string.inbox_image_text
        ImageCopiedKind.Album -> R.string.library_kind_album
        ImageCopiedKind.Artist -> R.string.library_kind_artist
        ImageCopiedKind.Playlist -> R.string.detail_playlist_kind
        ImageCopiedKind.Other -> R.string.inbox_image_link
    }
