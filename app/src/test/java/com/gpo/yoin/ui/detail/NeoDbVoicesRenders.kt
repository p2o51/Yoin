package com.gpo.yoin.ui.detail

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.gpo.yoin.data.integration.neodb.ElsewhereLinks
import com.gpo.yoin.data.integration.neodb.NeoDbAlbumVoices
import com.gpo.yoin.data.integration.neodb.NeoDbVoice
import com.gpo.yoin.golden.Goldens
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
 * Review renders of the "别人怎么说" page (not a check: skipped unless YOIN_RENDER_OUT names a folder): the list
 * ending in the 在别处看看 line, and NeoDB having nothing, light and dark, in Chinese, into
 * `<YOIN_RENDER_OUT>/neodb-voices-<scene>-<theme>-<lang>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*NeoDbVoicesRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NeoDbVoicesRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("NeoDbVoices")

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight")
    @Test fun listLightZh() = render("list", "light", "zh") { Page(Content) }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night")
    @Test fun listDarkZh() = render("list", "dark", "zh") { Page(Content) }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight")
    @Test fun notFoundLightZh() = render("not-found", "light", "zh") { Page(NotFound) }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night")
    @Test fun notFoundDarkZh() = render("not-found", "dark", "zh") { Page(NotFound) }

    @Config(qualifiers = "w393dp-h852dp-notnight")
    @Test fun listLightEn() = render("list", "light", "en") { Page(Content) }

    @Composable
    private fun Page(state: NeoDbVoicesUiState) {
        NeoDbVoicesScreen(
            uiState = state,
            albumName = "OK Computer",
            artistName = "Radiohead",
            onBackClick = {},
            onRetry = {},
            onLoadMore = {},
            onOpenUrl = {},
            modifier = Modifier.fillMaxSize(),
            elsewhere = ElsewhereLinks(discogs = "https://www.discogs.com/master/21491"),
        )
    }

    private fun render(scene: String, theme: String, lang: String, content: @Composable () -> Unit) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set (or not a golden run)", dir != null)
        dir!!.mkdirs()
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 393, heightDp = 852) { content() }
            }
        }
        rule.mainClock.advanceTimeBy(3_000)
        rule.waitForIdle()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        Goldens.saveRender(bitmap, File(dir, "neodb-voices-$scene-$theme-$lang.png"), golden = null)
    }

    private companion object {
        val NotFound = NeoDbVoicesUiState.NotFound(searchUrl = "https://neodb.social/search?c=music&q=OK+Computer")

        val Content = NeoDbVoicesUiState.Content(
            album = NeoDbAlbumVoices(
                itemUuid = "main",
                itemUrl = "https://neodb.social/album/main",
                title = "OK Computer",
                rating = 9.1,
                ratingCount = 510,
                distribution = listOf(2, 4, 11, 31, 52),
                doubanUrl = "https://music.douban.com/subject/1/",
                discogsUrl = null,
                musicBrainzUrl = null,
            ),
            voices = listOf(
                voice("1", "二十多年过去了，听起来还是像未来来得太早了一点。", rating = 10),
                voice("2", "Airbag 一响就回到那年夏天", rating = 9),
                voice("3", "Lucky", rating = 8),
            ),
            count = 3,
            references = emptyList(),
            endReached = true,
        )

        fun voice(id: String, text: String, rating: Int) = NeoDbVoice(
            id = id,
            author = "听众 $id",
            handle = "listener$id",
            avatarUrl = null,
            rating = rating,
            text = text,
            reviewTitle = null,
            folded = false,
            foldNote = null,
            url = null,
            createdAtMillis = null,
        )
    }
}
