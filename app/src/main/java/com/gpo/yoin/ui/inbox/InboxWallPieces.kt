@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.rememberExpressiveBackdropColors
import com.gpo.yoin.ui.component.rememberHeldMorphShape
import com.gpo.yoin.ui.component.rememberLetterCoverColors
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/*
 * What the wall is made of: a cover on the shape of its kind in the cover's own colour, and a picture as a photo
 * print with a white border, the songs found in it peeking out below. Both fill the square they are given, so the
 * wall, a flight and the opened card draw the same thing.
 */

/** The cover's share of its square: the shape shows round its top and start. */
internal const val InboxCoverShare = 0.76f
internal val InboxCoverCorner = 8.dp

/** The print in its square: the paper's side and inset, its border, and the found covers behind it. */
internal const val PrintInset = 0.03f
internal const val PrintShare = 0.94f
internal const val PrintBorder = 0.034f
internal const val PeekShare = 0.285f
internal const val PeekTop = 0.835f
private const val PeekHidden = 0.6f
internal val PrintCorner = 4.dp

/** The paper a picture is printed on: a photo is white by day and by night. */
internal val PrintPaper = Color.White
private val PrintShade = Color.Black
private const val PileShade = .1f

/** How many found songs peek out from behind a print. */
internal const val PeekCount = 3

internal fun peekLeft(index: Int): Float = 0.065f + index * 0.325f

internal fun peekLean(index: Int): Float = when (index % 3) {
    0 -> -4f
    1 -> 3f
    else -> -3f
}

/** How a print under the first one lies, turned away from it: the first to one side, the next to the other. */
private fun pileLean(index: Int): Float = if (index % 2 == 0) 4.5f else -4f

/** A print's lean, always the same for the same picture: 1.6° to 2.2°, either way. Nothing else on the wall leans. */
internal fun inboxPrintLean(row: InboxRowUi): Float {
    if (row.image == null) return 0f
    val hash = abs(row.id.hashCode())
    return (1.6f + (hash / 2 % 4) * 0.2f) * if (hash % 2 == 0) 1f else -1f
}

/** The middle of what is looked at in [row]'s square (its cover, or its print), as shares of the square. */
internal fun inboxPictureMiddle(row: InboxRowUi, rtl: Boolean): Offset = when {
    row.image != null -> Offset(PrintInset + PrintShare / 2, PrintShare / 2)
    row.kind == InboxKind.Artist -> Offset(0.5f, 0.5f)
    else -> Offset(if (rtl) InboxCoverShare / 2 else 1f - InboxCoverShare / 2, 1f - InboxCoverShare / 2)
}

/** How wide that is, as a share of the square. */
internal fun inboxPictureShare(row: InboxRowUi): Float = when {
    row.image != null -> PrintShare
    row.kind == InboxKind.Artist -> 1f
    else -> InboxCoverShare
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun InboxKind.polygon(): RoundedPolygon = when (this) {
    InboxKind.Song, InboxKind.Artist, InboxKind.Image -> MaterialShapes.Circle
    InboxKind.Album -> MaterialShapes.Bun
    InboxKind.Playlist -> MaterialShapes.Ghostish
}

/** The shape a cover stands on: its kind's, or the triangle while it is what plays ([rememberHeldMorphShape]). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun inboxShape(kind: InboxKind, playing: Boolean): RoundedPolygon =
    if (playing && kind != InboxKind.Artist) MaterialShapes.Triangle else kind.polygon()

internal fun InboxKind.fallbackIcon(): ImageVector = when (this) {
    InboxKind.Song, InboxKind.Image -> YoinSymbols.MusicNote
    InboxKind.Album -> YoinSymbols.Album
    InboxKind.Playlist -> YoinSymbols.Playlist
    InboxKind.Artist -> YoinSymbols.Artist
}

/** The colour a cover stands on: its own, or its letter cover's backdrop where a playlist has none. */
@Composable
internal fun rememberInboxColor(coverUrl: String?, kind: InboxKind, title: String): Color {
    val scheme = MaterialTheme.colorScheme
    val own = rememberExpressiveBackdropColors(
        model = coverUrl,
        fallbackBaseColor = scheme.secondaryContainer,
        fallbackAccentColor = scheme.tertiaryContainer,
    ).baseColor
    val letter = if (kind == InboxKind.Playlist && coverUrl.isNullOrBlank()) rememberLetterCoverColors(title).backdrop else null
    return letter ?: own
}

/** What is written on [ground]: nearly white, or nearly black where white would not read, with a breath of it. */
internal fun inboxInkOn(ground: Color): Color =
    if (1.05f / (ground.luminance() + 0.05f) > 4.2f) lerp(ground, Color.White, 0.93f) else lerp(ground, DarkInk, 0.84f)

private val DarkInk = Color(0xFF100E22)

/** Rounded corners whose radius (px) is read as the outline is drawn. */
internal class LiveCorner(private val radius: () -> Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = radius().coerceIn(0f, size.minDimension / 2)
        return Outline.Rounded(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r, r)))
    }
}

