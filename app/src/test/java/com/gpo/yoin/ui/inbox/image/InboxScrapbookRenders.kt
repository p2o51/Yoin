package com.gpo.yoin.ui.inbox.image

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.image.NamesBy
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.WordTiles
import com.gpo.yoin.shared.playlist.PlaylistPicks
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.inbox.InboxFoundUi
import com.gpo.yoin.ui.inbox.InboxImageReading
import com.gpo.yoin.ui.inbox.InboxImageUi
import com.gpo.yoin.ui.inbox.InboxInspection
import com.gpo.yoin.ui.inbox.InboxPane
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
import com.gpo.yoin.ui.nowplaying.PlaylistPickerActions
import com.gpo.yoin.ui.nowplaying.PlaylistPickerContent
import com.gpo.yoin.ui.nowplaying.PlaylistPickerRow
import com.gpo.yoin.ui.nowplaying.PlaylistPickerUiState
import com.gpo.yoin.ui.nowplaying.SaveHandle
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
 * Review renders of the Inbox as a scrapbook (YOI-97; not a check: skipped unless YOIN_RENDER_OUT names a folder).
 * The pictures are drawn first (a Weibo post, a Xiaohongshu note, a record photo) and kept as files, as the Inbox
 * keeps them; then the screens: the scrapbook in Library, an opened screenshot with its songs, 选词搜索 with words
 * picked, and a photo with no words handed to Google Lens (and back, its copied words offered). Phone and tablet,
 * light and dark, in Chinese. Files: `<YOIN_RENDER_OUT>/inboxb-<screen>-<frame>-<theme>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*InboxScrapbookRenders' -Pyoin.desktop=false`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InboxScrapbookRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    enum class Screen { Scrapbook, Opened, Words, WordsOpen, FixNone, Downloading, Unreached, Lens, Search, AddAll, Picker }

    private sealed interface Phase {
        data object Blank : Phase
        data class Draw(val picture: String) : Phase
        data class Show(val screen: Screen) : Phase
    }

    private var phase by mutableStateOf<Phase>(Phase.Blank)

    private class Picture(val path: String, val width: Int, val height: Int, val lines: Map<String, Rect>)

    private val pictures = HashMap<String, Picture>()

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
                        is Phase.Draw -> Box(Modifier.width(360.dp).testTag("picture")) {
                            when (shown.picture) {
                                "weibo" -> WeiboShot(onLine = { name, at -> lines[name] = at })
                                "xhs" -> XhsShot(onLine = { name, at -> lines[name] = at })
                                else -> RecordPhoto(seed = 4, modifier = Modifier.size(360.dp, 420.dp))
                            }
                        }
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
            val node = rule.onNodeWithTag("picture")
            val origin = node.fetchSemanticsNode().boundsInRoot
            val bitmap = node.captureToImage().asAndroidBitmap()
            val file = File(files, "$name.png")
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            pictures[name] = Picture(
                path = file.absolutePath,
                width = bitmap.width,
                height = bitmap.height,
                lines = lines.mapValues { (_, r) -> r.translate(-origin.left, -origin.top) },
            )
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
            Screen.Opened -> InboxImageScreen(xhsState(cover), object : InboxImageActions {}, onBack = {}, onLens = {}, onCopy = {})
            Screen.Words -> InboxImageScreen(wordsState(cover, open = false), object : InboxImageActions {}, onBack = {}, onLens = {}, onCopy = {})
            Screen.WordsOpen -> InboxImageScreen(wordsState(cover, open = true), object : InboxImageActions {}, onBack = {}, onLens = {}, onCopy = {})
            // 改 that found nothing: the way on is Library's own search, the words carried there.
            Screen.FixNone -> InboxImageScreen(
                wordsState(cover, open = false).copy(
                    fix = ImageFixUi("sayonara", ImageSearchUi(query = "さよーならまたいつか 米津", searched = true)),
                ),
                object : InboxImageActions {},
                onBack = {},
                onLens = {},
                onCopy = {},
            )
            Screen.Downloading -> InboxImageScreen(downloadingState(), object : InboxImageActions {}, onBack = {}, onLens = {}, onCopy = {})
            Screen.Unreached -> InboxImageScreen(unreachedState(), object : InboxImageActions {}, onBack = {}, onLens = {}, onCopy = {})
            Screen.Lens -> InboxImageScreen(photoState(), object : InboxImageActions {}, onBack = {}, onLens = {}, onCopy = {})
            Screen.Search -> searchFound(cover).let { (state, found) -> Library(state, found) }
            Screen.AddAll -> InboxImageScreen(addAllState(cover), object : InboxImageActions {}, onBack = {}, onLens = {}, onCopy = {})
            Screen.Picker -> Box(Modifier.fillMaxSize()) {
                InboxImageScreen(addAllState(cover), object : InboxImageActions {}, onBack = {}, onLens = {}, onCopy = {})
                AddAllPicker()
            }
        }
    }

    // ---- The scrapbook ----

    private fun imageRow(id: String, picture: String, minutesAgo: Long, image: (Picture) -> InboxImageUi, origin: InboxOrigin = InboxOrigin.Shared) =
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
                        sticker("a", "さよーならまたいつか！", "米津玄師", cover("al1", 21)),
                        sticker("b", "アイドル", "YOASOBI", cover("al2", 5)),
                    ),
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
                    stickers = XhsSongs.filter { it.second != "糸" }.mapIndexed { i, (artist, song) ->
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

    // ---- YOI-97 next: search by the words in pictures, 全部收进歌单 ----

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

    /** The opened screenshot with its four songs found: 全部收进歌单 by 已找到. */
    private fun addAllState(cover: (String, Int) -> String): InboxImageScreenState =
        xhsState(cover).let { s -> s.copy(songs = s.songs.filterNot { it.state == ImageSongState.Review }, highlight = null) }

    /** The add-to-playlist sheet over the picture, for its four songs (adds only, as for an album); one left out. */
    @Composable
    private fun AddAllPicker() {
        val day = 86_400_000L
        val now = InboxRenders.NOW
        val rows = listOf(
            pickerRow(0, "冬夜循环", 23, now - day),
            pickerRow(1, "通勤日语", 41, now - 4 * day),
            pickerRow(2, "Night Drive", 18, now - 20 * day),
            pickerRow(3, "Yoin(2026)", 12, null),
        )
        val keys = rows.map { it.key }
        val state = PlaylistPickerUiState(
            targets = XhsSongs.filter { it.second != "糸" }.mapIndexed { i, _ -> MediaId.spotify("x$i") },
            rows = rows.associateBy { it.key },
            order = keys,
            list = PlaylistPickerUiState.ListState.Ready,
            picks = PlaylistPicks(holding = keys.associateWith { false }).toggle(keys[0]),
            canCreate = true,
            // One of the picture's songs isn't in the account in use: said here, under the title.
            note = InboxImageViewModel.leftOutNote(1),
        )
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)).padding(top = 120.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                SaveHandle(onClick = {})
                PlaylistPickerContent(state = state, actions = PlaylistPickerActions({}, {}, {}, {}, {}, {}, {}))
            }
        }
    }

    private fun pickerRow(i: Int, name: String, songs: Int, at: Long?): PlaylistPickerRow {
        val id = MediaId.spotify("pl$i")
        return PlaylistPickerRow(id.toString(), id, name, songs, null, at, i, false)
    }

    // ---- The opened picture ----

    private fun ocr(picture: Picture, names: List<String>): List<OcrLine> = names.map { name ->
        val r = picture.lines.getValue(name)
        val text = when (name) {
            "card-title" -> "さよーならまたいつか！"
            "card-artist" -> "米津玄師"
            "body" -> WeiboBody
            else -> name
        }
        OcrLine(text, r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt())
    }

    private fun xhsState(cover: (String, Int) -> String): InboxImageScreenState {
        val p = pictures.getValue("xhs")
        val names = listOf("heading") + XhsSongs.flatMap { (artist, song) -> listOf(song, artist) }
        val lines = ocr(p, names)
        val songs = XhsSongs.mapIndexed { i, (artist, song) ->
            val at = listOf(1 + i * 2, 2 + i * 2)
            if (song == "糸") {
                // The same title by someone the picture doesn't name: likely, to be checked.
                ImageSongUi(song, ImageSongState.Review, "$song $artist", song, "菅田将暉", null, cover("x-ito", 41), null, saved = false, fixed = false, lines = at)
            } else {
                ImageSongUi(song, ImageSongState.Found, "$song $artist", song, artist, null, cover("x$i", 30 + i * 3), null, saved = song == "踊り子", fixed = false, lines = at)
            }
        } + ImageSongUi("heading", ImageSongState.NotFound, "冬天循环的 5 首日文歌", "冬天循环的 5 首日文歌", null, null, null, null, false, false, listOf(0))
        return InboxImageScreenState(
            loaded = true,
            filePath = p.path,
            mimeType = "image/png",
            width = p.width,
            height = p.height,
            screenshot = true,
            appName = "小红书",
            reading = InboxImageReading.Done,
            text = lines.joinToString("\n") { it.text },
            lines = lines,
            songs = songs,
            highlight = "満ちてゆく",
            // Names read by the AI service set up in Settings: the page says the text went there.
            namesBy = NamesBy.Cloud,
        )
    }

    /** No AI here: the rules found two songs, and 选词 leads (closed: the pill and Lens; [open]: picking). */
    private fun wordsState(cover: (String, Int) -> String, open: Boolean): InboxImageScreenState {
        val p = pictures.getValue("weibo")
        val lines = ocr(p, listOf("晚风吹过的耳机", "body", "card-title", "card-artist"))
        val text = lines.joinToString("\n") { it.text }
        val tiles = WordTiles.words(text)
        val want = "さよーならまたいつか"
        val from = text.indexOf(want)
        val picked = tiles.filter { it.start >= from && it.end <= from + want.length }.map { it.index }.toSet()
        val query = WordTiles.join(text, tiles, picked)
        return InboxImageScreenState(
            loaded = true,
            filePath = p.path,
            mimeType = "image/png",
            width = p.width,
            height = p.height,
            screenshot = true,
            appName = "微博",
            reading = InboxImageReading.Done,
            text = text,
            lines = lines,
            namesBy = NamesBy.Rules,
            songs = listOf(
                ImageSongUi("sayonara", ImageSongState.Found, "さよーならまたいつか！ 米津玄師", "さよーならまたいつか！", "米津玄師", null, cover("al1", 21), null, saved = false, fixed = false, lines = listOf(1, 2, 3)),
                ImageSongUi("idol", ImageSongState.Found, "アイドル YOASOBI", "アイドル", "YOASOBI", null, cover("al2", 5), null, saved = true, fixed = false, lines = listOf(1)),
            ),
            bigBang = BigBangUi(characters = false, tiles = tiles, picked = picked, query = query).takeIf { open },
        )
    }

    /** A fresh install: the text reader is still downloading, and the page says so instead of failing. */
    private fun downloadingState(): InboxImageScreenState {
        val p = pictures.getValue("weibo")
        return InboxImageScreenState(
            loaded = true,
            filePath = p.path,
            mimeType = "image/png",
            width = p.width,
            height = p.height,
            screenshot = true,
            appName = "微博",
            reading = InboxImageReading.Downloading,
        )
    }

    /** Nano named the two songs, but the account in use needs signing in again: the names, and Reconnect. */
    private fun unreachedState(): InboxImageScreenState {
        val p = pictures.getValue("weibo")
        fun unlooked(title: String, artist: String) =
            ImageSongUi(title, ImageSongState.Unlooked, "$title $artist", title, artist, null, null, null, saved = false, fixed = false, lines = emptyList())
        return InboxImageScreenState(
            loaded = true,
            filePath = p.path,
            mimeType = "image/png",
            width = p.width,
            height = p.height,
            screenshot = true,
            appName = "微博",
            reading = InboxImageReading.Unreached,
            songs = listOf(unlooked("さよーならまたいつか！", "米津玄師"), unlooked("アイドル", "YOASOBI")),
            namesBy = NamesBy.Device,
            lookupTrouble = ImageLookupTrouble.Reconnect,
        )
    }

    private fun photoState(): InboxImageScreenState {
        val p = pictures.getValue("photo")
        return InboxImageScreenState(
            loaded = true,
            filePath = p.path,
            mimeType = "image/png",
            width = p.width,
            height = p.height,
            screenshot = false,
            reading = InboxImageReading.NoText,
            // Back from Google Lens with its answer copied.
            clipboardPrompt = "Bill Evans Waltz for Debby",
        )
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
