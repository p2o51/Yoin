package com.gpo.yoin.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import com.gpo.yoin.ui.detail.DetailHostMode
import com.gpo.yoin.ui.detail.LocalDetailHostMode
import com.gpo.yoin.util.runSuspendCatching
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.withTimeoutOrNull

/*
 * A page growing out of a piece of the page under it, and going back into it. The two are windows of their own, so
 * they can't share the element itself: the piece's picture goes along ([PagePiece.picture]), and the page under it
 * keeps saying where the piece is ([PagePieceSpot]) and leaves that place empty while the page has it.
 */

/** Where a square piece stands on its page. */
@Stable
class PagePieceSpot {
    internal var at: LayoutCoordinates? = null
    internal var taking by mutableStateOf<GraphicsLayer?>(null)

    /** Its square in the window, leaning or not; null while it isn't there. */
    internal fun place(): Rect? {
        val at = at?.takeIf { it.isAttached } ?: return null
        val half = at.size.height / 2f
        val start = at.localToWindow(Offset(0f, half))
        val end = at.localToWindow(Offset(at.size.width.toFloat(), half))
        return Rect((start + end) / 2f, hypot(end.x - start.x, end.y - start.y) / 2)
    }

    private suspend fun picture(layer: GraphicsLayer): ImageBitmap? {
        taking = layer
        // Drawn in the first frame, whole by the second.
        repeat(2) { withFrameNanos { } }
        taking = null
        return layer.toImageBitmap()
    }

    /**
     * Opens a page with [launch], which grows out of this piece: [corner] a share of its width, [lean] its degrees,
     * [rim] the share of it that is the paper round a print.
     * [layer] takes its picture. Without one the page opens as any other.
     */
    suspend fun growInto(key: String, layer: GraphicsLayer, corner: Float, lean: Float, rim: Float = 0f, launch: () -> Unit) {
        val picture = withTimeoutOrNull(PictureWaitMs) { runSuspendCatching { picture(layer) }.getOrNull() }
        taking = null
        if (picture == null) launch() else PagePieces.offering(PagePiece(key, picture, corner, lean, rim, this), launch)
    }

    private companion object {
        const val PictureWaitMs = 250L
    }
}

/** The square piece this is on, for a page to grow out of under [key]. */
fun Modifier.pagePieceSpot(key: String, spot: PagePieceSpot): Modifier = this
    .onPlaced {
        spot.at = it
        // The page under it was made again meanwhile: this is the piece now.
        PagePieces[key]?.spot = spot
    }
    .graphicsLayer { alpha = if (PagePieces[key]?.lifted == true) 0f else 1f }
    .drawWithContent {
        val layer = spot.taking
        if (layer == null) {
            drawContent()
        } else {
            layer.record { this@drawWithContent.drawContent() }
            drawLayer(layer)
        }
    }

