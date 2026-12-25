package com.gpo.yoin.ui.component

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Size
import coil3.toBitmap
import com.gpo.yoin.data.remote.SubsonicCacheKey
import com.gpo.yoin.shared.palette.Palette
import com.gpo.yoin.ui.theme.CoverSeedExtractor
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Resolved palettes kept in memory, by cover. An entry is two colours (well under 200 bytes with its
 * key), so the cache holds a big Library's whole shelf: scrolling back over covers already read never
 * reads them again (it was 256, fewer than a large Library grid has covers).
 */
private const val BackdropPaletteCacheSize = 1024

/**
 * Where the palette passes run: at most two at once, on the CPU pool. A Library grid can ask for a
 * screenful of covers the moment a fling settles; unbounded, each one's quantiser took a core from the
 * render thread (the frame drops that kept Library tint-less, 2026-04-19 `e08ac3779`).
 */
internal val BackdropPaletteDispatcher = Dispatchers.Default.limitedParallelism(2)

private class BackdropLeaderCancelledException : Exception()

internal object ExpressiveBackdropPaletteCache {
    private val cache = LruCache<String, ExpressiveBackdropColors>(BackdropPaletteCacheSize)
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<ExpressiveBackdropColors?>>()

    // Colours read in earlier sessions (BackdropPaletteDiskStore); null until the app installs it.
    @Volatile
    private var disk: BackdropPaletteDiskStore? = null

    /** Keeps the colours across launches from now on, and starts reading the earlier ones in. */
    fun installDiskStore(store: BackdropPaletteDiskStore) {
        disk = store
        store.startLoading()
    }

    fun normalize(model: String): String = SubsonicCacheKey.of(model) ?: model

    fun get(model: String): ExpressiveBackdropColors? = getNormalized(normalize(model))

    private fun getNormalized(key: String): ExpressiveBackdropColors? {
        cache.get(key)?.let { return it }
        val (base, accent) = disk?.get(key) ?: return null
        val kept = ExpressiveBackdropColors(Color(base), Color(accent), isResolvedFromPalette = true)
        cache.put(key, kept)
        return kept
    }

    fun put(model: String, colors: ExpressiveBackdropColors) {
        val key = normalize(model)
        cache.put(key, colors)
        persist(key, colors)
    }

    private fun persist(key: String, colors: ExpressiveBackdropColors) {
        if (colors.isResolvedFromPalette) disk?.put(key, colors.baseColor.toArgb(), colors.accentColor.toArgb())
    }

    internal fun clearForTest() {
        cache.evictAll()
        inFlight.clear()
        disk = null
    }

    suspend fun dedupeLoad(
        model: String,
        loader: suspend () -> ExpressiveBackdropColors?,
    ): ExpressiveBackdropColors? {
        val key = normalize(model)
        while (true) {
            getNormalized(key)?.let { return it }
            val mine = CompletableDeferred<ExpressiveBackdropColors?>()
            val existing = inFlight.putIfAbsent(key, mine)
            if (existing != null) {
                return try {
                    existing.await()
                } catch (_: BackdropLeaderCancelledException) {
                    // The leader card scrolled away and cancelled; this caller is still active.
                    continue
                }
            }
            return try {
                val loaded = loader()
                if (loaded != null) {
                    cache.put(key, loaded)
                    persist(key, loaded)
                }
                inFlight.remove(key, mine)
                mine.complete(loaded)
                loaded
            } catch (cancellation: CancellationException) {
                inFlight.remove(key, mine)
                mine.completeExceptionally(BackdropLeaderCancelledException())
                throw cancellation
            } catch (t: Throwable) {
                inFlight.remove(key, mine)
                mine.completeExceptionally(t)
                throw t
            } finally {
                inFlight.remove(key, mine)
            }
        }
    }
}

/**
 * The palette a card already resolved for [model], read synchronously; null
 * when it hasn't (no extraction is started). Home edit strips tint with it.
 */
