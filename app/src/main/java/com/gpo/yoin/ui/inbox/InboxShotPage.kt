@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.addpanel.AddLoader
import com.gpo.yoin.ui.addpanel.AddPanelState
import com.gpo.yoin.ui.addpanel.AddPlaces
import com.gpo.yoin.ui.addpanel.AddRect
import com.gpo.yoin.ui.addpanel.AddRow
import com.gpo.yoin.ui.addpanel.AddSpace
import com.gpo.yoin.ui.addpanel.AddSprings
import com.gpo.yoin.ui.addpanel.PlusKey
import com.gpo.yoin.ui.addpanel.mix
import com.gpo.yoin.ui.addpanel.ramp
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * The photo's results (Inbox v3, → beside 保存): the photo leaves the panel as a print with a white border, the panel
 * closes on its ✕, and under the print is what was found on it, or what is still being looked for.
 */

/** Where the print and the tiles under it lie, dp. */
internal class ShotPagePlaces(val print: AddRect, val tiles: AddRect, val cover: Float)

private const val TileMost = 112f
private const val TileGap = 16f

/** [count] tiles, their words [words] high, over (or, on a low window, beside) the ✕ of [places]. */
internal fun placeShotPage(places: AddPlaces, space: AddSpace, count: Int, words: Float): ShotPagePlaces {
    val w = places.panel.w
    val x = places.button.right + 8f - w
    val floor = places.button.y - 24f
    val n = count.coerceIn(1, 3)
    val cover = min(TileMost, (w - 32f - (n - 1) * TileGap) / n)
    val under = floor - cover - words - 28f
    val side = min(w - 16f, under - space.top - 16f)
    if (side >= 160f || space.width < 560f) {
        val s = max(side, 120f)
        val y = under - s
        return ShotPagePlaces(AddRect(x + (w - s) / 2, y, s, s, 6f), AddRect(x, y + s + 28f, w, cover + words, 0f), cover)
    }
    // Low and wide: beside each other, clear of the ✕.
    val s = min(space.floor - space.top - 32f, (places.button.x - space.start) * .5f)
    val right = places.button.x - 16f
    val left = max(space.start + 16f, right - 24f - s - 320f)
    val top = space.top + (space.floor - space.top - s) / 2
    val y = space.top + (space.floor - space.top - cover - words) / 2
    // As far as the ✕'s own edge where they end above it.
    val end = if (y + cover + words <= places.button.y - 8f) places.button.right else right
    return ShotPagePlaces(AddRect(left, top, s, s, 6f), AddRect(left + s + 24f, y, end - left - s - 24f, cover + words, 0f), cover)
}

/** The print's border against its side. */
internal const val PaperEdge = .036f

/** Where a tile's cover is, for what flies off it. */
internal fun tileKey(key: String) = "tile:$key"

/**
 * Drawn over the closing panel while [state]'s results page is out. [leaving]: the panel closes from here, and the print
 * goes back into the button with it ([taken]: or it is flying to the wall already).
 */
