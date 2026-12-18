package com.gpo.yoin.ui.theme

import android.content.Context
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver

/**
 * Loads the app's typefaces off the main thread at process start (YOI-74). Home's first frames measure
 * text in Google Sans Flex, and the first measure of each cut loaded its file there — the rounded title's
 * is the 4 MB variable font — along with the system CJK fallback each cut carries ([yoinFont]): ~20 ms of
 * the feed's first frame on a release build. Compose keeps loaded typefaces in a process-wide cache, so
 * resolving them here first leaves the UI a cache hit. Best effort: a font still loading when the UI asks
 * is simply loaded again on the main thread, as before.
 */
internal object FontWarmup {
    private val cuts: List<Pair<FontFamily, FontWeight>> = listOf(
        GoogleSansFlex to FontWeight.Normal,
        GoogleSansFlex to FontWeight.Medium,
        GoogleSansFlex to FontWeight.SemiBold,
        GoogleSansFlex to FontWeight.Bold,
        // Home's greeting line, and its title (display optical size).
        GoogleSansFlexRounded to FontWeight.Medium,
        GoogleSansFlexRoundedDisplay to FontWeight.Medium,
        // Display / headline roles (screen titles).
        GoogleSansFlexDisplay to FontWeight.Normal,
    )

    fun start(context: Context) {
        val app = context.applicationContext
        Thread(
            {
                runCatching {
                    val resolver = createFontFamilyResolver(app)
                    cuts.forEach { (family, weight) -> resolver.resolve(family, weight) }
                }
            },
            "yoin-font-warmup",
        ).apply { priority = Thread.NORM_PRIORITY - 1 }.start()
    }
}