internal fun cachedBackdropColors(model: String): ExpressiveBackdropColors? = ExpressiveBackdropPaletteCache.get(model)

@Composable
internal fun rememberExpressiveBackdropColors(
    model: String?,
    fallbackBaseColor: Color,
    fallbackAccentColor: Color,
    enabled: Boolean = true,
    holdUntilResolved: Boolean = false,
): ExpressiveBackdropColors {
    val context = LocalContext.current
    return rememberBackdropColorsLoadedBy(
        model = model,
        fallbackBaseColor = fallbackBaseColor,
        fallbackAccentColor = fallbackAccentColor,
        enabled = enabled,
        holdUntilResolved = holdUntilResolved,
        load = { coverModel -> loadBackdropColors(context, coverModel) },
    )
}

/**
 * [rememberExpressiveBackdropColors] with the cover read injected ([load]: the
 * extracted colours, or null when the cover has none to give; it throws when
 * the cover can't be read). Tests drive the deferral with it; the app always
 * reads through [loadBackdropColors].
 *
 * A read that fails is read again on its cover's own retry beat — the same
 * policy [ExpressiveMediaArtwork] retries the cover on ([ArtworkRetryPolicy]:
 * a backoff for transient errors, and the network coming back or the app
 * returning to the foreground for every failure). Before, a failed read was
 * final: the cover healed (QA HOM-7/HOM-8) and its wash kept the theme's
 * colours until a scroll closed and reopened the gate.
 *
 * [enabled] is the caller's performance gate, not a motion setting: Home closes
 * it until its first frames have settled and while the feed scrolls, so no
 * card decodes and quantises its cover during a fling (each read is a 200px
 * Coil decode plus a 16-colour Palette pass). It defers the read, never drops
 * it — it is an effect key, so the gate reopening reads the cover once.
 *
 * [holdUntilResolved]: a new [model] keeps the colours already up until its
 * own read lands, and springs straight to them — for a card whose cover is
 * replaced in place (an Activities artist whose portrait arrives: album →
 * portrait, not album → theme → portrait). Off, a new model starts again from
 * the fallback. Either way a model gone null returns to the fallback.
 */