/**
 * A cover on its shape. [shape] (0 → 1) grows the shape out from behind the cover; [corner] is the cover's, px.
 * Still being read ([seeking]) there is no cover yet: a shape that keeps turning into the next stands in, and the
 * cover grows out of it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun InboxCoverArt(
    coverUrl: String?,
    kind: InboxKind,
    title: String,
    shape: () -> Float,
    corner: () -> Float,
    modifier: Modifier = Modifier,
    seeking: Boolean = false,
    playing: Boolean = false,
    requestSizePx: Int = InboxCoverPx,
    piece: Modifier = Modifier,
    over: @Composable BoxScope.() -> Unit = {},
) {
    val rounded = remember(corner) { LiveCorner(corner) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(modifier) {
        if (kind == InboxKind.Artist) {
            ExpressiveMediaArtwork(
                model = coverUrl,
                contentDescription = null,
                shape = CircleShape,
                fallbackIcon = kind.fallbackIcon(),
                tonalElevation = 0.dp,
                requestSizePx = requestSizePx,
                modifier = Modifier.matchParentSize().then(piece),
            )
            Box(Modifier.matchParentSize(), content = over)
            return@Box
        }
        val color = rememberInboxColor(coverUrl, kind, title)
        val outline = rememberHeldMorphShape(kind.polygon(), held = playing, target = inboxShape(kind, playing = true))
        // The name was read and its cover is on its way: the shape keeps turning until the cover can be shown.
        val began = remember { seeking }
        val looking = seeking || began && !rememberCoverRead(coverUrl, requestSizePx)
        val found = rememberArrival(!looking)
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    val s = (shape() * found.value).coerceAtLeast(0f)
                    scaleX = s
                    scaleY = s
                    val x = if (rtl) InboxCoverShare / 2 else 1f - InboxCoverShare / 2
                    transformOrigin = TransformOrigin(x, 1f - InboxCoverShare / 2)
                }
                .clip(outline)
                .background(color),
        )
        InboxSeekingShape(shown = looking, modifier = Modifier.fillMaxSize(InboxCoverShare).align(Alignment.Center))
        Box(
            Modifier
                .fillMaxSize(InboxCoverShare)
                .align(Alignment.BottomEnd)
                .graphicsLayer {
                    val s = found.value.coerceAtLeast(0f)
                    scaleX = s
                    scaleY = s
                }
                .then(piece),
        ) {
            ExpressiveMediaArtwork(
                model = coverUrl,
                contentDescription = null,
                shape = rounded,
                fallbackIcon = kind.fallbackIcon(),
                tonalElevation = 0.dp,
                requestSizePx = requestSizePx,
                fallbackName = title.takeIf { kind == InboxKind.Playlist },
                modifier = Modifier.fillMaxSize(),
            )
            over()
        }
    }
}

/** Whether [url]'s picture has been read at [px] (or can't be: there is nothing more to wait for). */
@Composable
private fun rememberCoverRead(url: String?, px: Int): Boolean {
    val context = LocalPlatformContext.current
    var read by remember(url) { mutableStateOf(url.isNullOrBlank()) }
    LaunchedEffect(url) {
        if (read) return@LaunchedEffect
        withTimeoutOrNull(CoverWaitMs) {
            SingletonImageLoader.get(context).execute(ImageRequest.Builder(context).data(url).size(px).build())
        }
        // The cover itself is read alongside and fades up: it is whole by the time it grows out.
        delay(CoverFadeMs)
        read = true
    }
    return read
}

