package com.gpo.yoin.ui.component

import android.content.Intent
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.gpo.yoin.util.runSuspendCatching
import kotlin.math.hypot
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
     * Opens a page with [launch], which grows out of this piece: [corner] a share of its width, [lean] its degrees.
     * [layer] takes its picture. Without one the page opens as any other.
     */
    suspend fun growInto(key: String, layer: GraphicsLayer, corner: Float, lean: Float, launch: () -> Unit) {
        val picture = withTimeoutOrNull(PictureWaitMs) { runSuspendCatching { picture(layer) }.getOrNull() }
        taking = null
        if (picture == null) launch() else PagePieces.offering(PagePiece(key, picture, corner, lean, this), launch)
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
    internal var spot: PagePieceSpot,
) {
    /** The page has it now: its place under the page is empty. */
    var lifted by mutableStateOf(false)
        internal set

    private var last: Rect? = null

    /** Still there to go back to. */
    internal val there: Boolean get() = spot.place() != null

    /** How a page of [size] is seen [left] of the way back in its piece (0 the whole window, 1 the piece). */
    internal fun frame(size: Size, left: Float): Frame? {
        val place = (spot.place() ?: last ?: return null).also { last = it }
        val at = lerp(Rect(Offset.Zero, size), place, left)
        val scale = maxOf(at.width / size.width, at.height / size.height, 0.001f)
        val part = Size(at.width / scale, at.height / scale)
        return Frame(
            center = at.center,
            scale = scale,
            part = Rect(Offset((size.width - part.width) / 2, 0f), part),
            corner = corner * place.width * left.coerceIn(0f, 1f) / scale,
            lean = lean * left,
        )
    }

    /** [part] of the page, in its own px, seen at [scale] round [center]. */
    internal class Frame(val center: Offset, val scale: Float, val part: Rect, val corner: Float, val lean: Float)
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

    /** Called where a detail window is started: [intent]'s page takes the piece on offer. */
    internal fun stamp(intent: Intent) {
        val piece = offered ?: return
        open[piece.key] = piece
        intent.putExtra(EXTRA_PIECE, piece.key)
    }

    /** The piece the page of [intent] grew out of; null for none (or a page made again after the app was gone). */
    internal fun of(intent: Intent?): PagePiece? = intent?.getStringExtra(EXTRA_PIECE)?.let(open::get)

    /** The page has gone back into [piece], or away. */
    internal fun done(piece: PagePiece) {
        piece.lifted = false
        if (open[piece.key] === piece) open.remove(piece.key)
    }

    private const val EXTRA_PIECE = "pagePiece"
}

/**
 * A page growing out of [piece] and back into it; [left] is how much of that way lies ahead of the open page (1: the
 * piece). It fills the frame it grows in, from the page's top, with the piece's picture over it at the small end.
 */
internal fun Modifier.growsFrom(piece: PagePiece, left: () -> Float): Modifier = this
    .graphicsLayer {
        val t = left()
        if (t <= 0f || size.minDimension <= 0f) return@graphicsLayer
        val frame = piece.frame(size, t) ?: return@graphicsLayer
        val middle = frame.part.center
        transformOrigin = TransformOrigin(middle.x / size.width, middle.y / size.height)
        scaleX = frame.scale
        scaleY = frame.scale
        rotationZ = frame.lean
        translationX = frame.center.x - middle.x
        translationY = frame.center.y - middle.y
        shape = PartShape(frame.part, frame.corner)
        clip = true
    }
    .drawWithContent {
        drawContent()
        val t = left()
        val alpha = ((t - PictureGone) / (PictureWhole - PictureGone)).coerceIn(0f, 1f)
        val part = (if (alpha > 0f) piece.frame(size, t) else null)?.part ?: return@drawWithContent
        drawImage(
            image = piece.picture,
            dstOffset = IntOffset(part.left.roundToInt(), 0),
            dstSize = IntSize(part.width.roundToInt(), part.width.roundToInt()),
            alpha = alpha,
            filterQuality = FilterQuality.Medium,
        )
    }

private class PartShape(private val part: Rect, private val corner: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = corner.coerceIn(0f, part.minDimension / 2)
        return Outline.Rounded(RoundRect(part, CornerRadius(r, r)))
    }
}

/** The piece's picture is whole down to here on the way out, and gone from there on. */
private const val PictureWhole = 0.75f
private const val PictureGone = 0.25f
