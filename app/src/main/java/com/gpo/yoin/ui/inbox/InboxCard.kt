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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.rectangle
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOriginal
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.noRippleClickable
import com.gpo.yoin.ui.component.pressSqueeze
import com.gpo.yoin.ui.component.toComposePath
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.tips.demoTarget
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A piece opened, or on its way back: where each part of it is between [node]'s place on the wall (0) and the card (1). */
@Stable
internal class InboxCard(val row: InboxRowUi, val node: InboxWallNode) {
    val id: String get() = row.id

    val open = Animatable(0f)
    val cover = Animatable(0f)
    val text = Animatable(0f)
    val keys = List(MaxKeys) { Animatable(0f) }

    /** Turned over to where it is and what else can be done with it. */
    val more = Animatable(0f)

    /** How much shorter (px) the card is turned over: its other side is as tall as what is on it. */
    val slack = Animatable(0f)

    /** Dragged down (px), and held back by a back gesture (0 → 1). */
    val pull = Animatable(0f)
    val back = Animatable(0f)

    /** Its place on the wall is gone (another device let it go, another chip): it fades where it is (0 → 1). */
    val gone = Animatable(0f)

    var closing by mutableStateOf(false)
    var motion: Job? = null

    val openness: Float get() = open.value

    /** Its ground is all card: nothing of the piece's shape is left in it. */
    val grown: Boolean get() = openness * ShapeGone >= 1f
    val coverness: Float get() = cover.value

    /** How far the wash behind it has come. */
    val shade: Float get() = openness.coerceIn(0f, 1f) * (1f - 0.2f * back.value) * (1f - gone.value)

    /** A back gesture makes all of it smaller, and so does going where it is. */
    val held: Float get() = 1f - HeldShare * maxOf(back.value, gone.value)

    companion object {
        const val MaxKeys = 3

        /** The ground is a card this much sooner than it is in its place. */
        const val ShapeGone = 1.7f
        private const val HeldShare = 0.1f
    }
}

/** The page's rows and everything an opened piece can do, for the layer over the page. */
@Stable
internal class InboxHost(
    val rows: Map<String, InboxRowUi>,
    val now: Long,
    val actions: InboxOriginalActions,
    val addToLibrary: (rowId: String, profileId: String?) -> Unit,
    val research: (rowId: String, profileId: String) -> Unit,
    val open: (rowId: String) -> Unit,
    /** The menu of a song an account found; null where there is none (the tip page). */
    val songMenu: ((song: Track, otherAccount: Boolean) -> Unit)? = null,
)

/** The song [account] found for [row], as the song menu takes it. */
internal fun inboxFoundTrack(row: InboxRowUi, account: InboxAccountUi): Track? {
    val found = account.state as? InboxAccountState.Found ?: return null
    if (row.kind != InboxKind.Song) return null
    return Track(
        id = MediaId(account.provider, found.mediaId ?: return null),
        title = found.title,
        artist = row.artist,
        artistId = null,
        album = found.detail,
        albumId = null,
        coverArt = row.coverUrl?.let { CoverRef.Url(it) },
        durationSec = null,
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null,
    )
}

/**
 * The layer the card lies on: its [size], what the top bars take ([top]) and where the page's own bar begins
 * ([bottom]). [middle] is where the card's own middle rests; null on a phone, where it lies at the bottom.
 */
internal data class InboxCardRoom(val size: Size, val top: Float, val bottom: Float, val middle: Offset?)

/** The card is as wide as a phone, and never wider. */
private val InboxCardWidth = 404.dp
internal val CardInset = 8.dp
internal val CardCorner = 40.dp
internal val KeyHeight = 64.dp
private val SmallCover = 72.dp
private val SmallCoverCorner = 16.dp

/** Where the card's parts rest, px in the layer. */
internal class CardPlaces(
    val ground: Rect,
    val cover: Rect,
    val small: Rect,
    val words: Rect,
    val smallWords: Rect,
    val keysTop: Float,
    val keysWidth: Float,
    val rtl: Boolean,
)