/** A piece a page has grown out of. */
@Stable
class PagePiece internal constructor(
    internal val key: String,
    internal val picture: ImageBitmap,
    private val corner: Float,
    private val lean: Float,
    /** The paper round it, a share of its side: the page shows only what is printed on it. */
    private val rim: Float,
    internal var spot: PagePieceSpot,
) {
    /** Down to here on the way out the picture is on its way to the page's own, and then it lets go over that. */
    internal val landed: Float get() = if (rim > 0f) PrintLanded else Landed

    /**
     * How much of the paper round a print is off [left] of the way back: it goes while the print is still whole, over
     * most of the way. Gone all at once, its white frame flashed as the page opened (YOI-186).
     */
    internal fun paperOff(left: Float): Float = if (rim > 0f) ((Square - left) / (Square - PrintLanded)).coerceIn(0f, 1f) else 0f

    /**
     * [off] of the paper in the picture's own px, on each side. With the last of it goes the pixel the paper and the
     * print share, or it lies over the page's picture as a thin bright line.
     */
    internal fun cutPx(off: Float): Int = ceil((rim * picture.width + 1f) * off).toInt()

    /** The page has it now: its place under the page is empty. */
    var lifted by mutableStateOf(false)
        internal set

    private var last: Rect? = null

    /** The page, and where it shows the same picture itself, on what corner ([pagePieceFace]). */
    internal var page: LayoutCoordinates? = null
    internal var face: LayoutCoordinates? = null
    internal var faceCorner = 0.dp

    /**
     * Where the whole piece lies when its picture is on the largest square of [face] from the top, in the page's px;
     * null while that isn't on the page's screen.
     */
    internal fun faceOnPage(): Rect? {
        val page = page?.takeIf { it.isAttached } ?: return null
        val at = page.localBoundingBoxOf(face?.takeIf { it.isAttached } ?: return null, clipBounds = false)
        val side = minOf(at.width, at.height)
        val square = Rect(Offset(at.center.x - side / 2, at.top), Size(side, side))
        if (side <= 0f || !Rect(Offset.Zero, page.size.toSize()).contains(square.center)) return null
        return square.inflate(side * rim / (1f - 2 * rim))
    }

    /** Still there to go back to. */
    internal val there: Boolean get() = spot.place() != null

    /**
     * How a page of [size] is seen [left] of the way back in its piece (0 the whole window, 1 the piece). It is as
     * square as that before it gets there, so nothing of the page is left under the picture on the last of the way.
     * What it has no room for goes at the sides, round [face] where the page shows the picture itself.
     */
    internal fun frame(size: Size, left: Float, face: Rect?): Frame? {
        val place = (spot.place() ?: last ?: return null).also { last = it }
        val square = squareAt(left)
        val width = lerp(size.width, place.width, left)
        val at = Rect(Offset(place.left * left, place.top * left), Size(width, width * lerp(size.height / size.width, 1f, square)))
        val scale = maxOf(at.width / size.width, at.height / size.height, 0.001f)
        val part = Size(at.width / scale, at.height / scale)
        val seen = Rect(Offset(((face?.center?.x ?: (size.width / 2)) - part.width / 2).coerceIn(0f, max(0f, size.width - part.width)), 0f), part)
        return Frame(
            pivot = seen.center,
            center = at.center,
            scale = scale,
            part = seen,
            corner = corner * at.width * square / scale,
            lean = lean * left,
        )
    }

    /** A print lies on the page's own picture all the way, out and back ([printFrame]). */
    internal val keepsToFace: Boolean get() = rim > 0f

    /** [frame] of a print whose picture the page shows at [face]. */
    internal fun faceFrame(size: Size, left: Float, face: Rect): Frame? {
        val place = (spot.place() ?: last ?: return null).also { last = it }
        return printFrame(size, left, face, place, corner, lean)
    }

    /** [part] of the page, in its own px, seen at [scale], its [pivot] at [center]: what it leans round. */
    internal class Frame(val pivot: Offset, val center: Offset, val scale: Float, val part: Rect, val corner: Float, val lean: Float)
}

/**
 * How a page of [size] is seen [left] of the way back into its print at [place]: its picture ([face], the paper round
 * it counted in) goes there in one straight, even move, and what is left of the page round it closes in on it. The way
 * out is the same one.
 *
 * Going by the frame instead ([PagePiece.frame]) has the print slide between the picture and the frame, beside the
 * page's own: for a few frames there were two of them, the same words twice, and the picture braked half way (YOI-186).
 */
internal fun printFrame(size: Size, left: Float, face: Rect, place: Rect, corner: Float, lean: Float): PagePiece.Frame {
    val picture = lerp(face, place, left)
    val closed = squareAt(left).let { it * it * (3f - 2f * it) }
    val part = lerp(Rect(Offset.Zero, size), face, closed)
    return PagePiece.Frame(
        pivot = face.center,
        center = picture.center,
        scale = (picture.width / face.width).coerceAtLeast(0.001f),
        part = part,
        corner = corner * part.width * closed,
        lean = lean * left,
    )
}

/** The pieces pages have grown out of, for the windows on both sides. */
object PagePieces {
    private val open = mutableStateMapOf<String, PagePiece>()
    private var offered: PagePiece? = null

    operator fun get(key: String): PagePiece? = open[key]

    /** Whatever detail page [launch] starts in a window of its own grows out of [piece]. */
    internal fun offering(piece: PagePiece, launch: () -> Unit) {
        offered = piece
        try {
            launch()
        } finally {
            offered = null
        }
    }

    /** A page takes the piece on offer: its key, null for none. */
    internal fun take(): String? {
        val piece = offered ?: return null
        open[piece.key] = piece
        return piece.key
    }

    /** The page has gone back into [piece], or away. */
    internal fun done(piece: PagePiece) {
        piece.lifted = false
        if (open[piece.key] === piece) open.remove(piece.key)
    }
}

/** Where a page shows the picture of the piece it grew out of, on this [corner]: that lands here, and leaves from here. */
@Composable
fun Modifier.pagePieceFace(corner: Dp = 0.dp): Modifier {
    if (LocalDetailHostMode.current != DetailHostMode.Window) return this
    val piece = rememberWindowPiece() ?: return this
    return onPlaced {
        piece.face = it
        piece.faceCorner = corner
    }
}

