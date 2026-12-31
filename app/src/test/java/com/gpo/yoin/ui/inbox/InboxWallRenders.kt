package com.gpo.yoin.ui.inbox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.ui.component.YoinButtonGroup
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.LocalMotionProfile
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
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of the Inbox's wall and everything that moves on it (not a check: skipped unless YOIN_RENDER_OUT
 * names a folder): the real Library page over a list that answers as the app's does. Stills go to
 * `<YOIN_RENDER_OUT>/<name>.png`, each animation frame by frame to `<YOIN_RENDER_OUT>/<name>/<ms>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*InboxWallRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InboxWallRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private lateinit var context: Context
    private lateinit var covers: File
    private var rows by mutableStateOf(emptyList<InboxRowUi>())
    private var undo by mutableStateOf<InboxUndoUi?>(null)
    private var run by mutableIntStateOf(0)
    private var fontScale = 1f
    private var stage: InboxStage? = null
    private var serial = 0L

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun phoneLight() = everything("phone-light", 412, 915)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun phoneDark() = stills("phone-dark", 412, 915)

    @Config(qualifiers = "zh-rCN-w915dp-h412dp-land-notnight-xhdpi")
    @Test fun phoneLandscape() = everything("phone-land", 915, 412)

    @Config(qualifiers = "zh-rCN-w700dp-h840dp-notnight-xhdpi")
    @Test fun foldable() = stills("fold", 700, 840)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-hdpi")
    @Test fun tabletPortrait() = everything("tablet", 800, 1280)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-land-notnight-hdpi")
    @Test fun tabletLandscape() = everything("tablet-land", 1280, 800)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-land-night-hdpi")
    @Test fun tabletLandscapeDark() = stills("tablet-land-dark", 1280, 800)

    @Config(qualifiers = "zh-rCN-w1600dp-h1000dp-land-notnight-mdpi")
    @Test fun desktop() = stills("desktop", 1600, 1000)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun phoneFont13() = stills("phone-font13", 412, 915, font = 1.3f)

    @Config(qualifiers = "en-rUS-w412dp-h915dp-notnight-xhdpi")
    @Test fun phoneFont20() = stills("phone-font20-en", 412, 915, font = 2f)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-hdpi")
    @Test fun tabletFont20() = stills("tablet-font20", 800, 1280, font = 2f)

    @Config(qualifiers = "ar-ldrtl-w412dp-h915dp-notnight-xhdpi")
    @Test fun phoneRtl() = everything("phone-rtl", 412, 915, rtl = true)

    @Config(qualifiers = "ar-ldrtl-w1280dp-h800dp-land-notnight-hdpi")
    @Test fun tabletRtl() = stills("tablet-land-rtl", 1280, 800, rtl = true)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun phoneReduced() = everything("phone-reduced", 412, 915, reduced = true)

    // ── What is seen ────────────────────────────────────────────────────────────────────────────────

    private fun stills(frame: String, width: Int, height: Int, font: Float = 1f, rtl: Boolean = false, reduced: Boolean = false) {
        start(width, height, font, rtl, reduced)
        again(wall())
        save("wall-$frame")
        // Pulled a little, to just before the line, and past it: to each side.
        for ((share, name) in listOf(-0.2f to "add-little", -0.34f to "add-before", -0.6f to "add-past", 0.34f to "archive-before", 0.6f to "archive-past")) {
            again(wall())
            rule.runOnIdle { stage!!.pullOnWall!!.invoke(if (share < 0) "e1" else "e2", share) }
            settle()
            save("pill-$name-$frame")
        }
        again(wall())
        rule.runOnIdle { stage!!.pullOnWall!!.invoke("img-weibo", -0.6f) }
        settle()
        save("pill-check-picture-$frame")
        openOnce("e2", "card-$frame")
        openOnce("e6", "card-nothing-$frame")
        again(wall().take(2))
        save("few-$frame")
        again(emptyList())
        save("empty-$frame")
    }

    private fun openOnce(id: String, name: String) {
        again(wall())
        val stage = stage!!
        rule.runOnIdle { stage.wall[id]!!.let { stage.open(InboxCard(it.row, it), calm()) } }
        settle()
        save(name)
    }

    private fun calm(): InboxSprings = springs!!
    private var springs: InboxSprings? = null

    private fun everything(frame: String, width: Int, height: Int, rtl: Boolean = false, reduced: Boolean = false) {
        stills(frame, width, height, rtl = rtl, reduced = reduced)
        again(wall())
        strip("card-open-$frame", 700) { press("e2") }
        strip("card-close-$frame", 800) { rule.runOnUiThread { stage!!.run { close(open!!, calm()) } } }
        again(wall())
        press("e2")
        settle()
        strip("card-add-$frame", 1_600) { rule.runOnUiThread { stage!!.run { leaveCard(open!!, -1, calm()) } } }
        // Pulled by a finger to the start and let go: into the Library. Then to the end: archived.
        for (direction in listOf(-1, 1)) {
            val what = if (direction < 0) "add" else "archive"
            again(wall())
            pull("swipe-$what-$frame", if (direction < 0) "e1" else "img-weibo", if (rtl) -direction else direction)
            strip("undo-$frame-$what", 900) { pressUndo() }
        }
        again(wall().take(1))
        strip("last-$frame", 1_500) { rule.runOnUiThread { stage!!.leaveFromWall!!.invoke(rows[0].id, 1) } }
        again(emptyList())
        strip("first-$frame", 1_000) { rule.runOnUiThread { rows = wall().drop(1).take(1) } }
        again(wall().drop(1))
        strip("new-$frame", 900) { rule.runOnUiThread { rows = listOf(fresh(pending = true)) + rows } }
        strip("found-$frame", 900) { rule.runOnUiThread { rows = listOf(fresh(pending = false)) + rows.drop(1) } }
    }

    private fun fresh(pending: Boolean) = InboxRenders.row(
        "new", InboxKind.Song, if (pending) "" else "Ajala", if (pending) "" else "Ezra Collective", null,
        cover("al5", 8), InboxOrigin.Link, 1, InboxRenders.none, InboxRenders.none, InboxRenders.none, service = "Spotify",
    ).let { if (pending) it.copy(pending = true, coverUrl = null) else it }

    private fun call() {
        val last = undo ?: return
        undo = null
        rows = (rows + last.row).sortedByDescending { it.listedAt }
    }

    // ── How ─────────────────────────────────────────────────────────────────────────────────────────

    private fun press(id: String) = press(middle(id))

    /** The undo pill, beside the add button. */
    private fun pressUndo() {
        val undo = hasContentDescription(context.getString(R.string.inbox_card_undo), substring = true)
        press(rule.onNode(undo).fetchSemanticsNode().boundsInRoot.center)
    }

    private fun press(at: Offset) {
        rule.onRoot().performTouchInput {
            down(at)
            advanceEventTime(40)
            up()
        }
    }

    private fun middle(id: String): Offset {
        val seen = stage!!.place(stage!!.wall[id]!!)
        return seen.center
    }

    private fun pull(name: String, id: String, way: Int) {
        rule.mainClock.autoAdvance = false
        val from = middle(id)
        // Past the line on a piece of any size.
        val step = stage!!.place(stage!!.wall[id]!!).width * 0.07f * way
        val folder = File(out, name).apply { mkdirs() }
        rule.onRoot().performTouchInput { down(from) }
        repeat(12) { i ->
            rule.onRoot().performTouchInput { moveBy(Offset(step, 0f)) }
            rule.mainClock.advanceTimeBy(16)
            if (i % 2 == 1) save("$name/a" + (i * 16).toString().padStart(4, '0'), folder)
        }
        rule.onRoot().performTouchInput { up() }
        frames(name, folder, 1_500)
        rule.mainClock.autoAdvance = true
    }

    private fun strip(name: String, ms: Int, act: () -> Unit) {
        val folder = File(out, name).apply { mkdirs() }
        rule.mainClock.autoAdvance = false
        act()
        frames(name, folder, ms)
        rule.mainClock.autoAdvance = true
        settle()
    }

    private fun frames(name: String, folder: File, ms: Int) {
        var at = 0
        while (at < ms) {
            val step = if (at < 480) 48 else 96
            rule.mainClock.advanceTimeBy(step.toLong())
            at += step
            save("$name/b" + at.toString().padStart(4, '0'), folder)
        }
    }

    private fun wall(): List<InboxRowUi> {
        val base = InboxRenders.fullRows(::cover)
        fun at(i: Int, minutes: Long) = base[i].copy(listedAt = InboxRenders.NOW - minutes * InboxRenders.MIN)
        return listOf(
            at(0, 8),
            print("img-weibo", 20, 900, 1_500, listOf("さよーならまたいつか！" to "米津玄師", "アイドル" to "YOASOBI")),
            at(1, 42),
            at(2, 90),
            at(3, 60 * 26),
            print("img-photo", 60 * 27, 1_200, 900, listOf("Blue Rev" to "Alvvays"), screenshot = false),
            at(4, 60 * 28),
            at(5, 60 * 50),
            at(6, 60 * 51),
            at(7, 60 * 52),
        )
    }

    private fun print(id: String, minutes: Long, w: Int, h: Int, songs: List<Pair<String, String>>, screenshot: Boolean = true) = InboxRowUi(
        id = id, kind = InboxKind.Image, title = "", artist = "", album = null, coverUrl = null, origin = InboxOrigin.Shared,
        originService = "微博", listedAt = InboxRenders.NOW - minutes * InboxRenders.MIN, accounts = emptyList(),
        page = InboxPage.Picture,
        image = InboxImageUi(
            picture(id, w, h), w, h, screenshot = screenshot, appName = if (screenshot) "微博" else null, reading = InboxImageReading.Done,
            stickers = songs.mapIndexed { i, (title, artist) -> InboxStickerUi("$id$i", title, artist, cover("$id$i", 5 + i * 9), saved = false) },
        ),
    )

    private fun cover(name: String, seed: Int) = InboxRenders.coverFile(covers, name, seed)

    /** Something like a post: a head, lines of words and a picture. */
    private fun picture(name: String, w: Int, h: Int): String {
        val file = File(covers, "$name.png")
        if (!file.exists()) {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            canvas.drawColor(0xFFF7F4EE.toInt())
            paint.color = 0xFFE07A5F.toInt()
            canvas.drawCircle(110f, 120f, 50f, paint)
            paint.color = 0xFF3D405B.toInt()
            canvas.drawRoundRect(190f, 90f, w * 0.6f, 120f, 15f, 15f, paint)
            paint.color = 0xFFB8B5AE.toInt()
            repeat(4) { canvas.drawRoundRect(60f, 230f + it * 60f, w - 60f - it * 70f, 256f + it * 60f, 13f, 13f, paint) }
            paint.color = 0xFF81B29A.toInt()
            canvas.drawRoundRect(60f, 500f, w - 60f, h - 60f, 30f, 30f, paint)
            paint.color = 0xFFF2CC8F.toInt()
            canvas.drawCircle(w * 0.6f, (440f + h) / 2, (h - 560f) / 3, paint)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return file.absolutePath
    }

    private fun start(width: Int, height: Int, font: Float, rtl: Boolean, reduced: Boolean) {
        assumeTrue("YOIN_RENDER_OUT not set", out != null)
        out!!.mkdirs()
        context = ApplicationProvider.getApplicationContext()
        // One decode at a time: Robolectric's native ImageDecoder can crash the JVM decoding several at once.
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).decoderCoroutineContext(OneDecoder).build())
        covers = File(context.cacheDir, "inbox-wall-covers").apply { mkdirs() }
        InboxInspection.still = true
        fontScale = font
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                YoinTheme {
                    ProvidePreviewWindow(widthDp = width, heightDp = height) {
                        val profile = if (reduced) MotionProfile.AdaptiveReduced else LocalMotionProfile.current
                        CompositionLocalProvider(
                            LocalMotionProfile provides profile,
                            LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                        ) {
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { key(run) { Page() } }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Page() {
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
                ) { modifier ->
                    fun leave(id: String, added: Boolean) {
                        val row = rows.firstOrNull { it.id == id } ?: return
                        rows = rows - row
                        undo = InboxUndoUi(id, row, added, ++serial)
                    }
                    InboxPane(
                        state = InboxUiState(rows, loaded = true),
                        onAddToLibrary = { id, _ -> leave(id, true) },
                        onArchive = { id -> leave(id, false) },
                        onResearch = { _, _ -> },
                        onAddClick = {},
                        onCapacityClick = {},
                        modifier = modifier,
                        now = InboxRenders.NOW,
                        undo = undo,
                        onUndo = { call() },
                    )
                },
            )
            // A short window has its bar at the left edge: only its room is shown here.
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

    private fun again(next: List<InboxRowUi>) {
        rule.runOnIdle {
            rows = next
            undo = null
            run++
        }
        settle()
    }

    private fun settle() {
        // Covers come off the image loader's own threads: give them a few rounds.
        repeat(6) {
            rule.mainClock.advanceTimeBy(400)
            rule.waitForIdle()
            Thread.sleep(40)
        }
    }

    private fun save(name: String, folder: File? = null) {
        folder?.mkdirs()
        val page = rule.onRoot().captureToImage().asAndroidBitmap()
        File(out, "$name.png").outputStream().use { page.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        val OneDecoder = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    }
}