internal fun Density.cardPlaces(room: InboxCardRoom, textHeight: Float, rtl: Boolean): CardPlaces {
    val inset = CardInset.toPx()
    val air = 16.dp.toPx()
    val width = min(room.size.width - 2 * inset, InboxCardWidth.toPx())
    val inner = width - 2 * inset
    val keys = KeyHeight.toPx() + inset
    val most = if (room.middle == null) room.bottom - room.top - air else 2 * (min(room.middle.y - room.top, room.bottom - room.middle.y) - air)
    // The picture fills the card's top, from edge to edge; in a short window it is a strip of itself.
    val cover = max(min(140.dp.toPx(), width), min(width, most - keys - textHeight))
    val height = cover + textHeight + keys
    // Under 420dp both ends are the same place, and rounding can put the far one a hair before the near one.
    val left = ((room.middle?.x ?: (room.size.width / 2)) - width / 2).coerceIn(inset, max(inset, room.size.width - inset - width))
    val top = if (room.middle == null) room.bottom - height else room.middle.y - height / 2
    val bottom = top + height
    val small = SmallCover.toPx()
    val pad = 16.dp.toPx()
    val smallLeft = if (rtl) left + width - inset - inset - small else left + inset + inset
    return CardPlaces(
        ground = Rect(left, top, left + width, bottom),
        cover = Rect(left, top, left + width, top + cover),
        small = Rect(Offset(smallLeft, top + 2 * inset), Size(small, small)),
        words = Rect(left + inset + pad, top + cover, left + width - inset - pad, top + cover + textHeight),
        smallWords = Rect(
            if (rtl) left + inset + pad else smallLeft + small + pad,
            top + 2 * inset,
            if (rtl) smallLeft - pad else left + width - inset - pad,
            top + 2 * inset + small,
        ),
        keysTop = bottom - keys,
        keysWidth = inner,
        rtl = rtl,
    )
}

/** An outline between the piece's shape and the card's rounded rectangle, stretched to wherever it is now. */
private class CardGround(piece: RoundedPolygon, corner: Float, size: Size) {
    private val morph = Morph(
        piece,
        RoundedPolygon.rectangle(size.width, size.height, CornerRounding(min(corner, size.minDimension / 2)), centerX = size.width / 2, centerY = size.height / 2)
            .transformed { x, y -> androidx.collection.FloatFloatPair(x / size.width, y / size.height) },
    )
    private val matrix = Matrix()

    fun path(progress: Float, at: Rect): Path {
        val path = morph.toComposePath(progress.coerceIn(0f, 1f))
        matrix.reset()
        matrix.translate(at.left, at.top)
        matrix.scale(at.width, at.height, 1f)
        path.transform(matrix)
        return path
    }
}

private fun step(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/** Laid out once at [side] px and drawn where [rect] is now, so a growing cover is never measured again. */
private fun Modifier.drawnAt(side: Float, rect: () -> Rect, turn: () -> Float = { 0f }): Modifier = layout { measurable, _ ->
    val px = side.roundToInt().coerceAtLeast(1)
    val placeable = measurable.measure(Constraints.fixed(px, px))
    layout(0, 0) {
        placeable.placeWithLayer(0, 0) {
            val at = rect()
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = at.width / px
            scaleY = at.height / px
            translationX = at.left
            translationY = at.top
            rotationZ = turn()
        }
    }
}

/**
 * A picture laid out once at [side] px and seen in [window] as that is now: it always covers it, and what the window
 * has no room for is cut at both ends. [corners]: the window's radii at the top and at the bottom, px.
 */
private fun Modifier.pictureIn(side: Float, window: () -> Rect, corners: () -> Pair<Float, Float>): Modifier = layout { measurable, _ ->
    val px = side.roundToInt().coerceAtLeast(1)
    val placeable = measurable.measure(Constraints.fixed(px, px))
    layout(0, 0) {
        placeable.placeWithLayer(0, 0) {
            val at = window()
            val scale = (maxOf(at.width, at.height) / px).coerceAtLeast(0.001f)
            val seen = Size(at.width / scale, at.height / scale)
            val from = Offset((px - seen.width) / 2, (px - seen.height) / 2)
            val (top, bottom) = corners()
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = scale
            scaleY = scale
            translationX = at.left - from.x * scale
            translationY = at.top - from.y * scale
            shape = PictureWindow(Rect(from, seen), top / scale, bottom / scale)
            clip = true
        }
    }
}

private class PictureWindow(private val at: Rect, private val top: Float, private val bottom: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val most = at.minDimension / 2
        val upper = CornerRadius(top.coerceIn(0f, most))
        val lower = CornerRadius(bottom.coerceIn(0f, most))
        return Outline.Rounded(RoundRect(at, upper, upper, lower, lower))
    }
}

