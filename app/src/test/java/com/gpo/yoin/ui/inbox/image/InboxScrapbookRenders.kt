package com.gpo.yoin.ui.inbox.image

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.inbox.InboxFoundUi
import com.gpo.yoin.ui.inbox.InboxImageReading
import com.gpo.yoin.ui.inbox.InboxImageUi
import com.gpo.yoin.ui.inbox.InboxInspection
import com.gpo.yoin.ui.inbox.InboxPane
import com.gpo.yoin.ui.inbox.InboxPrintUi
import com.gpo.yoin.ui.inbox.InboxRenders
import com.gpo.yoin.ui.inbox.InboxRowUi
import com.gpo.yoin.ui.inbox.InboxStickerUi
import com.gpo.yoin.ui.inbox.InboxUiState
import com.gpo.yoin.ui.inbox.inboxSearch
import com.gpo.yoin.ui.library.LibraryContent
import com.gpo.yoin.ui.library.LibraryInboxChip
import com.gpo.yoin.ui.library.LibraryInboxSlot
import com.gpo.yoin.ui.library.LibraryTab
import com.gpo.yoin.ui.library.LibraryUiState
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
 * Review renders of the Inbox as a scrapbook (YOI-97; not a check: skipped unless YOIN_RENDER_OUT names a folder):
 * its wall in Library, and Library's search finding the words in its pictures. The pictures are drawn first and kept as
 * files, as the Inbox keeps them. Phone and tablet, light and dark, in Chinese. An opened picture: [InboxImageRenders].
 * Files: `<YOIN_RENDER_OUT>/inboxb-<screen>-<frame>-<theme>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*InboxScrapbookRenders' -Pyoin.desktop=false`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InboxScrapbookRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    enum class Screen { Scrapbook, Search }

    private sealed interface Phase {
        data object Blank : Phase
        data class Draw(val picture: String) : Phase
        data class Show(val screen: Screen) : Phase
    }

    private var phase by mutableStateOf<Phase>(Phase.Blank)

    private val pictures = HashMap<String, KeptShot>()

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun phoneLight() = render("phone", "light", 412, 915)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun phoneDark() = render("phone", "dark", 412, 915)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletLight() = render("tablet", "light", 800, 1280)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-night-xhdpi")
    @Test fun tabletDark() = render("tablet", "dark", 800, 1280)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-notnight-xhdpi")
    @Test fun tabletLandscapeLight() = render("tablet-land", "light", 1280, 800)

    private fun render(frame: String, theme: String, width: Int, height: Int) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
        InboxInspection.still = true
        val files = File(context.filesDir, "inbox-images").apply { mkdirs() }
        val coverDir = File(context.cacheDir, "inbox-render-covers").apply { mkdirs() }
        val cover: (String, Int) -> String = { name, seed -> InboxRenders.coverFile(coverDir, name, seed) }
        val lines = HashMap<String, Rect>()
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    when (val shown = phase) {
                        is Phase.Draw -> Shot(shown.picture) { name, at -> lines[name] = at }
                        is Phase.Show -> key(shown.screen) { Content(shown.screen, cover) }
                        Phase.Blank -> Unit
                    }
                }
            }
        }
        for (name in listOf("weibo", "xhs", "photo")) {
            lines.clear()
            phase = Phase.Draw(name)
            settle()
            pictures[name] = rule.keepShot(name, files, lines)
        }
        for (screen in Screen.entries) {
            phase = Phase.Show(screen)
            settle()
            capture(dir, "inboxb-${screen.name.lowercase()}-$frame-$theme")
        }
    }

    @Composable
    private fun Content(screen: Screen, cover: (String, Int) -> String) {
        when (screen) {
            Screen.Scrapbook -> Library(InboxUiState(scrapbookRows(cover), loaded = true))
            Screen.Search -> searchFound(cover).let { (state, found) -> Library(state, found) }
        }
    }

    // ---- The scrapbook ----

    private fun imageRow(id: String, picture: String, minutesAgo: Long, image: (KeptShot) -> InboxImageUi, origin: InboxOrigin = InboxOrigin.Shared) =
        pictures.getValue(picture).let { p ->
            InboxRowUi(
                id = id,
                kind = InboxKind.Image,
                title = "",
                artist = "",
                album = null,
                coverUrl = null,
                origin = origin,
                originService = image(p).appName,
                listedAt = InboxRenders.NOW - minutesAgo * InboxRenders.MIN,
                accounts = emptyList(),
                image = image(p),
            )
        }

    private fun sticker(key: String, title: String, artist: String, cover: String, saved: Boolean = false) =
        InboxStickerUi(key, title, artist, cover, saved)

    private fun scrapbookRows(cover: (String, Int) -> String): List<InboxRowUi> {
        val base = InboxRenders.rows(cover)
        fun moved(row: InboxRowUi, minutesAgo: Long) = row.copy(listedAt = InboxRenders.NOW - minutesAgo * InboxRenders.MIN)
        return listOf(
            imageRow("img-weibo", "weibo", 8, { p ->
                InboxImageUi(
                    p.path, p.width, p.height, screenshot = true, appName = "微博", reading = InboxImageReading.Done,
                    stickers = listOf(
                        sticker("a", "また明日の駅で", "水野ハル", cover("al1", 21)),
                        sticker("b", "夜明けの自転車", "ミナトノオト", cover("al2", 5)),
                    ),
                )
            }),
            // Three of one thing, shared together.
            imageRow("img-many", "weibo", 11, { p ->
                InboxImageUi(
                    p.path, p.width, p.height, screenshot = true, appName = "微博", reading = InboxImageReading.Done,
                    stickers = XhsSongs.mapIndexed { i, (artist, song) -> sticker(song, song, artist, cover("y$i", 44 + i * 5)) },
                    count = 3,
                    behind = listOf("xhs", "photo").map { pictures.getValue(it) }.map { InboxPrintUi(it.path, it.width, it.height) },
                )
            }),
            // A photo taken in the Inbox that named one song: kept as the song, the photo small beside it.
            imageRow("img-camera", "photo", 15, { p ->
                InboxImageUi(
                    p.path, p.width, p.height, screenshot = false, appName = null, reading = InboxImageReading.Done,
                    stickers = listOf(sticker("c", "Blue Rev", "Alvvays", cover("al9", 12))),
                )
            }, origin = InboxOrigin.Camera),
            moved(base[0], 25),
            imageRow("img-xhs", "xhs", 40, { p ->
                InboxImageUi(
                    p.path, p.width, p.height, screenshot = true, appName = "小红书", reading = InboxImageReading.Done,
                    stickers = XhsSongs.filter { it.second != "糸車" }.mapIndexed { i, (artist, song) ->
                        sticker(song, song, artist, cover("x$i", 30 + i * 3))
                    },
                    reviewCount = 1,
                )
            }),
            imageRow("img-photo", "photo", 70, { p ->
                InboxImageUi(p.path, p.width, p.height, screenshot = false, appName = null, reading = InboxImageReading.NoText)
            }, origin = InboxOrigin.Picked),
            moved(base[1], 60 * 22),
            imageRow("img-reading", "weibo", 60 * 23, { p ->
                InboxImageUi(p.path, p.width, p.height, screenshot = true, appName = "微博", reading = InboxImageReading.Reading)
            }),
            moved(base[2], 60 * 26),
            moved(base[4], 60 * 24 * 3),
            moved(base[5], 60 * 24 * 3 + 30),
        )
    }

    @Composable
    private fun Library(state: InboxUiState, found: InboxFoundUi? = null) {
        Box(Modifier.fillMaxSize()) {
            LibraryContent(
                uiState = LibraryUiState.Content(
                    selectedTab = LibraryTab.All,
                    artists = emptyList(),
                    albums = listOf(Album(MediaId.spotify("a"), "Blue Rev", "Alvvays", null, null, 14, null, 2022, null)),
                    songs = emptyList(),
                    playlists = emptyList(),
                    favorites = null,
                    searchQuery = found?.query.orEmpty(),
                    searchResults = found?.let { SearchResults() },
                    isSearching = false,
                    searchFocusRequestId = if (found != null) 1L else 0L,
                    searchHideKeyboardRequestId = if (found != null) 1L else 0L,
                    availableTabs = listOf(LibraryTab.Playlists, LibraryTab.Artists, LibraryTab.Albums, LibraryTab.Songs),
                ),
                onTabSelected = {},
                onSearchQueryChanged = {},
                onClearSearch = {},
                onNavigateToSettings = {},
                onArtistClick = {},
                onAlbumClick = {},
                onPlaylistClick = {},
                onSongClick = {},
                onRetry = {},
                coverArtUrlBuilder = null,
                inbox = LibraryInboxSlot(
                    chip = LibraryInboxChip(selected = true, full = state.full, onSelectedChange = {}, onFullClick = {}),
                    found = found,
                ) { modifier ->
                    InboxPane(
                        state = state,
                        onAddToLibrary = { _, _ -> },
                        onResearch = { _, _ -> },
                        onAddClick = {},
                        onCapacityClick = {},
                        modifier = modifier,
                        now = InboxRenders.NOW,
                    )
                },
            )
        }
    }

    // ---- Search by the words in pictures ----

    /**
     * "循环" typed in Library's search: nothing in the collection, but two screenshots in the Inbox hold it in their
     * words — the All page's Inbox section, the line shown on each.
     */
    private fun searchFound(cover: (String, Int) -> String): Pair<InboxUiState, InboxFoundUi?> {
        val rows = scrapbookRows(cover)
        val xhsText = (listOf("冬天循环的 5 首日文歌") + XhsSongs.map { (artist, song) -> "$song $artist" }).joinToString("\n")
        val words = mapOf<String, String?>("img-weibo" to WeiboBody, "img-xhs" to xhsText)
        return InboxUiState(rows, loaded = true) to inboxSearch("循环", rows, emptyList(), words)
    }

    private fun settle() {
        repeat(10) {
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
            Thread.sleep(60)
        }
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
    }

    private fun capture(dir: File, name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
