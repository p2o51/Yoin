package com.gpo.yoin.ui.component

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.golden.GoldenTest
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of the release labels on a cover's band (CoverBandBadges: Library's grid, Home's cards, Jump
 * Back In, search tiles) and at a list row's end (RowEndBadges), over shapes in a spread of cover colours — dark,
 * mid, bright and the no-palette fallback (not a check: skipped unless YOIN_RENDER_OUT names a folder). Files are
 * `<YOIN_RENDER_OUT>/<YOIN_RENDER_TAG>-<theme>-<lang>.png` (tag defaults to "now").
 *
 * `YOIN_RENDER_OUT=/path YOIN_RENDER_TAG=after ./gradlew :app:testDebugUnitTest --tests '*CoverBandLabelRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CoverBandLabelRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("CoverBandLabel")
    private val tag: String = System.getenv("YOIN_RENDER_TAG") ?: "now"

    @Config(qualifiers = "zh-rCN-w520dp-h900dp-notnight-xhdpi")
    @Test fun lightZh() = render("light", "zh")

    @Category(GoldenTest::class)
    @Config(qualifiers = "zh-rCN-w520dp-h900dp-night-xhdpi")
    @Test fun darkZh() = render("dark", "zh")

    @Category(GoldenTest::class)
    @Config(qualifiers = "w520dp-h900dp-notnight-xhdpi")
    @Test fun lightEn() = render("light", "en")

    @Config(qualifiers = "w520dp-h900dp-night-xhdpi")
    @Test fun darkEn() = render("dark", "en")

    private class Tile(
        val key: String,
        val seed: Color?,
        val title: String,
        val artist: String,
        val type: ReleaseType? = null,
        val version: String? = null,
        val explicit: Boolean = false,
    )

    private val tiles = listOf(
        Tile("brown", Color(0xFF8A6A50), "bomb", "ILLIT", ReleaseType.EP),
        Tile("ochre", Color(0xFF9C7433), "Juna", "Clairo", ReleaseType.Single),
        Tile("red", Color(0xFFE0452D), "The Great Impersonator", "Halsey", version = "全景声", explicit = true),
        Tile("blue", Color(0xFF4A6FA5), "MAMIHLAPINATAPAI", "ILLIT", ReleaseType.EP, explicit = true),
        Tile("yellow", Color(0xFFF4D23C), "Sunflower", "Post Malone", ReleaseType.EP, version = "全景声"),
        Tile("grey", Color(0xFFE2E2E2), "White Album", "The Beatles", ReleaseType.Single, version = "Live", explicit = true),
        Tile("navy", Color(0xFF141C33), "Blonde", "Frank Ocean", ReleaseType.EP, explicit = true),
        Tile("none", null, "No palette", "Fallback", ReleaseType.EP, version = "全景声"),
    )

    private fun render(theme: String, lang: String) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set (or not a golden run)", dir != null)
        dir!!.mkdirs()
        tiles.forEach { t ->
            t.seed?.let { ExpressiveBackdropPaletteCache.put("render:${t.key}", backdropColorsFrom(it, emptyList())) }
        }
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                Column(
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(16.dp)
                        .wrapContentHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    tiles.chunked(4).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { t ->
                                AlbumCard(
                                    coverArtUrl = "render:${t.key}",
                                    title = t.title,
                                    subtitle = t.artist,
                                    version = t.version,
                                    explicit = t.explicit,
                                    onClick = {},
                                    extractBackdropColors = false,
                                    fixedWidth = 112.dp,
                                    releaseType = t.type,
                                )
                            }
                        }
                    }
                    tiles.take(5).forEach { t -> ListRow(t) }
                }
            }
        }
        rule.mainClock.advanceTimeBy(2_000L)
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        Goldens.saveRender(bitmap, File(dir, "$tag-$theme-$lang.png"), "CoverBandLabel/$theme-$lang")
    }

    /** Library's 48dp list row (LibraryScreen AlbumListItem): title and artist, the marks at its end. */
    @Composable
    private fun ListRow(t: Tile) {
        Row(modifier = Modifier.width(488.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(
                Modifier
                    .size(48.dp)
                    .background(t.seed ?: MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(8.dp)),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(t.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Text(t.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            RowEndBadges(
                version = t.version,
                explicit = t.explicit,
                kind = coverKindTag(t.type),
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Spacer(Modifier.fillMaxWidth())
    }
}
