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
import com.gpo.yoin.shared.library.YoinMonogram
import com.gpo.yoin.shared.palette.Palette
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.CoverSeedColorCount
import com.gpo.yoin.ui.component.ExpressiveBackdropColors
import com.gpo.yoin.ui.component.LetterCoverFace
import com.gpo.yoin.ui.component.coverSeedSwatch
import com.gpo.yoin.ui.component.readBackdropColors
import com.gpo.yoin.ui.component.rememberLetterCoverColors
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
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
 * Cover art for the desktop app: fetched over HTTP, decoded and scaled once per (url, size bucket) with Skia,
 * kept in an LRU bounded by pixel memory ([MAX_PIXEL_BYTES]), plus each cover's palette seed and backdrop colours
 * (:ui:core's rules, as on Android). The fetched bytes also go to a disk cache
 * (`~/Library/Caches/Yoin Desktop/covers`, [useDiskCache]) so a large library's grid doesn't fetch every cover again
 * each launch; its files are named by a hash of the URL without Subsonic's auth parameters, and it is trimmed to
 * [MAX_DISK_BYTES], least recently used first.
 *
 * YOI-61 phase 4:
 * - **Size bucketing** (`128 / 256 / 512 / 1024`) + O(1) cross-bucket fallback ([cachedOrBest]) so opening an album
 *   header from a Home card or Library cell paints the already-decoded cover on frame 0 with zero placeholder flash,
 *   upgrading quietly to a sharper bucket if needed.
 * - **In-flight deduplication** for HTTP/disk bytes, Skia decodes and palette seeds on an independent cache scope so
 *   concurrent readers share one fetch/decode and a scroll cancellation never aborts another reader's work.
 * - **Explicit Skia native disposal** (`.use {}` on `SkImage`, `Surface`, `Paint`, snapshot) to prevent native memory
 *   bloat and GC/finalizer pauses while scrolling large libraries.
 * - **Zero per-hit APFS mtime storms** (each disk file is touched at most once per session, off the read path) and
 *   cached URL→diskName hashing with a thread-local SHA-256 digest.
 */
object CoverImages {
    private val http: HttpClient = HttpClient.newBuilder()
        // Plain HTTP/1.1: no h2c upgrade on every cover request (some servers and proxies answer it badly).
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(8))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()
    private val gate = Semaphore(6)
    private val failuresLogged = java.util.concurrent.atomic.AtomicInteger()

    /** The first few cover fetches that fail, in the log (never the URL: a Subsonic one carries credentials). */
    private fun logFailure(what: String, error: Throwable?) {
        if (failuresLogged.incrementAndGet() <= 5) com.gpo.yoin.desktop.app.CrashLog.warn("covers", "cover fetch failed: $what", error)
    }
    private val cacheScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Decoded covers stay under this many bytes of pixels (a 20,000-album grid scrolls through far more). */
    private const val MAX_PIXEL_BYTES = 192L * 1024 * 1024

    /** The disk cache is trimmed to this. */
    private const val MAX_DISK_BYTES = 400L * 1024 * 1024

    private val sha256 = ThreadLocal.withInitial { MessageDigest.getInstance("SHA-256") }
    private val hexChars = "0123456789abcdef".toCharArray()
    private val diskNameCache = ConcurrentHashMap<String, String>()
    private val touchedDisk = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    private data class CacheKey(val url: String, val bucketPx: Int)

    private var pixelBytes = 0L
    private val bitmaps = object : LinkedHashMap<CacheKey, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, ImageBitmap>?): Boolean = false
    }

    /** Secondary O(1) index by URL so [cachedOrBest] can find any already-decoded bucket without scanning [bitmaps]. */
    private val byUrl = HashMap<String, HashMap<Int, ImageBitmap>>()

    private val encoded = object : LinkedHashMap<String, ByteArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?) = size > 160
    }

    /** What a cover's pixels said: its seed, and the colours of the surface behind it. Both null for a cover without a colour. */
    private class CoverColors(val seed: Int?, val backdrop: ExpressiveBackdropColors?)

    private val seeds = HashMap<String, CoverColors>()

    private val inFlightBytes = HashMap<String, Deferred<ByteArray?>>()
    private val inFlightDecode = HashMap<CacheKey, Deferred<ImageBitmap?>>()
    private val inFlightSeed = HashMap<String, Deferred<CoverColors>>()

    @Volatile
    private var diskDir: java.nio.file.Path? = null

    /** Keeps fetched covers under [dir] too (the app's cache folder); trims it in the background. */
    fun useDiskCache(dir: java.nio.file.Path) {
        diskDir = dir
        Thread({ runCatching { trimDisk(dir) } }, "cover-cache-trim").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    /** Quantizes [sizePx] into one of four crisp decode buckets so nearby UI slots share one decoded bitmap. */
    internal fun bucketPx(sizePx: Int): Int = when {
        sizePx <= 128 -> 128
        sizePx <= 256 -> 256
        sizePx <= 512 -> 512
        else -> 1024
    }

    /** Exact-bucket or larger already-decoded bitmap for [url] at [sizePx] (no upscale needed). */
    fun cached(url: String, sizePx: Int): ImageBitmap? {
        val bucket = bucketPx(sizePx)
        return synchronized(bitmaps) {
            bitmaps[CacheKey(url, bucket)]?.let { return it }
            val buckets = byUrl[url] ?: return null
            // Prefer the smallest cached bucket that is already >= requested bucket (same or sharper quality).
            var bestBucket = Int.MAX_VALUE
            var best: ImageBitmap? = null
            for ((b, bmp) in buckets) {
                if (b >= bucket && b < bestBucket) {
                    bestBucket = b
                    best = bmp
                }
            }
            if (best != null) bitmaps[CacheKey(url, bestBucket)] // refresh LRU recency
            best
        }
    }

    /**
     * Best immediately-available decoded bitmap for [url] at [sizePx]: exact or sharper bucket first ([exact] = true),
     * else the largest smaller bucket already in memory ([exact] = false, paints frame 0 while [load] upgrades).
     */
    internal fun cachedOrBest(url: String, sizePx: Int): Pair<ImageBitmap, Boolean>? {
        val bucket = bucketPx(sizePx)
        return synchronized(bitmaps) {
            bitmaps[CacheKey(url, bucket)]?.let { return it to true }
            val buckets = byUrl[url] ?: return null
            var bestLargerBucket = Int.MAX_VALUE
            var bestLarger: ImageBitmap? = null
            var bestSmallerBucket = -1
            var bestSmaller: ImageBitmap? = null
            for ((b, bmp) in buckets) {
                if (b >= bucket) {
                    if (b < bestLargerBucket) {
                        bestLargerBucket = b
                        bestLarger = bmp
                    }
                } else if (b > bestSmallerBucket) {
                    bestSmallerBucket = b
                    bestSmaller = bmp
                }
            }
            if (bestLarger != null) {
                bitmaps[CacheKey(url, bestLargerBucket)]
                bestLarger to true
            } else if (bestSmaller != null) {
                bitmaps[CacheKey(url, bestSmallerBucket)]
                bestSmaller to false
            } else {
                null
            }
        }
    }

    /** Whether a palette seed for [url] has already been computed (including null for undecodable covers). */
    fun hasSeed(url: String): Boolean = synchronized(seeds) { seeds.containsKey(url) }

    /** The cached palette seed for [url], or null if not yet computed or absent. */
    fun cachedSeed(url: String): Int? = synchronized(seeds) { seeds[url]?.seed }

    /** The backdrop colours already read off [url]'s cover, or null. */
    fun cachedBackdrop(url: String): ExpressiveBackdropColors? = synchronized(seeds) { seeds[url]?.backdrop }

    private fun rememberBitmap(k: CacheKey, bmp: ImageBitmap) = synchronized(bitmaps) {
        bitmaps.put(k, bmp)?.let { pixelBytes -= it.width.toLong() * it.height * 4 }
        byUrl.getOrPut(k.url) { HashMap(2) }[k.bucketPx] = bmp
        pixelBytes += bmp.width.toLong() * bmp.height * 4
        val it = bitmaps.entries.iterator()
        while (pixelBytes > MAX_PIXEL_BYTES && it.hasNext()) {
            val e = it.next()
            if (e.key == k) continue
            pixelBytes -= e.value.width.toLong() * e.value.height * 4
            byUrl[e.key.url]?.let { map ->
                map.remove(e.key.bucketPx)
                if (map.isEmpty()) byUrl.remove(e.key.url)
            }
            it.remove()
        }
    }

    /** The cover at [sizePx] (longest edge), or null when it can't be fetched or decoded. */
    suspend fun load(url: String, sizePx: Int): ImageBitmap? {
        // An Apple Music template that slipped through unfilled ({w}x{h}): filled at the bucket's size (YOI-95).
        if ('{' in url) return load(ArtworkUrls.fill(url, bucketPx(sizePx)), sizePx)
        cached(url, sizePx)?.let { return it }
        val bucket = bucketPx(sizePx)
        val k = CacheKey(url, bucket)
        val deferred = synchronized(inFlightDecode) {
            cached(url, bucket)?.let { return it }
            inFlightDecode[k]?.let { return@synchronized it }
            val d = cacheScope.async(Dispatchers.Default, start = CoroutineStart.LAZY) {
                val bytes = bytes(url) ?: return@async null
                val bmp = decodeScaled(bytes, bucket) ?: return@async null
                rememberBitmap(k, bmp)
                bmp
            }
            inFlightDecode[k] = d
            d.invokeOnCompletion { synchronized(inFlightDecode) { if (inFlightDecode[k] === d) inFlightDecode.remove(k) } }
            d.start()
            d
        }
        return deferred.await()
    }

    /** The cover's colour (vivid, else dominant, else muted swatch), or null. */
    suspend fun seed(url: String): Int? = colors(url).seed

    /** The colours of the surface behind the cover, or null when it has none. */
    suspend fun backdrop(url: String): ExpressiveBackdropColors? = colors(url).backdrop

    private suspend fun colors(url: String): CoverColors {
        synchronized(seeds) { seeds[url]?.let { return it } }
        val deferred = synchronized(inFlightSeed) {
            synchronized(seeds) { seeds[url]?.let { return it } }
            inFlightSeed[url]?.let { return@synchronized it }
            val d = cacheScope.async(Dispatchers.Default, start = CoroutineStart.LAZY) {
                val small = load(url, 128)
                val read = small?.let { bmp ->
                    val px = IntArray(bmp.width * bmp.height)
                    bmp.readPixels(px, 0, 0, bmp.width, bmp.height)
                    CoverColors(
                        seed = coverSeedSwatch(Palette.generate(px, CoverSeedColorCount))?.rgb,
                        backdrop = readBackdropColors { count, filters -> Palette.generate(px, count, filters) },
                    )
                } ?: CoverColors(null, null)
                synchronized(seeds) { seeds[url] = read }
                read
            }
            inFlightSeed[url] = d
            d.invokeOnCompletion { synchronized(inFlightSeed) { if (inFlightSeed[url] === d) inFlightSeed.remove(url) } }
            d.start()
            d
        }
        return deferred.await()
    }

    /**
     * Warms [url] in the background (cover bitmap at [sizePx] and, when [withSeed], its palette seed) so opening a
     * hovered card or advancing to the next queued song paints both cover and tint on frame 0.
     */
    fun prefetch(url: String?, sizePx: Int = 512, withSeed: Boolean = true) {
        if (url.isNullOrBlank()) return
        val needBitmap = cached(url, sizePx) == null
        val needSeed = withSeed && !hasSeed(url)
        if (!needBitmap && !needSeed) return
        cacheScope.launch {
            if (needBitmap) runCatching { load(url, sizePx) }
            if (needSeed) runCatching { seed(url) }
        }
    }

    /** Clears in-memory caches (tests only). */
    internal fun clearMemoryForTests() {
        synchronized(bitmaps) {
            bitmaps.clear()
            byUrl.clear()
            pixelBytes = 0L
        }
        synchronized(encoded) { encoded.clear() }
        synchronized(seeds) { seeds.clear() }
        diskNameCache.clear()
        touchedDisk.clear()
    }

    private suspend fun bytes(url: String): ByteArray? {
        synchronized(encoded) { encoded[url]?.let { return it } }
        val deferred = synchronized(inFlightBytes) {
            synchronized(encoded) { encoded[url]?.let { return it } }
            inFlightBytes[url]?.let { return@synchronized it }
            val d = cacheScope.async(Dispatchers.IO, start = CoroutineStart.LAZY) { fetchBytes(url) }
            inFlightBytes[url] = d
            d.invokeOnCompletion { synchronized(inFlightBytes) { if (inFlightBytes[url] === d) inFlightBytes.remove(url) } }
            d.start()
            d
        }
        return deferred.await()
    }

    private suspend fun fetchBytes(url: String): ByteArray? {
        // A cover kept on this computer (an Inbox audio file's own picture): read as it is, not cached again.
        if (url.startsWith("file:")) {
            return withContext(Dispatchers.IO) {
                runCatching { java.nio.file.Files.readAllBytes(java.nio.file.Path.of(URI(url))) }.getOrNull()?.takeIf { it.isNotEmpty() }
            }?.also { b -> synchronized(encoded) { encoded[url] = b } }
        }
        val name = diskName(url)
        val disk = diskDir?.resolve(name)
        if (disk != null) {
            val fromDisk = runCatching {
                if (java.nio.file.Files.exists(disk)) {
                    java.nio.file.Files.readAllBytes(disk).takeIf { it.isNotEmpty() }
                } else {
                    null
                }
            }.getOrNull()
            if (fromDisk != null) {
                synchronized(encoded) { encoded[url] = fromDisk }
                // Touch mtime at most once per session, off the critical read path, for disk-LRU trimming.
                if (touchedDisk.size < 4096 && touchedDisk.add(name)) {
                    cacheScope.launch {
                        runCatching { java.nio.file.Files.setLastModifiedTime(disk, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis())) }
                    }
                }
                return fromDisk
            }
        }
        return gate.withPermit {
            withContext(Dispatchers.IO) {
                runCatching {
                    val req = HttpRequest.newBuilder(URI(ArtworkUrls.fill(url, 600))).timeout(Duration.ofSeconds(20)).GET().build()
                    // One more try after a refused connection: a busy server's full accept queue refuses at once.
                    val res = try {
                        http.send(req, HttpResponse.BodyHandlers.ofByteArray())
                    } catch (e: java.net.ConnectException) {
                        kotlinx.coroutines.delay(400)
                        http.send(req, HttpResponse.BodyHandlers.ofByteArray())
                    }
                    if (res.statusCode() !in 200..299) logFailure("HTTP ${res.statusCode()}", null)
                    res.body().takeIf { res.statusCode() in 200..299 && it.isNotEmpty() }
                }.onFailure { logFailure(it.javaClass.simpleName, it) }.getOrNull()?.also { b ->
                    synchronized(encoded) { encoded[url] = b }
                    if (disk != null) {
                        cacheScope.launch {
                            runCatching {
                                java.nio.file.Files.createDirectories(disk.parent)
                                val tmp = disk.resolveSibling(disk.fileName.toString() + ".tmp")
                                java.nio.file.Files.write(tmp, b)
                                java.nio.file.Files.move(tmp, disk, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                            }
                        }
                    }
                }
            }
        }
    }

    /** The disk file's name: SHA-256 of the URL without the auth query parameters (Subsonic `u` `t` `s` `p`, `apiKey`). */
    internal fun diskName(url: String): String {
        diskNameCache[url]?.let { return it }
        val q = url.substringAfter('?', "")
        val kept = q.split('&').filter { it.isNotEmpty() && it.substringBefore('=') !in AUTH_PARAMS }.sorted().joinToString("&")
        val stable = url.substringBefore('?') + "?" + kept
        val md = sha256.get()
        md.reset()
        val digest = md.digest(stable.toByteArray(Charsets.UTF_8))
        val out = CharArray(40)
        for (i in 0 until 20) {
            val v = digest[i].toInt() and 0xFF
            out[i * 2] = hexChars[v ushr 4]
            out[i * 2 + 1] = hexChars[v and 0x0F]
        }
        val name = String(out)
        if (diskNameCache.size < 4096) diskNameCache[url] = name
        return name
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
        SkImage.makeFromEncoded(bytes).use { img ->
            val scale = sizePx.toFloat() / maxOf(img.width, img.height)
            if (scale >= 1f) return@runCatching img.toComposeImageBitmap()
            val w = (img.width * scale).toInt().coerceAtLeast(1)
            val h = (img.height * scale).toInt().coerceAtLeast(1)
            Surface.makeRasterN32Premul(w, h).use { surface ->
                Paint().use { paint ->
                    surface.canvas.drawImageRect(
                        img,
                        Rect.makeWH(img.width.toFloat(), img.height.toFloat()),
                        Rect.makeWH(w.toFloat(), h.toFloat()),
                        FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR),
                        paint,
                        true,
                    )
                }
                surface.makeImageSnapshot().use { snap -> snap.toComposeImageBitmap() }
            }
        }
    }.getOrNull()
}

