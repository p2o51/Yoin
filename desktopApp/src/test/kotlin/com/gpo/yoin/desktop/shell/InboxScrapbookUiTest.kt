package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Anchors
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.inboxImageSearch
import com.gpo.yoin.desktop.app.inboxImageStick
import com.gpo.yoin.desktop.pages.inboxSearchHits
import com.gpo.yoin.desktop.app.Popover
import com.gpo.yoin.desktop.app.ClipboardThing
import com.gpo.yoin.desktop.app.PictureTextReader
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.app.inboxAdd
import com.gpo.yoin.desktop.app.inboxDrop
import com.gpo.yoin.desktop.app.inboxEntryOf
import com.gpo.yoin.desktop.app.inboxRereadPicture
import com.gpo.yoin.desktop.app.inboxWordTiles
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.InboxEntries
import com.gpo.yoin.desktop.data.InboxImageRecord
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.InboxPane
import com.gpo.yoin.desktop.pages.InboxTags
import com.gpo.yoin.desktop.player.FakeMacPlayerNative
import com.gpo.yoin.desktop.player.MacDesktopPlayer
import com.gpo.yoin.desktop.player.PlayMode
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.inbox.image.ImageVerdict
import com.gpo.yoin.shared.inbox.image.OcrLine
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.time.ZoneOffset
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * The Inbox as a scrapbook (YOI-97) in the real composables, light and dark, with PNGs: the drop area, days, stickers and
 * prints; a screenshot pasted from the clipboard and a photo and an audio-less file dropped in (a fake drag's files);
 * the opened picture searched for its songs in the account in use, one stuck on it ("That's it"), saved to the library,
 * another torn off; the picture's songs on its corner once folded. Fakes only: a fake Subsonic server, a fake clipboard.
 */
@OptIn(ExperimentalTestApi::class)
class InboxScrapbookUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private lateinit var home: FakeSubsonicServer
    private lateinit var work: Path
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        work = Files.createTempDirectory("inbox-scrapbook")
        home = FakeSubsonicServer().apply {
            albumCount = 2
            songsPerAlbum = 4
            artistName = "Kiri Ono"
            looks["al-0000"] = FakeSubsonicServer.AlbumLook("Harbor Lights", "Kiri Ono", listOf("Morning Static", "Night Ferry", "Slow Tide", "Paper Lanterns"))
            looks["al-0001"] = FakeSubsonicServer.AlbumLook("Low Tide", "Mara Vell", listOf("Tidepools", "Night Ferry (Live)", "Paper Moon", "Shoal"))
        }
    }

    @AfterTest
    fun tearDown() {
        home.close()
        Locale.setDefault(savedLocale)
    }

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    /** A phone screenshot of a post naming a song: what a listener would paste. */
    private fun screenshot(): ByteArray {
        val w = 540
        val h = 1100
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color(0xFAF7FF)
        g.fillRect(0, 0, w, h)
        g.color = Color(0xE9DDFF)
        g.fillRect(0, 0, w, 90)
        g.color = Color(0x1D1B20)
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 30)
        g.drawString("Friends", 30, 60)
        g.color = Color(0xB69DF8)
        g.fillOval(30, 130, 70, 70)
        g.color = Color(0x1D1B20)
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 26)
        g.drawString("mika", 120, 160)
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, 26)
        SHOT_LINES.forEachIndexed { i, line -> g.drawString(line, 30, 250 + i * 42) }
        g.paint = GradientPaint(30f, 440f, Color(0x6750A4), 510f, 760f, Color(0x7D5260))
        g.fillRoundRect(30, 440, 480, 320, 28, 28)
        g.color = Color(0xFFFFFF)
        g.stroke = BasicStroke(6f)
        g.drawOval(220, 550, 100, 100)
        g.color = Color(0x49454F)
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, 22)
        g.drawString("12 likes  3 comments", 30, 810)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }

    /** A photo (a gig's lights), as a JPEG file on this computer. */
    private fun photo(): Path {
        val img = BufferedImage(900, 640, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.paint = GradientPaint(0f, 0f, Color(0x21005D), 900f, 640f, Color(0xD0BCFF))
        g.fillRect(0, 0, 900, 640)
        g.color = Color(0xFFD8E4)
        repeat(9) { i -> g.fillOval(60 + i * 90, 90 + (i % 3) * 40, 36, 36) }
        g.color = Color(0x1D1B20)
        g.fillRect(0, 470, 900, 170)
        g.dispose()
        return work.resolve("IMG_2041.jpg").also { ImageIO.write(img, "jpg", it.toFile()) }
    }

    /** A fake drag from Finder: [files]. */
    private class FinderDrag(private val files: List<File>) : Transferable {
        override fun getTransferDataFlavors() = arrayOf(DataFlavor.javaFileListFlavor)
        override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.javaFileListFlavor
        override fun getTransferData(flavor: DataFlavor): Any = files
    }

    /**
     * Vision's reading of [screenshot] as the Mac would give it (the lines where they were drawn); a photo has no words.
     * [reads] counts the pictures read.
     */
    private class FakeReader : PictureTextReader {
        val reads = java.util.concurrent.atomic.AtomicInteger()

        override fun read(path: Path): List<OcrLine> {
            reads.incrementAndGet()
            if (ImageIO.read(path.toFile()).width != 540) return emptyList()
            return (listOf("Friends" to 60, "mika" to 160) + SHOT_LINES.mapIndexed { i, l -> l to 250 + i * 42 }).map { (text, y) ->
                OcrLine(text, 30, y - 24, 30 + text.length * 13, y + 6)
            }
        }
    }

    private fun app(clipboard: () -> ClipboardThing?, reader: PictureTextReader? = null): YoinApp {
        val store = LocalStore(null)
        val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
        store.update {
            it.copy(accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · home", home.url, "demo")), activeAccountId = "nav")
        }
        store.settings { it.copy(volume = 0f, playMode = PlayMode.REPEAT_ALL.name, albumTipShown = true, libraryTipShown = true, inboxArchiveNoteSeen = true) }
        return YoinApp(
            store, secrets, NoTokens, MacDesktopPlayer(FakeMacPlayerNative()), clock = { NOW }, zone = ZoneOffset.UTC,
            readClipboard = { null }, readClipboardThing = clipboard,
            inboxAudioDir = work.resolve("audio"), inboxImageDir = work.resolve("images"),
            pictureText = reader, pictureConverter = null,
        )
    }

    @Composable
    private fun Harness(app: YoinApp, dark: Boolean, page: @Composable () -> Unit) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
                    Box(Modifier.fillMaxSize().padding(8.dp).clip(YoinShapeTokens.ExtraLarge).background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
                        CompositionLocalProvider(LocalMainWidth provides (W - 16).toFloat()) { page() }
                    }
                    PopupLayer(app)
                }
            }
        }
    }

    private fun shot(name: String, test: DesktopComposeUiTest) =
        ImageIO.write(test.onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "$name.png"))

    private fun DesktopComposeUiTest.frames(ms: Long = 600) {
        var t = 0L
        while (t < ms) {
            mainClock.advanceTimeBy(50)
            Thread.sleep(6)
            t += 50
        }
    }

    private fun DesktopComposeUiTest.until(what: String, ok: () -> Boolean) {
        repeat(200) {
            if (ok()) return
            frames(50)
            Thread.sleep(20)
        }
        if (!ok()) runCatching { shot("failed-${what.replace(' ', '-')}", this) }
        assertTrue(ok(), what)
    }

    private fun DesktopComposeUiTest.exists(tag: String) = runCatching { onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode() }.isSuccess

    /** A shot without the toasts over the pieces, the pointer off them (a hovered piece straightens). */
    private fun DesktopComposeUiTest.cleanShot(name: String, app: YoinApp) {
        onAllNodes(isRoot()).onFirst().performMouseInput { moveTo(androidx.compose.ui.geometry.Offset(2f, 2f)) }
        app.toasts.clear()
        frames(900)
        shot(name, this)
    }

    private fun DesktopComposeUiTest.click(tag: String) =
        onNodeWithTag(tag, useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }

    private fun YoinApp.picture() = store.data.value.inbox.single { it.isImage && it.image!!.screenshot }

    /**
     * Off the Mac (Windows): no words read. The picture's field is Yoin's one Search (YOI-97): what is typed there opens
     * the Search page; the songs put on it (here through the API) play, save, go into a playlist and tear off.
     */
    @Test
    fun scrapbookPicturesAndFindingTheirSongs() {
        for (dark in listOf(false, true)) {
            val mode = if (dark) "dark" else "light"
            home.writes.clear()
            val shotBytes = screenshot()
            val app = app({ ClipboardThing.Picture(shotBytes) })
            // Yesterday: a song and an album added from search; today: a photo and a text file dropped from Finder.
            runBlocking {
                val lib = app.library.value!!
                val hits = lib.search("Harbor Lights")
                app.inboxEntryOf(hits.albums.first())?.let { app.inboxAdd(it.copy(origin = InboxEntries.ORIGIN_ADDED)) }
                app.inboxEntryOf(lib.search("Slow Tide").songs.first())?.let { app.inboxAdd(it) }
                app.store.update { d -> d.copy(inbox = d.inbox.map { it.copy(listedAt = NOW - DAY - it.title.length * 60_000L) }) }
                val note = work.resolve("notes.txt").also { java.nio.file.Files.writeString(it, "hi") }
                app.inboxDrop(FinderDrag(listOf(photo().toFile(), note.toFile())))
            }
            assertEquals(1, app.store.data.value.inbox.count { it.isImage }, "the photo kept, the text file not")
            assertEquals(InboxEntries.ORIGIN_PICKED, app.store.data.value.inbox.single { it.isImage }.origin)

            runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark) { InboxPane(app) } }
                until("the drop area") { exists(InboxTags.DROP) && exists(InboxTags.PASTE) }

                // Paste: the clipboard's picture is kept as a screenshot.
                click(InboxTags.PASTE)
                until("the screenshot kept") { app.store.data.value.inbox.any { it.isImage && it.image!!.screenshot } }
                val picture = app.picture()
                assertEquals(InboxEntries.ORIGIN_PASTED, picture.origin)
                until("its print") { exists(InboxTags.row(picture.id)) }
                cleanShot("inbox-scrapbook-$mode", app)

                // Opened in place: its field hands the words to Search (no results of its own here).
                click(InboxTags.expand(picture.id))
                until("the opened picture") { exists(InboxTags.pictureField(picture.id)) }
                onNodeWithTag(InboxTags.pictureField(picture.id), useUnmergedTree = true).performTextInput("Night Ferry")
                click(InboxTags.pictureSearch(picture.id))
                until("Search, searching it") { app.nav.current == Route.Search("Night Ferry") && app.searchQuery == "Night Ferry" }
                assertFalse(exists(InboxTags.pictureStick(picture.id, 0)), "no hits in place")
                // Two songs on it, save the first, tear off the second.
                runBlocking { app.inboxImageSearch("Night Ferry")!!.take(2).forEach { app.inboxImageStick(picture.id, it) } }
                until("two stuck") { app.picture().image!!.stuck.size == 2 }
                val (first, second) = app.picture().image!!.songs
                assertEquals("Night Ferry", first.title)
                assertEquals("nav", first.accountId)
                until("their rows") { exists(InboxTags.pictureSave(picture.id, first.key)) }
                click(InboxTags.pictureSave(picture.id, first.key))
                until("starred on the server") { home.writes.any { it.endpoint == "star" && it.id == first.mediaId } }
                until("saved") { app.picture().image!!.songs.first().saved }
                cleanShot("inbox-picture-search-$mode", app)
                // 全部收进歌单 (YOI-97): the songs found, in the Add to playlist popover under the key.
                click(InboxTags.pictureAddAll(picture.id))
                until("the playlist popover") { (app.popover as? Popover.AddToPlaylist)?.anchor == Anchors.INBOX_PICTURE_ADD_ALL }
                val adding = (app.popover as Popover.AddToPlaylist).target
                assertEquals(listOf(first.mediaId, second.mediaId), runBlocking { adding.load() }.map { it.track.id })
                frames(600)
                assertTrue(!exists(PlaylistTags.NOTE), "nothing left out: no line under the header")
                shot("inbox-picture-add-all-$mode", this)
                // Songs left out are said in the popover, under its header (a snack as it opens went unseen).
                app.popover = Popover.AddToPlaylist(adding.copy(note = "1 song isn't in this account and won't be added"), Anchors.INBOX_PICTURE_ADD_ALL)
                until("the line under the header") { exists(PlaylistTags.NOTE) }
                app.popover = null
                frames(400)
                click(InboxTags.pictureTear(picture.id, second.key))
                until("torn off") { app.picture().image!!.stuck.map { it.key } == listOf(first.key) }
                // The Undo puts it back where it was.
                until("its Undo") { app.snack?.text == "Taken off" }
                app.snack?.onAction?.invoke()
                until("back") { app.picture().image!!.stuck.size == 2 }
                until("its row back") { exists(InboxTags.pictureTear(picture.id, second.key)) }
                click(InboxTags.pictureTear(picture.id, second.key))
                until("torn off again") { app.picture().image!!.stuck.size == 1 }
                assertTrue(app.picture().image!!.songs.single { it.key == second.key }.dismissed, "kept as torn off")

                // Folded: the song is stuck on the print's corner.
                click(InboxTags.expand(picture.id))
                until("folded") { !exists(InboxTags.pictureField(picture.id)) }
                cleanShot("inbox-scrapbook-found-$mode", app)

                // A song sticker opens in place too (its accounts and keys); a click never plays it.
                val song = app.store.data.value.inbox.single { it.isSong }
                app.toasts.clear() // they sit over the lower stickers
                frames(300)
                click(InboxTags.expand(song.id))
                until("the opened song") { exists(InboxTags.go(song.id)) }
                assertEquals(null, app.player.state.value.current, "opening doesn't play")
                cleanShot("inbox-opened-song-$mode", app)
            }
        }
    }

    /**
     * On a Mac: the pasted screenshot's words read (a fake Vision), the names in them picked out by Android's rules and
     * looked up with its verdicts — Night Ferry found (the picture names Kiri Ono), Paper Moon to check (by someone the
     * picture doesn't name), Glass Harbor not found — then 选词, Clear what was read and Read again.
     */
    @Test
    fun picturesReadOnThisMac() {
        for (dark in listOf(false, true)) {
            val mode = if (dark) "dark" else "light"
            val reader = FakeReader()
            val shotBytes = screenshot()
            val app = app({ ClipboardThing.Picture(shotBytes) }, reader)
            runBlocking {
                val lib = app.library.value!!
                app.inboxEntryOf(lib.search("Slow Tide").songs.first())?.let { app.inboxAdd(it) }
                app.store.update { d -> d.copy(inbox = d.inbox.map { it.copy(listedAt = NOW - DAY) }) }
                app.inboxDrop(FinderDrag(listOf(photo().toFile())))
            }
            runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark) { InboxPane(app) } }
                until("the drop area") { exists(InboxTags.PASTE) }
                click(InboxTags.PASTE)
                until("the screenshot kept") { app.store.data.value.inbox.any { it.isImage && it.image!!.screenshot } }
                val picture = app.picture()
                until("read and looked up") { app.picture().image!!.songsChecked }
                val photoEntry = app.store.data.value.inbox.single { it.isImage && !it.image!!.screenshot }
                until("the photo read too") { app.store.data.value.inbox.first { it.id == photoEntry.id }.image!!.textState == InboxImageRecord.TEXT_NONE }
                val image = app.picture().image!!
                assertEquals(InboxImageRecord.TEXT_READ, image.textState)
                val byState = image.songs.associate { (it.candidateTitle ?: it.title) to it.verdict }
                assertEquals(
                    mapOf("Night Ferry" to ImageVerdict.Found, "Paper Moon" to ImageVerdict.Review, "Glass Harbor" to ImageVerdict.NotFound),
                    byState,
                )
                val found = image.songs.single { it.verdict == ImageVerdict.Found }
                assertEquals("al-0000-2", found.mediaId)
                cleanShot("inbox-scrapbook-read-$mode", app)

                // Search finds the screenshot by the words read in it (YOI-97), not the photo; the Inbox's own field
                // doesn't narrow the scrapbook (it is for adding).
                assertEquals(listOf(picture.id), inboxSearchHits(app.store.data.value.inbox, "late bus").map { it.id })
                onNodeWithTag(InboxTags.FIELD, useUnmergedTree = true).performTextInput("late bus")
                frames(600)
                assertTrue(exists(InboxTags.row(photoEntry.id)) && exists(InboxTags.row(picture.id)), "the scrapbook stays whole")
                onNodeWithTag(InboxTags.FIELD, useUnmergedTree = true).performTextClearance()

                // Opened: the three sections; Paper Moon confirmed; Glass Harbor searched for.
                click(InboxTags.expand(picture.id))
                until("the opened picture") { exists(InboxTags.pictureWords(picture.id)) }
                cleanShot("inbox-picture-$mode", app)
                val review = image.songs.single { it.verdict == ImageVerdict.Review }
                click(InboxTags.pictureConfirm(picture.id, review.key))
                until("confirmed") { app.picture().image!!.stuck.size == 2 }
                frames(400) // the section it was in folds away first
                val unfound = image.songs.single { it.verdict == ImageVerdict.NotFound }
                // Search for it (the phone's 改): its songs under it, in place, to stick the right one on; none here, so
                // the words go to Search instead.
                click(InboxTags.pictureFind(picture.id, unfound.key))
                until("searched") { exists(InboxTags.pictureLibrary(picture.id)) && onNodeWithText("No songs found").let { runCatching { it.fetchSemanticsNode() }.isSuccess } }
                click(InboxTags.pictureFind(picture.id, unfound.key))
                until("closed") { !exists(InboxTags.pictureLibrary(picture.id)) }

                // 选词: two words picked join into the search.
                frames(300)
                click(InboxTags.pictureWords(picture.id))
                until("the tiles") { exists(InboxTags.tile(picture.id, 0)) }
                val tiles = app.inboxWordTiles(app.picture(), characters = false)
                val paper = tiles.first { it.text == "Paper" }.index
                val moon = tiles.first { it.text == "Moon" }.index
                frames(300)
                click(InboxTags.tile(picture.id, paper))
                frames(100)
                click(InboxTags.tile(picture.id, moon))
                until("joined") { runCatching { onNodeWithText("Paper Moon", useUnmergedTree = true).fetchSemanticsNode() }.isSuccess }
                // One field while picking, as on the phone: the picker's, Search Google under it; its search key is
                // Yoin's one Search (YOI-97).
                assertFalse(exists(InboxTags.pictureField(picture.id)))
                assertEquals(1, onAllNodesWithTag(InboxTags.pictureGoogle(picture.id), useUnmergedTree = true).fetchSemanticsNodes().size)
                assertFalse(exists(InboxTags.pictureLibrary(picture.id)))
                cleanShot("inbox-picture-words-$mode", app)
                click(InboxTags.tilesSearch(picture.id))
                until("Search, searching the words") { app.nav.current == Route.Search("Paper Moon") && app.searchQuery == "Paper Moon" }

                // ⋯ › Clear what was read: words and songs go; Read again brings them back.
                click(InboxTags.pictureMore(picture.id))
                until("the menu") { runCatching { onNodeWithText("Clear what was read").fetchSemanticsNode() }.isSuccess }
                onNodeWithText("Clear what was read").performMouseInput { moveTo(center); press(); release() }
                until("cleared") { app.picture().image!!.textState == InboxImageRecord.TEXT_CLEARED }
                assertTrue(app.picture().image!!.songs.isEmpty())
                val before = reader.reads.get()
                app.inboxRereadPicture(picture.id)
                until("read again") { app.picture().image!!.songsChecked && reader.reads.get() > before }
                assertEquals(3, app.picture().image!!.songs.size)
            }
        }
    }

    private companion object {
        const val W = 1280
        const val H = 900
        const val SCALE = 2f
        const val SEED = 0xFF6750A4.toInt()
        const val NOW = 1_800_000_000_000L
        const val DAY = 24 * 60 * 60 * 1000L

        /** The post's lines in the screenshot (and in the fake reading of it). */
        val SHOT_LINES = listOf(
            "On repeat all week:", "《Night Ferry》 by Kiri Ono", "from Harbor Lights. Put it on", "for the late bus home.",
            "More: 《Paper Moon》, 《Glass Harbor》",
        )
    }
}
