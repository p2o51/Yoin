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
 * kept in an LRU bounded by pixel memory ([MAX_PIXEL_BYTES]), plus each cover's palette seed (the same Palette pass
 * and swatch order as Android's CoverSeedExtractor). The fetched bytes also go to a disk cache
 * (`~/Library/Caches/Yoin Desktop/covers`, [useDiskCache]) so a large library's grid doesn't fetch every cover again
 * each launch; its files are named by a hash of the URL without Subsonic's auth parameters, and it is trimmed to
 * [MAX_DISK_BYTES], least recently used first.
 */
object CoverImages {
    private val http: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(8))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()
    private val gate = Semaphore(6)

    /** Decoded covers stay under this many bytes of pixels (a 20,000-album grid scrolls through far more). */
    private const val MAX_PIXEL_BYTES = 192L * 1024 * 1024

    /** The disk cache is trimmed to this. */
    private const val MAX_DISK_BYTES = 400L * 1024 * 1024

    private var pixelBytes = 0L
    private val bitmaps = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean {
            // Trimmed by bytes in [remember]; never by count here.
            return false
        }
    }
    private val encoded = object : LinkedHashMap<String, ByteArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?) = size > 120
    }
    private val seeds = HashMap<String, Int?>()

    @Volatile
    private var diskDir: java.nio.file.Path? = null

    /** Keeps fetched covers under [dir] too (the app's cache folder); trims it in the background. */
    fun useDiskCache(dir: java.nio.file.Path) {
        diskDir = dir
        Thread({ runCatching { trimDisk(dir) } }, "cover-cache-trim").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    fun cached(url: String, sizePx: Int): ImageBitmap? = synchronized(bitmaps) { bitmaps[key(url, sizePx)] }

    private fun key(url: String, sizePx: Int) = "$sizePx|$url"

    private fun remember(k: String, bmp: ImageBitmap) = synchronized(bitmaps) {
        bitmaps.put(k, bmp)?.let { pixelBytes -= it.width.toLong() * it.height * 4 }
        pixelBytes += bmp.width.toLong() * bmp.height * 4
        val it = bitmaps.entries.iterator()
        while (pixelBytes > MAX_PIXEL_BYTES && it.hasNext()) {
            val e = it.next()
            if (e.key == k) continue
            pixelBytes -= e.value.width.toLong() * e.value.height * 4
            it.remove()
        }
    }

    /** The cover at [sizePx] (longest edge), or null when it can't be fetched or decoded. */
    suspend fun load(url: String, sizePx: Int): ImageBitmap? {
        cached(url, sizePx)?.let { return it }
        val bytes = bytes(url) ?: return null
        val bmp = withContext(Dispatchers.Default) { decodeScaled(bytes, sizePx) } ?: return null
        remember(key(url, sizePx), bmp)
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
        val disk = diskDir?.resolve(diskName(url))
        if (disk != null) {
            withContext(Dispatchers.IO) {
                runCatching {
                    if (java.nio.file.Files.exists(disk)) {
                        java.nio.file.Files.readAllBytes(disk).takeIf { it.isNotEmpty() }?.also {
                            runCatching { java.nio.file.Files.setLastModifiedTime(disk, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis())) }
                        }
                    } else {
                        null
                    }
                }.getOrNull()
            }?.let { b ->
                synchronized(encoded) { encoded[url] = b }
                return b
            }
        }
        return gate.withPermit {
            withContext(Dispatchers.IO) {
                runCatching {
                    val req = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(20)).GET().build()
                    val res = http.send(req, HttpResponse.BodyHandlers.ofByteArray())
                    res.body().takeIf { res.statusCode() in 200..299 && it.isNotEmpty() }
                }.getOrNull()?.also { b ->
                    if (disk != null) {
                        runCatching {
                            java.nio.file.Files.createDirectories(disk.parent)
                            val tmp = disk.resolveSibling(disk.fileName.toString() + ".tmp")
                            java.nio.file.Files.write(tmp, b)
                            java.nio.file.Files.move(tmp, disk, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                        }
                    }
                }
            }
        }?.also { b -> synchronized(encoded) { encoded[url] = b } }
    }

    /** The disk file's name: SHA-256 of the URL without the auth query parameters (Subsonic `u` `t` `s` `p`, `apiKey`). */
    internal fun diskName(url: String): String {
        val q = url.substringAfter('?', "")
        val kept = q.split('&').filter { it.isNotEmpty() && it.substringBefore('=') !in AUTH_PARAMS }.sorted().joinToString("&")
        val stable = url.substringBefore('?') + "?" + kept
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(stable.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(40)
    }

    private val AUTH_PARAMS = setOf("u", "t", "s", "p", "apiKey", "c", "v", "f")

    private fun trimDisk(dir: java.nio.file.Path) {
        if (!java.nio.file.Files.isDirectory(dir)) return
        val files = java.nio.file.Files.list(dir).use { it.toList() }
            .mapNotNull { f -> runCatching { Triple(f, java.nio.file.Files.size(f), java.nio.file.Files.getLastModifiedTime(f).toMillis()) }.getOrNull() }
            .sortedBy { it.third }
        var total = files.sumOf { it.second }
        for ((f, size, _) in files) {
            if (total <= MAX_DISK_BYTES) break
            if (runCatching { java.nio.file.Files.delete(f) }.isSuccess) total -= size
        }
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