private const val CoverWaitMs = 8_000L
private const val CoverFadeMs = 180L

/** 1 while [there], 0 while not; it grows in on the quick spring when that changes, never when it starts out there. */
@Composable
internal fun rememberArrival(there: Boolean): Animatable<Float, AnimationVector1D> {
    val springs = rememberInboxSprings()
    val value = remember { Animatable(if (there) 1f else 0f) }
    LaunchedEffect(there) { value.animateTo(if (there) 1f else 0f, if (there) springs.quick else springs.close) }
    return value
}

/** What is still being looked for: one shape that keeps turning into the next. It shrinks away as the find grows. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun InboxSeekingShape(shown: Boolean, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    val size = rememberArrival(shown)
    var here by remember { mutableStateOf(shown) }
    LaunchedEffect(shown) {
        if (shown) here = true
    }
    LaunchedEffect(shown, size.isRunning) { if (!shown && !size.isRunning) here = false }
    if (!here) return
    val grown = modifier.graphicsLayer {
        val s = size.value.coerceAtLeast(0f)
        scaleX = s
        scaleY = s
    }
    if (LocalInboxCovered.current()) {
        LoadingIndicator(progress = { 0f }, color = color, polygons = SeekingShapes, modifier = grown)
    } else {
        LoadingIndicator(color = color, polygons = SeekingShapes, modifier = grown)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val SeekingShapes: List<RoundedPolygon> by lazy {
    listOf(
        MaterialShapes.Cookie12Sided,
        MaterialShapes.Cookie4Sided,
        MaterialShapes.Clover4Leaf,
        MaterialShapes.Cookie9Sided,
        MaterialShapes.Circle,
    )
}

/**
 * A picture as a print: white paper, the picture in it, and up to three found covers peeking out below ([peek]: how
 * far each is out, 0 → 1). While it is being read a turning shape peeks out where the first cover will be. Several
 * pictures are a small pile of prints: the next ones lie under the first, each turned a little further.
 */
