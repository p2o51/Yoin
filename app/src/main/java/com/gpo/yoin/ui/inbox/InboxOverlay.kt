@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.noRippleClickable
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.experience.topBars
import com.gpo.yoin.ui.navigation.back.MemoryDeckPredictiveBack
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Everything the Inbox draws over the page: the wash behind an opened piece, the opened pieces, the add button turned
 * into their close key, and the pieces in the air.
 */
@Composable
internal fun InboxOverlay(stage: InboxStage, springs: InboxSprings) {
    val density = LocalDensity.current
    val top = WindowInsets.topBars.getTop(density).toFloat()
    // Everything here is laid by its place on the screen, whichever way the layout reads.
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = AbsoluteAlignment.TopLeft) {
        // With no wash over them the chips stay in use: nothing lies on them then.
        val clear = if (stage.beside) stage.convert(stage.pageAt, Offset.Zero)?.y?.coerceAtLeast(top) else null
        val room = InboxCardRoom(Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()), clear ?: top, stage.beside)
        InboxOverlayLayers(stage, room, springs)
    }
}

@Composable
private fun InboxOverlayLayers(stage: InboxStage, room: InboxCardRoom, springs: InboxSprings) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    val open = stage.open
    val last = stage.cards.lastOrNull()
    if (last != null && !room.beside) {
        val deep = if (last.picture) 0.93f else 0.7f
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val shown = stage.cards.maxOfOrNull { it.openness.coerceIn(0f, 1f) } ?: 0f
                    drawRect(scheme.surfaceContainerLow, alpha = deep * shown)
                }
                .noRippleClickable(remember { MutableInteractionSource() }, enabled = open != null) {
                    haptics.performTick()
                    open?.let { stage.close(it, springs) }
                }
                .clearAndSetSemantics { },
        )
    }
    stage.cards.toList().forEach { card ->
        key(card) {
            if (card.picture) InboxPrintView(card, stage, room, springs) else InboxCardView(card, stage, room, springs)
        }
    }
    stage.flying.toList().forEach { node -> key(node) { InboxInTheAir(node, stage) } }
    if (stage.cards.isNotEmpty() || stage.key.value > 0.001f) InboxCloseKey(stage, last, springs)
    val back = remember { Animatable(0f) }
    MemoryDeckPredictiveBack(
        enabled = open != null,
        shrink = open?.back ?: back,
        canPreview = true,
        onFold = { open?.let { stage.close(it, springs) } },
    )
}