/** Laid out in [rect] as it is now. */
internal fun Modifier.laidAt(rect: () -> Rect): Modifier = layout { measurable, _ ->
    val at = rect()
    val placeable = measurable.measure(
        Constraints.fixed(at.width.roundToInt().coerceAtLeast(0), at.height.roundToInt().coerceAtLeast(0)),
    )
    layout(0, 0) {
        placeable.placeWithLayer(0, 0) {
            translationX = at.left
            translationY = at.top
        }
    }
}

@Composable
private fun TextUnit.px(): Float = with(LocalDensity.current) { toPx() }

/**
 * An opened piece: the shape behind its cover grows into the card, the cover grows on it, and its words go along; it
 * goes back the same way. A pull down closes it, a tap beside it and back too.
 */
@Composable
internal fun InboxCardView(card: InboxCard, stage: InboxStage, room: InboxCardRoom, springs: InboxSprings) {
    val host = stage.host ?: return
    val row = host.rows[card.id] ?: card.row
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val titleStyle = MaterialTheme.typography.titleLarge
    val bylineStyle = MaterialTheme.typography.bodyLarge
    val wallTitle = MaterialTheme.typography.titleSmall
    val wallByline = MaterialTheme.typography.bodySmall
    val titleLine = titleStyle.lineHeight.px()
    val bylineLine = bylineStyle.lineHeight.px()
    val textHeight = with(density) { max(88.dp.toPx(), titleLine + bylineLine + 32.dp.toPx()) }
    val places = remember(room, textHeight, rtl, density) { density.cardPlaces(room, textHeight, rtl) }
    val color = rememberInboxColor(row.coverUrl, row.kind, row.title)
    val ink = inboxInkOn(color)
    val node = card.node
    // It grows out of the shape the piece stands on, and goes back into it: the one that plays has its own.
    val piece = inboxShape(row.kind, node.playing)
    val ground = remember(piece, places.ground.size, density) {
        CardGround(piece, with(density) { CardCorner.toPx() }, places.ground.size)
    }

    // Where it grows out of, as that is now: its square on the wall, and the cover in it.
    fun fromGround(): Rect = Rect(stage.fromWall(Offset(node.x.value + node.push.value, node.y.value)), Size(node.k.value, node.k.value))

    fun fromCover(): Rect {
        val square = fromGround()
        val middle = inboxPictureMiddle(row, rtl)
        val side = square.width * inboxPictureShare(row)
        return Rect(Offset(square.left + square.width * middle.x, square.top + square.height * middle.y), side / 2)
    }

    val slack = { card.slack.value * card.more.value }
    // On a tablet the other side's height is taken off both ends: the card stays in the middle.
    val dropped = { card.pull.value - if (room.middle == null) 0f else slack() / 2 }
    val groundRest = { places.ground.copy(top = places.ground.top + slack()).translate(0f, dropped()) }
    val groundNow = { lerp(fromGround(), groundRest(), card.openness) }
    val smallNow = { places.small.translate(0f, card.slack.value) }
    val smallWordsNow = { places.smallWords.translate(0f, card.slack.value) }
    val coverNow = {
        val large = lerp(places.cover, smallNow(), card.more.value).translate(0f, dropped())
        lerp(fromCover(), large, card.coverness)
    }

    LaunchedEffect(host.rows[card.id] == null) {
        // Gone from the list while it was open (another device, the oldest rolled off): so does the card.
        if (host.rows[card.id] == null && !card.closing) stage.close(card, springs, away = true)
    }
    val leave = { direction: Int -> stage.leaveCard(card, direction, springs) }
    val primary = primaryKey(row, host)
    val addKey = if (row.canAddHere) CardKey(YoinSymbols.LibraryAdd, stringResource(R.string.inbox_add_to_library)) { leave(-1) } else null
    val hasMore = row.accounts.isNotEmpty() || row.original != null
    LaunchedEffect(card) {
        // Nothing to play and nowhere to put it: what there is to do is on the other side.
        if (hasMore && !primary.plays && addKey == null) card.more.animateTo(1f, springs.place)
    }
    val title = rowTitle(row)
    val byline = if (row.pending) stringResource(R.string.share_inbox_match_later) else row.artist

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
            .semantics { paneTitle = title }
            .drawWithContent {
                val at = groundNow()
                if (at.width < 1f || at.height < 1f) return@drawWithContent
                val path = if (!card.grown) {
                    ground.path(card.openness * InboxCard.ShapeGone, at)
                } else {
                    val r = CardCorner.toPx().coerceIn(0f, at.minDimension / 2)
                    Path().apply { addRoundRect(RoundRect(at, CornerRadius(r, r))) }
                }
                drawPath(path, color)
                clipPath(path) { this@drawWithContent.drawContent() }
            },
    ) {
        // The card itself takes the touches on it (the wash under it closes), and the drag down.
        Box(
            Modifier
                .laidAt(groundRest)
                // Not a button to TalkBack (cleared ahead of the click, or its click would still be read).
                .clearAndSetSemantics { }
                .draggable(
                    state = drag,
                    orientation = Orientation.Vertical,
                    enabled = !card.closing,
                    onDragStopped = { velocity ->
                        val far = card.pull.value
                        if (far > with(density) { 88.dp.toPx() } || far > with(density) { 24.dp.toPx() } && velocity > fling) {
                            haptics.performTick()
                            stage.close(card, springs)
                        } else {
                            stage.scope.launch { card.pull.animateTo(0f, springs.place) }
                        }
                    },
                )
                .noRippleClickable(remember { MutableInteractionSource() }, enabled = !card.closing) {},
        )
        if (hasMore) {
            InboxCardMore(row, card, host, places, room, springs, { groundNow().top - groundRest().top + dropped() }) { account ->
                if (account.isActive) leave(-1) else host.addToLibrary(row.id, account.profileId)
            }
        }
        val spots = listOfNotNull(
            primary,
            addKey,
            CardKey(YoinSymbols.Folder, stringResource(R.string.inbox_archive)) { leave(1) },
        )
        InboxCardKeys(spots, card, places, ink, color, groundNow)
    }
    // The cover: the wall's own under a finer one, so nothing blinks while that is read.
    val coverSide = places.cover.width
    val coverCorners = {
        with(density) {
            val small = SmallCoverCorner.toPx()
            val from = if (row.kind == InboxKind.Artist) fromCover().width / 2 else InboxCoverCorner.toPx()
            // Large, the picture is the card's top: its corners there, square against the words.
            val top = mix(CardCorner.toPx(), small, card.more.value)
            val bottom = mix(0f, small, card.more.value)
            mix(from, top, card.coverness) to mix(from, bottom, card.coverness)
        }
    }
    Box(
        Modifier.pictureIn(coverSide, coverNow, coverCorners),
    ) {
        listOf(InboxCoverPx, CardCoverPx).forEachIndexed { i, px ->
            if (i == 0 || row.coverUrl != null) {
                ExpressiveMediaArtwork(
                    model = row.coverUrl,
                    contentDescription = null,
                    shape = RectangleShape,
                    fallbackIcon = row.kind.fallbackIcon(),
                    tonalElevation = 0.dp,
                    requestSizePx = px,
                    fallbackName = row.title.takeIf { row.kind == InboxKind.Playlist },
                    modifier = Modifier.matchParentSize().then(if (i == 0) Modifier else Modifier.graphicsLayer { alpha = step(0.5f, 0.9f, card.coverness) }),
                )
            }
        }
    }
    // The mark of what plays is the piece's own: it goes as the cover grows, and is back before that lands.
    if (row.playState != InboxPlayState.Idle) {
        Box(
            Modifier.drawnAt(node.k.value * inboxPictureShare(row), coverNow).graphicsLayer { alpha = 1f - step(0f, 0.35f, card.coverness) }.clearAndSetSemantics { },
        ) { InboxCoverPlayMark(row.playState, Modifier.matchParentSize()) }
    }
    // The words: from under the piece to under the cover, taking the ink as the ground passes beneath them.
    val wallTitleLine = wallTitle.lineHeight.px()
    val wallBylineLine = wallByline.lineHeight.px()
    val titleRatio = wallTitle.fontSize.value / titleStyle.fontSize.value
    val bylineRatio = wallByline.fontSize.value / bylineStyle.fontSize.value
    val block = titleLine + bylineLine + with(density) { 4.dp.toPx() }
    val moreWidth = if (hasMore) with(density) { 56.dp.toPx() } else 0f

    fun wordsRest(): Rect {
        val at = lerp(places.words, smallWordsNow(), card.more.value)
        return if (rtl) at.copy(left = at.left + moreWidth) else at.copy(right = at.right - moreWidth)
    }

    fun wordsNow(line: Int): WordsAt {
        val t = card.text.value
        val rest = wordsRest()
        val top = rest.top + dropped() + (rest.height - block) / 2 + if (line == 0) 0f else titleLine + with(density) { 4.dp.toPx() }
        val square = fromGround()
        val size = wordsScale(node.big.value)
        val ratio = if (line == 0) titleRatio else bylineRatio
        val own = if (line == 0) wallTitleLine else wallBylineLine
        val above = if (line == 0) 0f else wallTitleLine * size
        val from = square.bottom + with(density) { WordsGap.toPx() } + above + (own * size - (if (line == 0) titleLine else bylineLine) * ratio * size) / 2
        return WordsAt(
            left = mix(square.left, rest.left, t),
            top = mix(from, top, t),
            scale = mix(ratio * size, 1f, t),
            width = mix(square.width / (ratio * size), rest.width, t.coerceIn(0f, 1f)),
        )
    }

    fun inked(line: Int): Float {
        val at = wordsNow(line)
        val g = groundNow()
        return step(at.top + 2.dp.value * density.density, at.top + 22.dp.value * density.density, g.bottom)
    }
    val spoken = Modifier.semantics {
        heading()
        dismiss {
            if (!card.closing) stage.close(card, springs)
            true
        }
    }
    CardLine(title, titleStyle, { lerp(scheme.onSurface, ink, inked(0)) }, spoken) { wordsNow(0) }
    // In the piece's own weight over that, near the wall: nothing changes as the piece takes over.
    CardLine(
        title,
        titleStyle.copy(fontWeight = wallTitle.fontWeight),
        { lerp(scheme.onSurface, ink, inked(0)) },
        Modifier.graphicsLayer { alpha = 1f - step(0f, 0.3f, card.text.value) }.clearAndSetSemantics { },
    ) { wordsNow(0) }
    CardLine(byline, bylineStyle, { lerp(scheme.onSurfaceVariant, lerp(ink, color, 0.2f), inked(1)) }) { wordsNow(1) }
    if (hasMore) {
        InboxCardMoreKey(
            row = row,
            card = card,
            ink = ink,
            modifier = Modifier.layout { measurable, _ ->
                val placeable = measurable.measure(Constraints())
                layout(0, 0) {
                    placeable.placeWithLayer(0, 0) {
                        val rest = lerp(places.words, smallWordsNow(), card.more.value)
                        val t = card.text.value
                        // It keeps to the card's own edge while that is still on its way.
                        val g = groundNow()
                        val home = groundRest()
                        translationX = if (rtl) {
                            rest.left - 12.dp.toPx() + g.left - home.left
                        } else {
                            rest.right - placeable.width + 12.dp.toPx() + g.right - home.right
                        }
                        translationY = rest.top + dropped() + (rest.height - placeable.height) / 2 + (1f - t) * 16.dp.toPx() + g.bottom - home.bottom
                        alpha = step(0.5f, 1f, minOf(t, card.openness))
                    }
                }
            },
        ) {
            haptics.performTick()
            stage.scope.launch { card.more.animateTo(if (card.more.targetValue > 0.5f) 0f else 1f, springs.place) }
        }
    }
}

