package com.gpo.yoin.ui.component

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.golden.GoldenTest
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.shared.nowplaying.YoinAboutLinks
import com.gpo.yoin.ui.detail.AlbumAboutCard
import com.gpo.yoin.ui.detail.ScrapPiece
import com.gpo.yoin.ui.detail.rememberScrapbookColors
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.nowplaying.AboutFullscreenPane
import com.gpo.yoin.ui.nowplaying.AboutUiState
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
 * Review renders of the AI About's generating → revealed motion (owner 51, 2026-11-28), as frame sequences
 * (not a check: skipped unless YOIN_RENDER_OUT names a folder). Three surfaces, each from the AI starting to
 * write to its text settled: the album scrapbook's About card (with a ticket under it, to show the page
 * moving; also when the AI knew nothing and the card becomes the dashed ✦ circle), Now Playing's About page
 * and the collapsed About. Files are
 * `<YOIN_RENDER_OUT>/<surface>-<theme>-<lang>-<NN>-<moment>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*AboutMotionRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AboutMotionRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("AboutMotion")

    @Category(GoldenTest::class)
    @Config(qualifiers = "zh-rCN-w400dp-h560dp-notnight-xhdpi")
    @Test fun albumLightZh() = album("light")

    @Config(qualifiers = "zh-rCN-w400dp-h560dp-night-xhdpi")
    @Test fun albumDarkZh() = album("dark")

    @Config(qualifiers = "zh-rCN-w400dp-h560dp-notnight-xhdpi")
    @Test fun albumNothingKnownLightZh() = album("light", nothingKnown = true)

    @Config(qualifiers = "zh-rCN-w400dp-h560dp-night-xhdpi")
    @Test fun albumNothingKnownDarkZh() = album("dark", nothingKnown = true)

    @Config(qualifiers = "zh-rCN-w400dp-h720dp-notnight-xhdpi")
    @Test fun nowPlayingLightZh() = nowPlaying("light")

    @Category(GoldenTest::class)
    @Config(qualifiers = "zh-rCN-w400dp-h720dp-night-xhdpi")
    @Test fun nowPlayingDarkZh() = nowPlaying("dark")

    @Config(qualifiers = "zh-rCN-w400dp-h420dp-notnight-xhdpi")
    @Test fun collapsedLightZh() = collapsed("light")

    @Config(qualifiers = "zh-rCN-w400dp-h420dp-night-xhdpi")
    @Test fun collapsedDarkZh() = collapsed("dark")

    /** [nothingKnown]: the AI answered but knew nothing, so the card becomes the dashed ✦ circle. */
    private fun album(theme: String, nothingKnown: Boolean = false) {
        val dir = outDir() ?: return
        var piece by mutableStateOf<ScrapPiece.AlbumAbout?>(null)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 400, heightDp = 560) {
                    val colors = rememberScrapbookColors(MaterialTheme.colorScheme)
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 20.dp, vertical = 24.dp),
                    ) {
                        Text("玻璃果园", style = MaterialTheme.typography.headlineSmall, color = colors.ink)
                        Text(
                            "厂牌 夜航唱片 · 制作 林川 · 录制 2023年秋，镰仓",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.muted,
                            modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
                        )
                        // Folding in as the paper has it (ScrapbookPaper).
                        FoldColumn(items = listOfNotNull(piece), itemKey = { it.key }) { shown, _ ->
                            AlbumAboutCard(
                                piece = shown,
                                albumName = "玻璃果园",
                                colors = colors,
                                onClick = {},
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        // The first ticket under the card: it should glide, never jump.
                        Box(
                            modifier = Modifier
                                .padding(top = 16.dp)
                                .fillMaxWidth()
                                .height(72.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.ticket)
                                .padding(16.dp),
                        ) {
                            Text("01  东京晚安", style = MaterialTheme.typography.titleMedium, color = colors.onTicket)
                        }
                    }
                }
            }
        }
        val shots = Shots(dir, if (nothingKnown) "album-empty-$theme-zh" else "album-$theme-zh")
        shots.at(0, "before")
        piece = ScrapPiece.AlbumAbout(text = null, pending = true, tilt = 0f)
        shots.sequence("arrive", 0, 60, 140, 260, 420)
        shots.sequence("writing", 800, 1200, 1600)
        piece = ScrapPiece.AlbumAbout(text = AlbumBlurb.takeUnless { nothingKnown }, pending = false, tilt = 0f)
        shots.sequence(if (nothingKnown) "empty" else "reveal", 0, 40, 90, 160, 260, 420, 800)
    }

    private fun nowPlaying(theme: String) {
        val dir = outDir() ?: return
        var state by mutableStateOf<AboutUiState>(AboutUiState.Loading)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 400, heightDp = 720) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                    ) {
                        AboutFullscreenPane(
                            aboutUiState = state,
                            onRetryCanonical = {},
                            contentBottomPadding = 24.dp,
                            // The 关于 paragraph ends in the song's links to other sites (YOI-154, YOI-169).
                            links = YoinAboutLinks.forSong("东京晚安", null, "zh"),
                        )
                    }
                }
            }
        }
        val shots = Shots(dir, "nowplaying-$theme-zh")
        shots.sequence("writing", 0, 500, 1000, 1500)
        state = AboutUiState.Ready(songEntries())
        shots.sequence("reveal", 0, 40, 90, 160, 260, 420, 800)
    }

    private fun collapsed(theme: String) {
        val dir = outDir() ?: return
        var state by mutableStateOf<AboutUiState>(AboutUiState.Loading)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 400, heightDp = 420) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 24.dp, vertical = 16.dp),
                    ) {
                        SongInfoDisplay(aboutUiState = state, onRetry = {}, songKey = "1")
                    }
                }
            }
        }
        val shots = Shots(dir, "collapsed-$theme-zh")
        shots.sequence("writing", 0, 500, 1000, 1500)
        state = AboutUiState.Ready(songEntries())
        shots.sequence("reveal", 0, 40, 90, 160, 260, 420, 800)
    }

    private fun outDir(): File? {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set (or not a golden run)", dir != null)
        return dir!!.also { it.mkdirs() }
    }

    /** Numbered frames of one surface; [sequence] advances the clock to each offset (ms from its start). */
    private inner class Shots(private val dir: File, private val prefix: String) {
        private var index = 0

        fun at(advanceMs: Long, moment: String) {
            rule.mainClock.advanceTimeBy(advanceMs)
            val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
            val name = "%s-%02d-%s.png".format(prefix, index++, moment)
            // The golden is the settled reveal (the last frame); the frames on the way are review only.
            val settled = moment == "reveal-800ms" || moment == "empty-800ms"
            Goldens.saveRender(bitmap, File(dir, name), "AboutMotion/${name.removeSuffix(".png")}".takeIf { settled })
        }

        fun sequence(moment: String, vararg offsetsMs: Long) {
            // A frame for the state change to land in composition first.
            rule.mainClock.advanceTimeByFrame()
            var last = 0L
            offsetsMs.forEach { offset ->
                at(offset - last, "$moment-${offset}ms")
                last = offset
            }
        }
    }

    private fun songEntries(): List<SongAboutEntry> {
        fun row(kind: String, key: String, answer: String, title: String? = null) = SongAboutEntry(
            titleKey = "goodnight tokyo",
            artistKey = "the meridians",
            albumKey = "glass orchard",
            titleDisplay = "东京晚安",
            artistDisplay = "子午线",
            albumDisplay = "玻璃果园",
            kind = kind,
            entryKey = key,
            promptText = null,
            titleText = title,
            answerText = answer,
            createdAt = 1_700_000_000L,
            updatedAt = 1_700_000_000L,
        )
        return listOf(
            row(SongAboutEntry.KIND_CANONICAL, SongAboutEntry.CANON_LYRICIST, "林川"),
            row(SongAboutEntry.KIND_CANONICAL, SongAboutEntry.CANON_COMPOSER, "林川、高岛遥"),
            row(SongAboutEntry.KIND_CANONICAL, SongAboutEntry.CANON_PRODUCER, "高岛遥"),
            row(SongAboutEntry.KIND_CANONICAL, SongAboutEntry.CANON_CREATION_TIME, "2023年秋"),
            row(SongAboutEntry.KIND_CANONICAL, SongAboutEntry.CANON_REVIEW, SongReview),
        )
    }

    private companion object {
        const val AlbumBlurb =
            "《玻璃果园》是子午线在离开大厂牌后的第一张专辑，四个人在镰仓一间旧旅馆里住了两个月，把客房改成录音间，" +
                "大部分声音都是在走廊和楼梯间里录下的。专辑把早期的吉他流行收得更安静，加进了大量钢片琴与磁带回声，" +
                "像是在回忆里重新走一遍那些夏天。主唱林川说，这张唱片写的是「留不住的东西」，所以每首歌都停在将要说完的地方。"
        const val SongReview =
            "《东京晚安》是整张专辑里最后写完的一首，林川在录音结束前一夜把它写在旅馆的便笺上。歌曲用一把没调准的钢琴" +
                "和远处电车的环境声开头，副歌只有一句反复的「晚安」，却在第二遍时换成了更低的和声，像是对城市说再见。"
    }
}