/** A picture on its way: drawn round its middle, wherever that is now. */
@Composable
private fun InboxInTheAir(node: InboxWallNode, stage: InboxStage) {
    val row = node.row
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val middle = inboxPictureMiddle(row, rtl)
    val share = inboxPictureShare(row)
    val own = with(LocalDensity.current) { InboxCoverCorner.toPx() }
    val flight = node.flight
    val departure = node.departure
    val side = when {
        flight != null -> node.k.value
        departure != null -> departure.from.width / share
        else -> return
    }

    fun center(): Offset = when {
        flight != null -> stage.place(node).center + Offset(flight.dx.value, flight.dy.value)
        departure != null -> {
            val from = departure.from.center
            val to = departure.target(stage) ?: from
            Offset(from.x + (to.x - from.x) * departure.across.value, from.y + (to.y - from.y) * departure.down.value)
        }
        else -> Offset.Zero
    }

    fun scale(): Float = when {
        flight != null -> flight.scale
        departure != null ->
            exp(departure.zoom.value * ln((departure.small / departure.from.width).coerceAtLeast(0.01f))) *
                (1f - departure.swallowed.value).coerceAtLeast(0f)
        else -> 1f
    }
    val lean = inboxPrintLean(row)
    val peeks = rememberPeeks(row.image?.stickers?.size ?: 0, ready = flight != null && node.near)
    Box(
        Modifier
            .layout { measurable, _ ->
                val px = side.roundToInt().coerceAtLeast(1)
                val placeable = measurable.measure(Constraints.fixed(px, px))
                layout(0, 0) {
                    placeable.placeWithLayer(0, 0) {
                        val at = center()
                        val s = scale()
                        transformOrigin = TransformOrigin(middle.x, middle.y)
                        translationX = at.x - middle.x * px
                        translationY = at.y - middle.y * px
                        scaleX = s
                        scaleY = s
                        rotationZ = when {
                            flight != null -> flight.lean.value
                            departure != null -> departure.turn + (departure.end - departure.turn) * departure.straight.value
                            else -> 0f
                        }
                    }
                }
            }
            .clearAndSetSemantics { },
    ) {
        InboxPicture(
            row = row,
            shape = { if (departure != null) departure.shape.value else node.shape.value },
            corner = {
                when {
                    flight != null -> flight.cornerPx(own) / flight.scale.coerceAtLeast(0.01f)
                    departure != null -> departure.from.corner.takeIf { it > 0f } ?: own
                    else -> own
                }
            },
            peek = if (flight != null) peeks else { _ -> 0f },
            lean = { if (departure != null) lean * (1f - departure.straight.value) else lean },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** The add button turned into the close key: the same place, its plus turned to a cross, in the card's colour. */
@Composable
private fun InboxCloseKey(stage: InboxStage, card: InboxCard?, springs: InboxSprings) {
    val button = stage.button ?: return
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val squeeze = remember { Animatable(0f) }
    LaunchedEffect(pressed) { squeeze.to(if (pressed) 1f else 0f, springs.quick) }
    val row = card?.row
    val cover = if (row == null || row.image != null) null else rememberInboxColor(row.coverUrl, row.kind, row.title)
    val open = if (cover == null) scheme.primaryContainer else lerp(cover, inboxInkOn(cover), 0.16f)
    val ink = if (cover == null) scheme.onPrimaryContainer else inboxInkOn(cover)
    val label = stringResource(R.string.inbox_cd_close_sheet)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .laidAt { button.translate(0f, stage.open?.pull?.value ?: 0f) }
            .graphicsLayer {
                val s = 1f - 0.04f * squeeze.value
                scaleX = s
                scaleY = s
            }
            .drawBehind {
                val t = stage.key.value
                val r = (20.dp.toPx() + 12.dp.toPx() * t).coerceIn(0f, size.minDimension / 2)
                drawRoundRect(lerp(scheme.primaryContainer, open, t.coerceIn(0f, 1f)), cornerRadius = CornerRadius(r, r))
            }
            .noRippleClickable(press, enabled = stage.open != null) {
                haptics.performTick()
                stage.open?.let { stage.close(it, springs) }
            }
            .semantics {
                role = Role.Button
                contentDescription = label
            },
    ) {
        Icon(
            YoinSymbols.Add,
            contentDescription = null,
            tint = lerp(scheme.onPrimaryContainer, ink, stage.key.value.coerceIn(0f, 1f)),
            modifier = Modifier.size(28.dp).graphicsLayer { rotationZ = 45f * stage.key.value },
        )
    }
}

// ── A picture, opened ───────────────────────────────────────────────────────────────────────────────

private const val PrintPx = 1440
private val PrintEdge = 12.dp

/** Where an opened print and its songs rest. */
private class PrintPlaces(val paper: Rect, val songs: List<Rect>, val state: Rect, val beside: Boolean, val words: Float)

private fun Density.printPlaces(button: Rect, room: InboxCardRoom, aspect: Float, count: Int, waiting: Boolean, lines: Float, rtl: Boolean): PrintPlaces {
    val inset = 8.dp.toPx()
    val gap = 16.dp.toPx()
    val edge = 2 * PrintEdge.toPx()
    val low = room.size.height < 480.dp.toPx()
    val width = min(room.size.width - 2 * inset, if (low) room.size.width * 0.72f else InboxCardWidth.toPx())
    val left = if (rtl) button.left - inset else button.right + inset - width
    val shown = if (waiting) count.coerceAtLeast(1) else count

    fun paper(maxWidth: Float, maxHeight: Float): Size {
        val w = min(maxWidth - edge, (maxHeight - edge) / aspect).coerceAtLeast(72.dp.toPx())
        return Size(w + edge, w * aspect + edge)
    }
    if (low) {
        // Too short for one over the other: the songs lie beside the picture, as rows.
        val column = 220.dp.toPx()
        val size = paper(width - column - gap, button.bottom - room.top - gap)
        val x = if (rtl) left + column + gap + (width - column - gap - size.width) else left + (width - column - gap - size.width)
        val y = room.top + gap + (button.bottom - room.top - gap - size.height) / 2
        val cover = 56.dp.toPx()
        val fit = ((button.top - inset - room.top - gap + inset) / (cover + inset)).toInt().coerceAtLeast(1)
        val rows = min(shown, fit)
        val songsLeft = if (rtl) left + column - cover else left + width - column
        val top = room.top + gap
        return PrintPlaces(
            paper = Rect(Offset(x, y), size),
            songs = List(rows) { i -> Rect(Offset(songsLeft, top + i * (cover + inset)), Size(cover, cover)) },
            state = Rect(if (rtl) left else left + width - column, top, if (rtl) left + column else left + width, top + 96.dp.toPx()),
            beside = true,
            words = column - cover - gap,
        )
    }
    val perRow = min(shown, 3).coerceAtLeast(1)
    val rows = (shown + 2) / 3
    val cover = min(112.dp.toPx(), (width - 32.dp.toPx() - (perRow - 1) * gap) / perRow)
    val each = cover + 12.dp.toPx() + lines
    val songs = if (shown == 0) 48.dp.toPx() else rows * each + (rows - 1) * inset
    val under = button.top - 24.dp.toPx() - songs
    val size = paper(width - 2 * inset, under - 28.dp.toPx() - room.top - gap)
    val x = left + (width - size.width) / 2
    return PrintPlaces(
        paper = Rect(Offset(x, under - 28.dp.toPx() - size.height), size),
        songs = List(shown) { i ->
            val row = i / 3
            val inRow = if (row == rows - 1) shown - row * 3 else 3
            val start = left + (width - inRow * cover - (inRow - 1) * gap) / 2
            val column = if (rtl) inRow - 1 - i % 3 else i % 3
            Rect(Offset(start + column * (cover + gap), under + row * (each + inset)), Size(cover, cover))
        },
        state = Rect(left + gap, under, left + width - gap, under + 48.dp.toPx()),
        beside = false,
        words = cover,
    )
}

/** [target], reached on a spring whenever it changes. */
@Composable
private fun rememberMoving(target: Rect, springs: InboxSprings): () -> Rect {
    var from by remember { mutableStateOf(target) }
    var to by remember { mutableStateOf(target) }
    val along = remember { Animatable(1f) }
    LaunchedEffect(target) {
        if (target == to) return@LaunchedEffect
        val now = lerp(from, to, along.value)
        along.snapTo(0f)
        from = now
        to = target
        along.animateTo(1f, springs.place)
    }
    return { lerp(from, to, along.value) }
}

/**
 * A picture opened: the print grows from its place to its own proportions, and the songs found in it slide out from
 * behind it and lie down under it. One of them opens like any other; the picture opens its page (its words, Lens).
 */
@Composable
private fun InboxPrintView(card: InboxCard, stage: InboxStage, room: InboxCardRoom, springs: InboxSprings) {
    val host = stage.host ?: return
    val button = stage.button ?: return
    val row = host.rows[card.id] ?: card.row
    val image = row.image ?: return
    val node = card.node ?: return
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val titleStyle = MaterialTheme.typography.labelLarge
    val bylineStyle = MaterialTheme.typography.bodySmall
    val lines = with(density) { titleStyle.lineHeight.toPx() + bylineStyle.lineHeight.toPx() }
    val songs = image.stickers.take(InboxCard.MaxSongs)
    val aspect = if (image.width > 0 && image.height > 0) (image.height.toFloat() / image.width).coerceIn(0.45f, 2.3f) else 1f
    val places = remember(button, room, aspect, songs.size, image.reading.working, lines, rtl, density) {
        density.printPlaces(button, room, aspect, songs.size, image.reading.working, lines, rtl)
    }
    val rest = rememberMoving(places.paper, springs)
    val lean = inboxPrintLean(row)
    val name = rowTitle(row)
    val openLabel = stringResource(R.string.inbox_image_open)
    LaunchedEffect(host.rows[card.id] == null) {
        if (host.rows[card.id] == null && !card.closing) stage.close(card, springs)
    }

    fun onWall(): Rect? {
        if (node.held && card.closing) return null
        val at = stage.fromWall(Offset(node.x.value + node.push.value, node.y.value))
        return Rect(at, Size(node.k.value, node.k.value))
    }

    fun paper(): Rect {
        val open = rest().translate(0f, card.pull.value)
        val wall = onWall() ?: return open
        val side = PrintShare * wall.width
        return lerp(Rect(Offset(wall.left + PrintInset * wall.width, wall.top), Size(side, side)), open, card.openness)
    }

    fun peek(i: Int): Rect {
        val wall = onWall() ?: paper()
        val side = PeekShare * wall.width
        val top = if (i < PeekCount) PeekTop else 0.5f
        return Rect(Offset(wall.left + peekLeft(i % PeekCount) * wall.width, wall.top + top * wall.width), Size(side, side))
    }
    val drag = rememberDraggableState { delta ->
        stage.scope.launch {
            val now = card.pull.value + if (card.pull.value < 0f || card.pull.value == 0f && delta < 0f) delta * 0.12f else delta
            card.pull.snapTo(now)
        }
    }
    val fling = with(density) { 500.dp.toPx() }
    Box(
        contentAlignment = AbsoluteAlignment.TopLeft,
        modifier = Modifier
            .fillMaxSize()
            .semantics { paneTitle = name },
    ) {
        songs.forEachIndexed { i, song ->
            if (i >= places.songs.size) return@forEachIndexed
            key(song.key) {
                InboxPrintSong(song, i, card, places, { peek(i) }, lean, springs, titleStyle, bylineStyle) { at ->
                    haptics.performTick()
                    stage.open(
                        InboxCard(
                            row = foundRow(row, song),
                            node = node,
                            song = InboxFoundSong(row.id, song.key, i, at),
                        ),
                        springs,
                    )
                }
            }
        }
        // Still being read: the turning shape lies where the first song will.
        val spot = places.songs.firstOrNull()
        val seek = rememberMoving(spot ?: places.state, springs)
        InboxSeekingShape(
            shown = image.reading.working && songs.isEmpty() && !card.closing && card.open.targetValue > 0f,
            modifier = Modifier.laidAt {
                val at = seek().translate(0f, card.pull.value)
                Rect(at.center, min(min(at.width, at.height) / 2, 32.dp.value * density.density))
            },
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .laidAt { places.state.translate(0f, card.pull.value) }
                .graphicsLayer { alpha = card.words[0].value.coerceIn(0f, 1f) },
        ) { InboxPrintState(image, Modifier.fillMaxWidth()) }
        Box(
            Modifier
                .laidAt(::paper)
                .graphicsLayer { rotationZ = lean * (1f - card.openness.coerceIn(0f, 1f)) }
                .background(PrintPaper, remember(card) { LiveCorner { with(density) { (4.dp + 2.dp * card.openness).toPx() } } })
                .draggable(
                    state = drag,
                    orientation = Orientation.Vertical,
                    enabled = !card.closing,
                    onDragStopped = { velocity ->
                        val far = card.pull.value
                        if (far > with(density) { 88.dp.toPx() } || far > with(density) { 24.dp.toPx() } && velocity > fling) {
                            stage.close(card, springs)
                        } else {
                            stage.scope.launch { card.pull.animateTo(0f, springs.place) }
                        }
                    },
                )
                .noRippleClickable(remember { MutableInteractionSource() }, enabled = !card.closing, onClickLabel = openLabel) { host.openImage(row.id) }
                .semantics { contentDescription = name },
        ) {
            val inner = Modifier.layout { measurable, constraints ->
                val border = PrintBorder * node.k.value + (PrintEdge.toPx() - PrintBorder * node.k.value) * card.openness
                val b = border.roundToInt().coerceAtLeast(0)
                val placeable = measurable.measure(
                    Constraints.fixed((constraints.maxWidth - 2 * b).coerceAtLeast(0), (constraints.maxHeight - 2 * b).coerceAtLeast(0)),
                )
                layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(b, b) }
            }
            PrintPicture(image, InboxCoverPx, inner)
            PrintPicture(image, PrintPx, inner.graphicsLayer { alpha = ((card.openness - 0.5f) / 0.4f).coerceIn(0f, 1f) }, ground = Color.Transparent)
        }
    }
}

/** A song under an opened print: out from behind it to its place, then its name. */
@Composable
private fun InboxPrintSong(
    song: InboxStickerUi,
    index: Int,
    card: InboxCard,
    places: PrintPlaces,
    from: () -> Rect,
    lean: Float,
    springs: InboxSprings,
    titleStyle: androidx.compose.ui.text.TextStyle,
    bylineStyle: androidx.compose.ui.text.TextStyle,
    onOpen: (Rect) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val rest = rememberMoving(places.songs[index], springs)
    // One found while the picture is open grows where the turning shape was.
    val early = remember { index < (card.row.image?.stickers?.size ?: 0) }
    val came = remember { Animatable(if (early) 1f else 0f) }
    val named = remember { Animatable(if (early) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (early) return@LaunchedEffect
        delay(90L * index)
        launch { came.animateTo(1f, springs.quick) }
        delay(50)
        named.animateTo(1f, springs.place)
    }

    fun now(): Rect = lerp(from(), rest().translate(0f, card.pull.value), card.songs[index].value)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val spoken = listOfNotNull(song.title, song.artist).joinToString(", ")
    val side = places.songs[index].width
    Box(
        Modifier
            .layout { measurable, _ ->
                val px = side.roundToInt().coerceAtLeast(1)
                val placeable = measurable.measure(Constraints.fixed(px, px))
                layout(0, 0) {
                    placeable.placeWithLayer(0, 0) {
                        val at = now()
                        val t = card.songs[index].value
                        val s = at.width / px * came.value.coerceAtLeast(0f)
                        translationX = at.center.x - px / 2f
                        translationY = at.center.y - px / 2f
                        scaleX = s
                        scaleY = s
                        rotationZ = (peekLean(index) + lean) * (1f - t)
                        alpha = if (index < PeekCount) 1f else (t * 3f).coerceIn(0f, 1f)
                    }
                }
            }
            .noRippleClickable(remember { MutableInteractionSource() }, enabled = !card.closing) { onOpen(rest()) }
            .semantics {
                role = Role.Button
                contentDescription = spoken
            },
    ) {
        ExpressiveMediaArtwork(
            model = song.coverUrl,
            contentDescription = null,
            shape = RoundedCornerShape(InboxCoverCorner),
            fallbackIcon = YoinSymbols.MusicNote,
            tonalElevation = 0.dp,
            requestSizePx = InboxCoverPx,
            modifier = Modifier.fillMaxSize(),
        )
    }
    Column(
        horizontalAlignment = if (places.beside) Alignment.Start else Alignment.CenterHorizontally,
        modifier = Modifier
            .layout { measurable, _ ->
                val placeable = measurable.measure(Constraints(minWidth = places.words.roundToInt(), maxWidth = places.words.roundToInt()))
                layout(0, 0) {
                    placeable.placeWithLayer(0, 0) {
                        val at = now()
                        val v = card.words[index].value * named.value
                        alpha = ((v - 0.3f) / 0.7f).coerceIn(0f, 1f)
                        if (places.beside) {
                            translationX = if (rtl) at.left - 16.dp.toPx() - placeable.width else at.right + 16.dp.toPx()
                            translationY = at.center.y - placeable.height / 2f
                        } else {
                            translationX = at.left
                            translationY = at.bottom + 12.dp.toPx() - (1f - v) * 12.dp.toPx()
                        }
                    }
                }
            }
            .clearAndSetSemantics { },
    ) {
        val align = if (places.beside) TextAlign.Start else TextAlign.Center
        BasicText(song.title, style = titleStyle.copy(textAlign = align), color = { scheme.onSurface }, maxLines = 1, overflow = TextOverflow.Ellipsis)
        BasicText(
            song.artist.orEmpty(),
            style = bylineStyle.copy(textAlign = align),
            color = { scheme.onSurfaceVariant },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A song found in the picture [row], as an entry of its own to open. */
private fun foundRow(row: InboxRowUi, song: InboxStickerUi) = InboxRowUi(
    id = row.id + "/" + song.key,
    kind = InboxKind.Song,
    title = song.title,
    artist = song.artist.orEmpty(),
    album = null,
    coverUrl = song.coverUrl,
    origin = row.origin,
    originService = null,
    listedAt = row.listedAt,
    accounts = emptyList(),
)

// ── Undo ────────────────────────────────────────────────────────────────────────────────────────────

/** What can be taken back for a few seconds: the entry that left, added to the Library or archived. */
data class InboxUndoUi(val id: String, val row: InboxRowUi, val added: Boolean, val serial: Long = 0)

/**
 * The last piece that left, beside the add button, to call back: it slides out from behind the button with the cover
 * on it, and a tap sends that cover back to its place. Laid under the button, at its start.
 */
@Composable
internal fun InboxUndoPill(
    undo: InboxUndoUi?,
    stage: InboxStage,
    springs: InboxSprings,
    onUndo: (InboxUndoUi) -> Unit,
    modifier: Modifier = Modifier,
    /** Behind the button for now (it is its panel); out again if there is still time after it. */
    tucked: Boolean = false,
) {
    var shown by remember { mutableStateOf(undo) }
    val out = remember { Animatable(if (undo != null && !tucked) 1f else 0f) }
    LaunchedEffect(undo?.serial, undo?.id, tucked) {
        if (undo == null) {
            out.to(0f, springs.place)
            shown = null
            return@LaunchedEffect
        }
        if (shown != null && shown?.id != undo.id) out.animateTo(0f, springs.close)
        shown = undo
        if (tucked) return@LaunchedEffect out.to(0f, springs.close)
        delay(UndoAfterMs)
        out.animateTo(1f, springs.place)
    }
    val now = shown ?: return
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val squeeze = remember { Animatable(0f) }
    LaunchedEffect(pressed) { squeeze.to(if (pressed) 1f else 0f, springs.quick) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val gone = stringResource(if (now.added) R.string.inbox_added_to_library else R.string.inbox_archived)
    val label = stringResource(R.string.inbox_card_undo)
    val corner = with(LocalDensity.current) { InboxCoverCorner.toPx() }
    val cover = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var taken by remember(now) { mutableStateOf(false) }
    Box(
        modifier
            .size(UndoWidth, UndoHeight)
            .graphicsLayer {
                // Out from behind the button: from under it to beside it.
                val behind = (1f - out.value) * (UndoWidth + 8.dp).toPx()
                translationX = if (rtl) -behind else behind
                // Never past the button's outer edge.
                shape = PillUpTo((UndoWidth + 8.dp + AddButtonSize).toPx() - behind, rtl)
                clip = true
                val s = 1f - 0.04f * squeeze.value
                scaleX = s
                scaleY = s
                alpha = if (out.value < 0.01f) 0f else 1f
            }
            .background(scheme.surfaceContainerHighest)
            .noRippleClickable(press, enabled = undo != null && !tucked) {
                haptics.performClick()
                cover[0]?.takeIf { it.isAttached }?.let { at ->
                    stage.convert(at, Offset(at.size.width / 2f, at.size.height / 2f))
                        ?.let { stage.wall.comesFrom(now.id, InboxSeen(it, at.size.width.toFloat(), corner)) }
                }
                taken = true
                onUndo(now)
            }
            .semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
                role = Role.Button
                contentDescription = "$label, $gone"
            },
    ) {
        Box(
            Modifier
                .offset(16.dp, 12.dp)
                .size(40.dp)
                .onGloballyPositioned { cover[0] = it }
                .graphicsLayer { alpha = if (taken) 0f else ((out.value - 0.45f) / 0.45f).coerceIn(0f, 1f) },
        ) {
            val image = now.row.image
            if (image != null) {
                PrintPicture(image, InboxCoverPx, Modifier.fillMaxSize().clip(RoundedCornerShape(InboxCoverCorner)))
            } else {
                ExpressiveMediaArtwork(
                    model = now.row.coverUrl,
                    contentDescription = null,
                    shape = RoundedCornerShape(InboxCoverCorner),
                    fallbackIcon = now.row.kind.fallbackIcon(),
                    tonalElevation = 0.dp,
                    requestSizePx = InboxCoverPx,
                    fallbackName = now.row.title.takeIf { now.row.kind == InboxKind.Playlist },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Icon(
            YoinSymbols.Undo,
            contentDescription = null,
            tint = scheme.onSurface,
            modifier = Modifier
                .offset(72.dp, 20.dp)
                .size(24.dp)
                .graphicsLayer { alpha = ((out.value - 0.45f) / 0.45f).coerceIn(0f, 1f) },
        )
    }
}

/** A pill from its box's outer side, [width] px at most. */
private class PillUpTo(private val width: Float, private val rtl: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = width.coerceIn(0f, size.width)
        val left = if (rtl) size.width - w else 0f
        val r = min(w, size.height) / 2
        return Outline.Rounded(RoundRect(left, 0f, left + w, size.height, CornerRadius(r, r)))
    }
}

internal val UndoWidth = 116.dp
internal val UndoHeight = 64.dp
private const val UndoAfterMs = 160L