private const val CardCoverPx = 1024

private class WordsAt(val left: Float, val top: Float, val scale: Float, val width: Float)

@Composable
private fun CardLine(text: String, style: TextStyle, color: () -> Color, modifier: Modifier = Modifier, at: () -> WordsAt) {
    BasicText(
        text = text,
        style = style,
        color = { color() },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.layout { measurable, _ ->
            val width = at().width.roundToInt().coerceAtLeast(1)
            val placeable = measurable.measure(Constraints(minWidth = width, maxWidth = width))
            layout(0, 0) {
                placeable.placeWithLayer(0, 0) {
                    val now = at()
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = now.scale
                    scaleY = now.scale
                    translationX = now.left
                    translationY = now.top
                }
            }
        }.then(modifier), // Inside: what is outside the layout has no size, and TalkBack would pass it over.
    )
}

/** One of the card's keys. [plays]: it plays (the first key's own pause and play turn into one another). */
private class CardKey(
    val icon: ImageVector,
    val label: String,
    val plays: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/** What the wide key does: play it, or the nearest thing to that there is. */
@Composable
private fun primaryKey(row: InboxRowUi, host: InboxHost): CardKey = when {
    row.playState == InboxPlayState.Playing ->
        CardKey(YoinSymbols.PauseFilled, stringResource(R.string.inbox_pause), plays = true) { host.actions.play(row.id) }
    row.canPlay -> CardKey(YoinSymbols.PlayFilled, stringResource(R.string.inbox_play), plays = true) { host.actions.play(row.id) }
    row.opensInYoin || row.linkUrl != null ->
        CardKey(YoinSymbols.Launch, stringResource(R.string.inbox_open_in_yoin), plays = row.accounts.isEmpty()) { host.open(row.id) }
    else -> {
        val account = row.accounts.firstOrNull { it.isActive } ?: row.accounts.firstOrNull()
        val searching = account?.state is InboxAccountState.Searching
        CardKey(
            YoinSymbols.Refresh,
            stringResource(if (searching) R.string.inbox_match_searching else R.string.inbox_match_not_found),
            enabled = account != null && !searching,
        ) { account?.let { host.research(row.id, it.profileId) } }
    }
}

/** The keys along the card's lower edge: the first as wide as is left, the others square. */
@Composable
private fun InboxCardKeys(keys: List<CardKey>, card: InboxCard, places: CardPlaces, ink: Color, color: Color, ground: () -> Rect) {
    val haptics = rememberYoinHaptics()
    val density = LocalDensity.current
    val height = with(density) { KeyHeight.toPx() }
    val gap = with(density) { 4.dp.toPx() }
    val inset = with(density) { CardInset.toPx() }
    val first = places.keysWidth - (keys.size - 1) * (height + gap)
    val stage = rememberInboxSprings()
    // A key that comes or goes while the card is open (an account found it): the wide one makes room.
    val wide = remember { Animatable(first) }
    LaunchedEffect(first) { wide.to(first, stage.place) }
    keys.forEachIndexed { i, key ->
        val press = remember { MutableInteractionSource() }
        val pressed by press.collectIsPressedAsState()
        val squeeze = remember { Animatable(0f) }
        LaunchedEffect(pressed) { squeeze.to(if (pressed) 1f else 0f, stage.quick) }
        val came = rememberArrival(true)
        val shape = remember(i, keys.size) { KeyShape(i == 0, i == keys.lastIndex) { squeeze.value } }
        val hero = i == 0
        val x = { if (i == 0) 0f else wide.value + gap + (i - 1) * (height + gap) }
        val onClick by rememberUpdatedState(key.onClick)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .layout { measurable, _ ->
                    val width = if (hero) wide.value else height
                    val placeable = measurable.measure(Constraints.fixed(width.roundToInt().coerceAtLeast(1), height.roundToInt()))
                    layout(0, 0) {
                        placeable.placeWithLayer(0, 0) {
                            val g = ground()
                            val v = card.keys[i.coerceAtMost(InboxCard.MaxKeys - 1)].value * came.value
                            val along = (inset + x()) * g.width / places.ground.width
                            translationX = if (places.rtl) g.right - along - width else g.left + along
                            translationY = g.bottom - height - inset
                            val s = mix(0.5f, 1f, v) * (1f - 0.04f * squeeze.value)
                            scaleX = s
                            scaleY = s
                            alpha = step(0.1f, 0.8f, v)
                        }
                    }
                }
                .clip(shape)
                .background(if (hero) ink else lerp(color, ink, 0.16f))
                .noRippleClickable(press, enabled = key.enabled && !card.closing) {
                    haptics.performClick()
                    onClick()
                }
                .semantics {
                    role = Role.Button
                    contentDescription = key.label
                },
        ) {
            InboxTurningIcon(key.icon, tint = if (hero) color else ink)
        }
    }
}