@Composable
internal fun rememberBackdropColorsLoadedBy(
    model: String?,
    fallbackBaseColor: Color,
    fallbackAccentColor: Color,
    enabled: Boolean,
    holdUntilResolved: Boolean = false,
    load: suspend (model: String) -> ExpressiveBackdropColors?,
): ExpressiveBackdropColors {
    val fallbackColors = remember(fallbackBaseColor, fallbackAccentColor) {
        ExpressiveBackdropColors(
            baseColor = fallbackBaseColor,
            accentColor = fallbackAccentColor,
        )
    }
    // Re-read the palette cache on every composition. `remember(model)` would
    // snapshot at first composition, which is the bug behind the "fast-scroll
    // white flash": once a previously resolved entry is composed while
    // `enabled=false` (scroll gate closed), the old code returns the snapshot
    // cachedColors (null at first frame) instead of the colors that a sibling
    // composition already produced and wrote to the LruCache.
    val cacheHit = model?.let(ExpressiveBackdropPaletteCache::get)
    // Monotonic "last resolved" state keyed on model (on nothing when held:
    // the last model's colours stay until the new one's resolve). Persists
    // across `enabled` flips so already-colored cards keep their colors when
    // scrolling pauses palette extraction.
    var resolvedColors by remember(if (holdUntilResolved) Unit else model) {
        mutableStateOf(cacheHit ?: fallbackColors)
    }
    if (cacheHit != null && resolvedColors !== cacheHit) {
        resolvedColors = cacheHit
    }

    // A colour is not motion (owner, 2026-10-05, as Memories reads its covers):
    // the read runs under adaptive motion pressure / reduced motion too. It used
    // to wait for MotionProfile.Full, so on battery saver, a low-RAM device or
    // while any screen reported frame pressure the cards wore the theme's
    // colours. Only the caller's scroll gate ([enabled]) still defers it; the
    // hand-off below is a colour spring, which reduced motion keeps.
    LaunchedEffect(model, enabled) {
        if (model.isNullOrBlank()) {
            // No cover: a held colour has nothing left to stand for.
            if (holdUntilResolved) resolvedColors = fallbackColors
            return@LaunchedEffect
        }
        if (!enabled) return@LaunchedEffect
        var retry = ArtworkRetryState(requestSignal = ArtworkRetrySignal.generation.value)
        while (true) {
            // Already read (here, or by another card of the same cover while this one waited).
            ExpressiveBackdropPaletteCache.get(model)?.let { cached ->
                resolvedColors = cached
                return@LaunchedEffect
            }
            val colors = try {
                load(model)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                // Not read: the theme's colours meanwhile, and again when the cover is retried.
                resolvedColors = fallbackColors
                retry = awaitArtworkRetry(retry.failed(error), ArtworkRetrySignal.generation)
                continue
            }
            resolvedColors = colors
                ?.also { read -> ExpressiveBackdropPaletteCache.put(model, read) }
                ?: fallbackColors
            return@LaunchedEffect
        }
    }
    // Soften the hand-off when the palette resolves: spring the two
    // colors (effects bucket — the motion law for color/alpha) instead of
    // snapping from fallback → extracted, which is what the user perceives
    // as a "flash" on newly-loaded artwork.
    val animatedBase by animateColorAsState(
        targetValue = resolvedColors.baseColor,
        animationSpec = YoinMotion.defaultEffectsSpec(role = YoinMotionRole.Standard),
        label = "backdropBase",
    )
    val animatedAccent by animateColorAsState(
        targetValue = resolvedColors.accentColor,
        animationSpec = YoinMotion.defaultEffectsSpec(role = YoinMotionRole.Standard),
        label = "backdropAccent",
    )
    return ExpressiveBackdropColors(
        baseColor = animatedBase,
        accentColor = animatedAccent,
        isResolvedFromPalette = resolvedColors.isResolvedFromPalette,
    )
}

/**
 * Decodes [model] the way the playback theme does (the same request size, so
 * the same Coil memory-cache entry and the same pixels) and reads its colours:
 * null when it has none, a [BackdropReadException] when it can't be read.
 */
internal suspend fun loadBackdropColors(
    context: Context,
    model: String,
    extract: (Bitmap) -> ExpressiveBackdropColors? = ::extractBackdropColors,
): ExpressiveBackdropColors? =
    ExpressiveBackdropPaletteCache.dedupeLoad(model) {
        val bitmap = withContext(Dispatchers.IO) {
            val request = ImageRequest.Builder(context)
                .data(model)
                .size(Size(CoverSeedExtractor.BitmapSizePx, CoverSeedExtractor.BitmapSizePx))
                .allowHardware(false)
                .build()
            // App-wide singleton (YoinApplication is the factory) — palette pixel
            // reads stay safe because allowHardware(false) is set per-request.
            when (val result = SingletonImageLoader.get(context).execute(request)) {
                is SuccessResult -> result.image.toBitmap()
                is ErrorResult -> throw BackdropReadException(result.throwable)
            }
        }
        // Never on the main thread, and never more than two at once ([BackdropPaletteDispatcher]).
        withContext(BackdropPaletteDispatcher) { extract(bitmap) }
    }

/** A cover read that failed, Coil's error as its cause — what [ArtworkRetryPolicy] classifies. */
internal class BackdropReadException(cause: Throwable) : Exception(cause)

/** [readBackdropColors] of a decoded cover. */
internal fun extractBackdropColors(bitmap: Bitmap): ExpressiveBackdropColors? =
    readBackdropColors { maximumColorCount, filters -> CoverSeedExtractor.palette(bitmap, maximumColorCount, filters) }
