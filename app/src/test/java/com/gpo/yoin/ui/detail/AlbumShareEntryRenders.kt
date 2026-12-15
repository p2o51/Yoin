package com.gpo.yoin.ui.detail

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.R
import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.album.AlbumScrapbookNote
import com.gpo.yoin.data.album.AlbumScrapbookPlays
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.albumabout.AlbumAboutContent
import com.gpo.yoin.shared.albumabout.AlbumAiCredits
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.PlayMenuItem
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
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
 * YOI-94 review renders (not a check: skipped unless YOIN_RENDER_OUT names a folder): the album page's
 * scrapbook with each proposed way into sharing the album About and the review as images, in Chinese, on a
 * phone (393dp) and a tablet in portrait (800dp), light and dark —
 *  - A: the share glyph on the About card and the review clipping;
 *  - B: the bar's ▾ menu open with 分享关于 / 分享评论 at its end (drawn in place: a popup is a window of its own);
 *  - C1: the review long-pressed: its sheet with 编辑评论 and 分享图片;
 *  - C2: the About sheet (a tap on the card) with its Share button.
 * Files: `<YOIN_RENDER_OUT>/album-share-entry/<frame>-<size>-<theme>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*AlbumShareEntryRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AlbumShareEntryRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let { File(it, "album-share-entry") }

    private enum class Frame { A, B, C1, C2 }

    private var frame by mutableStateOf(Frame.A)

    /** Where the bar's ▾ starts (B's menu opens from it), measured off the first frame. */
    private var menuAnchor by mutableStateOf<IntOffset?>(null)

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight-xxhdpi")
    @Test fun phoneLight() = render("phone", "light", 393, 852)

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night-xxhdpi")
    @Test fun phoneDark() = render("phone", "dark", 393, 852)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletLight() = render("tablet", "light", 800, 1280)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-night-xhdpi")
    @Test fun tabletDark() = render("tablet", "dark", 800, 1280)

    private fun render(size: String, theme: String, width: Int, height: Int) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
        val covers = File(context.cacheDir, "album-share-covers").apply { mkdirs() }
        val cover = coverFile(covers)
        val content = album(cover)
        val book = buildAlbumScrapbook(content, scrapbookData(), nowMillis = Now)
        ScrapbookFocusRequest.requestAlbum(content.albumId)
        // Native graphics looks up its java.nio classes on first use: make that the test thread, not a loader's.
        Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).run {
            copyPixelsToBuffer(java.nio.ByteBuffer.allocate(64))
            compress(Bitmap.CompressFormat.PNG, 100, java.io.ByteArrayOutputStream())
        }
        rule.setContent {
            YoinTheme {
                // The page's colours come from the cover; seeded here so the render doesn't wait on the read.
                MaterialTheme(colorScheme = ExpressiveColorSchemeFactory.fromSeed(CoverSeed, isDark = theme == "dark")) {
                    ProvidePreviewWindow(widthDp = width, heightDp = height) {
                        key(frame) {
                            Page(frame, content, book, statusBar = if (width >= 600) 24.dp else 32.dp)
                        }
                    }
                }
            }
        }
        settle()
        val more = context.getString(R.string.cmp_play_cd_more)
        val node = rule.onAllNodesWithContentDescription(more).fetchSemanticsNodes().firstOrNull()
        for (shown in Frame.entries) {
            rule.runOnIdle {
                ScrapbookFocusRequest.requestAlbum(content.albumId)
                node?.let { menuAnchor = IntOffset(it.boundsInRoot.left.toInt(), it.boundsInRoot.top.toInt()) }
                frame = shown
            }
            settle()
            val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
            File(dir, "${shown.name}-$size-$theme.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
    @Composable
    private fun Page(shown: Frame, content: AlbumDetailUiState.Content, book: AlbumScrapbook, statusBar: Dp) {
        val entry = when (shown) {
            Frame.A -> AlbumShareEntry.Inline
            Frame.B -> AlbumShareEntry.Menu
            Frame.C1, Frame.C2 -> AlbumShareEntry.Hold
        }
        CompositionLocalProvider(LocalAlbumShareEntry provides entry) {
            Box(Modifier.fillMaxSize()) {
                Box(modifier = Modifier.fillMaxSize().padding(top = statusBar)) {
                    AlbumDetailScreen(
                        uiState = content,
                        onBackClick = {},
                        onSongClick = {},
                        onToggleStar = {},
                        onRetry = {},
                        scrapbook = AlbumScrapbookUiState.Ready(book),
                        menu = DetailMenu(
                            onPlayNext = {},
                            onAddToQueue = {},
                            onAddToPlaylist = {},
                            onAddToInbox = {},
                            albumLink = DetailAlbumLink(linked = false, onLinkTo = {}, onUnlink = {}),
                        ),
                        onOpenArtist = {},
                    )
                }
                when (shown) {
                    Frame.A -> Unit
                    // A phone's bar keeps Shuffle play in the ▾ menu; a wider one has its own button for it.
                    Frame.B -> MenuOverlay(withShuffle = statusBar > 24.dp)
                    Frame.C1 -> SheetOverlay {
                        AlbumShareHoldSheetBody(
                            title = content.albumName,
                            excerpt = content.userReview,
                            rows = listOf(
                                AlbumShareHoldRow(stringResource(R.string.detail_scrap_cd_edit_comment), YoinSymbols.Edit),
                                AlbumShareHoldRow(stringResource(R.string.np_share_sheet_title), YoinSymbols.Share),
                            ),
                        )
                    }
                    Frame.C2 -> SheetOverlay {
                        val about = book.pieces.filterIsInstance<ScrapPiece.AlbumAbout>().first()
                        val opening = book.pieces.filterIsInstance<ScrapPiece.Opening>().first()
                        AlbumAboutSheetBody(
                            albumName = content.albumName,
                            about = about,
                            credits = opening.credits,
                            colors = rememberScrapbookColors(MaterialTheme.colorScheme),
                            gemini = ScrapGemini(),
                            onEdit = {},
                        )
                    }
                }
            }
        }
    }

    /** B: the ▾ menu as YoinDropdownMenu draws it, above the ▾ from its start. */
    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    @Composable
    private fun MenuOverlay(withShuffle: Boolean) {
        val anchor = menuAnchor ?: return
        val gap = with(LocalDensity.current) { 4.dp.roundToPx() }
        Box(
            Modifier.fillMaxSize().layout { measurable, constraints ->
                val menu = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    // As the popup: from the ▾'s start, pulled in when it would run off the end.
                    menu.place(anchor.x.coerceAtMost(constraints.maxWidth - menu.width - gap * 2), anchor.y - menu.height - gap)
                }
            },
        ) {
            DropdownMenuGroup(modifier = Modifier.width(IntrinsicSize.Max), shapes = MenuDefaults.groupShapes(), shadowElevation = 0.dp) {
                if (withShuffle) PlayMenuItem(stringResource(R.string.cmp_play_menu_shuffle), YoinSymbols.Shuffle, {}) {}
                DetailMenuRows(
                    DetailMenu(
                        onPlayNext = {},
                        onAddToQueue = {},
                        onAddToPlaylist = {},
                        onAddToInbox = {},
                        albumLink = DetailAlbumLink(linked = false, onLinkTo = {}, onUnlink = {}),
                    ),
                    dismissMenu = {},
                )
                AlbumShareMenuRows(hasAbout = true, hasReview = true, dismissMenu = {})
            }
        }
    }

    /** A modal sheet as it sits over the page (M3's frame drawn in place: a sheet is a dialog window). */
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun SheetOverlay(body: @Composable () -> Unit) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f)),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .clip(BottomSheetDefaults.ExpandedShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(bottom = 24.dp),
            ) {
                BottomSheetDefaults.DragHandle()
                body()
            }
        }
    }

    private fun settle() {
        repeat(10) {
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
            Thread.sleep(60)
        }
        rule.mainClock.advanceTimeBy(4_000)
        rule.waitForIdle()
    }

    companion object {
        private const val Now = 1_791_000_000_000L

        internal const val AlbumIdBlonde = "subsonic:al-blonde"

        private val titles = listOf(
            "Nikes", "Ivy", "Pink + White", "Be Yourself", "Solo", "Skyline To", "Self Control", "Good Guy",
            "Nights", "Solo (Reprise)", "Pretty Sweet", "Facebook Story", "Close to You", "White Ferrari",
            "Seigfried", "Godspeed", "Futura Free",
        )

        private val rated = setOf(1, 2, 3, 5, 6, 7, 9, 14, 16)

        fun album(cover: String) = AlbumDetailUiState.Content(
            albumId = AlbumIdBlonde,
            albumName = "Blonde",
            artistName = "Frank Ocean",
            artistId = null,
            coverArtId = null,
            coverArtUrl = cover,
            year = 2016,
            songCount = titles.size,
            totalDuration = 3600,
            songs = titles.mapIndexed { i, title -> AlbumSong("subsonic:t${i + 1}", title, "Frank Ocean", i + 1, 180 + i * 7, false) },
            userRating = 9f,
            averageTrackRating = 8.6f,
            ratedTrackCount = rated.size,
            ratedSongIds = rated.mapTo(HashSet()) { "subsonic:t$it" },
            userReview = "前半张像白天，Nights 之后突然天黑了。每年八月都会从头到尾再听一遍。", // i18n-allow: test data
            userReviewAt = Now - 3L * 86_400_000L,
            recordLabels = listOf("Boys Don't Cry"),
        )

        private fun scrapbookData(): AlbumScrapbookData {
            fun id(n: Int) = MediaId(MediaId.PROVIDER_SUBSONIC, "t$n")
            return AlbumScrapbookData(
                ratings = mapOf(1 to 8.4f, 2 to 9.3f, 3 to 9.1f, 5 to 8.8f, 6 to 8.2f, 7 to 9.6f, 9 to 9.4f, 14 to 9.5f, 16 to 9.0f)
                    .mapKeys { id(it.key) },
                notes = mapOf(
                    id(2) to listOf(AlbumScrapbookNote("n1", "前奏那把吉他一进来，就想起高三的夏天", 52_000, 1)), // i18n-allow: test data
                ),
                plays = AlbumScrapbookPlays(count = 64, firstPlayedAt = Now - 205L * 86_400_000L, lastPlayedAt = Now - 2L * 86_400_000L),
                albumAbout = AlbumAboutContent(
                    credits = AlbumAiCredits(producers = listOf("Frank Ocean", "Malay", "Om'Mas Keith"), recordedTime = "2013—2016 年"), // i18n-allow: test data
                    blurb = AboutZhLong,
                    generated = true,
                ),
            )
        }

        // i18n-allow: test data
        internal const val AboutZhLong =
            "《Blonde》是 Frank Ocean 在《channel ORANGE》之后沉寂四年交出的第二张录音室专辑，2016 年 8 月独立发行。" +
                "整张专辑刻意弱化鼓点，大量使用吉他、管风琴和人声处理，把 R&B 推向一种近乎环境音乐的松散质地。" +
                "歌词围绕青春、失去与身份认同，Nights 在全片正中间换了一次编曲，被很多人看作整张唱片的分水岭。" +
                "Beyoncé、André 3000、James Blake 等人都参与其中，但都退到了背景里。" +
                "发行后它进入多家媒体的年度和十年榜单前列，也被认为改变了之后十年 R&B 的听感。"

        /** The cover's main colour: the seed the page's theme takes from it. */
        internal val CoverSeed = android.graphics.Color.HSVToColor(floatArrayOf(16f, 0.72f, 0.93f))

        /** A flat cover with some colour in it (Coil reads it like any file). */
        internal fun coverFile(dir: File, name: String = "blonde-v2"): String {
            val file = File(dir, "$name.png")
            if (!file.exists()) {
                val size = 400
                val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                val b = android.graphics.Color.HSVToColor(floatArrayOf(344f, 0.66f, 0.52f))
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                paint.shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), CoverSeed, b, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
                val c = android.graphics.Color.HSVToColor(floatArrayOf(42f, 0.35f, 1f))
                paint.shader = RadialGradient(size * 0.64f, size * 0.36f, size * 0.28f, c, android.graphics.Color.TRANSPARENT, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            return Uri.fromFile(file).toString()
        }
    }
}
