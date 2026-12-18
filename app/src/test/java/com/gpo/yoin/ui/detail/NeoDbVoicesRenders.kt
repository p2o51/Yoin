package com.gpo.yoin.ui.detail

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.gpo.yoin.data.integration.neodb.ElsewhereLinks
import com.gpo.yoin.data.integration.neodb.ElsewhereSite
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
 * above NeoDB's button and the split button for the other sites, the split button's menu open, and NeoDB having
 * nothing, light and dark, into `<YOIN_RENDER_OUT>/neodb-voices-<scene>-<theme>-<lang>.png`.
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

    @Config(qualifiers = "w393dp-h852dp-night")
    @Test fun listDarkEn() = render("list", "dark", "en") { Page(Content) }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight")
    @Test fun menuLightZh() = render("menu", "light", "zh", openMenu = true) { Page(Content) }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night")
    @Test fun menuDarkZh() = render("menu", "dark", "zh", openMenu = true) { Page(Content) }

    @Config(qualifiers = "w393dp-h852dp-notnight")
    @Test fun menuLightEn() = render("menu", "light", "en", openMenu = true) { Page(Content) }

    @Config(qualifiers = "w393dp-h852dp-night")
    @Test fun menuDarkEn() = render("menu", "dark", "en", openMenu = true) { Page(Content) }

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-notnight")
    @Test fun tabletLightZh() = render("tablet", "light", "zh", window = Tablet) { Page(Content) }

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-night")
    @Test fun tabletDarkZh() = render("tablet", "dark", "zh", window = Tablet) { Page(Content) }

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight")
    @Test fun tabletPortraitLightZh() = render("tablet-portrait", "light", "zh", window = TabletPortrait) {
        Page(Content)
    }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight")
    @Test fun ledByDiscogsLightZh() = render("discogs-leads", "light", "zh") {
        Page(Content, lead = ElsewhereSite.Discogs)
    }

    @Composable
    private fun Page(state: NeoDbVoicesUiState, lead: ElsewhereSite = ElsewhereSite.Default) {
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
            leadSite = lead,
        )
    }

    private fun render(
        scene: String,
        theme: String,
        lang: String,
        openMenu: Boolean = false,
        window: Pair<Int, Int> = Phone,
        content: @Composable () -> Unit,
    ) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set (or not a golden run)", dir != null)
        dir!!.mkdirs()
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = window.first, heightDp = window.second) { content() }
            }
        }
        rule.mainClock.advanceTimeBy(3_000)
        rule.waitForIdle()
        if (openMenu) {
            rule.onNode(hasContentDescription("更多网站") or hasContentDescription("More sites"))
                .performClick()
            rule.mainClock.advanceTimeBy(3_000)
            rule.waitForIdle()
        }
        val bitmap = if (openMenu) withMenu() else rule.onRoot().captureToImage().asAndroidBitmap()
        Goldens.saveRender(bitmap, File(dir, "neodb-voices-$scene-$theme-$lang.png"), golden = null)
    }

    /**
     * The page with its open menu drawn over it. A popup is a window of its own, and Robolectric doesn't place it,
     * so it goes where M3's DropdownMenu puts it here: above the ▾ (no room below), its right edge on the ▾'s.
     */
    private fun withMenu(): Bitmap {
        val page = rule.onAllNodes(isRoot())[0]
        val menu = rule.onAllNodes(isRoot())[1]
        val anchor = rule.onNode(hasContentDescription("更多网站") or hasContentDescription("More sites"))
            .fetchSemanticsNode()
            .boundsInRoot
        // captureToImage() reads the page's window for a popup here: the menu's own view is drawn instead.
        val menuView = (menu.fetchSemanticsNode().root as ViewRootForTest).view
        val menuImage = Bitmap.createBitmap(menuView.width, menuView.height, Bitmap.Config.ARGB_8888)
        menuView.draw(Canvas(menuImage))
        val out = page.captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, true)
        Canvas(out).drawBitmap(menuImage, anchor.right - menuImage.width, anchor.top - menuImage.height, null)
        return out
    }

    private companion object {
        val Phone = 393 to 852
        val Tablet = 1280 to 800
        val TabletPortrait = 800 to 1280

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
