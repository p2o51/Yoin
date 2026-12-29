package com.gpo.yoin.ui.inbox.image

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.image.NamesBy
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.OcrText
import com.gpo.yoin.shared.inbox.image.WordTiles
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.experience.resolveYoinWindowInfo
import com.gpo.yoin.ui.inbox.InboxImageReading
import com.gpo.yoin.ui.inbox.InboxInspection
import com.gpo.yoin.ui.inbox.InboxRenders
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
 * Review renders of an opened Inbox picture (not a check: skipped unless YOIN_RENDER_OUT names a folder), one for each
 * state of its page. Phone, tablet (both ways), a phone on its side and a half-folded screen; in Chinese.
 * Files: `<YOIN_RENDER_OUT>/picture-<frame>-<theme>-<screen>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*InboxImageRenders' -Pyoin.desktop=false`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InboxImageRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    enum class Screen {
        Found, Playing, Menu, Big, Swap, Words, Playlists, Listed,
        PullKeep, PullSwap, Unsure, Many, ManyBig,
        NoSong, Picked, NoWords,
        Reading, Downloading, NoAccount, Reconnect, Offline, Cleared, Gone,
    }

    private sealed interface Phase {
        data object Blank : Phase
        data class Draw(val picture: String) : Phase
        data class Show(val screen: Screen) : Phase
    }

    private var phase by mutableStateOf<Phase>(Phase.Blank)

    private val pictures = HashMap<String, KeptShot>()

    private lateinit var cover: (String, Int) -> String

    /** What the frames beside the phone's are looked at for. */
    private val few = listOf(Screen.Found, Screen.Playing, Screen.Swap, Screen.Playlists, Screen.Unsure, Screen.Many, Screen.NoSong, Screen.Picked, Screen.Offline)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun phoneLight() = render("phone", "light", 412, 915, Screen.entries)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun phoneDark() = render("phone", "dark", 412, 915, Screen.entries)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletLight() = render("tablet", "light", 800, 1280, few + Screen.ManyBig)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-notnight-xhdpi")
    @Test fun tabletLandscapeLight() = render("tablet-land", "light", 1280, 800, few + Screen.Menu)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-night-xhdpi")
    @Test fun tabletLandscapeDark() = render("tablet-land", "dark", 1280, 800, few)

    @Config(qualifiers = "zh-rCN-w915dp-h412dp-notnight-xxhdpi")
    @Test fun phoneOnItsSide() = render("phone-land", "light", 915, 412, few)

    @Config(qualifiers = "zh-rCN-w674dp-h841dp-notnight-xxhdpi")
    @Test fun halfFolded() = render("fold", "light", 674, 841, few, hinge = 420f)

    private fun render(frame: String, theme: String, width: Int, height: Int, screens: List<Screen>, hinge: Float? = null) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
        InboxInspection.still = true
        val files = File(context.filesDir, "inbox-images").apply { mkdirs() }
        val coverDir = File(context.cacheDir, "inbox-render-covers").apply { mkdirs() }
        cover = { name, seed -> InboxRenders.coverFile(coverDir, name, seed) }
        val lines = LinkedHashMap<String, Rect>()
        rule.setContent {
            YoinTheme {
                Window(width, height, hinge) {
                    when (val shown = phase) {
                        is Phase.Draw -> key(shown.picture) { Shot(shown.picture) { name, at -> lines[name] = at } }
                        is Phase.Show -> key(shown.screen) {
                            InboxImageScreen(state(shown.screen), object : InboxImageActions {}, onBack = {}, onLens = {}, onCopy = {})
                        }
                        Phase.Blank -> Unit
                    }
                }
            }
        }
        for (name in listOf("weibo", "xhs", "many", "photo")) {
            lines.clear()
            phase = Phase.Draw(name)
            settle()
            pictures[name] = rule.keepShot(name, files, lines)
        }
        for (screen in screens) {
            phase = Phase.Show(screen)
            settle()
            when (screen) {
                Screen.Menu -> rule.onNodeWithContentDescription(context.getString(R.string.inbox_image_more)).performClick()
                Screen.Big, Screen.ManyBig ->
                    rule.onRoot().performTouchInput { click(Offset(this.width * .5f, this.height * .12f)) }
                // Held where it would be let go.
                Screen.PullKeep, Screen.PullSwap -> rule.onNodeWithText("アイドル").performTouchInput {
                    val far = 150.dp.toPx() * if (screen == Screen.PullKeep) -1 else 1
                    down(center)
                    repeat(10) { moveBy(Offset(far / 10, 0f)) }
                }
                else -> Unit
            }
            settle()
            val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
            if (screen == Screen.PullKeep || screen == Screen.PullSwap) rule.onNodeWithText("アイドル").performTouchInput { cancel() }
            File(dir, "picture-$frame-$theme-${screen.name.lowercase()}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Composable
    private fun Window(width: Int, height: Int, hinge: Float?, content: @Composable () -> Unit) {
        if (hinge == null) return ProvidePreviewWindow(widthDp = width, heightDp = height, content = content)
        val at = with(LocalDensity.current) { hinge.dp.toPx() }
        val info = resolveYoinWindowInfo(width.dp, height.dp, isTabletop = true, hingeBounds = Rect(0f, at, width * 10f, at))
        CompositionLocalProvider(LocalYoinWindowInfo provides info, content = content)
    }

    // ---- What each shows ----

    private fun state(screen: Screen): InboxImageScreenState = when (screen) {
        Screen.Found, Screen.PullKeep, Screen.PullSwap -> post()
        Screen.Playing -> post().copy(nowKey = "idol", playing = true)
        Screen.Menu -> post().copy(namesBy = NamesBy.Cloud)
        Screen.Big -> post()
        Screen.Swap -> post().let { s ->
            s.copy(words = picking(s, "アイドル", target = "idol").copy(hits = listOf(hit("アイドル (Live)", "YOASOBI", 6), hit("Idol", "MAMAMOO", 14), hit("アイドルになりたい", "Buono!", 25))))
        }
        Screen.Words -> post().let { s -> s.copy(words = picking(s, null)) }
        Screen.Playlists -> post().copy(playlists = lists())
        Screen.Listed -> post().copy(playlists = lists(on = 1), listed = true)
        Screen.Unsure -> note()
        Screen.Many, Screen.ManyBig -> many()
        Screen.NoSong -> post().copy(songs = emptyList())
        Screen.Picked -> post().copy(songs = emptyList()).let { s ->
            s.copy(words = picking(s, "アイドル").copy(hits = listOf(hit("アイドル", "YOASOBI", 5), hit("Idol", "MAMAMOO", 14), hit("アイドルになりたい", "Buono!", 25))))
        }
        Screen.NoWords -> shown("photo", emptyList()).copy(reading = InboxImageReading.NoText, screenshot = false, appName = null)
        Screen.Reading -> shown("weibo", emptyList()).copy(reading = InboxImageReading.Reading)
        Screen.Downloading -> shown("weibo", emptyList()).copy(reading = InboxImageReading.Downloading)
        Screen.NoAccount -> unasked(ImageLookupTrouble.NoAccount)
        Screen.Reconnect -> unasked(ImageLookupTrouble.Reconnect)
        Screen.Offline -> unasked(ImageLookupTrouble.Unreachable)
        Screen.Cleared -> shown("weibo", emptyList()).copy(reading = InboxImageReading.NotRead)
        Screen.Gone -> InboxImageScreenState(loaded = true, gone = true)
    }

    private fun hit(title: String, artist: String, seed: Int) = ImageHitUi(title, title, artist, cover("hit$seed", seed), null)

    private fun shown(picture: String, songs: List<ImageSongUi>): InboxImageScreenState {
        val p = pictures.getValue(picture)
        val lines = p.lines.map { (name, r) -> OcrLine(words(name), r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt()) }
        return InboxImageScreenState(
            loaded = true,
            filePath = p.path,
            mimeType = "image/png",
            width = p.width,
            height = p.height,
            screenshot = true,
            appName = "微博",
            reading = InboxImageReading.Done,
            text = OcrText(lines).text,
            lines = lines,
            songs = songs,
            namesBy = NamesBy.Device,
        )
    }

    /** What a fixture's line reads. */
    private fun words(name: String) = when {
        name.startsWith(BodyLine) -> name.removePrefix(BodyLine)
        name == "card-title" -> "さよーならまたいつか！"
        name == "card-artist" -> "米津玄師"
        name == "heading" -> "冬天循环的 5 首日文歌"
        else -> name.substringAfter('/')
    }

    private fun lineOf(picture: String, words: String) = pictures.getValue(picture).lines.keys.indexOfFirst { words(it).contains(words) }

    private fun song(
        key: String,
        title: String,
        artist: String,
        seed: Int,
        lines: List<Int>,
        state: ImageSongState = ImageSongState.Found,
        saved: Boolean = false,
        found: Pair<String, String> = title to artist,
    ) = ImageSongUi(key, state, title, artist, found.first, found.second, cover("song$seed", seed), null, saved, lines)

    private fun post() = shown(
        "weibo",
        listOf(
            song("sayonara", "さよーならまたいつか！", "米津玄師", 21, listOf(lineOf("weibo", "card").coerceAtLeast(0), lineOf("weibo", "さよーならまたいつか！"))),
            song("idol", "アイドル", "YOASOBI", 5, listOf(lineOf("weibo", "アイドル"))),
        ),
    )

    private fun note() = shown(
        "xhs",
        XhsSongs.mapIndexed { i, (artist, title) ->
            val at = listOf(1 + i * 2, 2 + i * 2)
            when (title) {
                "糸" -> song(title, title, artist, 41, at, ImageSongState.Review, found = "糸" to "菅田将暉")
                "カタオモイ" -> ImageSongUi(title, ImageSongState.NotFound, title, artist, title, artist, null, null, false, at)
                else -> song(title, title, artist, 30 + i * 3, at, saved = title == "踊り子")
            }
        },
    ).copy(appName = "小红书")

    private fun many() = shown("many", ManySongs.mapIndexed { i, (artist, title) -> song(title, title, artist, 30 + i * 3, listOf(i * 2, i * 2 + 1)) })

    private fun unasked(trouble: ImageLookupTrouble) = post().let { s ->
        s.copy(
            reading = InboxImageReading.Unreached,
            songs = s.songs.map { it.copy(state = ImageSongState.Unlooked, coverUrl = null) },
            lookupTrouble = trouble,
        )
    }

    private fun picking(s: InboxImageScreenState, words: String?, target: String? = null): ImageWordsUi {
        val text = s.text.orEmpty()
        val tiles = WordTiles.words(text)
        val from = words?.let(text::indexOf) ?: -1
        val picked = if (from < 0) emptySet() else tiles.filter { it.start >= from && it.end <= from + words!!.length }.map { it.index }.toSet()
        return ImageWordsUi(target = target, given = target != null, tiles = tiles, picked = picked, query = WordTiles.join(text, tiles, picked))
    }

    private fun lists(on: Int = -1) = ImageListsUi(
        loading = false,
        lists = listOf("冬夜循环", "通勤日语", "Night Drive", "Yoin(2026)", "雨天", "跑步").mapIndexed { i, name -> ImageListUi("pl$i", name, cover("list$i", 60 + i * 7).takeIf { i != 3 }, on = i == on) },
        note = InboxImageViewModel.leftOutNote(1),
    )

    private fun settle() {
        repeat(8) {
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
            Thread.sleep(50)
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
    }
}
