package com.gpo.yoin.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Size
import coil3.toBitmap
import com.gpo.yoin.ui.memories.showcase.MemoryPalette
import com.gpo.yoin.ui.memories.showcase.memoryCoverColors
import com.gpo.yoin.ui.theme.CoverSeedExtractor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The shapes the widgets draw with — the app's own MaterialShapes, never hand-drawn look-alikes. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal object WidgetShapes {
    val Bun: RoundedPolygon get() = MaterialShapes.Bun
    val Circle: RoundedPolygon get() = MaterialShapes.Circle
    val Ghostish: RoundedPolygon get() = MaterialShapes.Ghostish
    val Clover4Leaf: RoundedPolygon get() = MaterialShapes.Clover4Leaf

    /**
     * Where a lead silhouette's body (the rounded rect) joins the shape, as a fraction of the shape's width:
     * the x of the shape's top / bottom extreme on its right half, so the seam is tangent (Figma v3).
     */
    fun leadJoin(shape: RoundedPolygon): Float = if (shape === Clover4Leaf) 0.70f else 0.5f
}

/**
 * Bitmaps for one widget update, shared across every size the launcher asked for (SizeMode.Exact renders a layout
 * per size): RemoteViews dedups by instance, so the same art drawn once keeps the update under the binder /
 * widget bitmap budget.
 *
 * [preview]: the bitmaps of a generated picker preview (Android 15+). The system keeps a generated preview as a
 * proto in which every bitmap is re-encoded as lossless WebP, and an ALPHA_8 bitmap can't be encoded (it comes back
 * empty: the Bun backing vanished from the picker, YOI-135). A preview's masks are therefore kept as ARGB_8888; a
 * placed widget's stay ALPHA_8, a quarter of the memory.
 */
internal class WidgetBitmaps(context: Context, private val preview: Boolean = false) {
    /** Art never needs more than 2× — beyond that it only inflates the RemoteViews parcel. */
    val scale: Float = minOf(context.resources.displayMetrics.density, 2f)
    private val cache = HashMap<String, Bitmap>()

    fun px(dp: Float): Int = (dp * scale).roundToInt().coerceAtLeast(1)

    fun of(key: String, make: () -> Bitmap): Bitmap = cache.getOrPut(key) { make().let { if (preview) it.storable() else it } }
}

/** [this] as a bitmap the preview store can encode: an ALPHA_8 mask redrawn white on ARGB_8888, others as they are. */
internal fun Bitmap.storable(): Bitmap {
    if (config != Bitmap.Config.ALPHA_8) return this
    val out = createBitmap(width, height)
    // An ALPHA_8 bitmap draws in the paint's colour: white, as the masks are, so a tint still colours it.
    Canvas(out).drawBitmap(this, 0f, 0f, Paint().apply { color = Color.WHITE })
    return out
}

internal object WidgetArt {

    suspend fun load(context: Context, url: String?, px: Int): Bitmap? {
        url ?: return null
        return try {
            withContext(Dispatchers.IO) {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .size(Size(px, px))
                    .allowHardware(false)
                    .build()
                (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        }
    }

    /** All covers at once, each given [perImageMs] — one slow server must not stall the widget. */
    suspend fun loadAll(context: Context, urls: List<String?>, px: Int, perImageMs: Long = 4_000L): List<Bitmap?> =
        coroutineScope {
            urls.map { url -> async { withTimeoutOrNull(perImageMs) { load(context, url, px) } } }.awaitAll()
        }

    fun palette(bitmap: Bitmap?): WidgetPalette {
        bitmap ?: return WidgetPalette.Fallback
        val colors = runCatching { memoryCoverColors(CoverSeedExtractor.palette(bitmap)) }.getOrNull()
            ?: return WidgetPalette.Fallback
        val p = MemoryPalette.fromBackdrop(colors.seed, colors.accent)
        return WidgetPalette(p.base.toArgb(), p.accent.toArgb(), p.deep.toArgb(), p.soft.toArgb())
    }

    /** Centre-cropped square image with a fixed corner radius (covers: Cover 4dp / Hero 8dp). */
    fun rounded(src: Bitmap?, sizePx: Int, radiusPx: Float, placeholder: Int): Bitmap {
        val out = createBitmap(sizePx, sizePx)
        val canvas = Canvas(out)
        val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
        canvas.drawRoundRect(rect, radiusPx, radiusPx, imagePaint(src, sizePx, placeholder))
        return out
    }

    /** Artists are always circles. */
    fun circle(src: Bitmap?, sizePx: Int, placeholder: Int): Bitmap {
        val out = createBitmap(sizePx, sizePx)
        val r = sizePx / 2f
        Canvas(out).drawCircle(r, r, r, imagePaint(src, sizePx, placeholder))
        return out
    }

    fun entityImage(src: Bitmap?, entity: WidgetEntity, sizePx: Int, radiusPx: Float, placeholder: Int): Bitmap =
        if (entity == WidgetEntity.ARTIST) circle(src, sizePx, placeholder) else rounded(src, sizePx, radiusPx, placeholder)

    private fun imagePaint(src: Bitmap?, sizePx: Int, placeholder: Int): Paint {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (src == null) {
            paint.color = placeholder
            return paint
        }
        val scale = max(sizePx / src.width.toFloat(), sizePx / src.height.toFloat())
        val dx = (sizePx - src.width * scale) / 2f
        val dy = (sizePx - src.height * scale) / 2f
        paint.shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(scale, scale); postTranslate(dx, dy) })
        }
        return paint
    }

    /** [shape] fitted (aspect kept, centred) into [rect] as an android Path. */
    fun path(shape: RoundedPolygon, rect: RectF): Path {
        val bounds = shape.calculateBounds()
        val w = bounds[2] - bounds[0]
        val h = bounds[3] - bounds[1]
        val s = minOf(rect.width() / w, rect.height() / h)
        val matrix = Matrix().apply {
            setTranslate(-bounds[0], -bounds[1])
            postScale(s, s)
            postTranslate(rect.left + (rect.width() - w * s) / 2f, rect.top + (rect.height() - h * s) / 2f)
        }
        return shape.toPath().apply { transform(matrix) }
    }

    /**
     * White mask of a lead silhouette's head: the shape at full height plus the body's start, so a rounded body
     * laid behind from [WidgetShapes.leadJoin] reads as one outline (the body's own left corners stay hidden).
     * Tinted at render time so it follows the theme.
     */
    fun leadMask(shape: RoundedPolygon, heightPx: Int): Bitmap {
        val probe = path(shape, RectF(0f, 0f, heightPx.toFloat(), heightPx.toFloat()))
        val b = RectF().also { probe.computeBounds(it, true) }
        // Re-fit so the shape's own height is the full widget height.
        val scale = heightPx / b.height()
        val w = (b.width() * scale).roundToInt()
        val out = createBitmap(w, heightPx, Bitmap.Config.ALPHA_8)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawPath(path(shape, RectF(0f, 0f, w.toFloat(), heightPx.toFloat())), paint)
        val join = w * WidgetShapes.leadJoin(shape)
        canvas.drawRect(join, 0f, w.toFloat(), heightPx.toFloat(), paint)
        return out
    }

    /** White mask of any shape at [sizePx], for tinted dots / chips. */
    fun mask(shape: RoundedPolygon, sizePx: Int): Bitmap {
        val out = createBitmap(sizePx, sizePx, Bitmap.Config.ALPHA_8)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        Canvas(out).drawPath(path(shape, RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())), paint)
        return out
    }
}