/** An icon that turns into the next one: the old shrinks away as the new grows out of it. */
@Composable
internal fun InboxTurningIcon(icon: ImageVector, tint: Color, modifier: Modifier = Modifier) {
    val springs = rememberInboxSprings()
    var shown by remember { mutableStateOf(icon) }
    val size = remember { Animatable(1f) }
    LaunchedEffect(icon) {
        if (shown != icon) {
            size.animateTo(0.4f, springs.close)
            shown = icon
            size.animateTo(1f, springs.quick)
        }
    }
    Icon(
        shown,
        contentDescription = null,
        tint = tint,
        modifier = modifier.size(28.dp).graphicsLayer {
            scaleX = size.value
            scaleY = size.value
        },
    )
}

/** A key's corners: round at the card's ends, small between keys, opening up as it is pressed. */
internal class KeyShape(private val first: Boolean, private val last: Boolean, private val pressed: () -> Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val round = CornerRadius(32.dp.toPx())
        val small = CornerRadius(mix(8.dp.toPx(), 24.dp.toPx(), pressed().coerceIn(0f, 1f)))
        val rtl = layoutDirection == LayoutDirection.Rtl
        val left = if (if (rtl) last else first) round else small
        val right = if (if (rtl) first else last) round else small
        Outline.Rounded(RoundRect(0f, 0f, size.width, size.height, left, right, right, left))
    }
}

