@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.ShareToInboxState
import com.gpo.yoin.data.inbox.image.InboxPictureCode
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.ui.addpanel.AddPanelHost
import com.gpo.yoin.ui.component.YoinButtonGroup
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.library.LibraryContent
import com.gpo.yoin.ui.library.LibraryInboxChip
import com.gpo.yoin.ui.library.LibraryInboxSlot
import com.gpo.yoin.ui.library.LibraryTab
import com.gpo.yoin.ui.library.LibraryUiState
import com.gpo.yoin.ui.navigation.YoinSection
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of the places where the add panel and the wall meet (not a check: skipped unless YOIN_RENDER_OUT names
 * a folder), frame by frame, over the real Library page: what the panel adds flying to its piece, the undo pill and the
 * opened card making way for the panel.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*InboxMeetRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InboxMeetRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private lateinit var covers: File
    private var scene by mutableIntStateOf(0)
    private var rows by mutableStateOf(emptyList<InboxRowUi>())
    private var sheet by mutableStateOf(InboxSheetState())
    private var landing by mutableStateOf<InboxLanding?>(null)
    private var undo by mutableStateOf<InboxUndoUi?>(null)
    private var typed = ""
    private var scrolled = 0
    private lateinit var stage: InboxStage
    private lateinit var springs: InboxSprings

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun phoneLight() = everything("phone-light", 412, 915)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun phoneDark() = everything("phone-dark", 412, 915)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-land-notnight-mdpi")
    @Test fun tabletLight() = everything("tablet-light", 1280, 800)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-land-night-mdpi")
    @Test fun tabletDark() = everything("tablet-dark", 1280, 800)

    @Config(qualifiers = "ar-ldrtl-w412dp-h915dp-notnight-xhdpi")
    @Test fun phoneRtl() = lands("phone-rtl", 412, 915, direction = LayoutDirection.Rtl)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun phoneReduced() = lands("phone-reduced", 412, 915, reduced = true)

    private fun lands(frame: String, width: Int, height: Int, direction: LayoutDirection = LayoutDirection.Ltr, reduced: Boolean = false) {
        start(width, height, direction, reduced)
        from(wall(), words())
        strip("song-$frame") { add(song("new"), hit) }
        from(wall(), photo())
        strip("photo-$frame") { add(print("new", InboxImageReading.Done), picture) }
    }

    private fun everything(frame: String, width: Int, height: Int) {
        lands(frame, width, height)

        from(wall(), menu.copy(mode = InboxSheetMode.Camera, sight = InboxSight.Found(InboxPictureCode.Barcode("0880882472926"), album)))
        strip("album-$frame") { add(album("new"), album) }

        // The panel closes at once, the picture is copied meanwhile, and its songs are found once it is there.
        from(wall(), photo())
        strip("photo-slow-$frame", listOf(0, 100, 200, 300, 400)) { sheet = sheet.copy(leaving = true) }
        strip("photo-slow-kept-$frame") { add(print("new", InboxImageReading.Looking), picture) }
        strip("photo-slow-read-$frame", Steps.take(8)) { rows = listOf(print("new", InboxImageReading.Done)) + rows.drop(1) }

        typed = Link.url
        from(wall(), link(read = true))
        strip("link-$frame") { add(playlist("new"), playlistHit) }
        from(wall(), link(read = false))
        strip("link-unread-$frame") { add(playlist("new").copy(title = "", artist = "", coverUrl = null, pending = true), playlistHit.copy(title = "", coverUrl = null)) }
        typed = ""

        from(wall(), menu.copy(mode = InboxSheetMode.Recognize, recognize = InboxRecognizeState.Listening))
        rule.runOnUiThread { sheet = sheet.copy(recognize = InboxRecognizeState.Found(hit)) }
        settle(10)
        strip("heard-$frame") {
            sheet = sheet.copy(recognize = InboxRecognizeState.Adding(hit))
            add(song("new"), hit)
        }

        // Something left a moment ago: its pill is out, the panel opens over it, and what lands lands beside it.
        from(wall(), InboxSheetState())
        rule.runOnUiThread { undo = InboxUndoUi("gone", wall()[3], added = false, serial = 1) }
        settle(3)
        strip("pill-open-$frame") { sheet = menu }
        strip("pill-close-$frame") { sheet = sheet.copy(open = false) }
        rule.runOnUiThread { sheet = words() }
        settle(3)
        strip("pill-land-$frame") { add(song("new"), hit) }

        // A song's card: the button goes and comes back; and the panel asked for from outside meanwhile.
        from(wall(), InboxSheetState())
        val open = { stage.wall["e1"]!!.let { stage.open(InboxCard(it.row, it), springs) } }
        strip("card-open-$frame") { open() }
        strip("card-close-$frame") { stage.close(stage.open!!, springs) }
        rule.runOnUiThread { open() }
        settle(3)
        strip("card-$frame") { sheet = menu }

        from(emptyList(), words())
        strip("first-$frame") { add(song("new"), hit) }

        from(wall(), InboxSheetState(), scrolled = 900)
        rule.runOnUiThread { sheet = words() }
        settle(4)
        strip("scrolled-$frame") { add(song("new"), hit) }

        // On the wall already, yesterday: it comes to the front.
        from(wall(), words())
        strip("again-$frame") { add(rows.first { it.id == "e3" }.copy(listedAt = InboxRenders.NOW), hit.copy(title = "Image", coverUrl = cover("al8", 11))) }
        // And one that is at the front.
        from(wall(), words())
        strip("again-front-$frame") { add(rows.first { it.id == "e1" }.copy(listedAt = InboxRenders.NOW), hit) }
    }

    // ── what is added ──

    private val menu = InboxSheetState(open = true, canRecognize = true)
    private val hit get() = InboxRenders.hit("t1", InboxKind.Song, "Kick Back", "米津玄師", cover("al21", 21))
    private val album get() = InboxRenders.hit("b", InboxKind.Album, "Glow On", "Turnstile · 2021", cover("al17", 17))
    private val picture get() = InboxRenders.hit("p", InboxKind.Image, "", "", "").copy(key = InboxViewModel.PICTURE_KEY, coverUrl = null)
    private val playlistHit get() = InboxRenders.hit("kept", InboxKind.Playlist, "City Pop Essentials", "Spotify", cover("al14", 1))
    private fun words() = menu.copy(mode = InboxSheetMode.Text, text = InboxTextState.Found("米津", listOf(hit)))
    private fun photo() = menu.copy(mode = InboxSheetMode.Shot, shot = StillFinder.shot(covers).copy(looking = false))
    private fun link(read: Boolean) = menu.copy(
        mode = InboxSheetMode.Link,
        shared = ShareToInboxState.Kept(
            entryId = "new",
            link = Link,
            kind = InboxKind.Playlist,
            title = "City Pop Essentials".takeIf { read },
            artist = "Spotify".takeIf { read },
            artworkUrl = if (read) cover("al14", 1) else null,
            resolving = !read,
        ),
    )

    private fun entry(id: String, kind: InboxKind, title: String, artist: String, cover: String) = InboxRenders.row(
        id, kind, title, artist, null, cover, InboxOrigin.Link, 0, InboxRenders.none, InboxRenders.none, InboxRenders.none,
    )
    private fun song(id: String) = entry(id, InboxKind.Song, "Kick Back", "米津玄師", cover("al21", 21))
    private fun album(id: String) = entry(id, InboxKind.Album, "Glow On", "Turnstile", cover("al17", 17))
    private fun playlist(id: String) = entry(id, InboxKind.Playlist, "City Pop Essentials", "Spotify", cover("al14", 1))
    private fun print(id: String, reading: InboxImageReading): InboxRowUi {
        val file = File(covers, "shot.png")
        val songs = listOf("Pharmacist" to "Alvvays", "Ajala" to "Ezra Collective").takeIf { reading == InboxImageReading.Done }.orEmpty()
        return entry(id, InboxKind.Image, "", "", "").copy(
            coverUrl = null,
            image = InboxImageUi(
                file.absolutePath, 900, 1_200, screenshot = false, appName = null, reading = reading,
                stickers = songs.mapIndexed { i, (title, artist) -> InboxStickerUi("$id$i", title, artist, cover("st$i", 5 + i * 9), saved = false) },
            ),
        )
    }

    /** As the view model does: the entry is in the list, and the panel sends it there. */
    private fun add(row: InboxRowUi, from: InboxHitUi) {
        rows = listOf(row) + rows.filterNot { it.id == row.id }
        landing = InboxLanding(row.id, from)
        sheet = sheet.copy(leaving = true)
    }

    private fun wall() = InboxRenders.fullRows(::cover)

    private fun from(list: List<InboxRowUi>, panel: InboxSheetState, scrolled: Int = 0) {
        rule.runOnUiThread {
            this.scrolled = scrolled
            rows = list
            landing = null
            undo = null
            sheet = panel
            scene++
        }
        settle()
    }

    // ── the page around it ──

    private fun start(width: Int, height: Int, direction: LayoutDirection, reduced: Boolean) {
        assumeTrue("YOIN_RENDER_OUT not set", out != null)
        out!!.mkdirs()
        val context = ApplicationProvider.getApplicationContext<Context>()
        // One decode at a time: Robolectric's native ImageDecoder can crash the JVM decoding several at once.
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).decoderCoroutineContext(OneDecoder).build())
        covers = File(context.cacheDir, "inbox-meet-covers").apply { mkdirs() }
        InboxInspection.still = true
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    CompositionLocalProvider(
                        LocalLayoutDirection provides direction,
                        LocalMotionProfile provides if (reduced) MotionProfile.AdaptiveReduced else MotionProfile.Full,
                    ) {
                        AddPanelHost(Modifier.background(MaterialTheme.colorScheme.background)) { key(scene) { Page() } }
                    }
                }
            }
        }
    }

    @Composable
    private fun Page() {
        val target = remember { InboxLandingTarget() }
        val scroll = remember { ScrollState(scrolled) }
        val stage = rememberInboxStage().also { stage = it }
        springs = rememberInboxSprings()
        Box(Modifier.fillMaxSize()) {
            LibraryContent(
                uiState = LibraryUiState.Content(
                    selectedTab = LibraryTab.All,
                    artists = emptyList(),
                    albums = emptyList(),
                    songs = emptyList(),
                    playlists = emptyList(),
                    favorites = null,
                    searchQuery = "",
                    searchResults = null,
                    isSearching = false,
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
                    chip = LibraryInboxChip(selected = true, full = false, onSelectedChange = {}, onFullClick = {}),
                    stage = stage,
                    sheetOpen = sheet.open,
                ) { modifier ->
                    InboxPane(
                        state = InboxUiState(rows, loaded = true),
                        onAddToLibrary = { _, _ -> },
                        onResearch = { _, _ -> },
                        onAddClick = { sheet = menu },
                        onCapacityClick = {},
                        modifier = modifier,
                        now = InboxRenders.NOW,
                        scrollState = scroll,
                        landing = landing,
                        landingTarget = target,
                        onLandingShown = { landing = null },
                        addOpen = sheet.open,
                        addPanel = {
                            InboxAddPanel(
                                state = it,
                                sheet = sheet,
                                actions = InboxAddActions(
                                    close = { sheet = sheet.copy(open = false, leaving = false) },
                                    landed = {
                                        landing = landing?.copy(landed = true)
                                        sheet = sheet.copy(open = false, leaving = false)
                                    },
                                ),
                                level = level,
                                landing = landing,
                                landingTarget = target,
                                finder = StillFinder.of { null },
                                initialText = typed,
                            )
                        },
                        undo = undo,
                    )
                },
            )
            if (!LocalYoinWindowInfo.current.isCompactHeight) {
                YoinButtonGroup(
                    selectedSection = YoinSection.LIBRARY,
                    currentTrackId = null,
                    currentTrackTitle = null,
                    currentTrackArtist = null,
                    currentTrackCoverArtUrl = null,
                    isPlaybackReady = false,
                    connectionErrorMessage = null,
                    onHomeClick = {},
                    onNowPlayingClick = {},
                    onLibraryClick = {},
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }

    private val level = MutableStateFlow<Float?>(.4f)

    // ── taking it ──

    private fun settle(rounds: Int = 6) = repeat(rounds) {
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
        // Pictures come off the image loader's own threads.
        Thread.sleep(40)
    }

    /** [change], and the page at each of [at] (ms after it), side by side. */
    private fun strip(name: String, at: List<Int> = Steps, change: () -> Unit) {
        rule.runOnUiThread(change)
        rule.waitForIdle()
        var now = 0
        val frames = at.map { ms ->
            while (now < ms) {
                val step = minOf(ms - now, 32)
                rule.mainClock.advanceTimeBy(step.toLong())
                rule.waitForIdle()
                Thread.sleep(6)
                now += step
            }
            rule.onRoot().captureToImage().asAndroidBitmap()
                .let { Bitmap.createScaledBitmap(it, if (it.width > it.height) 520 else 300, it.height * (if (it.width > it.height) 520 else 300) / it.width, true) }
        }
        val w = frames.first().width
        val h = frames.first().height
        val across = if (w > h) 4 else 7
        val sheet = Bitmap.createBitmap(across * (w + 8), (frames.size + across - 1) / across * (h + 26), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet).apply { drawColor(Color.DKGRAY) }
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 20f
        }
        frames.forEachIndexed { i, frame ->
            val x = i % across * (w + 8)
            val y = i / across * (h + 26)
            canvas.drawText("${at[i]} ms", x + 6f, y + 20f, ink)
            canvas.drawBitmap(frame, null, Rect(x, y + 26, x + w, y + 26 + h), null)
        }
        File(out, "meet-$name.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        settle(3)
    }

    private fun cover(name: String, seed: Int) = InboxRenders.coverFile(covers, name, seed)

    private companion object {
        val Steps = listOf(0, 48, 96, 160, 224, 288, 352, 416, 480, 576, 672, 800, 1_000, 1_400)
        val Link = YoinMusicLinkParser.parse("https://open.spotify.com/playlist/37i9dQZF1DXdbXrPNafg9d")!!

        @OptIn(ExperimentalCoroutinesApi::class)
        val OneDecoder = Dispatchers.IO.limitedParallelism(1)
    }
}