@Composable
internal fun BoxScope.InboxShotPage(
    state: AddPanelState,
    shot: InboxShot,
    leaving: Boolean,
    taken: Boolean,
    song: @Composable (InboxHitUi) -> AddRow.Song,
    onRetry: () -> Unit,
) {
    val out by remember { derivedStateOf { state.shrunk.value > .001f || state.shrunk.targetValue > 0f } }
    if (!out) return
    val gone = remember { Animatable(0f) }
    LaunchedEffect(leaving) {
        val target = if (leaving) 1f else 0f
        if (state.reduced) gone.snapTo(target) else if (gone.value != target) gone.animateTo(target, AddSprings.move())
    }
    val density = LocalDensity.current
    val type = MaterialTheme.typography
    val words = with(density) { (type.titleSmall.lineHeight.toDp() + type.bodySmall.lineHeight.toDp()).value } + 12f
    val tiles = shot.hits.size + if (shot.looking) 1 else 0
    fun places(): ShotPagePlaces? = state.places?.let { p -> state.space?.let { placeShotPage(p, it, tiles, words) } }
    fun out() = state.shrunk.value * (1f - .3f * state.peek.value)

    fun print(): AddRect? {
        val rest = state.places ?: return null
        val to = places()?.print ?: return null
        val at = mix(rest.stage, to, out())
        if (gone.value == 0f) return at
        val b = rest.button
        return mix(at, AddRect(b.x + 16f, b.y + 16f, 32f, 32f, 8f), gone.value)
    }
    if (!taken) {
        Box(
            with(state) { Modifier.align(AbsoluteAlignment.TopLeft).flightStart(InboxViewModel.PICTURE_KEY) }
                .layout { measurable, _ ->
                    val at = print()?.let(state::facing) ?: return@layout layout(0, 0) {}
                    val w = (at.w * this.density).roundToInt().coerceAtLeast(1)
                    val h = (at.h * this.density).roundToInt().coerceAtLeast(1)
                    val placeable = measurable.measure(Constraints.fixed(w, h))
                    layout(w, h) { placeable.place((at.x * this@layout.density).roundToInt(), (at.y * this@layout.density).roundToInt()) }
                }
                .graphicsLayer {
                    val at = print()
                    shape = RoundedCornerShape((at?.tl ?: 0f).coerceAtLeast(0f).dp)
                    clip = true
                    alpha = 1f - ramp(.7f, .96f, gone.value)
                }
                .background(Color.White),
        ) {
            PrintedPhoto(shot.model, border = { PaperEdge * out().coerceIn(0f, 1f) })
        }
    }

    val scroll = rememberScrollState()
    Box(
        Modifier.align(AbsoluteAlignment.TopLeft).layout { measurable, _ ->
            val at = places()?.tiles?.let(state::facing) ?: return@layout layout(0, 0) {}
            val w = (at.w * this.density).roundToInt().coerceAtLeast(1)
            val placeable = measurable.measure(Constraints(minWidth = w, maxWidth = w, maxHeight = (at.h * 1.6f * this.density).roundToInt().coerceAtLeast(1)))
            layout(w, placeable.height) { placeable.place((at.x * this@layout.density).roundToInt(), (at.y * this@layout.density).roundToInt()) }
        }.graphicsLayer {
            alpha = ramp(.25f, .8f, out()) * (1f - ramp(0f, .4f, gone.value))
            // The covers come up from under the print's foot.
            translationY = -(1f - out()) * 96.dp.toPx() + gone.value * 24.dp.toPx()
        },
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(contentAlignment = Alignment.TopCenter) {
                val cover = places()?.cover ?: TileMost
                Row(Modifier.horizontalScroll(scroll).padding(horizontal = 16.dp)) {
                    repeat(tiles) { i ->
                        key(i) {
                            if (i > 0) Box(Modifier.width(TileGap.dp))
                            Tile(state, shot.hits.getOrNull(i)?.let { song(it) }, i, cover)
                        }
                    }
                }
                val nothing = tiles == 0
                val said = remember { Animatable(0f) }
                LaunchedEffect(nothing) { if (state.reduced) said.snapTo(if (nothing) 1f else 0f) else said.animateTo(if (nothing) 1f else 0f, AddSprings.move()) }
                if (nothing || said.value > .01f) {
                    val haptics = rememberYoinHaptics()
                    Row(
                        Modifier
                            .graphicsLayer {
                                alpha = ramp(.1f, .9f, said.value)
                                translationY = (1f - said.value) * 16.dp.toPx()
                            }
                            .clip(CircleShape)
                            .then(
                                if (shot.failed) {
                                    Modifier.handPointer().clickable(role = Role.Button) {
                                        haptics.performClick()
                                        onRetry()
                                    }
                                } else {
                                    Modifier
                                },
                            )
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(if (shot.failed) shot.failedWords() else R.string.inbox_add_text_none),
                            style = type.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (shot.failed) {
                            androidx.compose.material3.Icon(
                                YoinSymbols.Refresh,
                                contentDescription = stringResource(R.string.inbox_identify_retry),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 12.dp).size(24.dp),
                            )
                        }
                    }
                }
            }
            if (shot.textSent && !shot.looking) TextSent()
        }
    }
}

