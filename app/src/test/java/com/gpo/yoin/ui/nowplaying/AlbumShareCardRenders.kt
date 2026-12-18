package com.gpo.yoin.ui.nowplaying

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.R
import com.gpo.yoin.shared.albumabout.AlbumAiCredits
import com.gpo.yoin.ui.component.ScoreEmblemKind
import com.gpo.yoin.ui.detail.AlbumShareEntryRenders
import com.gpo.yoin.ui.detail.albumCreditItems
import com.gpo.yoin.ui.detail.albumCreditRows
import com.gpo.yoin.ui.theme.ExpressiveColorSchemeFactory
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * YOI-94 review renders of the album share images (not a check: skipped unless YOIN_RENDER_OUT names a folder):
 * the album About image and the review image, each in the Card format with a long and a short text, light and
 * dark, in Chinese and English; the Story format for the long Chinese ones; the review with the score alone; and
 * About signed by Apple Music for the service's own notes. Coloured by the cover, as the share sheet is.
 * Files: `<YOIN_RENDER_OUT>/album-share-card/<case>-<lang>-<theme>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*AlbumShareCardRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AlbumShareCardRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let { File(it, "album-share-card") }

    private enum class Case(val zh: Boolean, val en: Boolean) {
        AboutLong(true, true),
        AboutShort(true, true),
        AboutService(false, true),
        AboutStory(true, false),
        ReviewLong(true, true),
        ReviewShort(true, true),
        ReviewScoreOnly(true, false),
        ReviewAverage(true, false),
        ReviewStory(true, false),
    }

    private var case by mutableStateOf(Case.AboutLong)

    @Config(qualifiers = "zh-rCN-w412dp-h900dp-notnight-xxhdpi")
    @Test fun zhLight() = render("zh", "light")

    @Config(qualifiers = "zh-rCN-w412dp-h900dp-night-xxhdpi")
    @Test fun zhDark() = render("zh", "dark")

    @Config(qualifiers = "en-rUS-w412dp-h900dp-notnight-xxhdpi")
    @Test fun enLight() = render("en", "light")

    @Config(qualifiers = "en-rUS-w412dp-h900dp-night-xxhdpi")
    @Test fun enDark() = render("en", "dark")

    private fun render(lang: String, theme: String) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
        val covers = File(context.cacheDir, "album-share-covers").apply { mkdirs() }
        val cover = AlbumShareEntryRenders.coverFile(covers)
        val zh = lang == "zh"
        // Native graphics looks up its java.nio classes on first use: make that the test thread, not a loader's.
        Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).run {
            copyPixelsToBuffer(java.nio.ByteBuffer.allocate(64))
            compress(Bitmap.CompressFormat.PNG, 100, java.io.ByteArrayOutputStream())
        }
        rule.setContent {
            YoinTheme {
                // The share sheet is coloured by the cover (Now Playing's theme is the cover's): so is the album's.
                val scheme = ExpressiveColorSchemeFactory.fromSeed(AlbumShareEntryRenders.CoverSeed, isDark = theme == "dark")
                MaterialTheme(colorScheme = scheme) {
                    key(case) { Image(case, zh, cover) }
                }
            }
        }
        for (shown in Case.entries.filter { if (zh) it.zh else it.en }) {
            rule.runOnIdle { case = shown }
            settle()
            val bitmap = rule.onNodeWithTag(ShareImageTag).captureToImage().asAndroidBitmap()
            File(dir, "${shown.name}-$lang-$theme.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Composable
    private fun Image(shown: Case, zh: Boolean, cover: String) {
        val resources = LocalContext.current.resources
        val album = AlbumShareAlbum(title = "Blonde", artist = "Frank Ocean", year = 2016, coverArtUrl = cover)
        when (shown) {
            Case.AboutLong, Case.AboutShort, Case.AboutService, Case.AboutStory -> {
                val credits = albumCreditRows(
                    albumCreditItems(
                        sourceLabels = listOf("Boys Don't Cry"),
                        releaseDate = null,
                        originalReleaseDate = null,
                        ai = AlbumAiCredits(
                            producers = listOf("Frank Ocean", "Malay", "Om'Mas Keith"),
                            recordedTime = if (zh) "2013—2016 年" else "2013–2016", // i18n-allow: test data
                        ),
                    ),
                    resources,
                ).map { ShareCredit(it.label, it.value) }
                val share = AlbumAboutShare(
                    album = album,
                    credits = if (shown == Case.AboutShort) credits.take(1) else credits,
                    paragraph = when {
                        shown == Case.AboutService -> AboutEnService
                        shown == Case.AboutShort -> if (zh) AboutZhShort else AboutEnShort
                        else -> if (zh) AlbumShareEntryRenders.AboutZhLong else AboutEnLong
                    },
                    serviceName = if (shown == Case.AboutService) resources.getString(R.string.settings_service_name_apple) else null,
                )
                AlbumAboutShareImage(share, if (shown == Case.AboutStory) LyricsShareFormat.Story else LyricsShareFormat.Card)
            }
            else -> {
                val rated = listOf(1, 2, 3, 5, 6, 7, 9, 14, 16)
                val share = AlbumReviewShare(
                    album = album,
                    score = if (shown == Case.ReviewAverage) 8.6 else 9.0,
                    scoreKind = if (shown == Case.ReviewAverage) ScoreEmblemKind.Average else ScoreEmblemKind.Album,
                    trackRated = List(17) { it + 1 in rated },
                    review = when (shown) {
                        Case.ReviewScoreOnly -> null
                        Case.ReviewShort, Case.ReviewAverage -> if (zh) ReviewZhShort else ReviewEnShort
                        else -> if (zh) ReviewZhLong else ReviewEnLong
                    },
                    writtenAt = 1_790_740_800_000L,
                )
                AlbumReviewShareImage(share, if (shown == Case.ReviewStory) LyricsShareFormat.Story else LyricsShareFormat.Card)
            }
        }
    }

    private fun settle() {
        repeat(8) {
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
            Thread.sleep(60)
        }
        rule.mainClock.advanceTimeBy(3_000)
        rule.waitForIdle()
    }

    private companion object {
        const val AboutZhShort = "Frank Ocean 的第二张录音室专辑，2016 年独立发行。鼓点很少，吉他和人声占了大半。" // i18n-allow: test data

        const val AboutEnLong =
            "Blonde is Frank Ocean's second studio album, released independently in August 2016, four years after " +
                "channel ORANGE. It strips R&B down to guitar, organ and treated vocals, with barely any drums, and lets " +
                "songs drift rather than resolve. Nights flips its beat at the album's exact midpoint, a hinge many " +
                "listeners hear as the record's center. Guests including Beyoncé, André 3000 and James Blake are folded " +
                "into the background. The album topped many year-end and decade-end lists and shaped the sound of the " +
                "R&B that followed."

        const val AboutEnShort = "Frank Ocean's second album, released on his own in 2016: few drums, mostly guitar and voice."

        const val AboutEnService =
            "Four years in the making, Frank Ocean's long-awaited follow-up to channel ORANGE is a quietly radical " +
                "record. Built from guitar, organ and his own pitch-shifted voice, it drifts between memory and the " +
                "present.\n\nIt rewards close, late-night listening."

        const val ReviewZhLong =
            "夏天结束前一定会重听的一张。前半张像白天，**Nights 之后突然天黑了**。第一次完整听是在去机场的路上，" + // i18n-allow: test data
                "耳机里只有这一张，落地的时候刚好放到 Godspeed。之后每年八月都会从头到尾再听一遍，像一个只有自己知道的纪念日。" // i18n-allow: test data

        const val ReviewZhShort = "前半张像白天，Nights 之后突然天黑了。" // i18n-allow: test data

        const val ReviewEnLong =
            "The record I put on every August. The first half feels like daylight, then **Nights** flips and it is " +
                "suddenly night. I first heard it start to finish on the way to the airport and landed right as Godspeed began."

        const val ReviewEnShort = "Daylight, then Nights flips it all."
    }
}
