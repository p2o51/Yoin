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
import com.gpo.yoin.data.inbox.image.ImageMatch
import com.gpo.yoin.data.inbox.image.ImagePlace
import com.gpo.yoin.data.inbox.image.ImageSong
import com.gpo.yoin.data.inbox.image.NamesBy
import com.gpo.yoin.data.inbox.image.oneRowEach
import com.gpo.yoin.data.inbox.image.withAnswer
import com.gpo.yoin.shared.inbox.image.AiSongName
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.OcrText
import com.gpo.yoin.shared.inbox.image.RuleSongExtractor
import com.gpo.yoin.shared.inbox.image.SongCandidate
import com.gpo.yoin.shared.inbox.image.SongNamePrompt
import com.gpo.yoin.shared.inbox.image.WordTiles
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.experience.resolveYoinWindowInfo
import com.gpo.yoin.ui.inbox.InboxAccountFace
import com.gpo.yoin.ui.inbox.InboxImageReading
import com.gpo.yoin.ui.inbox.InboxInspection
import com.gpo.yoin.ui.inbox.InboxPlaylistAccountTab
import com.gpo.yoin.ui.inbox.InboxRenders
import com.gpo.yoin.ui.inbox.InboxTextListActions
import com.gpo.yoin.ui.inbox.InboxTextListContent
import com.gpo.yoin.ui.inbox.InboxTextListDraft
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.data.inbox.image.CopiedText
import com.gpo.yoin.shared.openin.YoinCopiedTextReader
import com.gpo.yoin.shared.openin.YoinTextSongRule
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.YoinSnackbarHost
import com.gpo.yoin.ui.component.showYoinSnackbar
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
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
        Found, Playing, Waiting, Menu, Sources, Big,
        Words, WordsNone, WordsMenu, Drop, Dropped, Zoomed,
        Fix, FixMissing, PullKeep, PullSwap,
        Unsure, Other, Many, ManyBig, Broken, Chart, Playlists, Listed,
        NoSong, NoWords, Typing,
        Three, ThreeSwipe, ThreeWords, ThreeDrop, ThreeCount, ThreeDone, WordsLong, WordsLongEnd, WordsWide, WordsMixed,
        Reading, Downloading, NoAccount, Reconnect, Offline, Cleared, Gone,
        Twenty, TwentyFall, TwentyLooking, Album, Mixed, NoSongIn, Split, SplitOpen, Paste,
    }

    private sealed interface Phase {
        data object Blank : Phase
        data class Draw(val picture: String) : Phase
        data class Show(val screen: Screen) : Phase
    }

    private var phase by mutableStateOf<Phase>(Phase.Blank)

    private val pictures = HashMap<String, KeptShot>()

    private lateinit var cover: (String, Int) -> String

    /** What a screen turned into while it is looked at, in place of its [state]. */
    private var turned by mutableStateOf<InboxImageScreenState?>(null)

    /** What the frames beside the phone's are looked at for. */
    private val few = listOf(Screen.Found, Screen.Playing, Screen.Words, Screen.Drop, Screen.Fix, Screen.Playlists, Screen.Unsure, Screen.Many, Screen.NoSong, Screen.Sources, Screen.Menu, Screen.Offline)

    /** Several pictures in one, and the room a picture has while words are picked (YOI-226). */
    private val several = Screen.entries.filter { it in Screen.Three..Screen.WordsMixed }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun severalPhone() = render("many-phone", "light", 412, 915, several)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun severalPhoneDark() = render("many-phone", "dark", 412, 915, several)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun severalTablet() = render("many-tablet", "light", 800, 1280, several)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-notnight-xhdpi")
    @Test fun severalTabletLandscape() = render("many-tablet-land", "light", 1280, 800, several)

    @Config(qualifiers = "zh-rCN-w915dp-h412dp-notnight-xxhdpi")
    @Test fun severalPhoneOnItsSide() = render("many-phone-land", "light", 915, 412, several)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi", fontScale = 2f)
    @Test fun severalPhoneLargeType() = render("many-phone-200", "light", 412, 915, several)

    @Config(qualifiers = "zh-rCN-w674dp-h841dp-notnight-xxhdpi")
    @Test fun severalHalfFolded() = render("many-fold", "light", 674, 841, several, hinge = 420f)

    /** What came back from Google Lens (YOI-226): a text's songs, links beside them, and the text to be split again. */
    private val copied = Screen.entries.filter { it >= Screen.Twenty }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun copiedPhone() = render("copied-phone", "light", 412, 915, copied)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun copiedPhoneDark() = render("copied-phone", "dark", 412, 915, copied)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun copiedTablet() = render("copied-tablet", "light", 800, 1280, copied)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-night-xhdpi")
    @Test fun copiedTabletDark() = render("copied-tablet", "dark", 800, 1280, copied)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-notnight-xhdpi")
    @Test fun copiedTabletLandscape() = render("copied-tablet-land", "light", 1280, 800, copied)

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xxhdpi", fontScale = 1.5f)
    @Test fun copiedPhoneEnglishLarge() = render("copied-phone-150-en", "light", 412, 915, copied)

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xxhdpi", fontScale = 2f)
    @Test fun copiedPhoneEnglishLargest() = render("copied-phone-200-en", "light", 412, 915, copied)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi", fontScale = 2f)
    @Test fun copiedPhoneLargest() = render("copied-phone-200", "light", 412, 915, copied)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun phoneLight() = render("phone", "light", 412, 915, Screen.entries - several.toSet() - copied.toSet())

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun phoneDark() = render("phone", "dark", 412, 915, Screen.entries - several.toSet() - copied.toSet())

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletLight() = render("tablet", "light", 800, 1280, few + Screen.ManyBig)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-notnight-xhdpi")
    @Test fun tabletLandscapeLight() = render("tablet-land", "light", 1280, 800, few)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-night-xhdpi")
    @Test fun tabletLandscapeDark() = render("tablet-land", "dark", 1280, 800, few)

    @Config(qualifiers = "zh-rCN-w915dp-h412dp-notnight-xxhdpi")
    @Test fun phoneOnItsSide() = render("phone-land", "light", 915, 412, few)

    /** The largest type there is, on a phone: rows and prints grow, the keys under the picture stack. */
    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi", fontScale = 2f)
    @Test fun phoneLargeType() = render("phone-200", "light", 412, 915, few + Screen.NoWords)

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xxhdpi", fontScale = 1.5f)
    @Test fun phoneEnglishLarge() = render("phone-150-en", "light", 412, 915, few)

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
                            InboxImageScreen(turned ?: state(shown.screen), object : InboxImageActions {}, onBack = {}, onLens = {}, does = ImageMenuDoes({}, {}, {}, {}))
                            Over(shown.screen)
                        }
                        Phase.Blank -> Unit
                    }
                }
            }
        }
        for (name in listOf("weibo", "xhs", "many", "photo", "broken", "chart", "wide")) {
            lines.clear()
            phase = Phase.Draw(name)
            settle()
            pictures[name] = rule.keepShot(name, files, lines)
        }
        pictures["long"] = stacked("long", files, listOf("weibo", "many", "chart").map(pictures::getValue))
        for (screen in screens) {
            turned = null
            phase = Phase.Show(screen)
            settle()
            var moving = false
            when (screen) {
                Screen.Menu, Screen.WordsMenu -> rule.onNodeWithContentDescription(context.getString(R.string.inbox_image_more)).performClick()
                Screen.Sources -> rule.onNodeWithContentDescription(context.getString(R.string.inbox_image_source)).performClick()
                Screen.Big, Screen.ManyBig -> rule.onRoot().performTouchInput { click(Offset(this.width * (if (width > height) .3f else .85f), this.height * (if (width > height) .4f else .2f))) }
                Screen.Zoomed -> rule.onRoot().performTouchInput {
                    val at = Offset(this.width * .5f, this.height * .25f)
                    down(0, at - Offset(60f, 0f))
                    down(1, at + Offset(60f, 0f))
                    repeat(10) { i ->
                        updatePointerTo(0, at - Offset(60f + i * 12f, 0f))
                        updatePointerTo(1, at + Offset(60f + i * 12f, 0f))
                        move()
                    }
                    up(0)
                    up(1)
                }
                // Let go of and caught on its way down.
                Screen.Drop -> {
                    rule.mainClock.autoAdvance = false
                    rule.runOnUiThread { turned = dropped() }
                    repeat(DropFrames) {
                        rule.mainClock.advanceTimeByFrame()
                        rule.waitForIdle()
                    }
                    moving = true
                }
                Screen.TwentyFall -> {
                    rule.mainClock.autoAdvance = false
                    rule.runOnUiThread { turned = twenty(looking = 20).let { s -> s.copy(dropped = ImageBeat(s.songs.first().key, 1, "", s.songs.map { it.key })) } }
                    repeat(DropFrames + 4) {
                        rule.mainClock.advanceTimeByFrame()
                        rule.waitForIdle()
                    }
                    moving = true
                }
                Screen.ThreeDrop -> {
                    rule.mainClock.autoAdvance = false
                    rule.runOnUiThread { turned = counted(3) }
                    repeat(DropFrames) {
                        rule.mainClock.advanceTimeByFrame()
                        rule.waitForIdle()
                    }
                    moving = true
                }
                Screen.ThreeDone -> rule.runOnUiThread { turned = counted(3).copy(words = null) }
                Screen.ThreeSwipe -> rule.onRoot().performTouchInput {
                    down(Offset(this.width * (if (width > height) .4f else .7f), this.height * .3f))
                    repeat(10) { moveBy(Offset(-this.width * .032f, 0f)) }
                }
                Screen.WordsLongEnd -> rule.onRoot().performTouchInput {
                    repeat(3) {
                        down(Offset(this.width * (if (width >= 840 && height >= 600) .25f else .5f), this.height * .6f))
                        repeat(10) { moveBy(Offset(0f, -this.height * .05f)) }
                        repeat(10) { move(delayMillis = 40) }
                        up()
                    }
                }
                // Held where it would be let go.
                Screen.PullKeep, Screen.PullSwap -> rule.onNodeWithText(Idol).performTouchInput {
                    val far = 150.dp.toPx() * if (screen == Screen.PullKeep) -1 else 1
                    down(center)
                    repeat(10) { moveBy(Offset(far / 10, 0f)) }
                }
                else -> Unit
            }
            if (!moving) settle()
            val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
            rule.mainClock.autoAdvance = true
            if (screen == Screen.ThreeSwipe) rule.onRoot().performTouchInput { cancel() }
            if (screen == Screen.PullKeep || screen == Screen.PullSwap) rule.onNodeWithText(Idol).performTouchInput { cancel() }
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
        Screen.Found, Screen.PullKeep, Screen.PullSwap, Screen.Sources, Screen.Big -> post()
        Screen.Playing -> post().copy(nowKey = "idol", playing = true, fromHere = true)
        Screen.Waiting -> note(looking = true)
        Screen.Menu -> post().pictured { it.copy(namesBy = NamesBy.Cloud) }
        Screen.Words, Screen.WordsMenu, Screen.Drop -> post().let { s -> s.copy(songs = s.songs.take(1), words = picking(s, Idol)) }
        Screen.WordsNone, Screen.Zoomed -> post().let { s -> s.copy(words = picking(s, null)) }
        Screen.Dropped -> dropped()
        Screen.Fix -> post().let { s ->
            s.copy(
                words = picking(s, Idol, target = "idol").copy(
                    hits = listOf(
                        hit(Idol, "ミナトノオト", 5, current = true),
                        hit("$Idol (Live)", "ミナトノオト", 6),
                        hit("Dawn Bicycle", "Half Lantern", 14, heard = true),
                        hit("自転車になりたい", "こまち座", 25),
                    ),
                ),
            )
        }
        Screen.FixMissing -> note().let { s -> s.copy(words = picking(s, "片道切符", target = "片道切符")) }
        Screen.Playlists -> post().copy(playlists = lists())
        Screen.Listed -> post().copy(playlists = lists(on = 1), listed = true)
        Screen.Unsure -> note()
        Screen.Other -> note().let { s -> s.copy(source = "nav", songs = s.songs.map { if (it.found) it else it.copy(state = ImageSongState.NotFound) }) }
        Screen.Many, Screen.ManyBig -> many()
        Screen.Broken -> asRead("broken", listOf("水野ハル" to "また明日の駅で", "ミナトノオト" to Idol)) { text ->
            // As Nano says it: once broken, once whole.
            SongNamePrompt.candidates(text, listOf(AiSongName("また明日の 駅で", "水野ハル", null), AiSongName("また明日の駅で", null, null), AiSongName(Idol, "ミナトノオト", null)))
        }
        Screen.Chart -> asRead("chart", ChartSongs)
        Screen.NoSong -> post().copy(songs = emptyList())
        Screen.NoWords, Screen.Typing -> shown("photo", emptyList()).read(InboxImageReading.NoText).pictured { it.copy(screenshot = false, appName = null) }.copy(
            words = if (screen == Screen.Typing) ImageWordsUi(query = "Paper Moonrise") else null,
        )
        Screen.Three, Screen.ThreeSwipe -> three()
        Screen.ThreeWords -> three().let { s -> s.copy(words = picking(s, Idol)) }
        Screen.ThreeDrop -> counted(2)
        Screen.ThreeCount, Screen.ThreeDone -> counted(3)
        Screen.WordsLong, Screen.WordsLongEnd -> shown("long", post().songs).let { s -> s.copy(words = picking(s, null)) }
        Screen.WordsWide -> shown("wide", emptyList()).let { s -> s.copy(words = picking(s, "Slow Ferry")) }
        Screen.WordsMixed -> together(listOf("wide", "long", "photo"), emptyList()).copy(at = 1).let { s -> s.copy(words = picking(s, null)) }
        Screen.Reading -> shown("weibo", emptyList()).read(InboxImageReading.Reading)
        Screen.Downloading -> shown("weibo", emptyList()).read(InboxImageReading.Downloading)
        Screen.NoAccount -> unasked(ImageLookupTrouble.NoAccount).copy(sources = emptyList(), source = null)
        Screen.Reconnect -> unasked(ImageLookupTrouble.Reconnect)
        Screen.Offline -> unasked(ImageLookupTrouble.Offline)
        Screen.Cleared -> shown("weibo", emptyList()).read(InboxImageReading.NotRead)
        Screen.Gone -> InboxImageScreenState(loaded = true, gone = true)
        Screen.Twenty, Screen.Split, Screen.SplitOpen, Screen.Paste -> twenty()
        Screen.TwentyLooking -> twenty(looking = 17)
        Screen.TwentyFall, Screen.NoSongIn -> post()
        Screen.Album -> post().copy(copied = links().take(1))
        Screen.Mixed -> twenty().let { s -> s.copy(copied = links() + s.copied) }
    }

    /** An answer about songs, as it is copied: invented, like every song here. */
    private val answer = "Here are 20 songs with a quiet, late-night feeling:\n\n" +
        CopiedSongs.mapIndexed { i, (title, artist) -> "${i + 1}. $title / $artist" }.joinToString("\n") + "\n\nWould you like more songs like these?"

    /** Its songs on the list, the last [looking] of them still being looked for. */
    private fun twenty(looking: Int = 0): InboxImageScreenState = post().let { s ->
        val read = YoinCopiedTextReader.read(answer).list.songs
        val new = read.mapIndexed { i, one ->
            val waits = i >= read.size - looking
            song("t$i", one.title, one.artist.orEmpty(), 80 + i * 5, emptyList(), if (waits) ImageSongState.Looking else ImageSongState.Found)
                .let { if (waits) it.copy(coverUrl = null) else it }
        }
        s.copy(songs = new + s.songs, copied = listOf(ImageCopiedUi("text", ImageCopiedKind.Text, songs = new.size)), sources = accounts(new.size))
    }

    private fun links() = listOf(
        ImageCopiedUi("album", ImageCopiedKind.Album, "Paper Harbour", "Half Lantern", cover("album", 90), url = "https://open.spotify.com/album/x"),
        ImageCopiedUi("artist", ImageCopiedKind.Artist, "水野ハル", null, cover("artist", 97)),
        ImageCopiedUi("playlist", ImageCopiedKind.Playlist, "夜の散歩", null, cover("playlist", 104)),
        ImageCopiedUi("page", ImageCopiedKind.Other, "music.example.org"),
    )

    /** What stands over the page: what it says, or the text line by line. */
    @Composable
    private fun Over(screen: Screen) {
        val said = when (screen) {
            Screen.Twenty -> UiText.Plural(R.plurals.inbox_image_text_came, CopiedSongs.size, listOf(CopiedSongs.size))
            Screen.Album -> UiText.Res(R.string.inbox_image_in_list)
            Screen.NoSongIn -> UiText.Res(R.string.inbox_image_no_song)
            else -> null
        }
        if (said != null) {
            val host = remember { SnackbarHostState() }
            val words = said.asString()
            val undo = stringResource(R.string.np_msg_playlist_undo).takeIf { screen != Screen.NoSongIn }
            LaunchedEffect(Unit) { host.showYoinSnackbar(words, undo, duration = SnackbarDuration.Indefinite) }
            Box(Modifier.fillMaxSize()) { YoinSnackbarHost(host, Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp)) }
        }
        if (screen >= Screen.Split) {
            val text = CopiedText.of(answer, YoinCopiedTextReader.split(answer, YoinTextSongRule.Auto), YoinTextSongRule.Auto)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .32f)), contentAlignment = Alignment.BottomCenter) {
                Surface(Modifier.widthIn(max = 640.dp).fillMaxHeight(.94f), shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    InboxTextListContent(
                        InboxTextListDraft(null, text.swapped(2).toggled(4), id = "text".takeIf { screen != Screen.Paste }),
                        InboxTextListActions(),
                        Modifier.padding(top = 32.dp, bottom = 16.dp),
                        opened = if (screen == Screen.SplitOpen) 2 else -1,
                    )
                }
            }
        }
    }

    /** The second song's words sent to the list: it is there, being looked for, and the field is empty again. */
    private fun dropped() = post().let { s ->
        val idol = s.songs.last().copy(state = ImageSongState.Looking, title = "$Idol ミナトノオト", artist = null, coverUrl = null)
        s.copy(songs = listOf(idol) + s.songs.take(1), words = picking(s, null), dropped = ImageBeat("idol", 1))
    }

    private val shared = listOf("weibo", "xhs", "chart")

    /** [names] shared together, each with an id of its own: its name. */
    private fun together(names: List<String>, songs: List<ImageSongUi>): InboxImageScreenState =
        shown(names.first(), songs).copy(pictures = names.map { name -> shown(name, emptyList()).pictures.single().copy(id = name) })

    /** A post, a note and a chart: ten songs, five of them on two of the pictures. */
    private fun three(): InboxImageScreenState {
        fun ImageSongUi.of(picture: String) = copy(places = places.values.single().let { mapOf(picture to it) })
        val chart = ChartSongs.map { (_, title) -> title to listOf(ImagePlace(title, null, listOf(lineOf("chart", title)))) }.toMap()
        val xhs = note().songs.map { it.of("xhs") }.map { song -> chart[song.readTitle]?.let { song.copy(places = song.places + ("chart" to it)) } ?: song }
        val rest = listOf(song("lanterns", "7 Lanterns", "NORTH LAMP", 63, listOf(lineOf("chart", "7 Lanterns"))).of("chart"))
        return together(shared, post().songs.map { it.of("weibo") } + xhs + rest)
    }

    /** [n] songs put there in this go, the last just now. */
    private fun counted(n: Int): InboxImageScreenState = three().let { s ->
        val new = listOf("Paper Moonrise", "踊る影法師", "満ちる潮").take(n).mapIndexed { i, title ->
            song("new$i", title, XhsSongs[i].first, 71 + i * 6, emptyList(), state = if (i == n - 1) ImageSongState.Looking else ImageSongState.Found)
                .copy(places = mapOf("xhs" to listOf(ImagePlace(title, null, listOf(1 + i * 2)))))
        }.reversed()
        val rest = s.songs.filterNot { song -> XhsSongs.take(3).any { it.second == song.title } }
        s.copy(songs = new + rest, at = 1, added = new.map { it.key }.toSet(), dropped = ImageBeat(new.first().key, n, new.first().title.orEmpty())).let { it.copy(words = picking(it, null)) }
    }

    private fun account(id: String, name: String, provider: String, face: InboxAccountFace) =
        InboxPlaylistAccountTab(id, name, provider, isActive = id == "spot", canSavePlaylist = true, face = face)

    private fun accounts(songs: Int) = listOf(
        ImageSourceUi(account("spot", "Spotify", "spotify", InboxAccountFace(2, "M")), songs),
        ImageSourceUi(account("apple", "Apple Music", "applemusic", InboxAccountFace(4, "M")), (songs - 1).coerceAtLeast(0)),
        ImageSourceUi(account("nav", "家里的 Navidrome", "subsonic", InboxAccountFace(6, "N")), 1, asking = true),
    )

    private fun hit(title: String, artist: String, seed: Int, current: Boolean = false, heard: Boolean = false) =
        ImageHitUi(title, title, artist, cover("hit$seed", seed), "3:${10 + seed}", current, heard)

    private fun shown(picture: String, songs: List<ImageSongUi>): InboxImageScreenState {
        val p = pictures.getValue(picture)
        val lines = p.lines.map { (name, r) -> OcrLine(words(name), r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt()) }
        return InboxImageScreenState(
            loaded = true,
            pictures = listOf(
                ImagePictureUi(OnePicture, p.path, p.width, p.height, "image/png", screenshot = true, appName = "微博", text = OcrText(lines).text, lines = lines, namesBy = NamesBy.Device),
            ),
            reading = InboxImageReading.Done,
            songs = songs,
            sources = accounts(songs.count { it.found }),
            source = "spot",
        )
    }

    /** What a fixture's line reads. */
    private fun words(name: String) = when {
        name.startsWith(BodyLine) -> name.removePrefix(BodyLine)
        name == "card-title" -> "また明日の駅で"
        name == "card-artist" -> "水野ハル"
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
    ) = ImageSongUi(key, state, title, artist, found.first, found.second, cover("song$seed", seed), saved).on(lines)

    private fun post() = shown(
        "weibo",
        listOf(
            song("sayonara", "また明日の駅で", "水野ハル", 21, listOf(lineOf("weibo", "card").coerceAtLeast(0), lineOf("weibo", "また明日の駅で"))),
            song("idol", Idol, "ミナトノオト", 5, listOf(lineOf("weibo", Idol))),
        ),
    )

    private fun note(looking: Boolean = false) = shown(
        "xhs",
        XhsSongs.mapIndexed { i, (artist, title) ->
            val at = listOf(1 + i * 2, 2 + i * 2)
            when (title) {
                "糸車" -> song(title, title, artist, 41, at, ImageSongState.Review, found = "糸車" to "春日レン")
                "片道切符" -> ImageSongUi(title, ImageSongState.NotFound, title, artist, "$title $artist", null, null, false).on(at)
                "満ちる潮" -> song(title, title, artist, 30 + i * 3, at).let { if (looking) it.copy(state = ImageSongState.Looking, title = "$title $artist", artist = null, coverUrl = null) else it }
                else -> song(title, title, artist, 30 + i * 3, at, saved = title == "踊る影法師")
            }
        },
    ).pictured { it.copy(appName = "小红书") }

    private fun many() = shown("many", ManySongs.mapIndexed { i, (artist, title) -> song(title, title, artist, 30 + i * 3, listOf(i * 2, i * 2 + 1)) })

    /** The songs as Yoin itself takes them off the picture, in an account that has [songs]. */
    private fun asRead(
        picture: String,
        songs: List<Pair<String, String>>,
        names: (OcrText) -> List<SongCandidate> = RuleSongExtractor::extract,
    ): InboxImageScreenState {
        val empty = shown(picture, emptyList())
        val rows = names(OcrText(empty.lines)).filterNot { it.weak }.map { read ->
            val has = songs.firstOrNull { it.second == read.title }
            val row = ImageSong.unlooked(read)
            val answer = has?.let { (artist, title) -> ImageMatch(ImageSong.FOUND, "spotify", title, title, artist) } ?: ImageMatch.NONE
            row.withAnswer("spot", answer)
        }.oneRowEach()
        return empty.copy(
            songs = rows.mapIndexed { i, row ->
                val state = if (row.found) ImageSongState.Found else ImageSongState.NotFound
                song(row.key, row.candidateTitle, row.candidateArtist.orEmpty(), 21 + i * 4, row.lines, state, found = (row.title ?: row.query) to row.artist.orEmpty()).on(row.lines, row.also)
            },
            sources = accounts(rows.count { it.found }),
        )
    }

    private fun unasked(trouble: ImageLookupTrouble) = post().let { s ->
        s.read(InboxImageReading.Unreached).copy(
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

    private companion object {
        const val Idol = "夜明けの自転車"

        val CopiedSongs = listOf(
            "Glass Harbour" to "Half Lantern", "Slow Ferry" to "Marlow Pines", "Paper Moonrise" to "白瀬ナギ", "Kites Over Tin Roofs" to "The Quiet Engines",
            "夜を渡る傘" to "柊そら", "Seven Lamps" to "NORTH LAMP", "Warm Static" to "Ida Fenn", "雨粒のワルツ" to "こまち座", "Last Tram Home" to "Osprey Lane",
            "Tidewater" to "Marlow Pines", "灯台の手紙" to "水野ハル", "Cedar Smoke" to "June Alder", "Postcards from Elm" to "Half Lantern", "Low Cloud" to "Vera Sund",
            "月と自販機" to "ミナトノオト", "Blue Kettle" to "Tobin Marsh", "Snow on the Antenna" to "The Quiet Engines", "真夜中の本屋" to "春日レン", "Harbour Lights Out" to "Ida Fenn", "Goodnight, Weather" to "Osprey Lane",
        )

        /** From ↓ to where the song is well on its way. */
        const val DropFrames = 9
    }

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