/**
 * A page growing out of [piece] and back into it; [left] is how much of that way lies ahead of the open page (1: the
 * piece). It fills the frame it grows in, from the page's top; the piece's picture lies over it, from the whole
 * piece to where the page shows it itself. A print lies there from the start. A page that doesn't show it now has it
 * fade over its top.
 */
@Composable
internal fun Modifier.growsFrom(piece: PagePiece, left: () -> Float): Modifier {
    val look = remember(piece) { PieceLook() }

    fun frame(size: Size, t: Float, face: Rect?): PagePiece.Frame? =
        if (face != null && piece.keepsToFace) piece.faceFrame(size, t, face) else piece.frame(size, t, face)
    return this
        .graphicsLayer {
            val t = left()
            if (t <= 0f || size.minDimension <= 0f) return@graphicsLayer
            look.take(piece.faceOnPage(), t)
            val frame = frame(size, t, look.face) ?: return@graphicsLayer
            transformOrigin = TransformOrigin(frame.pivot.x / size.width, frame.pivot.y / size.height)
            scaleX = frame.scale
            scaleY = frame.scale
            rotationZ = frame.lean
            translationX = frame.center.x - frame.pivot.x
            translationY = frame.center.y - frame.pivot.y
            shape = PartShape(frame.part, frame.corner)
            clip = true
        }
        .onPlaced { piece.page = it }
        .drawWithContent {
            drawContent()
            val t = left()
            if (t <= 0f) {
                look.open()
                return@drawWithContent
            }
            val face = look.face
            val alpha = if (face != null) t / piece.landed else (t - PictureGone) / (PictureWhole - PictureGone)
            if (alpha <= 0f) return@drawWithContent
            val part = frame(size, t, face)?.part ?: return@drawWithContent
            val whole = Rect(part.topLeft, Size(part.width, part.width))
            val at = when {
                face == null -> whole
                piece.keepsToFace -> face
                else -> lerp(face, whole, ((t - piece.landed) / (Square - piece.landed)).coerceIn(0f, 1f))
            }
            val off = if (face != null) piece.paperOff(t) else 0f
            val from = piece.cutPx(off)
            // By whole pixels of its own, so that what is printed stays on the page's picture.
            val seen = at.deflate(at.width * from / piece.picture.width)
            // What is left of a pixel is moved, not rounded off: on the page's own picture it would lie beside it.
            val corner = IntOffset(seen.left.roundToInt(), seen.top.roundToInt())
            val picture: DrawScope.() -> Unit = {
                translate(seen.left - corner.x, seen.top - corner.y) {
                    drawImage(
                        image = piece.picture,
                        srcOffset = IntOffset(from, from),
                        srcSize = IntSize(piece.picture.width - 2 * from, piece.picture.height - 2 * from),
                        dstOffset = corner,
                        dstSize = IntSize(seen.width.roundToInt(), seen.height.roundToInt()),
                        alpha = alpha.coerceAtMost(1f),
                        filterQuality = FilterQuality.Medium,
                    )
                }
            }
            val round = piece.faceCorner.toPx() * off
            if (round > 0f) {
                // Without its paper it is on the page's corner, which its own would stick out of.
                look.outline.rewind()
                look.outline.addRoundRect(RoundRect(seen, CornerRadius(round, round)))
                clipPath(look.outline, block = picture)
            } else {
                picture()
            }
        }
}

/** Where the page shows the piece's picture on this way, the same for the frame it is seen in and what is drawn there. */
private class PieceLook {
    var face: Rect? = null
        private set
    private var faced: Boolean? = null

    /** The print's, once it has a corner of the page's. */
    val outline = Path()

    /** Told once for each way: a cover that comes on the way in doesn't make the picture jump. */
    fun take(now: Rect?, left: Float) {
        // At the piece the two look the same: a page still laying itself out has until it leaves that.
        val faced = faced ?: (now != null).also { if (left < Leaving) faced = it }
        face = now.takeIf { faced }
    }

    fun open() {
        faced = null
    }
}

private class PartShape(private val part: Rect, private val corner: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = corner.coerceIn(0f, part.minDimension / 2)
        return Outline.Rounded(RoundRect(part, CornerRadius(r, r)))
    }
}

/** How much of a square the frame is [left] of the way back. */
private fun squareAt(left: Float) = (left / Square).coerceIn(0f, 1f)

/** From here on the frame is a square, and the picture fills it. */
private const val Square = 0.8f

/** On its way out from here on. */
private const val Leaving = 0.98f

/** The picture lies on the page's own from here to the open page, and lets it through; a print, not all of it, sooner. */
private const val Landed = 0.2f
private const val PrintLanded = 0.45f

/** Without one it is whole down to here on the way out, and gone from there on. */
private const val PictureWhole = 0.75f
private const val PictureGone = 0.25f
