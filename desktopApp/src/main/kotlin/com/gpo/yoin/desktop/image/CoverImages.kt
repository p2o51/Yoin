package com.gpo.yoin.desktop.image

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.shared.palette.Palette
import com.gpo.yoin.symbols.YoinSymbols
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image as SkImage
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

/**
 * Cover art for the desktop app: fetched over HTTP, decoded and scaled once per (url, size) with Skia,
 * kept in a small LRU, plus each cover's palette seed (the same Palette pass and swatch order as
 * Android's CoverSeedExtractor). Covers are small and few, so this stays simpler than Coil.
 */
object CoverImages {
    private val http: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(8))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()
    private val gate = Semaphore(6)
    private const val MAX_ENTRIES = 400

    private val bitmaps = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > MAX_ENTRIES
    }
    private val encoded = object : LinkedHashMap<String, ByteArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?) = size > 120
    }
    private val seeds = HashMap<String, Int?>()

    fun cached(url: String, sizePx: Int): ImageBitmap? = synchronized(bitmaps) { bitmaps[key(url, sizePx)] }

    private fun key(url: String, sizePx: Int) = "$sizePx|$url"

    /** The cover at [sizePx] (longest edge), or null when it can't be fetched or decoded. */
    suspend fun load(url: String, sizePx: Int): ImageBitmap? {
        cached(url, sizePx)?.let { return it }
        val bytes = bytes(url) ?: return null
        val bmp = withContext(Dispatchers.Default) { decodeScaled(bytes, sizePx) } ?: return null
        synchronized(bitmaps) { bitmaps[key(url, sizePx)] = bmp }
        return bmp
    }

    /** The cover's colour (vivid, else dominant, else muted swatch), or null. */
    suspend fun seed(url: String): Int? {
        synchronized(seeds) { if (seeds.containsKey(url)) return seeds[url] }
        val small = load(url, 112)
        val seed = small?.let { bmp ->
            withContext(Dispatchers.Default) {
                val px = IntArray(bmp.width * bmp.height)
                bmp.readPixels(px, 0, 0, bmp.width, bmp.height)
                val p = Palette.generate(px, 16)
                (p.vibrantSwatch ?: p.dominantSwatch ?: p.mutedSwatch)?.rgb
            }
        }
        synchronized(seeds) { seeds[url] = seed }
        return seed
    }

    private suspend fun bytes(url: String): ByteArray? {
        synchronized(encoded) { encoded[url]?.let { return it } }
        return gate.withPermit {
            withContext(Dispatchers.IO) {
                runCatching {
                    val req = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(20)).GET().build()
                    val res = http.send(req, HttpResponse.BodyHandlers.ofByteArray())
                    res.body().takeIf { res.statusCode() in 200..299 && it.isNotEmpty() }
                }.getOrNull()
            }
        }?.also { b -> synchronized(encoded) { encoded[url] = b } }
    }

    private fun decodeScaled(bytes: ByteArray, sizePx: Int): ImageBitmap? = runCatching {
        val img = SkImage.makeFromEncoded(bytes)
        val scale = sizePx.toFloat() / maxOf(img.width, img.height)
        if (scale >= 1f) return@runCatching img.toComposeImageBitmap()
        val w = (img.width * scale).toInt().coerceAtLeast(1)
        val h = (img.height * scale).toInt().coerceAtLeast(1)
        val surface = Surface.makeRasterN32Premul(w, h)
        surface.canvas.drawImageRect(
            img,
            Rect.makeWH(img.width.toFloat(), img.height.toFloat()),
            Rect.makeWH(w.toFloat(), h.toFloat()),
            FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR),
            Paint(),
            true,
        )
        surface.makeImageSnapshot().toComposeImageBitmap()
    }.getOrNull()
}

/** A cover's seed colour, null until known (or when there is no cover). */
@Composable
fun rememberCoverSeed(url: String?): Int? {
    val seed by produceState<Int?>(null, url) { value = url?.let { CoverImages.seed(it) } }
    return seed
}

/**
 * A cover (or artist photo) clipped to [shape]: a tonal placeholder with [fallbackIcon] until the image
 * arrives, then the image fades in on the effects spring.
 */
@Composable
fun CoverImage(
    url: String?,
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    requestSize: Dp = 300.dp,
    fallbackIcon: ImageVector = YoinSymbols.MusicNote,
    contentDescription: String? = null,
) {
    val px = with(LocalDensity.current) { requestSize.roundToPx() }.coerceIn(48, 1200)
    var bitmap by remember(url, px) { mutableStateOf(url?.let { CoverImages.cached(it, px) }) }
    LaunchedEffect(url, px) {
        if (url != null && bitmap == null) bitmap = CoverImages.load(url, px)
    }
    val shown by animateFloatAsState(if (bitmap != null) 1f else 0f, YoinMotion.defaultEffectsSpec())
    Box(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        if (bitmap == null || shown < 1f) {
            Icon(
                fallbackIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.align(Alignment.Center).fillMaxWidth(0.36f),
            )
        }
        bitmap?.let {
            Image(
                it,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = shown },
            )
        }
    }
}
