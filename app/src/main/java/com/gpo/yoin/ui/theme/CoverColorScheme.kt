package com.gpo.yoin.ui.theme

import android.content.Context
import android.util.LruCache
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Size
import coil3.toBitmap
import com.gpo.yoin.data.remote.SubsonicCacheKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val CoverSchemeRequestSize = 128

/**
 * The schemes already read off a cover, least recently used out first: a page about a cover whose colours are known
 * wears them from its first frame, instead of the app theme's for the few frames the read takes (YOI-157).
 */
private val CoverSchemes = LruCache<CoverSchemeKey, ColorScheme>(64)

private data class CoverSchemeKey(val cover: String, val isDark: Boolean)

/** A signed Subsonic cover is the same cover at any size and under any signature. */
private fun coverSchemeKey(model: String, isDark: Boolean): CoverSchemeKey {
    val cover = SubsonicCacheKey.of(model)?.let { key -> SubsonicCacheKey.unsizedCoverKey(key) ?: key }
    return CoverSchemeKey(cover ?: model, isDark)
}

/**
 * Builds a Material [ColorScheme] (MCU `SchemeExpressive`, SPEC_2025) seeded
 * from an arbitrary cover URL — i.e. the album you're VIEWING, not the one
 * playing. This is the Material-dynamic-color path (`primary` / `secondary` /
 * their containers + on-colors), as opposed to the raw two-swatch palette in
 * [com.gpo.yoin.ui.component] which reads "off" when used as theme color.
 *
 * Returns null until the bitmap resolves (or if it yields no usable seed), so
 * callers fall back to the app theme. A cover read before ([loadCoverColorScheme])
 * has its scheme at once. Mirrors the playback-scoped seeding in
 * [YoinTheme] but for a one-off, non-playing cover.
 */
@Composable
fun rememberCoverColorScheme(model: String?): ColorScheme? {
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()
    var scheme by remember(model, isDark) {
        mutableStateOf(model?.takeIf(String::isNotBlank)?.let { CoverSchemes[coverSchemeKey(it, isDark)] })
    }
    LaunchedEffect(model, isDark) {
        if (scheme == null && !model.isNullOrBlank()) scheme = loadCoverColorScheme(context, model, isDark)
    }
    return scheme
}

/** [rememberCoverColorScheme]'s read, kept for the next reader. Null when [model] doesn't load or has no seed. */
suspend fun loadCoverColorScheme(context: Context, model: String, isDark: Boolean): ColorScheme? {
    val key = coverSchemeKey(model, isDark)
    CoverSchemes[key]?.let { return it }
    val seed = withContext(Dispatchers.IO) {
        val request = ImageRequest.Builder(context)
            .data(model)
            .size(Size(CoverSchemeRequestSize, CoverSchemeRequestSize))
            .allowHardware(false)
            .build()
        // App-wide singleton (YoinApplication is the factory) — the seed
        // pixel read stays safe via the per-request allowHardware(false).
        val result = SingletonImageLoader.get(context).execute(request)
        val bitmap = (result as? SuccessResult)?.image?.toBitmap()
        CoverSeedExtractor.extractSeedArgb(bitmap)
    }
    return seed?.let { ExpressiveColorSchemeFactory.fromSeed(it, isDark) }?.also { CoverSchemes.put(key, it) }
}

/** Tests share one process: a cover one of them read must not be known to the next. */
@VisibleForTesting
internal fun clearCoverColorSchemes() = CoverSchemes.evictAll()
