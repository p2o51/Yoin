package com.gpo.yoin.ui.nowplaying

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.playlist.PlaylistPicks
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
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
 * Review renders of the Add to playlist sheet (YOI-49), not a check: skipped unless YOIN_RENDER_OUT names a
 * folder. Phone and tablet (the 560dp column), Saved in still being read and read, light and dark, into
 * `<YOIN_RENDER_OUT>/playlist-picker-<window>-<state>-<theme>-<lang>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*PlaylistPickerRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlaylistPickerRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @Config(qualifiers = "w393dp-h852dp-notnight-xxhdpi")
    @Test fun phoneScanningLightEn() = render("phone", scanning = true, theme = "light", lang = "en")

    @Config(qualifiers = "w393dp-h852dp-night-xxhdpi")
    @Test fun phoneScanningDarkEn() = render("phone", scanning = true, theme = "dark", lang = "en")

    @Config(qualifiers = "w393dp-h852dp-notnight-xxhdpi")
    @Test fun phoneDoneLightEn() = render("phone", scanning = false, theme = "light", lang = "en")

    @Config(qualifiers = "w393dp-h852dp-night-xxhdpi")
    @Test fun phoneDoneDarkEn() = render("phone", scanning = false, theme = "dark", lang = "en")

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight-xxhdpi")
    @Test fun phoneScanningLightZh() = render("phone", scanning = true, theme = "light", lang = "zh")

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night-xxhdpi")
    @Test fun phoneDoneDarkZh() = render("phone", scanning = false, theme = "dark", lang = "zh")

    @Config(qualifiers = "w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletScanningLightEn() = render("tablet", scanning = true, theme = "light", lang = "en", width = 800, height = 1280)

    @Config(qualifiers = "w800dp-h1280dp-night-xhdpi")
    @Test fun tabletDoneDarkEn() = render("tablet", scanning = false, theme = "dark", lang = "en", width = 800, height = 1280)

    private fun render(window: String, scanning: Boolean, theme: String, lang: String, width: Int = 393, height: Int = 852) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    val wide = LocalYoinWindowInfo.current.isWidthAtLeastMedium
                    // The page under the scrim, then the sheet as YoinModalBottomSheet lays it out.
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .background(Color.Black.copy(alpha = 0.32f))
                            .padding(top = 48.dp),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Column(
                            Modifier
                                .widthIn(max = if (wide) 560.dp else 640.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            SaveHandle(onClick = {})
                            PlaylistPickerContent(state = state(scanning), actions = PlaylistPickerActions({}, {}, {}, {}, {}, {}, {}))
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(3_000)
        rule.waitForIdle()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val stateName = if (scanning) "scanning" else "done"
        File(dir, "playlist-picker-$window-$stateName-$theme-$lang.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun state(scanning: Boolean): PlaylistPickerUiState {
        val day = 86_400_000L
        val now = System.currentTimeMillis()
        val rows = listOf(
            row(0, "Blued Grilled girl's", 27, now),
            row(1, "玉山公园", 6, now - day),
            row(2, "Lyra 单曲雷达 · Oklou - blade bird", 30, now - 3 * day),
            row(3, "Lyra Daily Mix 05 · 高亮糖果 K-Pop 与闪耀舞曲", 50, now - 9 * day),
            row(4, "Road Trip", 18, now - 40 * day, collaborative = true),
            row(5, "Yoin(2026)", 12, if (scanning) null else now - 60 * day),
            row(6, "Night Drive", 41, null),
        )
        val keys = rows.map { it.key }
        // Done: the scan found the song in 玉山公园; one add and the new playlist are staged.
        val holding = if (scanning) mapOf(keys[1] to true) else keys.associateWith { it == keys[1] }
        val picks = PlaylistPicks(holding = holding, likedInitial = true)
            .let { if (scanning) it else it.toggle(keys[0]).stageCreate("Late Rain") }
        return PlaylistPickerUiState(
            targets = listOf(MediaId.spotify("t1")),
            likedKind = PickerLikedKind.LikedSongs,
            rows = rows.associateBy { it.key },
            order = keys,
            list = PlaylistPickerUiState.ListState.Ready,
            checking = scanning,
            picks = picks,
            canCreate = true,
        )
    }

    private fun row(i: Int, name: String, songs: Int, at: Long?, collaborative: Boolean = false): PlaylistPickerRow {
        val id = MediaId.spotify("pl$i")
        return PlaylistPickerRow(id.toString(), id, name, songs, null, at, i, collaborative)
    }
}