/** A cover's seed colour, synchronous on frame 0 when cached, null until known otherwise. */
@Composable
fun rememberCoverSeed(url: String?): Int? {
    var seed by remember(url) { mutableStateOf(url?.let { CoverImages.cachedSeed(it) }) }
    LaunchedEffect(url) {
        if (url == null) {
            seed = null
        } else if (!CoverImages.hasSeed(url)) {
            seed = CoverImages.seed(url)
        } else {
            seed = CoverImages.cachedSeed(url)
        }
    }
    return seed
}

/**
 * A cover (or artist photo) clipped to [shape]: paints synchronously on frame 0 from any cached bucket (upgrading
 * quietly when a sharper bucket finishes), or shows a tonal placeholder with [fallbackIcon] and fades in on the
 * effects spring for a cold cover. [letterName], a playlist's name: with no artwork, or when it fails to load, its
 * letter cover (LetterCover.kt) stands in for the icon, which is then drawn only for a name with no letter.
 */
@Composable
fun CoverImage(
    rawUrl: String?,
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    requestSize: Dp = 300.dp,
    fallbackIcon: ImageVector = YoinSymbols.MusicNote,
    contentDescription: String? = null,
    letterName: String? = null,
) {
    val px = with(LocalDensity.current) { requestSize.roundToPx() }.coerceIn(48, 1200)
    val bucket = CoverImages.bucketPx(px)
    val url = remember(rawUrl, bucket) { rawUrl?.let { ArtworkUrls.fill(it, bucket) } }
    val initial = remember(url, bucket) { url?.let { CoverImages.cachedOrBest(it, bucket) } }
    var bitmap by remember(url, bucket) { mutableStateOf(initial?.first) }
    val startedWarm = initial != null
    var failed by remember(url, bucket) { mutableStateOf(false) }
    LaunchedEffect(url, bucket) {
        if (url != null && initial?.second != true) {
            val loaded = CoverImages.load(url, bucket)
            if (loaded != null) bitmap = loaded else failed = true
        }
    }
    val shown = if (startedWarm) {
        1f
    } else {
        val animated by animateFloatAsState(if (bitmap != null) 1f else 0f, YoinMotion.defaultEffectsSpec())
        animated
    }
    Box(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        if (letterName != null && bitmap == null && (failed || rawUrl.isNullOrBlank())) {
            val colors = rememberLetterCoverColors(letterName)
            LetterCoverFace(
                letter = remember(letterName) { YoinMonogram.of(letterName) },
                face = colors.face, ink = colors.ink, glyph = fallbackIcon,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (bitmap == null || shown < 1f) {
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
                modifier = if (shown >= 1f) Modifier.fillMaxSize() else Modifier.fillMaxSize().graphicsLayer { alpha = shown },
            )
        }
    }
}