/** The accounts that have it, and the way to them: the card's other side. */
@Composable
private fun InboxCardMoreKey(row: InboxRowUi, card: InboxCard, ink: Color, modifier: Modifier, onClick: () -> Unit) {
    val label = stringResource(R.string.inbox_matches_header)
    val turned = card.more.targetValue > 0.5f
    val turn = {
        onClick()
        true
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .demoTarget("inboxCardMore")
            .clip(androidx.compose.foundation.shape.CircleShape)
            .handPointer()
            .noRippleClickable(remember { MutableInteractionSource() }, enabled = !card.closing, onClick = onClick)
            .semantics {
                role = Role.Button
                contentDescription = label
                if (turned) collapse(action = turn) else expand(action = turn)
            }
            .padding(12.dp),
    ) {
        Icon(
            YoinSymbols.ChevronDown,
            contentDescription = null,
            tint = ink,
            modifier = Modifier.size(24.dp).graphicsLayer { rotationZ = -90f + 180f * card.more.value * 0.5f },
        )
    }
}

/** The card's other side: where it came from, the accounts that have it, and everything else it can do. */
@Composable
private fun InboxCardMore(
    row: InboxRowUi,
    card: InboxCard,
    host: InboxHost,
    places: CardPlaces,
    room: InboxCardRoom,
    springs: InboxSprings,
    lifted: () -> Float,
    onAdd: (InboxAccountUi) -> Unit,
) {
    val there = remember(card) { androidx.compose.runtime.derivedStateOf { card.more.value > 0.01f } }
    if (!there.value) return
    val gap = with(LocalDensity.current) { 8.dp.toPx() }
    val rise = gap * 3
    // The card is as tall as this side needs, up to what the window has.
    var tall by remember(card) { mutableIntStateOf(0) }
    val air = with(LocalDensity.current) { 16.dp.toPx() }
    val over = room.top + air - places.ground.top
    val most = if (room.middle == null) over else 2 * max(over, places.ground.bottom - room.bottom + air)
    LaunchedEffect(tall, places, most) {
        if (tall == 0) return@LaunchedEffect
        val slack = (places.keysTop - gap - (places.small.bottom + gap) - tall).coerceAtLeast(min(most, 0f))
        if (card.slack.value == 0f && card.more.value < 0.1f) card.slack.snapTo(slack) else card.slack.to(slack, springs.place)
    }
    Column(
        Modifier
            .laidAt {
                val top = min(places.small.bottom + gap + card.slack.value, places.keysTop - gap)
                Rect(places.ground.left, top, places.ground.right, places.keysTop - gap)
                    .translate(0f, lifted() + (1f - card.more.value) * rise)
            }
            .graphicsLayer {
                // Closing, it goes first: the cover and the words come back over where it was.
                alpha = step(0.25f, 0.9f, card.more.value) * if (card.closing) step(0.8f, 1f, card.openness) else 1f
            }
            .verticalScroll(rememberScrollState()),
    ) {
        Column(Modifier.onSizeChanged { tall = it.height }) {
            val color = rememberInboxColor(row.coverUrl, row.kind, row.title)
            val ink = inboxInkOn(color)
            val menu = { account: InboxAccountUi ->
                host.songMenu?.let { open -> inboxFoundTrack(row, account)?.let { song -> { open(song, !account.isActive) } } }
            }
            val original = row.original
            if (original != null) {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { InboxMarkLine(row, host.now, ink) }
                InboxOriginalPanel(
                    row = row,
                    original = original,
                    startInset = 8.dp,
                    endInset = 8.dp,
                    onPlayOriginal = { host.actions.playOriginal(row.id) },
                    onRename = { title, artist -> host.actions.rename(row.id, title, artist) },
                    onDownload = { host.actions.download(row.id) },
                    onPlayOn = { profileId -> host.actions.playOn(row.id, profileId) },
                    onAdd = onAdd,
                    onMenu = menu,
                    onArchive = null,
                    onOpenLink = { host.actions.openLink(row.id) }.takeIf { original.type == InboxOriginal.Type.NavidromeShare },
                    onRecognize = host.actions.recognize?.takeIf { original.type == InboxOriginal.Type.File }?.let { recognize -> { recognize(row.id) } },
                    recognition = host.actions.recognition(row.id),
                )
            } else {
                row.accounts.forEach { account ->
                    InboxAccountRow(
                        account = account,
                        kind = row.kind,
                        artist = row.artist,
                        ink = ink,
                        ground = color,
                        onAdd = { onAdd(account) },
                        onResearch = { host.research(row.id, account.profileId) },
                        onPlay = { host.actions.playOn(row.id, account.profileId) },
                        onMenu = menu(account),
                        modifier = Modifier.padding(start = 16.dp, end = 8.dp),
                    )
                }
                InboxCardFoot(row, host, ink)
            }
        }
    }
}

/** Under the accounts: the way it came in and how long ago, and, for one shared as a link, the way back to that. */
@Composable
private fun InboxCardFoot(row: InboxRowUi, host: InboxHost, ink: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp).heightIn(min = 40.dp),
    ) {
        Box(Modifier.weight(1f)) { InboxMarkLine(row, host.now, ink) }
        // A song or album opens on its service's account, else searched in the one in use; a playlist or artist on its
        // service's account, else its songs' page or the link outside Yoin ([InboxViewModel.open]).
        if (row.linkUrl != null || row.artistId != null) {
            val haptics = rememberYoinHaptics()
            val press = remember { MutableInteractionSource() }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .pressSqueeze(press)
                    .noRippleClickable(press) {
                        haptics.performClick()
                        host.open(row.id)
                    }
                    .semantics { role = Role.Button }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp),
            ) {
                Icon(YoinSymbols.Launch, contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.inbox_open_in_yoin), style = MaterialTheme.typography.labelLarge, color = ink)
            }
        }
    }
}
