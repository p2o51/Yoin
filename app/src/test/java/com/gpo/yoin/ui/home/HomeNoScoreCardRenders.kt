package com.gpo.yoin.ui.home

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.memories.MemoryEntityType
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
 * Review renders of Jump Back In's 1×2s with and without a score (YOI-101): both in the regular weight, the score
 * in the cover's tint and N/A in the secondary text colour, side by side. Not a check: skipped unless
 * YOIN_RENDER_OUT names a folder.
 * Files are `<YOIN_RENDER_OUT>/<YOIN_RENDER_TAG>-no-score-<theme>-<lang>.png` (tag defaults to "now").
 *
 * `YOIN_RENDER_OUT=/path YOIN_RENDER_TAG=after ./gradlew :app:testDebugUnitTest --tests '*HomeNoScoreCardRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeNoScoreCardRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private val tag: String = System.getenv("YOIN_RENDER_TAG") ?: "now"

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight-xhdpi")
    @Test fun lightZh() = render("light", zh = true)

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night-xhdpi")
    @Test fun darkZh() = render("dark", zh = true)

    @Config(qualifiers = "w393dp-h852dp-notnight-xhdpi")
    @Test fun lightEn() = render("light", zh = false)

    @Config(qualifiers = "w393dp-h852dp-night-xhdpi")
    @Test fun darkEn() = render("dark", zh = false)

    private fun render(theme: String, zh: Boolean) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 393, heightDp = 852) {
                    Box(Modifier.background(MaterialTheme.colorScheme.background)) {
                        HomeWidgetGridSection(
                            title = if (zh) "继续听" else "Jump Back In",
                            cards = cards(zh),
                            extractBackdropColors = false,
                            onCardClick = {},
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                        )
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(2_000L)
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val lang = if (zh) "zh" else "en"
        File(dir, "$tag-no-score-$theme-$lang.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    /** A scored memory 1×2, the unscored one from the report (notes, no score), then covers. */
    private fun cards(zh: Boolean): List<HomeWidgetCard> = listOf(
        HomeWidgetCard(
            stableId = "scored",
            entityType = MemoryEntityType.ALBUM,
            title = "Describe",
            subtitle = "Hannah Jadagu",
            coverArtUrl = null,
            ratingText = "8.4",
            ratingBasisDateMillis = Dec2Millis,
            comment = if (zh) "像走回家的那段路" else "A record that sounds like the walk home.",
            commentIsHeadline = true,
            expanded = true,
            target = HomeWidgetTarget.MemoryFocus(sessionId = 1L),
        ),
        HomeWidgetCard(
            stableId = "unscored",
            entityType = MemoryEntityType.ALBUM,
            title = "Aphelion",
            subtitle = "Ichiko Aoba",
            coverArtUrl = null,
            ratingText = "N/A",
            ratingUnavailable = true,
            ratingBasisDateMillis = Dec16Millis,
            comment = if (zh) "从这里开始很适合" else "A good place to start",
            expanded = true,
            target = HomeWidgetTarget.MemoryFocus(sessionId = 2L),
        ),
    ) + (1..4).map { i ->
        HomeWidgetCard(
            stableId = "c$i",
            entityType = listOf(MemoryEntityType.ALBUM, MemoryEntityType.SONG, MemoryEntityType.PLAYLIST)[i % 3],
            title = (if (zh) "专辑 " else "Album ") + i,
            subtitle = if (zh) "艺人 $i" else "Artist $i",
            coverArtUrl = null,
            target = HomeWidgetTarget.AlbumDetail("subsonic:c$i"),
        )
    }

    private companion object {
        // 2026-12-02 and 2026-12-16, 12:00 UTC.
        const val Dec2Millis = 1_796_212_800_000L
        const val Dec16Millis = 1_797_422_400_000L
    }
}