@Composable
internal fun InboxPrintArt(
    image: InboxImageUi,
    lean: () -> Float,
    peek: (Int) -> Float,
    modifier: Modifier = Modifier,
    seeking: Boolean = false,
    piece: Modifier = Modifier,
) {
    val stickers = image.stickers.take(PeekCount)
    val under = image.behind
    Layout(
        modifier = modifier.graphicsLayer {
            rotationZ = lean()
            transformOrigin = TransformOrigin(PrintInset + PrintShare / 2, PrintShare / 2)
        },
        content = {
            under.forEachIndexed { i, print ->
                // White on white is one sheet: each lies a little deeper in the dark.
                val shade = PrintShade.copy(alpha = PileShade * (i + 1))
                Box(
                    Modifier.clip(RoundedCornerShape(PrintCorner)).background(PrintPaper).drawWithContent {
                        drawContent()
                        drawRect(shade)
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    PrintPicture(print.filePath, InboxCoverPx, Modifier.fillMaxSize(1f - 2 * PrintBorder / PrintShare))
                }
            }
            InboxSeekingShape(shown = seeking)
            Box(piece.background(PrintPaper, RoundedCornerShape(PrintCorner)), contentAlignment = Alignment.Center) {
                PrintPicture(image.filePath, InboxCoverPx, Modifier.fillMaxSize(1f - 2 * PrintBorder / PrintShare))
            }
            stickers.forEach { sticker ->
                ExpressiveMediaArtwork(
                    model = sticker.coverUrl,
                    contentDescription = null,
                    shape = RoundedCornerShape(InboxCoverCorner),
                    fallbackIcon = YoinSymbols.MusicNote,
                    tonalElevation = 0.dp,
                    requestSizePx = InboxPeekPx,
                )
            }
        },
    ) { measurables, constraints ->
        val side = constraints.maxWidth
        fun square(share: Float) = Constraints.fixed((side * share).roundToInt(), (side * share).roundToInt())
        // The turning shape is there or not (gone, it is nothing to lay out): counted from the end.
        val covers = measurables.takeLast(stickers.size).map { it.measure(square(PeekShare)) }
        val prints = measurables.take(under.size).map { it.measure(square(PrintShare)) }
        val rest = measurables.drop(under.size).dropLast(stickers.size)
        val paper = rest.last().measure(square(PrintShare))
        val shape = rest.getOrNull(rest.size - 2)?.measure(square(PeekShare))
        layout(side, side) {
            for (i in prints.indices.reversed()) {
                prints[i].placeWithLayer((PrintInset * side).roundToInt(), 0) { rotationZ = pileLean(i) }
            }
            shape?.placeWithLayer((peekLeft(0) * side).roundToInt(), ((PeekTop - 0.06f) * side).roundToInt())
            covers.forEachIndexed { i, cover ->
                cover.placeWithLayer((peekLeft(i) * side).roundToInt(), 0) {
                    val v = peek(i)
                    translationY = (PeekHidden + (PeekTop - PeekHidden) * v) * side
                    rotationZ = peekLean(i) * v
                    alpha = if (v < 0.02f) 0f else 1f
                }
            }
            paper.place((PrintInset * side).roundToInt(), 0)
        }
    }
}

/** A picture of the wall's in the memory cache (a kept picture never changes), for its page to show until its own is read. */
internal fun printMemoryKey(filePath: String, sizePx: Int = InboxCoverPx): String = "inbox-print:$sizePx:$filePath"

/** The picture itself (a long screenshot shows its top). */
@Composable
internal fun PrintPicture(
    filePath: String,
    requestSizePx: Int,
    modifier: Modifier = Modifier,
    ground: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    val context = LocalPlatformContext.current
    val request = remember(filePath, requestSizePx) {
        ImageRequest.Builder(context)
            .data(File(filePath))
            .size(requestSizePx)
            .memoryCacheKey(printMemoryKey(filePath, requestSizePx))
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        alignment = Alignment.TopCenter,
        // A pixel inside the picture: leaning, the picture's soft edge would show it as a dark line on the white paper.
        modifier = modifier.drawBehind {
            if (size.minDimension > 2f) drawRect(ground, Offset(1f, 1f), Size(size.width - 2f, size.height - 2f))
        },
    )
}

/** How far each found cover is out from behind its print; they slide out one after the other once [ready]. */
@Composable
internal fun rememberPeeks(count: Int, ready: Boolean): (Int) -> Float {
    val springs = rememberInboxSprings()
    val outs = remember { List(PeekCount) { Animatable(if (ready && it < count) 1f else 0f) } }
    LaunchedEffect(count, ready) {
        outs.forEachIndexed { i, out ->
            val to = if (ready && i < count) 1f else 0f
            launch {
                if (to > out.value) delay(60L + 70L * i)
                out.animateTo(to, if (to > 0f) springs.quick else springs.close)
            }
        }
    }
    return { outs[it].value }
}

/** Covers and pictures are decoded once at these sizes, whatever size a moving piece is drawn at. */
internal const val InboxCoverPx = 512
private const val InboxPeekPx = 160

/** The oldest piece of a full Inbox breaking up into dots ([inboxEdgeDissolve]), coming and going on a slow fade. */
@Composable
internal fun rememberRollOff(rollsOff: Boolean): () -> Float {
    val springs = rememberInboxSprings()
    val value = animateFloatAsState(if (rollsOff) 1f else 0f, springs.fade, label = "inboxRollsOff")
    return { value.value }
}