/** The words read off the photo went to the AI service in Settings, said as a kept picture's page says it. */
@Composable
private fun TextSent() {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Icon(YoinSymbols.Send, contentDescription = null, tint = ink, modifier = Modifier.size(14.dp))
        Text(
            stringResource(R.string.inbox_image_privacy_cloud),
            style = MaterialTheme.typography.labelMedium,
            color = ink,
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}

/** A photo on its paper: [border] is the paper showing round it, a share of its width. [top] 0 → 1: its middle, its top. */
@Composable
internal fun BoxScope.PrintedPhoto(model: Any?, border: () -> Float, top: () -> Float = { 0f }) {
    AsyncImage(
        model = model,
        contentDescription = stringResource(R.string.inbox_image_photo),
        contentScale = ContentScale.Crop,
        alignment = remember(top) { Alignment { size, space, direction -> BiasAlignment(0f, -top()).align(size, space, direction) } },
        modifier = Modifier.fillMaxSize().layout { measurable, constraints ->
            val edge = (constraints.maxWidth * border()).roundToInt()
            val placeable = measurable.measure(
                Constraints.fixed((constraints.maxWidth - 2 * edge).coerceAtLeast(1), (constraints.maxHeight - 2 * edge).coerceAtLeast(1)),
            )
            layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(edge, edge) }
        },
    )
}

/** A found song under the print; before it is known, the shape that is looking. */
@Composable
private fun Tile(state: AddPanelState, row: AddRow.Song?, index: Int, side: Float) {
    val loader = remember { Animatable(0f) }
    val cover = remember { Animatable(0f) }
    val words = remember { Animatable(0f) }
    val plus = remember { Animatable(0f) }
    LaunchedEffect(row == null) {
        suspend fun Animatable<Float, *>.go(target: Float, after: Long, slow: Boolean = false) {
            if (state.reduced) return snapTo(target)
            delay(after)
            animateTo(target, if (slow) AddSprings.move() else AddSprings.fast())
        }
        val turn = index * 90L
        launch { loader.go(if (row == null) 1f else 0f, if (row == null) 200 else turn) }
        launch { cover.go(if (row == null) 0f else 1f, turn + 60) }
        launch { words.go(if (row == null) 0f else 1f, turn + 110, slow = true) }
        launch { plus.go(if (row == null) 0f else 1f, turn + 170) }
    }
    var last by remember { mutableStateOf(row) }
    if (row != null) last = row
    Column(Modifier.width(side.dp)) {
        Box(Modifier.size(side.dp), contentAlignment = Alignment.Center) {
            if (row == null || loader.value > .01f) {
                AddLoader(
                    Modifier.graphicsLayer {
                        scaleX = loader.value.coerceAtLeast(0f)
                        scaleY = scaleX
                    },
                    size = (side * .5f).dp,
                )
            }
            last?.let { shown ->
                ExpressiveMediaArtwork(
                    model = shown.coverUrl,
                    contentDescription = null,
                    shape = if (shown.round) CircleShape else YoinArtworkShapes.Thumb,
                    fallbackIcon = YoinSymbols.MusicNote,
                    tonalElevation = 0.dp,
                    requestSizePx = 384,
                    modifier = with(state) { Modifier.flightStart(tileKey(shown.key)) }.fillMaxSize().graphicsLayer {
                        alpha = if (state.taken == tileKey(shown.key)) 0f else 1f
                        scaleX = cover.value.coerceAtLeast(0f)
                        scaleY = scaleX
                    },
                )
                PlusKey(
                    shown,
                    { plus.value },
                    Modifier.align(Alignment.BottomEnd).offset(x = 8.dp, y = 8.dp).graphicsLayer { transformOrigin = TransformOrigin.Center },
                )
            }
        }
        last?.let { shown ->
            Column(
                Modifier.fillMaxWidth().padding(top = 12.dp).graphicsLayer {
                    alpha = ramp(.1f, .9f, words.value)
                    translationY = (1f - words.value) * -12.dp.toPx()
                }.semantics(mergeDescendants = true) {},
            ) {
                Text(shown.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (shown.line.isNotBlank()) {
                    Text(
                        shown.line,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
